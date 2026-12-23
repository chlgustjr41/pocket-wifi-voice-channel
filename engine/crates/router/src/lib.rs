//! Controls the OpenWrt router over SSH. Only the host uses it, and only with the
//! password that the host has typed in.

mod files;
mod ssh;
mod types;
mod values;

use std::net::Ipv4Addr;
use std::sync::Arc;
use std::time::Duration;

use parking_lot::Mutex;
use ring::rand::SystemRandom;
use tokio::io::{AsyncReadExt, AsyncWriteExt, copy_bidirectional};
use tokio::net::{TcpListener, TcpStream};
use tokio::runtime::Handle;
use tokio::task::JoinSet;
use tokio::time::timeout;

use files::{CHECK, FILES, Installed, compare};
use ssh::Ssh;
pub use types::*;
use values::{Answer, hub_input, prompt_input, voice_input, wifi_input};

uniffi::setup_scaffolding!();

const SHORT: Duration = Duration::from_secs(20);
/// Restarting services takes a while on this small processor.
const MEDIUM: Duration = Duration::from_secs(60);
/// Loading packages, or making a certificate.
const LONG: Duration = Duration::from_secs(300);
const MAX_REQUEST_HEAD: usize = 16 * 1024;

struct Connection {
    ssh: Ssh,
}

#[derive(uniffi::Object)]
pub struct Router {
    connection: Arc<Connection>,
    /// Ends together with this object.
    web: Mutex<JoinSet<()>>,
    runtime: Handle,
}

impl Connection {
    /// Runs our helper on the router. The log has the name of the action only.
    async fn ask(
        &self,
        command: &'static str,
        input: Vec<u8>,
        limit: Duration,
    ) -> Result<Answer, RouterError> {
        let output = self.ssh.run(command, input, limit).await?;
        let answer = Answer::read(&String::from_utf8_lossy(&output));
        match &answer {
            Ok(_) => tracing::info!("router: {command}"),
            Err(e) => tracing::warn!("router: {command}: {e}"),
        }
        answer
    }

    async fn installed(&self) -> Result<Installed, RouterError> {
        let listing = self.ssh.run(CHECK, Vec::new(), SHORT).await?;
        Ok(compare(&String::from_utf8_lossy(&listing)))
    }

    async fn install_files(&self) -> Result<(), RouterError> {
        for file in &FILES {
            self.ssh
                .run(file.install, file.content.into(), SHORT)
                .await?;
        }
        if self.installed().await? != Installed::Same {
            return Err(RouterError::Failed {
                reason: "the files did not arrive".into(),
            });
        }
        tracing::info!("router: our files are in place");
        Ok(())
    }

    /// Every app on the phone can open our port, but only ours knows the cookie.
    async fn pass_on(self: Arc<Self>, mut browser: TcpStream, cookie: Arc<str>) {
        let Ok(Some(start)) = timeout(SHORT, first_request(&mut browser, &cookie)).await else {
            return;
        };
        match self.ssh.web().await {
            Ok(mut web) => {
                if web.write_all(&start).await.is_ok() {
                    drop(copy_bidirectional(&mut browser, &mut web).await);
                }
            }
            Err(e) => tracing::warn!("router: web page: {e}"),
        }
    }

    async fn status(&self) -> Result<RouterStatus, RouterError> {
        let has_files = self.installed().await? == Installed::Same;
        let answer = if has_files {
            self.ask("wifivc status", Vec::new(), SHORT).await?
        } else {
            Answer::read("ok=1")?
        };
        let text = |name| Some(answer.text(name)).filter(|t| !t.is_empty());
        Ok(RouterStatus {
            has_files,
            model: answer.text("model"),
            firmware: text("gl_version").map_or_else(
                || answer.text("firmware"),
                |vendor| format!("{vendor} ({})", answer.text("firmware")),
            ),
            uptime_s: answer.number("uptime_s").unwrap_or_default(),
            load: answer.number("load").unwrap_or_default(),
            memory_free_kb: answer.number("memory_free_kb").unwrap_or_default(),
            memory_total_kb: answer.number("memory_total_kb").unwrap_or_default(),
            storage_free_kb: answer.number("storage_free_kb").unwrap_or_default(),
            uplink: text("uplink"),
            has_voice: answer.is_on("has_voice"),
            voice_runs: answer.is_on("voice_runs"),
            has_prompt: answer.is_on("has_prompt"),
            prompt_active: answer.is_on("prompt_active"),
            hub_url: text("hub"),
            wifi_undo_s: answer.number("wifi_undo_s").unwrap_or_default(),
        })
    }
}

/// What the browser has sent so far, if its first request shows the cookie.
async fn first_request(browser: &mut TcpStream, cookie: &str) -> Option<Vec<u8>> {
    let mut start = Vec::new();
    while !holds(&start, b"\r\n\r\n") {
        let more = browser.read_buf(&mut start).await.ok()?;
        if more == 0 || start.len() > MAX_REQUEST_HEAD {
            return None;
        }
    }
    holds(&start, cookie.as_bytes()).then_some(start)
}

fn holds(text: &[u8], part: &[u8]) -> bool {
    text.windows(part.len()).any(|w| w == part)
}

async fn serve_web(port: TcpListener, connection: Arc<Connection>, cookie: Arc<str>) {
    let mut browsers = JoinSet::new();
    while let Ok((browser, _)) = port.accept().await {
        browsers.spawn(connection.clone().pass_on(browser, cookie.clone()));
        while browsers.try_join_next().is_some() {}
    }
}

impl Router {
    /// `known_key` is the key from the first visit. A changed key is an error
    /// before the password is sent.
    pub async fn connect(
        runtime: Handle,
        address: (String, u16),
        password: String,
        known_key: Option<String>,
    ) -> Result<Arc<Self>, RouterError> {
        let opening = runtime.spawn(async move {
            let connection = Connection {
                ssh: Ssh::connect(address, password, known_key).await?,
            };
            // After an update of the app, the router gets the matching files.
            if connection.installed().await? == Installed::Different {
                connection.install_files().await?;
                connection.ask("wifivc update", Vec::new(), MEDIUM).await?;
            }
            Ok(connection)
        });
        let connection = Arc::new(opening.await.map_err(stopped)??);
        Ok(Arc::new(Self {
            connection,
            web: Mutex::default(),
            runtime,
        }))
    }

    /// The app's own threads know nothing about tokio.
    async fn on_runtime<T, F>(
        &self,
        work: impl FnOnce(Arc<Connection>) -> F,
    ) -> Result<T, RouterError>
    where
        T: Send + 'static,
        F: Future<Output = Result<T, RouterError>> + Send + 'static,
    {
        self.runtime
            .spawn(work(self.connection.clone()))
            .await
            .map_err(stopped)?
    }

    async fn ask(
        &self,
        command: &'static str,
        input: values::Input,
        limit: Duration,
    ) -> Result<Answer, RouterError> {
        self.on_runtime(|c| async move { c.ask(command, input.into_bytes(), limit).await })
            .await
    }
}

fn stopped(e: tokio::task::JoinError) -> RouterError {
    RouterError::Failed {
        reason: e.to_string(),
    }
}

#[uniffi::export]
impl Router {
    /// A closed connection stays closed. Sign in again.
    pub fn is_closed(&self) -> bool {
        self.connection.ssh.is_closed()
    }

    /// Remember it for the next visit.
    pub fn key(&self) -> String {
        self.connection.ssh.key.clone()
    }

    pub async fn status(&self) -> Result<RouterStatus, RouterError> {
        self.on_runtime(|c| async move { c.status().await }).await
    }

    pub async fn devices(&self) -> Result<Vec<RouterDevice>, RouterError> {
        let answer = self
            .ask("wifivc devices", Default::default(), SHORT)
            .await?;
        let device = |line: &str| {
            let mut parts = line.split('\t');
            let address = parts.next()?.to_owned();
            let signal_dbm = parts.nth(1)?.parse().ok();
            Some(RouterDevice {
                address,
                name: parts.next()?.to_owned(),
                signal_dbm,
            })
        };
        Ok(answer.all("device").filter_map(device).collect())
    }

    pub async fn wifi(&self) -> Result<WifiSettings, RouterError> {
        let answer = self
            .ask("wifivc wifi_get", Default::default(), SHORT)
            .await?;
        Ok(WifiSettings {
            ssid: answer.text("ssid"),
            password: answer.text("key"),
            hidden: answer.is_on("hidden"),
            channel: answer.number("channel"),
            power_dbm: answer.number("txpower"),
            slow_rates: answer.is_on("legacy_rates"),
        })
    }

    /// Returns the seconds until the old settings come back, unless somebody
    /// calls `keep_wifi` before. The connection usually breaks after this.
    pub async fn set_wifi(&self, settings: WifiSettings) -> Result<u32, RouterError> {
        let answer = self
            .ask("wifivc wifi_set", wifi_input(&settings)?, SHORT)
            .await?;
        Ok(answer.number("undo_s").unwrap_or_default())
    }

    /// Call it from the new Wi-Fi, 15 seconds after `set_wifi` or later. False
    /// when the old settings are already back.
    pub async fn keep_wifi(&self) -> Result<bool, RouterError> {
        let answer = self
            .ask("wifivc wifi_keep", Default::default(), SHORT)
            .await?;
        Ok(answer.is_on("kept"))
    }

    pub async fn voice(&self) -> Result<VoiceSettings, RouterError> {
        let answer = self
            .ask("wifivc voice_get", Default::default(), SHORT)
            .await?;
        let mut channels: Vec<String> = answer.all("channel").map(Into::into).collect();
        if channels.is_empty() {
            channels = vec!["Slope".into(), "Lift".into()];
        }
        Ok(VoiceSettings {
            channels,
            password: answer.text("password"),
            admin_password: answer.text("admin_password"),
            max_users: answer.number("max_users").unwrap_or_default(),
            max_bandwidth: answer.number("max_bandwidth").unwrap_or_default(),
        })
    }

    /// Everybody has to join again. Settings that do not work are not kept.
    pub async fn set_voice(&self, settings: VoiceSettings) -> Result<(), RouterError> {
        self.ask("wifivc voice_set", voice_input(&settings)?, MEDIUM)
            .await
            .map(drop)
    }

    pub async fn restart_voice(&self) -> Result<(), RouterError> {
        self.ask("wifivc voice_restart", Default::default(), MEDIUM)
            .await
            .map(drop)
    }

    pub async fn prompt(&self) -> Result<PromptSettings, RouterError> {
        let answer = self
            .ask("wifivc prompt_get", Default::default(), SHORT)
            .await?;
        let mode = match answer.text("mode").as_str() {
            "once" => PromptMode::Once,
            "every" => PromptMode::EveryJoin,
            _ => PromptMode::Off,
        };
        Ok(PromptSettings {
            mode,
            note: answer.text("note"),
        })
    }

    pub async fn set_prompt(&self, settings: PromptSettings) -> Result<(), RouterError> {
        self.ask("wifivc prompt_set", prompt_input(&settings)?, MEDIUM)
            .await
            .map(drop)
    }

    /// Where `slope.lan` and the join prompt lead. None when the host stops.
    /// `open`: the host wants no PIN, so the prompt also shows the voice password.
    pub async fn set_hub(&self, url: Option<String>, open: bool) -> Result<(), RouterError> {
        self.ask("wifivc hub_set", hub_input(url.as_deref(), open)?, SHORT)
            .await
            .map(drop)
    }

    pub async fn set_up(&self, step: SetupStep) -> Result<(), RouterError> {
        match step {
            SetupStep::Files => {
                self.on_runtime(|c| async move { c.install_files().await })
                    .await
            }
            SetupStep::Packages => self
                .ask("wifivc setup_packages", Default::default(), LONG)
                .await
                .map(drop),
            SetupStep::Voice { settings } => self
                .ask("wifivc setup_voice", voice_input(&settings)?, LONG)
                .await
                .map(drop),
            SetupStep::Prompt { settings } => self
                .ask("wifivc setup_prompt", prompt_input(&settings)?, MEDIUM)
                .await
                .map(drop),
        }
    }

    /// All settings of the router as a `.tar.gz` file. It holds passwords.
    pub async fn backup(&self) -> Result<Vec<u8>, RouterError> {
        let file = self
            .on_runtime(|c| async move {
                c.ssh
                    .run("sysupgrade -b - 2>/dev/null", Vec::new(), MEDIUM)
                    .await
            })
            .await?;
        if !is_gzip(&file) {
            return Err(RouterError::Failed {
                reason: "the router sent no backup".into(),
            });
        }
        tracing::info!("router: made a backup");
        Ok(file)
    }

    /// Brings back a backup and starts the router again.
    pub async fn restore(&self, file: Vec<u8>) -> Result<(), RouterError> {
        if !is_gzip(&file) {
            return Err(RouterError::Failed {
                reason: "this is not a backup".into(),
            });
        }
        self.on_runtime(|c| async move {
            c.ssh
                .run("sysupgrade -r - >/dev/null 2>&1 && reboot", file, MEDIUM)
                .await
        })
        .await?;
        tracing::info!("router: restored a backup");
        Ok(())
    }

    /// Opens the router's own web page for this app only. Everything goes through
    /// this connection, because the page itself is not encrypted.
    pub async fn open_web_page(&self) -> Result<WebPage, RouterError> {
        let failed = |e: String| RouterError::Failed { reason: e };
        let secret: [u8; 16] = ring::rand::generate(&SystemRandom::new())
            .map_err(|e| failed(e.to_string()))?
            .expose();
        let secret: String = secret.iter().map(|b| format!("{b:02x}")).collect();
        let cookie = format!("wifivc={secret}");
        let port = self
            .on_runtime(move |_| async move {
                TcpListener::bind((Ipv4Addr::LOCALHOST, 0))
                    .await
                    .map_err(|e| failed(e.to_string()))
            })
            .await?;
        let address = port.local_addr().map_err(|e| failed(e.to_string()))?;
        let mut web = JoinSet::new();
        let serving = serve_web(port, self.connection.clone(), cookie.as_str().into());
        web.spawn_on(serving, &self.runtime);
        *self.web.lock() = web;
        Ok(WebPage {
            url: format!("http://{address}/"),
            cookie,
        })
    }

    pub fn close_web_page(&self) {
        *self.web.lock() = JoinSet::new();
    }

    pub async fn reboot(&self) -> Result<(), RouterError> {
        self.on_runtime(|c| async move { c.ssh.run("reboot", Vec::new(), SHORT).await })
            .await?;
        tracing::info!("router: reboot");
        Ok(())
    }
}

fn is_gzip(file: &[u8]) -> bool {
    file.starts_with(&[0x1f, 0x8b])
}

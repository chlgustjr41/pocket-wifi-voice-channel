//! One SSH connection that runs fixed commands.

use std::sync::Arc;
use std::time::Duration;

use parking_lot::Mutex;
use russh::client::{self, Handle};
use russh::keys::{HashAlg, PublicKeyOrCertificate};
use russh::{ChannelMsg, ChannelStream};
use tokio::time::timeout;

use crate::types::RouterError;

const CONNECT_LIMIT: Duration = Duration::from_secs(10);
const USER: &str = "root";
/// A backup of the settings has some 20 kB.
const MAX_OUTPUT: usize = 4 * 1024 * 1024;

/// Remembers the key of the router from the first visit.
struct KeyCheck {
    known: Option<String>,
    seen: Arc<Mutex<String>>,
}

impl client::Handler for KeyCheck {
    type Error = russh::Error;

    async fn check_server_key(
        &mut self,
        key: &PublicKeyOrCertificate,
    ) -> Result<bool, Self::Error> {
        let PublicKeyOrCertificate::PublicKey { key, .. } = key else {
            return Ok(false);
        };
        let seen = key.fingerprint(HashAlg::Sha256).to_string();
        let good = self.known.as_ref().is_none_or(|known| *known == seen);
        *self.seen.lock() = seen;
        Ok(good)
    }
}

pub struct Ssh {
    session: Handle<KeyCheck>,
    pub key: String,
}

impl Ssh {
    /// The password only leaves this phone after the key has been checked.
    pub async fn connect(
        address: (String, u16),
        password: String,
        known: Option<String>,
    ) -> Result<Self, RouterError> {
        let config = Arc::new(client::Config {
            keepalive_interval: Some(Duration::from_secs(10)),
            nodelay: true,
            ..Default::default()
        });
        let seen = Arc::new(Mutex::new(String::new()));
        let check = KeyCheck {
            known: known.clone(),
            seen: seen.clone(),
        };
        let opening = async {
            let mut session = client::connect(config, address, check).await.map_err(|e| {
                let seen = seen.lock().clone();
                match known {
                    Some(known) if !seen.is_empty() && known != seen => {
                        RouterError::KeyChanged { seen }
                    }
                    _ => {
                        tracing::warn!("router: {e}");
                        RouterError::Unreachable
                    }
                }
            })?;
            let login = session
                .authenticate_password(USER, password)
                .await
                .map_err(failed)?;
            if !login.success() {
                return Err(RouterError::WrongPassword);
            }
            Ok(session)
        };
        let session = timeout(CONNECT_LIMIT, opening)
            .await
            .map_err(|_| RouterError::Unreachable)??;
        let key = seen.lock().clone();
        Ok(Self { session, key })
    }

    pub fn is_closed(&self) -> bool {
        self.session.is_closed()
    }

    /// A connection to the web server of the router itself. It is as safe as the
    /// rest of this session.
    pub async fn web(&self) -> Result<ChannelStream<client::Msg>, RouterError> {
        let channel = self
            .session
            .channel_open_direct_tcpip("127.0.0.1", 80, "127.0.0.1", 0)
            .await
            .map_err(failed)?;
        Ok(channel.into_stream())
    }

    /// Runs one of our own commands. No text from outside can become a command,
    /// because the compiler only accepts constants here. Values go in `input`.
    pub async fn run(
        &self,
        command: &'static str,
        input: Vec<u8>,
        limit: Duration,
    ) -> Result<Vec<u8>, RouterError> {
        let running = async {
            let mut channel = self.session.channel_open_session().await.map_err(failed)?;
            channel.exec(true, command).await.map_err(failed)?;
            channel.data(&input[..]).await.map_err(failed)?;
            channel.eof().await.map_err(failed)?;
            let mut output = Vec::new();
            while let Some(message) = channel.wait().await {
                match message {
                    ChannelMsg::Data { data } => output.extend_from_slice(&data),
                    ChannelMsg::Failure => return Err(failed("the router refused the command")),
                    _ => {}
                }
                if output.len() > MAX_OUTPUT {
                    return Err(failed("the answer is too long"));
                }
            }
            Ok(output)
        };
        timeout(limit, running)
            .await
            .map_err(|_| RouterError::Unreachable)?
    }
}

fn failed(reason: impl ToString) -> RouterError {
    RouterError::Failed {
        reason: reason.to_string(),
    }
}

//! A headless rider for tests. It uses the same protocol and sound code as the
//! app, sends generated tones, and records what it hears.

use std::sync::Arc;
use std::time::{Duration, Instant};

use parking_lot::Mutex;
use tokio::time::{MissedTickBehavior, interval, sleep};
use wifivc_audio::{
    Encoder, FRAME, FRAME_MS, Mixer, Profile, SAMPLE_RATE, STEPS_PER_FRAME, TICK, to_i16,
};
use wifivc_mumble::{
    Client, ConnectError, ConnectOptions, Event, Handler, Identity, IncomingVoice,
};

const TICK_MS: u64 = 10;

pub struct BotOptions {
    pub host: String,
    pub port: u16,
    pub name: String,
    pub password: String,
    pub admin_password: Option<String>,
    pub force_tcp: bool,
    /// Print events with time stamps.
    pub verbose: bool,
}

impl BotOptions {
    /// The test servers of `tools/test-server`.
    pub fn local(port: u16, name: &str) -> Self {
        Self {
            host: "127.0.0.1".into(),
            port,
            name: name.into(),
            password: "test-voice".into(),
            admin_password: None,
            force_tcp: false,
            verbose: false,
        }
    }
}

struct Inner {
    started: Instant,
    verbose: bool,
    events: Mutex<Vec<(Duration, Event)>>,
    mixer: Mutex<Mixer>,
    /// Arrival time, session and end marker of every voice packet.
    arrivals: Mutex<Vec<(Duration, u32, bool)>>,
}

impl Handler for Inner {
    fn on_event(&self, event: Event) {
        let at = self.started.elapsed();
        if self.verbose {
            println!("{:8.3} {event:?}", at.as_secs_f64());
        }
        if let Event::UserLeft { user, .. } = &event {
            self.mixer.lock().remove(user.session);
        }
        self.events.lock().push((at, event));
    }

    fn on_voice(&self, voice: IncomingVoice) {
        self.arrivals
            .lock()
            .push((self.started.elapsed(), voice.session, voice.terminator));
        if let Err(e) = self.mixer.lock().push(voice, false) {
            eprintln!("{e}");
        }
    }
}

pub struct Bot {
    pub client: Client,
    inner: Arc<Inner>,
    sequence: Mutex<u64>,
}

impl Bot {
    pub async fn join(options: BotOptions) -> Result<Self, ConnectError> {
        let inner = Arc::new(Inner {
            started: Instant::now(),
            verbose: options.verbose,
            events: Mutex::default(),
            mixer: Mutex::default(),
            arrivals: Mutex::default(),
        });
        let identity = Identity::generate().map_err(|e| ConnectError::Tls(e.to_string()))?;
        let client = Client::connect(
            ConnectOptions {
                host: options.host,
                port: options.port,
                username: options.name,
                password: options.password,
                tokens: options.admin_password.into_iter().collect(),
                identity,
                pinned_fingerprint: None,
                force_tcp: options.force_tcp,
            },
            inner.clone(),
        )
        .await?;
        Ok(Self {
            client,
            inner,
            sequence: Mutex::new(0),
        })
    }

    /// Waits until voice runs over UDP. Returns false after `limit`.
    pub async fn wait_for_udp(&self, limit: Duration) -> bool {
        self.wait(limit, |bot| bot.client.stats().udp.then_some(()))
            .await
            .is_some()
    }

    /// Checks `test` every 5 ms until it gives a value or `limit` has passed.
    pub async fn wait<T>(&self, limit: Duration, test: impl Fn(&Self) -> Option<T>) -> Option<T> {
        let end = Instant::now() + limit;
        loop {
            if let Some(value) = test(self) {
                return Some(value);
            }
            if Instant::now() > end {
                return None;
            }
            sleep(Duration::from_millis(5)).await;
        }
    }

    pub async fn wait_for_event<T>(
        &self,
        limit: Duration,
        pick: impl Fn(&Event) -> Option<T>,
    ) -> Option<T> {
        self.wait(limit, |bot| {
            bot.inner.events.lock().iter().find_map(|(_, e)| pick(e))
        })
        .await
    }

    pub fn forget_events(&self) {
        self.inner.events.lock().clear();
        self.inner.arrivals.lock().clear();
    }

    /// Arrival times of voice packets since the last `forget_events`.
    pub fn arrivals(&self) -> Vec<(Duration, u32, bool)> {
        self.inner.arrivals.lock().clone()
    }

    /// Sends a generated tone at real speed, then the end marker.
    pub async fn say_tone(&self, freq: f32, length: Duration, bitrate: u32) {
        let mut encoder = Encoder::new(Profile::Voice, bitrate).expect("valid encoder settings");
        let count = (length.as_millis() as u64 / u64::from(FRAME_MS)).max(1);
        let mut ticks = interval(Duration::from_millis(u64::from(FRAME_MS)));
        ticks.set_missed_tick_behavior(MissedTickBehavior::Burst);
        for n in 0..count {
            ticks.tick().await;
            let mut frame = [0i16; FRAME];
            for (i, s) in frame.iter_mut().enumerate() {
                let t = (n as usize * FRAME + i) as f64 / f64::from(SAMPLE_RATE);
                *s = to_i16((f64::from(freq) * t * std::f64::consts::TAU).sin() as f32 * 0.5);
            }
            let opus = encoder.encode(&frame).expect("a full frame");
            let sequence = {
                let mut s = self.sequence.lock();
                *s += STEPS_PER_FRAME;
                *s
            };
            self.client.send_voice(sequence, &opus, n + 1 == count);
        }
    }

    /// Plays everything heard into memory for `length`.
    pub async fn record(&self, length: Duration) -> Recording {
        let mut samples = Vec::new();
        let mut ticks = interval(Duration::from_millis(TICK_MS));
        ticks.set_missed_tick_behavior(MissedTickBehavior::Burst);
        for _ in 0..length.as_millis() as u64 / TICK_MS {
            ticks.tick().await;
            samples.extend(self.inner.mixer.lock().mix().speaker);
        }
        Recording { samples }
    }
}

/// Mono sound at 48 kHz.
pub struct Recording {
    pub samples: Vec<i16>,
}

impl Recording {
    /// Level of each 10 ms step, 0.0 to 1.0.
    pub fn levels(&self) -> Vec<f32> {
        self.samples
            .as_chunks::<TICK>()
            .0
            .iter()
            .map(|c| {
                let sum: f64 = c.iter().map(|s| (f64::from(*s) / 32_768.0).powi(2)).sum();
                (sum / TICK as f64).sqrt() as f32
            })
            .collect()
    }

    /// Time of the first sound.
    pub fn first_sound(&self) -> Option<Duration> {
        let step = self.levels().iter().position(|l| *l > 0.02)?;
        Some(Duration::from_millis(step as u64 * TICK_MS))
    }

    /// (length of sound from first to last, longest silence inside it)
    pub fn sound_and_gap(&self) -> (Duration, Duration) {
        let loud: Vec<bool> = self.levels().iter().map(|l| *l > 0.02).collect();
        let (Some(first), Some(last)) =
            (loud.iter().position(|l| *l), loud.iter().rposition(|l| *l))
        else {
            return (Duration::ZERO, Duration::ZERO);
        };
        let gap = loud[first..=last]
            .split(|l| *l)
            .map(<[bool]>::len)
            .max()
            .unwrap_or(0);
        (
            Duration::from_millis((last - first + 1) as u64 * TICK_MS),
            Duration::from_millis(gap as u64 * TICK_MS),
        )
    }

    /// Strength of one frequency, 0.0 to 1.0.
    pub fn tone(&self, freq: f64) -> f64 {
        let (mut a, mut b) = (0.0, 0.0);
        for (i, s) in self.samples.iter().enumerate() {
            let angle = freq * i as f64 / f64::from(SAMPLE_RATE) * std::f64::consts::TAU;
            a += f64::from(*s) / 32_768.0 * angle.sin();
            b += f64::from(*s) / 32_768.0 * angle.cos();
        }
        a.hypot(b) * 2.0 / self.samples.len().max(1) as f64
    }

    pub fn save(&self, path: &std::path::Path) -> Result<(), hound::Error> {
        let spec = hound::WavSpec {
            channels: 1,
            sample_rate: SAMPLE_RATE,
            bits_per_sample: 16,
            sample_format: hound::SampleFormat::Int,
        };
        let mut file = hound::WavWriter::create(path, spec)?;
        for s in &self.samples {
            file.write_sample(*s)?;
        }
        file.finalize()
    }
}

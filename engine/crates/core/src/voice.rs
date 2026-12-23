//! Sound in both directions: the microphone with the talk modes, and the
//! speaker with all other people.

use std::collections::{BTreeSet, HashMap, VecDeque};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering::Relaxed};
use std::time::{Duration, Instant};

use parking_lot::{Condvar, Mutex, RwLock};
use wifivc_audio::{
    Encoder, FRAME, Gate, GateSettings, Mixer, Profile, STEPS_PER_FRAME, TICK, amplify, level_db,
};
use wifivc_mumble::{Client, IncomingVoice, max_bitrate_for};

use crate::types::{Notice, TalkMode, TalkSettings};

/// Without a new packet for this long, a person no longer talks.
const TALK_ENDS: Duration = Duration::from_millis(300);
/// The speaker may rest after this much silence.
const SPEAKER_RESTS: Duration = Duration::from_millis(1500);
/// Sound from before the gate opened, so that first letters are not cut off.
const PREROLL_FRAMES: usize = 3;
/// The tap for browser listeners holds at most this much.
const TAP_LIMIT: usize = FRAME * 10;

struct Microphone {
    settings: TalkSettings,
    key_down: bool,
    tapped_at: Option<Instant>,
    muted: bool,
    deafened: bool,
    /// Keeps the microphone on for the level meter in the settings.
    metering: bool,
    level_db: f32,
    /// When the last sound came. An old level says nothing.
    heard_at: Option<Instant>,
    /// How loud everybody else hears me: 1.0 is unchanged.
    gain: f32,
    gate: Gate,
    encoder: Option<Encoder>,
    encoder_bitrate: u32,
    preroll: VecDeque<[i16; FRAME]>,
    pending: Vec<i16>,
    sequence: u64,
    on_air: bool,
}

impl Microphone {
    fn active(&self) -> bool {
        self.key_down || self.tapped_at.is_some() || self.settings.mode == TalkMode::Voice
    }

    fn tap(&mut self) {
        self.tapped_at = match self.tapped_at {
            Some(_) => None,
            None => Some(Instant::now()),
        }
    }

    fn silenced(&self) -> bool {
        self.muted || self.deafened
    }

    fn release(&mut self) {
        self.key_down = false;
        self.tapped_at = None;
    }
}

struct Heard {
    at: Instant,
    talking: bool,
}

impl Heard {
    fn is_talking(&self) -> bool {
        self.talking && self.at.elapsed() < TALK_ENDS
    }
}

/// Sound that browser listeners will hear, waiting for the next frame.
#[derive(Default)]
struct Tap {
    voices: VecDeque<i16>,
    mine: VecDeque<i16>,
}

/// Speech between a whisper and a shout, as a part of the whole bar.
fn share(level_db: f32) -> f32 {
    let (quiet, loud) = (-55.0, -12.0);
    ((level_db - quiet) / (loud - quiet)).clamp(0.0, 1.0)
}

pub struct Voice {
    client: RwLock<Option<Arc<Client>>>,
    mic: Mutex<Microphone>,
    mixer: Mutex<Mixer>,
    heard: Mutex<HashMap<u32, Heard>>,
    /// Sessions that send music.
    music: RwLock<BTreeSet<u32>>,
    last_sound: Mutex<Instant>,
    sound_came: Condvar,
    tap: Mutex<Tap>,
    tap_open: AtomicBool,
}

impl Voice {
    pub fn new() -> Self {
        let settings = TalkSettings {
            mode: TalkMode::Hold,
            threshold_db: GateSettings::NORMAL.threshold_db,
            hold_ms: GateSettings::NORMAL.hold_ms,
            tap_limit_s: 60,
            bitrate: 32_000,
        };
        Self {
            client: RwLock::new(None),
            mic: Mutex::new(Microphone {
                settings,
                key_down: false,
                tapped_at: None,
                muted: false,
                deafened: false,
                metering: false,
                level_db: level_db(&[0; TICK]),
                heard_at: None,
                gain: 1.0,
                gate: Gate::new(GateSettings::NORMAL),
                encoder: None,
                encoder_bitrate: 0,
                preroll: VecDeque::new(),
                pending: Vec::new(),
                sequence: 0,
                on_air: false,
            }),
            mixer: Mutex::default(),
            heard: Mutex::default(),
            music: RwLock::default(),
            last_sound: Mutex::new(Instant::now()),
            sound_came: Condvar::new(),
            tap: Mutex::default(),
            tap_open: AtomicBool::new(false),
        }
    }

    pub fn client(&self) -> Option<Arc<Client>> {
        self.client.read().clone()
    }

    /// Switches to a new connection, or to none.
    pub fn set_client(&self, client: Option<Arc<Client>>) {
        if let Some(client) = &client {
            let mic = self.mic.lock();
            client.set_self_state(mic.muted, mic.deafened);
        }
        let old = std::mem::replace(&mut *self.client.write(), client);
        drop(old);
        {
            let mut mic = self.mic.lock();
            mic.on_air = false;
            mic.sequence = 0;
            mic.release();
        }
        self.mixer.lock().clear();
        self.heard.lock().clear();
        self.music.write().clear();
    }

    // The microphone.

    pub fn set_talk(&self, settings: TalkSettings) {
        let mut mic = self.mic.lock();
        if mic.settings.mode != settings.mode {
            mic.release();
            self.end_talk(&mut mic);
        }
        mic.gate.set(GateSettings {
            threshold_db: settings.threshold_db,
            hold_ms: settings.hold_ms,
        });
        mic.settings = settings;
    }

    /// The talk key or the talk zone. `Tap` reacts to presses only.
    pub fn talk_key(&self, down: bool) -> Option<Notice> {
        let online = self.client.read().is_some();
        let mut mic = self.mic.lock();
        if down && (!online || mic.silenced()) {
            return Some(Notice::TalkRefused);
        }
        match mic.settings.mode {
            TalkMode::Hold => mic.key_down = down,
            TalkMode::Tap if down => mic.tap(),
            TalkMode::Tap | TalkMode::Voice => {}
        }
        if !mic.active() && self.end_talk(&mut mic) {
            return Some(Notice::TalkStopped);
        }
        None
    }

    /// The button of the earwear only knows presses. So one press starts and the
    /// next one stops, in every mode. Where the voice opens the microphone, it
    /// mutes.
    pub fn talk_button(&self) -> Option<Notice> {
        let online = self.client.read().is_some();
        let mut mic = self.mic.lock();
        if mic.settings.mode == TalkMode::Voice {
            let silent = mic.silenced();
            drop(mic);
            return self.set_silence(!silent, false);
        }
        if !online || mic.silenced() {
            return Some(Notice::TalkRefused);
        }
        mic.tap();
        (!mic.active() && self.end_talk(&mut mic)).then_some(Notice::TalkStopped)
    }

    pub fn set_silence(&self, muted: bool, deafened: bool) -> Option<Notice> {
        let stopped = {
            let mut mic = self.mic.lock();
            mic.muted = muted;
            mic.deafened = deafened;
            if mic.silenced() {
                mic.release();
            }
            mic.silenced() && self.end_talk(&mut mic)
        };
        self.mixer.lock().set_deaf(deafened);
        if let Some(client) = self.client() {
            client.set_self_state(muted, deafened);
        }
        stopped.then_some(Notice::TalkStopped)
    }

    pub fn set_metering(&self, on: bool) {
        self.mic.lock().metering = on;
    }

    pub fn mic_level(&self) -> f32 {
        self.mic.lock().level_db
    }

    /// The volume of my own voice, for everybody else. It changes nothing about when the
    /// voice opens the microphone.
    pub fn set_mic_gain(&self, gain: f32) {
        self.mic.lock().gain = gain;
    }

    /// How loud everybody speaks right now, from 0.0 to 1.0, as they send it. People who
    /// are quiet are not in it. My own voice is there while the microphone runs.
    pub fn levels(&self) -> Vec<(u32, f32)> {
        let talking = self.talking();
        let mixer = self.mixer.lock();
        let mut levels: Vec<(u32, f32)> = talking
            .into_iter()
            .filter_map(|session| Some((session, share(mixer.level_db(session)?))))
            .collect();
        drop(mixer);
        if let Some(client) = self.client() {
            let mic = self.mic.lock();
            if !mic.silenced() && mic.heard_at.is_some_and(|at| at.elapsed() < TALK_ENDS) {
                let level = mic.level_db + 20.0 * mic.gain.max(0.001).log10();
                levels.push((client.session(), share(level)));
            }
        }
        levels
    }

    /// Muted, deafened, sending, and whether the microphone should run.
    pub fn mic_state(&self) -> (bool, bool, bool, bool) {
        let online = self.client.read().is_some();
        let mic = self.mic.lock();
        let wanted = mic.metering || (online && !mic.silenced() && mic.active());
        (mic.muted, mic.deafened, mic.on_air, wanted)
    }

    /// Takes microphone sound of any length, 48 kHz mono.
    pub fn push_mic(&self, samples: &[i16]) -> Option<Notice> {
        let mut notice = None;
        let mut mic = self.mic.lock();
        mic.pending.extend_from_slice(samples);
        let pending = std::mem::take(&mut mic.pending);
        let (frames, rest) = pending.as_chunks::<FRAME>();
        for frame in frames {
            notice = self.mic_frame(&mut mic, frame).or(notice);
        }
        mic.pending = rest.to_vec();
        notice
    }

    fn mic_frame(&self, mic: &mut Microphone, frame: &[i16; FRAME]) -> Option<Notice> {
        let loud = mic.gate.process(frame);
        mic.level_db = mic.gate.level_db();
        mic.heard_at = Some(Instant::now());
        let client = self.client()?;
        let limit = Duration::from_secs(mic.settings.tap_limit_s.into());
        if mic.tapped_at.is_some_and(|at| at.elapsed() >= limit) {
            mic.release();
            self.end_talk(mic);
            return Some(Notice::TalkTimedOut);
        }
        let by_voice = mic.settings.mode == TalkMode::Voice;
        let talk = mic.active() && !mic.silenced() && (loud || !by_voice);
        if !talk {
            if by_voice {
                mic.preroll.push_back(*frame);
                if mic.preroll.len() > PREROLL_FRAMES {
                    mic.preroll.pop_front();
                }
            }
            return self.end_talk(mic).then_some(Notice::TalkStopped);
        }
        let started = !mic.on_air;
        for early in std::mem::take(&mut mic.preroll) {
            self.transmit(mic, &client, &early, false);
        }
        self.transmit(mic, &client, frame, false);
        started.then_some(Notice::TalkStarted)
    }

    /// Sends the end marker. Returns false when nothing was being sent.
    fn end_talk(&self, mic: &mut Microphone) -> bool {
        mic.preroll.clear();
        if !mic.on_air {
            return false;
        }
        if let Some(client) = self.client() {
            self.transmit(mic, &client, &[0; FRAME], true);
        }
        mic.on_air = false;
        if let Some(encoder) = &mut mic.encoder {
            let _ = encoder.reset();
        }
        true
    }

    fn transmit(&self, mic: &mut Microphone, client: &Client, frame: &[i16; FRAME], last: bool) {
        let limit = client.with_model(|m| m.max_bandwidth);
        let bitrate = max_bitrate_for(mic.settings.bitrate, wifivc_audio::FRAME_MS, limit);
        if mic.encoder.is_none() || mic.encoder_bitrate != bitrate {
            mic.encoder = Encoder::new(Profile::Voice, bitrate)
                .inspect_err(|e| tracing::error!("{e}"))
                .ok();
            mic.encoder_bitrate = bitrate;
        }
        let Some(encoder) = &mut mic.encoder else {
            return;
        };
        let frame = &amplify(frame, mic.gain);
        match encoder.encode(frame) {
            Ok(opus) => {
                mic.sequence += STEPS_PER_FRAME;
                client.send_voice(mic.sequence, &opus, last);
                mic.on_air = !last;
            }
            Err(e) => tracing::warn!("{e}"),
        }
        if self.tap_open.load(Relaxed) {
            add(&mut self.tap.lock().mine, frame);
        }
    }

    // Other people.

    /// Returns true when this person starts to talk.
    pub fn receive(&self, voice: IncomingVoice) -> bool {
        let is_music = self.music.read().contains(&voice.session);
        let talking = !voice.terminator;
        let heard = Heard {
            at: Instant::now(),
            talking,
        };
        let before = self.heard.lock().insert(voice.session, heard);
        if let Err(e) = self.mixer.lock().push(voice, is_music) {
            tracing::warn!("{e}");
        }
        *self.last_sound.lock() = Instant::now();
        self.sound_came.notify_all();
        talking && before.is_none_or(|b| !b.is_talking())
    }

    pub fn forget(&self, session: u32) {
        self.mixer.lock().remove(session);
        self.heard.lock().remove(&session);
        self.music.write().remove(&session);
    }

    pub fn set_music(&self, session: u32) {
        self.music.write().insert(session);
    }

    pub fn set_gain(&self, session: u32, gain: f32) {
        self.mixer.lock().set_gain(session, gain);
    }

    /// The sessions that send sound right now, music included.
    pub fn talking(&self) -> BTreeSet<u32> {
        let heard = self.heard.lock();
        let mut talking: BTreeSet<u32> = heard
            .iter()
            .filter(|(_, h)| h.is_talking())
            .map(|(session, _)| *session)
            .collect();
        drop(heard);
        if self.mic.lock().on_air
            && let Some(client) = self.client()
        {
            talking.insert(client.session());
        }
        talking
    }

    /// True while a person speaks, not a DJ. Makes the music quieter.
    pub fn someone_talks(&self) -> bool {
        if self.mic.lock().on_air {
            return true;
        }
        let music = self.music.read();
        let heard = self.heard.lock();
        heard
            .iter()
            .any(|(session, h)| h.is_talking() && !music.contains(session))
    }

    /// The next 10 ms for the speaker, or nothing when the speaker may rest.
    pub fn pull(&self) -> Option<[i16; TICK]> {
        let mixed = self.mixer.lock().mix();
        if self.tap_open.load(Relaxed) && mixed.voices.iter().any(|s| *s != 0) {
            add(&mut self.tap.lock().voices, &mixed.voices);
        }
        let mut last_sound = self.last_sound.lock();
        if mixed.audible {
            *last_sound = Instant::now();
        }
        (last_sound.elapsed() < SPEAKER_RESTS).then_some(mixed.speaker)
    }

    /// Sleeps until somebody sends sound. Returns false after `limit`.
    pub fn wait_for_sound(&self, limit: Duration) -> bool {
        let mut last_sound = self.last_sound.lock();
        if last_sound.elapsed() < SPEAKER_RESTS {
            return true;
        }
        !self.sound_came.wait_for(&mut last_sound, limit).timed_out()
    }

    // Browser listeners.

    pub fn open_tap(&self, open: bool) {
        if self.tap_open.swap(open, Relaxed) != open {
            *self.tap.lock() = Tap::default();
        }
    }

    /// 20 ms of all voices and my own, or nothing while it is quiet.
    pub fn take_tap(&self) -> Option<[i16; FRAME]> {
        let mut tap = self.tap.lock();
        let Tap { voices, mine } = &mut *tap;
        let mut frame = None;
        for source in [voices, mine] {
            // Half a frame waits for its other half.
            if source.len() >= FRAME {
                let mixed = frame.get_or_insert([0i16; FRAME]);
                for (to, from) in mixed.iter_mut().zip(source.drain(..FRAME)) {
                    *to = to.saturating_add(from);
                }
            }
        }
        frame
    }
}

fn add(ring: &mut VecDeque<i16>, sound: &[i16]) {
    ring.extend(sound);
    let extra = ring.len().saturating_sub(TAP_LIMIT);
    ring.drain(..extra);
}

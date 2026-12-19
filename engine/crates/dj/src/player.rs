//! Turns the queue into a steady stream of voice packets.

use std::collections::VecDeque;
use std::path::PathBuf;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering::Relaxed};
use std::sync::mpsc::{self, Receiver, RecvTimeoutError, SyncSender, TryRecvError};
use std::thread;
use std::time::{Duration, Instant};

use parking_lot::Mutex;
use serde::{Deserialize, Serialize};
use wifivc_audio::{
    DuckSettings, Ducker, Encoder, FRAME, FRAME_MS, Profile, STEPS_PER_FRAME, to_i16,
};
use wifivc_common::model::{Player, PlayerStatus, QueueItem, Repeat, Track};
use wifivc_common::store;

use crate::library::Library;
use crate::queue::{Queue, votes_needed};
use crate::song::{Song, SongError};

const FRAME_TIME: Duration = Duration::from_millis(FRAME_MS as u64);
/// Blocks of sound that wait between decoding and sending, about one second.
const READ_AHEAD: usize = 50;
/// When sending falls this far behind, skip ahead instead of rushing.
const MAX_BEHIND: Duration = Duration::from_millis(200);
/// Captured sound waits this long before it is sent, to bridge small gaps.
const CAPTURE_PRIME: usize = FRAME * 4;
const CAPTURE_LIMIT: usize = FRAME * 25;
/// After this much silence from the captured app we stop sending.
const CAPTURE_SILENT_FRAMES: u32 = 50;
/// "Previous" restarts the song when it has played longer than this.
const RESTART_AFTER_MS: u64 = 3000;
const SNAPSHOT_EVERY: Duration = Duration::from_secs(5);

/// Where the music goes, and what the DJ needs to know about the channel.
pub trait DjOutput: Send + Sync + 'static {
    fn send(&self, sequence: u64, opus: &[u8], terminator: bool);
    /// The same sound before encoding, for browser listeners.
    fn music(&self, frame: &[f32; FRAME]);
    /// True while a person speaks in the channel.
    fn someone_talks(&self) -> bool;
    fn changed(&self, snapshot: DjSnapshot);
    fn failed(&self, track: &Track, error: &SongError);
}

#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct DjSettings {
    pub bitrate: u32,
    pub duck: bool,
    /// Percent of the normal level while people talk.
    pub duck_percent: u8,
}

impl Default for DjSettings {
    fn default() -> Self {
        Self {
            bitrate: 96_000,
            duck: true,
            duck_percent: 25,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DjSnapshot {
    pub player: Player,
    pub queue: Vec<QueueItem>,
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct DjStats {
    pub bitrate: u32,
    /// Frames that were not ready in time.
    pub missed_frames: u32,
    /// Percent of one processor core.
    pub load_percent: u32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, thiserror::Error)]
pub enum DjError {
    #[error("no such song")]
    NotFound,
    #[error("the queue is full")]
    QueueFull,
}

enum Command {
    Play,
    Pause,
    Next,
    Previous,
    Seek(u64),
    Capture(bool),
    /// The queue or a setting changed.
    Refresh,
    Stop,
}

#[derive(Serialize, Deserialize)]
#[serde(default)]
struct Saved {
    queue: Queue,
    volume: u8,
}

impl Default for Saved {
    fn default() -> Self {
        Self {
            queue: Queue::default(),
            volume: 80,
        }
    }
}

struct Shared {
    library: Arc<Library>,
    output: Arc<dyn DjOutput>,
    file: PathBuf,
    saved: Mutex<Saved>,
    settings: Mutex<DjSettings>,
    /// People who may vote.
    people: Mutex<Vec<String>>,
    captured: Mutex<VecDeque<f32>>,
    capturing: AtomicBool,
    bitrate: AtomicU32,
    missed: AtomicU32,
    load: AtomicU32,
    last: Mutex<DjSnapshot>,
}

/// The DJ. All methods return at once; the work happens on its own thread.
pub struct Dj {
    shared: Arc<Shared>,
    commands: mpsc::Sender<Command>,
    thread: Mutex<Option<thread::JoinHandle<()>>>,
}

impl Dj {
    pub fn start(
        library: Arc<Library>,
        output: Arc<dyn DjOutput>,
        file: PathBuf,
        settings: DjSettings,
    ) -> std::io::Result<Self> {
        let saved: Saved = store::load(&file);
        let shared = Arc::new(Shared {
            library,
            output,
            file,
            last: Mutex::new(DjSnapshot {
                player: Player::default(),
                queue: vec![],
            }),
            saved: Mutex::new(saved),
            settings: Mutex::new(settings),
            people: Mutex::default(),
            captured: Mutex::default(),
            capturing: AtomicBool::new(false),
            bitrate: AtomicU32::new(settings.bitrate),
            missed: AtomicU32::new(0),
            load: AtomicU32::new(0),
        });
        let (commands, receiver) = mpsc::channel();
        let worker = Worker::new(shared.clone(), receiver);
        let thread = thread::Builder::new()
            .name("dj".into())
            .spawn(move || worker.run())?;
        Ok(Self {
            shared,
            commands,
            thread: Mutex::new(Some(thread)),
        })
    }

    pub fn play(&self) {
        self.send(Command::Play);
    }

    pub fn pause(&self) {
        self.send(Command::Pause);
    }

    pub fn next(&self) {
        self.send(Command::Next);
    }

    pub fn previous(&self) {
        self.send(Command::Previous);
    }

    pub fn seek(&self, position_ms: u64) {
        self.send(Command::Seek(position_ms));
    }

    pub fn set_volume(&self, percent: u8) {
        self.change(|s| s.volume = percent.min(100));
    }

    pub fn set_mode(&self, shuffle: Option<bool>, repeat: Option<Repeat>) {
        self.change(|s| {
            if let Some(shuffle) = shuffle {
                s.queue.set_shuffle(shuffle);
            }
            if let Some(repeat) = repeat {
                s.queue.repeat = repeat;
            }
        });
    }

    pub fn set_settings(&self, settings: DjSettings) {
        *self.shared.settings.lock() = settings;
        self.send(Command::Refresh);
    }

    /// The highest bitrate the voice server allows for music.
    pub fn set_bitrate(&self, bitrate: u32) {
        self.shared.bitrate.store(bitrate, Relaxed);
    }

    pub fn add(&self, track_id: &str, by: &str, by_id: &str) -> Result<QueueItem, DjError> {
        let track = self.shared.library.get(track_id).ok_or(DjError::NotFound)?;
        self.change(|s| s.queue.add(track, by, by_id))
            .ok_or(DjError::QueueFull)
    }

    pub fn queue_item(&self, id: u64) -> Option<QueueItem> {
        self.shared.saved.lock().queue.find(id).cloned()
    }

    pub fn remove(&self, id: u64) -> bool {
        self.change(|s| s.queue.remove(id))
    }

    pub fn move_to(&self, id: u64, to: usize) -> bool {
        self.change(|s| s.queue.move_to(id, to))
    }

    pub fn clear(&self) {
        self.change(|s| s.queue.clear());
    }

    /// Tells the DJ who is here, so it can count votes.
    pub fn set_people(&self, people: Vec<String>) {
        if *self.shared.people.lock() == people {
            return;
        }
        self.change(|s| s.queue.keep_votes(|v| people.iter().any(|p| p == v)));
        *self.shared.people.lock() = people;
        self.send(Command::Refresh);
    }

    /// Adds or takes back a vote to skip. Only people who are here may vote.
    pub fn vote_skip(&self, voter: &str) {
        let count = {
            let people = self.shared.people.lock();
            if !people.iter().any(|p| p == voter) {
                return;
            }
            people.len()
        };
        if self.change(|s| s.queue.vote(voter, count)) {
            self.next();
        }
    }

    /// Sends the sound of `push_capture` instead of the queue.
    pub fn set_capture(&self, on: bool) {
        self.shared.captured.lock().clear();
        self.shared.capturing.store(on, Relaxed);
        self.send(Command::Capture(on));
    }

    /// Mono sound at 48 kHz from another app.
    pub fn push_capture(&self, samples: impl Iterator<Item = f32>) {
        if !self.shared.capturing.load(Relaxed) {
            return;
        }
        let mut captured = self.shared.captured.lock();
        captured.extend(samples);
        let extra = captured.len().saturating_sub(CAPTURE_LIMIT);
        captured.drain(..extra);
    }

    pub fn snapshot(&self) -> DjSnapshot {
        self.shared.last.lock().clone()
    }

    pub fn stats(&self) -> DjStats {
        DjStats {
            bitrate: self.shared.bitrate.load(Relaxed),
            missed_frames: self.shared.missed.load(Relaxed),
            load_percent: self.shared.load.load(Relaxed),
        }
    }

    /// Ends the music for good, also when somebody still holds this DJ.
    pub fn stop(&self) {
        self.send(Command::Stop);
        // The output may hold the last owner of this DJ, so the worker itself
        // can end up here. It must not wait for itself.
        let thread = self.thread.lock().take();
        if let Some(thread) = thread
            && thread.thread().id() != thread::current().id()
        {
            let _ = thread.join();
        }
    }

    fn change<T>(&self, change: impl FnOnce(&mut Saved) -> T) -> T {
        let result = change(&mut self.shared.saved.lock());
        self.send(Command::Refresh);
        result
    }

    fn send(&self, command: Command) {
        // Fails only while the DJ is stopping.
        let _ = self.commands.send(command);
    }
}

impl Drop for Dj {
    fn drop(&mut self) {
        self.stop();
    }
}

enum Block {
    Sound(Vec<f32>),
    End,
    Failed(SongError),
}

/// A song that is being decoded on its own thread.
struct Reader {
    blocks: Receiver<Block>,
    sound: VecDeque<f32>,
    ended: bool,
    start_ms: u64,
    played: u64,
}

impl Reader {
    fn start(library: &Arc<Library>, track_id: &str, start_ms: u64) -> std::io::Result<Self> {
        let (sender, blocks) = mpsc::sync_channel(READ_AHEAD);
        let (library, track_id) = (library.clone(), track_id.to_string());
        thread::Builder::new()
            .name("dj-reader".into())
            .spawn(move || {
                let last = match read_song(&library, &track_id, start_ms, &sender) {
                    Ok(()) => Block::End,
                    Err(e) => Block::Failed(e),
                };
                // Fails when the player no longer wants this song.
                let _ = sender.send(last);
            })?;
        Ok(Self {
            blocks,
            sound: VecDeque::new(),
            ended: false,
            start_ms,
            played: 0,
        })
    }

    /// Returns `None` when the sound is not ready yet.
    fn frame(&mut self) -> Result<Option<[f32; FRAME]>, SongError> {
        while self.sound.len() < FRAME && !self.ended {
            match self.blocks.try_recv() {
                Ok(Block::Sound(block)) => self.sound.extend(block),
                Ok(Block::End) | Err(TryRecvError::Disconnected) => self.ended = true,
                Ok(Block::Failed(e)) => return Err(e),
                Err(TryRecvError::Empty) => return Ok(None),
            }
        }
        let mut frame = [0.0; FRAME];
        for (to, from) in frame
            .iter_mut()
            .zip(self.sound.drain(..FRAME.min(self.sound.len())))
        {
            *to = from;
        }
        self.played += FRAME as u64;
        Ok(Some(frame))
    }

    fn finished(&self) -> bool {
        self.ended && self.sound.is_empty()
    }

    fn position_ms(&self) -> u64 {
        self.start_ms + self.played / 48
    }
}

fn read_song(
    library: &Library,
    track_id: &str,
    start_ms: u64,
    sender: &SyncSender<Block>,
) -> Result<(), SongError> {
    let (file, name) = library.open(track_id)?;
    let mut song = Song::open(file, &name, start_ms)?;
    loop {
        let mut block = Vec::with_capacity(FRAME * 2);
        while block.len() < FRAME {
            if !song.read(&mut block)? {
                let _ = sender.send(Block::Sound(block));
                return Ok(());
            }
        }
        if sender.send(Block::Sound(block)).is_err() {
            return Ok(());
        }
    }
}

struct Worker {
    shared: Arc<Shared>,
    commands: Receiver<Command>,
    encoder: Option<Encoder>,
    encoder_bitrate: u32,
    ducker: Ducker,
    reader: Option<Reader>,
    status: PlayerStatus,
    sequence: u64,
    /// We have sent sound since the last end marker.
    on_air: bool,
    volume: f32,
    silent_frames: u32,
    failures: usize,
    last_snapshot: Instant,
}

impl Worker {
    fn new(shared: Arc<Shared>, commands: Receiver<Command>) -> Self {
        Self {
            shared,
            commands,
            encoder: None,
            encoder_bitrate: 0,
            ducker: Ducker::new(DuckSettings::default()),
            reader: None,
            status: PlayerStatus::Idle,
            sequence: 0,
            on_air: false,
            volume: 0.0,
            silent_frames: 0,
            failures: 0,
            last_snapshot: Instant::now(),
        }
    }

    fn run(mut self) {
        self.apply_settings();
        self.publish();
        let mut next_frame = Instant::now();
        let mut busy = Duration::ZERO;
        let mut measured = Instant::now();
        loop {
            let active = matches!(self.status, PlayerStatus::Playing | PlayerStatus::Capturing);
            let wait = if active {
                next_frame.saturating_duration_since(Instant::now())
            } else {
                Duration::from_secs(3600)
            };
            match self.commands.recv_timeout(wait) {
                Ok(Command::Stop) | Err(RecvTimeoutError::Disconnected) => break,
                Ok(command) => {
                    let was_active = active;
                    self.handle(command);
                    if !was_active {
                        next_frame = Instant::now();
                        measured = next_frame;
                        busy = Duration::ZERO;
                    }
                    continue;
                }
                Err(RecvTimeoutError::Timeout) => {}
            }
            if !active {
                continue;
            }
            let begin = Instant::now();
            self.step();
            busy += begin.elapsed();
            next_frame += FRAME_TIME;
            if begin.saturating_duration_since(next_frame) > MAX_BEHIND {
                next_frame = begin;
            }
            let period = measured.elapsed();
            if period > Duration::from_secs(2) {
                let percent = busy.as_secs_f32() / period.as_secs_f32() * 100.0;
                self.shared.load.store(percent.round() as u32, Relaxed);
                (busy, measured) = (Duration::ZERO, Instant::now());
            }
            if self.last_snapshot.elapsed() > SNAPSHOT_EVERY {
                self.publish();
            }
        }
        self.go_off_air(None);
        self.save();
    }

    fn handle(&mut self, command: Command) {
        match command {
            Command::Play => {
                if self.status == PlayerStatus::Capturing {
                    return;
                }
                self.failures = 0;
                if self.shared.saved.lock().queue.current.is_none() {
                    self.advance(false);
                } else {
                    if self.reader.is_none() {
                        self.open(0);
                    }
                    self.status = PlayerStatus::Playing;
                }
            }
            Command::Pause => {
                if self.status == PlayerStatus::Playing {
                    let last = self.reader.as_mut().and_then(|r| r.frame().ok().flatten());
                    self.go_off_air(last);
                    self.status = PlayerStatus::Paused;
                }
            }
            Command::Next => {
                if self.status != PlayerStatus::Capturing {
                    self.failures = 0;
                    self.advance(false);
                }
            }
            Command::Previous => {
                if self.status != PlayerStatus::Capturing {
                    let position = self.reader.as_ref().map_or(0, Reader::position_ms);
                    if position <= RESTART_AFTER_MS {
                        self.shared.saved.lock().queue.back();
                    }
                    self.reopen(0);
                }
            }
            Command::Seek(ms) => {
                if self.status != PlayerStatus::Capturing {
                    self.reopen(ms);
                }
            }
            Command::Capture(on) => {
                self.go_off_air(None);
                self.silent_frames = 0;
                self.status = match (on, self.reader.is_some()) {
                    (true, _) => PlayerStatus::Capturing,
                    (false, true) => PlayerStatus::Paused,
                    (false, false) => PlayerStatus::Idle,
                };
            }
            Command::Refresh => self.apply_settings(),
            Command::Stop => return,
        }
        self.publish();
        self.save();
    }

    /// Sends one 20 ms frame.
    fn step(&mut self) {
        if self.status == PlayerStatus::Capturing {
            return self.step_capture();
        }
        let Some(reader) = &mut self.reader else {
            return self.advance(true);
        };
        match reader.frame() {
            Ok(Some(frame)) => {
                let finished = reader.finished();
                self.failures = 0;
                self.transmit(frame);
                if finished {
                    self.advance(true);
                }
            }
            Ok(None) => {
                // Right after opening a file this is normal.
                if reader.played > 0 {
                    self.shared.missed.fetch_add(1, Relaxed);
                }
            }
            Err(e) => {
                let current = self.shared.saved.lock().queue.current.clone();
                if let Some(item) = current {
                    self.shared.output.failed(&item.track, &e);
                }
                self.failures += 1;
                let waiting = self.shared.saved.lock().queue.upcoming.len();
                if self.failures > waiting {
                    // Nothing in the queue can be played. Do not spin.
                    self.reader = None;
                    self.go_off_air(None);
                    self.shared.saved.lock().queue.current = None;
                    self.status = PlayerStatus::Idle;
                    self.publish();
                    self.save();
                } else {
                    self.advance(false);
                }
            }
        }
    }

    fn step_capture(&mut self) {
        let frame = {
            let mut captured = self.shared.captured.lock();
            let needed = if self.on_air { FRAME } else { CAPTURE_PRIME };
            if captured.len() < needed {
                None
            } else {
                let mut frame = [0.0; FRAME];
                for (to, from) in frame.iter_mut().zip(captured.drain(..FRAME)) {
                    *to = from;
                }
                Some(frame)
            }
        };
        let silent = frame.is_none_or(|f| f.iter().all(|s| s.abs() < 1e-4));
        self.silent_frames = if silent { self.silent_frames + 1 } else { 0 };
        if self.silent_frames >= CAPTURE_SILENT_FRAMES {
            // The other app is paused: leave the air to voices.
            return self.go_off_air(None);
        }
        match frame {
            Some(frame) => self.transmit(frame),
            None if self.on_air => {
                self.shared.missed.fetch_add(1, Relaxed);
                self.transmit([0.0; FRAME]);
            }
            None => {}
        }
    }

    fn transmit(&mut self, mut frame: [f32; FRAME]) {
        let target = volume_to_gain(self.shared.saved.lock().volume);
        let from = if self.on_air { self.volume } else { 0.0 };
        ramp(&mut frame, from, target);
        self.volume = target;
        let talking = self.shared.output.someone_talks();
        self.ducker.process(&mut frame, FRAME_MS as f32, talking);
        self.send(&frame, false);
    }

    /// Fades out and sends the end marker, so nobody hears a click or waits for
    /// more sound.
    fn go_off_air(&mut self, last: Option<[f32; FRAME]>) {
        if !self.on_air {
            return;
        }
        let mut frame = last.unwrap_or([0.0; FRAME]);
        ramp(&mut frame, self.volume * self.ducker.gain(), 0.0);
        self.send(&frame, true);
    }

    fn send(&mut self, frame: &[f32; FRAME], terminator: bool) {
        self.shared.output.music(frame);
        let bitrate = self.shared.bitrate.load(Relaxed);
        if self.encoder.is_none() || bitrate != self.encoder_bitrate {
            self.encoder = Encoder::new(Profile::Music, bitrate)
                .inspect_err(|e| tracing::error!("{e}"))
                .ok();
            self.encoder_bitrate = bitrate;
        }
        let Some(encoder) = &mut self.encoder else {
            return;
        };
        match encoder.encode(&frame.map(to_i16)) {
            Ok(opus) => {
                self.sequence += STEPS_PER_FRAME;
                self.shared.output.send(self.sequence, &opus, terminator);
                self.on_air = !terminator;
            }
            Err(e) => tracing::warn!("{e}"),
        }
    }

    fn advance(&mut self, finished: bool) {
        let has_next = self.shared.saved.lock().queue.advance(finished).is_some();
        self.reader = None;
        if has_next {
            self.open(0);
            self.status = PlayerStatus::Playing;
        } else {
            self.go_off_air(None);
            self.status = PlayerStatus::Idle;
        }
        self.publish();
        self.save();
    }

    /// Jumps inside the current song without changing play or pause.
    fn reopen(&mut self, ms: u64) {
        self.go_off_air(None);
        self.open(ms);
    }

    fn open(&mut self, ms: u64) {
        self.reader = None;
        let Some(item) = self.shared.saved.lock().queue.current.clone() else {
            return;
        };
        let length = item.track.duration_ms;
        let ms = if length > 0 {
            ms.min(length.saturating_sub(500))
        } else {
            ms
        };
        match Reader::start(&self.shared.library, &item.track.id, ms) {
            Ok(reader) => self.reader = Some(reader),
            Err(e) => self.shared.output.failed(&item.track, &e.into()),
        }
    }

    fn apply_settings(&mut self) {
        let s = *self.shared.settings.lock();
        self.ducker.set(DuckSettings {
            enabled: s.duck,
            depth: f32::from(s.duck_percent) / 100.0,
        });
    }

    fn publish(&mut self) {
        self.last_snapshot = Instant::now();
        let people = self.shared.people.lock().len();
        let snapshot = {
            let saved = self.shared.saved.lock();
            DjSnapshot {
                player: Player {
                    status: self.status,
                    item: saved.queue.current.clone(),
                    position_ms: self.reader.as_ref().map_or(0, Reader::position_ms),
                    volume: saved.volume,
                    shuffle: saved.queue.shuffle,
                    repeat: saved.queue.repeat,
                    skip_votes: saved.queue.vote_count() as u32,
                    skip_votes_needed: votes_needed(people) as u32,
                },
                queue: saved.queue.upcoming.clone(),
            }
        };
        *self.shared.last.lock() = snapshot.clone();
        self.shared.output.changed(snapshot);
    }

    fn save(&self) {
        if let Err(e) = store::save(&self.shared.file, &*self.shared.saved.lock()) {
            tracing::warn!("cannot save the queue: {e}");
        }
    }
}

/// Ears hear loudness in steps, so the slider is a curve: 50% sounds half as loud.
fn volume_to_gain(percent: u8) -> f32 {
    (f32::from(percent) / 100.0).powi(2)
}

fn ramp(frame: &mut [f32; FRAME], from: f32, to: f32) {
    for (i, s) in frame.iter_mut().enumerate() {
        *s *= from + (to - from) * i as f32 / FRAME as f32;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::library::tests::{PathOpener, found};
    use crate::song::tests::write_tone;
    use std::path::Path;

    #[derive(Default)]
    struct FakeChannel {
        packets: Mutex<Vec<(Instant, u64, bool)>>,
        levels: Mutex<Vec<(Instant, f32)>>,
        talking: AtomicBool,
        failed: Mutex<Vec<String>>,
    }

    impl DjOutput for FakeChannel {
        fn send(&self, sequence: u64, _opus: &[u8], terminator: bool) {
            self.packets
                .lock()
                .push((Instant::now(), sequence, terminator));
        }
        fn music(&self, frame: &[f32; FRAME]) {
            let level = (frame.iter().map(|s| s * s).sum::<f32>() / FRAME as f32).sqrt();
            self.levels.lock().push((Instant::now(), level));
        }
        fn someone_talks(&self) -> bool {
            self.talking.load(Relaxed)
        }
        fn changed(&self, _: DjSnapshot) {}
        fn failed(&self, track: &Track, _: &SongError) {
            self.failed.lock().push(track.title.clone());
        }
    }

    struct Setup {
        dj: Dj,
        channel: Arc<FakeChannel>,
        library: Arc<Library>,
        folder: tempfile::TempDir,
    }

    fn setup(songs: &[(&str, f32)]) -> Setup {
        let folder = tempfile::tempdir().unwrap();
        let library = Arc::new(Library::load(
            folder.path().join("library.json"),
            Arc::new(PathOpener::default()),
        ));
        let files = songs
            .iter()
            .map(|(name, seconds)| {
                found(&write_tone(
                    folder.path(),
                    &format!("{name}.wav"),
                    44_100,
                    *seconds,
                    440.0,
                ))
            })
            .collect();
        library.scan(files, |_| {});
        let channel = Arc::new(FakeChannel::default());
        let dj = start(&library, &channel, folder.path());
        dj.set_volume(100);
        Setup {
            dj,
            channel,
            library,
            folder,
        }
    }

    fn start(library: &Arc<Library>, channel: &Arc<FakeChannel>, folder: &Path) -> Dj {
        let file = folder.join("queue.json");
        Dj::start(
            library.clone(),
            channel.clone(),
            file,
            DjSettings::default(),
        )
        .unwrap()
    }

    impl Setup {
        fn add(&self, title: &str) -> QueueItem {
            let id = self.library.search(title, 0).tracks[0].id.clone();
            self.dj.add(&id, "Mina", "w:1").unwrap()
        }

        fn wait(&self, what: &str, test: impl Fn(&Self) -> bool) {
            let end = Instant::now() + Duration::from_secs(5);
            while !test(self) {
                assert!(Instant::now() < end, "timed out: {what}");
                thread::sleep(Duration::from_millis(5));
            }
        }

        fn status(&self) -> PlayerStatus {
            self.dj.snapshot().player.status
        }

        fn now(&self) -> Option<String> {
            self.dj.snapshot().player.item.map(|i| i.track.title)
        }
    }

    #[test]
    fn a_stopped_dj_is_silent_although_somebody_holds_it() {
        let s = setup(&[("one", 5.0)]);
        s.add("one");
        s.dj.play();
        s.wait("music", |s| s.channel.packets.lock().len() > 5);
        s.dj.stop();
        let sent = s.channel.packets.lock().len();
        s.dj.play();
        thread::sleep(Duration::from_millis(100));
        assert_eq!(s.channel.packets.lock().len(), sent);
    }

    #[test]
    fn sends_a_steady_stream_and_an_end_marker() {
        let s = setup(&[("one", 1.0)]);
        s.add("one");
        let begin = Instant::now();
        s.dj.play();
        s.wait("the song ends", |s| {
            s.channel.packets.lock().last().is_some_and(|p| p.2)
        });
        let took = begin.elapsed();
        let packets = s.channel.packets.lock();
        assert!(
            (50..=53).contains(&packets.len()),
            "{} packets for one second",
            packets.len()
        );
        assert!(
            took.abs_diff(Duration::from_secs(1)) < Duration::from_millis(300),
            "{took:?}"
        );
        assert!(
            packets
                .windows(2)
                .all(|w| w[1].1 == w[0].1 + STEPS_PER_FRAME)
        );
        assert_eq!(packets.iter().filter(|p| p.2).count(), 1);
        drop(packets);
        s.wait("idle", |s| s.status() == PlayerStatus::Idle);
    }

    #[test]
    fn pause_seek_next_and_previous() {
        let s = setup(&[("one", 30.0), ("two", 30.0)]);
        s.add("one");
        s.add("two");
        s.dj.play();
        s.wait("sound", |s| s.channel.packets.lock().len() > 5);
        s.dj.pause();
        s.wait("paused", |s| s.status() == PlayerStatus::Paused);
        assert!(
            s.channel.packets.lock().last().unwrap().2,
            "pause sends the end marker"
        );
        let count = s.channel.packets.lock().len();
        thread::sleep(Duration::from_millis(100));
        assert_eq!(s.channel.packets.lock().len(), count, "silent while paused");

        s.dj.seek(20_000);
        s.wait("moved", |s| s.dj.snapshot().player.position_ms == 20_000);
        s.dj.play();
        s.wait("sound again", |s| {
            s.channel.packets.lock().len() > count + 5
        });
        s.dj.previous();
        s.wait("restarted", |s| s.dj.snapshot().player.position_ms == 0);
        assert_eq!(s.now().as_deref(), Some("one"));
        s.dj.next();
        s.wait("second song", |s| s.now().as_deref() == Some("two"));
        s.dj.previous();
        s.wait("first song", |s| s.now().as_deref() == Some("one"));
    }

    #[test]
    fn music_gets_quiet_while_people_talk() {
        let s = setup(&[("one", 30.0)]);
        s.add("one");
        s.dj.play();
        s.wait("sound", |s| s.channel.levels.lock().len() > 25);
        let level = |s: &Setup| s.channel.levels.lock().last().unwrap().1;
        let full = level(&s);
        s.channel.talking.store(true, Relaxed);
        thread::sleep(Duration::from_millis(250));
        let ratio = level(&s) / full;
        assert!((0.2..=0.3).contains(&ratio), "{ratio} of the normal level");
        s.channel.talking.store(false, Relaxed);
        thread::sleep(Duration::from_millis(2300));
        assert!(level(&s) / full > 0.95, "back to normal");
    }

    #[test]
    fn broken_songs_are_skipped_without_spinning() {
        let s = setup(&[("bad", 1.0), ("good", 30.0)]);
        s.add("bad");
        s.add("good");
        std::fs::remove_file(s.folder.path().join("bad.wav")).unwrap();
        s.dj.play();
        s.wait("the good song", |s| s.channel.packets.lock().len() > 5);
        assert_eq!(*s.channel.failed.lock(), ["bad"]);
        assert_eq!(s.now().as_deref(), Some("good"));

        s.dj.pause();
        s.dj.set_mode(None, Some(Repeat::All));
        s.dj.clear();
        std::fs::remove_file(s.folder.path().join("good.wav")).ok();
        s.add("bad");
        s.dj.next();
        s.wait("gives up", |s| s.status() == PlayerStatus::Idle);
        assert!(
            s.channel.failed.lock().len() < 6,
            "{:?}",
            s.channel.failed.lock()
        );
    }

    #[test]
    fn capture_replaces_the_queue_and_stops_in_silence() {
        let s = setup(&[]);
        s.dj.set_capture(true);
        s.wait("capturing", |s| s.status() == PlayerStatus::Capturing);
        for _ in 0..20 {
            s.dj.push_capture((0..FRAME).map(|i| if i % 100 < 50 { 0.3 } else { -0.3 }));
            thread::sleep(FRAME_TIME);
        }
        assert!(s.channel.packets.lock().len() > 10);
        s.wait("off the air", |s| {
            s.channel.packets.lock().last().unwrap().2
        });
        s.dj.set_capture(false);
        s.wait("idle", |s| s.status() == PlayerStatus::Idle);
    }

    #[test]
    fn votes_skip_and_the_queue_survives_a_restart() {
        let s = setup(&[("one", 30.0), ("two", 30.0), ("three", 30.0)]);
        for song in ["one", "two", "three"] {
            s.add(song);
        }
        s.dj.set_people(vec!["a".into(), "b".into(), "c".into()]);
        s.dj.play();
        s.wait("first", |s| s.now().as_deref() == Some("one"));
        for stranger in ["x", "y", "z"] {
            s.dj.vote_skip(stranger);
        }
        s.dj.vote_skip("a");
        s.wait("one vote", |s| s.dj.snapshot().player.skip_votes == 1);
        assert_eq!(s.dj.snapshot().player.skip_votes_needed, 2);
        s.dj.vote_skip("b");
        s.wait("second", |s| s.now().as_deref() == Some("two"));
        s.dj.set_volume(40);

        let Setup {
            dj,
            channel,
            library,
            folder,
        } = s;
        drop(dj);
        let dj = start(&library, &channel, folder.path());
        let again = Setup {
            dj,
            channel,
            library,
            folder,
        };
        again.wait("restored", |s| s.now().as_deref() == Some("two"));
        let snapshot = again.dj.snapshot();
        assert_eq!(snapshot.queue.len(), 1);
        assert_eq!(snapshot.player.volume, 40);
        assert_eq!(snapshot.player.status, PlayerStatus::Idle);
    }
}

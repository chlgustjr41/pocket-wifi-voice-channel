//! Turns the uneven packet arrivals of one talker into smooth sound.

use std::collections::{BTreeMap, VecDeque};

use opus::{Channels, Decoder};
use wifivc_mumble::IncomingVoice;

use crate::{CodecError, SAMPLE_RATE, TICK};

const TICK_MS: u32 = 10;
/// The longest Opus packet is 120 ms.
const MAX_PACKET_SAMPLES: usize = 5760;
const MIN_TARGET_MS: u32 = 40;
const MAX_TARGET_MS: u32 = 240;
/// After this much invented sound the talker counts as gone.
const MAX_CONCEAL_MS: u32 = 120;
/// A jump this far (in 10 ms steps) means the talker started over.
const RESET_JUMP: u64 = 300;
/// Never hold more than this, whatever arrives.
const MAX_HELD_MS: u32 = 1000;
/// (spare delay in ms, ticks to watch before removing one packet). The further
/// behind, the faster we catch up.
const CATCH_UP: [(u32, u32); 3] = [(120, 10), (60, 40), (20, 150)];

struct Packet {
    opus: Vec<u8>,
    terminator: bool,
    steps: u64,
}

pub struct JitterBuffer {
    decoder: Decoder,
    packets: BTreeMap<u64, Packet>,
    /// Decoded sound that waits for the next ticks.
    ready: VecDeque<i16>,
    next: u64,
    last_steps: u64,
    playing: bool,
    ending: bool,
    /// Ticks since the first packet of a sentence arrived.
    waited: u32,
    concealed_ms: u32,
    target_ms: u32,
    had_underrun: bool,
    window_ticks: u32,
    window_min_ms: u32,
}

impl JitterBuffer {
    /// `target_ms` is the starting delay. It adapts to the link.
    pub fn new(target_ms: u32) -> Result<Self, CodecError> {
        Ok(Self {
            decoder: Decoder::new(SAMPLE_RATE, Channels::Mono)?,
            packets: BTreeMap::new(),
            ready: VecDeque::with_capacity(MAX_PACKET_SAMPLES),
            next: 0,
            last_steps: 2,
            playing: false,
            ending: false,
            waited: 0,
            concealed_ms: 0,
            target_ms: target_ms.clamp(MIN_TARGET_MS, MAX_TARGET_MS),
            had_underrun: false,
            window_ticks: 0,
            window_min_ms: u32::MAX,
        })
    }

    pub fn push(&mut self, voice: IncomingVoice) {
        // Every packet counts as at least one step. Otherwise packets without
        // length would escape the limits below. Mumble never sends less than
        // 10 ms, so anything else is damage or an attack.
        let steps = if voice.opus.is_empty() {
            1
        } else {
            match self.decoder.get_nb_samples(&voice.opus) {
                Ok(samples) if samples >= TICK && samples % TICK == 0 => (samples / TICK) as u64,
                _ => return,
            }
        };
        if self.playing {
            let jumped = voice.sequence.abs_diff(self.next) > RESET_JUMP;
            if jumped {
                self.restart();
            } else if voice.sequence < self.next {
                return; // Too late: its time has passed.
            }
        }
        let packet = Packet {
            opus: voice.opus,
            terminator: voice.terminator,
            steps,
        };
        self.packets.insert(voice.sequence, packet);
        while self.held_ms() > MAX_HELD_MS {
            self.packets.pop_first();
        }
    }

    /// Writes the next 10 ms. Returns false, with silence, when nobody talks.
    pub fn pull(&mut self, out: &mut [i16; TICK]) -> bool {
        out.fill(0);
        if !self.playing && !self.try_start() {
            return false;
        }
        while self.ready.len() < TICK {
            if !self.refill() {
                break;
            }
        }
        if self.ready.is_empty() {
            self.stop();
            return false;
        }
        for (o, s) in out
            .iter_mut()
            .zip(self.ready.drain(..TICK.min(self.ready.len())))
        {
            *o = s;
        }
        self.remove_slack();
        true
    }

    pub fn is_playing(&self) -> bool {
        self.playing
    }

    /// The delay this buffer adds right now.
    pub fn delay_ms(&self) -> u32 {
        self.held_ms() + (self.ready.len() / TICK) as u32 * TICK_MS
    }

    fn held_ms(&self) -> u32 {
        self.packets.values().map(|p| p.steps as u32).sum::<u32>() * TICK_MS
    }

    fn try_start(&mut self) -> bool {
        let Some((&first, _)) = self.packets.first_key_value() else {
            self.waited = 0;
            return false;
        };
        self.waited += 1;
        let complete = self.packets.values().any(|p| p.terminator);
        let enough =
            self.held_ms() >= self.target_ms || self.waited * TICK_MS >= self.target_ms + 20;
        if !complete && !enough {
            return false;
        }
        self.next = first;
        self.playing = true;
        self.ending = false;
        self.concealed_ms = 0;
        self.had_underrun = false;
        self.window_ticks = 0;
        self.window_min_ms = u32::MAX;
        true
    }

    /// Decodes or invents more sound. Returns false at the end of a sentence.
    fn refill(&mut self) -> bool {
        if self.ending {
            return false;
        }
        if let Some(packet) = self.packets.remove(&self.next) {
            self.next += packet.steps;
            self.concealed_ms = 0;
            self.ending = packet.terminator;
            if !packet.opus.is_empty() {
                self.last_steps = packet.steps;
                self.decode(Some(&packet.opus), packet.steps, false);
            }
            return true;
        }

        if self.concealed_ms >= MAX_CONCEAL_MS {
            return false;
        }
        self.concealed_ms += self.last_steps as u32 * TICK_MS;
        let steps = self.last_steps;
        match self.packets.first_key_value() {
            // A packet is missing but later ones are here: it was lost.
            Some((&later, packet)) => {
                let gap = later - self.next;
                if gap <= steps && !packet.opus.is_empty() {
                    // The next packet carries a spare copy of this one.
                    let spare = packet.opus.clone();
                    self.decode(Some(&spare), gap.max(1), true);
                    self.next = later;
                } else {
                    self.decode(None, steps, false);
                    self.next += steps;
                }
            }
            // Nothing is here: packets are late. Stretch the sound and keep
            // waiting, which also makes the buffer larger.
            None => {
                if !self.had_underrun {
                    self.had_underrun = true;
                    self.target_ms = (self.target_ms + 20).min(MAX_TARGET_MS);
                }
                self.decode(None, steps, false);
            }
        }
        true
    }

    /// Decodes `opus`, or invents sound when it is `None`.
    fn decode(&mut self, opus: Option<&[u8]>, steps: u64, spare: bool) {
        let mut buf = [0i16; MAX_PACKET_SAMPLES];
        // For invented and spare sound the decoder fills exactly the given space.
        let space = match (opus, spare) {
            (Some(_), false) => MAX_PACKET_SAMPLES,
            _ => (steps as usize * TICK).min(MAX_PACKET_SAMPLES),
        };
        match self
            .decoder
            .decode(opus.unwrap_or(&[]), &mut buf[..space], spare)
        {
            Ok(samples) => self.ready.extend(&buf[..samples]),
            Err(_) => self
                .ready
                .extend(std::iter::repeat_n(0, steps as usize * TICK)),
        }
    }

    /// When more sound waits than the link needs, blends two packets into one.
    fn remove_slack(&mut self) {
        self.window_ticks += 1;
        self.window_min_ms = self.window_min_ms.min(self.held_ms());
        let spare_ms = self.window_min_ms.saturating_sub(self.target_ms);
        let due = CATCH_UP
            .iter()
            .any(|(spare, ticks)| spare_ms >= *spare && self.window_ticks >= *ticks);
        let longest = CATCH_UP[CATCH_UP.len() - 1].1;
        if due || self.window_ticks >= longest {
            self.window_ticks = 0;
            self.window_min_ms = u32::MAX;
        }
        if !due {
            return;
        }
        let keep = self.ready.len();
        if !self.refill() {
            return;
        }
        let middle = self.ready.len();
        if !self.refill() {
            return;
        }
        let first: Vec<i16> = self.ready.range(keep..middle).copied().collect();
        let second: Vec<i16> = self.ready.range(middle..).copied().collect();
        self.ready.truncate(keep);
        let len = first.len().min(second.len());
        for i in 0..len {
            let mix = i as f32 / len as f32;
            let blended = f32::from(first[i]) * (1.0 - mix) + f32::from(second[i]) * mix;
            self.ready.push_back(blended as i16);
        }
        self.ready.extend(&second[len..]);
    }

    fn stop(&mut self) {
        if !self.had_underrun {
            self.target_ms = self.target_ms.saturating_sub(5).max(MIN_TARGET_MS);
        }
        self.playing = false;
        self.ending = false;
        self.waited = 0;
    }

    fn restart(&mut self) {
        self.packets.clear();
        self.ready.clear();
        self.stop();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::test_signal::{rms, sine};
    use crate::{Encoder, FRAME, Profile, STEPS_PER_FRAME, to_f32, to_i16};

    /// Test data: a steady tone cut into voice packets.
    fn packets(count: usize) -> Vec<IncomingVoice> {
        let mut encoder = Encoder::new(Profile::Voice, 32_000).unwrap();
        let tone = sine(440.0, SAMPLE_RATE, FRAME * count, 0.5);
        tone.as_chunks::<FRAME>()
            .0
            .iter()
            .enumerate()
            .map(|(i, chunk)| {
                let frame: Vec<i16> = chunk.iter().map(|s| to_i16(*s)).collect();
                IncomingVoice {
                    session: 1,
                    sequence: i as u64 * STEPS_PER_FRAME,
                    opus: encoder
                        .encode(frame.as_slice().try_into().unwrap())
                        .unwrap(),
                    terminator: i + 1 == count,
                }
            })
            .collect()
    }

    /// Plays in real time: packet `i` arrives at `arrival(i)` milliseconds.
    fn play(
        packets: &[IncomingVoice],
        total_ms: u32,
        arrival: impl Fn(usize) -> Option<u32>,
    ) -> (Vec<f32>, Vec<bool>, JitterBuffer) {
        let mut jitter = JitterBuffer::new(60).unwrap();
        let (mut sound, mut active) = (Vec::new(), Vec::new());
        for now in (0..total_ms).step_by(TICK_MS as usize) {
            for (i, p) in packets.iter().enumerate() {
                if arrival(i).is_some_and(|t| t / TICK_MS * TICK_MS == now) {
                    jitter.push(p.clone());
                }
            }
            let mut out = [0; TICK];
            active.push(jitter.pull(&mut out));
            sound.extend(out.map(to_f32));
        }
        (sound, active, jitter)
    }

    /// The longest silence between the first and the last sound, in ms.
    fn longest_gap(active: &[bool]) -> u32 {
        let first = active.iter().position(|a| *a).unwrap();
        let last = active.iter().rposition(|a| *a).unwrap();
        active[first..=last]
            .split(|a| *a)
            .map(|gap| gap.len() as u32 * TICK_MS)
            .max()
            .unwrap()
    }

    #[test]
    fn perfect_link_plays_everything_once() {
        let p = packets(50);
        let (sound, active, _) = play(&p, 1400, |i| Some(i as u32 * 20));
        assert_eq!(
            active.iter().filter(|a| **a).count(),
            100,
            "one second of sound"
        );
        assert_eq!(longest_gap(&active), 0);
        let middle = &sound[SAMPLE_RATE as usize / 2..SAMPLE_RATE as usize];
        assert!((rms(middle) - 0.354).abs() < 0.05, "level {}", rms(middle));
    }

    #[test]
    fn uneven_arrival_is_smoothed() {
        let p = packets(100);
        // Every fifth packet comes 40 ms late.
        let (_, active, _) = play(&p, 2600, |i| {
            Some(i as u32 * 20 + if i % 5 == 0 { 40 } else { 0 })
        });
        assert_eq!(longest_gap(&active), 0);
    }

    #[test]
    fn one_lost_packet_is_not_heard() {
        let p = packets(50);
        let (sound, active, _) = play(&p, 1400, |i| (i % 10 != 5).then_some(i as u32 * 20));
        assert_eq!(longest_gap(&active), 0);
        let middle = &sound[SAMPLE_RATE as usize / 4..SAMPLE_RATE as usize];
        for part in middle.as_chunks::<{ TICK * 2 }>().0 {
            assert!(rms(part) > 0.15, "a hole in the sound: {}", rms(part));
        }
    }

    #[test]
    fn out_of_order_and_repeated_packets() {
        let mut p = packets(20);
        p.swap(6, 7);
        p.insert(9, p[8].clone());
        let (_, active, _) = play(&p, 900, |i| Some(i as u32 * 19));
        assert_eq!(longest_gap(&active), 0);
        assert!(active.iter().filter(|a| **a).count() <= 41);
    }

    #[test]
    fn stops_when_the_end_is_lost() {
        let p = packets(50);
        let (_, active, jitter) = play(&p, 2000, |i| (i < 25).then_some(i as u32 * 20));
        assert!(!jitter.is_playing());
        let last = active.iter().rposition(|a| *a).unwrap() as u32 * TICK_MS;
        assert!(last < 750, "kept playing until {last} ms");
    }

    #[test]
    fn a_burst_does_not_leave_lasting_delay() {
        let p = packets(600);
        // The link stalls for half a second, then delivers everything at once.
        let (_, _, jitter) = play(&p, 11_000, |i| {
            let t = i as u32 * 20;
            Some(if (1000..1500).contains(&t) { 1500 } else { t })
        });
        assert!(
            jitter.delay_ms() <= 160,
            "still {} ms late",
            jitter.delay_ms()
        );
    }

    #[test]
    fn a_talker_can_start_over() {
        let mut jitter = JitterBuffer::new(60).unwrap();
        let mut out = [0; TICK];
        let mut p = packets(30);
        for v in &mut p {
            v.sequence += 100_000;
            v.terminator = false;
        }
        for v in &p {
            jitter.push(v.clone());
            jitter.pull(&mut out);
        }
        // The same person reconnects and counts from zero again.
        let mut heard = 0;
        for v in packets(30) {
            jitter.push(v);
            heard += i32::from(jitter.pull(&mut out)) + i32::from(jitter.pull(&mut out));
        }
        assert!(heard > 40, "only {heard} ticks heard after the restart");
    }

    #[test]
    fn very_short_packets_cannot_freeze_or_fill_the_buffer() {
        let mut encoder =
            opus::Encoder::new(SAMPLE_RATE, Channels::Mono, opus::Application::Voip).unwrap();
        let mut jitter = JitterBuffer::new(40).unwrap();
        for (i, samples) in [120, 240].into_iter().cycle().take(5000).enumerate() {
            jitter.push(IncomingVoice {
                session: 1,
                sequence: i as u64,
                opus: encoder.encode_vec(&vec![1000; samples], 100).unwrap(),
                terminator: false,
            });
        }
        assert!(
            jitter.packets.is_empty(),
            "2.5 and 5 ms packets are refused"
        );
        for i in 0..5000 {
            jitter.push(IncomingVoice {
                session: 1,
                sequence: i,
                opus: vec![],
                terminator: false,
            });
        }
        assert!(
            jitter.packets.len() <= 100,
            "held {} empty packets",
            jitter.packets.len()
        );
        for _ in 0..500 {
            jitter.pull(&mut [0; TICK]);
        }
        assert!(!jitter.is_playing());
    }

    #[test]
    fn damaged_packets_do_no_harm() {
        let mut jitter = JitterBuffer::new(40).unwrap();
        for i in 0..50 {
            jitter.push(IncomingVoice {
                session: 1,
                sequence: i * 2,
                opus: vec![0xff; i as usize],
                terminator: false,
            });
            jitter.pull(&mut [0; TICK]);
        }
    }
}

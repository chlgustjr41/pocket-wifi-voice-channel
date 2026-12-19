//! Adds all talkers into one sound, with a volume for each of them.

use std::collections::HashMap;

use wifivc_mumble::IncomingVoice;

use crate::{CodecError, JitterBuffer, TICK, to_f32, to_i16};

const VOICE_DELAY_MS: u32 = 60;
/// Music does not need a fast answer, so it can wait longer and skip less.
const MUSIC_DELAY_MS: u32 = 140;
/// Above this level the limiter starts to press.
const LIMIT_START: f32 = 0.7;

struct Talker {
    jitter: JitterBuffer,
    gain: f32,
    /// The gain at the end of the last tick, so that changes do not click.
    applied: f32,
    music: bool,
}

/// The result of one 10 ms tick.
pub struct Mixed {
    /// What this phone plays: with volume and mute applied.
    pub speaker: [i16; TICK],
    /// All voices without music, before volume and mute. For browser listeners.
    pub voices: [i16; TICK],
    /// True when anybody can be heard in `speaker`.
    pub audible: bool,
}

#[derive(Default)]
pub struct Mixer {
    talkers: HashMap<u32, Talker>,
    /// Volumes outlive the talkers, who come and go.
    gains: HashMap<u32, f32>,
    master: Option<f32>,
}

impl Mixer {
    pub fn push(&mut self, voice: IncomingVoice, music: bool) -> Result<(), CodecError> {
        let session = voice.session;
        let talker = match self.talkers.entry(session) {
            std::collections::hash_map::Entry::Occupied(e) => e.into_mut(),
            std::collections::hash_map::Entry::Vacant(e) => {
                let gain = self.gains.get(&session).copied().unwrap_or(1.0);
                e.insert(Talker {
                    jitter: JitterBuffer::new(if music {
                        MUSIC_DELAY_MS
                    } else {
                        VOICE_DELAY_MS
                    })?,
                    gain,
                    applied: gain,
                    music,
                })
            }
        };
        talker.jitter.push(voice);
        Ok(())
    }

    /// 0.0 is silent, 1.0 is unchanged, 2.0 is twice as loud.
    pub fn set_gain(&mut self, session: u32, gain: f32) {
        let gain = gain.clamp(0.0, 2.0);
        self.gains.insert(session, gain);
        if let Some(talker) = self.talkers.get_mut(&session) {
            talker.gain = gain;
        }
    }

    /// Silences everything, for "deafen".
    pub fn set_deaf(&mut self, deaf: bool) {
        self.master = deaf.then_some(0.0);
    }

    pub fn remove(&mut self, session: u32) {
        self.talkers.remove(&session);
        self.gains.remove(&session);
    }

    pub fn clear(&mut self) {
        self.talkers.clear();
        self.gains.clear();
    }

    pub fn mix(&mut self) -> Mixed {
        let mut speaker = [0f32; TICK];
        let mut voices = [0f32; TICK];
        let mut audible = false;
        let master = self.master.unwrap_or(1.0);
        for talker in self.talkers.values_mut() {
            let mut sound = [0i16; TICK];
            if !talker.jitter.pull(&mut sound) {
                talker.applied = talker.gain * master;
                continue;
            }
            let (from, to) = (talker.applied, talker.gain * master);
            talker.applied = to;
            audible |= to > 0.0;
            for (i, s) in sound.iter().enumerate() {
                let sample = to_f32(*s);
                speaker[i] += sample * (from + (to - from) * i as f32 / TICK as f32);
                if !talker.music {
                    voices[i] += sample;
                }
            }
        }
        Mixed {
            speaker: speaker.map(|s| to_i16(limit(s))),
            voices: voices.map(|s| to_i16(limit(s))),
            audible,
        }
    }
}

/// Leaves normal levels alone and bends loud peaks, so that several people
/// talking at once do not crackle.
fn limit(sample: f32) -> f32 {
    let level = sample.abs();
    if level <= LIMIT_START {
        return sample;
    }
    let room = 1.0 - LIMIT_START;
    (LIMIT_START + room * ((level - LIMIT_START) / room).tanh()).copysign(sample)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::test_signal::{rms, sine};
    use crate::{Encoder, FRAME, Profile, SAMPLE_RATE, STEPS_PER_FRAME};

    struct Tone {
        encoder: Encoder,
        sound: Vec<f32>,
        at: usize,
        session: u32,
    }

    impl Tone {
        fn new(session: u32, freq: f32) -> Self {
            Self {
                encoder: Encoder::new(Profile::Music, 64_000).unwrap(),
                sound: sine(freq, SAMPLE_RATE, SAMPLE_RATE as usize * 2, 0.4),
                at: 0,
                session,
            }
        }

        fn next(&mut self) -> IncomingVoice {
            let start = self.at * FRAME;
            let frame: Vec<i16> = self.sound[start..start + FRAME]
                .iter()
                .map(|s| to_i16(*s))
                .collect();
            self.at += 1;
            IncomingVoice {
                session: self.session,
                sequence: (self.at as u64 - 1) * STEPS_PER_FRAME,
                opus: self
                    .encoder
                    .encode(frame.as_slice().try_into().unwrap())
                    .unwrap(),
                terminator: false,
            }
        }
    }

    /// Runs half a second and returns (speaker, voices) levels of the end.
    fn run(mixer: &mut Mixer, tones: &mut [(Tone, bool)]) -> (f32, f32) {
        let (mut speaker, mut voices) = (Vec::new(), Vec::new());
        for _ in 0..25 {
            for (tone, music) in tones.iter_mut() {
                mixer.push(tone.next(), *music).unwrap();
            }
            for _ in 0..2 {
                let mixed = mixer.mix();
                speaker.extend(mixed.speaker.map(to_f32));
                voices.extend(mixed.voices.map(to_f32));
            }
        }
        let tail = speaker.len() - SAMPLE_RATE as usize / 10;
        (rms(&speaker[tail..]), rms(&voices[tail..]))
    }

    #[test]
    fn volume_and_mute_change_only_the_speaker() {
        let mut mixer = Mixer::default();
        let mut tones = [(Tone::new(1, 500.0), false)];
        let (full, _) = run(&mut mixer, &mut tones);
        assert!((full - 0.283).abs() < 0.04, "level {full}");
        mixer.set_gain(1, 0.5);
        let (half, tap) = run(&mut mixer, &mut tones);
        assert!((half / full - 0.5).abs() < 0.07, "half is {half}");
        assert!(
            (tap / full - 1.0).abs() < 0.1,
            "the tap must not change: {tap}"
        );
        mixer.set_gain(1, 0.0);
        assert!(run(&mut mixer, &mut tones).0 < 0.001);
    }

    #[test]
    fn music_is_not_in_the_voice_tap() {
        let mut mixer = Mixer::default();
        let mut tones = [(Tone::new(9, 500.0), true)];
        let (speaker, voices) = run(&mut mixer, &mut tones);
        assert!(speaker > 0.2 && voices < 0.001, "{speaker} {voices}");
    }

    #[test]
    fn deafen_silences_everything_and_comes_back() {
        let mut mixer = Mixer::default();
        let mut tones = [(Tone::new(1, 500.0), false), (Tone::new(2, 700.0), true)];
        run(&mut mixer, &mut tones);
        mixer.set_deaf(true);
        assert!(run(&mut mixer, &mut tones).0 < 0.001);
        mixer.set_deaf(false);
        assert!(run(&mut mixer, &mut tones).0 > 0.2);
    }

    #[test]
    fn the_limiter_never_overflows() {
        for s in [-5.0f32, -1.0, -0.5, 0.0, 0.3, 0.7, 0.9, 3.0] {
            assert!(limit(s).abs() <= 1.0);
        }
        assert_eq!(limit(0.5), 0.5);
    }
}

//! Voice activity: opens the microphone when somebody speaks into it.

use std::f32::consts::TAU;

use crate::{FRAME, FRAME_MS, SAMPLE_RATE, to_f32};

/// Wind and ski noise sit below this; speech is above it.
const LOW_CUT_HZ: f32 = 180.0;
const SILENCE_DB: f32 = -96.0;

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct GateSettings {
    /// Level that opens the gate, in dB below full scale.
    pub threshold_db: f32,
    /// How long the gate stays open after the last loud frame.
    pub hold_ms: u32,
}

impl GateSettings {
    pub const NORMAL: Self = Self {
        threshold_db: -42.0,
        hold_ms: 400,
    };
    /// For riding: wind must not open the microphone.
    pub const WIND: Self = Self {
        threshold_db: -30.0,
        hold_ms: 200,
    };
}

/// Measures the level behind a low cut filter and decides open or closed.
pub struct Gate {
    settings: GateSettings,
    filter: [HighPass; 2],
    open_ms: u32,
    level_db: f32,
}

impl Gate {
    pub fn new(settings: GateSettings) -> Self {
        Self {
            settings,
            filter: [HighPass::new(); 2],
            open_ms: 0,
            level_db: SILENCE_DB,
        }
    }

    pub fn set(&mut self, settings: GateSettings) {
        self.settings = settings;
    }

    /// Looks at one frame. Returns true while the gate is open.
    pub fn process(&mut self, frame: &[i16; FRAME]) -> bool {
        let mut energy = 0.0;
        for s in frame {
            let x = self.filter.iter_mut().fold(to_f32(*s), |x, f| f.run(x));
            energy += x * x;
        }
        self.level_db = power_db(energy / FRAME as f32);
        if self.level_db >= self.settings.threshold_db {
            // The frame that opens the gate counts too.
            self.open_ms = self.settings.hold_ms + FRAME_MS;
        }
        let open = self.open_ms > 0;
        self.open_ms = self.open_ms.saturating_sub(FRAME_MS);
        open
    }

    /// Level of the last frame, for the meter in the settings.
    pub fn level_db(&self) -> f32 {
        self.level_db
    }
}

/// Level of a block of sound in dB below full scale.
pub fn level_db(samples: &[i16]) -> f32 {
    let energy: f32 = samples.iter().map(|s| to_f32(*s).powi(2)).sum();
    power_db(energy / samples.len().max(1) as f32)
}

fn power_db(power: f32) -> f32 {
    (10.0 * power.max(1e-10).log10()).max(SILENCE_DB)
}

/// A first order filter. Two in a row fall off with 12 dB per octave.
#[derive(Clone, Copy)]
struct HighPass {
    coefficient: f32,
    last_in: f32,
    last_out: f32,
}

impl HighPass {
    fn new() -> Self {
        let rc = 1.0 / (TAU * LOW_CUT_HZ);
        let coefficient = rc / (rc + 1.0 / SAMPLE_RATE as f32);
        Self {
            coefficient,
            last_in: 0.0,
            last_out: 0.0,
        }
    }

    fn run(&mut self, x: f32) -> f32 {
        self.last_out = self.coefficient * (self.last_out + x - self.last_in);
        self.last_in = x;
        self.last_out
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::test_signal::sine;
    use crate::to_i16;

    fn frames(freq: f32, amplitude: f32, count: usize) -> Vec<[i16; FRAME]> {
        sine(freq, SAMPLE_RATE, FRAME * count, amplitude)
            .as_chunks::<FRAME>()
            .0
            .iter()
            .map(|c| {
                c.iter()
                    .map(|s| to_i16(*s))
                    .collect::<Vec<_>>()
                    .try_into()
                    .unwrap()
            })
            .collect()
    }

    fn open_frames(gate: &mut Gate, frames: &[[i16; FRAME]]) -> usize {
        frames.iter().filter(|f| gate.process(f)).count()
    }

    #[test]
    fn speech_level_opens_at_once_and_holds() {
        let mut gate = Gate::new(GateSettings::NORMAL);
        assert_eq!(open_frames(&mut gate, &frames(600.0, 0.1, 5)), 5);
        // 400 ms hold = 20 frames.
        assert_eq!(open_frames(&mut gate, &vec![[0; FRAME]; 50]), 20);
    }

    #[test]
    fn low_rumble_stays_closed_in_the_wind_preset() {
        let mut gate = Gate::new(GateSettings::WIND);
        assert_eq!(open_frames(&mut gate, &frames(40.0, 0.3, 20)), 0);
        assert!(open_frames(&mut gate, &frames(600.0, 0.1, 20)) >= 19);
    }

    #[test]
    fn level_is_in_decibel() {
        let tone = frames(1000.0, 1.0, 1);
        assert!((level_db(&tone[0]) + 3.0).abs() < 0.1);
        assert_eq!(level_db(&[0; 100]), SILENCE_DB);
    }
}

//! Makes the music quieter while somebody talks.

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct DuckSettings {
    pub enabled: bool,
    /// Music level while people talk; 0.25 is a quarter.
    pub depth: f32,
}

impl Default for DuckSettings {
    fn default() -> Self {
        Self {
            enabled: true,
            depth: 0.25,
        }
    }
}

const FADE_DOWN_MS: f32 = 150.0;
const FADE_UP_MS: f32 = 800.0;
/// Short pauses between sentences must not bring the music back.
const HOLD_MS: f32 = 1200.0;

pub struct Ducker {
    settings: DuckSettings,
    gain: f32,
    quiet_ms: f32,
}

impl Ducker {
    pub fn new(settings: DuckSettings) -> Self {
        Self {
            settings,
            gain: 1.0,
            quiet_ms: HOLD_MS,
        }
    }

    pub fn set(&mut self, settings: DuckSettings) {
        self.settings = settings;
    }

    /// Moves time forward by `ms` and scales `frame`, sample by sample.
    pub fn process(&mut self, frame: &mut [f32], ms: f32, talking: bool) {
        self.quiet_ms = if talking { 0.0 } else { self.quiet_ms + ms };
        let ducked = self.settings.enabled && self.quiet_ms < HOLD_MS;
        let depth = self.settings.depth.clamp(0.0, 1.0);
        let range = (1.0 - depth).max(f32::EPSILON);
        let before = self.gain;
        self.gain = if ducked {
            (self.gain - range * ms / FADE_DOWN_MS).max(depth)
        } else {
            (self.gain + range * ms / FADE_UP_MS).min(1.0)
        };
        let len = frame.len() as f32;
        for (i, s) in frame.iter_mut().enumerate() {
            *s *= before + (self.gain - before) * i as f32 / len;
        }
    }

    pub fn gain(&self) -> f32 {
        self.gain
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn run(ducker: &mut Ducker, ms: u32, talking: bool) {
        for _ in 0..ms / 10 {
            ducker.process(&mut [1.0; 480], 10.0, talking);
        }
    }

    #[test]
    fn follows_the_planned_curve() {
        let mut d = Ducker::new(DuckSettings::default());
        run(&mut d, 70, true);
        assert!(d.gain() > 0.25 && d.gain() < 1.0, "fades, does not jump");
        run(&mut d, 80, true);
        assert!(
            (d.gain() - 0.25).abs() < 0.01,
            "down after 150 ms: {}",
            d.gain()
        );
        run(&mut d, 1100, false);
        assert!(
            (d.gain() - 0.25).abs() < 0.01,
            "stays down in a short pause"
        );
        run(&mut d, 400, false);
        assert!(
            d.gain() > 0.3 && d.gain() < 0.9,
            "coming back: {}",
            d.gain()
        );
        run(&mut d, 600, false);
        assert!((d.gain() - 1.0).abs() < 0.01, "back to full");
    }

    #[test]
    fn can_be_switched_off() {
        let mut d = Ducker::new(DuckSettings {
            enabled: false,
            depth: 0.25,
        });
        run(&mut d, 500, true);
        assert_eq!(d.gain(), 1.0);
    }

    #[test]
    fn the_first_sample_continues_the_last_level() {
        let mut d = Ducker::new(DuckSettings::default());
        let mut last = 1.0;
        for _ in 0..20 {
            let mut frame = [1.0f32; 480];
            d.process(&mut frame, 10.0, true);
            assert!((frame[0] - last).abs() < 0.01, "a step would click");
            last = frame[479];
        }
    }
}

//! Changes the sample rate, for example 44.1 kHz music files to 48 kHz.

use std::f64::consts::PI;

/// Filter length on each side of a sample, at the lower of the two rates.
const HALF_WIDTH: usize = 24;
/// Part of the usable band that is kept. The rest is the filter's slope.
const BAND: f64 = 0.94;

/// A polyphase windowed-sinc filter. Feed it blocks of any size; the result is
/// the same as for one large block.
pub struct Resampler {
    /// Output position advances by `step` / `phases` input samples.
    phases: usize,
    step: usize,
    taps: usize,
    /// `phases` rows of `taps` coefficients.
    table: Vec<f32>,
    history: Vec<f32>,
    phase: usize,
}

impl Resampler {
    pub fn new(from: u32, to: u32) -> Self {
        let divisor = gcd(from, to);
        let (phases, step) = ((to / divisor) as usize, (from / divisor) as usize);
        // When the rate goes down, the filter must be wider and cut lower.
        let scale = (f64::from(to) / f64::from(from)).min(1.0);
        let half = (HALF_WIDTH as f64 / scale).ceil() as usize;
        let taps = half * 2;
        let cutoff = scale * BAND;
        let mut table = Vec::with_capacity(phases * taps);
        for phase in 0..phases {
            let offset = phase as f64 / phases as f64;
            let row: Vec<f64> = (0..taps)
                .map(|k| {
                    let x = k as f64 - (half as f64 - 1.0) - offset;
                    sinc(x * cutoff) * cutoff * window(x / half as f64)
                })
                .collect();
            // Equal sums keep a steady level across all phases.
            let sum: f64 = row.iter().sum();
            table.extend(row.iter().map(|c| (c / sum) as f32));
        }
        Self {
            phases,
            step,
            taps,
            table,
            history: vec![0.0; half - 1],
            phase: 0,
        }
    }

    /// Appends the converted sound to `out`.
    pub fn process(&mut self, input: &[f32], out: &mut Vec<f32>) {
        if self.phases == self.step {
            out.extend_from_slice(input);
            return;
        }
        self.history.extend_from_slice(input);
        let mut start = 0;
        while start + self.taps <= self.history.len() {
            let row = &self.table[self.phase * self.taps..][..self.taps];
            let window = &self.history[start..][..self.taps];
            out.push(row.iter().zip(window).map(|(c, s)| c * s).sum());
            self.phase += self.step;
            start += self.phase / self.phases;
            self.phase %= self.phases;
        }
        self.history.drain(..start.min(self.history.len()));
    }
}

fn gcd(a: u32, b: u32) -> u32 {
    if b == 0 { a.max(1) } else { gcd(b, a % b) }
}

fn sinc(x: f64) -> f64 {
    if x.abs() < 1e-9 {
        1.0
    } else {
        (PI * x).sin() / (PI * x)
    }
}

/// Blackman-Harris window for x from -1 to 1.
fn window(x: f64) -> f64 {
    if x.abs() >= 1.0 {
        return 0.0;
    }
    let t = PI * (x + 1.0);
    0.358_75 - 0.488_29 * t.cos() + 0.141_28 * (2.0 * t).cos() - 0.011_68 * (3.0 * t).cos()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::test_signal::{rms, sine};

    /// Signal to noise ratio against a perfect tone of the same frequency.
    fn snr_db(sound: &[f32], freq: f32, rate: u32) -> f32 {
        // Fit sine and cosine, then look at what is left.
        let (mut a, mut b) = (0.0f64, 0.0f64);
        let angle = |i: usize| f64::from(freq) * i as f64 / f64::from(rate) * 2.0 * PI;
        for (i, s) in sound.iter().enumerate() {
            a += f64::from(*s) * angle(i).sin();
            b += f64::from(*s) * angle(i).cos();
        }
        let n = sound.len() as f64 / 2.0;
        let (a, b) = (a / n, b / n);
        let rest: Vec<f32> = sound
            .iter()
            .enumerate()
            .map(|(i, s)| s - (a * angle(i).sin() + b * angle(i).cos()) as f32)
            .collect();
        20.0 * (rms(sound) / rms(&rest)).log10()
    }

    #[test]
    fn tones_stay_clean_at_common_rates() {
        for (from, to, freq) in [
            (44_100, 48_000, 1000.0),
            (44_100, 48_000, 10_000.0),
            (22_050, 48_000, 1000.0),
            (96_000, 48_000, 1000.0),
            (48_000, 16_000, 1000.0),
            (48_000, 32_000, 1000.0),
        ] {
            let mut out = Vec::new();
            Resampler::new(from, to).process(&sine(freq, from, from as usize, 0.5), &mut out);
            assert!(
                out.len().abs_diff(to as usize) < 100,
                "{from} to {to}: {} samples",
                out.len()
            );
            // A whole number of periods, away from the edges.
            let middle = &out[to as usize / 10..to as usize * 9 / 10];
            let snr = snr_db(middle, freq, to);
            assert!(snr > 70.0, "{from} to {to} at {freq} Hz: {snr} dB");
        }
    }

    #[test]
    fn sound_above_the_new_limit_is_removed() {
        let mut out = Vec::new();
        Resampler::new(48_000, 16_000).process(&sine(11_000.0, 48_000, 48_000, 0.5), &mut out);
        let level = rms(&out[1000..15_000]);
        assert!(level < 0.001, "folded back as noise: {level}");
    }

    #[test]
    fn block_size_does_not_matter() {
        let input = sine(700.0, 44_100, 10_000, 0.5);
        let mut whole = Vec::new();
        Resampler::new(44_100, 48_000).process(&input, &mut whole);
        let mut parts = Vec::new();
        let mut r = Resampler::new(44_100, 48_000);
        for chunk in input.chunks(37) {
            r.process(chunk, &mut parts);
        }
        assert_eq!(whole, parts);
    }

    #[test]
    fn equal_rates_pass_through() {
        let input = sine(700.0, 48_000, 100, 0.5);
        let mut out = Vec::new();
        Resampler::new(48_000, 48_000).process(&input, &mut out);
        assert_eq!(input, out);
    }
}

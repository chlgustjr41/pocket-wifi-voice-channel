//! Sound processing shared by the rider, the DJ, the hub and the test bot.
//!
//! Everything is mono at 48 kHz. Speech is handled in 10 ms ticks because that
//! is the step of Mumble's sequence numbers; packets hold 20 ms.

mod codec;
mod duck;
mod gate;
mod jitter;
mod mixer;
mod resample;

pub use codec::{CodecError, Encoder, Profile};
pub use duck::{DuckSettings, Ducker};
pub use gate::{Gate, GateSettings, level_db};
pub use jitter::JitterBuffer;
pub use mixer::{MAX_GAIN, Mixed, Mixer, amplify};
pub use resample::Resampler;

pub const SAMPLE_RATE: u32 = 48_000;
/// 10 ms.
pub const TICK: usize = 480;
/// 20 ms: the sound in one voice packet.
pub const FRAME: usize = 960;
pub const FRAME_MS: u32 = 20;
/// How far the sequence number moves per packet.
pub const STEPS_PER_FRAME: u64 = (FRAME / TICK) as u64;

/// Converts to 16 bit with rounding; values outside the range are clipped.
pub fn to_i16(sample: f32) -> i16 {
    (sample * 32_767.0).round().clamp(-32_768.0, 32_767.0) as i16
}

pub fn to_f32(sample: i16) -> f32 {
    f32::from(sample) / 32_768.0
}

#[cfg(test)]
pub(crate) mod test_signal {
    /// A test tone. Test data only.
    pub fn sine(freq: f32, rate: u32, samples: usize, amplitude: f32) -> Vec<f32> {
        (0..samples)
            .map(|i| {
                let phase = f64::from(freq) * i as f64 / f64::from(rate);
                ((phase * std::f64::consts::TAU).sin() as f32) * amplitude
            })
            .collect()
    }

    pub fn rms(samples: &[f32]) -> f32 {
        (samples.iter().map(|s| s * s).sum::<f32>() / samples.len().max(1) as f32).sqrt()
    }
}

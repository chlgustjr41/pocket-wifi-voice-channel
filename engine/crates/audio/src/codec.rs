//! The Opus encoder with one profile for speech and one for music.

use opus::{Application, Bitrate, Channels, Signal};

use crate::{FRAME, SAMPLE_RATE};

/// Larger than any packet at our highest bitrate.
const MAX_PACKET: usize = 1000;

#[derive(Debug, thiserror::Error)]
#[error("sound encoding failed: {0}")]
pub struct CodecError(#[from] opus::Error);

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Profile {
    /// Tuned for speech, and repeats part of each packet in the next one so a
    /// single lost packet is not heard.
    Voice,
    /// Full bandwidth music.
    Music,
}

pub struct Encoder {
    inner: opus::Encoder,
}

impl Encoder {
    pub fn new(profile: Profile, bitrate: u32) -> Result<Self, CodecError> {
        let application = match profile {
            Profile::Voice => Application::Voip,
            Profile::Music => Application::Audio,
        };
        let mut inner = opus::Encoder::new(SAMPLE_RATE, Channels::Mono, application)?;
        // The server counts bits per second, so peaks must stay close to the target.
        inner.set_vbr_constraint(true)?;
        match profile {
            Profile::Voice => {
                inner.set_signal(Signal::Voice)?;
                inner.set_complexity(6)?;
                inner.set_inband_fec(true)?;
                inner.set_packet_loss_perc(10)?;
            }
            Profile::Music => {
                inner.set_signal(Signal::Music)?;
                inner.set_complexity(8)?;
            }
        }
        let mut encoder = Self { inner };
        encoder.set_bitrate(bitrate)?;
        Ok(encoder)
    }

    pub fn set_bitrate(&mut self, bitrate: u32) -> Result<(), CodecError> {
        Ok(self.inner.set_bitrate(Bitrate::Bits(bitrate as i32))?)
    }

    /// Encodes one 20 ms frame.
    pub fn encode(&mut self, frame: &[i16; FRAME]) -> Result<Vec<u8>, CodecError> {
        Ok(self.inner.encode_vec(frame, MAX_PACKET)?)
    }

    /// Forgets the past, so a new sentence does not start with old sound.
    pub fn reset(&mut self) -> Result<(), CodecError> {
        Ok(self.inner.reset_state()?)
    }
}

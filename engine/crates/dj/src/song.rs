//! Reads music files: tags, length, and sound as 48 kHz mono.

use std::fs::File;

use symphonia::core::codecs::audio::AudioDecoder;
use symphonia::core::errors::Error;
use symphonia::core::formats::probe::Hint;
use symphonia::core::formats::{FormatReader, SeekMode, SeekTo, TrackType};
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::StandardTag;
use symphonia::core::units::{Time, TimeBase};
use wifivc_audio::{Resampler, SAMPLE_RATE};

/// The rates of real music files. A made-up rate in a damaged or hostile file
/// would make the resampler build a huge table.
const RATES: [u32; 14] = [
    8_000, 11_025, 12_000, 16_000, 22_050, 24_000, 32_000, 44_100, 48_000, 64_000, 88_200, 96_000,
    176_400, 192_000,
];
/// This many damaged packets in a row mean the rest of the file is damaged too.
const MAX_BAD_PACKETS: u32 = 50;

#[derive(Debug, thiserror::Error)]
pub enum SongError {
    #[error("the file cannot be opened: {0}")]
    Open(#[from] std::io::Error),
    #[error("this kind of file is not supported: {0}")]
    Unsupported(String),
    #[error("the file is damaged")]
    Damaged,
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct SongInfo {
    pub title: Option<String>,
    pub artist: Option<String>,
    pub duration_ms: u64,
}

/// Reads the tags and the length. `file_name` only helps to guess the format.
pub fn read_info(file: File, file_name: &str) -> Result<SongInfo, SongError> {
    let mut song = Song::open(file, file_name, 0)?;
    Ok(song.info())
}

/// An open music file.
pub struct Song {
    format: Box<dyn FormatReader>,
    decoder: Box<dyn AudioDecoder>,
    track_id: u32,
    time_base: Option<TimeBase>,
    duration_ms: u64,
    rate: u32,
    resampler: Resampler,
    interleaved: Vec<f32>,
    mono: Vec<f32>,
    /// Sound before the wished start, in samples of the file.
    skip: usize,
    bad_packets: u32,
}

impl Song {
    pub fn open(file: File, file_name: &str, start_ms: u64) -> Result<Self, SongError> {
        let mut hint = Hint::new();
        if let Some((_, extension)) = file_name.rsplit_once('.') {
            hint.with_extension(extension);
        }
        let unsupported = |e: Error| match e {
            Error::IoError(e) if e.kind() != std::io::ErrorKind::UnexpectedEof => {
                SongError::Open(e)
            }
            e => SongError::Unsupported(e.to_string()),
        };
        let source = MediaSourceStream::new(Box::new(file), Default::default());
        let format = symphonia::default::get_probe()
            .probe(&hint, source, Default::default(), Default::default())
            .map_err(unsupported)?;

        let none = || SongError::Unsupported("no sound inside".into());
        let track = format.default_track(TrackType::Audio).ok_or_else(none)?;
        let params = track
            .codec_params
            .as_ref()
            .and_then(|p| p.audio())
            .ok_or_else(none)?;
        let decoder = symphonia::default::get_codecs()
            .make_audio_decoder(params, &Default::default())
            .map_err(unsupported)?;
        let rate = check_rate(params.sample_rate.unwrap_or(44_100))?;
        let time_base = track.time_base;
        let length = track
            .duration
            .zip(time_base)
            .and_then(|(d, base)| base.calc_duration(d))
            .map(|t| t.as_millis())
            .or_else(|| {
                let info = format.media_info();
                Some(info.time_base?.calc_duration(info.duration?)?.as_millis())
            });

        let mut song = Self {
            track_id: track.id,
            time_base,
            duration_ms: length.and_then(|ms| u64::try_from(ms).ok()).unwrap_or(0),
            rate,
            resampler: Resampler::new(rate, SAMPLE_RATE),
            interleaved: Vec::new(),
            mono: Vec::new(),
            skip: 0,
            bad_packets: 0,
            format,
            decoder,
        };
        if start_ms > 0 {
            song.seek(start_ms);
        }
        Ok(song)
    }

    fn info(&mut self) -> SongInfo {
        let duration_ms = self.duration_ms;
        let mut metadata = self.format.metadata();
        let Some(tags) = metadata.skip_to_latest() else {
            return SongInfo {
                duration_ms,
                ..Default::default()
            };
        };
        let (mut title, mut artist, mut album_artist) = (None, None, None);
        let tracks = tags.per_track.iter().flat_map(|t| &t.metadata.tags);
        for tag in tags.media.tags.iter().chain(tracks) {
            let (place, text) = match &tag.std {
                Some(StandardTag::TrackTitle(t)) => (&mut title, t),
                Some(StandardTag::Artist(t)) => (&mut artist, t),
                Some(StandardTag::AlbumArtist(t)) => (&mut album_artist, t),
                _ => continue,
            };
            let text = wifivc_common::text::clean(text, 200);
            if place.is_none() && !text.is_empty() {
                *place = Some(text);
            }
        }
        SongInfo {
            title,
            artist: artist.or(album_artist),
            duration_ms,
        }
    }

    /// Moves to `ms`. When the file cannot seek, it plays from the start.
    fn seek(&mut self, ms: u64) {
        let Some(time) = Time::try_from_secs_f64(ms as f64 / 1000.0) else {
            return;
        };
        let to = SeekTo::Time {
            time,
            track_id: Some(self.track_id),
        };
        match self.format.seek(SeekMode::Accurate, to) {
            Ok(place) => {
                self.decoder.reset();
                let reached = self
                    .time_base
                    .and_then(|base| base.calc_time(place.actual_ts))
                    .map_or(0.0, |t| t.as_secs_f64());
                let missing = (ms as f64 / 1000.0 - reached).max(0.0);
                self.skip = (missing * f64::from(self.rate)) as usize;
            }
            Err(e) => tracing::info!("cannot move inside this file: {e}"),
        }
    }

    /// Appends the next piece of sound to `out`. Returns false at the end.
    pub fn read(&mut self, out: &mut Vec<f32>) -> Result<bool, SongError> {
        loop {
            let packet = match self.format.next_packet() {
                Ok(Some(packet)) => packet,
                Ok(None) | Err(Error::ResetRequired) => return Ok(false),
                // Many files are cut off a little. That is simply the end.
                Err(Error::IoError(e)) if e.kind() == std::io::ErrorKind::UnexpectedEof => {
                    return Ok(false);
                }
                Err(Error::IoError(e)) => return Err(e.into()),
                Err(_) => return Err(SongError::Damaged),
            };
            if packet.track_id != self.track_id {
                continue;
            }
            let sound = match self.decoder.decode(&packet) {
                Ok(sound) => sound,
                Err(Error::DecodeError(_) | Error::IoError(_)) => {
                    self.bad_packets += 1;
                    if self.bad_packets > MAX_BAD_PACKETS {
                        return Err(SongError::Damaged);
                    }
                    continue;
                }
                Err(_) => return Err(SongError::Damaged),
            };
            self.bad_packets = 0;

            let channels = sound.spec().channels().count().max(1);
            let rate = sound.spec().rate();
            if rate != self.rate {
                self.rate = check_rate(rate)?;
                self.resampler = Resampler::new(rate, SAMPLE_RATE);
            }
            sound.copy_to_vec_interleaved(&mut self.interleaved);
            self.mono.clear();
            let scale = 1.0 / channels as f32;
            self.mono.extend(
                self.interleaved
                    .chunks_exact(channels)
                    .map(|f| f.iter().sum::<f32>() * scale),
            );
            let skipped = self.skip.min(self.mono.len());
            self.skip -= skipped;
            if skipped < self.mono.len() {
                self.resampler.process(&self.mono[skipped..], out);
                return Ok(true);
            }
        }
    }
}

fn check_rate(rate: u32) -> Result<u32, SongError> {
    if RATES.contains(&rate) {
        Ok(rate)
    } else {
        Err(SongError::Unsupported(format!("sample rate {rate}")))
    }
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;
    use std::path::{Path, PathBuf};

    /// Generated test data: a stereo tone, different in the two channels.
    pub fn write_tone(folder: &Path, name: &str, rate: u32, seconds: f32, freq: f32) -> PathBuf {
        let path = folder.join(name);
        let spec = hound::WavSpec {
            channels: 2,
            sample_rate: rate,
            bits_per_sample: 16,
            sample_format: hound::SampleFormat::Int,
        };
        let mut file = hound::WavWriter::create(&path, spec).unwrap();
        for i in 0..(rate as f32 * seconds) as usize {
            let s = (freq * i as f32 / rate as f32 * std::f32::consts::TAU).sin();
            file.write_sample((s * 16_000.0) as i16).unwrap();
            file.write_sample((s * 8_000.0) as i16).unwrap();
        }
        file.finalize().unwrap();
        path
    }

    fn read_all(path: &Path, start_ms: u64) -> Vec<f32> {
        let name = path.file_name().unwrap().to_string_lossy();
        let mut song = Song::open(File::open(path).unwrap(), &name, start_ms).unwrap();
        let mut sound = Vec::new();
        while song.read(&mut sound).unwrap() {}
        sound
    }

    #[test]
    fn plays_the_whole_file_at_48_khz_mono() {
        let folder = tempfile::tempdir().unwrap();
        let path = write_tone(folder.path(), "a.wav", 44_100, 2.0, 440.0);
        let sound = read_all(&path, 0);
        assert!(
            sound.len().abs_diff(96_000) < 200,
            "{} samples",
            sound.len()
        );
        let level = (sound[1000..90_000].iter().map(|s| s * s).sum::<f32>() / 89_000.0).sqrt();
        // The average of both channels: 12,000 of 32,768, as a sine.
        assert!((level - 0.259).abs() < 0.01, "level {level}");
        let info = read_info(File::open(&path).unwrap(), "a.wav").unwrap();
        assert_eq!(info.duration_ms, 2000);
    }

    #[test]
    fn starts_in_the_middle() {
        let folder = tempfile::tempdir().unwrap();
        let path = write_tone(folder.path(), "a.wav", 44_100, 3.0, 440.0);
        let sound = read_all(&path, 2000);
        assert!(
            sound.len().abs_diff(48_000) < 500,
            "{} samples",
            sound.len()
        );
        assert!(
            read_all(&path, 99_000).len() < 48_000 * 4,
            "past the end must not hang"
        );
    }

    #[test]
    fn refuses_made_up_sample_rates() {
        let folder = tempfile::tempdir().unwrap();
        for rate in [1, 7_999, 44_101, 4_000_000_000] {
            let path = write_tone(folder.path(), "a.wav", 48_000, 0.1, 440.0);
            let mut bytes = std::fs::read(&path).unwrap();
            let at = bytes
                .windows(4)
                .position(|w| w == 48_000u32.to_le_bytes())
                .unwrap();
            bytes[at..at + 4].copy_from_slice(&u32::to_le_bytes(rate));
            std::fs::write(&path, bytes).unwrap();
            let result = read_info(File::open(&path).unwrap(), "a.wav");
            assert!(
                matches!(result, Err(SongError::Unsupported(_))),
                "{rate}: {result:?}"
            );
        }
    }

    #[test]
    fn refuses_other_files() {
        let folder = tempfile::tempdir().unwrap();
        let path = folder.path().join("a.mp3");
        std::fs::write(&path, "this is not music".repeat(100)).unwrap();
        let result = read_info(File::open(&path).unwrap(), "a.mp3");
        assert!(
            matches!(result, Err(SongError::Unsupported(_))),
            "{result:?}"
        );
    }
}

//! Songs that members send.

use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};

use axum::extract::Multipart;
use axum::extract::multipart::Field;
use tokio::io::AsyncWriteExt;
use wifivc_common::model::{ErrorCode, Track};
use wifivc_common::text::clean;
use wifivc_dj::{FoundFile, SongError};

use crate::shared::{Failure, Shared};

const MB: u64 = 1024 * 1024;
/// Enough to recognise every format below.
const HEAD: usize = 12;

/// Removes the file unless it was kept.
struct Unfinished(Option<PathBuf>);

impl Drop for Unfinished {
    fn drop(&mut self) {
        if let Some(path) = self.0.take() {
            let _ = std::fs::remove_file(path);
        }
    }
}

pub async fn receive(shared: Arc<Shared>, mut form: Multipart) -> Result<Track, Failure> {
    let bad = |_| Failure(ErrorCode::BadRequest);
    let field = loop {
        match form.next_field().await.map_err(bad)? {
            Some(field) if field.name() == Some("file") => break field,
            Some(_) => {}
            None => return Err(Failure(ErrorCode::BadRequest)),
        }
    };
    let name = field.file_name().unwrap_or_default();
    if name.contains(['/', '\\', '\0']) || name.contains("..") {
        return Err(Failure(ErrorCode::BadRequest));
    }
    let name = clean(name, 150);
    save(shared, field, name).await
}

async fn save(shared: Arc<Shared>, mut field: Field<'_>, name: String) -> Result<Track, Failure> {
    let settings = shared.settings();
    let limit = u64::from(settings.max_upload_mb) * MB;
    let room = (u64::from(settings.max_uploads_total_mb) * MB)
        .saturating_sub(folder_size(&shared.uploads).await);

    // The name on disk is random and never comes from the sender.
    let path = shared
        .uploads
        .join(format!("{:032x}", rand::random::<u128>()));
    let disk_full = |e| {
        tracing::warn!("cannot store an upload: {e}");
        Failure(ErrorCode::StorageFull)
    };
    let mut file = tokio::fs::File::create(&path).await.map_err(disk_full)?;
    let mut unfinished = Unfinished(Some(path.clone()));
    let mut size = 0;
    let mut head = Vec::with_capacity(HEAD);
    while let Some(chunk) = field
        .chunk()
        .await
        .map_err(|_| Failure(ErrorCode::BadRequest))?
    {
        size += chunk.len() as u64;
        if size > limit {
            return Err(Failure(ErrorCode::TooLarge));
        }
        if size > room {
            return Err(Failure(ErrorCode::StorageFull));
        }
        if head.len() < HEAD {
            head.extend(chunk.iter().take(HEAD - head.len()));
            if head.len() == HEAD && !is_audio(&head) {
                return Err(Failure(ErrorCode::NotAudio));
            }
        }
        file.write_all(&chunk).await.map_err(disk_full)?;
    }
    file.flush().await.map_err(disk_full)?;
    drop(file);
    if head.len() < HEAD {
        return Err(Failure(ErrorCode::NotAudio));
    }

    let found = FoundFile {
        location: path.to_string_lossy().into(),
        file_name: name,
        size,
        modified: SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map_or(0, |d| d.as_secs() as i64),
    };
    let library = shared.library.clone();
    let track = tokio::task::spawn_blocking(move || library.add_upload(found))
        .await
        .map_err(|_| Failure(ErrorCode::NotAudio))?
        .map_err(|e| match e {
            SongError::Open(e) => disk_full(e),
            SongError::Unsupported(_) | SongError::Damaged => Failure(ErrorCode::NotAudio),
        })?;
    unfinished.0 = None;
    Ok(track)
}

async fn folder_size(folder: &Path) -> u64 {
    let folder = folder.to_path_buf();
    let size = tokio::task::spawn_blocking(move || {
        let files = std::fs::read_dir(folder)?;
        Ok::<_, std::io::Error>(
            files
                .flatten()
                .filter_map(|f| f.metadata().ok())
                .map(|m| m.len())
                .sum(),
        )
    });
    // When the folder cannot be read, refuse uploads instead of guessing.
    size.await.ok().and_then(Result::ok).unwrap_or(u64::MAX)
}

/// Looks at the first bytes. The file name proves nothing.
fn is_audio(head: &[u8]) -> bool {
    let mpeg = head[0] == 0xff && head[1] & 0xe0 == 0xe0;
    let wave = head.starts_with(b"RIFF") && &head[8..12] == b"WAVE";
    let mp4 = &head[4..8] == b"ftyp";
    mpeg || wave
        || mp4
        || [&b"ID3"[..], b"fLaC", b"OggS"]
            .iter()
            .any(|m| head.starts_with(m))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn recognises_audio_by_content() {
        for head in [
            &b"ID3\x04\0\0\0\0\0\0\0\0"[..],
            b"\xff\xfb\x90\x64\0\0\0\0\0\0\0\0",
            b"fLaC\0\0\0\x22\0\0\0\0",
            b"OggS\0\x02\0\0\0\0\0\0",
            b"RIFF\0\0\0\0WAVE",
            b"\0\0\0\x20ftypM4A ",
        ] {
            assert!(is_audio(head), "{head:?}");
        }
        for head in [
            &b"<html><body>"[..],
            b"PK\x03\x04\0\0\0\0\0\0\0\0",
            b"RIFF\0\0\0\0AVI ",
            b"\x7fELF\0\0\0\0\0\0\0\0",
        ] {
            assert!(!is_audio(head), "{head:?}");
        }
    }
}

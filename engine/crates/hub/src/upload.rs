//! Songs that members send.

use std::path::Path;
use std::sync::Arc;
use std::sync::atomic::{AtomicU64, Ordering::Relaxed};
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

/// Bytes of all stored uploads and of those on their way.
pub struct Storage {
    used: AtomicU64,
}

impl Storage {
    pub fn measure(folder: &Path) -> std::io::Result<Self> {
        let mut used = 0;
        for file in std::fs::read_dir(folder)? {
            used += file?.metadata()?.len();
        }
        Ok(Self {
            used: AtomicU64::new(used),
        })
    }

    fn take(&self, bytes: u64, limit: u64) -> bool {
        let add = |used: u64| used.checked_add(bytes).filter(|total| *total <= limit);
        self.used.try_update(Relaxed, Relaxed, add).is_ok()
    }

    pub fn give_back(&self, bytes: u64) {
        self.used.fetch_sub(bytes, Relaxed);
    }
}

/// Removes the file and frees its room, unless it was kept.
struct Unfinished<'a> {
    path: &'a Path,
    storage: &'a Storage,
    size: u64,
    kept: bool,
}

impl Drop for Unfinished<'_> {
    fn drop(&mut self) {
        if !self.kept {
            let _ = std::fs::remove_file(self.path);
            self.storage.give_back(self.size);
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
    let total_limit = u64::from(settings.max_uploads_total_mb) * MB;

    // The name on disk is random and never comes from the sender.
    let path = shared
        .uploads
        .join(format!("{:032x}", rand::random::<u128>()));
    let disk_full = |e| {
        tracing::warn!("cannot store an upload: {e}");
        Failure(ErrorCode::StorageFull)
    };
    let mut file = tokio::fs::File::create(&path).await.map_err(disk_full)?;
    let mut upload = Unfinished {
        path: &path,
        storage: &shared.storage,
        size: 0,
        kept: false,
    };
    let mut head = Vec::with_capacity(HEAD);
    while let Some(chunk) = field
        .chunk()
        .await
        .map_err(|_| Failure(ErrorCode::BadRequest))?
    {
        let bytes = chunk.len() as u64;
        if upload.size + bytes > limit {
            return Err(Failure(ErrorCode::TooLarge));
        }
        if !shared.storage.take(bytes, total_limit) {
            return Err(Failure(ErrorCode::StorageFull));
        }
        upload.size += bytes;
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
        size: upload.size,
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
    upload.kept = true;
    Ok(track)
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
    fn many_uploads_share_one_limit() {
        let folder = tempfile::tempdir().unwrap();
        std::fs::write(folder.path().join("old"), [0; 400]).unwrap();
        let storage = Storage::measure(folder.path()).unwrap();
        assert!(storage.take(300, 1000) && storage.take(300, 1000));
        assert!(!storage.take(1, 1000) && !storage.take(u64::MAX, 1000));
        storage.give_back(300);
        assert!(storage.take(300, 1000));
    }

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

//! The songs on the host phone, plus songs that members uploaded.

use std::collections::{BTreeMap, HashMap};
use std::fs::File;
use std::path::PathBuf;
use std::sync::Arc;

use parking_lot::RwLock;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use wifivc_common::model::{LibraryPage, Track};
use wifivc_common::store;

use crate::song::{SongError, read_info};

pub const PAGE_SIZE: u32 = 50;

/// Opens a song by its location: an Android content address, or a path.
pub trait TrackOpener: Send + Sync {
    fn open(&self, location: &str) -> std::io::Result<File>;
}

/// One file that the phone found in a music folder.
#[derive(Debug, Clone)]
pub struct FoundFile {
    pub location: String,
    pub file_name: String,
    pub size: u64,
    pub modified: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ScanProgress {
    pub done: usize,
    pub total: usize,
    pub unreadable: usize,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct Entry {
    track: Track,
    location: String,
    file_name: String,
    size: u64,
    modified: i64,
}

pub struct Library {
    file: PathBuf,
    opener: Arc<dyn TrackOpener>,
    entries: RwLock<BTreeMap<String, Entry>>,
}

impl Library {
    pub fn load(file: PathBuf, opener: Arc<dyn TrackOpener>) -> Self {
        let entries = store::load(&file);
        Self {
            file,
            opener,
            entries: RwLock::new(entries),
        }
    }

    /// Makes the folder songs match `found`. Files that did not change are not
    /// read again. Uploads stay. Slow: call it from a worker thread.
    pub fn scan(&self, found: Vec<FoundFile>, mut progress: impl FnMut(ScanProgress)) {
        let mut old: HashMap<String, Entry> = self
            .entries
            .read()
            .iter()
            .filter(|(_, e)| !e.track.uploaded)
            .map(|(id, e)| (id.clone(), e.clone()))
            .collect();
        let mut state = ScanProgress {
            done: 0,
            total: found.len(),
            unreadable: 0,
        };
        let mut fresh = BTreeMap::new();
        for file in found {
            let id = id_of(&file.location);
            let known = old.remove(&id);
            match known.filter(|e| e.size == file.size && e.modified == file.modified) {
                Some(entry) => drop(fresh.insert(id, entry)),
                None => match self.read_entry(&id, file, false) {
                    Ok(entry) => drop(fresh.insert(id, entry)),
                    Err(e) => {
                        tracing::info!("skipped a file: {e}");
                        state.unreadable += 1;
                    }
                },
            }
            state.done += 1;
            progress(state);
        }
        let mut entries = self.entries.write();
        entries.retain(|_, e| e.track.uploaded);
        entries.extend(fresh);
        self.save(&entries);
    }

    /// Adds an uploaded file. Fails when it is not music.
    pub fn add_upload(&self, file: FoundFile) -> Result<Track, SongError> {
        let id = id_of(&file.location);
        let entry = self.read_entry(&id, file, true)?;
        let track = entry.track.clone();
        let mut entries = self.entries.write();
        entries.insert(id, entry);
        self.save(&entries);
        Ok(track)
    }

    /// Removes all uploads and returns their locations, so the files can go too.
    pub fn remove_uploads(&self) -> Vec<String> {
        let mut entries = self.entries.write();
        let gone = entries
            .values()
            .filter(|e| e.track.uploaded)
            .map(|e| e.location.clone())
            .collect();
        entries.retain(|_, e| !e.track.uploaded);
        self.save(&entries);
        gone
    }

    pub fn get(&self, id: &str) -> Option<Track> {
        self.entries.read().get(id).map(|e| e.track.clone())
    }

    pub fn len(&self) -> usize {
        self.entries.read().len()
    }

    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }

    /// Opens a song for playing. Also returns its file name.
    pub fn open(&self, id: &str) -> std::io::Result<(File, String)> {
        let (location, name) = self
            .entries
            .read()
            .get(id)
            .map(|e| (e.location.clone(), e.file_name.clone()))
            .ok_or(std::io::ErrorKind::NotFound)?;
        Ok((self.opener.open(&location)?, name))
    }

    /// Every word of `query` must appear in the title, artist or file name.
    pub fn search(&self, query: &str, page: u32) -> LibraryPage {
        let words: Vec<String> = query.split_whitespace().map(str::to_lowercase).collect();
        let entries = self.entries.read();
        let mut hits: Vec<(String, &Entry)> = entries
            .values()
            .filter_map(|e| {
                let artist = e.track.artist.as_deref().unwrap_or("");
                let text = format!("{} {artist} {}", e.track.title, e.file_name).to_lowercase();
                words
                    .iter()
                    .all(|w| text.contains(w))
                    .then(|| (e.track.title.to_lowercase(), e))
            })
            .collect();
        hits.sort_by(|a, b| a.0.cmp(&b.0).then_with(|| a.1.track.id.cmp(&b.1.track.id)));
        LibraryPage {
            total: hits.len() as u32,
            page,
            page_size: PAGE_SIZE,
            tracks: hits
                .iter()
                .skip(page.saturating_mul(PAGE_SIZE) as usize)
                .take(PAGE_SIZE as usize)
                .map(|(_, e)| e.track.clone())
                .collect(),
        }
    }

    fn read_entry(&self, id: &str, file: FoundFile, uploaded: bool) -> Result<Entry, SongError> {
        let info = read_info(self.opener.open(&file.location)?, &file.file_name)?;
        let stem = file
            .file_name
            .rsplit_once('.')
            .map_or(file.file_name.as_str(), |(s, _)| s);
        let title = info
            .title
            .unwrap_or_else(|| wifivc_common::text::clean(stem, 200));
        let track = Track {
            id: id.into(),
            title,
            artist: info.artist,
            duration_ms: info.duration_ms,
            uploaded,
        };
        Ok(Entry {
            track,
            location: file.location,
            file_name: file.file_name,
            size: file.size,
            modified: file.modified,
        })
    }

    fn save(&self, entries: &BTreeMap<String, Entry>) {
        if let Err(e) = store::save(&self.file, entries) {
            tracing::warn!("cannot save the song list: {e}");
        }
    }
}

/// The same file keeps its id across scans, and the id says nothing about where
/// the file is.
fn id_of(location: &str) -> String {
    Sha256::digest(location)
        .iter()
        .take(8)
        .map(|b| format!("{b:02x}"))
        .collect()
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;
    use crate::song::tests::write_tone;
    use std::path::Path;
    use std::sync::atomic::{AtomicUsize, Ordering::Relaxed};

    /// Opens plain paths and counts how often.
    #[derive(Default)]
    pub struct PathOpener(pub AtomicUsize);

    impl TrackOpener for PathOpener {
        fn open(&self, location: &str) -> std::io::Result<File> {
            self.0.fetch_add(1, Relaxed);
            File::open(location)
        }
    }

    pub fn found(path: &Path) -> FoundFile {
        FoundFile {
            location: path.to_string_lossy().into(),
            file_name: path.file_name().unwrap().to_string_lossy().into(),
            size: std::fs::metadata(path).map_or(0, |m| m.len()),
            modified: 1,
        }
    }

    #[test]
    fn scans_once_and_follows_changes() {
        let folder = tempfile::tempdir().unwrap();
        let a = write_tone(folder.path(), "Blue Run.wav", 48_000, 0.2, 440.0);
        let b = write_tone(folder.path(), "첫눈.wav", 48_000, 0.2, 440.0);
        let bad = folder.path().join("notes.mp3");
        std::fs::write(&bad, "no music").unwrap();

        let opener = Arc::new(PathOpener::default());
        let list = folder.path().join("library.json");
        let library = Library::load(list.clone(), opener.clone());
        let mut last = None;
        library.scan(vec![found(&a), found(&b), found(&bad)], |p| last = Some(p));
        assert_eq!(
            last,
            Some(ScanProgress {
                done: 3,
                total: 3,
                unreadable: 1
            })
        );
        assert_eq!(library.len(), 2);

        let opened = opener.0.load(Relaxed);
        library.scan(vec![found(&a), found(&b)], |_| {});
        assert_eq!(
            opener.0.load(Relaxed),
            opened,
            "unchanged files are not read again"
        );

        let reloaded = Library::load(list, opener);
        assert_eq!(reloaded.search("첫눈", 0).total, 1);
        assert_eq!(reloaded.search("RUN blue", 0).tracks[0].title, "Blue Run");
        assert_eq!(reloaded.search("nothing", 0).total, 0);
        reloaded.scan(vec![found(&b)], |_| {});
        assert_eq!(reloaded.len(), 1, "a removed file leaves the list");
    }

    #[test]
    fn uploads_stay_through_a_scan() {
        let folder = tempfile::tempdir().unwrap();
        let song = write_tone(folder.path(), "up.wav", 48_000, 0.2, 440.0);
        let opener = Arc::new(PathOpener::default());
        let library = Library::load(folder.path().join("l.json"), opener);
        let track = library.add_upload(found(&song)).unwrap();
        assert!(track.uploaded);
        library.scan(vec![], |_| {});
        assert_eq!(library.get(&track.id), Some(track));
        assert_eq!(library.remove_uploads().len(), 1);
        assert!(library.is_empty());
    }
}

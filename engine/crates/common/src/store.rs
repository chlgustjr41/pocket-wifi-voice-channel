//! Small JSON files in the app's private folder.

use std::fs;
use std::io::{self, Write};
use std::path::Path;

use serde::Serialize;
use serde::de::DeserializeOwned;

/// Reads `path`. A missing or damaged file gives the default value: losing a
/// queue must never stop the app from starting.
pub fn load<T: DeserializeOwned + Default>(path: &Path) -> T {
    let text = match fs::read(path) {
        Ok(text) => text,
        Err(e) if e.kind() == io::ErrorKind::NotFound => return T::default(),
        Err(e) => {
            tracing::warn!("cannot read {}: {e}", path.display());
            return T::default();
        }
    };
    serde_json::from_slice(&text).unwrap_or_else(|e| {
        tracing::warn!("{} is damaged, starting fresh: {e}", path.display());
        T::default()
    })
}

/// Writes to a new file first and then renames it, so that a crash or an empty
/// battery leaves either the old or the new content, never half of it.
pub fn save<T: Serialize>(path: &Path, value: &T) -> io::Result<()> {
    if let Some(folder) = path.parent() {
        fs::create_dir_all(folder)?;
    }
    let temporary = path.with_extension("tmp");
    let mut file = fs::File::create(&temporary)?;
    file.write_all(&serde_json::to_vec(value)?)?;
    file.sync_all()?;
    drop(file);
    fs::rename(&temporary, path)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trip_and_damage() {
        let folder = tempfile::tempdir().unwrap();
        let path = folder.path().join("deep/list.json");
        assert_eq!(load::<Vec<u32>>(&path), Vec::<u32>::new());
        save(&path, &vec![1, 2, 3]).unwrap();
        save(&path, &vec![4]).unwrap();
        assert_eq!(load::<Vec<u32>>(&path), [4]);
        fs::write(&path, "[4, 5").unwrap();
        assert_eq!(load::<Vec<u32>>(&path), Vec::<u32>::new());
    }
}

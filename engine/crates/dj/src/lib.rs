//! The DJ: plays the host's music files, or the sound of another app, into the
//! voice channel.

mod library;
mod player;
mod queue;
mod song;

pub use library::{FoundFile, Library, ScanProgress, TrackOpener};
pub use player::{Dj, DjError, DjOutput, DjSettings, DjSnapshot, DjStats};
pub use queue::MAX_QUEUE;
pub use song::{SongError, SongInfo, read_info};

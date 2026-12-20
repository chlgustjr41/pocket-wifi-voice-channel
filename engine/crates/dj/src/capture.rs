//! Another app on this phone that plays instead of the queue.

use std::collections::VecDeque;
use std::time::{Duration, Instant};

use wifivc_audio::FRAME;
use wifivc_common::model::{AppPlayer, AppSong, OtherApp, PlayerStatus, QueueItem, Track};
use wifivc_common::text::clean;

use crate::votes::Votes;

/// Captured sound waits this long before it is sent, to bridge small gaps.
const PRIME: usize = FRAME * 4;
const LIMIT: usize = FRAME * 25;
/// Everybody gets the playlist, so a long one is cut around the current song.
const MAX_PLAYLIST: usize = 100;
const SONGS_BEFORE: usize = 20;
const MAX_TEXT: usize = 200;
/// Some apps tell their position every second. Only a real jump is news.
const SMALL_DRIFT: Duration = Duration::from_millis(1500);

pub struct Capture {
    pub votes: Votes,
    /// 48 kHz mono sound that waits to be sent.
    sound: VecDeque<f32>,
    player: AppPlayer,
    /// The moment of `player.position_ms`.
    seen_at: Instant,
    /// The number of the current song. No other song has the same.
    song: u64,
}

impl Capture {
    pub fn new() -> Self {
        Self {
            votes: Votes::default(),
            sound: VecDeque::new(),
            player: AppPlayer::default(),
            seen_at: Instant::now(),
            song: 0,
        }
    }

    pub fn push(&mut self, samples: impl Iterator<Item = f32>) {
        self.sound.extend(samples);
        let extra = self.sound.len().saturating_sub(LIMIT);
        self.sound.drain(..extra);
    }

    /// The next 20 ms, if there is enough sound.
    pub fn frame(&mut self, on_air: bool) -> Option<[f32; FRAME]> {
        if self.sound.len() < if on_air { FRAME } else { PRIME } {
            return None;
        }
        let mut frame = [0.0; FRAME];
        for (to, from) in frame.iter_mut().zip(self.sound.drain(..FRAME)) {
            *to = from;
        }
        Some(frame)
    }

    /// Takes over what the app plays now. Returns false when that is no news.
    pub fn set_player(&mut self, player: AppPlayer, new_id: impl FnOnce() -> u64) -> bool {
        let mut player = tidy(player);
        let drift = self.position_ms().abs_diff(player.position_ms);
        let position = std::mem::replace(&mut player.position_ms, self.player.position_ms);
        if player == self.player && Duration::from_millis(drift) <= SMALL_DRIFT {
            return false;
        }
        player.position_ms = position;
        let song = |p: &AppPlayer| (p.app.current.clone(), p.title.clone(), p.artist.clone());
        if song(&player) != song(&self.player) {
            self.song = new_id();
            self.votes.clear();
        }
        self.player = player;
        self.seen_at = Instant::now();
        true
    }

    pub fn status(&self) -> PlayerStatus {
        if self.player.playing || self.player.app.name.is_none() {
            PlayerStatus::Playing
        } else {
            PlayerStatus::Paused
        }
    }

    pub fn item(&self) -> Option<QueueItem> {
        Some(QueueItem {
            id: self.song,
            track: Track {
                id: String::new(),
                title: self.player.title.clone()?,
                artist: self.player.artist.clone(),
                duration_ms: self.player.duration_ms,
                uploaded: false,
            },
            added_by: self.player.app.name.clone().unwrap_or_default(),
            added_by_id: String::new(),
        })
    }

    pub fn position_ms(&self) -> u64 {
        let mut position = self.player.position_ms;
        if self.player.playing {
            position += self.seen_at.elapsed().as_millis() as u64;
        }
        match self.player.duration_ms {
            0 => position,
            length => position.min(length),
        }
    }

    pub fn app(&self) -> OtherApp {
        self.player.app.clone()
    }
}

/// The texts come from another app and go to every screen.
fn tidy(mut player: AppPlayer) -> AppPlayer {
    let text = |t: Option<String>| t.map(|t| clean(&t, MAX_TEXT)).filter(|t| !t.is_empty());
    let app = &mut player.app;
    app.name = text(app.name.take());
    let current = |s: &AppSong| Some(&s.id) == app.current.as_ref();
    let at = app.playlist.iter().position(current).unwrap_or(0);
    let last_start = app.playlist.len().saturating_sub(MAX_PLAYLIST);
    let songs = std::mem::take(&mut app.playlist).into_iter();
    app.playlist = songs
        .skip(at.saturating_sub(SONGS_BEFORE).min(last_start))
        .take(MAX_PLAYLIST)
        .filter_map(|s| {
            Some(AppSong {
                title: text(Some(s.title))?,
                artist: text(s.artist),
                ..s
            })
        })
        .collect();
    player.title = text(player.title);
    player.artist = text(player.artist);
    player
}

#[cfg(test)]
mod tests {
    use super::*;

    fn song(id: usize) -> AppSong {
        AppSong {
            id: id.to_string(),
            title: format!("Song {id}"),
            artist: None,
        }
    }

    fn playing(id: usize, songs: usize) -> AppPlayer {
        AppPlayer {
            app: OtherApp {
                name: Some("Test Player".into()),
                playlist: (0..songs).map(song).collect(),
                current: Some(id.to_string()),
                ..OtherApp::default()
            },
            playing: true,
            title: Some(format!("Song {id}")),
            duration_ms: 60_000,
            ..AppPlayer::default()
        }
    }

    #[test]
    fn only_news_is_told() {
        let mut c = Capture::new();
        assert_eq!(
            c.status(),
            PlayerStatus::Playing,
            "its sound is all we know"
        );
        assert_eq!(c.item(), None);
        assert!(c.set_player(playing(3, 10), || 7));
        assert!(!c.set_player(playing(3, 10), || panic!("the same song")));
        let slightly_off = AppPlayer {
            position_ms: 900,
            ..playing(3, 10)
        };
        assert!(!c.set_player(slightly_off, || panic!("the same song")));
        let moved = AppPlayer {
            position_ms: 90_000,
            ..playing(3, 10)
        };
        assert!(c.set_player(moved, || panic!("the same song")));
        assert_eq!(c.position_ms(), 60_000, "never behind the end");
        let paused = AppPlayer {
            playing: false,
            position_ms: 30_000,
            ..playing(3, 10)
        };
        assert!(c.set_player(paused, || panic!("the same song")));
        assert_eq!(c.status(), PlayerStatus::Paused);
        assert_eq!(c.position_ms(), 30_000);
        assert_eq!(c.item().unwrap().id, 7);
    }

    #[test]
    fn votes_belong_to_one_song_of_the_app() {
        let mut c = Capture::new();
        c.set_player(playing(1, 5), || 1);
        assert!(!c.votes.toggle("a", 3));
        let paused = AppPlayer {
            playing: false,
            ..playing(1, 5)
        };
        c.set_player(paused, || panic!("the same song"));
        assert_eq!(c.votes.count(), 1);
        c.set_player(playing(2, 5), || 2);
        assert_eq!(c.votes.count(), 0);
    }

    #[test]
    fn a_long_playlist_is_cut_around_the_song() {
        let shown = |id, songs| {
            let mut c = Capture::new();
            c.set_player(playing(id, songs), || 1);
            let list = c.app().playlist;
            let ids = |s: Option<&AppSong>| s.unwrap().id.parse::<usize>().unwrap();
            (ids(list.first()), ids(list.last()))
        };
        assert_eq!(shown(5, 40), (0, 39));
        assert_eq!(shown(5, 500), (0, 99));
        assert_eq!(shown(250, 500), (230, 329));
        assert_eq!(shown(499, 500), (400, 499));
    }

    #[test]
    fn texts_of_the_app_are_cleaned() {
        let mut c = Capture::new();
        let mut player = playing(0, 2);
        player.title = Some(format!("\u{202e}{}", "x".repeat(900)));
        player.artist = Some(" \u{0} ".into());
        player.app.playlist[1].title = String::new();
        c.set_player(player, || 1);
        let track = c.item().unwrap().track;
        assert_eq!(track.title, "x".repeat(MAX_TEXT));
        assert_eq!(track.artist, None);
        assert_eq!(c.app().playlist.len(), 1);
    }
}

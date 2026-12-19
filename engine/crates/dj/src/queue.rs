//! What plays now and what plays next. Pure logic, no sound.

use std::collections::BTreeSet;

use rand::seq::SliceRandom;
use serde::{Deserialize, Serialize};
use wifivc_common::model::{QueueItem, Repeat, Track};

pub const MAX_QUEUE: usize = 200;
const MAX_HISTORY: usize = 50;

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Queue {
    pub current: Option<QueueItem>,
    /// Exactly the order people see and hear. Shuffle changes this list instead
    /// of surprising them later.
    pub upcoming: Vec<QueueItem>,
    history: Vec<QueueItem>,
    pub shuffle: bool,
    pub repeat: Repeat,
    last_id: u64,
    #[serde(skip)]
    votes: BTreeSet<String>,
}

impl Queue {
    /// Returns `None` when the queue is full.
    pub fn add(&mut self, track: Track, by: &str, by_id: &str) -> Option<QueueItem> {
        if self.upcoming.len() >= MAX_QUEUE {
            return None;
        }
        self.last_id += 1;
        let item = QueueItem {
            id: self.last_id,
            track,
            added_by: by.into(),
            added_by_id: by_id.into(),
        };
        self.upcoming.push(item.clone());
        Some(item)
    }

    pub fn find(&self, id: u64) -> Option<&QueueItem> {
        self.upcoming.iter().find(|i| i.id == id)
    }

    pub fn remove(&mut self, id: u64) -> bool {
        let before = self.upcoming.len();
        self.upcoming.retain(|i| i.id != id);
        self.upcoming.len() != before
    }

    pub fn move_to(&mut self, id: u64, to: usize) -> bool {
        let Some(from) = self.upcoming.iter().position(|i| i.id == id) else {
            return false;
        };
        let item = self.upcoming.remove(from);
        self.upcoming.insert(to.min(self.upcoming.len()), item);
        true
    }

    pub fn clear(&mut self) {
        self.upcoming.clear();
    }

    pub fn set_shuffle(&mut self, shuffle: bool) {
        if shuffle && !self.shuffle {
            self.upcoming.shuffle(&mut rand::rng());
        }
        self.shuffle = shuffle;
    }

    /// Moves on. `finished` is true when the song played to its end, which is
    /// the only case where "repeat one" applies.
    pub fn advance(&mut self, finished: bool) -> Option<&QueueItem> {
        self.votes.clear();
        if finished && self.repeat == Repeat::One && self.current.is_some() {
            return self.current.as_ref();
        }
        if let Some(done) = self.current.take() {
            if self.repeat == Repeat::All {
                self.upcoming.push(done.clone());
            }
            self.history.push(done);
            if self.history.len() > MAX_HISTORY {
                self.history.remove(0);
            }
        }
        if !self.upcoming.is_empty() {
            self.current = Some(self.upcoming.remove(0));
        }
        self.current.as_ref()
    }

    /// Goes back one song. Returns false when there is no earlier one.
    pub fn back(&mut self) -> bool {
        let Some(earlier) = self.history.pop() else {
            return false;
        };
        self.votes.clear();
        // With "repeat all" the same song also waits at the end of the queue.
        self.upcoming.retain(|i| i.id != earlier.id);
        if let Some(current) = self.current.replace(earlier) {
            self.upcoming.insert(0, current);
        }
        true
    }

    /// Adds or takes back a vote. Returns true when the song should be skipped.
    pub fn vote(&mut self, voter: &str, people: usize) -> bool {
        if self.current.is_none() {
            return false;
        }
        if !self.votes.remove(voter) {
            self.votes.insert(voter.into());
        }
        let enough = self.votes.len() >= votes_needed(people);
        if enough {
            // One majority skips one song, also when more votes are on the way.
            self.votes.clear();
        }
        enough
    }

    pub fn vote_count(&self) -> usize {
        self.votes.len()
    }

    /// Forgets votes of people who are gone.
    pub fn keep_votes(&mut self, present: impl Fn(&str) -> bool) {
        self.votes.retain(|v| present(v));
    }
}

/// More than half of the people who are here.
pub fn votes_needed(people: usize) -> usize {
    people / 2 + 1
}

#[cfg(test)]
mod tests {
    use super::*;

    fn track(name: &str) -> Track {
        Track {
            id: name.into(),
            title: name.into(),
            artist: None,
            duration_ms: 1000,
            uploaded: false,
        }
    }

    fn queue(names: &[&str]) -> Queue {
        let mut q = Queue::default();
        for n in names {
            q.add(track(n), "Mina", "w:1").unwrap();
        }
        q
    }

    fn titles(q: &Queue) -> Vec<&str> {
        q.upcoming.iter().map(|i| i.track.title.as_str()).collect()
    }

    fn now(q: &Queue) -> Option<&str> {
        q.current.as_ref().map(|i| i.track.title.as_str())
    }

    #[test]
    fn plays_in_order_and_stops() {
        let mut q = queue(&["a", "b"]);
        q.advance(false);
        assert_eq!((now(&q), titles(&q)), (Some("a"), vec!["b"]));
        q.advance(true);
        assert_eq!(now(&q), Some("b"));
        assert!(q.advance(true).is_none());
    }

    #[test]
    fn repeat_modes() {
        let mut q = queue(&["a", "b"]);
        q.repeat = Repeat::One;
        q.advance(false);
        q.advance(true);
        assert_eq!(now(&q), Some("a"), "repeats when the song ends");
        q.advance(false);
        assert_eq!(now(&q), Some("b"), "but the skip button still skips");
        q.repeat = Repeat::All;
        q.advance(true);
        assert_eq!(
            (now(&q), titles(&q)),
            (Some("b"), vec![]),
            "the only song starts again"
        );
    }

    #[test]
    fn going_back_keeps_the_order() {
        let mut q = queue(&["a", "b", "c"]);
        assert!(!q.back());
        q.advance(false);
        q.advance(true);
        assert!(q.back());
        assert_eq!((now(&q), titles(&q)), (Some("a"), vec!["b", "c"]));
    }

    #[test]
    fn move_remove_and_limit() {
        let mut q = queue(&["a", "b", "c"]);
        let c = q.upcoming[2].id;
        assert!(q.move_to(c, 0));
        assert_eq!(titles(&q), ["c", "a", "b"]);
        assert!(q.move_to(c, 99));
        assert_eq!(titles(&q), ["a", "b", "c"]);
        assert!(q.remove(c) && !q.remove(c));
        for _ in 0..MAX_QUEUE {
            q.add(track("x"), "m", "m");
        }
        assert_eq!(q.upcoming.len(), MAX_QUEUE);
    }

    #[test]
    fn skip_needs_more_than_half() {
        assert_eq!([1, 2, 3, 4, 5].map(votes_needed), [1, 2, 2, 3, 3]);
        let mut q = queue(&["a", "b"]);
        assert!(!q.vote("x", 1), "nothing plays yet");
        q.advance(false);
        assert!(!q.vote("x", 3));
        assert!(!q.vote("x", 3), "a second press takes the vote back");
        assert_eq!(q.vote_count(), 0);
        assert!(!q.vote("x", 3));
        assert!(q.vote("y", 3));
        assert!(!q.vote("z", 3), "a late vote must not skip twice");
        q.advance(false);
        assert_eq!(q.vote_count(), 0, "votes belong to one song");
    }

    #[test]
    fn votes_of_people_who_left_do_not_count() {
        let mut q = queue(&["a"]);
        q.advance(false);
        q.vote("x", 5);
        q.vote("y", 5);
        q.keep_votes(|v| v == "y");
        assert_eq!(q.vote_count(), 1);
    }

    #[test]
    fn shuffle_keeps_every_song() {
        let names: Vec<String> = (0..50).map(|i| i.to_string()).collect();
        let mut q = queue(&names.iter().map(String::as_str).collect::<Vec<_>>());
        q.set_shuffle(true);
        assert_ne!(titles(&q), names, "still in the old order");
        let mut sorted: Vec<u32> = titles(&q).iter().map(|t| t.parse().unwrap()).collect();
        sorted.sort_unstable();
        assert_eq!(sorted, (0..50).collect::<Vec<_>>());
    }
}

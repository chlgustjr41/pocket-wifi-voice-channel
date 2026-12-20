//! Votes to skip one song.

use std::collections::BTreeSet;

#[derive(Debug, Clone, Default)]
pub struct Votes(BTreeSet<String>);

impl Votes {
    /// Adds or takes back a vote. Returns true when the song should be skipped.
    pub fn toggle(&mut self, voter: &str, people: usize) -> bool {
        if !self.0.remove(voter) {
            self.0.insert(voter.into());
        }
        let enough = self.0.len() >= votes_needed(people);
        if enough {
            // One majority skips one song, also when more votes are on the way.
            self.clear();
        }
        enough
    }

    pub fn count(&self) -> usize {
        self.0.len()
    }

    pub fn clear(&mut self) {
        self.0.clear();
    }

    /// Forgets votes of people who are gone.
    pub fn keep(&mut self, present: impl Fn(&str) -> bool) {
        self.0.retain(|v| present(v));
    }
}

/// More than half of the people who are here.
pub fn votes_needed(people: usize) -> usize {
    people / 2 + 1
}

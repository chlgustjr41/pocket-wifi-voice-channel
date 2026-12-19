//! Notices when other riders vanish and return.

use std::collections::{HashMap, HashSet};
use std::time::{Duration, Instant};

use wifivc_common::model::RangeChange;

/// The same alert about the same rider comes at most this often.
const SAME_ALERT: Duration = Duration::from_secs(20);
/// After this long, a returning rider is simply somebody who joins.
const FORGET_AFTER: Duration = Duration::from_secs(3600);

#[derive(Default)]
pub struct Riders {
    said_goodbye: HashSet<String>,
    gone: HashMap<String, Instant>,
    alerts: HashMap<(String, u8), Instant>,
}

impl Riders {
    pub fn goodbye(&mut self, name: &str) {
        self.said_goodbye.insert(name.into());
    }

    /// Call it when the last login of a rider ends.
    pub fn left(&mut self, name: &str, kicked: bool, now: Instant) -> Option<RangeChange> {
        if self.said_goodbye.remove(name) || kicked {
            return None;
        }
        self.gone.insert(name.into(), now);
        self.alert(name, RangeChange::Left, now)
    }

    /// Call it when a rider appears who was not here.
    pub fn joined(&mut self, name: &str, now: Instant) -> Option<RangeChange> {
        self.said_goodbye.remove(name);
        let since = self.gone.remove(name)?;
        (now.duration_since(since) < FORGET_AFTER).then_some(())?;
        self.alert(name, RangeChange::Back, now)
    }

    /// Passes on an alert unless the same one came a moment ago.
    pub fn alert(&mut self, name: &str, change: RangeChange, now: Instant) -> Option<RangeChange> {
        self.alerts
            .retain(|_, at| now.duration_since(*at) < SAME_ALERT);
        let key = (name.to_string(), change as u8);
        if self.alerts.contains_key(&key) {
            return None;
        }
        self.alerts.insert(key, now);
        Some(change)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn vanishing_and_returning() {
        let mut riders = Riders::default();
        let now = Instant::now();
        assert_eq!(riders.joined("Mina", now), None, "a normal join");
        assert_eq!(riders.left("Mina", false, now), Some(RangeChange::Left));
        assert_eq!(riders.joined("Mina", now), Some(RangeChange::Back));
        assert_eq!(
            riders.left("Mina", false, now),
            None,
            "not twice in a moment"
        );
        let later = now + Duration::from_secs(21);
        assert_eq!(riders.joined("Mina", later), Some(RangeChange::Back));
    }

    #[test]
    fn leaving_on_purpose_is_quiet() {
        let mut riders = Riders::default();
        let now = Instant::now();
        riders.goodbye("Mina");
        assert_eq!(riders.left("Mina", false, now), None);
        assert_eq!(riders.joined("Mina", now), None);
        assert_eq!(riders.left("Mina", true, now), None, "kicked");
        assert_eq!(riders.left("Mina", false, now), Some(RangeChange::Left));
        let next_day = now + Duration::from_secs(90_000);
        assert_eq!(riders.joined("Mina", next_day), None);
    }
}

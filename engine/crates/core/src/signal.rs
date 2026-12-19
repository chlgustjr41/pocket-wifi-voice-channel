//! Judges the Wi-Fi signal of this phone.

use std::collections::VecDeque;
use std::time::{Duration, Instant};

const WINDOW: Duration = Duration::from_secs(5);

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SignalLevel {
    Unknown,
    Good,
    Weak,
    /// Voice will break soon.
    Edge,
    Lost,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct SignalLimits {
    pub weak_dbm: i32,
    pub edge_dbm: i32,
    /// The signal must be this much better before a warning ends.
    pub margin_db: i32,
}

impl Default for SignalLimits {
    fn default() -> Self {
        Self {
            weak_dbm: -75,
            edge_dbm: -82,
            margin_db: 4,
        }
    }
}

pub struct SignalWatch {
    limits: SignalLimits,
    samples: VecDeque<(Instant, i32)>,
    level: SignalLevel,
}

impl SignalWatch {
    pub fn new() -> Self {
        Self {
            limits: SignalLimits::default(),
            samples: VecDeque::new(),
            level: SignalLevel::Unknown,
        }
    }

    pub fn set_limits(&mut self, limits: SignalLimits) {
        self.limits = limits;
    }

    pub fn level(&self) -> SignalLevel {
        self.level
    }

    /// Takes a new measurement; `None` means no Wi-Fi. Returns the new level
    /// when it changed.
    pub fn report(&mut self, dbm: Option<i32>, now: Instant) -> Option<SignalLevel> {
        let before = self.level;
        self.level = match dbm {
            None => {
                self.samples.clear();
                SignalLevel::Lost
            }
            Some(dbm) => {
                self.samples.push_back((now, dbm));
                while self
                    .samples
                    .front()
                    .is_some_and(|(at, _)| now.duration_since(*at) > WINDOW)
                {
                    self.samples.pop_front();
                }
                let sum: i32 = self.samples.iter().map(|(_, dbm)| dbm).sum();
                self.judge(sum as f32 / self.samples.len() as f32)
            }
        };
        (self.level != before).then_some(self.level)
    }

    fn judge(&self, dbm: f32) -> SignalLevel {
        let SignalLimits {
            weak_dbm,
            edge_dbm,
            margin_db,
        } = self.limits;
        // A level that is active already ends only above its limit plus margin.
        let margin = |active: bool| if active { margin_db } else { 0 };
        let at_edge = self.level == SignalLevel::Edge;
        let at_weak = at_edge || self.level == SignalLevel::Weak;
        if dbm <= (edge_dbm + margin(at_edge)) as f32 {
            SignalLevel::Edge
        } else if dbm <= (weak_dbm + margin(at_weak)) as f32 {
            SignalLevel::Weak
        } else {
            SignalLevel::Good
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Reports the same value long enough to fill the window.
    fn settle(watch: &mut SignalWatch, now: &mut Instant, dbm: i32) -> SignalLevel {
        for _ in 0..4 {
            *now += Duration::from_secs(2);
            watch.report(Some(dbm), *now);
        }
        watch.level()
    }

    #[test]
    fn levels_change_with_a_margin() {
        let mut watch = SignalWatch::new();
        let mut now = Instant::now();
        assert_eq!(settle(&mut watch, &mut now, -60), SignalLevel::Good);
        assert_eq!(settle(&mut watch, &mut now, -75), SignalLevel::Weak);
        assert_eq!(settle(&mut watch, &mut now, -72), SignalLevel::Weak);
        assert_eq!(settle(&mut watch, &mut now, -70), SignalLevel::Good);
        assert_eq!(settle(&mut watch, &mut now, -82), SignalLevel::Edge);
        assert_eq!(settle(&mut watch, &mut now, -79), SignalLevel::Edge);
        assert_eq!(settle(&mut watch, &mut now, -77), SignalLevel::Weak);
    }

    #[test]
    fn one_bad_value_does_not_warn_but_no_wifi_does() {
        let mut watch = SignalWatch::new();
        let mut now = Instant::now();
        settle(&mut watch, &mut now, -60);
        now += Duration::from_secs(2);
        assert_eq!(watch.report(Some(-90), now), None);
        assert_eq!(watch.report(None, now), Some(SignalLevel::Lost));
        assert_eq!(watch.report(None, now), None);
        assert_eq!(watch.report(Some(-60), now), Some(SignalLevel::Good));
    }
}

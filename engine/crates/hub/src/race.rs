//! Who is down, and the race. Riders write "/go" at the start and "/goal" at the
//! bottom, in any chat, so an iPhone with a plain Mumble app can take part too.

use std::collections::HashMap;
use std::path::PathBuf;
use std::time::{Duration, Instant};

use wifivc_common::model::{Race, RaceResult, RaceTry, RunState};
use wifivc_common::store;

/// A rider who is down goes up again some time, often without a word.
const DOWN_FOR: Duration = Duration::from_secs(15 * 60);
/// Nobody races that long. Such a rider has forgotten to write "/goal".
const LONGEST_RUN: Duration = Duration::from_secs(60 * 60);
/// Older leaderboards stay this long, so a day of races survives a restart of the app.
const KEEP_MS: u64 = 24 * 60 * 60 * 1000;
const MOST_OLDER: usize = 20;
/// Everybody gets the list after each run, so it must stay small.
const MOST_TRIES: usize = 200;
pub const COURSE_M: std::ops::RangeInclusive<u32> = 10..=20_000;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Word {
    Go,
    Goal,
}

/// The slash makes it a command. A plain "go" or "goal" is just chat.
fn word(text: &str) -> Option<Word> {
    let bare = text.trim().trim_end_matches(['!', '.', '~']).trim_end();
    match bare.to_lowercase().as_str() {
        "/go" | "/출발" => Some(Word::Go),
        "/goal" | "/도착" => Some(Word::Goal),
        _ => None,
    }
}

#[derive(Clone, Copy)]
enum Run {
    Since(Instant),
    Down(Instant),
}

struct Best {
    name: String,
    time: Duration,
    runs: u32,
}

struct Contest {
    id: u64,
    slope: Option<String>,
    course_m: Option<u32>,
    korean: bool,
    /// The fastest rider first.
    ranking: Vec<Best>,
    tries: Vec<RaceTry>,
}

#[derive(Default)]
pub struct Runs {
    /// By the name in small letters, because one person can use two devices.
    riders: HashMap<String, Run>,
    contest: Option<Contest>,
    /// The leaderboards before this one, the newest first.
    older: Vec<Race>,
    path: PathBuf,
    unsaved: bool,
}

impl Runs {
    /// With the leaderboards of the last day. One that was still on when the app ended is among them.
    pub fn load(path: PathBuf, now_ms: u64) -> Self {
        let mut older: Vec<Race> = store::load(&path);
        older.retain(|race| race.id.saturating_add(KEEP_MS) > now_ms);
        Self {
            older,
            path,
            ..Self::default()
        }
    }

    pub fn older(&self) -> &[Race] {
        &self.older
    }

    pub fn is_unsaved(&self) -> bool {
        self.unsaved
    }

    pub fn take_unsaved(&mut self) -> Option<(PathBuf, Vec<Race>)> {
        std::mem::take(&mut self.unsaved).then(|| {
            let now = self.race().filter(|race| !race.tries.is_empty());
            let all = now.into_iter().chain(self.older.iter().cloned());
            (self.path.clone(), all.collect())
        })
    }

    pub fn delete(&mut self, id: u64) -> bool {
        let before = self.older.len();
        self.older.retain(|race| race.id != id);
        let deleted = self.older.len() < before;
        self.unsaved |= deleted;
        deleted
    }

    /// Puts the leaderboard to the older ones, if somebody has a time.
    fn put_away(&mut self) {
        let Some(race) = self.race().filter(|race| !race.tries.is_empty()) else {
            return;
        };
        self.older.insert(0, race);
        self.older.truncate(MOST_OLDER);
        self.unsaved = true;
    }

    /// The time, but never the same one twice.
    fn new_id(&self, now_ms: u64) -> u64 {
        let ids = self.older.iter().map(|race| race.id);
        let last = ids.chain(self.contest.as_ref().map(|c| c.id)).max();
        now_ms.max(last.map_or(0, |id| id + 1))
    }

    /// Starts a new race and returns the rules for the chat.
    pub fn start(
        &mut self,
        slope: Option<String>,
        course_m: Option<u32>,
        korean: bool,
        now_ms: u64,
    ) -> String {
        self.riders.clear();
        self.put_away();
        let id = self.new_id(now_ms);
        let length = course_m.map(|m| format!("{m} m"));
        let about: Vec<_> = slope.clone().into_iter().chain(length).collect();
        let about = if about.is_empty() {
            String::new()
        } else {
            format!(" ({})", about.join(", "))
        };
        self.contest = Some(Contest {
            id,
            slope,
            course_m,
            korean,
            ranking: Vec::new(),
            tries: Vec::new(),
        });
        if korean {
            format!(
                "레이스를 시작합니다{about}. 출발할 때 /go, 도착하면 /goal이라고 채팅에 쓰세요. 기록, 순위, 예상 속도를 여기에 알려 드립니다. 멈춘 상태에서만 쓰세요."
            )
        } else {
            format!(
                "The race is on{about}. Write /go in the chat when you start and /goal when you are down. Your time, rank and estimated speed appear here. Only write while you stand still."
            )
        }
    }

    /// Ends the race and returns the result for the chat.
    pub fn stop(&mut self) -> Option<String> {
        self.put_away();
        let contest = self.contest.take()?;
        self.riders.retain(|_, run| matches!(run, Run::Down(_)));
        let list = contest.list();
        Some(match (contest.korean, list.is_empty()) {
            (true, true) => "레이스가 끝났습니다. 기록이 없습니다.".into(),
            (true, false) => format!("레이스가 끝났습니다. {}", list.join(", ")),
            (false, true) => "The race is over. Nobody has a time.".into(),
            (false, false) => format!("The race is over. {}", list.join(", ")),
        })
    }

    /// Begins an empty ranking on the same slope and returns the old one for the chat.
    /// Who is on the way down now counts for the new one. `None` when there is nothing to reset.
    pub fn reset(&mut self, now_ms: u64) -> Option<String> {
        let id = self.new_id(now_ms);
        let list = self.contest.as_ref()?.list();
        if list.is_empty() {
            return None;
        }
        self.put_away();
        let contest = self.contest.as_mut()?;
        contest.id = id;
        contest.ranking.clear();
        contest.tries.clear();
        Some(if contest.korean {
            format!("새 순위를 시작합니다. 이전 순위: {}", list.join(", "))
        } else {
            format!("A new ranking begins. The one before: {}", list.join(", "))
        })
    }

    /// Reads one chat message. Returns whether something changed, and an answer
    /// for the chat.
    pub fn hear(
        &mut self,
        name: &str,
        text: &str,
        now: Instant,
        now_ms: u64,
    ) -> (bool, Option<String>) {
        let Some(word) = word(text) else {
            return (false, None);
        };
        let key = name.to_lowercase();
        let before = match word {
            Word::Go => self.riders.insert(key, Run::Since(now)),
            Word::Goal => self.riders.insert(key, Run::Down(now)),
        };
        let answer = match (&mut self.contest, word, before) {
            (Some(contest), Word::Goal, Some(Run::Since(start))) => {
                self.unsaved = true;
                Some(contest.finish(name, now.duration_since(start), now_ms))
            }
            (Some(contest), Word::Goal, None) => Some(if contest.korean {
                format!("{name}: 먼저 출발할 때 /go를 쓰세요.")
            } else {
                format!("{name}: write /go at the start first.")
            }),
            _ => None,
        };
        (true, answer)
    }

    pub fn forget_old(&mut self, now: Instant) {
        self.riders.retain(|_, run| match run {
            Run::Since(start) => now.duration_since(*start) < LONGEST_RUN,
            Run::Down(since) => now.duration_since(*since) < DOWN_FOR,
        });
    }

    pub fn of(&self, name: &str) -> RunState {
        match self.riders.get(&name.to_lowercase()) {
            None => RunState::None,
            Some(Run::Since(_)) => RunState::Running,
            Some(Run::Down(_)) => RunState::Down,
        }
    }

    pub fn race(&self) -> Option<Race> {
        self.contest.as_ref().map(|contest| Race {
            id: contest.id,
            slope: contest.slope.clone(),
            course_m: contest.course_m,
            ranking: contest
                .ranking
                .iter()
                .map(|best| RaceResult {
                    name: best.name.clone(),
                    best_ms: best.time.as_millis() as u64,
                    runs: best.runs,
                    kmh: contest.speed(best.time),
                })
                .collect(),
            tries: contest.tries.clone(),
        })
    }
}

impl Contest {
    /// For example "1. Mina 1:02.4".
    fn list(&self) -> Vec<String> {
        let all = self.ranking.iter().enumerate();
        all.map(|(i, best)| format!("{}. {} {}", i + 1, best.name, clock(best.time)))
            .collect()
    }

    /// The average, because the hub knows nothing but the length and the time.
    fn speed(&self, time: Duration) -> Option<u32> {
        let km = f64::from(self.course_m?) / 1000.0;
        Some((km / time.as_secs_f64().max(0.1) * 3600.0).round() as u32)
    }

    /// The best run of each rider counts, and every run is in the list.
    fn finish(&mut self, name: &str, time: Duration, now_ms: u64) -> String {
        self.tries.push(RaceTry {
            name: name.into(),
            ms: time.as_millis() as u64,
            kmh: self.speed(time),
            at: now_ms,
        });
        if self.tries.len() > MOST_TRIES {
            self.tries.remove(0);
        }
        let same = |best: &Best| best.name.to_lowercase() == name.to_lowercase();
        let before = self.ranking.iter().find(|b| same(b)).map(|b| b.time);
        let own_best = if let Some(best) = self.ranking.iter_mut().find(|b| same(b)) {
            best.runs += 1;
            best.time = best.time.min(time);
            best.time
        } else {
            self.ranking.push(Best {
                name: name.into(),
                time,
                runs: 1,
            });
            time
        };
        self.ranking.sort_by_key(|best| best.time);
        let rank = self.ranking.iter().position(same).unwrap_or(0) + 1;
        let (of, first) = (self.ranking.len(), &self.ranking[0]);

        let mut text = format!("{name} {}", clock(time));
        if let Some(kmh) = self.speed(time) {
            text += &if self.korean {
                format!(", 약 {kmh} km/h")
            } else {
                format!(", about {kmh} km/h")
            };
        }
        text += &if self.korean {
            format!(". {of}명 중 {rank}위.")
        } else {
            format!(". Rank {rank} of {of}.")
        };
        if own_best < time {
            text += &if self.korean {
                format!(" 내 최고 기록 {}.", clock(own_best))
            } else {
                format!(" Own best {}.", clock(own_best))
            };
        } else if let Some(before) = before.filter(|before| time < *before) {
            text += &if self.korean {
                format!(" 최고 기록을 깼습니다. 이전 {}.", clock(before))
            } else {
                format!(" New own best, before {}.", clock(before))
            };
        }
        if rank > 1 {
            text += &if self.korean {
                format!(" 1위 {} {}.", first.name, clock(first.time))
            } else {
                format!(" First: {} {}.", first.name, clock(first.time))
            };
        }
        text
    }
}

/// For example "1:02.4". Rounds down to a tenth, like a stopwatch.
fn clock(time: Duration) -> String {
    let tenths = time.as_millis() / 100;
    format!("{}:{:02}.{}", tenths / 600, tenths % 600 / 10, tenths % 10)
}

#[cfg(test)]
mod tests {
    use super::*;

    const fn s(seconds: u64) -> Duration {
        Duration::from_secs(seconds)
    }

    #[test]
    fn only_a_command_counts() {
        assert_eq!(word(" /Go! "), Some(Word::Go));
        assert_eq!(word("/GOAL"), Some(Word::Goal));
        assert_eq!(word("/출발"), Some(Word::Go));
        assert_eq!(word("/도착!!"), Some(Word::Goal));
        for text in [
            "go",
            "goal",
            "출발",
            "let's /go",
            "/goals",
            "/go home",
            "",
            "/",
        ] {
            assert_eq!(word(text), None, "{text}");
        }
    }

    #[test]
    fn a_race_ranks_the_best_runs() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        let rules = runs.start(Some("Powder".into()), Some(1000), false, 1);
        assert!(
            rules.contains("The race is on (Powder, 1000 m)."),
            "{rules}"
        );
        assert_eq!(runs.hear("Mina", "/go", t, 0), (true, None));
        assert_eq!(runs.hear("Joon", "/go", t + s(5), 0), (true, None));
        assert_eq!(runs.of("mina"), RunState::Running);
        let (_, text) = runs.hear("Mina", "/goal", t + Duration::from_millis(100_450), 0);
        assert_eq!(text.unwrap(), "Mina 1:40.4, about 36 km/h. Rank 1 of 1.");
        let (_, text) = runs.hear("Joon", "/goal", t + s(85), 0);
        assert_eq!(text.unwrap(), "Joon 1:20.0, about 45 km/h. Rank 1 of 2.");
        assert_eq!(runs.of("Joon"), RunState::Down);

        // A slower second run keeps the best time.
        runs.hear("Mina", "/go", t + s(200), 0);
        let (_, text) = runs.hear("MINA", "/goal", t + s(320), 0);
        assert_eq!(
            text.unwrap(),
            "MINA 2:00.0, about 30 km/h. Rank 2 of 2. Own best 1:40.4. First: Joon 1:20.0."
        );
        let race = runs.race().unwrap();
        assert_eq!(race.ranking[1].runs, 2);
        assert_eq!(race.ranking[1].best_ms, 100_450);
        assert_eq!(
            runs.stop().unwrap(),
            "The race is over. 1. Joon 1:20.0, 2. Mina 1:40.4"
        );
        assert!(runs.race().is_none() && runs.stop().is_none());
    }

    #[test]
    fn a_goal_without_a_go_gets_one_hint() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        assert!(runs.start(None, None, true, 1).contains("시작합니다."));
        assert!(
            runs.start(None, Some(500), false, 1)
                .contains("on (500 m).")
        );
        runs.start(None, None, false, 1);
        assert!(runs.hear("Mina", "/goal", t, 0).1.unwrap().contains("/go"));
        assert_eq!(runs.hear("Mina", "/goal", t, 0), (true, None));
        assert!(runs.race().unwrap().ranking.is_empty());
        // A second "/go" is a new start.
        runs.hear("Mina", "/go", t, 0);
        runs.hear("Mina", "/go", t + s(10), 0);
        let (_, text) = runs.hear("Mina", "/goal", t + s(40), 0);
        assert_eq!(text.unwrap(), "Mina 0:30.0. Rank 1 of 1.");
    }

    #[test]
    fn without_a_race_people_can_still_be_down() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        assert_eq!(runs.hear("Mina", "/goal", t, 0), (true, None));
        assert_eq!(runs.of("Mina"), RunState::Down);
        runs.forget_old(t + s(60));
        assert_eq!(runs.of("Mina"), RunState::Down);
        runs.forget_old(t + DOWN_FOR);
        assert_eq!(runs.of("Mina"), RunState::None);
    }

    #[test]
    fn a_better_run_replaces_the_old_one_and_all_runs_are_kept() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        runs.start(None, Some(1000), false, 7);
        let mut text = String::new();
        for (from, seconds) in [(0, 100), (200, 90), (400, 95)] {
            runs.hear("Mina", "/go", t + s(from), 0);
            let end = t + s(from + seconds);
            text = runs.hear("Mina", "/goal", end, from).1.unwrap() + &text;
        }
        assert!(text.contains("New own best, before 1:40.0."), "{text}");
        assert!(text.contains("Own best 1:30.0."), "{text}");
        let race = runs.race().unwrap();
        assert_eq!((race.id, race.ranking.len()), (7, 1));
        assert_eq!((race.ranking[0].best_ms, race.ranking[0].runs), (90_000, 3));
        let tries: Vec<_> = race.tries.iter().map(|t| (t.ms, t.kmh, t.at)).collect();
        let all = [
            (100_000, Some(36), 0),
            (90_000, Some(40), 200),
            (95_000, Some(38), 400),
        ];
        assert_eq!(tries, all);
    }

    #[test]
    fn a_reset_keeps_the_old_ranking_until_somebody_deletes_it() {
        let folder = tempfile::tempdir().unwrap();
        let path = folder.path().join("races.json");
        let (mut runs, t) = (Runs::load(path.clone(), 0), Instant::now());
        runs.start(Some("Powder".into()), None, false, 5);
        assert_eq!(runs.reset(5), None, "nobody has a time");
        assert!(!runs.is_unsaved() && runs.take_unsaved().is_none());

        let race = |runs: &mut Runs, name: &str| {
            runs.hear(name, "/go", t, 0);
            runs.hear(name, "/goal", t + s(60), 0);
        };
        race(&mut runs, "Mina");
        runs.hear("Joon", "/go", t, 0);
        let text = runs.reset(5).unwrap();
        assert!(text.ends_with("before: 1. Mina 1:00.0"), "{text}");
        // Joon was on the way and counts for the new one.
        let (_, text) = runs.hear("Joon", "/goal", t + s(70), 0);
        assert!(text.unwrap().contains("Rank 1 of 1"));
        let now = runs.race().unwrap();
        assert_eq!((now.id, now.slope.as_deref()), (6, Some("Powder")));
        assert_eq!((runs.older().len(), runs.older()[0].id), (1, 5));

        // The app ends in the middle of a race. Nothing is lost.
        let (path, races) = runs.take_unsaved().unwrap();
        store::save(&path, &races).unwrap();
        let mut runs = Runs::load(path.clone(), 100);
        let ids = |runs: &Runs| runs.older().iter().map(|r| r.id).collect::<Vec<_>>();
        assert_eq!(ids(&runs), [6, 5]);
        assert!(runs.delete(5) && !runs.delete(5) && runs.is_unsaved());
        assert_eq!(ids(&runs), [6]);
        assert!(Runs::load(path, 6 + KEEP_MS).older().is_empty());

        // The end of a race keeps it too, and only so many.
        for _ in 0..=MOST_OLDER {
            runs.start(None, None, false, 7);
            race(&mut runs, "Mina");
            runs.stop();
        }
        assert_eq!(runs.older().len(), MOST_OLDER);
        assert!(runs.older().windows(2).all(|two| two[0].id > two[1].id));
    }
}

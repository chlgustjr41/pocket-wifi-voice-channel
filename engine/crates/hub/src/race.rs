//! Who is down, and the race. Riders write "/go" at the start and "/goal" at the
//! bottom, in any chat, or the host does it for them.

use std::collections::HashMap;
use std::path::PathBuf;
use std::time::{Duration, Instant};

use wifivc_common::model::{Race, RaceResult, RaceTry, RunMark, RunState};
use wifivc_common::store;

use crate::command::card;

/// A rider who is down goes up again some time, often without a word.
const DOWN_FOR: Duration = Duration::from_secs(15 * 60);
/// Nobody races that long. Such a rider has forgotten to write "/goal".
const LONGEST_RUN: Duration = Duration::from_secs(60 * 60);
/// Older leaderboards stay this long, so a day of races survives a restart of the app.
const KEEP_MS: u64 = 24 * 60 * 60 * 1000;
const MOST_OLDER: usize = 20;
/// Everybody gets the list after each run, so it must stay small.
const MOST_TRIES: usize = 200;
/// A longer ranking does not fit on the screen of a phone.
const MOST_LINES: usize = 10;
pub const COURSE_M: std::ops::RangeInclusive<u32> = 10..=20_000;

#[derive(Clone, Copy)]
enum Run {
    /// And the same moment in Unix milliseconds.
    Since(Instant, u64),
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
        self.contest = Some(Contest {
            id,
            slope,
            course_m,
            korean,
            ranking: Vec::new(),
            tries: Vec::new(),
        });
        let (title, how, care) = if korean {
            (
                "레이스 시작",
                [
                    "/출발 – 출발할 때 쓰세요",
                    "/도착 – 도착하면 쓰세요",
                    "/순위 – 현재 순위를 봐요",
                ],
                "멈춘 상태에서만 쓰세요.",
            )
        } else {
            (
                "The race is on",
                [
                    "/go – write it at the start",
                    "/goal – write it when you are down",
                    "/rank – shows the ranking",
                ],
                "Only write while you stand still.",
            )
        };
        let how = how.map(String::from).to_vec();
        card(title, &[self.about(), how, vec![care.into()]])
    }

    /// The host names the slope while the race is on, or corrects it. Returns the news for the
    /// chat, or `None` when it is not this race any more or nothing is new. The times stay.
    pub fn set_slope(&mut self, id: u64, name: String, course_m: u32) -> Option<String> {
        let contest = self.contest.as_mut().filter(|contest| contest.id == id)?;
        if contest.slope.as_deref() == Some(&name) && contest.course_m == Some(course_m) {
            return None;
        }
        contest.slope = Some(name);
        contest.course_m = Some(course_m);
        let speeds: Vec<_> = (contest.tries.iter())
            .map(|run| contest.speed(Duration::from_millis(run.ms)))
            .collect();
        for (run, kmh) in contest.tries.iter_mut().zip(speeds) {
            run.kmh = kmh;
        }
        self.unsaved |= !contest.tries.is_empty();
        let title = if contest.korean {
            "이번 슬로프"
        } else {
            "The slope of this race"
        };
        Some(card(title, &[self.about()]))
    }

    /// The slope and its length, as far as they are known.
    fn about(&self) -> Vec<String> {
        let Some(contest) = &self.contest else {
            return Vec::new();
        };
        let length = contest.course_m.map(|m| format!("{m} m"));
        let about: Vec<_> = contest.slope.clone().into_iter().chain(length).collect();
        if about.is_empty() {
            Vec::new()
        } else {
            vec![about.join(" · ")]
        }
    }

    /// The answer to "/rank". Without a race it says what to do.
    pub fn rank(&self, korean: bool) -> String {
        let Some(contest) = &self.contest else {
            let (title, line) = if korean {
                (
                    "진행 중인 레이스가 없어요",
                    "호스트가 앱의 레이스에서 시작할 수 있어요.",
                )
            } else {
                ("No race is on", "The host can start one in the app.")
            };
            return card(title, &[vec![line.into()]]);
        };
        let title = if korean { "현재 순위" } else { "Ranking" };
        card(title, &[self.about(), contest.list(korean)])
    }

    pub fn is_korean(&self) -> bool {
        self.contest.as_ref().is_some_and(|contest| contest.korean)
    }

    /// Ends the race and returns the result for the chat.
    pub fn stop(&mut self) -> Option<String> {
        self.put_away();
        let about = self.about();
        let contest = self.contest.take()?;
        self.riders.retain(|_, run| matches!(run, Run::Down(_)));
        let title = if contest.korean {
            "레이스가 끝났어요"
        } else {
            "The race is over"
        };
        Some(card(title, &[about, contest.list(contest.korean)]))
    }

    /// Begins an empty ranking on the same slope and returns the old one for the chat.
    /// Who is on the way down now counts for the new one. `None` when there is nothing to reset.
    pub fn reset(&mut self, now_ms: u64) -> Option<String> {
        let id = self.new_id(now_ms);
        let contest = self.contest.as_ref()?;
        if contest.ranking.is_empty() {
            return None;
        }
        let list = contest.list(contest.korean);
        self.put_away();
        let contest = self.contest.as_mut()?;
        contest.id = id;
        contest.ranking.clear();
        contest.tries.clear();
        let (title, before) = if contest.korean {
            ("새 순위를 시작해요", "이전 순위:")
        } else {
            ("A new ranking begins", "The one before:")
        };
        let before = std::iter::once(before.to_string()).chain(list).collect();
        Some(card(title, &[self.about(), before]))
    }

    /// A rider starts or is down. Returns an answer for the chat, if there is one.
    pub fn mark(&mut self, name: &str, mark: RunMark, now: Instant, now_ms: u64) -> Option<String> {
        let key = name.to_lowercase();
        let before = match mark {
            RunMark::Go => self.riders.insert(key, Run::Since(now, now_ms)),
            RunMark::Goal => self.riders.insert(key, Run::Down(now)),
            RunMark::Cancel => self.riders.remove(&key),
        };
        let contest = self.contest.as_mut().filter(|_| mark == RunMark::Goal)?;
        match before {
            Some(Run::Since(start, _)) => {
                self.unsaved = true;
                Some(contest.finish(name, now.duration_since(start), now_ms))
            }
            Some(Run::Down(_)) => None,
            None => {
                let line = if contest.korean {
                    "먼저 출발할 때 /출발을 쓰세요."
                } else {
                    "Write /go at the start first."
                };
                Some(card(name, &[vec![line.into()]]))
            }
        }
    }

    /// A rider throws the own run away. Nothing of it is kept. The answer is for the chat.
    pub fn cancel(&mut self, name: &str) -> String {
        let is_running = self.of(name).0 == RunState::Running;
        if is_running {
            self.riders.remove(&name.to_lowercase());
        }
        let line = match (self.is_korean(), is_running) {
            (true, true) => "이번 기록을 취소했어요.",
            (true, false) => "취소할 기록이 없어요.",
            (false, true) => "The run is cancelled. It has no time.",
            (false, false) => "There is no run to cancel.",
        };
        card(name, &[vec![line.into()]])
    }

    pub fn forget_old(&mut self, now: Instant) {
        self.riders.retain(|_, run| match run {
            Run::Since(start, _) => now.duration_since(*start) < LONGEST_RUN,
            Run::Down(since) => now.duration_since(*since) < DOWN_FOR,
        });
    }

    /// Where this rider is, and when the run began.
    pub fn of(&self, name: &str) -> (RunState, Option<u64>) {
        match self.riders.get(&name.to_lowercase()) {
            None => (RunState::None, None),
            Some(Run::Since(_, at)) => (RunState::Running, Some(*at)),
            Some(Run::Down(_)) => (RunState::Down, None),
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
    /// For example "1. Mina · 1:02.4" in each line, or that nobody has a time.
    fn list(&self, korean: bool) -> Vec<String> {
        if self.ranking.is_empty() {
            return vec![
                if korean {
                    "아직 기록이 없어요."
                } else {
                    "Nobody has a time yet."
                }
                .into(),
            ];
        }
        let all = self.ranking.iter().enumerate();
        let mut lines: Vec<_> = all
            .take(MOST_LINES)
            .map(|(i, best)| format!("{}. {} · {}", i + 1, best.name, clock(best.time)))
            .collect();
        if self.ranking.len() > MOST_LINES {
            lines.push(format!("+{}", self.ranking.len() - MOST_LINES));
        }
        lines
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

        let ko = self.korean;
        let mut lines = vec![if ko {
            format!("{of}명 중 {rank}위")
        } else {
            format!("Rank {rank} of {of}")
        }];
        if let Some(kmh) = self.speed(time) {
            lines.push(if ko {
                format!("약 {kmh} km/h")
            } else {
                format!("About {kmh} km/h")
            });
        }
        if own_best < time {
            let best = clock(own_best);
            lines.push(if ko {
                format!("내 최고 기록: {best}")
            } else {
                format!("Own best: {best}")
            });
        } else if let Some(before) = before.filter(|before| time < *before) {
            let before = clock(before);
            lines.push(if ko {
                format!("최고 기록 경신! 이전 기록: {before}")
            } else {
                format!("New own best! Before: {before}")
            });
        }
        if rank > 1 {
            let (name, time) = (&first.name, clock(first.time));
            lines.push(if ko {
                format!("1위: {name} · {time}")
            } else {
                format!("First: {name} · {time}")
            });
        }
        card(&format!("{name} · {}", clock(time)), &[lines])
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

    /// What a rider writes, and the answer.
    fn say(runs: &mut Runs, name: &str, word: &str, now: Instant, now_ms: u64) -> Option<String> {
        let mark = if word == "/go" {
            RunMark::Go
        } else {
            RunMark::Goal
        };
        runs.mark(name, mark, now, now_ms)
    }

    #[test]
    fn a_race_ranks_the_best_runs() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        let rules = runs.start(Some("Powder".into()), Some(1000), false, 1);
        assert!(
            rules.starts_with("The race is on\nPowder · 1000 m\n\n/go – "),
            "{rules}"
        );
        assert_eq!(say(&mut runs, "Mina", "/go", t, 9), None);
        assert_eq!(say(&mut runs, "Joon", "/go", t + s(5), 0), None);
        assert_eq!(runs.of("mina"), (RunState::Running, Some(9)));
        let text = say(
            &mut runs,
            "Mina",
            "/goal",
            t + Duration::from_millis(100_450),
            0,
        );
        assert_eq!(text.unwrap(), "Mina · 1:40.4\nRank 1 of 1\nAbout 36 km/h");
        let text = say(&mut runs, "Joon", "/goal", t + s(85), 0);
        assert_eq!(text.unwrap(), "Joon · 1:20.0\nRank 1 of 2\nAbout 45 km/h");
        assert_eq!(runs.of("Joon"), (RunState::Down, None));

        // A slower second run keeps the best time.
        say(&mut runs, "Mina", "/go", t + s(200), 0);
        let text = say(&mut runs, "MINA", "/goal", t + s(320), 0);
        assert_eq!(
            text.unwrap(),
            "MINA · 2:00.0\nRank 2 of 2\nAbout 30 km/h\nOwn best: 1:40.4\nFirst: Joon · 1:20.0"
        );
        let race = runs.race().unwrap();
        assert_eq!(race.ranking[1].runs, 2);
        assert_eq!(race.ranking[1].best_ms, 100_450);
        assert_eq!(
            runs.stop().unwrap(),
            "The race is over\nPowder · 1000 m\n\n1. Joon · 1:20.0\n2. Mina · 1:40.4"
        );
        assert!(runs.race().is_none() && runs.stop().is_none());
    }

    #[test]
    fn a_goal_without_a_go_gets_one_hint() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        let rules = runs.start(None, None, true, 1);
        assert!(rules.starts_with("레이스 시작\n/출발 – "), "{rules}");
        assert!(
            runs.start(None, Some(500), false, 1)
                .contains("on\n500 m\n\n")
        );
        runs.start(None, None, false, 1);
        assert!(
            say(&mut runs, "Mina", "/goal", t, 0)
                .unwrap()
                .contains("/go")
        );
        assert_eq!(say(&mut runs, "Mina", "/goal", t, 0), None);
        assert!(runs.race().unwrap().ranking.is_empty());
        // A second "/go" is a new start.
        say(&mut runs, "Mina", "/go", t, 0);
        say(&mut runs, "Mina", "/go", t + s(10), 0);
        let text = say(&mut runs, "Mina", "/goal", t + s(40), 0);
        assert_eq!(text.unwrap(), "Mina · 0:30.0\nRank 1 of 1");
    }

    #[test]
    fn the_ranking_answers_at_any_time() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        assert_eq!(
            runs.rank(false),
            "No race is on\nThe host can start one in the app."
        );
        runs.start(Some("Powder".into()), None, false, 1);
        assert_eq!(
            runs.rank(false),
            "Ranking\nPowder\n\nNobody has a time yet."
        );
        for i in 0..12 {
            let name = format!("R{i}");
            say(&mut runs, &name, "/go", t, 0);
            say(&mut runs, &name, "/goal", t + s(60 + i), 0);
        }
        let text = runs.rank(true);
        assert!(text.starts_with("현재 순위\nPowder\n\n1. R0 · 1:00.0\n2. R1 · 1:01.0"));
        assert!(text.ends_with("10. R9 · 1:09.0\n+2"), "{text}");
    }

    #[test]
    fn the_host_can_take_a_start_back() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        runs.start(None, None, false, 1);
        runs.mark("Mina", RunMark::Go, t, 5);
        assert_eq!(runs.mark("Mina", RunMark::Cancel, t + s(3), 8), None);
        assert_eq!(runs.of("Mina"), (RunState::None, None));
        assert!(runs.race().unwrap().tries.is_empty());
    }

    #[test]
    fn a_rider_throws_a_run_away() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        runs.start(None, None, false, 1);
        say(&mut runs, "Mina", "/go", t, 0);
        assert!(runs.cancel("mina").contains("cancelled"));
        assert_eq!(runs.of("Mina"), (RunState::None, None));
        let race = runs.race().unwrap();
        assert!(race.tries.is_empty() && race.ranking.is_empty());
        // Who is down has a time already, and it stays.
        say(&mut runs, "Mina", "/go", t, 0);
        say(&mut runs, "Mina", "/goal", t + s(60), 0);
        assert!(runs.cancel("Mina").contains("no run"));
        assert_eq!(runs.of("Mina").0, RunState::Down);
        assert_eq!(runs.race().unwrap().tries.len(), 1);
    }

    #[test]
    fn without_a_race_people_can_still_be_down() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        assert_eq!(say(&mut runs, "Mina", "/goal", t, 0), None);
        assert_eq!(runs.of("Mina").0, RunState::Down);
        runs.forget_old(t + s(60));
        assert_eq!(runs.of("Mina").0, RunState::Down);
        runs.forget_old(t + DOWN_FOR);
        assert_eq!(runs.of("Mina").0, RunState::None);
    }

    #[test]
    fn a_better_run_replaces_the_old_one_and_all_runs_are_kept() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        runs.start(None, Some(1000), false, 7);
        let mut text = String::new();
        for (from, seconds) in [(0, 100), (200, 90), (400, 95)] {
            say(&mut runs, "Mina", "/go", t + s(from), 0);
            let end = t + s(from + seconds);
            text = say(&mut runs, "Mina", "/goal", end, from).unwrap() + &text;
        }
        assert!(text.contains("New own best! Before: 1:40.0"), "{text}");
        assert!(text.contains("Own best: 1:30.0"), "{text}");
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
    fn the_slope_can_come_later_and_only_changes_the_speeds() {
        let (mut runs, t) = (Runs::default(), Instant::now());
        assert_eq!(runs.set_slope(1, "Ridge".into(), 500), None, "no race");
        runs.start(None, None, false, 7);
        say(&mut runs, "Mina", "/go", t, 0);
        say(&mut runs, "Mina", "/goal", t + s(100), 1);
        say(&mut runs, "Joon", "/go", t, 0);
        runs.take_unsaved();
        assert_eq!(runs.set_slope(6, "Ridge".into(), 500), None, "an old race");
        assert_eq!(runs.race().unwrap().tries[0].kmh, None);

        let text = runs.set_slope(7, "Ridge".into(), 1000);
        assert_eq!(text.unwrap(), "The slope of this race\nRidge · 1000 m");
        assert!(runs.is_unsaved());
        assert_eq!(runs.set_slope(7, "Ridge".into(), 1000), None, "not twice");
        let race = runs.race().unwrap();
        assert_eq!((race.tries[0].ms, race.tries[0].kmh), (100_000, Some(36)));
        assert_eq!(race.ranking[0].kmh, Some(36));

        // Joon was on the way and is not lost.
        let text = say(&mut runs, "Joon", "/goal", t + s(200), 2).unwrap();
        assert!(text.contains("Rank 2 of 2\nAbout 18 km/h"), "{text}");
        // A correction counts for all runs.
        runs.set_slope(7, "Ridge".into(), 2000);
        let speeds: Vec<_> = runs.race().unwrap().tries.iter().map(|t| t.kmh).collect();
        assert_eq!(speeds, [Some(72), Some(36)]);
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
            say(runs, name, "/go", t, 0);
            say(runs, name, "/goal", t + s(60), 0);
        };
        race(&mut runs, "Mina");
        say(&mut runs, "Joon", "/go", t, 0);
        let text = runs.reset(5).unwrap();
        assert!(text.ends_with("before:\n1. Mina · 1:00.0"), "{text}");
        // Joon was on the way and counts for the new one.
        let text = say(&mut runs, "Joon", "/goal", t + s(70), 0);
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

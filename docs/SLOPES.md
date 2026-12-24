# Slopes: map, resorts and recognition

How the app knows the slope of a race. Built on 2026-12-23. Tested by programs and on the emulator with made-up GPS. Nobody has ridden with it yet (M-20 to M-22).

## 1. What it does

- The tab **Map** shows the runs of a resort without internet: name, difficulty, length, height difference and steepness.
  With the GPS on, the nearest runs come first.
- The host starts a race and lets the GPS find the run, or chooses it: from the runs nearby, on the map, from the saved
  slopes, or by typing a name and a length.
- **Resorts and runs** changes everything about a resort, and adds new ones. Northstar (CA) and Appalachian Ski Mtn (NC)
  come with the app as examples.

The usual group is one phone with the app and 2 or 3 friends with Mumble and the web page. So **only the phone of the host
needs GPS and slope data**. Friends use `/go` and `/goal`, and see the name, the length and the speed.

### Not part of this

- Cameras and status pages of the resorts. Dropped for now (Jacob, 2026-12-23).
- Places of friends, or anything else that needs GPS from every phone.
- Start and stop of the clock by GPS. `/go` and `/goal` stay the only clock.
- Safety. The app never says that a run is open or safe.

## 2. The data

| Source | Gives | Licence |
|---|---|---|
| OpenStreetMap | lines, names, difficulty, lifts | ODbL: name the source, share changed data under the same licence |
| USGS 3DEP | height of the ground without snow, USA only | public domain |
| USGS National Map, USGSImageryOnly | picture of the ground from above, USA only | public domain |

| | Northstar, CA | Appalachian Ski Mtn, NC |
|---|---|---|
| Runs, lifts | 99, 20 | 13, 6 |
| Lines | most follow the curves | mostly straight sketches |
| Lengths | look at the map before you trust them | **probably too short**: often shorter than the drawn area of the run |

No length has been compared with a real run. So each one says "not checked" until somebody types a length or turns on
**The length is right**.

The files are in `android/app/src/main/assets/resorts/`. `tools/resorts/` makes them, and the skill `.claude/skills/add-resort` adds new ones. A run has a line from the top to the
bottom, and `metres` is the way along it with the height.
The picture is next to it as `.jpg`, and `picture` has its corners. Pieces of one name with a gap between them are "X" and "X 2".

Changes of the host are in an own file on the phone (`ResortStore`). A changed example is saved as a whole, so a later
version of the app does not change it, except for the picture behind the runs. **Undo all my changes** brings back the one from the app.

A run added by hand has no detailed line. With a place for its top and its bottom, the GPS can find it when it is
nearly straight. Without them the host can still choose it.

## 3. Recognition

1. The host touches **Find my run by GPS**. This is chosen for each race. Only a touch asks for the location.
2. The race begins without a slope. The GPS looks for its first place, for 5 minutes at most.
3. From `/go` to `/goal` the app compares the way with every run. When it is sure, it sets the slope, and the chat says so once.
4. When it is not sure at the goal, it asks the host. It never asks on the way down.

### The rule (`RunMatcher`)

For each run: the distance of each GPS answer to the line, at most 100 m, squared, and then the root of the average. Answers with
an error over 30 m do not count. The app is sure when all of this is true:

| Check | Value |
|---|---|
| Distance to the best run | 35 m or less |
| Every other run | 1.5 times as far and 8 m farther |
| Ridden, downwards | a quarter of the run, and at least 57 m |
| Length of the run | 95 m or more |

Runs that share a piece look the same on the way. At the goal the one that was ridden for the most part wins.

### Simulation

With the real lines, 6 rides for each run of 150 m or more and made-up errors:

| | Northstar | Appalachian |
|---|---|---|
| At the goal, 10 m off | 100% right | 100% right |
| At the goal, 20 m off | 98% right | not measured |
| After 30% of the run, 15 m off | 89% right | 19% right |
| After 60% of the run, 15 m off | 99% right | 52% right |

No answer was wrong; the rest were open. On the short runs of Appalachian the app mostly knows only at the goal. This is the best
case: the made-up riders stayed near the line.

### Questions after the goal

| When | Question |
|---|---|
| Not sure | "Which run was it?" with up to three runs |
| Rode less than 80% of the run | Keep the length, or use the part that was ridden |
| The race is on another run | A new ranking there, or keep this race. One ranking is for one run. |

### Who wins

What the host chooses by hand always wins, and it turns the recognition of this race off. The host can change the slope while the
race is on. The times stay, and the speeds are calculated again.

Friends count on the run of the host. The app cannot know if a friend took another way.

## 4. Privacy and battery

- Places stay in the memory of the phone. They are never sent and never in the diagnostics file. Only the name and the
  length of the run go to the group. A place that the host saves for a resort or a run stays on the phone too.
- On the map the GPS works while the screen shows it. In a race it works until its first good place, and then from `/go`
  to `/goal`, 60 minutes at most.
- While the recognition is on, the service of the app has the type `location`, so it also works with the screen off.
  If Android refuses this, the voice goes on without it.

## 5. In the code

| Part | What |
|---|---|
| `slope/Resort.kt`, `ResortStore.kt` | the data, the examples, the changes of the host |
| `slope/Locator.kt` | the only place that uses the GPS |
| `slope/RunMatcher.kt`, `Recognizer.kt` | the rule and the questions, without Android |
| `slope/SlopeFinder.kt` | follows the race and the rides of the host |
| `ui/map/` | the map, the editor, the choice of the slope |
| `set_race_slope` in the engine, `set_slope` in the hub | changes the slope of a race. Only the app of the host can do it, and only for the race that is on. |

## 6. Tests by Jacob

M-20, M-21 and M-22 in `PROGRESS.md`.

## 7. Open

1. **Location.** The app now uses the exact location for a third and fourth thing: the recognition and the map.
2. **Licence.** The resort files are under the ODbL, in their own folder with a note. The rest of the project does not change.
3. **Lengths of Appalachian.** Which list of lengths is right? They can be typed in the app, or in `tools/resorts/`.

# Resort files

`make.mjs` makes the resorts that come with the app, in `android/app/src/main/assets/resorts/`. It needs Node 20 or newer
and the internet, and no packages. The app itself needs no internet for them.

```powershell
node tools/resorts/make.mjs                  # all resorts
node tools/resorts/make.mjs northstar-ca     # only this one
```

It keeps the answers of the servers in `.cache/`, which is not in git. `--fresh` asks the servers again.

## A new resort

With Claude Code, say "add Sugar Mountain, NC" in this project. The skill `.claude/skills/add-resort` does the steps below and
compares the result with the information of the resort.

By hand, first ask where it is. This writes nothing:

```powershell
node tools/resorts/make.mjs --find "Sugar Mountain"
```

Then add a file such as `my-resort.json` here. The name of the file is the id.

| Field | What |
|---|---|
| `name`, `region`, `center` | Shown in the app. `center` is latitude, longitude. |
| `radiusM` | How far around the center to look. Keep it small, or lifts of the neighbor come in. |
| `names` | Other names for runs: old name, new name |
| `leaveOut` | Names of runs that the app should not have |
| `runs` | Corrections by name: `level`, and `metres`. A length here counts as checked. |
| `together` | One run made of others that follow each other |

The tool lists what looks wrong: gaps, straight sketches and very short pieces. Compare those with the map of the resort.
It also saves a picture of the ground next to each resort (`.jpg`, about 1 to 2 MB) and its corners in `picture`.
Heights and pictures come from USGS, so this works in the USA only.

## Licence

The lines, names and levels are from OpenStreetMap, © OpenStreetMap contributors, under the
[ODbL](https://opendatacommons.org/licenses/odbl/1-0/). The files made from them are under the same licence. The heights
are from the 3D Elevation Program of the U.S. Geological Survey, and the pictures from its National Map (USGSImageryOnly).
Both are public domain.

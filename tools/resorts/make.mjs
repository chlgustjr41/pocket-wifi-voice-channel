// Makes the resort files of the app from public map data. See README.md in this folder.
//   node tools/resorts/make.mjs                        all resorts
//   node tools/resorts/make.mjs northstar-ca           only this one
//   node tools/resorts/make.mjs northstar-ca --fresh   asks the servers again
//   node tools/resorts/make.mjs --find "Sugar Mountain"
//                                                      where it is, its size and its neighbors. Writes nothing.
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const cache = join(here, '.cache');
const output = join(here, '../../android/app/src/main/assets/resorts');
const words = process.argv.slice(2);
const fresh = words.includes('--fresh');

const MAP = 'https://overpass-api.de/api/interpreter';
const HEIGHTS = 'https://elevation.nationalmap.gov/arcgis/rest/services/3DEPElevation/ImageServer/getSamples';
const PICTURE = 'https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/export';
/** The picture is a bit wider than high, like the map in the app, and shows this much around the runs. */
const PICTURE_SHAPE = 1.25;
const AROUND_M = 250;
const PICTURE_PX = 2400;
/** A height every so many metres. */
const STEP_M = 15;
/** Two pieces with the same name belong together when their ends are this close. */
const JOIN_M = 30;
/** The line may be this far from the original after leaving out points. */
const ROUGH_M = 3;
/** Shorter pieces are crossings and leftovers of the drawing. */
const SHORTEST_M = 30;
/** A neighbor this near is worth a look. */
const NEIGHBOR_M = 3_000;
/** With more answers than this the name says too little to look around each. */
const MOST_FOUND = 5;
const LIFTS = ['chair_lift', 'gondola', 'cable_car', 'mixed_lift', 'drag_lift', 't-bar', 'j-bar', 'platter', 'rope_tow', 'magic_carpet'];
const LEVELS = { novice: 'easy', easy: 'easy', intermediate: 'intermediate', advanced: 'advanced', expert: 'expert', freeride: 'expert' };

/** The public servers are slow at times. An answer is kept, so a second run is fast and gives the same. */
async function ask(url, body) {
  const file = join(cache, createHash('sha256').update(url + body).digest('hex').slice(0, 20) + '.json');
  if (!fresh && existsSync(file)) return JSON.parse(readFileSync(file, 'utf8'));
  for (let round = 1; ; round++) {
    try {
      const answer = await fetch(url, {
        method: 'POST',
        body,
        headers: { 'Content-Type': 'application/x-www-form-urlencoded', 'User-Agent': 'resort-file-maker/1.0' },
        signal: AbortSignal.timeout(60_000),
      });
      if (!answer.ok) throw new Error(`status ${answer.status}`);
      const json = await answer.json();
      // A question that the server does not take gets no better answer later.
      if (json.error?.code === 400) throw Object.assign(new Error(`${new URL(url).host}: ${json.error.message}`), { final: true });
      if (json.error) throw new Error(JSON.stringify(json.error));
      mkdirSync(cache, { recursive: true });
      writeFileSync(file, JSON.stringify(json));
      return json;
    } catch (e) {
      if (e.final) throw e;
      if (round === 5) throw new Error(`${new URL(url).host} does not answer: ${e.message}. Try again in a few minutes.`);
      // Twice as long each time. The map server asks for this when it is busy.
      await new Promise((done) => setTimeout(done, 2_000 * 2 ** round));
    }
  }
}

const RAD = Math.PI / 180;
/** Metres on the ground between [latitude, longitude] places. Exact enough within a resort. */
function flat(a, b) {
  const north = (b[0] - a[0]) * RAD;
  const east = (b[1] - a[1]) * RAD * Math.cos(((a[0] + b[0]) / 2) * RAD);
  return 6_371_000 * Math.hypot(north, east);
}
const sum = (line, of) => line.slice(1).reduce((all, point, i) => all + of(line[i], point), 0);
const along = (a, b) => Math.hypot(flat(a, b), b[2] - a[2]);

/** The points of the line, and more between them where they are far apart. */
function dense(line) {
  const all = [line[0]];
  for (let i = 1; i < line.length; i++) {
    const [a, b] = [line[i - 1], line[i]];
    const parts = Math.max(1, Math.ceil(flat(a, b) / STEP_M));
    for (let k = 1; k <= parts; k++) all.push([a[0] + ((b[0] - a[0]) * k) / parts, a[1] + ((b[1] - a[1]) * k) / parts]);
  }
  return all;
}

async function withHeights(lines) {
  const points = lines.flat();
  const size = 400;
  const batches = Array.from({ length: Math.ceil(points.length / size) }, (_, i) => points.slice(i * size, (i + 1) * size));
  const heights = [];
  // Not more than three at a time, to be polite.
  await Promise.all(
    [0, 1, 2].map(async (first) => {
      for (let i = first; i < batches.length; i += 3) {
        const geometry = JSON.stringify({ points: batches[i].map(([lat, lon]) => [+lon.toFixed(6), +lat.toFixed(6)]), spatialReference: { wkid: 4326 } });
        const form = new URLSearchParams({ geometry, geometryType: 'esriGeometryMultipoint', returnFirstValueOnly: 'true', interpolation: 'RSP_BilinearInterpolation', f: 'json' });
        const { samples } = await ask(HEIGHTS, form.toString()).catch((e) => {
          throw e.final ? new Error(`no heights here. USGS only knows the USA. (${e.message})`) : e;
        });
        for (const sample of samples) heights[i * size + sample.locationId] = Number(sample.value);
      }
    }),
  );
  let next = 0;
  return lines.map((line) =>
    line.map(([lat, lon]) => {
      const height = heights[next++];
      if (!Number.isFinite(height)) throw new Error(`no height at ${lat}, ${lon}. USGS only knows the USA.`);
      return [lat, lon, height];
    }),
  );
}

/** Joins lines whose ends touch. Never over a gap. */
function join_(lines) {
  const left = lines.map((line) => [...line]);
  for (let i = 0; i < left.length; i++) {
    for (let k = 0; k < left.length; k++) {
      if (i === k || flat(left[i].at(-1), left[k][0]) > JOIN_M) continue;
      left[i].push(...left[k]);
      left.splice(k, 1);
      return join_(left);
    }
  }
  return left;
}

/** Leaves out points that the line hardly needs (Douglas-Peucker). */
function simple(line) {
  if (line.length < 3) return line;
  const [a, b] = [line[0], line.at(-1)];
  const scale = Math.cos(a[0] * RAD);
  const [dx, dy] = [(b[1] - a[1]) * scale, b[0] - a[0]];
  const long = dx * dx + dy * dy;
  let [far, at] = [0, 0];
  line.forEach((p, i) => {
    const [x, y] = [(p[1] - a[1]) * scale, p[0] - a[0]];
    const t = long === 0 ? 0 : Math.min(1, Math.max(0, (x * dx + y * dy) / long));
    const away = Math.hypot(x - t * dx, y - t * dy) * RAD * 6_371_000;
    // The height matters too, for the steepness.
    const share = i / (line.length - 1);
    const off = Math.max(away, Math.abs(p[2] - (a[2] + (b[2] - a[2]) * share)) / 3);
    if (off > far) [far, at] = [off, i];
  });
  if (far <= ROUGH_M) return [a, b];
  return [...simple(line.slice(0, at + 1)), ...simple(line.slice(at)).slice(1)];
}

/** Seen from an airplane, for the ground behind the lines. Returns south, west, north, east. */
async function picture(id, points) {
  const degree = RAD * 6_371_000;
  const [lats, lons] = [points.map((p) => p[0]), points.map((p) => p[1])];
  const [low, high, left, right] = [Math.min(...lats), Math.max(...lats), Math.min(...lons), Math.max(...lons)];
  const east = degree * Math.cos(((low + high) / 2) * RAD);
  const tall = Math.max((high - low) * degree + 2 * AROUND_M, ((right - left) * east + 2 * AROUND_M) / PICTURE_SHAPE);
  const [dLat, dLon] = [tall / degree / 2, (tall * PICTURE_SHAPE) / east / 2];
  const [lat, lon] = [(low + high) / 2, (left + right) / 2];
  const box = [lat - dLat, lon - dLon, lat + dLat, lon + dLon].map((v) => +v.toFixed(5));
  const [south, west, north, eastEdge] = box;
  const url = `${PICTURE}?bbox=${west},${south},${eastEdge},${north}&bboxSR=4326&imageSR=4326&size=${PICTURE_PX},${Math.round(PICTURE_PX / PICTURE_SHAPE)}&format=jpg&f=image`;
  const file = join(cache, createHash('sha256').update(url).digest('hex').slice(0, 20) + '.jpg');
  if (fresh || !existsSync(file)) {
    const answer = await fetch(url, { headers: { 'User-Agent': 'resort-file-maker/1.0' }, signal: AbortSignal.timeout(120_000) });
    if (!answer.ok || !answer.headers.get('content-type')?.startsWith('image/')) throw new Error(`no picture: status ${answer.status}`);
    mkdirSync(cache, { recursive: true });
    writeFileSync(file, Buffer.from(await answer.arrayBuffer()));
  }
  writeFileSync(join(output, `${id}.jpg`), readFileSync(file));
  return box;
}

const slug = (name) => name.toLowerCase().replace(/['’]/g, '').replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
const tidy = (line) => line.map(([lat, lon, up]) => [+lat.toFixed(5), +lon.toFixed(5), Math.round(up)]);

async function make(id) {
  const plan = JSON.parse(readFileSync(join(here, `${id}.json`), 'utf8'));
  const notes = [];
  const [lat, lon] = plan.center;
  const around = `(around:${plan.radiusM},${lat},${lon})`;
  const query = `[out:json][timeout:60];(way["piste:type"~"downhill|snow_park"]${around};way[aerialway]${around};);out tags geom;`;
  const { elements } = await ask(MAP, new URLSearchParams({ data: query }).toString());
  const ways = elements.map((way) => ({ tags: way.tags, line: way.geometry.map((p) => [p.lat, p.lon]) }));
  const isArea = ({ line, tags }) => tags.area === 'yes' || flat(line[0], line.at(-1)) < 1;

  const named = new Map();
  for (const way of ways.filter((w) => w.tags['piste:type'] && w.tags.name)) {
    const name = plan.names?.[way.tags.name] ?? way.tags.name;
    if (!named.has(name)) named.set(name, []);
    if (!isArea(way)) named.get(name).push(way);
  }
  for (const [name, all] of named) {
    if (all.length === 0) notes.push(`${name}: only an area, no line. Left out.`);
    if (all.length === 0 || plan.leaveOut?.includes(name)) named.delete(name);
  }

  if (named.size === 0) throw new Error(`${id}: the map has no runs with names here. Look at the center and the radius.`);

  // Heights first, because they say which end is the top.
  const flatWays = [...named].flatMap(([name, all]) => all.map((way) => ({ name, level: way.tags['piste:difficulty'], line: dense(way.line) })));
  const high = await withHeights(flatWays.map((w) => w.line));
  flatWays.forEach((way, i) => {
    way.line = high[i][0][2] >= high[i].at(-1)[2] ? high[i] : high[i].reverse();
  });

  const runs = [];
  const add = (name, line, level) => {
    const metres = Math.round(sum(line, along) / 10) * 10;
    const up = sum(line, (a, b) => Math.max(0, b[2] - a[2]));
    if (up > 5) notes.push(`${name}: goes up ${Math.round(up)} m in between.`);
    if (metres < 100) notes.push(`${name}: only ${metres} m long.`);
    if (metres >= 100 && sum(line, flat) < 1.005 * flat(line[0], line.at(-1))) notes.push(`${name}: a straight line of ${metres} m, perhaps only a sketch.`);
    const fix = plan.runs?.[name] ?? {};
    runs.push({
      id: slug(name),
      name,
      level: fix.level ?? LEVELS[level] ?? 'unknown',
      metres: fix.metres ?? metres,
      dropM: Math.round(line[0][2] - line.at(-1)[2]),
      ...(fix.metres ? { checked: true } : {}),
      line: tidy(simple(line)),
    });
  };
  for (const name of named.keys()) {
    const own = flatWays.filter((w) => w.name === name);
    const pieces = join_(own.map((w) => w.line))
      .filter((line) => sum(line, flat) >= SHORTEST_M)
      .sort((a, b) => sum(b, flat) - sum(a, flat));
    if (pieces.length > 1) notes.push(`${name}: ${pieces.length} pieces with gaps between them.`);
    pieces.forEach((line, i) => add(i === 0 ? name : `${name} ${i + 1}`, line, own[0].level));
  }
  // Runs that people ride in one go, for example the upper and the lower part.
  for (const [name, parts] of Object.entries(plan.together ?? {})) {
    const lines = parts.map((part) => flatWays.find((w) => w.name === part)?.line);
    if (lines.includes(undefined)) throw new Error(`${id}: no such part in ${name}`);
    const gap = Math.max(...lines.slice(1).map((line, i) => flat(lines[i].at(-1), line[0])));
    if (gap > JOIN_M) notes.push(`${name}: a gap of ${Math.round(gap)} m between its parts.`);
    add(name, lines.flat(), flatWays.find((w) => w.name === parts[0]).level);
  }
  runs.sort((a, b) => a.name.localeCompare(b.name, 'en'));
  if (new Set(runs.map((run) => run.id)).size !== runs.length) throw new Error(`${id}: two runs with the same id`);

  const lifts = ways
    .filter((w) => LIFTS.includes(w.tags.aerialway))
    .map((w) => ({ name: w.tags.name ?? '', line: [w.line[0], w.line.at(-1)].map(([a, b]) => [+a.toFixed(5), +b.toFixed(5)]) }));
  mkdirSync(output, { recursive: true });
  const box = await picture(id, [...runs, ...lifts].flatMap((one) => one.line));
  const file = { id, name: plan.name, region: plan.region, latitude: lat, longitude: lon, picture: box, runs, lifts };
  const text = JSON.stringify(file).replaceAll('{"id"', '\n{"id"').trimStart() + '\n';
  writeFileSync(join(output, `${id}.json`), text);
  console.log(`\n${plan.name}: ${runs.length} runs, ${lifts.length} lifts, ${Math.round(text.length / 1024)} KB`);
  for (const run of runs) console.log(`  ${run.name.padEnd(24)} ${run.level.padEnd(13)} ${String(run.metres).padStart(5)} m  drop ${String(run.dropM).padStart(4)} m  ${run.line.length} points`);
  if (notes.length) console.log(`  Look at these:\n${notes.map((note) => `  - ${note}`).join('\n')}`);
}

/** The ski areas of the map with this name, and what else is so near that its lifts could come in. */
async function find(name) {
  const areas = (filter) => `nwr["landuse"="winter_sports"]${filter};nwr["site"="piste"]${filter};nwr["leisure"="ski_resort"]${filter};`;
  const look = async (filter) => {
    const query = `[out:json][timeout:60];(${areas(filter)});out tags bb;`;
    const { elements } = await ask(MAP, new URLSearchParams({ data: query }).toString());
    return elements.filter((one) => one.bounds).map(({ tags, bounds: b }) => ({
      name: tags.name ?? '(no name)',
      site: tags.website ?? tags['contact:website'],
      center: [(b.minlat + b.maxlat) / 2, (b.minlon + b.maxlon) / 2],
      // To the corner, so nothing of the area is outside.
      radiusM: Math.ceil((flat([b.minlat, b.minlon], [b.maxlat, b.maxlon]) / 2 + 100) / 100) * 100,
    }));
  };
  const escaped = name.replace(/[\\^$.*+?()[\]{}|"]/g, '.');
  const found = await look(`["name"~"${escaped}",i]`);
  if (found.length === 0) return console.log(`The map has no ski area with "${name}". Try a shorter name, or find the place in another way.`);
  for (const area of found) {
    const [lat, lon] = area.center;
    console.log(`\n${area.name}${area.site ? `  ${area.site}` : ''}`);
    console.log(`  "center": [${lat.toFixed(4)}, ${lon.toFixed(4)}],\n  "radiusM": ${area.radiusM}`);
    if (found.length > MOST_FOUND) continue;
    const near = (await look(`(around:${area.radiusM + NEIGHBOR_M},${lat},${lon})`)).filter((other) => flat(other.center, area.center) > 1);
    for (const other of near) console.log(`  Near: ${other.name}, ${Math.round(flat(other.center, area.center))} m away`);
  }
}

const plans = readdirSync(here).filter((file) => file.endsWith('.json')).map((file) => file.replace('.json', ''));
const wanted = words.filter((word) => !word.startsWith('--'));
if (words.includes('--find')) {
  if (wanted.length !== 1) throw new Error('--find needs one name in quotes');
  await find(wanted[0]);
} else {
  const unknown = wanted.filter((id) => !plans.includes(id));
  if (unknown.length) throw new Error(`no such file here: ${unknown.map((id) => `${id}.json`).join(', ')}`);
  for (const id of wanted.length ? wanted : plans) await make(id);
}

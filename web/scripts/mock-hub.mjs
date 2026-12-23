// Test-only stand-in for the hub, for looking at the page with `vite dev`.
// Usage: node scripts/mock-hub.mjs ["YouTube Music"]   (listens on 127.0.0.1:8080, PIN 1234)
// With a name, that music app plays.
import { createHash } from 'node:crypto';
import { createServer } from 'node:http';

const members = [
  { id: 'm:1', kind: 'app', name: 'Haru', channelId: 1, talking: true, muted: false, deafened: false, isHost: true, listening: false, battery: 71, signalDbm: -62, atRisk: false, run: 'running', runSince: Date.now() - 667_000 },
  { id: 'm:2', kind: 'mumble', name: '김민아', channelId: 1, talking: false, muted: true, deafened: false, isHost: false, listening: false, battery: null, signalDbm: null, atRisk: false },
  { id: 'm:3', kind: 'app', name: 'Jun', channelId: 1, talking: false, muted: false, deafened: false, isHost: false, listening: true, battery: 18, signalDbm: -88, atRisk: true },
  { id: 'w:1', kind: 'web', name: 'Sol', channelId: null, talking: false, muted: false, deafened: false, isHost: false, listening: false, battery: null, signalDbm: null, atRisk: false },
];
const item = { id: 7, track: { id: 't1', title: 'Powder Day', artist: 'Aurora', durationMs: 200000, uploaded: false }, addedBy: 'Haru', addedById: 'm:1' };
const songs = ['Powder Day', 'Chairlift', 'Summit'].map((title, i) => ({ id: `${i}`, title, artist: 'Aurora' }));
const app = process.argv[2] ? { name: process.argv[2], canSeek: true, playlist: songs, current: '0' } : null;
const sessions = new Map();
const ago = (minutes) => Date.now() - minutes * 60_000;
const talk = Array.from({ length: 30 }, (_, i) => ({ at: ago(90 - i), from: ['Haru', 'Mina', 'Jun'][Math.floor(i / 2) % 3], text: `Message ${i + 1}. Meet at the lift.`, source: i % 2 ? 'web' : 'voice' }));
const chat = [
  ...talk,
  { at: ago(9), from: 'WiFiVC', text: 'The race is on\nPowder · 1000 m\n\n/go – write it at the start\n/goal – write it when you are down\n/rank – shows the ranking\n\nOnly write while you stand still.', source: 'race' },
  { at: ago(8), from: 'Mina', text: '/goal', source: 'web' },
  { at: ago(8), from: 'WiFiVC', text: 'Mina · 1:40.4\nRank 2 of 2\nAbout 36 km/h\nOwn best: 1:38.0\nFirst: Jun · 1:20.0', source: 'race' },
  { at: ago(6), from: 'WiFiVC', text: 'Commands\n/go – you start\n/goal – you are down\n/rank – the ranking\n\n/currentTrack – this song\n/nextTrack – skip this song', source: 'info' },
  { at: ago(5), from: 'WiFiVC', text: 'Ranking\nPowder · 1000 m\n\n1. Jun · 1:20.0\n2. Mina · 1:38.0', source: 'info' },
  { at: ago(4), from: 'Jun', text: 'https://example.com/a/very/long/link/that/does/not/break/anywhere/at/all/0123456789012345678901234567890', source: 'voice' },
  { at: ago(3), from: 'Jun', text: '', source: 'system' },
].map((m, i) => ({ id: i + 1, ...m }));
const stateFor = (you) => ({
  hub: { hostName: 'Haru', version: '1.0.0', url: 'http://192.168.8.2:8080', shortUrl: 'http://slope.lan/', voiceAddress: '192.168.8.2', voicePort: 64738, online: true, appDownload: true, maxUploadMb: 20 },
  you: you ?? { id: '', name: '', role: 'guest' },
  channels: [{ id: 0, parentId: null, name: 'Root' }, { id: 1, parentId: 0, name: 'Slope' }, { id: 2, parentId: 0, name: 'Lodge' }],
  members,
  player: { status: 'playing', item, positionMs: 61000, volume: 70, shuffle: false, repeat: 'off', skipVotes: 1, skipVotesNeeded: 3 },
  race: {
    id: 5, slope: 'Powder', courseM: 1000,
    ranking: [{ name: 'Jun', bestMs: 80_000, runs: 2, kmh: 45 }, { name: '김민아', bestMs: 98_000, runs: 3, kmh: 37 }],
    tries: [{ name: 'Jun', ms: 80_000, kmh: 45, at: Date.now() }],
  },
  races: [],
  app,
  now: Date.now() - 600_000,
  queue: [item, { ...item, id: 8, track: { ...item.track, id: 't2', title: 'Chairlift', artist: null } }],
});

const send = (res, status, body) => {
  res.writeHead(status, { 'Content-Type': 'application/json' });
  res.end(body === undefined ? undefined : JSON.stringify(body));
};

const server = createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  const you = sessions.get((req.headers.authorization ?? '').replace('Bearer ', ''));
  let raw = '';
  req.on('data', (c) => (raw += c));
  req.on('end', () => {
    const body = raw ? JSON.parse(raw) : {};
    if (url.pathname === '/api/session') {
      if (body.pin && body.pin !== '1234') return send(res, 403, { code: 'wrongPin', message: 'x' });
      const who = { id: 'w:9', name: body.name, role: body.pin ? 'member' : 'guest' };
      const token = `t-${Math.random()}`;
      sessions.set(token, who);
      return send(res, 200, { token, you: who });
    }
    if (url.pathname === '/api/state') return send(res, 200, stateFor(you));
    if (!you || you.role === 'guest') return send(res, 403, { code: 'forbidden', message: 'x' });
    if (url.pathname === '/api/voice-server') return send(res, 200, { address: '192.168.8.2', port: 64738, password: 'slope2026' });
    if (url.pathname === '/api/chat' && req.method === 'GET') return send(res, 200, { messages: chat, hasMore: true });
    if (url.pathname === '/api/library') return send(res, 200, { tracks: [item.track, { ...item.track, id: 't3', title: 'Summit', artist: 'Nord' }], total: 2, page: 0, pageSize: 30 });
    return send(res, 204);
  });
});

server.on('upgrade', (req, socket) => {
  const accept = createHash('sha1').update(`${req.headers['sec-websocket-key']}258EAFA5-E914-47DA-95CA-C5AB0DC85B11`).digest('base64');
  socket.write(`HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ${accept}\r\n\r\n`);
  socket.on('data', (buf) => {
    const len = buf[1] & 0x7f;
    const mask = buf.subarray(2, 6);
    const text = Buffer.from(buf.subarray(6, 6 + len).map((b, i) => b ^ mask[i % 4])).toString();
    if (text.includes('ping')) return void socket.write(Buffer.concat([Buffer.from([0x81, 15]), Buffer.from('{"type":"pong"}')]));
    if (!text.includes('hello')) return;
    const token = JSON.parse(text).token;
    const payload = Buffer.from(JSON.stringify({ type: 'state', state: stateFor(sessions.get(token)) }));
    const head = payload.length < 126 ? Buffer.from([0x81, payload.length]) : Buffer.from([0x81, 126, payload.length >> 8, payload.length & 255]);
    socket.write(Buffer.concat([head, payload]));
  });
  socket.on('error', () => undefined);
});

server.listen(8080, '127.0.0.1');

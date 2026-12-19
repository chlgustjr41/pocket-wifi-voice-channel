// Test-only stand-in for the hub, for looking at the page with `vite dev`.
// Usage: node scripts/mock-hub.mjs   (listens on 127.0.0.1:8080, PIN 1234)
import { createHash } from 'node:crypto';
import { createServer } from 'node:http';

const members = [
  { id: 'm:1', kind: 'app', name: 'Haru', channelId: 1, talking: true, muted: false, deafened: false, isHost: true, listening: false, battery: 71, signalDbm: -62, atRisk: false },
  { id: 'm:2', kind: 'mumble', name: '김민아', channelId: 1, talking: false, muted: true, deafened: false, isHost: false, listening: false, battery: null, signalDbm: null, atRisk: false },
  { id: 'm:3', kind: 'app', name: 'Jun', channelId: 1, talking: false, muted: false, deafened: false, isHost: false, listening: true, battery: 18, signalDbm: -88, atRisk: true },
  { id: 'w:1', kind: 'web', name: 'Sol', channelId: null, talking: false, muted: false, deafened: false, isHost: false, listening: false, battery: null, signalDbm: null, atRisk: false },
];
const item = { id: 7, track: { id: 't1', title: 'Powder Day', artist: 'Aurora', durationMs: 200000, uploaded: false }, addedBy: 'Haru', addedById: 'm:1' };
const sessions = new Map();
const chat = [
  { id: 1, at: Date.now() - 600000, from: 'Haru', text: 'Lift 3 is open, meet at the top.', source: 'voice' },
  { id: 2, at: Date.now() - 300000, from: 'Mina', text: 'On my way', source: 'web' },
  { id: 3, at: Date.now() - 200000, from: 'hub', text: 'Jun started listening', source: 'system' },
];
const stateFor = (you) => ({
  hub: { hostName: 'Haru', version: '1.0.0', url: 'http://192.168.8.2:8080', shortUrl: 'http://slope.lan/', voiceAddress: '192.168.8.2', voicePort: 64738, online: true, appDownload: true, maxUploadMb: 20 },
  you: you ?? { id: '', name: '', role: 'guest' },
  channels: [{ id: 0, parentId: null, name: 'Root' }, { id: 1, parentId: 0, name: 'Slope' }, { id: 2, parentId: 0, name: 'Lodge' }],
  members,
  player: { status: 'playing', item, positionMs: 61000, volume: 70, shuffle: false, repeat: 'off', skipVotes: 1, skipVotesNeeded: 3 },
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
    if (!text.includes('hello')) return;
    const token = JSON.parse(text).token;
    const payload = Buffer.from(JSON.stringify({ type: 'state', state: stateFor(sessions.get(token)) }));
    const head = payload.length < 126 ? Buffer.from([0x81, payload.length]) : Buffer.from([0x81, 126, payload.length >> 8, payload.length & 255]);
    socket.write(Buffer.concat([head, payload]));
  });
  socket.on('error', () => undefined);
});

server.listen(8080, '127.0.0.1');

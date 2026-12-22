import type { ChatMessage, ErrorCode, HubState, Member, OtherApp, QueueItem, Role, ServerEvent, You } from '../api/model';
import { hubState } from './fixtures';

class FakeSocket {
  static readonly CONNECTING = 0;
  static readonly OPEN = 1;
  static readonly CLOSING = 2;
  static readonly CLOSED = 3;
  readyState = 0;
  binaryType = 'blob';
  onopen: (() => void) | null = null;
  onmessage: ((e: { data: unknown }) => void) | null = null;
  onclose: ((e: { code: number }) => void) | null = null;
  readonly sent: unknown[] = [];

  constructor(readonly hub: FakeHub) {
    hub.sockets.push(this);
    setTimeout(() => {
      this.readyState = 1;
      this.onopen?.();
    }, 0);
  }

  send(data: string): void {
    const parsed = JSON.parse(data) as { type: string; token?: string };
    this.sent.push(parsed);
    if (parsed.type === 'hello') {
      const you = this.hub.youFor(parsed.token ?? null);
      if (!you) return this.close(4401);
      this.emit({ type: 'state', state: this.hub.stateFor(you) });
    }
  }

  emit(event: ServerEvent): void {
    this.onmessage?.({ data: JSON.stringify(event) });
  }

  close(code = 1000): void {
    this.readyState = 3;
    this.onclose?.({ code });
  }
}

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
const fail = (code: ErrorCode, status: number) => json({ code, message: 'ignored' }, status);

/** A fake hub for tests: replaces `fetch` and `WebSocket` and answers like the real API. */
export class FakeHub {
  /** Null when the host has turned it off. */
  pin: string | null = '1234';
  readonly sockets: FakeSocket[] = [];
  readonly requests: { method: string; path: string; auth: string | null; body: unknown }[] = [];
  chat: ChatMessage[] = [{ id: 1, at: Date.UTC(2026, 11, 19, 9, 0), from: 'Haru', text: 'Lift is open', source: 'voice' }];
  state: HubState = hubState();
  private tokens = new Map<string, You>();
  private seq = 100;
  private realFetch = globalThis.fetch;
  private realSocket = globalThis.WebSocket;

  install(): void {
    globalThis.fetch = ((input: RequestInfo | URL, init?: RequestInit) => this.handle(String(input), init ?? {})) as typeof fetch;
    const hub = this;
    globalThis.WebSocket = class extends FakeSocket {
      constructor() {
        super(hub);
      }
    } as unknown as typeof WebSocket;
  }

  uninstall(): void {
    globalThis.fetch = this.realFetch;
    globalThis.WebSocket = this.realSocket;
  }

  /** A token that the hub accepts, as if the session had been created earlier. */
  issue(name: string, role: Role = 'member'): string {
    const id = role === 'host' ? 'm:1' : `w:${this.tokens.size + 1}`;
    const token = `tok-${id}-${name}`;
    this.tokens.set(token, { id, name, role });
    return token;
  }

  youFor(token: string | null): You | null {
    return token ? (this.tokens.get(token) ?? null) : null;
  }

  stateFor(you: You | null): HubState {
    return { ...this.state, you: you ?? { id: '', name: '', role: 'guest' } };
  }

  push(event: ServerEvent): void {
    this.sockets.filter((s) => s.readyState === 1).forEach((s) => s.emit(event));
  }

  addMember(m: Member): void {
    this.state = { ...this.state, members: [...this.state.members, m] };
    this.push({ type: 'members', members: this.state.members });
  }

  private async handle(url: string, init: RequestInit): Promise<Response> {
    const method = init.method ?? 'GET';
    const path = url.split('?')[0] ?? url;
    const headers = new Headers(init.headers);
    const auth = headers.get('Authorization');
    const body: unknown = typeof init.body === 'string' ? JSON.parse(init.body) : undefined;
    this.requests.push({ method, path, auth, body });
    await Promise.resolve();
    const you = this.youFor(auth?.replace('Bearer ', '') ?? null);
    const isMember = you !== null && you.role !== 'guest';

    if (path === '/api/session') {
      const req = body as { name: string; pin: string | null };
      if (this.pin !== null && req.pin !== null && req.pin !== this.pin) return fail('wrongPin', 403);
      const id = `w:${this.tokens.size + 1}`;
      const who: You = { id, name: req.name, role: req.pin === null && this.pin !== null ? 'guest' : 'member' };
      const token = `tok-${id}`;
      this.tokens.set(token, who);
      return json({ token, you: who });
    }
    if (path === '/api/state') return json(this.stateFor(you));
    if (path === '/api/voice-server') {
      return isMember ? json({ address: '192.168.8.2', port: 64738, password: 'group pass' }) : fail('forbidden', 403);
    }
    if (path === '/api/chat' && method === 'GET') {
      return isMember ? json({ messages: this.chat, hasMore: false }) : fail('forbidden', 403);
    }
    if (path === '/api/chat' && method === 'POST' && isMember) {
      const message: ChatMessage = { id: ++this.seq, at: Date.now(), from: you.name, text: (body as { text: string }).text, source: 'web' };
      this.chat = [...this.chat, message];
      this.push({ type: 'chat', message });
      return new Response(null, { status: 204 });
    }
    if (path === '/api/library') return json({ tracks: [], total: 0, page: 0, pageSize: 30 });
    if (path === '/api/player/vote-skip' && isMember) {
      const player = { ...this.state.player, skipVotes: this.state.player.skipVotes + 1 };
      this.state = { ...this.state, player };
      this.push({ type: 'player', player });
      return new Response(null, { status: 204 });
    }
    if (path.startsWith('/api/player/') && isMember) {
      return this.state.hub.ridersControl ? new Response(null, { status: 204 }) : fail('forbidden', 403);
    }
    return fail('notFound', 404);
  }

  nowPlaying(): void {
    const item: QueueItem = {
      id: 7,
      track: { id: 't1', title: 'Powder Day', artist: 'Aurora', durationMs: 200_000, uploaded: false },
      addedBy: 'Haru',
      addedById: 'm:1',
    };
    const player = { ...this.state.player, status: 'playing' as const, item, skipVotesNeeded: 2 };
    this.state = { ...this.state, player, queue: [item] };
  }

  /** A music app on the host phone takes over from the queue. */
  playApp(app: Partial<OtherApp> = {}): void {
    const song = (id: string, title: string) => ({ id, title, artist: 'Aurora' });
    const playing: OtherApp = {
      name: 'Test Music', canSeek: true, playlist: [song('1', 'Powder Day'), song('2', 'Last Lift')], current: '1', ...app,
    };
    this.nowPlaying();
    if (!playing.name) this.state = { ...this.state, player: { ...this.state.player, item: null } };
    this.state = { ...this.state, app: playing };
    this.push({ type: 'app', app: playing });
    this.push({ type: 'player', player: this.state.player });
  }
}

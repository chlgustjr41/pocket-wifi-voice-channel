import { describe, expect, it } from 'vitest';
import type { ChatMessage, OtherApp, Player, QueueItem, Role, ServerEvent } from '../api/model';
import { hubState, idlePlayer, member } from '../test/fixtures';
import { applyServerEvent, initialState, mayControl, type AppState } from './state';

const prefs = { lang: 'auto', theme: 'night', hasMumble: false } as const;
const base = (over: Partial<AppState> = {}): AppState => ({
  ...initialState(prefs),
  hub: hubState(),
  session: { token: 't', id: 'w:1', name: 'Mina', role: 'member' },
  ...over,
});
const apply = (s: AppState, ev: ServerEvent, now = 1000) => applyServerEvent(s, ev, now);
const msg = (id: number, over: Partial<ChatMessage> = {}): ChatMessage => ({ id, at: id, from: 'Haru', text: `m${id}`, source: 'voice', ...over });

describe('applyServerEvent', () => {
  it('state replaces everything and syncs the session role', () => {
    const next = apply(base(), { type: 'state', state: hubState({ you: { id: 'w:1', name: 'Mina', role: 'host' }, members: [] }) }, 55);
    expect(next.hub?.members).toEqual([]);
    expect(next.session?.role).toBe('host');
    expect(next.playerAt).toBe(55);
  });

  it('state for an anonymous guest keeps the current session', () => {
    const next = apply(base(), { type: 'state', state: hubState() });
    expect(next.session?.id).toBe('w:1');
  });

  it('members replaces the list', () => {
    const next = apply(base(), { type: 'members', members: [member({ id: 'm:5', name: 'Neo' })] });
    expect(next.hub?.members.map((m) => m.name)).toEqual(['Neo']);
  });

  it('talk sets the talking flag for exactly the listed ids', () => {
    const next = apply(base(), { type: 'talk', talking: ['m:1'] });
    expect(next.hub?.members.map((m) => m.talking)).toEqual([true, false]);
  });

  it('chat appends, counts unread, ignores duplicates, own and system messages', () => {
    let s = apply(base(), { type: 'chat', message: msg(1) });
    expect(s.chat.unread).toBe(1);
    s = apply(s, { type: 'chat', message: msg(1) });
    expect(s.chat.messages).toHaveLength(1);
    expect(s.chat.unread).toBe(1);
    s = apply(s, { type: 'chat', message: msg(2, { from: 'Mina', source: 'web' }) });
    s = apply(s, { type: 'chat', message: msg(3, { source: 'system' }) });
    expect(s.chat.unread).toBe(1);
    expect(s.chat.messages.map((m) => m.id)).toEqual([1, 2, 3]);
  });

  it('chat does not count unread while the chat is visible', () => {
    const s = apply(base({ chat: { ...initialState(prefs).chat, visible: true } }), { type: 'chat', message: msg(1) });
    expect(s.chat.unread).toBe(0);
  });

  it('chatRemoved empties the chat up to an id', () => {
    const chat = { ...initialState(prefs).chat, messages: [msg(1), msg(2), msg(3)], hasMore: true, unread: 3 };
    let s = apply(base({ chat }), { type: 'chatRemoved', until: 2 });
    expect(s.chat).toMatchObject({ messages: [msg(3)], hasMore: true, unread: 1 });
    s = apply(s, { type: 'chatRemoved', until: 3 });
    expect(s.chat).toMatchObject({ messages: [], hasMore: false, unread: 0 });
  });

  it('queue and player replace their parts and stamp the time', () => {
    const item: QueueItem = { id: 1, track: { id: 't', title: 'A', artist: null, durationMs: 1000, uploaded: false }, addedBy: 'x', addedById: 'y' };
    const q = apply(base(), { type: 'queue', queue: [item] });
    expect(q.hub?.queue).toEqual([item]);
    const player: Player = { ...idlePlayer, status: 'playing', item };
    const p = apply(q, { type: 'player', player }, 777);
    expect(p.hub?.player.status).toBe('playing');
    expect(p.playerAt).toBe(777);
  });

  it('another app takes over and gives back', () => {
    const app: OtherApp = { name: 'Test Music', canSeek: false, playlist: [], current: null };
    const s = apply(base(), { type: 'app', app });
    expect(s.hub?.app).toEqual(app);
    expect(apply(s, { type: 'app', app: null }).hub?.app).toBeNull();
  });

  it('members control the music only when the host lets them', () => {
    const as = (role: Role, ridersControl: boolean) => {
      const hub = hubState();
      return mayControl(base({ session: { token: 't', id: 'w:1', name: 'Mina', role }, hub: { ...hub, hub: { ...hub.hub, ridersControl } } }));
    };
    expect([as('guest', true), as('member', false), as('member', true), as('host', false)]).toEqual([false, false, true, true]);
  });

  it('range raises a toast per change', () => {
    const left = apply(base(), { type: 'range', name: 'Jun', change: 'left' });
    expect(left.toasts[0]).toMatchObject({ key: 'toast.rangeLeft', params: { name: 'Jun' }, tone: 'warn' });
    const back = apply(left, { type: 'range', name: 'Jun', change: 'back' });
    expect(back.toasts[1]).toMatchObject({ key: 'toast.rangeBack', tone: 'info' });
    expect(apply(back, { type: 'range', name: 'Jun', change: 'atRisk' }).toasts[2]?.key).toBe('toast.rangeAtRisk');
  });

  it('hubMoved remembers the new address', () => {
    expect(apply(base(), { type: 'hubMoved', url: 'http://10.0.0.5:8080', host: 'Mina' }).movedTo).toBe('http://10.0.0.5:8080');
  });

  it('listenRefused stops listening and explains why', () => {
    const on = base({ listen: { on: true, delayMs: 200, voiceVolume: 1, musicVolume: 1 } });
    const full = apply(on, { type: 'listenRefused', code: 'queueFull' });
    expect(full.listen.on).toBe(false);
    expect(full.toasts[0]?.key).toBe('toast.listenFull');
    expect(apply(on, { type: 'listenRefused', code: 'forbidden' }).toasts[0]?.key).toBe('toast.listenForbidden');
  });

  it('pong changes nothing', () => {
    const s = base();
    expect(apply(s, { type: 'pong' })).toBe(s);
  });

  it('events before the first state are ignored', () => {
    const s = base({ hub: null });
    expect(apply(s, { type: 'members', members: [] })).toBe(s);
    expect(apply(s, { type: 'talk', talking: [] })).toBe(s);
  });
});

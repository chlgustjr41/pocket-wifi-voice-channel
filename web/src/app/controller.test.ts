import { ApiFailure } from '../api/client';
import type { ErrorCode } from '../api/model';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Store } from '../lib/storage';
import { FakeHub } from '../test/FakeHub';
import { testEnv } from '../test/fixtures';
import { Controller } from './controller';

let hub: FakeHub;
let controller: Controller | null = null;

beforeEach(() => {
  hub = new FakeHub();
  hub.install();
});

afterEach(() => {
  controller?.leave();
  controller = null;
  hub.uninstall();
  vi.restoreAllMocks();
});

const make = (store: Store, env = testEnv()) => (controller = new Controller(env, store));

describe('session restore', () => {
  it('opens the channel view with a remembered working token', async () => {
    const store = new Store(false);
    store.save({ token: hub.issue('Mina'), name: 'Mina', pin: '1234' });
    const c = make(store);
    await c.init();
    expect(c.getState().view).toBe('app');
    expect(c.getState().session).toMatchObject({ name: 'Mina', role: 'member' });
    expect(hub.requests.find((r) => r.path === '/api/state')?.auth).toMatch(/^Bearer tok-/);
  });

  it('makes a new session from the remembered name and PIN when the token is dead', async () => {
    const store = new Store(false);
    store.save({ token: 'dead', name: 'Mina', pin: '1234' });
    const c = make(store);
    await c.init();
    expect(c.getState().view).toBe('app');
    expect(c.getState().session?.role).toBe('member');
    expect(store.load().token).not.toBe('dead');
  });

  it('goes to the start screen when the token is dead and there is no PIN to retry', async () => {
    const store = new Store(false);
    store.save({ token: 'dead' });
    const c = make(store);
    await c.init();
    expect(c.getState()).toMatchObject({ view: 'start', session: null, ready: true });
    expect(store.load().token).toBe('');
  });

  it('keeps the PIN when the hub cannot be reached, and forgets it only when it is wrong', async () => {
    const store = new Store(false);
    const c = make(store);
    await c.init();
    await c.join('Mina', '1234');
    c.enterApp();
    const failWith = (code: ErrorCode | 'network') =>
      vi.spyOn(c.api, 'createSession').mockRejectedValueOnce(new ApiFailure(code, 0));
    const state = vi.spyOn(c.api, 'state').mockRejectedValue(new ApiFailure('unauthorized', 401));

    failWith('network');
    await c.init();
    expect(c.getState()).toMatchObject({ view: 'app', hubReachable: false });
    failWith('removed');
    await c.init();
    expect(c.getState()).toMatchObject({ view: 'start', session: null, joinError: 'err.removed' });
    expect(store.load()).toMatchObject({ name: 'Mina', pin: '1234', token: '' });

    store.save({ token: 'dead' });
    failWith('wrongPin');
    await c.init();
    expect(store.load()).toMatchObject({ name: 'Mina', pin: '' });
    state.mockRestore();
  });

  it('works when localStorage throws: the session lives in memory', async () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('denied');
    });
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('denied');
    });
    const store = new Store(false);
    const first = make(store);
    await first.init();
    expect(await first.join('Mina', '1234')).toBe(true);
    expect(store.load()).toMatchObject({ name: 'Mina', pin: '1234' });
    first.stopPolling();
    const second = make(store);
    await second.init();
    expect(second.getState()).toMatchObject({ view: 'app', session: { name: 'Mina' } });
  });

  it('uses a host link token and removes it from the address', async () => {
    window.history.replaceState(null, '', '/#token=x');
    const c = make(new Store(true), testEnv({ hostToken: hub.issue('Haru', 'host') }));
    await c.init();
    expect(c.getState().session?.role).toBe('host');
    expect(window.location.hash).toBe('');
  });

  it('ignores a link with the token of another rider', async () => {
    const store = new Store(false);
    store.save({ token: hub.issue('Mina'), name: 'Mina', pin: '1234' });
    const c = make(store, testEnv({ hostToken: hub.issue('Sora') }));
    await c.init();
    expect(c.getState().session).toMatchObject({ name: 'Mina', role: 'member' });
  });

  it('shows a wrong PIN as a translated error key', async () => {
    const c = make(new Store(true));
    await c.init();
    expect(await c.join('Mina', '0000')).toBe(false);
    expect(c.getState().joinError).toBe('err.wrongPin');
    expect(c.getState().session).toBeNull();
  });

  it('forgets the session on leave', async () => {
    const store = new Store(false);
    const c = make(store);
    await c.init();
    await c.join('Mina', '1234');
    c.enterApp();
    c.leave();
    expect(c.getState()).toMatchObject({ view: 'start', session: null });
    expect(store.load()).toMatchObject({ token: '', pin: '' });
  });
});

describe('chat', () => {
  it('forgets messages that the host has cleared while the page was away', async () => {
    const store = new Store(false);
    store.save({ token: hub.issue('Mina'), name: 'Mina', pin: '1234' });
    const c = make(store);
    await c.init();
    await c.loadChat();
    expect(c.getState().chat.messages.map((m) => m.text)).toEqual(['Lift is open']);
    hub.chat = [{ id: 1000, at: 1000, from: 'Haru', text: 'New start', source: 'voice' }];
    await c.loadChat();
    expect(c.getState().chat.messages.map((m) => m.text)).toEqual(['New start']);
  });
});

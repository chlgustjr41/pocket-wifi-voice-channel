import { Api, ApiFailure } from '../api/client';
import type { ClientEvent, PlayerAction, PlayerCommand, SessionResponse } from '../api/model';
import { HubSocket } from '../api/socket';
import { Listener } from '../audio/listener';
import type { Key } from '../i18n';
import type { Env } from '../lib/env';
import { Store } from '../lib/storage';
import {
  addToast,
  applyServerEvent,
  initialState,
  mergeMessages,
  type AppState,
  type Prefs,
  type Toast,
} from './state';

const TOAST_MS = 6000;
const POLL_MS = 8000;
const RENEW_MS = 4000;

export const errorKey = (e: unknown): Key => `err.${e instanceof ApiFailure ? e.code : 'internal'}`;

/** All behaviour of the page. React only reads the state and calls these methods. */
export class Controller {
  readonly api = new Api();
  private readonly storage: Store;
  private state: AppState;
  private readonly subscribers = new Set<() => void>();
  private socket: HubSocket | null = null;
  private readonly listener: Listener;
  private poll: ReturnType<typeof setInterval> | null = null;
  private renewTimer: ReturnType<typeof setTimeout> | null = null;

  constructor(readonly env: Env, storage?: Store) {
    this.storage = storage ?? new Store(false, env.portal ? 'sessionStorage' : 'localStorage');
    const saved = this.storage.load();
    this.state = initialState({ lang: saved.lang, theme: saved.theme, hasMumble: saved.hasMumble });
    this.listener = new Listener((delayMs) => {
      if (Math.abs(delayMs - this.state.listen.delayMs) >= 20 || delayMs === 0) {
        this.set((s) => ({ ...s, listen: { ...s.listen, delayMs } }));
      }
    });
  }

  readonly getState = (): AppState => this.state;

  readonly subscribe = (fn: () => void): (() => void) => {
    this.subscribers.add(fn);
    return () => {
      this.subscribers.delete(fn);
    };
  };

  get saved() {
    return this.storage.load();
  }

  private set(update: (s: AppState) => AppState): void {
    const before = this.state;
    this.state = update(before);
    if (this.state.toastSeq !== before.toastSeq) {
      const id = this.state.toastSeq;
      setTimeout(() => this.dismissToast(id), TOAST_MS);
    }
    this.subscribers.forEach((fn) => fn());
  }

  private toast(tone: Toast['tone'], key: Key, params?: Toast['params']): void {
    this.set((s) => addToast(s, tone, key, params));
  }

  toastCopied(): void {
    this.toast('info', 'toast.copied');
  }

  dismissToast(id: number): void {
    this.set((s) => ({ ...s, toasts: s.toasts.filter((t) => t.id !== id) }));
  }

  // Start and restore

  async init(): Promise<void> {
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState === 'visible') this.listener.resume();
    });
    const saved = this.storage.load();
    const hostToken = this.env.hostToken;
    if (hostToken) {
      window.history.replaceState(null, '', window.location.pathname + window.location.search);
    }
    if (hostToken && (await this.isHostToken(hostToken))) {
      this.storage.save({ token: hostToken });
      await this.adopt();
    } else if (saved.token) {
      this.api.token = saved.token;
      await this.adopt();
    }
    this.set((s) => ({ ...s, ready: true }));
  }

  /** Only the host link may bring a session, so a link cannot sign anybody in as another rider. */
  private async isHostToken(token: string): Promise<boolean> {
    this.api.token = token;
    const hub = await this.api.state().catch(() => null);
    const isHost = hub?.you.role === 'host';
    if (!isHost) this.api.token = null;
    return isHost;
  }

  /** Checks the remembered token. A dead token is replaced with the remembered name and PIN. */
  private async adopt(): Promise<void> {
    try {
      const hub = await this.api.state();
      if (hub.you.id === '') {
        await this.renew();
        return;
      }
      this.set((s) => ({
        ...s,
        hub,
        playerAt: Date.now(),
        session: { token: this.api.token ?? '', id: hub.you.id, name: hub.you.name, role: hub.you.role },
      }));
      this.enterApp();
    } catch (e) {
      if (e instanceof ApiFailure && e.code === 'unauthorized') await this.renew();
      else this.set((s) => ({ ...s, hubReachable: false }));
    }
  }

  private async renew(): Promise<void> {
    const { name, pin } = this.storage.load();
    if (name) {
      try {
        const res = await this.api.createSession(name, pin || null);
        this.applySession(res);
        if (this.state.view === 'app') this.connect();
        else this.enterApp();
        return;
      } catch (e) {
        const code = e instanceof ApiFailure ? e.code : 'internal';
        if (code === 'network' || code === 'rateLimited') {
          // Nothing is wrong with the name or the PIN, so keep trying.
          this.set((s) => ({ ...s, hubReachable: false }));
          this.renewTimer = setTimeout(() => void this.renew(), RENEW_MS);
          return;
        }
        this.endSession(code === 'wrongPin');
        this.set((s) => ({ ...s, joinError: errorKey(e) }));
        return;
      }
    }
    this.endSession(true);
  }

  private applySession(res: SessionResponse): void {
    this.api.token = res.token;
    this.storage.save({ token: res.token });
    this.set((s) => ({
      ...s,
      session: { token: res.token, id: res.you.id, name: res.you.name, role: res.you.role },
      voice: null,
    }));
  }

  private endSession(forgetPin: boolean): void {
    if (this.renewTimer) clearTimeout(this.renewTimer);
    this.renewTimer = null;
    this.socket?.stop();
    this.socket = null;
    this.listener.stop();
    this.api.token = null;
    this.storage.save(forgetPin ? { token: '', pin: '' } : { token: '' });
    this.set((s) => ({ ...initialState(s.prefs), ready: true, toasts: s.toasts, toastSeq: s.toastSeq }));
  }

  leave(): void {
    this.endSession(true);
  }

  async refreshPublic(): Promise<void> {
    try {
      const hub = await this.api.state();
      this.set((s) => ({ ...s, ...(s.view === 'app' ? {} : { hub, playerAt: Date.now() }), hubReachable: true }));
    } catch {
      this.set((s) => ({ ...s, hubReachable: false }));
    }
  }

  startPolling(): void {
    this.stopPolling();
    void this.refreshPublic();
    this.poll = setInterval(() => void this.refreshPublic(), POLL_MS);
  }

  stopPolling(): void {
    if (this.poll) clearInterval(this.poll);
    this.poll = null;
  }

  setPrefs(patch: Partial<Prefs>): void {
    this.storage.save(patch);
    this.set((s) => ({ ...s, prefs: { ...s.prefs, ...patch } }));
  }

  // Joining

  async join(name: string, pin: string | null): Promise<boolean> {
    this.set((s) => ({ ...s, joining: true, joinError: null }));
    try {
      const res = await this.api.createSession(name.trim(), pin);
      this.storage.save({ name: name.trim(), pin: pin ?? '' });
      this.applySession(res);
      if (res.you.role !== 'guest') await this.loadVoice();
      if (this.state.view === 'app') {
        this.connect();
        if (res.you.role !== 'guest') void this.loadChat();
      }
      this.set((s) => ({ ...s, joining: false }));
      return true;
    } catch (e) {
      this.set((s) => ({ ...s, joining: false, joinError: errorKey(e) }));
      return false;
    }
  }

  upgrade(pin: string): Promise<boolean> {
    const name = this.state.session?.name ?? this.storage.load().name;
    return this.join(name, pin);
  }

  async loadVoice(): Promise<void> {
    try {
      const voice = await this.api.voiceServer();
      this.set((s) => ({ ...s, voice }));
    } catch (e) {
      this.fail(e);
    }
  }

  enterApp(): void {
    this.stopPolling();
    this.set((s) => ({ ...s, view: 'app' }));
    this.connect();
    if (this.state.session?.role !== 'guest') {
      if (!this.state.voice) void this.loadVoice();
      void this.loadChat();
    }
  }

  confirmMumble(value: boolean): void {
    this.setPrefs({ hasMumble: value });
  }

  dismissMoved(): void {
    this.set((s) => ({ ...s, movedTo: null }));
  }

  // Socket

  private connect(): void {
    const token = this.api.token;
    this.socket?.stop();
    if (!token) return;
    let wasOpen = false;
    this.socket = new HubSocket(token, {
      onEvent: (ev) => {
        this.set((s) => applyServerEvent(s, ev, Date.now()));
        if (ev.type === 'listenRefused') this.listener.stop();
      },
      onAudio: (frame) => this.listener.push(frame),
      onLink: (link) => {
        this.set((s) => ({ ...s, link }));
        if (link === 'open' && !wasOpen) {
          wasOpen = true;
          this.afterOpen();
        } else if (link !== 'open') {
          wasOpen = false;
        }
      },
      onUnauthorized: () => void this.renew(),
    });
    this.socket.start();
  }

  private afterOpen(): void {
    if (this.state.listen.on) this.sendListen(true);
    if (this.state.chat.loaded) void this.loadChat();
  }

  private sendListen(on: boolean): void {
    const ev: ClientEvent = { type: 'listen', voice: on, music: on };
    this.socket?.send(ev);
  }

  // Failures

  private fail(e: unknown): void {
    if (e instanceof ApiFailure && e.code === 'unauthorized') {
      void this.renew();
      return;
    }
    this.toast('error', errorKey(e));
  }

  reportError(e: unknown): void {
    this.fail(e);
  }

  private async act(job: Promise<unknown>): Promise<boolean> {
    try {
      await job;
      return true;
    } catch (e) {
      this.fail(e);
      return false;
    }
  }

  // Chat

  async loadChat(): Promise<void> {
    const known = new Set(this.state.chat.messages.map((m) => m.id));
    try {
      const page = await this.api.chat();
      const first = page.messages[0]?.id ?? 0;
      this.set((s) => {
        // The host can clear the chat while this page sleeps. So old messages only stay when the new page follows them.
        const follows = s.chat.loaded && page.hasMore && page.messages.some((m) => known.has(m.id));
        const kept = s.chat.messages.filter((m) => !known.has(m.id) || (follows && m.id < first));
        return {
          ...s,
          chat: { ...s.chat, messages: mergeMessages(kept, page.messages), hasMore: follows ? s.chat.hasMore : page.hasMore, loaded: true },
        };
      });
    } catch (e) {
      this.fail(e);
    }
  }

  async loadOlder(): Promise<void> {
    const first = this.state.chat.messages[0];
    if (!first || this.state.chat.loadingOlder) return;
    this.set((s) => ({ ...s, chat: { ...s.chat, loadingOlder: true } }));
    try {
      const page = await this.api.chat(first.id);
      this.set((s) => ({
        ...s,
        chat: { ...s.chat, messages: mergeMessages(s.chat.messages, page.messages), hasMore: page.hasMore, loadingOlder: false },
      }));
    } catch (e) {
      this.set((s) => ({ ...s, chat: { ...s.chat, loadingOlder: false } }));
      this.fail(e);
    }
  }

  sendChat(text: string): Promise<boolean> {
    return this.act(this.api.sendChat(text));
  }

  setChatVisible(visible: boolean): void {
    if (this.state.chat.visible === visible && (!visible || this.state.chat.unread === 0)) return;
    this.set((s) => ({ ...s, chat: { ...s.chat, visible, unread: visible ? 0 : s.chat.unread } }));
  }

  // Music

  addToQueue(trackId: string): Promise<boolean> {
    return this.act(this.api.addToQueue(trackId));
  }

  removeFromQueue(id: number): Promise<boolean> {
    return this.act(this.api.removeFromQueue(id));
  }

  moveInQueue(id: number, to: number): Promise<boolean> {
    return this.act(this.api.moveInQueue(id, to));
  }

  command(action: PlayerAction, cmd?: PlayerCommand): Promise<boolean> {
    return this.act(this.api.player(action, cmd));
  }

  voteSkip(): Promise<boolean> {
    return this.act(this.api.voteSkip());
  }

  // Listening

  toggleListen(): void {
    if (this.state.listen.on) {
      this.sendListen(false);
      this.listener.stop();
      this.set((s) => ({ ...s, listen: { ...s.listen, on: false, delayMs: 0 } }));
      return;
    }
    if (!this.listener.start()) {
      this.toast('error', 'toast.noAudio');
      return;
    }
    this.listener.setVolume('voice', this.state.listen.voiceVolume);
    this.listener.setVolume('music', this.state.listen.musicVolume);
    this.set((s) => ({ ...s, listen: { ...s.listen, on: true } }));
    this.sendListen(true);
  }

  setVolume(bus: 'voice' | 'music', value: number): void {
    this.listener.setVolume(bus, value);
    this.set((s) => ({
      ...s,
      listen: { ...s.listen, [bus === 'voice' ? 'voiceVolume' : 'musicVolume']: value },
    }));
  }
}

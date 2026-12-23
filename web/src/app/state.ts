import type {
  ChatMessage,
  HubState,
  Role,
  ServerEvent,
  VoiceServer,
} from '../api/model';
import type { Key } from '../i18n';
import type { Link } from '../api/socket';

export interface Prefs {
  lang: 'auto' | 'en' | 'ko';
  theme: 'night' | 'snow';
  hasMumble: boolean;
}

export interface Toast {
  id: number;
  tone: 'info' | 'warn' | 'error';
  key: Key;
  params?: Record<string, string | number>;
}

export interface Session {
  token: string;
  id: string;
  name: string;
  role: Role;
}

export interface ChatState {
  messages: ChatMessage[];
  hasMore: boolean;
  loaded: boolean;
  loadingOlder: boolean;
  unread: number;
  visible: boolean;
}

export interface ListenState {
  on: boolean;
  delayMs: number;
  voiceVolume: number;
  musicVolume: number;
}

export interface AppState {
  ready: boolean;
  view: 'start' | 'app';
  session: Session | null;
  hub: HubState | null;
  hubReachable: boolean;
  /** `Date.now()` when the player snapshot arrived, to count the position on locally. */
  playerAt: number;
  /** How many milliseconds this device is ahead of the clock of the host. */
  clockAhead: number;
  link: Link;
  voice: VoiceServer | null;
  chat: ChatState;
  listen: ListenState;
  toasts: Toast[];
  toastSeq: number;
  prefs: Prefs;
  movedTo: string | null;
  joining: boolean;
  joinError: Key | null;
}

export const initialState = (prefs: Prefs): AppState => ({
  ready: false,
  view: 'start',
  session: null,
  hub: null,
  hubReachable: true,
  playerAt: 0,
  clockAhead: 0,
  link: 'connecting',
  voice: null,
  chat: { messages: [], hasMore: false, loaded: false, loadingOlder: false, unread: 0, visible: false },
  listen: { on: false, delayMs: 0, voiceVolume: 1, musicVolume: 1 },
  toasts: [],
  toastSeq: 0,
  prefs,
  movedTo: null,
  joining: false,
  joinError: null,
});

/** The host always may. Members only when the host lets them. */
export function mayControl(s: AppState): boolean {
  const role = s.session?.role;
  return role === 'host' || (role === 'member' && s.hub?.hub.ridersControl === true);
}

export function addToast(s: AppState, tone: Toast['tone'], key: Key, params?: Toast['params']): AppState {
  const toast: Toast = { id: s.toastSeq + 1, tone, key, params };
  return { ...s, toasts: [...s.toasts.slice(-2), toast], toastSeq: toast.id };
}

/** Merges older or newer messages by id, oldest first. */
export function mergeMessages(a: ChatMessage[], b: ChatMessage[]): ChatMessage[] {
  const byId = new Map<number, ChatMessage>();
  for (const m of [...a, ...b]) byId.set(m.id, m);
  return [...byId.values()].sort((x, y) => x.id - y.id);
}

const rangeKey = { left: 'toast.rangeLeft', atRisk: 'toast.rangeAtRisk', back: 'toast.rangeBack' } as const;

/** Applies one server event. Pure: the clock comes in as `now`. */
export function applyServerEvent(s: AppState, ev: ServerEvent, now: number): AppState {
  switch (ev.type) {
    case 'state': {
      const you = ev.state.you;
      const session =
        s.session && you.id !== ''
          ? { ...s.session, id: you.id, name: you.name, role: you.role }
          : s.session;
      return { ...s, hub: ev.state, session, playerAt: now, clockAhead: clockAhead(ev.state, now), hubReachable: true };
    }
    case 'members':
      return s.hub ? { ...s, hub: { ...s.hub, members: ev.members } } : s;
    case 'talk':
      return s.hub
        ? {
            ...s,
            hub: {
              ...s.hub,
              members: s.hub.members.map((m) => {
                const talking = ev.talking.includes(m.id);
                return m.talking === talking ? m : { ...m, talking };
              }),
            },
          }
        : s;
    case 'chat': {
      const own = ev.message.source !== 'system' && ev.message.from === s.session?.name;
      const seen = s.chat.messages.some((m) => m.id === ev.message.id);
      const unread = s.chat.visible || own || seen || ev.message.source === 'system' ? s.chat.unread : s.chat.unread + 1;
      return { ...s, chat: { ...s.chat, messages: mergeMessages(s.chat.messages, [ev.message]), unread } };
    }
    case 'chatRemoved': {
      const messages = s.chat.messages.filter((m) => m.id > ev.until);
      return { ...s, chat: { ...s.chat, messages, hasMore: s.chat.hasMore && messages.length > 0, unread: Math.min(s.chat.unread, messages.length) } };
    }
    case 'queue':
      return s.hub ? { ...s, hub: { ...s.hub, queue: ev.queue } } : s;
    case 'player':
      return s.hub ? { ...s, hub: { ...s.hub, player: ev.player }, playerAt: now } : s;
    case 'app':
      return s.hub ? { ...s, hub: { ...s.hub, app: ev.app } } : s;
    case 'race':
      return s.hub ? { ...s, hub: { ...s.hub, race: ev.race } } : s;
    case 'races':
      return s;
    case 'range':
      return addToast(s, ev.change === 'back' ? 'info' : 'warn', rangeKey[ev.change], { name: ev.name });
    case 'hubMoved':
      return { ...s, movedTo: ev.url };
    case 'listenRefused':
      return addToast({ ...s, listen: { ...s.listen, on: false, delayMs: 0 } }, 'error', ev.code === 'forbidden' ? 'toast.listenForbidden' : 'toast.listenFull');
    case 'pong':
      return s;
  }
}

/** An older hub does not send its clock. */
function clockAhead(state: HubState, now: number): number {
  return state.now > 0 ? now - state.now : 0;
}

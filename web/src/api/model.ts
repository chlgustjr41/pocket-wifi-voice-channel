// Mirrors engine/crates/common/src/model.rs by hand. Change both together.

export type Role = 'guest' | 'member' | 'host';
export type MemberKind = 'app' | 'mumble' | 'dj' | 'web';

export interface Member {
  id: string;
  kind: MemberKind;
  name: string;
  channelId: number | null;
  talking: boolean;
  muted: boolean;
  deafened: boolean;
  isHost: boolean;
  listening: boolean;
  battery: number | null;
  signalDbm: number | null;
  atRisk: boolean;
  run: RunState;
  /** When the run began, on the clock of the host. */
  runSince: number | null;
}

/** From the words "/go" and "/goal" in the chat. */
export type RunState = 'none' | 'running' | 'down';

export interface Race {
  slope: string | null;
  courseM: number | null;
  /** The best run of each rider, the fastest first. */
  ranking: { name: string; bestMs: number; runs: number; kmh: number | null }[];
}

export interface Channel {
  id: number;
  parentId: number | null;
  name: string;
}

export interface Track {
  id: string;
  title: string;
  artist: string | null;
  durationMs: number;
  uploaded: boolean;
}

export interface QueueItem {
  id: number;
  track: Track;
  addedBy: string;
  addedById: string;
}

export type PlayerStatus = 'idle' | 'playing' | 'paused';
export type Repeat = 'off' | 'all' | 'one';

export interface Player {
  status: PlayerStatus;
  item: QueueItem | null;
  positionMs: number;
  volume: number;
  shuffle: boolean;
  repeat: Repeat;
  skipVotes: number;
  skipVotesNeeded: number;
}

export interface AppSong {
  id: string;
  title: string;
  artist: string | null;
}

/** Another app on the host phone that plays instead of the queue. */
export interface OtherApp {
  /** `null` when only its sound is known. Then nobody can control it. */
  name: string | null;
  canSeek: boolean;
  playlist: AppSong[];
  current: string | null;
}

/** The text of `race` and `info` is a card: a title, then one fact in each line, and an empty line between parts. */
export type ChatSource = 'voice' | 'web' | 'system' | 'race' | 'info';

export interface ChatMessage {
  id: number;
  at: number;
  from: string;
  text: string;
  source: ChatSource;
}

export interface HubInfo {
  hostName: string;
  version: string;
  url: string;
  shortUrl: string | null;
  voiceAddress: string;
  voicePort: number;
  online: boolean;
  appDownload: boolean;
  /** Without it everybody on the Wi-Fi is a member. */
  needsPin: boolean;
  maxUploadMb: number;
  ridersControl: boolean;
}

export interface You {
  id: string;
  name: string;
  role: Role;
}

export interface HubState {
  hub: HubInfo;
  you: You;
  channels: Channel[];
  members: Member[];
  player: Player;
  queue: QueueItem[];
  app: OtherApp | null;
  /** `null` when no race is on. */
  race: Race | null;
  /** The clock of the host. */
  now: number;
}

export type ClientKind = 'app' | 'web';

export interface SessionRequest {
  name: string;
  pin: string | null;
  client: ClientKind;
}

export interface SessionResponse {
  token: string;
  you: You;
}

export interface VoiceServer {
  address: string;
  port: number;
  password: string;
}

export interface ChatRequest {
  text: string;
}

export interface ChatPage {
  messages: ChatMessage[];
  hasMore: boolean;
}

export interface LibraryPage {
  tracks: Track[];
  total: number;
  page: number;
  pageSize: number;
}

export interface AddToQueue {
  trackId: string;
}

export interface MoveInQueue {
  id: number;
  to: number;
}

export type PlayerAction = 'play' | 'pause' | 'next' | 'prev' | 'seek' | 'jump' | 'volume' | 'shuffle' | 'repeat';

export interface PlayerCommand {
  positionMs?: number;
  song?: string;
  volume?: number;
  shuffle?: boolean;
  repeat?: Repeat;
}

export type ErrorCode =
  | 'badRequest'
  | 'unauthorized'
  | 'forbidden'
  | 'notFound'
  | 'wrongPin'
  | 'nameTaken'
  | 'removed'
  | 'blocked'
  | 'rateLimited'
  | 'tooLarge'
  | 'notAudio'
  | 'storageFull'
  | 'queueFull'
  | 'offline'
  | 'internal';

export interface ApiError {
  code: ErrorCode;
  message: string;
}

export type RangeChange = 'left' | 'atRisk' | 'back';

export type ServerEvent =
  | { type: 'state'; state: HubState }
  | { type: 'members'; members: Member[] }
  | { type: 'talk'; talking: string[] }
  | { type: 'chat'; message: ChatMessage }
  /** All messages up to this id are deleted. */
  | { type: 'chatRemoved'; until: number }
  | { type: 'queue'; queue: QueueItem[] }
  | { type: 'player'; player: Player }
  | { type: 'app'; app: OtherApp | null }
  | { type: 'race'; race: Race | null }
  /** The older leaderboards. Only the app shows them. */
  | { type: 'races' }
  | { type: 'range'; name: string; change: RangeChange }
  | { type: 'hubMoved'; url: string; host: string }
  | { type: 'listenRefused'; code: ErrorCode }
  | { type: 'pong' };

export type ClientEvent =
  | { type: 'hello'; token: string }
  | { type: 'ping' }
  | { type: 'listen'; voice: boolean; music: boolean };

export const BUS_VOICE = 1;
export const BUS_MUSIC = 2;
export const VOICE_RATE = 16_000;
export const MUSIC_RATE = 32_000;
export const CLOSE_UNAUTHORIZED = 4401;

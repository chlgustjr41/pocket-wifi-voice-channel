import { BUS_MUSIC, BUS_VOICE, MUSIC_RATE, VOICE_RATE } from '../api/model';

export const JITTER_S = 0.2;
export const MAX_QUEUE_S = 0.6;

export interface Schedule {
  /** When the next frame should start. 0 means not primed yet. */
  next: number;
  /** Dropping frames until the queue is back near the jitter buffer. */
  skipping: boolean;
}

export type PlanAction = 'prime' | 'play' | 'reprime' | 'skip';

export interface Plan {
  action: PlanAction;
  /** Start time on the AudioContext clock. Null when the frame is dropped. */
  startAt: number | null;
  schedule: Schedule;
}

export const emptySchedule = (): Schedule => ({ next: 0, skipping: false });

/** Decides when to play a frame. Pure, so it can be tested without audio. */
export function planFrame(s: Schedule, now: number, frameS: number): Plan {
  if (s.next === 0) {
    return { action: 'prime', startAt: now + JITTER_S, schedule: { next: now + JITTER_S + frameS, skipping: false } };
  }
  if (s.next < now) {
    return { action: 'reprime', startAt: now + JITTER_S, schedule: { next: now + JITTER_S + frameS, skipping: false } };
  }
  const queued = s.next - now;
  if (s.skipping || queued > MAX_QUEUE_S) {
    if (queued > JITTER_S + frameS) return { action: 'skip', startAt: null, schedule: { ...s, skipping: true } };
  }
  return { action: 'play', startAt: s.next, schedule: { next: s.next + frameS, skipping: false } };
}

export interface Frame {
  bus: typeof BUS_VOICE | typeof BUS_MUSIC;
  seq: number;
  rate: number;
  samples: Float32Array;
}

/** bus (1 byte), sequence (4 bytes LE), then 16 bit LE mono samples. */
export function parseFrame(buf: ArrayBuffer): Frame | null {
  if (buf.byteLength < 7) return null;
  const view = new DataView(buf);
  const bus = view.getUint8(0);
  if (bus !== BUS_VOICE && bus !== BUS_MUSIC) return null;
  const count = (buf.byteLength - 5) >> 1;
  const samples = new Float32Array(count);
  for (let i = 0; i < count; i++) samples[i] = view.getInt16(5 + i * 2, true) / 32768;
  return { bus, seq: view.getUint32(1, true), rate: bus === BUS_VOICE ? VOICE_RATE : MUSIC_RATE, samples };
}

/** True when `seq` is the same as or older than `last`, counting around the 32 bit wrap. */
export const isStale = (last: number, seq: number): boolean => ((seq - last) | 0) <= 0;

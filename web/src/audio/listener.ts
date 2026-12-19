import { BUS_VOICE } from '../api/model';
import { emptySchedule, isStale, parseFrame, planFrame, type Schedule } from './schedule';

type Ctor = typeof AudioContext;

interface Lane {
  gain: GainNode;
  schedule: Schedule;
  lastSeq: number | null;
  queuedS: number;
}

/** Plays the voice and music frames with scheduled buffers. No worklets, no HTTPS-only APIs. */
export class Listener {
  private ctx: AudioContext | null = null;
  private lanes: Record<number, Lane> = {};
  private volumes = { voice: 1, music: 1 };

  constructor(private readonly onDelay: (ms: number) => void) {}

  /** Call inside a click handler: iOS only starts audio from a user gesture. */
  start(): boolean {
    const Ctx: Ctor | undefined =
      window.AudioContext ?? (window as unknown as { webkitAudioContext?: Ctor }).webkitAudioContext;
    if (!Ctx) return false;
    const ctx = this.ctx ?? new Ctx();
    this.ctx = ctx;
    void ctx.resume();
    const silent = ctx.createBuffer(1, 1, 22_050);
    const src = ctx.createBufferSource();
    src.buffer = silent;
    src.connect(ctx.destination);
    src.start(0);
    for (const bus of [1, 2]) {
      const gain = ctx.createGain();
      gain.gain.value = bus === BUS_VOICE ? this.volumes.voice : this.volumes.music;
      gain.connect(ctx.destination);
      this.lanes[bus] = { gain, schedule: emptySchedule(), lastSeq: null, queuedS: 0 };
    }
    return true;
  }

  stop(): void {
    const ctx = this.ctx;
    this.ctx = null;
    this.lanes = {};
    this.onDelay(0);
    if (ctx) void ctx.close().catch(() => undefined);
  }

  /** The browser may suspend the context when the page was hidden. */
  resume(): void {
    if (this.ctx && this.ctx.state !== 'running') void this.ctx.resume();
  }

  setVolume(bus: 'voice' | 'music', value: number): void {
    this.volumes[bus] = value;
    const lane = this.lanes[bus === 'voice' ? 1 : 2];
    if (lane) lane.gain.gain.value = value;
  }

  push(data: ArrayBuffer): void {
    const ctx = this.ctx;
    if (!ctx) return;
    const frame = parseFrame(data);
    const lane = frame && this.lanes[frame.bus];
    if (!frame || !lane) return;
    if (lane.lastSeq !== null && isStale(lane.lastSeq, frame.seq)) return;
    lane.lastSeq = frame.seq;
    const plan = planFrame(lane.schedule, ctx.currentTime, frame.samples.length / frame.rate);
    lane.schedule = plan.schedule;
    if (plan.startAt === null) return;
    const buffer = ctx.createBuffer(1, frame.samples.length, frame.rate);
    buffer.copyToChannel(frame.samples as Float32Array<ArrayBuffer>, 0);
    const src = ctx.createBufferSource();
    src.buffer = buffer;
    src.connect(lane.gain);
    src.start(plan.startAt);
    lane.queuedS = plan.schedule.next - ctx.currentTime;
    this.onDelay(Math.round(Math.max(0, ...Object.values(this.lanes).map((l) => l.queuedS)) * 1000));
  }
}

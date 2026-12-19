import { describe, expect, it } from 'vitest';
import { emptySchedule, isStale, JITTER_S, MAX_QUEUE_S, parseFrame, planFrame } from './schedule';

const FRAME = 0.02;

describe('planFrame', () => {
  it('primes the first frame one jitter buffer ahead', () => {
    const plan = planFrame(emptySchedule(), 10, FRAME);
    expect(plan.action).toBe('prime');
    expect(plan.startAt).toBeCloseTo(10 + JITTER_S);
    expect(plan.schedule.next).toBeCloseTo(10 + JITTER_S + FRAME);
  });

  it('plays frames back to back while they arrive on time', () => {
    let s = planFrame(emptySchedule(), 10, FRAME).schedule;
    const plan = planFrame(s, 10.02, FRAME);
    expect(plan.action).toBe('play');
    expect(plan.startAt).toBeCloseTo(s.next);
    s = plan.schedule;
    expect(s.next).toBeCloseTo(10 + JITTER_S + 2 * FRAME);
  });

  it('re-primes when a frame is late', () => {
    const s = { next: 10.1, skipping: false };
    const plan = planFrame(s, 10.5, FRAME);
    expect(plan.action).toBe('reprime');
    expect(plan.startAt).toBeCloseTo(10.5 + JITTER_S);
  });

  it('drops frames while the queue is longer than 600 ms, until it is back near the jitter buffer', () => {
    let s = { next: 10 + MAX_QUEUE_S + 0.1, skipping: false };
    let plan = planFrame(s, 10, FRAME);
    expect(plan.action).toBe('skip');
    expect(plan.startAt).toBeNull();
    s = plan.schedule;
    expect(planFrame(s, 10.3, FRAME).action).toBe('skip');
    plan = planFrame(s, 10.5, FRAME);
    expect(plan.action).toBe('play');
    expect(plan.schedule.skipping).toBe(false);
  });
});

describe('frames', () => {
  const frame = (bus: number, seq: number, samples: number[]) => {
    const buf = new ArrayBuffer(5 + samples.length * 2);
    const view = new DataView(buf);
    view.setUint8(0, bus);
    view.setUint32(1, seq, true);
    samples.forEach((v, i) => view.setInt16(5 + i * 2, v, true));
    return buf;
  };

  it('parses bus, sequence, rate and samples', () => {
    const parsed = parseFrame(frame(2, 77, [0, 16384, -32768]));
    expect(parsed).toMatchObject({ bus: 2, seq: 77, rate: 32_000 });
    expect(Array.from(parsed?.samples ?? [])).toEqual([0, 0.5, -1]);
    expect(parseFrame(frame(1, 1, [1, 2]))?.rate).toBe(16_000);
  });

  it('rejects unknown buses and short frames', () => {
    expect(parseFrame(frame(9, 1, [1, 2]))).toBeNull();
    expect(parseFrame(new ArrayBuffer(3))).toBeNull();
  });

  it('knows stale sequence numbers, also around the wrap', () => {
    expect(isStale(5, 5)).toBe(true);
    expect(isStale(5, 4)).toBe(true);
    expect(isStale(5, 6)).toBe(false);
    expect(isStale(0xffffffff, 0)).toBe(false);
    expect(isStale(0, 0xffffffff)).toBe(true);
  });
});

import { afterEach, expect, it, vi } from 'vitest';
import { soundFrame } from '../test/fixtures';
import { Listener } from './listener';

/** Stands in for the sound output of the browser and notes when frames start. */
class FakeAudioContext {
  static starts: number[] = [];
  currentTime = 5;
  state = 'running';
  destination = {};
  resume = async () => undefined;
  close = async () => undefined;
  createBuffer = () => ({ copyToChannel: () => undefined });
  createGain = () => ({ gain: { value: 1 }, connect: () => undefined });
  createBufferSource = () => ({
    buffer: null,
    connect: () => undefined,
    start: (at: number) => FakeAudioContext.starts.push(at),
  });
}

afterEach(() => vi.unstubAllGlobals());

it('plays on when the hub has started again and counts from zero', () => {
  vi.stubGlobal('AudioContext', FakeAudioContext);
  const listener = new Listener(() => undefined);
  listener.start();
  FakeAudioContext.starts = [];
  const samples = new Array<number>(640).fill(0);
  listener.push(soundFrame(2, 180_000, samples));
  listener.push(soundFrame(2, 0, samples));
  expect(FakeAudioContext.starts.map((at) => at.toFixed(2))).toEqual(['5.20', '5.22']);
});

import { describe, expect, it, vi } from 'vitest';
import { detectPlatform, readEnv } from './env';
import { groupByChannel, ridersOnline } from './channels';
import { mumbleUrl } from './mumble';
import { Store } from './storage';
import { checkName, isAudioFile, isPin } from './validate';
import { hubState, member } from '../test/fixtures';

describe('mumbleUrl', () => {
  it('builds a plain url', () => {
    expect(mumbleUrl('Mina', '1234', '192.168.8.2', 64738)).toBe('mumble://Mina:1234@192.168.8.2:64738/');
  });

  it('encodes spaces, Korean and reserved characters in every part', () => {
    const url = mumbleUrl('김 민아', 'p@ss:w/rd', '192.168.8.2', 64738);
    expect(url).toBe('mumble://%EA%B9%80%20%EB%AF%BC%EC%95%84:p%40ss%3Aw%2Frd@192.168.8.2:64738/');
    const parsed = new URL(url);
    expect(decodeURIComponent(parsed.username)).toBe('김 민아');
    expect(decodeURIComponent(parsed.password)).toBe('p@ss:w/rd');
  });

  it('encodes characters that encodeURIComponent leaves alone', () => {
    expect(mumbleUrl("a'b", '(x)*!', 'h', 1)).toBe('mumble://a%27b:%28x%29%2A%21@h:1/');
  });

  it('brackets an IPv6 address', () => {
    expect(mumbleUrl('a', 'b', 'fe80::1', 5)).toBe('mumble://a:b@[fe80::1]:5/');
  });
});

describe('validation', () => {
  it('accepts letters (also Korean), digits, space, - and _', () => {
    for (const n of ['Mina', '민아 2', 'a-b_c', '  Jun  ']) expect(checkName(n)).toBe('ok');
  });
  it('rejects empty, long and odd names', () => {
    expect(checkName('   ')).toBe('empty');
    expect(checkName('a'.repeat(21))).toBe('long');
    expect(checkName('a'.repeat(20))).toBe('ok');
    expect(checkName('bad!name')).toBe('chars');
    expect(checkName('<b>')).toBe('chars');
  });
  it('checks PINs and audio file names', () => {
    expect(isPin('0123')).toBe(true);
    expect(isPin('123')).toBe(false);
    expect(isPin('12a4')).toBe(false);
    expect(isAudioFile({ name: 'Song.MP3' })).toBe(true);
    expect(isAudioFile({ name: 'notes.txt' })).toBe(false);
  });
});

describe('platform detection', () => {
  it('detects iPhone, iPad in desktop mode, Android and computers', () => {
    expect(detectPlatform('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X)', 5)).toBe('ios');
    expect(detectPlatform('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)', 5)).toBe('ios');
    expect(detectPlatform('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)', 0)).toBe('desktop');
    expect(detectPlatform('Mozilla/5.0 (Linux; Android 14; SM-S928B)', 5)).toBe('android');
    expect(detectPlatform('Mozilla/5.0 (Windows NT 10.0; Win64; x64)', 0)).toBe('desktop');
  });

  it('reads portal flags and the host token from the url', () => {
    window.history.replaceState(null, '', '/?portal=1&released=1#token=abc');
    const env = readEnv(window);
    expect(env).toMatchObject({ portal: true, released: true, hostToken: 'abc' });
    window.history.replaceState(null, '', '/');
  });
});

describe('storage', () => {
  it('round-trips through localStorage', () => {
    const store = new Store(false);
    store.save({ name: 'Mina', token: 't' });
    expect(new Store(false).load()).toMatchObject({ name: 'Mina', token: 't' });
  });

  it('falls back to memory when localStorage throws', () => {
    const spy = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('denied');
    });
    const get = vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('denied');
    });
    const store = new Store(false);
    expect(() => store.save({ name: 'Mina' })).not.toThrow();
    expect(store.load().name).toBe('Mina');
    spy.mockRestore();
    get.mockRestore();
  });

  it('stays in memory in portal mode and survives broken json', () => {
    const store = new Store(true);
    store.save({ pin: '1234' });
    expect(store.load().pin).toBe('1234');
    expect(window.localStorage.getItem('wifivc.v1')).toBeNull();
    window.localStorage.setItem('wifivc.v1', '{nope');
    expect(new Store(false).load().name).toBe('');
  });
});

describe('groupByChannel', () => {
  it('hides an empty root that has children and keeps empty leaves', () => {
    const state = hubState();
    const groups = groupByChannel(state.channels, state.members);
    expect(groups.map((g) => g.channel?.name)).toEqual(['Slope', 'Lodge']);
    expect(groups[0]?.members).toHaveLength(2);
    expect(groups[1]?.members).toHaveLength(0);
  });

  it('keeps a root with members and puts channel-less web visitors last', () => {
    const state = hubState();
    const members = [member({ id: 'm:3', name: 'A', channelId: 0 }), member({ id: 'w:1', name: 'B', kind: 'web', channelId: null })];
    const groups = groupByChannel(state.channels, members);
    expect(groups.map((g) => g.channel?.name ?? null)).toEqual(['Root', 'Slope', 'Lodge', null]);
    expect(groups[1]?.depth).toBe(1);
  });

  it('counts only voice riders as riders', () => {
    expect(ridersOnline([member({ id: '1', name: 'a' }), member({ id: '2', name: 'b', kind: 'web' }), member({ id: '3', name: 'c', kind: 'dj' })])).toBe(1);
  });
});

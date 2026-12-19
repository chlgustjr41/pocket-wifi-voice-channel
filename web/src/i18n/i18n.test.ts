import { describe, expect, it } from 'vitest';
import { en } from './en';
import { ko } from './ko';
import { plural, resolveLang, translate } from './index';

describe('i18n', () => {
  it('has the same keys in English and Korean', () => {
    expect(Object.keys(ko).sort()).toEqual(Object.keys(en).sort());
  });

  it('uses the same placeholders in both languages', () => {
    const holes = (s: string) => (s.match(/\{\w+\}/g) ?? []).sort().join();
    for (const key of Object.keys(en) as (keyof typeof en)[]) expect(holes(ko[key]), key).toBe(holes(en[key]));
  });

  it('fills in parameters and picks plural forms', () => {
    expect(translate('en', 'listen.on', { ms: 210 })).toBe('Listening. Delay 210 ms.');
    expect(plural('en', 'status.riders', 1)).toBe('1 rider online');
    expect(plural('en', 'status.riders', 3)).toBe('3 riders online');
    expect(plural('ko', 'status.riders', 3)).toBe('3명 접속 중');
  });

  it('detects the language from the browser', () => {
    expect(resolveLang('auto', ['ko-KR', 'en'])).toBe('ko');
    expect(resolveLang('auto', ['fr'])).toBe('en');
    expect(resolveLang('ko', ['en'])).toBe('ko');
  });
});

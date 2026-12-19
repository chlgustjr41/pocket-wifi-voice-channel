import { en } from './en';
import { ko } from './ko';

export type Lang = 'en' | 'ko';
export type Key = keyof typeof en;
export type Params = Record<string, string | number>;
export type PluralBase = Key extends infer K ? (K extends `${infer B}.one` ? B : never) : never;

export const tables: Record<Lang, Record<Key, string>> = { en, ko };

export function resolveLang(pref: 'auto' | Lang, languages: readonly string[]): Lang {
  if (pref !== 'auto') return pref;
  const first = languages[0]?.toLowerCase() ?? 'en';
  return first.startsWith('ko') ? 'ko' : 'en';
}

export function translate(lang: Lang, key: Key, params?: Params): string {
  const text = tables[lang][key];
  if (!params) return text;
  return text.replace(/\{(\w+)\}/g, (whole, name: string) => String(params[name] ?? whole));
}

export function plural(lang: Lang, base: PluralBase, n: number, params?: Params): string {
  const key = `${base}.${n === 1 || lang === 'ko' ? 'one' : 'other'}` as Key;
  return translate(lang, key, { n, ...params });
}

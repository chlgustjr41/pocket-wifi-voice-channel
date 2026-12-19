import { createContext, useContext, useMemo, type ReactNode } from 'react';
import { plural, resolveLang, translate, type Key, type Lang, type Params, type PluralBase } from './index';

interface I18n {
  lang: Lang;
  locale: string;
  t: (key: Key, params?: Params) => string;
  tn: (base: PluralBase, n: number, params?: Params) => string;
}

const Context = createContext<I18n | null>(null);

export function I18nProvider(props: { pref: 'auto' | Lang; languages: readonly string[]; children: ReactNode }) {
  const lang = resolveLang(props.pref, props.languages);
  const value = useMemo<I18n>(
    () => ({
      lang,
      locale: lang === 'ko' ? 'ko-KR' : 'en-US',
      t: (key, params) => translate(lang, key, params),
      tn: (base, n, params) => plural(lang, base, n, params),
    }),
    [lang],
  );
  return <Context.Provider value={value}>{props.children}</Context.Provider>;
}

export function useT(): I18n {
  const v = useContext(Context);
  if (!v) throw new Error('I18nProvider is missing');
  return v;
}

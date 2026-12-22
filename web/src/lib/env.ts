export type Platform = 'ios' | 'android' | 'desktop';

export interface Env {
  platform: Platform;
  hostToken: string | null;
  languages: readonly string[];
}

export function detectPlatform(ua: string, touchPoints: number): Platform {
  if (/iPhone|iPad|iPod/.test(ua)) return 'ios';
  if (/Macintosh/.test(ua) && touchPoints > 1) return 'ios';
  if (/Android/.test(ua)) return 'android';
  return 'desktop';
}

export function readEnv(win: Window): Env {
  const fragment = new URLSearchParams(win.location.hash.replace(/^#/, ''));
  const nav = win.navigator;
  return {
    platform: detectPlatform(nav.userAgent, nav.maxTouchPoints ?? 0),
    hostToken: fragment.get('token') || null,
    languages: nav.languages?.length ? nav.languages : [nav.language ?? 'en'],
  };
}

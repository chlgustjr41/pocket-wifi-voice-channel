import type { OtherApp } from '../api/model';

/** The music apps that we know by name. While one of them plays, the player has its colors. The same as in the app. */
export type MusicLook = 'youtube-music' | 'spotify';

const LOOKS: Record<string, MusicLook> = { 'youtube music': 'youtube-music', spotify: 'spotify' };

export function musicLook(app: OtherApp | null | undefined): MusicLook | undefined {
  return LOOKS[app?.name?.trim().toLowerCase() ?? ''];
}

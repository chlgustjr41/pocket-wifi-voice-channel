const NAME = /^[\p{L}\p{N} _-]+$/u;

export type NameCheck = 'ok' | 'empty' | 'long' | 'chars';

export function checkName(raw: string): NameCheck {
  const name = raw.trim();
  if (name.length === 0) return 'empty';
  if ([...name].length > 20) return 'long';
  return NAME.test(name) ? 'ok' : 'chars';
}

export const isPin = (pin: string): boolean => /^\d{4}$/.test(pin);

export const AUDIO_EXTENSIONS = ['mp3', 'm4a', 'aac', 'flac', 'ogg', 'wav'] as const;

export function isAudioFile(file: { name: string }): boolean {
  const ext = file.name.split('.').pop()?.toLowerCase() ?? '';
  return (AUDIO_EXTENSIONS as readonly string[]).includes(ext);
}

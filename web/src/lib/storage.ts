export interface Saved {
  name: string;
  pin: string;
  token: string;
  lang: 'auto' | 'en' | 'ko';
  theme: 'night' | 'snow';
  hasMumble: boolean;
}

const KEY = 'wifivc.v1';

export const defaults: Saved = {
  name: '',
  pin: '',
  token: '',
  lang: 'auto',
  theme: 'night',
  hasMumble: false,
};

/**
 * Reads and writes one JSON record. Falls back to memory when storage is missing or throws.
 * The sign-in window uses `sessionStorage`: it survives "Continue" and ends with the window.
 */
export class Store {
  private memory: string | null = null;
  private usable: boolean;

  constructor(memoryOnly: boolean, private readonly area: 'localStorage' | 'sessionStorage' = 'localStorage') {
    this.usable = !memoryOnly;
  }

  load(): Saved {
    let raw = this.memory;
    if (this.usable) {
      try {
        raw = window[this.area].getItem(KEY) ?? raw;
      } catch {
        this.usable = false;
      }
    }
    if (!raw) return { ...defaults };
    try {
      const parsed: unknown = JSON.parse(raw);
      return { ...defaults, ...(typeof parsed === 'object' && parsed ? parsed : {}) };
    } catch {
      return { ...defaults };
    }
  }

  save(patch: Partial<Saved>): Saved {
    const next = { ...this.load(), ...patch };
    const raw = JSON.stringify(next);
    this.memory = raw;
    if (this.usable) {
      try {
        window[this.area].setItem(KEY, raw);
      } catch {
        this.usable = false;
      }
    }
    return next;
  }
}

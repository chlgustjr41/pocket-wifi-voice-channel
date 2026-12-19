import { CLOSE_UNAUTHORIZED, type ClientEvent, type ServerEvent } from './model';

export type Link = 'connecting' | 'open' | 'down';

export interface SocketHandlers {
  onEvent(event: ServerEvent): void;
  onAudio(frame: ArrayBuffer): void;
  onLink(link: Link): void;
  onUnauthorized(): void;
}

export const PING_MS = 5000;
export const DEAD_MS = 12_000;
export const BACKOFF_S = [1, 2, 4, 8];

/** One WebSocket with hello, ping, a dead-connection watchdog and backoff reconnects. */
export class HubSocket {
  private ws: WebSocket | null = null;
  private timers: ReturnType<typeof setInterval>[] = [];
  private retry: ReturnType<typeof setTimeout> | null = null;
  private attempt = 0;
  private lastFrame = 0;
  private running = false;

  constructor(
    private readonly token: string,
    private readonly handlers: SocketHandlers,
  ) {}

  start(): void {
    this.running = true;
    document.addEventListener('visibilitychange', this.wake);
    window.addEventListener('online', this.wake);
    this.open();
  }

  stop(): void {
    this.running = false;
    document.removeEventListener('visibilitychange', this.wake);
    window.removeEventListener('online', this.wake);
    this.clear();
    this.detach();
  }

  send(event: ClientEvent): void {
    if (this.ws?.readyState === WebSocket.OPEN) this.ws.send(JSON.stringify(event));
  }

  get isOpen(): boolean {
    return this.ws?.readyState === WebSocket.OPEN;
  }

  private readonly wake = (): void => {
    if (!this.running || (document.visibilityState === 'hidden')) return;
    if (this.ws?.readyState === WebSocket.OPEN && Date.now() - this.lastFrame < DEAD_MS) return;
    this.attempt = 0;
    this.open();
  };

  private open(): void {
    this.clear();
    this.detach();
    this.handlers.onLink('connecting');
    const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws';
    const ws = new WebSocket(`${scheme}://${window.location.host}/ws`);
    ws.binaryType = 'arraybuffer';
    this.ws = ws;
    this.lastFrame = Date.now();
    ws.onopen = () => {
      this.lastFrame = Date.now();
      this.send({ type: 'hello', token: this.token });
      this.timers.push(setInterval(() => this.send({ type: 'ping' }), PING_MS));
      this.timers.push(
        setInterval(() => {
          if (Date.now() - this.lastFrame > DEAD_MS) this.lose();
        }, 1000),
      );
    };
    ws.onmessage = (e: MessageEvent) => {
      this.lastFrame = Date.now();
      if (typeof e.data === 'string') {
        let event: ServerEvent;
        try {
          event = JSON.parse(e.data) as ServerEvent;
        } catch {
          return;
        }
        if (event.type === 'state') {
          this.attempt = 0;
          this.handlers.onLink('open');
        }
        this.handlers.onEvent(event);
      } else {
        this.handlers.onAudio(e.data as ArrayBuffer);
      }
    };
    ws.onclose = (e: CloseEvent) => {
      if (this.ws !== ws) return;
      this.clear();
      if (e.code === CLOSE_UNAUTHORIZED) {
        this.running = false;
        this.handlers.onUnauthorized();
        return;
      }
      this.schedule();
    };
  }

  private lose(): void {
    this.clear();
    this.detach();
    this.schedule();
  }

  private schedule(): void {
    if (!this.running) return;
    this.handlers.onLink('down');
    const delay = BACKOFF_S[Math.min(this.attempt, BACKOFF_S.length - 1)] ?? 8;
    this.attempt += 1;
    this.retry = setTimeout(() => this.open(), delay * 1000);
  }

  private clear(): void {
    this.timers.forEach(clearInterval);
    this.timers = [];
    if (this.retry) clearTimeout(this.retry);
    this.retry = null;
  }

  private detach(): void {
    const ws = this.ws;
    this.ws = null;
    if (!ws) return;
    ws.onopen = ws.onmessage = ws.onclose = null;
    try {
      ws.close();
    } catch {
      // Already closed.
    }
  }
}

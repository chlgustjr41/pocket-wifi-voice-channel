import type {
  ChatPage,
  ClientKind,
  ErrorCode,
  HubState,
  LibraryPage,
  PlayerCommand,
  QueueItem,
  SessionResponse,
  Track,
  VoiceServer,
} from './model';

export type FailureCode = ErrorCode | 'network';

export class ApiFailure extends Error {
  readonly code: FailureCode;
  readonly status: number;

  constructor(code: FailureCode, status: number) {
    super(code);
    this.code = code;
    this.status = status;
  }
}

const byStatus: Record<number, ErrorCode> = {
  400: 'badRequest',
  401: 'unauthorized',
  403: 'forbidden',
  404: 'notFound',
  409: 'nameTaken',
  413: 'tooLarge',
  429: 'rateLimited',
  503: 'offline',
};

const KNOWN: readonly string[] = [
  'badRequest', 'unauthorized', 'forbidden', 'notFound', 'wrongPin', 'nameTaken', 'removed', 'blocked', 'rateLimited',
  'tooLarge', 'notAudio', 'storageFull', 'queueFull', 'offline', 'internal',
];

async function failureFrom(res: Response): Promise<ApiFailure> {
  try {
    const body: unknown = await res.json();
    const code = (body as { code?: unknown } | null)?.code;
    if (typeof code === 'string' && KNOWN.includes(code)) return new ApiFailure(code as ErrorCode, res.status);
  } catch {
    // The body was not an ApiError. Use the status.
  }
  return new ApiFailure(byStatus[res.status] ?? 'internal', res.status);
}

export class Api {
  token: string | null = null;

  private headers(json: boolean): Record<string, string> {
    const h: Record<string, string> = {};
    if (this.token) h.Authorization = `Bearer ${this.token}`;
    if (json) h['Content-Type'] = 'application/json';
    return h;
  }

  private async send(method: string, path: string, body?: unknown): Promise<Response> {
    let res: Response;
    try {
      res = await fetch(path, {
        method,
        headers: this.headers(body !== undefined),
        body: body === undefined ? undefined : JSON.stringify(body),
        cache: 'no-store',
      });
    } catch {
      throw new ApiFailure('network', 0);
    }
    if (!res.ok) throw await failureFrom(res);
    return res;
  }

  private async json<T>(method: string, path: string, body?: unknown): Promise<T> {
    const res = await this.send(method, path, body);
    return (await res.json()) as T;
  }

  private async none(method: string, path: string, body?: unknown): Promise<void> {
    await this.send(method, path, body);
  }

  createSession(name: string, pin: string | null, client: ClientKind = 'web'): Promise<SessionResponse> {
    return this.json('POST', '/api/session', { name, pin, client });
  }

  state(): Promise<HubState> {
    return this.json('GET', '/api/state');
  }

  voiceServer(): Promise<VoiceServer> {
    return this.json('GET', '/api/voice-server');
  }

  chat(before?: number): Promise<ChatPage> {
    const q = before === undefined ? 'limit=50' : `before=${before}&limit=50`;
    return this.json('GET', `/api/chat?${q}`);
  }

  sendChat(text: string): Promise<void> {
    return this.none('POST', '/api/chat', { text });
  }

  library(query: string, page: number): Promise<LibraryPage> {
    return this.json('GET', `/api/library?query=${encodeURIComponent(query)}&page=${page}`);
  }

  addToQueue(trackId: string): Promise<QueueItem> {
    return this.json('POST', '/api/queue', { trackId });
  }

  removeFromQueue(id: number): Promise<void> {
    return this.none('DELETE', `/api/queue/${id}`);
  }

  moveInQueue(id: number, to: number): Promise<void> {
    return this.none('POST', '/api/queue/move', { id, to });
  }

  player(action: 'play' | 'pause' | 'next' | 'prev' | 'seek' | 'volume' | 'mode', cmd: PlayerCommand = {}): Promise<void> {
    return this.none('POST', `/api/player/${action}`, cmd);
  }

  voteSkip(): Promise<void> {
    return this.none('POST', '/api/player/vote-skip');
  }

  kick(memberId: string): Promise<void> {
    return this.none('POST', '/api/admin/kick', { memberId });
  }

  /** XMLHttpRequest, because `fetch` cannot report upload progress. */
  upload(file: File, onProgress: (fraction: number) => void): Promise<Track> {
    return new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      xhr.open('POST', '/api/upload');
      if (this.token) xhr.setRequestHeader('Authorization', `Bearer ${this.token}`);
      xhr.upload.onprogress = (e) => {
        if (e.lengthComputable) onProgress(e.loaded / e.total);
      };
      xhr.onerror = () => reject(new ApiFailure('network', 0));
      xhr.onload = () => {
        if (xhr.status >= 200 && xhr.status < 300) {
          try {
            resolve(JSON.parse(xhr.responseText) as Track);
          } catch {
            reject(new ApiFailure('internal', xhr.status));
          }
          return;
        }
        let code: ErrorCode = byStatus[xhr.status] ?? 'internal';
        try {
          const body = JSON.parse(xhr.responseText) as { code?: string };
          if (body.code && KNOWN.includes(body.code)) code = body.code as ErrorCode;
        } catch {
          // Keep the status based code.
        }
        reject(new ApiFailure(code, xhr.status));
      };
      const form = new FormData();
      form.append('file', file);
      xhr.send(form);
    });
  }

  /** The APK needs the Authorization header, so it is fetched as a blob and saved from memory. */
  async downloadApk(onProgress: (fraction: number | null) => void): Promise<void> {
    const res = await this.send('GET', '/api/app.apk');
    const total = Number(res.headers.get('Content-Length')) || 0;
    const chunks: Uint8Array[] = [];
    let received = 0;
    if (res.body) {
      const reader = res.body.getReader();
      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        chunks.push(value);
        received += value.length;
        onProgress(total ? received / total : null);
      }
    } else {
      chunks.push(new Uint8Array(await res.arrayBuffer()));
    }
    const blob = new Blob(chunks as BlobPart[], { type: 'application/vnd.android.package-archive' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'wifivc.apk';
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 60_000);
  }
}

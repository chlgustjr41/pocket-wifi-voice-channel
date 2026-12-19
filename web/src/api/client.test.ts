import { afterEach, describe, expect, it, vi } from 'vitest';
import { Api, ApiFailure } from './client';

const respond = (status: number, body?: unknown) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status });

afterEach(() => vi.restoreAllMocks());

describe('Api', () => {
  it('sends the token in the Authorization header and never in the url', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockResolvedValue(respond(200, { messages: [], hasMore: false }));
    const api = new Api();
    api.token = 'secret';
    await api.chat(12);
    const [url, init] = spy.mock.calls[0] ?? [];
    expect(url).toBe('/api/chat?before=12&limit=50');
    expect(String(url)).not.toContain('secret');
    expect(new Headers(init?.headers).get('Authorization')).toBe('Bearer secret');
  });

  it('sends no header without a token and posts json', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockResolvedValue(respond(200, { token: 't', you: {} }));
    await new Api().createSession('Mina', null);
    const init = spy.mock.calls[0]?.[1];
    expect(new Headers(init?.headers).has('Authorization')).toBe(false);
    expect(init?.body).toBe('{"name":"Mina","pin":null,"client":"web"}');
  });

  it('maps ApiError codes, not messages', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(respond(403, { code: 'wrongPin', message: 'Nope, wrong' }));
    await expect(new Api().createSession('a', '0000')).rejects.toMatchObject({ code: 'wrongPin', status: 403 });
  });

  it('falls back to the status when the body is not an ApiError', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(respond(401));
    await expect(new Api().state()).rejects.toMatchObject({ code: 'unauthorized' });
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(respond(500, { oops: true }));
    await expect(new Api().state()).rejects.toMatchObject({ code: 'internal' });
  });

  it('reports a network failure and handles 204', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new TypeError('offline'));
    const err = await new Api().voteSkip().catch((e: unknown) => e);
    expect(err).toBeInstanceOf(ApiFailure);
    expect(err).toMatchObject({ code: 'network' });
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(respond(204));
    await expect(new Api().voteSkip()).resolves.toBeUndefined();
  });

  it('encodes the library query', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockResolvedValue(respond(200, { tracks: [], total: 0, page: 2, pageSize: 30 }));
    await new Api().library('a b&c', 2);
    expect(spy.mock.calls[0]?.[0]).toBe('/api/library?query=a%20b%26c&page=2');
  });
});

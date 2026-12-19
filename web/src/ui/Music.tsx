import { useEffect, useRef, useState } from 'react';
import type { LibraryPage, Track } from '../api/model';
import { ApiFailure } from '../api/client';
import { errorKey } from '../app/controller';
import type { Key } from '../i18n';
import { useT } from '../i18n/react';
import { formatBytes, formatDuration } from '../lib/format';
import { AUDIO_EXTENSIONS, isAudioFile } from '../lib/validate';
import { useAppState, useController, useDebounced } from './hooks';
import { IconDown, IconPlus, IconSearch, IconTrash, IconUp, IconUpload } from './Icons';
import { HostControls, NowPlaying, SkipVote } from './Player';
import { PinPrompt } from './PinPrompt';

function Queue() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const queue = s.hub?.queue ?? [];
  const role = s.session?.role ?? 'guest';
  return (
    <section className="card stack" aria-label={t('queue.title')}>
      <h3>{t('queue.title')}</h3>
      {queue.length === 0 ? (
        <p className="muted">{t('queue.empty')}</p>
      ) : (
        <ol className="tracks">
          {queue.map((q, i) => {
            const mine = q.addedById === s.session?.id;
            return (
              <li key={q.id} className="track">
                <div className="track-main">
                  <strong>{q.track.title}</strong>
                  <span className="muted">{q.track.artist ?? t('player.unknownArtist')} · {t('queue.addedBy', { name: q.addedBy })}</span>
                </div>
                <span className="time">{formatDuration(q.track.durationMs)}</span>
                {role === 'host' && (
                  <>
                    <button type="button" className="btn icon" disabled={i === 0} onClick={() => void c.moveInQueue(q.id, i - 1)} aria-label={t('queue.up', { title: q.track.title })}><IconUp /></button>
                    <button type="button" className="btn icon" disabled={i === queue.length - 1} onClick={() => void c.moveInQueue(q.id, i + 1)} aria-label={t('queue.down', { title: q.track.title })}><IconDown /></button>
                  </>
                )}
                {(mine || role === 'host') && role !== 'guest' && (
                  <button type="button" className="btn icon" onClick={() => void c.removeFromQueue(q.id)} aria-label={t('queue.remove', { title: q.track.title })}><IconTrash /></button>
                )}
              </li>
            );
          })}
        </ol>
      )}
    </section>
  );
}

function Library() {
  const c = useController();
  const { t } = useT();
  const [query, setQuery] = useState('');
  const debounced = useDebounced(query.trim(), 300);
  const [tracks, setTracks] = useState<Track[]>([]);
  const [info, setInfo] = useState<Pick<LibraryPage, 'total' | 'page'> | null>(null);
  const [loading, setLoading] = useState(false);
  const [added, setAdded] = useState<Set<string>>(new Set());
  const request = useRef(0);

  const load = async (page: number) => {
    const id = ++request.current;
    setLoading(true);
    try {
      const res = await c.api.library(debounced, page);
      if (id !== request.current) return;
      setTracks((old) => (page === 0 ? res.tracks : [...old, ...res.tracks]));
      setInfo({ total: res.total, page: res.page });
    } catch (e) {
      if (id === request.current) c.reportError(e);
    } finally {
      if (id === request.current) setLoading(false);
    }
  };

  useEffect(() => {
    void load(0);
    // `load` only reads `debounced`, which is the dependency.
  }, [debounced]);

  const add = async (track: Track) => {
    if (await c.addToQueue(track.id)) setAdded((a) => new Set(a).add(track.id));
  };

  return (
    <section className="card stack" aria-label={t('library.title')}>
      <h3>{t('library.title')}</h3>
      <div className="search">
        <IconSearch size={20} />
        <label className="sr-only" htmlFor="library-search">{t('library.search')}</label>
        <input id="library-search" type="search" value={query} onChange={(e) => setQuery(e.target.value)} placeholder={t('library.search')} autoComplete="off" />
      </div>
      {tracks.length === 0 && !loading && <p className="muted">{t('library.empty')}</p>}
      <ul className="tracks">
        {tracks.map((tr) => (
          <li key={tr.id} className="track">
            <div className="track-main">
              <strong>{tr.title}</strong>
              <span className="muted">{tr.artist ?? t('player.unknownArtist')}</span>
            </div>
            <span className="time">{formatDuration(tr.durationMs)}</span>
            <button type="button" className="btn" onClick={() => void add(tr)} aria-label={t('library.addTitle', { title: tr.title })}>
              <IconPlus /> {added.has(tr.id) ? t('library.added') : t('library.add')}
            </button>
          </li>
        ))}
      </ul>
      {loading && <p className="muted" role="status">{t('library.loading')}</p>}
      {info && tracks.length < info.total && !loading && (
        <button type="button" className="btn" onClick={() => void load(info.page + 1)}>{t('library.more')}</button>
      )}
    </section>
  );
}

type UploadState = { kind: 'idle' } | { kind: 'busy'; fraction: number } | { kind: 'done' } | { kind: 'error'; key: Key };

function Upload() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const [state, setState] = useState<UploadState>({ kind: 'idle' });
  const maxMb = s.hub?.hub.maxUploadMb ?? 0;

  const pick = async (file: File | undefined) => {
    if (!file) return;
    if (!isAudioFile(file)) return setState({ kind: 'error', key: 'upload.badType' });
    if (maxMb > 0 && file.size > maxMb * 1_048_576) return setState({ kind: 'error', key: 'err.tooLarge' });
    setState({ kind: 'busy', fraction: 0 });
    try {
      const track = await c.api.upload(file, (fraction) => setState({ kind: 'busy', fraction }));
      await c.addToQueue(track.id);
      setState({ kind: 'done' });
    } catch (e) {
      if (e instanceof ApiFailure && e.code === 'unauthorized') c.reportError(e);
      setState({ kind: 'error', key: errorKey(e) });
    }
  };

  const busy = state.kind === 'busy';
  return (
    <section className="card stack" aria-label={t('upload.title')}>
      <h3>{t('upload.title')}</h3>
      <p className="muted">{t('upload.hint', { types: AUDIO_EXTENSIONS.join(', '), mb: maxMb })}</p>
      <label className={busy ? 'btn big disabled' : 'btn big'}>
        <IconUpload /> {t('upload.choose')}
        <input
          type="file"
          className="sr-only"
          accept="audio/*,.mp3,.m4a,.aac,.flac,.ogg,.wav"
          disabled={busy}
          onChange={(e) => {
            void pick(e.target.files?.[0]);
            e.target.value = '';
          }}
        />
      </label>
      {state.kind === 'busy' && (
        <div role="status">
          <progress className="bar" value={state.fraction} max={1} aria-label={t('upload.sending')} />
          <span className="muted">{t('upload.sending')} {Math.round(state.fraction * 100)}%</span>
        </div>
      )}
      {state.kind === 'done' && <p role="status" className="ok-text">{t('upload.done')}</p>}
      {state.kind === 'error' && <p role="alert" className="error">{t(state.key)}</p>}
      <p className="muted">{t('upload.size', { size: formatBytes(maxMb * 1_048_576) })}</p>
    </section>
  );
}

export function Music() {
  const s = useAppState();
  const c = useController();
  const member = s.session !== null && s.session.role !== 'guest';
  return (
    <div className="panel stack">
      <section className="card stack">
        <NowPlaying />
        <SkipVote />
        <HostControls />
      </section>
      <Queue />
      {member ? (
        <>
          <Library />
          {!c.env.portal && <Upload />}
        </>
      ) : (
        <PinPrompt reason="music" />
      )}
    </div>
  );
}

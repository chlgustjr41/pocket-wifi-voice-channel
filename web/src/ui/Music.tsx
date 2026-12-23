import { useEffect, useRef, useState } from 'react';
import type { LibraryPage, OtherApp, Track } from '../api/model';
import { ApiFailure } from '../api/client';
import { errorKey } from '../app/controller';
import { mayControl } from '../app/state';
import type { Key } from '../i18n';
import { useT } from '../i18n/react';
import { formatDuration } from '../lib/format';
import { musicLook } from '../lib/look';
import { AUDIO_EXTENSIONS, isAudioFile } from '../lib/validate';
import { useAppState, useController, useDebounced } from './hooks';
import { IconCheck, IconClose, IconDown, IconPlay, IconPlug, IconPlus, IconSearch, IconTrash, IconUp, IconUpload } from './Icons';
import { Controls, NowPlaying, SkipVote } from './Player';
import { PinPrompt } from './PinPrompt';
import { useInVoice } from './Steps';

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

/** The playlist of the music app on the host phone. */
function Playlist(props: { app: OtherApp }) {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const { name, playlist, current } = props.app;
  if (!name) return null;
  return (
    <section className="card stack" data-look={musicLook(props.app)} aria-label={t('app.playlist')}>
      <h3>{t('app.playlist')}</h3>
      {playlist.length === 0 ? (
        <p className="muted">{t('app.noPlaylist', { name })}</p>
      ) : (
        <ol className="tracks">
          {playlist.map((song) => {
            const now = song.id === current;
            return (
              <li key={song.id} className={now ? 'track current' : 'track'} aria-current={now}>
                <div className="track-main">
                  <strong>{song.title}</strong>
                  {song.artist && <span className="muted">{song.artist}</span>}
                </div>
                {mayControl(s) && !now && (
                  <button type="button" className="btn icon" onClick={() => void c.command('jump', { song: song.id })} aria-label={t('app.play', { title: song.title })}><IconPlay /></button>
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
              {added.has(tr.id) ? <><IconCheck /> {t('library.added')}</> : <><IconPlus /> {t('library.add')}</>}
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
      <p className="muted">{t('upload.hint', { types: AUDIO_EXTENSIONS.join(', ') })}</p>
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
      <p className="muted">{t('upload.size', { mb: maxMb })}</p>
    </section>
  );
}

/** Most riders talk in Mumble next to this page. The ones who do not yet find the way here. */
function VoiceHint(props: { onVoice: () => void }) {
  const { t } = useT();
  const [closed, setClosed] = useState(false);
  if (closed) return null;
  return (
    <section className="note" aria-label={t('voice.missing')}>
      <IconPlug size={20} />
      <span className="grow">{t('voice.missing')}</span>
      <button type="button" className="btn" onClick={props.onVoice}>{t('voice.open')}</button>
      <button type="button" className="icon-btn" onClick={() => setClosed(true)} aria-label={t('close')}><IconClose size={20} /></button>
    </section>
  );
}

export function Music(props: { onVoice: () => void }) {
  const s = useAppState();
  const inVoice = useInVoice();
  const member = s.session !== null && s.session.role !== 'guest';
  const app = s.hub?.app;
  return (
    <div className="panel stack">
      <section className="card stack" data-look={musicLook(app)}>
        <NowPlaying />
        <SkipVote />
        <Controls />
      </section>
      {member && !inVoice && <VoiceHint onVoice={props.onVoice} />}
      {!app && <Queue />}
      {app && member && <Playlist app={app} />}
      {!member && <PinPrompt reason="music" />}
      {member && !app && (
        <>
          <Library />
          <Upload />
        </>
      )}
    </div>
  );
}

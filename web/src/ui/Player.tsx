import { useEffect, useState, type ReactNode } from 'react';
import type { Player } from '../api/model';
import { formatDuration } from '../lib/format';
import { musicLook } from '../lib/look';
import { useT } from '../i18n/react';
import { mayControl } from '../app/state';
import { useAppState, useController, useNow } from './hooks';
import { IconNext, IconPause, IconPlay, IconPrev, IconRepeat, IconShuffle, IconWave } from './Icons';

/** Position now, counted on from the snapshot while playing. */
export function usePosition(player: Player, playerAt: number): number {
  const playing = player.status === 'playing';
  const now = useNow(playing);
  const duration = player.item?.track.durationMs ?? 0;
  const pos = player.positionMs + (playing ? Math.max(0, now - playerAt) : 0);
  return duration > 0 ? Math.min(pos, duration) : pos;
}

export function RangeControl(props: {
  label: string;
  value: number;
  max: number;
  display: string;
  onCommit: (value: number) => void;
}) {
  const [draft, setDraft] = useState<number | null>(null);
  const { value, onCommit } = props;
  // The value moves on while a song plays. A move stays until it is sent.
  useEffect(() => {
    if (draft === null) return;
    const id = setTimeout(() => {
      onCommit(draft);
      setDraft(null);
    }, 250);
    return () => clearTimeout(id);
  }, [draft, onCommit]);
  return (
    <label className="range">
      <span>{props.label}</span>
      <input type="range" min={0} max={props.max} value={draft ?? value} onChange={(e) => setDraft(Number(e.target.value))} />
      <span className="range-value">{props.display}</span>
    </label>
  );
}

export function NowPlaying(props: { compact?: boolean }) {
  const s = useAppState();
  const { t } = useT();
  const player = s.hub?.player;
  const position = usePosition(player ?? EMPTY, s.playerAt);
  if (!player) return null;
  const item = player.item;
  const app = s.hub?.app;
  const duration = item?.track.durationMs ?? 0;
  const ready = mayControl(s) ? 'player.pressPlay' : 'player.readyHint';
  const title = item ? item.track.title : t(app ? 'app.sound' : 'player.idle');
  const sub = item ? (item.track.artist ?? t('player.unknownArtist')) : t(app ? 'app.soundHint' : s.hub?.queue.length ? ready : 'player.idleHint');
  if (props.compact) {
    return (
      <div className="now compact">
        <div className="now-line">
          {player.status === 'playing' ? <IconPlay size={16} /> : <IconPause size={16} />}
          <span className="sr-only">{t(`player.status.${player.status}`)}{app?.name && ` · ${app.name}`}</span>
          <span className="now-title"><strong>{title}</strong>{item?.track.artist && ` · ${item.track.artist}`}</span>
          {item && duration > 0 && <span className="time">{formatDuration(position)} / {formatDuration(duration)}</span>}
        </div>
        {item && duration > 0 && <progress value={position} max={duration} aria-label={t('player.progress')} />}
      </div>
    );
  }
  return (
    <div className="now">
      <div className="now-text">
        <span className="now-state">
          {app && !app.name ? <IconWave size={16} /> : player.status === 'playing' ? <IconPlay size={16} /> : <IconPause size={16} />}
          {t(`player.status.${player.status}`)}
          {app?.name && (musicLook(app) ? <span className="app-badge">{app.name}</span> : ` · ${app.name}`)}
        </span>
        <strong className="now-title">{title}</strong>
        <span className="muted now-sub">{sub}</span>
      </div>
      {item && duration > 0 && (
        <div className="progress">
          <span className="time">{formatDuration(position)}</span>
          <progress value={position} max={duration} aria-label={t('player.progress')} />
          <span className="time">{formatDuration(duration)}</span>
        </div>
      )}
    </div>
  );
}

const EMPTY: Player = {
  status: 'idle', item: null, positionMs: 0, volume: 0, shuffle: false, repeat: 'off', skipVotes: 0, skipVotesNeeded: 0,
};

export function SkipVote() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const [voted, setVoted] = useState(false);
  const player = s.hub?.player;
  const itemId = player?.item?.id;
  useEffect(() => setVoted(false), [itemId]);
  // Who may press "next" does not need to ask the others.
  if (!player?.item || !s.session || s.session.role === 'guest' || mayControl(s)) return null;
  return (
    <button
      type="button"
      className="btn"
      aria-pressed={voted}
      onClick={async () => {
        if (await c.voteSkip()) setVoted((v) => !v);
      }}
    >
      <IconNext /> {voted ? t('skip.voted') : t('skip.vote')}
      <span className="muted"> {t('skip.count', { n: player.skipVotes, total: player.skipVotesNeeded })}</span>
    </button>
  );
}

/** Previous, play or pause, next. Nothing for people who may not use them. */
function Transport(props: { children?: ReactNode }) {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  if (!s.hub || !mayControl(s) || (s.hub.app && !s.hub.app.name)) return null;
  const playing = s.hub.player.status === 'playing';
  return (
    <div className="transport">
      <button type="button" className="btn icon" onClick={() => void c.command('prev')} aria-label={t('control.prev')}><IconPrev /></button>
      <button type="button" className="btn primary icon big" onClick={() => void c.command(playing ? 'pause' : 'play')} aria-label={playing ? t('control.pause') : t('control.play')}>
        {playing ? <IconPause /> : <IconPlay />}
      </button>
      <button type="button" className="btn icon" onClick={() => void c.command('next')} aria-label={t('control.next')}><IconNext /></button>
      {props.children}
    </div>
  );
}

export function Controls() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const player = s.hub?.player;
  const position = usePosition(player ?? EMPTY, s.playerAt);
  if (!s.hub || !player || !mayControl(s)) return null;
  const app = s.hub.app;
  const nextRepeat = player.repeat === 'off' ? 'all' : player.repeat === 'all' ? 'one' : 'off';
  const duration = player.item?.track.durationMs ?? 0;
  return (
    <div className="stack controls">
      <Transport>
        {!app && (
          <>
            <button type="button" className="btn icon" aria-pressed={player.shuffle} onClick={() => void c.command('shuffle', { shuffle: !player.shuffle })} aria-label={t('control.shuffle')}>
              <IconShuffle />
            </button>
            <button type="button" className="btn icon" aria-pressed={player.repeat !== 'off'} onClick={() => void c.command('repeat', { repeat: nextRepeat })} aria-label={t(`control.repeat.${player.repeat}`)}>
              <IconRepeat /><span className="repeat-tag">{t(`control.repeatShort.${player.repeat}`)}</span>
            </button>
          </>
        )}
      </Transport>
      {duration > 0 && (!app || app.canSeek) && (
        <RangeControl
          label={t('control.seek')}
          value={Math.round(position)}
          max={duration}
          display={formatDuration(position)}
          onCommit={(v) => void c.command('seek', { positionMs: v })}
        />
      )}
      {s.session?.role === 'host' && (
        <RangeControl
          label={t('control.volume')}
          value={player.volume}
          max={100}
          display={`${player.volume}%`}
          onCommit={(v) => void c.command('volume', { volume: v })}
        />
      )}
    </div>
  );
}

/** The bar under the channel on desktop, and the mini player above the tabs on a phone. */
export function PlayerBar(props: { compact?: boolean; onOpen?: () => void }) {
  const s = useAppState();
  const { t } = useT();
  if (!s.hub) return null;
  const body = <NowPlaying compact />;
  return (
    <div className={props.compact ? 'player-bar mini' : 'player-bar'} data-look={musicLook(s.hub.app)}>
      {props.onOpen ? (
        <button type="button" className="mini-open" onClick={props.onOpen} aria-label={t('player.open')}>{body}</button>
      ) : (
        body
      )}
      {!props.compact && <><Transport /><SkipVote /></>}
    </div>
  );
}

import { useEffect, useState } from 'react';
import type { Player } from '../api/model';
import { formatDuration } from '../lib/format';
import { useT } from '../i18n/react';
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
  useEffect(() => setDraft(null), [value]);
  useEffect(() => {
    if (draft === null) return;
    const id = setTimeout(() => onCommit(draft), 250);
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
  const duration = item?.track.durationMs ?? 0;
  const capturing = player.status === 'capturing';
  const ready = s.session?.role === 'host' ? 'player.pressPlay' : 'player.readyHint';
  const title = capturing ? t('player.capturing') : item ? item.track.title : t('player.idle');
  const sub = capturing ? t('player.capturingHint') : item ? (item.track.artist ?? t('player.unknownArtist')) : t(s.hub?.queue.length ? ready : 'player.idleHint');
  return (
    <div className={props.compact ? 'now compact' : 'now'}>
      <div className="now-text">
        <span className="now-state">
          {capturing ? <IconWave size={16} /> : player.status === 'playing' ? <IconPlay size={16} /> : <IconPause size={16} />}
          {t(`player.status.${player.status}`)}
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
  if (!player?.item || !s.session || s.session.role === 'guest') return null;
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

export function HostControls() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const player = s.hub?.player;
  const position = usePosition(player ?? EMPTY, s.playerAt);
  if (!player || s.session?.role !== 'host') return null;
  const playing = player.status === 'playing';
  const nextRepeat = player.repeat === 'off' ? 'all' : player.repeat === 'all' ? 'one' : 'off';
  const duration = player.item?.track.durationMs ?? 0;
  return (
    <div className="stack controls">
      <div className="transport">
        <button type="button" className="btn icon" onClick={() => void c.command('prev')} aria-label={t('host.prev')}><IconPrev /></button>
        <button type="button" className="btn primary icon big" onClick={() => void c.command(playing ? 'pause' : 'play')} aria-label={playing ? t('host.pause') : t('host.play')}>
          {playing ? <IconPause /> : <IconPlay />}
        </button>
        <button type="button" className="btn icon" onClick={() => void c.command('next')} aria-label={t('host.next')}><IconNext /></button>
        <button type="button" className="btn icon" aria-pressed={player.shuffle} onClick={() => void c.command('mode', { shuffle: !player.shuffle, repeat: player.repeat })} aria-label={t('host.shuffle')}>
          <IconShuffle />
        </button>
        <button type="button" className="btn icon" aria-pressed={player.repeat !== 'off'} onClick={() => void c.command('mode', { shuffle: player.shuffle, repeat: nextRepeat })} aria-label={t(`host.repeat.${player.repeat}`)}>
          <IconRepeat /><span className="repeat-tag">{t(`host.repeatShort.${player.repeat}`)}</span>
        </button>
      </div>
      {duration > 0 && (
        <RangeControl
          label={t('host.seek')}
          value={Math.round(position)}
          max={duration}
          display={formatDuration(position)}
          onCommit={(v) => void c.command('seek', { positionMs: v })}
        />
      )}
      <RangeControl
        label={t('host.volume')}
        value={player.volume}
        max={100}
        display={`${player.volume}%`}
        onCommit={(v) => void c.command('volume', { volume: v })}
      />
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
    <div className={props.compact ? 'player-bar mini' : 'player-bar'}>
      {props.onOpen ? (
        <button type="button" className="mini-open" onClick={props.onOpen} aria-label={t('player.open')}>{body}</button>
      ) : (
        body
      )}
      {!props.compact && <SkipVote />}
    </div>
  );
}

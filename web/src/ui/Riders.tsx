import type { ReactNode } from 'react';
import type { Channel, Member } from '../api/model';
import { groupByChannel, ridersOnline } from '../lib/channels';
import { useT } from '../i18n/react';
import type { Session } from '../app/state';
import { useAppState } from './hooks';
import {
  IconAlert, IconBattery, IconDeafened, IconDisc, IconFlag, IconGlobe, IconHash, IconHeadphones, IconHost, IconMicOff, IconSignal, IconWave,
} from './Icons';

function Badge(props: { icon: ReactNode; label: string }) {
  return <span className="badge">{props.icon}{props.label}</span>;
}

/** People who are also in the voice app have a voice id, so their name decides. */
export const isYou = (m: Member, session: Session | null): boolean =>
  session !== null && session.role !== 'guest' && (m.id === session.id || m.name === session.name);

function Rider({ m, you }: { m: Member; you: boolean }) {
  const { t } = useT();
  const initial = [...m.name][0]?.toUpperCase() ?? '?';
  return (
    <li className={m.talking ? 'rider talking' : 'rider'}>
      <span className="avatar" aria-hidden="true">{initial}</span>
      <div className="rider-main">
        <span className="rider-name">
          {m.name}
          {you && <span className="you"> {t('rider.you')}</span>}
        </span>
        <span className="rider-meta">
          {m.talking && <span className="tag talk"><IconWave size={16} />{t('rider.talking')}</span>}
          {m.run === 'running' && <span className="tag"><IconFlag size={16} />{t('rider.running')}</span>}
          {m.run === 'down' && <span className="tag talk"><IconFlag size={16} />{t('rider.down')}</span>}
          {m.muted && <span className="tag"><IconMicOff size={16} />{t('rider.muted')}</span>}
          {m.deafened && <span className="tag"><IconDeafened size={16} />{t('rider.deafened')}</span>}
          {m.battery !== null && <span className="tag"><IconBattery size={16} />{m.battery}%</span>}
          {m.signalDbm !== null && <span className="tag"><IconSignal size={16} />{m.signalDbm} dBm</span>}
          {m.atRisk && <span className="tag warn"><IconAlert size={16} />{t('rider.atRisk')}</span>}
        </span>
        <span className="rider-meta">
          {m.isHost && <Badge icon={<IconHost size={16} />} label={t('badge.host')} />}
          {m.kind === 'dj' && <Badge icon={<IconDisc size={16} />} label={t('badge.dj')} />}
          {m.kind === 'web' && <Badge icon={<IconGlobe size={16} />} label={t('badge.web')} />}
          {m.listening && <Badge icon={<IconHeadphones size={16} />} label={t('badge.listening')} />}
        </span>
      </div>
    </li>
  );
}

export function RiderGroups() {
  const s = useAppState();
  const { t } = useT();
  const hub = s.hub;
  if (!hub) return null;
  const groups = groupByChannel(hub.channels, hub.members);
  return (
    <div className="groups">
      {groups.map((g) => (
        <section key={g.channel?.id ?? 'loose'} className="group" style={{ marginInlineStart: g.depth * 16 }} aria-label={g.channel?.name ?? t('channel.none')}>
          <h3><IconHash size={18} /> {g.channel?.name ?? t('channel.none')} <span className="count">{g.members.length}</span></h3>
          {g.members.length === 0 ? (
            <p className="muted empty">{t('channel.empty')}</p>
          ) : (
            <ul className="riders">{g.members.map((m) => <Rider key={m.id} m={m} you={isYou(m, s.session)} />)}</ul>
          )}
        </section>
      ))}
      <p className="muted">{t('channel.switchHint')}</p>
    </div>
  );
}

export function ChannelList() {
  const s = useAppState();
  const { t, tn } = useT();
  const hub = s.hub;
  if (!hub) return null;
  const channelCount = (c: Channel) => hub.members.filter((m) => m.channelId === c.id).length;
  const visible = groupByChannel(hub.channels, hub.members).filter((g) => g.channel);
  return (
    <nav className="channels" aria-label={t('channel.listLabel')}>
      <h2>{t('channel.title')}</h2>
      <ul>
        {visible.map((g) => (
          <li key={g.channel?.id} style={{ paddingInlineStart: g.depth * 16 }}>
            <IconHash size={18} /> <span className="grow">{g.channel?.name}</span>
            <span className="count">{g.channel ? channelCount(g.channel) : 0}</span>
          </li>
        ))}
      </ul>
      <p className="muted">{tn('status.riders', ridersOnline(hub.members))}</p>
      <p className="muted">{t('channel.switchHint')}</p>
    </nav>
  );
}

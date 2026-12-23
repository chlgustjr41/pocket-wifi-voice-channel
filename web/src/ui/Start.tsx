import { useEffect, useState } from 'react';
import { ridersOnline } from '../lib/channels';
import { musicLook } from '../lib/look';
import { checkName } from '../lib/validate';
import { useAppState, useController } from './hooks';
import { IconAlert, IconCheck, IconSettings, IconWave, Logo } from './Icons';
import { NowPlaying } from './Player';
import { JoinForm, PlatformSwitch, StepGet } from './Steps';
import { useT } from '../i18n/react';

export function HubStatus() {
  const s = useAppState();
  const { t, tn } = useT();
  if (!s.hubReachable) {
    return <p className="status warn" role="status"><IconAlert size={20} /> <span>{t('status.unreachable')}</span></p>;
  }
  if (!s.hub) return <p className="status" role="status">{t('status.looking')}</p>;
  const online = s.hub.hub.online;
  return (
    <p className="status" role="status">
      <span className="status-item"><IconWave size={20} /> {tn('status.riders', ridersOnline(s.hub.members))}</span>
      <span className={online ? 'status-item ok' : 'status-item bad'}>
        {online ? <IconCheck size={20} /> : <IconAlert size={20} />} {online ? t('status.voiceOnline') : t('status.voiceOffline')}
      </span>
    </p>
  );
}

/** What plays now, and the way in. Talking is the job of the voice app, so its help comes last. */
export function StartScreen(props: { onSettings: () => void }) {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const [platform, setPlatform] = useState(c.env.platform);
  const needsPin = s.hub?.hub.needsPin ?? true;

  useEffect(() => {
    c.startPolling();
    return () => c.stopPolling();
  }, [c]);

  const lookAround = async () => {
    const typed = c.saved.name;
    const name = checkName(typed) === 'ok' ? typed.trim() : t('guest.name');
    if (await c.join(name, null)) c.enterApp();
  };

  return (
    <main className="start">
      <header className="brand">
        <Logo size={36} />
        <span className="wordmark">WiFiVC</span>
        <button type="button" className="icon-btn" onClick={props.onSettings} aria-label={t('settings.title')}>
          <IconSettings />
        </button>
      </header>
      <HubStatus />
      {s.hub && <section className="card" data-look={musicLook(s.hub.app)}><NowPlaying /></section>}
      <section className="card stack">
        <h1>{t('start.headline')}</h1>
        <p className="muted">{t('start.lead')}</p>
        <JoinForm />
        {needsPin && <button type="button" className="btn quiet" onClick={() => void lookAround()} disabled={s.joining}>{t('start.look')}</button>}
      </section>
      <details className="card manual" open={platform === 'ios' && !s.prefs.hasMumble}>
        <summary>{t('start.voice')}</summary>
        <div className="stack">
          <PlatformSwitch value={platform} onChange={setPlatform} />
          <StepGet platform={platform} />
        </div>
      </details>
    </main>
  );
}

import { useEffect, useState } from 'react';
import { ridersOnline } from '../lib/channels';
import { checkName } from '../lib/validate';
import { useAppState, useController } from './hooks';
import { IconAlert, IconCheck, IconSettings, IconWave, Logo } from './Icons';
import { PlatformSwitch, Step, StepConnect, useInVoice, StepGet } from './Steps';
import { useT } from '../i18n/react';

const RELEASE_URL = 'http://slope.lan/release';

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

function PortalBox(props: { released: boolean }) {
  const { t } = useT();
  const ios = useController().env.platform === 'ios';
  if (props.released) {
    return (
      <section className="portal-box ok" aria-live="polite">
        <h2><IconCheck /> {t('portal.releasedTitle')}</h2>
        <p>{t(ios ? 'portal.releasedBody' : 'portal.releasedBodyOther')}</p>
      </section>
    );
  }
  return (
    <section className="portal-box">
      <a className="btn primary big" href={RELEASE_URL}>{t('portal.continue')}</a>
      <p>{t(ios ? 'portal.hint' : 'portal.hintOther')}</p>
    </section>
  );
}

export function StartScreen(props: { onSettings: () => void }) {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const [platform, setPlatform] = useState(c.env.platform);
  const portal = c.env.portal;

  useEffect(() => {
    c.startPolling();
    return () => c.stopPolling();
  }, [c]);

  const inVoice = useInVoice();
  const hasSession = s.session !== null;
  const lookAround = async () => {
    const typed = c.saved.name;
    const name = checkName(typed) === 'ok' ? typed.trim() : t('guest.name');
    if (await c.join(name, null)) c.enterApp();
  };

  return (
    <main className={portal ? 'start portal' : 'start'}>
      <header className="brand">
        <Logo size={36} />
        <span className="wordmark">WiFiVC</span>
        <button type="button" className="icon-btn" onClick={props.onSettings} aria-label={t('settings.title')}>
          <IconSettings />
        </button>
      </header>
      {portal && <PortalBox released={c.env.released} />}
      <h1>{t('start.headline')}</h1>
      <p className="lead">{t('start.lead')}</p>
      <HubStatus />
      <PlatformSwitch value={platform} onChange={setPlatform} />
      <ol className="steps">
        <Step n={1} title={t('step1.title')} done={platform === 'ios' && s.prefs.hasMumble}>
          <StepGet platform={platform} portal={portal} />
        </Step>
        <Step n={2} title={t('step2.title')} done={inVoice}>
          <StepConnect platform={platform} />
        </Step>
        <Step n={3} title={t('step3.title')}>
          <div className="stack">
            <p>{t('step3.body')}</p>
            {hasSession ? (
              <button type="button" className="btn primary big" onClick={() => c.enterApp()}>{t('step3.open')}</button>
            ) : (
              <button type="button" className="btn big" onClick={() => void lookAround()} disabled={s.joining}>{t('step3.look')}</button>
            )}
          </div>
        </Step>
      </ol>
    </main>
  );
}

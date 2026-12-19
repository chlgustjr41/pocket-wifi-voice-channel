import { useT } from '../i18n/react';
import { useAppState, useController } from './hooks';
import { IconHeadphones, IconInfo } from './Icons';

export function ListenPanel() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  if (c.env.portal || !s.session || s.session.role === 'guest') return null;
  const { on, delayMs, voiceVolume, musicVolume } = s.listen;
  return (
    <section className="card stack listen" aria-label={t('listen.title')}>
      <h3>{t('listen.title')}</h3>
      <button type="button" className={on ? 'btn big active' : 'btn primary big'} aria-pressed={on} onClick={() => c.toggleListen()}>
        <IconHeadphones /> {on ? t('listen.stop') : t('listen.start')}
      </button>
      <p role="status" className="muted">
        {on ? t('listen.on', { ms: delayMs }) : t('listen.off')}
      </p>
      {on && (
        <>
          <label className="range">
            <span>{t('listen.voice')}</span>
            <input type="range" min={0} max={100} value={Math.round(voiceVolume * 100)} onChange={(e) => c.setVolume('voice', Number(e.target.value) / 100)} />
            <span className="range-value">{Math.round(voiceVolume * 100)}%</span>
          </label>
          <label className="range">
            <span>{t('listen.music')}</span>
            <input type="range" min={0} max={100} value={Math.round(musicVolume * 100)} onChange={(e) => c.setVolume('music', Number(e.target.value) / 100)} />
            <span className="range-value">{Math.round(musicVolume * 100)}%</span>
          </label>
        </>
      )}
      <p className="note"><IconInfo size={20} /> <span>{t('listen.silent')}</span></p>
    </section>
  );
}

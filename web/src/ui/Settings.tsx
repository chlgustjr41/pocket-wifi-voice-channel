import type { ReactNode } from 'react';
import { useEffect, useRef } from 'react';
import type { Key } from '../i18n';
import { useT } from '../i18n/react';
import { useAppState, useController } from './hooks';
import { IconClose } from './Icons';

export function Sheet(props: { title: string; onClose: () => void; children: ReactNode }) {
  const { t } = useT();
  const ref = useRef<HTMLButtonElement>(null);
  const { onClose } = props;
  useEffect(() => {
    ref.current?.focus();
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [onClose]);
  return (
    <div className="scrim" onClick={onClose}>
      <div className="sheet" role="dialog" aria-modal="true" aria-label={props.title} onClick={(e) => e.stopPropagation()}>
        <div className="sheet-head">
          <h2>{props.title}</h2>
          <button ref={ref} type="button" className="icon-btn" onClick={onClose} aria-label={t('close')}><IconClose /></button>
        </div>
        {props.children}
      </div>
    </div>
  );
}

export function SettingsSheet(props: { onClose: () => void }) {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const langs: { id: 'auto' | 'en' | 'ko'; label: Key }[] = [
    { id: 'auto', label: 'settings.langAuto' },
    { id: 'en', label: 'settings.langEn' },
    { id: 'ko', label: 'settings.langKo' },
  ];
  const themes: { id: 'night' | 'snow'; label: Key }[] = [
    { id: 'night', label: 'settings.night' },
    { id: 'snow', label: 'settings.snow' },
  ];
  return (
    <Sheet title={t('settings.title')} onClose={props.onClose}>
      <div className="stack">
        <div role="group" aria-labelledby="set-lang" className="stack">
          <h3 id="set-lang">{t('settings.language')}</h3>
          <div className="seg">
            {langs.map((l) => (
              <button key={l.id} type="button" className="seg-btn" aria-pressed={s.prefs.lang === l.id} onClick={() => c.setPrefs({ lang: l.id })}>{t(l.label)}</button>
            ))}
          </div>
        </div>
        <div role="group" aria-labelledby="set-theme" className="stack">
          <h3 id="set-theme">{t('settings.theme')}</h3>
          <div className="seg">
            {themes.map((l) => (
              <button key={l.id} type="button" className="seg-btn" aria-pressed={s.prefs.theme === l.id} onClick={() => c.setPrefs({ theme: l.id })}>{t(l.label)}</button>
            ))}
          </div>
        </div>
        {s.session && (
          <div className="stack">
            <p className="muted">{t('settings.signedIn', { name: s.session.name })}</p>
            <button
              type="button"
              className="btn danger"
              onClick={() => {
                props.onClose();
                c.leave();
              }}
            >
              {t('settings.leave')}
            </button>
            <p className="muted">{t('settings.leaveHint')}</p>
          </div>
        )}
        {s.hub && <p className="muted">{t('settings.version', { version: s.hub.hub.version })}</p>}
      </div>
    </Sheet>
  );
}

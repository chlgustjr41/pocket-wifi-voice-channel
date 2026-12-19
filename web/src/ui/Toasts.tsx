import { useT } from '../i18n/react';
import { useAppState, useController } from './hooks';
import { IconAlert, IconCheck, IconClose, IconInfo } from './Icons';

export function Toasts() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  return (
    <div className="toasts" role="status" aria-live="polite">
      {s.toasts.map((toast) => (
        <div key={toast.id} className={`toast ${toast.tone}`}>
          {toast.tone !== 'info' ? <IconAlert /> : toast.key === 'toast.copied' ? <IconCheck /> : <IconInfo />}
          <span className="grow">{t(toast.key, toast.params)}</span>
          <button type="button" className="icon-btn" onClick={() => c.dismissToast(toast.id)} aria-label={t('close')}><IconClose size={20} /></button>
        </div>
      ))}
    </div>
  );
}

export function MovedBanner() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  if (!s.movedTo) return null;
  const url = s.movedTo;
  return (
    <div className="banner warn" role="alert">
      <IconAlert />
      <span className="grow">{t('moved.text')}</span>
      <a className="btn" href={url}>{t('moved.open')}</a>
      <button type="button" className="icon-btn" onClick={() => c.dismissMoved()} aria-label={t('close')}><IconClose size={20} /></button>
    </div>
  );
}

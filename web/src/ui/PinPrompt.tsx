import { useState, type FormEvent } from 'react';
import { useT } from '../i18n/react';
import { isPin } from '../lib/validate';
import { useAppState, useController } from './hooks';

export function PinPrompt(props: { reason: 'chat' | 'music' }) {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const [pin, setPin] = useState('');
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (isPin(pin)) void c.upgrade(pin);
  };
  return (
    <form className="card stack" onSubmit={submit}>
      <h3>{t('pin.title')}</h3>
      <p>{t(props.reason === 'chat' ? 'pin.chat' : 'pin.music')}</p>
      <div className="field">
        <label htmlFor={`pin-${props.reason}`}>{t('form.pin')}</label>
        <input
          id={`pin-${props.reason}`}
          value={pin}
          onChange={(e) => setPin(e.target.value.replace(/\D/g, '').slice(0, 4))}
          inputMode="numeric"
          pattern="[0-9]*"
          autoComplete="one-time-code"
          maxLength={4}
        />
      </div>
      {s.joinError && <p className="error" role="alert">{t(s.joinError)}</p>}
      <button type="submit" className="btn primary" disabled={!isPin(pin) || s.joining}>{t('pin.enter')}</button>
    </form>
  );
}

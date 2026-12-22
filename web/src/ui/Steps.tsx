import { useState, type FormEvent, type ReactNode } from 'react';
import { useAppState, useController } from './hooks';
import { useT } from '../i18n/react';
import type { Platform } from '../lib/env';
import { copyText } from '../lib/clipboard';
import { mumbleUrl } from '../lib/mumble';
import { checkName, isPin } from '../lib/validate';
import { IconCheck, IconCopy, IconDownload, IconPhone, IconComputer, IconInfo } from './Icons';
import type { Key } from '../i18n';

const APP_STORE = 'https://apps.apple.com/app/mumble/id443472808';

export function Step(props: { n: number; title: string; done?: boolean; children: ReactNode }) {
  const { t } = useT();
  return (
    <li className="step">
      <div className="step-head">
        <span className="step-n" aria-hidden="true">{props.done ? <IconCheck size={20} /> : props.n}</span>
        <h2>{props.title}</h2>
        {props.done && <span className="chip ok">{t('step.done')}</span>}
      </div>
      <div className="step-body">{props.children}</div>
    </li>
  );
}

export function PlatformSwitch(props: { value: Platform; onChange: (p: Platform) => void }) {
  const { t } = useT();
  const items: { id: Platform; label: Key }[] = [
    { id: 'ios', label: 'platform.ios' },
    { id: 'android', label: 'platform.android' },
    { id: 'desktop', label: 'platform.desktop' },
  ];
  return (
    <div className="seg" role="group" aria-label={t('platform.label')}>
      {items.map((i) => (
        <button
          key={i.id}
          type="button"
          className="seg-btn"
          aria-pressed={props.value === i.id}
          onClick={() => props.onChange(i.id)}
        >
          {t(i.label)}
        </button>
      ))}
    </div>
  );
}

function ApkDownload() {
  const c = useController();
  const { t } = useT();
  const [progress, setProgress] = useState<number | null | 'idle'>('idle');
  const start = async () => {
    setProgress(null);
    try {
      await c.api.downloadApk((f) => setProgress(f));
    } catch (e) {
      c.reportError(e);
    } finally {
      setProgress('idle');
    }
  };
  const busy = progress !== 'idle';
  return (
    <div className="stack">
      <button type="button" className="btn primary big" onClick={() => void start()} disabled={busy}>
        <IconDownload /> {busy ? t('apk.downloading') : t('apk.download')}
      </button>
      {typeof progress === 'number' && (
        <progress className="bar" value={progress} max={1} aria-label={t('apk.downloading')} />
      )}
    </div>
  );
}

export function StepGet(props: { platform: Platform }) {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const { platform } = props;
  const member = s.session !== null && s.session.role !== 'guest';
  const noDownload = s.hub !== null && !s.hub.hub.appDownload;

  if (platform === 'ios') {
    if (s.prefs.hasMumble) {
      return (
        <div className="row-between">
          <p>{t('ios.haveApp')}</p>
          <button type="button" className="btn quiet" onClick={() => c.confirmMumble(false)}>{t('ios.showAgain')}</button>
        </div>
      );
    }
    return (
      <div className="stack">
        <p>{t('ios.intro')}</p>
        <p className="note"><IconInfo size={20} /> <span>{t('ios.noInternet')}</span></p>
        <a className="btn primary big" href={APP_STORE} target="_blank" rel="noopener noreferrer">
          <IconPhone /> {t('ios.openStore')}
        </a>
        <button type="button" className="btn big" onClick={() => c.confirmMumble(true)}>
          <IconCheck /> {t('ios.confirm')}
        </button>
      </div>
    );
  }

  if (platform === 'android') {
    return (
      <div className="stack">
        <p>{t('android.intro')}</p>
        {s.hub?.hub.appDownload && member && <ApkDownload />}
        {s.hub?.hub.appDownload && !member && <p className="note"><IconInfo size={20} /> <span>{t('android.needPin')}</span></p>}
        {noDownload && <p className="note"><IconInfo size={20} /> <span>{t('android.unavailable')}</span></p>}
        {!noDownload && (
          <>
            <ol className="plain-steps">
              <li>{t('android.s1')}</li>
              <li>{t('android.s2')}</li>
              <li>{t('android.s3')}</li>
            </ol>
            <p className="muted">{t('android.license')}</p>
          </>
        )}
      </div>
    );
  }

  return (
    <div className="stack">
      <p><IconComputer size={20} /> {t('desktop.intro')}</p>
      <p className="muted">{t('desktop.skip')}</p>
    </div>
  );
}

function CopyRow(props: { label: string; value: string }) {
  const c = useController();
  const { t } = useT();
  const [copied, setCopied] = useState(false);
  const copy = async () => {
    if (await copyText(props.value)) {
      setCopied(true);
      c.toastCopied();
      setTimeout(() => setCopied(false), 2000);
    }
  };
  return (
    <div className="value-row">
      <div className="value-text">
        <span className="value-label">{props.label}</span>
        <span className="value">{props.value}</span>
      </div>
      <button type="button" className="btn" onClick={() => void copy()} aria-label={`${t('copy')}: ${props.label}`}>
        {copied ? <IconCheck /> : <IconCopy />} {copied ? t('copied') : t('copy')}
      </button>
    </div>
  );
}

export function JoinForm() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const saved = c.saved;
  const needsPin = s.hub?.hub.needsPin ?? true;
  const [name, setName] = useState(s.session?.name ?? saved.name);
  const [pin, setPin] = useState(saved.pin);
  const [touched, setTouched] = useState(false);

  const nameCheck = checkName(name);
  const nameError: Key | null =
    nameCheck === 'empty' ? 'form.nameEmpty' : nameCheck === 'long' ? 'form.nameLong' : nameCheck === 'chars' ? 'form.nameChars' : null;
  const pinError: Key | null = !needsPin || isPin(pin) ? null : 'form.pinInvalid';

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (nameError || pinError) return;
    void c.join(name, needsPin ? pin : null).then((ok) => {
      if (ok && c.getState().view === 'start') c.enterApp();
    });
  };

  return (
    <form className="stack" onSubmit={submit} noValidate>
      <div className="field">
        <label htmlFor="rider-name">{t('form.name')}</label>
        <input
          id="rider-name"
          value={name}
          onChange={(e) => setName(e.target.value)}
          autoComplete="nickname"
          autoCapitalize="words"
          maxLength={40}
          aria-invalid={touched && nameError !== null}
          aria-describedby="rider-name-hint"
        />
        <span id="rider-name-hint" className="hint">{touched && nameError ? t(nameError) : t('form.nameHint')}</span>
      </div>
      {needsPin && <div className="field">
        <label htmlFor="group-pin">{t('form.pin')}</label>
        <input
          id="group-pin"
          value={pin}
          onChange={(e) => setPin(e.target.value.replace(/\D/g, '').slice(0, 4))}
          inputMode="numeric"
          pattern="[0-9]*"
          autoComplete="one-time-code"
          maxLength={4}
          aria-invalid={touched && pinError !== null}
          aria-describedby="group-pin-hint"
        />
        <span id="group-pin-hint" className="hint">{touched && pinError ? t(pinError) : t('form.pinHint')}</span>
      </div>}
      {s.joinError && <p className="error" role="alert">{t(s.joinError)}</p>}
      <button type="submit" className="btn primary big" disabled={s.joining}>
        {s.joining ? t('form.joining') : t('form.join')}
      </button>
    </form>
  );
}

function VoiceValues(props: { platform: Platform }) {
  const s = useAppState();
  const { t } = useT();
  const voice = s.voice;
  const name = s.session?.name ?? '';
  if (!voice) return <p role="status">{t('connect.loading')}</p>;
  return (
    <div className="stack">
      {props.platform === 'android' && <p className="note"><IconInfo size={20} /> <span>{t('connect.androidApp')}</span></p>}
      <a className="btn primary big" href={mumbleUrl(name, voice.password, voice.address, voice.port)}>
        {t('connect.openMumble')}
      </a>
      <p className="muted">{t('connect.oneTapNote')}</p>
      <h3>{t('connect.manualTitle')}</h3>
      <div className="values">
        <CopyRow label={t('connect.address')} value={voice.address} />
        <CopyRow label={t('connect.port')} value={String(voice.port)} />
        <CopyRow label={t('connect.password')} value={voice.password} />
      </div>
      <details open={props.platform === 'ios'} className="manual">
        <summary>{t('connect.iosSteps')}</summary>
        <ol className="plain-steps">
          <li>{t('connect.m1')}</li>
          <li>{t('connect.m2')}</li>
          <li>{t('connect.m3')}</li>
          <li>{t('connect.m4')}</li>
          <li>{t('connect.m5')}</li>
          <li>{t('connect.m6')}</li>
        </ol>
      </details>
      <details className="manual">
        <summary>{t('connect.stuck')}</summary>
        <ul className="plain-steps">
          <li>{t('connect.stuckData')}</li>
          <li>{t('connect.stuckVpn')}</li>
          <li>{t('connect.stuckName')}</li>
        </ul>
      </details>
    </div>
  );
}

/** True when a voice app with my name is on the server. The PIN alone is not enough. */
export function useInVoice(): boolean {
  const s = useAppState();
  const name = s.session?.name;
  if (!s.hub || !name || s.session?.role === 'guest') return false;
  return s.hub.members.some((m) => m.name === name && m.channelId !== null);
}

export function StepConnect(props: { platform: Platform }) {
  const s = useAppState();
  const member = s.session !== null && s.session.role !== 'guest';
  return member ? <VoiceValues platform={props.platform} /> : <JoinForm />;
}

import { useEffect, useState, type ReactNode } from 'react';
import type { Controller } from './app/controller';
import { I18nProvider, useT } from './i18n/react';
import { resolveLang } from './i18n';
import { AppView } from './ui/AppView';
import { ControllerContext, useAppState } from './ui/hooks';
import { Logo } from './ui/Icons';
import { SettingsSheet } from './ui/Settings';
import { StartScreen } from './ui/Start';
import { MovedBanner, Toasts } from './ui/Toasts';

function Screens() {
  const s = useAppState();
  const { t } = useT();
  const [settings, setSettings] = useState(false);
  if (!s.ready) {
    return (
      <div className="splash" role="status">
        <Logo size={64} />
        <p>{t('splash.loading')}</p>
      </div>
    );
  }
  return (
    <>
      <MovedBanner />
      {s.view === 'start' ? <StartScreen onSettings={() => setSettings(true)} /> : <AppView onSettings={() => setSettings(true)} />}
      {settings && <SettingsSheet onClose={() => setSettings(false)} />}
      <Toasts />
    </>
  );
}

export function App({ controller }: { controller: Controller }) {
  return (
    <ControllerContext.Provider value={controller}>
      <Themed controller={controller}>
        <Screens />
      </Themed>
    </ControllerContext.Provider>
  );
}

function Themed(props: { controller: Controller; children: ReactNode }) {
  const s = useAppState();
  const languages = props.controller.env.languages;
  useEffect(() => {
    document.documentElement.dataset.theme = s.prefs.theme;
    document.documentElement.lang = resolveLang(s.prefs.lang, languages);
  }, [s.prefs.theme, s.prefs.lang, languages]);
  return <I18nProvider pref={s.prefs.lang} languages={languages}>{props.children}</I18nProvider>;
}

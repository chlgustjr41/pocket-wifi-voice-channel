import { useEffect, useState, type ReactNode } from 'react';
import { ridersOnline } from '../lib/channels';
import { useT } from '../i18n/react';
import { Chat } from './Chat';
import { useAppState, useController, useMedia } from './hooks';
import { IconAlert, IconChat, IconMusic, IconPlug, IconSettings, IconUsers, Logo } from './Icons';
import { ListenPanel } from './Listen';
import { Music } from './Music';
import { PlayerBar } from './Player';
import { ChannelList, RiderGroups } from './Riders';
import { Sheet } from './Settings';
import { PlatformSwitch, Step, StepConnect, StepGet, useInVoice } from './Steps';
import { MovedBanner } from './Toasts';
import type { Key } from '../i18n';

type Tab = 'music' | 'chat' | 'riders' | 'connect';

function ConnectPanel() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const [platform, setPlatform] = useState(c.env.platform);
  return (
    <div className="panel stack">
      <PlatformSwitch value={platform} onChange={setPlatform} />
      <ol className="steps">
        <Step n={1} title={t('step1.title')} done={platform === 'ios' && s.prefs.hasMumble}>
          <StepGet platform={platform} />
        </Step>
        <Step n={2} title={t('step2.title')} done={useInVoice()}>
          <StepConnect platform={platform} />
        </Step>
      </ol>
    </div>
  );
}

function Banners() {
  const s = useAppState();
  const { t } = useT();
  return (
    <>
      <MovedBanner />
      {s.hub && !s.hub.hub.online && (
        <div className="banner warn" role="status"><IconAlert /> <span>{t('banner.voiceOffline')}</span></div>
      )}
      {s.link !== 'open' && (
        <div className="banner" role="status"><IconAlert /> <span>{t('banner.reconnecting')}</span></div>
      )}
    </>
  );
}

export function AppView(props: { onSettings: () => void }) {
  const c = useController();
  const s = useAppState();
  const { t, tn } = useT();
  const desktop = useMedia('(min-width: 900px)');
  const [tab, setTab] = useState<Tab>('music');
  const hub = s.hub;

  // On a big screen the voice help lies over the music or the chat, and leads back there.
  const [behind, setBehind] = useState<'music' | 'chat'>('music');
  const centre = tab === 'chat' || (tab === 'connect' && behind === 'chat') ? 'chat' : 'music';
  const openVoice = () => {
    setBehind(centre);
    setTab('connect');
  };
  const chatShown = tab === 'chat';
  const music = <Music onVoice={openVoice} />;
  useEffect(() => {
    c.setChatVisible(chatShown);
    return () => c.setChatVisible(false);
  }, [c, chatShown]);

  const tabs: { id: Tab; label: Key; icon: ReactNode }[] = [
    { id: 'music', label: 'tab.music', icon: <IconMusic /> },
    { id: 'chat', label: 'tab.chat', icon: <IconChat /> },
    { id: 'riders', label: 'tab.riders', icon: <IconUsers /> },
    { id: 'connect', label: 'tab.connect', icon: <IconPlug /> },
  ];

  const header = (
    <header className="app-head">
      <Logo size={32} />
      <div className="app-title">
        <span className="wordmark">WiFiVC</span>
        {s.session && <span className="me">{t(s.session.role === 'guest' ? 'you.guest' : 'you.name', { name: s.session.name })}</span>}
        <span className="muted">{hub ? `${hub.hub.hostName} · ${tn('status.riders', ridersOnline(hub.members))}` : t('status.looking')}</span>
      </div>
      {desktop && (
        <button type="button" className="btn" onClick={openVoice}><IconPlug /> {t('tab.connect')}</button>
      )}
      <button type="button" className="icon-btn" onClick={props.onSettings} aria-label={t('settings.title')}><IconSettings /></button>
    </header>
  );

  if (!hub) {
    return <div className="app">{header}<Banners /><p className="center muted" role="status">{t('status.looking')}</p></div>;
  }

  if (desktop) {
    return (
      <div className="app desktop">
        {header}
        <Banners />
        <div className="columns">
          <aside className="col-left">
            <ChannelList />
            <ListenPanel />
          </aside>
          <main className="col-centre">
            <div className="seg" role="group" aria-label={t('tab.view')}>
              <button type="button" className="seg-btn" aria-pressed={centre === 'music'} onClick={() => setTab('music')}>
                <IconMusic /> {t('tab.music')}
              </button>
              <button type="button" className="seg-btn" aria-pressed={centre === 'chat'} onClick={() => setTab('chat')}>
                <IconChat /> {t('tab.chat')}{s.chat.unread > 0 && centre !== 'chat' && <span className="dot" role="img" aria-label={t('chat.unread')} />}
              </button>
            </div>
            {centre === 'chat' ? <Chat /> : music}
          </main>
          <aside className="col-right">
            <h2>{t('tab.riders')}</h2>
            <RiderGroups />
          </aside>
        </div>
        <PlayerBar />
        {tab === 'connect' && (
          <Sheet title={t('tab.connect')} onClose={() => setTab(behind)}><ConnectPanel /></Sheet>
        )}
      </div>
    );
  }

  const showMini = hub.player.status !== 'idle' || hub.player.item !== null;
  return (
    <div className="app phone">
      {header}
      <Banners />
      <main className="phone-main">
        {tab === 'riders' && (
          <div className="panel stack">
            <ListenPanel />
            <RiderGroups />
          </div>
        )}
        {tab === 'chat' && <Chat />}
        {tab === 'music' && music}
        {tab === 'connect' && <ConnectPanel />}
      </main>
      {showMini && tab !== 'music' && <PlayerBar compact onOpen={() => setTab('music')} />}
      <nav className="tabs" aria-label={t('tab.nav')}>
        {tabs.map((x) => (
          <button key={x.id} type="button" className="tab" aria-current={tab === x.id ? 'page' : undefined} onClick={() => setTab(x.id)}>
            <span className="tab-icon">
              {x.icon}
              {x.id === 'chat' && s.chat.unread > 0 && tab !== 'chat' && <span className="dot" role="img" aria-label={t('chat.unread')} />}
            </span>
            {t(x.label)}
          </button>
        ))}
      </nav>
    </div>
  );
}

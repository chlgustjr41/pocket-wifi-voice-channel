import { useEffect, useLayoutEffect, useRef, useState, type FormEvent } from 'react';
import type { ChatMessage } from '../api/model';
import { dayKey, formatDay, formatTime } from '../lib/format';
import { useT } from '../i18n/react';
import { useAppState, useController } from './hooks';
import { HubCard } from './Card';
import { IconClose, IconFlag, IconInfo, IconSend } from './Icons';
import { PinPrompt } from './PinPrompt';
import { isYou } from './Riders';

const MAX = 500;
const NEAR_BOTTOM = 80;
const SAME_TALK_MS = 5 * 60_000;

/** Also what I wrote in Mumble. The same name there and here is the same rider, see `isYou`. */
const isMine = (m: ChatMessage, me: string | undefined): boolean => m.from === me && (m.source === 'web' || m.source === 'voice');

/** A wrong touch must not cost a run, so the question goes away by itself. */
const ASKS_MS = 5_000;

/** Writes "/go", "/goal" or "/cancel" for you. The hub reads these commands in every chat. */
function RunButton() {
  const c = useController();
  const s = useAppState();
  const { t } = useT();
  const [sending, setSending] = useState(false);
  const [asks, setAsks] = useState(false);
  const run = s.hub?.members.find((m) => isYou(m, s.session))?.run ?? 'none';
  const race = s.hub?.race;
  useEffect(() => {
    if (!asks) return undefined;
    const timer = setTimeout(() => setAsks(false), ASKS_MS);
    return () => clearTimeout(timer);
  }, [asks]);
  if (race == null) return null;
  const about = [race.slope, race.courseM === null ? null : `${race.courseM} m`].filter(Boolean).join(' · ');
  const underWay = run === 'running';
  const word = underWay ? '/goal' : '/go';
  const say = async (text: string) => {
    setSending(true);
    await c.sendChat(text);
    setSending(false);
    setAsks(false);
  };
  if (asks && underWay) {
    return (
      <div className="run">
        <p><strong>{t('run.cancelAsk')}</strong></p>
        <button type="button" className="btn danger" disabled={sending} onClick={() => void say('/cancel')}>{t('run.cancel')}</button>
        <button type="button" className="btn small" onClick={() => setAsks(false)}>{t('run.keep')}</button>
      </div>
    );
  }
  return (
    <div className="run">
      <p className="muted"><strong>{about !== '' ? about : t('run.race')}</strong><span>{t(word === '/go' ? 'run.goHint' : 'run.goalHint')}</span></p>
      <button type="button" className="btn primary" disabled={sending} onClick={() => void say(word)}>
        <IconFlag /> {t(word === '/go' ? 'run.go' : 'run.goal')}
      </button>
      {underWay && (
        <button type="button" className="btn small" aria-label={t('run.cancel')} title={t('run.cancel')} disabled={sending} onClick={() => setAsks(true)}>
          <IconClose />
        </button>
      )}
    </div>
  );
}

export function Chat() {
  const c = useController();
  const s = useAppState();
  const { t, locale } = useT();
  const [text, setText] = useState('');
  const [pill, setPill] = useState(false);
  const listRef = useRef<HTMLDivElement>(null);
  const prevLen = useRef(0);
  const lastId = useRef(0);
  const anchor = useRef<{ height: number } | null>(null);
  const atEnd = useRef(true);

  const messages = s.chat.messages;
  const member = s.session !== null && s.session.role !== 'guest';

  useLayoutEffect(() => {
    const el = listRef.current;
    if (!el) return;
    const newest = messages[messages.length - 1]?.id ?? 0;
    if (anchor.current) {
      el.scrollTop += el.scrollHeight - anchor.current.height;
      anchor.current = null;
    } else if (prevLen.current === 0 || newest !== lastId.current) {
      const distance = el.scrollHeight - el.scrollTop - el.clientHeight;
      const last = messages[messages.length - 1];
      const own = last !== undefined && isMine(last, s.session?.name);
      if (prevLen.current === 0 || distance < NEAR_BOTTOM || own) {
        el.scrollTop = el.scrollHeight;
        setPill(false);
      } else {
        setPill(true);
      }
    }
    prevLen.current = messages.length;
    lastId.current = messages[messages.length - 1]?.id ?? 0;
  }, [messages, s.session?.name]);

  // The keyboard makes the list shorter. The newest message stays in sight.
  useEffect(() => {
    const el = listRef.current;
    if (!el || typeof ResizeObserver === 'undefined') return;
    const watch = new ResizeObserver(() => {
      if (atEnd.current) el.scrollTop = el.scrollHeight;
    });
    watch.observe(el);
    return () => watch.disconnect();
  }, [member]);

  if (!member) {
    return (
      <div className="panel">
        <PinPrompt reason="chat" />
      </div>
    );
  }

  const older = () => {
    anchor.current = { height: listRef.current?.scrollHeight ?? 0 };
    void c.loadOlder();
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const body = text.trim();
    if (!body) return;
    if (await c.sendChat(body)) setText('');
  };

  let lastDay = '';
  return (
    <div className="chat">
      <div
        className="chat-list"
        ref={listRef}
        role="log"
        aria-label={t('chat.title')}
        onScroll={(e) => {
          const el = e.currentTarget;
          atEnd.current = el.scrollHeight - el.scrollTop - el.clientHeight < NEAR_BOTTOM;
          if (atEnd.current) setPill(false);
        }}
      >
        {s.chat.hasMore && (
          <button type="button" className="btn quiet" onClick={older} disabled={s.chat.loadingOlder}>
            {s.chat.loadingOlder ? t('chat.loading') : t('chat.older')}
          </button>
        )}
        {s.chat.loaded && messages.length === 0 && <p className="muted center">{t('chat.empty')}</p>}
        {messages.map((m, i) => {
          const key = dayKey(m.at);
          const showDay = key !== lastDay;
          lastDay = key;
          const own = isMine(m, s.session?.name);
          const before = messages[i - 1];
          const goesOn = !showDay && before !== undefined && before.from === m.from && before.source === m.source && m.at - before.at < SAME_TALK_MS;
          return (
            <div key={m.id} className="msg-wrap">
              {showDay && <div className="day">{formatDay(m.at, locale)}</div>}
              {m.source === 'system' ? (
                <p className="msg system">{t('chat.listening', { name: m.from })} <time>{formatTime(m.at, locale)}</time></p>
              ) : m.source === 'race' || m.source === 'info' ? (
                <div className={`msg hub ${m.source}`}>
                  <HubCard text={m.text}>
                    {m.source === 'race' ? <IconFlag size={18} /> : <IconInfo size={18} />}
                    <time>{formatTime(m.at, locale)}</time>
                  </HubCard>
                </div>
              ) : (
                <div className={own ? 'msg own' : 'msg'}>
                  <div className="msg-head">
                    {own ? <span className="sr-only">{t('chat.you')}</span> : !goesOn && <strong>{m.from}</strong>}
                    <time>{formatTime(m.at, locale)}</time>
                  </div>
                  <p>{m.text}</p>
                </div>
              )}
            </div>
          );
        })}
      </div>
      {pill && (
        <button
          type="button"
          className="pill"
          onClick={() => {
            const el = listRef.current;
            if (el) el.scrollTop = el.scrollHeight;
            setPill(false);
          }}
        >
          {t('chat.newMessages')}
        </button>
      )}
      <RunButton />
      <form className="composer" onSubmit={(e) => void submit(e)}>
        <label className="sr-only" htmlFor="chat-input">{t('chat.input')}</label>
        <input
          id="chat-input"
          value={text}
          maxLength={MAX}
          onChange={(e) => setText(e.target.value)}
          placeholder={t('chat.placeholder')}
          autoComplete="off"
          enterKeyHint="send"
        />
        {text.length > MAX - 100 && <span className="counter" aria-live="polite">{MAX - text.length}</span>}
        {/* The keyboard stays open, so that the button does not move away under the finger. */}
        <button type="submit" className="btn primary" disabled={text.trim() === ''} onMouseDown={(e) => e.preventDefault()}>
          <IconSend /> {t('chat.send')}
        </button>
      </form>
    </div>
  );
}

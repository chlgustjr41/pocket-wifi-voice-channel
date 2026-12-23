import type { ReactNode } from 'react';

/** For example "1. Mina · 1:02.4" or "/go – you start": what belongs together has two sides. */
function Line({ text }: { text: string }) {
  const place = /^(\d+\. .+) · ([\d:.]+)$/.exec(text);
  if (place) return <span className="card-line sides"><span>{place[1]}</span><strong>{place[2]}</strong></span>;
  const command = /^(\/\S+) – (.+)$/.exec(text);
  if (command) return <span className="card-line command"><strong>{command[1]}</strong><span>{command[2]}</span></span>;
  return <span className="card-line">{text}</span>;
}

/** What the hub writes: a title, then one fact in each line, and some room between the parts. */
export function HubCard(props: { text: string; children?: ReactNode }) {
  const [title = '', ...lines] = props.text.split('\n');
  const parts = lines.join('\n').split('\n\n').filter((part) => part !== '');
  return (
    <>
      <div className="card-head"><strong>{title}</strong>{props.children}</div>
      {parts.map((part, i) => (
        <div key={i} className="card-part">{part.split('\n').map((line, n) => <Line key={n} text={line} />)}</div>
      ))}
    </>
  );
}

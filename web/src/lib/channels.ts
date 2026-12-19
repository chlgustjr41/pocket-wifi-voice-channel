import type { Channel, Member } from '../api/model';

export interface Group {
  channel: Channel | null;
  depth: number;
  members: Member[];
}

/** Channels in tree order with their members. Web-only visitors without a channel go last. */
export function groupByChannel(channels: Channel[], members: Member[]): Group[] {
  const known = new Set(channels.map((c) => c.id));
  const children = new Map<number | null, Channel[]>();
  for (const c of channels) {
    const parent = c.parentId !== null && known.has(c.parentId) ? c.parentId : null;
    children.set(parent, [...(children.get(parent) ?? []), c]);
  }
  const groups: Group[] = [];
  const walk = (parent: number | null, depth: number) => {
    for (const channel of (children.get(parent) ?? []).sort((a, b) => a.id - b.id)) {
      const inside = members.filter((m) => m.channelId === channel.id);
      const hasChildren = (children.get(channel.id) ?? []).length > 0;
      if (!(depth === 0 && hasChildren && inside.length === 0)) {
        groups.push({ channel, depth, members: inside });
      }
      walk(channel.id, depth + 1);
    }
  };
  walk(null, 0);
  const loose = members.filter((m) => m.channelId === null || !known.has(m.channelId));
  if (loose.length > 0) groups.push({ channel: null, depth: 0, members: loose });
  return groups;
}

export const ridersOnline = (members: Member[]): number =>
  members.filter((m) => m.kind === 'app' || m.kind === 'mumble').length;

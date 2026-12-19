import type { HubState, Member, Player } from '../api/model';
import type { Env } from '../lib/env';

export const member = (over: Partial<Member> & { id: string; name: string }): Member => ({
  kind: 'mumble',
  channelId: 1,
  talking: false,
  muted: false,
  deafened: false,
  isHost: false,
  listening: false,
  battery: null,
  signalDbm: null,
  atRisk: false,
  ...over,
});

export const idlePlayer: Player = {
  status: 'idle', item: null, positionMs: 0, volume: 60, shuffle: false, repeat: 'off', skipVotes: 0, skipVotesNeeded: 0,
};

export const hubState = (over: Partial<HubState> = {}): HubState => ({
  hub: {
    hostName: 'Haru',
    version: '1.0.0',
    url: 'http://192.168.8.2:8080',
    shortUrl: 'http://slope.lan/',
    voiceAddress: '192.168.8.2',
    voicePort: 64738,
    online: true,
    appDownload: true,
    maxUploadMb: 20,
  },
  you: { id: '', name: '', role: 'guest' },
  channels: [
    { id: 0, parentId: null, name: 'Root' },
    { id: 1, parentId: 0, name: 'Slope' },
    { id: 2, parentId: 0, name: 'Lodge' },
  ],
  members: [
    member({ id: 'm:1', name: 'Haru', kind: 'app', isHost: true, battery: 71, signalDbm: -62 }),
    member({ id: 'm:2', name: 'Jun', talking: true }),
  ],
  player: idlePlayer,
  queue: [],
  ...over,
});

export const testEnv = (over: Partial<Env> = {}): Env => ({
  portal: false,
  released: false,
  platform: 'ios',
  hostToken: null,
  languages: ['en-US'],
  ...over,
});

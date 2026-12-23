import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { App } from '../App';
import { Controller } from '../app/controller';
import { Store } from '../lib/storage';
import { FakeHub } from '../test/FakeHub';
import { member, testEnv } from '../test/fixtures';
import type { Env } from '../lib/env';

let hub: FakeHub;
let controller: Controller;

beforeEach(() => {
  hub = new FakeHub();
  hub.install();
});

afterEach(() => {
  controller.leave();
  hub.uninstall();
});

async function mount(env: Partial<Env> = {}) {
  controller = new Controller(testEnv(env), new Store(true));
  render(<App controller={controller} />);
  await act(() => controller.init());
}

describe('start screen', () => {
  it('starts with what plays, the PIN and the live status, and has the voice app below', async () => {
    hub.nowPlaying();
    await mount();
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Control the music');
    expect(await screen.findByText('2 riders online')).toBeInTheDocument();
    expect(screen.getByText('Voice server online')).toBeInTheDocument();
    expect(screen.getByText('Powder Day')).toBeInTheDocument();
    expect(screen.getByLabelText('Group PIN')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Open Mumble in the App Store/ })).toHaveAttribute('href', 'https://apps.apple.com/app/mumble/id443472808');
    expect(screen.getByText(/no internet/)).toBeInTheDocument();
    expect(screen.getByRole('group', { name: '' })).toHaveAttribute('open');
  });

  it('skips the install step once the rider has the app', async () => {
    await mount();
    await userEvent.click(screen.getByRole('button', { name: 'I have the app' }));
    expect(screen.getByText('Mumble is installed.')).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /App Store/ })).not.toBeInTheDocument();
  });

  it('shows the Android steps with the license note', async () => {
    await mount({ platform: 'android' });
    expect(screen.getByText(/GPL v3/)).toBeInTheDocument();
    expect(screen.getByText(/allow installs from this browser/)).toBeInTheDocument();
    expect(await screen.findByText(/Join with the PIN first/)).toBeInTheDocument();
  });

  it('shows the computer steps and switches platform on request', async () => {
    await mount({ platform: 'desktop' });
    expect(screen.getByText(/desktop client/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'iPhone' }));
    expect(screen.getByRole('link', { name: /App Store/ })).toBeInTheDocument();
  });

  it('validates the name and PIN before sending', async () => {
    await mount();
    await userEvent.type(screen.getByLabelText('Rider name'), 'bad!');
    await userEvent.click(screen.getByRole('button', { name: 'Join' }));
    expect(screen.getByText('Use only letters, numbers, spaces, - or _.')).toBeInTheDocument();
    expect(hub.requests.some((r) => r.path === '/api/session')).toBe(false);
  });

  it('asks for no PIN when the host has turned it off, and shows who you are', async () => {
    hub.state = { ...hub.state, hub: { ...hub.state.hub, needsPin: false } };
    hub.pin = null;
    const user = userEvent.setup();
    await mount();
    await waitFor(() => expect(screen.queryByLabelText('Group PIN')).not.toBeInTheDocument());
    expect(screen.queryByRole('button', { name: 'Just look around' })).not.toBeInTheDocument();
    await user.type(screen.getByLabelText('Rider name'), 'Mina');
    await user.click(screen.getByRole('button', { name: 'Join' }));
    expect(await screen.findByText('You are Mina')).toBeInTheDocument();
  });
});

describe('whole app against the fake hub', () => {
  it('joins with a PIN, shows riders, receives and sends chat, and votes to skip', async () => {
    hub.nowPlaying();
    const user = userEvent.setup();
    await mount();

    await user.type(screen.getByLabelText('Rider name'), 'Mina');
    await user.type(screen.getByLabelText('Group PIN'), '1234');
    await user.click(screen.getByRole('button', { name: 'Join' }));

    expect(await screen.findByRole('navigation', { name: 'Sections' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Music' })).toHaveAttribute('aria-current', 'page');
    // Nobody with this name talks yet.
    await user.click(await screen.findByRole('button', { name: 'Connect' }));
    const connect = await screen.findByRole('link', { name: 'Connect in Mumble' });
    expect(connect).toHaveAttribute('href', 'mumble://Mina:group%20pass@192.168.8.2:64738/');
    expect(screen.getByText('64738')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Copy: Password/ })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Riders' }));
    expect(await screen.findByText('Jun')).toBeInTheDocument();
    expect(screen.getByText('Talking')).toBeInTheDocument();
    expect(screen.getByText('Lodge')).toBeInTheDocument();
    expect(screen.getByText('No one here')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: /^Root/ })).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^Chat/ }));
    expect(await screen.findByText('Lift is open')).toBeInTheDocument();

    await act(async () => {
      hub.push({ type: 'chat', message: { id: 50, at: Date.now(), from: 'Jun', text: '<b>hi</b> there', source: 'voice' } });
    });
    expect(await screen.findByText('<b>hi</b> there')).toBeInTheDocument();

    await user.type(screen.getByLabelText('Message'), 'On my way');
    await user.click(screen.getByRole('button', { name: 'Send' }));
    const own = await screen.findByText('On my way');
    expect(own.closest('.msg')).toHaveClass('own');
    // What I write in Mumble is mine too.
    await act(async () => {
      hub.push({ type: 'chat', message: { id: 51, at: Date.now(), from: 'Mina', text: 'From the lift', source: 'voice' } });
    });
    expect((await screen.findByText('From the lift')).closest('.msg')).toHaveClass('own');
    expect(screen.getByText('<b>hi</b> there').closest('.msg')).not.toHaveClass('own');
    expect(hub.requests.find((r) => r.path === '/api/chat' && r.method === 'POST')?.body).toEqual({ text: 'On my way' });

    await act(async () => {
      hub.push({ type: 'state', state: { ...hub.stateFor({ id: 'w:1', name: 'Mina', role: 'member' }) } });
    });
    await user.click(screen.getByRole('button', { name: /^Music/ }));
    const panel = screen.getAllByText('Powder Day')[0];
    expect(panel).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /Vote to skip/ }));
    expect(await screen.findByRole('button', { name: /Skip vote sent/ })).toHaveTextContent('1 of 2');
    expect(within(screen.getByRole('navigation', { name: 'Sections' })).getByRole('button', { name: /^Music/ })).toHaveAttribute('aria-current', 'page');
  });

  it('writes /go and /goal for a rider, only while a race is on', async () => {
    const user = userEvent.setup();
    await mount();
    await user.type(screen.getByLabelText('Rider name'), 'Mina');
    await user.type(screen.getByLabelText('Group PIN'), '1234');
    await user.click(screen.getByRole('button', { name: 'Join' }));
    const words = () => hub.requests.filter((r) => r.path === '/api/chat' && r.method === 'POST').map((r) => (r.body as { text: string }).text);
    const me = (run: 'none' | 'running' | 'down') =>
      act(async () => hub.push({ type: 'members', members: [member({ id: 'm:9', name: 'Mina', run })] }));

    await user.click(await screen.findByRole('button', { name: /^Chat/ }));
    await screen.findByRole('log', { name: 'Chat' });
    expect(screen.queryByRole('button', { name: /^(Go|Goal)$/ })).not.toBeInTheDocument();

    await act(async () => hub.push({ type: 'race', race: { slope: 'Powder', courseM: 800, ranking: [] } }));
    await user.click(screen.getByRole('button', { name: 'Go' }));
    await me('running');
    await user.click(screen.getByRole('button', { name: 'Goal' }));
    expect(words()).toEqual(['/go', '/goal']);
    await user.click(screen.getByRole('button', { name: 'Cancel this run' }));
    await user.click(screen.getByRole('button', { name: 'Keep' }));
    expect(words()).toHaveLength(2);
    await user.click(screen.getByRole('button', { name: 'Cancel this run' }));
    await user.click(screen.getByRole('button', { name: 'Cancel this run' }));
    expect(words()).toEqual(['/go', '/goal', '/cancel']);

    await act(async () => hub.push({ type: 'chat', message: { id: 70, at: Date.now(), from: 'WiFiVC', text: 'Mina · 1:20.1\nRank 1 of 1\nAbout 36 km/h', source: 'race' } }));
    expect((await screen.findByText('Mina · 1:20.1')).closest('.msg')).toHaveClass('race');
    expect(screen.getByText('Rank 1 of 1')).toHaveClass('card-line');
    await act(async () => hub.push({ type: 'chat', message: { id: 71, at: Date.now(), from: 'WiFiVC', text: 'Ranking\nPowder\n\n1. Mina · 1:20.1\n2. Jo · 1:30.0', source: 'info' } }));
    const row = (await screen.findByText('1. Mina')).closest('.card-line');
    expect(row).toHaveClass('sides');
    expect(row).toHaveTextContent('1:20.1');
  });

  it('shows the time of a run, and nobody who is muted as talking', async () => {
    const user = userEvent.setup();
    await mount();
    await user.type(screen.getByLabelText('Rider name'), 'Mina');
    await user.type(screen.getByLabelText('Group PIN'), '1234');
    await user.click(screen.getByRole('button', { name: 'Join' }));
    await user.click(await screen.findByRole('button', { name: /^Riders/ }));
    const jun = member({ id: 'm:5', name: 'Jun', talking: true, muted: true, run: 'running', runSince: Date.now() - 65_000 });
    await act(async () => hub.push({ type: 'members', members: [jun] }));
    expect(screen.getByRole('timer')).toHaveTextContent('1:05');
    expect(screen.getByText('Jun').closest('.rider')).not.toHaveClass('talking');
    expect(screen.queryByText('Talking')).not.toBeInTheDocument();
    expect(screen.getByText('Muted')).toBeInTheDocument();
  });

  it('goes back to the chat from the voice help on a big screen', async () => {
    (window as unknown as { desktop?: boolean }).desktop = true;
    const user = userEvent.setup();
    await mount();
    await user.type(screen.getByLabelText('Rider name'), 'Mina');
    await user.type(screen.getByLabelText('Group PIN'), '1234');
    await user.click(screen.getByRole('button', { name: 'Join' }));
    await user.click(await screen.findByRole('button', { name: /^Chat/ }));
    await user.click(screen.getByRole('button', { name: 'Voice' }));
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Close' }));
    expect(screen.getByRole('log', { name: 'Chat' })).toBeInTheDocument();
  });

  async function joinAndOpenMusic() {
    const user = userEvent.setup();
    await mount();
    await user.type(screen.getByLabelText('Rider name'), 'Mina');
    await user.type(screen.getByLabelText('Group PIN'), '1234');
    await user.click(screen.getByRole('button', { name: 'Join' }));
    await user.click(await screen.findByRole('button', { name: /^Music/ }));
    return user;
  }
  const commands = () => hub.requests.filter((r) => r.path.startsWith('/api/player/')).map((r) => [r.path, r.body]);

  it('riders see the playlist of the music app and control it', async () => {
    hub.state = { ...hub.state, hub: { ...hub.state.hub, ridersControl: true } };
    hub.playApp();
    const user = await joinAndOpenMusic();
    const playlist = within(await screen.findByRole('region', { name: 'Playlist' }));
    expect(playlist.getByText('Powder Day').closest('li')).toHaveAttribute('aria-current', 'true');
    expect(screen.getAllByText(/Playing · Test Music/)[0]).toBeInTheDocument();

    await user.click(playlist.getByRole('button', { name: 'Play Last Lift' }));
    await user.click(screen.getByRole('button', { name: 'Pause' }));
    await user.click(screen.getByRole('button', { name: 'Next song' }));
    expect(commands()).toEqual([['/api/player/jump', { song: '2' }], ['/api/player/pause', {}], ['/api/player/next', {}]]);

    // The queue waits, so nothing here belongs to it. The volume is for the host.
    for (const name of ['Up next', 'Library', 'Upload a song']) expect(screen.queryByRole('region', { name })).not.toBeInTheDocument();
    for (const name of ['Shuffle', /Vote to skip/]) expect(screen.queryByRole('button', { name })).not.toBeInTheDocument();
    expect(screen.queryByRole('slider', { name: /Volume/ })).not.toBeInTheDocument();

    await act(async () => {
      hub.push({ type: 'app', app: null });
    });
    expect(screen.getByRole('region', { name: 'Up next' })).toBeInTheDocument();
  });

  it('the player has the colors of the music app, and says its name', async () => {
    hub.playApp({ name: 'Spotify' });
    await joinAndOpenMusic();
    const badge = await screen.findByText('Spotify');
    expect(badge.closest('[data-look]')).toHaveAttribute('data-look', 'spotify');
    const playlist = screen.getByRole('region', { name: 'Playlist' });
    expect(playlist).toHaveAttribute('data-look', 'spotify');
    const app = { name: 'YouTube Music', canSeek: true, playlist: [], current: null };
    await act(async () => hub.push({ type: 'app', app }));
    expect(playlist).toHaveAttribute('data-look', 'youtube-music');
    await act(async () => hub.push({ type: 'app', app: { ...app, name: 'Test Music' } }));
    expect(playlist).not.toHaveAttribute('data-look');
  });

  it('riders who may not control the app can only vote', async () => {
    hub.playApp();
    await joinAndOpenMusic();
    expect(await screen.findByText('Last Lift')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Vote to skip/ })).toBeInTheDocument();
    for (const name of ['Play Last Lift', 'Pause', 'Next song']) expect(screen.queryByRole('button', { name })).not.toBeInTheDocument();
  });

  it('an app that only gives its sound has no buttons', async () => {
    hub.state = { ...hub.state, hub: { ...hub.state.hub, ridersControl: true } };
    hub.playApp({ name: null, playlist: [], current: null });
    await joinAndOpenMusic();
    expect((await screen.findAllByText('Playing from the host’s phone')).length).toBeGreaterThan(0);
    for (const name of ['Pause', 'Next song']) expect(screen.queryByRole('button', { name })).not.toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Playlist' })).not.toBeInTheDocument();
  });

  it('guests see the song of the music app but not its playlist', async () => {
    hub.playApp({ playlist: [], current: null });
    const user = userEvent.setup();
    await mount();
    await user.click(screen.getByRole('button', { name: 'Just look around' }));
    await user.click(await screen.findByRole('button', { name: /^Music/ }));
    expect(screen.getAllByText(/Playing · Test Music/)[0]).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Playlist' })).not.toBeInTheDocument();
    expect(screen.getByText(/Enter the group PIN to add music/)).toBeInTheDocument();
  });

  it('guests see the PIN prompt in chat and music', async () => {
    const user = userEvent.setup();
    await mount();
    await user.click(screen.getByRole('button', { name: 'Just look around' }));
    await user.click(await screen.findByRole('button', { name: /^Chat/ }));
    expect(screen.getByRole('heading', { name: 'Enter the PIN' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /^Music/ }));
    expect(screen.getByText(/Enter the group PIN to add music/)).toBeInTheDocument();
  });

  it('shows a banner when the voice server is offline', async () => {
    hub.state = { ...hub.state, hub: { ...hub.state.hub, online: false } };
    await mount();
    expect(await screen.findByText('Voice server offline')).toBeInTheDocument();
  });

  it('lays out channels, members and the player bar side by side on a wide screen', async () => {
    (window as unknown as { desktop?: boolean }).desktop = true;
    hub.nowPlaying();
    const user = userEvent.setup();
    await mount();
    await user.type(screen.getByLabelText('Rider name'), 'Mina');
    await user.type(screen.getByLabelText('Group PIN'), '1234');
    await user.click(screen.getByRole('button', { name: 'Join' }));
    expect(await screen.findByRole('navigation', { name: 'Channels' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Riders' })).toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'Up next' })).toBeInTheDocument();
    expect(screen.getAllByText('Powder Day').length).toBeGreaterThan(0);
    await user.click(screen.getByRole('button', { name: /^Chat/ }));
    expect(screen.getByRole('log', { name: 'Chat' })).toBeInTheDocument();
  });
});

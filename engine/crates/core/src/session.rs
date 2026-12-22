//! Keeps the connection to the voice server alive.

use std::sync::Arc;
use std::time::{Duration, Instant};

use tokio::sync::{Notify, mpsc, watch};
use wifivc_common::model::RangeChange;
use wifivc_common::text::html_to_text;
use wifivc_hub::marker;
use wifivc_mumble::{
    Client, ConnectError, ConnectOptions, DisconnectReason, Event, Handler, IncomingVoice,
    RejectKind, User,
};

use crate::names;
use crate::state::Core;
use crate::types::{Link, LinkProblem, Notice, ServerProfile};

const BACKOFF_S: [u64; 5] = [1, 2, 4, 8, 10];
/// Then it rests until the Wi-Fi comes back or the rider wants to try again.
const GIVE_UP_AFTER: Duration = Duration::from_secs(if cfg!(test) { 6 } else { 5 * 60 });
/// After a restart of the app the server may still hold the old login.
const WAIT_FOR_NAME: Duration = Duration::from_secs(20);
const MAX_NAME_TRIES: u32 = 4;

/// The running connection. It ends when this is dropped.
pub struct Session {
    stop: watch::Sender<bool>,
    retry: Arc<Notify>,
}

impl Session {
    pub fn start(core: &Arc<Core>, profile: ServerProfile) -> Self {
        let (stop, stopped) = watch::channel(false);
        let retry = Arc::new(Notify::new());
        let runner = Runner {
            core: core.clone(),
            profile,
            stopped,
            retry: retry.clone(),
            last_channel: None,
        };
        core.runtime.spawn(runner.run());
        Self { stop, retry }
    }

    /// Tries again now, for example because the Wi-Fi is back.
    pub fn retry_now(&self) {
        self.retry.notify_one();
    }
}

impl Drop for Session {
    fn drop(&mut self) {
        self.stop.send_replace(true);
    }
}

/// Passes sound straight on, and events to the task that runs the session.
struct Ears {
    core: Arc<Core>,
    events: mpsc::UnboundedSender<Event>,
}

impl Handler for Ears {
    fn on_event(&self, event: Event) {
        // Fails only while the session is ending.
        let _ = self.events.send(event);
    }

    fn on_voice(&self, voice: IncomingVoice) {
        if self.core.voice.receive(voice) {
            self.core.changed();
        }
    }
}

struct Runner {
    core: Arc<Core>,
    profile: ServerProfile,
    stopped: watch::Receiver<bool>,
    retry: Arc<Notify>,
    /// By name, because numbers may change when the server restarts.
    last_channel: Option<String>,
}

enum Next {
    Stop,
    Failed(LinkProblem),
    Lost,
}

impl Runner {
    async fn run(mut self) {
        let mut tries = 0;
        let mut name_tries = 0;
        let mut was_connected = false;
        let started = Instant::now();
        let mut trying_since = started;
        let problem = loop {
            if *self.stopped.borrow() {
                break None;
            }
            self.core.set_link(Link::Connecting);
            let (sender, events) = mpsc::unbounded_channel();
            let delay = match self.connect(name_tries, sender).await {
                Ok(client) => {
                    (tries, name_tries) = (0, 0);
                    self.enter(&client, was_connected);
                    was_connected = true;
                    let next = self.follow(&client, events).await;
                    self.leave();
                    trying_since = Instant::now();
                    match next {
                        Next::Stop => break None,
                        Next::Failed(problem) => break Some(problem),
                        Next::Lost => self.core.notify(Notice::ConnectionLost),
                    }
                    Duration::from_secs(BACKOFF_S[0])
                }
                Err(ConnectError::CertificateChanged { seen }) => {
                    break Some(LinkProblem::CertificateChanged { seen });
                }
                Err(ConnectError::Rejected { kind, reason }) => match kind {
                    RejectKind::WrongPassword => break Some(LinkProblem::WrongPassword),
                    RejectKind::InvalidUsername => break Some(LinkProblem::NameRefused),
                    RejectKind::WrongVersion => break Some(LinkProblem::Refused { reason }),
                    RejectKind::UsernameInUse if was_connected => {
                        // My own old login. Take a number and go on at once.
                        name_tries = (name_tries + 1) % (MAX_NAME_TRIES + 1);
                        Duration::ZERO
                    }
                    RejectKind::UsernameInUse if started.elapsed() > WAIT_FOR_NAME => {
                        break Some(LinkProblem::NameInUse);
                    }
                    _ => Duration::from_secs(2),
                },
                Err(e) => {
                    tracing::info!("no connection: {e}");
                    let delay = BACKOFF_S[tries.min(BACKOFF_S.len() - 1)];
                    tries += 1;
                    Duration::from_secs(delay)
                }
            };
            if !delay.is_zero() {
                let rest = trying_since.elapsed() >= GIVE_UP_AFTER;
                self.core.set_link(if rest {
                    tracing::info!("no answer for too long, waiting for the Wi-Fi or the rider");
                    Link::Failed {
                        problem: LinkProblem::NoAnswer,
                    }
                } else {
                    Link::Waiting
                });
                tokio::select! {
                    () = tokio::time::sleep(delay), if !rest => {}
                    // The voice server of a router that starts up is a little later than its Wi-Fi.
                    () = self.retry.notified() => {
                        tries = 0;
                        trying_since = Instant::now();
                    }
                    _ = self.stopped.wait_for(|s| *s) => break None,
                }
            }
        };
        match problem {
            Some(problem) => {
                tracing::warn!("stopped trying: {problem:?}");
                self.core.set_link(Link::Failed { problem });
            }
            None => self.core.set_link(Link::Offline),
        }
    }

    async fn connect(
        &mut self,
        name_tries: u32,
        events: mpsc::UnboundedSender<Event>,
    ) -> Result<Arc<Client>, ConnectError> {
        let pinned = self.core.fingerprint.lock().clone();
        let options = ConnectOptions {
            host: self.profile.host.clone(),
            port: self.profile.port,
            username: names::attempt(&self.profile.name, name_tries),
            password: self.profile.password.clone(),
            tokens: self.profile.admin_password.iter().cloned().collect(),
            identity: self.core.identity.clone(),
            pinned_fingerprint: pinned.or_else(|| self.profile.fingerprint.clone()),
            force_tcp: false,
        };
        let ears = Arc::new(Ears {
            core: self.core.clone(),
            events,
        });
        tokio::select! {
            result = Client::connect(options, ears) => result.map(Arc::new),
            _ = self.stopped.wait_for(|s| *s) => {
                Err(ConnectError::Unreachable("cancelled".into()))
            }
        }
    }

    fn enter(&mut self, client: &Arc<Client>, again: bool) {
        let core = &self.core;
        let fingerprint = client.fingerprint().to_string();
        let known = core.fingerprint.lock().replace(fingerprint.clone());
        if known.is_none() && self.profile.fingerprint.is_none() {
            core.notify(Notice::NewServer { fingerprint });
        }
        core.voice.set_client(Some(client.clone()));
        for user in client.model().users.into_values() {
            if user.session != client.session() {
                self.user_joined(client, &user);
            }
        }
        if let Some(name) = &self.last_channel {
            let channel = client.with_model(|m| {
                let found = m.channels.values().find(|c| c.name == *name);
                found.map(|c| c.id)
            });
            if let Some(id) = channel {
                client.join_channel(id);
            }
        }
        core.set_link(Link::Connected);
        self.core.lead_dj();
        core.voice_changed();
        core.notify(if again {
            Notice::Reconnected
        } else {
            Notice::Connected
        });
    }

    fn leave(&self) {
        self.core.voice.set_client(None);
        self.core.lead_dj();
        self.core.voice_changed();
    }

    async fn follow(
        &mut self,
        client: &Arc<Client>,
        mut events: mpsc::UnboundedReceiver<Event>,
    ) -> Next {
        loop {
            let event = tokio::select! {
                event = events.recv() => event,
                _ = self.stopped.wait_for(|s| *s) => return Next::Stop,
            };
            match event {
                Some(Event::Disconnected(reason)) => {
                    return match reason {
                        DisconnectReason::Requested => Next::Stop,
                        DisconnectReason::Kicked(reason) => {
                            Next::Failed(LinkProblem::Kicked { reason })
                        }
                        DisconnectReason::Lost(reason) => {
                            tracing::info!("connection lost: {reason}");
                            Next::Lost
                        }
                    };
                }
                Some(event) => self.handle(client, event),
                None => return Next::Lost,
            }
        }
    }

    fn handle(&mut self, client: &Arc<Client>, event: Event) {
        match event {
            Event::ChannelChanged(_) | Event::ChannelRemoved(_) => self.core.voice_changed(),
            Event::UserJoined(user) => {
                if user.session != client.session() {
                    self.user_joined(client, &user);
                }
                self.core.voice_changed();
            }
            Event::UserChanged { before, after } => {
                if after.session == client.session() && before.channel_id != after.channel_id {
                    self.last_channel = client.with_model(|m| {
                        let channel = m.channels.get(&after.channel_id);
                        channel.map(|c| c.name.clone())
                    });
                    self.core.lead_dj();
                }
                self.core.voice_changed();
            }
            Event::UserLeft { user, kicked, .. } => {
                self.core.voice.forget(user.session);
                self.user_left(client, &user, kicked);
                self.core.voice_changed();
            }
            Event::Text {
                from: Some(user),
                private,
                html,
                ..
            } => self.text(client, &user, private, &html),
            Event::Text {
                from: None, html, ..
            } => {
                tracing::info!("the server says: {}", html_to_text(&html));
            }
            Event::Denied(reason) => self.core.notify(Notice::Denied { reason }),
            Event::Disconnected(_) => {}
        }
    }

    fn user_joined(&self, client: &Arc<Client>, user: &User) {
        let core = &self.core;
        let name = names::display(&user.name);
        if names::is_dj(name) {
            core.voice.set_music(user.session);
            core.apply_gain(user.session, name);
            return;
        }
        core.apply_gain(user.session, name);
        let back = core.riders.lock().joined(name, Instant::now());
        if let Some(change) = back {
            self.tell(name, change);
        }
        if let Some(host) = core.host() {
            host.announce_to(client, user.session);
        }
    }

    fn user_left(&self, client: &Arc<Client>, user: &User, kicked: bool) {
        let name = names::display(&user.name);
        if let Some(host) = self.core.host()
            && name == names::display(&self.profile.name)
        {
            // My old login is gone, so now people see my real name and believe me.
            host.announce_to_all(client);
        }
        let still_here = client.with_model(|m| {
            let mut users = m.users.values();
            users.any(|u| names::display(&u.name) == name)
        });
        if still_here || names::is_dj(name) {
            return;
        }
        let gone = self.core.riders.lock().left(name, kicked, Instant::now());
        if let Some(change) = gone {
            self.tell(name, change);
        }
    }

    fn tell(&self, name: &str, change: RangeChange) {
        self.core.notify(Notice::Rider {
            name: name.into(),
            change,
        });
        if let Some(host) = self.core.host() {
            host.hub().announce_range(name, change);
        }
    }

    fn text(&self, client: &Arc<Client>, user: &User, private: bool, html: &str) {
        let core = &self.core;
        let name = client.with_model(|m| names::shown(m, user).to_string());
        if let Some(marker) = marker::parse_hub(html) {
            // A host speaks for itself, so nobody can announce a hub in the
            // name of somebody who is here.
            if marker.host == name {
                core.hub_announced(marker);
            } else {
                tracing::warn!("ignored a hub that came from somebody else");
            }
            return;
        }
        if marker::is_goodbye(html) {
            return core.riders.lock().goodbye(&name);
        }
        let text = html_to_text(html);
        if text.eq_ignore_ascii_case(marker::ASK) {
            if let Some(host) = core.host() {
                host.announce_to(client, user.session);
            }
        } else if !private {
            core.chat_received(&name, &text);
        } else if !text.is_empty() {
            core.notify(Notice::PrivateText { name, text });
        }
    }
}

#[cfg(test)]
mod tests {
    use parking_lot::Mutex;
    use wifivc_common::model::{ChatMessage, PlayerAction};
    use wifivc_mumble::Identity;

    use super::*;
    use crate::types::{Listener, RoomState};

    #[derive(Default)]
    struct Links(Mutex<Vec<Link>>);

    impl Listener for Links {
        fn on_state(&self, state: RoomState) {
            let mut links = self.0.lock();
            if links.last() != Some(&state.link) {
                links.push(state.link);
            }
        }
        fn on_notice(&self, _: Notice) {}
        fn on_chat(&self, _: ChatMessage) {}
        fn on_chat_removed(&self, _: u64) {}
        fn open_song(&self, _: String) -> i32 {
            -1
        }
        fn ask_app(&self, _: PlayerAction) {}
    }

    const RESTS: Link = Link::Failed {
        problem: LinkProblem::NoAnswer,
    };

    async fn until(links: &Links, wanted: impl Fn(&[Link]) -> bool) {
        let wait = async {
            while !wanted(&links.0.lock()) {
                tokio::time::sleep(Duration::from_millis(20)).await;
            }
        };
        let done = tokio::time::timeout(Duration::from_secs(20), wait).await;
        assert!(done.is_ok(), "only {:?}", links.0.lock());
    }

    #[tokio::test(flavor = "multi_thread")]
    async fn it_gives_up_and_goes_on_when_the_wifi_is_back() {
        // Nobody listens on this port, because its owner is gone.
        let port = std::net::TcpListener::bind("127.0.0.1:0")
            .and_then(|l| l.local_addr())
            .unwrap()
            .port();
        let folder = tempfile::tempdir().unwrap();
        let links = Arc::new(Links::default());
        let core = Core::new(
            tokio::runtime::Handle::current(),
            links.clone(),
            folder.path().into(),
            Identity::generate().unwrap(),
        );
        let profile = ServerProfile {
            host: "127.0.0.1".into(),
            port,
            name: "Mina".into(),
            password: String::new(),
            admin_password: None,
            fingerprint: None,
        };
        let session = Session::start(&core, profile);
        until(&links, |l| l.last() == Some(&RESTS)).await;
        assert!(links.0.lock().contains(&Link::Waiting), "it tried first");

        // It rests for real, and the Wi-Fi wakes it up for another round.
        tokio::time::sleep(Duration::from_secs(2)).await;
        assert_eq!(links.0.lock().last(), Some(&RESTS));
        let before = links.0.lock().len();
        session.retry_now();
        until(&links, |l| l[before..].contains(&Link::Waiting)).await;
        until(&links, |l| l.last() == Some(&RESTS)).await;
        drop(session);
        until(&links, |l| l.last() == Some(&Link::Offline)).await;
    }
}

//! The live connection: events, signs of life and sound.

use std::sync::Arc;
use std::time::{Duration, Instant};

use axum::extract::ws::{CloseFrame, Message, WebSocket};
use tokio::sync::broadcast::Receiver;
use tokio::sync::broadcast::error::RecvError;
use tokio::time::timeout;
use wifivc_common::model::{
    BUS_MUSIC, BUS_VOICE, CLOSE_UNAUTHORIZED, ClientEvent, Role, ServerEvent, You,
};

use crate::sessions::Bucket;
use crate::shared::{Live, Shared, Sound};

/// Larger than any message a client has to send.
pub const MAX_MESSAGE: usize = 4096;
const HELLO_WITHIN: Duration = Duration::from_secs(5);
/// Clients send something every five seconds.
const SILENT_FOR: Duration = Duration::from_secs(20);
/// A link that cannot take a message for this long is dead.
const SEND_WITHIN: Duration = Duration::from_secs(10);

struct Connection {
    socket: WebSocket,
    shared: Arc<Shared>,
    token: String,
    you: You,
    /// Open while this browser plays sound.
    sound: Option<Receiver<Sound>>,
    voice: bool,
    music: bool,
    /// Slows down floods of messages.
    messages: Bucket,
}

/// Why a connection ends.
struct Ended;

pub async fn serve(socket: WebSocket, shared: Arc<Shared>) {
    tokio::select! {
        () = talk(socket, shared.clone()) => {}
        () = shared.closed() => {}
    }
}

async fn talk(mut socket: WebSocket, shared: Arc<Shared>) {
    let hello = timeout(HELLO_WITHIN, socket.recv()).await;
    let token = match hello {
        Ok(Some(Ok(Message::Text(text)))) => match serde_json::from_str(&text) {
            Ok(ClientEvent::Hello { token }) => token,
            _ => return,
        },
        _ => return,
    };
    // Subscribe first, so that no event falls between the state and the rest.
    let mut live = shared.live.subscribe();
    let Ok(you) = shared.attach(&token) else {
        return refuse(socket).await;
    };
    let mut connection = Connection {
        socket,
        shared,
        token,
        you,
        sound: None,
        voice: false,
        music: false,
        messages: Bucket::new(30.0, 3.0, Instant::now()),
    };
    let _ = connection.run(&mut live).await;
    connection
        .shared
        .detach(&connection.token, connection.sound.is_some());
}

async fn refuse(mut socket: WebSocket) {
    let frame = CloseFrame {
        code: CLOSE_UNAUTHORIZED,
        reason: "unauthorized".into(),
    };
    let _ = socket.send(Message::Close(Some(frame))).await;
}

impl Connection {
    async fn run(&mut self, live: &mut Receiver<Live>) -> Result<(), Ended> {
        self.send_state().await?;
        let silence = tokio::time::sleep(SILENT_FOR);
        tokio::pin!(silence);
        loop {
            tokio::select! {
                event = live.recv() => match event {
                    Ok(Live::State) => self.send_state().await?,
                    Ok(Live::Event { json, for_guests }) => {
                        let is_member = self.you.role >= Role::Member;
                        if let Some(json) = if is_member { Some(json) } else { for_guests } {
                            self.send(Message::Text(json)).await?;
                        }
                    }
                    Ok(Live::Closed(token)) => {
                        if token == self.token {
                            let reason = "unauthorized".into();
                            let frame = CloseFrame { code: CLOSE_UNAUTHORIZED, reason };
                            self.send(Message::Close(Some(frame))).await?;
                            return Err(Ended);
                        }
                    }
                    // This client was too slow. A fresh state repairs it, unless
                    // the end of the session was among the lost events.
                    Err(RecvError::Lagged(_)) => {
                        self.check_session()?;
                        self.send_state().await?;
                    }
                    Err(RecvError::Closed) => return Err(Ended),
                },
                sound = next_sound(&mut self.sound) => {
                    let wanted = match sound.bus {
                        BUS_VOICE => self.voice,
                        BUS_MUSIC => self.music,
                        _ => false,
                    };
                    if wanted {
                        self.send(Message::Binary(sound.frame)).await?;
                    }
                }
                message = self.socket.recv() => {
                    silence.as_mut().reset(tokio::time::Instant::now() + SILENT_FOR);
                    self.check_session()?;
                    if !self.messages.take(Instant::now()) {
                        return Err(Ended);
                    }
                    match message {
                        Some(Ok(Message::Text(text))) => self.handle(&text).await?,
                        Some(Ok(Message::Ping(_) | Message::Pong(_))) => {}
                        _ => return Err(Ended),
                    }
                }
                () = &mut silence => return Err(Ended),
            }
        }
    }

    async fn handle(&mut self, text: &str) -> Result<(), Ended> {
        match serde_json::from_str(text) {
            Ok(ClientEvent::Ping) => self.send_event(&ServerEvent::Pong).await,
            Ok(ClientEvent::Listen { voice, music }) => self.listen(voice, music).await,
            Ok(ClientEvent::Hello { .. }) | Err(_) => Err(Ended),
        }
    }

    /// Also notes that this person is alive.
    fn check_session(&self) -> Result<(), Ended> {
        self.shared.who(&self.token).map(|_| ()).map_err(|_| Ended)
    }

    async fn listen(&mut self, voice: bool, music: bool) -> Result<(), Ended> {
        let on = voice || music;
        if on != self.sound.is_some() {
            if let Err(refused) = self.shared.set_listening(&self.token, on) {
                return self
                    .send_event(&ServerEvent::ListenRefused { code: refused.0 })
                    .await;
            }
            self.sound = on.then(|| self.shared.sound.subscribe());
        }
        (self.voice, self.music) = (voice, music);
        Ok(())
    }

    async fn send_state(&mut self) -> Result<(), Ended> {
        let state = Box::new(self.shared.state(self.you.clone()));
        self.send_event(&ServerEvent::State { state }).await
    }

    async fn send_event(&mut self, event: &ServerEvent) -> Result<(), Ended> {
        let json = serde_json::to_string(event).map_err(|_| Ended)?;
        self.send(Message::Text(json.into())).await
    }

    async fn send(&mut self, message: Message) -> Result<(), Ended> {
        match timeout(SEND_WITHIN, self.socket.send(message)).await {
            Ok(Ok(())) => Ok(()),
            _ => Err(Ended),
        }
    }
}

/// Waits forever while the browser does not listen.
async fn next_sound(sound: &mut Option<Receiver<Sound>>) -> Sound {
    while let Some(receiver) = sound {
        match receiver.recv().await {
            Ok(frame) => return frame,
            // Old sound is worthless: continue with the newest.
            Err(RecvError::Lagged(_)) => *receiver = receiver.resubscribe(),
            Err(RecvError::Closed) => break,
        }
    }
    std::future::pending().await
}

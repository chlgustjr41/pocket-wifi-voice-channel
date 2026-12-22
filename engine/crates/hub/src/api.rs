//! The REST routes. Each one checks the role first.

use std::net::SocketAddr;
use std::sync::Arc;

use axum::body::Body;
use axum::extract::{
    ConnectInfo, DefaultBodyLimit, FromRequest, FromRequestParts, Multipart, Path, Query, Request,
    State, WebSocketUpgrade,
};
use axum::http::request::Parts;
use axum::http::{HeaderName, HeaderValue, StatusCode, header};
use axum::middleware::{self, Next};
use axum::response::{IntoResponse, Response};
use axum::routing::{delete, get, post};
use axum::{Json, Router};
use serde::Deserialize;
use serde::de::DeserializeOwned;
use tokio_util::io::ReaderStream;
use wifivc_common::model::*;

use crate::sessions::Action;
use crate::shared::{Failure, Shared};
use crate::{assets, live, upload};

const MAX_JSON: usize = 16 * 1024;
/// Scripts and styles only from here, no frames, and forms only to the router.
const POLICY: &str = "default-src 'self'; connect-src 'self' ws:; img-src 'self' data:; \
    style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; \
    form-action 'self'";

type Hub = State<Arc<Shared>>;
type Done = Result<StatusCode, Failure>;

pub fn router(shared: Arc<Shared>) -> Router {
    Router::new()
        // The router asks this before it sends anybody here. Its script (`router/portal`)
        // stays on the router when the app is updated, so this address must not change.
        .route("/api/hub", get(router_check))
        .route("/api/identity", get(identity))
        .route("/api/session", post(open_session))
        .route("/api/state", get(state))
        .route("/api/voice-server", get(voice_server))
        .route("/api/chat", get(chat).post(send_chat))
        .route("/api/library", get(library))
        .route("/api/queue", get(queue).post(add_to_queue))
        .route("/api/queue/{id}", delete(remove_from_queue))
        .route("/api/queue/move", post(move_in_queue))
        .route("/api/player/vote-skip", post(vote_skip))
        .route("/api/player/{action}", post(player))
        .route("/api/telemetry", post(telemetry))
        .route("/api/goodbye", post(goodbye))
        .route("/api/admin/kick", post(kick))
        .route("/api/app.apk", get(app_file))
        .layer(DefaultBodyLimit::max(MAX_JSON))
        // The upload counts its own bytes.
        .route(
            "/api/upload",
            post(upload_song).layer(DefaultBodyLimit::disable()),
        )
        .route("/ws", get(connect))
        .fallback(get(assets::serve))
        .layer(middleware::from_fn_with_state(shared.clone(), guard))
        .with_state(shared)
}

/// Limits the number of requests and adds safety headers to every answer.
async fn guard(
    State(shared): Hub,
    ConnectInfo(from): ConnectInfo<SocketAddr>,
    request: Request,
    next: Next,
) -> Response {
    let is_api = request.uri().path().starts_with("/api/");
    let mut response = if shared.may_request(from.ip()) {
        tokio::select! {
            response = next.run(request) => response,
            () = shared.closed() => StatusCode::SERVICE_UNAVAILABLE.into_response(),
        }
    } else {
        Failure(ErrorCode::RateLimited).into_response()
    };
    let mut set = |name: HeaderName, value: &'static str| {
        response
            .headers_mut()
            .insert(name, HeaderValue::from_static(value));
    };
    set(header::CONTENT_SECURITY_POLICY, POLICY);
    set(header::X_CONTENT_TYPE_OPTIONS, "nosniff");
    set(header::REFERRER_POLICY, "no-referrer");
    if is_api {
        set(header::CACHE_CONTROL, "no-store");
    }
    response
}

/// The person behind a request, taken from the `Authorization` header.
struct Caller {
    you: You,
    token: String,
}

impl Caller {
    fn needs(&self, role: Role) -> Result<&You, Failure> {
        if self.you.role >= role {
            Ok(&self.you)
        } else {
            Err(Failure(ErrorCode::Forbidden))
        }
    }
}

impl FromRequestParts<Arc<Shared>> for Caller {
    type Rejection = Failure;

    async fn from_request_parts(parts: &mut Parts, hub: &Arc<Shared>) -> Result<Self, Failure> {
        let token = parts
            .headers
            .get(header::AUTHORIZATION)
            .and_then(|value| value.to_str().ok()?.strip_prefix("Bearer "))
            .ok_or(Failure(ErrorCode::Unauthorized))?;
        Ok(Self {
            you: hub.who(token)?,
            token: token.into(),
        })
    }
}

/// A JSON body, with our own error format.
struct Input<T>(T);

impl<T: DeserializeOwned> FromRequest<Arc<Shared>> for Input<T> {
    type Rejection = Failure;

    async fn from_request(request: Request, hub: &Arc<Shared>) -> Result<Self, Failure> {
        match Json::from_request(request, hub).await {
            Ok(Json(value)) => Ok(Self(value)),
            Err(e) if e.status() == StatusCode::PAYLOAD_TOO_LARGE => {
                Err(Failure(ErrorCode::TooLarge))
            }
            Err(_) => Err(Failure(ErrorCode::BadRequest)),
        }
    }
}

impl IntoResponse for Failure {
    fn into_response(self) -> Response {
        use ErrorCode::*;
        let (status, message) = match self.0 {
            BadRequest => (StatusCode::BAD_REQUEST, "The request is not valid."),
            Unauthorized => (StatusCode::UNAUTHORIZED, "Start a new session."),
            Forbidden => (StatusCode::FORBIDDEN, "Your role may not do this."),
            NotFound => (StatusCode::NOT_FOUND, "There is no such thing."),
            WrongPin => (StatusCode::FORBIDDEN, "The PIN is wrong."),
            NameTaken => (StatusCode::CONFLICT, "Somebody else uses this name."),
            Removed => (StatusCode::FORBIDDEN, "The host removed you."),
            Blocked => (
                StatusCode::TOO_MANY_REQUESTS,
                "Too many wrong PINs. Wait a minute.",
            ),
            RateLimited => (
                StatusCode::TOO_MANY_REQUESTS,
                "Too many requests. Wait a moment.",
            ),
            TooLarge => (StatusCode::PAYLOAD_TOO_LARGE, "This is too large."),
            NotAudio => (
                StatusCode::UNSUPPORTED_MEDIA_TYPE,
                "This is not a music file.",
            ),
            StorageFull => (StatusCode::INSUFFICIENT_STORAGE, "There is no room left."),
            QueueFull => (StatusCode::CONFLICT, "The queue is full."),
            Offline => (
                StatusCode::SERVICE_UNAVAILABLE,
                "The voice server is not connected.",
            ),
            Internal => (StatusCode::INTERNAL_SERVER_ERROR, "Something went wrong."),
        };
        (
            status,
            Json(ApiError {
                code: self.0,
                message: message.into(),
            }),
        )
            .into_response()
    }
}

#[derive(Deserialize)]
struct Challenge {
    nonce: String,
}

async fn identity(
    State(hub): Hub,
    Query(challenge): Query<Challenge>,
) -> Result<Json<HubIdentity>, Failure> {
    Ok(Json(hub.identity(&challenge.nonce)?))
}

/// "open": this host asks for no PIN, so the page of the router shows the voice password.
async fn router_check(State(hub): Hub) -> &'static str {
    if hub.needs_pin() { "on" } else { "open" }
}

async fn open_session(
    State(hub): Hub,
    ConnectInfo(from): ConnectInfo<SocketAddr>,
    Input(request): Input<SessionRequest>,
) -> Result<Json<SessionResponse>, Failure> {
    hub.open_session(&request, from.ip()).map(Json)
}

async fn state(State(hub): Hub, caller: Result<Caller, Failure>) -> Json<HubState> {
    let nobody = || You {
        id: String::new(),
        name: String::new(),
        role: Role::Guest,
    };
    Json(hub.state(caller.map_or_else(|_| nobody(), |c| c.you)))
}

async fn voice_server(State(hub): Hub, caller: Caller) -> Result<Json<VoiceServer>, Failure> {
    caller.needs(Role::Member)?;
    Ok(Json(hub.voice_server()))
}

#[derive(Deserialize)]
struct ChatQuery {
    before: Option<u64>,
    limit: Option<usize>,
}

async fn chat(
    State(hub): Hub,
    caller: Caller,
    Query(query): Query<ChatQuery>,
) -> Result<Json<ChatPage>, Failure> {
    caller.needs(Role::Member)?;
    Ok(Json(hub.chat_page(query.before, query.limit.unwrap_or(50))))
}

async fn send_chat(State(hub): Hub, caller: Caller, Input(chat): Input<ChatRequest>) -> Done {
    let you = caller.needs(Role::Member)?;
    hub.limit(&caller.token, Action::Chat)?;
    hub.send_chat(you, &chat.text)?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize)]
struct LibraryQuery {
    #[serde(default)]
    query: String,
    #[serde(default)]
    page: u32,
}

async fn library(
    State(hub): Hub,
    caller: Caller,
    Query(search): Query<LibraryQuery>,
) -> Result<Json<LibraryPage>, Failure> {
    caller.needs(Role::Member)?;
    tokio::task::spawn_blocking(move || hub.library.search(&search.query, search.page))
        .await
        .map(Json)
        .map_err(|_| Failure(ErrorCode::Internal))
}

async fn queue(State(hub): Hub) -> Json<Vec<QueueItem>> {
    Json(hub.queue())
}

async fn add_to_queue(
    State(hub): Hub,
    caller: Caller,
    Input(add): Input<AddToQueue>,
) -> Result<Json<QueueItem>, Failure> {
    hub.add_to_queue(caller.needs(Role::Member)?, &add.track_id)
        .map(Json)
}

async fn remove_from_queue(State(hub): Hub, caller: Caller, Path(id): Path<u64>) -> Done {
    hub.remove_from_queue(caller.needs(Role::Member)?, id)?;
    Ok(StatusCode::NO_CONTENT)
}

async fn move_in_queue(State(hub): Hub, caller: Caller, Input(change): Input<MoveInQueue>) -> Done {
    caller.needs(Role::Host)?;
    hub.move_in_queue(&change)?;
    Ok(StatusCode::NO_CONTENT)
}

async fn vote_skip(State(hub): Hub, caller: Caller) -> Done {
    caller.needs(Role::Member)?;
    hub.vote_skip(&caller.token);
    Ok(StatusCode::NO_CONTENT)
}

async fn player(
    State(hub): Hub,
    caller: Caller,
    Path(action): Path<String>,
    command: Option<Json<PlayerCommand>>,
) -> Done {
    let you = caller.needs(Role::Member)?;
    let command = command.map(|Json(c)| c).unwrap_or_default();
    hub.player(you, PlayerAction::parse(&action, command).map_err(Failure)?)?;
    Ok(StatusCode::NO_CONTENT)
}

async fn telemetry(State(hub): Hub, caller: Caller, Input(data): Input<Telemetry>) -> Done {
    caller.needs(Role::Member)?;
    hub.set_telemetry(&caller.token, data);
    Ok(StatusCode::NO_CONTENT)
}

async fn goodbye(State(hub): Hub, caller: Caller) -> Done {
    hub.goodbye(&caller.token);
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Kick {
    member_id: String,
}

async fn kick(State(hub): Hub, caller: Caller, Input(kick): Input<Kick>) -> Done {
    caller.needs(Role::Host)?;
    hub.kick(&kick.member_id)?;
    Ok(StatusCode::NO_CONTENT)
}

async fn upload_song(
    State(hub): Hub,
    caller: Caller,
    form: Multipart,
) -> Result<Json<Track>, Failure> {
    caller.needs(Role::Member)?;
    hub.limit(&caller.token, Action::Upload)?;
    upload::receive(hub, form).await.map(Json)
}

/// The app file that is installed on the host phone, never an uploaded one.
async fn app_file(State(hub): Hub, caller: Caller) -> Result<Response, Failure> {
    caller.needs(Role::Member)?;
    let path = hub.app_file.as_ref().ok_or(Failure(ErrorCode::NotFound))?;
    hub.limit(&caller.token, Action::AppDownload)?;
    let gone = |_| Failure(ErrorCode::NotFound);
    let file = tokio::fs::File::open(path).await.map_err(gone)?;
    let size = file.metadata().await.map_err(gone)?.len();
    let name = concat!(
        "attachment; filename=\"WiFiVC-",
        env!("CARGO_PKG_VERSION"),
        ".apk\""
    );
    Ok((
        [
            (
                header::CONTENT_TYPE,
                "application/vnd.android.package-archive".to_string(),
            ),
            (header::CONTENT_LENGTH, size.to_string()),
            (header::CONTENT_DISPOSITION, name.to_string()),
        ],
        Body::from_stream(ReaderStream::with_capacity(file, 64 * 1024)),
    )
        .into_response())
}

async fn connect(State(hub): Hub, upgrade: WebSocketUpgrade) -> Response {
    upgrade
        .max_message_size(live::MAX_MESSAGE)
        .max_frame_size(live::MAX_MESSAGE)
        .on_upgrade(move |socket| live::serve(socket, hub))
}

//! A small client for the Mumble voice protocol (version 1.2.4 and later).
//!
//! It speaks the subset that uMurmur and the official server share: TLS control
//! channel, OCB2-AES128 voice over UDP with a TCP fallback, Opus audio and
//! plain text messages.

mod client;
mod crypt;
mod proto;
mod tls;
mod varint;
mod voice;

pub use client::{
    Channel, Client, ConnectError, ConnectOptions, DisconnectReason, Event, Handler, LinkStats,
    Model, RejectKind, TextTarget, User, frame_bandwidth, max_bitrate_for,
};
pub use tls::Identity;
pub use voice::IncomingVoice;

//! Everything the Android app needs, behind one object: `Engine`.

mod engine;
mod host;
mod log;
mod names;
mod pins;
mod rider;
mod riders;
mod session;
mod signal;
mod state;
mod types;
mod voice;

pub use engine::Engine;
pub use types::*;

uniffi::setup_scaffolding!();

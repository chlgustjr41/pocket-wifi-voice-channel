//! Types and helpers shared by the DJ, the hub and the app core.

pub mod model;
pub mod proof;
pub mod store;
pub mod text;

#[cfg(feature = "uniffi")]
uniffi::setup_scaffolding!();

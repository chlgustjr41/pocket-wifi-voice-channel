//! The PINs that the rider has typed, each for one hub. The id of a hub comes
//! from the key of its phone, so a stranger with the same name gets nothing.

use std::collections::HashMap;
use std::path::PathBuf;

use parking_lot::Mutex;
use wifivc_common::store;

pub struct Pins {
    file: PathBuf,
    by_hub: Mutex<HashMap<String, String>>,
}

impl Pins {
    pub fn load(file: PathBuf) -> Self {
        Self {
            by_hub: Mutex::new(store::load(&file)),
            file,
        }
    }

    pub fn get(&self, hub_id: &str) -> Option<String> {
        self.by_hub.lock().get(hub_id).cloned()
    }

    pub fn set(&self, hub_id: &str, pin: Option<String>) {
        let mut pins = self.by_hub.lock();
        let old = match pin.clone() {
            Some(pin) => pins.insert(hub_id.into(), pin),
            None => pins.remove(hub_id),
        };
        if old != pin
            && let Err(e) = store::save(&self.file, &*pins)
        {
            tracing::warn!("cannot save the PINs: {e}");
        }
    }
}

//! Keeps the last log lines in memory for the diagnostics screen. Nothing in
//! this project logs passwords, PINs or tokens.

use std::collections::VecDeque;
use std::io::Write;
use std::sync::LazyLock;

use parking_lot::Mutex;
use tracing_subscriber::fmt::MakeWriter;

const MAX_LINES: usize = 500;

static LINES: LazyLock<Mutex<VecDeque<String>>> = LazyLock::new(Mutex::default);

struct Collector;

impl Write for Collector {
    /// The formatter writes one whole line at a time.
    fn write(&mut self, bytes: &[u8]) -> std::io::Result<usize> {
        let line = String::from_utf8_lossy(bytes).trim_end().to_string();
        let mut lines = LINES.lock();
        if lines.len() == MAX_LINES {
            lines.pop_front();
        }
        lines.push_back(line);
        Ok(bytes.len())
    }

    fn flush(&mut self) -> std::io::Result<()> {
        Ok(())
    }
}

impl<'a> MakeWriter<'a> for Collector {
    type Writer = Self;

    fn make_writer(&'a self) -> Self {
        Collector
    }
}

pub fn start() {
    let subscriber = tracing_subscriber::fmt()
        .with_writer(Collector)
        .with_ansi(false)
        .with_max_level(tracing::Level::INFO)
        .finish();
    // Fails when a second engine starts in the same process, which is fine.
    let _ = tracing::subscriber::set_global_default(subscriber);
}

pub fn lines() -> Vec<String> {
    LINES.lock().iter().cloned().collect()
}

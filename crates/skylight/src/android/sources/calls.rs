//! Calls, as the apps that make them tell in their notification.

use super::Call;
use crate::bridge::{ask, picture};
use crate::sources::media::art;
use crate::sources::{post, Event};
use serde_json::Value;
use std::sync::atomic::{AtomicU32, Ordering::Relaxed};
use std::sync::Arc;

static SIDE: AtomicU32 = AtomicU32::new(96);

/// `side` is the icon size in pixels.
pub fn start(side: u32) {
    SIDE.store(side, Relaxed);
    ask("calls", "");
}

/// A call with its app, or nothing when it ended.
pub fn told(news: &Value) {
    let call = news["app"].as_str().map(|app| {
        let side = SIDE.load(Relaxed);
        Box::new(Call {
            name: news["name"].as_str().unwrap_or(app).into(),
            icon: picture("icon", app, side).map(|p| Arc::new(art(p, side, true))),
            path: app.into(),
            pids: vec![],
            since: news["since"].as_i64().unwrap_or_else(crate::sources::ai::now),
            ends: news["ends"].as_bool() == Some(true),
        })
    });
    post(Event::Call(call));
}

/// Other programs cannot be seen here.
pub fn running() -> Vec<(u32, String)> {
    vec![]
}

/// The microphone of the phone.
pub struct Mic {
    /// Switched off from here, so it must be switched on again.
    ours: bool,
}

impl Mic {
    pub fn of(_: &str) -> Self {
        Self { ours: false }
    }

    pub fn found(&self) -> bool {
        true
    }

    pub fn muted(&self) -> bool {
        self.ours || ask("mic", "") == "off"
    }

    pub fn mute(&mut self, on: bool) {
        ask("mic", if on { "off" } else { "on" });
        self.ours = on;
    }
}

impl Drop for Mic {
    fn drop(&mut self) {
        // Never leave the microphone off after the call.
        if self.ours {
            ask("mic", "on");
        }
    }
}

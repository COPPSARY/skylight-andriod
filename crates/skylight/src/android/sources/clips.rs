//! Android lets an app read the clipboard only while it has the focus, from
//! version 10 on. So the card reads it when it is opened. Older ones tell at once.

use super::{tell, What};
use crate::bridge::ask;
use std::sync::atomic::{AtomicU32, Ordering::SeqCst};
use std::time::Duration;

pub const LOOKS: Option<Duration> = None;

static TURN: AtomicU32 = AtomicU32::new(0);

pub fn watch(turn: u32) {
    TURN.store(turn, SeqCst);
    ask("clips", "on");
}

pub fn unwatch() {
    ask("clips", "off");
}

/// Reads what is there now, as the card was opened.
pub fn look() {
    ask("clips", "look");
}

/// The text that was copied.
pub fn copied(text: &str) {
    tell(TURN.load(SeqCst), What::Text(text.into()));
}

pub fn put(_: u32, what: &What) {
    if let What::Text(text) = what {
        ask("copy", text);
    }
}

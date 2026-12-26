//! Notifications, which Android passes on once the user gave access to them.
//! Nothing is answered or changed; the phone shows them as before.

use super::{chat, message, picked, Notice, Notices};
use crate::bridge::{ask, picture};
use crate::sources::media::art;
use crate::sources::{post, Event};
use serde_json::Value;
use std::sync::OnceLock;

static MINE: OnceLock<(Notices, u32)> = OnceLock::new();

impl Notices {
    /// `side` is the icon size to decode, in pixels.
    pub fn start(allowed: Vec<String>, side: u32) -> Self {
        let me = Self::default();
        me.allow(allowed);
        let _ = MINE.set((me.clone(), side));
        // Names of the apps with a notification now, to choose from.
        seen(&ask("notices", ""));
        me
    }
}

/// Names of apps that have a notification, one on each line.
pub fn seen(names: &str) {
    let Some((shared, _)) = MINE.get() else { return };
    let mut s = shared.0 .0.lock().unwrap();
    for name in names.lines() {
        if !s.apps.iter().any(|a| a == name) {
            s.apps.push(name.into());
        }
    }
}

/// Whether this app for messages was not met before. It is noted, so that one
/// the user turned off stays off.
fn first(id: &str) -> bool {
    let file = crate::boot::folder("HOME", "").join("chats-met");
    let met = std::fs::read_to_string(&file).unwrap_or_default();
    !met.lines().any(|l| l == id) && std::fs::write(&file, format!("{met}{id}\n")).is_ok()
}

pub fn told(news: &Value) {
    let Some((shared, side)) = MINE.get() else { return };
    let text = |key: &str| news[key].as_str().unwrap_or_default().split_whitespace().collect::<Vec<_>>().join(" ");
    let (id, name, title, body) = (text("app"), text("name"), text("title"), text("body"));
    if name.is_empty() {
        return;
    }
    let wanted = {
        let mut s = shared.0 .0.lock().unwrap();
        s.heard |= chat(&id);
        if !s.apps.contains(&name) {
            s.apps.push(name.clone());
        }
        if news["chat"].as_bool() == Some(true) && !picked(&s.allowed, &name) && first(&id) {
            s.allowed.push(name.clone());
            post(Event::Chat(name.clone()));
        }
        picked(&s.allowed, &name)
    };
    if !wanted || news["quiet"].as_bool() == Some(true) {
        return;
    }
    let icon = picture("icon", &id, *side).map(|p| art(p, *side, true));
    let title = if title.is_empty() { name } else { title };
    let (title, body) = if chat(&id) { message(&[title]).unwrap_or_default() } else { (title, body) };
    post(Event::Notice(Box::new(Notice { id, title, body, icon, round: false })));
}

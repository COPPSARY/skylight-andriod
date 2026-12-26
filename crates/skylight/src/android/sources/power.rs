//! The battery, as Android tells about it.

use super::Reading;
use crate::bridge::ask;
use serde_json::Value;
use std::sync::Mutex;
use windows::core::Result;

static LAST: Mutex<Option<Reading>> = Mutex::new(None);

pub fn told(news: &Value) {
    let percent = news["percent"].as_u64().map(|p| p.min(100) as u8);
    let on = |key: &str| news[key].as_bool().unwrap_or(false);
    *LAST.lock().unwrap() = percent.map(|percent| Reading { percent, plugged: on("plugged"), saver: on("saver") });
}

pub fn read() -> Option<Reading> {
    *LAST.lock().unwrap()
}

/// From now on changes arrive as events.
pub fn start(_: u32) -> Result<()> {
    ask("power", "");
    Ok(())
}

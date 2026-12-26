//! Android tells when a device connects or leaves, and its battery level.

use super::{Battery, Device, Kind, Told};
use crate::sources::{post, Event};
use serde_json::Value;
use std::sync::Mutex;
use std::time::Instant;

static TOLD: Mutex<Option<Told>> = Mutex::new(None);

/// Android starts telling by itself.
pub fn start() {}

pub fn told(news: &Value) {
    let number = |key: &str| news[key].as_i64().unwrap_or(-1) as i32;
    let Some(name) = news["name"].as_str().filter(|n| !n.is_empty()) else { return };
    let (class, on) = (number("class"), news["on"].as_bool().unwrap_or(false));
    let kind = if class < 0 { Kind::Other } else { Kind::classic(class >> 8 & 0x1f, class >> 2 & 0x3f) }.named(name);
    let mut device = Device::new(name.into(), kind, None, on);
    super::here(&device);
    if let Ok(level @ 0..=100) = u8::try_from(number("battery")) {
        // The level alone is no news, it goes to the card that is up.
        device.battery = Battery::of(level);
        return post(Event::Device(device));
    }
    if TOLD.lock().unwrap().get_or_insert_default().news(name, kind, on, Instant::now()) {
        post(Event::Device(device));
    }
}

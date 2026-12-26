//! Apps by their package, with the name and icon Android has for them.

use super::{plain, Browsers, Face};
use crate::bridge;
use crate::sources::media::art;
use std::sync::Arc;

/// Programs of other apps cannot be seen here.
pub fn exe(_: u32) -> Option<String> {
    None
}

pub(super) fn find(id: &str, _: Option<&str>, side: u32) -> Option<Face> {
    let name = Some(bridge::ask("label", id)).filter(|n| !n.is_empty());
    let icon = bridge::picture("icon", id, side).map(|p| Arc::new(art(p, side, true)));
    (name.is_some() || icon.is_some()).then(|| Face { name: name.unwrap_or_else(|| plain(id)), icon })
}

impl Browsers {
    pub fn load() -> Self {
        // Parts of the packages of browsers.
        let known = ["chrome", "firefox", "fennec", "focus", "brave", "emmx", "opera", "vivaldi", "sbrowser", "duckduckgo", "chromium", "kiwibrowser"];
        Self(known.iter().map(|n| (n.to_string(), n.to_string())).collect())
    }
}

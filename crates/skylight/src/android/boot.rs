//! Android starts the island through `bridge.rs`. This only knows its folders.

use std::os::unix::net::UnixListener;
use std::path::PathBuf;

/// One of the app's folders: as `name` says, or in its usual place.
pub fn folder(name: &str, usual: &str) -> PathBuf {
    let set = std::env::var_os(name).map(PathBuf::from).filter(|p| p.is_absolute());
    set.unwrap_or_else(|| PathBuf::from(std::env::var_os("HOME").unwrap_or_default()).join(usual))
}

/// Tools that would report here run on a computer.
pub fn socket() -> Option<UnixListener> {
    None
}

pub fn command(_: &[u8]) -> bool {
    false
}

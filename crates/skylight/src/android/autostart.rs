//! "Start with the phone". Android looks for the file when it has started.

use std::path::PathBuf;

/// There while the user does not want it.
fn off() -> PathBuf {
    crate::boot::folder("HOME", "").join("no-autostart")
}

pub fn enabled() -> bool {
    !off().exists()
}

/// Only called when the user clicks the switch.
pub fn set(on: bool) {
    let _ = if on { std::fs::remove_file(off()) } else { std::fs::write(off(), "") };
}

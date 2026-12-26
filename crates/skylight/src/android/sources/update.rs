//! There are no releases for Android, so nothing is ever installed from here.

use super::Version;
use std::io::{Error, Result};
use std::path::{Path, PathBuf};

pub const SETUP: &str = "skylight-android.apk";

pub fn installed() -> bool {
    false
}

pub fn folder() -> PathBuf {
    crate::boot::folder("XDG_CACHE_HOME", "cache").join("update")
}

pub fn sum(_: &Path) -> Result<String> {
    Err(Error::other("not on Android"))
}

pub fn run(_: &Path, _: Version) -> Result<()> {
    Err(Error::other("not on Android"))
}

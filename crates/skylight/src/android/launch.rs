//! Opens apps, pages of the system's settings and addresses.

use crate::bridge::ask;

/// Parts of the system where something can be done about what is shown.
#[derive(Clone, Copy)]
pub enum Place {
    Power,
    Bluetooth,
    Tasks,
}

pub fn settings(place: Place) {
    ask("place", match place {
        Place::Power => "power",
        Place::Bluetooth => "bluetooth",
        Place::Tasks => "memory",
    });
}

/// Opens an address in the browser.
pub fn web(address: &str) {
    ask("web", address);
}

/// `id` is the package of an app.
pub fn focus(id: &str) {
    ask("app", id);
}

/// What the last notification of this app leads to, such as one chat.
pub fn chat(id: &str) {
    ask("chat", id);
}

/// Processes of other apps cannot be seen here.
pub fn focus_process(_: &[u32]) {}

pub fn in_front(_: &[u32]) -> bool {
    false
}

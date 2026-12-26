//! Nothing can be dragged out of the island here, as the finger is what
//! scrolls the list. A tap copies it instead.

use crate::sources::clips::What;

pub fn start(_: u32, _: &What) -> bool {
    false
}

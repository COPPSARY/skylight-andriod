//! Android shows no app what is behind it, so glass is clear: the window lets
//! through what is below, without blur.

use super::{post, Event, Pane};
use crate::window::RECT;
use std::cell::Cell;

/// Small opaque BGRA image.
#[derive(Clone, PartialEq)]
pub struct Shot {
    pub pixels: Vec<u8>,
    pub size: (u32, u32),
    /// Pixels on screen it stands for.
    pub real: (u32, u32),
}

/// The system leaves the island out of what it shows it.
pub fn hides() -> bool {
    false
}

pub struct Behind(Pane, Cell<Option<(u32, u32)>>);

impl Behind {
    pub fn start(pane: Pane) -> Self {
        Self(pane, Cell::new(None))
    }

    /// Area to look at in screen pixels, or None to stop.
    pub fn watch(&self, area: Option<RECT>) {
        let real = area.map(|a| ((a.right - a.left).max(1) as u32, (a.bottom - a.top).max(1) as u32));
        if self.1.replace(real) != real {
            if let Some(real) = real {
                post(Event::Behind(self.0, Box::new(Shot { pixels: vec![0; 4], size: (1, 1), real })));
            }
        }
    }
}

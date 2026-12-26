//! The window of the island on Android: one that lies over the apps. It is only
//! as large as what shows, as it takes every touch that lands on it.

use crate::bridge::ask;
use std::cell::Cell;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering::Relaxed};
use std::sync::Mutex;
use windows::core::{Error, Result};

/// Canvas in DIPs, large enough for an open card with the gear beside it. On a
/// phone held upright its ends are off the screen, and there is no gear.
pub const CANVAS: (f32, f32) = (476.0, 400.0);
/// What the narrowest screen has to show: an open card and a little air.
const CARD: f32 = crate::views::EXPANDED_WIDTH + 16.0;
/// Air above the island when it floats. A notch has none.
const TOP: f32 = 8.0;
/// How far an island that may not lie over the status bar still reaches into it,
/// in DIPs. Seen, but not touched there, so most of a closed one stays below.
const REACH: f32 = 10.0;
/// Part of the top that brings a hidden island back, in DIPs.
const CALL: (f32, f32) = (150.0, 12.0);

/// Height in DIPs from the top of the window to the bottom of the screen.
static SPACE: AtomicU32 = AtomicU32::new(640);

/// Tallest an island may get: down to the bottom of the screen, with some air.
pub fn tallest(_: f32) -> f32 {
    (SPACE.load(Relaxed) as f32 - TOP - 24.0).max(220.0)
}

/// The screen as Android tells about it, in pixels.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Display {
    pub size: (i32, i32),
    pub density: f32,
    /// Height of the status bar, or 0 while there is none.
    pub status: i32,
    /// The camera in the middle of the top edge: how wide it is, where its middle
    /// is from the top, and how far down it goes. All 0 without one there.
    pub hole: (i32, i32, i32),
    /// The window may lie over the status bar too.
    pub over: bool,
    pub rate: f32,
    /// The narrowest this phone gets, in dp. One that folds has two screens, and
    /// what is drawn fits both.
    pub narrow: f32,
    /// How large the user wants it, where 1 is usual.
    pub zoom: f32,
}

/// An app is open, and not the home screen.
static COVERED: AtomicBool = AtomicBool::new(false);

pub fn cover(on: bool) {
    COVERED.store(on, Relaxed);
}

static DISPLAY: Mutex<Display> =
    Mutex::new(Display { size: (1080, 2400), density: 2.625, status: 63, hole: (0, 0, 0), over: false, rate: 60.0, narrow: 411.0, zoom: 1.0 });

/// Notes what the screen is like now. True if that is new.
pub fn display(now: Display) -> bool {
    std::mem::replace(&mut *DISPLAY.lock().unwrap(), now) != now
}

fn screen() -> Display {
    *DISPLAY.lock().unwrap()
}

impl Display {
    /// Pixels for one DIP: as many as for everything else on the phone, or fewer
    /// where an open card would not fit.
    fn scale(&self) -> f32 {
        let side = self.size.0.min(self.size.1) as f32;
        let most = side.min(self.narrow * self.density) / CARD;
        (self.density * self.zoom).min(most).max(0.5)
    }

    /// Width of the screen in DIPs, as it is held now.
    fn wide(&self) -> f32 {
        self.size.0 as f32 / self.scale()
    }

    /// Behind a camera housing this wide nothing of the island could be read.
    fn broad(&self) -> bool {
        self.hole.0 as f32 > 72.0 * self.density
    }

    /// The camera to put things beside, where the window lies around it.
    fn camera(&self) -> Option<crate::views::Camera> {
        let dips = |v: i32| v as f32 / self.scale();
        // With some black around the glass, as phones have it too.
        (self.over && self.hole.2 > 0).then(|| crate::views::Camera { width: (dips(self.hole.0) + 14.0).max(44.0), height: dips(self.hole.2) + 4.0 })
    }

    /// Where the window starts, from the top of the screen.
    fn down(&self, notch: bool) -> i32 {
        let px = |v: f32| (v * self.scale()).round() as i32;
        // As high as it goes without being cut off.
        let least = -px(TOP - 2.0);
        match (self.over, notch) {
            (true, false) if self.broad() => self.hole.2 - px(TOP - 3.0),
            (true, true) => 0,
            // In the middle of the camera, so it looks like a part of the island.
            (true, false) if self.hole.1 > 0 => (self.hole.1 - px(TOP + crate::views::PILL / 2.0)).max(least),
            (true, false) => ((self.status - px(crate::views::PILL)) / 2 - px(TOP)).max(least),
            (false, true) => self.status,
            (false, false) => (self.status - px(TOP + REACH)).max(least),
        }
    }
}

/// Pictures a second on a display with this rate, so that each stays equally long.
fn beat(rate: f32) -> f32 {
    let rate = if rate.is_finite() && rate >= 30.0 { rate } else { 60.0 };
    if rate > 100.0 { rate / (rate / 72.0).ceil() } else { rate }
}

/// As in Windows, from which the shared code knows it. In pixels, from the
/// top left of the screen.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct RECT {
    pub left: i32,
    pub top: i32,
    pub right: i32,
    pub bottom: i32,
}

pub struct Windows {
    /// Other systems have a number for the window here.
    pub input: u32,
    pub scale: f32,
    /// Height of the canvas now, in DIPs. Grows only for a tall view.
    pub room: f32,
    /// Hangs from the edge of the screen.
    notch: bool,
    shown: Cell<bool>,
    /// Takes touches. If not, only the part that calls the island does.
    listening: Cell<bool>,
    /// Part that takes touches, in pixels of the window.
    area: Cell<(i32, i32, i32, i32)>,
}

impl Windows {
    pub fn create() -> Result<Self> {
        let screen = screen();
        if screen.size.0 <= 0 || screen.size.1 <= 0 {
            return Err(Error::new("no screen"));
        }
        let me = Self {
            input: 0, scale: screen.scale(), room: CANVAS.1, notch: false,
            shown: Cell::new(true), listening: Cell::new(true), area: Cell::default(),
        };
        me.place()?;
        Ok(me)
    }

    /// Time between two pictures. A display of 120 or 144 Hz gets every second
    /// one: more takes too much of the battery for what it adds.
    pub fn frame(&self) -> std::time::Duration {
        std::time::Duration::from_secs_f32(1.0 / beat(screen().rate))
    }

    /// Whether the gear has room beside an open card.
    pub fn gear_fits(&self) -> bool {
        screen().wide() >= CANVAS.0
    }

    /// How much of the canvas is on the screen, in DIPs.
    pub fn usable(&self) -> f32 {
        (screen().wide() - 8.0).min(CANVAS.0)
    }

    /// Current scale of the screen.
    pub fn real_scale(&self) -> f32 {
        screen().scale()
    }

    /// A floating island covers the camera. One that hangs from the edge goes
    /// around it.
    pub fn camera(&self) -> Option<crate::views::Camera> {
        screen().camera().filter(|_| self.notch)
    }

    /// Whether there is a camera that it could go around.
    pub fn has_camera(&self) -> bool {
        screen().camera().is_some()
    }

    pub fn top(&self) -> f32 {
        if self.notch { 0.0 } else { TOP }
    }

    /// Where the window starts, from the top of the screen in pixels.
    pub fn down(&self) -> i32 {
        screen().down(self.notch)
    }

    /// Changes between floating and hanging from the edge.
    pub fn hang(&mut self, notch: bool) -> Result<()> {
        self.notch = notch;
        self.place()
    }

    /// Part of the canvas in pixels on the screen, `height` in DIPs.
    pub fn on_screen(&self, left: f32, width: f32, height: f32) -> RECT {
        let (x, y) = (self.origin() + self.px(left), self.px(self.top()) + self.down());
        RECT { left: x, top: y, right: x + self.px(width), bottom: y + self.px(height) }
    }

    /// The user lets it know which app is open.
    pub fn hears_apps(&self) -> bool {
        ask("hears", "") == "yes"
    }

    /// An app is open. Always false without the permission to know that.
    pub fn covered(&self, _: RECT) -> bool {
        COVERED.load(Relaxed)
    }

    /// Left end of the canvas on the screen.
    pub fn origin(&self) -> i32 {
        (screen().size.0 - self.px(CANVAS.0)) / 2
    }

    pub fn px(&self, v: f32) -> i32 {
        (v * self.scale).round() as i32
    }

    /// Size of the canvas in pixels, with the air above it.
    pub fn size(&self) -> (u16, u16) {
        (self.px(CANVAS.0) as u16, self.px(self.room + self.top()) as u16)
    }

    /// The window follows with the next picture.
    pub fn place(&self) -> Result<()> {
        SPACE.store(((screen().size.1 - self.down()) as f32 / self.scale) as u32, Relaxed);
        Ok(())
    }

    /// Takes touches over `width` x `height` DIPs starting at canvas x `left`.
    pub fn fit_input(&self, left: f32, width: f32, height: f32, _: bool) -> Result<()> {
        let height = if height > 0.0 { self.px(height) } else { 0 };
        self.area.set((self.px(left), self.px(self.top()), self.px(width.max(0.0)), height));
        Ok(())
    }

    pub fn listen(&self, on: bool) {
        self.listening.set(on);
    }

    /// The part that takes touches: x, y, width and height.
    pub fn area(&self) -> (i32, i32, i32, i32) {
        self.area.get()
    }

    /// What the window covers when nothing of the island shows: a thin strip that
    /// brings it back.
    pub fn strip(&self) -> (i32, i32, i32, i32) {
        let left = self.px((CANVAS.0 - CALL.0) / 2.0);
        // The status bar takes the touches on what lies in it.
        let below = if screen().over || self.notch { 0.0 } else { REACH };
        (left, 0, left + self.px(CALL.0), self.px(self.top() + CALL.1 + below))
    }

    pub fn shown(&self) -> bool {
        self.shown.get()
    }

    /// Android would take away the whole picture.
    pub fn private(&self, _: bool) {}

    pub fn show(&self, show: bool) {
        self.shown.set(show);
    }

    /// True while the user is in the settings.
    pub fn in_front(&self) -> bool {
        ask("front", "") == "yes"
    }
}

/// Text on the clipboard. Android gives it only to an app that has the keyboard.
pub fn clipboard(_: u32) -> Option<String> {
    Some(ask("clipboard", "")).filter(|t| !t.is_empty())
}

pub fn copy(_: u32, text: &str) {
    ask("copy", text);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn phone(size: (i32, i32), density: f32) -> Display {
        let narrow = size.0.min(size.1) as f32 / density;
        Display { size, density, status: (24.0 * density) as i32, hole: (0, 0, 0), over: true, rate: 60.0, narrow, zoom: 1.0 }
    }

    #[test]
    fn a_card_fits_every_screen() {
        for (size, density) in [
            ((320, 480), 1.0), ((480, 800), 1.5), ((720, 1280), 2.0), ((1080, 1920), 3.0), ((1080, 2400), 2.625),
            ((1440, 3200), 4.0), ((1080, 2640), 3.0), ((800, 1280), 1.0), ((1600, 2560), 2.0), ((2208, 1840), 2.5),
        ] {
            let mut d = phone(size, density);
            for zoom in [0.7, 1.0, 1.4] {
                d.zoom = zoom;
                assert!(d.wide() >= CARD - 0.01, "{size:?} {zoom}");
                assert!(d.scale() <= density * zoom + 0.01);
            }
        }
    }

    #[test]
    fn a_fold_keeps_its_scale() {
        let mut d = phone((904, 2316), 2.6);
        let before = d.scale();
        d.size = (1812, 2176);
        assert_eq!(d.scale(), before);
    }

    #[test]
    fn it_stays_on_the_screen() {
        let mut d = phone((1080, 2400), 2.625);
        let top = |d: &Display| d.down(false) as f32 + TOP * d.scale();
        for hole in [0, 20, 40, 70] {
            d.hole = (60, hole, hole * 2);
            assert!(top(&d) >= 0.0, "{hole}");
            assert_eq!(d.camera().is_some(), hole > 0);
        }
        // Clear of a wide one.
        d.hole = (400, 45, 90);
        assert!(top(&d) >= 90.0);
        let camera = d.camera().unwrap();
        assert!(camera.width * d.scale() >= 400.0 && camera.height * d.scale() >= 90.0);
        // Below the status bar there is none.
        d.over = false;
        assert!(d.camera().is_none());
        // Up into the status bar, with enough below it to touch.
        assert!(top(&d) >= 0.0 && top(&d) < d.status as f32);
        assert!(top(&d) + crate::views::PILL * d.scale() - d.status as f32 >= 20.0 * d.scale());
    }

    #[test]
    fn beats_are_even() {
        for (rate, want) in [(60.0, 60.0), (90.0, 90.0), (120.0, 60.0), (144.0, 72.0), (165.0, 55.0), (0.0, 60.0), (24.0, 60.0)] {
            assert_eq!(beat(rate), want);
        }
    }
}

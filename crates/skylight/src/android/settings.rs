//! The settings on Android: a screen of their own, held sideways.

use crate::bridge::ask;
use crate::ui::Ui;
use crate::window::RECT;
use windows::core::Result;
use windows::Foundation::Numerics::Vector2;
use windows::UI::Composition::ContainerVisual;

/// The loop knows the screen by itself.
pub type Proc = ();

pub struct Frame {
    pub size: (u16, u16),
    pub root: ContainerVisual,
    /// Another one takes its place, on the same screen.
    left: std::cell::Cell<bool>,
}

impl Frame {
    pub fn open(ui: &Ui, _: Proc, size: (f32, f32), _: f32, content: &ContainerVisual) -> Result<Self> {
        let px = |v: f32| (v * ui.scale).round();
        let (w, h) = (px(size.0), px(size.1));
        let root = ui.c.CreateContainerVisual()?;
        root.SetSize(Vector2 { x: w, y: h })?;
        root.Children()?.InsertAtTop(content)?;
        let me = Self { size: (w as u16, h as u16), root, left: Default::default() };
        me.front();
        Ok(me)
    }

    pub fn area(&self) -> Option<RECT> {
        None
    }

    pub fn front(&self) {
        ask("settings", "open");
    }

    pub fn leave(&self) {
        self.left.set(true);
    }

    pub fn set_title(&self, _: &str) {}

    /// A phone has none of Ctrl, Alt, Shift and Win.
    pub fn held(&self) -> [bool; 4] {
        [false; 4]
    }
}

impl Drop for Frame {
    fn drop(&mut self) {
        if !self.left.get() {
            ask("settings", "close");
        }
    }
}

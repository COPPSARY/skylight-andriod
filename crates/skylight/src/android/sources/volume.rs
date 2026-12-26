//! The volume for media, and where it comes out.

use crate::bridge::ask;
use windows::core::Result;

pub struct Output {
    pub name: String,
    pub current: bool,
}

pub struct Volume;

impl Volume {
    pub fn new() -> Result<Self> {
        Ok(Self)
    }

    /// Android tells about changes all the time.
    pub fn open(&mut self) {}

    pub fn close(&mut self) {}

    pub fn get(&self) -> f32 {
        ask("volume", "").parse().unwrap_or(0.0)
    }

    pub fn set(&self, to: f32) {
        ask("volume", &to.clamp(0.0, 1.0).to_string());
    }

    /// The one in use, and a way to the others: only the system may switch.
    pub fn outputs(&self) -> Result<Vec<Output>> {
        let now = Output { name: ask("output", ""), current: true };
        Ok(vec![now, Output { name: crate::i18n::tr("Other devices").into(), current: false }])
    }

    pub fn choose(&mut self, output: &Output) -> Result<()> {
        if !output.current {
            ask("output", "choose");
        }
        Ok(())
    }
}

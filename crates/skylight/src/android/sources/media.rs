//! Players with a media session, which Android tells about once the user gave
//! access to the notifications.

use super::{accent, pick, Art, Choice, Command, Player, Track, What, Wishes, GRACE};
use crate::bridge::{self, ask};
use crate::sources::apps::{Browsers, Face, Faces};
use crate::sources::{post, Event};
use serde_json::Value;
use std::sync::mpsc::{channel, RecvTimeoutError, Sender};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use windows::core::{Error, Result};

/// What Android said last, until the thread for media reads it.
static NEWS: Mutex<Option<(Value, Instant)>> = Mutex::new(None);
static TELL: Mutex<Option<Sender<Command>>> = Mutex::new(None);

pub fn told(news: Value) {
    *NEWS.lock().unwrap() = Some((news, Instant::now()));
    if let Some(tell) = TELL.lock().unwrap().as_ref() {
        let _ = tell.send(Command::Sessions);
    }
}

struct Held {
    /// Package of the player.
    id: String,
    browser: bool,
    face: Face,
    title: String,
    artist: String,
    /// Seconds, and where the song was at `at`.
    length: f64,
    position: f64,
    at: Instant,
    seekable: bool,
    /// Changes with the artwork.
    art: String,
    playing: bool,
    stopped: Option<Instant>,
    /// When it last started playing.
    since: Option<Instant>,
}

/// `side` and `icon` are the artwork and app icon sizes to decode, in pixels.
pub fn start(side: u32, icon: u32, favourite: Option<String>) -> Sender<Command> {
    let (send, receive) = channel();
    *TELL.lock().unwrap() = Some(send.clone());
    std::thread::spawn(move || {
        let mut desk = Desk {
            side,
            browsers: Browsers::load(),
            faces: Faces::new(icon),
            held: vec![],
            shown: None,
            wishes: Wishes { favourite, ..Default::default() },
            art: None,
            art_key: String::new(),
        };
        ask("media", "");
        desk.sync();
        desk.report();
        loop {
            // Players fire several events per change, so gather them.
            let mut next = match desk.grace() {
                Some(wait) => match receive.recv_timeout(wait) {
                    Err(RecvTimeoutError::Disconnected) => return,
                    other => other.ok(),
                },
                None => match receive.recv() {
                    Ok(c) => Some(c),
                    Err(_) => return,
                },
            };
            while let Some(command) = next {
                desk.handle(command);
                next = receive.recv_timeout(Duration::from_millis(40)).ok();
            }
            desk.report();
        }
    });
    send
}

/// Every player and the one on show. Lives on the media thread.
struct Desk {
    side: u32,
    browsers: Browsers,
    faces: Faces,
    held: Vec<Held>,
    shown: Option<String>,
    wishes: Wishes,
    art: Option<Arc<Art>>,
    art_key: String,
}

impl Desk {
    /// Follows every player there is now, and only those.
    fn sync(&mut self) {
        let Some((news, at)) = NEWS.lock().unwrap().take() else { return };
        let old = std::mem::take(&mut self.held);
        for one in news.as_array().into_iter().flatten() {
            let text = |key: &str| one[key].as_str().unwrap_or_default().to_string();
            let seconds = |key: &str| one[key].as_f64().unwrap_or(0.0).max(0.0) / 1000.0;
            let id = text("app");
            if id.is_empty() || self.held.iter().any(|h| h.id == id) {
                continue;
            }
            let before = old.iter().find(|h| h.id == id);
            let playing = one["playing"].as_bool().unwrap_or(false);
            let (mut since, mut stopped) = before.map_or((None, None), |b| (b.since, b.stopped));
            if playing != before.is_some_and(|b| b.playing) {
                if playing {
                    // Back within the grace time is still the same run.
                    if stopped.is_none_or(|s: Instant| s.elapsed() > GRACE) {
                        since = Some(at);
                    }
                    stopped = None;
                } else {
                    stopped = Some(at);
                }
            }
            self.held.push(Held {
                browser: self.browsers.has(&id),
                face: self.faces.get(&id, Some(&id)),
                title: text("title"),
                artist: text("artist"),
                length: seconds("length"),
                position: seconds("position"),
                at,
                seekable: one["seekable"].as_bool().unwrap_or(false),
                art: text("art"),
                playing, stopped, since, id,
            });
        }
        if self.wishes.clicked.as_ref().is_some_and(|id| !self.held.iter().any(|h| h.id == *id)) {
            self.wishes.clicked = None;
        }
    }

    fn handle(&mut self, command: Command) {
        match command {
            Command::Sessions | Command::Refresh(_, What::Song | What::State | What::Time) => self.sync(),
            Command::Show(id) => {
                self.wishes.touched = None;
                self.wishes.clicked = Some(id);
            }
            Command::ShowNext => {
                let named: Vec<_> = self.held.iter().filter(|h| !h.title.is_empty()).map(|h| &h.id).collect();
                let at = named.iter().position(|id| Some(*id) == self.shown.as_ref()).map_or(0, |i| i + 1);
                self.wishes.touched = None;
                self.wishes.clicked = named.get(at % named.len().max(1)).map(|id| id.to_string());
            }
            Command::Favour(id) => {
                let same = self.wishes.favourite.as_ref() == Some(&id);
                self.wishes.favourite = (!same).then_some(id);
                self.wishes.fav_ack.user_rev = self.wishes.fav_ack.user_rev.wrapping_add(1);
            }
            Command::SetFavourite(id, seq) => {
                if seq >= self.wishes.fav_ack.set_seq {
                    self.wishes.favourite = id;
                    self.wishes.fav_ack.set_seq = seq;
                }
            }
            Command::ToggleIn(id) => drop(ask("control", &format!("toggle {id}"))),
            command => {
                let Some(id) = self.shown.clone() else { return };
                let what = match command {
                    Command::Next => format!("next {id}"),
                    Command::Previous => format!("previous {id}"),
                    Command::Seek(to) => format!("seek {id} {}", (to * 1000.0) as i64),
                    _ => format!("toggle {id}"),
                };
                ask("control", &what);
                // Pausing from the island must not swap the player away.
                self.wishes.touched = Some((id, Instant::now()));
            }
        }
    }

    /// Time until a player that just stopped counts as stopped.
    fn grace(&self) -> Option<Duration> {
        let left = |h: &Held| GRACE.checked_sub(h.stopped?.elapsed());
        self.held.iter().filter_map(left).min().map(|d| d + Duration::from_millis(10))
    }

    fn report(&mut self) {
        let named: Vec<&Held> = self.held.iter().filter(|h| !h.title.is_empty()).collect();
        let choices: Vec<_> = named
            .iter()
            .map(|h| Choice {
                id: &h.id,
                playing: h.playing || h.stopped.is_some_and(|s| s.elapsed() < GRACE),
                browser: h.browser,
                since: h.since,
            })
            .collect();
        let shown = pick(&choices, &self.wishes, self.shown.as_deref()).map(|i| named[i]);
        self.shown = shown.map(|h| h.id.clone());
        let favourite = self.wishes.favourite.clone();
        if let Some(h) = shown {
            let key = format!("{} {}", h.id, h.art);
            if key != self.art_key {
                self.art = if h.art.is_empty() { None } else { bridge::picture("art", &h.id, self.side) }
                    .map(|p| Arc::new(art(p, self.side, true)));
                self.art_key = key;
            }
        }
        let track = shown.map(|h| Box::new(Track {
            title: h.title.clone(),
            artist: h.artist.clone(),
            app: h.id.clone(),
            playing: h.playing,
            seekable: h.seekable,
            length: h.length,
            position: h.position,
            at: h.at,
            // Titles of web videos are nobody else's business.
            public: !h.browser || favourite.as_ref() == Some(&h.id),
            art: self.art.clone(),
        }));
        let players = named
            .iter()
            .map(|h| Player {
                id: h.id.clone(),
                name: h.face.name.clone(),
                icon: h.face.icon.clone(),
                title: h.title.clone(),
                playing: h.playing,
                shown: self.shown.as_ref() == Some(&h.id),
                favourite: favourite.as_ref() == Some(&h.id),
            })
            .collect();
        post(Event::Media(track, players, favourite, self.wishes.fav_ack));
    }
}

/// Decodes at display size, cropped to a centred square.
pub fn decode(bytes: &[u8], side: u32) -> Result<Art> {
    use image::imageops::FilterType;
    let full = image::load_from_memory(bytes).map_err(Error::new)?;
    let square = full.resize_to_fill(side, side, FilterType::CatmullRom).into_rgba8();
    Ok(art(square.into_raw(), side, false))
}

/// Makes `Art` of square RGBA pixels.
pub fn art(mut pixels: Vec<u8>, side: u32, premultiplied: bool) -> Art {
    for p in pixels.chunks_exact_mut(4) {
        p.swap(0, 2);
        if !premultiplied {
            let a = p[3] as u32;
            for c in &mut p[..3] {
                *c = ((*c as u32 * a + 127) / 255) as u8;
            }
        }
    }
    let accent = accent(&pixels);
    Art { pixels, side, accent }
}

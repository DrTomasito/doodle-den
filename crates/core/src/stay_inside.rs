//! Stay Inside: with it on, a paint stroke (and the eraser's) keeps to the region of the reference layer it starts in
//! (what a colour dropped there would fill), whatever brush paints it, its texture and pressure as
//! they are. The region is the canvas's selection while the stroke is open, set with no undo step
//! and put back as the stroke ends: the selection the session knows of stays as it was, and
//! nothing shows of the region. Off unless the app turns it on, and then nothing here runs.
//!
//! With no reference layer (other than the layer painted on), and the app asking for it, a stroke
//! keeps to a region of what shows instead (see [`walls`]): bare paper and the colour the stroke
//! begins on are let through, every other colour keeps it in, as a picture drawn on one layer has
//! its lines and its colouring together.

use procraft_engine::animation::{self, FrameLook};
use procraft_engine::document::{BlendMode, Document, LayerId, LayerKind};
use procraft_engine::fill::{self, Flood};
use procraft_engine::gaps;
use procraft_engine::geom::Vec2;
use procraft_engine::selection::Mask;

use crate::{CanvasSession, PenSample, State, ToolKind};

/// The threshold a stroke's region is flooded at (0..1): the one a dropped colour fills with until
/// it is slid, so a stroke keeps to what a fill there takes.
const THRESHOLD: f32 = 0.5;

/// A pixel of the reference layer at least this opaque, and dark, is a line's own (see
/// [`on_a_line`]).
const LINE_ALPHA: u8 = 128;

/// A region is kept to only if it holds, somewhere, a square this many pixels a side: a line's own
/// pixels (a light line's, or the soft edge of any) and a speck hold none, and a stroke starting
/// there goes where it will (see [`wide_enough`]).
const LEAST_ACROSS: usize = 8;

/// A pixel a region takes more than this much of counts as inside it (see [`wide_enough`]).
const HALF: u8 = 127;

/// The gaps in its lines a region doesn't go through, as a share of the picture's longer side
/// (see [`gap_for`]): 20 pixels of a picture 2000 long. Lines drawn by hand seldom quite meet, and
/// a pen's line thins to nothing at its ends: without this a shape that looks closed holds no
/// stroke.
const GAP_SHARE: f32 = 0.01;

/// The least and the most [`gap_for`] gives, in pixels.
const GAP_LEAST: u32 = 8;
const GAP_MOST: u32 = 32;

/// A pixel of what shows at least this opaque has a colour of its own a stroke begun on it may
/// go on over (see [`walls`]); fainter is the soft edge of something, taken as the bare paper.
const COLOUR_ALPHA: u8 = 64;

/// A colour whose channels are all at most this (as it is at full strength) is dark: a line's
/// (see [`dark`]).
const DARK: u8 = 64;

/// Stay Inside as a session has it.
#[derive(Default)]
pub(crate) struct StayInside {
    /// On: paint strokes keep to the region they start in.
    on: bool,
    /// The open stroke keeps to a region: what the canvas's selection was before it.
    held: Option<Held>,
    /// The reference layer's pixels as last read.
    source: Option<Source>,
    /// A fill keeps out of the gaps in its lines a stroke does (see [`gap_for`]), closed by the
    /// engine as it pours, whatever the plugins on the fill hook would do.
    fill_gaps: bool,
    /// With no reference layer to keep to, a stroke keeps to a region of what shows.
    on_what_shows: bool,
    /// Each layer seen, as last read for what shows: read back again only once it has changed.
    seen: Vec<Source>,
}

/// What the canvas's selection was before a stroke's region took its place.
struct Held {
    /// The canvas the region was set on (see [`procraft_gpu::Canvas::id`]).
    canvas: u64,
    /// Its coverage, a byte a canvas pixel; none: nothing was selected.
    before: Option<Vec<u8>>,
}

/// The reference layer's pixels (premultiplied RGBA8), kept from one stroke to the next: read back
/// from the GPU only when they have changed.
struct Source {
    /// The canvas, the layer and its pixels' version there as they were read.
    key: (u64, LayerId, u64),
    pixels: Vec<u8>,
}

impl StayInside {
    /// The widest gap in its lines a fill on a `width` x `height` picture doesn't go through, in
    /// pixels: a stroke's (see [`gap_for`]) with fills kept out of gaps, else none (0).
    pub(crate) fn fill_gap(&self, width: u32, height: u32) -> u32 {
        if self.fill_gaps { gap_for(width, height) } else { 0 }
    }

    /// Whether the open stroke keeps to a region: the canvas's selection is the region meanwhile,
    /// and shows nothing.
    pub(crate) fn confines(&self) -> bool {
        self.held.is_some()
    }
}

/// Whether a stroke of `tool` keeps to its region with Stay Inside on: paint, and the eraser too
/// (rubbing out in one shape leaves the colour of the shape beside it), not the smudge.
fn kept_inside(tool: ToolKind) -> bool {
    matches!(tool, ToolKind::Paint | ToolKind::Erase)
}

impl State {
    /// A stroke of `tool` begins on `layer` with `samples` (window pixels), nothing of it drawn
    /// yet: with Stay Inside on, a paint or eraser stroke's region (see [`region_at`]) under its first point,
    /// within what is selected, is the canvas's selection until [`State::stay_inside_end`]. The
    /// stroke goes where it will, as with Stay Inside off, where there is nothing to keep to: no
    /// reference layer shown other than `layer`, a first point off the canvas or on a line, a
    /// plugin's layer, the brush studio's pad.
    pub(crate) fn stay_inside_begin(&mut self, tool: ToolKind, layer: LayerId, samples: &[PenSample]) {
        // (a region left by a stroke before: none, as every end of a stroke gives it up)
        self.stay_inside_end();
        if !self.stay_inside.on || !kept_inside(tool) || self.pad_strokes.is_some() {
            return;
        }
        if self.plugin_layer_kind(layer).is_some() {
            return;
        }
        // kept to the reference layer's regions; with none (other than the layer painted on), to
        // those of what shows, where the app asks for that
        let reference = self.doc.reference().filter(|&r| r != layer);
        if reference.is_some_and(|r| self.doc.unseen(r).is_some()) {
            return;
        }
        if reference.is_none() && !self.stay_inside.on_what_shows {
            return;
        }
        let first = self.to_canvas(samples.get(..1).unwrap_or_default());
        let Some(at) = first.first().map(|s| s.pos) else { return };
        // (the frames are laying a stroke before this one a share at a time: laid at once here, on
        // the thread a stroke begins on, a heavy brush's holds the app, so this stroke goes where
        // it will)
        if self.frames_pace_a_stroke() {
            return;
        }
        // what is queued is laid first: it was drawn in the selection as it is (the selection is
        // read as stamps are laid), and the reference layer's version is that of its pixels only
        // once nothing waits to change them
        self.flush();
        let Some((width, height)) = self.canvas.as_ref().map(|c| c.size()) else { return };
        let Some(seed) = seed_at(at, width, height) else { return };
        let region = match reference {
            Some(reference) => self.region_of_reference(reference, seed),
            None => self.region_of_what_shows(seed, tool),
        };
        let Some(mut region) = region else { return };
        let (Some(canvas), Some(gpu)) = (self.canvas.as_mut(), self.gpu.as_ref()) else { return };
        let before = canvas.selection().map(<[u8]>::to_vec);
        if let Some(selected) = &before {
            keep_within(&mut region.data, selected);
            // (none of it selected: the stroke is left to the selection as it is)
            if region.is_empty() {
                return;
            }
        }
        canvas.set_selection(gpu, Some(&region.data));
        self.stay_inside.held = Some(Held { canvas: canvas.id(), before });
    }

    /// The region a stroke from `seed` keeps to on the reference layer `reference` (see
    /// [`region_at`]), its pixels read back only when they have changed.
    fn region_of_reference(&mut self, reference: LayerId, seed: (u32, u32)) -> Option<Mask> {
        self.stay_inside.seen.clear();
        let (Some(canvas), Some(gpu)) = (self.canvas.as_mut(), self.gpu.as_ref()) else { return None };
        let (width, height) = canvas.size();
        let key = (canvas.id(), reference, canvas.layer_version(reference));
        if self.stay_inside.source.as_ref().is_none_or(|s| s.key != key) {
            // (those kept before go first: each is a canvas's worth of memory)
            self.stay_inside.source = None;
            let pixels = canvas.read_layer(gpu, reference).ok()?;
            self.stay_inside.source = Some(Source { key, pixels });
        }
        let source = self.stay_inside.source.as_ref()?;
        region_at(&source.pixels, width, height, seed)
    }

    /// The region a stroke of `tool` from `seed` keeps to in what shows (see [`walls`]): the layers
    /// seen laid over one another on no background, each read back only when it has changed. The
    /// eraser's isn't taken on under the soft edges it stops at, which are on the layer it rubs
    /// out. None, the stroke going where it will, where nothing is seen, and where what shows
    /// takes more than laying layers over one another: a group, a mask, a clipped layer or a
    /// blend mode other than normal (none of which the kid app makes).
    fn region_of_what_shows(&mut self, seed: (u32, u32), tool: ToolKind) -> Option<Mask> {
        let started = std::time::Instant::now();
        self.stay_inside.source = None;
        let seen = layers_of_what_shows(&self.doc)?;
        let (Some(canvas), Some(gpu)) = (self.canvas.as_mut(), self.gpu.as_ref()) else { return None };
        let (width, height) = canvas.size();
        let keys: Vec<_> = seen.iter().map(|&(l, _)| (canvas.id(), l, canvas.layer_version(l))).collect();
        // (those changed go first: each is a canvas's worth of memory)
        self.stay_inside.seen.retain(|s| keys.contains(&s.key));
        for &key in &keys {
            if !self.stay_inside.seen.iter().any(|s| s.key == key) {
                let pixels = canvas.read_layer(gpu, key.1).ok()?;
                self.stay_inside.seen.push(Source { key, pixels });
            }
        }
        let read = started.elapsed();
        let kept = &self.stay_inside.seen;
        let pixels = |key| kept.iter().find(|s| s.key == key).map(|s| s.pixels.as_slice());
        let walls = match seen.as_slice() {
            [] => return None,
            [(_, opacity)] if *opacity >= 1.0 => walls(pixels(*keys.first()?)?, width, seed)?,
            _ => {
                let mut picture = vec![0u8; width as usize * height as usize * 4];
                for (&key, &(_, opacity)) in keys.iter().zip(&seen) {
                    over(&mut picture, pixels(key)?, opacity);
                }
                walls(&picture, width, seed)?
            }
        };
        let region = region_within(&walls, width, height, seed, tool != ToolKind::Erase);
        // (how long a stroke waits for it to begin: the layers read, then the region worked out)
        log::info!(
            "stay inside on what shows: {} layers seen, read in {} ms, the region worked out in {} ms more",
            keys.len(),
            read.as_millis(),
            (started.elapsed() - read).as_millis()
        );
        region
    }

    /// The stroke that kept to a region is over, however it ended (lifted, dropped, or finished by
    /// what was done next): the canvas's selection is again what it was before the stroke, with no
    /// undo step. Nothing where no stroke keeps to a region.
    pub(crate) fn stay_inside_end(&mut self) {
        let Some(held) = self.stay_inside.held.take() else { return };
        // the stroke's stamps still queued are laid first, inside the region (the selection is read
        // as they are laid): its undo step is made by then, and holds nothing of the selection
        self.flush();
        let (Some(canvas), Some(gpu)) = (self.canvas.as_mut(), self.gpu.as_ref()) else { return };
        // (a canvas made since never had the region)
        if canvas.id() == held.canvas {
            canvas.set_selection(gpu, held.before.as_deref());
        }
    }

    /// Whether the frames, drawn on a thread other than this one, hold back work of a stroke to lay
    /// a share at a time (its paint catching up, or its end laid again): a render here would lay
    /// all of it at once (see [`State::frames_lay_elsewhere`]).
    fn frames_pace_a_stroke(&self) -> bool {
        self.frame_thread != Some(std::thread::current().id())
            && self.frames_drawn()
            && self.canvas.as_deref().is_some_and(|c| c.catching_up() || c.relaying())
    }
}

#[uniffi::export]
impl CanvasSession {
    /// Stay Inside (`on`): each paint stroke keeps to the region of the reference layer it starts
    /// in, as a colour dropped there would fill it, on any layer but the reference layer itself;
    /// off (as a session starts), strokes go where they will. A stroke already open stays as it
    /// began. Kept for the session only.
    pub fn set_stay_inside(&self, on: bool) {
        let mut st = self.shared.lock();
        st.stay_inside.on = on;
        if !on {
            st.stay_inside.source = None;
            st.stay_inside.seen.clear();
        }
    }

    /// With Stay Inside on and no reference layer (other than the layer painted on), each paint
    /// or eraser stroke keeps to a region of what shows (`on`): bare paper and the colour it begins
    /// on let it through, every other colour keeps it in, small gaps closed as with a reference
    /// layer. Begun on a dark line, it goes where it will. Off as a session starts: with no
    /// reference layer strokes then go where they will. Kept for the session.
    pub fn set_stay_inside_on_what_shows(&self, on: bool) {
        let mut st = self.shared.lock();
        st.stay_inside.on_what_shows = on;
        if !on {
            st.stay_inside.seen.clear();
        }
    }

    /// Fills keep out of small gaps in the lines (`on`), as Stay Inside's strokes do: a fill
    /// doesn't go through a gap up to the same width (1% of the picture's longer side), and keeps
    /// to the area nearest where it was poured. Closed by the engine as the fill is shown; the
    /// plugins on the fill hook then have no say. Off as a session starts. Kept for the session.
    pub fn set_fill_closes_gaps(&self, on: bool) {
        self.shared.lock().stay_inside.fill_gaps = on;
    }

    /// Whether Stay Inside is on (see [`CanvasSession::set_stay_inside`]).
    pub fn stay_inside(&self) -> bool {
        self.shared.lock().stay_inside.on
    }
}

/// The canvas pixel canvas point `at` is in, if it is on a `width` x `height` canvas.
fn seed_at(at: Vec2, width: u32, height: u32) -> Option<(u32, u32)> {
    let on = at.x >= 0.0 && at.y >= 0.0 && at.x < width as f32 && at.y < height as f32;
    on.then_some((at.x as u32, at.y as u32))
}

/// The region a stroke starting at `seed` keeps to, on a reference layer of `pixels`
/// (premultiplied RGBA8, `width` x `height`): what a fill from there takes at [`THRESHOLD`], each
/// pixel as much of it (0 none, 255 all), taken on under the lines it stopped at where it was
/// flooded out of what is see-through, as a fill is. None, the stroke then going where it will,
/// where `seed` is off the picture or on a line ([`on_a_line`]), where the region is a line's own
/// pixels or a speck ([`wide_enough`]), and where it is the whole picture. It doesn't go through
/// gaps in the lines up to [`gap_for`] the picture wide: a gap parts down its middle, and a stroke
/// begun beside a line keeps to the area nearest it (see [`gaps::close`]).
fn region_at(pixels: &[u8], width: u32, height: u32, seed: (u32, u32)) -> Option<Mask> {
    region_within(pixels, width, height, seed, true)
}

/// [`region_at`], taken on under the soft edges of the lines it stops at only if `under_edges`.
fn region_within(pixels: &[u8], width: u32, height: u32, seed: (u32, u32), under_edges: bool) -> Option<Mask> {
    let flood = Flood::new(width, height, pixels, seed)?;
    if on_a_line(flood.colour) {
        return None;
    }
    let (mut mask, within) = flood.mask_bounded(THRESHOLD);
    let bounds = within.or_else(|| mask.bounds())?;
    if !wide_enough(&mask, bounds) {
        return None;
    }
    // what it took through a small gap in the lines is given up
    gaps::close(&mut mask, seed, gap_for(width, height));
    // no pale rim is left between the paint and a line: it goes behind the line's soft edge, as
    // far as its solid middle
    if under_edges && flood.colour[3] == 0 {
        fill::under_edges_within(&mut mask, pixels, bounds);
    }
    // (all of the picture: nothing to keep out of)
    let all = mask.data.iter().all(|&v| v == u8::MAX);
    (!all).then_some(mask)
}

/// The widest gap in its lines a region of a `width` x `height` picture doesn't go through, in
/// pixels: [`GAP_SHARE`] of the longer side, between [`GAP_LEAST`] and [`GAP_MOST`].
pub(crate) fn gap_for(width: u32, height: u32) -> u32 {
    ((width.max(height) as f32 * GAP_SHARE).round() as u32).clamp(GAP_LEAST, GAP_MOST)
}

/// Whether a pixel of the reference layer (premultiplied RGBA8) is a line's own: at least
/// [`LINE_ALPHA`] opaque and dark (its lightness, as it shows, under half). Paper is light, and
/// what lies between the lines of a layer drawn on nothing is see-through. A light line isn't told
/// so: [`wide_enough`] tells it by how thin it is.
fn on_a_line([r, g, b, a]: [u8; 4]) -> bool {
    if a < LINE_ALPHA {
        return false;
    }
    // (premultiplied: its lightness times its alpha)
    let light = (u32::from(r) * 77 + u32::from(g) * 150 + u32::from(b) * 29) >> 8;
    light * 2 < u32::from(a)
}

/// Whether `mask`, which takes nothing outside `bounds` (x, y, width, height), holds a square
/// [`LEAST_ACROSS`] pixels a side of pixels it takes more than [`HALF`] of: an area between lines
/// does, the lines themselves (flooded from a light line, or from the soft edge of one) and a
/// speck don't.
fn wide_enough(mask: &Mask, bounds: [u32; 4]) -> bool {
    let [x, y, w, h] = bounds.map(|v| v as usize);
    let stride = mask.width as usize;
    if stride == 0 || w < LEAST_ACROSS || h < LEAST_ACROSS {
        return false;
    }
    // how many rows up each column has been taken without a break, this row counted
    let mut above = vec![0usize; w];
    for row in mask.data.chunks(stride).skip(y).take(h) {
        let mut run = 0;
        for (up, &v) in above.iter_mut().zip(row.get(x..).unwrap_or_default()) {
            *up = if v > HALF { *up + 1 } else { 0 };
            run = if *up >= LEAST_ACROSS { run + 1 } else { 0 };
            if run >= LEAST_ACROSS {
                return true;
            }
        }
    }
    false
}

/// The layers a stroke keeps to the regions of where it keeps to what shows (see
/// [`State::region_of_what_shows`]), bottom first, each with its opacity: those seen. In a flip
/// book (Animation Assist), only the frames shown as they are with the one drawn on (that frame,
/// and a background or foreground frame), never the onion skins of the frames about it, so a
/// stroke keeps to the lines of its own frame. None where what shows takes more than laying
/// layers over one another (a group, a mask, a clipped layer, a blend mode other than normal).
fn layers_of_what_shows(doc: &Document) -> Option<Vec<(LayerId, f32)>> {
    // a flip book's frames shown as they are (M15)
    let shown: Option<Vec<LayerId>> = doc.animation.as_ref().and_then(|a| {
        let frames = animation::frames(doc);
        let current = animation::current_frame(doc)?;
        let count = frames.len();
        Some(
            frames
                .iter()
                .enumerate()
                .filter(|&(i, _)| animation::look(a, i, count, current, false) == FrameLook::Shown)
                .map(|(_, &id)| id)
                .collect(),
        )
    });
    let mut seen = Vec::new();
    for l in doc.layers().iter().filter(|l| doc.in_picture(l.id)) {
        // (in a frame not shown as it is: an onion skin, or hidden while playing)
        if shown.as_ref().is_some_and(|s| !s.contains(&frame_of(doc, l.id))) {
            continue;
        }
        let plain = l.kind == LayerKind::Paint
            && l.parent.is_none()
            && l.blend == BlendMode::Normal
            && !l.clipped
            && doc.mask_of(l.id).is_none();
        if !plain {
            return None;
        }
        seen.push((l.id, l.opacity));
    }
    Some(seen)
}

/// The top-level layer or group `id` is in (itself at the top level): its frame in a flip book.
fn frame_of(doc: &Document, id: LayerId) -> LayerId {
    // (a mask is in its layer's frame)
    let mut at = doc.layer(id).filter(|l| l.kind == LayerKind::Mask).and_then(|l| l.parent).unwrap_or(id);
    // (no deeper than there are layers)
    for _ in 0..doc.layers().len() {
        match doc.group_of(at) {
            Some(g) => at = g,
            None => break,
        }
    }
    at
}

/// What keeps a stroke begun at `seed` in, in what shows `picture` (premultiplied RGBA8, `width`
/// wide, on no background), as a picture for [`region_at`] (premultiplied RGBA8, black as strong
/// as it keeps a stroke in): nothing of bare paper, nor of the colour the stroke begins on as far
/// as it shows; every other colour as much as it shows. So a stroke begun on paper keeps out of
/// the lines and the colours about it, and one begun on a colour goes on over it and the paper
/// beside it up to the lines. None, the stroke going where it will, where `seed` is off the
/// picture or on a dark line ([`dark`], at least [`LINE_ALPHA`] opaque). Begun on something
/// fainter than [`COLOUR_ALPHA`] (a soft edge), as on bare paper.
fn walls(picture: &[u8], width: u32, seed: (u32, u32)) -> Option<Vec<u8>> {
    let at = (seed.1 as usize * width as usize + seed.0 as usize) * 4;
    let begun: [u8; 4] = picture.get(at..at + 4)?.try_into().ok()?;
    if begun[3] >= LINE_ALPHA && dark(begun) {
        return None;
    }
    let colour = (begun[3] >= COLOUR_ALPHA && !dark(begun)).then(|| unpremultiplied(begun));
    let mut out = vec![0u8; picture.len()];
    for (o, p) in out.as_chunks_mut::<4>().0.iter_mut().zip(picture.as_chunks::<4>().0) {
        let mut wall = p[3];
        if let Some(colour) = colour {
            // (twice as far as it is: a colour a quarter of the way from it in any channel keeps it
            // in as a line does, so a grey begun on doesn't let it through a black line)
            let apart = unpremultiplied(*p).iter().zip(&colour).map(|(a, b)| a.abs_diff(*b)).max().unwrap_or(0);
            wall = wall.min(apart.saturating_mul(2));
        }
        o[3] = wall;
    }
    Some(out)
}

/// A pixel's colour (premultiplied RGBA8) at full strength; black where it is see-through.
fn unpremultiplied([r, g, b, a]: [u8; 4]) -> [u8; 3] {
    if a == 0 {
        return [0; 3];
    }
    [r, g, b].map(|c| ((u32::from(c) * 255 + u32::from(a) / 2) / u32::from(a)).min(255) as u8)
}

/// Whether a pixel's colour (premultiplied RGBA8), at full strength, is dark: no channel over
/// [`DARK`]. Black, and the darkest greys, browns and blues: what lines are drawn in.
fn dark(pixel: [u8; 4]) -> bool {
    unpremultiplied(pixel).iter().all(|&c| c <= DARK)
}

/// `layer` (premultiplied RGBA8) laid over `into` normally at `opacity` (0..1).
fn over(into: &mut [u8], layer: &[u8], opacity: f32) {
    let strength = (opacity.clamp(0.0, 1.0) * 255.0).round() as u32;
    for (d, s) in into.as_chunks_mut::<4>().0.iter_mut().zip(layer.as_chunks::<4>().0) {
        let cover = u32::from(s[3]) * strength / 255;
        if cover == 0 {
            continue;
        }
        for (dc, &sc) in d.iter_mut().zip(s) {
            let laid = u32::from(sc) * strength / 255 + (u32::from(*dc) * (255 - cover) + 127) / 255;
            *dc = laid.min(255) as u8;
        }
    }
}

/// `region` (a byte a pixel) kept to what `selected`, a selection's coverage, takes of each pixel.
fn keep_within(region: &mut [u8], selected: &[u8]) {
    for (r, &s) in region.iter_mut().zip(selected) {
        *r = ((u16::from(*r) * u16::from(s) + 127) / 255) as u8;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The side of the pictures tested on.
    const SIDE: u32 = 64;

    const CLEAR: [u8; 4] = [0, 0, 0, 0];
    const BLACK: [u8; 4] = [0, 0, 0, 255];
    const WHITE: [u8; 4] = [255, 255, 255, 255];
    const YELLOW: [u8; 4] = [255, 255, 0, 255];

    /// A picture of `paper` with a square drawn on it in `ink`: its lines 3 pixels wide, from 16 to
    /// 47 each way, so 19 to 44 is inside it.
    fn boxed(paper: [u8; 4], ink: [u8; 4]) -> Vec<u8> {
        let mut pixels = Vec::with_capacity((SIDE * SIDE * 4) as usize);
        let edge = |v: u32| (16..19).contains(&v) || (45..48).contains(&v);
        for y in 0..SIDE {
            for x in 0..SIDE {
                let line = (16..48).contains(&x) && (16..48).contains(&y) && (edge(x) || edge(y));
                pixels.extend(if line { ink } else { paper });
            }
        }
        pixels
    }

    fn at(mask: &Mask, x: u32, y: u32) -> u8 {
        mask.data[(y * mask.width + x) as usize]
    }

    /// A mask of `width` x `height` taking all of a block `across` x `down` at (`x`, `y`).
    fn block(width: u32, height: u32, (x, y): (u32, u32), (across, down): (u32, u32)) -> Mask {
        let mut mask = Mask::empty(width, height);
        for row in mask.data.chunks_mut(width as usize).skip(y as usize).take(down as usize) {
            row[x as usize..(x + across) as usize].fill(255);
        }
        mask
    }

    #[test]
    fn it_is_off_and_keeps_no_stroke_to_anything_until_it_is_turned_on() {
        let stay = StayInside::default();
        assert!(!stay.on);
        assert!(!stay.confines());
    }

    #[test]
    fn a_fill_keeps_out_of_a_stroke_s_gaps_only_once_told_to() {
        let mut stay = StayInside::default();
        assert_eq!(stay.fill_gap(2000, 1200), 0, "left to the plugins as a session starts");
        stay.fill_gaps = true;
        assert_eq!(stay.fill_gap(2000, 1200), gap_for(2000, 1200));
        assert_eq!(stay.fill_gap(2400, 1600), 24);
    }

    #[test]
    fn paint_and_the_eraser_keep_inside_and_the_smudge_goes_where_it_will() {
        assert!(kept_inside(ToolKind::Paint));
        assert!(kept_inside(ToolKind::Erase));
        assert!(!kept_inside(ToolKind::Smudge));
    }

    #[test]
    fn a_dark_opaque_pixel_is_a_line_s_and_paper_or_nothing_is_not() {
        assert!(on_a_line(BLACK));
        assert!(on_a_line([200, 0, 0, 255]), "a red line");
        assert!(on_a_line([0, 0, 0, 128]), "black at half");
        assert!(!on_a_line(CLEAR));
        assert!(!on_a_line(WHITE));
        assert!(!on_a_line([0, 0, 0, 100]), "a line's faint edge: told by how thin it is");
        assert!(!on_a_line(YELLOW), "a light line: told by how thin it is");
    }

    #[test]
    fn a_point_on_the_canvas_has_a_pixel_and_one_off_it_none() {
        assert_eq!(seed_at(Vec2::new(3.7, 0.2), 10, 10), Some((3, 0)));
        assert_eq!(seed_at(Vec2::new(9.99, 9.99), 10, 10), Some((9, 9)));
        assert_eq!(seed_at(Vec2::new(-0.1, 4.0), 10, 10), None);
        assert_eq!(seed_at(Vec2::new(4.0, 10.0), 10, 10), None);
        assert_eq!(seed_at(Vec2::new(f32::NAN, 4.0), 10, 10), None);
    }

    #[test]
    fn a_region_is_wide_enough_only_with_a_square_in_it() {
        let side = LEAST_ACROSS as u32;
        let square = block(40, 40, (5, 6), (side, side));
        assert!(wide_enough(&square, [5, 6, side, side]));
        assert!(wide_enough(&square, [0, 0, 40, 40]));
        let narrow = block(40, 40, (5, 6), (side - 1, 30));
        assert!(!wide_enough(&narrow, [5, 6, side - 1, 30]));
        assert!(!wide_enough(&narrow, [0, 0, 40, 40]));
        // two lines crossing: long both ways, a few pixels wide
        let mut cross = block(40, 40, (0, 18), (40, 3));
        for (v, &w) in cross.data.iter_mut().zip(&block(40, 40, (18, 0), (3, 40)).data) {
            *v = (*v).max(w);
        }
        assert!(!wide_enough(&cross, [0, 0, 40, 40]));
        // a square taken only faintly holds none
        let mut faint = square.clone();
        for v in &mut faint.data {
            *v = (*v).min(HALF);
        }
        assert!(!wide_enough(&faint, [0, 0, 40, 40]));
        assert!(!wide_enough(&Mask::empty(40, 40), [0, 0, 0, 0]));
    }

    #[test]
    fn a_region_is_kept_to_what_is_selected() {
        let mut region = [255u8, 255, 0, 128];
        keep_within(&mut region, &[255, 0, 255, 128]);
        assert_eq!(region, [255, 0, 0, 64]);
    }

    const RED: [u8; 4] = [220, 20, 20, 255];

    /// [`boxed`] on nothing in black, the left of its inside (19 to 31 across) coloured red, as
    /// one layer holds a drawing's lines and its colouring.
    fn drawn_and_coloured() -> Vec<u8> {
        let mut pixels = boxed(CLEAR, BLACK);
        for y in 19..45 {
            for x in 19..32 {
                let i = ((y * SIDE + x) * 4) as usize;
                pixels[i..i + 4].copy_from_slice(&RED);
            }
        }
        pixels
    }

    fn alpha(pixels: &[u8], x: u32, y: u32) -> u8 {
        pixels[((y * SIDE + x) * 4 + 3) as usize]
    }

    #[test]
    fn in_what_shows_bare_paper_and_the_colour_begun_on_let_a_stroke_through() {
        let picture = drawn_and_coloured();
        // begun on the paper: the line and the red keep it in
        let w = walls(&picture, SIDE, (40, 32)).unwrap();
        assert_eq!(alpha(&w, 40, 32), 0, "paper");
        assert_eq!(alpha(&w, 5, 5), 0, "paper outside");
        assert_eq!(alpha(&w, 17, 32), 255, "the line");
        assert_eq!(alpha(&w, 25, 32), 255, "the red");
        // begun on the red: it and the paper let it through, the line keeps it in
        let w = walls(&picture, SIDE, (25, 32)).unwrap();
        assert_eq!(alpha(&w, 25, 32), 0, "the red");
        assert_eq!(alpha(&w, 40, 32), 0, "paper");
        assert_eq!(alpha(&w, 17, 32), 255, "the line");
        // begun on a grey, a black line keeps it in all the same
        let mut grey = picture.clone();
        for x in 19..32 {
            let i = ((32 * SIDE + x) * 4) as usize;
            grey[i..i + 4].copy_from_slice(&[128, 128, 128, 255]);
        }
        assert_eq!(alpha(&walls(&grey, SIDE, (25, 32)).unwrap(), 17, 32), 255);
        // a paler stroke of the same red too
        let mut paler = picture.clone();
        let i = ((32 * SIDE + 30) * 4) as usize;
        paler[i..i + 4].copy_from_slice(&[110, 10, 10, 128]);
        assert!(alpha(&walls(&paler, SIDE, (25, 32)).unwrap(), 30, 32) <= 2);
        // begun on the line: none, it goes where it will
        assert!(walls(&picture, SIDE, (17, 32)).is_none());
        // begun on a line's soft edge: as on the paper
        let mut edged = picture.clone();
        let i = ((10 * SIDE + 10) * 4) as usize;
        edged[i..i + 4].copy_from_slice(&[0, 0, 0, 40]);
        let w = walls(&edged, SIDE, (10, 10)).unwrap();
        assert_eq!((alpha(&w, 5, 5), alpha(&w, 25, 32), alpha(&w, 17, 32)), (0, 255, 255));
        // off the picture: none
        assert!(walls(&picture, SIDE, (0, SIDE)).is_none());
    }

    #[test]
    fn a_dark_colour_is_a_line_s_and_a_bright_one_is_not() {
        assert!(dark(BLACK));
        assert!(dark([40, 30, 20, 255]), "a very dark brown");
        assert!(dark([20, 15, 10, 128]), "the same at half");
        assert!(!dark([0, 0, 139, 255]), "a dark blue crayon");
        assert!(!dark(RED));
        assert_eq!(unpremultiplied([128, 0, 64, 128]), [255, 0, 128]);
        assert_eq!(unpremultiplied(CLEAR), [0, 0, 0]);
    }

    #[test]
    fn a_stroke_in_a_drawing_on_one_layer_keeps_between_its_lines_and_goes_on_over_its_own_colour() {
        let picture = drawn_and_coloured();
        // begun on the red: all of the inside, red and paper, and nothing outside
        let region = region_within(&walls(&picture, SIDE, (25, 32)).unwrap(), SIDE, SIDE, (25, 32), true).unwrap();
        for (x, y) in [(25, 32), (19, 19), (40, 32), (44, 44)] {
            assert_eq!(at(&region, x, y), 255, "inside at {x}, {y}");
        }
        for (x, y) in [(5, 5), (50, 32), (32, 60)] {
            assert_eq!(at(&region, x, y), 0, "outside at {x}, {y}");
        }
        // begun on the paper inside: that paper, not the red beside it
        let walls_from_paper = walls(&picture, SIDE, (40, 32)).unwrap();
        let region = region_within(&walls_from_paper, SIDE, SIDE, (40, 32), true).unwrap();
        assert_eq!(at(&region, 40, 32), 255);
        assert_eq!(at(&region, 25, 32), 0, "the red keeps it out");
        assert_eq!(at(&region, 5, 5), 0, "the line keeps it in");
        // the paint goes over the red's nearest pixel, as under a line's; the eraser's doesn't
        assert_eq!(at(&region, 31, 32), 255);
        let rubbed = region_within(&walls_from_paper, SIDE, SIDE, (40, 32), false).unwrap();
        assert_eq!(at(&rubbed, 31, 32), 0);
        assert_eq!(at(&rubbed, 40, 32), 255);
    }

    #[test]
    fn layers_seen_are_laid_over_one_another_as_they_show() {
        let mut into = vec![0, 0, 0, 0, 0, 0, 255, 255];
        over(&mut into, &[255, 0, 0, 255, 128, 0, 0, 128], 1.0);
        assert_eq!(into, [255, 0, 0, 255, 128, 0, 127, 255]);
        let mut faint = vec![0u8; 4];
        over(&mut faint, &BLACK, 0.5);
        assert_eq!(faint, [0, 0, 0, 128]);
    }

    /// The layers of what shows, as ids only.
    fn seen_ids(doc: &Document) -> Option<Vec<LayerId>> {
        layers_of_what_shows(doc).map(|v| v.into_iter().map(|(id, _)| id).collect())
    }

    #[test]
    fn in_a_flip_book_what_shows_is_the_frame_drawn_on_not_its_onion_skins() {
        let mut doc = Document::new(10, 10);
        let first = doc.current();
        let second = doc.add_layer();
        let third = doc.add_layer();
        // a drawing: every layer seen
        assert_eq!(seen_ids(&doc), Some(vec![first, second, third]));
        // a flip book on its middle frame, onion skins on both sides: that frame alone
        doc.animation = Some(procraft_engine::animation::Animation { onion_frames: 2, ..Default::default() });
        doc.set_current(second);
        assert_eq!(seen_ids(&doc), Some(vec![second]));
        doc.set_current(first);
        assert_eq!(seen_ids(&doc), Some(vec![first]));
        // a background frame shows with every frame, and a foreground frame too
        doc.set_current(second);
        doc.animation = Some(procraft_engine::animation::Animation { background: true, ..Default::default() });
        assert_eq!(seen_ids(&doc), Some(vec![first, second]));
        doc.animation = Some(procraft_engine::animation::Animation { foreground: true, ..Default::default() });
        assert_eq!(seen_ids(&doc), Some(vec![second, third]));
        // a hidden layer is no frame, and isn't seen
        doc.animation = Some(procraft_engine::animation::Animation::default());
        doc.set_visible(second, false);
        doc.set_current(third);
        assert_eq!(seen_ids(&doc), Some(vec![third]));
    }

    #[test]
    fn what_shows_is_kept_to_only_once_asked_for() {
        let stay = StayInside::default();
        assert!(!stay.on_what_shows);
        assert!(stay.seen.is_empty());
    }

    #[test]
    fn a_stroke_begun_inside_a_shape_keeps_to_it_and_under_its_line() {
        let pixels = boxed(CLEAR, BLACK);
        let region = region_at(&pixels, SIDE, SIDE, (32, 32)).unwrap();
        assert_eq!((region.width, region.height), (SIDE, SIDE));
        for (x, y) in [(32, 32), (19, 19), (44, 44), (19, 44)] {
            assert_eq!(at(&region, x, y), 255, "inside at {x}, {y}");
        }
        // under the line's nearest pixel, no further
        assert_eq!(at(&region, 45, 32), 255);
        assert_eq!(at(&region, 18, 32), 255);
        assert_eq!(at(&region, 46, 32), 0);
        assert_eq!(at(&region, 47, 32), 0);
        for (x, y) in [(50, 32), (5, 5), (32, 60), (15, 32)] {
            assert_eq!(at(&region, x, y), 0, "outside at {x}, {y}");
        }
    }

    #[test]
    fn a_stroke_begun_outside_a_shape_keeps_out_of_it() {
        let pixels = boxed(CLEAR, BLACK);
        let region = region_at(&pixels, SIDE, SIDE, (5, 5)).unwrap();
        assert_eq!(at(&region, 5, 5), 255);
        assert_eq!(at(&region, 60, 32), 255);
        assert_eq!(at(&region, 16, 32), 255, "under the line's nearest pixel");
        assert_eq!(at(&region, 17, 32), 0);
        assert_eq!(at(&region, 32, 32), 0, "inside the shape");
    }

    #[test]
    fn a_stroke_on_paper_keeps_between_its_lines() {
        let pixels = boxed(WHITE, BLACK);
        let region = region_at(&pixels, SIDE, SIDE, (32, 32)).unwrap();
        assert_eq!(at(&region, 32, 32), 255);
        assert_eq!(at(&region, 44, 19), 255);
        assert_eq!(at(&region, 45, 32), 0, "the line is the paper's: nothing goes under it");
        assert_eq!(at(&region, 5, 5), 0);
    }

    /// A picture `side` square, see-through, with a square drawn in black from 60 to `side - 60`,
    /// its lines 4 wide: each side stops `short` pixels before the corners (as lines drawn by hand
    /// that don't quite meet), and the top side has a hole `hole` pixels wide in its middle.
    fn hand_drawn(side: u32, short: u32, hole: u32) -> Vec<u8> {
        let (a, b) = (60, side - 60);
        let mid = side / 2;
        let mut pixels = Vec::with_capacity((side * side * 4) as usize);
        for y in 0..side {
            for x in 0..side {
                let along = |v: u32| (a + short..b - short).contains(&v);
                let on = |v: u32| (a..a + 4).contains(&v) || (b - 4..b).contains(&v);
                let top_hole = (a..a + 4).contains(&y) && (mid - hole / 2..mid - hole / 2 + hole).contains(&x);
                let line = ((on(y) && along(x)) || (on(x) && along(y))) && !top_hole;
                pixels.extend(if line { BLACK } else { CLEAR });
            }
        }
        pixels
    }

    #[test]
    fn the_gap_closed_goes_by_the_picture_s_size() {
        assert_eq!(gap_for(2000, 1200), 20);
        assert_eq!(gap_for(1600, 2400), 24);
        assert_eq!(gap_for(64, 64), GAP_LEAST);
        assert_eq!(gap_for(8000, 6000), GAP_MOST);
    }

    #[test]
    fn a_shape_whose_lines_don_t_quite_meet_keeps_a_stroke_begun_in_it() {
        let side = 400;
        // (a picture this size closes gaps of GAP_LEAST: corners 5 short, a hole 6 wide)
        let pixels = hand_drawn(side, 5, 6);
        let region = region_at(&pixels, side, side, (200, 200)).unwrap();
        for (x, y) in [(200, 200), (70, 70), (330, 330), (70, 330), (200, 66)] {
            assert_eq!(at(&region, x, y), 255, "inside at {x}, {y}");
        }
        for (x, y) in [(20, 20), (380, 200), (200, 380), (200, 30), (30, 370), (50, 50)] {
            assert_eq!(at(&region, x, y), 0, "outside at {x}, {y}");
        }
        // begun beside a line, and in a corner
        for seed in [(65, 200), (66, 66), (334, 300)] {
            let region = region_at(&pixels, side, side, seed).unwrap();
            assert_eq!(at(&region, 200, 200), 255, "{seed:?}");
            assert_eq!(at(&region, 20, 20), 0, "{seed:?}");
        }
        // begun outside, it keeps out of the shape
        let outside = region_at(&pixels, side, side, (20, 20)).unwrap();
        assert_eq!(at(&outside, 380, 380), 255);
        assert_eq!(at(&outside, 200, 200), 0);
        assert_eq!(at(&outside, 70, 330), 0);
    }

    #[test]
    fn a_shape_left_wide_open_keeps_no_stroke_in() {
        let side = 400;
        let pixels = hand_drawn(side, 0, 60);
        let region = region_at(&pixels, side, side, (200, 200)).unwrap();
        // (all but the lines: the opening joins the inside and the outside)
        assert_eq!(at(&region, 200, 200), 255);
        assert_eq!(at(&region, 20, 20), 255);
    }

    #[test]
    fn a_stroke_begun_on_a_line_or_on_nothing_drawn_goes_where_it_will() {
        // on a dark line
        assert!(region_at(&boxed(CLEAR, BLACK), SIDE, SIDE, (17, 32)).is_none());
        assert!(region_at(&boxed(WHITE, BLACK), SIDE, SIDE, (46, 20)).is_none());
        // on a light line: the lines themselves, too thin to keep to
        assert!(region_at(&boxed(CLEAR, YELLOW), SIDE, SIDE, (17, 32)).is_none());
        // nothing drawn on the reference layer: all of it, nothing to keep out of
        let empty = vec![0u8; (SIDE * SIDE * 4) as usize];
        assert!(region_at(&empty, SIDE, SIDE, (3, 3)).is_none());
        // off the picture, or pixels of another size
        assert!(region_at(&empty, SIDE, SIDE, (SIDE, 3)).is_none());
        assert!(region_at(&empty[..16], SIDE, SIDE, (3, 3)).is_none());
    }
}

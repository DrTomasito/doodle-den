//! Magic scribble: a picture's lines split it into shapes, and every shape holding a scribble of
//! colour is filled with the colour scribbled most inside it, up to the lines and a little under
//! their soft edges. The quick way of a colorize mask: the shapes are worked out once for the whole
//! picture, then each shape's scribbles vote.
//!
//! A shape is what a colour dropped in it would fill (see [`crate::fill::Flood`]): the pixels of the
//! lines' layer near its most common colour (see-through, or the paper), at the fill's own
//! threshold, joined across and down; parted where it goes through a gap in the lines up to `gap`
//! pixels wide, as [`crate::gaps::close`] parts a fill: the places wider than the gap are rooms
//! (worked out by [`Closer`]'s own measure), and every other pixel goes with the room nearest it
//! through the shape, by the same steps (3 across or down, 4 diagonally). A part of the picture
//! narrower than the gap all over is a shape of its own.
//!
//! The open page round the drawing is no shape to fill: a shape touching the picture's edge is
//! left as it is, whatever is scribbled in it.
//!
//! A shape's votes are the pixels of the painted layer at least [`VOTE_ALPHA`] opaque inside it,
//! one a pixel, by colour (4 bits a channel); only those in its rooms, where it has any, so a
//! scribble that crosses a line by a little gives the shape beyond it nothing. The colour with
//! most votes wins, with [`LEAST_VOTES`] at least: its solid pixels' average (all its pixels' if
//! none is solid), so a shape filled before votes for its own colour exactly, and filling again
//! changes nothing.

// every index here is worked out from the picture's own size, checked as it comes in (as in
// `gaps.rs`)
#![allow(clippy::indexing_slicing)]

use std::collections::HashMap;

use crate::fill;
use crate::gaps::Closer;
use crate::pockets;

/// The threshold a shape is flooded at (0..1): the one a dropped colour fills with until it is slid.
const THRESHOLD: f32 = 0.5;

/// A pixel of the painted layer at least this opaque is a vote for its colour.
pub const VOTE_ALPHA: u8 = 128;

/// A shape is filled only with at least this many votes for its colour: a speck is no scribble.
pub const LEAST_VOTES: u32 = 16;

/// No shape: a line's own pixel.
const NONE: u32 = u32::MAX;

/// The steps to a pixel's neighbours, in thirds of a pixel: 3 across or down, 4 diagonally.
const STEPS: [(isize, isize, u32); 8] =
    [(-1, 0, 3), (1, 0, 3), (0, -1, 3), (0, 1, 3), (-1, -1, 4), (1, -1, 4), (-1, 1, 4), (1, 1, 4)];

/// The wave's lists, one for each distance it can be ahead by (the longest step and one).
const SLOTS: usize = 5;

/// What Magic scribble did: how many shapes it filled, and the rectangle of the painted layer it
/// changed (x, y, width, height); none where nothing changed (filled as it was already).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Magic {
    pub filled: u32,
    pub changed: Option<[u32; 4]>,
}

/// The picture split into shapes (see the module's notes).
pub(crate) struct Shapes {
    width: usize,
    height: usize,
    /// Each pixel's shape, or [`NONE`] on a line.
    shape: Vec<u32>,
    /// How much a fill in its shape takes each pixel (0..255): all, but where it fades out on a
    /// line's soft edge.
    taken: Vec<u8>,
    /// Per shape: whether it touches the picture's edge (the page round the drawing).
    outside: Vec<bool>,
    /// Per shape: whether it has a room (somewhere wider than the gap).
    roomy: Vec<bool>,
    /// Whether each pixel is in a room.
    room: Vec<bool>,
    /// The colour the shapes are of on the lines' layer (premultiplied RGBA8).
    base: [u8; 4],
}

impl Shapes {
    /// Whether pixel `i` is in a room.
    fn in_room(&self, i: usize) -> bool {
        self.room.get(i).copied().unwrap_or(false)
    }

    /// How many shapes there are.
    fn count(&self) -> usize {
        self.outside.len()
    }
}

/// Fills every shape of `lines` (premultiplied RGBA8, `width` x `height`, the lines' layer) holding
/// a scribble on `paint` (the same size, the layer painted on) with the colour scribbled most in it
/// (see the module's notes), gaps in the lines up to `gap` pixels wide closed. Shapes touching the
/// picture's edge, and those with no scribble, are left as they are. Nothing where the sizes don't
/// match.
pub fn magic(lines: &[u8], paint: &mut [u8], width: u32, height: u32, gap: u32) -> Magic {
    let nothing = Magic { filled: 0, changed: None };
    let count = width as usize * height as usize;
    if paint.len() < count * 4 {
        return nothing;
    }
    let Some(shapes) = shapes(lines, width, height, gap) else { return nothing };
    let mut colours = colours(&shapes, paint);
    for (colour, &outside) in colours.iter_mut().zip(&shapes.outside) {
        if outside {
            *colour = None;
        }
    }
    let filled = colours.iter().filter(|c| c.is_some()).count();
    if filled == 0 {
        return nothing;
    }
    colour_pockets(&shapes, &mut colours, gap);
    let changed = fill_shapes(&shapes, lines, paint, &colours);
    Magic { filled: u32::try_from(filled).unwrap_or(u32::MAX), changed }
}

/// Each pocket (see [`crate::pockets`]: a shape with no room, off the page, no bigger than the gap's
/// square) with no colour of its own in `colours` takes the colour of the shape it shares the
/// longest edge with, so no white speck is left where lines cross or nearly meet (bug B34).
fn colour_pockets(shapes: &Shapes, colours: &mut [Option<[u8; 3]>], gap: u32) {
    let most = pockets::most(gap);
    let count = shapes.count();
    if most == 0 || colours.len() < count {
        return;
    }
    let mut size = vec![0usize; count];
    for &s in &shapes.shape {
        if let Some(n) = size.get_mut(s as usize) {
            *n += 1;
        }
    }
    let pocket: Vec<bool> = (0..count).map(|s| !shapes.roomy[s] && !shapes.outside[s] && size[s] <= most).collect();
    // the pixels of each pocket with no colour of its own
    let mut at: Vec<Option<usize>> = vec![None; count];
    let mut pixels: Vec<(u32, Vec<usize>)> = Vec::new();
    for (i, &s) in shapes.shape.iter().enumerate() {
        let Some(&true) = pocket.get(s as usize) else { continue };
        if colours[s as usize].is_some() {
            continue;
        }
        let k = *at[s as usize].get_or_insert_with(|| {
            pixels.push((s, Vec::new()));
            pixels.len() - 1
        });
        pixels[k].1.push(i);
    }
    let whose = |i: usize| {
        let s = shapes.shape[i];
        (s != NONE && !pocket[s as usize]).then_some(s)
    };
    let mut given = Vec::new();
    for (s, px) in &pixels {
        let colour = pockets::neighbour(px, shapes.width, shapes.height, gap, &whose).and_then(|n| colours[n as usize]);
        if let Some(colour) = colour {
            given.push((*s, colour));
        }
    }
    for (s, colour) in given {
        colours[s as usize] = Some(colour);
    }
}

/// `lines` (premultiplied RGBA8, `width` x `height`) split into shapes, gaps up to `gap` pixels
/// wide closed; none where the size doesn't match.
pub(crate) fn shapes(lines: &[u8], width: u32, height: u32, gap: u32) -> Option<Shapes> {
    let (w, h) = (width as usize, height as usize);
    let count = w.checked_mul(h)?;
    if count == 0 || lines.len() < count * 4 {
        return None;
    }
    let px = lines.as_chunks::<4>().0.get(..count)?;
    let base = most_common(px);
    let weights = fill::weights(THRESHOLD);
    let taken: Vec<u8> = px.iter().map(|p| weights[usize::from(fill::distance(p, &base))]).collect();

    // the rooms, as the gap closing finds them (with no gap, all of it)
    let mut closer = Closer::new(w, h, (0, 0), gap);
    let n = closer.n;
    for (y, row) in taken.chunks_exact(w).enumerate() {
        for (x, _) in row.iter().enumerate().filter(|(_, t)| **t > 0) {
            closer.filled[y * n + x / 64] |= 1 << (x % 64);
        }
    }
    let rooms = closer.rooms();
    drop(closer);
    // (a byte a pixel: looked at often)
    let mut room = vec![false; count];
    for (row, words) in room.chunks_exact_mut(w).zip(rooms.chunks_exact(n)) {
        for (x, r) in row.iter_mut().enumerate() {
            *r = words[x / 64] >> (x % 64) & 1 == 1;
        }
    }
    drop(rooms);
    let in_room = |i: usize| room[i];

    // each room a shape of its own
    let mut shape = vec![NONE; count];
    let mut next = 0u32;
    for i in 0..count {
        if shape[i] == NONE && in_room(i) {
            label(&mut shape, w, h, i, next, &in_room);
            next += 1;
        }
    }
    let with_rooms = next;

    // the rest goes with the room nearest it through what a fill takes, by a wave (a pixel's
    // distance, in thirds of a pixel, the least by any way from a room)
    let free = |i: usize| taken[i] > 0 && !room[i];
    let mut far = vec![u32::MAX; count];
    let mut lists: [Vec<u32>; SLOTS] = Default::default();
    // the wave starts from the pixels beside a room, each with the room nearest it
    for i in 0..count {
        if !free(i) {
            continue;
        }
        let nearest = neighbours(i, w, h).filter(|&(j, _)| room[j]).min_by_key(|&(_, step)| step);
        if let Some((j, step)) = nearest {
            far[i] = step;
            shape[i] = shape[j];
            lists[step as usize % SLOTS].push(i as u32);
        }
    }
    let (mut at, mut idle) = (0u32, 0);
    while idle < SLOTS {
        let slot = at as usize % SLOTS;
        let here = std::mem::take(&mut lists[slot]);
        if here.is_empty() {
            idle += 1;
            at += 1;
            continue;
        }
        idle = 0;
        for &i in &here {
            let i = i as usize;
            // (reached more nearly since it was listed)
            if far[i] != at {
                continue;
            }
            let id = shape[i];
            let mut reach = |j: usize, step: u32| {
                let d = at + step;
                if free(j) && d < far[j] {
                    far[j] = d;
                    shape[j] = id;
                    lists[d as usize % SLOTS].push(j as u32);
                }
            };
            let (x, y) = (i % w, i / w);
            if x > 0 && y > 0 && x + 1 < w && y + 1 < h {
                // (away from the picture's edge: its neighbours are where they always are)
                for (j, step) in [
                    (i - 1, 3),
                    (i + 1, 3),
                    (i - w, 3),
                    (i + w, 3),
                    (i - w - 1, 4),
                    (i - w + 1, 4),
                    (i + w - 1, 4),
                    (i + w + 1, 4),
                ] {
                    reach(j, step);
                }
            } else {
                for (j, step) in neighbours(i, w, h) {
                    reach(j, step);
                }
            }
        }
        // (its room kept for the next time round)
        let mut here = here;
        here.clear();
        lists[slot] = here;
        at += 1;
    }
    drop(far);

    // what no room's wave reached: parts narrower than the gap all over, each a shape
    let open = |i: usize| taken[i] > 0;
    for i in 0..count {
        if shape[i] == NONE && open(i) {
            label(&mut shape, w, h, i, next, &open);
            next += 1;
        }
    }
    let mut roomy = vec![true; with_rooms as usize];
    roomy.resize(next as usize, false);

    // the shapes touching the picture's edge
    let mut outside = vec![false; next as usize];
    let edge = (0..w).flat_map(|x| [x, (h - 1) * w + x]).chain((0..h).flat_map(|y| [y * w, y * w + w - 1]));
    for i in edge {
        if let Some(o) = outside.get_mut(shape[i] as usize) {
            *o = true;
        }
    }
    Some(Shapes { width: w, height: h, shape, taken, outside, roomy, room, base })
}

/// The pixels next to pixel `i` of a `w` x `h` picture (across, down and diagonally), each with
/// the step there in thirds of a pixel.
fn neighbours(i: usize, w: usize, h: usize) -> impl Iterator<Item = (usize, u32)> {
    let (x, y) = ((i % w) as isize, (i / w) as isize);
    STEPS.iter().filter_map(move |&(dx, dy, step)| {
        let (nx, ny) = (x + dx, y + dy);
        let on = nx >= 0 && ny >= 0 && (nx as usize) < w && (ny as usize) < h;
        on.then(|| (ny as usize * w + nx as usize, step))
    })
}

/// Labels `id` every pixel joined to `start` across and down (in `shape`, `w` x `h`) that is
/// `inside` and has no shape yet: scanlines, each run labelled whole, then the runs above and
/// below it looked for.
fn label(shape: &mut [u32], w: usize, h: usize, start: usize, id: u32, inside: &dyn Fn(usize) -> bool) {
    let free = |shape: &[u32], i: usize| shape[i] == NONE && inside(i);
    let mut stack = vec![start];
    while let Some(i) = stack.pop() {
        if !free(shape, i) {
            continue;
        }
        let (y, row) = (i / w, i / w * w);
        let (mut l, mut r) = (i, i);
        while l > row && free(shape, l - 1) {
            l -= 1;
        }
        while r + 1 < row + w && free(shape, r + 1) {
            r += 1;
        }
        shape[l..=r].fill(id);
        for ny in [y.wrapping_sub(1), y + 1] {
            if ny >= h {
                continue;
            }
            let (mut j, end) = (ny * w + (l - row), ny * w + (r - row));
            while j <= end {
                if free(shape, j) {
                    stack.push(j);
                    while j <= end && free(shape, j) {
                        j += 1;
                    }
                } else {
                    j += 1;
                }
            }
        }
    }
}

/// The most common colour of `px`, looked at in a sample of no more than about 65,000 of them:
/// what the shapes are of (see-through where the lines are on nothing, else the paper).
fn most_common(px: &[[u8; 4]]) -> [u8; 4] {
    let step = (px.len() / 65_536).max(1);
    let mut seen: HashMap<[u8; 4], u32> = HashMap::new();
    for p in px.iter().step_by(step) {
        *seen.entry(*p).or_insert(0) += 1;
    }
    // (the same count: the lower colour, so it is the same every time)
    seen.into_iter().max_by_key(|&(p, n)| (n, std::cmp::Reverse(p))).map_or([0; 4], |(p, _)| p)
}

/// One colour's votes in one shape.
#[derive(Clone, Copy, Default)]
struct Tally {
    votes: u32,
    solid: u32,
    /// The colours voted, at full strength, added up: all of them and the solid ones'.
    sum: [u64; 3],
    solid_sum: [u64; 3],
}

impl Tally {
    fn add(&mut self, colour: [u8; 3], solid: bool) {
        self.votes += 1;
        for (s, c) in self.sum.iter_mut().zip(colour) {
            *s += u64::from(c);
        }
        if solid {
            self.solid += 1;
            for (s, c) in self.solid_sum.iter_mut().zip(colour) {
                *s += u64::from(c);
            }
        }
    }

    /// The colour voted for: the solid votes' average, else all of them's.
    fn colour(&self) -> [u8; 3] {
        let (n, sum) = if self.solid > 0 { (self.solid, self.solid_sum) } else { (self.votes, self.sum) };
        let n = u64::from(n.max(1));
        sum.map(|s| ((s + n / 2) / n).min(255) as u8)
    }
}

/// The colour (sRGB 0..255) each shape takes from the scribbles on `paint` (premultiplied RGBA8),
/// or none: fewer than [`LEAST_VOTES`] for any colour (see the module's notes).
pub(crate) fn colours(shapes: &Shapes, paint: &[u8]) -> Vec<Option<[u8; 3]>> {
    let count = shapes.width * shapes.height;
    let mut index: HashMap<(u32, u16), usize> = HashMap::new();
    let mut tallies: Vec<(u32, u16, Tally)> = Vec::new();
    // a scribble is mostly runs of the same colour in the same shape: looked up once a run
    let mut last: Option<((u32, u16), usize)> = None;
    for (i, p) in paint.as_chunks::<4>().0.iter().take(count).enumerate() {
        let s = shapes.shape[i];
        if p[3] < VOTE_ALPHA || s == NONE {
            continue;
        }
        if shapes.roomy[s as usize] && !shapes.in_room(i) {
            continue;
        }
        let colour = unpremultiplied(*p);
        let [r, g, b] = colour.map(|c| u16::from(c >> 4));
        let key = (s, r << 8 | g << 4 | b);
        let at = match last {
            Some((k, at)) if k == key => at,
            _ => {
                let at = *index.entry(key).or_insert_with(|| {
                    tallies.push((key.0, key.1, Tally::default()));
                    tallies.len() - 1
                });
                last = Some((key, at));
                at
            }
        };
        tallies[at].2.add(colour, p[3] == u8::MAX);
    }
    // each shape's colour with the most votes (the same: the lower, so it is the same every time)
    let mut best: Vec<Option<(u32, u16, usize)>> = vec![None; shapes.count()];
    for (at, &(s, bin, t)) in tallies.iter().enumerate() {
        let Some(slot) = best.get_mut(s as usize) else { continue };
        let better = slot.is_none_or(|(votes, b, _)| t.votes > votes || (t.votes == votes && bin < b));
        if better {
            *slot = Some((t.votes, bin, at));
        }
    }
    best.iter()
        .map(|b| b.filter(|&(votes, ..)| votes >= LEAST_VOTES).map(|(.., at)| tallies[at].2.colour()))
        .collect()
}

/// Fills each shape on `paint` (premultiplied RGBA8) with its colour in `colours` (none: left as it
/// is), as much as a fill there takes each pixel, and, the lines on nothing, on under their soft
/// edges as far as their solid middle (as [`fill::under_edges`] takes a fill). The rectangle
/// changed (x, y, width, height); none if nothing did.
pub(crate) fn fill_shapes(shapes: &Shapes, lines: &[u8], paint: &mut [u8], colours: &[Option<[u8; 3]>]) -> Option<[u32; 4]> {
    let (w, h) = (shapes.width, shapes.height);
    let count = w * h;
    let filled = |s: u32| colours.get(s as usize).is_some_and(Option::is_some);
    let mut cover: Vec<u8> =
        shapes.shape.iter().zip(&shapes.taken).map(|(&s, &t)| if filled(s) { t } else { 0 }).collect();
    let mut by = shapes.shape.clone();
    if shapes.base[3] == 0 {
        under_edges(&mut cover, &mut by, lines, w, h);
    }
    let px = paint.as_chunks_mut::<4>().0;
    let (mut x0, mut y0, mut x1, mut y1) = (usize::MAX, usize::MAX, 0, 0);
    let mut last: Option<([u8; 4], u8, u32, [u8; 4])> = None;
    for (i, (p, (&k, &s))) in px.iter_mut().zip(cover.iter().zip(&by)).take(count).enumerate() {
        if k == 0 {
            continue;
        }
        // a shape is mostly runs of the same pixel taking the same amount: made once a run
        let out = match last {
            Some((was, kk, ss, made)) if was == *p && kk == k && ss == s => made,
            _ => {
                let Some(Some([r, g, b])) = colours.get(s as usize) else { continue };
                let laid = [*r, *g, *b, u8::MAX];
                let k32 = u32::from(k);
                let mut made = *p;
                for (o, &to) in made.iter_mut().zip(&laid) {
                    *o = ((u32::from(*o) * (255 - k32) + u32::from(to) * k32 + 127) / 255) as u8;
                }
                last = Some((*p, k, s, made));
                made
            }
        };
        if out != *p {
            *p = out;
            let (x, y) = (i % w, i / w);
            (x0, y0, x1, y1) = (x0.min(x), y0.min(y), x1.max(x), y1.max(y));
        }
    }
    let n = |v: usize| u32::try_from(v).unwrap_or(u32::MAX);
    (x0 <= x1 && y0 <= y1).then(|| [n(x0), n(y0), n(x1 + 1 - x0), n(y1 + 1 - y0)])
}

/// `cover` (a fill's, each pixel's shape in `by`) taken on up the soft edges of `lines`
/// (premultiplied RGBA8) it stopped at, each pixel as much as the one below it on the way up, and
/// with that one's shape: [`fill::under_edges`], for every shape at once.
fn under_edges(cover: &mut [u8], by: &mut [u32], lines: &[u8], w: usize, h: usize) {
    // only near what is filled
    let (mut x0, mut y0, mut x1, mut y1) = (usize::MAX, usize::MAX, 0, 0);
    for (y, row) in cover.chunks_exact(w).enumerate() {
        let Some(first) = row.iter().position(|&c| c > 0) else { continue };
        let last = row.iter().rposition(|&c| c > 0).unwrap_or(first);
        (x0, y0, x1, y1) = (x0.min(first), y0.min(y), x1.max(last), y1.max(y));
    }
    if x0 > x1 {
        return;
    }
    let reach = fill::EDGE_MOST;
    let (left, right) = (x0.saturating_sub(reach), (x1 + 1 + reach).min(w));
    let (top, bottom) = (y0.saturating_sub(reach), (y1 + 1 + reach).min(h));
    let alpha = |i: usize| lines.get(i * 4 + 3).copied().unwrap_or(0);
    let mut step = |cx: usize, cy: usize| {
        let at = cy * w + cx;
        let here = alpha(at);
        if here == 0 || cover[at] == u8::MAX {
            return;
        }
        let (mut most, mut whose) = (cover[at], by[at]);
        for ny in cy.saturating_sub(1)..(cy + 2).min(h) {
            for nx in cx.saturating_sub(1)..(cx + 2).min(w) {
                let near = ny * w + nx;
                if here > alpha(near) && cover[near] > most {
                    (most, whose) = (cover[near], by[near]);
                }
            }
        }
        cover[at] = most;
        by[at] = whose;
    };
    for cy in top..bottom {
        for cx in left..right {
            step(cx, cy);
        }
    }
    for cy in (top..bottom).rev() {
        for cx in (left..right).rev() {
            step(cx, cy);
        }
    }
}

/// A pixel's colour (premultiplied RGBA8) at full strength; black where it is see-through.
fn unpremultiplied([r, g, b, a]: [u8; 4]) -> [u8; 3] {
    if a == 0 {
        return [0; 3];
    }
    [r, g, b].map(|c| ((u32::from(c) * 255 + u32::from(a) / 2) / u32::from(a)).min(255) as u8)
}

#[cfg(test)]
mod tests {
    use super::*;

    const CLEAR: [u8; 4] = [0, 0, 0, 0];
    const BLACK: [u8; 4] = [0, 0, 0, 255];
    const WHITE: [u8; 4] = [255, 255, 255, 255];
    const RED: [u8; 4] = [230, 30, 40, 255];
    const BLUE: [u8; 4] = [40, 90, 220, 255];
    const GREEN: [u8; 4] = [30, 180, 60, 255];

    /// A picture of `w` x `h` pixels, all `of`.
    struct Picture {
        w: u32,
        h: u32,
        px: Vec<u8>,
    }

    impl Picture {
        fn new(w: u32, h: u32, of: [u8; 4]) -> Picture {
            Picture { w, h, px: of.iter().copied().cycle().take((w * h * 4) as usize).collect() }
        }

        fn at(&self, x: u32, y: u32) -> [u8; 4] {
            let i = ((y * self.w + x) * 4) as usize;
            self.px[i..i + 4].try_into().unwrap()
        }

        fn set(&mut self, x: u32, y: u32, c: [u8; 4]) {
            let i = ((y * self.w + x) * 4) as usize;
            self.px[i..i + 4].copy_from_slice(&c);
        }

        /// A block from (`x0`, `y0`) to (`x1`, `y1`), not counting those.
        fn block(&mut self, (x0, y0): (u32, u32), (x1, y1): (u32, u32), c: [u8; 4]) {
            for y in y0..y1 {
                for x in x0..x1 {
                    self.set(x, y, c);
                }
            }
        }

        /// The outline of a box from (`x0`, `y0`) to (`x1`, `y1`), not counting those, `t` thick.
        fn frame(&mut self, (x0, y0): (u32, u32), (x1, y1): (u32, u32), t: u32, c: [u8; 4]) {
            self.block((x0, y0), (x1, y0 + t), c);
            self.block((x0, y1 - t), (x1, y1), c);
            self.block((x0, y0), (x0 + t, y1), c);
            self.block((x1 - t, y0), (x1, y1), c);
        }
    }

    /// Two boxes side by side in black on nothing, 200 x 120: the left one's inside from 24 to 96
    /// across and 24 to 96 down, the right one's from 104 to 176 across (they share the line at 96
    /// to 104).
    fn two_boxes() -> Picture {
        let mut lines = Picture::new(200, 120, CLEAR);
        lines.frame((20, 20), (180, 100), 4, BLACK);
        lines.block((96, 20), (104, 100), BLACK);
        lines
    }

    fn run(lines: &Picture, paint: &mut Picture, gap: u32) -> Magic {
        magic(&lines.px, &mut paint.px, lines.w, lines.h, gap)
    }

    #[test]
    fn each_shape_with_a_scribble_fills_with_its_colour_up_to_the_lines() {
        let lines = two_boxes();
        let mut paint = Picture::new(200, 120, CLEAR);
        paint.block((40, 50), (70, 60), RED);
        paint.block((130, 40), (140, 80), BLUE);
        let done = run(&lines, &mut paint, 8);
        assert_eq!(done.filled, 2);
        for (x, y) in [(24, 24), (60, 60), (95, 95), (24, 95)] {
            assert_eq!(paint.at(x, y), RED, "left at {x}, {y}");
        }
        for (x, y) in [(104, 24), (150, 60), (175, 95)] {
            assert_eq!(paint.at(x, y), BLUE, "right at {x}, {y}");
        }
        // nothing outside, nor on the lines' solid middle
        for (x, y) in [(5, 5), (190, 60), (100, 110), (100, 60), (21, 60)] {
            assert_eq!(paint.at(x, y), CLEAR, "outside at {x}, {y}");
        }
        // (and under each line's nearest pixel)
        assert_eq!(paint.at(23, 60), RED);
        assert_eq!(paint.at(96, 60), RED);
        assert_eq!(paint.at(103, 60), BLUE);
        assert_eq!(done.changed, Some([23, 23, 154, 74]));
    }

    #[test]
    fn a_shape_with_no_scribble_is_left_alone() {
        let lines = two_boxes();
        let mut paint = Picture::new(200, 120, CLEAR);
        paint.block((40, 50), (70, 60), RED);
        let done = run(&lines, &mut paint, 8);
        assert_eq!(done.filled, 1);
        assert_eq!(paint.at(60, 30), RED);
        assert_eq!(paint.at(150, 60), CLEAR);
    }

    #[test]
    fn a_shape_takes_the_colour_scribbled_most_inside_it() {
        let lines = two_boxes();
        let mut paint = Picture::new(200, 120, CLEAR);
        // 300 red pixels and 100 green
        paint.block((40, 40), (70, 50), RED);
        paint.block((40, 70), (50, 80), GREEN);
        run(&lines, &mut paint, 8);
        assert_eq!(paint.at(45, 75), RED);
        assert_eq!(paint.at(90, 90), RED);
    }

    #[test]
    fn a_scribble_crossing_a_line_a_little_gives_the_shape_beyond_it_nothing() {
        let lines = two_boxes();
        let mut paint = Picture::new(200, 120, CLEAR);
        // red over the shared line and 4 pixels into the right box (no further than half the gap)
        paint.block((40, 50), (108, 60), RED);
        paint.block((140, 40), (150, 80), BLUE);
        let done = run(&lines, &mut paint, 8);
        assert_eq!(done.filled, 2);
        assert_eq!(paint.at(30, 30), RED);
        assert_eq!(paint.at(106, 55), BLUE, "the red that crossed is filled over");
        assert_eq!(paint.at(170, 90), BLUE);
        // and with nothing else in the right box, it stays as it is
        let mut paint = Picture::new(200, 120, CLEAR);
        paint.block((40, 50), (108, 60), RED);
        assert_eq!(run(&lines, &mut paint, 8).filled, 1);
        assert_eq!(paint.at(150, 60), CLEAR);
        assert_eq!(paint.at(106, 55), RED, "the scribble there is left as it was");
    }

    #[test]
    fn the_page_round_the_drawing_is_never_filled() {
        let lines = two_boxes();
        let mut paint = Picture::new(200, 120, CLEAR);
        paint.block((2, 2), (15, 115), GREEN);
        let before = paint.px.clone();
        let done = run(&lines, &mut paint, 8);
        assert_eq!(done, Magic { filled: 0, changed: None });
        assert_eq!(paint.px, before);
        // and alongside a box filled, it stays as it was
        paint.block((40, 50), (70, 60), RED);
        assert_eq!(run(&lines, &mut paint, 8).filled, 1);
        assert_eq!(paint.at(190, 10), CLEAR);
        assert_eq!(paint.at(8, 60), GREEN);
    }

    #[test]
    fn a_shape_cut_off_by_the_picture_s_edge_counts_as_the_page() {
        // a box whose left side is the picture's own edge
        let mut lines = Picture::new(120, 80, CLEAR);
        lines.block((0, 20), (60, 24), BLACK);
        lines.block((0, 56), (60, 60), BLACK);
        lines.block((56, 20), (60, 60), BLACK);
        let mut paint = Picture::new(120, 80, CLEAR);
        paint.block((10, 30), (40, 50), RED);
        assert_eq!(run(&lines, &mut paint, 8).filled, 0);
        assert_eq!(paint.at(50, 40), CLEAR);
    }

    #[test]
    fn nothing_drawn_is_all_page_and_fills_nothing() {
        let lines = Picture::new(100, 100, CLEAR);
        let mut paint = Picture::new(100, 100, CLEAR);
        paint.block((40, 40), (60, 60), RED);
        assert_eq!(run(&lines, &mut paint, 8), Magic { filled: 0, changed: None });
    }

    #[test]
    fn magic_twice_changes_nothing_the_second_time() {
        let mut lines = two_boxes();
        // soft edges along the inside of the left box's lines
        for y in 24..96 {
            lines.set(24, y, [0, 0, 0, 90]);
            lines.set(95, y, [0, 0, 0, 140]);
        }
        let mut paint = Picture::new(200, 120, CLEAR);
        paint.block((40, 50), (70, 60), RED);
        // a crayon's: not solid anywhere
        paint.block((130, 40), (140, 80), [20, 45, 110, 128]);
        let first = run(&lines, &mut paint, 8);
        assert_eq!(first.filled, 2);
        let once = paint.px.clone();
        let again = run(&lines, &mut paint, 8);
        assert_eq!(again, Magic { filled: 2, changed: None });
        assert_eq!(paint.px, once);
    }

    #[test]
    fn colour_goes_under_the_lines_soft_edges_as_far_as_their_middle() {
        let mut lines = Picture::new(120, 120, CLEAR);
        // a box 8 thick, its alpha rising to the middle of each side and falling again
        let ramp = [60, 120, 200, 255, 255, 200, 120, 60];
        for (t, &a) in ramp.iter().enumerate() {
            let t = t as u32;
            let c = [0, 0, 0, a];
            for v in 20..100 {
                lines.set(20 + t, v, c);
                lines.set(92 + t, v, c);
                lines.set(v, 20 + t, c);
                lines.set(v, 92 + t, c);
            }
        }
        let mut paint = Picture::new(120, 120, CLEAR);
        paint.block((50, 50), (70, 70), BLUE);
        assert_eq!(run(&lines, &mut paint, 8).filled, 1);
        // inside the box, and under its soft edge up to the solid middle (23 and 24 across)
        for x in [24, 25, 26, 27, 60] {
            assert_eq!(paint.at(x, 60), BLUE, "at {x}");
        }
        // not past the middle, nor outside
        for x in [20, 21, 22, 23, 10] {
            assert_eq!(paint.at(x, 60), CLEAR, "at {x}");
        }
    }

    #[test]
    fn a_shape_whose_lines_don_t_quite_meet_still_fills_alone() {
        // a box with a 5 pixel gap in its top side, beside another box; gaps of 8 closed
        let mut lines = two_boxes();
        lines.block((50, 20), (55, 24), CLEAR);
        let mut paint = Picture::new(200, 120, CLEAR);
        paint.block((40, 50), (70, 60), RED);
        assert_eq!(run(&lines, &mut paint, 8).filled, 1);
        assert_eq!(paint.at(30, 90), RED);
        assert_eq!(paint.at(52, 24), RED, "the gap's inner half");
        assert_eq!(paint.at(52, 10), CLEAR, "the page beyond it");
        assert_eq!(paint.at(5, 60), CLEAR);
        // with no gap closing, the box is part of the page and fills nothing
        let mut paint = Picture::new(200, 120, CLEAR);
        paint.block((40, 50), (70, 60), RED);
        assert_eq!(run(&lines, &mut paint, 0).filled, 0);
    }

    #[test]
    fn a_shape_narrower_than_the_gap_all_over_is_a_shape_of_its_own() {
        // a stripe 6 pixels tall closed all round, gaps of 8
        let mut lines = Picture::new(120, 60, CLEAR);
        lines.frame((10, 20), (110, 34), 4, BLACK);
        let mut paint = Picture::new(120, 60, CLEAR);
        paint.block((30, 25), (60, 29), GREEN);
        let shapes = shapes(&lines.px, 120, 60, 8).unwrap();
        let stripe = shapes.shape[(26 * 120 + 50) as usize];
        assert!(!shapes.roomy[stripe as usize]);
        assert!(!shapes.outside[stripe as usize]);
        assert_eq!(run(&lines, &mut paint, 8).filled, 1);
        assert_eq!(paint.at(100, 29), GREEN);
        assert_eq!(paint.at(100, 10), CLEAR);
    }

    #[test]
    fn a_speck_is_no_scribble() {
        let lines = two_boxes();
        let mut paint = Picture::new(200, 120, CLEAR);
        paint.block((50, 50), (53, 55), RED);
        assert_eq!(run(&lines, &mut paint, 8).filled, 0);
        paint.block((50, 50), (54, 55), RED);
        assert_eq!(run(&lines, &mut paint, 8).filled, 1);
    }

    #[test]
    fn faint_marks_cast_no_votes() {
        let lines = two_boxes();
        let mut paint = Picture::new(200, 120, CLEAR);
        paint.block((40, 40), (80, 80), [50, 5, 5, 60]);
        assert_eq!(run(&lines, &mut paint, 8).filled, 0);
    }

    #[test]
    fn lines_on_white_paper_split_it_into_shapes_too() {
        let mut lines = Picture::new(200, 120, WHITE);
        lines.frame((20, 20), (180, 100), 4, BLACK);
        lines.block((96, 20), (104, 100), BLACK);
        let mut paint = Picture::new(200, 120, CLEAR);
        paint.block((130, 40), (140, 80), BLUE);
        assert_eq!(run(&lines, &mut paint, 8).filled, 1);
        assert_eq!(paint.at(104, 24), BLUE);
        assert_eq!(paint.at(103, 60), CLEAR, "nothing goes under a line on paper");
        assert_eq!(paint.at(60, 60), CLEAR);
    }

    #[test]
    fn a_wrong_size_does_nothing() {
        let lines = two_boxes();
        let mut short = vec![0u8; 16];
        assert_eq!(magic(&lines.px, &mut short, 200, 120, 8), Magic { filled: 0, changed: None });
        let mut paint = Picture::new(200, 120, CLEAR);
        assert_eq!(magic(&lines.px[..16], &mut paint.px, 200, 120, 8), Magic { filled: 0, changed: None });
        assert!(shapes(&[], 0, 0, 8).is_none());
    }

    #[test]
    fn a_colour_s_votes_average_its_solid_pixels() {
        let mut t = Tally::default();
        t.add([200, 10, 10], true);
        t.add([100, 10, 10], false);
        assert_eq!(t.colour(), [200, 10, 10]);
        let mut soft = Tally::default();
        soft.add([100, 10, 10], false);
        soft.add([103, 10, 10], false);
        assert_eq!(soft.colour(), [102, 10, 10]);
        assert_eq!(unpremultiplied([20, 45, 110, 128]), [40, 90, 219]);
        assert_eq!(most_common(&[CLEAR, BLACK, CLEAR]), CLEAR);
    }

    /// How long Magic scribble takes on a tablet-sized picture: about 60 shapes in a grid, each
    /// scribbled in. Run with `--ignored --nocapture` (and `--release` for a fair time).
    #[test]
    #[ignore]
    fn magic_on_a_large_picture_takes_well_under_a_second() {
        let (w, h) = (2400, 1600);
        let mut lines = Picture::new(w, h, CLEAR);
        for i in 0..=10 {
            lines.block((100 + i * 220, 100), (106 + i * 220, 1500), BLACK);
        }
        for j in 0..=6 {
            lines.block((100, 100 + j * 233), (2306, 106 + j * 233), BLACK);
        }
        let mut paint = Picture::new(w, h, CLEAR);
        for i in 0..10 {
            for j in 0..6 {
                let (x, y) = (150 + i * 220, 150 + j * 233);
                paint.block((x, y), (x + 80, y + 30), [(i * 25) as u8, (j * 40) as u8, 128, 255]);
            }
        }
        let started = std::time::Instant::now();
        let done = run(&lines, &mut paint, 24);
        println!("magic scribble on {w} x {h}: {} shapes in {} ms", done.filled, started.elapsed().as_millis());
        assert_eq!(done.filled, 60);
    }
}

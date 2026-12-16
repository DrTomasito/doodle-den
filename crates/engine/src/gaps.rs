//! A fill kept from going through gaps up to `gap` pixels wide in what bounds it, on a mask of a bit
//! a pixel: the places wider than that are rooms, each pixel goes with the room nearest it, and the
//! fill keeps the seed's room's pixels, so a gap parts down its middle. As it was when no gap parts
//! the fill.
//!
//! [`Closer`] is the Colour tools plugin's own (`plugins/colour-tools/src/colordrop/closer.rs`), as
//! it is there but for [`Closer::run`] in two steps, so the rooms can be looked at before the fill
//! is parted. [`close`] is what the engine asks: a [`Mask`]'s gaps closed from a seed, the seed's
//! room being the nearest one when the seed is itself somewhere no wider than the gap (a stroke
//! begun beside a line).
//!
//! Distances go by thirds of a pixel: 3 across or down, 4 diagonally. Rooms come of spreading the
//! walls by that measure's ball, a row at a time. They are told apart by their runs, so what they
//! cover costs nothing. Then the rest goes to the nearest room by a wave on the same measure, a word
//! at a time, touching only what it reaches. All of it fits in a few planes of a bit a pixel.

// every index here is worked out from the planes' own sizes (as in the plugin this comes from)
#![allow(clippy::indexing_slicing)]

use std::collections::VecDeque;

use crate::selection::Mask;

/// Steps between neighbouring pixels in thirds of a pixel: across or down, and diagonally.
const STEP: u32 = 3;
const DIAGONAL: u32 = 4;
/// The wave's times in turn: one for each it can be ahead by.
const SLOTS: usize = DIAGONAL as usize + 1;

pub struct Closer {
    pub w: usize,
    pub h: usize,
    /// Words a row.
    pub n: usize,
    pub gap: u32,
    pub seed: (usize, usize),
    /// Filled pixels, as they come in; used up by [`Closer::run`].
    pub filled: Vec<u64>,
    /// What to take out, as it goes back.
    pub gone: Vec<u64>,
}

/// Word index and bits, the top bit of `at` saying which room's wave it is.
#[derive(Clone, Copy)]
struct Wave {
    at: u32,
    bits: u64,
}

const OTHER: u32 = 1 << 31;

/// `from` spread one pixel either way into `to`.
fn spread(from: &[u64], to: &mut [u64]) {
    let n = from.len();
    for i in 0..n {
        let a = from[i];
        let carry_in = if i > 0 { from[i - 1] >> 63 } else { 0 };
        let carry_back = if i + 1 < n { from[i + 1] << 63 } else { 0 };
        to[i] = a | a << 1 | carry_in | a >> 1 | carry_back;
    }
}

impl Closer {
    pub fn new(w: usize, h: usize, seed: (usize, usize), gap: u32) -> Closer {
        let n = w.div_ceil(64);
        Closer { w, h, n, gap, seed, filled: vec![0; n * h], gone: Vec::new() }
    }

    fn is_filled(&self, x: usize, y: usize) -> bool {
        x < self.w && y < self.h && self.filled[y * self.n + x / 64] >> (x % 64) & 1 == 1
    }

    /// How wide the ball is at each row off its middle: the pixels no further than half the gap
    /// and a half, by the chamfer, from a wall aren't a room.
    fn ball(&self) -> Vec<usize> {
        let most = STEP * (self.gap + 1);
        let cost = |dx: u32, dy: u32| dx.max(dy) * STEP + dx.min(dy) * (DIAGONAL - STEP);
        let mut ball = Vec::new();
        let mut dy = 0;
        while 2 * cost(0, dy) <= most {
            let mut dx = 0;
            while 2 * cost(dx + 1, dy) <= most {
                dx += 1;
            }
            ball.push(dx as usize);
            dy += 1;
        }
        ball
    }

    /// The filled pixels further from every wall than the ball reaches.
    pub(crate) fn rooms(&self) -> Vec<u64> {
        let (n, h, w) = (self.n, self.h, self.w);
        let ball = self.ball();
        let reach = ball.len().saturating_sub(1);
        let widest = ball.first().copied().unwrap_or(0);
        let tail = if w % 64 == 0 { !0 } else { (1u64 << (w % 64)) - 1 };
        let span = 2 * reach + 1;
        // each row's walls spread 0..=widest pixels, for the rows in reach; an empty one is marked
        let mut ring = vec![0u64; span * (widest + 1) * n];
        let mut empty = vec![true; span];
        let mut rooms = vec![0u64; n * h];
        let mut near = vec![0u64; n];
        for row in 0..h + reach {
            if row < h {
                let slot = row % span;
                let base = slot * (widest + 1) * n;
                let mut any = 0;
                for i in 0..n {
                    let edge = if i + 1 == n { tail } else { !0 };
                    let wall = !self.filled[row * n + i] & edge;
                    ring[base + i] = wall;
                    any |= wall;
                }
                empty[slot] = any == 0;
                if any != 0 {
                    for k in 0..widest {
                        let (done, rest) = ring[base + k * n..].split_at_mut(n);
                        spread(done, &mut rest[..n]);
                    }
                }
            }
            if row < reach {
                continue;
            }
            let y = row - reach;
            near.fill(0);
            let (first, last) = (y.saturating_sub(reach), (y + reach).min(h - 1));
            for from in first..=last {
                let slot = from % span;
                if empty[slot] {
                    continue;
                }
                let k = ball[from.abs_diff(y)];
                let at = (slot * (widest + 1) + k) * n;
                for (o, v) in near.iter_mut().zip(&ring[at..at + n]) {
                    *o |= v;
                }
            }
            for i in 0..n {
                rooms[y * n + i] = self.filled[y * n + i] & !near[i];
            }
        }
        rooms
    }

    /// Takes out what goes with a room other than the seed's: whether anything does.
    pub fn run(&mut self) -> bool {
        let (sx, sy) = self.seed;
        if self.gap == 0 || !self.is_filled(sx, sy) {
            return false;
        }
        let rooms = self.rooms();
        self.part(rooms)
    }

    /// [`Closer::run`], the `rooms` (see [`Closer::rooms`]) worked out already.
    fn part(&mut self, rooms: Vec<u64>) -> bool {
        let (n, h) = (self.n, self.h);
        let (sx, sy) = self.seed;
        if self.gap == 0 || !self.is_filled(sx, sy) {
            return false;
        }

        // runs of each row, joined to what they touch above
        let mut runs: Vec<(u32, u32)> = Vec::new();
        let mut row_at: Vec<u32> = Vec::with_capacity(h + 1);
        let mut parent: Vec<u32> = Vec::new();
        fn find(parent: &mut [u32], mut a: u32) -> u32 {
            while parent[a as usize] != a {
                let up = parent[parent[a as usize] as usize];
                parent[a as usize] = up;
                a = up;
            }
            a
        }
        for y in 0..h {
            row_at.push(runs.len() as u32);
            let row = &rooms[y * n..(y + 1) * n];
            let mut open: Option<u32> = None;
            for (i, &word) in row.iter().enumerate() {
                let mut v = word;
                let mut at = 0;
                while at < 64 {
                    if open.is_some() {
                        // looking for the end of a run
                        let ones = (!v).trailing_zeros().min(64 - at);
                        at += ones;
                        v = if ones == 64 { 0 } else { v >> ones };
                        if at < 64 {
                            let start = open.take().unwrap_or(0);
                            runs.push((start, (i * 64) as u32 + at - 1));
                        }
                    } else {
                        if v == 0 {
                            break;
                        }
                        let zeros = v.trailing_zeros();
                        at += zeros;
                        v >>= zeros;
                        open = Some((i * 64) as u32 + at);
                    }
                }
            }
            if let Some(start) = open {
                runs.push((start, (n * 64) as u32 - 1));
            }
            let (start, end) = (row_at[y] as usize, runs.len());
            for r in start..end {
                parent.push(r as u32);
            }
            if y > 0 {
                let (mut a, a_end) = (row_at[y - 1] as usize, start);
                let mut b = start;
                while a < a_end && b < end {
                    let (ra, rb) = (runs[a], runs[b]);
                    if ra.0 <= rb.1 && rb.0 <= ra.1 {
                        let (pa, pb) = (find(&mut parent, a as u32), find(&mut parent, b as u32));
                        parent[pa.max(pb) as usize] = pa.min(pb);
                    }
                    if ra.1 < rb.1 {
                        a += 1;
                    } else {
                        b += 1;
                    }
                }
            }
        }
        row_at.push(runs.len() as u32);

        // the seed must be in a room, and some other room there must be
        let seed_run = (row_at[sy]..row_at[sy + 1]).find(|&r| {
            let (a, b) = runs[r as usize];
            a as usize <= sx && sx <= b as usize
        });
        let Some(seed_run) = seed_run else { return false };
        let seed_room = find(&mut parent, seed_run);
        let mut gone = vec![0u64; n * h];
        let mut parted = false;
        for y in 0..h {
            for r in row_at[y]..row_at[y + 1] {
                if find(&mut parent, r) == seed_room {
                    continue;
                }
                parted = true;
                let (a, b) = runs[r as usize];
                let (a, b) = (a as usize, b as usize);
                let (wa, wb) = (a / 64, b / 64);
                for i in wa..=wb {
                    let lo = if i == wa { !0u64 << (a % 64) } else { !0 };
                    let hi = if i == wb { !0u64 >> (63 - b % 64) } else { !0 };
                    gone[y * n + i] |= lo & hi;
                }
            }
        }
        if !parted {
            return false;
        }
        drop(runs);
        drop(parent);

        // what no room holds yet
        let mut free = std::mem::take(&mut self.filled);
        for (f, r) in free.iter_mut().zip(&rooms) {
            *f &= !r;
        }
        let mut ortho: [Vec<Wave>; SLOTS] = Default::default();
        let mut diag: [Vec<Wave>; SLOTS] = Default::default();
        let touches_free = |free: &[u64], i: usize| {
            let (y, x) = (i / n, i % n);
            let (y0, y1, x0, x1) = (y.saturating_sub(1), (y + 1).min(h - 1), x.saturating_sub(1), (x + 1).min(n - 1));
            (y0..=y1).any(|yy| (x0..=x1).any(|xx| free[yy * n + xx] != 0))
        };
        for i in 0..n * h {
            if rooms[i] != 0 && touches_free(&free, i) {
                let (seeded, other) = (rooms[i] & !gone[i], rooms[i] & gone[i]);
                for (at, bits) in [(i as u32, seeded), (i as u32 | OTHER, other)] {
                    if bits != 0 {
                        ortho[STEP as usize].push(Wave { at, bits });
                        diag[DIAGONAL as usize].push(Wave { at, bits });
                    }
                }
            }
        }
        drop(rooms);

        let mut t = 0usize;
        let mut idle = 0;
        while idle < SLOTS {
            t += 1;
            let slot = t % SLOTS;
            if ortho[slot].is_empty() && diag[slot].is_empty() {
                idle += 1;
                continue;
            }
            idle = 0;
            let (next_ortho, next_diag) = ((t + STEP as usize) % SLOTS, (t + DIAGONAL as usize) % SLOTS);
            let straight = std::mem::take(&mut ortho[slot]);
            let slanted = std::mem::take(&mut diag[slot]);
            let mut reach =
                |i: isize, bits: u64, side: u32, ortho: &mut [Vec<Wave>; SLOTS], diag: &mut [Vec<Wave>; SLOTS]| {
                    let Some(cell) = free.get_mut(i as usize).filter(|_| i >= 0 && bits != 0) else { return };
                    let add = *cell & bits;
                    if add == 0 {
                        return;
                    }
                    *cell &= !add;
                    if side != 0 {
                        gone[i as usize] |= add;
                    }
                    let at = i as u32 | side;
                    ortho[next_ortho].push(Wave { at, bits: add });
                    diag[next_diag].push(Wave { at, bits: add });
                };
            for e in &straight {
                let (side, i) = (e.at & OTHER, (e.at & !OTHER) as usize);
                let (x, b) = (i % n, e.bits);
                let i = i as isize;
                let row = n as isize;
                reach(i, b << 1 | b >> 1, side, &mut ortho, &mut diag);
                if x + 1 < n {
                    reach(i + 1, b >> 63, side, &mut ortho, &mut diag);
                }
                if x > 0 {
                    reach(i - 1, b << 63, side, &mut ortho, &mut diag);
                }
                reach(i - row, b, side, &mut ortho, &mut diag);
                reach(i + row, b, side, &mut ortho, &mut diag);
            }
            for e in &slanted {
                let (side, i) = (e.at & OTHER, (e.at & !OTHER) as usize);
                let (x, b) = (i % n, e.bits);
                let i = i as isize;
                let row = n as isize;
                for up in [i - row, i + row] {
                    reach(up, b << 1 | b >> 1, side, &mut ortho, &mut diag);
                    if x + 1 < n {
                        reach(up + 1, b >> 63, side, &mut ortho, &mut diag);
                    }
                    if x > 0 {
                        reach(up - 1, b << 63, side, &mut ortho, &mut diag);
                    }
                }
            }
        }
        self.gone = gone;
        true
    }
}

/// `mask`, a fill from `seed`, kept from going through gaps up to `gap` pixels wide in what bounds
/// it (the pixels it takes none of): what it took past such a gap is taken out, the gap parted down
/// its middle. Whether anything was. Where `seed` is itself somewhere no wider than the gap (beside
/// a line, in a corner), the room kept is the one nearest it through the fill. As it was with no
/// gap to close, no room to keep, or a seed the fill doesn't take.
pub fn close(mask: &mut Mask, seed: (u32, u32), gap: u32) -> bool {
    let (w, h) = (mask.width as usize, mask.height as usize);
    let (sx, sy) = (seed.0 as usize, seed.1 as usize);
    if gap == 0 || w == 0 || h == 0 || sx >= w || sy >= h || mask.data.len() < w * h {
        return false;
    }
    let mut closer = Closer::new(w, h, (sx, sy), gap);
    let n = closer.n;
    for (y, row) in mask.data.chunks(w).take(h).enumerate() {
        for (x, _) in row.iter().enumerate().filter(|(_, v)| **v > 0) {
            closer.filled[y * n + x / 64] |= 1 << (x % 64);
        }
    }
    if !closer.is_filled(sx, sy) {
        return false;
    }
    let rooms = closer.rooms();
    let Some(room) = nearest_room(&closer.filled, &rooms, (w, h), (sx, sy)) else { return false };
    closer.seed = room;
    if !closer.part(rooms) {
        return false;
    }
    for (y, row) in mask.data.chunks_mut(w).take(h).enumerate() {
        for (i, &word) in closer.gone[y * n..(y + 1) * n].iter().enumerate() {
            let mut bits = word;
            while bits != 0 {
                let x = i * 64 + bits.trailing_zeros() as usize;
                bits &= bits - 1;
                if let Some(v) = row.get_mut(x) {
                    *v = 0;
                }
            }
        }
    }
    true
}

/// The pixel of `rooms` nearest `seed` going through `filled` (planes of a bit a pixel, `w` x `h`),
/// by steps across and down: `seed` itself when it is in a room; none when the fill it is in holds
/// no room.
fn nearest_room(filled: &[u64], rooms: &[u64], (w, h): (usize, usize), seed: (usize, usize)) -> Option<(usize, usize)> {
    let n = w.div_ceil(64);
    let bit = |plane: &[u64], x: usize, y: usize| plane[y * n + x / 64] >> (x % 64) & 1 == 1;
    if !bit(filled, seed.0, seed.1) {
        return None;
    }
    if bit(rooms, seed.0, seed.1) {
        return Some(seed);
    }
    let mut seen = vec![0u64; n * h];
    seen[seed.1 * n + seed.0 / 64] |= 1 << (seed.0 % 64);
    let mut next = VecDeque::from([seed]);
    while let Some((x, y)) = next.pop_front() {
        for (nx, ny) in [(x.wrapping_sub(1), y), (x + 1, y), (x, y.wrapping_sub(1)), (x, y + 1)] {
            if nx >= w || ny >= h || !bit(filled, nx, ny) || bit(&seen, nx, ny) {
                continue;
            }
            if bit(rooms, nx, ny) {
                return Some((nx, ny));
            }
            seen[ny * n + nx / 64] |= 1 << (nx % 64);
            next.push_back((nx, ny));
        }
    }
    None
}

#[cfg(test)]
#[path = "gaps_oracle.rs"]
mod oracle;

#[cfg(test)]
mod tests {
    use super::oracle::close_gaps;
    use super::{Closer, close};
    use crate::selection::Mask;

    // ---- the plugin's own tests of the closer ----

    fn bits_of(mask: &Mask) -> Vec<u64> {
        let (w, h) = (mask.width as usize, mask.height as usize);
        let n = w.div_ceil(64);
        let mut bits = vec![0; n * h];
        for y in 0..h {
            for x in 0..w {
                if mask.data[y * w + x] > 0 {
                    bits[y * n + x / 64] |= 1 << (x % 64);
                }
            }
        }
        bits
    }

    /// `mask` as the rewrite leaves it.
    fn closed(mask: &Mask, seed: (u32, u32), gap: u32) -> Vec<u8> {
        let (w, h) = (mask.width as usize, mask.height as usize);
        let mut closer = Closer::new(w, h, (seed.0 as usize, seed.1 as usize), gap);
        closer.filled = bits_of(mask);
        let mut out = mask.data.clone();
        if closer.run() {
            for y in 0..h {
                for x in 0..w {
                    if closer.gone[y * closer.n + x / 64] >> (x % 64) & 1 == 1 {
                        out[y * w + x] = 0;
                    }
                }
            }
        }
        out
    }

    fn rect(data: &mut [u8], side: usize, x: std::ops::Range<usize>, y: std::ops::Range<usize>, value: u8) {
        for row in y {
            for col in x.clone() {
                data[row * side + col] = value;
            }
        }
    }

    /// Two rooms, a wall down the middle with an opening 4 tall.
    fn two_rooms(side: usize) -> Mask {
        let mut data = vec![255; side * side];
        rect(&mut data, side, side / 2..side / 2 + 6, 0..side, 0);
        rect(&mut data, side, side / 2..side / 2 + 6, side / 2..side / 2 + 4, 255);
        Mask { width: side as u32, height: side as u32, data }
    }

    /// A room each side, joined by a serpentine 4 wide, with dead-end slits in both.
    fn corridors(side: usize) -> Mask {
        let mut data = vec![255; side * side];
        let (third, two) = (side / 3, 2 * side / 3);
        rect(&mut data, side, third..third + 2, 0..side, 0);
        rect(&mut data, side, two..two + 2, 0..side, 0);
        let rows = side / 6;
        for k in 1..rows {
            let span = if k % 2 == 1 { third + 2..two - 8 } else { third + 10..two };
            rect(&mut data, side, span, k * 6..(k * 6 + 2).min(side), 0);
        }
        for x in (8..third).step_by(8).chain((two + 8..side).step_by(8)) {
            rect(&mut data, side, x..(x + 2).min(side), 3 * side / 4..side, 0);
        }
        rect(&mut data, side, third..third + 2, 1..5, 255);
        let last = (rows - 1) * 6 + 3;
        rect(&mut data, side, two..two + 2, last..(last + 3).min(side), 255);
        Mask { width: side as u32, height: side as u32, data }
    }

    /// A picture `w` x `h` all open but where `wall` says.
    fn rooms(w: u32, h: u32, wall: impl Fn(u32, u32) -> bool) -> Mask {
        let data = (0..w * h).map(|i| if wall(i % w, i / w) { 0 } else { 255 }).collect();
        Mask { width: w, height: h, data }
    }

    #[test]
    fn a_fill_stays_out_of_what_a_narrow_gap_joins_it_to() {
        // two rooms, the wall between them (column 14) open for two rows
        let two = rooms(30, 12, |x, y| x == 14 && !(5..7).contains(&y));
        let at = |m: &[u8], x: u32, y: u32| m[(y * 30 + x) as usize];
        // its own room filled to the wall, corners and the picture's edge too; none past the gap
        let kept = closed(&two, (3, 3), 2);
        assert!((0..12).all(|y| (0..14).all(|x| at(&kept, x, y) == 255)));
        assert!((0..12).all(|y| (15..30).all(|x| at(&kept, x, y) == 0)));
        // from the other room, the other way round
        let other = closed(&two, (25, 8), 2);
        assert!((0..12).all(|y| (15..30).all(|x| at(&other, x, y) == 255) && (0..14).all(|x| at(&other, x, y) == 0)));
        // a gap wider than asked: as it was
        let wide = rooms(30, 12, |x, y| x == 14 && !(2..9).contains(&y));
        assert_eq!(closed(&wide, (3, 3), 2), wide.data);
        // one room alone, and the soft edge of a fill kept as it was
        let mut one = rooms(20, 20, |x, _| x == 19);
        one.data[45] = 128;
        assert_eq!(closed(&one, (5, 5), 4), one.data);
    }

    #[test]
    fn two_rooms_part_as_the_rule_says() {
        for gap in [5, 8, 20] {
            let mask = two_rooms(200);
            assert_eq!(closed(&mask, (50, 50), gap), close_gaps(&mask, (50, 50), gap).data, "{gap}");
        }
    }

    #[test]
    fn long_corridors_part_as_the_rule_says() {
        let mask = corridors(300);
        assert_eq!(closed(&mask, (50, 30), 8), close_gaps(&mask, (50, 30), 8).data);
    }

    #[test]
    fn no_gap_or_a_seed_in_the_gap_leaves_it_as_it_was() {
        let mask = two_rooms(200);
        assert_eq!(closed(&mask, (50, 50), 0), mask.data);
        // no wider than the gap where the seed is: the opening itself
        assert_eq!(closed(&mask, (102, 101), 8), mask.data);
        // a gap wider than asked: it joins the rooms
        assert_eq!(closed(&mask, (50, 50), 2), mask.data);
        // the seed off the fill
        assert_eq!(closed(&mask, (102, 10), 8), mask.data);
    }

    #[test]
    fn a_width_not_a_whole_number_of_words_changes_nothing() {
        for side in [63, 64, 65, 127, 129, 191] {
            let mask = two_rooms(side);
            let seed = (side as u32 / 4, side as u32 / 4);
            assert_eq!(closed(&mask, seed, 6), close_gaps(&mask, seed, 6).data, "{side}");
        }
    }

    #[test]
    fn broken_lines_part_as_the_rule_says_but_for_ties() {
        let mut state = 0x9e37_79b9_7f4a_7c15_u64;
        let mut next = move |most: u64| {
            state ^= state << 13;
            state ^= state >> 7;
            state ^= state << 17;
            state % most
        };
        let side = 160_usize;
        let (mut differ, mut filled) = (0, 0);
        for _ in 0..60 {
            let mut data = vec![255_u8; side * side];
            for _ in 0..4 + next(14) {
                let (mut x, mut y) = (next(side as u64) as f32, next(side as u64) as f32);
                let angle = next(628) as f32 / 100.0;
                let mut open = 0;
                for _ in 0..60 + next(200) {
                    if open > 0 {
                        open -= 1;
                    } else if next(40) == 0 {
                        open = 2 + next(8);
                    } else if x >= 0.0 && y >= 0.0 && (x as usize) < side && (y as usize) < side {
                        data[y as usize * side + x as usize] = 0;
                    }
                    x += angle.cos();
                    y += angle.sin();
                }
            }
            let mask = Mask { width: side as u32, height: side as u32, data };
            let seed = (next(side as u64) as u32, next(side as u64) as u32);
            let gap = 1 + next(16) as u32;
            let (old, new) = (close_gaps(&mask, seed, gap).data, closed(&mask, seed, gap));
            differ += old.iter().zip(&new).filter(|(a, b)| a != b).count();
            filled += mask.data.iter().filter(|&&v| v > 0).count();
        }
        assert!(differ * 200 < filled, "{differ} of {filled}");
    }

    // ---- a mask's gaps closed from a seed ----

    /// A box drawn in a picture `side` square: lines 2 wide from 20 to `side - 20`, its top line
    /// open for `gap` pixels in the middle.
    fn leaky_box(side: u32, gap: u32) -> Mask {
        let (a, b) = (20, side - 20);
        let hole = side / 2 - gap / 2..side / 2 - gap / 2 + gap;
        rooms(side, side, |x, y| {
            let on = |v: u32| (a..a + 2).contains(&v) || (b - 2..b).contains(&v);
            let within = (a..b).contains(&x) && (a..b).contains(&y);
            within && (on(x) || on(y)) && !((a..a + 2).contains(&y) && hole.contains(&x))
        })
    }

    #[test]
    fn a_box_with_a_small_gap_keeps_a_fill_begun_in_it() {
        let side = 120;
        let mut mask = leaky_box(side, 6);
        let at = |m: &Mask, x: u32, y: u32| m.data[(y * side + x) as usize];
        assert!(close(&mut mask, (60, 60), 12));
        // inside to the lines, the corners too; nothing outside
        for (x, y) in [(60, 60), (23, 23), (97, 97), (23, 97), (60, 23)] {
            assert_eq!(at(&mask, x, y), 255, "inside at {x}, {y}");
        }
        for (x, y) in [(5, 5), (110, 60), (60, 110), (60, 5), (10, 110)] {
            assert_eq!(at(&mask, x, y), 0, "outside at {x}, {y}");
        }
        // begun outside, it keeps out of the box
        let mut outside = leaky_box(side, 6);
        assert!(close(&mut outside, (5, 5), 12));
        assert_eq!(at(&outside, 5, 5), 255);
        assert_eq!(at(&outside, 110, 110), 255);
        assert_eq!(at(&outside, 60, 60), 0);
        assert_eq!(at(&outside, 23, 97), 0);
    }

    #[test]
    fn a_seed_beside_a_line_keeps_to_the_room_nearest_it() {
        let side = 120;
        let at = |m: &Mask, x: u32, y: u32| m.data[(y * side + x) as usize];
        // a pixel from the box's left line, and in its corner: no room there, the box's is nearest
        for seed in [(22, 60), (22, 22), (97, 97)] {
            let mut mask = leaky_box(side, 6);
            assert!(close(&mut mask, seed, 12), "{seed:?}");
            assert_eq!(at(&mask, seed.0, seed.1), 255, "{seed:?}");
            assert_eq!(at(&mask, 60, 60), 255, "{seed:?}");
            assert_eq!(at(&mask, 5, 5), 0, "{seed:?}");
        }
        // a pixel outside the line: the outside's
        let mut mask = leaky_box(side, 6);
        assert!(close(&mut mask, (19, 60), 12));
        assert_eq!(at(&mask, 5, 5), 255);
        assert_eq!(at(&mask, 60, 60), 0);
    }

    #[test]
    fn a_wide_opening_or_nothing_to_close_leaves_a_mask_as_it_was() {
        let side = 120;
        // an opening wider than the gap asked: one room
        let mut wide = leaky_box(side, 40);
        let before = wide.clone();
        assert!(!close(&mut wide, (60, 60), 12));
        assert_eq!(wide, before);
        // no gap asked, a seed off the fill, a seed off the picture
        let mut mask = leaky_box(side, 6);
        let before = mask.clone();
        assert!(!close(&mut mask, (60, 60), 0));
        assert!(!close(&mut mask, (20, 60), 12), "on the line");
        assert!(!close(&mut mask, (side, 60), 12));
        assert_eq!(mask, before);
        // a closed shape too thin to hold a room: kept as the fill found it
        let mut thin = rooms(60, 60, |x, y| !((10..50).contains(&x) && (28..33).contains(&y)));
        let before = thin.clone();
        assert!(!close(&mut thin, (30, 30), 12));
        assert_eq!(thin, before);
        // an empty picture, and one whose pixels are short
        assert!(!close(&mut Mask::empty(0, 0), (0, 0), 12));
        let mut short = Mask { width: 10, height: 10, data: vec![255; 50] };
        assert!(!close(&mut short, (5, 5), 12));
    }

    #[test]
    fn the_soft_edge_of_a_fill_goes_with_its_room() {
        let side = 120;
        let mut mask = leaky_box(side, 6);
        let at = |x: u32, y: u32| (y * side + x) as usize;
        // a soft pixel on the inside of the box's line, and one on the outside
        mask.data[at(22, 60)] = 90;
        mask.data[at(19, 60)] = 90;
        assert!(close(&mut mask, (60, 60), 12));
        assert_eq!(mask.data[at(22, 60)], 90);
        assert_eq!(mask.data[at(19, 60)], 0);
    }
}

//! Pockets: little parts of a picture shut in by its lines, narrower than the gap the fill closes
//! all over and no bigger than the gap's square (see [`most`]): a speck the lines close off where
//! two of them cross or nearly meet (a pen line's soft end can ring one in). No fill reaches one
//! from beside it and no scribble is ever in one, so it stayed white with every shape round it
//! filled (bug B34). A pocket goes with the neighbour it shares the longest edge with: the one
//! nearest, through the lines, to most of its rim.
//!
//! Magic scribble gives a pocket with no scribble of its own its neighbour's colour (see
//! [`crate::scribble`]); a fill takes in the pockets that go with it ([`take_into`]), so a shape
//! filled and the page round it filled leave nothing white between them.

// every index here is worked out from the picture's own size (as in `gaps.rs`)
#![allow(clippy::indexing_slicing)]

use crate::selection::Mask;

/// No label: a line, or a pocket.
const NONE: u32 = u32::MAX;

/// The steps to a pixel's neighbours, in thirds of a pixel: 3 across or down, 4 diagonally.
const STEPS: [(isize, isize, u32); 8] =
    [(-1, 0, 3), (1, 0, 3), (0, -1, 3), (0, 1, 3), (-1, -1, 4), (1, -1, 4), (-1, 1, 4), (1, 1, 4)];

/// The most pixels a pocket has where gaps up to `gap` pixels wide are closed: the gap's square.
pub fn most(gap: u32) -> usize {
    (gap as usize).pow(2)
}

/// The neighbour sharing the longest edge with `pocket` (its pixels, indices into a `w` x `h`
/// picture): every pixel on its rim goes with the label (`whose`; none for a line or a pocket)
/// nearest it through what isn't the pocket, by steps of 3 across or down and 4 diagonally, no
/// further than `reach` pixels; the label most of the rim goes with (the same count: the lower).
/// None where nothing labelled is that near.
pub fn neighbour(pocket: &[usize], w: usize, h: usize, reach: u32, whose: &dyn Fn(usize) -> Option<u32>) -> Option<u32> {
    let (&first, count) = (pocket.first()?, w * h);
    if w == 0 || h == 0 || pocket.iter().any(|&i| i >= count) {
        return None;
    }
    // the window it looks in: the pocket's bounds and `reach` round them
    let (mut x0, mut y0, mut x1, mut y1) = (first % w, first / w, first % w, first / w);
    for &i in pocket {
        let (x, y) = (i % w, i / w);
        (x0, y0, x1, y1) = (x0.min(x), y0.min(y), x1.max(x), y1.max(y));
    }
    let r = reach as usize + 1;
    let (x0, y0, x1, y1) = (x0.saturating_sub(r), y0.saturating_sub(r), (x1 + r).min(w - 1), (y1 + r).min(h - 1));
    let (ww, wh) = (x1 - x0 + 1, y1 - y0 + 1);
    let local = |i: usize| (i / w - y0) * ww + (i % w - x0);
    let mut inside = vec![false; ww * wh];
    for &i in pocket {
        inside[local(i)] = true;
    }
    // a wave from every labelled pixel there through the lines (not through the pocket)
    let most_far = 3 * reach;
    let mut far = vec![u32::MAX; ww * wh];
    let mut label = vec![NONE; ww * wh];
    let mut lists: Vec<Vec<usize>> = vec![Vec::new(); most_far as usize + 1];
    for ly in 0..wh {
        for lx in 0..ww {
            let l = ly * ww + lx;
            if inside[l] {
                continue;
            }
            if let Some(id) = whose((y0 + ly) * w + x0 + lx) {
                far[l] = 0;
                label[l] = id;
                lists[0].push(l);
            }
        }
    }
    let step_to = |l: usize| {
        let (lx, ly) = ((l % ww) as isize, (l / ww) as isize);
        STEPS.iter().filter_map(move |&(dx, dy, step)| {
            let (nx, ny) = (lx + dx, ly + dy);
            (nx >= 0 && ny >= 0 && (nx as usize) < ww && (ny as usize) < wh).then(|| (ny as usize * ww + nx as usize, step))
        })
    };
    for d in 0..=most_far {
        let here = std::mem::take(&mut lists[d as usize]);
        for &l in &here {
            if far[l] != d {
                continue;
            }
            for (n, step) in step_to(l) {
                let to = d + step;
                // (a labelled pixel is where a wave starts, never one it goes through)
                if inside[n] || to > most_far || to >= far[n] || far[n] == 0 {
                    continue;
                }
                far[n] = to;
                label[n] = label[l];
                lists[to as usize].push(n);
            }
        }
    }
    // each rim pixel's nearest label
    let mut tally: Vec<(u32, u32)> = Vec::new();
    for &i in pocket {
        let l = local(i);
        let rim = step_to(l).any(|(n, step)| step == 3 && !inside[n]);
        if !rim {
            continue;
        }
        let best = step_to(l)
            .filter(|&(n, _)| !inside[n] && label[n] != NONE)
            .min_by_key(|&(n, step)| (far[n] + step, label[n]))
            .map(|(n, _)| label[n]);
        if let Some(id) = best {
            match tally.iter_mut().find(|(t, _)| *t == id) {
                Some((_, n)) => *n += 1,
                None => tally.push((id, 1)),
            }
        }
    }
    tally.into_iter().max_by_key(|&(id, n)| (n, std::cmp::Reverse(id))).map(|(id, _)| id)
}

/// Takes into `mask` (a fill, its gaps up to `gap` pixels wide closed) the pockets beside it that
/// go with it: `open(i)` is how much a fill takes pixel `i` (0 on a line), and a pocket is pixels
/// the fill didn't take, joined across and down, no more than [`most`] of them, off the picture's
/// edge. Each one's neighbours are the fill and everything else open there; it is taken where the
/// fill is the neighbour sharing the longest edge with it ([`neighbour`]), as much as `open` says.
/// Only within `gap` and a pixel of `within` (x, y, width, height; the mask's bounds if none),
/// where all a pocket of it can be. Whether it took any.
pub fn take_into(mask: &mut Mask, open: &dyn Fn(usize) -> u8, gap: u32, within: Option<[u32; 4]>) -> bool {
    let (w, h) = (mask.width as usize, mask.height as usize);
    if gap == 0 || w == 0 || h == 0 || mask.data.len() < w * h {
        return false;
    }
    let Some([bx, by, bw, bh]) = within.or_else(|| mask.bounds()) else { return false };
    let r = gap as usize + 1;
    let (x0, y0) = ((bx as usize).saturating_sub(r), (by as usize).saturating_sub(r));
    let (x1, y1) = ((bx as usize + bw as usize + r).min(w), (by as usize + bh as usize + r).min(h));
    if x0 >= x1 || y0 >= y1 {
        return false;
    }
    let (ww, wh) = (x1 - x0, y1 - y0);
    let most = most(gap);
    // 0 not looked at, 1 in a pocket, 2 in something bigger (or off the window)
    let mut state = vec![0u8; ww * wh];
    let free = |mask: &Mask, i: usize| open(i) > 0 && mask.data[i] == 0;
    let mut pockets: Vec<Vec<usize>> = Vec::new();
    let mut stack = Vec::new();
    for ly in 0..wh {
        for lx in 0..ww {
            let i = (y0 + ly) * w + x0 + lx;
            if state[ly * ww + lx] != 0 || !free(mask, i) {
                continue;
            }
            let mut part = Vec::new();
            let mut big = false;
            state[ly * ww + lx] = 2;
            stack.push((lx, ly));
            while let Some((lx, ly)) = stack.pop() {
                part.push((y0 + ly) * w + x0 + lx);
                // touching the window's edge: it may go on past it (and the picture's edge is
                // the page)
                if lx == 0 || ly == 0 || lx + 1 == ww || ly + 1 == wh {
                    big = true;
                }
                for (nx, ny) in [(lx.wrapping_sub(1), ly), (lx + 1, ly), (lx, ly.wrapping_sub(1)), (lx, ly + 1)] {
                    if nx >= ww || ny >= wh || state[ny * ww + nx] != 0 || !free(mask, (y0 + ny) * w + x0 + nx) {
                        continue;
                    }
                    state[ny * ww + nx] = 2;
                    stack.push((nx, ny));
                }
            }
            if !big && part.len() <= most {
                for &i in &part {
                    state[(i / w - y0) * ww + (i % w - x0)] = 1;
                }
                pockets.push(part);
            }
        }
    }
    if pockets.is_empty() {
        return false;
    }
    let in_pocket = |i: usize| {
        let (x, y) = (i % w, i / w);
        (x0..x1).contains(&x) && (y0..y1).contains(&y) && state[(y - y0) * ww + (x - x0)] == 1
    };
    let mut taken = Vec::new();
    for pocket in &pockets {
        let whose = |i: usize| {
            if mask.data[i] > 0 {
                Some(0)
            } else if open(i) > 0 && !in_pocket(i) {
                Some(1)
            } else {
                None
            }
        };
        if neighbour(pocket, w, h, gap, &whose) == Some(0) {
            taken.push(pocket);
        }
    }
    for &i in taken.iter().copied().flatten() {
        mask.data[i] = open(i);
    }
    !taken.is_empty()
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A picture `w` x `h` from rows of characters: `#` a line, `.` open, a digit that label.
    fn picture(rows: &[&str]) -> (usize, usize, Vec<char>) {
        let w = rows[0].len();
        (w, rows.len(), rows.iter().flat_map(|r| r.chars()).collect())
    }

    #[test]
    fn a_pocket_goes_with_the_neighbour_along_most_of_its_rim() {
        // a pocket (.) walled in, shape 1 along three sides, shape 2 along one
        let (w, h, px) = picture(&[
            "1111111", //
            "1#####1", //
            "1#...#1", //
            "1#...#1", //
            "1#####1", //
            "2222222", //
        ]);
        let pocket: Vec<usize> = (0..w * h).filter(|&i| px[i] == '.').collect();
        let whose = |i: usize| px[i].to_digit(10);
        assert_eq!(neighbour(&pocket, w, h, 4, &whose), Some(1));
        // nothing labelled within reach
        let (w, h, px) = picture(&["#####", "#...#", "#####"]);
        let pocket: Vec<usize> = (0..w * h).filter(|&i| px[i] == '.').collect();
        assert_eq!(neighbour(&pocket, w, h, 4, &|i| px[i].to_digit(10)), None);
    }

    #[test]
    fn a_fill_takes_in_a_pocket_beside_it_and_leaves_one_beside_another_shape() {
        // a fill (F) beside a pocket, and, beyond a line, open ground the fill didn't take
        let (w, h, px) = picture(&[
            "FFFFFFFFFFFFFFF", //
            "FFFFFFFFFFFFFFF", //
            "FF#####FFFFFFFF", //
            "FF#..#FFFFFFFFF", //
            "FF####FFFFFFFFF", //
            "FFFFFFFFFFFFFFF", //
            "###############", //
            "...............", //
            "....#####......", //
            "....#..#.......", //
            "....####.......", //
            "...............", //
        ]);
        let mut mask = Mask { width: w as u32, height: h as u32, data: px.iter().map(|&c| if c == 'F' { 200 } else { 0 }).collect() };
        let open = |i: usize| if px[i] == '#' { 0 } else { 255 };
        assert!(take_into(&mut mask, &open, 3, None));
        assert_eq!(mask.data[3 * w + 3], 255, "the pocket beside the fill");
        assert_eq!(mask.data[9 * w + 5], 0, "the pocket beside the open ground");
        assert_eq!(mask.data[8 * w + 2], 0, "the open ground");
        // a gap of 0 closes nothing, and nothing is a pocket
        let mut again = Mask { width: w as u32, height: h as u32, data: vec![0; w * h] };
        assert!(!take_into(&mut again, &open, 3, None));
        assert!(!take_into(&mut mask, &open, 0, None));
    }

    #[test]
    fn what_is_bigger_than_a_pocket_is_left_out() {
        // a closed part 4 x 4 beside the fill: 16 pixels, more than a gap of 3 holds
        let (w, h, px) = picture(&[
            "FFFFFFFFF", //
            "F######FF", //
            "F#....#FF", //
            "F#....#FF", //
            "F#....#FF", //
            "F#....#FF", //
            "F######FF", //
            "FFFFFFFFF", //
        ]);
        let mut mask = Mask { width: w as u32, height: h as u32, data: px.iter().map(|&c| if c == 'F' { 255 } else { 0 }).collect() };
        let open = |i: usize| if px[i] == '#' { 0 } else { 255 };
        assert!(!take_into(&mut mask, &open, 3, None));
        assert!(take_into(&mut mask, &open, 4, None));
        assert_eq!(mask.data[3 * w + 3], 255);
    }

    // ---- a coloring picture's corners: Magic scribble, then the page round it filled ----

    use crate::fill::{self, Flood};
    use crate::{gaps, scribble};

    const W: usize = 300;
    const GAP: u32 = 20;
    const BLUE: [u8; 4] = [40, 90, 220, 255];

    /// Lays a soft-edged pen line on `lines` (premultiplied RGBA8, black, `W` wide) from `a` to
    /// `b`, `r` pixels each side of its middle, tapering to `end` over its last `taper` pixels.
    fn line(lines: &mut [u8], a: (f32, f32), b: (f32, f32), r: f32, end: f32, taper: f32) {
        let (dx, dy) = (b.0 - a.0, b.1 - a.1);
        let len = (dx * dx + dy * dy).sqrt();
        for (i, px) in lines.chunks_exact_mut(4).enumerate() {
            let (x, y) = ((i % W) as f32 + 0.5, (i / W) as f32 + 0.5);
            let t = (((x - a.0) * dx + (y - a.1) * dy) / (len * len)).clamp(0.0, 1.0);
            let d = ((x - a.0 - t * dx).powi(2) + (y - a.1 - t * dy).powi(2)).sqrt();
            let along = (t * len).min(len - t * len);
            let rad = if along < taper { end + (r - end) * along / taper } else { r };
            let cover = ((rad + 0.5 - d).clamp(0.0, 1.0) * 255.0).round() as u8;
            px[3] = px[3].max(cover);
        }
    }

    /// Lays a ring on `lines` about `c`, from radius `inner` to `outer`, solid but for its soft
    /// rims: a pen line's wet-edged first touch, which shuts in a speck.
    fn ring(lines: &mut [u8], c: (f32, f32), inner: f32, outer: f32) {
        for (i, px) in lines.chunks_exact_mut(4).enumerate() {
            let (x, y) = ((i % W) as f32 + 0.5, (i / W) as f32 + 0.5);
            let d = ((x - c.0).powi(2) + (y - c.1).powi(2)).sqrt();
            let cover = ((d - inner + 0.5).min(outer + 0.5 - d).clamp(0.0, 1.0) * 255.0).round() as u8;
            px[3] = px[3].max(cover);
        }
    }

    /// Magic scribble with a scribble in the middle of the box, then a fill from the picture's
    /// corner (its gaps closed, its pockets taken in, under the lines' soft edges), as the app
    /// does them: the painted layer and the fill's mask.
    fn magic_then_page(lines: &[u8]) -> (Vec<u8>, Mask) {
        let h = lines.len() / 4 / W;
        let mut paint = vec![0u8; lines.len()];
        for y in 140..160 {
            for x in 140..160 {
                paint[(y * W + x) * 4..(y * W + x) * 4 + 4].copy_from_slice(&BLUE);
            }
        }
        assert_eq!(scribble::magic(lines, &mut paint, W as u32, h as u32, GAP).filled, 1);
        let flood = Flood::new(W as u32, h as u32, lines, (5, 5)).unwrap();
        let mut page = flood.mask(0.5);
        gaps::close(&mut page, (5, 5), GAP);
        take_into(&mut page, &flood.weigh(0.5), GAP, None);
        fill::under_edges(&mut page, lines);
        (paint, page)
    }

    /// The pixels neither under a line, nor painted, nor filled: what shows white.
    fn white(lines: &[u8], paint: &[u8], page: &Mask) -> Vec<(usize, usize)> {
        (0..page.data.len())
            .filter(|&i| u32::from(lines[i * 4 + 3]) + u32::from(paint[i * 4 + 3]) + u32::from(page.data[i]) < 200)
            .map(|i| (i % W, i / W))
            .collect()
    }

    #[test]
    fn a_box_whose_sides_stop_short_of_its_corners_leaves_no_white_speck() {
        let mut lines = vec![0u8; W * W * 4];
        let (a, b, short) = (60.0, 240.0, 11.0);
        line(&mut lines, (a + short, a), (b - short, a), 8.0, 2.0, 25.0);
        line(&mut lines, (b, a + short), (b, b - short), 8.0, 2.0, 25.0);
        line(&mut lines, (b - short, b), (a + short, b), 8.0, 2.0, 25.0);
        line(&mut lines, (a, b - short), (a, a + short), 8.0, 2.0, 25.0);
        // the bottom line's first touch rings in a speck in the lower right corner's gap
        ring(&mut lines, (b - 9.0, b - 9.0), 4.0, 7.0);
        let (paint, page) = magic_then_page(&lines);
        // the speck goes with the box, the box is blue to its lines, the page round it is filled
        assert_eq!(paint[((b as usize - 9) * W + b as usize - 9) * 4..][..4], BLUE, "the speck");
        assert_eq!(page.data[(b as usize - 9) * W + b as usize - 9], 0);
        assert_eq!(page.data[150 * W + 150], 0, "the box");
        assert_eq!(page.data[5 * W + 5], 255);
        assert_eq!(white(&lines, &paint, &page), Vec::<(usize, usize)>::new());
    }

    #[test]
    fn a_pocket_where_crossing_lines_meet_goes_with_the_shape_beside_it() {
        let mut lines = vec![0u8; W * W * 4];
        let (a, b, over) = (60.0, 240.0, 30.0);
        line(&mut lines, (a - over, a), (b + over, a + 4.0), 8.0, 2.0, 25.0);
        line(&mut lines, (b, a - over), (b - 3.0, b + over), 8.0, 2.0, 25.0);
        line(&mut lines, (b + over, b), (a - over, b - 5.0), 8.0, 2.0, 25.0);
        line(&mut lines, (a, b + over), (a + 4.0, a - over), 8.0, 2.0, 25.0);
        // a speck shut in in the box's top left corner, and one outside its lower right corner
        ring(&mut lines, (a + 13.0, a + 13.0), 3.0, 6.0);
        ring(&mut lines, (b + 12.0, b + 12.0), 3.0, 6.0);
        let (paint, page) = magic_then_page(&lines);
        let at = |x: f32, y: f32| y as usize * W + x as usize;
        assert_eq!(paint[at(a + 13.0, a + 13.0) * 4..][..4], BLUE, "the speck inside");
        assert_eq!(page.data[at(a + 13.0, a + 13.0)], 0);
        assert_eq!(paint[at(b + 12.0, b + 12.0) * 4 + 3], 0, "the speck outside");
        assert_eq!(page.data[at(b + 12.0, b + 12.0)], 255);
        assert_eq!(white(&lines, &paint, &page), Vec::<(usize, usize)>::new());
    }
}

//! Snip (kid app, M14): a swipe over a line of a lines' layer (dark strokes on a clear layer)
//! takes away the piece of line under it, back to where it meets another line or ends, and leaves
//! the line it met whole: the leftover bits where strokes cross or overshoot.
//!
//! Worked out on the layer's own pixels, in a window round the swipe (grown while the piece found
//! runs out of it):
//!
//! 1. The line's own pixels are those at least [`LINE_ALPHA`] opaque. They are thinned to a
//!    one-pixel skeleton (Zhang and Suen's thinning, then the corners it leaves taken off), whose
//!    branch points are where lines meet. Branch points close together (the two a crossing thins
//!    to, or a pinhole in a line makes) are one meeting place, and the short stubs a bump in a
//!    line's edge thins to are taken off ([`SPUR_SLACK`]).
//! 2. The skeleton between meeting places and ends is in pieces. Every pixel of the lines, their
//!    soft edges too, goes with the piece or meeting place nearest it through the lines.
//! 3. The pieces the swipe goes over (within `reach` of it, on their line and not inside a
//!    meeting place) are taken away: every pixel that goes with them, and a meeting place left
//!    with no piece. The lines kept are drawn back as they were where the piece joined them: each
//!    pixel near the piece taken keeps no more than the line kept would give it (a disc as wide as
//!    the line about each of its skeleton's pixels, its edge soft over a pixel), so the line met
//!    keeps its whole width and no grey crumbs are left.
//!
//! Where it goes wrong: lines drawn over and over (a sketchy line is many lines, each crossing
//! the others), and lines touching along their length (one wide line to the thinning).

// every index here is worked out from the picture's own size, checked as it comes in, in a grid
// with a clear pixel all round (as in `scribble.rs`)
#![allow(clippy::indexing_slicing)]

use std::cmp::Reverse;
use std::collections::BinaryHeap;

/// A pixel at least this opaque is a line's own (as Stay Inside has it).
pub const LINE_ALPHA: u8 = 128;

/// The window round the swipe to begin with, in pixels each way.
const FIRST_MARGIN: usize = 160;

/// A stub of the skeleton from a meeting place to an end is a bump in the line's edge, not a
/// line, while its end's disc keeps inside the meeting place's but for this many pixels.
const SPUR_SLACK: f32 = 1.5;

/// The steps through the lines to a pixel's neighbours: 5 across or down, 7 diagonally.
const STRAIGHT: u32 = 5;
const DIAGONAL: u32 = 7;

/// No owner (a pixel no piece or meeting place has).
const NONE: u32 = u32::MAX;

/// An owner that is a meeting place (its number in the other bits).
const NODE: u32 = 1 << 31;

/// What a snip did: how many pieces of line it took away, and the rectangle of the layer it
/// changed (x, y, width, height); none where nothing changed.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Snipped {
    pub pieces: u32,
    pub changed: Option<[u32; 4]>,
}

impl Snipped {
    const NOTHING: Snipped = Snipped { pieces: 0, changed: None };
}

/// The pieces of line `path` goes over (points in the layer's pixels; one point: a tap) taken
/// away from `pixels` (premultiplied RGBA8, `width` x `height`, rows top to bottom), back to the
/// lines they meet or their ends (see the module's notes). `reach`: how near the path a line must
/// come to be snipped, in pixels.
pub fn snip(pixels: &mut [u8], width: u32, height: u32, path: &[(f32, f32)], reach: f32) -> Snipped {
    let (w, h) = (width as usize, height as usize);
    if w == 0 || h == 0 || pixels.len() < w * h * 4 {
        return Snipped::NOTHING;
    }
    let path: Vec<(f32, f32)> = path.iter().copied().filter(|(x, y)| x.is_finite() && y.is_finite()).collect();
    if path.is_empty() {
        return Snipped::NOTHING;
    }
    let reach = if reach.is_finite() { reach.clamp(0.5, 64.0) } else { 2.0 };
    let (mut left, mut top, mut right, mut bottom) = (f32::MAX, f32::MAX, f32::MIN, f32::MIN);
    for &(x, y) in &path {
        left = left.min(x);
        top = top.min(y);
        right = right.max(x);
        bottom = bottom.max(y);
    }
    if right + reach < 0.0 || bottom + reach < 0.0 || left - reach > w as f32 || top - reach > h as f32 {
        return Snipped::NOTHING;
    }
    let mut margin = FIRST_MARGIN;
    loop {
        let grow = margin as f32 + reach + 1.0;
        let x0 = (left - grow).floor().clamp(0.0, w as f32) as usize;
        let y0 = (top - grow).floor().clamp(0.0, h as f32) as usize;
        let x1 = (right + grow).ceil().clamp(0.0, w as f32) as usize;
        let y1 = (bottom + grow).ceil().clamp(0.0, h as f32) as usize;
        if x1 <= x0 || y1 <= y0 {
            return Snipped::NOTHING;
        }
        let win = Window { x0, y0, w: x1 - x0, h: y1 - y0, full_w: w, full_h: h };
        match work(pixels, &win, &path, reach) {
            Work::Nothing => return Snipped::NOTHING,
            Work::Grow => margin = margin.saturating_mul(3),
            Work::Done(snipped) => return snipped,
        }
    }
}

/// A rectangle of the picture worked in, and the picture's size.
struct Window {
    x0: usize,
    y0: usize,
    w: usize,
    h: usize,
    full_w: usize,
    full_h: usize,
}

impl Window {
    /// Whether the window's edge at window pixel (`x`, `y`) is inside the picture (not its edge).
    fn edge_inside(&self, x: usize, y: usize) -> bool {
        (x == 0 && self.x0 > 0)
            || (y == 0 && self.y0 > 0)
            || (x + 1 == self.w && self.x0 + self.w < self.full_w)
            || (y + 1 == self.h && self.y0 + self.h < self.full_h)
    }
}

enum Work {
    /// The swipe went over no line.
    Nothing,
    /// A piece taken away runs out of the window: worked again in a bigger one.
    Grow,
    Done(Snipped),
}

/// The window's pixels, in a grid with a clear pixel all round, so every pixel of the window has
/// its 8 neighbours in it.
struct Grid {
    /// The grid's width (the window's and 2).
    pw: usize,
    alpha: Vec<u8>,
    /// A line's own pixel.
    ink: Vec<bool>,
    /// How far each pixel is from the nearest one not a line's own (Euclidean, pixel to pixel).
    dt: Vec<f32>,
}

impl Grid {
    fn read(pixels: &[u8], win: &Window) -> Grid {
        let pw = win.w + 2;
        let ph = win.h + 2;
        let mut alpha = vec![0u8; pw * ph];
        for y in 0..win.h {
            let row = (win.y0 + y) * win.full_w + win.x0;
            for x in 0..win.w {
                alpha[(y + 1) * pw + x + 1] = pixels[(row + x) * 4 + 3];
            }
        }
        let ink: Vec<bool> = alpha.iter().map(|&a| a >= LINE_ALPHA).collect();
        let dt = distances(&ink, pw, ph);
        Grid { pw, alpha, ink, dt }
    }

    /// The 8 neighbours of `p`, clockwise from the one above (P2..P9 as Zhang and Suen number them).
    fn around(&self, p: usize) -> [usize; 8] {
        let pw = self.pw;
        [p - pw, p - pw + 1, p + 1, p + pw + 1, p + pw, p + pw - 1, p - 1, p - pw - 1]
    }

    fn xy(&self, p: usize) -> (f32, f32) {
        ((p % self.pw) as f32, (p / self.pw) as f32)
    }

    fn dist(&self, a: usize, b: usize) -> f32 {
        let (ax, ay) = self.xy(a);
        let (bx, by) = self.xy(b);
        (ax - bx).hypot(ay - by)
    }
}

/// Euclidean distance of each pixel to the nearest pixel not set in `ink` (0 there), by
/// Felzenszwalb and Huttenlocher's two passes of lower envelopes of parabolas.
fn distances(ink: &[bool], pw: usize, ph: usize) -> Vec<f32> {
    const FAR: f64 = 1e12;
    let n = pw.max(ph);
    let mut f = vec![0f64; n];
    let mut d = vec![0f64; n];
    let mut v = vec![0usize; n];
    let mut z = vec![0f64; n + 1];
    let mut sq: Vec<f64> = ink.iter().map(|&i| if i { FAR } else { 0.0 }).collect();
    for x in 0..pw {
        for y in 0..ph {
            f[y] = sq[y * pw + x];
        }
        envelope(&f[..ph], &mut d[..ph], &mut v, &mut z);
        for y in 0..ph {
            sq[y * pw + x] = d[y];
        }
    }
    for y in 0..ph {
        f[..pw].copy_from_slice(&sq[y * pw..(y + 1) * pw]);
        envelope(&f[..pw], &mut d[..pw], &mut v, &mut z);
        sq[y * pw..(y + 1) * pw].copy_from_slice(&d[..pw]);
    }
    sq.iter().map(|&s| s.sqrt() as f32).collect()
}

/// One pass of [`distances`]: `d[q]` the least of `(q - p)² + f[p]` over every `p`.
fn envelope(f: &[f64], d: &mut [f64], v: &mut [usize], z: &mut [f64]) {
    let n = f.len();
    if n == 0 {
        return;
    }
    let mut k = 0usize;
    v[0] = 0;
    z[0] = f64::NEG_INFINITY;
    z[1] = f64::INFINITY;
    for q in 1..n {
        let qf = q as f64;
        loop {
            let p = v[k];
            let pf = p as f64;
            let s = ((f[q] + qf * qf) - (f[p] + pf * pf)) / (2.0 * qf - 2.0 * pf);
            if s <= z[k] && k > 0 {
                k -= 1;
                continue;
            }
            if s <= z[k] {
                // (k is 0: z[0] is minus infinity, so this is never so)
                v[0] = q;
                z[1] = f64::INFINITY;
                break;
            }
            k += 1;
            v[k] = q;
            z[k] = s;
            z[k + 1] = f64::INFINITY;
            break;
        }
    }
    k = 0;
    for (q, out) in d.iter_mut().enumerate() {
        while z[k + 1] < q as f64 {
            k += 1;
        }
        let p = v[k];
        let dq = q as f64 - p as f64;
        *out = dq * dq + f[p];
    }
}

/// The neighbours set of `p` in `on` (as [`Grid::around`] lists them).
fn ring(grid: &Grid, on: &[bool], p: usize) -> [bool; 8] {
    grid.around(p).map(|q| on[q])
}

/// How many of `r` are set, and how many times it goes from unset to set round the ring.
fn count(r: &[bool; 8]) -> (usize, usize) {
    let b = r.iter().filter(|&&s| s).count();
    let a = (0..8).filter(|&i| !r[i] && r[(i + 1) % 8]).count();
    (b, a)
}

/// The lines thinned to a skeleton one pixel wide (Zhang and Suen), then its corners taken off,
/// one at a time, so each skeleton pixel has a neighbour on each side only (see [`tidy`]).
fn thin(grid: &Grid) -> Vec<bool> {
    let mut on = grid.ink.clone();
    let mut active: Vec<usize> = (0..on.len()).filter(|&p| on[p]).collect();
    loop {
        let mut changed = false;
        for step in 0..2 {
            let gone: Vec<usize> = active
                .iter()
                .copied()
                .filter(|&p| {
                    if !on[p] {
                        return false;
                    }
                    let r = ring(grid, &on, p);
                    let (b, a) = count(&r);
                    let [p2, _, p4, _, p6, _, p8, _] = r;
                    let side = if step == 0 { !(p2 && p4 && p6) && !(p4 && p6 && p8) } else { !(p2 && p4 && p8) && !(p2 && p6 && p8) };
                    (2..=6).contains(&b) && a == 1 && side
                })
                .collect();
            changed |= !gone.is_empty();
            for p in gone {
                on[p] = false;
            }
        }
        active.retain(|&p| on[p]);
        if !changed {
            break;
        }
    }
    tidy(grid, &mut on);
    on
}

/// How many groups the set pixels of `r` make, joined across corners too (Yokoi's connectivity
/// number for 8-connected pictures): 1 where the pixel in the middle joins nothing.
fn groups(r: &[bool; 8]) -> usize {
    let off = |i: usize| !r[i % 8];
    [0, 2, 4, 6].iter().filter(|&&k| off(k) && !(off(k + 1) && off(k + 2))).count()
}

/// Skeleton pixels whose neighbours are joined without them (and that have two or more) taken
/// off, one at a time: the corners of its steps, which would look like branch points.
fn tidy(grid: &Grid, on: &mut [bool]) {
    loop {
        let mut changed = false;
        for p in 0..on.len() {
            if !on[p] {
                continue;
            }
            let r = ring(grid, on, p);
            if count(&r).0 >= 2 && groups(&r) == 1 {
                on[p] = false;
                changed = true;
            }
        }
        if !changed {
            break;
        }
    }
}

/// A piece of the skeleton between meeting places and ends.
struct Seg {
    pixels: Vec<usize>,
    /// Its pixels with one neighbour or none.
    ends: Vec<usize>,
    /// The meeting places it touches.
    nodes: Vec<u32>,
    /// How wide its line is: the middle of its pixels' distances (see [`Grid::dt`]).
    radius: f32,
}

/// A meeting place of pieces.
struct Node {
    pixels: Vec<usize>,
    /// Its pixel deepest in the lines, and how deep.
    centre: usize,
    radius: f32,
    segs: Vec<u32>,
}

/// The skeleton as pieces and meeting places.
struct Graph {
    segs: Vec<Seg>,
    nodes: Vec<Node>,
    /// Each skeleton pixel's piece, or [`NODE`] and its meeting place; [`NONE`] off the skeleton.
    owner: Vec<u32>,
}

/// The skeleton `on` in pieces: a pixel is a branch point where three or more ways go out of it,
/// or where `forced` says so; branch points touching are one meeting place.
fn build(grid: &Grid, on: &[bool], forced: &[bool]) -> Graph {
    let n = on.len();
    let mut owner = vec![NONE; n];
    let mut junction = vec![false; n];
    let mut neighbours = vec![0u8; n];
    for p in 0..n {
        if on[p] {
            // (the skeleton tidied, a pixel with three neighbours is where three ways go out)
            let b = count(&ring(grid, on, p)).0;
            neighbours[p] = b as u8;
            junction[p] = forced[p] || b >= 3;
        }
    }
    // a meeting place takes in the skeleton pixels touching it: else the ways out of it, touching
    // each other diagonally beside it, would be one piece
    let touching: Vec<usize> = (0..n).filter(|&p| on[p] && !junction[p] && grid.around(p).iter().any(|&q| junction[q])).collect();
    for p in touching {
        junction[p] = true;
    }
    // meeting places: branch points joined, and pieces: the rest joined
    let mut nodes = Vec::new();
    let mut segs = Vec::new();
    let mut stack = Vec::new();
    for start in 0..n {
        if !on[start] || owner[start] != NONE {
            continue;
        }
        let node = junction[start];
        let id = if node { NODE | nodes.len() as u32 } else { segs.len() as u32 };
        let mut pixels = Vec::new();
        owner[start] = id;
        stack.push(start);
        while let Some(p) = stack.pop() {
            pixels.push(p);
            for q in grid.around(p) {
                if on[q] && owner[q] == NONE && junction[q] == node {
                    owner[q] = id;
                    stack.push(q);
                }
            }
        }
        if node {
            let centre = pixels.iter().copied().max_by(|&a, &b| grid.dt[a].total_cmp(&grid.dt[b])).unwrap_or(start);
            nodes.push(Node { radius: grid.dt[centre], centre, pixels, segs: Vec::new() });
        } else {
            let ends = pixels.iter().copied().filter(|&p| neighbours[p] <= 1).collect();
            let mut depths: Vec<f32> = pixels.iter().map(|&p| grid.dt[p]).collect();
            depths.sort_by(f32::total_cmp);
            let radius = depths.get(depths.len() / 2).copied().unwrap_or(1.0);
            segs.push(Seg { pixels, ends, nodes: Vec::new(), radius });
        }
    }
    for (s, seg) in segs.iter_mut().enumerate() {
        for &p in &seg.pixels {
            for q in grid.around(p) {
                let o = owner[q];
                if o != NONE && o & NODE != 0 && !seg.nodes.contains(&(o & !NODE)) {
                    seg.nodes.push(o & !NODE);
                }
            }
        }
        for &k in &seg.nodes {
            if let Some(node) = nodes.get_mut(k as usize) {
                node.segs.push(s as u32);
            }
        }
    }
    Graph { segs, nodes, owner }
}

/// The skeleton of the window's lines in pieces, with the bridges between branch points close
/// together made part of one meeting place and the stubs of bumps taken off (see the module's
/// notes).
fn skeleton(grid: &Grid) -> Graph {
    let mut on = thin(grid);
    let mut forced = vec![false; on.len()];
    for _ in 0..12 {
        let g = build(grid, &on, &forced);
        let mut changed = false;
        for seg in &g.segs {
            // a bridge: no end, between meeting places, no longer than they are deep
            if !seg.ends.is_empty() || seg.nodes.is_empty() || seg.nodes.len() > 2 {
                continue;
            }
            let deep = seg.nodes.iter().filter_map(|&k| g.nodes.get(k as usize)).map(|n| n.radius).fold(0f32, f32::max);
            if seg.pixels.len() as f32 <= deep {
                for &p in &seg.pixels {
                    forced[p] = true;
                }
                changed = true;
            }
        }
        if changed {
            continue;
        }
        for seg in &g.segs {
            // a stub: from a meeting place to an end, the end's disc inside the meeting place's
            let ([tip], [k]) = (seg.ends.as_slice(), seg.nodes.as_slice()) else { continue };
            let Some(node) = g.nodes.get(*k as usize) else { continue };
            if grid.dist(*tip, node.centre) + grid.dt[*tip] <= node.radius + SPUR_SLACK {
                for &p in &seg.pixels {
                    on[p] = false;
                }
                changed = true;
            }
        }
        if !changed {
            return g;
        }
        tidy(grid, &mut on);
    }
    build(grid, &on, &forced)
}

/// Every pixel of the lines (soft edges too: any not clear) given the owner of the skeleton pixel
/// nearest it through the lines; [`NONE`] for those joined to no skeleton.
fn spread(grid: &Grid, g: &Graph) -> Vec<u32> {
    let n = grid.alpha.len();
    let mut label = vec![NONE; n];
    let mut cost = vec![u32::MAX; n];
    let mut heap = BinaryHeap::new();
    for p in 0..n {
        if g.owner[p] != NONE {
            cost[p] = 0;
            label[p] = g.owner[p];
            heap.push(Reverse((0u32, p)));
        }
    }
    while let Some(Reverse((c, p))) = heap.pop() {
        if c > cost[p] {
            continue;
        }
        for (i, q) in grid.around(p).into_iter().enumerate() {
            if grid.alpha[q] == 0 {
                continue;
            }
            let step = if i % 2 == 0 { STRAIGHT } else { DIAGONAL };
            let next = c + step;
            if next < cost[q] {
                cost[q] = next;
                label[q] = label[p];
                heap.push(Reverse((next, q)));
            }
        }
    }
    label
}

/// The pieces `path` (window pixels, a grid pixel's middle at its whole numbers less one) goes
/// over: a pixel of their line within `reach` of it, not inside a meeting place, and at least
/// half way in from the line's edge.
fn hits(grid: &Grid, g: &Graph, label: &[u32], path: &[(f32, f32)], reach: f32) -> Vec<bool> {
    let mut hit = vec![false; g.segs.len()];
    let mut seen = vec![false; grid.alpha.len()];
    let ph = grid.alpha.len() / grid.pw;
    let mut look = |cx: f32, cy: f32| {
        let r = reach.ceil() as isize;
        let (gx, gy) = (cx.round() as isize, cy.round() as isize);
        for y in gy - r..=gy + r {
            for x in gx - r..=gx + r {
                if x < 1 || y < 1 || x as usize >= grid.pw - 1 || y as usize >= ph - 1 {
                    continue;
                }
                if (x as f32 - cx).hypot(y as f32 - cy) > reach {
                    continue;
                }
                let p = y as usize * grid.pw + x as usize;
                if seen[p] || !grid.ink[p] {
                    continue;
                }
                seen[p] = true;
                let s = label[p];
                let Some(seg) = g.segs.get(s as usize).filter(|_| s & NODE == 0) else { continue };
                if grid.dt[p] < (seg.radius * 0.5).max(1.0) {
                    continue;
                }
                let inside = seg.nodes.iter().filter_map(|&k| g.nodes.get(k as usize)).any(|n| grid.dist(p, n.centre) < n.radius);
                if !inside {
                    hit[s as usize] = true;
                }
            }
        }
    };
    let mut last: Option<(f32, f32)> = None;
    for &(x, y) in path {
        match last {
            None => look(x, y),
            Some((lx, ly)) => {
                let steps = ((x - lx).hypot(y - ly) * 2.0).ceil().max(1.0) as usize;
                for i in 1..=steps {
                    let t = i as f32 / steps as f32;
                    look(lx + (x - lx) * t, ly + (y - ly) * t);
                }
            }
        }
        last = Some((x, y));
    }
    hit
}

/// A disc (grid pixels): a line's middle and how far out its edge is.
#[derive(Clone, Copy, Debug)]
struct Disc {
    x: f32,
    y: f32,
    r: f32,
}

/// Two ways out of a meeting place at least this far apart (the cosine of the angle between
/// them, 150 degrees) are one line going on through it.
const OPPOSITE: f32 = -0.866;

/// Piece `s`'s ways out of meeting place `k` (two for a loop from it back to it): each its pixels
/// in the order met walking from the meeting place along it, and how wide its line is.
fn ways_in(grid: &Grid, g: &Graph, s: u32, k: u32) -> Vec<(Vec<usize>, f32)> {
    let Some(seg) = g.segs.get(s as usize) else { return Vec::new() };
    let mine = |p: usize| g.owner[p] == s;
    let touching: Vec<usize> = seg.pixels.iter().copied().filter(|&p| grid.around(p).iter().any(|&q| g.owner[q] == NODE | k)).collect();
    let mut seen = vec![false; touching.len()];
    let mut out = Vec::new();
    for i in 0..touching.len() {
        if seen[i] {
            continue;
        }
        // the pixels touching it close together are one way out
        seen[i] = true;
        let mut group = vec![touching[i]];
        let mut j = 0;
        while j < group.len() {
            for (t, &q) in touching.iter().enumerate() {
                if !seen[t] && grid.dist(q, group[j]) < 2.5 {
                    seen[t] = true;
                    group.push(q);
                }
            }
            j += 1;
        }
        // walked along the piece from there, as far as it goes or 256 pixels
        let mut walked: Vec<usize> = group.clone();
        let mut on: std::collections::HashSet<usize> = group.into_iter().collect();
        let mut next = 0;
        while next < walked.len() && walked.len() < 256 {
            let p = walked[next];
            for q in grid.around(p) {
                if mine(q) && on.insert(q) {
                    walked.push(q);
                }
            }
            next += 1;
        }
        out.push((walked, seg.radius));
    }
    out
}

/// Where lines going from `a` the way `da` and from `b` the way `db` meet, both going forward, and
/// not far beyond the two (none for lines all but parallel).
fn meeting(a: Disc, da: (f32, f32), b: Disc, db: (f32, f32)) -> Option<(f32, f32)> {
    let cross = |u: (f32, f32), v: (f32, f32)| u.0 * v.1 - u.1 * v.0;
    let below = cross(da, db);
    if below.abs() < 0.05 {
        return None;
    }
    let ab = (b.x - a.x, b.y - a.y);
    let t = cross(ab, db) / below;
    let s = cross(ab, da) / below;
    let far = ab.0.hypot(ab.1) * 1.5 + 2.0;
    (t > 0.0 && s > 0.0 && t < far && s < far).then(|| (a.x + da.0 * t, a.y + da.1 * t))
}

/// The line's middle and width at skeleton pixel `p`, to a fraction of a pixel: of the lines
/// across it in 16 directions, the shortest from edge to edge (an edge where the opacity, read
/// between pixels, is half).
fn measure(grid: &Grid, p: usize) -> Option<Disc> {
    let (px, py) = grid.xy(p);
    let mut best: Option<(f32, f32, f32, f32)> = None;
    for i in 0..16 {
        let a = i as f32 * std::f32::consts::PI / 16.0;
        let (dx, dy) = (a.cos(), a.sin());
        let (Some(fwd), Some(back)) = (edge(grid, px, py, dx, dy), edge(grid, px, py, -dx, -dy)) else { continue };
        if best.is_none_or(|b| fwd + back < b.0) {
            best = Some((fwd + back, dx, dy, (fwd - back) / 2.0));
        }
    }
    let (across, dx, dy, shift) = best?;
    Some(Disc { x: px + dx * shift, y: py + dy * shift, r: across / 2.0 })
}

/// How far from (`x`, `y`) toward (`dx`, `dy`) the opacity falls below half; none within 64 pixels.
fn edge(grid: &Grid, x: f32, y: f32, dx: f32, dy: f32) -> Option<f32> {
    const HALF: f32 = 127.5;
    const STEP: f32 = 0.25;
    let mut before = sample(grid, x, y);
    if before < HALF {
        return Some(0.0);
    }
    let mut t = 0.0;
    while t < 64.0 {
        let next = sample(grid, x + dx * (t + STEP), y + dy * (t + STEP));
        if next < HALF {
            return Some(t + STEP * (before - HALF) / (before - next).max(1e-3));
        }
        before = next;
        t += STEP;
    }
    None
}

/// The opacity at (`x`, `y`) (grid pixels, a pixel's middle at whole numbers), read between pixels.
fn sample(grid: &Grid, x: f32, y: f32) -> f32 {
    let ph = grid.alpha.len() / grid.pw;
    let x = x.clamp(0.0, (grid.pw - 1) as f32);
    let y = y.clamp(0.0, (ph - 1) as f32);
    let (x0, y0) = (x.floor() as usize, y.floor() as usize);
    let (x1, y1) = ((x0 + 1).min(grid.pw - 1), (y0 + 1).min(ph - 1));
    let (fx, fy) = (x - x0 as f32, y - y0 as f32);
    let a = |x: usize, y: usize| grid.alpha[y * grid.pw + x] as f32;
    let top = a(x0, y0) * (1.0 - fx) + a(x1, y0) * fx;
    let bottom = a(x0, y1) * (1.0 - fx) + a(x1, y1) * fx;
    top * (1.0 - fy) + bottom * fy
}

/// How much of each pixel changing ([`Keep::cand`]) the lines kept give it (0..1): the most any of
/// the discs and capsules drawn give it, each soft over a pixel at its edge.
struct Keep<'a> {
    grid: &'a Grid,
    cand: &'a [bool],
    cover: Vec<f32>,
}

impl Keep<'_> {
    /// Whether a pixel changing is within `r` of `p`.
    fn any_near(&self, p: usize, r: f32) -> bool {
        let (x, y) = self.grid.xy(p);
        let mut any = false;
        self.each(x - r, y - r, x + r, y + r, |_, _, _| any = true);
        any
    }

    /// `f` for every pixel changing in the rectangle (grid pixels), with its middle.
    fn each(&self, x0: f32, y0: f32, x1: f32, y1: f32, mut f: impl FnMut(usize, f32, f32)) {
        let pw = self.grid.pw;
        let ph = self.cand.len() / pw;
        let (x0, y0) = (x0.floor().max(0.0) as usize, y0.floor().max(0.0) as usize);
        let (x1, y1) = ((x1.ceil().max(0.0) as usize).min(pw - 1), (y1.ceil().max(0.0) as usize).min(ph - 1));
        for y in y0..=y1 {
            for x in x0..=x1 {
                let q = y * pw + x;
                if self.cand[q] {
                    f(q, x as f32, y as f32);
                }
            }
        }
    }

    /// A line bent from `a` to `b` as a curve drawn toward `m` (a quadratic Bézier), in short pieces.
    fn bend(&mut self, a: Disc, m: (f32, f32), b: Disc) {
        const PIECES: usize = 12;
        let at = |t: f32| {
            let u = 1.0 - t;
            Disc {
                x: u * u * a.x + 2.0 * u * t * m.0 + t * t * b.x,
                y: u * u * a.y + 2.0 * u * t * m.1 + t * t * b.y,
                r: a.r + (b.r - a.r) * t,
            }
        };
        for i in 0..PIECES {
            self.capsule(at(i as f32 / PIECES as f32), at((i + 1) as f32 / PIECES as f32));
        }
    }

    fn disc(&mut self, d: Disc) {
        self.capsule(d, d);
    }

    /// A line from `a` to `b`, its width going from one's to the other's.
    fn capsule(&mut self, a: Disc, b: Disc) {
        let reach = a.r.max(b.r) + 1.5;
        let (dx, dy) = (b.x - a.x, b.y - a.y);
        let len2 = dx * dx + dy * dy;
        let mut cover = std::mem::take(&mut self.cover);
        self.each(a.x.min(b.x) - reach, a.y.min(b.y) - reach, a.x.max(b.x) + reach, a.y.max(b.y) + reach, |q, x, y| {
            let t = if len2 > 0.0 { (((x - a.x) * dx + (y - a.y) * dy) / len2).clamp(0.0, 1.0) } else { 0.0 };
            let d = (x - a.x - t * dx).hypot(y - a.y - t * dy);
            let r = a.r + (b.r - a.r) * t;
            let c = (r + 0.5 - d).clamp(0.0, 1.0);
            if c > cover[q] {
                cover[q] = c;
            }
        });
        self.cover = cover;
    }
}

fn work(pixels: &mut [u8], win: &Window, path: &[(f32, f32)], reach: f32) -> Work {
    let grid = Grid::read(pixels, win);
    if !grid.ink.iter().any(|&i| i) {
        return Work::Nothing;
    }
    let g = skeleton(&grid);
    let label = spread(&grid, &g);
    // the path in grid pixels: a picture pixel's middle is half a pixel in, the grid's one more
    let local: Vec<(f32, f32)> = path.iter().map(|&(x, y)| (x - win.x0 as f32 + 0.5, y - win.y0 as f32 + 0.5)).collect();
    let gone = hits(&grid, &g, &label, &local, reach);
    let pieces = gone.iter().filter(|&&s| s).count() as u32;
    if pieces == 0 {
        return Work::Nothing;
    }
    // a meeting place goes with its last piece
    let node_gone: Vec<bool> = g.nodes.iter().map(|n| !n.segs.is_empty() && n.segs.iter().all(|&s| gone[s as usize])).collect();
    let taken = |o: u32| -> bool {
        if o == NONE {
            false
        } else if o & NODE != 0 {
            node_gone.get((o & !NODE) as usize).copied().unwrap_or(false)
        } else {
            gone.get(o as usize).copied().unwrap_or(false)
        }
    };
    let n = grid.alpha.len();
    let pw = grid.pw;
    let ph = n / pw;
    // what changes: every pixel going with a piece taken away; and next to them, near a meeting
    // place they leave, the soft edge where the line kept and the piece ran together
    let mut cand: Vec<bool> = (0..n).map(|p| grid.alpha[p] > 0 && taken(label[p])).collect();
    let mut near = vec![false; n];
    // the meeting places kept that pieces taken leave, and how far round them things change
    let mut affected: Vec<(usize, f32)> = Vec::new();
    for (k, node) in g.nodes.iter().enumerate() {
        if node_gone[k] || !node.segs.iter().any(|&s| gone[s as usize]) {
            continue;
        }
        let widest = node.segs.iter().filter(|&&s| gone[s as usize]).filter_map(|&s| g.segs.get(s as usize)).map(|s| s.radius).fold(0f32, f32::max);
        let r = node.radius + widest + 2.0;
        affected.push((k, r));
        let (cx, cy) = grid.xy(node.centre);
        let ri = r.ceil() as isize;
        for y in (cy as isize - ri).max(0)..=(cy as isize + ri).min(ph as isize - 1) {
            for x in (cx as isize - ri).max(0)..=(cx as isize + ri).min(pw as isize - 1) {
                if (x as f32 - cx).hypot(y as f32 - cy) <= r {
                    near[y as usize * pw + x as usize] = true;
                }
            }
        }
    }
    for _ in 0..2 {
        let grown: Vec<usize> = (0..n)
            .filter(|&p| !cand[p] && near[p] && grid.alpha[p] > 0 && grid.around(p).iter().any(|&q| cand[q]))
            .collect();
        for p in grown {
            cand[p] = true;
        }
    }
    // a piece running out of the window: worked again in a bigger one
    let (mut bx0, mut by0, mut bx1, mut by1) = (usize::MAX, usize::MAX, 0usize, 0usize);
    for p in 0..n {
        if !cand[p] {
            continue;
        }
        let (x, y) = (p % pw, p / pw);
        if win.edge_inside(x - 1, y - 1) {
            return Work::Grow;
        }
        bx0 = bx0.min(x);
        by0 = by0.min(y);
        bx1 = bx1.max(x);
        by1 = by1.max(y);
    }
    if bx1 < bx0 {
        return Work::Nothing;
    }
    // how much of each pixel changing the lines kept give it (see [`Keep`])
    let mut keep = Keep { grid: &grid, cand: &cand, cover: vec![0f32; n] };
    let clean = |p: usize| affected.iter().all(|&(k, r)| g.nodes.get(k).is_none_or(|node| grid.dist(p, node.centre) > r));
    // the lines kept, away from the meeting places the pieces taken leave: a disc about each pixel
    // of their skeleton near what changes
    let widest_kept = g.segs.iter().enumerate().filter(|(s, _)| !gone[*s]).map(|(_, s)| s.radius).fold(0f32, f32::max);
    let pad = widest_kept.ceil() as usize + 3;
    let (sx0, sy0) = (bx0.saturating_sub(pad).max(1), by0.saturating_sub(pad).max(1));
    let (sx1, sy1) = ((bx1 + pad).min(pw - 2), (by1 + pad).min(ph - 2));
    for y in sy0..=sy1 {
        for x in sx0..=sx1 {
            let p = y * pw + x;
            let o = g.owner[p];
            if o == NONE || o & NODE != 0 || gone[o as usize] || !clean(p) {
                continue;
            }
            let Some(seg) = g.segs.get(o as usize) else { continue };
            if !keep.any_near(p, seg.radius + 3.0) {
                continue;
            }
            if let Some(d) = measure(&grid, p) {
                keep.disc(d);
            }
        }
    }
    // and across those meeting places: a line kept going on through it (two ways out nearly
    // opposite) drawn on from one side to the other, another drawn in to the middle
    for &(k, r) in &affected {
        let Some(node) = g.nodes.get(k) else { continue };
        let (cx, cy) = grid.xy(node.centre);
        // each line kept where it comes clear of the meeting place, and the way it goes in
        let entries: Vec<(Disc, (f32, f32))> = node
            .segs
            .iter()
            .filter(|&&s| !gone[s as usize])
            .flat_map(|&s| ways_in(&grid, &g, s, k as u32))
            .filter_map(|(path, radius)| {
                // (walked from the meeting place: the first pixel clear of it, and one further on)
                let at = path.iter().position(|&p| clean(p))?;
                if at as f32 > r + 2.0 * radius + 6.0 {
                    return None;
                }
                let e = measure(&grid, path[at])?;
                let further = path.get(at + (2.0 * radius + 4.0) as usize).or(path.last()).copied().filter(|&q| q != path[at]);
                let way = further.and_then(|q| measure(&grid, q)).map_or((cx - e.x, cy - e.y), |f| (e.x - f.x, e.y - f.y));
                let len = way.0.hypot(way.1);
                (len > 1e-3).then_some((e, (way.0 / len, way.1 / len)))
            })
            .collect();
        if entries.is_empty() {
            // (no line kept measured near it: the meeting place's own pixels as deep as it is)
            let kept = node.segs.iter().filter(|&&s| !gone[s as usize]).filter_map(|&s| g.segs.get(s as usize)).map(|s| s.radius).fold(0f32, f32::max);
            for &p in &node.pixels {
                let (x, y) = grid.xy(p);
                keep.disc(Disc { x, y, r: grid.dt[p].min(kept) - 0.5 });
            }
            continue;
        }
        let mut paired = vec![false; entries.len()];
        let mut through: Vec<(Disc, Disc)> = Vec::new();
        for i in 0..entries.len() {
            for j in i + 1..entries.len() {
                let ((a, (ax, ay)), (b, (bx, by))) = (entries[i], entries[j]);
                if ax * bx + ay * by <= OPPOSITE {
                    // (bent as the line bends: through where the two ways in meet, if they do)
                    match meeting(a, (ax, ay), b, (bx, by)) {
                        Some(m) => keep.bend(a, m, b),
                        None => keep.capsule(a, b),
                    }
                    through.push((a, b));
                    paired[i] = true;
                    paired[j] = true;
                }
            }
        }
        // a line ending at the meeting place drawn in to where it meets a line going through, else
        // to where it meets another line ending there (a corner), else to the middle
        let ending: Vec<(Disc, (f32, f32))> = entries.iter().zip(&paired).filter(|&(_, &p)| !p).map(|(&e, _)| e).collect();
        for (i, &(e, (dx, dy))) in ending.iter().enumerate() {
            let cross = |ux: f32, uy: f32, vx: f32, vy: f32| ux * vy - uy * vx;
            let meet = through
                .iter()
                .filter_map(|&(a, b)| {
                    let (sx, sy) = (b.x - a.x, b.y - a.y);
                    let below = cross(dx, dy, sx, sy);
                    if below.abs() < 1e-3 {
                        return None;
                    }
                    let t = cross(a.x - e.x, a.y - e.y, sx, sy) / below;
                    let u = cross(a.x - e.x, a.y - e.y, dx, dy) / below;
                    (t > 0.0 && (0.0..=1.0).contains(&u)).then_some(t)
                })
                .min_by(f32::total_cmp);
            let corner = || {
                ending
                    .iter()
                    .enumerate()
                    .filter(|&(j, _)| j != i)
                    .filter_map(|(_, &(f, way))| meeting(e, (dx, dy), f, way))
                    .min_by(|a, b| (a.0 - e.x).hypot(a.1 - e.y).total_cmp(&(b.0 - e.x).hypot(b.1 - e.y)))
            };
            let to = match (meet, meet.is_none().then(corner).flatten()) {
                (Some(t), _) => Disc { x: e.x + dx * t, y: e.y + dy * t, r: e.r },
                (None, Some((x, y))) => Disc { x, y, r: e.r },
                (None, None) => Disc { x: cx, y: cy, r: e.r },
            };
            keep.capsule(e, to);
        }
    }
    // each pixel changing kept no more than that
    let (mut cx0, mut cy0, mut cx1, mut cy1) = (usize::MAX, usize::MAX, 0usize, 0usize);
    for p in 0..n {
        if !cand[p] {
            continue;
        }
        let (x, y) = (p % pw - 1, p / pw - 1);
        let at = ((win.y0 + y) * win.full_w + win.x0 + x) * 4;
        let Some(px) = pixels.get_mut(at..at + 4) else { continue };
        let a = px[3] as f32;
        let most = keep.cover[p] * 255.0;
        if a <= most || a == 0.0 {
            continue;
        }
        let scale = most / a;
        let before = [px[0], px[1], px[2], px[3]];
        for c in px.iter_mut() {
            *c = (*c as f32 * scale).round().clamp(0.0, 255.0) as u8;
        }
        if before != [px[0], px[1], px[2], px[3]] {
            cx0 = cx0.min(win.x0 + x);
            cy0 = cy0.min(win.y0 + y);
            cx1 = cx1.max(win.x0 + x);
            cy1 = cy1.max(win.y0 + y);
        }
    }
    let changed = (cx1 >= cx0).then(|| [cx0 as u32, cy0 as u32, (cx1 - cx0 + 1) as u32, (cy1 - cy0 + 1) as u32]);
    Work::Done(Snipped { pieces, changed })
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A clear picture `w` x `h`, black lines drawn on it with soft edges.
    struct Picture {
        w: u32,
        h: u32,
        px: Vec<u8>,
    }

    impl Picture {
        fn new(w: u32, h: u32) -> Picture {
            Picture { w, h, px: vec![0; (w * h * 4) as usize] }
        }

        fn alpha(&self, x: u32, y: u32) -> u8 {
            self.px[((y * self.w + x) * 4 + 3) as usize]
        }

        /// A line from `a` to `b` with round ends, `r` pixels out from its middle, its edge soft
        /// over a pixel (as a brush's is).
        fn line(&mut self, a: (f32, f32), b: (f32, f32), r: f32) -> &mut Self {
            let (x0, x1) = ((a.0.min(b.0) - r - 2.0).max(0.0) as u32, ((a.0.max(b.0) + r + 2.0) as u32).min(self.w - 1));
            let (y0, y1) = ((a.1.min(b.1) - r - 2.0).max(0.0) as u32, ((a.1.max(b.1) + r + 2.0) as u32).min(self.h - 1));
            for y in y0..=y1 {
                for x in x0..=x1 {
                    let (px, py) = (x as f32 + 0.5, y as f32 + 0.5);
                    let (dx, dy) = (b.0 - a.0, b.1 - a.1);
                    let len2 = dx * dx + dy * dy;
                    let t = if len2 > 0.0 { (((px - a.0) * dx + (py - a.1) * dy) / len2).clamp(0.0, 1.0) } else { 0.0 };
                    let d = (px - a.0 - t * dx).hypot(py - a.1 - t * dy);
                    let c = ((r + 0.5 - d).clamp(0.0, 1.0) * 255.0).round() as u8;
                    let i = ((y * self.w + x) * 4 + 3) as usize;
                    if c > self.px[i] {
                        self.px[i] = c;
                    }
                }
            }
            self
        }

        fn snip(&mut self, path: &[(f32, f32)]) -> Snipped {
            snip(&mut self.px, self.w, self.h, path, 3.0)
        }
    }

    /// The pixels where `a` and `b` differ by more than `by` in opacity, outside `except` (a
    /// circle: middle and radius).
    fn differing(a: &Picture, b: &Picture, by: u8, except: &[((f32, f32), f32)]) -> Vec<(u32, u32, u8, u8)> {
        let mut out = Vec::new();
        for y in 0..a.h {
            for x in 0..a.w {
                let (p, q) = (a.alpha(x, y), b.alpha(x, y));
                let (fx, fy) = (x as f32 + 0.5, y as f32 + 0.5);
                if except.iter().any(|&((cx, cy), r)| (fx - cx).hypot(fy - cy) <= r) {
                    continue;
                }
                if p.abs_diff(q) > by {
                    out.push((x, y, p, q));
                }
            }
        }
        out
    }

    /// `got` is `want` but near the crossings (`at`, `near` pixels round): no pixel differs by
    /// more than a level or two elsewhere (no crumb left, the lines kept untouched), and near
    /// them by no more than half the way (the line met drawn back a little wider or narrower).
    fn alike(got: &Picture, want: &Picture, at: &[(f32, f32)], near: f32) {
        let except: Vec<_> = at.iter().map(|&c| (c, near)).collect();
        let far = differing(got, want, 2, &except);
        assert!(far.is_empty(), "differ away from the crossings: {:?}", &far[..far.len().min(12)]);
        let close = differing(got, want, 140, &[]);
        assert!(close.is_empty(), "differ near the crossings: {:?}", &close[..close.len().min(12)]);
    }

    const R: f32 = 4.3;

    #[test]
    fn an_overshoot_past_a_t_is_taken_off_and_the_line_crossed_kept_whole() {
        let mut got = Picture::new(160, 140);
        got.line((10.0, 70.0), (150.0, 70.0), R).line((80.0, 120.0), (80.0, 40.0), R);
        let mut want = Picture::new(160, 140);
        want.line((10.0, 70.0), (150.0, 70.0), R).line((80.0, 120.0), (80.0, 70.0), R);
        let done = got.snip(&[(70.0, 50.0), (90.0, 52.0)]);
        assert_eq!(done.pieces, 1);
        assert!(done.changed.is_some());
        alike(&got, &want, &[(80.0, 70.0)], R * 2.0 + 2.0);
        // the line crossed still solid all along its middle, over the crossing too
        for x in 12..148 {
            assert_eq!(got.alpha(x, 70), 255, "a hole in the line crossed at {x}");
            assert!(got.alpha(x, 67) >= 250 && got.alpha(x, 73) >= 250, "the line crossed thinner at {x}");
        }
        // nothing of the overshoot left above it
        for y in 30..64 {
            for x in 70..91 {
                assert!(got.alpha(x, y) <= 2, "a crumb at {x}, {y}: {}", got.alpha(x, y));
            }
        }
    }

    #[test]
    fn a_tap_on_a_free_end_takes_it_back_to_the_crossing() {
        // a cross, its lower arm long: tapped near the arm's far end
        let mut got = Picture::new(160, 200);
        got.line((10.0, 60.0), (150.0, 60.0), R).line((80.0, 20.0), (80.0, 190.0), R);
        let mut want = Picture::new(160, 200);
        want.line((10.0, 60.0), (150.0, 60.0), R).line((80.0, 20.0), (80.0, 60.0), R);
        let done = got.snip(&[(81.0, 175.0)]);
        assert_eq!(done.pieces, 1);
        alike(&got, &want, &[(80.0, 60.0)], R * 2.0 + 2.0);
        // the arm above the crossing is still there, to its end
        for y in 22..56 {
            assert_eq!(got.alpha(80, y), 255, "the upper arm lost at {y}");
        }
    }

    #[test]
    fn the_piece_between_two_crossings_of_a_hash_is_taken_off() {
        let mut got = Picture::new(160, 160);
        let mut want = Picture::new(160, 160);
        for p in [&mut got, &mut want] {
            p.line((50.0, 15.0), (50.0, 145.0), R).line((110.0, 15.0), (110.0, 145.0), R).line((15.0, 110.0), (145.0, 110.0), R);
        }
        got.line((15.0, 50.0), (145.0, 50.0), R);
        // the top line kept outside the two crossings
        want.line((15.0, 50.0), (50.0, 50.0), R).line((110.0, 50.0), (145.0, 50.0), R);
        let done = got.snip(&[(80.0, 40.0), (81.0, 60.0)]);
        assert_eq!(done.pieces, 1);
        alike(&got, &want, &[(50.0, 50.0), (110.0, 50.0)], R * 2.0 + 2.0);
        for y in 17..143 {
            assert_eq!(got.alpha(50, y), 255, "a hole in the left line at {y}");
            assert_eq!(got.alpha(110, y), 255, "a hole in the right line at {y}");
        }
    }

    #[test]
    fn a_slanting_crossing_takes_off_only_the_arm_swiped() {
        let mut got = Picture::new(200, 200);
        got.line((20.0, 20.0), (180.0, 180.0), R).line((20.0, 180.0), (180.0, 20.0), R);
        let mut want = Picture::new(200, 200);
        want.line((20.0, 20.0), (180.0, 180.0), R).line((20.0, 180.0), (100.0, 100.0), R);
        // across the arm up and to the right
        let done = got.snip(&[(140.0, 45.0), (155.0, 60.0)]);
        assert_eq!(done.pieces, 1);
        alike(&got, &want, &[(100.0, 100.0)], R * 3.0 + 2.0);
        for i in 22..178 {
            assert_eq!(got.alpha(i, i), 255, "a hole in the other line at {i}");
        }
    }

    #[test]
    fn a_swipe_on_no_line_does_nothing() {
        let mut got = Picture::new(120, 120);
        got.line((10.0, 60.0), (110.0, 60.0), R).line((60.0, 10.0), (60.0, 110.0), R);
        let before = got.px.clone();
        assert_eq!(got.snip(&[(20.0, 20.0), (40.0, 35.0)]), Snipped::NOTHING);
        assert_eq!(got.snip(&[(30.0, 90.0)]), Snipped::NOTHING);
        assert!(got.px == before);
        // nor on a clear picture, or off it
        let mut clear = Picture::new(50, 50);
        assert_eq!(clear.snip(&[(10.0, 10.0), (40.0, 40.0)]), Snipped::NOTHING);
        assert_eq!(got.snip(&[(-500.0, -500.0)]), Snipped::NOTHING);
        assert_eq!(got.snip(&[]), Snipped::NOTHING);
        assert_eq!(got.snip(&[(f32::NAN, 3.0)]), Snipped::NOTHING);
    }

    #[test]
    fn a_tap_right_on_a_crossing_does_nothing() {
        let mut got = Picture::new(120, 120);
        got.line((10.0, 60.0), (110.0, 60.0), R).line((60.0, 10.0), (60.0, 110.0), R);
        let before = got.px.clone();
        assert_eq!(got.snip(&[(60.0, 60.0)]).pieces, 0);
        assert!(got.px == before);
    }

    #[test]
    fn a_line_meeting_nothing_goes_whole() {
        let mut got = Picture::new(120, 80);
        got.line((10.0, 40.0), (110.0, 40.0), R);
        let done = got.snip(&[(30.0, 30.0), (30.0, 50.0)]);
        assert_eq!(done.pieces, 1);
        assert!(got.px.chunks(4).all(|p| p[3] == 0));
    }

    #[test]
    fn a_piece_running_far_out_of_the_first_window_goes_to_its_end() {
        // a long line crossed near its left end, snipped near its right end, 900 pixels away
        let mut got = Picture::new(1100, 120);
        got.line((20.0, 60.0), (1080.0, 60.0), R).line((100.0, 10.0), (100.0, 110.0), R);
        let mut want = Picture::new(1100, 120);
        want.line((20.0, 60.0), (100.0, 60.0), R).line((100.0, 10.0), (100.0, 110.0), R);
        let done = got.snip(&[(1000.0, 50.0), (1000.0, 70.0)]);
        assert_eq!(done.pieces, 1);
        alike(&got, &want, &[(100.0, 60.0)], R * 2.0 + 2.0);
    }

    #[test]
    fn a_bumpy_hand_drawn_line_snips_as_one() {
        // a line made of stamps of changing size (as a pressed pen draws), with an overshoot
        let mut got = Picture::new(200, 140);
        let mut x = 10.0;
        let mut i = 0;
        while x < 190.0 {
            let r = R + [0.0, 0.8, -0.5, 1.2, 0.3][i % 5];
            got.line((x, 70.0), (x + 2.0, 70.0), r);
            x += 2.0;
            i += 1;
        }
        got.line((100.0, 120.0), (100.0, 35.0), R);
        let done = got.snip(&[(90.0, 45.0), (110.0, 46.0)]);
        assert_eq!(done.pieces, 1);
        for y in 25..62 {
            for x in 88..113 {
                assert!(got.alpha(x, y) <= 2, "a crumb at {x}, {y}");
            }
        }
        for x in 12..188 {
            assert_eq!(got.alpha(x, 70), 255, "a hole in the line at {x}");
        }
        for y in 78..118 {
            assert_eq!(got.alpha(100, y), 255, "the stem below lost at {y}");
        }
    }

    #[test]
    fn a_swipe_over_two_overshoots_takes_both() {
        let mut got = Picture::new(200, 120);
        got.line((10.0, 70.0), (190.0, 70.0), R).line((60.0, 110.0), (60.0, 35.0), R).line((140.0, 110.0), (140.0, 35.0), R);
        let done = got.snip(&[(40.0, 48.0), (160.0, 48.0)]);
        assert_eq!(done.pieces, 2);
        for x in 10..190 {
            for y in 30..62 {
                assert!(got.alpha(x, y) <= 2, "a crumb at {x}, {y}");
            }
        }
    }

    #[test]
    fn thick_lines_snip_as_thin_ones_do() {
        let r = 11.3;
        let mut got = Picture::new(260, 220);
        got.line((20.0, 120.0), (240.0, 120.0), r).line((130.0, 200.0), (130.0, 40.0), r);
        let mut want = Picture::new(260, 220);
        want.line((20.0, 120.0), (240.0, 120.0), r).line((130.0, 200.0), (130.0, 120.0), r);
        let done = got.snip(&[(110.0, 60.0), (150.0, 62.0)]);
        assert_eq!(done.pieces, 1);
        alike(&got, &want, &[(130.0, 120.0)], r * 2.0 + 2.0);
    }

    #[test]
    fn the_poking_corners_of_a_box_come_off_one_by_one() {
        // a box drawn as four lines, each running a little past the next
        let mut got = Picture::new(200, 200);
        got.line((30.0, 50.0), (170.0, 50.0), R)
            .line((150.0, 30.0), (150.0, 170.0), R)
            .line((170.0, 150.0), (30.0, 150.0), R)
            .line((50.0, 170.0), (50.0, 30.0), R);
        let mut want = Picture::new(200, 200);
        want.line((50.0, 50.0), (150.0, 50.0), R).line((150.0, 50.0), (150.0, 150.0), R).line((150.0, 150.0), (50.0, 150.0), R).line((50.0, 150.0), (50.0, 50.0), R);
        let corners = [(50.0, 50.0), (150.0, 50.0), (150.0, 150.0), (50.0, 150.0)];
        // each poke swiped across (eight of them, two a corner)
        for (path, n) in [
            (vec![(36.0, 42.0), (36.0, 58.0)], 1),
            (vec![(42.0, 36.0), (58.0, 36.0)], 1),
            (vec![(164.0, 42.0), (164.0, 58.0)], 1),
            (vec![(142.0, 36.0), (158.0, 36.0)], 1),
            (vec![(164.0, 142.0), (164.0, 158.0)], 1),
            (vec![(142.0, 164.0), (158.0, 164.0)], 1),
            (vec![(36.0, 142.0), (36.0, 158.0)], 1),
            (vec![(42.0, 164.0), (58.0, 164.0)], 1),
        ] {
            assert_eq!(got.snip(&path).pieces, n, "swiped {path:?}");
        }
        alike(&got, &want, &corners, R * 2.0 + 2.0);
        // the box's sides whole
        for i in 56..145 {
            assert_eq!(got.alpha(i, 50), 255);
            assert_eq!(got.alpha(i, 150), 255);
            assert_eq!(got.alpha(50, i), 255);
            assert_eq!(got.alpha(150, i), 255);
        }
    }

    #[test]
    fn an_overshoot_off_a_circle_comes_off() {
        // a circle (made of short lines), and a line from inside it out past its edge
        let mut got = Picture::new(220, 220);
        let mut want = Picture::new(220, 220);
        let point = |i: usize| {
            let a = i as f32 * std::f32::consts::TAU / 90.0;
            (110.0 + 70.0 * a.cos(), 110.0 + 70.0 * a.sin())
        };
        for i in 0..90 {
            got.line(point(i), point(i + 1), R);
            want.line(point(i), point(i + 1), R);
        }
        // a spoke from the middle out past the circle, to the right
        got.line((110.0, 110.0), (205.0, 110.0), R);
        want.line((110.0, 110.0), (180.0, 110.0), R);
        let done = got.snip(&[(195.0, 100.0), (196.0, 120.0)]);
        assert_eq!(done.pieces, 1);
        alike(&got, &want, &[(180.0, 110.0)], R * 2.0 + 3.0);
    }

    #[test]
    fn a_coloured_line_snips_as_a_black_one() {
        let mut got = Picture::new(160, 140);
        got.line((10.0, 70.0), (150.0, 70.0), R).line((80.0, 120.0), (80.0, 40.0), R);
        // (premultiplied red)
        for p in got.px.chunks_mut(4) {
            p[0] = p[3];
        }
        let done = got.snip(&[(70.0, 50.0), (90.0, 52.0)]);
        assert_eq!(done.pieces, 1);
        for y in 30..64 {
            for x in 70..91 {
                let i = ((y * got.w + x) * 4) as usize;
                assert!(got.px[i + 3] <= 2 && got.px[i] <= got.px[i + 3], "a crumb at {x}, {y}");
            }
        }
        assert!(got.px.chunks(4).all(|p| p[0] <= p[3] && p[1] == 0));
    }

    #[test]
    fn a_full_size_picture_is_snipped_quickly() {
        // a picture the size of the tablet's, with a grid of lines over all of it
        let (w, h) = (2400u32, 1600u32);
        let mut got = Picture::new(w, h);
        for i in 1..12 {
            let x = i as f32 * 200.0;
            got.line((x, 20.0), (x, h as f32 - 20.0), 6.3);
            let y = i as f32 * 130.0;
            got.line((20.0, y), (w as f32 - 20.0, y), 6.3);
        }
        let started = std::time::Instant::now();
        let done = got.snip(&[(1100.0, 600.0), (1100.0, 700.0)]);
        let took = started.elapsed();
        eprintln!("a snip on {w} x {h} took {} ms", took.as_millis());
        assert_eq!(done.pieces, 1);
        assert!(took.as_millis() < 2000, "took {took:?}");
    }

    #[test]
    fn distances_are_euclidean() {
        // a 7 x 7 grid, all line but its edge
        let (pw, ph) = (7, 7);
        let ink: Vec<bool> = (0..pw * ph).map(|p| p % pw != 0 && p / pw != 0 && p % pw != pw - 1 && p / pw != ph - 1).collect();
        let d = distances(&ink, pw, ph);
        assert_eq!(d[0], 0.0);
        assert_eq!(d[pw + 1], 1.0);
        assert_eq!(d[3 * pw + 3], 3.0);
        assert_eq!(d[2 * pw + 2], 2.0);
    }
}


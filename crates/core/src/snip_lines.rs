//! Snip (kid app, M14): a swipe of the pen over a line of the current layer takes away the piece
//! of line under it, back to where it meets another line or ends, as one undo step (see
//! [`procraft_engine::snip`]). The pen draws nothing meanwhile: the app catches the swipe and
//! hands its points here.

use procraft_engine::geom::IRect;
use procraft_engine::snip;

use crate::{CanvasSession, PenSample};

/// What undo calls it.
pub(crate) const STEP: &str = "Snip";

/// How near the swipe a line must come to be snipped, in the window's pixels: a pen's tap
/// drifting a little still snips the line it is on.
const REACH_PX: f32 = 8.0;

#[uniffi::export]
impl CanvasSession {
    /// Snip on the current layer: `points` are the swipe's points in the canvas view's pixels, x
    /// then y for each (one point: a tap). Each piece of line it goes over (a line's pixels at
    /// least half opaque) is taken away back to the lines it meets, or its ends, soft edges and
    /// all; the line it met keeps its whole width. One undo step for the lot. How many pieces it
    /// took: 0 where it went over none, or nothing could be done (the layer locked, text or a
    /// plugin's), and then no step is made.
    pub fn snip(&self, points: Vec<f32>) -> u32 {
        // a pour still open is ended first, and the frames lay a stroke's end before it is read
        self.pour_end(true, None);
        self.frames_laid_first();
        let started = std::time::Instant::now();
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let current = st.doc.current();
        let Some(layer) = st.doc.layer(current) else { return 0 };
        if st.doc.is_locked(current) || layer.text.is_some() || layer.plugin.is_some() || layer.drawn_from_data() {
            return 0;
        }
        let samples: Vec<PenSample> = points.chunks_exact(2).filter_map(|p| if let [x, y] = *p { Some(pen(x, y)) } else { None }).collect();
        let Some(first) = samples.first() else { return 0 };
        let path: Vec<(f32, f32)> = st.to_canvas(&samples).iter().map(|s| (s.pos.x, s.pos.y)).collect();
        // the reach in the canvas's pixels, as the view is zoomed now
        let reach = match st.to_canvas(&[pen(first.x, first.y), pen(first.x + REACH_PX, first.y)]).as_slice() {
            [a, b] => (a.pos.x - b.pos.x).hypot(a.pos.y - b.pos.y),
            _ => REACH_PX,
        };
        if path.is_empty() {
            return 0;
        }
        let (w, h) = (st.doc.width(), st.doc.height());
        let Some(mut pixels) = st.layer_pixels(current) else { return 0 };
        let read = started.elapsed();
        let done = snip::snip(&mut pixels, w, h, &path, reach);
        let worked = started.elapsed() - read;
        if let Some([x, y, cw, ch]) = done.changed {
            let n = |v: u32| i32::try_from(v).unwrap_or(i32::MAX);
            let rect = IRect::new(n(x), n(y), n(x.saturating_add(cw)), n(y.saturating_add(ch)));
            let part = cut(&pixels, w as usize, [x, y, cw, ch].map(|v| v as usize));
            if let Some(canvas) = st.canvas.as_mut() {
                canvas.name_next_step(STEP);
            }
            st.rewrite_layer(current, rect, part);
            self.shared.frame(st);
        }
        log::info!(
            "snip on {w} x {h}: {} points, reach {reach:.1}, {} pieces, {:?} changed; layer read in {} ms, worked out in {} ms, {} ms in all",
            path.len(),
            done.pieces,
            done.changed,
            read.as_millis(),
            worked.as_millis(),
            started.elapsed().as_millis()
        );
        if done.changed.is_some() { done.pieces } else { 0 }
    }
}

/// A pen's point at (`x`, `y`) in the view, nothing else about it.
fn pen(x: f32, y: f32) -> PenSample {
    PenSample { x, y, pressure: 1.0, tilt: 0.0, orientation: 0.0, time_ms: 0.0, roll: 0.0 }
}

/// The rectangle `[x, y, width, height]` of `pixels` (RGBA8, `stride` pixels a row), row by row.
fn cut(pixels: &[u8], stride: usize, [x, y, w, h]: [usize; 4]) -> Vec<u8> {
    let mut out = Vec::with_capacity(w * h * 4);
    for row in y..y + h {
        let at = (row * stride + x) * 4;
        out.extend_from_slice(pixels.get(at..at + w * 4).unwrap_or_default());
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_rectangle_is_cut_out_row_by_row() {
        let pixels: Vec<u8> = (0..6u8).flat_map(|i| [i; 4]).collect();
        assert_eq!(cut(&pixels, 3, [1, 0, 2, 2]), [1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 5, 5, 5, 5]);
    }

    #[test]
    fn a_pen_point_is_where_it_is_said() {
        let p = pen(3.0, 4.0);
        assert_eq!((p.x, p.y), (3.0, 4.0));
    }
}

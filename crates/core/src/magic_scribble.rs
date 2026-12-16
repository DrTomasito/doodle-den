//! Magic scribble: every shape of the reference layer's lines holding a scribble on the current
//! layer is filled with the colour scribbled most in it, as one undo step (see
//! [`procraft_engine::scribble`]). Gaps in the lines are closed as a Stay Inside stroke and a fill
//! keeping out of gaps close them (see [`crate::stay_inside::gap_for`]), so all three agree on
//! where a shape ends.

use procraft_engine::geom::IRect;
use procraft_engine::scribble;

use crate::CanvasSession;

/// What undo calls it.
pub(crate) const STEP: &str = "Magic scribble";

#[uniffi::export]
impl CanvasSession {
    /// Magic scribble on the current layer: each shape of the reference layer's lines (another
    /// layer than this one) holding a scribble here is filled with the colour scribbled most in it,
    /// up to the lines and a little under their soft edges, as one undo step. Shapes touching the
    /// picture's edge (the page round the drawing), and those with no scribble, are left as they
    /// are. How many shapes it filled: 0 if none held a scribble, or nothing could be done (no
    /// reference layer, the layer locked, text or a plugin's). Filled as they were already,
    /// nothing changes and no step is made.
    pub fn magic_scribble(&self) -> u32 {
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
        let Some(reference) = st.doc.reference().filter(|&r| r != current) else { return 0 };
        let (w, h) = (st.doc.width(), st.doc.height());
        let Some(lines) = st.layer_pixels(reference) else { return 0 };
        let Some(mut paint) = st.layer_pixels(current) else { return 0 };
        let read = started.elapsed();
        let gap = crate::stay_inside::gap_for(w, h);
        let done = scribble::magic(&lines, &mut paint, w, h, gap);
        drop(lines);
        let worked = started.elapsed() - read;
        if let Some([x, y, cw, ch]) = done.changed {
            let n = |v: u32| i32::try_from(v).unwrap_or(i32::MAX);
            let rect = IRect::new(n(x), n(y), n(x.saturating_add(cw)), n(y.saturating_add(ch)));
            let part = cut(&paint, w as usize, [x, y, cw, ch].map(|v| v as usize));
            if let Some(canvas) = st.canvas.as_mut() {
                canvas.name_next_step(STEP);
            }
            st.rewrite_layer(current, rect, part);
            self.shared.frame(st);
        }
        log::info!(
            "magic scribble on {w} x {h}: {} shapes filled, {:?} changed; layers read in {} ms, worked out in {} ms, {} ms in all",
            done.filled,
            done.changed,
            read.as_millis(),
            worked.as_millis(),
            started.elapsed().as_millis()
        );
        done.filled
    }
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
        // 3 x 2 pixels, each its own number
        let pixels: Vec<u8> = (0..6u8).flat_map(|i| [i; 4]).collect();
        assert_eq!(cut(&pixels, 3, [1, 0, 2, 2]), [1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 5, 5, 5, 5]);
        assert!(cut(&pixels, 3, [0, 0, 0, 0]).is_empty());
    }
}

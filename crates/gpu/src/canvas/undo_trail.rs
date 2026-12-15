//! The undo history as a list of its steps, for an app that shows the history its own way (the kid
//! edition's strip of earlier pictures): each step's number and name, read only.

use super::Canvas;

impl Canvas {
    /// The steps undo would take back, the next one first, and those redo would bring back, the
    /// next one first: at most `most` of each, as `(number, name)`, numbered as
    /// [`Canvas::steps_made`] counted them when they were made (a step keeps its number through
    /// undo and redo). As laid: work still queued (a stroke's end, an undo) is not counted yet.
    pub fn undo_trail(&self, most: usize) -> (Vec<(u64, Option<String>)>, Vec<(u64, Option<String>)>) {
        let undo = self.undo.iter().rev().take(most).map(|s| (s.made, s.name.clone())).collect();
        let redo = self.redo.iter().rev().take(most).map(|s| (s.made, s.name.clone())).collect();
        (undo, redo)
    }

    /// Nothing is under way that will change the history or the picture: no stroke open, no work
    /// queued, no caches being remade. A picture of the canvas read now is the picture of the step
    /// [`Canvas::undo_trail`] stands at.
    pub fn history_settled(&self) -> bool {
        self.active.is_none() && self.ops.is_empty() && !self.busy()
    }
}

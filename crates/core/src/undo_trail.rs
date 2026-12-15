//! Where the undo history stands, for an app that shows the history in its own way (the kid
//! edition's strip of earlier pictures): the steps undo would take back and redo would bring back,
//! each by the number the canvas gave it as it was made and its name, and whether anything is
//! still under way. Read only: nothing here changes the history, and nothing runs unless an app
//! asks.

use crate::CanvasSession;

/// A step of the undo history.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct UndoStep {
    /// Its number, counted as steps are made: a step keeps it through undo and redo, and a newer
    /// step has a higher one.
    pub made: u64,
    /// What it did ("select layer", "Brush stroke"), if it was named.
    pub name: Option<String>,
}

/// The undo history as it stands (see [`CanvasSession::undo_trail`]).
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct UndoTrail {
    /// The steps undo would take back, the next one first.
    pub undo: Vec<UndoStep>,
    /// The steps redo would bring back, the next one first.
    pub redo: Vec<UndoStep>,
    /// Nothing is under way that will change the history or the picture (no stroke open, no work
    /// queued): a picture of the canvas read now shows the step the history stands at.
    pub settled: bool,
}

#[uniffi::export]
impl CanvasSession {
    /// The undo history as laid (work still queued, a stroke's end or an undo, counts once it is
    /// laid): at most `most` steps each way. None before the canvas exists.
    pub fn undo_trail(&self, most: u32) -> Option<UndoTrail> {
        let st = self.shared.lock();
        let canvas = st.canvas.as_deref()?;
        let (undo, redo) = canvas.undo_trail(most as usize);
        let step = |(made, name): (u64, Option<String>)| UndoStep { made, name };
        Some(UndoTrail {
            undo: undo.into_iter().map(step).collect(),
            redo: redo.into_iter().map(step).collect(),
            settled: canvas.history_settled(),
        })
    }
}

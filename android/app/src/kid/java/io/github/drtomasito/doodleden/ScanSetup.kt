package io.github.drtomasito.doodleden

// Milestone 5, keep my colors: what a scan becomes, as plain logic. The preview's choice (Just my
// lines or Keep my colors), the picture for each, and the new drawing's layers for each, made
// through [LayerSteps] (the engine's session in KidScan, a fake in the tests).

/** What a scanned drawing becomes. */
enum class ScanMode {
    /** "Just my lines": black lines on the Outline layer of a new coloring picture (Milestone 4). */
    LINES,

    /** "Keep my colors": the drawing in its own colours, the paper see-through, under a blank layer of a new plain drawing. */
    COLORS,
}

/**
 * A scanned picture ([argb], 0xAARRGGBB, [width] × [height], row by row) and what it becomes in
 * each mode, each worked out the first time it is wanted and kept (so a slider moved, or the
 * choice switched back, only does the last step again).
 */
class ScanSource(val argb: IntArray, val width: Int, val height: Int) {
    val darkness: PaperDarkness by lazy { PaperToLines.darkness(argb, width, height) }
    val colors: PaperColors by lazy { PaperToColors.colors(argb, width, height) }

    /** The picture as [mode] makes it, for the sliders at [darker] and [specks] (0xAARRGGBB, not premultiplied). */
    fun argb(mode: ScanMode, darker: Float, specks: Float): IntArray = when (mode) {
        ScanMode.LINES -> PaperToLines.colors(PaperToLines.lines(darkness, darker, specks))
        ScanMode.COLORS -> PaperToColors.argb(colors, darker, specks)
    }
}

/** The calls a scanned picture's setup makes on the new drawing's layers (the engine's session's). */
internal interface LayerSteps {
    /** The layers' ids. */
    fun ids(): List<ULong>

    /** [id] made the current layer. */
    fun select(id: ULong)

    /** A new layer above the current one, made current: its id, or 0 if none could be made. */
    fun add(): ULong

    /** [id] moved to [index] from the bottom (the others counted without it): whether it moved. */
    fun move(id: ULong, index: UInt): Boolean

    fun rename(id: ULong, name: String)

    fun reference(id: ULong, on: Boolean)

    fun lock(id: ULong, on: Boolean)
}

internal object ScanSetup {
    /** The scan's layer's name, with Keep my colors. */
    const val PAPER_LAYER = "My paper drawing"

    /**
     * The new drawing's one layer (the scan) made into what [mode] wants; [note] told of anything
     * odd. False if the drawing wasn't one layer (left as it is). Throws if a layer can't be made.
     */
    fun run(mode: ScanMode, steps: LayerSteps, note: (String) -> Unit = {}): Boolean = when (mode) {
        ScanMode.LINES -> lines(steps, note)
        ScanMode.COLORS -> colors(steps)
    }

    /**
     * Just my lines (as Milestone 4 made it): the lines become Outline, the reference layer,
     * locked, with Background and Color made below them; Color is current, so he can color at once.
     */
    private fun lines(steps: LayerSteps, note: (String) -> Unit): Boolean {
        val start = steps.ids()
        if (start.size != 1) return false
        val lines = start.first()
        steps.select(lines)
        val background = steps.add()
        if (background == 0uL) error("no room for another layer")
        val color = steps.add()
        if (color == 0uL) error("no room for another layer")
        // the lines to the top (from the bottom, without them: Background, Color, then the lines)
        if (!steps.move(lines, 2u)) note("the lines didn't move to the top")
        steps.rename(background, ColoringLayer.BACKGROUND.label)
        steps.rename(color, ColoringLayer.COLOR.label)
        steps.rename(lines, ColoringLayer.OUTLINE.label)
        steps.reference(lines, true)
        // as the Color button leaves it: the Outline locked, so his lines can't be changed by accident
        steps.lock(lines, true)
        steps.select(color)
        return true
    }

    /**
     * Keep my colors: a plain drawing (not a coloring picture), the scan its bottom layer, named
     * and locked (the eraser can't take it away), with a blank layer above it, current, so his
     * first stroke goes on top. The scan stays a normal visible layer (not the reference layer).
     */
    private fun colors(steps: LayerSteps): Boolean {
        val start = steps.ids()
        if (start.size != 1) return false
        val scan = start.first()
        steps.select(scan)
        val top = steps.add()
        if (top == 0uL) error("no room for another layer")
        steps.rename(scan, PAPER_LAYER)
        steps.lock(scan, true)
        steps.select(top)
        return true
    }
}

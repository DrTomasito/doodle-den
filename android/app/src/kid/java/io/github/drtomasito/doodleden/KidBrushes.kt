package io.github.drtomasito.doodleden

// The kid edition's brushes: a handful of the stock library's, each under a short name of its own.
// The tables below are the one place to change which stock brush stands behind each button: the
// rail down the side, the "More" tray's special brushes, and the eraser.

/** A stock brush, by the name of its set and its own name (as `crates/core/src/stock_brushes.rs` has them). */
data class StockBrushName(val set: String, val brush: String)

/** The little picture drawn on a brush's button. */
enum class KidBrushIcon { PENCIL, MARKER, PAINT, CRAYON, PEN, SPRAY, WATERCOLOR, SPLATTER, AIRBRUSH, CHARCOAL, CHALK, OIL, BRUSH_PEN, SPARKLE, FLOWER }

/**
 * One brush button: its [id] (kept, never shown), its [label] (shown), its [icon], and the stock
 * brushes it may use, best first ([stock]).
 */
data class KidBrush(val id: String, val label: String, val icon: KidBrushIcon, val stock: List<StockBrushName>)

object KidBrushes {
    private fun s(set: String, brush: String) = StockBrushName(set, brush)

    /** The brush buttons on the rail, top to bottom ("More" comes after them). The first is what a new drawing starts with. */
    val RAIL: List<KidBrush> = listOf(
        // a felt-tip marker: even and bold, for outlines first
        KidBrush("marker", "Marker", KidBrushIcon.MARKER, listOf(s("Inking", "Marker"), s("Inking", "Marker Roll"), s("Inking", "Studio Pen"))),
        // a coloured pencil: textured, follows pressure, the colour strong enough to show
        KidBrush("pencil", "Pencil", KidBrushIcon.PENCIL, listOf(s("Sketching", "6B Pencil"), s("Sketching", "HB Pencil"), s("Sketching", "ProCraft Pencil"))),
        // a wax crayon, then oil and soft pastels
        KidBrush("crayon", "Crayon", KidBrushIcon.CRAYON, listOf(s("Sketching", "Artist Crayon"), s("Sketching", "Oil Pastel"), s("Sketching", "Soft Pastel"))),
        // a round paint brush
        KidBrush("paint", "Paint", KidBrushIcon.PAINT, listOf(s("Painting", "Round Brush"), s("Painting", "Gouache"), s("Painting", "Acrylic"))),
        // an ink pen for fine outlines
        KidBrush("pen", "Pen", KidBrushIcon.PEN, listOf(s("Inking", "Gel Pen"), s("Inking", "Studio Pen"), s("Inking", "Technical Pen"))),
    )

    /** The special brushes in the "More" tray, in the order shown (rows of five). */
    val MORE: List<KidBrush> = listOf(
        KidBrush("watercolor", "Watercolor", KidBrushIcon.WATERCOLOR, listOf(s("Painting", "Watercolor"), s("Water", "Wet Glaze"), s("Water", "Wash"))),
        KidBrush("spray", "Spray", KidBrushIcon.SPRAY, listOf(s("Spraypaints", "Medium Nozzle"), s("Spraypaints", "Fat Nozzle"))),
        KidBrush("splatter", "Splatter", KidBrushIcon.SPLATTER, listOf(s("Spraypaints", "Splatter"), s("Spraypaints", "Flicks"))),
        KidBrush("airbrush", "Airbrush", KidBrushIcon.AIRBRUSH, listOf(s("Airbrushing", "Soft Airbrush"), s("Airbrushing", "Medium Airbrush"))),
        KidBrush("charcoal", "Charcoal", KidBrushIcon.CHARCOAL, listOf(s("Charcoals", "Vine Charcoal"), s("Charcoals", "Willow Charcoal"), s("Charcoals", "Charcoal Block"))),
        KidBrush("chalk", "Chalk", KidBrushIcon.CHALK, listOf(s("Calligraphy", "Chalk"), s("Sketching", "Soft Pastel"))),
        // polish: thick, opaque paint ("Oil Paint" mixes wet with what is under it and came out patchy)
        KidBrush("oil", "Oil paint", KidBrushIcon.OIL, listOf(s("Painting", "Gouache"), s("Painting", "Acrylic"))),
        KidBrush("brushpen", "Brush pen", KidBrushIcon.BRUSH_PEN, listOf(s("Calligraphy", "Brush Pen"), s("Calligraphy", "Script"))),
        // polish: "Disco" darkens each stamp at random (up to 68%) and drew dark rings
        KidBrush("sparkle", "Sparkle", KidBrushIcon.SPARKLE, listOf(s("Elements", "Crystals"))),
        KidBrush("flowers", "Flowers", KidBrushIcon.FLOWER, listOf(s("Vintage", "Flower Power"))),
    )

    /** Every painting brush, the rail's then the tray's. */
    val ALL: List<KidBrush> = RAIL + MORE

    /**
     * The eraser (not a button of its own here: the Eraser button and the pen's side button use it).
     * A hard round tip at full strength whatever the pressure, with no grain: it clears what it
     * touches, at any pressure. ("Livingstone": no size or opacity from pressure, its opacity full
     * at every slider value; then Monoline, even and hard; then the hard airbrush.)
     */
    val ERASER: KidBrush = KidBrush(
        "eraser", "Eraser", KidBrushIcon.PEN,
        listOf(s("Basics", "Livingstone"), s("Calligraphy", "Monoline"), s("Airbrushing", "Hard Airbrush")),
    )

    /** How wide the eraser starts, as a share of the canvas's longer side (50 px on a 2000-px canvas: about a fingertip). */
    const val ERASER_SHARE = 0.025f

    /**
     * How wide each brush starts, as a share of the canvas's longer side (the width the size dot
     * shows, at a full press): on a 2000-px canvas 0.010 is 20 px. Given the first time each brush
     * is chosen, never again once given or once he has moved the size for it (see [StartSizes]).
     */
    val START_SHARES: Map<String, Float> = mapOf(
        // a bold felt-tip; a light press paints about 60% as wide (its width follows pressure by 0.68)
        "marker" to 0.012f,
        "pencil" to 0.004f,
        "crayon" to 0.012f,
        "paint" to 0.015f,
        "pen" to 0.003f,
        "watercolor" to 0.03f,
        "spray" to 0.04f,
        // its drops follow pressure fully (a light press paints a fifth as wide) and jitter: wider to start
        "splatter" to 0.08f,
        "airbrush" to 0.04f,
        "charcoal" to 0.012f,
        "chalk" to 0.012f,
        "oil" to 0.015f,
        // its width is all pressure (a light press paints a fifth to two fifths as wide): a little wider to start
        "brushpen" to 0.010f,
        "sparkle" to 0.03f,
        "flowers" to 0.04f,
    )

    /** How wide brush [id] starts (see [START_SHARES]), or null for none. */
    fun startShare(id: String): Float? = START_SHARES[id]

    /** What a new drawing starts with. */
    val DEFAULT: KidBrush get() = RAIL.first()

    /** Whether [id] is one of the "More" tray's brushes. */
    fun inTray(id: String?): Boolean = id != null && MORE.any { it.id == id }

    fun byId(id: String?): KidBrush? = ALL.firstOrNull { it.id == id }

    /**
     * Where [brush] is in [library] (each set's name with its brushes' names, in the library's
     * order): the place of its first stock brush found in its own set; else of one found under its
     * name in any set; else the first brush of the first of its sets there is; else none.
     */
    fun resolve(brush: KidBrush, library: List<Pair<String, List<String>>>): Pair<Int, Int>? {
        fun same(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)
        for (want in brush.stock) {
            for ((si, set) in library.withIndex()) {
                if (!same(set.first, want.set)) continue
                val bi = set.second.indexOfFirst { same(it, want.brush) }
                if (bi >= 0) return si to bi
            }
        }
        for (want in brush.stock) {
            for ((si, set) in library.withIndex()) {
                val bi = set.second.indexOfFirst { same(it, want.brush) }
                if (bi >= 0) return si to bi
            }
        }
        for (want in brush.stock) {
            val si = library.indexOfFirst { same(it.first, want.set) && it.second.isNotEmpty() }
            if (si >= 0) return si to 0
        }
        return null
    }

    /**
     * The slider value (0..1) at which a brush paints [target] wide, found by halving: [widthAt]
     * gives the width at a slider value and grows with it. The nearest it can get if [target] is
     * past either end.
     */
    fun sliderFor(target: Float, widthAt: (Float) -> Float): Float {
        var lo = 0f
        var hi = 1f
        if (widthAt(hi) <= target) return hi
        if (widthAt(lo) >= target) return lo
        repeat(24) {
            val mid = (lo + hi) / 2f
            if (widthAt(mid) < target) lo = mid else hi = mid
        }
        return (lo + hi) / 2f
    }
}

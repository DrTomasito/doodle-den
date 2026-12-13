package io.github.drtomasito.doodleden

// The kid edition's brushes: a handful of the stock library's, each under a short name of its own.
// The table below is the one place to change which stock brush stands behind each button.

/** A stock brush, by the name of its set and its own name (as `crates/core/src/stock_brushes.rs` has them). */
data class StockBrushName(val set: String, val brush: String)

/** The little picture drawn on a brush's button. */
enum class KidBrushIcon { PENCIL, MARKER, PAINT, CRAYON, PEN, SPRAY }

/**
 * One brush button: its [id] (kept, never shown), its [label] (shown), its [icon], and the stock
 * brushes it may use, best first ([stock]).
 */
data class KidBrush(val id: String, val label: String, val icon: KidBrushIcon, val stock: List<StockBrushName>)

object KidBrushes {
    private fun s(set: String, brush: String) = StockBrushName(set, brush)

    /** The brush buttons, top to bottom. The first is what a new drawing starts with. */
    val ALL: List<KidBrush> = listOf(
        // a coloured pencil: textured, follows pressure, the colour strong enough to show
        KidBrush("pencil", "Pencil", KidBrushIcon.PENCIL, listOf(s("Sketching", "6B Pencil"), s("Sketching", "HB Pencil"), s("Sketching", "ProCraft Pencil"))),
        // a felt marker: even and bold
        KidBrush("marker", "Marker", KidBrushIcon.MARKER, listOf(s("Inking", "Marker"), s("Inking", "Marker Roll"), s("Inking", "Studio Pen"))),
        // a round paint brush
        KidBrush("paint", "Paint", KidBrushIcon.PAINT, listOf(s("Painting", "Round Brush"), s("Painting", "Gouache"), s("Painting", "Acrylic"))),
        // a wax crayon, then oil and soft pastels
        KidBrush("crayon", "Crayon", KidBrushIcon.CRAYON, listOf(s("Sketching", "Artist Crayon"), s("Sketching", "Oil Pastel"), s("Sketching", "Soft Pastel"))),
        // an ink pen for outlines
        KidBrush("pen", "Pen", KidBrushIcon.PEN, listOf(s("Inking", "Gel Pen"), s("Inking", "Studio Pen"), s("Inking", "Technical Pen"))),
        // the fun one: a spray can
        KidBrush("spray", "Spray", KidBrushIcon.SPRAY, listOf(s("Spraypaints", "Medium Nozzle"), s("Spraypaints", "Fat Nozzle"), s("Spraypaints", "Splatter"))),
    )

    /** What a new drawing starts with. */
    val DEFAULT: KidBrush get() = ALL.first()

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
}

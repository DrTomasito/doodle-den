package io.github.drtomasito.doodleden

// Milestone 2, smart coloring: the rules of a coloring picture, as plain logic (no engine), so
// they can be tested on their own. KidColoring applies them to the engine; ColoringBar shows them.
//
// A coloring picture is a drawing with exactly three layers, named (bottom to top) Background,
// Color and Outline, with Outline the reference layer: the fill and the Stay inside brush stop at
// its lines. That is all there is to it, and it is saved with the drawing, so a coloring picture
// opened again is one again.

/** The three layers of a coloring picture, top to bottom as the buttons show them. */
enum class ColoringLayer(val label: String) {
    OUTLINE("Outline"),
    COLOR("Color"),
    BACKGROUND("Background"),
}

/** What the kid screens need to know of one layer (taken from the engine's layer list). */
data class LayerFacts(
    val id: ULong,
    val name: String,
    val visible: Boolean,
    val locked: Boolean,
    val current: Boolean,
    val reference: Boolean,
    /** A plain paint layer at the top level (not a group, a mask, or inside a group). */
    val plain: Boolean,
)

/** A drawing seen as a coloring picture: its three layers. */
data class ColoringPicture(val outline: LayerFacts, val color: LayerFacts, val background: LayerFacts) {
    fun layer(which: ColoringLayer): LayerFacts = when (which) {
        ColoringLayer.OUTLINE -> outline
        ColoringLayer.COLOR -> color
        ColoringLayer.BACKGROUND -> background
    }

    /** The layer painting goes to now, if it is one of the three. */
    val current: ColoringLayer? get() = ColoringLayer.entries.firstOrNull { layer(it).current }
}

/** The tool in use, as far as Stay inside is concerned. */
enum class ColoringTool { BRUSH, ERASER, FILL }

/** Whether Fill is the tool, and whether the Stay inside switch is on (polish). */
data class FillState(val filling: Boolean, val stayInside: Boolean)

/** A brush button and a colour (sRGB 0xRRGGBB) a layer paints with. */
data class LayerTool(val brushId: String, val color: Int)

/** What a layer button does: the layer it selects, and whether the Outline ends up locked. */
data class LayerPlan(val select: ColoringLayer, val lockOutline: Boolean)

object ColoringRules {
    /** Names the layers get, bottom to top as they are made. */
    val MADE_BOTTOM_UP: List<ColoringLayer> = listOf(ColoringLayer.BACKGROUND, ColoringLayer.COLOR, ColoringLayer.OUTLINE)

    /**
     * [layers] (the engine's list, in any order) as a coloring picture, or null if it isn't one:
     * exactly three plain layers named Outline, Color and Background (any case, spaces around
     * ignored), Outline the reference layer.
     */
    fun detect(layers: List<LayerFacts>): ColoringPicture? {
        if (layers.size != 3 || layers.any { !it.plain }) return null
        fun named(which: ColoringLayer) = layers.singleOrNull { it.name.trim().equals(which.label, ignoreCase = true) }
        val outline = named(ColoringLayer.OUTLINE) ?: return null
        val color = named(ColoringLayer.COLOR) ?: return null
        val background = named(ColoringLayer.BACKGROUND) ?: return null
        if (!outline.reference) return null
        return ColoringPicture(outline, color, background)
    }

    /** What tapping [which]'s button does: Outline unlocks itself; Color and Background lock it, so it can't be changed by accident. */
    fun plan(which: ColoringLayer): LayerPlan = LayerPlan(which, lockOutline = which != ColoringLayer.OUTLINE)

    /**
     * Whether Stay inside is on: painting with a brush on the Color layer, or rubbing out there (the
     * eraser stays in the shape it starts in too, so the colour beside it is left alone), with its switch on.
     */
    fun stayInside(current: ColoringLayer?, switchOn: Boolean, tool: ColoringTool): Boolean =
        current == ColoringLayer.COLOR && switchOn && (tool == ColoringTool.BRUSH || tool == ColoringTool.ERASER)

    /**
     * Whether Stay inside is on for an ordinary drawing: its switch on, and not a flip book (whose
     * other frames show through the onion skin).
     */
    fun drawingStayInside(switchOn: Boolean, flipBook: Boolean): Boolean = switchOn && !flipBook

    /** Whether the Stay inside button shows on the drawing screen: an ordinary drawing's. */
    fun drawingStayInsideOffered(coloringPicture: Boolean, flipBook: Boolean): Boolean = !coloringPicture && !flipBook

    /** Whether the Fill button shows: on Color and Background (the Outline is what fills stop at). */
    fun fillOffered(current: ColoringLayer?): Boolean = current == ColoringLayer.COLOR || current == ColoringLayer.BACKGROUND

    /** Whether the Stay inside switch shows. */
    fun stayInsideOffered(current: ColoringLayer?): Boolean = current == ColoringLayer.COLOR

    // M7: Magic scribble
    /** Whether the Magic! button shows: on the Color layer (it fills the Outline's shapes there). */
    fun magicOffered(current: ColoringLayer?): Boolean = current == ColoringLayer.COLOR

    /** What is said after Magic! filled [filled] shapes (-1: it failed); nothing once it filled any. */
    fun magicSaid(filled: Int): String? = when {
        filled > 0 -> null
        filled == 0 -> MAGIC_NOTHING
        else -> MAGIC_FAILED
    }

    const val MAGIC_NOTHING = "Scribble a color inside a shape first"
    const val MAGIC_FAILED = "Oops, the magic didn't work. Try again."
    // M7 end

    // polish: Fill and Stay inside, tapped. Fill is left by tapping it again or Stay inside, and
    // painting goes back to the brush in use before Fill.

    /** Fill tapped: chosen, or left if it was the tool already (back to the brush). */
    fun tapFill(filling: Boolean, stayInside: Boolean): FillState = FillState(filling = !filling, stayInside = stayInside)

    /**
     * Stay inside tapped: while filling, Fill is left (back to the brush) and the switch is on, as
     * he wants to colour inside the lines (not turned off on that tap); else the switch turns over.
     */
    fun tapStayInside(filling: Boolean, stayInside: Boolean): FillState =
        if (filling) FillState(filling = false, stayInside = true) else FillState(filling = false, stayInside = !stayInside)

    /** Whether Stay inside shows as chosen: never while Fill is the tool (then Fill shows as chosen). */
    fun stayInsideShownOn(filling: Boolean, stayInside: Boolean): Boolean = stayInside && !filling

    /** What each layer paints with until he changes it (kept for as long as the app runs). */
    fun defaultTool(which: ColoringLayer): LayerTool = when (which) {
        ColoringLayer.OUTLINE -> LayerTool("marker", BLACK)
        ColoringLayer.COLOR -> LayerTool("marker", RED)
        ColoringLayer.BACKGROUND -> LayerTool("paint", SKY_BLUE)
    }

    private const val BLACK = 0x1E1E1E
    private const val RED = 0xEF4444
    private const val SKY_BLUE = 0x4DABF7

    // ---- undo ----

    /** Undo steps a layer button makes: taken back (and brought back) together with the stroke next to them. */
    private val LAYER_SWITCH_STEPS = setOf("select layer", "lock layer", "unlock layer")

    /** Undo steps only making a coloring picture makes (the kid screens never add or rename layers). */
    private val SETUP_STEPS = setOf("new layer", "rename layer", "reference layer on")

    /** The step's name in an undo or redo notice ("Undo select layer" → "select layer"), or null. */
    fun stepName(notice: String?): String? {
        val text = notice?.trim() ?: return null
        for (word in listOf("Undo", "Redo")) {
            if (text.startsWith("$word ")) return text.substring(word.length).trim().ifEmpty { null }
        }
        return null
    }

    /** A step that only switched layers (selected one, locked or unlocked the Outline). */
    fun isLayerSwitch(step: String?): Boolean = step != null && step.trim().lowercase() in LAYER_SWITCH_STEPS

    /** A step of making the coloring picture, which Undo must never take back. */
    fun isSetup(step: String?): Boolean = step != null && step.trim().lowercase() in SETUP_STEPS

    /** At most this many steps are taken back by one tap of Undo (a stroke and the layer switches before it). */
    const val MOST_STEPS_A_TAP = 8
}

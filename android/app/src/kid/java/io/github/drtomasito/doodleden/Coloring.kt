package io.github.drtomasito.doodleden

// Milestone 2, smart coloring: the rules of a coloring picture, as plain logic (no engine), so
// they can be tested on their own. KidColoring applies them to the engine; ColoringBar shows them.
//
// A coloring picture is a drawing with three layers, named (bottom to top) Background, Color and
// Outline, with Outline the reference layer: the fill and the Stay inside brush stop at its lines.
// M8: and a fourth, Sketch, between Color and Outline, for rough guide lines in light blue (one
// made before M8 has none until it opens: see [ColoringRules.addSketch]). That is all there is to
// it, and it is saved with the drawing, so a coloring picture opened again is one again.

/** The layers of a coloring picture, top to bottom as the buttons show them. */
enum class ColoringLayer(val label: String) {
    OUTLINE("Outline"),
    SKETCH("Sketch"), // M8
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

/**
 * A drawing seen as a coloring picture: its layers (M8: the Sketch, once it has one; M16: and the
 * layers he added, [added], each a colour layer of his own), and [order], all of them as they lie
 * now, top first (he can drag them into any order: the bar's buttons follow it).
 */
data class ColoringPicture(
    val outline: LayerFacts,
    val color: LayerFacts,
    val background: LayerFacts,
    val sketch: LayerFacts? = null,
    val added: List<LayerFacts> = emptyList(), // M16
    val order: List<LayerFacts> = listOfNotNull(outline, sketch, color, background) + added, // M16
) {
    /** [which]'s layer; none only for a Sketch not made yet (M8). */
    fun layer(which: ColoringLayer): LayerFacts? = when (which) {
        ColoringLayer.OUTLINE -> outline
        ColoringLayer.SKETCH -> sketch // M8
        ColoringLayer.COLOR -> color
        ColoringLayer.BACKGROUND -> background
    }

    /** M8: the layers it has, top to bottom (a button each). */
    val layers: List<ColoringLayer> get() = ColoringLayer.entries.filter { layer(it) != null }

    /**
     * What the layer painting goes to now is, for the tools (null: none of its layers). M16: a
     * layer he added is a colour layer (Fill, Stay inside and Magic! work on it as on Color).
     */
    val current: ColoringLayer? get() = currentId?.let(::roleOf)

    // ---- M16: layers by id (the bar's buttons, in the order the layers lie) ----

    /** The id of the layer painting goes to now, if it is one of its layers. */
    val currentId: ULong? get() = order.firstOrNull { it.current }?.id

    /** Which of the picture's own layers [id] is; null for one he added (or none of its layers). */
    fun kindOf(id: ULong): ColoringLayer? = ColoringLayer.entries.firstOrNull { layer(it)?.id == id }

    /** Whether [id] is a layer he added (only those can be removed). */
    fun isAdded(id: ULong): Boolean = added.any { it.id == id }

    /** What [id] is for the tools: its own kind, or a colour layer if he added it (null: not its layer). */
    fun roleOf(id: ULong): ColoringLayer? = kindOf(id) ?: ColoringLayer.COLOR.takeIf { isAdded(id) }

    /** The bar's layer buttons, top first, as the layers lie. */
    val slots: List<ColoringSlot> get() = order.map { l ->
        val kind = kindOf(l.id)
        ColoringSlot(l.id, kind, kind?.label ?: l.name.trim().ifEmpty { ColoringRules.ADDED_WORD }, l.visible)
    }

    /** Whether another layer may be added ([ColoringRules.MOST_LAYERS] in all at most). */
    val canAdd: Boolean get() = order.size < ColoringRules.MOST_LAYERS
}

/** M16: one layer button of a coloring picture: its layer's [id], which of its own layers it is ([kind]; null: one he added), its [label], and whether it [shown]. */
data class ColoringSlot(val id: ULong, val kind: ColoringLayer?, val label: String, val shown: Boolean = true) {
    /** A layer he added (it can be removed). */
    val added: Boolean get() = kind == null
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
     * [layers] (the engine's list, top first, though any order is read) as a coloring picture, or
     * null if it isn't one: plain layers named Outline, Color and Background (any case, spaces
     * around ignored), Outline the reference layer, (M8) one named Sketch or none (one made before
     * the Sketch), and (M16) any number of other plain layers: those he added, in any order. A
     * name of its own layers twice is no coloring picture.
     */
    fun detect(layers: List<LayerFacts>): ColoringPicture? {
        if (layers.size < 3 || layers.any { !it.plain }) return null // M16: more than four (his added layers)
        fun all(which: ColoringLayer) = layers.filter { it.name.trim().equals(which.label, ignoreCase = true) }
        if (ColoringLayer.entries.any { all(it).size > 1 }) return null
        val outline = all(ColoringLayer.OUTLINE).singleOrNull() ?: return null
        val color = all(ColoringLayer.COLOR).singleOrNull() ?: return null
        val background = all(ColoringLayer.BACKGROUND).singleOrNull() ?: return null
        val sketch = all(ColoringLayer.SKETCH).singleOrNull() // M8
        if (!outline.reference) return null
        // M16: every other layer is one he added
        val own = setOfNotNull(outline.id, color.id, background.id, sketch?.id)
        return ColoringPicture(outline, color, background, sketch, added = layers.filter { it.id !in own }, order = layers)
    }

    // ---- M16: layers he adds, removes and drags into another order ----

    /** The most layers a coloring picture may have, its own among them (Outline, Sketch, Color, Background: four more). */
    const val MOST_LAYERS = 8

    /** An added layer's name: [ADDED_WORD] and a number. */
    const val ADDED_WORD = "Layer"

    /** What is said when New layer is tapped with [MOST_LAYERS] already. */
    const val ADD_FULL = "8 layers is the most. Remove a layer you added to make room."

    /** What is said once a layer is added (the first time each run): how to move or remove one. */
    const val ADD_SAID = "Hold a layer's button and drag it to move it. Hold and let go for more."

    /** The question before a layer he added is removed. */
    const val REMOVE_ASKED = "Remove this layer?"

    /** The name for a new layer: "Layer 1", or the lowest number no layer named [taken] has (any case). */
    fun addedName(taken: Collection<String>): String {
        val used = taken.map { it.trim().lowercase() }.toSet()
        var n = 1
        while ("${ADDED_WORD.lowercase()} $n" in used) n++
        return "$ADDED_WORD $n"
    }

    /** Whether [id] may be removed from [p]: only a layer he added, never Outline, Sketch, Color or Background. */
    fun removable(p: ColoringPicture?, id: ULong): Boolean = p != null && p.isAdded(id)

    /**
     * The layer chosen once [id] is removed from [p]'s [ColoringPicture.order] (top first), if it
     * was the one chosen: the one below it, else the one above it.
     */
    fun afterRemoving(p: ColoringPicture, id: ULong): ULong? {
        val i = p.order.indexOfFirst { it.id == id }
        if (i < 0) return null
        return (p.order.getOrNull(i + 1) ?: p.order.getOrNull(i - 1))?.id
    }

    /**
     * Where a button dragged from [from] (of [count], top first or left first) lands, moved by
     * [moved] pixels with each button [pitch] pixels after the last: the nearest place, kept in the bar.
     */
    fun dropIndex(from: Int, moved: Float, pitch: Float, count: Int): Int {
        if (count <= 0) return 0
        val by = if (pitch > 0f && moved.isFinite()) kotlin.math.round(moved / pitch).toInt() else 0
        return (from + by).coerceIn(0, count - 1)
    }

    /** [items] with the one at [from] moved to [to] (the others closing up and standing aside). */
    fun <T> moved(items: List<T>, from: Int, to: Int): List<T> {
        if (from !in items.indices || to !in items.indices || from == to) return items
        val list = items.toMutableList()
        list.add(to, list.removeAt(from))
        return list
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
     * Whether Stay inside is on for an ordinary drawing: its switch on. M15: in a flip book too,
     * where the engine keeps a stroke to the lines of the frame drawn on (and a background frame),
     * never to the onion skins of the frames about it ([flipBook] makes no difference now).
     */
    @Suppress("UNUSED_PARAMETER")
    fun drawingStayInside(switchOn: Boolean, flipBook: Boolean): Boolean = switchOn

    /** Whether the Stay inside button shows on the drawing screen: an ordinary drawing's, a flip book's too (M15). */
    @Suppress("UNUSED_PARAMETER")
    fun drawingStayInsideOffered(coloringPicture: Boolean, flipBook: Boolean): Boolean = !coloringPicture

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

    // M14: Snip
    /** Whether the Snip button shows: on the Outline layer (it trims the Outline's lines). */
    fun snipOffered(current: ColoringLayer?): Boolean = current == ColoringLayer.OUTLINE

    /** Whether Snip is at work (the pen snips, and draws nothing): chosen, and on the Outline. */
    fun snipOn(chosen: Boolean, current: ColoringLayer?): Boolean = chosen && snipOffered(current)

    /** What is said after a snip took [pieces] of line (-1: it failed): nothing unless it failed (a swipe that hit no line says nothing). */
    fun snipSaid(pieces: Int): String? = if (pieces < 0) SNIP_FAILED else null

    const val SNIP_FAILED = "Oops, the snip didn't work. Try again."
    // M14 end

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
        ColoringLayer.SKETCH -> LayerTool("pencil", SKETCH_BLUE) // M8
        ColoringLayer.COLOR -> LayerTool("marker", RED)
        ColoringLayer.BACKGROUND -> LayerTool("paint", SKY_BLUE)
    }

    // ---- M8: the Sketch layer ----

    /** The Sketch layer's one colour (sRGB): a clear, pale blue, as an illustrator's blue pencil. */
    const val SKETCH_BLUE = 0x8AC6F4

    /** The colour [which] always paints in, whatever swatch is tapped (the Sketch's blue), or none. */
    fun fixedColor(which: ColoringLayer?): Int? = if (which == ColoringLayer.SKETCH) SKETCH_BLUE else null

    /** Whether [rgb] (sRGB, as read back from the canvas) is the Sketch's blue, give or take its rounding. */
    fun isSketchBlue(rgb: Int): Boolean = sameWithin(rgb, SKETCH_BLUE, 3)

    private fun sameWithin(a: Int, b: Int, most: Int): Boolean =
        listOf(16, 8, 0).all { shift -> kotlin.math.abs(((a shr shift) and 0xFF) - ((b shr shift) and 0xFF)) <= most }

    /** Whether [p] is a coloring picture still without its Sketch layer (made before M8, or just made). */
    fun needsSketch(p: ColoringPicture?): Boolean = p != null && p.sketch == null

    /**
     * The Sketch layer made in [p], through [steps]: a new private layer (one the gallery's picture
     * leaves out) above Color, so under the Outline's lines and over the colour, named Sketch; then
     * the layer that was current is again (else the Outline). Its id. Throws if it can't be made.
     * Its steps (a new layer, renamed) are setup steps: Undo never takes them back ([isSetup]).
     */
    fun addSketch(p: ColoringPicture, steps: SketchSteps): ULong {
        val back = p.current?.let { p.layer(it)?.id } ?: p.outline.id
        steps.select(p.color.id)
        val id = steps.addPrivate()
        if (id == 0uL) error("no room for the Sketch layer")
        steps.rename(id, ColoringLayer.SKETCH.label)
        steps.select(back)
        return id
    }

    /** Whether a picture saved for Photos must leave the Sketch out: it has one, and it shows. */
    fun photoLeavesOutSketch(p: ColoringPicture?): Boolean = p?.sketch?.visible == true

    private const val BLACK = 0x1E1E1E
    private const val RED = 0xEF4444
    private const val SKY_BLUE = 0x4DABF7

    // ---- undo ----

    /** Undo steps a layer button makes: taken back (and brought back) together with the stroke next to them. */
    private val LAYER_SWITCH_STEPS = setOf("select layer", "lock layer", "unlock layer")

    /**
     * Undo steps making a coloring picture makes. M16: New layer makes two of them too (a new layer,
     * renamed); one of making the picture is told apart as undoing it leaves no coloring picture.
     */
    private val SETUP_STEPS = setOf("new layer", "rename layer", "reference layer on")

    /** M16: the steps of New layer: the layer made, then named. */
    private const val NEW_LAYER = "new layer"
    private const val RENAME_LAYER = "rename layer"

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

    /** M16: what Undo does after a step it took back. */
    enum class AfterUndo { GO_ON, STOP, PUT_BACK }

    /**
     * M16: after [step] was undone, with the drawing [stillColoring] a coloring picture or not:
     * a step of making the picture (it no longer is one) is put back; a layer button's step, or the
     * name New layer gave, goes on to the step before; anything else (a stroke, a layer he added, moved
     * or removed) was the tap's one thing.
     */
    fun afterUndo(step: String?, stillColoring: Boolean): AfterUndo = when {
        isSetup(step) && !stillColoring -> AfterUndo.PUT_BACK
        isLayerSwitch(step) || isRename(step) -> AfterUndo.GO_ON
        else -> AfterUndo.STOP
    }

    /** M16: whether [step] redone takes [next] (the next step Redo has) with it: a new layer, its name. */
    fun redoTakesNext(step: String?, next: String?): Boolean = isNamed(step, NEW_LAYER) && isRename(next)

    /**
     * Whether [step] is no place of its own in the history strip, but part of the place before it:
     * a layer button's step, or a step of making the picture. M16: but a new layer is a place of its
     * own (New layer tapped; Undo takes it back in one tap, with its name).
     */
    fun groupsWithBefore(step: String?): Boolean = isLayerSwitch(step) || (isSetup(step) && !isNamed(step, NEW_LAYER))

    private fun isRename(step: String?) = isNamed(step, RENAME_LAYER)

    private fun isNamed(step: String?, name: String) = step != null && step.trim().lowercase() == name
}

/** M8: the engine's calls making the Sketch layer (the session's in KidColoring, a fake in the tests). */
interface SketchSteps {
    /** [id] made the current layer. */
    fun select(id: ULong)

    /** A new, empty private layer above the current one, made current: its id, or 0 if none could be made. */
    fun addPrivate(): ULong

    fun rename(id: ULong, name: String)
}

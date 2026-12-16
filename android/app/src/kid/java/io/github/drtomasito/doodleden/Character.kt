package io.github.drtomasito.doodleden

// Milestone 12, Character mode: the rules of a character drawn in parts, as plain logic (no
// engine), so they can be tested on their own. KidCharacter applies them to the engine;
// CharacterBar and CharacterScreens show them.
//
// A character is a drawing on a see-through background with one fixed layer per body part, named
// as the auto-rig tools read layer names (Bone-2D's autorig.ts and Rigby2D's docs/autorig.md, both
// in research/): "Head", "Body", "Left arm", "Right arm", "Left leg", "Right leg", "Front legs",
// "Back legs", "Left wing", "Right wing", "Tail", and the faces to swap, "Face happy", "Face sad"
// and "Face surprised" (Bone-2D's alternates.ts reads these as one part, "face", in three states).
// Sides are the character's own: facing you, its left arm is on the right of the picture, as both
// tools assume. The skeleton chosen is told by the layers themselves (and kept in the app's
// preferences for the gallery's badge).

/** The skeletons he picks from. [id] is how it is kept (never changed); [label] is what the tile says. */
enum class Skeleton(val id: String, val label: String) {
    TWO_LEGS("two_legs", "Two legs"),
    FOUR_LEGS("four_legs", "Four legs"),
    WINGS("wings", "Wings"),
    ;

    companion object {
        fun byId(id: String?): Skeleton? = entries.firstOrNull { it.id == id }
    }
}

/** A part of a character: its engine layer's [layerName] (what the auto-rig reads) and its button's [label]. */
enum class CharacterPart(val layerName: String, val label: String) {
    HEAD("Head", "Head"),
    BODY("Body", "Body"),
    LEFT_ARM("Left arm", "Left arm"),
    RIGHT_ARM("Right arm", "Right arm"),
    LEFT_LEG("Left leg", "Left leg"),
    RIGHT_LEG("Right leg", "Right leg"),
    FRONT_LEGS("Front legs", "Front legs"),
    BACK_LEGS("Back legs", "Back legs"),
    LEFT_WING("Left wing", "Left wing"),
    RIGHT_WING("Right wing", "Right wing"),
    TAIL("Tail", "Tail"),
    FACE_HAPPY("Face happy", "Happy"),
    FACE_SAD("Face sad", "Sad"),
    FACE_SURPRISED("Face surprised", "Surprised"),
    ;

    val isFace: Boolean get() = this in CharacterRules.FACES
}

/** A drawing seen as a character: its skeleton and each part's layer. */
data class CharacterPicture(val skeleton: Skeleton, val layers: Map<CharacterPart, LayerFacts>) {
    fun layer(part: CharacterPart): LayerFacts? = layers[part]

    /** The part painting goes to now, if it is one of them. */
    val current: CharacterPart? get() = layers.entries.firstOrNull { it.value.current }?.key

    /** The parts hidden by their eyes. */
    val hidden: Set<CharacterPart> get() = layers.filterValues { !it.visible }.keys

    /** The face showing (the first that shows, top down), if any does. */
    val shownFace: CharacterPart? get() = CharacterRules.FACES.firstOrNull { layers[it]?.visible == true }
}

/** What tapping a face does: [show] shown (if hidden) and chosen, [hide] hidden. */
data class FacePlan(val show: CharacterPart, val hide: List<CharacterPart>)

object CharacterRules {
    /** The faces to swap, as the buttons show them. Happy is the first, showing as a character starts. */
    val FACES: List<CharacterPart> = listOf(CharacterPart.FACE_HAPPY, CharacterPart.FACE_SAD, CharacterPart.FACE_SURPRISED)

    /** The part a new character opens on. */
    val START: CharacterPart = CharacterPart.HEAD

    /** The layers hidden as a character starts (one face shows at a time). */
    val HIDDEN_AT_START: List<CharacterPart> = listOf(CharacterPart.FACE_SAD, CharacterPart.FACE_SURPRISED)

    /**
     * The part buttons, top to bottom, head to tail (the faces have their own, under Faces). Tail
     * is fixed for four legs, and for two legs and wings an extra he may leave empty.
     */
    fun parts(skeleton: Skeleton): List<CharacterPart> = when (skeleton) {
        Skeleton.TWO_LEGS -> listOf(
            CharacterPart.HEAD, CharacterPart.BODY, CharacterPart.LEFT_ARM, CharacterPart.RIGHT_ARM,
            CharacterPart.LEFT_LEG, CharacterPart.RIGHT_LEG, CharacterPart.TAIL,
        )
        Skeleton.FOUR_LEGS -> listOf(CharacterPart.HEAD, CharacterPart.BODY, CharacterPart.FRONT_LEGS, CharacterPart.BACK_LEGS, CharacterPart.TAIL)
        Skeleton.WINGS -> listOf(
            CharacterPart.HEAD, CharacterPart.BODY, CharacterPart.LEFT_ARM, CharacterPart.RIGHT_ARM,
            CharacterPart.LEFT_WING, CharacterPart.RIGHT_WING, CharacterPart.LEFT_LEG, CharacterPart.RIGHT_LEG, CharacterPart.TAIL,
        )
    }

    /** Whether the tail is one of the skeleton's own parts (drawn on its guide always), not an extra. */
    fun tailFixed(skeleton: Skeleton): Boolean = skeleton == Skeleton.FOUR_LEGS

    /**
     * The layers bottom to top, as they are made: wings and tail behind everything; the far arm
     * (the character's left) and both legs behind the body (its hips cover where they join); the
     * near arm over the body; the head over that, and the faces on the head (Happy on top).
     */
    fun madeBottomUp(skeleton: Skeleton): List<CharacterPart> = partsBottomUp(skeleton) + FACES.reversed()

    private fun partsBottomUp(skeleton: Skeleton): List<CharacterPart> = when (skeleton) {
        Skeleton.TWO_LEGS -> listOf(
            CharacterPart.TAIL, CharacterPart.LEFT_ARM, CharacterPart.LEFT_LEG, CharacterPart.RIGHT_LEG,
            CharacterPart.BODY, CharacterPart.RIGHT_ARM, CharacterPart.HEAD,
        )
        Skeleton.FOUR_LEGS -> listOf(CharacterPart.TAIL, CharacterPart.BACK_LEGS, CharacterPart.FRONT_LEGS, CharacterPart.BODY, CharacterPart.HEAD)
        Skeleton.WINGS -> listOf(
            CharacterPart.LEFT_WING, CharacterPart.RIGHT_WING, CharacterPart.TAIL, CharacterPart.LEFT_ARM,
            CharacterPart.LEFT_LEG, CharacterPart.RIGHT_LEG, CharacterPart.BODY, CharacterPart.RIGHT_ARM, CharacterPart.HEAD,
        )
    }

    /** The part a layer named [name] is (any case, spaces around ignored), or none. */
    fun partNamed(name: String): CharacterPart? = CharacterPart.entries.firstOrNull { it.layerName.equals(name.trim(), ignoreCase = true) }

    /**
     * [layers] (the engine's list, in any order) as a character, or null if it isn't one: plain
     * layers, each named for a part, one each, being exactly one skeleton's parts and faces.
     */
    fun detect(layers: List<LayerFacts>): CharacterPicture? {
        if (layers.isEmpty() || layers.any { !it.plain }) return null
        val byPart = HashMap<CharacterPart, LayerFacts>()
        for (l in layers) {
            val part = partNamed(l.name) ?: return null
            if (byPart.put(part, l) != null) return null
        }
        val skeleton = Skeleton.entries.firstOrNull { madeBottomUp(it).toSet() == byPart.keys } ?: return null
        return CharacterPicture(skeleton, byPart)
    }

    /** Tapping [face] in [p]: it shows (if hidden) and is chosen; any other face showing hides. */
    fun facePlan(p: CharacterPicture, face: CharacterPart): FacePlan =
        FacePlan(face, FACES.filter { it != face && p.layer(it)?.visible == true })

    /** Whether the faces' buttons start open: a face other than Happy shows, or a face is the part chosen. */
    fun facesOpenAtStart(p: CharacterPicture): Boolean = p.current?.isFace == true || (p.shownFace != null && p.shownFace != CharacterPart.FACE_HAPPY)

    // ---- undo ----

    /** Steps the part buttons, the faces and the eyes make: taken back (and brought back) with the stroke next to them. */
    private val SWITCH_STEPS = setOf("select layer", "toggle visibility")

    /** Steps only making a character makes, which Undo must never take back. */
    private val SETUP_STEPS = setOf("new layer", "rename layer", "move layer", "hide background", "show background")

    fun isSwitch(step: String?): Boolean = step != null && step.trim().lowercase() in SWITCH_STEPS

    fun isSetup(step: String?): Boolean = step != null && step.trim().lowercase() in SETUP_STEPS

    /** At most this many steps are taken back by one tap of Undo (a stroke and the switches before it: a face swap is three). */
    const val MOST_STEPS_A_TAP = 10
}

// ---- the guide: a simple mannequin, in a square 0..1 across and down ----

/** One shape of the guide, in the guide's square (0..1 across and down). */
sealed class GuideShape {
    data class Circle(val x: Float, val y: Float, val r: Float) : GuideShape()

    /** A rounded bar from (x1, y1) to (x2, y2), [r] thick on each side. */
    data class Bar(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val r: Float) : GuideShape()

    data class Oval(val x: Float, val y: Float, val rx: Float, val ry: Float) : GuideShape()
}

/** Where on a canvas the guide's square goes: its corner and side, in canvas pixels. */
data class GuidePlace(val left: Float, val top: Float, val side: Float)

object CharacterGuide {
    /** How much of the canvas's shorter side the mannequin's square takes. */
    const val SHARE = 0.86f

    /** The guide's square on a canvas [width] × [height] pixels: centred, [SHARE] of its shorter side. */
    fun place(width: Int, height: Int): GuidePlace {
        val side = minOf(width, height) * SHARE
        return GuidePlace((width - side) / 2f, (height - side) / 2f, side)
    }

    /** Where the faces go: the front of the head. */
    private fun face(skeleton: Skeleton): GuideShape =
        if (skeleton == Skeleton.FOUR_LEGS) GuideShape.Circle(0.83f, 0.30f, 0.065f) else GuideShape.Circle(0.5f, 0.17f, 0.075f)

    /**
     * Each part's shapes for [skeleton]: two legs and wings stand facing you (the character's left
     * on the right); four legs stand side on, facing right. Every part the skeleton has gets at
     * least one shape; the faces share the front of the head.
     */
    fun shapes(skeleton: Skeleton): Map<CharacterPart, List<GuideShape>> {
        val m = LinkedHashMap<CharacterPart, List<GuideShape>>()
        if (skeleton == Skeleton.FOUR_LEGS) {
            m[CharacterPart.TAIL] = listOf(GuideShape.Bar(0.25f, 0.45f, 0.08f, 0.30f, 0.03f))
            m[CharacterPart.BACK_LEGS] = listOf(GuideShape.Bar(0.30f, 0.56f, 0.29f, 0.84f, 0.04f), GuideShape.Bar(0.38f, 0.56f, 0.39f, 0.84f, 0.04f))
            m[CharacterPart.FRONT_LEGS] = listOf(GuideShape.Bar(0.60f, 0.56f, 0.61f, 0.84f, 0.04f), GuideShape.Bar(0.68f, 0.56f, 0.70f, 0.84f, 0.04f))
            m[CharacterPart.BODY] = listOf(GuideShape.Oval(0.48f, 0.50f, 0.25f, 0.13f))
            m[CharacterPart.HEAD] = listOf(GuideShape.Bar(0.68f, 0.44f, 0.77f, 0.35f, 0.05f), GuideShape.Circle(0.80f, 0.31f, 0.10f))
        } else {
            if (skeleton == Skeleton.WINGS) {
                m[CharacterPart.RIGHT_WING] = listOf(GuideShape.Bar(0.40f, 0.36f, 0.12f, 0.22f, 0.07f))
                m[CharacterPart.LEFT_WING] = listOf(GuideShape.Bar(0.60f, 0.36f, 0.88f, 0.22f, 0.07f))
            }
            m[CharacterPart.TAIL] = listOf(GuideShape.Bar(0.58f, 0.58f, 0.84f, 0.68f, 0.03f))
            m[CharacterPart.RIGHT_LEG] = listOf(GuideShape.Bar(0.44f, 0.60f, 0.41f, 0.92f, 0.055f))
            m[CharacterPart.LEFT_LEG] = listOf(GuideShape.Bar(0.56f, 0.60f, 0.59f, 0.92f, 0.055f))
            m[CharacterPart.BODY] = listOf(GuideShape.Oval(0.5f, 0.45f, 0.13f, 0.17f))
            m[CharacterPart.RIGHT_ARM] = listOf(GuideShape.Bar(0.37f, 0.33f, 0.24f, 0.57f, 0.045f))
            m[CharacterPart.LEFT_ARM] = listOf(GuideShape.Bar(0.63f, 0.33f, 0.76f, 0.57f, 0.045f))
            m[CharacterPart.HEAD] = listOf(GuideShape.Circle(0.5f, 0.17f, 0.11f))
        }
        for (f in CharacterRules.FACES) m[f] = listOf(face(skeleton))
        return m
    }

    /**
     * The parts the guide draws, back to front, with [chosen] the part painting: the skeleton's
     * own (the tail an extra on two legs and wings, drawn only while chosen), and the faces only
     * as the one chosen (over the head, where they go).
     */
    fun drawn(skeleton: Skeleton, chosen: CharacterPart?): List<CharacterPart> = shapes(skeleton).keys.filter { part ->
        when {
            part.isFace -> part == chosen
            part == CharacterPart.TAIL && !CharacterRules.tailFixed(skeleton) -> chosen == CharacterPart.TAIL
            else -> true
        }
    }
}

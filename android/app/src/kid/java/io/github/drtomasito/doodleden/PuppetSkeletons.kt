package io.github.drtomasito.doodleden

import kotlin.math.ceil
import kotlin.math.floor

// Animation A1: the three skeletons as tables. Bone names are fixed for good: presets are written
// against them. Sides are the character's own, as in Character.kt: facing you, its left arm is on
// the right of the picture. Four-leg characters stand side on, facing right; their leg "1" is the
// near one (the character's left, nearer you) and "2" the far one.
//
// Angles follow Puppet.kt: degrees, 0 right, 90 down (clockwise on screen). Each bone has:
// - limb: whether it is an arm or leg bone. A pose gives a limb the way it points on the page; any
//   other bone (body, head, tails, wings) how far it is turned from the way it was drawn;
// - standing: its number in the standing pose (a limb's direction; 0, as drawn, for the others);
// - limit: how far it may turn against its parent (Bone.limit says how the turn is measured);
// - bend: for the lower bone of an arm or leg, which way that elbow or knee bends (+1 clockwise,
//   -1 anticlockwise, from straight), so a dragged hand bends it the natural way;
// - joint and tip on Character mode's guide mannequin (CharacterGuide.shapes, a square 0..1), the
//   fallback when nothing better is known.

/** A point on the guide's square, 0..1 across and down. */
data class GuidePoint(val x: Float, val y: Float)

/** One bone of a skeleton's table. */
data class BoneSpec(
    val name: String,
    val parent: String?,
    val standing: Float,
    val limit: Limit?,
    val joint: GuidePoint,
    val tip: GuidePoint,
    val bend: Int = 0,
    val limb: Boolean = false,
)

/**
 * A handle he drags: the tip of [bone]. Dragging it turns the bones of [chain] (root first, ending
 * with [bone]): one bone turns toward the finger, two bend at the elbow or knee, three curl (a tail).
 */
data class Handle(val bone: String, val chain: List<String>)

/** A skeleton's whole table. */
data class SkeletonTable(
    val skeleton: Skeleton,
    /** Every bone, each after its parent. */
    val bones: List<BoneSpec>,
    /** Which bones carry each layer (root first). */
    val carriers: Map<String, List<String>>,
    /** Layer names bottom to top, pieces ("Front legs 1") included. */
    val bottomUp: List<String>,
    val handles: List<Handle>,
    /** Pairs of bones swapped by a mirror (each pair listed once). */
    val mirrorPairs: List<Pair<String, String>>,
    /** Whether a mirror also turns every bone left to right (front-view skeletons); side-on ones only swap their legs. */
    val mirrorTurns: Boolean,
) {
    fun bone(name: String): BoneSpec? = bones.firstOrNull { it.name == name }
}

object PuppetSkeletons {
    // Fixed bone names.
    const val BODY = "body"
    const val HEAD = "head"
    const val ARM_LEFT_UPPER = "arm_left_upper"
    const val ARM_LEFT_LOWER = "arm_left_lower"
    const val ARM_RIGHT_UPPER = "arm_right_upper"
    const val ARM_RIGHT_LOWER = "arm_right_lower"
    const val LEG_LEFT_UPPER = "leg_left_upper"
    const val LEG_LEFT_LOWER = "leg_left_lower"
    const val LEG_RIGHT_UPPER = "leg_right_upper"
    const val LEG_RIGHT_LOWER = "leg_right_lower"
    const val TAIL_1 = "tail_1"
    const val TAIL_2 = "tail_2"
    const val TAIL_3 = "tail_3"
    const val WING_LEFT = "wing_left"
    const val WING_RIGHT = "wing_right"
    const val FRONT_LEG_1_UPPER = "front_leg_1_upper"
    const val FRONT_LEG_1_LOWER = "front_leg_1_lower"
    const val FRONT_LEG_2_UPPER = "front_leg_2_upper"
    const val FRONT_LEG_2_LOWER = "front_leg_2_lower"
    const val BACK_LEG_1_UPPER = "back_leg_1_upper"
    const val BACK_LEG_1_LOWER = "back_leg_1_lower"
    const val BACK_LEG_2_UPPER = "back_leg_2_upper"
    const val BACK_LEG_2_LOWER = "back_leg_2_lower"

    private val TAILS = listOf(TAIL_1, TAIL_2, TAIL_3)

    private fun g(x: Float, y: Float) = GuidePoint(x, y)

    /** The point [k] thirds of the way from [a] to [b]. */
    private fun third(a: GuidePoint, b: GuidePoint, k: Int) = GuidePoint(a.x + (b.x - a.x) * k / 3f, a.y + (b.y - a.y) * k / 3f)

    /** A tail of three, swinging 90 degrees either way from how it was drawn, each joint curling 60 either way. */
    private fun tail(base: GuidePoint, end: GuidePoint): List<BoneSpec> = listOf(
        BoneSpec(TAIL_1, BODY, 0f, Limit(-90f, 90f), base, third(base, end, 1)),
        BoneSpec(TAIL_2, TAIL_1, 0f, Limit(-60f, 60f), third(base, end, 1), third(base, end, 2)),
        BoneSpec(TAIL_3, TAIL_2, 0f, Limit(-60f, 60f), third(base, end, 2), end),
    )

    // ---- two legs (and wings, which add two bones): standing facing you ----

    private val TWO_LEG_BONES: List<BoneSpec> = listOf(
        // The body turns at the hips and ends at the neck.
        BoneSpec(BODY, null, 0f, null, g(0.5f, 0.60f), g(0.5f, 0.28f)),
        // The head turns 30 degrees either way from how it was drawn.
        BoneSpec(HEAD, BODY, 0f, Limit(-30f, 30f), g(0.5f, 0.28f), g(0.5f, 0.06f)),
        // The left arm is on the right of the picture. Up and out is anticlockwise; nearly all the way up, a little across the chest.
        BoneSpec(ARM_LEFT_UPPER, BODY, 90f, Limit(5f, 250f), g(0.63f, 0.33f), g(0.695f, 0.45f), limb = true),
        // Its elbow bends anticlockwise: with the arm out to the side, the hand comes up (a wave).
        BoneSpec(ARM_LEFT_LOWER, ARM_LEFT_UPPER, 90f, Limit(-150f, 0f), g(0.695f, 0.45f), g(0.76f, 0.57f), bend = -1, limb = true),
        BoneSpec(ARM_RIGHT_UPPER, BODY, 90f, Limit(110f, 355f), g(0.37f, 0.33f), g(0.305f, 0.45f), limb = true),
        BoneSpec(ARM_RIGHT_LOWER, ARM_RIGHT_UPPER, 90f, Limit(0f, 150f), g(0.305f, 0.45f), g(0.24f, 0.57f), bend = 1, limb = true),
        // Legs swing out well past level (a karate kick to the side), a little across. Knees bend
        // the other way from elbows: with the thigh lifted out, the shin hangs down (a march, a squat).
        BoneSpec(LEG_LEFT_UPPER, BODY, 90f, Limit(35f, 210f), g(0.56f, 0.60f), g(0.575f, 0.76f), limb = true),
        BoneSpec(LEG_LEFT_LOWER, LEG_LEFT_UPPER, 90f, Limit(0f, 150f), g(0.575f, 0.76f), g(0.59f, 0.92f), bend = 1, limb = true),
        BoneSpec(LEG_RIGHT_UPPER, BODY, 90f, Limit(150f, 325f), g(0.44f, 0.60f), g(0.425f, 0.76f), limb = true),
        BoneSpec(LEG_RIGHT_LOWER, LEG_RIGHT_UPPER, 90f, Limit(-150f, 0f), g(0.425f, 0.76f), g(0.41f, 0.92f), bend = -1, limb = true),
    ) + tail(g(0.58f, 0.58f), g(0.84f, 0.68f))

    private val WING_BONES: List<BoneSpec> = listOf(
        // From how they were drawn: up is anticlockwise for the left wing (on the right of the
        // picture), 60 degrees; down clockwise, 70.
        BoneSpec(WING_LEFT, BODY, 0f, Limit(-60f, 70f), g(0.60f, 0.36f), g(0.88f, 0.22f)),
        BoneSpec(WING_RIGHT, BODY, 0f, Limit(-70f, 60f), g(0.40f, 0.36f), g(0.12f, 0.22f)),
    )

    // ---- four legs: side on, facing right ----

    private fun leg(upper: String, lower: String, top: GuidePoint, foot: GuidePoint): List<BoneSpec> {
        val knee = GuidePoint((top.x + foot.x) / 2f, (top.y + foot.y) / 2f)
        // A leg swings 70 degrees either way; its knee bends clockwise only (the paw goes back, toward the tail).
        return listOf(
            BoneSpec(upper, BODY, 90f, Limit(20f, 160f), top, knee, limb = true),
            BoneSpec(lower, upper, 90f, Limit(0f, 150f), knee, foot, bend = 1, limb = true),
        )
    }

    private val FOUR_LEG_BONES: List<BoneSpec> = listOf(
        // The body turns at its back end (the hips) and points forward to the shoulders.
        BoneSpec(BODY, null, 0f, null, g(0.30f, 0.50f), g(0.66f, 0.50f)),
        // The head on its neck: from how it was drawn it looks up 40 degrees and down 35.
        BoneSpec(HEAD, BODY, 0f, Limit(-40f, 35f), g(0.68f, 0.44f), g(0.868f, 0.236f)),
    ) +
        leg(FRONT_LEG_1_UPPER, FRONT_LEG_1_LOWER, g(0.60f, 0.56f), g(0.61f, 0.84f)) +
        leg(FRONT_LEG_2_UPPER, FRONT_LEG_2_LOWER, g(0.68f, 0.56f), g(0.70f, 0.84f)) +
        leg(BACK_LEG_1_UPPER, BACK_LEG_1_LOWER, g(0.30f, 0.56f), g(0.29f, 0.84f)) +
        leg(BACK_LEG_2_UPPER, BACK_LEG_2_LOWER, g(0.38f, 0.56f), g(0.39f, 0.84f)) +
        tail(g(0.25f, 0.45f), g(0.08f, 0.30f))

    // ---- which bones carry which layer ----

    private fun faceCarriers(): Map<String, List<String>> = CharacterRules.FACES.associate { it.layerName to listOf(HEAD) }

    private val TWO_LEG_CARRIERS: Map<String, List<String>> = linkedMapOf(
        CharacterPart.HEAD.layerName to listOf(HEAD),
        CharacterPart.BODY.layerName to listOf(BODY),
        CharacterPart.LEFT_ARM.layerName to listOf(ARM_LEFT_UPPER, ARM_LEFT_LOWER),
        CharacterPart.RIGHT_ARM.layerName to listOf(ARM_RIGHT_UPPER, ARM_RIGHT_LOWER),
        CharacterPart.LEFT_LEG.layerName to listOf(LEG_LEFT_UPPER, LEG_LEFT_LOWER),
        CharacterPart.RIGHT_LEG.layerName to listOf(LEG_RIGHT_UPPER, LEG_RIGHT_LOWER),
        CharacterPart.TAIL.layerName to TAILS,
    ) + faceCarriers()

    private val WING_CARRIERS: Map<String, List<String>> = TWO_LEG_CARRIERS + linkedMapOf(
        CharacterPart.LEFT_WING.layerName to listOf(WING_LEFT),
        CharacterPart.RIGHT_WING.layerName to listOf(WING_RIGHT),
    )

    private val FOUR_LEG_CARRIERS: Map<String, List<String>> = linkedMapOf(
        CharacterPart.HEAD.layerName to listOf(HEAD),
        CharacterPart.BODY.layerName to listOf(BODY),
        // A layer of two legs not cut in two moves as the near leg (both legs together).
        CharacterPart.FRONT_LEGS.layerName to listOf(FRONT_LEG_1_UPPER, FRONT_LEG_1_LOWER),
        "${CharacterPart.FRONT_LEGS.layerName} 1" to listOf(FRONT_LEG_1_UPPER, FRONT_LEG_1_LOWER),
        "${CharacterPart.FRONT_LEGS.layerName} 2" to listOf(FRONT_LEG_2_UPPER, FRONT_LEG_2_LOWER),
        CharacterPart.BACK_LEGS.layerName to listOf(BACK_LEG_1_UPPER, BACK_LEG_1_LOWER),
        "${CharacterPart.BACK_LEGS.layerName} 1" to listOf(BACK_LEG_1_UPPER, BACK_LEG_1_LOWER),
        "${CharacterPart.BACK_LEGS.layerName} 2" to listOf(BACK_LEG_2_UPPER, BACK_LEG_2_LOWER),
        CharacterPart.TAIL.layerName to TAILS,
    ) + faceCarriers()

    /** The pieces a layer holding two things is cut into ("Front legs" into "Front legs 1" and "Front legs 2"); none for other layers. */
    fun pieces(skeleton: Skeleton, part: CharacterPart): List<String> =
        if (skeleton == Skeleton.FOUR_LEGS && (part == CharacterPart.FRONT_LEGS || part == CharacterPart.BACK_LEGS)) {
            listOf("${part.layerName} 1", "${part.layerName} 2")
        } else {
            emptyList()
        }

    /** Layer names bottom to top: Character mode's order, a cut layer as its far piece, itself, its near piece. */
    private fun bottomUp(skeleton: Skeleton): List<String> = CharacterRules.madeBottomUp(skeleton).flatMap { part ->
        val p = pieces(skeleton, part)
        if (p.isEmpty()) listOf(part.layerName) else listOf(p[1], part.layerName, p[0])
    }

    // ---- handles ----

    private fun limbHandles(pairs: List<Pair<String, String>>) = pairs.map { (u, l) -> Handle(l, listOf(u, l)) }

    private val TWO_LEG_HANDLES: List<Handle> = limbHandles(
        listOf(ARM_LEFT_UPPER to ARM_LEFT_LOWER, ARM_RIGHT_UPPER to ARM_RIGHT_LOWER, LEG_LEFT_UPPER to LEG_LEFT_LOWER, LEG_RIGHT_UPPER to LEG_RIGHT_LOWER),
    ) + Handle(HEAD, listOf(HEAD)) + Handle(TAIL_3, TAILS)

    private val FOUR_LEG_HANDLES: List<Handle> = limbHandles(
        listOf(
            FRONT_LEG_1_UPPER to FRONT_LEG_1_LOWER, FRONT_LEG_2_UPPER to FRONT_LEG_2_LOWER,
            BACK_LEG_1_UPPER to BACK_LEG_1_LOWER, BACK_LEG_2_UPPER to BACK_LEG_2_LOWER,
        ),
    ) + Handle(HEAD, listOf(HEAD)) + Handle(TAIL_3, TAILS)

    private val SIDE_PAIRS = listOf(
        ARM_LEFT_UPPER to ARM_RIGHT_UPPER, ARM_LEFT_LOWER to ARM_RIGHT_LOWER,
        LEG_LEFT_UPPER to LEG_RIGHT_UPPER, LEG_LEFT_LOWER to LEG_RIGHT_LOWER,
    )

    private val TABLES: Map<Skeleton, SkeletonTable> = mapOf(
        Skeleton.TWO_LEGS to SkeletonTable(
            Skeleton.TWO_LEGS, TWO_LEG_BONES, TWO_LEG_CARRIERS, bottomUp(Skeleton.TWO_LEGS), TWO_LEG_HANDLES, SIDE_PAIRS, mirrorTurns = true,
        ),
        Skeleton.WINGS to SkeletonTable(
            Skeleton.WINGS, TWO_LEG_BONES + WING_BONES, WING_CARRIERS, bottomUp(Skeleton.WINGS),
            TWO_LEG_HANDLES + Handle(WING_LEFT, listOf(WING_LEFT)) + Handle(WING_RIGHT, listOf(WING_RIGHT)),
            SIDE_PAIRS + (WING_LEFT to WING_RIGHT), mirrorTurns = true,
        ),
        Skeleton.FOUR_LEGS to SkeletonTable(
            Skeleton.FOUR_LEGS, FOUR_LEG_BONES, FOUR_LEG_CARRIERS, bottomUp(Skeleton.FOUR_LEGS), FOUR_LEG_HANDLES,
            listOf(
                FRONT_LEG_1_UPPER to FRONT_LEG_2_UPPER, FRONT_LEG_1_LOWER to FRONT_LEG_2_LOWER,
                BACK_LEG_1_UPPER to BACK_LEG_2_UPPER, BACK_LEG_1_LOWER to BACK_LEG_2_LOWER,
            ),
            mirrorTurns = false,
        ),
    )

    /** [skeleton]'s table. */
    fun table(skeleton: Skeleton): SkeletonTable = TABLES.getValue(skeleton)

    /** [skeleton]'s bone names, each after its parent. */
    fun boneNames(skeleton: Skeleton): List<String> = table(skeleton).bones.map { it.name }

    /** The limit of [bone] in [skeleton], or null (the root, or a bone it does not have). */
    fun limit(skeleton: Skeleton, bone: String): Limit? = table(skeleton).bone(bone)?.limit

    /** [bone]'s number in [skeleton]'s standing pose: a limb's direction, 0 (as drawn) for the others and for a bone it does not have. */
    fun standingAngle(skeleton: Skeleton, bone: String): Float = table(skeleton).bone(bone)?.standing ?: 0f

    /** Whether [bone] is an arm or leg bone of [skeleton] (a pose says where it points), not one a pose turns from as drawn. */
    fun isLimb(skeleton: Skeleton, bone: String): Boolean = table(skeleton).bone(bone)?.limb == true

    /** The way an elbow or knee ([lowerBone]) bends: +1 clockwise, -1 anticlockwise, 0 not a hinge. */
    fun bendWay(skeleton: Skeleton, lowerBone: String): Int = table(skeleton).bone(lowerBone)?.bend ?: 0

    /** The handles he can drag on [skeleton]: hands, feet (paws), head, tail tip, wing tips. */
    fun handles(skeleton: Skeleton): List<Handle> = table(skeleton).handles

    /** Whether [skeleton] has a layer (or piece) named [layer] with bones to carry it. */
    fun carries(skeleton: Skeleton, layer: String): Boolean = table(skeleton).carriers.keys.any { it.equals(layer.trim(), ignoreCase = true) }

    /** The bones that carry layer [layer] (a piece's name, "Front legs 1", included), root first; the body for a layer not known. */
    fun bonesFor(skeleton: Skeleton, layer: String): List<String> {
        val t = table(skeleton)
        t.carriers[layer]?.let { return it }
        val key = t.carriers.keys.firstOrNull { it.equals(layer.trim(), ignoreCase = true) }
        return key?.let { t.carriers.getValue(it) } ?: listOf(BODY)
    }

    /** Where layer [layer] goes in the stacking order (0 at the bottom), or null if [skeleton] has no such layer. */
    fun stackPlace(skeleton: Skeleton, layer: String): Int? =
        table(skeleton).bottomUp.indexOfFirst { it.equals(layer.trim(), ignoreCase = true) }.takeIf { it >= 0 }

    /** The character part a layer or piece is ("Front legs 2" is Front legs), or null. */
    fun basePart(layer: String): CharacterPart? {
        CharacterRules.partNamed(layer)?.let { return it }
        val stripped = layer.trim().replace(Regex("\\s+\\d+$"), "")
        return CharacterRules.partNamed(stripped)
    }

    /** The pose standing: arms and legs hanging straight down (four legs: legs straight down), everything else as drawn. */
    fun standingPose(skeleton: Skeleton): Pose = Pose(table(skeleton).bones.associate { it.name to it.standing })

    // ---- the default puppet, from the guide's mannequin ----

    /** [p] on the guide's square placed at [at], as canvas pixels. */
    fun onCanvas(p: GuidePoint, at: GuidePlace): PuppetPoint = PuppetPoint(at.left + p.x * at.side, at.top + p.y * at.side)

    /** Where [skeleton]'s joints are on a [width] × [height] canvas when nothing better is known: the guide mannequin's bones. */
    fun defaultBones(skeleton: Skeleton, width: Int, height: Int): List<Bone> {
        val at = CharacterGuide.place(width, height)
        return table(skeleton).bones.map { Bone(it.name, it.parent, onCanvas(it.joint, at), onCanvas(it.tip, at), it.limit) }
    }

    /**
     * A whole puppet of [skeleton] on a [width] × [height] canvas made from the guide's mannequin:
     * its default bones, and one part per layer (each four-leg pair cut in two) boxed around the
     * guide's shapes. The fallback for the auto-rig, and the wooden doll.
     */
    fun defaultPuppet(skeleton: Skeleton, width: Int, height: Int, id: String = "doll", drawing: String = ""): Puppet {
        val at = CharacterGuide.place(width, height)
        val parts = ArrayList<Part>()
        for ((part, shapes) in CharacterGuide.shapes(skeleton)) {
            val pieces = pieces(skeleton, part)
            val named: List<Pair<String, List<GuideShape>>> =
                if (pieces.size == shapes.size && pieces.isNotEmpty()) pieces.mapIndexed { i, n -> n to listOf(shapes[i]) } else listOf(part.layerName to shapes)
            for ((layer, s) in named) {
                parts += Part(
                    layer = layer,
                    file = "parts/$layer.png",
                    box = box(s, at, width, height),
                    order = stackPlace(skeleton, layer) ?: parts.size,
                    bones = bonesFor(skeleton, layer),
                    face = part.takeIf { it.isFace },
                )
            }
        }
        return Puppet(id, skeleton, drawing, width, height, defaultBones(skeleton, width, height), parts.sortedBy { it.order })
    }

    /** The canvas box around [shapes], inside the canvas. */
    private fun box(shapes: List<GuideShape>, at: GuidePlace, width: Int, height: Int): PartBox {
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        fun add(x: Float, y: Float, rx: Float, ry: Float) {
            l = minOf(l, x - rx); r = maxOf(r, x + rx); t = minOf(t, y - ry); b = maxOf(b, y + ry)
        }
        for (s in shapes) when (s) {
            is GuideShape.Circle -> add(s.x, s.y, s.r, s.r)
            is GuideShape.Oval -> add(s.x, s.y, s.rx, s.ry)
            is GuideShape.Bar -> { add(s.x1, s.y1, s.r, s.r); add(s.x2, s.y2, s.r, s.r) }
        }
        val left = floor(at.left + l * at.side).toInt().coerceIn(0, width - 1)
        val top = floor(at.top + t * at.side).toInt().coerceIn(0, height - 1)
        val right = ceil(at.left + r * at.side).toInt().coerceIn(left + 1, width)
        val bottom = ceil(at.top + b * at.side).toInt().coerceIn(top + 1, height)
        return PartBox(left, top, right - left, bottom - top)
    }
}

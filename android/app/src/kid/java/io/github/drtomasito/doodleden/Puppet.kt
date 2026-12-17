package io.github.drtomasito.doodleden

import kotlin.math.atan2
import kotlin.math.hypot

// Animation A1: the puppet's data, as plain Kotlin with no screen and no engine. A character drawn
// in parts (Character mode) becomes a paper puppet: each part a small picture turning at a joint,
// arms, legs and tails bending. Poses, moves and movies are "a puppet plus poses".
//
// Conventions, used everywhere in the Puppet files:
// - Positions are canvas pixels as drawn: origin top left, x to the right, y DOWN.
// - Angles are degrees on the page, measured from pointing right, CLOCKWISE on screen (because y is
//   down): 0 points right, 90 points down, -90 (or 270) points up, 180 points left. The same way
//   Android's Canvas.rotate turns.
// - A pose (see Pose) gives arms and legs the way they POINT on the page (with the body as drawn),
//   so one Walk fits every drawing; the body, head, tails and wings say how far they are TURNED
//   from the way they were drawn (a tail drawn on the left stays on the left). Every bone turns
//   with its parent.
// - Distances inside a pose (a jump, a step) are in character heights (PuppetSolve.height); a
//   pose's shift (PoseShift) and an actor's place (PuppetPlace, page pixels) are different types.
// - Whole-character turns, sizes and squashes pivot about the feet (PuppetSolve.anchor).
// - Times are milliseconds.
//
// Files are JSON, each carrying "version": 1. Unknown fields are ignored, a missing optional field
// takes its default, and a file from a newer version is refused (PuppetRead.TooNew), never a crash.

/** A point (canvas or page pixels). */
data class PuppetPoint(val x: Float, val y: Float) {
    operator fun plus(o: PuppetPoint) = PuppetPoint(x + o.x, y + o.y)

    operator fun minus(o: PuppetPoint) = PuppetPoint(x - o.x, y - o.y)

    operator fun times(k: Float) = PuppetPoint(x * k, y * k)

    /** Distance from the origin. */
    val length: Float get() = hypot(x, y)

    /** The way this vector points, in degrees (see the conventions above); 0 for a zero vector. */
    val angle: Float get() = if (x == 0f && y == 0f) 0f else Math.toDegrees(atan2(y, x).toDouble()).toFloat()

    fun distanceTo(o: PuppetPoint): Float = hypot(x - o.x, y - o.y)

    companion object {
        val ZERO = PuppetPoint(0f, 0f)
    }
}

/**
 * How far a bone may turn against its parent: its direction minus its parent's, going clockwise
 * from [from] round to [to] (degrees; [to] >= [from], and the range may pass 180). An elbow bending
 * one way only from straight is `Limit(-150f, 0f)`.
 */
data class Limit(val from: Float, val to: Float) {
    /** Whether the turn [relative] (any angle) is inside. */
    fun allows(relative: Float): Boolean {
        val d = PuppetMath.wrap360(relative - from)
        return d <= (to - from) + EPS || d >= 360f - EPS
    }

    /**
     * [relative] brought inside: unchanged if it is; else the nearer end. With [current] (the turn
     * before this change, inside), the end it meets turning from [current] toward [relative] the
     * short way, so a limb pushed past an end stays at that end and never jumps to the other.
     */
    fun clamp(relative: Float, current: Float? = null): Float {
        if (allows(relative)) return relative
        if (current != null && allows(current)) {
            // The end it reaches turning from where it was toward [relative] the short way.
            return if (PuppetMath.turn(current, relative) >= 0f) to else from
        }
        val toFrom = kotlin.math.abs(PuppetMath.turn(relative, from))
        val toTo = kotlin.math.abs(PuppetMath.turn(relative, to))
        return if (toFrom <= toTo) from else to
    }

    /** The same limit for the other side (left and right swapped, as a mirror does). */
    fun mirrored(): Limit = Limit(-to, -from)

    private companion object {
        const val EPS = 1e-3f
    }
}

/**
 * A bone: a fixed [name] (see PuppetSkeletons), its [parent]'s name (null for the one root), its
 * [joint] (where it turns) and [tip] (where it ends), both canvas pixels as drawn, and its [limit]
 * on its turn against its parent (null: turns freely). The turn is, for an arm or leg bone, its
 * direction minus its parent's (so an elbow's range is about straight, however it was drawn); for
 * any other bone, how far it is turned from the angle it was drawn at to its parent.
 * PuppetSolve.turns gives them. These limits are the only ones used: by dragging, blending and
 * clamping alike.
 */
data class Bone(val name: String, val parent: String?, val joint: PuppetPoint, val tip: PuppetPoint, val limit: Limit? = null) {
    /** The way it points as drawn. */
    val drawnAngle: Float get() = (tip - joint).angle

    val length: Float get() = joint.distanceTo(tip)
}

/** A box cut from the canvas: its corner and size, canvas pixels. */
data class PartBox(val left: Int, val top: Int, val width: Int, val height: Int)

/**
 * A part: the picture of one layer, or of one thing in a layer that held two (the four-leg
 * skeleton's "Front legs" cut into "Front legs 1" and "Front legs 2").
 *
 * - [layer]: the layer's name (`CharacterPart.layerName`), with " 1", " 2" after it for a piece.
 * - [file]: its picture, relative to the puppet's folder (e.g. "parts/Left arm.png").
 * - [box]: where the picture was cut from the canvas.
 * - [order]: its place in the stacking order, 0 at the bottom.
 * - [bones]: one bone carries it stiffly; two or three (an arm, a leg, a tail, root first) bend it.
 * - [face]: for a face, which one it is.
 * - [skin]: one picture following many bones at once (a character made from one flat picture):
 *   each point of it follows the bones near it, nearer bones more. Then [bones] are all the bones
 *   it follows, in any order, and [layer] is any name (e.g. "Picture").
 */
data class Part(
    val layer: String,
    val file: String,
    val box: PartBox,
    val order: Int,
    val bones: List<String>,
    val face: CharacterPart? = null,
    val skin: Boolean = false,
) {
    /** The character part it is (the number after a piece's name ignored), or null. */
    val characterPart: CharacterPart? get() = PuppetSkeletons.basePart(layer)

    /** Whether it bends along two or more bones (or follows them as a skin), rather than turning stiffly with one. */
    val bends: Boolean get() = bones.size >= 2
}

/**
 * A rigged character. [skeleton] is Character mode's; [drawing] the drawing's folder it came from;
 * [width] × [height] that drawing's canvas; [handPlaced] the bones whose joint he placed by hand,
 * [handPlacedTips] those whose tip he did (both kept when the puppet is made again).
 *
 * Its [bones] may be any of its skeleton's, not all: a character made from one flat picture can be
 * "one piece" (only `body`, carrying one part: it is still placed, sized, turned, flipped, squashed
 * and bounced by a pose's shift), or have a skeleton's bones laid over one picture as a [Part]
 * with `skin`. A pose's directions for bones it lacks are simply not used.
 */
data class Puppet(
    val id: String,
    val skeleton: Skeleton,
    val drawing: String,
    val width: Int,
    val height: Int,
    val bones: List<Bone>,
    val parts: List<Part>,
    val handPlaced: Set<String> = emptySet(),
    val handPlacedTips: Set<String> = emptySet(),
) {
    fun bone(name: String): Bone? = bones.firstOrNull { it.name == name }

    /** The root bone (no parent), or the first bone if none is marked. */
    val root: Bone? get() = bones.firstOrNull { it.parent == null } ?: bones.firstOrNull()

    /** The faces it has, in Character mode's order (Happy first). */
    val faces: List<CharacterPart> get() = CharacterRules.FACES.filter { f -> parts.any { it.face == f } }

    /** The parts bottom to top. */
    val stacked: List<Part> get() = parts.sortedBy { it.order }

    fun toJson(): String = JsText.write(PuppetFiles.puppetJs(this))

    companion object {
        fun fromJson(text: String): PuppetRead<Puppet> = PuppetFiles.read(text, "puppet") { PuppetFiles.puppetOf(it) }
    }
}

/**
 * Where a whole character stands on a stage or in a movie (an [Actor]): [x] and [y] are PAGE PIXELS
 * where its feet (PuppetSolve.anchor) go; [size] a multiple of as drawn; [turn] degrees clockwise;
 * [flipped] facing the other way; [stretch] squash and stretch along its own up (1 as drawn; 1.2
 * taller and thinner, 0.8 lower and wider; the area stays the same). Turning, sizing and squashing
 * pivot about the feet.
 */
data class PuppetPlace(
    val x: Float = 0f,
    val y: Float = 0f,
    val size: Float = 1f,
    val turn: Float = 0f,
    val flipped: Boolean = false,
    val stretch: Float = 1f,
)

/**
 * How a pose moves the whole character from where it stands: [x] and [y] in CHARACTER HEIGHTS (y
 * down: a jump is y = -0.5), [size] a multiple, [turn] degrees clockwise about the feet (90 lies it
 * on its side: Fall over), [flipped] facing the other way, [stretch] squash and stretch along its
 * own up, about its feet (a squash before a jump is 0.8).
 */
data class PoseShift(
    val x: Float = 0f,
    val y: Float = 0f,
    val size: Float = 1f,
    val turn: Float = 0f,
    val flipped: Boolean = false,
    val stretch: Float = 1f,
) {
    companion object {
        /** Where it stands, unchanged. */
        val HOME = PoseShift()
    }
}

/**
 * A pose. [directions] holds a number for each bone it names:
 * - for an ARM or LEG bone (PuppetSkeletons.isLimb): the way it points on the page, in degrees, as
 *   if the body were as drawn (not turned); when the body turns, it turns with it;
 * - for the BODY, HEAD, TAILS and WINGS: how far it is turned (degrees clockwise) from the way it
 *   was drawn against its parent (0: as drawn; the body's turn turns everything);
 * - a bone not named keeps the angle it was drawn at to its parent (so the empty pose shows the
 *   puppet exactly as drawn, and a pose of the body alone turns the whole character).
 * Then the whole character's [shift] and the [face] showing (null: the puppet's first face).
 *
 * Because arms and legs say where they point, not how far they turned from the drawing, one pose
 * fits every character of its skeleton, whatever way he drew the arms; because the rest say how far
 * they turned, a tail or a head stays the way he drew it unless a pose turns it.
 */
data class Pose(
    val directions: Map<String, Float> = emptyMap(),
    val shift: PoseShift = PoseShift.HOME,
    val face: CharacterPart? = null,
) {
    fun with(bone: String, angle: Float): Pose = copy(directions = directions + (bone to angle))
}

/** How long a frame of a move shows, as the buttons say. */
enum class FrameSpeed(val id: String, val label: String, val millis: Int) {
    SLOW("slow", "Slow", 800),
    NORMAL("normal", "Normal", 400),
    FAST("fast", "Fast", 200),
    ;

    companion object {
        fun byId(id: String?): FrameSpeed? = entries.firstOrNull { it.id == id }
    }
}

/** A frame of a move: a [pose] for [speed]'s time, or exactly [millis] if given (presets). */
data class MoveFrame(val pose: Pose, val speed: FrameSpeed = FrameSpeed.NORMAL, val millis: Int? = null) {
    /** How long it lasts, at least 1 ms. */
    val length: Int get() = (millis ?: speed.millis).coerceAtLeast(1)
}

/**
 * A move (a motion): its [id] (what motion cards name), [name] as shown, the [skeleton] it is for,
 * its [frames], how it ends ([end]: round again, back the other way, or once) and how [smooth]ly it
 * glides from frame to frame (Off snaps like a flip book).
 */
data class Move(
    val id: String,
    val name: String,
    val skeleton: Skeleton,
    val frames: List<MoveFrame>,
    val end: SmoothEnd = SmoothEnd.LOOP,
    val smooth: Smooth = Smooth.LITTLE,
    /**
     * A3: with Smooth "A little", glide through the frames in one flowing curve (PuppetGlide), not
     * easing to a stop at each one: a frame that turns a bone back the way it came is still a stop.
     * The ready-made moves use it. Written to a file only when true; a file without it reads false.
     */
    val curve: Boolean = false,
) {
    fun toJson(): String = JsText.write(PuppetFiles.moveJs(this))

    companion object {
        fun fromJson(text: String): PuppetRead<Move> = PuppetFiles.read(text, "move") { PuppetFiles.moveOf(it) }
    }
}

/** A movie's background: one of his pictures (a file in the movie's folder) or a plain colour. */
sealed class Background {
    data class Picture(val file: String) : Background()

    /** A colour as 0xAARRGGBB. */
    data class Fill(val argb: Int) : Background()
}

/** A motion card: play move [move] (its id) this many [times] (1 or more; a file saying less reads as 1). */
data class MotionCard(val move: String, val times: Int = 1)

/** A character in a movie: which [puppet] (its id), where it stands ([placement], page pixels), and its row of motion [cards]. */
data class Actor(val puppet: String, val placement: PuppetPlace, val cards: List<MotionCard> = emptyList())

/** A movie: its [background], the picture's [width] × [height], its [actors] back to front, and whether it [loops]. */
data class Movie(
    val id: String,
    val background: Background,
    val width: Int,
    val height: Int,
    val actors: List<Actor> = emptyList(),
    val loops: Boolean = false,
) {
    fun toJson(): String = JsText.write(PuppetFiles.movieJs(this))

    companion object {
        fun fromJson(text: String): PuppetRead<Movie> = PuppetFiles.read(text, "movie") { PuppetFiles.movieOf(it) }
    }
}

/** What reading a file gave: the thing, a refusal of a newer version, or what was broken. Never a crash. */
sealed class PuppetRead<out T> {
    data class Ok<T>(val value: T) : PuppetRead<T>()

    /** Written by a newer app (its [version]); left alone, not read. */
    data class TooNew(val version: Int) : PuppetRead<Nothing>()

    /** Not readable: [why] says what was wrong. */
    data class Broken(val why: String) : PuppetRead<Nothing>()

    /** The thing, or null if it could not be read. */
    fun valueOrNull(): T? = (this as? Ok<T>)?.value
}

/** The JSON shape of the puppet files. */
internal object PuppetFiles {
    /** The version these files are written as, and the newest read. */
    const val VERSION = 1

    fun <T> read(text: String, what: String, make: (JsFields) -> T): PuppetRead<T> = try {
        val f = JsFields(JsText.parse(text), what)
        val version = f.int("version", VERSION)
        if (version > VERSION) PuppetRead.TooNew(version) else PuppetRead.Ok(make(f))
    } catch (e: JsProblem) {
        PuppetRead.Broken(e.message ?: "Not readable")
    } catch (e: RuntimeException) {
        PuppetRead.Broken("Not readable: ${e.message ?: e.javaClass.simpleName}")
    }

    // ---- small pieces ----

    private fun point(p: PuppetPoint): Js = Js.Arr(listOf(Js.num(p.x), Js.num(p.y)))

    private fun pointOf(v: Js?, what: String): PuppetPoint {
        val items = (v as? Js.Arr)?.items ?: throw JsProblem("$what is not [x, y]")
        if (items.size != 2) throw JsProblem("$what is not [x, y]")
        return PuppetPoint(JsFields.floatOf(items[0], what), JsFields.floatOf(items[1], what))
    }

    private fun limitJs(l: Limit?): Js = if (l == null) Js.Null else Js.Arr(listOf(Js.num(l.from), Js.num(l.to)))

    private fun limitOf(v: Js, what: String): Limit? {
        if (v == Js.Null) return null
        val items = (v as? Js.Arr)?.items ?: throw JsProblem("$what is not [from, to]")
        if (items.size != 2) throw JsProblem("$what is not [from, to]")
        val from = JsFields.floatOf(items[0], what)
        val to = JsFields.floatOf(items[1], what)
        if (to < from) throw JsProblem("$what ends before it starts")
        return Limit(from, to)
    }

    private fun faceOf(name: String?): CharacterPart? = name?.let { CharacterRules.partNamed(it) }?.takeIf { it.isFace }

    private fun skeletonOf(f: JsFields): Skeleton {
        val id = f.str("skeleton")
        return Skeleton.byId(id) ?: throw JsProblem("Unknown skeleton \"$id\"")
    }

    // ---- placement and pose ----

    fun shiftJs(p: PoseShift): Js = Js.obj(
        "x" to Js.num(p.x), "y" to Js.num(p.y), "size" to Js.num(p.size), "turn" to Js.num(p.turn), "flipped" to Js.Bool(p.flipped),
        "stretch" to if (p.stretch == 1f) null else Js.num(p.stretch),
    )

    fun shiftOf(f: JsFields): PoseShift = PoseShift(
        x = f.float("x", 0f), y = f.float("y", 0f), size = f.float("size", 1f), turn = f.float("turn", 0f), flipped = f.bool("flipped", false),
        stretch = f.float("stretch", 1f).takeIf { it > 0f } ?: 1f,
    )

    fun placementJs(p: PuppetPlace): Js = Js.obj(
        "x" to Js.num(p.x), "y" to Js.num(p.y), "size" to Js.num(p.size), "turn" to Js.num(p.turn), "flipped" to Js.Bool(p.flipped),
        "stretch" to if (p.stretch == 1f) null else Js.num(p.stretch),
    )

    fun placementOf(f: JsFields): PuppetPlace = PuppetPlace(
        x = f.float("x", 0f), y = f.float("y", 0f), size = f.float("size", 1f), turn = f.float("turn", 0f), flipped = f.bool("flipped", false),
        stretch = f.float("stretch", 1f).takeIf { it > 0f } ?: 1f,
    )

    fun poseJs(p: Pose): Js = Js.obj(
        "directions" to Js.Obj(LinkedHashMap<String, Js>().apply { for ((k, v) in p.directions) put(k, Js.num(v)) }),
        "shift" to if (p.shift == PoseShift.HOME) null else shiftJs(p.shift),
        "face" to p.face?.let { Js.Str(it.layerName) },
    )

    fun poseOf(f: JsFields): Pose {
        val dirs = LinkedHashMap<String, Float>()
        if (f.given("directions")) {
            val d = f.obj("directions")
            val obj = f.raw("directions") as? Js.Obj ?: throw JsProblem("pose.directions is not an object")
            for (k in obj.fields.keys) dirs[k] = d.float(k)
        }
        return Pose(
            directions = dirs,
            shift = if (f.given("shift")) shiftOf(f.obj("shift")) else PoseShift.HOME,
            face = faceOf(f.strOrNull("face")),
        )
    }

    // ---- puppet ----

    fun puppetJs(p: Puppet): Js = Js.obj(
        "version" to Js.num(VERSION),
        "id" to Js.Str(p.id),
        "skeleton" to Js.Str(p.skeleton.id),
        "drawing" to Js.Str(p.drawing),
        "width" to Js.num(p.width),
        "height" to Js.num(p.height),
        "bones" to Js.Arr(
            p.bones.map { b ->
                Js.obj(
                    "name" to Js.Str(b.name),
                    "parent" to (b.parent?.let { Js.Str(it) } ?: Js.Null),
                    "joint" to point(b.joint),
                    "tip" to point(b.tip),
                    "limit" to limitJs(b.limit),
                )
            },
        ),
        "parts" to Js.Arr(
            p.parts.map { part ->
                Js.obj(
                    "layer" to Js.Str(part.layer),
                    "file" to Js.Str(part.file),
                    "box" to Js.Arr(listOf(Js.num(part.box.left), Js.num(part.box.top), Js.num(part.box.width), Js.num(part.box.height))),
                    "order" to Js.num(part.order),
                    "bones" to Js.Arr(part.bones.map { Js.Str(it) }),
                    "face" to part.face?.let { Js.Str(it.layerName) },
                    "skin" to if (part.skin) Js.Bool(true) else null,
                )
            },
        ),
        "handPlaced" to Js.Arr(p.handPlaced.sorted().map { Js.Str(it) }),
        "handPlacedTips" to Js.Arr(p.handPlacedTips.sorted().map { Js.Str(it) }),
    )

    fun puppetOf(f: JsFields): Puppet {
        val skeleton = skeletonOf(f)
        val bones = f.list("bones").mapIndexed { i, v ->
            val b = JsFields(v, "bones[$i]")
            val name = b.str("name")
            Bone(
                name = name,
                parent = b.strOrNull("parent"),
                joint = pointOf(b.raw("joint"), "bones[$i].joint"),
                tip = pointOf(b.raw("tip"), "bones[$i].tip"),
                // Missing: the skeleton's own limit for the bone. Null: none.
                limit = if (b.has("limit")) limitOf(b.raw("limit")!!, "bones[$i].limit") else PuppetSkeletons.limit(skeleton, name),
            )
        }
        val parts = f.list("parts").mapIndexed { i, v ->
            val p = JsFields(v, "parts[$i]")
            val layer = p.str("layer")
            val box = p.list("box").map { JsFields.floatOf(it, "parts[$i].box").toInt() }
            if (box.size != 4) throw JsProblem("parts[$i].box is not [left, top, width, height]")
            val face = faceOf(p.strOrNull("face")) ?: CharacterRules.partNamed(layer)?.takeIf { it.isFace }
            Part(
                layer = layer,
                file = p.str("file", "parts/$layer.png"),
                box = PartBox(box[0], box[1], box[2], box[3]),
                order = p.int("order", PuppetSkeletons.stackPlace(skeleton, layer) ?: i),
                bones = if (p.given("bones")) p.list("bones").mapIndexed { k, s -> JsFields.strOf(s, "parts[$i].bones[$k]") } else PuppetSkeletons.bonesFor(skeleton, layer),
                face = face,
                skin = p.bool("skin", false),
            )
        }
        return Puppet(
            id = f.str("id"),
            skeleton = skeleton,
            drawing = f.str("drawing", ""),
            width = f.int("width"),
            height = f.int("height"),
            bones = bones,
            parts = parts,
            handPlaced = f.list("handPlaced", emptyList()).mapIndexed { k, s -> JsFields.strOf(s, "handPlaced[$k]") }.toSet(),
            handPlacedTips = f.list("handPlacedTips", emptyList()).mapIndexed { k, s -> JsFields.strOf(s, "handPlacedTips[$k]") }.toSet(),
        )
    }

    // ---- move ----

    fun moveJs(m: Move): Js = Js.obj(
        "version" to Js.num(VERSION),
        "id" to Js.Str(m.id),
        "name" to Js.Str(m.name),
        "skeleton" to Js.Str(m.skeleton.id),
        "end" to Js.Str(endId(m.end)),
        "smooth" to Js.Str(m.smooth.name.lowercase()),
        "curve" to (if (m.curve) Js.Bool(true) else null), // A3
        "frames" to Js.Arr(
            m.frames.map { fr ->
                Js.obj(
                    "pose" to poseJs(fr.pose),
                    "speed" to Js.Str(fr.speed.id),
                    "millis" to fr.millis?.let { Js.num(it) },
                )
            },
        ),
    )

    private fun endId(e: SmoothEnd): String = when (e) {
        SmoothEnd.LOOP -> "loop"
        SmoothEnd.PING_PONG -> "ping_pong"
        SmoothEnd.ONCE -> "once"
    }

    private fun endOf(id: String): SmoothEnd = when (id.lowercase()) {
        "loop" -> SmoothEnd.LOOP
        "ping_pong", "ping-pong", "pingpong" -> SmoothEnd.PING_PONG
        "once" -> SmoothEnd.ONCE
        else -> throw JsProblem("Unknown end \"$id\"")
    }

    private fun smoothOf(id: String): Smooth = Smooth.entries.firstOrNull { it.name.equals(id, ignoreCase = true) } ?: throw JsProblem("Unknown smooth \"$id\"")

    fun moveOf(f: JsFields): Move = Move(
        id = f.str("id"),
        name = f.str("name", f.str("id")),
        skeleton = skeletonOf(f),
        frames = f.list("frames").mapIndexed { i, v ->
            val fr = JsFields(v, "frames[$i]")
            MoveFrame(
                pose = if (fr.given("pose")) poseOf(fr.obj("pose")) else Pose(),
                speed = fr.strOrNull("speed")?.let { FrameSpeed.byId(it.lowercase()) ?: throw JsProblem("frames[$i]: unknown speed \"$it\"") } ?: FrameSpeed.NORMAL,
                millis = if (fr.given("millis")) fr.int("millis") else null,
            )
        },
        end = endOf(f.str("end", "loop")),
        smooth = smoothOf(f.str("smooth", "little")),
        curve = f.bool("curve", false), // A3
    )

    // ---- movie ----

    fun movieJs(m: Movie): Js = Js.obj(
        "version" to Js.num(VERSION),
        "id" to Js.Str(m.id),
        "background" to when (val b = m.background) {
            is Background.Picture -> Js.obj("picture" to Js.Str(b.file))
            is Background.Fill -> Js.obj("color" to Js.Str(String.format("#%08X", b.argb)))
        },
        "width" to Js.num(m.width),
        "height" to Js.num(m.height),
        "loops" to Js.Bool(m.loops),
        "actors" to Js.Arr(
            m.actors.map { a ->
                Js.obj(
                    "puppet" to Js.Str(a.puppet),
                    "placement" to placementJs(a.placement),
                    "cards" to Js.Arr(a.cards.map { c -> Js.obj("move" to Js.Str(c.move), "times" to Js.num(c.times)) }),
                )
            },
        ),
    )

    private fun backgroundOf(f: JsFields): Background = when {
        f.given("picture") -> Background.Picture(f.str("picture"))
        f.given("color") -> {
            val t = f.str("color").removePrefix("#")
            val v = t.toLongOrNull(16) ?: throw JsProblem("background.color is not #AARRGGBB")
            Background.Fill((if (t.length <= 6) v or 0xFF000000L else v).toInt())
        }
        else -> throw JsProblem("background has neither a picture nor a color")
    }

    fun movieOf(f: JsFields): Movie = Movie(
        id = f.str("id"),
        background = if (f.given("background")) backgroundOf(f.obj("background")) else Background.Fill(0xFFFFFFFF.toInt()),
        width = f.int("width"),
        height = f.int("height"),
        loops = f.bool("loops", false),
        actors = f.list("actors", emptyList()).mapIndexed { i, v ->
            val a = JsFields(v, "actors[$i]")
            Actor(
                puppet = a.str("puppet"),
                placement = if (a.given("placement")) placementOf(a.obj("placement")) else PuppetPlace(),
                cards = a.list("cards", emptyList()).mapIndexed { k, c ->
                    val card = JsFields(c, "actors[$i].cards[$k]")
                    MotionCard(card.str("move"), card.int("times", 1).coerceAtLeast(1))
                },
            )
        },
    )
}

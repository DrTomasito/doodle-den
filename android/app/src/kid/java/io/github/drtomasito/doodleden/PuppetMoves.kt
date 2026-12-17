package io.github.drtomasito.doodleden

// Animation A3: the ready-made moves (Wave, Walk, Run, Jump, Dance, Fall over, Karate kick, Flap,
// Wag, Idle) as data, written against A1's Move, and the list of moves a puppet can do.
//
// The moves themselves are in PuppetMovesTwoLegs.kt (also wings), PuppetMovesFourLegs.kt and
// PuppetMovesOnePiece.kt, as key frames. Arms and legs are page directions and distances are in
// character heights (A1's conventions), so one move fits every character of its kind. Each key also
// says how it stands on the ground: on its feet (the lowest foot on the ground, or a little above
// it in a jump), by its whole shape (lying down, a one-piece character), or exactly as written.
// "Fitting" a move to a puppet works out, from the puppet's own proportions, how high the whole
// character must be for that: a crouch on short legs sinks less than on long ones, and nothing ever
// sinks into the ground or floats. Every move glides through its keys in one flowing curve
// (Move.curve, PuppetGlide.kt).

/** A ready-made move: its [id] (what motion cards name), [title] as shown, a short [label] for its button, and whether it [loops]. */
enum class MoveKind(val id: String, val title: String, val label: String, val loops: Boolean) {
    WAVE("wave", "Wave", "Wave", false),
    WALK("walk", "Walk", "Walk", true),
    RUN("run", "Run", "Run", true),
    JUMP("jump", "Jump", "Jump", false),
    DANCE("dance", "Dance", "Dance", true),
    FALL_OVER("fall_over", "Fall over", "Fall over", false),
    KARATE_KICK("karate_kick", "Karate kick", "Karate kick", false),
    FLAP("flap", "Flap", "Flap", true),
    WAG("wag", "Wag", "Wag", true),
    IDLE("idle", "Idle", "Breathe", true),
    ;

    companion object {
        fun byId(id: String?): MoveKind? = entries.firstOrNull { it.id == id }
    }
}

/** What kind of character a move is written for: A1's three skeletons, and a character of one piece (one picture, no limbs). */
enum class MoveRig { TWO_LEGS, WINGS, FOUR_LEGS, ONE_PIECE }

/**
 * Which version of a move a character gets: as written for its kind; the whole-body version (it
 * has no legs, or one, for a move that needs them; no arm to wave with); or as written on the
 * other side (it has only the other arm, or only the far front paw, to wave with).
 */
enum class MoveVersion { AS_WRITTEN, WHOLE_BODY, OTHER_SIDE }

/** How a key frame stands on the ground (lifts in character heights). */
internal sealed class Ground {
    /** Its lowest foot [lift] above the ground (0: standing on it). */
    data class Feet(val lift: Float = 0f) : Ground()

    /** Its lowest point (bone ends, and the corners of the pictures the body and head carry) [lift] above the ground: lying down, or a one-piece character. */
    data class Shape(val lift: Float = 0f) : Ground()

    /** Exactly where the pose's shift puts it. */
    data object AsWritten : Ground()
}

/** A key frame of a ready-made move: [pose], [millis] gliding from it to the next, and how it stands on the [ground]. */
internal data class Key(val pose: Pose, val millis: Int, val ground: Ground = Ground.Feet())

object PuppetMoves {
    /** How long a looping move plays when Loop is off, about (ms): a few steps, then it rests. */
    const val PLAY_MILLIS = 4000

    /** The moves, in the order their buttons show. */
    val ORDER: List<MoveKind> = MoveKind.entries.toList()

    private val TAILS = listOf(PuppetSkeletons.TAIL_1, PuppetSkeletons.TAIL_2, PuppetSkeletons.TAIL_3)
    private val WINGS = listOf(PuppetSkeletons.WING_LEFT, PuppetSkeletons.WING_RIGHT)
    private val TWO_FEET = listOf(PuppetSkeletons.LEG_LEFT_LOWER, PuppetSkeletons.LEG_RIGHT_LOWER)
    private val FOUR_FEET = listOf(
        PuppetSkeletons.FRONT_LEG_1_LOWER, PuppetSkeletons.FRONT_LEG_2_LOWER, PuppetSkeletons.BACK_LEG_1_LOWER, PuppetSkeletons.BACK_LEG_2_LOWER,
    )

    // ---- what a puppet is and has ----

    /** The kind of character [puppet] is: one piece if it has fewer than two bones, else its skeleton. */
    fun rigOf(puppet: Puppet): MoveRig = when {
        puppet.bones.size < 2 -> MoveRig.ONE_PIECE
        puppet.skeleton == Skeleton.WINGS -> MoveRig.WINGS
        puppet.skeleton == Skeleton.FOUR_LEGS -> MoveRig.FOUR_LEGS
        else -> MoveRig.TWO_LEGS
    }

    /** Whether [puppet] has a tail: tail bones, carrying a picture. */
    fun hasTail(puppet: Puppet): Boolean = carried(puppet, TAILS)

    /** Whether [puppet] has wings: a winged skeleton's wing bones, carrying a picture. */
    fun hasWings(puppet: Puppet): Boolean = puppet.skeleton == Skeleton.WINGS && carried(puppet, WINGS)

    private fun carried(puppet: Puppet, bones: List<String>): Boolean =
        bones.any { puppet.bone(it) != null } && puppet.parts.any { p -> p.bones.any { it in bones } }

    /** The rigs [kind] is written for. */
    fun rigsFor(kind: MoveKind): Set<MoveRig> = when (kind) {
        MoveKind.FLAP -> setOf(MoveRig.WINGS)
        MoveKind.WAG -> setOf(MoveRig.TWO_LEGS, MoveRig.WINGS, MoveRig.FOUR_LEGS)
        else -> MoveRig.entries.toSet()
    }

    /** The moves a character of [rig] can do, in button order: Flap only [withWings], Wag only [withTail]. */
    fun kinds(rig: MoveRig, withTail: Boolean, withWings: Boolean): List<MoveKind> = ORDER.filter { k ->
        rig in rigsFor(k) && (k != MoveKind.WAG || withTail) && (k != MoveKind.FLAP || withWings)
    }

    /** The moves [puppet] can do, in button order. */
    fun kindsFor(puppet: Puppet): List<MoveKind> = kinds(rigOf(puppet), hasTail(puppet), hasWings(puppet))

    /** The moves [puppet] can do, in button order, each fitted to it. */
    fun forPuppet(puppet: Puppet): List<Move> = kindsFor(puppet).mapNotNull { move(it, puppet) }

    /**
     * How many times to play [kind] when tapped: with [loop] on, until stopped (PuppetPlay.FOREVER);
     * else a move that plays once, once, and a looping one about [PLAY_MILLIS] (whole rounds).
     */
    fun timesToPlay(kind: MoveKind, loop: Boolean, roundMillis: Int): Int = when {
        loop -> PuppetPlay.FOREVER
        !kind.loops || roundMillis <= 0 -> 1
        else -> Math.round(PLAY_MILLIS / roundMillis.toFloat()).coerceAtLeast(1)
    }

    /** The key frame that shows [kind] best (its button's picture): the knee up, the top of the jump, lying down, the kick. */
    @Suppress("UNUSED_PARAMETER")
    fun keyPicture(kind: MoveKind, rig: MoveRig): Int = when (kind) {
        MoveKind.WAVE, MoveKind.JUMP, MoveKind.KARATE_KICK -> 3
        MoveKind.FALL_OVER -> 6
        MoveKind.WAG, MoveKind.IDLE -> 1
        MoveKind.WALK, MoveKind.RUN, MoveKind.DANCE, MoveKind.FLAP -> 0
    }

    /**
     * The pose of [kind]'s [keyPicture] in [move] (fitted to [puppet]): the moment that key frame
     * shows, so keys added to keep it above the ground don't change which pose it is.
     */
    fun keyPose(kind: MoveKind, rig: MoveRig, puppet: Puppet, move: Move): Pose {
        val keys = keys(kind, rig).orEmpty()
        val i = keyPicture(kind, rig).coerceIn(0, (keys.size - 1).coerceAtLeast(0))
        val at = keys.take(i).sumOf { it.millis }
        return PuppetPlay.poseAt(puppet, move, at.toFloat(), if (move.end == SmoothEnd.ONCE) 1 else PuppetPlay.FOREVER)
    }

    // ---- the moves ----

    /** [kind] fitted to [puppet], or null if [puppet] can't do it (no wings to Flap, no tail to Wag). */
    fun move(kind: MoveKind, puppet: Puppet): Move? {
        if (kind !in kindsFor(puppet)) return null
        val rig = rigOf(puppet)
        val keys = when (versionFor(kind, puppet)) {
            MoveVersion.AS_WRITTEN -> keys(kind, rig)
            MoveVersion.WHOLE_BODY -> WholeBodyMoves.keys(kind, rig)
            MoveVersion.OTHER_SIDE -> keys(kind, rig)?.map { k -> k.copy(pose = PuppetSolve.mirror(if (rig == MoveRig.FOUR_LEGS) Skeleton.FOUR_LEGS else Skeleton.WINGS, k.pose)) }
        } ?: return null
        return fit(kind, puppet, keys)
    }

    /** The moves that need legs: without any, a character does them with its whole body. */
    private val NEED_LEGS = setOf(MoveKind.WALK, MoveKind.RUN, MoveKind.JUMP, MoveKind.KARATE_KICK)

    /** The moves that need two legs on a character that stands on two: on one leg it hops them (a jump it can do on one). */
    private val NEED_TWO_LEGS = setOf(MoveKind.WALK, MoveKind.RUN, MoveKind.KARATE_KICK)

    /**
     * Which version of [kind] [puppet] gets, by the limbs it has (a limb counts if either of its
     * bones is there): no legs, the whole-body Walk, Run, Jump and Karate kick; one leg of two, it
     * hops Walk, Run and Karate kick on it (and jumps on it); no left arm, it waves the right (no
     * arms, it wiggles); on four legs, no near front leg, it waves the far one (none, it wiggles).
     */
    fun versionFor(kind: MoveKind, puppet: Puppet): MoveVersion {
        val rig = rigOf(puppet)
        if (rig == MoveRig.ONE_PIECE) return MoveVersion.AS_WRITTEN
        fun has(vararg bones: String) = bones.any { puppet.bone(it) != null }
        val legs = if (rig == MoveRig.FOUR_LEGS) {
            listOf(
                has(PuppetSkeletons.FRONT_LEG_1_UPPER, PuppetSkeletons.FRONT_LEG_1_LOWER), has(PuppetSkeletons.FRONT_LEG_2_UPPER, PuppetSkeletons.FRONT_LEG_2_LOWER),
                has(PuppetSkeletons.BACK_LEG_1_UPPER, PuppetSkeletons.BACK_LEG_1_LOWER), has(PuppetSkeletons.BACK_LEG_2_UPPER, PuppetSkeletons.BACK_LEG_2_LOWER),
            ).count { it }
        } else {
            listOf(has(PuppetSkeletons.LEG_LEFT_UPPER, PuppetSkeletons.LEG_LEFT_LOWER), has(PuppetSkeletons.LEG_RIGHT_UPPER, PuppetSkeletons.LEG_RIGHT_LOWER)).count { it }
        }
        return when {
            kind in NEED_LEGS && legs == 0 -> MoveVersion.WHOLE_BODY
            kind in NEED_TWO_LEGS && legs == 1 && rig != MoveRig.FOUR_LEGS -> MoveVersion.WHOLE_BODY
            kind != MoveKind.WAVE -> MoveVersion.AS_WRITTEN
            rig == MoveRig.FOUR_LEGS -> when {
                has(PuppetSkeletons.FRONT_LEG_1_UPPER, PuppetSkeletons.FRONT_LEG_1_LOWER) -> MoveVersion.AS_WRITTEN
                has(PuppetSkeletons.FRONT_LEG_2_UPPER, PuppetSkeletons.FRONT_LEG_2_LOWER) -> MoveVersion.OTHER_SIDE
                else -> MoveVersion.WHOLE_BODY
            }
            has(PuppetSkeletons.ARM_LEFT_UPPER, PuppetSkeletons.ARM_LEFT_LOWER) -> MoveVersion.AS_WRITTEN
            has(PuppetSkeletons.ARM_RIGHT_UPPER, PuppetSkeletons.ARM_RIGHT_LOWER) -> MoveVersion.OTHER_SIDE
            else -> MoveVersion.WHOLE_BODY
        }
    }

    /** [kind] as written for [rig], fitted to that rig's own doll ([doll]); null if it is not written for it. */
    fun move(kind: MoveKind, rig: MoveRig): Move? {
        if (rig !in rigsFor(kind)) return null
        val keys = keys(kind, rig) ?: return null
        return fit(kind, doll(rig), keys)
    }

    /** Every move written for [rig], in button order, on its doll. */
    fun all(rig: MoveRig): List<Move> = ORDER.mapNotNull { move(it, rig) }

    internal fun keys(kind: MoveKind, rig: MoveRig): List<Key>? = when (rig) {
        MoveRig.TWO_LEGS -> TwoLegMoves.keys(kind, wings = false)
        MoveRig.WINGS -> TwoLegMoves.keys(kind, wings = true)
        MoveRig.FOUR_LEGS -> FourLegMoves.keys(kind)
        MoveRig.ONE_PIECE -> OnePieceMoves.keys(kind)
    }

    /**
     * The character each rig's moves are written on: A1's default puppet (the guide's mannequin)
     * for a skeleton, and for one piece a single upright picture standing on its feet.
     */
    fun doll(rig: MoveRig): Puppet = when (rig) {
        MoveRig.TWO_LEGS -> PuppetSkeletons.defaultPuppet(Skeleton.TWO_LEGS, DOLL_SIDE, DOLL_SIDE)
        MoveRig.WINGS -> PuppetSkeletons.defaultPuppet(Skeleton.WINGS, DOLL_SIDE, DOLL_SIDE)
        MoveRig.FOUR_LEGS -> PuppetSkeletons.defaultPuppet(Skeleton.FOUR_LEGS, DOLL_SIDE, DOLL_SIDE)
        MoveRig.ONE_PIECE -> Puppet(
            "one-piece", Skeleton.TWO_LEGS, "", DOLL_SIDE, DOLL_SIDE,
            listOf(Bone(PuppetSkeletons.BODY, null, PuppetPoint(600f, 1050f), PuppetPoint(600f, 250f))),
            listOf(Part("Picture", "parts/Picture.png", PartBox(380, 250, 440, 800), 0, listOf(PuppetSkeletons.BODY))),
        )
    }

    private const val DOLL_SIDE = 1200

    // ---- fitting a move to a puppet ----

    /** [keys] as a Move for [puppet]: only the bones it has named, and each key lifted to stand on the ground as it says. */
    internal fun fit(kind: MoveKind, puppet: Puppet, keys: List<Key>): Move {
        val has = puppet.bones.map { it.name }.toSet()
        val h = PuppetSolve.height(puppet)
        val feet = (TWO_FEET + FOUR_FEET).filter { it in has }
        val standing = if (puppet.bones.size < 2) Pose() else PuppetSkeletons.standingPose(puppet.skeleton)
        val ground = if (feet.isNotEmpty()) lowestFoot(puppet, standing, feet) else lowestShape(puppet, standing)
        val frames = keys.map { k ->
            val own = k.pose.copy(directions = k.pose.directions.filterKeys { it in has })
            val y = when (val g = k.ground) {
                Ground.AsWritten -> own.shift.y
                is Ground.Feet -> {
                    val flat = own.copy(shift = own.shift.copy(y = 0f))
                    val low = if (feet.isNotEmpty()) lowestFoot(puppet, flat, feet) else lowestShape(puppet, flat)
                    (ground - low) / h - g.lift
                }
                is Ground.Shape -> (ground - lowestShape(puppet, own.copy(shift = own.shift.copy(y = 0f)))) / h - g.lift
            }
            val sh = own.shift
            MoveFrame(
                Pose(
                    own.directions.mapValues { (_, v) -> neat(v, 1000f) },
                    sh.copy(x = neat(sh.x, 10000f), y = neat(if (y.isFinite()) y else 0f, 10000f), turn = neat(sh.turn, 1000f), stretch = neat(sh.stretch, 10000f)),
                    own.face,
                ),
                millis = k.millis,
            )
        }
        val move = Move(kind.id, kind.title, puppet.skeleton, frames, if (kind.loops) SmoothEnd.LOOP else SmoothEnd.ONCE, Smooth.LITTLE, curve = true)
        return aboveGround(puppet, move, ground, h)
    }

    /** How deep (character heights) a picture may dip under the ground before a key is added to lift it. */
    private const val DIP = 0.003f

    /** How often (ms) the glide between keys is looked at for dips. */
    private const val LOOK_MILLIS = 10

    /**
     * [move] with keys added wherever the glide between two keys would take any of the character
     * (a bone end, or a picture the body carries) under the ground: as it plays, at the deepest
     * moment, lifted to stand on it. Adding a key bends the glide nearby a little, so it looks again,
     * a few times. Floating is left alone (a jump means it).
     */
    private fun aboveGround(puppet: Puppet, move: Move, ground: Float, h: Float): Move {
        var m = move
        repeat(5) {
            val times = if (m.end == SmoothEnd.ONCE) 1 else PuppetPlay.FOREVER
            val out = ArrayList<MoveFrame>(m.frames.size + 4)
            var start = 0
            var added = false
            for (f in m.frames) {
                val len = f.length
                var worst = DIP
                var at = -1
                var dipped: Pose? = null
                var t = LOOK_MILLIS
                while (t <= len - LOOK_MILLIS) {
                    val p = PuppetPlay.poseAt(puppet, m, (start + t).toFloat(), times)
                    val depth = (lowestShape(puppet, p) - ground) / h
                    if (depth > worst) {
                        worst = depth
                        at = t
                        dipped = p
                    }
                    t += LOOK_MILLIS
                }
                if (dipped == null) {
                    out += f
                } else {
                    val sh = dipped.shift
                    val lifted = Pose(
                        dipped.directions.mapValues { (_, v) -> neat(v, 1000f) },
                        sh.copy(x = neat(sh.x, 10000f), y = neat(sh.y - worst, 10000f), turn = neat(sh.turn, 1000f), stretch = neat(sh.stretch, 10000f), size = neat(sh.size, 10000f)),
                        dipped.face,
                    )
                    out += f.copy(millis = at)
                    out += f.copy(pose = lifted, millis = len - at)
                    added = true
                }
                start += len
            }
            if (!added) return m
            m = m.copy(frames = out)
        }
        return m
    }

    /** [v] rounded to 1/[per] (so the files are tidy and never say -0). */
    private fun neat(v: Float, per: Float): Float = Math.round(v * per) / per

    /** The lowest point (page y, as drawn) of [feet]'s tips in [pose]. */
    private fun lowestFoot(puppet: Puppet, pose: Pose, feet: List<String>): Float {
        val places = PuppetSolve.bonePlaces(puppet, pose)
        return feet.maxOf { places[it]?.tip?.y ?: -Float.MAX_VALUE }
    }

    /** The lowest point (page y, as drawn) of [pose]: every bone end, and the corners of the pictures carried by the body and head alone. */
    private fun lowestShape(puppet: Puppet, pose: Pose): Float {
        val frame = PuppetSolve.solve(puppet, pose)
        var low = -Float.MAX_VALUE
        for (b in frame.bones.values) low = maxOf(low, b.joint.y, b.tip.y)
        val trunk = setOf(PuppetSkeletons.BODY, PuppetSkeletons.HEAD)
        for (d in frame.parts) {
            if (d.part.bones.isNotEmpty() && !trunk.containsAll(d.part.bones)) continue
            val w = d.part.box.width.toFloat()
            val ht = d.part.box.height.toFloat()
            for ((x, y) in listOf(0f to 0f, w to 0f, 0f to ht, w to ht)) low = maxOf(low, d.map(x, y).y)
        }
        return low
    }
}

package io.github.drtomasito.doodleden

import kotlin.math.sin

// Animation A3: the ready-made moves of a character on two legs (and with wings), drawn facing
// the front. So Walk and Run are a march seen from the front: the knees lift in turn, out to the
// side; the arms swing opposite the legs; the body bobs, sways over the standing leg, and squashes
// a little as each foot lands. Wings fold in most moves and beat in Flap; a tail sways in Idle and
// Walk and wags in Wag. Every limb's number is a page direction (0 right, 90 down, -90 up); the
// character's left side is on the right of the picture. Legs are written as they point on the page
// whatever the body does, so a body swaying over a standing leg leaves its foot planted.
//
// Animator's rules used: anticipation before a big action (a dip before the wave, a crouch before
// the jump, a chamber before the kick), follow-through after it (the arm overshoots coming down,
// the landing squashes and rebounds), arms opposite legs, ease in and out at turning points only
// (PuppetGlide), and loops whose last key runs into the first.

internal object TwoLegMoves {
    /** How far the wings fold down (degrees) in most moves. */
    private const val FOLD = 35f

    /**
     * A pose. Arms ([armL] upper, [foreL] forearm; [armR], [foreR]) are page directions as if the
     * body were upright; legs ([legL], [shinL]; [legR], [shinR]) page directions as they really
     * point (planted, whatever the [lean]); [lean] turns the body clockwise at the hips; [head] and
     * the [tail] bones turn from as drawn; [wings] fold both wings down (negative: up); then the
     * whole character's [x], [turn] (about its feet) and [stretch] (squash and stretch), and [face].
     */
    fun pose(
        lean: Float = 0f, head: Float = 0f,
        armL: Float = 90f, foreL: Float = armL, armR: Float = 90f, foreR: Float = armR,
        legL: Float = 90f, shinL: Float = legL, legR: Float = 90f, shinR: Float = legR,
        tail: Float = 0f, tail2: Float = tail * 0.6f, tail3: Float = tail2,
        wings: Float = FOLD,
        x: Float = 0f, turn: Float = 0f, stretch: Float = 1f, face: CharacterPart? = null,
    ): Pose = Pose(
        linkedMapOf(
            PuppetSkeletons.BODY to lean,
            PuppetSkeletons.HEAD to head,
            PuppetSkeletons.ARM_LEFT_UPPER to armL,
            PuppetSkeletons.ARM_LEFT_LOWER to foreL,
            PuppetSkeletons.ARM_RIGHT_UPPER to armR,
            PuppetSkeletons.ARM_RIGHT_LOWER to foreR,
            PuppetSkeletons.LEG_LEFT_UPPER to legL - lean,
            PuppetSkeletons.LEG_LEFT_LOWER to shinL - lean,
            PuppetSkeletons.LEG_RIGHT_UPPER to legR - lean,
            PuppetSkeletons.LEG_RIGHT_LOWER to shinR - lean,
            PuppetSkeletons.TAIL_1 to tail,
            PuppetSkeletons.TAIL_2 to tail2,
            PuppetSkeletons.TAIL_3 to tail3,
            PuppetSkeletons.WING_LEFT to wings,
            PuppetSkeletons.WING_RIGHT to -wings,
        ),
        PoseShift(x = x, turn = turn, stretch = stretch),
        face,
    )

    /** [p] left to right (the same move on the other leg). */
    private fun mirror(p: Pose): Pose = PuppetSolve.mirror(Skeleton.WINGS, p)

    private fun key(pose: Pose, millis: Int, ground: Ground = Ground.Feet()) = Key(pose, millis, ground)

    /** [kind]'s keys; the wing bones are named [wings] or not (A1 ignores what a puppet lacks; fitting drops them anyway). */
    fun keys(kind: MoveKind, wings: Boolean): List<Key>? {
        val keys = when (kind) {
            MoveKind.IDLE -> idle()
            MoveKind.WAVE -> wave()
            MoveKind.WALK -> walk()
            MoveKind.RUN -> run()
            MoveKind.JUMP -> jump()
            MoveKind.DANCE -> dance()
            MoveKind.FALL_OVER -> fallOver()
            MoveKind.KARATE_KICK -> karateKick()
            MoveKind.FLAP -> if (wings) flap() else return null
            MoveKind.WAG -> wag()
        }
        if (wings) return keys
        val gone = setOf(PuppetSkeletons.WING_LEFT, PuppetSkeletons.WING_RIGHT)
        return keys.map { k -> k.copy(pose = k.pose.copy(directions = k.pose.directions.filterKeys { it !in gone })) }
    }

    /** Breathing: the chest rises (a little taller), the arms drift out, the head tilts, the tail sways. */
    private fun idle() = listOf(
        key(pose(armL = 86f, armR = 94f, wings = 0f), 1300),
        key(pose(lean = 1f, head = -2.5f, armL = 81f, foreL = 79f, armR = 99f, foreR = 101f, tail = 8f, wings = 7f, stretch = 1.03f), 1300),
    )

    /** A dip (anticipation), the arm swings up, the hand waves three times, the arm comes down past and settles. */
    private fun wave() = listOf(
        key(pose(), 180),
        key(pose(lean = -3f, head = -3f, armL = 100f, foreL = 100f, stretch = 0.97f, legL = 84f, shinL = 96f, legR = 96f, shinR = 84f), 260),
        key(pose(lean = 5f, head = 7f, armL = -25f, foreL = -95f, armR = 96f, stretch = 1.02f, tail = 15f), 300),
        key(pose(lean = 5f, head = 7f, armL = -18f, foreL = -55f, armR = 96f, stretch = 1.02f, tail = -10f), 210),
        key(pose(lean = 5f, head = 5f, armL = -28f, foreL = -130f, armR = 96f, stretch = 1.02f, tail = 15f), 210),
        key(pose(lean = 5f, head = 7f, armL = -18f, foreL = -55f, armR = 96f, stretch = 1.02f, tail = -10f), 210),
        key(pose(lean = 5f, head = 5f, armL = -28f, foreL = -130f, armR = 96f, stretch = 1.02f, tail = 15f), 210),
        key(pose(lean = 5f, head = 7f, armL = -18f, foreL = -55f, armR = 96f, stretch = 1.02f), 280),
        key(pose(lean = 0f, armL = 70f, foreL = 55f), 300),
        key(pose(lean = -1f, armL = 96f, foreL = 95f, stretch = 0.99f), 260),
        key(pose(), 200),
    )

    /**
     * A march seen from the front, one step each way in 1.2 s: the left knee lifts out to the side
     * while the right arm swings out (and the body sways over the standing leg, a little taller);
     * the foot comes down with both knees giving (the body dips and squashes); then the other side.
     */
    private fun walk(): List<Key> {
        val up = pose(lean = -4f, head = 3f, legL = 28f, shinL = 96f, armL = 96f, foreL = 95f, armR = 140f, foreR = 150f, tail = 12f, wings = FOLD + 3f, stretch = 1.02f)
        val down = pose(legL = 74f, shinL = 104f, legR = 106f, shinR = 76f, armL = 68f, foreL = 62f, armR = 112f, foreR = 118f, stretch = 0.97f)
        return listOf(key(up, 300), key(down, 300), key(mirror(up), 300), key(mirror(down), 300))
    }

    /**
     * Running on the spot, one stride each way in 0.68 s: a knee driven high with both feet off the
     * ground for a moment, fists pumping opposite, the body leaning over; a landing squash between.
     */
    private fun run(): List<Key> {
        val up = pose(lean = -6f, head = 4f, legL = 10f, shinL = 100f, legR = 96f, shinR = 88f, armL = 100f, foreL = 40f, armR = 135f, foreR = 225f, tail = -20f, wings = FOLD + 10f, stretch = 1.04f)
        val down = pose(legL = 70f, shinL = 108f, legR = 110f, shinR = 72f, armL = 72f, foreL = -2f, armR = 108f, foreR = 182f, stretch = 0.93f)
        return listOf(key(up, 170, Ground.Feet(0.05f)), key(down, 170), key(mirror(up), 170, Ground.Feet(0.05f)), key(mirror(down), 170))
    }

    /**
     * A crouch with the arms swung down (anticipation), the push off stretched tall with the arms
     * thrown up, the knees tucked at the top, the legs reaching for the ground, a squash on landing,
     * a little rebound, standing.
     */
    private fun jump() = listOf(
        key(pose(), 260),
        key(pose(legL = 50f, shinL = 122f, legR = 130f, shinR = 58f, armL = 60f, foreL = 50f, armR = 120f, foreR = 130f, tail = -15f, wings = FOLD + 15f, stretch = 0.86f), 170),
        key(pose(legL = 94f, shinL = 96f, legR = 86f, shinR = 84f, armL = -55f, foreL = -70f, armR = 235f, foreR = 250f, tail = 20f, wings = -45f, stretch = 1.16f), 200, Ground.Feet(0.06f)),
        key(pose(head = -4f, legL = 45f, shinL = 115f, legR = 135f, shinR = 65f, armL = -20f, foreL = -40f, armR = 200f, foreR = 220f, tail = 30f, tail2 = 20f, wings = 30f), 220, Ground.Feet(0.48f)),
        key(pose(legL = 86f, shinL = 92f, legR = 94f, shinR = 88f, armL = -35f, foreL = -50f, armR = 215f, foreR = 230f, tail = 10f, wings = -30f, stretch = 1.08f), 110, Ground.Feet(0.14f)),
        key(pose(legL = 52f, shinL = 120f, legR = 128f, shinR = 60f, armL = 45f, foreL = 30f, armR = 135f, foreR = 150f, tail = -20f, wings = FOLD + 5f, stretch = 0.8f), 230),
        key(pose(armL = 80f, foreL = 78f, armR = 100f, foreR = 102f, tail = 10f, wings = 20f, stretch = 1.04f), 240),
        key(pose(), 200),
    )

    /**
     * A bouncy disco dance: hips swing to one side, one arm up, the other down; a little hop with
     * both arms out and hands up; then the other side. The tail wags with it.
     */
    private fun dance(): List<Key> {
        val side = pose(lean = -10f, head = 10f, armL = -45f, foreL = -70f, armR = 100f, foreR = 120f, legL = 84f, shinL = 100f, legR = 100f, shinR = 84f, tail = 30f, tail2 = 20f, tail3 = 15f, wings = 15f, x = -0.03f, stretch = 0.94f)
        val hop = pose(armL = 10f, foreL = -60f, armR = 170f, foreR = 240f, wings = -20f, stretch = 1.05f)
        return listOf(key(side, 380), key(hop, 380, Ground.Feet(0.05f)), key(mirror(side), 380), key(mirror(hop), 380, Ground.Feet(0.05f)))
    }

    /**
     * Tripping (surprised, arms flung up), wobbling the other way, tipping over sideways, landing
     * flat with a squash and a little bounce, lying dazed with the legs kicking, then getting up.
     */
    private fun fallOver(): List<Key> {
        val s = CharacterPart.FACE_SURPRISED
        val d = CharacterPart.FACE_SAD
        return listOf(
            key(pose(), 150),
            key(pose(lean = 6f, head = -8f, armL = -20f, foreL = -40f, armR = 220f, foreR = 250f, legL = 70f, shinL = 85f, tail = 30f, wings = -40f, stretch = 1.04f, face = s), 200),
            key(pose(lean = -10f, head = 10f, armL = 10f, foreL = -60f, armR = 160f, foreR = 200f, legL = 100f, shinL = 100f, legR = 80f, shinR = 80f, wings = 20f, face = s), 230),
            key(pose(armL = -60f, foreL = -80f, armR = 250f, foreR = 260f, legL = 50f, shinL = 70f, tail = 40f, wings = -30f, turn = -40f, face = s), 150, Ground.Shape()),
            key(pose(armL = -80f, foreL = -90f, armR = 260f, foreR = 265f, legL = 40f, shinL = 60f, legR = 110f, shinR = 100f, tail = 60f, wings = 50f, turn = -90f, stretch = 0.88f, face = s), 170, Ground.Shape()),
            key(pose(armL = -75f, foreL = -85f, armR = 255f, foreR = 262f, legL = 55f, shinL = 75f, legR = 105f, shinR = 98f, tail = 40f, wings = 30f, turn = -84f, stretch = 1.03f, face = s), 420, Ground.Shape(0.06f)),
            key(pose(armL = -70f, foreL = -75f, armR = 250f, foreR = 255f, legL = 30f, shinL = 70f, legR = 100f, shinR = 96f, tail = 20f, wings = 40f, turn = -90f, face = d), 380, Ground.Shape()),
            key(pose(armL = -70f, foreL = -78f, armR = 250f, foreR = 255f, legL = 70f, shinL = 75f, legR = 140f, shinR = 120f, tail = 30f, wings = 40f, turn = -90f, face = d), 300, Ground.Shape()),
            key(pose(armL = 20f, foreL = 0f, armR = 160f, foreR = 180f, legL = 60f, shinL = 110f, legR = 120f, shinR = 70f, turn = -35f), 260, Ground.Shape()),
            key(pose(legL = 80f, shinL = 96f, legR = 100f, shinR = 84f, armL = 75f, foreL = 73f, armR = 105f, foreR = 107f, turn = 4f, stretch = 0.95f), 250),
            key(pose(), 200),
        )
    }

    /**
     * A fighting stance with fists up, the left knee chambered high, the leg snapped out straight
     * above the hip (the body leaning away), held, chambered again, back to the stance, standing.
     */
    private fun karateKick(): List<Key> {
        val stance = pose(lean = -4f, legL = 72f, shinL = 100f, legR = 108f, shinR = 80f, armL = 70f, foreL = -35f, armR = 110f, foreR = 215f, stretch = 0.96f)
        val chamber = pose(lean = -14f, head = 8f, legL = 8f, shinL = 112f, legR = 92f, shinR = 90f, armL = 60f, foreL = -45f, armR = 120f, foreR = 225f, tail = -20f)
        return listOf(
            key(pose(), 200),
            key(stance, 260),
            key(chamber, 110),
            key(pose(lean = -22f, head = 12f, legL = -42f, shinL = -42f, legR = 94f, shinR = 92f, armL = 100f, foreL = 95f, armR = 125f, foreR = 230f, tail = -30f), 300),
            key(pose(lean = -22f, head = 12f, legL = -40f, shinL = -38f, legR = 94f, shinR = 92f, armL = 102f, foreL = 98f, armR = 125f, foreR = 230f, tail = -25f), 200),
            key(chamber, 220),
            key(stance, 260),
            key(pose(), 200),
        )
    }

    /** Hovering: the wings beat (up, then a strong stroke down that lifts the body), the legs dangle. */
    private fun flap() = listOf(
        key(pose(head = -3f, wings = -55f, legL = 95f, shinL = 98f, legR = 85f, shinR = 82f, armL = 70f, armR = 110f, tail = -10f, stretch = 1.03f), 240, Ground.Feet(0.04f)),
        key(pose(head = 3f, wings = 50f, legL = 88f, shinL = 96f, legR = 92f, shinR = 84f, armL = 80f, armR = 100f, tail = 10f, stretch = 0.97f), 240, Ground.Feet(0.12f)),
    )

    /** A happy wag: the tail swings wide, each bone a little behind the one before; the hips wiggle the other way. */
    private fun wag(): List<Key> = (0 until 6).map { i ->
        val a = Math.toRadians(i * 60.0)
        fun wave(lag: Double) = sin(a - lag).toFloat()
        key(
            pose(
                lean = -3f * wave(0.0), head = 5f * wave(0.5), armL = 86f, armR = 94f,
                tail = 35f * wave(0.0), tail2 = 30f * wave(1.0), tail3 = 30f * wave(2.0),
                wings = FOLD - 10f, stretch = 1f + 0.015f * wave(0.0) * wave(0.0),
            ),
            120,
        )
    }
}

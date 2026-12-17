package io.github.drtomasito.doodleden

import kotlin.math.floor
import kotlin.math.sin

// Animation A3: the ready-made moves of a character on four legs, drawn side on, facing right
// (A1: leg "1" is the near one, "2" the far one). Every leg's numbers are page directions as the
// leg really points (0 forward, 90 down, 180 back), whatever the body's pitch, so planted paws stay
// planted; each knee bends one way only (the paw goes back). A walk moves the legs one after
// another (near hind, near front, far hind, far front), so no two legs of a pair ever move
// together; a run bounds (gathered, push, fly stretched out, front paws land, hind legs swing under); a jump crouches, springs with the
// front up, tucks, lands front first and squashes.

internal object FourLegMoves {
    /** A leg: upper bone and lower bone, page directions. */
    data class Leg(val thigh: Float, val shin: Float)

    private val STAND = Leg(90f, 90f)

    /**
     * A pose: [pitch] turns the body clockwise at the hips (front down), the legs ([fn] near front,
     * [ff] far front, [bn] near back, [bf] far back) as they point on the page, [head] and the tail
     * bones turned from as drawn, then the whole character's [x], [turn] (about its feet) and
     * [stretch], and [face].
     */
    fun pose(
        pitch: Float = 0f, head: Float = 0f,
        fn: Leg = STAND, ff: Leg = fn, bn: Leg = STAND, bf: Leg = bn,
        tail: Float = 0f, tail2: Float = tail * 0.6f, tail3: Float = tail2,
        x: Float = 0f, turn: Float = 0f, stretch: Float = 1f, face: CharacterPart? = null,
    ): Pose {
        val d = linkedMapOf(PuppetSkeletons.BODY to pitch, PuppetSkeletons.HEAD to head)
        fun leg(upper: String, lower: String, l: Leg) {
            d[upper] = l.thigh - pitch
            d[lower] = l.shin - pitch
        }
        leg(PuppetSkeletons.FRONT_LEG_1_UPPER, PuppetSkeletons.FRONT_LEG_1_LOWER, fn)
        leg(PuppetSkeletons.FRONT_LEG_2_UPPER, PuppetSkeletons.FRONT_LEG_2_LOWER, ff)
        leg(PuppetSkeletons.BACK_LEG_1_UPPER, PuppetSkeletons.BACK_LEG_1_LOWER, bn)
        leg(PuppetSkeletons.BACK_LEG_2_UPPER, PuppetSkeletons.BACK_LEG_2_LOWER, bf)
        d[PuppetSkeletons.TAIL_1] = tail
        d[PuppetSkeletons.TAIL_2] = tail2
        d[PuppetSkeletons.TAIL_3] = tail3
        return Pose(d, PoseShift(x = x, turn = turn, stretch = stretch), face)
    }

    /** A leg's place in a cycle of keys ([table], one per key) at [phase] keys in (between keys, in a straight line). */
    fun cycle(table: List<Leg>, phase: Float): Leg {
        val n = table.size
        val f = floor(phase)
        val i = ((f.toInt() % n) + n) % n
        val j = (i + 1) % n
        val t = phase - f
        val a = table[i]
        val b = table[j]
        return Leg(a.thigh + (b.thigh - a.thigh) * t, a.shin + (b.shin - a.shin) * t)
    }

    private fun key(pose: Pose, millis: Int, ground: Ground = Ground.Feet()) = Key(pose, millis, ground)

    fun keys(kind: MoveKind): List<Key>? = when (kind) {
        MoveKind.IDLE -> idle()
        MoveKind.WAVE -> wave()
        MoveKind.WALK -> walk()
        MoveKind.RUN -> run()
        MoveKind.JUMP -> jump()
        MoveKind.DANCE -> dance()
        MoveKind.FALL_OVER -> fallOver()
        MoveKind.KARATE_KICK -> kick()
        MoveKind.WAG -> wag()
        MoveKind.FLAP -> null
    }

    /** Breathing: a little taller, the head lifts, the tail sways slowly. */
    private fun idle() = listOf(
        key(pose(head = 2f, tail = -6f), 1300),
        key(pose(head = -3f, tail = 8f, stretch = 1.025f), 1300),
    )

    /**
     * A walk in 1.2 s, each leg in turn (near back, near front, far back, far front, a quarter of
     * the cycle apart): reach forward, take the weight, push back, lift and swing forward. The
     * head nods with each step and the tail sways.
     */
    private fun walk(): List<Key> {
        // contact (reaching forward), weight on it, pushing back, swinging forward (lifted)
        val leg = listOf(Leg(74f, 80f), Leg(86f, 104f), Leg(104f, 106f), Leg(78f, 130f))
        return (0 until 4).map { k ->
            key(
                pose(
                    pitch = if (k % 2 == 0) -1.5f else 1.5f, head = if (k % 2 == 0) -3f else 2f,
                    bn = cycle(leg, k + 0f), fn = cycle(leg, k + 3f), bf = cycle(leg, k + 2f), ff = cycle(leg, k + 1f),
                    tail = if (k < 2) 10f else -10f,
                ),
                280,
            )
        }
    }

    /**
     * A bound in 0.63 s, as a running dog or hare does it: gathered (all four paws under the body,
     * the back hunched, the hind paws landing), the hind legs push off while the front ones reach,
     * flying stretched out (front legs forward, hind legs trailing, the body high and level), the
     * front paws land (nose a little down), then the hind legs swing in under the body to land
     * again. The near leg of each pair lands a moment before the far one.
     */
    private fun run(): List<Key> {
        fun k(ms: Int, pitch: Float, fn: Leg, ff: Leg, bn: Leg, bf: Leg, stretch: Float, head: Float, tail: Float, lift: Float = 0f) =
            key(pose(pitch = pitch, head = head, fn = fn, ff = ff, bn = bn, bf = bf, tail = tail, stretch = stretch), ms, Ground.Feet(lift))
        return listOf(
            // gathered: the near hind paw lands under the belly, the front legs folded up, the back hunched
            k(50, -3f, fn = Leg(120f, 165f), ff = Leg(112f, 150f), bn = Leg(44f, 104f), bf = Leg(52f, 126f), stretch = 1.08f, head = 8f, tail = -10f),
            // the far hind paw lands beside it; the front legs start to reach
            k(80, -6f, fn = Leg(70f, 120f), ff = Leg(85f, 135f), bn = Leg(70f, 130f), bf = Leg(46f, 106f), stretch = 1.04f, head = 2f, tail = 0f),
            // the push off the hind legs (the near one first), the front legs reaching, nose up
            k(100, -10f, fn = Leg(45f, 62f), ff = Leg(52f, 70f), bn = Leg(122f, 128f), bf = Leg(112f, 120f), stretch = 1f, head = -4f, tail = 10f),
            // flying, stretched out: front legs forward, hind legs trailing, the body high and level
            k(140, 2f, fn = Leg(26f, 34f), ff = Leg(30f, 40f), bn = Leg(148f, 154f), bf = Leg(144f, 150f), stretch = 0.9f, head = -2f, tail = 25f, lift = 0.28f),
            // the near front paw lands, nose a little down
            k(60, 8f, fn = Leg(66f, 70f), ff = Leg(50f, 56f), bn = Leg(128f, 160f), bf = Leg(132f, 158f), stretch = 0.96f, head = 8f, tail = 5f),
            // the far front paw lands; the hind legs swing forward
            k(70, 6f, fn = Leg(96f, 118f), ff = Leg(68f, 72f), bn = Leg(100f, 150f), bf = Leg(110f, 155f), stretch = 1f, head = 8f, tail = -5f),
            // the hind legs swing in under the body, the near front paw lifting
            k(110, 3f, fn = Leg(108f, 130f), ff = Leg(96f, 116f), bn = Leg(58f, 128f), bf = Leg(70f, 140f), stretch = 1.05f, head = 6f, tail = -15f),
        )
    }

    /** A crouch, the spring (front up, hind legs pushing back), tucked at the top, the front legs reaching down, landing in a squash, standing. */
    private fun jump() = listOf(
        key(pose(), 250),
        key(pose(pitch = 4f, head = 10f, fn = Leg(62f, 128f), bn = Leg(62f, 125f), tail = -20f, stretch = 0.88f), 170),
        key(pose(pitch = -22f, head = -10f, fn = Leg(30f, 70f), bn = Leg(125f, 128f), tail = 15f, stretch = 1.12f), 200, Ground.Feet(0.05f)),
        key(pose(head = -5f, fn = Leg(55f, 110f), bn = Leg(110f, 150f), tail = 25f), 220, Ground.Feet(0.45f)),
        key(pose(pitch = 14f, head = 5f, fn = Leg(70f, 72f), bn = Leg(115f, 120f), tail = 10f, stretch = 1.05f), 120, Ground.Feet(0.12f)),
        key(pose(pitch = 4f, head = 8f, fn = Leg(65f, 120f), bn = Leg(65f, 120f), tail = -15f, stretch = 0.82f), 230),
        key(pose(tail = 8f, stretch = 1.04f), 240),
        key(pose(), 200),
    )

    /** It sits back a little, lifts its near front paw high and waves it (the knee bending), looks at you, wags, and puts the paw down. */
    private fun wave(): List<Key> {
        val sit = Leg(72f, 118f)
        val other = Leg(92f, 92f)
        fun up(paw: Leg, tail: Float, head: Float = -15f) = pose(pitch = -10f, head = head, fn = paw, ff = other, bn = sit, tail = tail)
        return listOf(
            key(pose(), 200),
            key(pose(pitch = -6f, head = -10f, bn = sit, tail = 10f), 250),
            key(up(Leg(20f, 25f), 25f), 260),
            key(up(Leg(22f, 72f), -20f), 180),
            key(up(Leg(18f, 22f), 25f, -18f), 180),
            key(up(Leg(22f, 72f), -20f), 180),
            key(up(Leg(18f, 22f), 25f, -18f), 220),
            key(pose(pitch = -2f, fn = Leg(85f, 92f), tail = 5f), 260),
            key(pose(), 200),
        )
    }

    /** Bouncing and wagging: down on bent legs with one front paw up, a hop, down with the other paw up, a hop; rocking side to side. */
    private fun dance(): List<Key> {
        val bent = Leg(78f, 112f)
        val down = Leg(76f, 118f)
        val paw = Leg(35f, 110f)
        val hop = pose(head = -6f, stretch = 1.05f)
        return listOf(
            key(pose(pitch = -4f, head = 8f, fn = paw, ff = bent, bn = down, tail = 30f, tail2 = 20f, x = -0.02f, stretch = 0.92f), 360),
            key(hop, 360, Ground.Feet(0.06f)),
            key(pose(pitch = -4f, head = 8f, fn = bent, ff = paw, bn = down, tail = -30f, tail2 = -20f, x = 0.02f, stretch = 0.92f), 360),
            key(hop, 360, Ground.Feet(0.06f)),
        )
    }

    /**
     * A startled hop, a wobble, tipping over backwards onto its back (legs stiff in the air, a
     * squash and a bounce), legs pedalling, then rolling back up onto its feet.
     */
    private fun fallOver(): List<Key> {
        val s = CharacterPart.FACE_SURPRISED
        val d = CharacterPart.FACE_SAD
        return listOf(
            key(pose(), 150),
            key(pose(head = -20f, tail = -40f, stretch = 1.08f, face = s), 200, Ground.Feet(0.04f)),
            key(pose(pitch = -10f, head = -10f, fn = Leg(70f, 70f), tail = 30f, face = s), 230),
            key(pose(pitch = -15f, head = -20f, fn = Leg(55f, 60f), bn = Leg(80f, 85f), tail = 40f, turn = -60f, face = s), 170, Ground.Shape()),
            key(pose(head = 10f, fn = Leg(80f, 80f), bn = Leg(100f, 100f), tail = 50f, turn = -180f, stretch = 0.88f, face = s), 170, Ground.Shape()),
            key(pose(head = 5f, fn = Leg(75f, 85f), bn = Leg(105f, 110f), tail = 40f, turn = -174f, stretch = 1.02f, face = s), 380, Ground.Shape(0.05f)),
            key(pose(head = 10f, fn = Leg(60f, 100f), bn = Leg(100f, 140f), tail = 30f, turn = -180f, face = d), 300, Ground.Shape()),
            key(pose(head = 10f, fn = Leg(95f, 110f), bn = Leg(70f, 110f), tail = 50f, turn = -180f, face = d), 300, Ground.Shape()),
            key(pose(head = 10f, fn = Leg(60f, 100f), bn = Leg(100f, 140f), tail = 30f, turn = -180f, face = d), 260, Ground.Shape()),
            key(pose(pitch = -10f, fn = Leg(60f, 110f), bn = Leg(70f, 120f), turn = -90f), 260, Ground.Shape()),
            key(pose(stretch = 0.94f, turn = 3f), 250),
            key(pose(), 200),
        )
    }

    /** A donkey kick: the head goes down and the front legs crouch, the near back leg folds, then kicks straight back and holds, and comes down. */
    private fun kick(): List<Key> {
        val chamber = pose(pitch = 8f, head = 12f, fn = Leg(60f, 125f), bn = Leg(60f, 150f), bf = Leg(90f, 92f), tail = 20f)
        return listOf(
            key(pose(), 200),
            key(pose(pitch = 4f, head = 8f, fn = Leg(72f, 110f), bn = Leg(72f, 120f), bf = Leg(88f, 92f), tail = 10f), 220),
            key(chamber, 100),
            key(pose(pitch = 12f, head = 18f, fn = Leg(50f, 140f), bn = Leg(170f, 172f), bf = Leg(92f, 94f), tail = -30f), 300),
            key(pose(pitch = 12f, head = 16f, fn = Leg(50f, 140f), bn = Leg(171f, 172f), bf = Leg(92f, 94f), tail = -25f), 220),
            key(pose(pitch = 4f, head = 6f, fn = Leg(75f, 105f), bn = Leg(100f, 125f), bf = Leg(90f, 92f), tail = 5f), 220),
            key(pose(), 200),
        )
    }

    /** A happy wag: the tail swings wide, each bone a little behind the one before; the head bobs and the body wiggles. */
    private fun wag(): List<Key> = (0 until 6).map { i ->
        val a = Math.toRadians(i * 60.0)
        fun wave(lag: Double) = sin(a - lag).toFloat()
        key(pose(pitch = 1.5f * wave(0.0), head = -4f + 3f * wave(0.8), tail = 40f * wave(0.0), tail2 = 30f * wave(1.0), tail3 = 30f * wave(2.0)), 120)
    }
}

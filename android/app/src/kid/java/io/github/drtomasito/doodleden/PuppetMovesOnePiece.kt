package io.github.drtomasito.doodleden

// Animation A3: the ready-made moves of a character of one piece (one picture, no arms or legs to
// turn): the whole character hops, squashes and stretches, rocks and tips about its feet. Each key
// stands on the ground by its whole shape (so a tilted picture rocks on its corner, as a toy would).

internal object OnePieceMoves {
    private fun pose(x: Float = 0f, turn: Float = 0f, stretch: Float = 1f, flipped: Boolean = false, face: CharacterPart? = null) =
        Pose(shift = PoseShift(x = x, turn = turn, stretch = stretch, flipped = flipped), face = face)

    private fun key(pose: Pose, millis: Int, lift: Float = 0f) = Key(pose, millis, Ground.Shape(lift))

    fun keys(kind: MoveKind): List<Key>? = when (kind) {
        MoveKind.IDLE -> listOf(key(pose(), 1100), key(pose(turn = 1f, stretch = 1.035f), 1100))
        // A wiggle: rocking side to side three times, then still.
        MoveKind.WAVE -> listOf(
            key(pose(), 150),
            key(pose(turn = -10f, stretch = 1.03f), 180),
            key(pose(turn = 10f, stretch = 1.03f), 180),
            key(pose(turn = -10f, stretch = 1.03f), 180),
            key(pose(turn = 10f, stretch = 1.03f), 180),
            key(pose(turn = -3f, stretch = 0.97f), 220),
            key(pose(), 200),
        )
        // A hop-walk: squash leaning one way, hop up, squash leaning the other way, hop.
        MoveKind.WALK -> listOf(
            key(pose(turn = -6f, stretch = 0.9f), 230),
            key(pose(stretch = 1.06f), 230, 0.14f),
            key(pose(turn = 6f, stretch = 0.9f), 230),
            key(pose(stretch = 1.06f), 230, 0.14f),
        )
        // A fast hop-run: lower squashes, higher hops, more lean.
        MoveKind.RUN -> listOf(
            key(pose(turn = -10f, stretch = 0.86f), 140),
            key(pose(turn = -3f, stretch = 1.1f), 140, 0.16f),
            key(pose(turn = 10f, stretch = 0.86f), 140),
            key(pose(turn = 3f, stretch = 1.1f), 140, 0.16f),
        )
        // Squash down, stretch up into the air, round at the top, stretched falling, squash landing, rebound.
        MoveKind.JUMP -> listOf(
            key(pose(), 220),
            key(pose(stretch = 0.72f), 170),
            key(pose(stretch = 1.22f), 200, 0.06f),
            key(pose(), 220, 0.5f),
            key(pose(stretch = 1.12f), 110, 0.14f),
            key(pose(stretch = 0.76f), 230),
            key(pose(stretch = 1.06f), 240),
            key(pose(), 200),
        )
        // Bounce and tilt: squash tilted one way, bounce up straight, squash tilted the other way, bounce.
        MoveKind.DANCE -> listOf(
            key(pose(x = -0.03f, turn = -12f, stretch = 0.9f), 330),
            key(pose(stretch = 1.07f), 330, 0.07f),
            key(pose(x = 0.03f, turn = 12f, stretch = 0.9f), 330),
            key(pose(stretch = 1.07f), 330, 0.07f),
        )
        // A wobble, tipping over onto its side with a squash and a bounce, lying there, back up.
        MoveKind.FALL_OVER -> {
            val s = CharacterPart.FACE_SURPRISED
            listOf(
                key(pose(), 150),
                key(pose(turn = 8f, face = s), 200),
                key(pose(turn = -10f, face = s), 230),
                key(pose(turn = -40f, face = s), 150),
                key(pose(turn = -90f, stretch = 0.88f, face = s), 170),
                key(pose(turn = -84f, stretch = 1.03f, face = s), 420, 0.05f),
                key(pose(turn = -90f, face = CharacterPart.FACE_SAD), 380),
                key(pose(turn = -88f, stretch = 1.03f, face = CharacterPart.FACE_SAD), 300),
                key(pose(turn = -30f), 260),
                key(pose(turn = 4f, stretch = 0.95f), 250),
                key(pose(), 200),
            )
        }
        // A spin-kick: crouch, hop up turning round (it faces the other way for a moment), land in a squash.
        MoveKind.KARATE_KICK -> listOf(
            key(pose(), 200),
            key(pose(turn = -8f, stretch = 0.85f), 220),
            key(pose(turn = 20f, stretch = 1.1f), 120, 0.15f),
            key(pose(turn = -20f, stretch = 1.05f, flipped = true), 120, 0.2f),
            key(pose(turn = -10f, flipped = true), 140, 0.1f),
            key(pose(turn = 10f), 160, 0.05f),
            key(pose(stretch = 0.85f), 220),
            key(pose(), 200),
        )
        MoveKind.FLAP, MoveKind.WAG -> null
    }
}

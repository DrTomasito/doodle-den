package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Animation A1: puppets, moves and movies written as JSON and read back. */
class PuppetFilesTest {
    private fun <T> ok(r: PuppetRead<T>): T {
        assertTrue("read: $r", r is PuppetRead.Ok)
        return (r as PuppetRead.Ok).value
    }

    private val standing = PuppetSkeletons.standingPose(Skeleton.TWO_LEGS)

    private val wave = Move(
        id = "wave",
        name = "Wave \"hi\" with an accent: é",
        skeleton = Skeleton.TWO_LEGS,
        frames = listOf(
            MoveFrame(standing.with("arm_left_upper", -10f).with("arm_left_lower", -80.25f), FrameSpeed.SLOW),
            MoveFrame(standing.with("arm_left_upper", -10f).with("arm_left_lower", -45.125f).copy(face = CharacterPart.FACE_SURPRISED), FrameSpeed.FAST),
            MoveFrame(standing.copy(shift = PoseShift(0.1f, -0.3333f, 1.25f, -12.5f, true, stretch = 0.8f)), millis = 275),
        ),
        end = SmoothEnd.PING_PONG,
        smooth = Smooth.LOT,
    )

    @Test
    fun aPuppetReadsBackTheSame() {
        for (s in Skeleton.entries) {
            val moved = PuppetSolve.moveJoint(PuppetSkeletons.defaultPuppet(s, 2400, 1600, id = "p-$s", drawing = "drawings/abc"), "head", PuppetPoint(1201.37f, 333.333f))
            val p = PuppetSolve.moveTip(moved, "head", PuppetPoint(1190.5f, 120.25f))
            assertEquals(setOf("head"), p.handPlaced)
            assertEquals(setOf("head"), p.handPlacedTips)
            val text = p.toJson()
            assertTrue(text.contains("\"version\": 1"))
            assertEquals(p, ok(Puppet.fromJson(text)))
        }
    }

    @Test
    fun aMoveAndAMovieReadBackTheSame() {
        assertEquals(wave, ok(Move.fromJson(wave.toJson())))
        val movie = Movie(
            id = "m1",
            background = Background.Picture("background.png"),
            width = 1920,
            height = 1080,
            actors = listOf(
                Actor("p1", PuppetPlace(400f, 900f, 0.75f, 0f, false), listOf(MotionCard("walk", 2), MotionCard("wave"))),
                Actor("p2", PuppetPlace(1400.5f, 880f, 1f, 5f, true)),
            ),
            loops = true,
        )
        assertEquals(movie, ok(Movie.fromJson(movie.toJson())))
        val plain = movie.copy(background = Background.Fill(0xFF336699.toInt()), actors = emptyList(), loops = false)
        assertEquals(plain, ok(Movie.fromJson(plain.toJson())))
    }

    @Test
    fun aNewerFileIsRefusedNotCrashedOn() {
        val newer = wave.toJson().replace("\"version\": 1", "\"version\": 2")
        assertEquals(PuppetRead.TooNew(2), Move.fromJson(newer))
        assertEquals(PuppetRead.TooNew(7), Puppet.fromJson("""{"version": 7, "anything": [1, 2]}"""))
        assertEquals(PuppetRead.TooNew(3), Movie.fromJson("""{"version": 3}"""))
        assertNull(Movie.fromJson("""{"version": 3}""").valueOrNull())
    }

    @Test
    fun brokenFilesSayWhatIsWrong() {
        val bad = listOf(
            "", "{", "[1, 2]", "not json", """{"version": 1}""", """{"version": "one"}""",
            """{"version": 1, "id": "x", "skeleton": "six_legs", "width": 1, "height": 1, "bones": [], "parts": []}""",
            """{"id": "x", "skeleton": "two_legs", "width": 1, "height": 1, "bones": [{"name": "body", "joint": [1], "tip": [1, 2]}], "parts": []}""",
        )
        for (text in bad) {
            val r = Puppet.fromJson(text)
            assertTrue("$text gave $r", r is PuppetRead.Broken)
        }
        assertTrue(Move.fromJson("""{"id": "x", "skeleton": "two_legs", "frames": [{"speed": "warp"}]}""") is PuppetRead.Broken)
        assertTrue(Movie.fromJson("""{"id": "x", "width": 10, "height": "tall"}""") is PuppetRead.Broken)
    }

    @Test
    fun missingOptionalFieldsTakeTheirDefaultsAndUnknownOnesAreIgnored() {
        val p = ok(
            Puppet.fromJson(
                """
                {
                  "id": "kit", "skeleton": "two_legs", "width": 100, "height": 200, "colour": "red",
                  "bones": [
                    {"name": "body", "joint": [50, 120], "tip": [50, 60]},
                    {"name": "arm_left_upper", "parent": "body", "joint": [60, 70], "tip": [70, 90], "stiffness": 3},
                    {"name": "head", "parent": "body", "joint": [50, 60], "tip": [50, 20], "limit": null}
                  ],
                  "parts": [
                    {"layer": "Left arm", "box": [55, 65, 20, 30]},
                    {"layer": "Face sad", "box": [40, 25, 20, 20]}
                  ]
                }
                """.trimIndent(),
            ),
        )
        assertEquals("", p.drawing)
        assertEquals(emptySet<String>(), p.handPlaced)
        assertNull(p.bone("body")!!.parent)
        assertEquals("a missing limit is the skeleton's", PuppetSkeletons.limit(Skeleton.TWO_LEGS, "arm_left_upper"), p.bone("arm_left_upper")!!.limit)
        assertNull("an empty limit stays empty", p.bone("head")!!.limit)
        val arm = p.parts[0]
        assertEquals("parts/Left arm.png", arm.file)
        assertEquals(listOf("arm_left_upper", "arm_left_lower"), arm.bones)
        assertEquals(PuppetSkeletons.stackPlace(Skeleton.TWO_LEGS, "Left arm"), arm.order)
        assertEquals(CharacterPart.FACE_SAD, p.parts[1].face)
        assertEquals(listOf("head"), p.parts[1].bones)

        val m = ok(Move.fromJson("""{"id": "hop", "skeleton": "four_legs", "frames": [{}, {"pose": {"directions": {"head": -30}}, "speed": "fast"}]}"""))
        assertEquals("hop", m.name)
        assertEquals(SmoothEnd.LOOP, m.end)
        assertEquals(Smooth.LITTLE, m.smooth)
        assertEquals(Pose(), m.frames[0].pose)
        assertEquals(FrameSpeed.NORMAL, m.frames[0].speed)
        assertEquals(FrameSpeed.FAST.millis, m.frames[1].length)
        assertEquals(mapOf("head" to -30f), m.frames[1].pose.directions)
        assertEquals(PoseShift.HOME, m.frames[1].pose.shift)

        val movie = ok(Movie.fromJson("""{"id": "x", "width": 640, "height": 480, "background": {"color": "#336699"}, "actors": [{"puppet": "p", "cards": [{"move": "walk"}]}]}"""))
        assertEquals(Background.Fill(0xFF336699.toInt()), movie.background)
        assertEquals(false, movie.loops)
        assertEquals(PuppetPlace(), movie.actors[0].placement)
        assertEquals(listOf(MotionCard("walk", 1)), movie.actors[0].cards)
        assertEquals(emptySet<String>(), p.handPlacedTips)
    }

    @Test
    fun aMotionCardPlayedZeroTimesReadsAsOnce() {
        val text = """{"id": "x", "width": 640, "height": 480, "actors": [{"puppet": "p", "cards": [{"move": "walk", "times": 0}, {"move": "hop", "times": -3}, {"move": "wave", "times": 4}]}]}"""
        assertEquals(listOf(MotionCard("walk", 1), MotionCard("hop", 1), MotionCard("wave", 4)), ok(Movie.fromJson(text)).actors[0].cards)
    }

    @Test
    fun aMirroredPoseIsWrittenAndReadBackAsItself() {
        val home = PuppetSolve.mirror(Skeleton.TWO_LEGS, Pose())
        assertEquals(Pose(), home)
        assertTrue("home writes no shift", !Move("m", "M", Skeleton.TWO_LEGS, listOf(MoveFrame(home))).toJson().contains("shift"))
        val kick = standing.with("body", -10f).with("leg_right_upper", -45f).copy(shift = PoseShift(x = 0.2f, turn = 15f))
        val m = Move("k", "Kick", Skeleton.TWO_LEGS, listOf(MoveFrame(kick), MoveFrame(PuppetSolve.mirror(Skeleton.TWO_LEGS, kick))))
        val back = ok(Move.fromJson(m.toJson()))
        assertEquals(m, back)
        assertEquals(kick, PuppetSolve.mirror(Skeleton.TWO_LEGS, back.frames[1].pose))
    }

    @Test
    fun textAndNumbersSurviveExactly() {
        val text = "quote \" back \\ new\nline tab\t accent é"
        val js = Js.obj(
            "s" to Js.Str(text),
            "f" to Js.num(0.1f),
            "g" to Js.num(-1.0E-7f),
            "n" to Js.num(Float.NaN),
            "l" to Js.Arr(listOf(Js.num(1), Js.Null, Js.Bool(true))),
        )
        val back = JsText.parse(JsText.write(js))
        val f = JsFields(back, "t")
        assertEquals(0.1f, f.float("f"), 0f)
        assertEquals(-1.0E-7f, f.float("g"), 0f)
        assertEquals("NaN is written as 0", 0f, f.float("n"), 0f)
        assertEquals(text, f.str("s"))
        assertEquals(Js.Arr(listOf(Js.Num("1"), Js.Null, Js.Bool(true))), f.raw("l"))
    }
}

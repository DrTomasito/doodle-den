package io.github.drtomasito.doodleden

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.core.LayerInfo
import io.github.artcraftandroid.procraft.core.LayerType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Milestone 12, Character mode, on the engine: making a character (its skeleton picked, a layer
 * per part, the background see-through), its part buttons and eyes, the faces, the guide's eye,
 * and Undo that takes a part switch back with the stroke before it. KidEngine holds one
 * ([KidEngine.character]); the rules are in [CharacterRules].
 *
 * As a coloring picture's are (see KidColoring), a new character's layers are made on its session
 * before the drawing screen shows ([CharacterGate] waits for [finishSetup]): the engine records
 * undo steps only once the canvas view is made, so making them is no step. Should one reach the
 * history all the same, Undo puts it back ([CharacterRules.isSetup]).
 */
class KidCharacter internal constructor(private val vm: CanvasViewModel, private val engine: KidEngine, context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The open drawing as a character, or null for any other (follows the layers as they change). */
    val picture: CharacterPicture? get() = CharacterRules.detect(vm.layers.map(::facts))

    private fun facts(l: LayerInfo) = LayerFacts(
        id = l.id,
        name = l.name,
        visible = l.visible,
        locked = l.locked,
        current = l.current,
        reference = l.reference,
        plain = l.kind == LayerType.PAINT && l.parent == null,
    )

    // ---- which drawings are characters, and of which skeleton (for the gallery's badge) ----

    private var skeletons by mutableStateOf(readSkeletons())

    private fun readSkeletons(): Map<String, Skeleton> = prefs.all.mapNotNull { (k, v) ->
        if (!k.startsWith(KEY_PREFIX)) return@mapNotNull null
        Skeleton.byId(v as? String)?.let { k.removePrefix(KEY_PREFIX) to it }
    }.toMap()

    /** The skeleton the drawing in [folder] was made with, if it is a character. */
    fun skeletonOf(folder: String): Skeleton? = skeletons[folder]

    fun isCharacterFolder(folder: String): Boolean = folder in skeletons

    private fun keep(folder: String, skeleton: Skeleton) {
        if (skeletons[folder] == skeleton) return
        skeletons = skeletons + (folder to skeleton)
        prefs.edit().putString(KEY_PREFIX + folder, skeleton.id).apply()
    }

    /** The drawing in [folder] is gone. */
    fun forget(folder: String) {
        if (folder !in skeletons) return
        skeletons = skeletons - folder
        prefs.edit().remove(KEY_PREFIX + folder).apply()
    }

    // ---- making one ----

    /** The skeleton tiles are showing (New character tapped). */
    var picking by mutableStateOf(false)
        private set

    fun askSkeleton() {
        if (vm.opening || vm.session != null) return
        picking = true
    }

    fun cancelPick() {
        picking = false
    }

    /** A new character asked for: its layers are made once its session is there, before it shows. */
    var setupPending by mutableStateOf<Skeleton?>(null)
        private set

    /** The new character's drawing wasn't there yet at [finishSetup]: its layers are made as the drawing screen opens instead. */
    private var setupLate: Skeleton? = null

    /** A new character of [skeleton], [width] × [height] pixels. */
    fun start(skeleton: Skeleton, width: Int, height: Int) {
        picking = false
        if (vm.opening || vm.session != null) return
        engine.newDrawing(width, height)
        if (!vm.opening && vm.session == null) return
        setupPending = skeleton
        // a drawing that didn't open leaves nothing waiting (for the next one opened)
        vm.viewModelScope.launch {
            snapshotFlow { vm.opening }.first { !it }
            if (vm.session == null) setupPending = null
        }
    }

    /** Called by [CharacterGate] before the canvas view is made, so none of it is an undo step. */
    fun finishSetup() {
        val skeleton = setupPending ?: return
        setupPending = null
        if (vm.session == null) setupLate = skeleton else makeLayers(skeleton)
    }

    /**
     * The new drawing's one layer and the others made above it, bottom to top as
     * [CharacterRules.madeBottomUp] has them, each named for its part; the background hidden (so
     * the character is see-through), the faces but Happy hidden, and the head chosen.
     */
    private fun makeLayers(skeleton: Skeleton) {
        val s = vm.session ?: return
        try {
            val start = s.layers()
            if (start.size != 1) {
                AppLog.i(TAG, "a new character had ${start.size} layers: left as it is")
                return
            }
            val order = CharacterRules.madeBottomUp(skeleton)
            val ids = ArrayList<ULong>()
            ids += start.first().id
            s.selectLayer(ids[0])
            repeat(order.size - 1) {
                val id = s.addLayer()
                if (id == 0uL) error("no room for another layer")
                ids += id
            }
            for ((i, part) in order.withIndex()) s.renameLayer(ids[i], part.layerName)
            s.setBackgroundVisible(false)
            for (part in CharacterRules.HIDDEN_AT_START) s.tapVisibility(ids[order.indexOf(part)])
            s.selectLayer(ids[order.indexOf(CharacterRules.START)])
            vm.artworkFolder()?.name?.let { keep(it, skeleton) }
        } catch (e: Exception) {
            AppLog.e(TAG, "making a character failed", e)
            vm.message = "Oops, the character didn't work. Try again."
        } finally {
            vm.refresh()
        }
        if (vm.canUndo) AppLog.i(TAG, "making the character left undo steps (Undo puts them back)")
    }

    // ---- the drawing screen ----

    /** The faces' buttons are open (Faces tapped). */
    var facesOpen by mutableStateOf(false)
        private set

    fun toggleFaces() {
        facesOpen = !facesOpen
    }

    /** The guide shows (its eye); kept while the app runs. */
    var guideShown by mutableStateOf(true)
        private set

    fun toggleGuide() {
        guideShown = !guideShown
    }

    /** The engine's light surround was put behind a character (its see-through canvas shows on light grey). */
    private var lightSurround = false

    /** A drawing just opened on the drawing screen: a character's surround made light, its skeleton noted, its faces' buttons opened if in use. */
    fun opened() {
        setupLate?.let {
            setupLate = null
            makeLayers(it)
        }
        val p = picture ?: return
        vm.artworkFolder()?.name?.let { keep(it, p.skeleton) }
        facesOpen = CharacterRules.facesOpenAtStart(p)
        keepSurround()
    }

    /**
     * A character's see-through canvas shows the engine's surround: made the light one (a light
     * grey with a faint grid, as the light interface has it) so dark lines show well. The app's own
     * setting isn't changed; it is put back as the drawing closes. Told again as the app comes back.
     */
    fun keepSurround() {
        if (picture == null) return
        runCatching { vm.session?.setLightInterface(true) }.onSuccess { lightSurround = true }
    }

    /** The drawing is being left: the surround as the app has it. */
    fun closed() {
        if (!lightSurround) return
        lightSurround = false
        runCatching { vm.session?.setLightInterface(vm.lightInterface) }
    }

    /** A part's button (a face's too): that part chosen to paint on, shown if hidden; a face swapped in for the one showing. */
    fun pick(part: CharacterPart) {
        val p = picture ?: return
        val target = p.layer(part) ?: return
        if (part.isFace) {
            val plan = CharacterRules.facePlan(p, part)
            for (other in plan.hide) p.layer(other)?.let(::toggleVisible)
        }
        if (!target.visible) toggleVisible(target)
        if (!target.current) vm.selectLayer(target.id)
    }

    private fun toggleVisible(l: LayerFacts) {
        vm.layers.firstOrNull { it.id == l.id }?.let(vm::toggleVisible)
    }

    /** A part's eye: it hides, or shows again. */
    fun toggleEye(part: CharacterPart) {
        picture?.layer(part)?.let(::toggleVisible)
    }

    /** The canvas's size in pixels, for the guide (0 × 0 if not known). */
    fun canvasSize(): Pair<Int, Int> = runCatching { vm.canvasSize() }.getOrDefault(0 to 0)

    /** The view (canvas pixels to the window's) as [a, b, c, d, e, f]: follows pinching and panning. */
    val view: List<Float> get() = vm.viewMatrix

    // ---- a stroke stopped by a hidden or locked part ----

    /** Why the current part turned a stroke away, in a character (ProCraft's own dialog doesn't show here). */
    val blocked: CanvasViewModel.Blocked? get() = if (picture != null) vm.blocked?.first else null

    /** The name of the part that turned it away. */
    val blockedLayer: String get() = vm.blocked?.second?.name.orEmpty()

    /** [fix]: the part shown or unlocked; else left as it is. */
    fun answerBlocked(fix: Boolean) = vm.answerBlocked(fix, openLayers = false)

    // ---- undo and redo ----

    /**
     * Undo in a character (false, and nothing done, in any other drawing): the part buttons', the
     * faces' and the eyes' steps go back with the stroke before them, so each tap takes back one
     * thing he drew; a step of making the character is never taken back.
     */
    fun undo(): Boolean {
        if (picture == null) return false
        try {
            undoSteps(CharacterRules.MOST_STEPS_A_TAP)
        } finally {
            ownNotice = vm.notice?.id
        }
        return true
    }

    private fun undoSteps(most: Int) {
        repeat(most) {
            if (!vm.canUndo) return
            if (!undoGoesOn(stepOf { vm.undo() })) return
        }
    }

    private fun undoGoesOn(step: String?): Boolean {
        if (CharacterRules.isSetup(step)) {
            vm.redo()
            return false
        }
        return CharacterRules.isSwitch(step)
    }

    /** Redo in a character (false in any other drawing): the switches come back with the stroke after them. */
    fun redo(): Boolean {
        if (picture == null) return false
        try {
            redoSteps(CharacterRules.MOST_STEPS_A_TAP)
        } finally {
            ownNotice = vm.notice?.id
        }
        return true
    }

    private fun redoSteps(most: Int) {
        repeat(most) {
            if (!vm.canRedo) return
            if (!CharacterRules.isSwitch(stepOf { vm.redo() })) return
        }
    }

    /** The notice of the last undo or redo made here; a newer one came from elsewhere (two fingers tapped). */
    private var ownNotice: Long? = null

    internal val noticeId: Long? get() = vm.notice?.id

    /** An undo or redo made by two fingers tapped, finished as the buttons would (see KidColoring.noticeSeen). */
    internal fun noticeSeen() {
        val n = vm.notice ?: return
        if (picture == null || n.id == ownNotice) return
        ownNotice = n.id
        val step = ColoringRules.stepName(n.text) ?: return
        try {
            if (n.text.trim().startsWith("Undo")) {
                if (undoGoesOn(step)) undoSteps(CharacterRules.MOST_STEPS_A_TAP - 1)
            } else if (CharacterRules.isSwitch(step)) {
                redoSteps(CharacterRules.MOST_STEPS_A_TAP - 1)
            }
        } finally {
            ownNotice = vm.notice?.id
        }
    }

    private inline fun stepOf(act: () -> Unit): String? {
        val before = vm.notice?.id
        act()
        val n = vm.notice ?: return null
        return if (n.id != before) ColoringRules.stepName(n.text) else null
    }

    companion object {
        private const val TAG = "kid-character"
        private const val PREFS = "kid"
        private const val KEY_PREFIX = "character_"
    }
}

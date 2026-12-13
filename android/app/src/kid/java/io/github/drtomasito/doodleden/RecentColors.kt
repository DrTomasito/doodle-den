package io.github.drtomasito.doodleden

/**
 * The colours used last, newest first, at most [max] of them (as 0xRRGGBB): a colour used again
 * moves to the front rather than showing twice. Kept as text ([encode], [decode]).
 */
class RecentColors(initial: List<Int> = emptyList(), val max: Int = DEFAULT_MAX) {
    var colors: List<Int> = initial.map { it and 0xFFFFFF }.distinct().take(max)
        private set

    /** [rgb] used: it goes to the front. */
    fun add(rgb: Int): List<Int> {
        val c = rgb and 0xFFFFFF
        colors = (listOf(c) + colors.filter { it != c }).take(max)
        return colors
    }

    /** As text: six hex digits each, joined by commas. */
    fun encode(): String = encode(colors)

    companion object {
        const val DEFAULT_MAX = 6

        fun encode(colors: List<Int>): String = colors.joinToString(",") { Integer.toHexString(it and 0xFFFFFF).padStart(6, '0') }

        /** What [encode] made; anything else in it is left out. */
        fun decode(text: String?, max: Int = DEFAULT_MAX): List<Int> =
            text.orEmpty().split(',')
                .map { it.trim() }
                .filter { it.length == 6 }
                .mapNotNull { it.toIntOrNull(16) }
                .distinct()
                .take(max)
    }
}

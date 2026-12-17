package io.github.drtomasito.doodleden

// Animation A1: a small JSON reader and writer for the puppet files (puppet.json, moves, movies).
// Our own, so the files read the same in plain JUnit tests (where Android's org.json is only a
// stub) and on the tablet, with no new dependency. Numbers keep their text until asked for, so a
// Float written and read back is the same Float.

/** A JSON value as read or to be written. */
internal sealed class Js {
    object Null : Js()

    data class Bool(val value: Boolean) : Js()

    /** A number, kept as its text so it reads back exactly. */
    data class Num(val text: String) : Js()

    data class Str(val value: String) : Js()

    data class Arr(val items: List<Js>) : Js()

    /** An object; its fields keep their order. */
    data class Obj(val fields: Map<String, Js>) : Js()

    companion object {
        fun num(v: Int): Js = Num(v.toString())

        /** A Float as short text: whole numbers without ".0"; NaN and infinities (never valid JSON) as 0. */
        fun num(v: Float): Js = Num(
            when {
                !v.isFinite() -> "0"
                v == v.toInt().toFloat() && kotlin.math.abs(v) < 1e7f -> v.toInt().toString()
                else -> v.toString()
            },
        )

        fun obj(vararg pairs: Pair<String, Js?>): Js = Obj(LinkedHashMap<String, Js>().apply { for ((k, v) in pairs) if (v != null) put(k, v) })
    }
}

/** What went wrong reading a file: thrown inside the readers, turned into [PuppetRead.Broken] at the top. */
internal class JsProblem(message: String) : Exception(message)

internal object JsText {
    // ---- reading ----

    fun parse(text: String): Js {
        val p = Parser(text)
        p.space()
        val v = p.value(0)
        p.space()
        if (p.i != text.length) throw JsProblem("Extra text after the JSON at ${p.i}")
        return v
    }

    private class Parser(val s: String) {
        var i = 0

        fun space() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
        }

        fun value(depth: Int): Js {
            if (depth > 64) throw JsProblem("Nested too deeply")
            if (i >= s.length) throw JsProblem("The text ended early")
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> Js.Str(str())
                't' -> word("true", Js.Bool(true))
                'f' -> word("false", Js.Bool(false))
                'n' -> word("null", Js.Null)
                else -> if (c == '-' || c in '0'..'9') num() else throw JsProblem("Unexpected '$c' at $i")
            }
        }

        private fun word(w: String, v: Js): Js {
            if (!s.startsWith(w, i)) throw JsProblem("Unexpected text at $i")
            i += w.length
            return v
        }

        private fun num(): Js {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i] in '0'..'9' || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            val t = s.substring(start, i)
            if (t.toDoubleOrNull() == null) throw JsProblem("Not a number: $t")
            return Js.Num(t)
        }

        private fun str(): String {
            i++ // the opening quote
            val b = StringBuilder()
            while (true) {
                if (i >= s.length) throw JsProblem("A text ended early")
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        if (i >= s.length) throw JsProblem("A text ended early")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> b.append(e)
                            'b' -> b.append('\b')
                            'f' -> b.append('\u000C')
                            'n' -> b.append('\n')
                            'r' -> b.append('\r')
                            't' -> b.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) throw JsProblem("A text ended early")
                                val code = s.substring(i, i + 4).toIntOrNull(16) ?: throw JsProblem("Bad \\u at $i")
                                b.append(code.toChar())
                                i += 4
                            }
                            else -> throw JsProblem("Bad escape \\$e at $i")
                        }
                    }
                    else -> b.append(c)
                }
            }
        }

        private fun arr(depth: Int): Js {
            i++
            val items = ArrayList<Js>()
            space()
            if (i < s.length && s[i] == ']') { i++; return Js.Arr(items) }
            while (true) {
                space()
                items += value(depth + 1)
                space()
                if (i >= s.length) throw JsProblem("A list ended early")
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return Js.Arr(items)
                    else -> throw JsProblem("Expected , or ] at ${i - 1}")
                }
            }
        }

        private fun obj(depth: Int): Js {
            i++
            val fields = LinkedHashMap<String, Js>()
            space()
            if (i < s.length && s[i] == '}') { i++; return Js.Obj(fields) }
            while (true) {
                space()
                if (i >= s.length || s[i] != '"') throw JsProblem("Expected a field name at $i")
                val k = str()
                space()
                if (i >= s.length || s[i] != ':') throw JsProblem("Expected : at $i")
                i++
                space()
                fields[k] = value(depth + 1)
                space()
                if (i >= s.length) throw JsProblem("An object ended early")
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return Js.Obj(fields)
                    else -> throw JsProblem("Expected , or } at ${i - 1}")
                }
            }
        }
    }

    // ---- writing ----

    /** [v] as text, two spaces an indent; lists of plain values stay on one line. */
    fun write(v: Js): String = StringBuilder().also { out(it, v, 0) }.append('\n').toString()

    private fun flat(v: Js): Boolean = v !is Js.Arr && v !is Js.Obj

    private fun out(b: StringBuilder, v: Js, indent: Int) {
        when (v) {
            Js.Null -> b.append("null")
            is Js.Bool -> b.append(v.value)
            is Js.Num -> b.append(v.text)
            is Js.Str -> quote(b, v.value)
            is Js.Arr -> {
                if (v.items.isEmpty()) { b.append("[]"); return }
                if (v.items.all(::flat)) {
                    b.append('[')
                    v.items.forEachIndexed { k, it -> if (k > 0) b.append(", "); out(b, it, indent) }
                    b.append(']')
                } else {
                    b.append("[\n")
                    v.items.forEachIndexed { k, it ->
                        pad(b, indent + 1); out(b, it, indent + 1)
                        if (k < v.items.size - 1) b.append(',')
                        b.append('\n')
                    }
                    pad(b, indent); b.append(']')
                }
            }
            is Js.Obj -> {
                if (v.fields.isEmpty()) { b.append("{}"); return }
                b.append("{\n")
                var k = 0
                for ((name, value) in v.fields) {
                    pad(b, indent + 1); quote(b, name); b.append(": "); out(b, value, indent + 1)
                    if (k++ < v.fields.size - 1) b.append(',')
                    b.append('\n')
                }
                pad(b, indent); b.append('}')
            }
        }
    }

    private fun pad(b: StringBuilder, indent: Int) { repeat(indent) { b.append("  ") } }

    private fun quote(b: StringBuilder, s: String) {
        b.append('"')
        for (c in s) {
            when (c) {
                '"' -> b.append("\\\"")
                '\\' -> b.append("\\\\")
                '\n' -> b.append("\\n")
                '\r' -> b.append("\\r")
                '\t' -> b.append("\\t")
                else -> if (c < ' ') b.append(String.format("\\u%04x", c.code)) else b.append(c)
            }
        }
        b.append('"')
    }
}

/** Reading fields from a JSON object, each failing with a clear [JsProblem]. Unknown fields are never looked at. */
internal class JsFields(private val v: Js, private val what: String) {
    private val fields: Map<String, Js> = (v as? Js.Obj)?.fields ?: throw JsProblem("$what is not an object")

    fun has(key: String): Boolean = key in fields

    /** Present and not null. */
    fun given(key: String): Boolean = fields[key].let { it != null && it != Js.Null }

    fun raw(key: String): Js? = fields[key]

    fun str(key: String): String = (fields[key] as? Js.Str)?.value ?: throw JsProblem("$what: \"$key\" is missing or not text")

    fun str(key: String, default: String): String = if (given(key)) str(key) else default

    fun strOrNull(key: String): String? = if (given(key)) str(key) else null

    fun float(key: String): Float = number(key).toFloatOrNull()?.takeIf { it.isFinite() } ?: throw JsProblem("$what: \"$key\" is not a number")

    fun float(key: String, default: Float): Float = if (given(key)) float(key) else default

    fun int(key: String): Int = number(key).let { t -> t.toIntOrNull() ?: t.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt() } ?: throw JsProblem("$what: \"$key\" is not a whole number")

    fun int(key: String, default: Int): Int = if (given(key)) int(key) else default

    fun bool(key: String, default: Boolean): Boolean = if (given(key)) (fields[key] as? Js.Bool)?.value ?: throw JsProblem("$what: \"$key\" is not true or false") else default

    fun list(key: String): List<Js> = (fields[key] as? Js.Arr)?.items ?: throw JsProblem("$what: \"$key\" is missing or not a list")

    fun list(key: String, default: List<Js>): List<Js> = if (given(key)) list(key) else default

    fun obj(key: String): JsFields = JsFields(fields[key] ?: throw JsProblem("$what: \"$key\" is missing"), "$what.$key")

    private fun number(key: String): String = (fields[key] as? Js.Num)?.text ?: throw JsProblem("$what: \"$key\" is missing or not a number")

    companion object {
        fun floatOf(v: Js, what: String): Float = (v as? Js.Num)?.text?.toFloatOrNull()?.takeIf { it.isFinite() } ?: throw JsProblem("$what is not a number")

        fun strOf(v: Js, what: String): String = (v as? Js.Str)?.value ?: throw JsProblem("$what is not text")
    }
}

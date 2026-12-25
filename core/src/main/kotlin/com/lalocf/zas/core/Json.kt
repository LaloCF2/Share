package com.lalocf.zas.core

/** JSON mínimo, para que el motor sirva igual en Android y en una computadora. */
object Json {
    fun texto(v: Any?): String = StringBuilder().also { escribir(it, v) }.toString()

    private fun escribir(b: StringBuilder, v: Any?) {
        when (v) {
            null -> b.append("null")
            is Boolean, is Int, is Long -> b.append(v)
            is Number -> v.toDouble().let { if (it.isNaN() || it.isInfinite()) b.append("0") else b.append(it) }
            is Map<*, *> -> {
                b.append('{'); var coma = false
                for ((k, x) in v) { if (x == null) continue; if (coma) b.append(','); coma = true; cadena(b, k.toString()); b.append(':'); escribir(b, x) }
                b.append('}')
            }
            is Iterable<*> -> { b.append('['); v.forEachIndexed { i, x -> if (i > 0) b.append(','); escribir(b, x) }; b.append(']') }
            else -> cadena(b, v.toString())
        }
    }

    private fun cadena(b: StringBuilder, s: String) {
        b.append('"')
        for (c in s) when {
            c == '"' -> b.append("\\\""); c == '\\' -> b.append("\\\\"); c == '\n' -> b.append("\\n")
            c == '\r' -> b.append("\\r"); c == '\t' -> b.append("\\t")
            c < ' ' || c == '\u2028' || c == '\u2029' || c == '<' -> b.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> b.append(c)
        }
        b.append('"')
    }

    @Suppress("UNCHECKED_CAST")
    fun objeto(s: String): Map<String, Any?> = (Lector(s).todo() as? Map<String, Any?>) ?: throw IllegalArgumentException("no es objeto")
    fun lista(s: String): List<Any?> = (Lector(s).todo() as? List<Any?>) ?: throw IllegalArgumentException("no es lista")

    private class Lector(val s: String) {
        var i = 0; var fondo = 0
        fun todo(): Any? { val v = valor(); blanco(); if (i != s.length) mal(); return v }
        fun mal(): Nothing = throw IllegalArgumentException("JSON inválido en $i")
        fun blanco() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun valor(): Any? {
            blanco(); if (i >= s.length) mal()
            return when (s[i]) {
                '{' -> {
                    i++; if (++fondo > 40) mal()
                    val m = LinkedHashMap<String, Any?>(); blanco()
                    if (i < s.length && s[i] == '}') { i++; fondo--; return m }
                    while (true) {
                        blanco(); if (i >= s.length || s[i] != '"') mal(); val k = cadena(); blanco()
                        if (i >= s.length || s[i++] != ':') mal(); m[k] = valor(); blanco()
                        if (i >= s.length) mal()
                        when (s[i++]) { ',' -> {}; '}' -> { fondo--; return m }; else -> mal() }
                    }
                    @Suppress("UNREACHABLE_CODE") null
                }
                '[' -> {
                    i++; if (++fondo > 40) mal()
                    val l = ArrayList<Any?>(); blanco()
                    if (i < s.length && s[i] == ']') { i++; fondo--; return l }
                    while (true) {
                        l.add(valor()); blanco(); if (i >= s.length) mal()
                        when (s[i++]) { ',' -> {}; ']' -> { fondo--; return l }; else -> mal() }
                    }
                    @Suppress("UNREACHABLE_CODE") null
                }
                '"' -> cadena()
                't' -> pal("true", true); 'f' -> pal("false", false); 'n' -> pal("null", null)
                else -> {
                    val a = i; while (i < s.length && s[i] in "+-0123456789.eE") i++
                    val t = s.substring(a, i); t.toLongOrNull() ?: t.toDoubleOrNull() ?: mal()
                }
            }
        }
        fun pal(p: String, v: Any?): Any? { if (!s.startsWith(p, i)) mal(); i += p.length; return v }
        fun cadena(): String {
            i++; val b = StringBuilder()
            while (true) {
                if (i >= s.length) mal()
                when (val c = s[i++]) {
                    '"' -> return b.toString()
                    '\\' -> {
                        if (i >= s.length) mal()
                        when (val e = s[i++]) {
                            'n' -> b.append('\n'); 'r' -> b.append('\r'); 't' -> b.append('\t'); 'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                            'u' -> { if (i + 4 > s.length) mal(); b.append((s.substring(i, i + 4).toIntOrNull(16) ?: mal()).toChar()); i += 4 }
                            else -> b.append(e)
                        }
                    }
                    else -> b.append(c)
                }
            }
        }
    }
}

fun Map<String, Any?>.s(k: String): String? = this[k] as? String
fun Map<String, Any?>.n(k: String): Long = (this[k] as? Number)?.toLong() ?: 0L
@Suppress("UNCHECKED_CAST")
fun Map<String, Any?>.objetos(k: String): List<Map<String, Any?>> = (this[k] as? List<*>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()
fun Map<String, Any?>.textos(k: String): List<String> = (this[k] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

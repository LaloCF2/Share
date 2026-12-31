package com.lalocf.zas.core

import java.io.File

/** Un renglón de la lista compartida (el mandado, pendientes). Gana el cambio más reciente. */
data class Renglon(val x: String, val t: String, val hecho: Boolean, val d: Long, val borrado: Boolean = false) {
    fun mapa() = mapOf("x" to x, "t" to t, "h" to hecho, "d" to d, "b" to borrado)
}

class Lista(private val archivo: File, private val alCambiar: () -> Unit = {}) {
    private val l = LinkedHashMap<String, Renglon>()
    init {
        try { Json.objeto(archivo.readText()).objetos("l").forEach { de(it)?.let { r -> l[r.x] = r } } } catch (_: Exception) {}
    }
    private fun de(m: Map<String, Any?>): Renglon? {
        val x = m.s("x")?.take(40); val t = m.s("t")?.take(300)
        return if (x.isNullOrEmpty() || t == null) null else Renglon(x, t, m["h"] == true, m.n("d"), m["b"] == true)
    }
    @Synchronized fun todo(): List<Renglon> = l.values.filter { !it.borrado }.sortedBy { it.hecho }
    @Synchronized fun mapa(): List<Map<String, Any?>> = l.values.map { it.mapa() }
    fun agregar(t: String) { if (t.isNotBlank()) poner(Renglon(codigo(6), t.trim().take(300), false, System.currentTimeMillis())) }
    fun marcar(x: String, hecho: Boolean) = cambiar(x) { it.copy(hecho = hecho) }
    fun quitar(x: String) = cambiar(x) { it.copy(borrado = true, t = "") }
    fun limpiar() { todo().filter { it.hecho }.forEach { quitar(it.x) } }
    private fun cambiar(x: String, f: (Renglon) -> Renglon) { val r = synchronized(this) { l[x] } ?: return; poner(f(r).copy(d = maxOf(System.currentTimeMillis(), r.d + 1))) }
    private fun poner(r: Renglon) { synchronized(this) { l[r.x] = r; guardar() }; alCambiar() }
    /** Junta lo del otro con lo de aquí. Devuelve true si algo cambió. */
    fun mezclar(otros: List<Map<String, Any?>>): Boolean {
        var cambio = false
        synchronized(this) {
            for (m in otros.take(2000)) { val r = de(m) ?: continue; val y = l[r.x]; if (y == null || r.d > y.d) { l[r.x] = r; cambio = true } }
            // Lo borrado se olvida al mes: para entonces ya se enteraron todos
            val viejo = System.currentTimeMillis() - 30L * 86_400_000; if (l.values.removeAll { it.borrado && it.d < viejo }) cambio = true
            if (cambio) guardar()
        }
        if (cambio) alCambiar()
        return cambio
    }
    private fun guardar() { archivo.parentFile?.mkdirs(); val p = File(archivo.path + ".p"); p.writeText(Json.texto(mapOf("l" to mapa()))); p.renameTo(archivo) }
}

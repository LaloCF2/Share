package com.lalocf.zas.core

/**
 * Hacia dónde llega más fuerte el Bluetooth mientras quien busca da una vuelta: su propio cuerpo tapa la señal por detrás.
 * Da un rumbo aproximado, en los mismos grados que se le anotan. Igual a Brujula.swift.
 */
class Brujula(private val sectores: Int = 12) {
    private val s = Array(sectores) { ArrayList<Int>() }
    @Synchronized fun anota(grados: Float, rssi: Int) {
        if (rssi >= 0 || rssi < -120) return
        val g = ((grados % 360f) + 360f) % 360f; val i = ((g + 180f / sectores) / (360f / sectores)).toInt() % sectores
        s[i].add(rssi); if (s[i].size > 12) s[i].removeAt(0)
    }
    /** Qué parte de la vuelta ya se cubrió, de 0 a 1. */
    val cubierto: Float @Synchronized get() = s.count { it.isNotEmpty() } / sectores.toFloat()

    /** null mientras falte vuelta, o si la señal no se distingue de un lado a otro. */
    @Synchronized fun hacia(): Float? {
        if (cubierto < .75f) return null
        val v = s.map { x -> if (x.isEmpty()) null else x.sorted()[x.size / 2].toFloat() }
        // Los huecos toman el promedio de lo que tienen a los lados
        val lleno = FloatArray(sectores) { i -> v[i] ?: run {
            val a = (1 until sectores).firstNotNullOf { v[(i - it + sectores) % sectores] }; val b = (1 until sectores).firstNotNullOf { v[(i + it) % sectores] }; (a + b) / 2 } }
        val suave = FloatArray(sectores) { i -> (lleno[(i + sectores - 1) % sectores] + 2 * lleno[i] + lleno[(i + 1) % sectores]) / 4 }
        val bajo = suave.min(); val alto = suave.max(); if (alto - bajo < 4f) return null
        var x = 0.0; var y = 0.0; var todo = 0.0
        for (i in 0 until sectores) { val p = ((suave[i] - bajo) / (alto - bajo)).toDouble(); val w = p * p * p; val a = 2 * Math.PI * i / sectores; x += w * Math.cos(a); y += w * Math.sin(a); todo += w }
        // Si pega fuerte de lados opuestos es puro rebote: mejor no señalar nada
        if (Math.hypot(x, y) < .35 * todo) return null
        return ((Math.toDegrees(Math.atan2(y, x)) + 360) % 360).toFloat()
    }
}

/** Quita los brincos del Bluetooth: se queda con el de en medio de las últimas lecturas. */
class Mediana(private val cuantas: Int = 5, private val viejas: Long = 2500) {
    private val l = ArrayList<Pair<Long, Int>>()
    @Synchronized fun llega(t: Long, v: Int): Float {
        l.add(t to v); l.removeAll { t - it.first > viejas }; while (l.size > cuantas) l.removeAt(0)
        val o = l.map { it.second }.sorted(); return if (o.size % 2 == 1) o[o.size / 2].toFloat() else (o[o.size / 2 - 1] + o[o.size / 2]) / 2f
    }
}

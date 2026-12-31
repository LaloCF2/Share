import Foundation

/// Hacia dónde llega más fuerte el Bluetooth mientras quien busca da una vuelta: su propio cuerpo tapa la señal por detrás.
/// Da un rumbo aproximado, en los mismos grados que se le anotan. Igual a Brujula.kt.
struct Brujula {
    static let sectores = 12
    private var s = [[Int]](repeating: [], count: Brujula.sectores)
    mutating func anota(_ grados: Double, _ rssi: Int) {
        guard rssi < 0, rssi >= -120 else { return }
        let n = Brujula.sectores, g = (grados.truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360)
        let i = Int((g + 180 / Double(n)) / (360 / Double(n))) % n
        s[i].append(rssi); if s[i].count > 12 { s[i].removeFirst() }
    }
    /// Qué parte de la vuelta ya se cubrió, de 0 a 1.
    var cubierto: Double { Double(s.filter { !$0.isEmpty }.count) / Double(Brujula.sectores) }
    /// nil mientras falte vuelta, o si la señal no se distingue de un lado a otro.
    var hacia: Double? {
        guard cubierto >= 0.75 else { return nil }
        let n = Brujula.sectores
        let v: [Double?] = s.map { $0.isEmpty ? nil : Double($0.sorted()[$0.count / 2]) }
        // Los huecos toman el promedio de lo que tienen a los lados
        var lleno = [Double](repeating: 0, count: n)
        for i in 0..<n {
            if let x = v[i] { lleno[i] = x; continue }
            var a = 0.0, b = 0.0
            for k in 1..<n { if let x = v[(i - k + n) % n] { a = x; break } }
            for k in 1..<n { if let x = v[(i + k) % n] { b = x; break } }
            lleno[i] = (a + b) / 2
        }
        var suave = [Double](repeating: 0, count: n)
        for i in 0..<n {
            let antes: Double = lleno[(i + n - 1) % n], despues: Double = lleno[(i + 1) % n]
            let suma: Double = antes + despues + 2.0 * lleno[i]
            suave[i] = suma / 4.0
        }
        guard let bajo = suave.min(), let alto = suave.max(), alto - bajo >= 4 else { return nil }
        var x = 0.0, y = 0.0, todo = 0.0
        for i in 0..<n {
            let p = (suave[i] - bajo) / (alto - bajo), w = p * p * p, a = 2 * Double.pi * Double(i) / Double(n)
            x += w * cos(a); y += w * sin(a); todo += w
        }
        // Si pega fuerte de lados opuestos es puro rebote: mejor no señalar nada
        if hypot(x, y) < 0.35 * todo { return nil }
        return (atan2(y, x) * 180 / Double.pi + 360).truncatingRemainder(dividingBy: 360)
    }
}

/// Quita los brincos del Bluetooth: se queda con el de en medio de las últimas lecturas.
struct Mediana {
    private var l: [(Date, Int)] = []
    mutating func llega(_ t: Date, _ v: Int) -> Double {
        l.append((t, v)); l.removeAll { t.timeIntervalSince($0.0) > 2.5 }; while l.count > 5 { l.removeFirst() }
        let o = l.map(\.1).sorted()
        return o.count % 2 == 1 ? Double(o[o.count / 2]) : Double(o[o.count / 2 - 1] + o[o.count / 2]) / 2
    }
}

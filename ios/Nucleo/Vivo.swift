import Foundation

/// Una conexión que se queda abierta: walkie-talkie, grupo o cámara a distancia. Igual a Vivo.kt.
/// Los mensajes van en registros J; la voz y la imagen en registros D de [clase][quién][datos].
final class Vivo: @unchecked Sendable {
    let con: Persona; private let c: Canal; private let l = NSLock()
    private var pendientes = 0, si = true, sale: AsyncStream<(Character, Data)>.Continuation?
    /// Con quién se habla, dentro de un grupo. 0 es quien lo abrió.
    var numero = 0
    var alMensaje: (Obj) -> Void = { _ in }
    var alDatos: (Character, Int, Data) -> Void = { _, _, _ in }
    var alCerrar: () -> Void = {}
    var via: String { c.via }
    var abierta: Bool { l.lock(); defer { l.unlock() }; return si }

    init(_ canal: Canal, _ p: Persona) {
        c = canal; con = p
        let cola = AsyncStream<(Character, Data)> { self.sale = $0 }
        Task.detached { [self] in
            for await (t, d) in cola { do { try await c.mandar(t, d) } catch { cerrar(); break }; contar(-1) }
        }
        Task.detached { [self] in while abierta { try? await Task.sleep(nanoseconds: 5_000_000_000); if abierta { mandar(["t": "late"]) } } }
    }
    private func contar(_ n: Int) { l.lock(); pendientes += n; l.unlock() }
    private func encolar(_ t: Character, _ d: Data, tirable: Bool) {
        l.lock(); let va = si && !(tirable && pendientes > 60), s = sale; if va { pendientes += 1 }; l.unlock()
        if va { s?.yield((t, d)) }
    }
    func mandar(_ o: Obj) { encolar("J", json(o), tirable: false) }
    /// La voz que no alcanza a salir se tira: oírla tarde no sirve.
    func datos(_ clase: Character, _ quien: Int, _ d: Data) {
        var x = Data(capacity: d.count + 2); x.append(clase.asciiValue ?? 0); x.append(UInt8(truncatingIfNeeded: quien)); x.append(d)
        encolar("D", x, tirable: clase == "a")
    }
    /// Se queda oyendo hasta que alguien cuelga.
    func escuchar() async {
        defer { cerrar() }
        do {
            while abierta {
                c.limite(30); let (t, d) = try await c.leer()
                if t == "D" { let b = Data(d); if b.count >= 2 { alDatos(Character(UnicodeScalar(b[0])), Int(b[1]), Data(b.dropFirst(2))) }; continue }
                guard let m = objeto(Data(d)) else { return }
                switch m.s("t") { case "late": break; case "adios", "alto": return; default: alMensaje(m) }
            }
        } catch {}
    }
    func cerrar() {
        l.lock(); if !si { l.unlock(); return }; si = false; let s = sale; sale = nil; l.unlock()
        s?.finish()
        let canal = c
        Task.detached { try? await canal.mandar(["t": "adios"]); try? await Task.sleep(nanoseconds: 120_000_000); canal.cerrar() }
        let avisa = alCerrar; alCerrar = {}; avisa()
    }
}

/// Walkie-talkie y chat en grupo. Quien lo abre hace de centro y reparte lo de cada uno a los demás.
final class Sala: @unchecked Sendable {
    let mio: String, soyCentro: Bool
    private let l = NSRecursiveLock(); private var gente: [Vivo] = [], nombres: [Int: String] = [:], siguiente = 1, si = true
    var alDice: (String, String) -> Void = { _, _ in }
    var alVoz: (String, Data) -> Void = { _, _ in }
    var alGente: ([String]) -> Void = { _ in }
    var alCerrar: () -> Void = {}
    init(_ mio: String, soyCentro: Bool) { self.mio = mio; self.soyCentro = soyCentro }

    private func dentro<T>(_ f: () -> T) -> T { l.lock(); defer { l.unlock() }; return f() }
    var abierta: Bool { dentro { si } }
    var cuantos: Int { dentro { gente.count } }
    /// Los demás que están, sin contarse uno mismo.
    func quienes() -> [String] { dentro { nombres.sorted { $0.key < $1.key }.map(\.value) } }
    private func nombre(_ n: Int) -> String { dentro { nombres[n] ?? "Alguien" } }
    private func otros(_ menos: Vivo) -> [Vivo] { dentro { gente.filter { $0 !== menos } } }

    func sumar(_ v: Vivo) {
        let va: Bool = dentro {
            if !si { return false }
            gente.append(v)
            if soyCentro { v.numero = siguiente; siguiente += 1; nombres[v.numero] = v.con.nombre } else { nombres[0] = v.con.nombre }
            return true
        }
        if !va { v.cerrar(); return }
        v.alMensaje = { [weak self, weak v] m in
            guard let s = self, let v = v else { return }
            switch m.s("t") {
            case "dice":
                let t = String((m.s("v") ?? "").prefix(4000)); if t.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return }
                let de = s.soyCentro ? v.con.nombre : String((m.s("de") ?? v.con.nombre).prefix(40))
                s.alDice(de, t)
                if s.soyCentro { for x in s.otros(v) { x.mandar(["t": "dice", "de": de, "v": t]) } }
            case "gente" where !s.soyCentro:
                let tu = Int(m.n("tu"))
                s.dentro { s.nombres = [:]; for x in (m["l"] as? [Obj] ?? []).prefix(30) { s.nombres[Int(x.n("n"))] = String((x.s("v") ?? "Alguien").prefix(40)) }; v.numero = tu; s.nombres[tu] = nil }
                s.alGente(s.quienes())
            default: break
            }
        }
        v.alDatos = { [weak self, weak v] clase, quien, d in
            guard let s = self, let v = v, clase == "a" else { return }
            let de = s.soyCentro ? v.numero : quien
            s.alVoz(s.nombre(de), d)
            if s.soyCentro { for x in s.otros(v) { x.datos("a", de, d) } }
        }
        v.alCerrar = { [weak self, weak v] in if let v = v { self?.salio(v) } }
        if soyCentro { avisarGente() } else { alGente(quienes()) }
    }
    private func avisarGente() {
        let (l, todos): ([Obj], [Vivo]) = dentro {
            let cero: Obj = ["n": 0, "v": mio]
            return ([cero] + nombres.sorted { $0.key < $1.key }.map { ["n": $0.key, "v": $0.value] as Obj }, gente)
        }
        for v in todos { v.mandar(["t": "gente", "l": l, "tu": v.numero]) }
        alGente(quienes())
    }
    private func salio(_ v: Vivo) {
        let estaba: Bool = dentro {
            guard si, let i = gente.firstIndex(where: { $0 === v }) else { return false }
            gente.remove(at: i); if soyCentro { nombres[v.numero] = nil }; return true
        }
        if !estaba { return }
        if soyCentro { avisarGente() } else { cerrar() }
    }
    func dice(_ t: String) { for v in dentro({ gente }) { v.mandar(["t": "dice", "de": mio, "v": t]) } }
    func voz(_ d: Data) { for v in dentro({ gente }) { v.datos("a", soyCentro ? 0 : v.numero, d) } }
    func cerrar() {
        let todos: [Vivo]? = dentro { if !si { return nil }; si = false; let g = gente; gente = []; return g }
        guard let t = todos else { return }
        for v in t { v.cerrar() }
        alCerrar()
    }
}

/// La voz viaja en µ-law: la mitad de lo que pesa sin comprimir y se entiende igual.
enum Voces {
    static let hz = 16_000
    static func apretar(_ pcm: [Int16]) -> Data {
        var r = Data(capacity: pcm.count)
        for x in pcm {
            var s = Int(x); var signo = 0; if s < 0 { s = -s; signo = 0x80 }
            s = min(s, 32635) + 132
            let e = (Int.bitWidth - 1 - s.leadingZeroBitCount) - 7
            r.append(UInt8(truncatingIfNeeded: ~(signo | (e << 4) | ((s >> (e + 3)) & 15))))
        }
        return r
    }
    static func abrir(_ d: Data) -> [Int16] {
        d.map { b in
            let u = Int(~b)
            let s = ((((u & 15) << 3) + 132) << ((u >> 4) & 7)) - 132
            return Int16(clamping: (u & 0x80) != 0 ? -s : s)
        }
    }
}

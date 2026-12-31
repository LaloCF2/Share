import Foundation
import Network

/// Dónde caen las cosas recibidas. Lo que queda a medias se guarda para continuar.
protocol Destino: AnyObject {
    func avance(_ de: String, _ i: Item) -> Int64
    func abrir(_ de: String, _ i: Item, _ desde: Int64) throws -> FileHandle
    func terminar(_ de: String, _ i: Item, _ x: String, _ indice: Int) async throws -> String
    func libre() -> Int64
    /// En un cambio de teléfono: dónde quedó algo que ya había pasado otro día.
    func yaTengo(_ de: String, _ i: Item) -> String?
    func anotar(_ de: String, _ i: Item, _ lugar: String)
}
extension Destino {
    func yaTengo(_ de: String, _ i: Item) -> String? { nil }
    func anotar(_ de: String, _ i: Item, _ lugar: String) {}
}

/// Una oferta que espera respuesta de la persona.
final class Entrante: Identifiable, @unchecked Sendable {
    let id = UUID(), traspaso: Traspaso; private let una = UnaVez(); private var sigue: CheckedContinuation<Bool, Never>?; private let l = NSLock(); private var ya: Bool?
    private let canal: Canal?; private(set) var omitidos: Set<Int> = []; private(set) var aparte = false; private(set) var recortes: [Int: Set<Int>] = [:]; private(set) var hasta = Date().addingTimeInterval(170)
    private var ultima: Task<Data?, Never>?, vista: CheckedContinuation<Data?, Never>?, roto = false
    init(_ t: Traspaso, _ c: Canal? = nil) { traspaso = t; canal = c }
    var pendiente: Bool { l.lock(); defer { l.unlock() }; return ya == nil }
    /// [omitir]: los que no se quieren. [aparte]: que quede guardado con Face ID. [recortes]: de cada zip, lo de adentro que sí se quiere.
    func responder(_ si: Bool, omitir: Set<Int> = [], aparte a: Bool = false, recortes r: [Int: Set<Int>] = [:]) { guard una.va() else { return }; l.lock(); omitidos = omitir; aparte = a; recortes = r; ya = si; let s = sigue; sigue = nil; l.unlock(); s?.resume(returning: si) }

    /// Se puede mirar antes de aceptar. Las que se borran solas no: se verían sin gastar su tiempo.
    var puedeVer: Bool { (canal?.version ?? 0) >= 4 && traspaso.modo.borra == 0 && traspaso.items.contains { $0.c == "foto" || $0.c == "video" } }
    /// Una foto (o un cuadro del video) de a lo más [lado] puntos.
    func ver(_ i: Int, _ lado: Int) async -> Data? { puedeVer ? await pedir(["t": "mini", "i": i, "l": lado]) : nil }
    /// Un pedazo del archivo, para ir viendo un video sin bajarlo.
    func trozo(_ i: Int, _ desde: Int64, _ n: Int) async -> Data? { puedeVer ? await pedir(["t": "trozo", "i": i, "a": desde, "n": n]) : nil }

    func esZip(_ i: Int) -> Bool { (canal?.version ?? 0) >= 5 && traspaso.modo.borra == 0 && traspaso.items.indices.contains(i) && !traspaso.items[i].enOferta && traspaso.items[i].n.lowercased().hasSuffix(".zip") }
    /// Lo que trae un zip: nombre y peso de cada cosa, en el orden del zip. nil si no se pudo saber.
    func contenido(_ i: Int) async -> [(String, Int64)]? {
        guard esZip(i), let d = await pedir(["t": "zip", "i": i]), let o = objeto(d) else { return nil }
        return (o["l"] as? [Obj] ?? []).map { ($0.s("n") ?? "", $0.n("s")) }
    }
    /// Se pide de a una: las respuestas llegan en el mismo orden.
    private func pedir(_ o: Obj) async -> Data? {
        l.lock(); let antes = ultima; let t = Task { () -> Data? in _ = await antes?.value; return await self.uno(o) }; ultima = t; l.unlock(); return await t.value
    }
    private func uno(_ o: Obj) async -> Data? {
        guard let c = canal, c.version >= 4 else { return nil }
        let d: Data? = await withCheckedContinuation { k in
            l.lock(); if ya != nil || roto { l.unlock(); k.resume(returning: nil); return }; vista = k; cuenta += 1; let n = cuenta; hasta = Date().addingTimeInterval(170); l.unlock()
            Task { do { try await c.mandar(o) } catch { self.llega(nil) }; try? await Task.sleep(nanoseconds: 40_000_000_000); self.vencer(n) }
        }
        return d?.isEmpty == true ? nil : d
    }
    private var cuenta = 0
    /// Si no contestó a tiempo ya no se le pide nada más: una respuesta tardía se confundiría con otra.
    private func vencer(_ n: Int) { l.lock(); let tarde = vista != nil && cuenta == n; if tarde { roto = true }; l.unlock(); if tarde { llega(nil) } }
    fileprivate func llega(_ d: Data?) { l.lock(); let v = vista; vista = nil; l.unlock(); v?.resume(returning: d) }
    func esperar() async -> Bool { await withCheckedContinuation { c in l.lock(); if let y = ya { l.unlock(); c.resume(returning: y) } else { sigue = c; l.unlock() } } }
}

/// Un aparato de confianza nos está buscando: hay que sonar hasta que alguien lo calle.
final class Timbre: Identifiable, @unchecked Sendable {
    let id = UUID(), con: Persona; private let una = UnaVez(), l = NSLock(); private var sigue: CheckedContinuation<Void, Never>?, ya = false
    init(_ p: Persona) { con = p }
    func callar() { guard una.va() else { return }; l.lock(); ya = true; let s = sigue; sigue = nil; l.unlock(); s?.resume() }
    func esperar() async { await withCheckedContinuation { c in l.lock(); if ya { l.unlock(); c.resume() } else { sigue = c; l.unlock() } } }
}
/// Le pedimos al otro que nos llame, y aquí se espera.
final class Llamada: @unchecked Sendable {
    private let l = NSLock(); private var canal: Canal?, fin = false, sigue: CheckedContinuation<Canal?, Never>?
    func llega(_ c: Canal) -> Bool { l.lock(); if fin { l.unlock(); return false }; fin = true; let s = sigue; sigue = nil; if s == nil { canal = c }; l.unlock(); s?.resume(returning: c); return true }
    private func vencer() { l.lock(); let s = sigue; sigue = nil; if s != nil { fin = true }; l.unlock(); s?.resume(returning: nil) }
    func esperar(_ seg: Double) async -> Canal? { DispatchQueue.global().asyncAfter(deadline: .now() + seg) { self.vencer() }; return await withCheckedContinuation { k in l.lock(); if let c = canal { l.unlock(); k.resume(returning: c) } else { sigue = k; l.unlock() } } }
}

@MainActor protocol Oyente: AnyObject {
    /// true: se acepta sola. false: se rechaza sola. nil: hay que preguntar.
    func decidir(_ id: String) -> Bool?
    func oferta(_ e: Entrante)
    func ofertaTerminada(_ e: Entrante)
    func cambio(_ t: Traspaso)
    /// Alguien que está en esta red y dijo su nombre.
    func conocido(_ p: Persona, _ ip: String, _ puerto: Int)
    /// Devuelve true si se va a sonar.
    func suena(_ t: Timbre) -> Bool
    func callo(_ t: Timbre)
    /// Llegaron mensajes. Devuelve false si no se le recibe nada a esa persona.
    func recados(_ p: Persona, _ l: [Recado]) -> Bool
    /// La carpeta que se comparte con ese aparato, o nil si no se comparte ninguna.
    func carpeta(_ p: Persona) -> Carpeta?
    /// Como [decidir], pero sabiendo qué viene: un zip grande conviene preguntarlo aunque sea de confianza.
    func decidir(_ id: String, _ items: [Item]) -> Bool?
    /// La identidad de quien saludó, para poder escribirle después aunque esté lejos.
    func llave(_ id: String, _ publica: Data)
    /// Última oportunidad de cambiar lo que se manda, ya sabiendo por dónde va.
    func ajustar(_ t: Traspaso, _ via: String, _ fuentes: [Fuente]) async -> [Fuente]
    /// Piden abrir una sesión en vivo ("sala" o "camara").
    func pidenVivo(_ p: Persona, _ pide: Obj) async -> Bool
    /// Ya se aceptó: hay que ponerle quién escucha.
    func enVivo(_ v: Vivo, _ pide: Obj)
    /// La lista que se comparte con ese aparato, o nil.
    func lista(_ p: Persona) -> ListaComun?
}

extension Oyente {
    func conocido(_ p: Persona, _ ip: String, _ puerto: Int) {}
    func suena(_ t: Timbre) -> Bool { false }
    func callo(_ t: Timbre) {}
    func recados(_ p: Persona, _ l: [Recado]) -> Bool { false }
    func carpeta(_ p: Persona) -> Carpeta? { nil }
    func decidir(_ id: String, _ items: [Item]) -> Bool? { decidir(id) }
    func llave(_ id: String, _ publica: Data) {}
    func ajustar(_ t: Traspaso, _ via: String, _ fuentes: [Fuente]) async -> [Fuente] { fuentes }
    func pidenVivo(_ p: Persona, _ pide: Obj) async -> Bool { false }
    func enVivo(_ v: Vivo, _ pide: Obj) {}
    func lista(_ p: Persona) -> ListaComun? { nil }
}

/// El motor: el mismo idioma que core/ en Kotlin. Si cambias algo aquí, cámbialo allá.
final class Nodo: @unchecked Sendable {
    let yo: Llave, tipo: String; var nombre: () -> String; weak var destino: Destino?; weak var oyente: Oyente?
    var web: ((NWConnection, Data) async -> Void)?
    /// Donde queda lo que va con Face ID y lo que se borra solo.
    var reserva: Reserva?
    private var puerta: NWListener?; private(set) var puerto = 0
    /// iOS rechaza el anuncio mientras no se da permiso de red local; así se sabe si hay que volver a intentarlo.
    private(set) var anunciado = false; private let cola = DispatchQueue(label: "zas.puerta")
    private let l = NSLock(); private var aceptadas: [String: Traspaso] = [:], pases: [String: Int64] = [:], llamadas: [String: Llamada] = [:], mudanzas: Set<String> = []

    init(yo: Llave, tipo: String, nombre: @escaping () -> String) { self.yo = yo; self.tipo = tipo; self.nombre = nombre }

    // MARK: Entrada

    /// Abre la entrada y, si [anunciar], aparece en la red y en los iPhone cercanos.
    func encender(anunciar: Bool, _ listo: @escaping () -> Void) { cola.async { self.abrir(anunciar, 48900, 0, listo) } }
    private func abrir(_ anunciar: Bool, _ p: UInt16, _ vez: Int, _ listo: @escaping () -> Void) {
        puerta?.stateUpdateHandler = nil; puerta?.cancel(); let par = Red.parametros(); par.allowLocalEndpointReuse = true
        guard let a = try? NWListener(using: par, on: p == 0 ? .any : NWEndpoint.Port(rawValue: p)!) else { if p != 0 { abrir(anunciar, 0, 0, listo) }; return }
        anunciado = false; if anunciar { a.service = servicio() }
        a.serviceRegistrationUpdateHandler = { [weak self] c in if case .add = c { self?.anunciado = true } }
        a.newConnectionHandler = { [weak self] c in Task.detached(priority: .userInitiated) { await self?.atender(c) } }
        a.stateUpdateHandler = { [weak self] s in
            switch s {
            case .ready: self?.puerto = Int(a.port?.rawValue ?? 0); listo()
            // Al volver a la app la puerta de siempre puede seguir ocupada un momento: se insiste antes de cambiarla, porque los demás se acuerdan de ella
            case .failed: a.cancel(); self?.cola.asyncAfter(deadline: .now() + 0.5) { guard let s = self, s.puerta === a else { return }; if p == 48900 && vez < 3 { s.abrir(anunciar, p, vez + 1, listo) } else { s.abrir(anunciar, p == 48900 ? 48901 : 0, 0, listo) } }
            default: break
            }
        }
        puerta = a; a.start(queue: cola)
    }
    /// Vuelve a anunciarse sin cerrar la puerta: si alguien está entrando, no se le corta.
    func reanunciar() { cola.async { guard let a = self.puerta, case .ready = a.state else { self.abrir(true, 48900, 0) {}; return }; a.service = nil; a.service = self.servicio() } }
    func anunciar(_ si: Bool) { cola.async { self.puerta?.service = si ? self.servicio() : nil } }
    func apagar() { cola.async { self.puerta?.stateUpdateHandler = nil; self.puerta?.cancel(); self.puerta = nil } }
    private func servicio() -> NWListener.Service {
        var t = NWTXTRecord(); t["i"] = yo.id; t["n"] = String(nombre().prefix(40)); t["k"] = tipo
        return .init(name: "Zas-" + String(yo.id.prefix(12)), type: "_zas._tcp", txtRecord: t)
    }

    private func atender(_ c: NWConnection) async {
        do {
            try await Red.arrancar(c, limite: 8)
            let m = try await Red.leer(c, 4)
            if m != Canal.magia { if let w = web { await w(c, m) }; c.cancel(); return }
            try await servir(c)
        } catch { c.cancel() }
    }
    /// Lo que entra por un camino que no es la red (Bluetooth).
    func entrar(_ t: Tubo) { Task.detached(priority: .userInitiated) { do { guard try await Red.leer(t, 4) == Canal.magia else { throw Falla.red("no es Zas") }; try await self.servir(t) } catch { t.cancel() } } }
    private func servir(_ c: Camino) async throws {
        let k = try await Canal.servidor(c, yo); k.limite(15); let h = try await saludar(k, nil)
        if let t = h.s("tok") { k.limite(0); if tomar(t)?.llega(k) != true { k.cerrar() }; return }
        await recibir(k, h, nil)
    }
    private func tomar(_ t: String) -> Llamada? { l.lock(); defer { l.unlock() }; return llamadas.removeValue(forKey: t) }
    /// Prepara un pase para que el otro aparato nos llame de regreso.
    func esperarLlamada(_ tok: String) -> Llamada { let x = Llamada(); l.lock(); llamadas[tok] = x; l.unlock(); return x }
    func olvidarLlamada(_ tok: String) { _ = tomar(tok) }
    /// La persona ya dijo que sí: la oferta de ese aparato, de ese tamaño, entra sin preguntar otra vez.
    func darPase(_ id: String, _ bytes: Int64) { l.lock(); pases[id] = bytes; l.unlock() }
    /// El que manda va a cambiar de camino algo que ya se está recibiendo: no hay que volver a preguntar.
    func cambiando(_ de: String, _ x: String) -> Bool { l.lock(); defer { l.unlock() }; guard let t = aceptadas[de + x], !t.cancelado, t.estado == .pasando else { return false }; t.cambiando = true; return true }
    private func tomarPase(_ id: String) -> Int64? { l.lock(); defer { l.unlock() }; return pases.removeValue(forKey: id) }
    private func saludar(_ c: Canal, _ tok: String?) async throws -> Obj {
        var o: Obj = ["t": "hola", "v": 5, "n": nombre(), "k": tipo, "p": puerto]; if let t = tok { o["tok"] = t }
        try await c.mandar(o); let h = try await c.leerJson(); guard h.s("t") == "hola" else { throw Falla.red("no saludó") }; c.version = Int(h.n("v")); c.hola = h
        await MainActor.run { oyente?.llave(c.idOtro, c.llaveOtro) }
        // Con que uno de los dos encuentre al otro basta: el saludo dice dónde contestar
        let pu = Int(h.n("p")); if c.via == "wifi", (1...65535).contains(pu), let ip = Red.ipDe(c.con) { let q = persona(c, h); await MainActor.run { oyente?.conocido(q, ip, pu) } }
        return h
    }
    private func persona(_ c: Canal, _ h: Obj) -> Persona {
        let n = String((h.s("n") ?? "").filter { !$0.isNewline }.prefix(40)).trimmingCharacters(in: .whitespacesAndNewlines); return Persona(id: c.idOtro, nombre: n.isEmpty ? "Sin nombre" : n, tipo: h.s("k") ?? "otro")
    }

    // MARK: Mandar

    /// Conecta por el primer camino que conteste y comprueba que sea quien se busca.
    func llamar(_ e: [NWEndpoint], id: String?, limite: Double = 2.5) async throws -> Canal {
        // Dos redes distintas pueden repetir la misma dirección: si contesta otro aparato, se prueba la siguiente
        var faltan = e, ultimo: Error = Falla.red("no contesta")
        while !faltan.isEmpty { let (n, x) = try await Red.carrera(faltan, limite: limite); do { return try await comprobar(n, id) } catch { ultimo = error; faltan.removeAll { $0 == x } } }
        throw ultimo
    }
    /// Llama por un camino que no es la red.
    func porTubo(_ t: Tubo, id: String?) async throws -> Canal { try await comprobar(t, id) }
    private func comprobar(_ n: Camino, _ id: String?) async throws -> Canal {
        let una = UnaVez()
        DispatchQueue.global().asyncAfter(deadline: .now() + 10) { if una.va() { n.cancel() } }
        do { let c = try await Canal.cliente(n, yo); _ = una.va(); if let i = id, c.idOtro != i { throw Falla.red("no es el aparato que se buscaba") }; return c } catch { _ = una.va(); n.cancel(); throw error }
    }
    func conocer(_ e: [NWEndpoint], id: String?) async throws -> Persona { let c = try await llamar(e, id: id, limite: 4); defer { c.cerrar() }; c.limite(10); return persona(c, try await saludar(c, nil)) }

    @MainActor @discardableResult
    func enviar(a: Persona, _ f: [Fuente], mini: String?, modo: Modo = Modo(), abrir: @escaping (Traspaso) async throws -> Canal) -> Traspaso {
        let t = Traspaso(x: azar(8).hex, envia: true, con: a, items: f.map(\.item), mini: modo.borra > 0 ? nil : mini, modo: modo); oyente?.cambio(t)
        Task.detached(priority: .userInitiated) { [self] in
            var intentos = 0, llevaba: Int64 = 0, cosas = f, temporales: [URL] = []
            defer { for u in temporales { try? FileManager.default.removeItem(at: u) } }
            while true {
                do {
                    let c = try await abrir(t); t.canal = c; if t.cancelado { c.cerrar(); throw Falla.alto(porElOtro: false) }
                    c.limite(15); t.via = c.via; t.cortado = false; let h: Obj; if let y = c.hola { h = y } else { h = try await saludar(c, nil) }; let p = persona(c, h); await MainActor.run { t.con = p; self.oyente?.cambio(t) }
                    if t.inicio == nil && t.modo.mudanza == nil, let o = self.oyente {
                        let l = await o.ajustar(t, c.via, cosas)
                        if l.count == cosas.count { cosas = l; await MainActor.run { t.cambiar(l.map(\.item)); self.oyente?.cambio(t) } }
                    }
                    try await mandar(c, t, &cosas, &temporales); return
                } catch {
                    t.canal?.cerrar(); if t.hecho > llevaba { llevaba = t.hecho; intentos = 0 } // si avanzó algo, vale la pena seguir insistiendo
                    let mejora = t.mejorando; t.mejorando = false; var seguir = t.inicio != nil && !t.cancelado && (mejora || intentos < 5)
                    if let x = error as? Falla { switch x { case .alto, .fuente, .rechazo: seguir = false; default: break } }
                    if seguir { t.velocidad = 0; t.cortado = true; t.aBluetooth = t.via == "bluetooth" && !mejora; if mejora { continue }; intentos += 1; try? await Task.sleep(nanoseconds: UInt64(intentos) * 700_000_000); continue }
                    await terminar(t, error); return
                }
            }
        }
        return t
    }

    /// Ya se puede ir por un camino más rápido: se cuelga y el mismo envío vuelve a llamar, sin perder lo que lleva.
    @MainActor func mejorar(_ t: Traspaso) { if t.estado == .pasando, !t.cancelado, !t.quieto { t.mejorando = true; t.canal?.cerrar() } }

    // MARK: Platicar y carpeta

    /// Entrega mensajes. Devuelve si, no (no recibe de nosotros) o viejo.
    func platicar(_ c: Canal, _ l: [Recado]) async throws -> String {
        defer { c.cerrar() }; c.limite(20); if c.hola == nil { _ = try await saludar(c, nil) }; if c.version < 4 { return "viejo" }
        try await c.mandar(["t": "chat", "l": l.map { ["x": $0.x, "v": $0.texto, "d": $0.cuando] as Obj }]); return try await c.leerJson().s("t") == "si" ? "si" : "no"
    }
    private func oir(_ c: Canal, _ p: Persona, _ o: Obj) async {
        let l = (o["l"] as? [Obj] ?? []).prefix(200).compactMap { m -> Recado? in guard let x = m.s("x"), !x.isEmpty, let v = m.s("v"), !v.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }; return Recado(x: String(x.prefix(40)), texto: String(v.prefix(20_000)), cuando: m.n("d")) }
        let si = l.isEmpty ? false : await MainActor.run { oyente?.recados(p, l) ?? false }
        try? await c.mandar(["t": si ? "si" : "no"]); try? await Task.sleep(nanoseconds: 150_000_000); c.cerrar()
    }
    /// Empareja la carpeta con otro aparato: cada quien baja lo que le falta. Devuelve listo, no (el otro no la comparte con nosotros) o viejo.
    func emparejar(_ c: Canal, _ k: Carpeta) async throws -> String {
        defer { c.cerrar() }; c.limite(30); if c.hola == nil { _ = try await saludar(c, nil) }; if c.version < 4 { return "viejo" }
        try await c.mandar(["t": "carpeta", "l": k.mapa()]); let r = try await c.leerJson(); if r.s("t") != "si" { return "no" }
        try await traer(c, k, k.mezclar(r["l"] as? [Obj] ?? [])); try await darles(c, k); return "listo"
    }
    private func compartirla(_ c: Canal, _ p: Persona, _ o: Obj) async throws {
        defer { c.cerrar() }
        guard let k = await MainActor.run(body: { oyente?.carpeta(p) }) else { try await c.mandar(["t": "no"]); try? await Task.sleep(nanoseconds: 150_000_000); return }
        c.limite(30); let faltan = k.mezclar(o["l"] as? [Obj] ?? []); try await c.mandar(["t": "si", "l": k.mapa()]); try await darles(c, k); try await traer(c, k, faltan); try? await Task.sleep(nanoseconds: 150_000_000)
    }
    private func traer(_ c: Canal, _ k: Carpeta, _ l: [Carpeta.Cosa]) async throws {
        for x in l where x.s < k.libre() - 200_000_000 {
            try await k.recibir(x) { desde, h in
                c.limite(30); try await c.mandar(["t": "trae", "id": x.id, "a": desde]); var p = desde
                while p < x.s { c.limite(30); let (t, d) = try await c.leer(); if t != "D" { return false }; guard p + Int64(d.count) <= x.s else { throw Falla.red("datos de más") }; try h.write(contentsOf: d); p += Int64(d.count) }
                return true
            }
        }
        try await c.mandar(["t": "ya"])
    }
    private func darles(_ c: Canal, _ k: Carpeta) async throws {
        while true { c.limite(30); let m = try await c.leerJson(); if m.s("t") == "ya" { return }; guard m.s("t") == "trae" else { throw Falla.red("no se entiende") }
            var p = m.n("a"); guard let x = k.buscar(m.s("id") ?? ""), p >= 0, p < x.s, k.peso(x) == x.s, let h = try? FileHandle(forReadingFrom: k.archivo(x)) else { try await c.mandar(["t": "falta"]); continue }
            defer { try? h.close() }; try h.seek(toOffset: UInt64(p))
            while p < x.s { guard let d = try h.read(upToCount: Int(min(Int64(c.trozo), x.s - p))), !d.isEmpty else { throw Falla.red("cambió") }; c.limite(30); try await c.mandar("D", d); p += Int64(d.count) } }
    }

    // MARK: Lista compartida y en vivo

    /// Junta la lista con la del otro. Devuelve listo, no (no la comparte con nosotros) o viejo.
    func emparejarLista(_ c: Canal, _ k: ListaComun) async throws -> String {
        defer { c.cerrar() }; c.limite(20); if c.hola == nil { _ = try await saludar(c, nil) }; if c.version < 5 { return "viejo" }
        try await c.mandar(["t": "lista", "l": k.mapa()]); let r = try await c.leerJson(); if r.s("t") != "si" { return "no" }
        k.mezclar(r["l"] as? [Obj] ?? []); return "listo"
    }
    private func darLista(_ c: Canal, _ p: Persona, _ o: Obj) async {
        if let k = await MainActor.run(body: { oyente?.lista(p) }) { k.mezclar(o["l"] as? [Obj] ?? []); try? await c.mandar(["t": "si", "l": k.mapa()]) }
        else { try? await c.mandar(["t": "no"]) }
        try? await Task.sleep(nanoseconds: 150_000_000); c.cerrar()
    }
    /// Abre una sesión en vivo. Espera a que el otro acepte; nil si dijo que no. [preparar] pone quién escucha.
    func abrirVivo(_ c: Canal, _ p: Persona, _ pide: Obj, _ preparar: (Vivo) -> Void) async throws -> Vivo? {
        do {
            c.limite(15); if c.hola == nil { _ = try await saludar(c, nil) }
            if c.version < 5 { throw Falla.puente("\(p.nombre) tiene una versión vieja de Zas") }
            var o = pide; o["t"] = "vivo"; c.limite(60); try await c.mandar(o)
            if try await c.leerJson().s("t") != "si" { c.cerrar(); return nil }
            let v = Vivo(c, p); preparar(v); Task.detached(priority: .userInitiated) { await v.escuchar() }; return v
        } catch { c.cerrar(); throw error }
    }
    private func atenderVivo(_ c: Canal, _ p: Persona, _ o: Obj) async {
        c.limite(0)
        var si = false; if let q = oyente { si = await q.pidenVivo(p, o) }
        if !si { try? await c.mandar(["t": "no"]); try? await Task.sleep(nanoseconds: 150_000_000); c.cerrar(); return }
        do { try await c.mandar(["t": "si"]) } catch { c.cerrar(); return }
        let v = Vivo(c, p); await MainActor.run { oyente?.enVivo(v, o) }; await v.escuchar()
    }

    // MARK: Sonar

    /// Hace sonar al otro. [cambio] recibe: sonando, no (no nos tiene confianza), viejo, listo (lo callaron), fallo.
    @MainActor func sonar(_ abrir: @escaping () async throws -> Canal, _ cambio: @escaping @MainActor (String) -> Void) -> Task<Void, Never> {
        Task { [self] in
            var c: Canal?
            do {
                let k = try await abrir(); c = k; k.limite(20); if k.hola == nil { _ = try await saludar(k, nil) }
                if Task.isCancelled { k.cerrar(); return }; if k.version < 3 { k.cerrar(); cambio("viejo"); return }
                try await k.mandar(["t": "suena"]); if try await k.leerJson().s("t") != "si" { k.cerrar(); cambio("no"); return }
                cambio("sonando"); k.limite(75)
                let oye = Task { while try await k.leerJson().s("t") != "calla" {} }
                await withTaskCancellationHandler { _ = try? await oye.value } onCancel: { Task { try? await k.mandar(["t": "calla"]); try? await Task.sleep(nanoseconds: 200_000_000); k.cerrar() } }
                k.cerrar(); cambio("listo")
            } catch { c?.cerrar(); cambio(Task.isCancelled ? "listo" : "fallo") }
        }
    }
    private func timbrar(_ c: Canal, _ p: Persona) async {
        let t = Timbre(p); let si = await MainActor.run { oyente?.suena(t) ?? false }
        if !si { try? await c.mandar(["t": "no"]); try? await Task.sleep(nanoseconds: 150_000_000); c.cerrar(); return }
        try? await c.mandar(["t": "si"]); c.limite(0); Task { while let m = try? await c.leerJson(), m.s("t") != "calla" {}; t.callar() }
        DispatchQueue.global().asyncAfter(deadline: .now() + 60) { t.callar() }
        await t.esperar(); await MainActor.run { oyente?.callo(t) }; try? await c.mandar(["t": "calla"]); try? await Task.sleep(nanoseconds: 150_000_000); c.cerrar()
    }

    private func ofrecer(_ c: Canal, _ t: Traspaso) async throws {
        let md = t.modo; var o: Obj = ["t": "oferta", "x": t.x, "items": t.items.map(\.mapa)]; if let m = t.mini { o["mini"] = m }
        if md.borra > 0 { o["borra"] = md.borra }; if md.chat { o["ch"] = true }; if let m = md.mudanza { o["mu"] = m }
        try await c.mandar(o)
    }
    /// Lo que contesta el otro, atendiendo antes lo que quiera ver de la oferta.
    private func respuesta(_ c: Canal, _ t: Traspaso, _ f: [Fuente]) async throws -> Obj {
        c.limite(180); var r = try await c.leerJson()
        while let k = r.s("t"), k == "mini" || k == "trozo" || k == "zip" { try await ensenar(c, t, f, r); c.limite(180); r = try await c.leerJson() }
        return r
    }
    /// Arma los zips que pidieron, solo con lo elegido, y deja la oferta al día.
    private func recortar(_ t: Traspaso, _ f: inout [Fuente], _ temporales: inout [URL], _ pide: [Obj]) async throws {
        for m in pide.prefix(50) {
            let i = Int(m.n("i")); guard f.indices.contains(i), let n = m["q"] as? [NSNumber] else { continue }
            let x = f[i], cuales = Set(n.map(\.intValue)), aviso = "No se pudo recortar " + x.item.corto
            guard let u = x.url else { throw Falla.fuente(aviso) }
            let r = x.raiz ?? u, a = r.startAccessingSecurityScopedResource(); defer { if a { r.stopAccessingSecurityScopedResource() } }
            let quedan = ZipAdentro.entradas(u).enumerated().filter { cuales.contains($0.offset) }.map(\.element)
            if quedan.isEmpty { throw Falla.fuente(aviso) }
            let z = FileManager.default.temporaryDirectory.appendingPathComponent("zas-recorte-" + azar(6).hex + ".zip")
            temporales.append(z); try ZipAdentro.recortar(u, quedan, en: z)
            let s = ((try? FileManager.default.attributesOfItem(atPath: z.path))?[.size] as? NSNumber)?.int64Value ?? 0
            f[i] = Fuente(item: Item(n: x.item.n, s: s, m: x.item.m, d: x.item.d, c: x.item.c), url: z)
        }
        let nuevos = f.map(\.item)
        await MainActor.run { t.cambiar(nuevos); self.oyente?.cambio(t) }
    }

    private func mandar(_ c: Canal, _ t: Traspaso, _ f: inout [Fuente], _ temporales: inout [URL]) async throws {
        await MainActor.run { t.pin = c.pin; if t.estado == .conectando { t.estado = .esperando }; oyente?.cambio(t) }
        let md = t.modo; if md.borra > 0 && c.version < 4 { throw Falla.fuente("\(t.con.nombre) tiene una versión vieja de Zas y no se borraría. Que la actualice primero") }
        c.limite(180); try await ofrecer(c, t)
        // Antes de contestar, el otro puede querer ver lo que se le ofrece
        var r = try await respuesta(c, t, f)
        if r.s("t") == "recorta" { try await recortar(t, &f, &temporales, r["l"] as? [Obj] ?? []); try await ofrecer(c, t); r = try await respuesta(c, t, f) }
        if r.s("t") == "no", r.s("por") == "alto" { throw Falla.alto(porElOtro: true) }
        if r.s("t") == "no" { throw Falla.rechazo(r.s("por") ?? "rechazo") }; guard r.s("t") == "si" else { throw Falla.red("respuesta rara") }
        let desde = (r["desde"] as? [NSNumber])?.map(\.int64Value) ?? []
        func inicia(_ i: Int) -> Int64 { i < desde.count ? min(max(0, desde[i]), t.items[i].s) : 0 }
        t.omitidos = Set((r["no"] as? [NSNumber] ?? []).map(\.intValue).filter { t.items.indices.contains($0) }); t.fuera = t.omitidos.reduce(0) { $0 + t.items[$1].s }
        t.hecho = t.items.indices.reduce(0) { $0 + inicia($1) }
        await MainActor.run { t.estado = .pasando; if t.inicio == nil { t.inicio = Date() }; oyente?.cambio(t) }
        c.limite(0)
        // Mientras se manda, alguien escucha por si el otro cancela o avisa que ya acabó
        t.pausaOtro = false; if t.pausaMia && c.version >= 2 { try await c.mandar(["t": "pausa"]) }
        // El Bluetooth se traga cientos de KB antes de mandarlos: solo cuenta lo que el otro dice que ya tiene, y nunca se adelanta de más
        let conAcuse = c.con is Tubo && c.version >= 3; var enviados = t.hecho
        let fin = Task { () async throws -> Void in while true { let o = try await c.leerJson(), m = o.s("t"); if m == "listo" { return }; if conAcuse && m == "voy" { t.hecho = min(t.total, o.n("n")); t.medir() } else { _ = await self.pausas(t, m) } } }
        do {
            for (i, x) in f.enumerated() where !x.item.enOferta {
                var p = inicia(i); if p == x.item.s && p > 0 { continue }
                var prestada: URL?; defer { if let z = prestada { try? FileManager.default.removeItem(at: z) } }
                if x.url == nil, let g = x.pedir { // Sacar una foto de iCloud puede tardar: mientras, un latido para que el otro no cuelgue
                    let late = Task { while !Task.isCancelled { try await Task.sleep(nanoseconds: 5_000_000_000); try await c.mandar(["t": "late"]) } }; prestada = try? await g(); late.cancel() }
                let deDonde = x.url ?? prestada
                // En un cambio de teléfono, una foto que ya no está no detiene a las demás
                if md.mudanza != nil, c.version >= 4, !Nodo.mide(deDonde, x.raiz, x.item.s) { try await c.mandar(["t": "item", "i": i, "desde": p, "falta": true]); t.hecho += x.item.s - p; enviados += x.item.s - p; continue }
                try await c.mandar(["t": "item", "i": i, "desde": p])
                guard let u = deDonde else { throw Falla.fuente("No se pudo leer " + x.item.corto) }
                let ace = (x.raiz ?? u).startAccessingSecurityScopedResource(); defer { if ace { (x.raiz ?? u).stopAccessingSecurityScopedResource() } }
                guard let h = try? FileHandle(forReadingFrom: u) else { try? await c.mandar(["t": "alto"]); throw Falla.fuente("No se pudo leer " + x.item.corto) }
                defer { try? h.close() }; try h.seek(toOffset: UInt64(p))
                while p < x.item.s {
                    try await esperarPausa(c, t)
                    let b = (try? h.read(upToCount: Int(min(Int64(c.trozo), x.item.s - p)))) ?? Data()
                    if b.isEmpty { try? await c.mandar(["t": "alto"]); throw Falla.fuente(x.item.corto + " cambió mientras se mandaba") }
                    try await c.mandar("D", b); p += Int64(b.count)
                    if conAcuse { enviados += Int64(b.count); let v = t.hecho, d = Date(); while enviados - t.hecho > 192_000 && !t.cancelado && !t.quieto { if t.canal !== c { throw Falla.red("se cortó") }; if t.hecho == v && Date().timeIntervalSince(d) > 15 { throw Falla.red("no avanza") }; try await Task.sleep(nanoseconds: 4_000_000); if c.cerrado { throw Falla.red("se cortó") } } }
                    else { t.hecho += Int64(b.count); t.medir() }
                    if t.cancelado { try? await c.mandar(["t": "alto"]); throw Falla.alto(porElOtro: false) }
                }
                try await c.mandar(["t": "fin", "i": i])
            }
            // Con una pausa del otro lado al final, "listo" puede tardar
            c.limite(t.pausado ? 0 : 120); try await fin.value
        } catch {
            if let x = error as? Falla { switch x { case .fuente, .alto: throw error; default: break } }
            // Si el otro alcanzó a decir por qué, esa es la razón de verdad
            c.limite(1.5); try await fin.value
        }
        c.limite(0); t.hecho = t.total; await MainActor.run { t.estado = .listo; t.fin = Date(); oyente?.cambio(t) }; c.cerrar()
    }

    private static func mide(_ u: URL?, _ raiz: URL?, _ s: Int64) -> Bool { guard let u = u else { return false }; let r = raiz ?? u, a = r.startAccessingSecurityScopedResource(); defer { if a { r.stopAccessingSecurityScopedResource() } }; return ((try? FileManager.default.attributesOfItem(atPath: u.path))?[.size] as? NSNumber)?.int64Value == s }
    /// Contesta siempre con un solo registro de datos; vacío si no se pudo.
    private func ensenar(_ c: Canal, _ t: Traspaso, _ l: [Fuente], _ m: Obj) async throws {
        var d = Data(); let i = Int(m.n("i"))
        if l.indices.contains(i), !l[i].item.enOferta, t.modo.borra == 0, let u = l[i].url { let f = l[i]
            if m.s("t") == "zip" {
                let r = f.raiz ?? u, s = r.startAccessingSecurityScopedResource(); defer { if s { r.stopAccessingSecurityScopedResource() } }
                let e = ZipAdentro.entradas(u)
                if !e.isEmpty && e.count <= 4000 { let j = json(["l": e.map { ["n": $0.texto, "s": $0.tam] as Obj }]); if j.count < 3_500_000 { d = j } }
            } else if m.s("t") == "mini" { let b = await Miniaturas.jpeg(f, CGFloat(min(2000, max(64, m.n("l"))))); if let b = b, b.count < 3_000_000 { d = b } } else {
                let a = m.n("a"), n = Int(min(min(m.n("n"), Int64(c.trozo)), f.item.s - a)), r = f.raiz ?? u, s = r.startAccessingSecurityScopedResource(); defer { if s { r.stopAccessingSecurityScopedResource() } }
                if a >= 0, n > 0, let h = try? FileHandle(forReadingFrom: u) { defer { try? h.close() }; if (try? h.seek(toOffset: UInt64(a))) != nil, let b = try? h.read(upToCount: n), b.count == n { d = b } } } }
        try await c.mandar("D", d)
    }

    private func pausas(_ t: Traspaso, _ m: String?) async -> Bool {
        switch m {
        case "pausa": t.pausaOtro = true; t.velocidad = 0; await MainActor.run { oyente?.cambio(t) }; return true
        case "sigue": t.pausaOtro = false; await MainActor.run { oyente?.cambio(t) }; return true
        case "late": return true
        default: return false
        }
    }
    /// En pausa la conexión se queda abierta con un latido cada 5 segundos, para seguir al instante.
    private func esperarPausa(_ c: Canal, _ t: Traspaso) async throws {
        var k = 0
        while t.quieto && !t.cancelado { if k % 25 == 0 { try await c.mandar(["t": "late"]) }; k += 1; try await Task.sleep(nanoseconds: 200_000_000) }
    }
    @MainActor func pausar(_ t: Traspaso, _ si: Bool) {
        guard t.estado == .pasando, t.pausaMia != si else { return }; t.pausaMia = si; t.velocidad = 0; oyente?.cambio(t)
        if let c = t.canal, c.version >= 2 { Task { try? await c.mandar(["t": si ? "pausa" : "sigue"]) } }
    }

    /// Algo que se manda a un lugar que no es otro Zas (Nimbo, un enlace) pero se ve igual que un envío.
    @MainActor @discardableResult func encargo(_ a: Persona, _ items: [Item], _ trabajo: @escaping (Traspaso) async throws -> Void) -> Traspaso {
        let t = Traspaso(x: azar(8).hex, envia: true, con: a, items: items); t.encargo = true; t.estado = .pasando; t.inicio = Date(); oyente?.cambio(t)
        Task.detached(priority: .userInitiated) { [self] in
            do { try await trabajo(t); if t.cancelado { throw Falla.alto(porElOtro: false) }; t.hecho = t.total; await MainActor.run { t.estado = .listo; t.fin = Date(); oyente?.cambio(t) } }
            catch { await terminar(t, error is Falla ? error : Falla.puente("No se pudo mandar a \(a.nombre). Revisa tu conexión")) }
        }
        return t
    }

    @MainActor private func terminar(_ t: Traspaso, _ e: Error) {
        t.fin = Date(); let n = t.con.nombre; let f = e as? Falla
        switch f {
        case _ where t.cancelado: t.estado = .cancelado; t.error = "Lo cancelaste"
        case .alto?: t.estado = .cancelado; t.error = "\(n) lo canceló"
        case .rechazo(let p)?: t.estado = .rechazado; t.error = p == "espacio" ? "\(n) no tiene espacio" : "\(n) no lo aceptó"
        case .fuente(let m)?, .puente(let m)?: t.estado = .error; t.error = m
        default: t.estado = .error; t.error = t.inicio != nil ? "Se cortó la conexión. Si lo mandan otra vez, sigue donde se quedó" : t.pin != nil ? "\(n) no contestó" : "No se pudo conectar con \(n). Revisa que siga cerca y con la app abierta"
        }
        oyente?.cambio(t)
    }

    @MainActor func cancelar(_ t: Traspaso) {
        guard t.estado.vivo else { return }; t.cancelado = true
        if let c = t.canal { Task { try? await c.mandar(["t": "alto"]); try? await Task.sleep(nanoseconds: 150_000_000); c.cerrar() } } else if !t.encargo { terminar(t, Falla.alto(porElOtro: false)) }
    }

    // MARK: Recibir

    /// Nos pidieron por Bluetooth que llamáramos nosotros: quizá de este lado sí se alcanza.
    func regresar(_ ips: [String], _ puerto: Int, id: String, tok: String) async throws { let c = try await llamar(ips.compactMap { Red.punto($0, puerto) }, id: id, limite: 5); c.limite(15); let h = try await saludar(c, tok); await recibir(c, h, nil) }

    /// El otro puso la red: le hablamos nosotros y manda por esta misma conexión.
    func unirse(_ ip: String, _ puerto: Int, id: String, tok: String, bytes: Int64, intentos: Int = 8) async throws {
        guard let e = Red.punto(ip, puerto) else { throw Falla.puente("La red del otro aparato no es válida") }
        for i in 1...intentos { do { let c = try await llamar([e], id: id); c.via = "directa"; c.limite(15); let h = try await saludar(c, tok); await recibir(c, h, bytes); return } catch { if i == intentos { throw Falla.puente("No se pudo llegar al otro aparato") }; try? await Task.sleep(nanoseconds: 800_000_000) } }
    }

    private func previa(_ k: String, _ i: [Item]) -> Traspaso? { l.lock(); defer { l.unlock() }; if let t = aceptadas[k], t.items == i, !t.cancelado { return t }; return nil }
    private func cancelada(_ k: String) -> Bool { l.lock(); defer { l.unlock() }; return aceptadas[k]?.cancelado == true }
    private func conocida(_ m: String) -> Bool { l.lock(); defer { l.unlock() }; return mudanzas.contains(m) }
    private func recordarMudanza(_ m: String) { l.lock(); mudanzas.insert(m); l.unlock() }
    private func recordar(_ k: String, _ t: Traspaso) { l.lock(); if aceptadas.count > 60 { aceptadas.removeAll() }; aceptadas[k] = t; l.unlock() }

    private func recibir(_ c: Canal, _ h: Obj, _ pase: Int64?) async {
        var tr: Traspaso?, ent: Entrante?, mio = false; defer { if mio { tr?.enUso = false } }
        do {
            c.limite(60); let o = try await c.leerJson(); let quien = persona(c, h)
            switch o.s("t") { case "suena": await timbrar(c, quien); return; case "chat": await oir(c, quien, o); return; case "carpeta": try await compartirla(c, quien, o); return; case "lista": await darLista(c, quien, o); return; case "vivo": await atenderVivo(c, quien, o); return; default: break }
            guard o.s("t") == "oferta" else { throw Falla.red("no ofreció nada") }
            var items = (o["items"] as? [Obj] ?? []).map { Item($0) }; guard !items.isEmpty, items.count <= 20000 else { throw Falla.red("oferta inválida") }
            let q = quien, clave = q.id + (o.s("x") ?? ""), previo = previa(clave, items)
            // Si aquí ya se canceló y el aviso se perdió en el camino, el otro vuelve a llamar solo: se le repite que no
            if cancelada(clave) { try await c.mandar(["t": "no", "por": "alto"]); try? await Task.sleep(nanoseconds: 150_000_000); c.cerrar(); return }
            let mini = o.s("mini").flatMap { $0.count < 60000 ? $0 : nil }
            let modo = Modo(borra: Int(min(max(0, o.n("borra")), 604_800)), chat: (o["ch"] as? Bool) == true, mudanza: o.s("mu").map { String($0.prefix(40)) })
            let t = previo ?? Traspaso(x: o.s("x") ?? azar(8).hex, envia: false, con: q, items: items, mini: mini, modo: modo); tr = t; let antes = t.canal; t.canal = c; t.via = c.via
            // Si volvió por otro camino, el anterior tiene que soltar el archivo antes de seguir
            if let a = antes, a !== c { a.cerrar() }; for _ in 0..<100 where t.enUso { try await Task.sleep(nanoseconds: 100_000_000) }; t.enUso = true; mio = true; t.cortado = false; t.cambiando = false
            let mu = t.modo.mudanza.map { q.id + $0 }
            var sola: Bool? = previo != nil || (mu != nil && conocida(mu!)) || (pase ?? tomarPase(q.id)) == t.total ? true : nil
            let traidos = items
            if sola == nil { sola = await MainActor.run { () -> Bool? in if let o = self.oyente { return o.decidir(q.id, traidos) }; return nil } }
            await MainActor.run { t.pin = c.pin }
            if sola == false { try await c.mandar(["t": "no", "por": "rechazo"]); try? await Task.sleep(nanoseconds: 100_000_000); c.cerrar(); return }
            var primero: Task<Obj, Error>?
            if sola == nil {
                let e = Entrante(t, c); ent = e; await MainActor.run { t.estado = .esperando; oyente?.oferta(e) }
                // Se sigue escuchando: si el que manda se arrepiente, la pregunta se quita sola
                c.limite(0); let p = Task { () async throws -> Obj in do { while true { // por aquí también llegan las fotos que se piden para verlas antes
                    let (tipo, d) = try await c.leer(); if tipo == "D" { e.llega(Data(d)); continue }; guard let o = objeto(Data(d)) else { throw Falla.red("se esperaba un mensaje") }; if o.s("t") == "alto" { throw Falla.alto(porElOtro: true) }; return o } } catch { e.responder(false); e.llega(nil); throw error } }; primero = p
                Task { while e.pendiente { try? await Task.sleep(nanoseconds: 1_000_000_000); if Date() > e.hasta { e.responder(false) } } }
                let si = await e.esperar(); await MainActor.run { oyente?.ofertaTerminada(e) }; ent = nil
                t.aparte = e.aparte; t.omitidos = e.omitidos.filter { items.indices.contains($0) && !items[$0].enOferta }; t.fuera = t.omitidos.reduce(0) { $0 + items[$1].s }
                if !si { try? await c.mandar(["t": "no", "por": "rechazo"]); try? await Task.sleep(nanoseconds: 150_000_000); c.cerrar(); return }
                // Quiere solo una parte de algún zip: el que manda lo arma y vuelve a ofrecer
                let pide = e.recortes.filter { items.indices.contains($0.key) && !t.omitidos.contains($0.key) && !$0.value.isEmpty }
                if !pide.isEmpty {
                    try await c.mandar(["t": "recorta", "l": pide.map { ["i": $0.key, "q": $0.value.sorted()] as Obj }])
                    guard let p = primero else { throw Falla.red("orden inesperado") }
                    c.limite(180); let n = try await p.value; primero = nil
                    guard n.s("t") == "oferta", n.s("x") == o.s("x") else { throw Falla.red("orden inesperado") }
                    let nuevos = (n["items"] as? [Obj] ?? []).map { Item($0) }
                    // Solo pueden cambiar los zips que se pidieron, y solo para pesar menos
                    let bien = nuevos.count == items.count && nuevos.indices.allSatisfy { k in pide[k] != nil ? items[k].n == nuevos[k].n && nuevos[k].s <= items[k].s + 65_536 : items[k] == nuevos[k] }
                    if !bien { throw Falla.red("oferta inválida") }
                    items = nuevos; let fuera = t.omitidos.reduce(Int64(0)) { $0 + nuevos[$1].s }
                    await MainActor.run { t.cambiar(nuevos); t.fuera = fuera; oyente?.cambio(t) }
                }
            }
            if let m = mu { recordarMudanza(m) }; let rsv = t.aparte || t.modo.borra > 0 ? reserva : nil
            if rsv == nil && t.modo.borra > 0 { try await c.mandar(["t": "no", "por": "rechazo"]); try? await Task.sleep(nanoseconds: 150_000_000); c.cerrar(); return }
            guard let des = (rsv as Destino?) ?? destino else { c.cerrar(); return }
            func guardar(_ x: Item, _ i: Int) async throws -> String { if let r = rsv { return try r.guardar(q.id, q.nombre, x, t.modo.borra) }; let l = try await des.terminar(q.id, x, t.x, i); if mu != nil { des.anotar(q.id, x, l) }; return l }
            if mu != nil { for (i, x) in items.enumerated() where !x.enOferta { if let l = des.yaTengo(q.id, x) { await MainActor.run { t.lugares[i] = l } } } }
            if t.total > t.fuera && t.total - t.fuera > des.libre() - 50_000_000 { try await c.mandar(["t": "no", "por": "espacio"]); await MainActor.run { t.estado = .error; t.fin = Date(); t.error = "No hay espacio: hacen falta \(peso(t.total - t.fuera))"; oyente?.cambio(t) }; try? await Task.sleep(nanoseconds: 150_000_000); c.cerrar(); return }
            recordar(clave, t); let ya = await MainActor.run { t.lugares }
            let desde: [Int64] = items.enumerated().map { i, x in x.enOferta ? 0 : ya[i] != nil || t.omitidos.contains(i) ? x.s : min(max(0, des.avance(q.id, x)), x.s) }
            t.hecho = desde.reduce(0, +); await MainActor.run { t.estado = .pasando; t.error = nil; if t.inicio == nil { t.inicio = Date() }; oyente?.cambio(t) }
            var resp: Obj = ["t": "si", "desde": desde]; if !t.omitidos.isEmpty { resp["no"] = t.omitidos.sorted() }; try await c.mandar(resp)
            if let r = rsv { for (i, x) in items.enumerated() where x.enOferta && ya[i] == nil { let l = try r.guardar(q.id, q.nombre, x, t.modo.borra); await MainActor.run { t.lugares[i] = l } } }
            t.pausaOtro = false; if t.pausaMia && c.version >= 2 { try await c.mandar(["t": "pausa"]) }
            func mensaje() async throws -> Obj { while true { let m: Obj; if let p = primero { primero = nil; m = try await p.value } else { m = try await c.leerJson() }; if await pausas(t, m.s("t")) { c.limite(45); continue }; return m } }

            let calma: Double = c.con is Tubo ? 18 : 45
            for (i, x) in items.enumerated() where !x.enOferta {
                c.limite(calma)
                if desde[i] == x.s && x.s > 0 { if ya[i] == nil && !t.omitidos.contains(i) { let u = try await guardar(x, i); await MainActor.run { t.lugares[i] = u } }; continue }
                let m = try await mensaje(); guard m.s("t") == "item", m.n("i") == Int64(i), m.n("desde") == desde[i] else { throw Falla.red("orden inesperado") }
                if m["falta"] as? Bool == true { t.hecho += x.s - desde[i]; continue }
                let acusa = c.con is Tubo && c.version >= 3; var dicho = t.hecho
                var p = desde[i]; let sal = Escritor(try des.abrir(q.id, x, p)); defer { try? sal.cerrar() }
                while p < x.s {
                    c.limite(calma); let (tipo, d) = try await c.leer()
                    if tipo != "D" { let q = objeto(Data(d))?.s("t"); if q == "alto" { throw Falla.alto(porElOtro: true) }; if await pausas(t, q) { continue }; throw Falla.red("se esperaban datos") }
                    guard p + Int64(d.count) <= x.s else { throw Falla.red("datos de más") }
                    try sal.escribe(Data(d)); p += Int64(d.count); t.hecho += Int64(d.count); t.medir()
                    if acusa, t.hecho - dicho >= 24_000 || p == x.s { dicho = t.hecho; try await c.mandar(["t": "voy", "n": dicho]) }
                    if t.cancelado { throw Falla.alto(porElOtro: false) }
                }
                guard try await mensaje().s("t") == "fin" else { throw Falla.red("faltó el final") }
                try sal.cerrar(); if t.omitidos.contains(i) || ya[i] != nil { continue }; let u = try await guardar(x, i); await MainActor.run { t.lugares[i] = u }
            }
            try await c.mandar(["t": "listo"]); t.hecho = t.total; await MainActor.run { t.estado = .listo; t.fin = Date(); oyente?.cambio(t) }
            c.limite(3); _ = try? await mensaje(); c.cerrar()
        } catch {
            c.cerrar(); if let e = ent { e.responder(false); await MainActor.run { oyente?.ofertaTerminada(e) } }
            if mio { tr?.enUso = false; mio = false }
            // Un corte a medio camino se perdona unos segundos: el que manda vuelve a llamar solo
            var perdona = !((error as NSError).code == NSFileWriteOutOfSpaceError); if let x = error as? Falla { switch x { case .red: break; default: perdona = false } }
            if perdona, let t = tr, t.canal === c, t.inicio != nil, await MainActor.run(body: { t.estado == .pasando }), !t.cancelado {
                t.velocidad = 0; t.cortado = true; await MainActor.run { oyente?.cambio(t) }
                var n = 0; while n < (t.cambiando ? 750 : c.con is Tubo ? 300 : 75), t.canal === c, !t.cancelado { n += 1; try? await Task.sleep(nanoseconds: 200_000_000) }
                if t.canal !== c { return }; t.cortado = false
            }
            if let t = tr, t.canal === c, await MainActor.run(body: { t.estado != .listo && t.estado.vivo && t.inicio != nil }) { await terminar(t, (error as NSError).code == NSFileWriteOutOfSpaceError ? Falla.puente("Se acabó el espacio") : error) }
        }
    }
}

/// Búsqueda en el mismo Wi-Fi y entre iPhone cercanos aunque no haya Wi-Fi.
final class Vecinos {
    struct Visto { let id: String, nombre: String, tipo: String, punto: NWEndpoint }
    private var b: NWBrowser?; private let mio: String; var cambio: (([Visto]) -> Void)?; var estorbo: ((String?) -> Void)?
    init(mio: String) { self.mio = mio }
    func buscar() {
        parar(); let p = NWParameters(); p.includePeerToPeer = true; let x = NWBrowser(for: .bonjourWithTXTRecord(type: "_zas._tcp", domain: nil), using: p)
        x.browseResultsChangedHandler = { [weak self] r, _ in guard let s = self else { return }
            s.cambio?(r.compactMap { k in guard case .bonjour(let t) = k.metadata, let i = t["i"], i.count == 16, i != s.mio else { return nil }; return Visto(id: i, nombre: String((t["n"] ?? "Zas").prefix(40)), tipo: t["k"] ?? "", punto: k.endpoint) }) }
        x.stateUpdateHandler = { [weak self] s in
            switch s { case .waiting(let e): if case .dns(let c) = e, c == -65570 { self?.estorbo?("red") }
            case .ready: self?.estorbo?(nil)
            case .failed: DispatchQueue.main.asyncAfter(deadline: .now() + 1) { if self?.b === x { self?.buscar() } }
            default: break } }
        b = x; x.start(queue: .main)
    }
    func parar() { b?.stateUpdateHandler = nil; b?.browseResultsChangedHandler = nil; b?.cancel(); b = nil }
}

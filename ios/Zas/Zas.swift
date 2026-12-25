import Combine
import CryptoKit
import Network
import Photos
import SwiftUI
import UserNotifications

struct Equipo: Identifiable, Equatable {
    var id: String, nombre: String, tipo: String
    var punto: NWEndpoint?, ips: [String] = [], puerto = 0, ble: UUID?, porQr = false, visto = Date()
    var clave: String { String(id.prefix(12)) }
}
struct Pedido: Identifiable { let id = UUID(); let de: String, nombre: String, que: String, bytes: Int64; let responder: (Bool) -> Void }
struct RedManual: Identifiable { var id: String { ssid }; let ssid: String, clave: String }

enum Ven: Int, CaseIterable, Identifiable { case todos, diez, confianza, nadie
    var id: Int { rawValue }
    var titulo: String { ["Todos", "Todos por 10 minutos", "Solo de confianza", "Nadie"][rawValue] }
}

struct Registro: Codable, Identifiable { var x: String, envia: Bool, con: String, tipo: String, items: [Item], lugares: [Int: String], cuando: Date, estado: Estado; var id: String { x + (envia ? "e" : "r") } }

@MainActor final class Zas: ObservableObject, Oyente {
    static let yo = Zas()
    let nodo: Nodo, guardado = Guardado(), radio: Radio, vecinos: Vecinos, web: Web
    @Published var equipos: [String: Equipo] = [:]
    @Published var traspasos: [Traspaso] = []
    @Published var bandeja: [Fuente] = [] { didSet { if webAbierta { web.ofrece = bandeja } } }
    @Published var historial: [Registro] = []
    @Published var entrante: Entrante?
    @Published var pedido: Pedido?
    @Published var redManual: RedManual?
    @Published var aviso: String?
    @Published var estorbo: String?
    @Published var webAbierta = false
    @Published var pagina = 0
    /// Cambia cada décima mientras algo se mueve.
    @Published var pulso = 0

    private let p = UserDefaults.standard; private var reloj: Timer?, limpia: Timer?, activo = false, fondo = UIBackgroundTaskIdentifier.invalid
    @Published var ven: Ven { didSet { p.set(ven.rawValue, forKey: "ven"); if ven == .diez { p.set(Date().addingTimeInterval(600), forKey: "diez") }; if activo { nodo.anunciar(ven != .nadie); radio.anunciar(ven != .nadie) } } }
    @Published var nombreGuardado: String { didSet { p.set(nombreGuardado, forKey: "nombre") } }
    @Published var confianza: [String: String] { didSet { p.set(confianza, forKey: "confianza") } }
    @Published var bloqueados: [String: String] { didSet { p.set(bloqueados, forKey: "bloqueados") } }
    var nombre: String { Zas.nombreActual() }
    nonisolated static func nombreActual() -> String { let n = UserDefaults.standard.string(forKey: "nombre") ?? ""; return n.isEmpty ? UserDefaults.standard.string(forKey: "fabrica") ?? "iPhone" : n }
    static var tipo: String { UIDevice.current.userInterfaceIdiom == .pad ? "ipad" : "iphone" }

    private init() {
        p.set(UIDevice.current.name, forKey: "fabrica"); let ll = Identidad.cargar(); let t = Zas.tipo
        ven = Ven(rawValue: p.integer(forKey: "ven")) ?? .todos; nombreGuardado = p.string(forKey: "nombre") ?? ""
        confianza = p.dictionary(forKey: "confianza") as? [String: String] ?? [:]; bloqueados = p.dictionary(forKey: "bloqueados") as? [String: String] ?? [:]
        nodo = Nodo(yo: ll, tipo: t) { Zas.nombreActual() }
        radio = Radio(mio: ll.id); vecinos = Vecinos(mio: ll.id); web = Web(nodo: nodo)
        nodo.destino = guardado; nodo.oyente = self; historial = Zas.leerHistorial()
        nodo.web = { [web] c, d in await web.atender(c, d) }
        vecinos.cambio = { [weak self] l in Task { @MainActor in self?.cambioVecinos(l) } }
        vecinos.estorbo = { [weak self] e in Task { @MainActor in self?.estorbo = e } }
        radio.vi = { [weak self] e in self?.vi(e) }; radio.mensaje = { [weak self] c, m in self?.mensaje(c, m) }
        radio.conozco = { [weak self] k in self?.equipos[k] }
        radio.ficha = { [weak self] in guard let s = self else { return Data() }; return json(["i": s.nodo.yo.id, "n": String(s.nombre.prefix(40)), "k": Zas.tipo, "p": s.nodo.puerto, "a": Array(Red.direcciones().prefix(3))] as Obj) }
    }

    // MARK: Vida de la app

    func activar() {
        if fondo != .invalid { UIApplication.shared.endBackgroundTask(fondo); fondo = .invalid }
        // Los permisos de iOS se piden después de explicar para qué son
        guard p.bool(forKey: "bienvenido") else { return }; if activo { reanunciar(); return }; activo = true
        nodo.encender(anunciar: ven != .nadie) {}; vecinos.buscar(); radio.encender(anunciar: ven != .nadie)
        limpia = Timer.scheduledTimer(withTimeInterval: 5, repeats: true) { [weak self] _ in Task { @MainActor in self?.limpiar() } }
    }
    func bienvenido() { p.set(true, forKey: "bienvenido"); activar(); UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in } }
    /// iOS duerme las apps que no están en pantalla: se termina lo que esté pasando y luego se apaga todo.
    func pausar() {
        if hayVivos || webAbierta {
            guard fondo == .invalid else { return }
            fondo = UIApplication.shared.beginBackgroundTask { [weak self] in Task { @MainActor in guard let s = self else { return }; s.dormir(); UIApplication.shared.endBackgroundTask(s.fondo); s.fondo = .invalid } }
        } else { dormir() }
    }
    private func dormir() { guard activo else { return }; activo = false; limpia?.invalidate(); vecinos.parar(); radio.apagar(); nodo.apagar(); equipos = equipos.filter { $0.value.porQr } }
    private func reanunciar() { if ven != .nadie, !nodo.anunciado, !hayVivos, entrante == nil, !webAbierta { nodo.encender(anunciar: true) {} } }
    private func limpiar() {
        reanunciar()
        equipos = equipos.filter { $0.value.punto != nil || $0.value.porQr || Date().timeIntervalSince($0.value.visto) < 25 }
        if ven == .diez, let d = p.object(forKey: "diez") as? Date, Date() > d { ven = .confianza }
    }

    // MARK: Aparatos

    func vi(_ e: Equipo) {
        guard e.clave != nodo.yo.id.prefix(12), bloqueados[e.id] == nil else { return }
        guard var v = equipos[e.clave] else { withAnimation(.spring(response: 0.5, dampingFraction: 0.65)) { equipos[e.clave] = e }; return }
        if e.id.count > v.id.count { v.id = e.id }; if !e.nombre.isEmpty { v.nombre = e.nombre }; if !e.tipo.isEmpty { v.tipo = e.tipo }
        if e.punto != nil { v.punto = e.punto }; if !e.ips.isEmpty { v.ips = Array(NSOrderedSet(array: e.ips + v.ips).array.compactMap { $0 as? String }.prefix(6)) }; if e.puerto > 0 { v.puerto = e.puerto }
        if e.ble != nil { v.ble = e.ble }; v.porQr = v.porQr || e.porQr; let a = v.visto; v.visto = Date()
        // Volver a dibujar solo si cambió algo, o de vez en cuando para saber que sigue ahí
        var w = v; w.visto = equipos[e.clave]!.visto; if w != equipos[e.clave]! || Date().timeIntervalSince(a) > 4 { equipos[e.clave] = v }
    }
    private func cambioVecinos(_ l: [Vecinos.Visto]) {
        let k = Set(l.map { String($0.id.prefix(12)) })
        withAnimation(.spring()) { for (c, e) in equipos where e.punto != nil && !k.contains(c) { if e.ble != nil || e.porQr { equipos[c]!.punto = nil } else { equipos[c] = nil } } }
        for v in l { vi(Equipo(id: v.id, nombre: v.nombre, tipo: v.tipo, punto: v.punto)) }
    }
    /// Entiende el QR de Zas (http://ip:puerto/clave#id) y zas://conectar?h=ip&p=puerto&i=id
    func conectar(_ u: URL) {
        var ip = u.host ?? "", pu = u.port ?? 0, id = u.fragment
        if u.scheme == "zas" { let q = URLComponents(url: u, resolvingAgainstBaseURL: false)?.queryItems ?? []; func v(_ k: String) -> String? { q.first { $0.name == k }?.value }; ip = v("h") ?? ""; pu = Int(v("p") ?? "") ?? 0; id = v("i") }
        guard ip.range(of: "^[0-9.]{7,15}$", options: .regularExpression) != nil, (1...65535).contains(pu), id == nil || id!.range(of: "^[0-9a-f]{16}$", options: .regularExpression) != nil, let e = Red.punto(ip, pu) else { aviso = "Ese QR no es de Zas"; return }
        Task { do { let q = try await nodo.conocer([e], id: id); vi(Equipo(id: q.id, nombre: q.nombre, tipo: q.tipo, ips: [ip], puerto: pu, porQr: true)); aviso = "Listo, ya aparece \(q.nombre)" } catch { aviso = "No se pudo conectar. Los dos tienen que estar en la misma red" } }
    }

    // MARK: Mandar

    func enviar(_ e: Equipo, _ f: [Fuente]) {
        guard !f.isEmpty else { return }; UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        Task {
            let mini = await Miniaturas.enTexto(f.first { $0.item.c == "foto" || $0.item.c == "video" })
            nodo.enviar(a: Persona(id: e.id, nombre: e.nombre, tipo: e.tipo), f, mini: mini) { t in try await self.llamar(e, t) }
        }
    }
    private func llamar(_ o: Equipo, _ t: Traspaso) async throws -> Canal {
        let e = equipos[o.clave] ?? o; let id = e.id.count == 16 ? e.id : nil
        var l: [NWEndpoint] = e.ips.compactMap { Red.punto($0, e.puerto) }; if let p = e.punto { l.insert(p, at: 0) }
        if !l.isEmpty, let c = try? await nodo.llamar(l, id: id) { return c }
        guard let b = e.ble else { throw Falla.red("no contesta") }
        // No comparten Wi-Fi: por Bluetooth se ponen de acuerdo y el Android arma una red directa
        let k = try await radio.enlazar(b); defer { radio.soltar(b) }
        let f = try await k.leer(Radio.fichaU), ips = f["a"] as? [String] ?? []
        if ips.contains(where: { !e.ips.contains($0) }), let c = try? await nodo.llamar(ips.compactMap { Red.punto($0, Int(f.n("p"))) }, id: id) { return c }
        if ["iphone", "ipad"].contains(f.s("k") ?? e.tipo) { throw Falla.puente("No se alcanza a \(e.nombre). Enciendan el Wi-Fi en los dos, aunque no se conecten a ninguna red") }
        t.estado = .esperando; cambio(t)
        try await k.escribir(["t": "pide", "i": nodo.yo.id, "n": String(nombre.prefix(30)), "q": String(resumen(t.items).prefix(40)), "b": t.total])
        for _ in 0..<80 {
            try await Task.sleep(nanoseconds: 1_000_000_000); if t.cancelado { throw Falla.alto(porElOtro: false) }
            guard let r = try? await k.leer(Radio.redU) else { continue }
            if r.n("no") == 1 { throw Falla.rechazo("rechazo") }
            if let s = r.s("s"), let c = r.s("c"), let h = r.s("h"), let pt = Red.punto(h, Int(r.n("p"))) {
                try await Puente.unir(s, c) { m in self.redManual = m }; defer { redManual = nil }
                for i in 0..<30 { if t.cancelado { break }; if let x = try? await nodo.llamar([pt], id: id) { ultimaRed = s; return x }; if i > 6 && redManual == nil { break }; try await Task.sleep(nanoseconds: 1_000_000_000) }
                Puente.salir(s); throw Falla.puente("No se pudo entrar a la red directa de \(e.nombre)")
            }
        }
        throw Falla.puente("\(e.nombre) no contestó")
    }
    private var ultimaRed: String?

    // MARK: Lo que llega por Bluetooth

    private func mensaje(_ central: UUID, _ m: Obj) {
        guard let id = m.s("i"), id.count == 16, bloqueados[id] == nil, ven != .nadie, m.s("t") == "unete" else { return }
        if pedido != nil || entrante != nil || (ven == .confianza && confianza[id] == nil) { radio.respuestas[central] = ["no": 1]; return }
        radio.respuestas[central] = [:]; let n = String((m.s("n") ?? "Alguien").prefix(30)), q = String((m.s("q") ?? "algo").prefix(40)), b = m.n("b")
        let una = UnaVez()
        let p = Pedido(de: id, nombre: n, que: q, bytes: b) { [weak self] si in
            guard una.va(), let s = self else { return }; s.pedido = nil; if !si { s.radio.respuestas[central] = ["no": 1]; return }
            Task { let red = m.s("s") ?? ""
                do { try await Puente.unir(red, m.s("c") ?? "") { s.redManual = $0 }
                    try await s.nodo.unirse(m.s("h") ?? "", Int(m.n("p")), id: id, tok: m.s("k") ?? "", bytes: b, intentos: s.redManual == nil ? 8 : 40) } catch { s.radio.respuestas[central] = ["no": 1]; s.aviso = error.localizedDescription }
                s.redManual = nil; Puente.salir(red) }
        }
        pedido = p; UINotificationFeedbackGenerator().notificationOccurred(.success)
        DispatchQueue.main.asyncAfter(deadline: .now() + 60) { p.responder(false) }
    }

    // MARK: Avisos del motor

    var hayVivos: Bool { traspasos.contains { $0.estado.vivo } }
    func decidir(_ id: String) -> Bool? { if bloqueados[id] != nil { return false }; if confianza[id] != nil { return true }; return ven == .confianza || ven == .nadie ? false : nil }
    func oferta(_ e: Entrante) { if entrante != nil { e.responder(false); return }; entrante = e; UINotificationFeedbackGenerator().notificationOccurred(.success); if UIApplication.shared.applicationState != .active { notificar("\(e.traspaso.con.nombre) quiere mandarte algo", resumen(e.traspaso.items)) } }
    func ofertaTerminada(_ e: Entrante) { if entrante === e { entrante = nil } }
    func cambio(_ t: Traspaso) {
        if !traspasos.contains(where: { $0 === t }) { traspasos.append(t); if traspasos.count > 40 { traspasos.removeFirst() } }
        pulso += 1
        if t.estado.vivo { if reloj == nil { UIApplication.shared.isIdleTimerDisabled = true; reloj = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in Task { @MainActor in self?.latir() } } } }
        else {
            anotar(t); if let s = ultimaRed, t.envia, !hayVivos { Puente.salir(s); ultimaRed = nil }
            if t.estado == .listo { UINotificationFeedbackGenerator().notificationOccurred(.success); if !t.envia { if UIApplication.shared.applicationState != .active { notificar("Llegó de \(t.con.nombre)", resumen(t.items)) }; if t.items.count == 1, ["texto", "enlace"].contains(t.items[0].c), p.object(forKey: "copiar") as? Bool ?? true { UIPasteboard.general.string = t.items[0].v } } }
            else { UINotificationFeedbackGenerator().notificationOccurred(.warning) }
        }
    }
    private func latir() { pulso += 1; if !hayVivos { reloj?.invalidate(); reloj = nil; UIApplication.shared.isIdleTimerDisabled = webAbierta; if UIApplication.shared.applicationState == .background { dormir(); if fondo != .invalid { UIApplication.shared.endBackgroundTask(fondo); fondo = .invalid } } } }
    private func notificar(_ t: String, _ b: String) { let c = UNMutableNotificationContent(); c.title = t; c.body = b; c.sound = .default; UNUserNotificationCenter.current().add(.init(identifier: UUID().uuidString, content: c, trigger: nil)) }

    func abrirWeb() { web.abrir(); web.ofrece = bandeja; webAbierta = true; UIApplication.shared.isIdleTimerDisabled = true }
    func cerrarWeb() { web.cerrar(); webAbierta = false; UIApplication.shared.isIdleTimerDisabled = hayVivos }

    // MARK: Historial

    private static var archivo: URL { Guardado.interno.appendingPathComponent("historial.json") }
    private static func leerHistorial() -> [Registro] { (try? JSONDecoder().decode([Registro].self, from: Data(contentsOf: archivo))) ?? [] }
    private func anotar(_ t: Traspaso) { historial.removeAll { $0.id == t.id }; historial.insert(Registro(x: t.x, envia: t.envia, con: t.con.nombre, tipo: t.con.tipo, items: Array(t.items.prefix(200)), lugares: t.lugares, cuando: Date(), estado: t.estado), at: 0); if historial.count > 300 { historial.removeLast(historial.count - 300) }; guardarHistorial() }
    func guardarHistorial() { let h = historial, u = Zas.archivo; DispatchQueue.global(qos: .utility).async { try? JSONEncoder().encode(h).write(to: u, options: .atomic) } }
}

/// La llave vive en el llavero del iPhone: sobrevive aunque se actualice la app.
enum Identidad {
    static func cargar() -> Llave {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "com.lalocf.zas", kSecAttrAccount as String: "llave"]
        var r: CFTypeRef?; var b = q; b[kSecReturnData as String] = true
        if SecItemCopyMatching(b as CFDictionary, &r) == errSecSuccess, let d = r as? Data, let k = try? P256.KeyAgreement.PrivateKey(rawRepresentation: d) { return Llave(k) }
        // Si el llavero no está disponible (pasa con algunas firmas), queda en la carpeta privada de la app
        let f = Guardado.interno.appendingPathComponent("llave"); if let d = try? Data(contentsOf: f), let k = try? P256.KeyAgreement.PrivateKey(rawRepresentation: d) { return Llave(k) }
        let n = P256.KeyAgreement.PrivateKey(); var a = q; a[kSecValueData as String] = n.rawRepresentation; a[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        if SecItemAdd(a as CFDictionary, nil) != errSecSuccess { try? n.rawRepresentation.write(to: f, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) }
        return Llave(n)
    }
}

/// Lo recibido queda en la app Archivos, carpeta Zas; las fotos y videos, en Fotos.
final class Guardado: Destino, @unchecked Sendable {
    static let interno: URL = { let u = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("zas"); try? FileManager.default.createDirectory(at: u.appendingPathComponent("medias"), withIntermediateDirectories: true); try? FileManager.default.createDirectory(at: u.appendingPathComponent("minis"), withIntermediateDirectories: true); return u }()
    static let visible = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
    private func media(_ de: String, _ i: Item) -> URL { Guardado.interno.appendingPathComponent("medias/" + sha(Data("\(de)|\(i.n)|\(i.s)|\(i.d)".utf8)).prefix(10).hex) }
    func avance(_ de: String, _ i: Item) -> Int64 { ((try? FileManager.default.attributesOfItem(atPath: media(de, i).path))?[.size] as? NSNumber)?.int64Value ?? 0 }
    func abrir(_ de: String, _ i: Item, _ desde: Int64) throws -> FileHandle { let u = media(de, i); if !FileManager.default.fileExists(atPath: u.path) { guard FileManager.default.createFile(atPath: u.path, contents: nil) else { throw Falla.puente("No se pudo guardar") } }; let h = try FileHandle(forWritingTo: u); try h.truncate(atOffset: UInt64(desde)); return h }
    func terminar(_ de: String, _ i: Item, _ x: String, _ n: Int) async throws -> String {
        let fm = FileManager.default, origen = media(de, i); if !fm.fileExists(atPath: origen.path) { fm.createFile(atPath: origen.path, contents: nil) }
        var d = Guardado.visible.appendingPathComponent(i.n); try fm.createDirectory(at: d.deletingLastPathComponent(), withIntermediateDirectories: true)
        let base = d.deletingPathExtension().path, e = d.pathExtension; var k = 1
        while fm.fileExists(atPath: d.path) { d = URL(fileURLWithPath: base + " (\(k))" + (e.isEmpty ? "" : "." + e)); k += 1 }
        try fm.moveItem(at: origen, to: d)
        guard i.c == "foto" || i.c == "video", !i.n.contains("/") else { return ruta(d) }
        await Miniaturas.guardar(d, i.c, x, n)
        guard UserDefaults.standard.object(forKey: "fotos") as? Bool ?? true, await permiso() else { return ruta(d) }
        do { try await PHPhotoLibrary.shared().performChanges { let o = PHAssetResourceCreationOptions(); o.shouldMoveFile = true; o.originalFilename = i.corto; PHAssetCreationRequest.forAsset().addResource(with: i.c == "foto" ? .photo : .video, fileURL: d, options: o) }; return "fotos:" } catch { return ruta(d) }
    }
    private func ruta(_ u: URL) -> String { "doc:" + u.path.replacingOccurrences(of: Guardado.visible.path + "/", with: "") }
    static func url(_ l: String?) -> URL? { guard let l = l, l.hasPrefix("doc:") else { return nil }; let u = visible.appendingPathComponent(String(l.dropFirst(4))); return FileManager.default.fileExists(atPath: u.path) ? u : nil }
    private func permiso() async -> Bool { let s = await PHPhotoLibrary.requestAuthorization(for: .addOnly); return s == .authorized || s == .limited }
    func libre() -> Int64 { (try? Guardado.visible.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]).volumeAvailableCapacityForImportantUsage) ?? 0 }
}

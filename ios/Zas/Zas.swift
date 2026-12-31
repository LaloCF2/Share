import Combine
import CoreLocation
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

struct Registro: Codable, Identifiable { var x: String, envia: Bool, con: String, tipo: String, items: [Item], lugares: [Int: String], cuando: Date, estado: Estado; var quien: String?; var origen: [String]?; var borra: Bool?; var id: String { x + (envia ? "e" : "r") } }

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
    @Published var webOculta = false
    @Published var aportes = 0
    @Published var recuerdos = Recuerdos.leer() { didSet { recuerdos.guardar() } }
    @Published var enlaceListo: Enlace?
    let nube = Enlaces()
    @Published var sonando: String?
    /// Otro aparato de confianza está buscando este iPhone.
    @Published var timbre: Timbre?
    /// Segundos que se va a poder ver lo que se mande; 0 si se queda.
    @Published var borra = 0
    /// Escogiendo a varios: nil si no; si sí, las claves de los marcados.
    @Published var varios: Set<String>?
    /// El aparato que se acaba de juntar con este.
    @Published var juntos: Equipo?
    /// Alguien de confianza que quiere compartir la carpeta.
    @Published var invita: Persona?
    /// Algo que se borra solo y se está viendo.
    @Published var fugaz: Reserva.Cosa?
    @Published var nReserva = 0
    @Published var nCarpeta = 0
    /// id: cómo va la carpeta con cada quien: "listo", "no" (falta que acepte), "viejo".
    @Published var estadoCarpeta: [String: String] = [:]
    @Published var carpetaCon: Set<String> = [] { didSet { p.set(Array(carpetaCon), forKey: "carpeta") } }
    private(set) var reserva: Reserva!, comun: Carpeta!
    let platicas = Platicas()
    @Published var nuevos = 0
    /// La plática que hay que abrir al llegar a la pestaña Chat.
    @Published var abrirChat: String?
    private var colaOfertas: [Entrante] = [], emparejado: [String: Date] = [:], emparejando: Set<String> = [], revisa: Task<Void, Never>?, rechazadas: Set<String> = [], lejos: Set<String> = [], ultimoJunto = Date.distantPast
    private var tareaSonar: Task<Void, Never>?
    /// Fuera de @Published a propósito: cambia varias veces por segundo y solo lo mira la pantalla de ubicar.
    var senales: [String: Senal] = [:]
    private var origenes: [String: [String]] = [:], enCamino: Set<String> = [], intentos: [String: Date] = [:], vuelta = 0
    @Published var pagina = 0
    /// Alguien pide hablar o ver la cámara.
    @Published var pideVivo: PideVivo?
    /// Solo para lo que está en la bandeja: mandar las fotos más chicas, y borrarlas de aquí al llegar.
    @Published var ligeras = false
    @Published var liberar = false
    /// Envíos que se fueron por Bluetooth porque alguien tenía el Wi-Fi apagado. Se recuerda aunque haya cortes.
    private var sinWifi: Set<String> = []
    private var ligeros: Set<String> = [], internet: NWPathMonitor?
    /// Lo que ya se quitó del recuadro de abajo.
    @Published var ocultos: Set<String> = []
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
        let red = NWPathMonitor(); internet = red; red.pathUpdateHandler = { r in if r.status == .satisfied { Task { @MainActor in Lejos.yo.revisar(true) } } }; red.start(queue: .global(qos: .utility))
        nodo.web = { [web] c, d in await web.atender(c, d) }
        carpetaCon = Set(p.stringArray(forKey: "carpeta") ?? [])
        reserva = Reserva(Guardado.interno.appendingPathComponent("aparte")) { Task { @MainActor in Zas.yo.nReserva += 1; Zas.yo.vigilarReserva() } }; nodo.reserva = reserva
        comun = Carpeta(Guardado.visible.appendingPathComponent("Carpeta compartida")) { Task { @MainActor in Zas.yo.nCarpeta += 1; Zas.yo.emparejado = [:]; Zas.yo.emparejar() } }
        DispatchQueue.main.async { Zas.yo.vigilarReserva() }
        vecinos.cambio = { [weak self] l in Task { @MainActor in self?.cambioVecinos(l) } }
        vecinos.estorbo = { [weak self] e in Task { @MainActor in self?.estorbo = e } }
        radio.vi = { [weak self] e in self?.vi(e) }; radio.mensaje = { [weak self] c, m in self?.mensaje(c, m) }
        radio.conozco = { [weak self] k in self?.equipos[k] }
        radio.senal = { [weak self] i, r in self?.siente(String(i.prefix(12)), r) }; radio.entra = { [weak self] t in self?.nodo.entrar(t) }
        radio.ficha = { [weak self] in guard let s = self else { return Data() }; return json(["i": s.nodo.yo.id, "n": String(s.nombre.prefix(40)), "k": Zas.tipo, "p": s.nodo.puerto, "a": Array(Red.direcciones().prefix(3)), "v": 4, "w": Red.wifiPrendido, "l": s.radio.psm] as Obj) }
    }

    // MARK: Vida de la app

    func activar() {
        Despierto.yo.poner(false)
        if fondo != .invalid { UIApplication.shared.endBackgroundTask(fondo); fondo = .invalid }
        // Los permisos de iOS se piden después de explicar para qué son
        guard p.bool(forKey: "bienvenido") else { return }; if activo { reanunciar(); return }; activo = true
        nodo.encender(anunciar: ven != .nadie) {}; vecinos.buscar(); radio.encender(anunciar: ven != .nadie)
        limpia = Timer.scheduledTimer(withTimeInterval: 5, repeats: true) { [weak self] _ in Task { @MainActor in self?.limpiar() } }
    }
    func bienvenido() { p.set(true, forKey: "bienvenido"); activar(); UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in } }
    /// iOS duerme las apps que no están en pantalla: se termina lo que esté pasando y luego se apaga todo.
    func pausar() {
        CamaraZas.yo.colgar()
        // El walkie abierto sigue con la pantalla apagada: es audio
        if SalaZas.yo.activa { return }
        if hayVivos || webAbierta {
            guard fondo == .invalid else { return }; if hayVivos { Despierto.yo.poner(true) }
            fondo = UIApplication.shared.beginBackgroundTask { [weak self] in Task { @MainActor in guard let s = self else { return }; if !Despierto.yo.activo { s.dormir() }; UIApplication.shared.endBackgroundTask(s.fondo); s.fondo = .invalid } }
        } else { dormir() }
    }
    private func dormir() { guard activo else { return }; activo = false; limpia?.invalidate(); vecinos.parar(); radio.apagar(); nodo.apagar(); equipos = equipos.filter { $0.value.porQr } }
    private func reanunciar() { if ven != .nadie, !nodo.anunciado, !hayVivos, entrante == nil, !webAbierta, vuelta % 3 == 0 { nodo.reanunciar() } }
    private func limpiar() {
        vuelta += 1; reanunciar(); if vuelta % 4 == 1 { buscarNimbo() }
        if !carpetaCon.isEmpty { let k = comun!, n = nombre; Task.detached { k.revisar(n) } }; emparejar(); ListaZas.yo.sincronizar(); Lejos.yo.revisar()
        if recuerdos.enlaces.contains(where: { !$0.vivo }) { recuerdos.enlaces.removeAll { !$0.vivo } }
        // Los que entraron por QR no avisan cuando se van: se les toca la puerta de vez en cuando
        if vuelta % 3 == 0 { for e in equipos.values where e.porQr && e.punto == nil && !traspasos.contains(where: { $0.estado.vivo && $0.con.id == e.id }) { let l = e.ips.compactMap { Red.punto($0, e.puerto) }; Task { if let c = try? await Red.conectar(l, limite: 2) { c.cancel() } else if equipos[e.clave]?.ble != nil { equipos[e.clave]?.porQr = false } else { equipos[e.clave] = nil } } } }
        equipos = equipos.filter { $0.value.punto != nil || $0.value.porQr || porBluetooth || Date().timeIntervalSince($0.value.visto) < 25 }
        if ven == .diez, let d = p.object(forKey: "diez") as? Date, Date() > d { ven = .confianza }
    }

    // MARK: Aparatos

    func vi(_ e: Equipo) {
        guard e.clave != nodo.yo.id.prefix(12), bloqueados[e.id] == nil else { return }
        defer { if let x = equipos[e.clave] { aparecio(x); mirar(x); platicas.aparecio(x); if x.tipo == "nube" { Respaldo.yo.quiza() } } }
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
        // El QR de un álbum es para el navegador, tenga uno la app o no
        if u.scheme == "http", u.fragment == "album" || u.fragment == "app" { UIApplication.shared.open(u); return }
        var ip = u.host ?? "", pu = u.port ?? 0, id = u.fragment
        if u.scheme == "zas" { let q = URLComponents(url: u, resolvingAgainstBaseURL: false)?.queryItems ?? []; func v(_ k: String) -> String? { q.first { $0.name == k }?.value }; ip = v("h") ?? ""; pu = Int(v("p") ?? "") ?? 0; id = v("i") }
        guard ip.range(of: "^[0-9.]{7,15}$", options: .regularExpression) != nil, (1...65535).contains(pu), id == nil || id!.range(of: "^[0-9a-f]{16}$", options: .regularExpression) != nil, let e = Red.punto(ip, pu) else { aviso = "Ese QR no es de Zas"; return }
        Task { do { let q = try await nodo.conocer([e], id: id); vi(Equipo(id: q.id, nombre: q.nombre, tipo: q.tipo, ips: [ip], puerto: pu, porQr: true)); aviso = "Listo, ya aparece \(q.nombre)" } catch { aviso = "No se pudo conectar. Los dos tienen que estar en la misma red" } }
    }

    // MARK: Mandar

    /// A alguien que quizá no está: si aparece en 8 segundos se manda; si no, queda en espera.
    func mandarA(_ id: String, _ nombre: String, _ tipo: String, _ f: [Fuente]) {
        guard !f.isEmpty else { return }; let k = String(id.prefix(12)); if let e = equipos[k] { enviar(e, f); return }; aviso = "Buscando a \(nombre)…"
        Task { for _ in 0..<27 { try? await Task.sleep(nanoseconds: 300_000_000); if let e = equipos[k] { enviar(e, f); return } }; esperar(id, nombre, tipo, f) }
    }
    /// Se guarda una copia: así puede mandarse mañana, aunque la app se haya cerrado.
    func esperar(_ id: String, _ nombre: String, _ tipo: String, _ f: [Fuente]) {
        Task {
            let x = azar(6).hex; let r = await Task.detached { () -> [Pendiente.Cosa]? in
                let d = Recuerdos.espera(x); try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true); var l: [Pendiente.Cosa] = []
                for (i, q) in f.enumerated() { guard let u = q.url else { l.append(.init(item: q.item, ruta: "")); continue }
                    let s = (q.raiz ?? u), a = s.startAccessingSecurityScopedResource(); defer { if a { s.stopAccessingSecurityScopedResource() } }
                    guard (try? FileManager.default.copyItem(at: u, to: d.appendingPathComponent("\(i)"))) != nil else { try? FileManager.default.removeItem(at: d); return nil }; l.append(.init(item: q.item, ruta: "\(i)")) }
                return l }.value
            guard let l = r else { aviso = "No se pudo dejar en espera. Revisa el espacio"; return }
            recuerdos.espera.append(Pendiente(x: x, id: id, nombre: nombre, tipo: tipo, cosas: l)); aviso = "Se manda cuando aparezca \(nombre), con Zas abierta"; if let e = equipos[String(id.prefix(12))] { aparecio(e) }
        }
    }
    func yaNoEsperar(_ p: Pendiente) { recuerdos.espera.removeAll { $0.x == p.x }; try? FileManager.default.removeItem(at: Recuerdos.espera(p.x)) }
    private func aparecio(_ e: Equipo) {
        guard let p = recuerdos.espera.first(where: { $0.id.prefix(12) == e.clave && !enCamino.contains($0.x) && Date().timeIntervalSince(intentos[$0.x] ?? .distantPast) > 45 }) else { return }
        enCamino.insert(p.x); intentos[p.x] = Date()
        enviar(e, p.cosas.map { Fuente(item: $0.item, url: $0.ruta.isEmpty ? nil : Recuerdos.espera(p.x).appendingPathComponent($0.ruta)) }) { t in self.enCamino.remove(p.x); if [.listo, .rechazado, .cancelado].contains(t.estado) { self.yaNoEsperar(p) } }
    }
    /// Lo último que se copió, a todos los aparatos de confianza que estén cerca.
    func pasarCopiado() { Elegir.copiado { [self] f in
        let l = equipos.values.filter { confianza[$0.id] != nil }; if l.isEmpty { aviso = confianza.isEmpty ? "Primero marca tus aparatos como de confianza" : "Ningún aparato de confianza está cerca"; return }
        l.forEach { enviar($0, f) }; aviso = "Lo copiado va para " + l.map(\.nombre).joined(separator: " y ") } }
    func reenviar(_ r: Registro) {
        let l = zip(r.items, r.origen ?? []).compactMap { Origen.abrir($0, $1) }; if l.isEmpty { aviso = "Ya no se puede leer lo que mandaste. Elígelo otra vez"; return }
        if l.count < r.items.count { aviso = "Van \(l.count) de \(r.items.count): lo demás ya no está" }; mandarA(r.quien ?? "", r.con, r.tipo, l)
    }

    // MARK: Enlaces y Nimbo

    func crearEnlace(_ f: [Fuente], dias: Int, clave: String?, tope: Int?) {
        let l = f.filter { $0.url != nil }, nombre = resumen(l.map(\.item))
        Task {
            var s = l; if l.count > 10 || l.contains(where: { $0.item.n.contains("/") }) {
                aviso = "Juntando todo en un zip…"; let z = Elegir.cache("Zas \(l.count) archivos.zip"); guard Zip.peso(l) > 0, (try? await Task.detached(operation: { try await Zip.guardar(l, en: z) }).value) != nil, let q = Fuente.archivo(z, clase: "archivo") else { aviso = "No se pudo juntar. Manda menos archivos"; return }; s = [q] }
            let juntos = s; nodo.encargo(Persona(id: "enlace", nombre: "tu enlace", tipo: "enlace"), s.map(\.item)) { [nube] t in
                let e = try await nube.crear(juntos, nombre, dias: dias, clave: clave, tope: tope, t); await MainActor.run { self.recuerdos.enlaces.insert(e, at: 0); self.enlaceListo = e } }
        }
    }
    func borrarEnlace(_ e: Enlace) { Task { do { try await nube.borrar(e); recuerdos.enlaces.removeAll { $0.id == e.id }; aviso = "Enlace borrado" } catch { aviso = error.localizedDescription } } }
    private func buscarNimbo() { guard let n = recuerdos.nimbo else { return }; Task { if await n.vive() { vi(Equipo(id: "nimbo", nombre: n.nombre, tipo: "nube", porQr: false)) } } }
    func ponerNimbo(_ n: Nimbo?) { recuerdos.nimbo = n; equipos["nimbo"] = nil; buscarNimbo() }

    func enviarAVarios() {
        let l = (varios ?? []).compactMap { equipos[$0] }, f = bandeja, m = Modo(borra: borra); varios = nil; guard !l.isEmpty else { return }
        l.forEach { enviar($0, f, m) }; if l.count > 1 { aviso = "Va para " + l.dropLast().map(\.nombre).joined(separator: ", ") + " y " + l.last!.nombre }
    }
    func enviar(_ e: Equipo, _ f: [Fuente], _ modo: Modo = Modo(), _ alFinal: ((Traspaso) -> Void)? = nil, alEmpezar: ((Traspaso) -> Void)? = nil) {
        guard !f.isEmpty else { return }
        let achica = ligeras && modo.mudanza == nil, libera = liberar && modo.mudanza == nil && modo.borra == 0 && !modo.chat
        if modo.borra > 0 { if e.tipo == "nube" { aviso = "Lo que se borra solo no se puede guardar en la nube"; return }; if f.contains(where: { !["foto", "video", "texto", "enlace"].contains($0.item.c) }) { aviso = "Solo las fotos, los videos y los textos se pueden borrar solos"; return } }
        if modo.mudanza == nil { UIImpactFeedbackGenerator(style: .medium).impactOccurred(); Vuelos.yo.lanzar(e.clave, f); Sonidos.envio() }
        if e.tipo == "nube" { guard let n = recuerdos.nimbo else { return }; let l = f.map { $0.item.enOferta ? Origen.comoArchivo($0.item) : $0 }; let t = nodo.encargo(Persona(id: "nimbo", nombre: n.nombre, tipo: "nube"), l.map(\.item)) { try await n.subir(l, $0) }; origenes[t.x] = l.map { Origen.de($0) }; return }
        Task {
            let mini = modo.borra > 0 || modo.mudanza != nil ? nil : await Miniaturas.enTexto(f.first { $0.item.c == "foto" || $0.item.c == "video" })
            let t = nodo.enviar(a: Persona(id: e.id, nombre: e.nombre, tipo: e.tipo), f, mini: mini, modo: modo) { t in if achica { await MainActor.run { _ = self.ligeros.insert(t.x) } }; return try await self.llamar(e, t) }; alEmpezar?(t);
            if libera { Task { while t.estado.vivo { try? await Task.sleep(nanoseconds: 500_000_000) }; if t.estado == .listo && t.omitidos.isEmpty { let l = f.filter { !$0.item.enOferta && $0.url != nil }; if !l.isEmpty { Liberar.yo.pide = Liberar.Pide(nombre: e.nombre, cosas: l) } } } }; if modo.borra == 0 && modo.mudanza == nil { origenes[t.x] = f.map { Origen.de($0) } }
            if let g = alFinal { while t.estado.vivo { try? await Task.sleep(nanoseconds: 300_000_000) }; g(t) }
        }
    }
    /// Una conexión para platicar: nunca cambia a nadie de red.
    func canal(_ e: Equipo) async throws -> Canal { try await llamar(e, nil) }

    // MARK: Carpeta, reserva y juntar

    /// Con los que comparten la carpeta y están en este mismo Wi-Fi: al cambiar algo, y si no, cada dos minutos.
    func emparejar() {
        for e in equipos.values where carpetaCon.contains(e.id) && confianza[e.id] != nil {
            var l = Red.direcciones().isEmpty ? [] : e.ips.compactMap { Red.punto($0, e.puerto) }; if let p = e.punto { l.insert(p, at: 0) }
            guard !l.isEmpty, Date().timeIntervalSince(emparejado[e.id] ?? .distantPast) > 120, emparejando.insert(e.id).inserted else { continue }; emparejado[e.id] = Date(); let k = comun!, id = e.id
            Task { do { let r = try await nodo.emparejar(try await nodo.llamar(l, id: id, limite: 3), k); estadoCarpeta[id] = r } catch { Bitacora.pon("carpeta con \(e.nombre): \(error.localizedDescription)"); emparejado[id] = Date().addingTimeInterval(-90) }; emparejando.remove(id) }
        }
    }
    func compartirCarpeta(_ id: String, _ si: Bool) { if si { carpetaCon.insert(id) } else { carpetaCon.remove(id) }; estadoCarpeta[id] = nil; emparejado[id] = nil; if si { emparejar() } }
    func compartirAhora() { emparejado = [:]; emparejar() }
    func rechazarCarpeta(_ q: Persona) { rechazadas.insert(q.id); invita = nil }

    private func vigilarReserva() {
        revisa?.cancel(); let v = reserva.limpiar(); if let f = fugaz, reserva.buscar(f.id) == nil { fugaz = nil }; if v == .max { return }
        let falta = min(3600, max(0.05, Double(v) / 1000 - Date().timeIntervalSince1970)); revisa = Task { try? await Task.sleep(nanoseconds: UInt64(falta * 1_000_000_000)); if !Task.isCancelled { vigilarReserva() } }
    }

    /// Juntar dos teléfonos: la señal del otro sube de golpe hasta estar pegado.
    private func siente(_ k: String, _ r: Int) {
        senales[k, default: Senal()].llega(r); let s = senales[k]!; if s.valor < -56 { lejos.insert(k) }
        guard s.valor >= -45, lejos.contains(k), s.subida >= 9, puedeJuntar, let e = equipos[k] else { return }; juntar(e)
        if let b = e.ble { Task { if let x = try? await radio.enlazar(b) { try? await x.escribir(["t": "junta", "i": nodo.yo.id]); radio.soltar(b) } } }
    }
    private var puedeJuntar: Bool { (p.object(forKey: "juntar") as? Bool ?? true) && UIApplication.shared.applicationState == .active && juntos == nil && entrante == nil && pedido == nil && timbre == nil && !webAbierta && !hayVivos && Elegir.arriba?.presentingViewController == nil && Date().timeIntervalSince(ultimoJunto) > 8 }
    private func juntar(_ e: Equipo) { lejos.remove(e.clave); ultimoJunto = Date(); juntos = e; UINotificationFeedbackGenerator().notificationOccurred(.success) }

    /// Lo que pesa hasta esto cabe rápido por Bluetooth: no vale la pena cambiar a nadie de red.
    private let chico: Int64 = 1_000_000

    /// Busca el mejor camino, en este orden: el Wi-Fi que ya comparten (tocando de este lado y luego del otro), Bluetooth si es algo chico
    /// o alguien tiene apagado el Wi-Fi, y hasta el final la red directa que arma el Android. Sin [t] es para hacer sonar: nunca cambia de red.
    private func llamar(_ o: Equipo, _ t: Traspaso?) async throws -> Canal {
        let e = equipos[o.clave] ?? o; let id = e.id.count == 16 ? e.id : nil
        func directo(_ l: [NWEndpoint], _ seg: Double, _ de: String) async -> Canal? {
            guard !l.isEmpty else { return nil }
            do { let c = try await nodo.llamar(l, id: id, limite: seg); Bitacora.pon("por el mismo Wi-Fi con \(e.nombre)"); return c } catch { Bitacora.pon("Wi-Fi \(de): \(error.localizedDescription)"); return nil }
        }
        func sigue() throws { if t?.cancelado == true { throw Falla.alto(porElOtro: false) }; try Task.checkCancellation() }
        var l: [NWEndpoint] = Red.direcciones().isEmpty ? [] : e.ips.compactMap { Red.punto($0, e.puerto) }; if let p = e.punto { l.insert(p, at: 0) }
        let yaBt = t?.aBluetooth == true
        if !yaBt, let c = await directo(l, e.punto != nil || e.porQr || Red.misma(e.ips) ? 3 : 1, "\(e.ips) puerto \(e.puerto)") { return c }; try sigue()
        for _ in 0..<12 where (equipos[o.clave]?.ble ?? e.ble) == nil { try await Task.sleep(nanoseconds: 250_000_000) }
        guard let b = equipos[o.clave]?.ble ?? e.ble else { throw Falla.red("no contesta") }

        let k = try await radio.enlazar(b); var queda = false; defer { if !queda { radio.soltar(b) } }
        // Por Bluetooth se preguntan dónde están de verdad: la dirección o el puerto pudieron cambiar
        let f = try await k.leer(Radio.fichaU), ips = (f["a"] as? [String] ?? []).filter(Red.privada), pu = Int(f.n("p")), v = f.n("v"), psm = Int(f.n("l")), suWifi = (f["w"] as? Bool) != false, misma = Red.misma(ips), mias = Red.direcciones()
        Bitacora.pon("Bluetooth con \(e.nombre): \(ips) puerto \(pu), versión \(v), Wi-Fi \(suWifi ? "encendido" : "apagado"), tubo \(psm); yo \(mias)")
        if let i = id, pu > 0 { vi(Equipo(id: i, nombre: "", tipo: "", ips: ips, puerto: pu)) }; try sigue()
        if !ips.isEmpty, !mias.isEmpty, !yaBt {
            if let c = await directo(ips.compactMap { Red.punto($0, pu) }, misma ? 3 : 1, "\(ips) puerto \(pu)") { return c }; try sigue()
            if v >= 3, nodo.puerto > 0 { // No lo alcanzo: que me llame él, que muchas veces de aquel lado sí se puede
                let tok = azar(8).hex, x = nodo.esperarLlamada(tok); defer { nodo.olvidarLlamada(tok) }
                if (try? await k.escribir(["t": "ven", "a": Array(mias.prefix(3)), "p": nodo.puerto, "k": tok, "i": nodo.yo.id])) != nil, let c = await x.esperar(misma ? 8 : 2.5) { if id == nil || c.idOtro == id { Bitacora.pon("\(e.nombre) llamó de regreso"); return c }; c.cerrar() }
                Bitacora.pon("tampoco pudo llamar de regreso"); try sigue()
            }
        }
        func porBt() async throws -> Canal {
            let apagado = !Red.wifiPrendido || !suWifi || (t.map { sinWifi.contains($0.x) } ?? false), esIphone = ["iphone", "ipad"].contains(f.s("k") ?? e.tipo)
            if apagado, let t = t { sinWifi.insert(t.x) }
            let x = try await k.tubo(psm) { [radio] in radio.soltar(b) }; queda = true
            do { let c = try await nodo.porTubo(x, id: id); Bitacora.pon("por Bluetooth"); if let t = t { vigilar(t, c, k, o.clave, apagado: apagado, iphone: esIphone) }; return c } catch { x.cancel(); throw error }
        }
        guard let t = t else { if psm > 0 { return try await porBt() }; throw Falla.red("no contesta") }
        let mio = Red.wifiPrendido, esIphone = ["iphone", "ipad"].contains(f.s("k") ?? e.tipo)
        if psm > 0, yaBt || t.total <= chico || !mio || !suWifi || esIphone {
            do { return try await porBt() } catch { Bitacora.pon("Bluetooth: \(error.localizedDescription)"); try sigue(); throw Falla.puente("Se cortó el Bluetooth. Acérquenlos un poco más, o enciendan el Wi-Fi en los dos") }
        }
        if esIphone { throw Falla.puente("No se alcanza a \(e.nombre). Enciendan el Wi-Fi en los dos, aunque no se conecten a ninguna red") }
        if !mio || !suWifi { throw Falla.puente("Enciende el Wi-Fi de \(mio ? e.nombre : "este iPhone"): ese Android no sabe pasarlo solo por Bluetooth") }
        aviso = misma ? "Tu Wi-Fi no deja que los aparatos se vean entre ellos. Se conectan directo" : "No están en el mismo Wi-Fi. Se conectan directo"
        do { return try await redDirecta(k, e, id, t) } catch {
            // Si ya iba pasando, cualquier tropiezo del cambio regresa al Bluetooth: no se pierde lo que lleva
            var puente = false; if case .puente? = error as? Falla { puente = true }
            Bitacora.pon("red directa: \(error.localizedDescription)"); guard psm > 0, !t.cancelado, puente || t.inicio != nil else { throw error }
            aviso = "Va por Bluetooth, más lento"; return try await porBt()
        }
    }
    private func redDirecta(_ k: EnlaceBle, _ e: Equipo, _ id: String?, _ t: Traspaso) async throws -> Canal {
        if t.inicio == nil { t.estado = .esperando; cambio(t) }
        try await k.escribir(["t": "pide", "i": nodo.yo.id, "n": String(nombre.prefix(30)), "q": String(resumen(t.items).prefix(40)), "b": t.total, "v": 3, "x": t.x])
        for _ in 0..<80 {
            try await Task.sleep(nanoseconds: 1_000_000_000); if t.cancelado { throw Falla.alto(porElOtro: false) }
            guard let r = try? await k.leer(Radio.redU) else { continue }
            if r.n("no") == 1 { throw Falla.rechazo("rechazo") }; if r.n("no") == 2 { throw Falla.puente("\(e.nombre) no pudo armar la red directa") }
            if let s = r.s("s"), let c = r.s("c"), let h = r.s("h"), let pt = Red.punto(h, Int(r.n("p"))) {
                try await Puente.unir(s, c) { m in self.redManual = m }; defer { redManual = nil }
                for i in 0..<30 { if t.cancelado { break }; if let x = try? await nodo.llamar([pt], id: id) { ultimaRed = s; x.via = "directa"; return x }; if i > 6 && redManual == nil { break }; try await Task.sleep(nanoseconds: 1_000_000_000) }
                Puente.salir(s); throw Falla.puente("No se pudo entrar a la red directa de \(e.nombre)")
            }
        }
        throw Falla.puente("\(e.nombre) no contestó")
    }
    /// Mientras algo va por Bluetooth se revisa si ya hay un camino más rápido, y el envío se cambia solo y sigue donde iba:
    /// por el Wi-Fi que comparten o, si `apagado` decía que alguien lo tenía apagado y ya lo encendieron, por la red directa del Android.
    private func vigilar(_ t: Traspaso, _ c: Canal, _ k: EnlaceBle, _ clave: String, apagado: Bool, iphone: Bool) {
        Task { var listos = 0; while t.estado.vivo {
            try? await Task.sleep(nanoseconds: 4_000_000_000); if let a = t.canal, a !== c { return }
            guard t.estado == .pasando, !t.quieto, !t.cortado, t.total - t.hecho > 600_000 else { continue }
            let f = try? await k.leer(Radio.fichaU)
            // Recién encendido se le dan unos segundos para caer en el Wi-Fi de siempre antes de que el Android arme el suyo
            if apagado, !iphone, let f = f, (f["w"] as? Bool) != false, Red.wifiPrendido, t.total - t.hecho > 4_000_000 { listos += 1 } else { listos = 0 }
            let e = equipos[clave], ips = (f?["a"] as? [String] ?? []).filter(Red.privada), p = Int(f?.n("p") ?? 0)
            var l = Red.direcciones().isEmpty ? [] : ips.compactMap { Red.punto($0, p) }; if let x = e?.punto { l.append(x) }
            var comun = false; if !l.isEmpty, let x = try? await Red.conectar(l, limite: 2) { x.cancel(); comun = true }
            if !comun { if listos >= 3 { sinWifi.remove(t.x); Bitacora.pon("ya encendieron el Wi-Fi: se cambia a la red directa"); aviso = "Wi-Fi encendido: se cambia a uno más rápido"; nodo.mejorar(t); return }; continue }
            if let e = e, !ips.isEmpty { vi(Equipo(id: e.id, nombre: "", tipo: "", ips: ips, puerto: p)) }; Bitacora.pon("ya hay Wi-Fi en común: se cambia"); aviso = "Ya comparten Wi-Fi: sigue más rápido"; nodo.mejorar(t); return
        } }
    }

    // MARK: Ubicar

    func hacerSonar(_ e: Equipo) { dejarDeSonar(); sonando = "llamando"; tareaSonar = nodo.sonar({ try await self.llamar(e, nil) }) { [weak self] x in Bitacora.pon("timbre: \(x)"); self?.sonando = x } }
    func dejarDeSonar() { tareaSonar?.cancel(); tareaSonar = nil; sonando = nil }
    /// La última vez que se vio a cada conocido. El lugar es el de este iPhone en ese momento y solo se guarda aquí.
    private func mirar(_ e: Equipo) {
        guard e.id.count == 16, confianza[e.id] != nil || recuerdos.conocidos.contains(where: { $0.id == e.id }) else { return }
        let v = recuerdos.vistos?[e.id]; if let x = v, Date().timeIntervalSince(x.t) < 30 { return }
        var n = Visto(t: Date()); if let a = Lugares.yo.fresco { n.la = a.latitude; n.lo = a.longitude } else if let x = v, x.la != nil, Date().timeIntervalSince(x.t) < 600 { n.la = x.la; n.lo = x.lo }
        var m = recuerdos.vistos ?? [:]; m[e.id] = n; recuerdos.vistos = m
        if p.bool(forKey: "recordar"), Lugares.yo.fresco == nil { Lugares.yo.buscar { [weak self] c in self?.anotar(c, [e.id]) } }
    }
    private func anotar(_ c: CLLocationCoordinate2D, _ l: [String]) { var m = recuerdos.vistos ?? [:]; for i in l { m[i]?.la = c.latitude; m[i]?.lo = c.longitude }; recuerdos.vistos = m }
    /// Al dar permiso se anota el lugar de los que ya están a la vista.
    func anotarYa() { let l = equipos.values.map(\.id); Lugares.yo.buscar { [weak self] c in self?.anotar(c, l) } }

    /// Revisa paso por paso cómo está la conexión con otro aparato.
    func probar(_ o: Equipo, _ dice: @escaping (Bool, String) -> Void) async {
        func di(_ b: Bool, _ t: String) { Bitacora.pon((b ? "bien: " : "mal: ") + t); dice(b, t) }
        let mias = Red.direcciones(), e = equipos[o.clave] ?? o; di(!mias.isEmpty, mias.first.map { "Este iPhone está en un Wi-Fi (\($0))" } ?? (Red.wifiPrendido ? "Este iPhone tiene el Wi-Fi encendido, pero sin red" : "Este iPhone tiene el Wi-Fi apagado"))
        if estorbo != nil { di(false, "Falta permitir la red local: Ajustes, Zas, Red local") }
        func alcanza(_ l: [NWEndpoint]) async -> Bool { guard !l.isEmpty, let c = try? await Red.conectar(l, limite: 2) else { return false }; c.cancel(); return true }
        let rapido = await alcanza((e.punto.map { [$0] } ?? []) + (mias.isEmpty ? [] : e.ips.compactMap { Red.punto($0, e.puerto) })); if rapido { di(true, "Se alcanzan por el mismo Wi-Fi") }
        guard let b = e.ble else { di(false, rapido ? "No se siente su Bluetooth, pero por Wi-Fi sí jala" : "No se siente su Bluetooth. Abre Zas en el otro y revisa que los dos lo tengan encendido"); return }
        do { let k = try await radio.enlazar(b); defer { radio.soltar(b) }; let f = try await k.leer(Radio.fichaU); di(true, "El Bluetooth contesta"); let ips = (f["a"] as? [String] ?? []).filter(Red.privada)
            if f.n("v") < 3 { di(false, "\(e.nombre) tiene una versión vieja de Zas. Actualízala") }
            if !rapido { if (f["w"] as? Bool) == false { di(false, "\(e.nombre) tiene el Wi-Fi apagado") } else if ips.isEmpty { di(false, "\(e.nombre) no está en ningún Wi-Fi") } else if !mias.isEmpty {
                if !Red.misma(ips) { di(false, "Están en redes distintas (\(mias[0]) y \(ips[0]))") } else if await alcanza(ips.compactMap { Red.punto($0, Int(f.n("p"))) }) { di(true, "Se alcanzan por el mismo Wi-Fi") } else { di(false, "Están en el mismo Wi-Fi, pero el módem no deja que se vean. Busca “aislamiento de clientes” o si es red de invitados") } } }
            di(f.n("l") > 0, f.n("l") > 0 ? "Puede mandar por Bluetooth sin Wi-Fi" : "No puede mandar solo por Bluetooth") } catch { di(false, "El Bluetooth no contestó. Acérquenlos") }
    }

    private var ultimaRed: String?

    // MARK: Lo que llega por Bluetooth

    private var regresos = 0
    private func mensaje(_ central: UUID, _ m: Obj) {
        guard let id = m.s("i"), id.count == 16, bloqueados[id] == nil, ven != .nadie else { return }
        // El otro ya notó que están juntos. Se le cree solo si aquí también se siente cerca
        if m.s("t") == "junta" { let k = String(id.prefix(12)); if let e = equipos[k], let s = senales[k], s.viva, s.valor > -60, puedeJuntar { juntar(e) }; return }
        // Nos busca y no nos alcanza por el Wi-Fi: le llamamos nosotros. La pregunta de aceptar viene después, como siempre
        if m.s("t") == "ven" { let ips = (m["a"] as? [String] ?? []).filter(Red.privada).prefix(3); guard !ips.isEmpty, regresos < 3, let k = m.s("k") else { return }; regresos += 1
            Task { do { try await nodo.regresar(Array(ips), Int(m.n("p")), id: id, tok: k) } catch { Bitacora.pon("regreso a \(ips): \(error.localizedDescription)") }; regresos -= 1 }; return }
        guard m.s("t") == "unete" else { return }
        // Es algo que ya se estaba recibiendo y va a cambiar de camino: no se vuelve a preguntar
        let seguido = m.s("x").map { nodo.cambiando(id, $0) } ?? false
        if !seguido && (pedido != nil || entrante != nil || (ven == .confianza && confianza[id] == nil)) { radio.respuestas[central] = ["no": 1]; return }
        radio.respuestas[central] = [:]; let n = String((m.s("n") ?? "Alguien").prefix(30)), q = String((m.s("q") ?? "algo").prefix(40)), b = m.n("b")
        let una = UnaVez()
        let p = Pedido(de: id, nombre: n, que: q, bytes: b) { [weak self] si in
            guard una.va(), let s = self else { return }; if !seguido { s.pedido = nil }; if !si { s.radio.respuestas[central] = ["no": 1]; return }
            Task { let red = m.s("s") ?? ""
                do { try await Puente.unir(red, m.s("c") ?? "") { s.redManual = $0 }
                    try await s.nodo.unirse(m.s("h") ?? "", Int(m.n("p")), id: id, tok: m.s("k") ?? "", bytes: b, intentos: s.redManual == nil ? 8 : 40) } catch {
                    // Ya dijo que sí: si por la red no se pudo, que entre por Bluetooth sin volver a preguntar
                    Bitacora.pon("puente: \(error.localizedDescription)"); s.nodo.darPase(id, b); s.radio.respuestas[central] = ["no": 2]; if m.n("v") < 3 || s.radio.psm == 0 { s.aviso = error.localizedDescription } }
                s.redManual = nil; Puente.salir(red) }
        }
        if seguido { p.responder(true); return }
        pedido = p; UINotificationFeedbackGenerator().notificationOccurred(.success)
        DispatchQueue.main.asyncAfter(deadline: .now() + 60) { p.responder(false) }
    }

    // MARK: Avisos del motor

    private var porBluetooth: Bool { traspasos.contains { $0.estado == .pasando && $0.via == "bluetooth" && !$0.cortado } }
    var hayVivos: Bool { traspasos.contains { $0.estado.vivo } || Mudanza.yo.va }
    func llave(_ id: String, _ publica: Data) { Lejos.yo.guardarLlave(id, publica) }
    /// Un zip grande se pregunta aunque sea de confianza: así se ve qué trae y se baja solo una parte.
    func decidir(_ id: String, _ items: [Item]) -> Bool? {
        let r = decidir(id)
        if r == true, p.object(forKey: "revisarZip") as? Bool ?? true, items.count == 1, items[0].n.lowercased().hasSuffix(".zip"), items[0].s > 5_000_000 { return nil }
        return r
    }
    func ajustar(_ t: Traspaso, _ via: String, _ fuentes: [Fuente]) async -> [Fuente] {
        let pedido = ligeros.remove(t.x) != nil
        if !pedido && !(via == "bluetooth" && (p.object(forKey: "ligerasBt") as? Bool ?? true) && !t.modo.chat) { return fuentes }
        return await Task.detached { fuentes.map(Ligeras.achicar) }.value
    }
    func lista(_ q: Persona) -> ListaComun? { confianza[q.id] != nil && bloqueados[q.id] == nil ? ListaZas.yo.lista : nil }
    /// La voz de alguien de confianza entra sola con la app a la vista; la cámara siempre se pregunta.
    func pidenVivo(_ q: Persona, _ pide: Obj) async -> Bool {
        guard bloqueados[q.id] == nil, let que = pide.s("q"), que == "sala" || que == "camara" else { return false }
        let alFrente = UIApplication.shared.applicationState == .active
        if que == "sala" && confianza[q.id] != nil && alFrente { return true }
        if confianza[q.id] == nil && (ven == .confianza || ven == .nadie) { return false }
        if pideVivo != nil { return false }
        if !alFrente { notificar(que == "sala" ? "\(q.nombre) quiere hablar contigo" : "\(q.nombre) quiere ver tu cámara", "Abre Zas para contestar") }
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        return await withCheckedContinuation { k in
            let una = UnaVez()
            let x = PideVivo(quien: q, que: que) { [weak self] si in guard una.va() else { return }; self?.pideVivo = nil; k.resume(returning: si) }
            pideVivo = x
            DispatchQueue.main.asyncAfter(deadline: .now() + 55) { x.responder(false) }
        }
    }
    func enVivo(_ v: Vivo, _ pide: Obj) { if pide.s("q") == "camara" { CamaraZas.yo.prestar(v) } else { SalaZas.yo.entra(v) } }
    func decidir(_ id: String) -> Bool? { if bloqueados[id] != nil { return false }; if confianza[id] != nil { return true }; return ven == .confianza || ven == .nadie ? false : nil }
    /// Si ya hay una pregunta en pantalla, la nueva espera su turno.
    func oferta(_ e: Entrante) { if entrante != nil { colaOfertas.append(e); return }; entrante = e; UINotificationFeedbackGenerator().notificationOccurred(.success); if UIApplication.shared.applicationState != .active { notificar("\(e.traspaso.con.nombre) quiere mandarte algo", resumen(e.traspaso.items)) } }
    func conocido(_ p: Persona, _ ip: String, _ puerto: Int) { if Red.misma([ip]) { vi(Equipo(id: p.id, nombre: p.nombre, tipo: p.tipo, ips: [ip], puerto: puerto, porQr: true)) } }
    func suena(_ t: Timbre) -> Bool { guard confianza[t.con.id] != nil, bloqueados[t.con.id] == nil, timbre == nil else { return false }; timbre = t; Alarma.yo.sonar(); if UIApplication.shared.applicationState != .active { notificar("\(t.con.nombre) busca este iPhone", "Abre Zas para que deje de sonar") }; return true }
    func callo(_ t: Timbre) { if timbre === t { timbre = nil }; Alarma.yo.callar() }
    func ofertaTerminada(_ e: Entrante) { colaOfertas.removeAll { $0 === e || !$0.pendiente }; if entrante === e { entrante = nil; if !colaOfertas.isEmpty { let s = colaOfertas.removeFirst(); DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { if s.pendiente { self.oferta(s) } } } } }
    func recados(_ q: Persona, _ l: [Recado]) -> Bool { if decidir(q.id) == false { return false }; platicas.llegan(q, l); return true }
    func carpeta(_ q: Persona) -> Carpeta? {
        guard confianza[q.id] != nil, bloqueados[q.id] == nil else { return nil }; if carpetaCon.contains(q.id) { estadoCarpeta[q.id] = "listo"; return comun }
        if invita == nil, !rechazadas.contains(q.id) { invita = q }; return nil
    }
    func cambio(_ t: Traspaso) {
        if !traspasos.contains(where: { $0 === t }) { traspasos.append(t); if traspasos.count > 40 { traspasos.removeFirst() } }
        pulso += 1; if t.cortado { Bitacora.pon("se cortó en \(t.hecho)/\(t.total)") }; radio.callar(porBluetooth)
        if t.estado.vivo { if reloj == nil { UIApplication.shared.isIdleTimerDisabled = true; reloj = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in Task { @MainActor in self?.latir() } } } }
        else {
            let callado = t.con.id == "respaldo" || (t.modo.mudanza != nil && (t.envia || t.items[0].c != "contacto")); if t.con.tipo != "enlace", !callado { anotar(t) }; if t.modo.chat, !t.envia, t.estado == .listo { platicas.llego(t) }
            if t.con.id.count == 16, t.estado == .listo { recuerdos.conocidos.removeAll { $0.id == t.con.id }; recuerdos.conocidos.insert(t.con, at: 0); if recuerdos.conocidos.count > 60 { recuerdos.conocidos.removeLast() } }
            if let a = web.album { aportes = a.todo.count }; if let s = ultimaRed, t.envia, !hayVivos { Puente.salir(s); ultimaRed = nil }
            if t.modo.borra > 0, !t.envia, t.estado == .listo, pagina != 0 { aviso = "Te espera en Compartir. Ábrelo cuando estés listo" }
            if callado || (t.modo.chat && !t.envia) { } else if t.estado == .listo { UINotificationFeedbackGenerator().notificationOccurred(.success); if !t.envia { Sonidos.llego(); Vuelos.yo.llegar(String(t.con.id.prefix(12)), t); if UIApplication.shared.applicationState != .active { notificar("Llegó de \(t.con.nombre)", t.modo.borra > 0 ? "Se borra solo después de verlo" : resumen(t.quedan)) }; if t.modo.borra == 0, !t.aparte, t.items.count == 1, ["texto", "enlace"].contains(t.items[0].c), p.object(forKey: "copiar") as? Bool ?? true { UIPasteboard.general.string = t.items[0].v } } }
            else { UINotificationFeedbackGenerator().notificationOccurred(.warning) }
        }
    }
    private func latir() { pulso += 1; if pulso % 10 == 0 { Avance.yo.poner(traspasos) }; if !hayVivos { Avance.yo.poner(traspasos); Despierto.yo.poner(false); reloj?.invalidate(); reloj = nil; UIApplication.shared.isIdleTimerDisabled = webAbierta; if UIApplication.shared.applicationState == .background { dormir(); if fondo != .invalid { UIApplication.shared.endBackgroundTask(fondo); fondo = .invalid } } } }
    func notificar(_ t: String, _ b: String) { let c = UNMutableNotificationContent(); c.title = t; c.body = b; c.sound = .default; UNUserNotificationCenter.current().add(.init(identifier: UUID().uuidString, content: c, trigger: nil)) }

    func abrirAlbum(_ n: String) { abrirWeb(); let t = n.trimmingCharacters(in: .whitespaces); web.album = Web.Album(t.isEmpty ? "Álbum" : String(t.prefix(40))); aportes = 0 }
    func abrirWeb() { if webAbierta { cerrarWeb() }; webOculta = false; web.abrir(); web.ofrece = bandeja; webAbierta = true; UIApplication.shared.isIdleTimerDisabled = true }
    func cerrarWeb() { web.cerrar(); webAbierta = false; UIApplication.shared.isIdleTimerDisabled = hayVivos }

    // MARK: Historial

    private static var archivo: URL { Guardado.interno.appendingPathComponent("historial.json") }
    private static func leerHistorial() -> [Registro] { (try? JSONDecoder().decode([Registro].self, from: Data(contentsOf: archivo))) ?? [] }
    private func anotar(_ t: Traspaso) {
        historial.removeAll { $0.id == t.id }; let v = Array(t.items.indices.filter { !t.omitidos.contains($0) }.prefix(200)); var lu: [Int: String] = [:]; for (n, i) in v.enumerated() { lu[n] = t.lugares[i] }
        // De lo que se borra solo no queda ni el texto ni el nombre
        let it = v.map { i -> Item in var x = t.items[i]; if t.modo.borra > 0 { x.n = x.c == "foto" ? "Foto que se borra sola" : x.c == "video" ? "Video que se borra solo" : "Texto que se borra solo"; if x.enOferta { x.v = x.n } }; return x }
        let o = origenes.removeValue(forKey: t.x).map { q in v.compactMap { q.indices.contains($0) ? q[$0] : nil } }
        historial.insert(Registro(x: t.x, envia: t.envia, con: t.con.nombre, tipo: t.con.tipo, items: it, lugares: lu, cuando: Date(), estado: t.estado, quien: t.con.id, origen: o, borra: t.modo.borra > 0 ? true : nil), at: 0); if historial.count > 300 { historial.removeLast(historial.count - 300) }; guardarHistorial() }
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
    func terminar(_ de: String, _ i: Item, _ x: String, _ n: Int) async throws -> String { try await terminar(de, i, x, n, dejar: false) }
    /// Con [dejar], la foto se queda también en Archivos: el álbum la sigue ofreciendo a los demás.
    func terminar(_ de: String, _ i: Item, _ x: String, _ n: Int, dejar: Bool) async throws -> String {
        let fm = FileManager.default, origen = media(de, i); if !fm.fileExists(atPath: origen.path) { fm.createFile(atPath: origen.path, contents: nil) }
        var d = Guardado.visible.appendingPathComponent(i.n); try fm.createDirectory(at: d.deletingLastPathComponent(), withIntermediateDirectories: true)
        let base = d.deletingPathExtension().path, e = d.pathExtension; var k = 1
        while fm.fileExists(atPath: d.path) { d = URL(fileURLWithPath: base + " (\(k))" + (e.isEmpty ? "" : "." + e)); k += 1 }
        try fm.moveItem(at: origen, to: d)
        guard i.c == "foto" || i.c == "video", !i.n.contains("/") else { return ruta(d) }
        await Miniaturas.guardar(d, i.c, x, n)
        guard UserDefaults.standard.object(forKey: "fotos") as? Bool ?? true, await permiso() else { return ruta(d) }
        do { try await PHPhotoLibrary.shared().performChanges { let o = PHAssetResourceCreationOptions(); o.shouldMoveFile = !dejar; o.originalFilename = i.corto; let q = PHAssetCreationRequest.forAsset(); if i.d > 0 { q.creationDate = Date(timeIntervalSince1970: Double(i.d) / 1000) }; q.addResource(with: i.c == "foto" ? .photo : .video, fileURL: d, options: o) }; return dejar ? ruta(d) : "fotos:" } catch { return ruta(d) }
    }
    private func ruta(_ u: URL) -> String { "doc:" + u.path.replacingOccurrences(of: Guardado.visible.path + "/", with: "") }
    static func url(_ l: String?) -> URL? { guard let l = l, l.hasPrefix("doc:") else { return nil }; let u = visible.appendingPathComponent(String(l.dropFirst(4))); return FileManager.default.fileExists(atPath: u.path) ? u : nil }
    private func permiso() async -> Bool { let s = await PHPhotoLibrary.requestAuthorization(for: .addOnly); return s == .authorized || s == .limited }
    /// Lo que ya llegó de cada teléfono en una mudanza. Se agrega un renglón por cosa, sin reescribir todo.
    private let candado = NSLock(); private var ya: [String: String]?; private var lista: URL { Guardado.interno.appendingPathComponent("tengo.txt") }
    private func clave(_ de: String, _ i: Item) -> String { sha(Data("\(de)|\(i.n)|\(i.s)|\(i.d)".utf8)).prefix(10).hex }
    private func cargar() { if ya != nil { return }; var m: [String: String] = [:]; for r in ((try? String(contentsOf: lista, encoding: .utf8)) ?? "").split(separator: "\n") { let q = r.split(separator: "\t", maxSplits: 1); if q.count == 2 { m[String(q[0])] = String(q[1]) } }; ya = m }
    func yaTengo(_ de: String, _ i: Item) -> String? { candado.lock(); defer { candado.unlock() }; cargar(); return ya![clave(de, i)] }
    func anotar(_ de: String, _ i: Item, _ l: String) { candado.lock(); defer { candado.unlock() }; cargar(); let k = clave(de, i); ya![k] = l; let d = Data("\(k)\t\(l)\n".utf8); if let h = try? FileHandle(forWritingTo: lista) { _ = try? h.seekToEnd(); try? h.write(contentsOf: d); try? h.close() } else { try? d.write(to: lista) } }
    func libre() -> Int64 { (try? Guardado.visible.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]).volumeAvailableCapacityForImportantUsage) ?? 0 }
}

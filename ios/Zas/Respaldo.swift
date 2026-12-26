import Contacts
import Photos
import SwiftUI
import UniformTypeIdentifiers

/// Las fotos y videos del iPhone. Se sacan de a una, hasta el momento de mandarlas, para no llenar el teléfono.
enum Galeria {
    static func permiso() async -> Bool { let s = await PHPhotoLibrary.requestAuthorization(for: .readWrite); return s == .authorized }
    static var puede: Bool { PHPhotoLibrary.authorizationStatus(for: .readWrite) == .authorized }
    /// De la más vieja a la más nueva, tomadas después de [d].
    static func desde(_ d: Date?, _ tope: Int = 0) -> [PHAsset] {
        let o = PHFetchOptions(); o.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: true)]; o.fetchLimit = tope; if let x = d { o.predicate = NSPredicate(format: "creationDate > %@", x as NSDate) }
        var l: [PHAsset] = []; PHAsset.fetchAssets(with: o).enumerateObjects { a, _, _ in if a.mediaType == .image || a.mediaType == .video { l.append(a) } }; return l
    }
    static func fuente(_ a: PHAsset) -> Fuente? {
        let r = PHAssetResource.assetResources(for: a), video = a.mediaType == .video
        // Si la editaste, se va como la ves; si no, el original
        guard let x = r.first(where: { $0.type == (video ? .fullSizeVideo : .fullSizePhoto) }) ?? r.first(where: { $0.type == (video ? .video : .photo) }) else { return nil }
        let nombre = r.first { $0.type == (video ? .video : .photo) }?.originalFilename ?? x.originalFilename, e = (x.originalFilename as NSString).pathExtension, n = Item.limpiar(((nombre as NSString).deletingPathExtension).replacingOccurrences(of: "/", with: " ") + (e.isEmpty ? "" : "." + e))
        let s = (x.value(forKey: "fileSize") as? NSNumber)?.int64Value ?? 0; if s <= 0 { return nil }
        let m = UTType(x.uniformTypeIdentifier)?.preferredMIMEType ?? (video ? "video/quicktime" : "image/jpeg")
        return Fuente(item: Item(n: n, s: s, m: m, d: Int64((a.creationDate?.timeIntervalSince1970 ?? 0) * 1000), c: video ? "video" : "foto"), pedir: {
            let d = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + (e.isEmpty ? "" : "." + e)), o = PHAssetResourceRequestOptions(); o.isNetworkAccessAllowed = true
            do { try await PHAssetResourceManager.default().writeData(for: x, toFile: d, options: o); return d } catch { try? FileManager.default.removeItem(at: d); throw error } })
    }
    /// Todos los contactos en un solo archivo, que cualquier teléfono sabe abrir.
    static func contactos() async -> Fuente? {
        let c = CNContactStore(); guard (try? await c.requestAccess(for: .contacts)) == true else { return nil }
        return await Task.detached { () -> Fuente? in var l: [CNContact] = []; try? c.enumerateContacts(with: CNContactFetchRequest(keysToFetch: [CNContactVCardSerialization.descriptorForRequiredKeys()])) { x, _ in l.append(x) }
            guard !l.isEmpty, let d = try? CNContactVCardSerialization.data(with: l) else { return nil }; let u = Elegir.cache("Contactos.vcf"); try? d.write(to: u); return Fuente.archivo(u, clase: "contacto") }.value
    }
}

/// Guarda las fotos nuevas en Nimbo mientras Zas está abierta. iOS no deja que una app instalada así lo haga cerrada.
@MainActor final class Respaldo: ObservableObject {
    static let yo = Respaldo(); private let p = UserDefaults.standard
    @Published var prendido: Bool { didSet { p.set(prendido, forKey: "respaldo") } }
    @Published private(set) var va = false
    @Published private(set) var error: String?
    @Published private(set) var total: Int { didSet { p.set(total, forKey: "respaldoTotal") } }
    @Published private(set) var ultima: Date? { didSet { p.set(ultima, forKey: "respaldoUltima") } }
    private var probado = Date.distantPast
    private init() { prendido = p.bool(forKey: "respaldo"); total = p.integer(forKey: "respaldoTotal"); ultima = p.object(forKey: "respaldoUltima") as? Date }
    func encender(todas: Bool) { if todas { p.removeObject(forKey: "respaldoDesde") } else if p.object(forKey: "respaldoDesde") == nil { p.set(Date(), forKey: "respaldoDesde") }; prendido = true; error = nil; probado = .distantPast; quiza() }
    func quiza() {
        guard prendido, !va, Zas.yo.equipos["nimbo"] != nil, Date().timeIntervalSince(probado) > 60, let n = Zas.yo.recuerdos.nimbo else { return }; probado = Date(); guard Galeria.puede else { error = "Falta permitir todas las fotos en Ajustes"; return }; va = true
        Task { await correr(n); va = false }
    }
    private func correr(_ n: Nimbo) async {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM"; let raiz = "Respaldo de " + Item.limpiar(Zas.yo.nombre.replacingOccurrences(of: "/", with: " "))
        while prendido {
            let d = p.object(forKey: "respaldoDesde") as? Date
            let l = await Task.detached { Galeria.desde(d, 40).map { a -> (Date, Fuente?) in let q = a.creationDate ?? Date(timeIntervalSince1970: 0); guard let x = Galeria.fuente(a) else { return (q, nil) }; var i = x.item; i.n = f.string(from: q) + "/" + i.n; return (q, Fuente(item: i, pedir: x.pedir)) } }.value
            guard let fin = l.last?.0 else { error = nil; ultima = Date(); return }
            let s = l.filter { $0.1 != nil }.map { ($0.0, $0.1!) }; if s.isEmpty { p.set(fin, forKey: "respaldoDesde"); continue }
            let t = Zas.yo.nodo.encargo(Persona(id: "respaldo", nombre: n.nombre, tipo: "nube"), s.map(\.1.item)) { t in try await n.subir(s.map(\.1), t, raiz: raiz, saltar: true) { i in await MainActor.run { self.total += 1; self.p.set(s[i].0, forKey: "respaldoDesde") } } }
            while t.estado.vivo { try? await Task.sleep(nanoseconds: 300_000_000); if !prendido { Zas.yo.nodo.cancelar(t) } }
            if t.estado != .listo { error = t.estado == .cancelado ? nil : t.error; return }; p.set(fin, forKey: "respaldoDesde")
        }
    }
}

/// Pasar todo a un teléfono nuevo. Va por partes; el otro recuerda lo que ya tiene, así que se puede cortar y seguir otro día.
@MainActor final class Mudanza: ObservableObject {
    static let yo = Mudanza(); struct Plan: Codable { var mu: String, id: String, nombre: String, tipo: String, fotos: Bool, contactos: Bool }
    @Published private(set) var plan: Plan?
    @Published private(set) var va = false
    @Published private(set) var parada: String?
    @Published private(set) var termino = false
    @Published private(set) var total: Int64 = 0
    @Published private(set) var cosas = 0
    private var base: Int64 = 0, actual: Traspaso?, alto = false, corre = 0; private let p = UserDefaults.standard
    var hecho: Int64 { base + (actual?.hecho ?? 0) }
    var velocidad: Int64 { actual?.velocidad ?? 0 }
    private init() { if let d = p.data(forKey: "mudanza"), let x = try? JSONDecoder().decode(Plan.self, from: d) { plan = x; parada = "Se quedó a medias" } }
    private func guardar() { if let x = plan { p.set(try? JSONEncoder().encode(x), forKey: "mudanza") } else { p.removeObject(forKey: "mudanza") } }
    func empezar(_ e: Equipo, fotos: Bool, contactos: Bool) { plan = Plan(mu: azar(8).hex, id: e.id, nombre: e.nombre, tipo: e.tipo, fotos: fotos, contactos: contactos); guardar(); seguir() }
    func parar() { alto = true; if let t = actual { Zas.yo.nodo.cancelar(t) } }
    func olvidar() { parar(); corre += 1; plan = nil; parada = nil; termino = false; guardar() }
    func seguir() {
        guard let x = plan, !va else { return }; va = true; parada = nil; termino = false; alto = false; base = 0; total = 0; cosas = 0; corre += 1; let yo = corre
        Task { let falla = await correr(x); va = false; actual = nil; guard yo == corre else { return }; if let f = falla { parada = f } else { termino = true; plan = nil; guardar() }
            if UIApplication.shared.applicationState != .active { Zas.yo.notificar(falla == nil ? "Listo, todo pasó a \(x.nombre)" : "La mudanza se detuvo", falla ?? "\(cosas) cosas") } }
    }
    private func correr(_ x: Plan) async -> String? {
        var lotes: [[Fuente]] = []; if x.contactos, let c = await Galeria.contactos() { lotes.append([c]) }
        if x.fotos { let l = await Task.detached { () -> [[Fuente]] in let q = Array(Galeria.desde(nil).reversed()).compactMap(Galeria.fuente); return stride(from: 0, to: q.count, by: 150).map { Array(q[$0..<min($0 + 150, q.count)]) } }.value; lotes += l }
        if lotes.isEmpty { return "No se encontró nada que pasar" }
        total = lotes.reduce(0) { $0 + $1.reduce(0) { $0 + $1.item.s } }; cosas = lotes.reduce(0) { $0 + $1.count }
        for l in lotes {
            var vez = 0
            while true {
                if alto { return "Lo pausaste" }; var e: Equipo?; for _ in 0..<40 { e = Zas.yo.equipos[String(x.id.prefix(12))]; if e != nil || alto { break }; try? await Task.sleep(nanoseconds: 500_000_000) }
                guard let q = e else { return "\(x.nombre) ya no está cerca. Abre Zas en los dos y sigue" }
                let t: Traspaso = await withCheckedContinuation { k in Zas.yo.enviar(q, l, Modo(mudanza: x.mu), { k.resume(returning: $0) }, alEmpezar: { self.actual = $0 }) }
                if t.estado == .listo { break }; if t.estado == .rechazado { return t.error }; if t.estado == .cancelado { return alto ? "Lo pausaste" : t.error }
                vez += 1; if vez > 6 { return t.error ?? "Se cortó la conexión" }; try? await Task.sleep(nanoseconds: UInt64(vez) * 3_000_000_000)
            }
            actual = nil; base += l.reduce(0) { $0 + $1.item.s }
        }
        return nil
    }
}

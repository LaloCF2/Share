import CryptoKit
import ImageIO
import Photos
import SwiftUI
import UniformTypeIdentifiers

// MARK: Mensajes a distancia

/// Lo que no se puede entregar de cerca se deja cifrado en el buzón; el otro lo recoge cuando agarra internet y contesta que ya lo tiene.
@MainActor final class Lejos {
    static let yo = Lejos()
    private let p = UserDefaults.standard
    private var cuando: [String: Date] = [:], leyendo = false, ultima = Date.distantPast
    private var buzon: Buzon { Buzon(yo: Zas.yo.nodo.yo) }
    static var prendido: Bool { UserDefaults.standard.object(forKey: "lejos") as? Bool ?? true }

    /// De cada quien se guarda la identidad con la que saludó en persona: sin ella no se le puede cifrar nada.
    func guardarLlave(_ id: String, _ k: Data) { if p.data(forKey: "k:" + id) != k { p.set(k, forKey: "k:" + id) } }
    func llave(_ id: String) -> Data? { p.data(forKey: "k:" + id) }
    func puede(_ id: String) -> Bool { Lejos.prendido && llave(id) != nil }

    /// Deja en el buzón lo pendiente. Se vuelve a dejar cada 11 horas: el buzón lo olvida a las 12.
    func dejar(_ id: String) {
        guard Lejos.prendido, let k = llave(id), let q = Zas.yo.platicas.todas[id] else { return }
        let l = q.l.filter { m in m.mio && m.item == nil && (m.estado == 0 || m.estado == 4) && Date().timeIntervalSince(cuando[m.x] ?? (p.object(forKey: "d:" + m.x) as? Date ?? .distantPast)) > 11 * 3600 && (m.texto?.utf8.count ?? 0) <= Buzon.tope }.prefix(10)
        if l.isEmpty { return }
        for m in l { cuando[m.x] = Date() }
        let b = buzon, nombre = String(Zas.nombreActual().prefix(40))
        Task {
            for m in l {
                do {
                    try await b.mandar(k, ["t": "m", "x": m.x, "v": m.texto ?? "", "d": Int64(m.cuando.timeIntervalSince1970 * 1000), "n": nombre])
                    p.set(Date(), forKey: "d:" + m.x); Zas.yo.platicas.esperaEnBuzon(id, m.x)
                } catch { cuando[m.x] = nil; Bitacora.pon("buzón: \(error.localizedDescription)") }
            }
        }
    }
    func revisar(_ ya: Bool = false) {
        guard Lejos.prendido, !leyendo, ya || Date().timeIntervalSince(ultima) > 180 else { return }
        let z = Zas.yo
        let ids = Set(z.platicas.todas.keys).union(z.confianza.keys).filter { z.bloqueados[$0] == nil }
        let contactos = ids.compactMap { llave($0) }
        if contactos.isEmpty { return }
        leyendo = true; ultima = Date()
        for id in z.platicas.todas.keys { dejar(id) }
        let b = buzon, desde = Int64(p.integer(forKey: "lejosDesde"))
        Task {
            defer { leyendo = false }
            do {
                let (l, hasta) = try await b.leer(contactos, desde: desde)
                var acuses: [String: [String]] = [:]
                for (id, o) in l {
                    if o.s("t") == "m", let x = o.s("x"), let v = o.s("v") {
                        let nombre = z.platicas.todas[id]?.nombre ?? z.confianza[id] ?? String((o.s("n") ?? "Alguien").prefix(40))
                        z.platicas.llegan(Persona(id: id, nombre: nombre, tipo: z.platicas.todas[id]?.tipo ?? "otro"), [Recado(x: String(x.prefix(40)), texto: String(v.prefix(4000)), cuando: o.n("d"))])
                        acuses[id, default: []].append(String(x.prefix(40)))
                    } else if o.s("t") == "a" { z.platicas.entregados(id, Set(o["x"] as? [String] ?? [])) }
                }
                for (id, xs) in acuses { if let k = llave(id) { try? await b.mandar(k, ["t": "a", "x": Array(xs.prefix(50))]) } }
                p.set(Int(hasta), forKey: "lejosDesde")
            } catch { Bitacora.pon("buzón: \(error.localizedDescription)") }
        }
    }
}

// MARK: Fotos ligeras

enum Ligeras {
    /// Una copia más chica de la foto, o la misma si no vale la pena.
    static func achicar(_ f: Fuente) -> Fuente {
        guard f.item.c == "foto", f.item.s > 700_000, !f.item.n.lowercased().hasSuffix(".gif"), let u = f.url else { return f }
        let a = u.startAccessingSecurityScopedResource(); defer { if a { u.stopAccessingSecurityScopedResource() } }
        guard let s = CGImageSourceCreateWithURL(u as CFURL, nil),
              let c = CGImageSourceCreateThumbnailAtIndex(s, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: 2048] as CFDictionary),
              let d = UIImage(cgImage: c).jpegData(compressionQuality: 0.82), Int64(d.count) < f.item.s * 8 / 10 else { return f }
        let base = (f.item.corto as NSString).deletingPathExtension
        let q = Elegir.cache(base + ".jpg")
        guard (try? d.write(to: q)) != nil else { return f }
        let n = (f.item.n as NSString).deletingPathExtension + ".jpg"
        return Fuente.archivo(q, clase: "foto", nombre: n) ?? f
    }
}

// MARK: Lo último

struct Reciente: Identifiable { let id: String, titulo: String, video: Bool, asset: PHAsset, mini: UIImage? }

/// Lo último que entró a Fotos, listo para mandarse de un toque.
@MainActor final class Recientes: ObservableObject {
    static let yo = Recientes()
    @Published var l: [Reciente] = []
    var hayPermiso: Bool { let s = PHPhotoLibrary.authorizationStatus(for: .readWrite); return s == .authorized || s == .limited }
    func pedir() { Task { if await Galeria.permiso() { buscar() } else { let s = PHPhotoLibrary.authorizationStatus(for: .readWrite); if s == .limited { buscar() } else { Zas.yo.aviso = "Sin ese permiso usa el botón Fotos" } } } }
    func buscar() {
        guard hayPermiso else { return }
        Task {
            let r = await Task.detached { () -> [(String, Bool, PHAsset)] in
                func ultimo(_ tipo: PHAssetMediaType, _ filtro: NSPredicate?) -> PHAsset? {
                    let o = PHFetchOptions(); o.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: false)]; o.fetchLimit = 1; o.predicate = filtro
                    return PHAsset.fetchAssets(with: tipo, options: o).firstObject
                }
                let captura = PHAssetMediaSubtype.photoScreenshot.rawValue
                var x: [(String, Bool, PHAsset)] = []
                if let a = ultimo(.image, NSPredicate(format: "(mediaSubtypes & %d) != 0", captura)) { x.append(("Última captura", false, a)) }
                if let a = ultimo(.image, NSPredicate(format: "(mediaSubtypes & %d) == 0", captura)) { x.append(("Última foto", false, a)) }
                if let a = ultimo(.video, nil) { x.append(("Último video", true, a)) }
                return x
            }.value
            var lista: [Reciente] = []
            for (t, v, a) in r { lista.append(Reciente(id: a.localIdentifier + t, titulo: t, video: v, asset: a, mini: await Recientes.mini(a))) }
            l = lista
        }
    }
    private static func mini(_ a: PHAsset) async -> UIImage? {
        await withCheckedContinuation { k in
            let o = PHImageRequestOptions(); o.isSynchronous = true; o.deliveryMode = .fastFormat; o.isNetworkAccessAllowed = false
            DispatchQueue.global().async { var r: UIImage?; PHImageManager.default().requestImage(for: a, targetSize: CGSize(width: 120, height: 120), contentMode: .aspectFill, options: o) { i, _ in r = i }; k.resume(returning: r) }
        }
    }
    /// El archivo original del elemento, en una copia propia.
    func traer(_ r: Reciente) async -> Fuente? {
        let todos = PHAssetResource.assetResources(for: r.asset)
        guard let x = todos.first(where: { $0.type == (r.video ? .video : .photo) }) ?? todos.first else { return nil }
        let u = Elegir.cache(x.originalFilename)
        let o = PHAssetResourceRequestOptions(); o.isNetworkAccessAllowed = true
        let bien: Bool = await withCheckedContinuation { k in PHAssetResourceManager.default().writeData(for: x, toFile: u, options: o) { e in k.resume(returning: e == nil) } }
        guard bien, let f = Fuente.archivo(u, clase: r.video ? "video" : "foto") else { return nil }
        Liberar.yo.anotar(u, r.asset.localIdentifier)
        return f
    }
}

struct LoUltimo: View {
    let elegido: ([Fuente]) -> Void
    @ObservedObject private var r = Recientes.yo
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                if !r.hayPermiso { pastilla("Lo último que tomaste", nil) { r.pedir() } }
                else { ForEach(r.l) { x in pastilla(x.titulo, x.mini) { Task { if let f = await r.traer(x) { elegido([f]) } else { Zas.yo.aviso = "No se pudo leer" } } } } }
            }
        }.onAppear { r.buscar() }
    }
    private func pastilla(_ t: String, _ i: UIImage?, _ f: @escaping () -> Void) -> some View {
        Button(action: f) {
            HStack(spacing: 8) {
                Group { if let i = i { Image(uiImage: i).resizable().scaledToFill() } else { Image(systemName: "bolt.fill").foregroundStyle(Color.jamaica) } }.frame(width: 34, height: 34).clipShape(Circle())
                Text(t).font(.subheadline.weight(.medium)).foregroundStyle(.primary)
            }.padding(.leading, 6).padding(.trailing, 14).padding(.vertical, 6).background(Color(.tertiarySystemFill), in: Capsule())
        }.buttonStyle(Hundir())
    }
}

// MARK: Mandar y liberar

/// Borrar del iPhone lo que ya llegó completo al otro. Siempre pregunta antes.
@MainActor final class Liberar: ObservableObject {
    static let yo = Liberar()
    struct Pide: Identifiable { let id = UUID(); let nombre: String, cosas: [Fuente] }
    @Published var pide: Pide?
    /// De qué elemento de Fotos salió cada copia que se preparó para mandar.
    private var deFotos: [String: String] = [:]
    func anotar(_ u: URL, _ id: String) { deFotos[u.path] = id }

    func borrar(_ cosas: [Fuente]) {
        var fotos: [String] = [], borradas = 0, no = 0
        for f in cosas {
            guard let u = f.url else { continue }
            if let id = deFotos[u.path] { fotos.append(id); continue }
            // Las copias que Zas hizo para mandar no cuentan: el original sigue en su lugar
            if u.path.hasPrefix(Origen.raiz.path) || u.path.hasPrefix(FileManager.default.temporaryDirectory.path) { no += 1; continue }
            let s = f.raiz ?? u, a = s.startAccessingSecurityScopedResource(); defer { if a { s.stopAccessingSecurityScopedResource() } }
            if (try? FileManager.default.removeItem(at: u)) != nil { borradas += 1 } else { no += 1 }
        }
        let listas = borradas, faltan = no
        Task {
            var bien = listas, mal = faltan
            if !fotos.isEmpty {
                _ = await Galeria.permiso()
                let a = PHAsset.fetchAssets(withLocalIdentifiers: fotos, options: nil)
                if a.count > 0, (try? await PHPhotoLibrary.shared().performChanges { PHAssetChangeRequest.deleteAssets(a) }) != nil { bien += a.count } else { mal += fotos.count }
            }
            if mal > 0 { Zas.yo.aviso = mal == 1 ? "Una cosa no se pudo borrar desde aquí" : "\(mal) cosas no se pudieron borrar desde aquí" } else if bien > 0 { Zas.yo.aviso = "Listo, se borró de este iPhone" }
        }
    }
}

// MARK: Lista compartida

@MainActor final class ListaZas: ObservableObject {
    static let yo = ListaZas()
    @Published var n = 0
    let lista = ListaComun(Guardado.interno.appendingPathComponent("lista.json"))
    private var cuando: [String: Date] = [:], va: Set<String> = []
    private init() { lista.alCambiar = { Task { @MainActor in ListaZas.yo.n += 1 } } }
    func cambiada() { n += 1; cuando = [:]; sincronizar() }
    func sincronizar() {
        if lista.mapa().isEmpty && n == 0 { return }
        let z = Zas.yo
        for e in z.equipos.values where z.confianza[e.id] != nil && e.tipo != "nube" && Date().timeIntervalSince(cuando[e.id] ?? .distantPast) > 120 && !va.contains(e.id) {
            va.insert(e.id); cuando[e.id] = Date()
            Task { do { _ = try await z.nodo.emparejarLista(try await z.canal(e), lista) } catch { Bitacora.pon("lista con \(e.nombre): \(error.localizedDescription)") }; va.remove(e.id) }
        }
    }
}

import Foundation
import UniformTypeIdentifiers

struct Item: Codable, Equatable {
    var n: String, s: Int64, m: String, d: Int64, c: String, v: String?
    static let clases: Set = ["foto", "video", "archivo", "app", "contacto", "texto", "enlace", "lugar", "wifi"]
    var enOferta: Bool { ["texto", "enlace", "lugar", "wifi"].contains(c) }
    var corto: String { n.split(separator: "/").last.map(String.init) ?? n }
    var mapa: Obj { var o: Obj = ["n": n, "s": s, "m": m, "d": d, "c": c]; if let v = v { o["v"] = v }; return o }

    init(n: String, s: Int64 = 0, m: String = "", d: Int64 = 0, c: String, v: String? = nil) { self.n = n; self.s = s; self.m = m; self.d = d; self.c = c; self.v = v }
    init(_ o: Obj) {
        let k = o.s("c") ?? ""; c = Item.clases.contains(k) ? k : "archivo"; n = Item.limpiar(o.s("n") ?? "archivo"); s = max(0, o.n("s")); m = String((o.s("m") ?? "").prefix(120)); d = o.n("d"); v = o.s("v")
        if enOferta { s = 0 } else { v = nil }
    }
    /// Un nombre que llega de afuera nunca puede salirse de la carpeta de recibidos.
    static func limpiar(_ n: String) -> String {
        let p = n.split(whereSeparator: { $0 == "/" || $0 == "\\" }).map { x -> String in
            var t = String(String.UnicodeScalarView(x.unicodeScalars.filter { $0.value >= 32 && $0.value != 127 && !":*?\"<>|".unicodeScalars.contains($0) })).trimmingCharacters(in: .whitespaces)
            while t.hasSuffix(".") { t.removeLast() }
            if t.count > 120 { let e = (t as NSString).pathExtension.prefix(12); t = String(t.prefix(100)) + (e.isEmpty ? "" : "." + e) }
            return t.hasPrefix(".") ? "_" + t.dropFirst() : t
        }.filter { !$0.isEmpty && $0 != "_" && $0 != "_." }
        return p.isEmpty ? "archivo" : p.suffix(12).joined(separator: "/")
    }
}

struct Persona: Codable, Equatable, Identifiable { var id: String, nombre: String, tipo: String }

/// Lo especial de un envío. [borra]: segundos que se puede ver antes de borrarse solo. [chat]: va en la plática. [mudanza]: a qué cambio de teléfono pertenece.
struct Modo { var borra = 0, chat = false, mudanza: String? = nil }
/// Un mensaje de la plática.
struct Recado { let x: String, texto: String, cuando: Int64 }

enum Estado: String, Codable { case conectando, esperando, pasando, listo, rechazado, cancelado, error
    var vivo: Bool { self == .conectando || self == .esperando || self == .pasando } }

/// Algo listo para mandarse.
struct Fuente: Identifiable {
    let id = UUID(); let item: Item; var url: URL? = nil
    static func texto(_ t: String) -> Fuente {
        let v = t.trimmingCharacters(in: .whitespacesAndNewlines)
        let web = v.range(of: "^(?i)https?://\\S+$", options: .regularExpression) != nil, corto = v.range(of: "^(?i)(www\\.)?[a-z0-9-]+(\\.[a-z0-9-]+)*\\.(com|mx|org|net|io|gg|tv|app|dev)(/\\S*)?$", options: .regularExpression) != nil
        return Fuente(item: Item(n: String(v.prefix(60)).replacingOccurrences(of: "\n", with: " "), m: "text/plain", c: web || corto ? "enlace" : "texto", v: corto && !web ? "https://" + v : v))
    }
    static func archivo(_ u: URL, clase: String? = nil, nombre: String? = nil) -> Fuente? {
        let a = u.startAccessingSecurityScopedResource(); defer { if a { u.stopAccessingSecurityScopedResource() } }
        guard let r = try? u.resourceValues(forKeys: [.fileSizeKey, .contentModificationDateKey, .contentTypeKey, .isRegularFileKey]), r.isRegularFile == true else { return nil }
        let t = r.contentType, k = clase ?? (t?.conforms(to: .image) == true ? "foto" : t?.conforms(to: .audiovisualContent) == true && t?.conforms(to: .audio) != true ? "video" : t?.conforms(to: .vCard) == true ? "contacto" : "archivo")
        return Fuente(item: Item(n: Item.limpiar(nombre ?? u.lastPathComponent), s: Int64(r.fileSize ?? 0), m: t?.preferredMIMEType ?? "application/octet-stream", d: Int64((r.contentModificationDate?.timeIntervalSince1970 ?? 0) * 1000), c: k), url: u)
    }
    /// Una carpeta viaja archivo por archivo, con su mismo orden.
    static func carpeta(_ u: URL) -> [Fuente] {
        let a = u.startAccessingSecurityScopedResource(); defer { if a { u.stopAccessingSecurityScopedResource() } }
        guard let e = FileManager.default.enumerator(at: u, includingPropertiesForKeys: [.isRegularFileKey], options: [.skipsHiddenFiles]) else { return [] }
        let base = u.standardizedFileURL.path; var r: [Fuente] = []
        for case let f as URL in e where r.count < 5000 {
            let p = f.standardizedFileURL.path; let rel = p.hasPrefix(base) ? String(p.dropFirst(base.count)) : "/" + f.lastPathComponent
            if var x = Fuente.archivo(f, clase: "archivo", nombre: u.lastPathComponent + rel) { x.raiz = u; r.append(x) }
        }
        return r
    }
    /// La carpeta de la que cuelga: el permiso para leer lo da ella, no cada archivo.
    var raiz: URL? = nil
    /// Para lo que se saca hasta el momento de mandarlo (una foto de la biblioteca). El archivo que da se borra al terminar.
    var pedir: (() async throws -> URL)? = nil
}

final class Traspaso: ObservableObject, Identifiable, @unchecked Sendable {
    let x: String, envia: Bool, mini: String?, modo: Modo
    /// Cambian solo si se recorta un zip o se manda una foto más ligera.
    private(set) var items: [Item], total: Int64
    var id: String { x + (envia ? "e" : "r") }
    // Estos los cambia solo el hilo principal
    @Published var con: Persona
    @Published var estado = Estado.conectando
    @Published var error: String?
    @Published var pin: String?
    @Published var lugares: [Int: String] = [:]
    var inicio: Date?, fin: Date?
    // Estos cambian mil veces por segundo: las pantallas los leen cada décima
    var hecho: Int64 = 0, velocidad: Int64 = 0, cancelado = false
    /// Cualquiera de los dos puede pausar; sigue cuando los dos quieren.
    var pausaMia = false, pausaOtro = false, encargo = false
    /// Por dónde va ("wifi", "directa" o "bluetooth") y si se está volviendo a conectar solo.
    var via = "", cortado = false, mejorando = false, enUso = false, cambiando = false
    /// Iba por Bluetooth y se cortó: se vuelve directo a él, sin gastar tiempo buscando otra vez por el Wi-Fi.
    var aBluetooth = false
    /// Lo que quien recibe no quiso, y cuánto pesa.
    var omitidos: Set<Int> = []
    var fuera: Int64 = 0
    /// Lo que de verdad pasa, sin lo que no se quiso.
    var quedan: [Item] { omitidos.isEmpty ? items : items.enumerated().filter { !omitidos.contains($0.offset) }.map(\.element) }
    /// Se guarda aparte, con huella o cara.
    var aparte = false
    var pausado: Bool { estado == .pasando && (pausaMia || pausaOtro) }
    var quieto: Bool { pausaMia || pausaOtro }
    var sabePausar: Bool { estado == .pasando && (encargo || (canal?.version ?? 0) >= 2) }
    var canal: Canal?
    private var marcaT = Date.distantPast, marcaN: Int64 = 0

    init(x: String, envia: Bool, con: Persona, items: [Item], mini: String? = nil, modo: Modo = Modo()) { self.modo = modo; self.x = x; self.envia = envia; self.con = con; self.items = items; self.mini = mini; total = items.reduce(0) { $0 + $1.s } }
    func cambiar(_ l: [Item]) { objectWillChange.send(); items = l; total = l.reduce(0) { $0 + $1.s } }
    var fraccion: Double { estado == .listo ? 1 : total - fuera <= 0 ? 0 : min(1, max(0, Double(hecho - fuera) / Double(total - fuera))) }
    var faltan: Int64 { velocidad > 0 ? (total - hecho) / velocidad : -1 }
    func medir() {
        let t = Date(); if marcaT == .distantPast || hecho < marcaN { marcaT = t; marcaN = hecho; return }
        let dt = t.timeIntervalSince(marcaT); if dt < 0.4 { return }
        let v = Int64(Double(hecho - marcaN) / dt); velocidad = velocidad == 0 ? v : (velocidad * 6 + v * 4) / 10; marcaT = t; marcaN = hecho
    }
}

func peso(_ b: Int64) -> String {
    if b < 1000 { return "\(b) B" }; var v = Double(b), i = -1; let u = ["KB", "MB", "GB", "TB"]
    while v >= 1000 && i < 3 { v /= 1000; i += 1 }
    return (v < 10 && i > 0 ? String(format: "%.1f", v) : String(Int(v.rounded()))) + " " + u[i]
}
func cuanto(_ s: Int64) -> String { s < 0 ? "" : s < 60 ? "faltan \(s) s" : s < 3600 ? "faltan \(s / 60) min" : "faltan \(s / 3600) h \(s % 3600 / 60) min" }
func resumen(_ l: [Item]) -> String {
    guard let p = l.first else { return "Nada" }
    if l.count == 1 { switch p.c { case "texto": return "Texto"; case "enlace": return "Enlace"; case "wifi": return "Red Wi-Fi " + p.n; case "lugar": return "Ubicación"; default: return p.corto } }
    let n = ["foto": ("foto", "fotos"), "video": ("video", "videos"), "app": ("app", "apps"), "contacto": ("contacto", "contactos"), "texto": ("texto", "textos"), "enlace": ("enlace", "enlaces"), "lugar": ("ubicación", "ubicaciones"), "wifi": ("red Wi-Fi", "redes Wi-Fi"), "archivo": ("archivo", "archivos")]
    let g = Dictionary(grouping: l, by: \.c).sorted { $0.value.count != $1.value.count ? $0.value.count > $1.value.count : $0.key < $1.key }
    if g.count > 3 { return "\(l.count) cosas" }
    let t = g.map { "\($0.value.count) \($0.value.count == 1 ? n[$0.key]!.0 : n[$0.key]!.1)" }
    return t.count == 1 ? t[0] : t.dropLast().joined(separator: ", ") + " y " + t.last!
}

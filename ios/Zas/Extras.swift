import ActivityKit
import AudioToolbox
import AVFoundation
import SwiftUI

struct Pendiente: Codable, Identifiable, Equatable { struct Cosa: Codable, Equatable { var item: Item, ruta: String }; var x: String, id: String, nombre: String, tipo: String, cosas: [Cosa] }

/// Lo que se recuerda entre una vez y otra: conocidos, lo que está en espera, enlaces y Nimbo.
struct Recuerdos: Codable {
    var conocidos: [Persona] = [], espera: [Pendiente] = [], enlaces: [Enlace] = [], nimbo: Nimbo?
    /// Opcional para poder leer lo guardado por versiones anteriores.
    var vistos: [String: Visto]?
    private static var u: URL { Guardado.interno.appendingPathComponent("recuerdos.json") }
    static func espera(_ x: String) -> URL { Guardado.interno.appendingPathComponent("espera/" + x) }
    static func leer() -> Recuerdos { (try? JSONDecoder().decode(Recuerdos.self, from: Data(contentsOf: u))) ?? Recuerdos() }
    func guardar() { let r = self, u = Recuerdos.u; Recuerdos.cola.async { try? JSONEncoder().encode(r).write(to: u, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) } }
    private static let cola = DispatchQueue(label: "zas.recuerdos")
}

/// De dónde salió cada cosa que se mandó, para poder mandarla otra vez.
enum Origen {
    static let raiz: URL = { let u = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("envio"); let fm = FileManager.default; try? fm.createDirectory(at: u, withIntermediateDirectories: true)
        // Las copias de lo que se escogió se limpian a los 3 días
        for x in (try? fm.contentsOfDirectory(at: u, includingPropertiesForKeys: [.creationDateKey])) ?? [] { if let d = (try? x.resourceValues(forKeys: [.creationDateKey]))?.creationDate, Date().timeIntervalSince(d) > 3 * 86400 { try? fm.removeItem(at: x) } }; return u }()
    static func de(_ f: Fuente) -> String {
        guard let u = f.url, f.raiz == nil else { return "" }; let p = u.standardizedFileURL.path, r = raiz.standardizedFileURL.path; if p.hasPrefix(r) { return "cache:" + p.dropFirst(r.count + 1) }
        let a = u.startAccessingSecurityScopedResource(); defer { if a { u.stopAccessingSecurityScopedResource() } }; return (try? u.bookmarkData(options: .minimalBookmark)).map { "marca:" + $0.base64EncodedString() } ?? ""
    }
    static func abrir(_ i: Item, _ o: String) -> Fuente? {
        if i.enOferta { return Fuente(item: i) }; var u: URL?
        if o.hasPrefix("cache:") { u = raiz.appendingPathComponent(String(o.dropFirst(6))) } else if o.hasPrefix("marca:"), let d = Data(base64Encoded: String(o.dropFirst(6))) { var v = false; u = try? URL(resolvingBookmarkData: d, bookmarkDataIsStale: &v) }
        guard let l = u else { return nil }; let a = l.startAccessingSecurityScopedResource(); defer { if a { l.stopAccessingSecurityScopedResource() } }; guard let s = (try? l.resourceValues(forKeys: [.fileSizeKey]))?.fileSize, Int64(s) == i.s else { return nil }; return Fuente(item: i, url: l)
    }
    /// Un texto o un enlace que va a un lugar donde solo caben archivos.
    @MainActor static func comoArchivo(_ i: Item) -> Fuente { let u = Elegir.cache(["enlace": "Enlace.txt", "lugar": "Ubicación.txt", "wifi": "Wi-Fi.txt"][i.c] ?? "Texto.txt"); let w = Acciones.wifi(i); try? Data((i.c == "wifi" ? "Red: \(w.0)\nContraseña: \(w.1)" : i.v ?? "").utf8).write(to: u); return Fuente.archivo(u, clase: "archivo") ?? Fuente(item: i) }
}

enum Sonidos {
    private static func cargar(_ n: String) -> SystemSoundID { var s: SystemSoundID = 0; if let u = Bundle.main.url(forResource: n, withExtension: "wav") { AudioServicesCreateSystemSoundID(u as CFURL, &s) }; return s }
    private static let a = cargar("zas_envio"), b = cargar("zas_llego")
    private static func suena(_ s: SystemSoundID) { if UserDefaults.standard.object(forKey: "sonidos") as? Bool ?? true { AudioServicesPlaySystemSound(s) } }
    /// Respetan el botón de silencio del iPhone.
    static func envio() { suena(a) }
    static func llego() { suena(b) }
}

/// iOS congela las apps unos segundos después de salir. Mientras algo se está pasando, Zas reproduce silencio para poder terminar.
@MainActor final class Despierto {
    static let yo = Despierto(); private var p: AVAudioPlayer?; var activo: Bool { p?.isPlaying == true }
    func poner(_ si: Bool) {
        if !si { guard let q = p else { return }; q.stop(); p = nil; try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation); return }
        guard p == nil else { return }; let n = 8000 * 2, le: (Int) -> [UInt8] = { v in (0..<4).map { UInt8(v >> (8 * $0) & 255) } }
        var w = Data("RIFF".utf8); w.append(contentsOf: le(36 + n)); w.append(Data("WAVEfmt ".utf8)); w.append(contentsOf: le(16)); w.append(contentsOf: [1, 0, 1, 0]); w.append(contentsOf: le(8000)); w.append(contentsOf: le(16000)); w.append(contentsOf: [2, 0, 16, 0]); w.append(Data("data".utf8)); w.append(contentsOf: le(n)); w.append(Data(count: n))
        try? AVAudioSession.sharedInstance().setCategory(.playback, options: .mixWithOthers); try? AVAudioSession.sharedInstance().setActive(true)
        p = try? AVAudioPlayer(data: w); p?.numberOfLoops = -1; p?.play()
    }
}

/// El avance en la pantalla de bloqueo (iOS 16.1 o superior).
@MainActor final class Avance {
    static let yo = Avance(); private var viva: Any?, de = ""
    func poner(_ l: [Traspaso]) {
        guard #available(iOS 16.1, *) else { return }
        let a = viva as? Activity<AvanceDatos>
        if let t = l.last(where: { $0.estado == .pasando && $0.total > 3_000_000 }) {
            let e = AvanceDatos.ContentState(fraccion: t.fraccion, detalle: t.pausado ? "En pausa" : ["\(peso(t.hecho)) de \(peso(t.total))", cuanto(t.faltan)].filter { !$0.isEmpty }.joined(separator: ", "), fin: false)
            if let x = a, de == t.id { Task { await x.update(using: e) }; return }; if let x = a { Task { await x.end(dismissalPolicy: .immediate) } }
            de = t.id; viva = try? Activity.request(attributes: AvanceDatos(titulo: t.con.tipo == "enlace" ? "Subiendo tu enlace" : (t.envia ? "Mandando a " : "Recibiendo de ") + t.con.nombre, que: resumen(t.items), color: t.con.id), contentState: e)
        } else if let x = a { let t = l.last { $0.id == de }; let bien = t?.estado == .listo; viva = nil; Task { await x.end(using: .init(fraccion: bien ? 1 : t?.fraccion ?? 0, detalle: bien ? "Listo" : t?.error ?? "No pasó", fin: bien), dismissalPolicy: .after(Date().addingTimeInterval(20))) } }
    }
}

/// Lo que se manda vuela de la bandeja al aparato; lo que llega, del aparato a la bandeja.
@MainActor final class Vuelos: ObservableObject {
    static let yo = Vuelos(); struct Vuelo: Identifiable { let id = UUID(); let f: Fuente?, clase: String, de: CGPoint, a: CGPoint, orden: Int, mini: UIImage? }
    @Published var lista: [Vuelo] = []; var bandeja = CGPoint.zero, aparatos: [String: CGPoint] = [:]
    func lanzar(_ k: String, _ l: [Fuente]) { guard let a = aparatos[k], bandeja != .zero, lista.count < 12, !UIAccessibility.isReduceMotionEnabled else { return }; lista += l.prefix(4).enumerated().map { Vuelo(f: $1, clase: $1.item.c, de: bandeja, a: a, orden: $0, mini: nil) } }
    func llegar(_ k: String, _ t: Traspaso) { guard let d = aparatos[k], bandeja != .zero, !UIAccessibility.isReduceMotionEnabled else { return }; let m = Miniaturas.deTexto(t.mini); lista += t.items.prefix(3).enumerated().map { Vuelo(f: nil, clase: $1.c, de: d, a: bandeja, orden: $0, mini: $0 == 0 ? m : nil) } }
}
struct CapaVuelos: View {
    @ObservedObject private var v = Vuelos.yo
    var body: some View { GeometryReader { g in let o = g.frame(in: .global).origin; ZStack(alignment: .topLeading) { Color.clear; ForEach(v.lista) { x in Uno(v: x, o: o) } } }.ignoresSafeArea().allowsHitTesting(false).accessibilityHidden(true) }
    private struct Uno: View { let v: Vuelos.Vuelo, o: CGPoint; @State private var t: CGFloat = 0
        var body: some View {
            Group { if let f = v.f { Mini(f: f) } else if let m = v.mini { Image(uiImage: m).resizable().scaledToFill() } else { ZStack { Color(.secondarySystemBackground); Image(systemName: iconoClase(v.clase)).foregroundStyle(Color.jamaica) } } }
                .frame(width: 64, height: 64).clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous)).shadow(color: .black.opacity(0.18), radius: 8, y: 4)
                .modifier(Arco(t: t, de: CGPoint(x: v.de.x - o.x, y: v.de.y - o.y), a: CGPoint(x: v.a.x - o.x, y: v.a.y - o.y), giro: v.orden % 2 == 0 ? 14 : -14))
                .onAppear { let d = Double(v.orden) * 0.07; withAnimation(.timingCurve(0.45, 0, 0.2, 1, duration: 0.56).delay(d)) { t = 1 }; DispatchQueue.main.asyncAfter(deadline: .now() + d + 0.62) { Vuelos.yo.lista.removeAll { $0.id == v.id } } }
        } }
    private struct Arco: AnimatableModifier { var t: CGFloat; let de: CGPoint, a: CGPoint, giro: Double; var animatableData: CGFloat { get { t } set { t = newValue } }
        func body(content: Content) -> some View { let s = sin(.pi * t); return content.rotationEffect(.degrees(giro * Double(s))).scaleEffect(1 - 0.62 * t).opacity(t > 0.85 ? Double((1 - t) / 0.15) : 1).position(x: de.x + (a.x - de.x) * t, y: de.y + (a.y - de.y) * t - 90 * s) } }
}
extension View { func anota(_ f: @escaping (CGPoint) -> Void) -> some View { background(GeometryReader { g in let r = g.frame(in: .global); Color.clear.onAppear { f(CGPoint(x: r.midX, y: r.midY)) }.onChange(of: r) { n in f(CGPoint(x: n.midX, y: n.midY)) } }) } }

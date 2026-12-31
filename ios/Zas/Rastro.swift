import CoreMotion
import AudioToolbox
import AVFoundation
import CoreLocation
import MapKit
import SwiftUI

/// La última vez que se vio a un aparato, y dónde estaba este iPhone.
struct Visto: Codable, Equatable { var t: Date; var la: Double?, lo: Double? }

/// Qué tan fuerte llega el Bluetooth de un aparato. No dice hacia dónde está, solo qué tan cerca.
struct Senal {
    private(set) var valor = 0.0, cuando = Date.distantPast; private var antes: [(Date, Double)] = []
    /// La lectura tal cual llegó, para saber hacia dónde pega más fuerte.
    private(set) var crudo = 0; private var mediana = Mediana()
    mutating func llega(_ rssi: Int) {
        guard rssi < 0, rssi > -120 else { return }; let t = Date(); crudo = rssi
        // La señal brinca mucho aunque nadie se mueva: primero se quitan los brincos sueltos y luego se suaviza, más despacio cuando baja que cuando sube
        let r = mediana.llega(t, rssi)
        valor = t.timeIntervalSince(cuando) > 6 ? r : valor + (r - valor) * (r > valor ? 0.45 : 0.25); cuando = t; antes.append((t, valor)); antes.removeAll { t.timeIntervalSince($0.0) > 5 }
    }
    /// De 0 (apenas se siente) a 1 (pegado).
    var nivel: Double { min(1, max(0.04, (valor + 95) / 50)) }
    /// Cuánto subió la señal en los últimos 5 segundos.
    var subida: Double { valor - (antes.map(\.1).min() ?? valor) }
    var viva: Bool { Date().timeIntervalSince(cuando) < 9 }
    /// 1: te acercas, -1: te alejas, 0: igual.
    var rumbo: Int { guard let v = antes.first, cuando.timeIntervalSince(v.0) > 2 else { return 0 }; let d = valor - v.1; return d > 3.5 ? 1 : d < -3.5 ? -1 : 0 }
}

/// Cuánto ha girado quien busca, con el giroscopio. No pide permiso ni sabe dónde está el norte: solo cuánto se volteó.
@MainActor final class Giro: ObservableObject {
    @Published var rumbo = 0.0
    @Published var cubierto = 0.0
    @Published var hacia: Double?
    @Published var activo = false
    private let m = CMMotionManager(); private var antes: TimeInterval = 0, visto = Date.distantPast, brujula = Brujula()
    var puede: Bool { m.isDeviceMotionAvailable }
    func empezar(_ senal: @escaping () -> Senal?) {
        parar(); guard m.isDeviceMotionAvailable else { return }
        brujula = Brujula(); rumbo = 0; cubierto = 0; hacia = nil; antes = 0; activo = true
        m.deviceMotionUpdateInterval = 1 / 30
        m.startDeviceMotionUpdates(to: .main) { [weak self] d, _ in
            guard let d = d else { return }
            Task { @MainActor in
                guard let s = self, s.activo else { return }
                // Lo que se giró alrededor de la vertical desde la lectura anterior, en el sentido del reloj
                let w = d.rotationRate, g = d.gravity
                if s.antes > 0 { s.rumbo += (w.x * g.x + w.y * g.y + w.z * g.z) * (d.timestamp - s.antes) * 180 / Double.pi }
                s.antes = d.timestamp
                if let x = senal(), x.cuando != s.visto {
                    s.visto = x.cuando; s.brujula.anota(s.rumbo, x.crudo); s.cubierto = s.brujula.cubierto; s.hacia = s.brujula.hacia
                }
            }
        }
    }
    func parar() { m.stopDeviceMotionUpdates(); activo = false }
}

/// Lo que fue pasando al conectar, para saber por qué algo no jala. No lleva nada de lo que se manda.
enum Bitacora {
    private static let l = NSLock()
    private static var lineas: [String] = []
    private static let h: DateFormatter = { let f = DateFormatter(); f.dateFormat = "HH:mm:ss"; return f }()
    static func pon(_ t: String) { l.lock(); lineas.append(h.string(from: Date()) + " " + t); if lineas.count > 120 { lineas.removeFirst() }; l.unlock() }
    @MainActor static var todo: String { l.lock(); defer { l.unlock() }; return "Zas \(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""), \(UIDevice.current.model), iOS \(UIDevice.current.systemVersion)\n" + lineas.joined(separator: "\n") }
}

/// El sonido para encontrar este iPhone: se oye aunque el botón de silencio esté puesto.
@MainActor final class Alarma {
    static let yo = Alarma(); private var p: AVAudioPlayer?, r: Timer?
    func sonar() {
        try? AVAudioSession.sharedInstance().setCategory(.playback, options: .duckOthers); try? AVAudioSession.sharedInstance().setActive(true)
        if let u = Bundle.main.url(forResource: "zas_busca", withExtension: "wav") { p = try? AVAudioPlayer(contentsOf: u); p?.numberOfLoops = -1; p?.volume = 1; p?.play() }
        r = Timer.scheduledTimer(withTimeInterval: 1.5, repeats: true) { _ in AudioServicesPlaySystemSound(kSystemSoundID_Vibrate) }
    }
    func callar() { p?.stop(); p = nil; r?.invalidate(); r = nil; if !Despierto.yo.activo { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) } }
}

/// Dónde está este iPhone. Solo se usa si la persona activó “Recordar dónde lo vi”.
@MainActor final class Lugares: NSObject, CLLocationManagerDelegate {
    static let yo = Lugares(); private let m = CLLocationManager(); private var f: [(CLLocationCoordinate2D) -> Void] = [], ultimo: CLLocation?, pregunto = Date.distantPast, alDecidir: ((Bool) -> Void)?
    var fresco: CLLocationCoordinate2D? { guard let u = ultimo, Date().timeIntervalSince(u.timestamp) < 120 else { return nil }; return u.coordinate }
    private var puede: Bool { [.authorizedWhenInUse, .authorizedAlways].contains(m.authorizationStatus) }
    override init() { super.init(); m.delegate = self; m.desiredAccuracy = kCLLocationAccuracyNearestTenMeters }
    func permiso(_ g: @escaping (Bool) -> Void) { if puede { g(true) } else if m.authorizationStatus == .notDetermined { alDecidir = g; m.requestWhenInUseAuthorization() } else { g(false) } }
    func buscar(_ g: @escaping (CLLocationCoordinate2D) -> Void) { if let c = fresco { g(c); return }; guard puede, Date().timeIntervalSince(pregunto) > 15 else { return }; pregunto = Date(); f.append(g); m.requestLocation() }
    nonisolated func locationManagerDidChangeAuthorization(_ m: CLLocationManager) { Task { @MainActor in guard self.m.authorizationStatus != .notDetermined, let g = alDecidir else { return }; alDecidir = nil; g(puede) } }
    nonisolated func locationManager(_ m: CLLocationManager, didUpdateLocations l: [CLLocation]) { Task { @MainActor in guard let x = l.last else { return }; ultimo = x; let g = f; f = []; g.forEach { $0(x.coordinate) } } }
    nonisolated func locationManager(_ m: CLLocationManager, didFailWithError e: Error) { Task { @MainActor in f = [] } }
}

private func que(_ n: Double) -> String { n > 0.84 ? "Lo tienes al lado" : n > 0.64 ? "A unos pasos" : n > 0.4 ? "Cerca, en el mismo lugar" : "Lejos, apenas se siente" }
private func hace(_ t: Date) -> String { Date().timeIntervalSince(t) < 60 ? "hace un momento" : t.formatted(.relative(presentation: .named).locale(Locale(identifier: "es"))) }

/// Todos los aparatos que conoces: los que están aquí y dónde viste a los demás.
struct AparatosV: View {
    @EnvironmentObject var z: Zas; @Environment(\.dismiss) private var cerrar; @State private var uno: Equipo?
    private var cerca: [Equipo] { z.equipos.values.filter { $0.tipo != "nube" }.sorted { $0.nombre < $1.nombre } }
    private func visto(_ id: String) -> Visto? { z.recuerdos.vistos?[id] }
    private var lejos: [Equipo] {
        var l: [Equipo] = z.recuerdos.conocidos.map { Equipo(id: $0.id, nombre: $0.nombre, tipo: $0.tipo) }; let ya = Set(l.map(\.id))
        for (k, v) in z.confianza where !ya.contains(k) { l.append(Equipo(id: k, nombre: v, tipo: "")) }
        l = l.filter { $0.id.count == 16 && z.equipos[$0.clave] == nil && z.bloqueados[$0.id] == nil }
        func t(_ e: Equipo) -> Date { visto(e.id)?.t ?? .distantPast }
        return Array(l.sorted { t($0) > t($1) }.prefix(20))
    }
    private func texto(_ e: Equipo) -> String { guard let v = visto(e.id) else { return "Sin datos todavía" }; return "Visto \(hace(v.t))" + (v.la != nil ? ", con lugar en el mapa" : "") }
    var body: some View {
        let c = cerca, l = lejos
        NavigationView { Group { if c.isEmpty && l.isEmpty { nadie } else { lista(c, l) } }.navigationTitle("Ubicar").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .confirmationAction) { Button("Listo") { cerrar() } } } }.navigationViewStyle(.stack)
        .fullScreenCover(item: $uno) { UbicarV(e0: $0).environmentObject(z) }
    }
    private var nadie: some View { VStack(spacing: 8) { Text("Todavía no conoces ninguno").font(.title3.weight(.semibold)); Text("Aquí van a salir los aparatos con los que compartas. Abre Zas en el otro para empezar.").foregroundStyle(.secondary).multilineTextAlignment(.center) }.padding(30).frame(maxWidth: .infinity, maxHeight: .infinity).background(Color(.systemGroupedBackground)) }
    private func lista(_ c: [Equipo], _ l: [Equipo]) -> some View {
        List { if !c.isEmpty { Section("Cerca") { ForEach(c) { fila($0, "Está cerca") } } }
            if !l.isEmpty { Section("No están cerca") { ForEach(l) { fila($0, texto($0)) } } } }
    }
    private func fila(_ e: Equipo, _ t: String) -> some View { Button { uno = e } label: { HStack(spacing: 14) { Circulo(id: e.id, tipo: e.tipo, lado: 44); VStack(alignment: .leading, spacing: 2) { Text(e.nombre).font(.body.weight(.medium)); Text(t).font(.subheadline).foregroundStyle(.secondary) }; Spacer(); Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary) }.padding(.vertical, 3) }.foregroundStyle(.primary) }
}

/// Pantalla completa del color del aparato: el círculo crece conforme te acercas.
struct UbicarV: View {
    @EnvironmentObject var z: Zas; let e0: Equipo; @Environment(\.dismiss) private var cerrar; @Environment(\.accessibilityReduceMotion) private var quieto
    @State private var nivel = 0.0; @State private var viva = false; @State private var rumbo = 0; @State private var ondas = false; @State private var mas = false; @State private var toque = Date.distantPast
    private let golpe = UIImpactFeedbackGenerator(style: .soft)
    @StateObject private var giro = Giro()
    private var e: Equipo { z.equipos[e0.clave] ?? e0 }; private var aqui: Bool { z.equipos[e0.clave] != nil }
    private var suena: Bool { z.sonando == "sonando" }
    private var frase: String { viva ? que(nivel) : aqui ? "Está en tu mismo Wi-Fi" : "No está cerca" }
    var body: some View {
        ZStack {
            sabor(e.id).overlay(Color.black.opacity(0.28)).ignoresSafeArea()
            GeometryReader { g in dibujo(min(g.size.width, g.size.height * 0.6)).frame(maxWidth: .infinity).position(x: g.size.width / 2, y: g.size.height * 0.36) }.accessibilityHidden(true)
            letras(z.recuerdos.vistos?[e.id]).foregroundStyle(.white).padding(24)
        }
        .preferredColorScheme(.dark)
        .sheet(isPresented: $mas) { MasV(e: e, aqui: aqui).environmentObject(z).tint(.jamaica).media() }
        .onChange(of: suena) { ondas = $0 }
        .onDisappear { z.dejarDeSonar(); giro.parar() }
        .task { while !Task.isCancelled { sentir(); try? await Task.sleep(nanoseconds: 200_000_000) } }
    }
    private func sentir() {
        guard let s = z.senales[e0.clave], s.viva else { viva = false; return }; viva = true; nivel = s.nivel; rumbo = s.rumbo
        // Como un detector: toca más seguido entre más cerca
        if nivel > 0.3, Date().timeIntervalSince(toque) > 1.5 - 1.25 * nivel { toque = Date(); golpe.impactOccurred(intensity: 0.4 + 0.6 * nivel) }
    }
    private func dibujo(_ m: CGFloat) -> some View {
        let lado: CGFloat = m * (viva ? 0.3 + 0.6 * CGFloat(nivel) : 0.3)
        return ZStack {
            ForEach(0..<3) { i in Circle().stroke(Color.white.opacity(0.16), lineWidth: 1.5).frame(width: m * (0.42 + 0.26 * CGFloat(i))) }
            if suena && !quieto { ForEach(0..<2) { i in onda(m, Double(i) * 0.6) } }
            Circle().fill(Color.white.opacity(viva ? 0.95 : 0.35)).frame(width: lado).animation(.spring(response: 0.7, dampingFraction: 0.75), value: nivel)
            if giro.activo {
                Circle().trim(from: 0, to: giro.cubierto).stroke(Color.white, style: .init(lineWidth: 6, lineCap: .round)).rotationEffect(.degrees(-90)).frame(width: m * 0.94)
                if let h = giro.hacia { Image(systemName: "location.north.fill").font(.system(size: m * 0.2, weight: .bold)).foregroundStyle(viva ? sabor(e.id) : Color.white).rotationEffect(.degrees(h - giro.rumbo)) }
                else { Image(systemName: "arrow.triangle.2.circlepath").font(.system(size: m * 0.12, weight: .medium)).foregroundStyle(viva ? sabor(e.id) : Color.white) }
            } else { Image(systemName: iconoTipo(e.tipo)).font(.system(size: m * 0.12, weight: .medium)).foregroundStyle(viva ? sabor(e.id) : Color.white) }
        }
    }
    private func onda(_ m: CGFloat, _ tarda: Double) -> some View { Circle().stroke(Color.white.opacity(ondas ? 0 : 0.7), lineWidth: 4).frame(width: m * (ondas ? 0.96 : 0.4)).animation(.easeOut(duration: 1.2).repeatForever(autoreverses: false).delay(tarda), value: ondas) }
    private func letras(_ v: Visto?) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack { Text(e.nombre).font(.headline); Spacer(); Button { cerrar() } label: { Image(systemName: "xmark").font(.body.weight(.bold)).frame(width: 44, height: 44).background(Color.white.opacity(0.2), in: Circle()) }.accessibilityLabel("Cerrar") }
            Spacer()
            Text(frase).font(.system(size: 38, weight: .bold)).minimumScaleFactor(0.7).fixedSize(horizontal: false, vertical: true)
            Text(detalle(v)).font(.title3).opacity(0.85).fixedSize(horizontal: false, vertical: true)
            if let t = queja { Text(t).font(.subheadline.weight(.medium)).padding(.top, 4).fixedSize(horizontal: false, vertical: true) }
            HStack(spacing: 14) {
                if aqui { boton(suena ? "Callar" : z.sonando == "llamando" ? "Llamando…" : "Sonar", suena ? "speaker.slash.fill" : "speaker.wave.3.fill") { if suena { z.dejarDeSonar() } else { z.hacerSonar(e) } }.disabled(z.sonando == "llamando") }
                if aqui && giro.puede { boton(giro.activo ? "Quitar flecha" : "Hacia dónde", "location.north.line.fill") { if giro.activo { giro.parar() } else { let k = e0.clave; giro.empezar { [z] in z.senales[k] } } } }
                if let a = v?.la, let o = v?.lo { boton("Mapa", "map.fill") { mapa(a, o) } }
                boton("Más", "ellipsis") { mas = true }
            }.padding(.top, 20)
        }
    }
    private func mapa(_ a: Double, _ o: Double) { let m = MKMapItem(placemark: MKPlacemark(coordinate: CLLocationCoordinate2D(latitude: a, longitude: o))); m.name = "Aquí viste a \(e.nombre)"; m.openInMaps() }
    private var queja: String? { switch z.sonando { case "no": return "\(e.nombre) no te tiene de confianza. En ese aparato, deja presionado el tuyo y activa “De confianza”."; case "viejo": return "\(e.nombre) tiene una versión vieja de Zas. Actualízala."; case "fallo": return "No se pudo avisar. Acércate un poco más."; case "listo": return "Ya lo encontraron."; default: return nil } }
    private func detalle(_ v: Visto?) -> String { if giro.activo { return giro.hacia != nil ? "La flecha señala por dónde pega más fuerte. Camina unos pasos y da otra vuelta para afinar" : giro.cubierto < 0.75 ? "Con el iPhone frente a ti, da una vuelta completa despacio" : "Se siente parejo por todos lados. Aléjate de paredes o metal y sigue girando" }; if viva { return rumbo > 0 ? "Te estás acercando" : rumbo < 0 ? "Te estás alejando" : "Camina despacio: el círculo crece cuando te acercas" }; if aqui { return "No se siente su Bluetooth, así que no sé qué tan cerca. Hazlo sonar" }; return v.map { "Lo viste \(hace($0.t))" } ?? "Zas lo ubica cuando tiene la app abierta y el Bluetooth encendido" }
    private func boton(_ t: String, _ i: String, _ f: @escaping () -> Void) -> some View { Button(action: f) { VStack(spacing: 8) { Image(systemName: i).font(.title2).frame(width: 66, height: 66).background(.white.opacity(0.2), in: Circle()); Text(t).font(.footnote.weight(.medium)) } }.buttonStyle(Hundir()) }
}
private struct MasV: View {
    @EnvironmentObject var z: Zas; let e: Equipo, aqui: Bool; @AppStorage("recordar") private var recordar = false; @State private var l: [(Bool, String)] = []; @State private var va = false; @State private var copiado = false; @Environment(\.dismiss) private var cerrar
    var body: some View {
        NavigationView { Form {
            Section { Toggle("Recordar dónde lo vi", isOn: Binding(get: { recordar }, set: { si in if !si { recordar = false } else { Lugares.yo.permiso { ok in recordar = ok; if ok { z.anotarYa() } else { z.aviso = "Permite la ubicación en Ajustes para anotar el lugar" } } } })) } footer: { Text("Anota en el mapa dónde estabas la última vez que apareció. Se queda en este iPhone.") }
            if aqui { Section { Button(va ? "Probando…" : "Probar la conexión") { l = []; va = true; Task { await z.probar(e) { b, t in l.append((b, t)) }; va = false } }.disabled(va)
                ForEach(Array(l.enumerated()), id: \.offset) { _, x in Label { Text(x.1).font(.subheadline) } icon: { Image(systemName: x.0 ? "checkmark.circle.fill" : "exclamationmark.circle").foregroundStyle(x.0 ? .green : .orange) } }
                if !l.isEmpty && !va { Button(copiado ? "Copiado" : "Copiar el registro") { UIPasteboard.general.string = Bitacora.todo; copiado = true } } } footer: { Text("Dice por dónde se pueden ver y qué falta encender.") } }
        }.navigationTitle(e.nombre).navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .confirmationAction) { Button("Listo") { cerrar() } } } }.navigationViewStyle(.stack)
    }
}
/// Alguien está buscando este iPhone.
struct TimbreV: View {
    let t: Timbre; @State private var g = false
    var body: some View {
        VStack(spacing: 16) {
            Image(systemName: "iphone.radiowaves.left.and.right").font(.system(size: 56)).foregroundStyle(Color.jamaica).rotationEffect(.degrees(g ? 8 : -8)).animation(.linear(duration: 0.11).repeatForever(autoreverses: true), value: g).onAppear { g = true }
            Text("\(t.con.nombre) busca este iPhone").font(.title3.weight(.bold)).multilineTextAlignment(.center)
            Button("Aquí está") { t.callar() }.buttonStyle(Lleno())
        }.padding(24).frame(maxWidth: 330).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 30, style: .continuous)).padding(24)
    }
}

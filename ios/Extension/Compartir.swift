import CryptoKit
import Network
import SwiftUI
import UniformTypeIdentifiers

/// La identidad de este menú se queda guardada: así "Aceptar siempre" en el otro aparato vale también para las siguientes veces.
private func identidad() -> Llave {
    let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "com.lalocf.zas.compartir", kSecAttrAccount as String: "llave"]
    var r: CFTypeRef?; var b = q; b[kSecReturnData as String] = true
    if SecItemCopyMatching(b as CFDictionary, &r) == errSecSuccess, let d = r as? Data, let k = try? P256.KeyAgreement.PrivateKey(rawRepresentation: d) { return Llave(k) }
    if let d = UserDefaults.standard.data(forKey: "llave"), let k = try? P256.KeyAgreement.PrivateKey(rawRepresentation: d) { return Llave(k) }
    let n = P256.KeyAgreement.PrivateKey(); var a = q; a[kSecValueData as String] = n.rawRepresentation; a[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
    if SecItemAdd(a as CFDictionary, nil) != errSecSuccess { UserDefaults.standard.set(n.rawRepresentation, forKey: "llave") }
    return Llave(n)
}

/// Zas dentro del menú de compartir de cualquier app. Busca y manda desde ahí mismo, sin abrir la app.
@objc(CompartirVC) final class CompartirVC: UIViewController {
    override func viewDidLoad() {
        super.viewDidLoad(); sheetPresentationController?.detents = [.medium(), .large()]; let m = Modelo { [weak self] in self?.extensionContext?.completeRequest(returningItems: nil) }
        let h = UIHostingController(rootView: Hoja(m: m)); addChild(h); h.view.frame = view.bounds; h.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]; view.addSubview(h.view); h.didMove(toParent: self)
        let l = (extensionContext?.inputItems as? [NSExtensionItem] ?? []).flatMap { $0.attachments ?? [] }; Task { await m.cargar(l) }
    }
}

@MainActor final class Modelo: ObservableObject, Oyente {
    @Published var cosas: [Fuente] = []
    @Published var cargando = true
    @Published var vistos: [Vecinos.Visto] = []
    @Published var t: [String: Traspaso] = [:]
    @Published var pulso = 0
    /// El último al que se le mandó desde aquí: sale solo, para no andar buscando.
    @Published var enlazado = UserDefaults.standard.stringArray(forKey: "enlazado")
    @Published var otros = false
    /// El envío que se está viendo en el recuadro de abajo.
    @Published var viendo: Traspaso?
    @Published var con: Vecinos.Visto?
    let cerrar: () -> Void, nodo: Nodo, vecinos: Vecinos; private var reloj: Timer?
    init(cerrar: @escaping () -> Void) {
        self.cerrar = cerrar; let n = UIDevice.current.name; nodo = Nodo(yo: identidad(), tipo: UIDevice.current.userInterfaceIdiom == .pad ? "ipad" : "iphone") { n }; vecinos = Vecinos(mio: nodo.yo.id); nodo.oyente = self
        vecinos.cambio = { [weak self] l in Task { @MainActor in withAnimation(.spring()) { self?.vistos = l.sorted { $0.nombre < $1.nombre } } } }; vecinos.buscar()
        reloj = Timer.scheduledTimer(withTimeInterval: 0.15, repeats: true) { [weak self] _ in Task { @MainActor in if self?.t.values.contains(where: { $0.estado.vivo }) == true { self?.pulso += 1 } } }
    }
    func cargar(_ l: [NSItemProvider]) async {
        var r: [Fuente] = []
        for p in l {
            if p.hasItemConformingToTypeIdentifier(UTType.url.identifier), !p.hasItemConformingToTypeIdentifier(UTType.fileURL.identifier), let u = try? await p.loadItem(forTypeIdentifier: UTType.url.identifier) as? URL, !u.isFileURL { r.append(.texto(u.absoluteString)); continue }
            if p.hasItemConformingToTypeIdentifier(UTType.plainText.identifier), !p.hasItemConformingToTypeIdentifier(UTType.fileURL.identifier) { let x = try? await p.loadItem(forTypeIdentifier: UTType.plainText.identifier); if let s = x as? String ?? (x as? Data).map({ String(decoding: $0, as: UTF8.self) }) { r.append(.texto(s)); continue } }
            guard let t = p.registeredTypeIdentifiers.first(where: { UTType($0)?.conforms(to: .data) == true }) else { continue }
            let f: Fuente? = await withCheckedContinuation { k in p.loadFileRepresentation(forTypeIdentifier: t) { u, _ in
                guard let u = u else { k.resume(returning: nil); return }; let d = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString); try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true); let q = d.appendingPathComponent(u.lastPathComponent)
                k.resume(returning: (try? FileManager.default.moveItem(at: u, to: q)) == nil && (try? FileManager.default.copyItem(at: u, to: q)) == nil ? nil : Fuente.archivo(q)) } }
            if let f = f { r.append(f) }
        }
        cosas = r; cargando = false
    }
    func mandar(_ v: Vecinos.Visto) { guard !cosas.isEmpty, t[v.id]?.estado.vivo != true else { return }; let f = cosas, n = nodo
        Task { let m = await Miniaturas.enTexto(f.first { $0.item.c == "foto" || $0.item.c == "video" }); let x = nodo.enviar(a: Persona(id: v.id, nombre: v.nombre, tipo: v.tipo), f, mini: m) { _ in try await n.llamar([v.punto], id: v.id) }; t[v.id] = x; con = v; withAnimation(.spring(response: 0.45, dampingFraction: 0.84)) { viendo = x } } }
    func cancelar() { if let x = viendo { nodo.cancelar(x) } }
    func decidir(_ id: String) -> Bool? { false }
    func oferta(_ e: Entrante) { e.responder(false) }
    func ofertaTerminada(_ e: Entrante) {}
    func cambio(_ t: Traspaso) {
        pulso += 1
        if t.estado == .listo, t.envia { let a = [t.con.id, t.con.nombre, t.con.tipo]; UserDefaults.standard.set(a, forKey: "enlazado"); enlazado = a; UINotificationFeedbackGenerator().notificationOccurred(.success) }
    }
}

private struct Hoja: View {
    @ObservedObject var m: Modelo
    var body: some View {
        NavigationView { ScrollView { VStack(alignment: .leading, spacing: 24) {
            if m.cargando { HStack(spacing: 10) { ProgressView(); Text("Preparando…").foregroundStyle(.secondary) } } else if m.cosas.isEmpty { Text("Esto no se puede mandar desde aquí. Guárdalo en Archivos y mándalo desde Zas.") } else { HStack(spacing: 14) { Mini(f: m.cosas[0]).frame(width: 56, height: 56).clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous)); VStack(alignment: .leading) { Text(resumen(m.cosas.map(\.item))).font(.headline).lineLimit(2); let b = m.cosas.reduce(0) { $0 + $1.item.s }; if b > 0 { Text(peso(b)).font(.subheadline).foregroundStyle(.secondary) } } } }
            let suyo = m.enlazado.flatMap { e in m.vistos.first { $0.id == e[0] } }
            if let e = m.enlazado, e.count == 3, !m.otros {
                VStack(spacing: 12) {
                    if let v = suyo { boton(v, 108) } else { VStack(spacing: 8) { Circulo(id: e[0], tipo: e[2], lado: 108).opacity(0.45); Text(e[1]).font(.body.weight(.medium)); Text("No está cerca. Abre Zas en ese aparato").font(.footnote).foregroundStyle(.secondary) }.multilineTextAlignment(.center) }
                    Button("Otros aparatos") { withAnimation(.spring()) { m.otros = true } }.font(.subheadline.weight(.semibold))
                }.frame(maxWidth: .infinity).padding(.vertical, 10)
            }
            else if m.vistos.isEmpty { ZStack { Aros(); Text("Abre Zas en el otro aparato,\nen este mismo Wi-Fi").multilineTextAlignment(.center).foregroundStyle(.secondary) }.frame(height: 240) }
            else { LazyVGrid(columns: [GridItem(.adaptive(minimum: 92, maximum: 130), alignment: .top)], spacing: 18) { ForEach(m.vistos, id: \.id) { boton($0, 76) } } }
        }.padding(20) }.navigationTitle("Zas").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .confirmationAction) { Button(m.t.values.contains { $0.estado == .listo } ? "Listo" : "Cancelar") { m.cerrar() } } } }.navigationViewStyle(.stack).tint(.jamaica)
        .overlay(alignment: .bottom) { if let x = m.viendo { Paso(m: m, t: x).id(x.id).transition(.move(edge: .bottom).combined(with: .opacity)) } }
    }
    private func boton(_ v: Vecinos.Visto, _ lado: CGFloat) -> some View {
        let _ = m.pulso, t = m.t[v.id]
        return Button { m.mandar(v) } label: { VStack(spacing: 7) { Circulo(id: v.id, tipo: v.tipo, avance: t?.estado == .pasando ? t?.fraccion : nil, espera: t?.estado == .conectando || t?.estado == .esperando, listo: t?.estado == .listo, lado: lado); Text(v.nombre).font(.footnote.weight(.medium)).lineLimit(2).multilineTextAlignment(.center); Text(t.map(estado) ?? " ").font(.caption).foregroundStyle(.secondary) } }.buttonStyle(Hundir()).foregroundStyle(.primary).disabled(m.cosas.isEmpty)
    }
    private func estado(_ t: Traspaso) -> String { switch t.estado { case .conectando: return "Conectando"; case .esperando: return "Código \(t.pin ?? "")"; case .pasando: return "\(Int(t.fraccion * 100)) %"; case .listo: return "Enviado"; default: return t.error ?? "No pasó" } }
}

/// El recuadro de abajo. Desde el menú de compartir no se puede salir y seguir: iOS apaga el menú al cerrarlo.
private struct Paso: View {
    @ObservedObject var m: Modelo; @ObservedObject var t: Traspaso
    var body: some View {
        let _ = m.pulso
        VStack(spacing: 14) {
            HStack(spacing: 14) {
                Circulo(id: t.con.id, tipo: t.con.tipo, avance: t.estado == .pasando ? t.fraccion : nil, espera: t.estado == .conectando || t.estado == .esperando, listo: t.estado == .listo, lado: 64)
                VStack(alignment: .leading, spacing: 3) { Text(titulo).font(.headline).lineLimit(2); Text(detalle).font(.subheadline).foregroundStyle(.secondary).monospacedDigit().lineLimit(2) }
                Spacer(minLength: 0)
            }
            ProgressView(value: t.estado == .listo ? 1 : t.fraccion).animation(.linear(duration: 0.2), value: t.fraccion)
            if t.estado.vivo { Button("Cancelar") { m.cancelar() }.buttonStyle(Lleno(suave: true)); Text("Deja esto abierto hasta que termine").font(.caption).foregroundStyle(.secondary) }
            else if t.estado == .listo { Button("Listo") { m.cerrar() }.buttonStyle(Lleno()) }
            else { Button("Cerrar") { withAnimation { m.viendo = nil } }.buttonStyle(Lleno(suave: true)) }
        }.padding(20).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 30, style: .continuous)).shadow(color: .black.opacity(0.2), radius: 22, y: -4).padding(8)
    }
    private var titulo: String { let n = t.con.nombre; switch t.estado { case .listo: return "Enviado a \(n)"; case .conectando: return "Conectando con \(n)"; case .esperando: return "Esperando a que \(n) acepte"; case .pasando: return "Mandando a \(n)"; default: return t.error ?? "No pasó" } }
    private var detalle: String { switch t.estado { case .pasando: return ["\(peso(t.hecho)) de \(peso(t.total))", t.velocidad > 0 ? "\(peso(t.velocidad))/s" : "", cuanto(t.faltan)].filter { !$0.isEmpty }.joined(separator: ", "); case .esperando: return t.pin.map { "Debe ver el código \($0)" } ?? ""; default: return resumen(t.items) } }
}

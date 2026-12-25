import Network
import SwiftUI
import UniformTypeIdentifiers

/// Zas dentro del menú de compartir de cualquier app. Busca y manda desde ahí mismo, sin abrir la app.
@objc(CompartirVC) final class CompartirVC: UIViewController {
    override func viewDidLoad() {
        super.viewDidLoad(); let m = Modelo { [weak self] in self?.extensionContext?.completeRequest(returningItems: nil) }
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
    let cerrar: () -> Void, nodo: Nodo, vecinos: Vecinos; private var reloj: Timer?
    init(cerrar: @escaping () -> Void) {
        self.cerrar = cerrar; let n = UIDevice.current.name; nodo = Nodo(yo: Llave(), tipo: UIDevice.current.userInterfaceIdiom == .pad ? "ipad" : "iphone") { n }; vecinos = Vecinos(mio: nodo.yo.id); nodo.oyente = self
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
        Task { let m = await Miniaturas.enTexto(f.first { $0.item.c == "foto" || $0.item.c == "video" }); t[v.id] = nodo.enviar(a: Persona(id: v.id, nombre: v.nombre, tipo: v.tipo), f, mini: m) { _ in try await n.llamar([v.punto], id: v.id) } } }
    func decidir(_ id: String) -> Bool? { false }
    func oferta(_ e: Entrante) { e.responder(false) }
    func ofertaTerminada(_ e: Entrante) {}
    func cambio(_ t: Traspaso) { pulso += 1 }
}

private struct Hoja: View {
    @ObservedObject var m: Modelo
    var body: some View {
        NavigationView { ScrollView { VStack(alignment: .leading, spacing: 24) {
            if m.cargando { HStack(spacing: 10) { ProgressView(); Text("Preparando…").foregroundStyle(.secondary) } } else if m.cosas.isEmpty { Text("Esto no se puede mandar desde aquí. Guárdalo en Archivos y mándalo desde Zas.") } else { HStack(spacing: 14) { Mini(f: m.cosas[0]).frame(width: 56, height: 56).clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous)); VStack(alignment: .leading) { Text(resumen(m.cosas.map(\.item))).font(.headline).lineLimit(2); let b = m.cosas.reduce(0) { $0 + $1.item.s }; if b > 0 { Text(peso(b)).font(.subheadline).foregroundStyle(.secondary) } } } }
            if m.vistos.isEmpty { ZStack { Aros(); Text("Abre Zas en el otro aparato,\nen este mismo Wi-Fi").multilineTextAlignment(.center).foregroundStyle(.secondary) }.frame(height: 240) }
            else { LazyVGrid(columns: [GridItem(.adaptive(minimum: 92, maximum: 130), alignment: .top)], spacing: 18) { ForEach(m.vistos, id: \.id) { v in let _ = m.pulso; let t = m.t[v.id]
                Button { m.mandar(v) } label: { VStack(spacing: 7) { Circulo(id: v.id, tipo: v.tipo, avance: t?.estado == .pasando ? t?.fraccion : nil, espera: t?.estado == .conectando || t?.estado == .esperando, listo: t?.estado == .listo); Text(v.nombre).font(.footnote.weight(.medium)).lineLimit(2).multilineTextAlignment(.center); Text(t.map(estado) ?? " ").font(.caption).foregroundStyle(.secondary) } }.buttonStyle(Hundir()).foregroundStyle(.primary).disabled(m.cosas.isEmpty) } } }
        }.padding(20) }.navigationTitle("Zas").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .confirmationAction) { Button(m.t.values.contains { $0.estado == .listo } ? "Listo" : "Cancelar") { m.cerrar() } } } }.navigationViewStyle(.stack).tint(.jamaica)
    }
    private func estado(_ t: Traspaso) -> String { switch t.estado { case .conectando: return "Conectando"; case .esperando: return "Código \(t.pin ?? "")"; case .pasando: return "\(Int(t.fraccion * 100)) %"; case .listo: return "Enviado"; default: return t.error ?? "No pasó" } }
}

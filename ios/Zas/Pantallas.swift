import AVFoundation
import SwiftUI
import VisionKit

// MARK: Recuadro de progreso

/// Sube desde abajo mientras algo pasa, sin llegar a la mitad de la pantalla. Salir lo esconde y el envío sigue.
struct Recuadro: View {
    @EnvironmentObject var z: Zas
    var body: some View {
        let _ = z.pulso
        VStack(spacing: 0) {
            Spacer()
            if let t = z.enRecuadro { TarjetaPaso(t: t).id(t.id).transition(.move(edge: .bottom).combined(with: .opacity)) }
        }.animation(.spring(response: 0.45, dampingFraction: 0.84), value: z.enRecuadro?.id)
    }
}
extension Zas {
    var enRecuadro: Traspaso? {
        traspasos.last { t in
            if ocultos.contains(t.id) || t.modo.chat || t.modo.mudanza != nil || t.con.id == "respaldo" || t.con.tipo == "enlace" { return false }
            if t.modo.borra > 0 && !t.envia { return false }
            if t.estado == .esperando && !t.envia { return false }
            return t.estado.vivo || Date().timeIntervalSince(t.fin ?? .distantPast) < 2.4
        }
    }
    func esconder(_ t: Traspaso) { ocultos.insert(t.id) }
}
private struct TarjetaPaso: View {
    @EnvironmentObject var z: Zas; @ObservedObject var t: Traspaso
    var body: some View {
        let _ = z.pulso
        VStack(spacing: 14) {
            Capsule().fill(Color(.tertiaryLabel)).frame(width: 38, height: 5)
            HStack(spacing: 14) {
                Circulo(id: t.con.id, tipo: t.con.tipo, avance: t.estado == .pasando ? t.fraccion : nil, espera: t.estado == .conectando || t.estado == .esperando, listo: t.estado == .listo, lado: 68)
                VStack(alignment: .leading, spacing: 3) { Text(titulo).font(.headline).lineLimit(2); Text(detalle).font(.subheadline).foregroundStyle(.secondary).monospacedDigit().lineLimit(2) }
                Spacer(minLength: 0)
                if t.sabePausar { Button { z.nodo.pausar(t, !t.pausaMia) } label: { Image(systemName: t.pausaMia ? "play.circle.fill" : "pause.circle.fill").font(.largeTitle).symbolRenderingMode(.hierarchical) }.accessibilityLabel(t.pausaMia ? "Seguir" : "Pausar") }
            }
            ProgressView(value: t.estado == .listo ? 1 : t.fraccion).animation(.linear(duration: 0.2), value: t.fraccion).opacity(t.estado == .pasando || t.estado == .listo ? 1 : 0.35)
            HStack(spacing: 10) {
                if t.estado.vivo { Button("Cancelar") { z.cancelar(t) }.buttonStyle(Lleno(suave: true)); Button("Salir") { z.esconder(t) }.buttonStyle(Lleno()) }
                else if t.estado == .listo && !t.envia && t.items.count == 1 { Button("Cerrar") { z.esconder(t) }.buttonStyle(Lleno(suave: true)); Button(t.items[0].c == "texto" ? "Copiar" : "Abrir") { z.esconder(t); Acciones.abrir(t.items[0], t.lugares[0]) }.buttonStyle(Lleno()) }
                else { Button("Cerrar") { z.esconder(t) }.buttonStyle(Lleno(suave: true)) }
            }
        }
        .padding(.horizontal, 20).padding(.top, 10).padding(.bottom, 16).frame(maxWidth: 560)
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 30, style: .continuous))
        .shadow(color: .black.opacity(0.2), radius: 22, y: -4)
        .padding(.horizontal, 8).padding(.bottom, 6)
        .gesture(DragGesture(minimumDistance: 24).onEnded { g in if g.translation.height > 40 { z.esconder(t) } })
        .task(id: t.estado.vivo) { guard !t.estado.vivo else { return }; try? await Task.sleep(nanoseconds: 2_200_000_000); if !Task.isCancelled && t.estado == .listo { z.esconder(t) } }
    }
    private var titulo: String { let n = t.con.nombre; switch t.estado { case .listo: return t.envia ? "Enviado a \(n)" : "Llegó de \(n)"; case .conectando: return "Conectando con \(n)"; case .esperando: return "Esperando a que \(n) acepte"; case .pasando: return t.cortado ? "Volviendo a conectar con \(n)" : t.pausaOtro ? "\(n) lo pausó" : t.pausaMia ? "En pausa" : (t.envia ? "Mandando a " : "Recibiendo de ") + n; default: return t.error ?? "No pasó" } }
    private var detalle: String { switch t.estado { case .pasando: let van = "\(peso(t.hecho - t.fuera)) de \(peso(t.total - t.fuera))"; return t.pausado ? van : [van, t.velocidad > 0 ? "\(peso(t.velocidad))/s" + (t.via == "bluetooth" ? " por Bluetooth" : "") : "", cuanto(t.faltan)].filter { !$0.isEmpty }.joined(separator: ", "); case .esperando: return t.pin.map { "Debe ver el código \($0)" } ?? resumen(t.quedan); default: return resumen(t.quedan) } }
}

// MARK: Walkie-talkie y grupo

struct SalaV: View {
    @EnvironmentObject var z: Zas; @ObservedObject private var s = SalaZas.yo; @State private var t = ""; @State private var hablando = false; @FocusState private var foco: Bool
    private var cerca: [Equipo] { z.equipos.values.filter { $0.id.count == 16 && $0.tipo != "nube" }.sorted { $0.nombre < $1.nombre } }
    var body: some View {
        NavigationView {
            Group { if s.activa { sala } else { elegir } }
                .navigationTitle(s.activa ? "Walkie-talkie" : "¿Con quién?").navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .navigationBarLeading) { Button("Salir") { foco = false; s.viendo = false } }
                    ToolbarItem(placement: .navigationBarTrailing) { if s.activa { Button("Colgar") { foco = false; s.colgar(); s.viendo = false }.foregroundStyle(.red) } }
                }
        }.navigationViewStyle(.stack).tint(.jamaica)
        .onAppear { AVAudioSession.sharedInstance().requestRecordPermission { _ in } }
        .onDisappear { s.soltar() }
    }
    private var elegir: some View {
        List {
            Section { if cerca.isEmpty { Text("Abre Zas en el otro aparato y aquí va a aparecer").foregroundStyle(.secondary) }
                ForEach(cerca) { e in Button { s.invitar(e) } label: { HStack(spacing: 14) { Circulo(id: e.id, tipo: e.tipo, lado: 46); Text(e.nombre).font(.body.weight(.medium)); Spacer(); Image(systemName: "phone.fill").foregroundStyle(Color.jamaica) } }.foregroundStyle(.primary) }
            } footer: { Text("Funciona de cerca o en el mismo Wi-Fi, sin internet. Para sumar a más, entra a la sala y toca Agregar.") }
        }
    }
    private var sala: some View {
        VStack(spacing: 0) {
            HStack { Text(s.gente.isEmpty ? "Llamando a \(s.con)…" : "Contigo: " + s.gente.joined(separator: ", ")).font(.subheadline).foregroundStyle(.secondary).lineLimit(2); Spacer()
                if s.centro && !cerca.isEmpty { Menu { ForEach(cerca.filter { !s.gente.contains($0.nombre) }) { e in Button(e.nombre) { s.invitar(e) } } } label: { Label("Agregar", systemImage: "person.badge.plus").font(.subheadline.weight(.semibold)) } } }.padding(.horizontal, 16).padding(.vertical, 8)
            ScrollViewReader { sv in ScrollView { LazyVStack(spacing: 6) { ForEach(s.dicho) { d in
                VStack(alignment: d.mio ? .trailing : .leading, spacing: 2) {
                    if !d.mio { Text(d.de).font(.caption).foregroundStyle(.secondary) }
                    Text(d.texto).padding(.horizontal, 14).padding(.vertical, 9).foregroundStyle(d.mio ? Color.white : .primary).background(d.mio ? Color(0xD3224C) : Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                }.frame(maxWidth: .infinity, alignment: d.mio ? .trailing : .leading).id(d.id) } }.padding(12) }
                .onChange(of: s.dicho.count) { _ in withAnimation { sv.scrollTo(s.dicho.last?.id, anchor: .bottom) } } }
            HStack(spacing: 10) {
                TextField("Escribir a todos", text: $t).focused($foco).padding(.horizontal, 15).padding(.vertical, 9).background(Color(.secondarySystemFill), in: Capsule()).onSubmit { s.dice(t); t = "" }
                if !t.trimmingCharacters(in: .whitespaces).isEmpty { Button { s.dice(t); t = "" } label: { Image(systemName: "arrow.up.circle.fill").font(.system(size: 34)) }.accessibilityLabel("Mandar") }
            }.padding(.horizontal, 12).padding(.top, 8)
            if !foco { boton }
        }.background(Color(.systemGroupedBackground).ignoresSafeArea())
    }
    private var boton: some View {
        VStack(spacing: 8) {
            ZStack {
                Circle().fill(Color.jamaica.opacity(0.18)).frame(width: 150, height: 150).scaleEffect(hablando ? 1.12 : 0.86)
                Circle().fill(Color(0xD3224C).gradiente).frame(width: 118, height: 118).scaleEffect(hablando ? 0.95 : 1)
                Image(systemName: hablando ? "waveform" : "mic.fill").font(.system(size: 42, weight: .semibold)).foregroundStyle(.white)
            }.animation(.spring(response: 0.3, dampingFraction: 0.65), value: hablando)
            .contentShape(Circle())
            .gesture(DragGesture(minimumDistance: 0).onChanged { _ in if !hablando { hablando = true; UIImpactFeedbackGenerator(style: .medium).impactOccurred(); s.apretar() } }.onEnded { _ in hablando = false; s.soltar() })
            .accessibilityLabel("Mantén para hablar")
            Text(hablando ? "Te están oyendo" : s.habla.map { "Habla \($0)" } ?? "Mantén para hablar").font(.headline)
        }.padding(.top, 6).padding(.bottom, 14)
    }
}

// MARK: Cámara a distancia

private struct Vista: UIViewRepresentable {
    let sesion: AVCaptureSession
    final class Capa: UIView { override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self } }
    func makeUIView(context: Context) -> Capa { let v = Capa(); let l = v.layer as! AVCaptureVideoPreviewLayer; l.session = sesion; l.videoGravity = .resizeAspect; return v }
    func updateUIView(_ v: Capa, context: Context) {}
}
struct CamaraV: View {
    @EnvironmentObject var z: Zas; @ObservedObject private var c = CamaraZas.yo
    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let v = c.presto {
                Vista(sesion: c.camara.sesion).ignoresSafeArea()
                VStack { Text("\(v.con.nombre) está viendo tu cámara").font(.headline).padding(.horizontal, 18).padding(.vertical, 10).background(.ultraThinMaterial, in: Capsule()); Spacer()
                    Button("Dejar de mostrar") { c.colgar() }.buttonStyle(Lleno()).padding(24).frame(maxWidth: 420) }.padding(.top, 12)
            } else {
                if let i = c.cuadro { Image(uiImage: i).resizable().scaledToFit() } else { VStack(spacing: 14) { ProgressView().tint(.white); Text(c.veo == nil ? "Esperando que acepte" : "Abriendo la cámara").foregroundStyle(.white) } }
                VStack {
                    HStack { Button { c.colgar() } label: { Image(systemName: "xmark").font(.title3.weight(.semibold)).frame(width: 44, height: 44) }.accessibilityLabel("Cerrar"); Spacer(); Text(c.veo?.con.nombre ?? "").font(.headline); Spacer(); Color.clear.frame(width: 44, height: 44) }.foregroundStyle(.white).padding(.horizontal, 12)
                    Spacer()
                    if let v = c.veo { HStack { Group { if let f = c.foto { Image(uiImage: f).resizable().scaledToFill() } else { Color.white.opacity(0.1) } }.frame(width: 52, height: 52).clipShape(RoundedRectangle(cornerRadius: 10)); Spacer()
                        Button { UIImpactFeedbackGenerator(style: .heavy).impactOccurred(); v.mandar(["t": "dispara"]) } label: { ZStack { Circle().stroke(.white, lineWidth: 5).frame(width: 76, height: 76); Circle().fill(.white).frame(width: 62, height: 62) } }.buttonStyle(Hundir()).accessibilityLabel("Tomar foto"); Spacer()
                        Button { v.mandar(["t": "voltea"]) } label: { Image(systemName: "arrow.triangle.2.circlepath.camera").font(.title2).frame(width: 52, height: 52) }.foregroundStyle(.white).accessibilityLabel("Voltear la cámara") }.padding(.horizontal, 30).padding(.bottom, 20) }
                }
            }
        }.preferredColorScheme(.dark)
    }
}

struct PideVivoV: View {
    let p: PideVivo
    var body: some View {
        VStack(spacing: 14) {
            Circulo(id: p.quien.id, tipo: p.quien.tipo, lado: 72); Text(p.quien.nombre).font(.title3.weight(.bold)).multilineTextAlignment(.center)
            Text(p.que == "sala" ? "quiere hablar contigo por walkie-talkie" : "quiere ver por la cámara de este iPhone y tomar fotos").font(.subheadline).multilineTextAlignment(.center)
            if p.que == "camara" { Text("Vas a ver en pantalla lo mismo que se ve allá, y lo puedes cortar cuando quieras.").font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center) }
            HStack(spacing: 10) { Button("Ahora no") { p.responder(false) }.buttonStyle(Lleno(suave: true)); Button(p.que == "sala" ? "Contestar" : "Mostrar") { p.responder(true) }.buttonStyle(Lleno()) }
        }.padding(20).frame(maxWidth: 330).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 30, style: .continuous)).padding(24)
    }
}

// MARK: Lista compartida

struct ListaV: View {
    @EnvironmentObject var z: Zas; @ObservedObject private var m = ListaZas.yo; @State private var t = ""; @FocusState private var foco: Bool
    var body: some View {
        let _ = m.n
        let l = m.lista.todo()
        List {
            Section { HStack { TextField("Agregar algo", text: $t).focused($foco).onSubmit(agregar); if !t.trimmingCharacters(in: .whitespaces).isEmpty { Button(action: agregar) { Image(systemName: "plus.circle.fill").font(.title2) }.accessibilityLabel("Agregar") } } }
            Section { if l.isEmpty { Text("Todavía no hay nada anotado").foregroundStyle(.secondary) }
                ForEach(l) { r in Button { UISelectionFeedbackGenerator().selectionChanged(); m.lista.marcar(r.x, !r.hecho); m.cambiada() } label: { HStack(spacing: 12) { Image(systemName: r.hecho ? "checkmark.circle.fill" : "circle").font(.title3).foregroundStyle(r.hecho ? Color.jamaica : Color.secondary); Text(r.t).strikethrough(r.hecho).foregroundStyle(r.hecho ? .secondary : .primary) } }.foregroundStyle(.primary).swipeActions { Button("Quitar", role: .destructive) { m.lista.quitar(r.x); m.cambiada() } } }
            } footer: { Text("Se pone al día sola con tus aparatos de confianza cuando están cerca y con Zas abierta.") }
            if l.contains(where: { $0.hecho }) { Section { Button("Quitar lo hecho", role: .destructive) { m.lista.limpiar(); m.cambiada() } } }
        }.animation(.spring(response: 0.35, dampingFraction: 0.85), value: m.n)
        .navigationTitle("Lista compartida").navigationBarTitleDisplayMode(.inline).onAppear { m.sincronizar() }
    }
    private func agregar() { m.lista.agregar(t); t = ""; foco = true; m.cambiada() }
}

// MARK: Ver qué trae un zip

/// [quiere] guarda, por cada zip, los renglones que sí se van a bajar; sin entrada es todo.
struct VerZipV: View {
    let e: Entrante, i: Int; @Binding var quiere: [Int: Set<Int>]
    @State private var l: [(String, Int64)]?; @State private var falla = false; @State private var no: Set<Int> = []; @State private var dentro = ""; @Environment(\.dismiss) private var cerrar
    private struct Fila: Identifiable { let id: String; let n: String; var cuales: [Int]; var carpeta: Bool { n.hasSuffix("/") } }
    private var filas: [Fila] {
        var g: [String: [Int]] = [:]
        for (k, x) in (l ?? []).enumerated() where x.0.hasPrefix(dentro) && x.0.count > dentro.count {
            let r = String(x.0.dropFirst(dentro.count)); let n = r.firstIndex(of: "/").map { String(r[...$0]) } ?? r; g[n, default: []].append(k)
        }
        return g.map { Fila(id: dentro + $0.key, n: $0.key, cuales: $0.value) }.sorted { $0.carpeta != $1.carpeta ? $0.carpeta : $0.n.localizedCompare($1.n) == .orderedAscending }
    }
    var body: some View {
        NavigationView {
            Group {
                if let l = l {
                    List {
                        if !dentro.isEmpty { Button { subir() } label: { Label(String(dentro.dropLast()), systemImage: "arrow.up") } }
                        ForEach(filas) { f in renglon(f, l) }
                    }.safeAreaInset(edge: .bottom) { Text(cuenta(l)).font(.footnote).foregroundStyle(.secondary).padding(10).frame(maxWidth: .infinity).background(.bar) }
                } else if falla { Text("No se pudo ver por dentro. Se puede aceptar completo.").multilineTextAlignment(.center).padding(30) }
                else { ProgressView() }
            }
            .navigationTitle("Qué trae").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Listo") { guardar(); cerrar() }.disabled(l.map { !$0.isEmpty && no.count >= $0.count } ?? false) } }
        }.navigationViewStyle(.stack).tint(.jamaica)
        .task {
            guard l == nil else { return }
            let x = await e.contenido(i); l = x; falla = x == null
            if let x = x, let q = quiere[i] { no = Set(x.indices).subtracting(q) }
        }
    }
    private func renglon(_ f: Fila, _ l: [(String, Int64)]) -> some View {
        let quitados = f.cuales.filter { no.contains($0) }.count, bytes = f.cuales.reduce(Int64(0)) { $0 + l[$1].1 }
        return HStack(spacing: 12) {
            Button { if quitados == 0 { no.formUnion(f.cuales) } else { no.subtract(f.cuales) } } label: { Image(systemName: quitados == 0 ? "checkmark.circle.fill" : quitados == f.cuales.count ? "circle" : "minus.circle.fill").font(.title3).foregroundStyle(quitados == f.cuales.count ? Color.secondary : Color.jamaica) }.buttonStyle(.plain)
            Button { if f.carpeta { dentro = f.id } else if quitados == 0 { no.formUnion(f.cuales) } else { no.subtract(f.cuales) } } label: {
                HStack { Image(systemName: f.carpeta ? "folder" : "doc").foregroundStyle(Color.jamaica); Text(f.carpeta ? String(f.n.dropLast()) : f.n).lineLimit(2); Spacer(); Text(peso(bytes)).font(.caption).foregroundStyle(.secondary) }.contentShape(Rectangle())
            }.buttonStyle(.plain)
        }
    }
    private func subir() { let p = dentro.dropLast(); dentro = p.lastIndex(of: "/").map { String(p[...$0]) } ?? "" }
    private func cuenta(_ l: [(String, Int64)]) -> String {
        let q = l.indices.filter { !no.contains($0) }, b = q.reduce(Int64(0)) { $0 + l[$1].1 }
        return no.isEmpty ? "Todo, \(peso(b)) ya descomprimido" : "\(q.count) de \(l.count), \(peso(b)) ya descomprimido"
    }
    private func guardar() { guard let l = l else { return }; quiere[i] = no.isEmpty ? nil : Set(l.indices).subtracting(no) }
}

// MARK: Escanear a PDF

/// La cámara de documentos del iPhone; las hojas salen juntas en un PDF.
@MainActor final class Escaner: NSObject, VNDocumentCameraViewControllerDelegate {
    private let listo: ([Fuente]) -> Void
    init(_ f: @escaping ([Fuente]) -> Void) { listo = f }
    static func abrir(_ f: @escaping ([Fuente]) -> Void) {
        guard VNDocumentCameraViewController.isSupported else { Zas.yo.aviso = "Este aparato no puede escanear"; return }
        let v = VNDocumentCameraViewController(), d = Escaner(f); Elegir.guarda = d; v.delegate = d; Elegir.mostrar(v)
    }
    func documentCameraViewController(_ c: VNDocumentCameraViewController, didFinishWith s: VNDocumentCameraScan) {
        c.dismiss(animated: true)
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd HH.mm"
        let u = Elegir.cache("Escaneo \(f.string(from: Date())).pdf"), hoja = CGRect(x: 0, y: 0, width: 612, height: 792)
        let d = UIGraphicsPDFRenderer(bounds: hoja).pdfData { p in
            for i in 0..<s.pageCount {
                // Cada hoja se guarda en JPG: sin eso el PDF pesa muchísimo
                let original = s.imageOfPage(at: i), k = min(1, 1700 / max(original.size.width, original.size.height))
                let chico = CGSize(width: original.size.width * k, height: original.size.height * k)
                let formato = UIGraphicsImageRendererFormat(); formato.scale = 1
                let jpg = UIGraphicsImageRenderer(size: chico, format: formato).jpegData(withCompressionQuality: 0.72) { _ in original.draw(in: CGRect(origin: .zero, size: chico)) }
                guard let img = UIImage(data: jpg) else { continue }
                let ancho = hoja.width, alto = ancho * img.size.height / img.size.width
                p.beginPage(withBounds: CGRect(x: 0, y: 0, width: ancho, height: alto), pageInfo: [:])
                img.draw(in: CGRect(x: 0, y: 0, width: ancho, height: alto))
            }
        }
        guard (try? d.write(to: u)) != nil, let x = Fuente.archivo(u, clase: "archivo") else { Zas.yo.aviso = "No se pudo guardar el PDF"; return }
        listo([x])
    }
    func documentCameraViewControllerDidCancel(_ c: VNDocumentCameraViewController) { c.dismiss(animated: true) }
    func documentCameraViewController(_ c: VNDocumentCameraViewController, didFailWithError error: Error) { c.dismiss(animated: true); Zas.yo.aviso = "No se pudo usar la cámara" }
}

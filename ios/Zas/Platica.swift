import AVFoundation
import SwiftUI

struct Mensaje: Codable, Identifiable, Equatable { var x: String, mio: Bool, texto: String?, item: Item?, lugar: String?, cuando: Date
    /// 0 en camino, 1 entregado, 2 no llegó, 3 el otro tiene una versión vieja, 4 esperando en el buzón.
    var estado: Int
    var id: String { x }; var voz: Bool { item?.m == "audio/mp4" } }
struct Platica: Codable, Identifiable, Equatable { var id: String, nombre: String, tipo: String, l: [Mensaje] = [], sinLeer = 0 }

/// Las pláticas viven solo en los dos aparatos. Lo que no se pudo entregar sale solo cuando el otro aparece.
@MainActor final class Platicas: ObservableObject {
    @Published var todas: [String: Platica] = [:] { didSet { let n = todas.values.reduce(0) { $0 + $1.sinLeer }; DispatchQueue.main.async { if Zas.yo.nuevos != n { Zas.yo.nuevos = n } } } }
    /// La que está en pantalla.
    var abierta: String?
    private var va: Set<String> = [], intentos: [String: Date] = [:]; private static let cola = DispatchQueue(label: "zas.platicas")
    private static var u: URL { Guardado.interno.appendingPathComponent("platicas.json") }
    init() { todas = Dictionary(((try? JSONDecoder().decode([Platica].self, from: Data(contentsOf: Platicas.u))) ?? []).map { ($0.id, $0) }) { a, _ in a } }
    func guardar() { let l = todas.values.map { p -> Platica in var q = p; q.l = Array(p.l.suffix(400)); return q }, u = Platicas.u; Platicas.cola.async { try? JSONEncoder().encode(l).write(to: u, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) } }

    func con(_ id: String, _ n: String, _ t: String) { if todas[id] == nil { todas[id] = Platica(id: id, nombre: n, tipo: t) } else if !n.isEmpty, todas[id]!.nombre != n { todas[id]!.nombre = n } }
    func leida(_ id: String) { if (todas[id]?.sinLeer ?? 0) > 0 { todas[id]!.sinLeer = 0; guardar() } }
    func borrar(_ id: String) { todas[id] = nil; guardar() }
    private func poner(_ id: String, _ x: String, _ e: Int) { if let i = todas[id]?.l.firstIndex(where: { $0.x == x }) { todas[id]!.l[i].estado = e } }
    func esperaEnBuzon(_ id: String, _ x: String) { if todas[id]?.l.first(where: { $0.x == x })?.estado == 0 { poner(id, x, 4); guardar() } }
    /// El otro contestó que ya los tiene.
    func entregados(_ id: String, _ xs: Set<String>) { for x in xs { poner(id, x, 1) }; guardar() }

    func mandar(_ id: String, _ t: String) { let v = t.trimmingCharacters(in: .whitespacesAndNewlines); if v.isEmpty { return }; todas[id]?.l.append(Mensaje(x: azar(6).hex, mio: true, texto: String(v.prefix(20_000)), item: nil, lugar: nil, cuando: Date(), estado: 0)); guardar(); intentos[id] = nil; empujar(id); if Zas.yo.equipos[String(id.prefix(12))] == nil { Lejos.yo.dejar(id) } }
    func mandarCosas(_ id: String, _ l: [Fuente]) {
        guard let e = Zas.yo.equipos[String(id.prefix(12))] else { Zas.yo.aviso = "\(todas[id]?.nombre ?? "") no está cerca. Los archivos salen cuando los dos están presentes"; return }
        for f in l { if f.item.c == "texto" || f.item.c == "enlace" { mandar(id, f.item.v ?? ""); continue }
            let x = azar(6).hex; todas[id]?.l.append(Mensaje(x: x, mio: true, texto: f.item.enOferta ? f.item.v : nil, item: f.item, lugar: Origen.de(f), cuando: Date(), estado: 0))
            Zas.yo.enviar(e, [f], Modo(chat: true)) { [weak self] t in self?.poner(id, x, t.estado == .listo ? 1 : 2); self?.guardar() } }
        guardar()
    }
    func reintentar(_ id: String, _ m: Mensaje) {
        guard m.estado == 2 else { return }; if m.item == nil { poner(id, m.x, 0); intentos[id] = nil; empujar(id); return }
        guard let i = m.item, let f = Origen.abrir(i, m.lugar ?? "") else { Zas.yo.aviso = "Ya no se puede leer. Mándalo otra vez"; return }; todas[id]?.l.removeAll { $0.x == m.x }; mandarCosas(id, [f])
    }
    func aparecio(_ e: Equipo) { if todas[e.id] != nil { empujar(e.id) } }
    private func empujar(_ id: String) {
        guard let e = Zas.yo.equipos[String(id.prefix(12))], let p = todas[id], !va.contains(id), Date().timeIntervalSince(intentos[id] ?? .distantPast) > 15 else { return }
        let pend = p.l.filter { $0.mio && $0.item == nil && ($0.estado == 0 || $0.estado == 4) }; if pend.isEmpty { return }; va.insert(id); intentos[id] = Date()
        Task { var r: String?; do { r = try await Zas.yo.nodo.platicar(try await Zas.yo.canal(e), pend.map { Recado(x: $0.x, texto: $0.texto ?? "", cuando: Int64($0.cuando.timeIntervalSince1970 * 1000)) }) } catch { Bitacora.pon("mensaje: \(error.localizedDescription)"); Lejos.yo.dejar(id) }
            va.remove(id); if let r = r { pend.forEach { poner(id, $0.x, r == "si" ? 1 : r == "viejo" ? 3 : 2) }; guardar(); if r == "no" { Zas.yo.aviso = "\(p.nombre) no está recibiendo mensajes tuyos" }; intentos[id] = nil; empujar(id) } }
    }
    private func aviso(_ id: String, _ t: String) { if abierta == id, UIApplication.shared.applicationState == .active { Sonidos.llego(); return }; todas[id]?.sinLeer += 1; if UIApplication.shared.applicationState != .active { Zas.yo.notificar(todas[id]?.nombre ?? "", t) } else { Sonidos.llego() } }
    func llegan(_ q: Persona, _ l: [Recado]) {
        con(q.id, q.nombre, q.tipo); let n = l.filter { r in !todas[q.id]!.l.contains { $0.x == r.x } }; if n.isEmpty { return }
        todas[q.id]!.l += n.map { Mensaje(x: $0.x, mio: false, texto: $0.texto, item: nil, lugar: nil, cuando: Date(), estado: 1) }; aviso(q.id, n.last!.texto); guardar()
    }
    /// Un archivo o una nota de voz que venía en la plática.
    func llego(_ t: Traspaso) {
        let q = t.con; con(q.id, q.nombre, q.tipo); if todas[q.id]!.l.contains(where: { $0.x == t.x + "0" }) { return }
        for (i, x) in t.items.enumerated() where !t.omitidos.contains(i) { todas[q.id]!.l.append(Mensaje(x: t.x + "\(i)", mio: false, texto: x.v, item: x, lugar: t.lugares[i], cuando: Date(), estado: 1)) }
        aviso(q.id, t.items[0].m == "audio/mp4" ? "Nota de voz" : resumen(t.items)); guardar()
    }
}

/// Grabar y oír notas de voz.
@MainActor final class Voz: NSObject, ObservableObject, AVAudioPlayerDelegate {
    static let yo = Voz(); private var r: AVAudioRecorder?, p: AVAudioPlayer?, reloj: Timer?
    @Published var desde: Date?
    @Published var tocando: String?
    @Published var avance = 0.0
    @Published var segundos = 0
    func grabar() {
        AVAudioSession.sharedInstance().requestRecordPermission { ok in Task { @MainActor in
            guard ok else { Zas.yo.aviso = "Permite el micrófono en Ajustes para grabar una nota de voz"; return }; self.callar(); let s = AVAudioSession.sharedInstance()
            do { try s.setCategory(.playAndRecord, options: [.defaultToSpeaker, .allowBluetooth]); try s.setActive(true); let x = try AVAudioRecorder(url: Elegir.cache("nota.m4a"), settings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 44_100, AVNumberOfChannelsKey: 1, AVEncoderBitRateKey: 64_000]); guard x.record(forDuration: 600) else { throw Falla.fuente("") }
                self.r = x; self.desde = Date(); self.segundos = 0; UIImpactFeedbackGenerator(style: .medium).impactOccurred(); self.reloj = Timer.scheduledTimer(withTimeInterval: 0.25, repeats: true) { _ in Task { @MainActor in if let d = self.desde { self.segundos = Int(Date().timeIntervalSince(d)) } } }
            } catch { Zas.yo.aviso = "No se pudo usar el micrófono" } } }
    }
    /// Devuelve la nota, o nil si se descartó o duró casi nada.
    func parar(_ guardar: Bool) -> Fuente? {
        guard let x = r, let d = desde else { return nil }; r = nil; desde = nil; reloj?.invalidate(); x.stop(); soltar(); let u = x.url
        if !guardar || Date().timeIntervalSince(d) < 0.7 { try? FileManager.default.removeItem(at: u); if guardar { Zas.yo.aviso = "Quedó muy corta. Toca el micrófono, habla y luego manda" }; return nil }
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd HH.mm.ss"; let s = ((try? FileManager.default.attributesOfItem(atPath: u.path))?[.size] as? NSNumber)?.int64Value ?? 0
        return s > 0 ? Fuente(item: Item(n: "Notas de voz/Nota \(f.string(from: Date())).m4a", s: s, m: "audio/mp4", c: "archivo"), url: u) : nil
    }
    private func soltar() { if !Despierto.yo.activo { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) } }
    func tocar(_ m: Mensaje) {
        if tocando == m.x { callar(); return }; callar(); guard let u = m.mio ? m.item.flatMap({ Origen.abrir($0, m.lugar ?? "")?.url }) : Guardado.url(m.lugar) else { Zas.yo.aviso = "Ya no está en el iPhone"; return }
        try? AVAudioSession.sharedInstance().setCategory(.playback); try? AVAudioSession.sharedInstance().setActive(true)
        guard let x = try? AVAudioPlayer(contentsOf: u), x.play() else { Zas.yo.aviso = "No se pudo reproducir"; return }; x.delegate = self; p = x; tocando = m.x
        reloj = Timer.scheduledTimer(withTimeInterval: 0.08, repeats: true) { _ in Task { @MainActor in if let q = self.p { self.avance = q.currentTime / max(0.1, q.duration) } } }
    }
    func callar() { guard p != nil else { return }; reloj?.invalidate(); p?.stop(); p = nil; tocando = nil; avance = 0; soltar() }
    nonisolated func audioPlayerDidFinishPlaying(_ q: AVAudioPlayer, successfully s: Bool) { Task { @MainActor in self.callar() } }
}

struct Charlas: View {
    @EnvironmentObject var z: Zas; @ObservedObject var p: Platicas; @State private var va: String?; @State private var llamar = false
    private var l: [Platica] { p.todas.values.filter { !$0.l.isEmpty }.sorted { $0.l.last!.cuando > $1.l.last!.cuando } }
    @ObservedObject private var sala = SalaZas.yo
    private var cerca: [Equipo] { let ya = Set(l.map(\.id)); return z.equipos.values.filter { $0.id.count == 16 && !ya.contains($0.id) }.sorted { $0.nombre < $1.nombre } }
    var body: some View {
        Group { List { Section { Button { llamar = true } label: { cajon("phone.and.waveform", "Walkie-talkie", sala.activa ? "Abierto. Toca para volver" : "Habla y escribe con los de cerca") }.foregroundStyle(.primary)
                    NavigationLink { ListaV() } label: { cajon("checklist", "Lista compartida", "Mandado y pendientes entre tus aparatos") } }
                if l.isEmpty && cerca.isEmpty { Section { Text("Aquí van a salir los aparatos que se encuentren, por Wi-Fi o Bluetooth.").foregroundStyle(.secondary) } }
                if !l.isEmpty { Section { ForEach(l) { q in fila(q) } } }; if !cerca.isEmpty { Section("Están cerca") { ForEach(cerca) { e in nuevo(e) } } } } }
        .sheet(isPresented: $llamar) { LlamarV().environmentObject(z).tint(.jamaica) }
        .navigationTitle("Chat").onAppear { ir() }.onChange(of: z.abrirChat) { _ in ir() }
        .background(NavigationLink(isActive: Binding(get: { va != nil }, set: { if !$0 { va = nil } })) { if let i = va { Charla(p: p, id: i) } } label: { EmptyView() }.hidden())
    }
    private func cajon(_ i: String, _ t: String, _ d: String) -> some View { HStack(spacing: 14) { Image(systemName: i).font(.title2).foregroundStyle(Color.jamaica).frame(width: 34); VStack(alignment: .leading, spacing: 2) { Text(t).font(.body.weight(.medium)); Text(d).font(.subheadline).foregroundStyle(.secondary) } }.padding(.vertical, 3) }
    private func ir() { if let i = z.abrirChat { z.abrirChat = nil; DispatchQueue.main.async { va = i } } }
    private func nuevo(_ e: Equipo) -> some View { Button { p.con(e.id, e.nombre, e.tipo); va = e.id } label: { HStack(spacing: 14) { Circulo(id: e.id, tipo: e.tipo, lado: 46); Text(e.nombre).font(.body.weight(.medium)) } }.foregroundStyle(.primary) }
    private func fila(_ q: Platica) -> some View {
        let m = q.l.last!, t = (m.mio ? "Tú: " : "") + (m.voz ? "Nota de voz" : m.texto ?? m.item.map { resumen([$0]) } ?? "")
        return Button { va = q.id } label: { HStack(spacing: 14) { Circulo(id: q.id, tipo: q.tipo, lado: 50).opacity(z.equipos[String(q.id.prefix(12))] == nil ? 0.5 : 1)
            VStack(alignment: .leading, spacing: 3) { HStack { Text(q.nombre).font(.body.weight(.semibold)).lineLimit(1); Spacer(); Text(m.cuando.formatted(.relative(presentation: .named))).font(.caption).foregroundStyle(.secondary) }
                HStack { Text(t).font(.subheadline).foregroundStyle(q.sinLeer > 0 ? .primary : .secondary).lineLimit(1); Spacer(); if q.sinLeer > 0 { Text("\(q.sinLeer)").font(.caption.weight(.bold)).foregroundStyle(.white).padding(.horizontal, 7).padding(.vertical, 2).background(Color(0xD3224C), in: Capsule()) } } } } }
            .foregroundStyle(.primary).swipeActions { Button("Borrar", role: .destructive) { p.borrar(q.id) } }
    }
}

struct Vacio: View { let i: String, t: String, d: String
    var body: some View { VStack(spacing: 10) { Image(systemName: i).font(.system(size: 44)).foregroundStyle(Color.jamaica); Text(t).font(.title3.weight(.semibold)); Text(d).font(.subheadline).foregroundStyle(.secondary) }.multilineTextAlignment(.center).padding(36).frame(maxWidth: 460).frame(maxWidth: .infinity, maxHeight: .infinity).background(Color(.systemGroupedBackground)) } }

struct Charla: View {
    @EnvironmentObject var z: Zas; @ObservedObject var p: Platicas; let id: String; @StateObject private var v = Voz.yo; @State private var t = ""; @FocusState private var foco: Bool
    private var q: Platica { p.todas[id] ?? Platica(id: id, nombre: "", tipo: "") }
    private var aqui: Equipo? { z.equipos[String(id.prefix(12))] }
    var body: some View {
        VStack(spacing: 0) {
            if q.l.isEmpty { Vacio(i: "bubble.left.and.bubble.right", t: "Escríbele a \(q.nombre)", d: Lejos.yo.puede(id) ? "Va cifrado de un aparato al otro. Si está lejos, el texto le llega cuando agarre internet." : "Va cifrado de un aparato al otro. Si se aleja, el mensaje sale solo cuando vuelva a estar cerca.") } else { lista }
            Divider(); barra
        }
        .navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .principal) { VStack(spacing: 0) { Text(q.nombre).font(.headline); Text(aqui == nil ? "No está cerca" : aqui!.punto != nil || aqui!.porQr ? "Cerca" : "Por Bluetooth").font(.caption).foregroundStyle(.secondary) } }
            ToolbarItem(placement: .navigationBarTrailing) { if let e = aqui, e.tipo != "nube" { Button { SalaZas.yo.invitar(e) } label: { Label("Walkie-talkie", systemImage: "phone.and.waveform") } } } }
        .onAppear { p.abierta = id; p.leida(id) }.onDisappear { p.abierta = nil; _ = v.parar(false); v.callar() }.onChange(of: q.l.count) { _ in p.leida(id) }
    }
    private var lista: some View {
        ScrollViewReader { s in ScrollView { LazyVStack(spacing: 6) { ForEach(q.l) { m in Burbuja(p: p, id: id, m: m, ultimo: m.x == q.l.last { $0.mio }?.x, cerca: aqui != nil, v: v).id(m.x).transition(.move(edge: .bottom).combined(with: .opacity)) } }.padding(12).animation(.spring(response: 0.35, dampingFraction: 0.8), value: q.l.count) }
            .background(Color(.systemGroupedBackground)).onAppear { s.scrollTo(q.l.last?.x, anchor: .bottom) }.onChange(of: q.l.last?.x) { x in withAnimation { s.scrollTo(x, anchor: .bottom) } }.onChange(of: foco) { _ in DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { withAnimation { s.scrollTo(q.l.last?.x, anchor: .bottom) } } } }
    }
    @ViewBuilder private var barra: some View {
        HStack(alignment: .bottom, spacing: 10) {
            if v.desde != nil {
                Button { _ = v.parar(false) } label: { Image(systemName: "trash").font(.title3).frame(width: 40, height: 40) }.accessibilityLabel("Descartar")
                HStack(spacing: 10) { Circle().fill(Color.red).frame(width: 10, height: 10).opacity(v.segundos % 2 == 0 ? 1 : 0.35).animation(.easeInOut(duration: 0.6), value: v.segundos); Text("Grabando \(v.segundos / 60):\(String(format: "%02d", v.segundos % 60))").monospacedDigit(); Spacer() }.padding(.horizontal, 16).frame(height: 40).background(Color(.secondarySystemFill), in: Capsule())
                Button { if let f = v.parar(true) { p.mandarCosas(id, [f]) } } label: { Image(systemName: "arrow.up.circle.fill").font(.system(size: 36)) }.accessibilityLabel("Mandar la nota")
            } else {
                Menu { OpcionesMenu(a: { l in p.mandarCosas(id, l) }) } label: { Image(systemName: "plus").font(.title3).frame(width: 40, height: 40) }.accessibilityLabel("Mandar un archivo")
                campo
                if t.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { Button { if aqui == nil { z.aviso = "\(q.nombre) no está cerca. Las notas de voz salen cuando los dos están presentes" } else { v.grabar() } } label: { Image(systemName: "mic").font(.title3).frame(width: 40, height: 40) }.accessibilityLabel("Grabar nota de voz") }
                else { Button { p.mandar(id, t); t = "" } label: { Image(systemName: "arrow.up.circle.fill").font(.system(size: 36)) }.accessibilityLabel("Mandar") }
            }
        }.padding(.horizontal, 12).padding(.vertical, 8).background(.bar)
    }
    @ViewBuilder private var campo: some View { Group { if #available(iOS 16, *) { TextField("Mensaje", text: $t, axis: .vertical).lineLimit(1...5) } else { TextField("Mensaje", text: $t) } }.focused($foco).padding(.horizontal, 15).padding(.vertical, 9).background(Color(.secondarySystemFill), in: RoundedRectangle(cornerRadius: 20, style: .continuous)) }
}
private struct Burbuja: View {
    @ObservedObject var p: Platicas; let id: String, m: Mensaje, ultimo: Bool, cerca: Bool; @ObservedObject var v: Voz
    var body: some View {
        VStack(alignment: m.mio ? .trailing : .leading, spacing: 3) {
            Button(action: tocar) { dentro.foregroundStyle(m.mio ? Color.white : .primary).background(m.mio ? Color(0xD3224C) : Color(.secondarySystemGroupedBackground)).clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous)) }.buttonStyle(.plain)
                .contextMenu { if let t = m.texto { Button { UIPasteboard.general.string = t } label: { Label("Copiar", systemImage: "doc.on.doc") } } }
            if let e = estado { Text(e).font(.caption2).foregroundStyle(m.estado > 1 ? .red : .secondary).padding(.horizontal, 6) }
        }.frame(maxWidth: .infinity, alignment: m.mio ? .trailing : .leading).padding(m.mio ? .leading : .trailing, 50)
    }
    private var estado: String? { if !m.mio { return nil }; switch m.estado { case 0: return m.item != nil || cerca ? "Mandando" : Lejos.yo.puede(id) ? "Sale cuando haya internet" : "Sale cuando esté cerca"; case 4: return "Le llega cuando tenga internet"; case 2: return "No llegó. Toca para mandarlo otra vez"; case 3: return "Tiene una versión vieja de Zas"; default: return ultimo ? "Entregado" : nil } }
    @ViewBuilder private var dentro: some View {
        if m.voz { HStack(spacing: 10) { Image(systemName: v.tocando == m.x ? "pause.fill" : "play.fill").font(.title3).frame(width: 26); ProgressView(value: v.tocando == m.x ? min(1, v.avance) : 0).tint(m.mio ? .white : .jamaica).frame(width: 130); Text("Voz").font(.caption) }.padding(.horizontal, 14).padding(.vertical, 12).accessibilityLabel("Nota de voz") }
        else if let i = m.item, !i.enOferta { if i.c == "foto" || i.c == "video" { FotoChat(m: m, i: i) } else { HStack(spacing: 10) { Image(systemName: iconoClase(i.c)); VStack(alignment: .leading) { Text(i.corto).lineLimit(2); Text(peso(i.s)).font(.caption).opacity(0.75) } }.padding(.horizontal, 14).padding(.vertical, 10) } }
        else { Text(m.item?.c == "lugar" ? "Ubicación" : m.item?.c == "wifi" ? "Red Wi-Fi \(m.item!.n)" : m.texto ?? "").multilineTextAlignment(.leading).padding(.horizontal, 14).padding(.vertical, 9) }
    }
    private func tocar() {
        if m.estado == 2 { p.reintentar(id, m); return }; if m.voz { v.tocar(m); return }
        if let i = m.item { if m.mio && !i.enOferta { if let u = Origen.abrir(i, m.lugar ?? "")?.url { Acciones.ver(u) } } else { Acciones.abrir(i, m.lugar) } } else if let t = m.texto, t.range(of: "^https?://\\S+$", options: .regularExpression) != nil { Acciones.abrir(Item(n: "", c: "enlace", v: t), nil) }
    }
}
private struct FotoChat: View { let m: Mensaje, i: Item; @State private var img: UIImage?
    var body: some View { ZStack { Color(.tertiarySystemFill); if let x = img { Image(uiImage: x).resizable().scaledToFill() } else { Image(systemName: iconoClase(i.c)).font(.title) } }.frame(width: 210, height: 210).clipped().task {
        if m.mio { if let u = Origen.abrir(i, m.lugar ?? "")?.url { let c = i.c; img = await Task.detached { Miniaturas.de(u, c, 420) }.value } } else { let u = Miniaturas.archivo(String(m.x.dropLast()), Int(String(m.x.suffix(1))) ?? 0); img = await Task.detached { UIImage(contentsOfFile: u.path) }.value } } } }

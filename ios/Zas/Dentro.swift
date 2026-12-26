import AVKit
import LocalAuthentication
import SwiftUI
import UniformTypeIdentifiers

func tiempo(_ s: Int) -> String { s < 60 ? "\(s) segundos" : s < 3600 ? (s < 120 ? "1 minuto" : "\(s / 60) minutos") : s < 86400 ? (s < 7200 ? "1 hora" : "\(s / 3600) horas") : s < 172_800 ? "1 día" : "\(s / 86400) días" }
struct Pastilla: ButtonStyle { let puesta: Bool; func makeBody(configuration c: Configuration) -> some View { c.label.font(.subheadline.weight(.medium)).lineLimit(1).padding(.horizontal, 14).padding(.vertical, 9).foregroundStyle(puesta ? Color.white : .primary).background(puesta ? AnyShapeStyle(Color(0xD3224C)) : AnyShapeStyle(Color(.tertiarySystemFill)), in: Capsule()).scaleEffect(c.isPressed ? 0.95 : 1).animation(.spring(response: 0.25), value: c.isPressed) } }
extension Zas { func irAlChat(_ e: Equipo) { platicas.con(e.id, e.nombre, e.tipo); abrirChat = e.id; pagina = 1 } }

struct BorraV: View {
    @EnvironmentObject var z: Zas; @Environment(\.dismiss) private var cerrar; private let l: [(Int, String)] = [(0, "No, que se quede"), (10, "Se ve 10 segundos"), (60, "Se ve 1 minuto"), (3600, "Se ve 1 hora"), (86400, "Se ve 1 día")]
    var body: some View { NavigationView { Form { Section { ForEach(l, id: \.0) { s, t in Button { z.borra = s; cerrar() } label: { HStack { Text(t); Spacer(); if z.borra == s { Image(systemName: "checkmark").foregroundStyle(Color.jamaica) } } }.foregroundStyle(.primary) } } footer: { Text("Se ve dentro de Zas, no cae en Fotos y se borra al acabarse el tiempo. En Android no deja tomar captura; en iPhone eso no se puede impedir, y nadie evita que le tomen foto a la pantalla con otro teléfono.") } }
        .navigationTitle("Que se borre solo").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cerrar") { cerrar() } } } }.navigationViewStyle(.stack).media() }
}

// MARK: Ver antes de bajar

/// Un video que todavía está en el otro teléfono: se pide por pedazos, solo lo que se va viendo.
final class VideoLejos: NSObject, AVAssetResourceLoaderDelegate { let e: Entrante, i: Int, item: Item; init(_ e: Entrante, _ i: Int) { self.e = e; self.i = i; item = e.traspaso.items[i] }
    func pieza() -> AVPlayerItem { let a = AVURLAsset(url: URL(string: "zasver://video/\(i).\((item.n as NSString).pathExtension.isEmpty ? "mp4" : "mov")")!); a.resourceLoader.setDelegate(self, queue: DispatchQueue(label: "zas.video")); return AVPlayerItem(asset: a) }
    func resourceLoader(_ l: AVAssetResourceLoader, shouldWaitForLoadingOfRequestedResource r: AVAssetResourceLoadingRequest) -> Bool {
        if let c = r.contentInformationRequest { c.contentType = UTType(mimeType: item.m)?.identifier ?? UTType.mpeg4Movie.identifier; c.contentLength = item.s; c.isByteRangeAccessSupported = true }
        guard let d = r.dataRequest else { r.finishLoading(); return true }
        let s = item.s, fin = d.requestsAllDataToEndOfResource ? s : min(s, d.requestedOffset + Int64(d.requestedLength)); var p = d.requestedOffset
        Task { while p < fin && !r.isCancelled { guard let x = await e.trozo(i, p, Int(min(256 * 1024, fin - p))) else { r.finishLoading(with: Falla.red("se cortó")); return }; d.respond(with: x); p += Int64(x.count) }; if !r.isCancelled { r.finishLoading() } }
        return true
    }
}
struct VerAntesV: View {
    let e: Entrante; @Binding var no: Set<Int>; @Environment(\.dismiss) private var cerrar; @State private var grande: Cual?; private struct Cual: Identifiable { let id: Int }
    private var l: [Int] { e.traspaso.items.indices.filter { ["foto", "video"].contains(e.traspaso.items[$0].c) } }
    var body: some View {
        NavigationView { ScrollView { LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 6)], spacing: 6) { ForEach(l, id: \.self) { i in Celda(e: e, i: i, si: !no.contains(i), marca: { marcar(i) }, abrir: { grande = Cual(id: i) }) } }.padding(8) }
            .safeAreaInset(edge: .bottom) { Text("\(l.filter { !no.contains($0) }.count) de \(l.count) marcadas. Todavía no se descarga nada.").font(.footnote).foregroundStyle(.secondary).padding(10).frame(maxWidth: .infinity).background(.bar) }
            .navigationTitle("De \(e.traspaso.con.nombre)").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { let faltan = l.contains { no.contains($0) }; Button(faltan ? "Todas" : "Ninguna") { no = faltan ? no.subtracting(l) : no.union(l) } }; ToolbarItem(placement: .confirmationAction) { Button("Listo") { cerrar() } } }
        }.navigationViewStyle(.stack).fullScreenCover(item: $grande) { q in GrandeV(e: e, l: l, i: q.id, no: $no, marcar: marcar) }.onAppear { if l.count == 1 { grande = Cual(id: l[0]) } }
    }
    private func marcar(_ i: Int) { UISelectionFeedbackGenerator().selectionChanged(); if no.contains(i) { no.remove(i) } else { no.insert(i) } }
    private struct Celda: View { let e: Entrante, i: Int, si: Bool, marca: () -> Void, abrir: () -> Void; @State private var img: UIImage?
        var body: some View { let x = e.traspaso.items[i]
            Color(.tertiarySystemFill).aspectRatio(1, contentMode: .fit).overlay { if let m = img { Image(uiImage: m).resizable().scaledToFill().opacity(si ? 1 : 0.4) } else { Image(systemName: iconoClase(x.c)).font(.title2).foregroundStyle(Color.jamaica) } }.clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .overlay(alignment: .bottomLeading) { if x.c == "video" { Image(systemName: "play.fill").font(.footnote).foregroundStyle(.white).padding(7).background(.black.opacity(0.55), in: Circle()).padding(6) } }
                .contentShape(Rectangle()).onTapGesture(perform: abrir).accessibilityLabel(x.corto)
                .overlay(alignment: .topTrailing) { Button(action: marca) { Image(systemName: si ? "checkmark.circle.fill" : "circle").font(.title2).symbolRenderingMode(.palette).foregroundStyle(.white, si ? Color(0xD3224C) : .black.opacity(0.4)).padding(6) }.accessibilityLabel(si ? "Quitar \(x.corto)" : "Escoger \(x.corto)") }
                .scaleEffect(si ? 1 : 0.9).animation(.spring(response: 0.3, dampingFraction: 0.65), value: si).task { if img == nil { img = VerAntesV.imagen(await e.ver(i, 320)) } } }
    }
    static func imagen(_ d: Data?) -> UIImage? { guard let d = d, let s = CGImageSourceCreateWithData(d as CFData, nil) else { return nil }; return CGImageSourceCreateThumbnailAtIndex(s, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: 2000] as CFDictionary).map { UIImage(cgImage: $0) } }
}
private struct GrandeV: View {
    let e: Entrante, l: [Int]; @State var i: Int; @Binding var no: Set<Int>; let marcar: (Int) -> Void; @Environment(\.dismiss) private var cerrar
    var body: some View {
        ZStack(alignment: .top) { Color.black.ignoresSafeArea(); TabView(selection: $i) { ForEach(l, id: \.self) { k in Hoja1(e: e, i: k, viva: k == i).tag(k) } }.tabViewStyle(.page(indexDisplayMode: .never)).ignoresSafeArea()
            HStack { Button { cerrar() } label: { Image(systemName: "xmark").frame(width: 44, height: 44) }.accessibilityLabel("Cerrar"); Spacer(); if l.count > 1 { Button { marcar(i) } label: { Label(no.contains(i) ? "Escoger" : "Escogida", systemImage: no.contains(i) ? "circle" : "checkmark.circle.fill").frame(height: 44) } } }.font(.body.weight(.semibold)).foregroundStyle(.white).padding(.horizontal, 12) }
    }
    private struct Hoja1: View { let e: Entrante, i: Int, viva: Bool; @State private var img: UIImage?; @State private var falla = false; @State private var v: VideoLejos?; @State private var pl: AVPlayer?
        var body: some View { let x = e.traspaso.items[i], bt = e.traspaso.via == "bluetooth"
            ZStack { if let p = pl { VideoPlayer(player: p) } else if let m = img { FotoZ(img: m) } else if falla { Text("No se pudo traer la vista").foregroundStyle(.white) } else { ProgressView().tint(.white) }
                if x.c == "video" && bt { VStack { Spacer(); Text("Por Bluetooth solo se ve un cuadro del video").font(.footnote).foregroundStyle(.white).padding(40) } } }
            .task { if img == nil { img = VerAntesV.imagen(await e.ver(i, 1600)); falla = img == nil } }
            .onAppear { poner(x, bt) }.onChange(of: viva) { _ in poner(x, bt) }.onDisappear { pl?.pause() } }
        private func poner(_ x: Item, _ bt: Bool) { guard x.c == "video", !bt else { return }; if viva { if pl == nil { let q = VideoLejos(e, i); v = q; pl = AVPlayer(playerItem: q.pieza()) }; try? AVAudioSession.sharedInstance().setCategory(.playback); pl?.play() } else { pl?.pause() } }
    }
}
struct FotoZ: View { let img: UIImage; @State private var z: CGFloat = 1; @State private var z0: CGFloat = 1
    var body: some View { Image(uiImage: img).resizable().scaledToFit().scaleEffect(z).gesture(MagnificationGesture().onChanged { z = min(6, max(1, z0 * $0)) }.onEnded { _ in z0 = z }).onTapGesture(count: 2) { withAnimation(.spring()) { z = z > 1 ? 1 : 2.5; z0 = z } }.frame(maxWidth: .infinity, maxHeight: .infinity) } }

// MARK: Lo que se borra solo y lo guardado con Face ID

private struct Contenido: View { let x: Reserva.Cosa, u: URL; @State private var img: UIImage?; @State private var pl: AVPlayer?
    var body: some View { Group {
        if x.item.c == "foto" { if let m = img { FotoZ(img: m) } else { ProgressView().tint(.white) } }
        else if x.item.c == "video" { if let p = pl { VideoPlayer(player: p) } }
        else { ScrollView { Text(x.item.v ?? x.item.corto + "\n" + peso(x.item.s)).font(.title3).foregroundStyle(.white).multilineTextAlignment(.center).padding(30).frame(maxWidth: .infinity) }.padding(.top, 80) }
    }.frame(maxWidth: .infinity, maxHeight: .infinity).task { if x.item.c == "foto" { let v = u; img = await Task.detached { Miniaturas.de(v, "foto", 2000) }.value } else if x.item.c == "video" { try? AVAudioSession.sharedInstance().setCategory(.playback); pl = AVPlayer(url: u); pl?.play() } }.onDisappear { pl?.pause() } }
}
/// El tiempo corre desde que se abre, aunque se cierre.
struct FugazV: View {
    @EnvironmentObject var z: Zas; let x: Reserva.Cosa; @State private var y: Reserva.Cosa?; @State private var queda = 1.0; @State private var graban = UIScreen.main.isCaptured; @Environment(\.scenePhase) private var fase
    var body: some View {
        ZStack(alignment: .top) { Color.black.ignoresSafeArea()
            if graban { Text("Deja de grabar la pantalla para poder verlo").foregroundStyle(.white).frame(maxHeight: .infinity) } else if let k = y, fase != .background { Contenido(x: k, u: z.reserva.archivo(k)) }
            HStack(spacing: 12) { ZStack { Circle().stroke(.white.opacity(0.25), lineWidth: 4); Circle().trim(from: 0, to: max(0, min(1, queda / Double(max(1, x.borra))))).stroke(.white, style: .init(lineWidth: 4, lineCap: .round)).rotationEffect(.degrees(-90)); Text(corto).font(.caption2.weight(.semibold)).monospacedDigit() }.frame(width: 44, height: 44); Text("De \(x.de)"); Spacer(); Button { z.fugaz = nil } label: { Image(systemName: "xmark").font(.body.weight(.semibold)).frame(width: 44, height: 44) }.accessibilityLabel("Cerrar") }.foregroundStyle(.white).padding(.horizontal, 14) }
        .onAppear { y = z.reserva.ver(x); medir() }.onReceive(NotificationCenter.default.publisher(for: UIScreen.capturedDidChangeNotification)) { _ in graban = UIScreen.main.isCaptured }
        .task { while !Task.isCancelled { medir(); if queda <= 0 { _ = z.reserva.limpiar(); z.fugaz = nil; z.aviso = "Se borró"; return }; try? await Task.sleep(nanoseconds: 60_000_000) } }
    }
    private func medir() { queda = y.map { Double($0.vence) / 1000 - Date().timeIntervalSince1970 } ?? Double(x.borra) }
    private var corto: String { let s = Int(queda.rounded(.up)); return s < 100 ? "\(s)" : s < 6000 ? "\(s / 60)m" : "\(s / 3600)h" }
}
struct AparteV: View {
    @EnvironmentObject var z: Zas; @State private var abierta = false; @State private var ver: Reserva.Cosa?; @Environment(\.scenePhase) private var fase
    var body: some View { let _ = z.nReserva; let l = z.reserva.lista().filter { $0.borra == 0 }
        Group { if !abierta { VStack(spacing: 18) { Vacio(i: "faceid", t: "Está cerrado", d: "Se abre con Face ID, Touch ID o el código de tu iPhone."); Button("Abrir") { pedir() }.buttonStyle(Lleno()).padding(20) }.background(Color(.systemGroupedBackground)) }
            else if l.isEmpty { Vacio(i: "faceid", t: "No hay nada guardado", d: "Cuando te manden algo delicado, enciende “Guardar con Face ID”. También puedes agregar algo tuyo.") }
            else { ScrollView { LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 12)], spacing: 12) { ForEach(l) { x in celda(x) } }.padding(16) }.background(Color(.systemGroupedBackground)) } }
        .overlay { if fase != .active && abierta { Color(.systemGroupedBackground).ignoresSafeArea() } }
        .navigationTitle("Con Face ID").navigationBarTitleDisplayMode(.inline).toolbar { if abierta { Menu { OpcionesMenu(a: guardar) } label: { Label("Agregar", systemImage: "plus") } } }
        .fullScreenCover(item: $ver) { x in VerAparte(x: x).environmentObject(z).tint(.jamaica) }
        .onAppear { if !abierta { pedir() } }.onDisappear { abierta = false }.onChange(of: fase) { f in if f == .background { ver = nil; abierta = false } }
    }
    private func celda(_ x: Reserva.Cosa) -> some View { Button { ver = x } label: { VStack(alignment: .leading, spacing: 0) { Mini(f: Fuente(item: x.item, url: z.reserva.archivo(x))).frame(height: 130).frame(maxWidth: .infinity).clipped(); VStack(alignment: .leading, spacing: 2) { Text(x.item.v ?? x.item.corto).font(.subheadline.weight(.medium)).lineLimit(1); Text("De \(x.de)").font(.caption).foregroundStyle(.secondary).lineLimit(1) }.padding(12) }.background(Color(.secondarySystemGroupedBackground)).clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous)) }.buttonStyle(Hundir()).foregroundStyle(.primary) }
    private func pedir() {
        let c = LAContext(); var e: NSError?; guard c.canEvaluatePolicy(.deviceOwnerAuthentication, error: &e) else { z.aviso = "Primero ponle código a tu iPhone en Ajustes"; return }
        c.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Abrir lo que guardaste") { ok, _ in Task { @MainActor in withAnimation(.spring()) { abierta = ok } } }
    }
    private func guardar(_ l: [Fuente]) { let r = z.reserva!, n = z.nombre; Task { let mal = await Task.detached { l.filter { (try? r.meter($0, n)) == nil }.count }.value; z.aviso = mal > 0 ? "No se pudieron leer \(mal)" : "Guardado. El original sigue donde estaba" } }
}
private struct VerAparte: View {
    @EnvironmentObject var z: Zas; let x: Reserva.Cosa; @Environment(\.dismiss) private var cerrar; @State private var borrar = false
    var body: some View { ZStack(alignment: .top) { Color.black.ignoresSafeArea(); Contenido(x: x, u: z.reserva.archivo(x)); HStack { Button { cerrar() } label: { Image(systemName: "xmark").frame(width: 44, height: 44) }.accessibilityLabel("Cerrar"); Text(x.item.v == nil ? x.item.corto : "Texto").lineLimit(1); Spacer() }.font(.body.weight(.semibold)).foregroundStyle(.white).padding(.horizontal, 12)
        VStack { Spacer(); HStack(spacing: 10) { Button("Borrar") { borrar = true }.buttonStyle(Lleno(suave: true)).environment(\.colorScheme, .dark); if x.item.enOferta { Button("Copiar") { UIPasteboard.general.string = x.item.v; z.aviso = "Copiado"; cerrar() }.buttonStyle(Lleno()) } else { Button("Sacar de aquí") { sacar() }.buttonStyle(Lleno()) } }.padding(16) } }
        .confirmationDialog("No queda copia en este iPhone.", isPresented: $borrar, titleVisibility: .visible) { Button("Borrar para siempre", role: .destructive) { z.reserva.quitar(x); cerrar() } } }
    private func sacar() { let r = z.reserva!, g = z.guardado, y = x; cerrar(); Task { do {
        let h = try g.abrir("aparte", y.item, 0), e = try FileHandle(forReadingFrom: r.archivo(y)); while let d = try e.read(upToCount: 1 << 20), !d.isEmpty { try h.write(contentsOf: d) }; try h.close(); try e.close()
        let l = try await g.terminar("aparte", y.item, y.id, 0); r.quitar(y); z.aviso = l == "fotos:" ? "Ya está en Fotos" : "Ya está en Archivos, carpeta Zas" } catch { z.aviso = "No se pudo sacar. Revisa el espacio" } } }
}

// MARK: Carpeta compartida

struct CarpetaV: View {
    @EnvironmentObject var z: Zas; @State private var quita: Carpeta.Cosa?
    var body: some View { let _ = z.nCarpeta; let l = z.comun.lista(), g = z.confianza.sorted { $0.value < $1.value }
        List {
            Section { if g.isEmpty { Text("Primero marca un aparato como de confianza: mantén el dedo sobre él en Compartir.").foregroundStyle(.secondary) }; ForEach(g, id: \.key) { k, n in Toggle(isOn: Binding(get: { z.carpetaCon.contains(k) }, set: { z.compartirCarpeta(k, $0) })) { VStack(alignment: .leading, spacing: 2) { Text(n); if z.carpetaCon.contains(k) { Text(estado(k)).font(.subheadline).foregroundStyle(.secondary) } } }.tint(.jamaica) } } header: { Text("Con quién") } footer: { Text("Lo que metas aquí aparece en los aparatos que marques, cuando estén en el mismo Wi-Fi con Zas abierta en este iPhone. También la encuentras en Archivos, en la carpeta Zas.") }
            Section { if l.isEmpty { Text("La carpeta está vacía").foregroundStyle(.secondary) }; ForEach(l) { x in fila(x) } }
        }.navigationTitle("Carpeta compartida").navigationBarTitleDisplayMode(.inline).toolbar { Menu { OpcionesMenu(a: agregar) } label: { Label("Agregar", systemImage: "plus") } }
        .confirmationDialog("También se quita de los demás aparatos.", isPresented: Binding(get: { quita != nil }, set: { if !$0 { quita = nil } }), titleVisibility: .visible) { Button("Quitar de todos", role: .destructive) { if let x = quita { z.comun.quitar(x.id) } } }
        .refreshable { z.compartirAhora() }
    }
    private func estado(_ k: String) -> String { ["no": "Falta que acepte en ese aparato", "viejo": "Tiene una versión vieja de Zas", "listo": "Al día"][z.estadoCarpeta[k] ?? ""] ?? "Se empareja cuando estén en el mismo Wi-Fi" }
    private func fila(_ x: Carpeta.Cosa) -> some View { let u = z.comun.archivo(x)
        return Button { Acciones.ver(u) } label: { HStack(spacing: 14) { Mini(f: Fuente(item: Item(n: x.a, s: x.s, m: x.m, d: x.d, c: x.c), url: u)).frame(width: 46, height: 46).clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous)); VStack(alignment: .leading, spacing: 2) { Text(x.a).lineLimit(2); Text("\(peso(x.s)), de \(x.de)").font(.subheadline).foregroundStyle(.secondary) } } }.foregroundStyle(.primary)
            .swipeActions { Button("Quitar") { quita = x }.tint(.red) }.swipeActions(edge: .leading) { Button("Mandar") { if let f = Fuente.archivo(u) { z.bandeja.append(f); z.pagina = 0 } }.tint(.jamaica) } }
    private func agregar(_ l: [Fuente]) { let k = z.comun!, n = z.nombre, s = l.map { $0.item.enOferta ? Origen.comoArchivo($0.item) : $0 }; Task { let mal = await Task.detached { s.filter { (try? k.meter($0, n)) == nil }.count }.value; if mal > 0 { z.aviso = "No se pudieron leer \(mal)" } } }
}
struct InvitaV: View { @EnvironmentObject var z: Zas; let q: Persona
    var body: some View { VStack(spacing: 16) { Circulo(id: q.id, tipo: q.tipo, lado: 84); Text("\(q.nombre) quiere compartir su carpeta contigo").font(.title2.weight(.bold)); Text("Lo que cualquiera de los dos meta o quite en la carpeta de Zas se refleja en el otro cuando estén en el mismo Wi-Fi.").foregroundStyle(.secondary); HStack(spacing: 10) { Button("Ahora no") { z.rechazarCarpeta(q) }.buttonStyle(Lleno(suave: true)); Button("Compartir") { z.compartirCarpeta(q.id, true); z.invita = nil }.buttonStyle(Lleno()) }.padding(.top, 8) }.multilineTextAlignment(.center).padding(24).frame(maxHeight: .infinity).media().onDisappear { if z.carpetaCon.contains(q.id) == false { z.rechazarCarpeta(q) } } }
}

// MARK: Juntar

/// Los dos teléfonos se tocaron: sus círculos se juntan en medio.
struct JuntosV: View {
    @EnvironmentObject var z: Zas; let e: Equipo; @State private var ya = false; @Environment(\.dismiss) private var cerrar; @Environment(\.accessibilityReduceMotion) private var quieto
    var body: some View { ScrollView { VStack(spacing: 18) {
        ZStack { Circulo(id: z.nodo.yo.id, tipo: Zas.tipo, lado: 104).offset(x: ya || quieto ? -40 : -230); Circulo(id: e.id, tipo: e.tipo, lado: 104).overlay(Circle().stroke(Color(.systemBackground), lineWidth: 4)).offset(x: ya || quieto ? 40 : 230) }.padding(.top, 34)
        Text("Estás junto a \(e.nombre)").font(.title2.weight(.bold)).multilineTextAlignment(.center)
        if z.bandeja.isEmpty { Opciones(para: e, cerrar: { cerrar() }) } else { Button("Mandarle \(resumen(z.bandeja.map(\.item)))") { z.enviar(e, z.bandeja, Modo(borra: z.borra)); cerrar() }.buttonStyle(Lleno()); Button("Ahora no") { cerrar() } }
    }.padding(22) }.media().onAppear { withAnimation(.spring(response: 0.55, dampingFraction: 0.58).delay(0.12)) { ya = true } } }
}

// MARK: Respaldo y cambio de teléfono

struct RespaldoFila: View { @EnvironmentObject var z: Zas; @ObservedObject var r: Respaldo; @State private var cual = false
    var body: some View { Section { Toggle("Respaldar mis fotos", isOn: Binding(get: { r.prendido }, set: { si in if !si { r.prendido = false } else { Task { if await Galeria.permiso() { cual = true } else { z.aviso = "Permite todas las fotos en Ajustes para respaldarlas" } } } })).confirmationDialog("¿Qué fotos se guardan?", isPresented: $cual, titleVisibility: .visible) { Button("Todas") { r.encender(todas: true) }; Button("Solo las nuevas") { r.encender(todas: false) } } } footer: { Text(!r.prendido ? "Las nuevas se guardan solas en tu nube. En iPhone tiene que estar Zas abierta: Apple no deja hacerlo con la app cerrada." : r.va ? "Guardando ahora. Deja Zas abierta." : r.error ?? "\(r.total) guardadas" + (r.ultima.map { ". Revisado \($0.formatted(.relative(presentation: .named)))" } ?? "")) } }
}
struct TarjetaMudanza: View { @EnvironmentObject var z: Zas; @ObservedObject var m: Mudanza
    var body: some View { let _ = z.pulso
        if m.termino || m.plan != nil { VStack(alignment: .leading, spacing: 10) { Text(titulo).font(.headline); Text(detalle).font(.subheadline).foregroundStyle(.secondary).monospacedDigit(); if m.va && m.total > 0 { ProgressView(value: min(1, max(0, Double(m.hecho) / Double(m.total)))) }; botones }.padding(18).background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20, style: .continuous)) }
    }
    private var titulo: String { m.termino ? "Ya pasó todo" : m.va ? "Pasando todo a \(m.plan?.nombre ?? "")" : "La mudanza a \(m.plan?.nombre ?? "") está detenida" }
    private var detalle: String { if m.termino { return "\(m.cosas) cosas, \(peso(m.total))" }; if !m.va { return (m.parada ?? "") + ". Lo que ya pasó no se repite." }; if m.total == 0 { return "Juntando lo que se va a pasar" }; let v = m.velocidad; return "\(peso(m.hecho)) de \(peso(m.total))" + (v > 0 ? ", " + cuanto((m.total - m.hecho) / v) : "") }
    @ViewBuilder private var botones: some View { HStack(spacing: 10) { if m.termino { Button("Listo") { m.olvidar() }.buttonStyle(Lleno(suave: true)) } else if m.va { Button("Pausar") { m.parar() }.buttonStyle(Lleno(suave: true)) } else { Button("Olvidarla") { m.olvidar() }.buttonStyle(Lleno(suave: true)); Button("Seguir") { m.seguir() }.buttonStyle(Lleno()) } } }
}
struct MudarV: View { @EnvironmentObject var z: Zas; @State private var para: String?; @State private var fotos = true; @State private var contactos = true; @State private var va = false; @Environment(\.dismiss) private var cerrar
    private var l: [Equipo] { z.equipos.values.filter { $0.id.count == 16 }.sorted { $0.nombre < $1.nombre } }
    var body: some View { Form {
        Section { if l.isEmpty { Text("Abre Zas en el otro aparato y aquí va a aparecer").foregroundStyle(.secondary) }; ForEach(l) { e in Button { para = e.clave } label: { HStack(spacing: 14) { Circulo(id: e.id, tipo: e.tipo, lado: 40); Text(e.nombre); Spacer(); if para == e.clave { Image(systemName: "checkmark").foregroundStyle(Color.jamaica) } } }.foregroundStyle(.primary) } } header: { Text("¿A cuál?") } footer: { Text("Va por Wi-Fi. Si se corta, sigue donde iba y no repite nada. Déjalos cargando y con Zas abierta en los dos.") }
        Section { Toggle("Fotos y videos", isOn: $fotos); Toggle("Contactos", isOn: $contactos) } header: { Text("¿Qué se lleva?") } footer: { Text("Los chats de otras apps, como WhatsApp, y las apps con sesión iniciada no se pueden pasar así: cada una tiene su propio respaldo.") }
        Section { Button(va ? "Preparando…" : "Empezar") { empezar() }.disabled(va || para == nil || Mudanza.yo.va || !(fotos || contactos)) }
    }.navigationTitle("Cambiar de teléfono").navigationBarTitleDisplayMode(.inline).tint(.jamaica) }
    private func empezar() { guard let k = para, let e = z.equipos[k] else { return }; va = true; Task { if fotos, !(await Galeria.permiso()) { z.aviso = "Permite todas las fotos en Ajustes para poder pasarlas"; va = false; return }; Mudanza.yo.empezar(e, fotos: fotos, contactos: contactos); va = false; cerrar(); z.pagina = 0 } }
}

import SwiftUI

@main struct ZasApp: App {
    @StateObject private var z = Zas.yo
    @Environment(\.scenePhase) private var fase
    init() {
        #if DEBUG
        Prueba.preparar()
        #endif
    }
    var body: some Scene {
        WindowGroup { Raiz().environmentObject(z).onOpenURL { abrir($0) } }
            .onChange(of: fase) { f in if f == .active { z.activar() } else if f == .background { z.pausar() } }
    }
    private func abrir(_ u: URL) {
        if u.scheme == "zas" { z.conectar(u); return }
        // Llegó desde “Abrir en Zas” de otra app
        if let f = Fuente.archivo(u) { z.bandeja.append(f); z.pagina = 0 }
    }
}

struct Raiz: View {
    @EnvironmentObject var z: Zas; @AppStorage("tema") private var tema = 0; @AppStorage("bienvenido") private var bienvenido = false
    @ObservedObject private var sala = SalaZas.yo; @ObservedObject private var camara = CamaraZas.yo; @ObservedObject private var liberar = Liberar.yo
    var body: some View {
        TabView(selection: $z.pagina) {
            NavigationView { Compartir() }.navigationViewStyle(.stack).tabItem { Label("Compartir", systemImage: "arrow.left.arrow.right") }.tag(0)
            NavigationView { Charlas(p: z.platicas) }.navigationViewStyle(.stack).tabItem { Label("Chat", systemImage: "bubble.left.and.bubble.right") }.badge(z.nuevos).tag(1)
            NavigationView { Historial() }.navigationViewStyle(.stack).tabItem { Label("Historial", systemImage: "clock") }.tag(2)
            NavigationView { AjustesV() }.navigationViewStyle(.stack).tabItem { Label("Ajustes", systemImage: "gearshape") }.tag(3)
        }
        .tint(.jamaica)
        .preferredColorScheme(tema == 1 ? .light : tema == 2 ? .dark : nil)
        .overlay { Recuadro() }
        .overlay { if sala.viendo { SalaV().environmentObject(z).transition(.move(edge: .bottom)) } }
        .overlay { if camara.viendo { CamaraV().environmentObject(z).transition(.move(edge: .bottom)) } }
        .animation(.spring(response: 0.42, dampingFraction: 0.86), value: sala.viendo)
        .animation(.spring(response: 0.42, dampingFraction: 0.86), value: camara.viendo)
        .overlay(alignment: .top) { Aviso() }
        .overlay { capa }
        .background(EmptyView().alert(item: $liberar.pide) { p in Alert(title: Text("Ya llegó a \(p.nombre)"), message: Text("¿Borrar de este iPhone lo que mandaste? Es para liberar espacio."), primaryButton: .destructive(Text("Borrar de aquí")) { Liberar.yo.borrar(p.cosas) }, secondaryButton: .cancel(Text("Conservar"))) })
        .overlay { CapaVuelos() }
        .sheet(isPresented: Binding(get: { z.webAbierta && !z.webOculta }, set: { if !$0 && z.webAbierta { z.webOculta = true } })) { SinApp().environmentObject(z).tint(.jamaica) }
        .background(EmptyView().sheet(item: $z.enlaceListo) { EnlaceV(e: $0).environmentObject(z).tint(.jamaica) })
        .background(EmptyView().sheet(item: $z.juntos) { JuntosV(e: $0).environmentObject(z).tint(.jamaica) })
        .background(EmptyView().fullScreenCover(item: $z.fugaz) { FugazV(x: $0).environmentObject(z) })
        .background(EmptyView().sheet(item: $z.invita) { InvitaV(q: $0).environmentObject(z).tint(.jamaica) })
        .background(EmptyView().sheet(item: $z.redManual) { RedManualV(red: $0).tint(.jamaica) })
        .background(EmptyView().fullScreenCover(isPresented: Binding(get: { !bienvenido }, set: { _ in })) { Bienvenida { bienvenido = true; z.bienvenido() }.environmentObject(z) })
    }
    /// La pregunta de AirDrop: una tarjeta al centro, encima de lo que haya.
    @ViewBuilder private var capa: some View {
        ZStack {
            if z.entrante != nil || z.pedido != nil || z.timbre != nil || z.pideVivo != nil { Color.black.opacity(0.35).ignoresSafeArea().transition(.opacity) }
            if let t = z.timbre { TimbreV(t: t).id(t.id).transition(.scale(scale: 0.86).combined(with: .opacity)) }
            else if let e = z.entrante { Oferta(e: e).id(e.id).transition(.scale(scale: 0.86).combined(with: .opacity)) }
            else if let p = z.pedido { PedidoV(p: p).id(p.id).transition(.scale(scale: 0.86).combined(with: .opacity)) }
            else if let v = z.pideVivo { PideVivoV(p: v).id(v.id).transition(.scale(scale: 0.86).combined(with: .opacity)) }
        }.animation(.spring(response: 0.38, dampingFraction: 0.78), value: z.entrante?.id).animation(.spring(response: 0.38, dampingFraction: 0.78), value: z.pedido?.id).animation(.spring(response: 0.38, dampingFraction: 0.78), value: z.timbre?.id).animation(.spring(response: 0.38, dampingFraction: 0.78), value: z.pideVivo?.id)
    }
}

private struct Aviso: View {
    @EnvironmentObject var z: Zas
    var body: some View {
        Group { if let a = z.aviso {
            Text(a).font(.subheadline.weight(.medium)).multilineTextAlignment(.center).padding(.horizontal, 20).padding(.vertical, 12).vidrio(Capsule()).padding(.horizontal, 24).padding(.top, 6)
                .transition(.move(edge: .top).combined(with: .opacity)).onTapGesture { z.aviso = nil }
                .task(id: a) { try? await Task.sleep(nanoseconds: 3_200_000_000); if !Task.isCancelled { z.aviso = nil } }
        } }.animation(.spring(response: 0.4, dampingFraction: 0.8), value: z.aviso)
    }
}
#if DEBUG
/// Solo existe en la compilación de pruebas: prepara la app desde fuera.
enum Prueba {
    static func preparar() { let e = ProcessInfo.processInfo.environment
        if e["ZAS_LISTO"] == "1" { UserDefaults.standard.set(true, forKey: "bienvenido"); UserDefaults.standard.set("iPhone de prueba", forKey: "nombre"); UserDefaults.standard.set(false, forKey: "fotos") }
        if let a = e["ZAS_ARCHIVOS"] { Task { @MainActor in Zas.yo.bandeja = a.split(separator: ":").compactMap { Fuente.archivo(URL(fileURLWithPath: String($0))) } } }
        if let i = e["ZAS_CONFIAR"], i.count == 16 { Task { @MainActor in Zas.yo.confianza[i] = "Compu de prueba" } }
        if let i = e["ZAS_CARPETA"], i.count == 16 { Task { @MainActor in Zas.yo.confianza[i] = "Compu de prueba"; Zas.yo.carpetaCon = [i]; if Zas.yo.comun.lista().isEmpty { try? Zas.yo.comun.meter(Origen.comoArchivo(Item(n: "Texto", c: "texto", v: "del iPhone")), "iPhone de prueba") } } }
        if let u = e["ZAS_CONECTAR"].flatMap({ URL(string: $0) }) { Task { @MainActor in try? await Task.sleep(nanoseconds: 2_000_000_000); Zas.yo.conectar(u) } } }
}
#endif

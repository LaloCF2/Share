import SwiftUI

struct Compartir: View {
    @EnvironmentObject var z: Zas; @Environment(\.horizontalSizeClass) private var ancho; @State private var detalle: Equipo?; @State private var para: Equipo?; @State private var hoja: Hoja?; @State private var busca: Equipo?
    enum Hoja: String, Identifiable { case enlazar, album, ubicar, borra; var id: String { rawValue } }
    private var lista: [Equipo] { z.equipos.values.sorted { let a = z.confianza[$0.id] != nil, b = z.confianza[$1.id] != nil; return a != b ? a : $0.nombre.localizedCompare($1.nombre) == .orderedAscending } }
    var body: some View {
        ScrollView { VStack(alignment: .leading, spacing: 26) {
            if !z.bandeja.isEmpty { bandeja.transition(.move(edge: .top).combined(with: .opacity)) }
            personas
            if !z.bandeja.isEmpty { ausentes }
            if z.webAbierta && z.webOculta { tarjeta(z.web.album?.nombre ?? "Sin app", z.web.album != nil ? "Álbum abierto, \(z.aportes) recibidas" : "La página sigue abierta", "photo.on.rectangle.angled", "Cerrar") { z.cerrarWeb() }.onTapGesture { z.webOculta = false } }
            fugaces; TarjetaMudanza(m: Mudanza.yo)
            ForEach(z.recuerdos.espera) { p in tarjeta("Para \(p.nombre), cuando aparezca", resumen(p.cosas.map(\.item)), "clock", "Quitar") { z.yaNoEsperar(p) } }
            ForEach(enCurso.filter { $0.id != z.enRecuadro?.id }) { Curso(t: $0) }
            if z.bandeja.isEmpty { VStack(alignment: .leading, spacing: 14) { Text("¿Qué quieres mandar?").font(.title3.weight(.semibold)); Opciones(para: nil, album: { hoja = .album }) } }
        }.padding(20).frame(maxWidth: 700).frame(maxWidth: .infinity).animation(.spring(response: 0.42, dampingFraction: 0.82), value: z.bandeja.count) }
        .background(Color(.systemGroupedBackground).ignoresSafeArea())
        .navigationTitle("Zas")
        .toolbar {
            ToolbarItem(placement: .navigationBarLeading) { Menu { Picker("¿Quién te ve?", selection: $z.ven) { ForEach(Ven.allCases) { Text($0.titulo).tag($0) } } } label: { Label("Te ven: \(z.ven.titulo)", systemImage: z.ven == .nadie ? "eye.slash" : z.ven == .confianza ? "person.crop.circle.badge.checkmark" : "eye") } }
            ToolbarItem(placement: .navigationBarTrailing) { if z.equipos.values.contains(where: { z.confianza[$0.id] != nil }) { Button { z.pasarCopiado() } label: { Label("Pasar lo copiado a mis aparatos", systemImage: "doc.on.clipboard") } } }
            ToolbarItem(placement: .navigationBarTrailing) { Button { hoja = .ubicar } label: { Label("Ubicar aparatos", systemImage: "location.circle") } }
            ToolbarItem(placement: .navigationBarTrailing) { Button { Elegir.qr { z.conectar($0) } } label: { Label("Escanear un QR de Zas", systemImage: "qrcode.viewfinder") } }
        }
        .sheet(item: $hoja) { h in Group { if h == .album { AlbumV() } else if h == .ubicar { AparatosV() } else if h == .borra { BorraV() } else { EnlazarV() } }.environmentObject(z).tint(.jamaica) }
        .background(EmptyView().fullScreenCover(item: $busca) { UbicarV(e0: $0).environmentObject(z) })
        .sheet(item: $detalle) { Detalle(e: $0).environmentObject(z).tint(.jamaica) }
        .sheet(item: $para) { e in NavigationView { ScrollView { Opciones(para: e, cerrar: { para = nil }).padding(20) }.navigationTitle("Para \(e.nombre)").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cerrar") { para = nil } } } }.navigationViewStyle(.stack).environmentObject(z).tint(.jamaica).media() }
    }
    /// Lo que se borra solo espera aquí hasta que lo abras.
    @ViewBuilder private var fugaces: some View { let _ = z.nReserva; ForEach(z.reserva.lista().filter { $0.borra > 0 && $0.abierta == 0 }.prefix(3)) { x in
        tarjeta("\(x.de) te mandó \(x.item.c == "foto" ? "una foto" : x.item.c == "video" ? "un video" : "un texto") que se borra", "Se va a ver \(tiempo(x.borra)). Ábrelo cuando estés listo.", "timer", "Ver") { z.fugaz = x } } }
    private func tarjeta(_ t: String, _ d: String, _ i: String, _ b: String, _ f: @escaping () -> Void) -> some View {
        HStack(spacing: 14) { Image(systemName: i).font(.title3).foregroundStyle(Color.jamaica).frame(width: 30); VStack(alignment: .leading, spacing: 2) { Text(t).font(.headline); Text(d).font(.subheadline).foregroundStyle(.secondary) }; Spacer(); Button(b, action: f).font(.body.weight(.semibold)) }
            .padding(18).background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }
    /// Con algo en la bandeja se puede elegir también a quien no está: queda en espera.
    @ViewBuilder private var ausentes: some View {
        let l = z.recuerdos.conocidos.filter { z.equipos[String($0.id.prefix(12))] == nil && z.bloqueados[$0.id] == nil }.prefix(8)
        if !l.isEmpty { VStack(alignment: .leading, spacing: 10) { Text("No están cerca. Se manda cuando aparezcan").font(.subheadline).foregroundStyle(.secondary)
            ScrollView(.horizontal, showsIndicators: false) { HStack(spacing: 14) { ForEach(Array(l), id: \.id) { q in Button { z.esperar(q.id, q.nombre, q.tipo, z.bandeja) } label: { VStack(spacing: 6) { Circulo(id: q.id, tipo: q.tipo, lado: 54).opacity(0.5); Text(q.nombre).font(.caption).lineLimit(1) }.frame(width: 76) }.buttonStyle(Hundir()).foregroundStyle(.primary) } } } } }
    }
    private var enCurso: [Traspaso] { _ = z.pulso; return Array(z.traspasos.filter { t in if (t.modo.mudanza != nil && t.envia) || (t.modo.chat && !t.estado.vivo) || (t.modo.borra > 0 && !t.envia && t.estado == .listo) || (t.con.id == "respaldo" && !t.estado.vivo) { return false }; if t.estado == .esperando && !t.envia { return false }; if t.estado.vivo { return true }; return Date().timeIntervalSince(t.fin ?? .distantPast) < 9 && !(t.estado == .listo && t.envia) }.suffix(3)) }

    /// Igual que la hoja de compartir: arriba lo que se manda, abajo a quién.
    private var bandeja: some View {
        let l = z.bandeja.map(\.item), b = l.reduce(0) { $0 + $1.s }
        return VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top) { VStack(alignment: .leading, spacing: 2) { Text(resumen(l)).font(.headline).lineLimit(2); Text((b > 0 ? peso(b) + ". " : "") + (z.varios != nil ? "Marca a quiénes" : "Toca a quién se lo mandas")).font(.subheadline).foregroundStyle(.secondary) }; Spacer()
                Button { z.bandeja = []; z.borra = 0; z.varios = nil; z.ligeras = false; z.liberar = false } label: { Image(systemName: "xmark.circle.fill").font(.title2).symbolRenderingMode(.hierarchical).foregroundStyle(.secondary) }.accessibilityLabel("Quitar todo") }
            ScrollView(.horizontal, showsIndicators: false) { HStack(spacing: 10) { ForEach(z.bandeja.prefix(40)) { f in
                Button { z.bandeja.removeAll { $0.id == f.id } } label: { Mini(f: f).frame(width: 72, height: 72).clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous)).overlay(alignment: .topTrailing) { Image(systemName: "xmark.circle.fill").symbolRenderingMode(.palette).foregroundStyle(.white, .black.opacity(0.55)).padding(4) } }.buttonStyle(Hundir()).accessibilityLabel("Quitar \(f.item.corto)") } } }.anota { Vuelos.yo.bandeja = CGPoint(x: $0.x * 0.45, y: $0.y) }
            if let v = z.varios { HStack(spacing: 10) { Button("Cancelar") { z.varios = nil }.buttonStyle(Lleno(suave: true)); Button(v.isEmpty ? "Marca a quiénes" : v.count == 1 ? "Mandar a 1" : "Mandar a los \(v.count)") { z.enviarAVarios() }.buttonStyle(Lleno()).disabled(v.isEmpty).opacity(v.isEmpty ? 0.5 : 1) } } else { modos; HStack(spacing: 10) { Menu { OpcionesMenu() } label: { Text("Agregar").font(.body.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 50).background(Color(.tertiarySystemFill), in: RoundedRectangle(cornerRadius: 15, style: .continuous)) }.foregroundStyle(.primary); Button("Enlace") { hoja = .enlazar }.buttonStyle(Lleno(suave: true)); Button("Sin app") { z.abrirWeb() }.buttonStyle(Lleno(suave: true)) } }
        }.padding(18).background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 24, style: .continuous))
    }

    /// Dos cosas que se le pueden pedir al envío.
    private var modos: some View { ScrollView(.horizontal, showsIndicators: false) { HStack(spacing: 8) {
        if z.equipos.count > 1 { Button { withAnimation(.spring()) { z.varios = [] } } label: { Label("A varios", systemImage: "person.3") }.buttonStyle(Pastilla(puesta: false)) }
        if z.bandeja.allSatisfy({ ["foto", "video", "texto", "enlace"].contains($0.item.c) }) { Button { hoja = .borra } label: { Label(z.borra > 0 ? "Se ve \(tiempo(z.borra)) y se borra" : "Que se borre solo", systemImage: "timer") }.buttonStyle(Pastilla(puesta: z.borra > 0)) }
        if z.bandeja.contains(where: { $0.item.c == "foto" }) { Button { z.ligeras.toggle(); UISelectionFeedbackGenerator().selectionChanged() } label: { Label("Fotos ligeras", systemImage: "hare") }.buttonStyle(Pastilla(puesta: z.ligeras)) }
        if z.borra == 0 && z.bandeja.contains(where: { $0.url != nil }) { Button { z.liberar.toggle(); UISelectionFeedbackGenerator().selectionChanged() } label: { Label("Borrar de aquí al llegar", systemImage: "trash") }.buttonStyle(Pastilla(puesta: z.liberar)) }
    } } }
    private func tocar(_ e: Equipo) { if let v = z.varios { z.varios = v.contains(e.clave) ? v.subtracting([e.clave]) : v.union([e.clave]); UISelectionFeedbackGenerator().selectionChanged() } else if z.bandeja.isEmpty { para = e } else { z.enviar(e, z.bandeja, Modo(borra: z.borra)) } }
    private func uno(_ e: Equipo, _ lado: CGFloat) -> some View { Persona_(e: e, lado: lado) { tocar(e) } detalle: { detalle = e } ubicar: { busca = e }.transition(.scale.combined(with: .opacity)) }
    @ViewBuilder private var personas: some View {
        if lista.isEmpty {
            ZStack { Aros(); VStack(spacing: 6) {
                Text("Buscando aparatos cerca").font(.headline)
                Text("Abre Zas en el otro aparato y ya. Si no lo tiene, usa “Sin app”.").font(.subheadline).foregroundStyle(.secondary)
                if z.estorbo != nil { Button("Permitir la red local en Ajustes") { ajustesDeLaApp() }.font(.subheadline.weight(.semibold)).padding(.top, 4) }
                else if z.radio.negado { Button("Permitir Bluetooth en Ajustes") { ajustesDeLaApp() }.font(.subheadline.weight(.semibold)).padding(.top, 4) }
                else if z.radio.apagado { Text("El Bluetooth está apagado").font(.subheadline).foregroundStyle(.orange) }
            }.multilineTextAlignment(.center).padding(.horizontal, 30).padding(.vertical, 12).background(Color(.systemGroupedBackground).opacity(0.85).blur(radius: 14)) }.frame(maxWidth: .infinity).frame(height: 260)
        } else {
            if lista.count <= 3 { HStack(alignment: .top, spacing: 8) { ForEach(lista) { uno($0, lista.count == 1 ? 116 : 92).frame(maxWidth: 150) } }.frame(maxWidth: .infinity).padding(.vertical, lista.count == 1 ? 22 : 10) }
            else { LazyVGrid(columns: [GridItem(.adaptive(minimum: 92, maximum: 130), spacing: 8, alignment: .top)], spacing: 18) { ForEach(lista) { uno($0, 76) } }.padding(.vertical, 6) }
        }
    }
}
@MainActor func ajustesDeLaApp() { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }
extension View { @ViewBuilder func media() -> some View { if #available(iOS 16, *) { presentationDetents([.medium, .large]) } else { self } } }

private struct Persona_: View {
    @EnvironmentObject var z: Zas; let e: Equipo, lado: CGFloat, tocar: () -> Void, detalle: () -> Void, ubicar: () -> Void
    private var t: Traspaso? { _ = z.pulso; return z.traspasos.last { $0.con.id.prefix(12) == e.clave && ($0.estado.vivo || Date().timeIntervalSince($0.fin ?? .distantPast) < 2.6) } }
    var body: some View {
        let t = self.t
        Button(action: tocar) { VStack(spacing: 7) {
            Circulo(id: e.id, tipo: e.tipo, avance: t?.estado == .pasando ? t?.fraccion : nil, espera: t?.estado == .conectando || t?.estado == .esperando, listo: t?.estado == .listo, lado: lado).opacity(z.varios?.contains(e.clave) == false ? 0.45 : 1).overlay(alignment: .topTrailing) { if let v = z.varios { Image(systemName: v.contains(e.clave) ? "checkmark.circle.fill" : "circle").font(.title2).symbolRenderingMode(.palette).foregroundStyle(v.contains(e.clave) ? AnyShapeStyle(.white) : AnyShapeStyle(.secondary), Color(0xD3224C)) } }.anota { Vuelos.yo.aparatos[e.clave] = $0 }
            Text(e.nombre).font(.footnote.weight(.medium)).lineLimit(2).multilineTextAlignment(.center).foregroundStyle(.primary)
            Text(texto(t)).font(.caption).foregroundStyle(.secondary).monospacedDigit()
        }.frame(maxWidth: .infinity) }.buttonStyle(Hundir())
        .contextMenu { if e.id.count == 16 { Button { z.irAlChat(e) } label: { Label("Platicar", systemImage: "bubble.left.and.bubble.right") } }; if e.tipo != "nube" { Button { ubicar() } label: { Label("Ubicar", systemImage: "location.circle") } }; if e.id.count == 16 && e.tipo != "nube" { Button { SalaZas.yo.invitar(e) } label: { Label("Walkie-talkie", systemImage: "phone.and.waveform") }; Button { CamaraZas.yo.pedir(e) } label: { Label("Ver su cámara", systemImage: "camera") } }; Button { detalle() } label: { Label("Opciones", systemImage: "slider.horizontal.3") }; Button { z.confianza[e.id] = z.confianza[e.id] == nil ? e.nombre : nil } label: { Label(z.confianza[e.id] == nil ? "De confianza" : "Quitar de confianza", systemImage: "checkmark.seal") } }
    }
    private func texto(_ t: Traspaso?) -> String { if t?.pausado == true { return "En pausa" }; switch t?.estado { case nil: return e.tipo == "nube" ? "Tu nube" : e.punto != nil || e.porQr ? "Cerca" : "Bluetooth"; case .conectando: return "Conectando"; case .esperando: return "Esperando"; case .pasando: return "\(Int((t?.fraccion ?? 0) * 100)) %"; case .listo: return "Enviado"; default: return "No pasó" } }
}

private struct Curso: View {
    @EnvironmentObject var z: Zas; @ObservedObject var t: Traspaso
    var body: some View {
        let _ = z.pulso
        VStack(alignment: .leading, spacing: 10) {
            HStack { VStack(alignment: .leading, spacing: 2) { Text(titulo).font(.headline); Text(detalle).font(.subheadline).foregroundStyle(.secondary).monospacedDigit() }; Spacer()
                if t.sabePausar { Button { z.nodo.pausar(t, !t.pausaMia) } label: { Image(systemName: t.pausaMia ? "play.circle.fill" : "pause.circle.fill").font(.title2).symbolRenderingMode(.hierarchical) }.accessibilityLabel(t.pausaMia ? "Seguir" : "Pausar") }
                if t.estado.vivo { Button { z.cancelar(t) } label: { Image(systemName: "xmark.circle.fill").font(.title2).symbolRenderingMode(.hierarchical) }.accessibilityLabel("Cancelar") }
                else if t.estado == .listo, t.items.count == 1 { Button(t.items[0].c == "texto" ? "Copiar" : "Abrir") { Acciones.abrir(t.items[0], t.lugares[0]) }.font(.body.weight(.semibold)) } }
            if t.estado == .pasando { ProgressView(value: t.fraccion).animation(.linear(duration: 0.2), value: t.fraccion) }
            if t.estado == .pasando, t.via == "bluetooth", t.total - t.hecho > 1_500_000 { Text(Red.wifiPrendido ? "Por Bluetooth va lento. Con el Wi-Fi encendido en los dos se cambia solo, aunque no haya internet." : "Por Bluetooth va lento. Enciende el Wi-Fi en los dos, aunque no haya internet, y se cambia solo.").font(.footnote).foregroundStyle(.secondary) }
        }.padding(18).background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }
    private var titulo: String { let n = t.con.nombre; switch t.estado { case .listo: return "Llegó de \(n)"; case .conectando: return "Conectando con \(n)"; case .esperando: return "Esperando a que \(n) acepte"; case .pasando: return t.cortado ? "Volviendo a conectar con \(n)" : t.pausaOtro ? "\(n) lo pausó" : t.pausaMia ? "En pausa" : (t.con.id == "respaldo" ? "Guardando fotos en " : t.modo.mudanza != nil ? "Pasando todo de " : t.con.tipo == "enlace" ? "Subiendo " : t.envia ? "Mandando a " : "Recibiendo de ") + n; default: return t.error ?? "No pasó" } }
    private var detalle: String { switch t.estado { case .pasando: let van = "\(peso(t.hecho - t.fuera)) de \(peso(t.total - t.fuera))"; return t.pausado ? van : [van, t.velocidad > 0 ? "\(peso(t.velocidad))/s" + (t.via == "bluetooth" ? " por Bluetooth" : "") : "", cuanto(t.faltan)].filter { !$0.isEmpty }.joined(separator: ", "); case .esperando: return t.pin.map { "Debe ver el código \($0)" } ?? resumen(t.quedan); default: return resumen(t.quedan) } }
}
extension Zas { func cancelar(_ t: Traspaso) { nodo.cancelar(t) } }

// MARK: Lo que se puede mandar

struct Opcion: Identifiable { let id: String, icono: String, color: Color, hacer: @MainActor (@escaping ([Fuente]) -> Void) -> Void }
@MainActor private let opciones: [Opcion] = [
    .init(id: "Fotos", icono: "photo.on.rectangle", color: Color(0xE08A00)) { Elegir.fotos($0) },
    .init(id: "Archivos", icono: "folder", color: Color(0x0D7FC4)) { Elegir.archivos($0) },
    .init(id: "Texto", icono: "text.alignleft", color: Color(0xD3224C)) { Elegir.texto($0) },
    .init(id: "Contacto", icono: "person.crop.circle", color: Color(0x6B7280)) { Elegir.contacto($0) },
    .init(id: "Copiado", icono: "doc.on.clipboard", color: Color(0x7447D1)) { Elegir.copiado($0) },
    .init(id: "Ubicación", icono: "location", color: Color(0x4F9A14)) { Elegir.lugar($0) },
    .init(id: "Wi-Fi", icono: "wifi", color: Color(0x00897B)) { Elegir.wifi($0) },
    .init(id: "Escanear", icono: "doc.viewfinder", color: Color(0x8A5A2B)) { Escaner.abrir($0) },
]
struct Opciones: View {
    @EnvironmentObject var z: Zas; let para: Equipo?; var album: (() -> Void)? = nil; var cerrar: () -> Void = {}
    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
        LoUltimo { l in let e = para; cerrar(); if e == nil { poner(l, e) } else { despues { poner(l, e) } } }
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 74, maximum: 110), spacing: 10, alignment: .top)], spacing: 18) {
            ForEach(opciones) { o in boton(o.id, o.icono, o.color) { let e = para; cerrar(); DispatchQueue.main.asyncAfter(deadline: .now() + (e == nil ? 0 : 0.55)) { o.hacer { l in poner(l, e) } } } }
            if let a = album { boton("Álbum", "photo.on.rectangle.angled", Color(0xDB2777)) { a() } }
            if para == nil { boton("Sin app", "qrcode", Color(0x1F2937)) { z.abrirWeb() } }
        }
        }
    }
    private func boton(_ t: String, _ i: String, _ c: Color, _ f: @escaping () -> Void) -> some View { Button(action: f) { VStack(spacing: 7) { Image(systemName: i).font(.system(size: 25, weight: .medium)).foregroundStyle(.white).frame(width: 62, height: 62).background(c.gradiente, in: RoundedRectangle(cornerRadius: 15, style: .continuous)); Text(t).font(.caption).foregroundStyle(.primary) }.frame(maxWidth: .infinity) }.buttonStyle(Hundir()) }
}
/// Con [a], lo escogido va a otro lado: una plática, la carpeta o lo guardado con Face ID.
struct OpcionesMenu: View { var a: (([Fuente]) -> Void)? = nil; var body: some View { ForEach(opciones) { o in Button { o.hacer { l in if let f = a { if !l.isEmpty { f(l) } } else { poner(l, nil) } } } label: { Label(o.id, systemImage: o.icono) } } } }
@MainActor private func poner(_ l: [Fuente], _ e: Equipo?) { if l.isEmpty { return }; if let e = e { Zas.yo.enviar(e, l) } else { Zas.yo.bandeja += l } }

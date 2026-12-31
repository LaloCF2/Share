import CoreImage.CIFilterBuiltins
import SwiftUI

/// Como la pregunta de AirDrop.
struct Oferta: View {
    @EnvironmentObject var z: Zas; let e: Entrante; @State private var siempre = false; @State private var aparte = false; @State private var no: Set<Int> = []; @State private var ver = false; @State private var recortes: [Int: Set<Int>] = [:]; @State private var zip: Cual?
    private struct Cual: Identifiable { let id: Int }
    private var quedan: [Item] { e.traspaso.items.enumerated().filter { !no.contains($0.offset) }.map(\.element) }
    private var que: String { let l = quedan, b = l.reduce(0) { $0 + $1.s }; return e.traspaso.modo.mudanza != nil ? "quiere pasarte todo lo suyo. Va por partes y las demás entran sin preguntarte" : l.isEmpty ? "No elegiste nada" : "quiere mandarte \(resumen(l))" + (b > 0 ? ", " + peso(b) : "") }
    var body: some View {
        let t = e.traspaso
        VStack(spacing: 14) {
            Text(t.con.nombre).font(.title3.weight(.bold)).multilineTextAlignment(.center)
            Text(que).font(.subheadline).multilineTextAlignment(.center)
            if t.modo.borra > 0 { Label("Se va a poder ver \(tiempo(t.modo.borra)) y luego se borra", systemImage: "timer").font(.subheadline).frame(maxWidth: .infinity, alignment: .leading).padding(14).background(Color(.tertiarySystemFill), in: RoundedRectangle(cornerRadius: 14, style: .continuous)) }
            else if let i = Miniaturas.deTexto(t.mini) { Image(uiImage: i).resizable().scaledToFit().frame(maxHeight: 190).clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous)).onTapGesture { if e.puedeVer { ver = true } } }
            else if let x = t.items.first(where: { $0.c == "texto" || $0.c == "enlace" }) { Text(x.v ?? "").font(.callout).lineLimit(6).frame(maxWidth: .infinity, alignment: .leading).padding(14).background(Color(.tertiarySystemFill), in: RoundedRectangle(cornerRadius: 14, style: .continuous)) }
            else { Circulo(id: t.con.id, tipo: t.con.tipo, lado: 72) }
            Text("Código \(t.pin ?? ""). Debe ser igual en el otro aparato.").font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
            if e.puedeVer && t.modo.mudanza == nil { Button(t.items.count > 1 ? "Ver y elegir cuáles" : "Ver en grande") { ver = true }.font(.subheadline.weight(.semibold)).tint(.jamaica) }
            ForEach(Array(t.items.indices.filter { !no.contains($0) && e.esZip($0) }.prefix(3)), id: \.self) { i in Button(recortes[i] != nil ? "Vas a bajar una parte. Cambiar" : t.items.count > 1 ? "Ver qué trae \(t.items[i].corto)" : "Ver qué trae el ZIP") { zip = Cual(id: i) }.font(.subheadline.weight(.semibold)).tint(.jamaica).lineLimit(1) }
            if t.modo.borra == 0 && t.modo.mudanza == nil && !t.modo.chat { Toggle("Guardar con Face ID", isOn: $aparte).font(.subheadline).tint(.jamaica) }
            Toggle("Aceptar siempre lo que mande", isOn: $siempre).font(.subheadline).tint(.jamaica)
            HStack(spacing: 10) { Button("Rechazar") { e.responder(false) }.buttonStyle(Lleno(suave: true)); Button(no.isEmpty ? "Aceptar" : "Aceptar \(quedan.count)") { if siempre { z.confianza[t.con.id] = t.con.nombre }; e.responder(true, omitir: no, aparte: aparte, recortes: recortes) }.buttonStyle(Lleno()).disabled(quedan.isEmpty) }
        }.padding(20).frame(maxWidth: 330).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 30, style: .continuous)).padding(24)
        .fullScreenCover(isPresented: $ver) { VerAntesV(e: e, no: $no).tint(.jamaica) }
        .sheet(item: $zip) { q in VerZipV(e: e, i: q.id, quiere: $recortes) }
    }
}
struct PedidoV: View {
    let p: Pedido
    var body: some View {
        VStack(spacing: 14) {
            Circulo(id: p.de, tipo: "", lado: 72); Text(p.nombre).font(.title3.weight(.bold)); Text("quiere mandarte \(p.que)\(p.bytes > 0 ? ", " + peso(p.bytes) : "")").font(.subheadline).multilineTextAlignment(.center)
            Text("No comparten Wi-Fi, así que tu iPhone va a entrar un momento a la red del otro aparato.").font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
            HStack(spacing: 10) { Button("Rechazar") { p.responder(false) }.buttonStyle(Lleno(suave: true)); Button("Aceptar") { p.responder(true) }.buttonStyle(Lleno()) }
        }.padding(20).frame(maxWidth: 330).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 30, style: .continuous)).padding(24)
    }
}
struct RedManualV: View {
    let red: RedManual; @Environment(\.dismiss) private var cerrar; @State private var copiada = false
    var body: some View {
        NavigationView { VStack(alignment: .leading, spacing: 18) {
            Text("Esta copia de Zas no puede cambiar de Wi-Fi sola. Entra tú a esta red en Ajustes, sección Wi-Fi, y regresa aquí: el envío sigue solo.")
            VStack(alignment: .leading, spacing: 4) { Text("Red").font(.subheadline).foregroundStyle(.secondary); Text(red.ssid).font(.title3.weight(.semibold)).textSelection(.enabled) }
            VStack(alignment: .leading, spacing: 4) { Text("Contraseña").font(.subheadline).foregroundStyle(.secondary); Text(red.clave).font(.title3.weight(.semibold)).textSelection(.enabled) }
            Spacer(); Button(copiada ? "Copiada" : "Copiar la contraseña") { UIPasteboard.general.string = red.clave; copiada = true }.buttonStyle(Lleno())
        }.padding(20).frame(maxWidth: .infinity, alignment: .leading).navigationTitle("Entra a esta red").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cerrar") { cerrar() } } } }.navigationViewStyle(.stack).media()
    }
}
struct Detalle: View {
    @EnvironmentObject var z: Zas; let e: Equipo; @Environment(\.dismiss) private var cerrar
    var body: some View {
        NavigationView { Form {
            Section { VStack(spacing: 10) { Circulo(id: e.id, tipo: e.tipo, lado: 92); Text(e.nombre).font(.title2.weight(.bold)) }.frame(maxWidth: .infinity) }.listRowBackground(Color.clear)
            Section { Toggle("De confianza", isOn: Binding(get: { z.confianza[e.id] != nil }, set: { z.confianza[e.id] = $0 ? e.nombre : nil })).disabled(e.id.count != 16) } footer: { Text("Lo que mande se acepta solo, sin preguntarte.") }
            if e.id.count == 16 { Section { Button { cerrar(); z.irAlChat(e) } label: { Label("Platicar", systemImage: "bubble.left.and.bubble.right") }
                    if e.tipo != "nube" { Button { cerrar(); despues { SalaZas.yo.invitar(e) } } label: { Label("Walkie-talkie", systemImage: "phone.and.waveform") }
                        Button { cerrar(); despues { CamaraZas.yo.pedir(e) } } label: { Label("Ver su cámara", systemImage: "camera") } } }
                if z.confianza[e.id] != nil { Section { Toggle("Compartir mi carpeta", isOn: Binding(get: { z.carpetaCon.contains(e.id) }, set: { z.compartirCarpeta(e.id, $0) })) } footer: { Text("Lo que metas en tu carpeta compartida aparece también en \(e.nombre).") } } }
            Section { Button("Bloquear", role: .destructive) { z.bloqueados[e.id] = e.nombre; z.confianza[e.id] = nil; z.equipos[e.clave] = nil; cerrar() } } footer: { Text("Deja de aparecer y no puede mandarte nada.") }
        }.toolbar { ToolbarItem(placement: .confirmationAction) { Button("Listo") { cerrar() } } } }.navigationViewStyle(.stack).media()
    }
}

/// Deja que se cierre lo que esté abierto antes de abrir otra cosa encima.
@MainActor func despues(_ f: @escaping @MainActor () -> Void) { DispatchQueue.main.asyncAfter(deadline: .now() + 0.55) { f() } }

struct QrV: View {
    let t: String
    var body: some View { Image(uiImage: QrV.dibujar(t)).interpolation(.none).resizable().scaledToFit().padding(16).background(.white, in: RoundedRectangle(cornerRadius: 24, style: .continuous)).accessibilityLabel("Código QR") }
    static func dibujar(_ t: String) -> UIImage { let f = CIFilter.qrCodeGenerator(); f.message = Data(t.utf8); f.correctionLevel = "M"; guard let o = f.outputImage?.transformed(by: .init(scaleX: 8, y: 8)), let c = CIContext().createCGImage(o, from: o.extent) else { return UIImage() }; return UIImage(cgImage: c) }
}
struct SinApp: View {
    @EnvironmentObject var z: Zas; @State private var ips: [String] = []; @State private var copiado = false
    var body: some View {
        NavigationView { ScrollView { VStack(spacing: 18) {
            Text(z.web.album != nil ? "Que todos escaneen este QR. " + (z.aportes == 0 ? "Aquí vas a ver cuántas fotos llegan." : "Ya llegaron \(z.aportes), y también están en tu iPhone.") : z.bandeja.isEmpty ? "El otro escanea y te manda lo que quiera desde su navegador." : "El otro escanea y descarga \(resumen(z.bandeja.map(\.item))). También puede mandarte cosas.").multilineTextAlignment(.center).foregroundStyle(.secondary)
            if let ip = ips.first { let u = z.web.enlace(ip); let corto = String(u.split(separator: "#")[0])
                QrV(t: u).frame(maxWidth: 280); Button(copiado ? "Copiado" : corto) { UIPasteboard.general.string = corto; copiado = true; DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { copiado = false } }.font(.headline)
                Text("Los dos deben estar en el mismo Wi-Fi, o el otro conectado a tu Punto de acceso personal.").font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            } else { Text("Ahora mismo no estás en ninguna red. Entra a un Wi-Fi, o enciende tu Punto de acceso personal en Ajustes y que el otro se conecte a él.").multilineTextAlignment(.center) }
            Button(z.web.album != nil ? "Cerrar álbum" : "Cerrar la página", role: .destructive) { z.cerrarWeb() }.font(.body.weight(.semibold))
            Text("Mientras esté abierta, deja Zas en pantalla. Al cerrar, la página deja de funcionar. El navegador no puede cifrar: úsalo en una red de confianza.").font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }.padding(24).frame(maxWidth: 480).frame(maxWidth: .infinity) }.navigationTitle(z.web.album?.nombre ?? "Sin app").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .confirmationAction) { Button("Seguir en Zas") { z.webOculta = true } } } }.navigationViewStyle(.stack)
        .task { while !Task.isCancelled { ips = Red.direcciones(); try? await Task.sleep(nanoseconds: 2_000_000_000) } }
    }
}

struct AlbumV: View {
    @EnvironmentObject var z: Zas; @State private var n = ""; @Environment(\.dismiss) private var cerrar
    var body: some View { NavigationView { Form {
        Section { TextField("Nombre, por ejemplo Cumple de Ana", text: $n) } footer: { Text("Todos escanean un QR, suben sus fotos y se llevan las de los demás. No necesitan la app; lo que suban se guarda también en tu iPhone." + (z.bandeja.isEmpty ? "" : " Empieza con lo que ya elegiste.")) }
        Section { Button("Abrir el álbum") { cerrar(); let t = n; DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { z.abrirAlbum(t) } } }
    }.navigationTitle("Álbum entre varios").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { cerrar() } } } }.navigationViewStyle(.stack).media() }
}
struct EnlazarV: View {
    @EnvironmentObject var z: Zas; @State private var dias = 3; @State private var clave = ""; @State private var tope = 0; @Environment(\.dismiss) private var cerrar
    var body: some View {
        let l = z.bandeja.filter { $0.url != nil }, no = Enlaces.rechazados(l.map(\.item)), gordo = l.contains { $0.item.s >= 5_000_000_000 }
        NavigationView { Form {
            Section { Picker("Se vence en", selection: $dias) { ForEach(1...(gordo ? 3 : 7), id: \.self) { Text($0 == 1 ? "1 día" : "\($0) días").tag($0) } }; Picker("Descargas", selection: $tope) { Text("Sin límite").tag(0); Text("Solo 1").tag(1); ForEach([5, 20, 100], id: \.self) { Text("Hasta \($0)").tag($0) } }; TextField("Contraseña (opcional)", text: $clave).textInputAutocapitalization(.never).disableAutocorrection(true) } footer: { Text((1...3).contains(clave.count) ? "La contraseña lleva mínimo 4 letras o números." : "Se sube a storage.to, un servicio gratis, y se borra solo al vencer. No va cifrado de punta a punta: para algo privado, ponle contraseña.") }
            if let x = no.first { Text("storage.to no acepta apps ni programas (\(x.corto)). Quítalo para poder crear el enlace.").foregroundStyle(.red) }
            if l.isEmpty { Text("Agrega al menos un archivo o una foto. Un texto lo puedes mandar directo por mensaje.").foregroundStyle(.red) }
        }.navigationTitle("Enlace para alguien lejos").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { cerrar() } }
            ToolbarItem(placement: .confirmationAction) { Button("Crear") { z.crearEnlace(l, dias: gordo ? min(dias, 3) : dias, clave: clave.isEmpty ? nil : clave, tope: tope == 0 ? nil : tope); cerrar() }.disabled(l.isEmpty || !no.isEmpty || (1...3).contains(clave.count)) } } }.navigationViewStyle(.stack).media()
    }
}
struct EnlaceV: View {
    @EnvironmentObject var z: Zas; let e: Enlace; @State private var copiado = false; @Environment(\.dismiss) private var cerrar
    var body: some View { NavigationView { ScrollView { VStack(spacing: 18) {
        Text("\(e.nombre), \(peso(e.bytes)). Funciona hasta el \(e.caduca.formatted(.dateTime.weekday(.wide).day().month(.wide).locale(Locale(identifier: "es"))))\(e.clave ? " y pide la contraseña" : "").").multilineTextAlignment(.center).foregroundStyle(.secondary)
        QrV(t: e.url).frame(maxWidth: 250); Text(e.url.replacingOccurrences(of: "https://", with: "")).font(.headline).textSelection(.enabled)
        HStack(spacing: 10) { Button(copiado ? "Copiado" : "Copiar") { UIPasteboard.general.string = e.url; copiado = true }.buttonStyle(Lleno(suave: true)); Button("Compartir") { if let u = URL(string: e.url) { Elegir.mostrar(UIActivityViewController(activityItems: [u], applicationActivities: nil)) } }.buttonStyle(Lleno()) }
        Button("Borrar ahora", role: .destructive) { z.borrarEnlace(e); cerrar() }
    }.padding(24).frame(maxWidth: 480).frame(maxWidth: .infinity) }.navigationTitle("Tu enlace está listo").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .confirmationAction) { Button("Listo") { cerrar() } } } }.navigationViewStyle(.stack) }
}
struct NimboV: View {
    @EnvironmentObject var z: Zas; @State private var lugar = "nimbo.local"; @State private var clave = ""; @State private var mal: String?; @State private var va = false; @Environment(\.dismiss) private var cerrar
    var body: some View { NavigationView { Form {
        Section { TextField("Dirección", text: $lugar).keyboardType(.URL).textInputAutocapitalization(.never).disableAutocorrection(true); SecureField("Contraseña de Nimbo", text: $clave) } footer: { if let m = mal { Text(m).foregroundColor(.red) } else { Text("Estén en el mismo Wi-Fi. Si nimbo.local no contesta, escribe la dirección que enseña Nimbo, como 192.168.1.5. Lo que mandes queda en Mi nube, carpeta Zas.") } }
        Section { Button(va ? "Entrando…" : "Conectar") { va = true; mal = nil; Task { do { let n = try await Nimbo.entrar(lugar, clave, z.nombre); z.ponerNimbo(n); z.aviso = "Listo, \(n.nombre) ya aparece en Zas"; cerrar() } catch { mal = error.localizedDescription }; va = false } }.disabled(clave.isEmpty || va) }
    }.navigationTitle("Conectar con Nimbo").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { cerrar() } } } }.navigationViewStyle(.stack).media() }
}

struct EscribirV: View {
    let f: (String) -> Void; @State private var t = ""; @Environment(\.dismiss) private var cerrar; @FocusState private var foco: Bool
    var body: some View { NavigationView { TextEditor(text: $t).focused($foco).font(.body).padding(.horizontal, 14).overlay(alignment: .topLeading) { if t.isEmpty { Text("Escribe o pega aquí").foregroundStyle(.tertiary).padding(.horizontal, 19).padding(.top, 8).allowsHitTesting(false) } }
        .navigationTitle("Texto o enlace").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { cerrar() } }; ToolbarItem(placement: .confirmationAction) { Button("Listo") { let x = t; cerrar(); f(x) }.disabled(t.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty) } }.onAppear { DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { foco = true } } }.navigationViewStyle(.stack).media() }
}
struct WifiV: View {
    let f: (String, String) -> Void; @State private var s = ""; @State private var p = ""; @Environment(\.dismiss) private var cerrar
    var body: some View { NavigationView { Form { Section { TextField("Nombre de la red", text: $s); TextField("Contraseña", text: $p) } footer: { Text("iOS no deja que las apps lean tus contraseñas guardadas, así que hay que escribirla.") } }.textInputAutocapitalization(.never).disableAutocorrection(true)
        .navigationTitle("Red Wi-Fi").navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { cerrar() } }; ToolbarItem(placement: .confirmationAction) { Button("Listo") { cerrar(); f(s, p) }.disabled(s.isEmpty || (!p.isEmpty && p.count < 8)) } } }.navigationViewStyle(.stack).media() }
}
struct Bienvenida: View {
    @EnvironmentObject var z: Zas; @State private var n = ""; let seguir: () -> Void
    var body: some View {
        ScrollView { VStack(spacing: 30) {
            Text("Pasa lo que sea,\na quien esté cerca").font(.largeTitle.weight(.bold)).multilineTextAlignment(.center).padding(.top, 50)
            VStack(alignment: .leading, spacing: 22) {
                fila("iphone.radiowaves.left.and.right", "Entre iPhone y Android", "Los dos con Zas abierta se encuentran solos.")
                fila("wifi.slash", "Con Wi-Fi o sin él", "Si no comparten red, se conectan directo.")
                fila("lock", "Cifrado", "Va de un aparato al otro, sin pasar por internet.")
            }
            VStack(alignment: .leading, spacing: 8) { Text("Así te van a ver").font(.subheadline).foregroundStyle(.secondary); TextField("Tu nombre", text: $n).textFieldStyle(.plain).padding(14).background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous)) }
            Button("Continuar") { z.nombreGuardado = String(n.trimmingCharacters(in: .whitespaces).prefix(40)); seguir() }.buttonStyle(Lleno())
            Text("Ahora iOS te va a pedir permiso para Bluetooth y la red local. Sin ellos no se puede encontrar a nadie.").font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }.padding(28).frame(maxWidth: 520).frame(maxWidth: .infinity) }.onAppear { n = z.nombre }.interactiveDismissDisabled()
    }
    private func fila(_ i: String, _ t: String, _ d: String) -> some View { HStack(spacing: 18) { Image(systemName: i).font(.title).foregroundStyle(Color.jamaica).frame(width: 46); VStack(alignment: .leading, spacing: 2) { Text(t).font(.headline); Text(d).font(.subheadline).foregroundStyle(.secondary) } } }
}

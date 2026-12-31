import SwiftUI

struct Historial: View {
    @EnvironmentObject var z: Zas; @State private var filtro = 0; @State private var borrar = false
    private var l: [Registro] { z.historial.filter { filtro == 0 || (filtro == 1) != $0.envia } }
    var body: some View {
        Group { if z.historial.isEmpty && z.recuerdos.enlaces.isEmpty { List { cajones; Section { VStack(spacing: 8) { Text("Todavía no hay nada").font(.title3.weight(.semibold)); Text("Lo que mandes y recibas queda anotado aquí.").font(.subheadline).foregroundStyle(.secondary); Button("Mandar algo") { z.pagina = 0 }.padding(.top, 6) }.multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.vertical, 30) } } }
            else { List { cajones; if !z.recuerdos.enlaces.isEmpty && filtro != 1 { Section("Enlaces activos") { ForEach(z.recuerdos.enlaces) { e in Button { z.enlaceListo = e } label: { HStack(spacing: 14) { Image(systemName: "link").foregroundStyle(Color.jamaica).frame(width: 30); VStack(alignment: .leading, spacing: 2) { Text(e.nombre).font(.body.weight(.medium)); Text(vence(e)).font(.subheadline).foregroundStyle(.secondary) } } }.foregroundStyle(.primary).swipeActions { Button("Borrar", role: .destructive) { z.borrarEnlace(e) } } } } }; Section { ForEach(l) { r in fila(r).swipeActions(edge: .leading) { if r.envia, (r.quien?.count == 16 || r.quien == "nimbo"), r.origen?.isEmpty == false { Button("Mandar otra vez") { z.pagina = 0; z.reenviar(r) }.tint(.jamaica) } }.swipeActions { Button("Quitar", role: .destructive) { z.historial.removeAll { $0.id == r.id }; z.guardarHistorial() } } } } header: { Picker("Ver", selection: $filtro) { Text("Todo").tag(0); Text("Recibido").tag(1); Text("Enviado").tag(2) }.pickerStyle(.segmented).textCase(nil).padding(.bottom, 8).listRowInsets(EdgeInsets()) } footer: { Text("Los archivos están en la app Archivos, en la carpeta Zas de tu iPhone.") } } } }
        .navigationTitle("Historial").toolbar { if !z.historial.isEmpty { Button("Borrar") { borrar = true } } }
        .confirmationDialog("Lo que recibiste se queda en tu iPhone.", isPresented: $borrar, titleVisibility: .visible) { Button("Borrar el historial", role: .destructive) { z.historial = []; z.guardarHistorial() } }
    }
    private var cajones: some View { let _ = (z.nReserva, z.nCarpeta); let n = z.comun.lista().count, k = z.reserva.lista().filter { $0.borra == 0 }.count
        return Section { NavigationLink { CarpetaV() } label: { renglon("folder.badge.person.crop", "Carpeta compartida", n == 0 ? "En todos tus aparatos" : n == 1 ? "1 archivo" : "\(n) archivos") }
            NavigationLink { AparteV() } label: { renglon("faceid", "Con Face ID", k == 0 ? "Para lo delicado" : k == 1 ? "1 cosa guardada" : "\(k) cosas guardadas") } } }
    private func renglon(_ i: String, _ t: String, _ d: String) -> some View { HStack(spacing: 14) { Image(systemName: i).font(.title2).foregroundStyle(Color.jamaica).frame(width: 34); VStack(alignment: .leading, spacing: 2) { Text(t).font(.body.weight(.medium)); Text(d).font(.subheadline).foregroundStyle(.secondary) } }.padding(.vertical, 3) }
    private func vence(_ e: Enlace) -> String { let h = Int(e.caduca.timeIntervalSinceNow / 3600); return h < 1 ? "Vence en menos de 1 hora" : h < 48 ? "Vence en \(h) horas" : "Vence en \(h / 24) días" }
    @ViewBuilder private func fila(_ r: Registro) -> some View {
        let i = r.items.first
        if r.items.count == 1, let i = i, !r.envia, r.estado == .listo { Button { Acciones.abrir(i, r.lugares[0]) } label: { cara(r, i) }.foregroundStyle(.primary) } else { NavigationLink { Lista(r: r) } label: { cara(r, i) } }
    }
    private func cara(_ r: Registro, _ i: Item?) -> some View {
        HStack(spacing: 14) {
            MiniHist(x: r.x, n: 0, c: i?.c ?? "archivo").frame(width: 48, height: 48).clipShape(RoundedRectangle(cornerRadius: 11, style: .continuous))
            VStack(alignment: .leading, spacing: 2) { Text(r.items.count == 1 && (["texto", "enlace"].contains(i?.c ?? "") || r.borra == true) ? i?.v ?? i?.n ?? "" : resumen(r.items)).font(.body.weight(.medium)).lineLimit(2); Text("\(r.envia ? "A" : "De") \(r.con), \(r.cuando.formatted(.relative(presentation: .named)))").font(.subheadline).foregroundStyle(.secondary)
                if r.estado != .listo { Text(r.estado == .rechazado ? "No lo aceptó" : r.estado == .cancelado ? "Cancelado" : "Se cortó").font(.subheadline).foregroundStyle(.red) } }
        }.padding(.vertical, 3)
    }
}
private struct MiniHist: View { let x: String, n: Int, c: String; @State private var i: UIImage?
    var body: some View { ZStack { Color(.tertiarySystemFill); if let i = i { Image(uiImage: i).resizable().scaledToFill() } else { Image(systemName: iconoClase(c)).foregroundStyle(Color.jamaica) } }.task { let u = Miniaturas.archivo(x, n); i = await Task.detached { UIImage(contentsOfFile: u.path) }.value } } }
private struct Lista: View {
    let r: Registro; @EnvironmentObject var z: Zas; @Environment(\.dismiss) private var cerrar
    var body: some View { List(Array(r.items.enumerated()), id: \.offset) { n, i in Button { if !r.envia || i.enOferta { Acciones.abrir(i, r.lugares[n]) } } label: { HStack(spacing: 12) { MiniHist(x: r.x, n: n, c: i.c).frame(width: 38, height: 38).clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous)); Text(i.c == "wifi" ? i.n : i.v ?? i.corto).lineLimit(2); Spacer(); if i.s > 0 { Text(peso(i.s)).font(.subheadline).foregroundStyle(.secondary) } } }.foregroundStyle(.primary) }
        .navigationTitle((r.envia ? "A " : "De ") + r.con).navigationBarTitleDisplayMode(.inline).toolbar { if r.envia, (r.quien?.count == 16 || r.quien == "nimbo"), r.origen?.isEmpty == false { Button("Mandar otra vez") { cerrar(); z.pagina = 0; z.reenviar(r) } }; if !r.envia && r.estado == .listo { Button { Acciones.compartir(r) } label: { Label("Compartir", systemImage: "square.and.arrow.up") } } } }
}

struct AjustesV: View {
    @EnvironmentObject var z: Zas; @AppStorage("tema") private var tema = 0; @AppStorage("fotos") private var fotos = true; @AppStorage("copiar") private var copiar = true; @AppStorage("compatible") private var compatible = false; @AppStorage("sonidos") private var sonidos = true; @AppStorage("juntar") private var juntar = true; @State private var nimbo = false
    @AppStorage("lejos") private var lejos = true; @AppStorage("revisarZip") private var revisarZip = true; @AppStorage("ligerasBt") private var ligerasBt = true
    var body: some View {
        Form {
            Section { HStack(spacing: 16) { Circulo(id: z.nodo.yo.id, tipo: Zas.tipo, lado: 62); TextField("Tu nombre", text: $z.nombreGuardado).font(.title3.weight(.semibold)).submitLabel(.done).onSubmit { z.ven = z.ven } }.padding(.vertical, 4) } footer: { Text("Así te ven los demás.") }
            Section { Picker("¿Quién te ve?", selection: $z.ven) { ForEach(Ven.allCases) { Text($0.titulo).tag($0) } } } footer: { Text(["Cualquiera cerca puede ofrecerte algo. Tú decides si lo aceptas.", "Después solo te ofrecen cosas tus aparatos de confianza.", "Lo que manden los demás se rechaza solo.", "No apareces en ningún aparato. Tú sí puedes mandar."][z.ven.rawValue] + " Para empezar a recibir, Zas tiene que estar abierta. Si sales a la mitad, termina de pasar y ves el avance en la pantalla de bloqueo.") }
            Section { Toggle("Juntar los teléfonos", isOn: $juntar) } footer: { Text("Pones uno junto al otro, con Zas abierta en los dos, y se abre el envío.") }
            Section("Recibir") { Toggle("Guardar fotos y videos en Fotos", isOn: $fotos); Toggle("Copiar textos y enlaces al llegar", isOn: $copiar); Toggle("Revisar los ZIP antes de recibirlos", isOn: $revisarZip) }
            Section { Toggle("Mandar fotos en formato compatible", isOn: $compatible) } header: { Text("Mandar") } footer: { Text("Convierte HEIC a JPEG y los videos a H.264. Tarda un poco más, pero se abren en cualquier Android viejo.") }
            Section { Toggle("Fotos ligeras por Bluetooth", isOn: $ligerasBt) } footer: { Text("Cuando no hay Wi-Fi, las fotos van reducidas y llegan mucho más rápido. Los originales no se tocan.") }
            Section { Toggle("Mensajes a distancia", isOn: $lejos) } header: { Text("Con quien está lejos") } footer: { Text("Solo texto, con quien ya se hayan visto una vez. Le llega cuando agarre internet, y los dos necesitan Zas abierta en algún momento. Va cifrado y pasa por ntfy.sh, un buzón gratis que lo guarda 12 horas; se vuelve a dejar mientras no llegue.") }
            Section("Apariencia") { Picker("Tema", selection: $tema) { Text("Automático").tag(0); Text("Claro").tag(1); Text("Oscuro").tag(2) }.pickerStyle(.segmented); Toggle("Sonidos de Zas", isOn: $sonidos) }
            Section { if let n = z.recuerdos.nimbo { HStack { Label(n.nombre, systemImage: "cloud"); Spacer(); Button("Quitar") { z.ponerNimbo(nil) } } } else { Button { nimbo = true } label: { Label("Conectar con Nimbo", systemImage: "cloud") } } } header: { Text("Nimbo") } footer: { Text("Para guardar en tu nube igual que se lo mandas a alguien.") }.sheet(isPresented: $nimbo) { NimboV().environmentObject(z).tint(.jamaica) }
            if z.recuerdos.nimbo != nil { RespaldoFila(r: Respaldo.yo) }
            Section { NavigationLink { MudarV() } label: { Label("Cambiar de teléfono", systemImage: "iphone.and.arrow.forward") } } footer: { Text("Pasa fotos y contactos de un jalón. Si se corta, sigue donde iba.") }
            if !z.confianza.isEmpty { Section("De confianza") { ForEach(z.confianza.sorted { $0.value < $1.value }, id: \.key) { k, v in Text(v).swipeActions { Button("Quitar", role: .destructive) { z.confianza[k] = nil } } } } }
            if !z.bloqueados.isEmpty { Section("Bloqueados") { ForEach(z.bloqueados.sorted { $0.value < $1.value }, id: \.key) { k, v in HStack { Text(v); Spacer(); Button("Permitir") { z.bloqueados[k] = nil } } } } }
            Section { Link("Ver el código", destination: URL(string: "https://github.com/LaloCF2/Share")!) } footer: { Text("Zas \(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""), de LaloCF. Todo va cifrado de un aparato al otro. Solo usan internet los enlaces y los mensajes a distancia.") }
        }.navigationTitle("Ajustes").tint(.jamaica)
    }
}

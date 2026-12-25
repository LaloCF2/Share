import SwiftUI

extension Color {
    init(_ h: UInt32) { self.init(red: Double(h >> 16 & 255) / 255, green: Double(h >> 8 & 255) / 255, blue: Double(h & 255) / 255) }
    static let jamaica = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(red: 1, green: 0.36, blue: 0.49, alpha: 1) : UIColor(red: 0.83, green: 0.13, blue: 0.3, alpha: 1) })
}
/// Cada aparato tiene su color, sacado de su id: el mismo que se ve en Android.
func sabor(_ id: String) -> Color { [Color(0xD3224C), Color(0xE08A00), Color(0x4F9A14), Color(0x0D7FC4), Color(0x7447D1), Color(0x00897B)][Int(Int(id.prefix(6), radix: 16) ?? 0) % 6] }
func iconoTipo(_ t: String) -> String { ["iphone": "iphone", "ipad": "ipad", "tablet": "ipad.landscape", "pc": "laptopcomputer", "mac": "laptopcomputer", "web": "globe", "nube": "cloud.fill", "enlace": "link"][t] ?? "candybarphone" }
func iconoClase(_ c: String) -> String { ["foto": "photo", "video": "film", "app": "app.badge", "contacto": "person.crop.circle", "texto": "text.alignleft", "enlace": "link", "lugar": "mappin.and.ellipse", "wifi": "wifi"][c] ?? "doc" }

extension View {
    /// Vidrio líquido en iOS 26 o superior; antes, el material de siempre.
    @ViewBuilder func vidrio<S: Shape>(_ s: S) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26, *) { glassEffect(.regular, in: s) } else { background(.regularMaterial, in: s).shadow(color: .black.opacity(0.12), radius: 14, y: 5) }
        #else
        background(.regularMaterial, in: s).shadow(color: .black.opacity(0.12), radius: 14, y: 5)
        #endif
    }
}
struct Hundir: ButtonStyle { func makeBody(configuration c: Configuration) -> some View { c.label.scaleEffect(c.isPressed ? 0.93 : 1).opacity(c.isPressed ? 0.75 : 1).animation(.spring(response: 0.28, dampingFraction: 0.6), value: c.isPressed) } }
struct Lleno: ButtonStyle { var suave = false; func makeBody(configuration c: Configuration) -> some View { c.label.font(.body.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 50).foregroundStyle(suave ? Color.primary : .white).background(suave ? AnyShapeStyle(Color(.tertiarySystemFill)) : AnyShapeStyle(Color(0xD3224C)), in: RoundedRectangle(cornerRadius: 15, style: .continuous)).scaleEffect(c.isPressed ? 0.97 : 1).animation(.spring(response: 0.25), value: c.isPressed) } }

/// Un aparato, como en la hoja de compartir: círculo con su anillo de avance.
struct Circulo: View {
    let id: String, tipo: String; var avance: Double? = nil, espera = false, listo = false, lado: CGFloat = 76
    @Environment(\.accessibilityReduceMotion) private var quieto; @State private var gira = false
    var body: some View {
        ZStack {
            Circle().fill(sabor(id).gradiente).padding(avance != nil || espera || listo ? 6 : 0)
            Image(systemName: listo ? "checkmark" : iconoTipo(tipo)).font(.system(size: lado * 0.36, weight: listo ? .bold : .regular)).foregroundStyle(.white)
            if let a = avance, !listo { Circle().stroke(Color(.tertiarySystemFill), lineWidth: 3.5).padding(1.75); Circle().trim(from: 0, to: a).stroke(sabor(id), style: .init(lineWidth: 3.5, lineCap: .round)).rotationEffect(.degrees(-90)).padding(1.75).animation(.linear(duration: 0.2), value: a) }
            if espera { Circle().trim(from: 0, to: 0.28).stroke(sabor(id), style: .init(lineWidth: 3.5, lineCap: .round)).padding(1.75).rotationEffect(.degrees(gira ? 360 : 0)).onAppear { withAnimation(.linear(duration: 1.1).repeatForever(autoreverses: false)) { gira = true } } }
            if listo { Circle().stroke(sabor(id), lineWidth: 3.5).padding(1.75) }
        }.frame(width: lado, height: lado).animation(.spring(response: 0.4, dampingFraction: 0.7), value: listo).animation(.spring(response: 0.4), value: avance != nil)
    }
}
extension Color { var gradiente: LinearGradient { LinearGradient(colors: [opacity(0.82), self], startPoint: .top, endPoint: .bottom) } }

/// Los aros de cuando se está buscando.
struct Aros: View {
    @Environment(\.accessibilityReduceMotion) private var quieto
    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30, paused: quieto)) { t in Canvas { c, s in
            let f = quieto ? 0.2 : t.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 4) / 4, m = min(s.width, s.height) / 2
            for i in 0..<4 { let q = (f + Double(i) / 4).truncatingRemainder(dividingBy: 1), r = m * (0.2 + 0.8 * q); c.stroke(Path(ellipseIn: CGRect(x: s.width / 2 - r, y: s.height / 2 - r, width: 2 * r, height: 2 * r)), with: .color(.jamaica.opacity(0.4 * (1 - q))), lineWidth: 1.5) }
        } }.accessibilityHidden(true)
    }
}

struct Mini: View {
    let f: Fuente; @State private var img: UIImage?
    var body: some View { ZStack { Color(.tertiarySystemFill); if let i = img { Image(uiImage: i).resizable().scaledToFill() } else { Image(systemName: iconoClase(f.item.c)).font(.title2).foregroundStyle(Color.jamaica) } }.clipped()
        .task(id: f.id) { guard let u = f.url, f.item.c == "foto" || f.item.c == "video" else { return }; let c = f.item.c; img = await Task.detached { Miniaturas.de(u, c, 240) }.value } }
}

import ActivityKit
import SwiftUI
import WidgetKit

@main struct AvanceBundle: WidgetBundle { var body: some Widget { AvanceVista() } }

/// El avance del envío en la pantalla de bloqueo.
struct AvanceVista: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: AvanceDatos.self) { c in
            HStack(spacing: 16) {
                anillo(c.state, c.attributes.color).frame(width: 50, height: 50)
                VStack(alignment: .leading, spacing: 3) { Text(c.attributes.titulo).font(.headline).lineLimit(1); Text(c.attributes.que).font(.subheadline).foregroundStyle(.secondary).lineLimit(1); Text(c.state.detalle).font(.subheadline).foregroundStyle(.secondary).monospacedDigit().lineLimit(1) }
                Spacer(minLength: 0)
            }.padding(18).activityBackgroundTint(nil)
        } dynamicIsland: { c in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { anillo(c.state, c.attributes.color).frame(width: 40, height: 40) }
                DynamicIslandExpandedRegion(.center) { VStack(alignment: .leading) { Text(c.attributes.titulo).font(.headline).lineLimit(1); Text(c.state.detalle).font(.caption).foregroundStyle(.secondary).monospacedDigit() } }
            } compactLeading: { Image(systemName: "arrow.left.arrow.right").foregroundStyle(tono(c.attributes.color)) } compactTrailing: { Text("\(Int(c.state.fraccion * 100)) %").monospacedDigit() } minimal: { anillo(c.state, c.attributes.color) }
        }
    }
    private func tono(_ id: String) -> Color { [Color(red: 0.94, green: 0.25, blue: 0.4), Color(red: 0.95, green: 0.6, blue: 0.1), Color(red: 0.4, green: 0.7, blue: 0.2), Color(red: 0.1, green: 0.55, blue: 0.85), Color(red: 0.52, green: 0.35, blue: 0.9), Color(red: 0, green: 0.6, blue: 0.54)][(Int(id.prefix(6), radix: 16) ?? 0) % 6] }
    private func anillo(_ e: AvanceDatos.ContentState, _ id: String) -> some View {
        ZStack { Circle().stroke(.quaternary, lineWidth: 4.5); Circle().trim(from: 0, to: e.fraccion).stroke(tono(id), style: .init(lineWidth: 4.5, lineCap: .round)).rotationEffect(.degrees(-90)); if e.fin { Image(systemName: "checkmark").font(.headline.bold()).foregroundStyle(tono(id)) } else { Text("\(Int(e.fraccion * 100))").font(.system(size: 15, weight: .semibold)).monospacedDigit() } }.padding(2)
    }
}

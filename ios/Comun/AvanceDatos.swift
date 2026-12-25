import ActivityKit

@available(iOS 16.1, *)
struct AvanceDatos: ActivityAttributes {
    struct ContentState: Codable, Hashable { var fraccion: Double, detalle: String, fin: Bool }
    var titulo: String, que: String, color: String
}

import Foundation

/// Un renglón de la lista compartida. Gana el cambio más reciente. Igual a Lista.kt.
struct Renglon: Identifiable, Equatable {
    var x: String, t: String, hecho: Bool, d: Int64, borrado = false
    var id: String { x }
    var mapa: Obj { ["x": x, "t": t, "h": hecho, "d": d, "b": borrado] }
    init(x: String, t: String, hecho: Bool, d: Int64, borrado: Bool = false) { self.x = x; self.t = t; self.hecho = hecho; self.d = d; self.borrado = borrado }
    init?(_ o: Obj) { guard let x = o.s("x"), !x.isEmpty, let t = o.s("t") else { return nil }; self.x = String(x.prefix(40)); self.t = String(t.prefix(300)); hecho = o["h"] as? Bool == true; d = o.n("d"); borrado = o["b"] as? Bool == true }
}

final class ListaComun: @unchecked Sendable {
    private let archivo: URL, l = NSRecursiveLock(); private var todos: [String: Renglon] = [:], orden: [String] = []
    var alCambiar: () -> Void = {}
    init(_ u: URL) {
        archivo = u
        if let d = try? Data(contentsOf: u), let o = objeto(d) { for m in o["l"] as? [Obj] ?? [] { if let r = Renglon(m) { if todos[r.x] == nil { orden.append(r.x) }; todos[r.x] = r } } }
    }
    private func dentro<T>(_ f: () -> T) -> T { l.lock(); defer { l.unlock() }; return f() }
    private static func ahora() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
    func todo() -> [Renglon] { dentro { let v = orden.compactMap { todos[$0] }.filter { !$0.borrado }; return v.filter { !$0.hecho } + v.filter { $0.hecho } } }
    func mapa() -> [Obj] { dentro { orden.compactMap { todos[$0]?.mapa } } }
    func agregar(_ t: String) { let v = t.trimmingCharacters(in: .whitespacesAndNewlines); if !v.isEmpty { poner(Renglon(x: azar(6).hex, t: String(v.prefix(300)), hecho: false, d: ListaComun.ahora())) } }
    func marcar(_ x: String, _ hecho: Bool) { cambiar(x) { $0.hecho = hecho } }
    func quitar(_ x: String) { cambiar(x) { $0.borrado = true; $0.t = "" } }
    func limpiar() { for r in todo() where r.hecho { quitar(r.x) } }
    private func cambiar(_ x: String, _ f: (inout Renglon) -> Void) { guard var r = dentro({ todos[x] }) else { return }; let antes = r.d; f(&r); r.d = max(ListaComun.ahora(), antes + 1); poner(r) }
    private func poner(_ r: Renglon) { dentro { if todos[r.x] == nil { orden.append(r.x) }; todos[r.x] = r; guardar() }; alCambiar() }
    /// Junta lo del otro con lo de aquí. Devuelve true si algo cambió.
    @discardableResult func mezclar(_ otros: [Obj]) -> Bool {
        let cambio: Bool = dentro {
            var c = false
            for m in otros.prefix(2000) { guard let r = Renglon(m) else { continue }; if let y = todos[r.x] { if r.d > y.d { todos[r.x] = r; c = true } } else { orden.append(r.x); todos[r.x] = r; c = true } }
            // Lo borrado se olvida al mes: para entonces ya se enteraron todos
            let viejo = ListaComun.ahora() - 30 * 86_400_000, fuera = todos.values.filter { $0.borrado && $0.d < viejo }.map(\.x)
            if !fuera.isEmpty { for x in fuera { todos[x] = nil }; orden.removeAll { fuera.contains($0) }; c = true }
            if c { guardar() }
            return c
        }
        if cambio { alCambiar() }
        return cambio
    }
    private func guardar() { try? FileManager.default.createDirectory(at: archivo.deletingLastPathComponent(), withIntermediateDirectories: true); try? json(["l": mapa()]).write(to: archivo, options: .atomic) }
}

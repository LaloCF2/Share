import Foundation

private func pesoEn(_ u: URL) -> Int64 { ((try? FileManager.default.attributesOfItem(atPath: u.path))?[.size] as? NSNumber)?.int64Value ?? -1 }
private func ahora() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
private func espacio(_ u: URL) -> Int64 { (try? u.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]).volumeAvailableCapacityForImportantUsage) ?? 0 }
private func copiar(_ f: Fuente, a d: URL) throws { guard let u = f.url else { throw Falla.fuente("No se pudo leer " + f.item.corto) }; let r = f.raiz ?? u, s = r.startAccessingSecurityScopedResource(); defer { if s { r.stopAccessingSecurityScopedResource() } }; try? FileManager.default.removeItem(at: d); try FileManager.default.copyItem(at: u, to: d) }

/// La carpeta que comparten varios aparatos. Cada cosa tiene su propio id y nunca se edita: agregar crea un id nuevo y quitar deja una marca.
/// Por eso dos aparatos nunca se pisan un archivo. Igual a Carpeta.kt.
final class Carpeta: @unchecked Sendable {
    /// [n]: nombre original. [a]: con qué nombre quedó aquí. [b]: se quitó para todos. [o]: se quitó solo de este aparato.
    struct Cosa: Codable, Identifiable, Equatable { var id: String, n: String, s: Int64, d: Int64, m: String, c: String, de: String, t: Int64, b = false, a = "", o = false }
    let dir: URL; private let cambio: () -> Void, l = NSRecursiveLock(); private var todo: [String: Cosa] = [:], bajando: Set<String> = []
    private var indice: URL { dir.appendingPathComponent(".zas.json") }
    init(_ d: URL, _ f: @escaping () -> Void = {}) { dir = d; cambio = f; try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true); if let x = try? JSONDecoder().decode([Cosa].self, from: Data(contentsOf: indice)) { for c in x { todo[c.id] = c } } }
    private func dentro<T>(_ f: () throws -> T) rethrows -> T { l.lock(); defer { l.unlock() }; return try f() }
    private func guardar() { try? JSONEncoder().encode(Array(todo.values)).write(to: indice, options: .atomic) }
    private func libre(_ n: String) -> String { let e = (n as NSString).pathExtension, b = e.isEmpty ? n : String(n.dropLast(e.count + 1)); var f = n, k = 1; while FileManager.default.fileExists(atPath: dir.appendingPathComponent(f).path) { f = b + " (\(k))" + (e.isEmpty ? "" : "." + e); k += 1 }; return f }
    private func leer(_ o: Obj) -> Cosa? { guard let id = o.s("id"), id.range(of: "^[0-9a-f]{16}$", options: .regularExpression) != nil else { return nil }; let i = Item(o); if i.enOferta { return nil }; return Cosa(id: id, n: i.corto, s: i.s, d: i.d, m: i.m, c: i.c, de: String((o.s("de") ?? "").filter { !$0.isNewline }.prefix(40)), t: o.n("t"), b: o["b"] as? Bool == true) }

    func lista() -> [Cosa] { dentro { todo.values.filter { !$0.b && !$0.o && !$0.a.isEmpty }.sorted { $0.t > $1.t } } }
    func buscar(_ id: String) -> Cosa? { dentro { todo[id].flatMap { !$0.b && !$0.o && !$0.a.isEmpty ? $0 : nil } } }
    func archivo(_ x: Cosa) -> URL { dir.appendingPathComponent(x.a) }
    func peso(_ x: Cosa) -> Int64 { pesoEn(archivo(x)) }
    func libre() -> Int64 { espacio(dir) }
    func mapa() -> [Obj] { dentro { todo.values.filter { $0.b || (!$0.o && !$0.a.isEmpty) }.suffix(8000).map { x in var o: Obj = ["id": x.id, "n": x.n, "s": x.s, "d": x.d, "m": x.m, "c": x.c, "de": x.de, "t": x.t]; if x.b { o["b"] = true }; return o } } }

    func meter(_ f: Fuente, _ de: String) throws {
        let id = azar(8).hex, i = f.item, tmp = dir.appendingPathComponent(".\(id).parte"); try copiar(f, a: tmp)
        try dentro { let a = libre(i.corto), d = dir.appendingPathComponent(a); try FileManager.default.moveItem(at: tmp, to: d); todo[id] = Cosa(id: id, n: i.corto, s: pesoEn(d), d: i.d, m: i.m, c: i.c, de: de, t: ahora(), a: a); guardar() }; cambio()
    }
    /// Se quita de aquí y de todos los demás.
    func quitar(_ id: String) { dentro { guard var x = todo[id] else { return }; if !x.a.isEmpty { try? FileManager.default.removeItem(at: archivo(x)) }; x.b = true; x.a = ""; x.t = ahora(); todo[id] = x; guardar() }; cambio() }
    /// Desde la app Archivos también se puede meter y quitar. Lo que se borra allá solo se va de este aparato.
    func revisar(_ de: String) {
        let hubo = dentro { () -> Bool in var h = false; let fm = FileManager.default
            for (k, x) in todo where !x.b && !x.o && !x.a.isEmpty && !fm.fileExists(atPath: archivo(x).path) { todo[k]!.o = true; h = true }
            let ya = Set(todo.values.filter { !$0.b && !$0.o }.map(\.a))
            for u in (try? fm.contentsOfDirectory(at: dir, includingPropertiesForKeys: [.isRegularFileKey, .contentModificationDateKey], options: [.skipsHiddenFiles])) ?? [] where !ya.contains(u.lastPathComponent) {
                // Recién copiado puede estar a medias: se espera a que se quede quieto
                guard let r = try? u.resourceValues(forKeys: [.isRegularFileKey, .contentModificationDateKey]), r.isRegularFile == true, Date().timeIntervalSince(r.contentModificationDate ?? .distantPast) > 3, let f = Fuente.archivo(u) else { continue }
                let id = azar(8).hex; todo[id] = Cosa(id: id, n: u.lastPathComponent, s: f.item.s, d: f.item.d, m: f.item.m, c: f.item.c, de: de, t: ahora(), a: u.lastPathComponent); h = true }
            if h { guardar() }; return h }
        if hubo { cambio() }
    }

    /// Aplica lo que el otro quitó y dice qué falta bajar.
    func mezclar(_ otros: [Obj]) -> [Cosa] {
        var hubo = false, faltan: [Cosa] = []
        dentro { for o in otros.prefix(10_000) { guard let x = leer(o) else { continue }; let y = todo[x.id]
            if x.b { if y?.b != true { if let z = y, !z.a.isEmpty { try? FileManager.default.removeItem(at: archivo(z)) }; todo[x.id] = x; hubo = true } } else if y == nil { faltan.append(x) } }
            if hubo { guardar() } }
        if hubo { cambio() }; return faltan
    }
    private func apartar(_ id: String) -> Bool { dentro { todo[id] == nil && bajando.insert(id).inserted } }
    private func soltar(_ id: String) { dentro { _ = bajando.remove(id) } }
    /// [trae] escribe lo que falta desde donde se quedó; devuelve false si el otro ya no lo tiene.
    func recibir(_ x: Cosa, _ trae: (Int64, FileHandle) async throws -> Bool) async throws {
        guard apartar(x.id) else { return }; defer { soltar(x.id) }
        let fm = FileManager.default, tmp = dir.appendingPathComponent(".\(x.id).parte"); var p = max(0, pesoEn(tmp)); if p > x.s { try? fm.removeItem(at: tmp); p = 0 }
        if !fm.fileExists(atPath: tmp.path) { fm.createFile(atPath: tmp.path, contents: nil) }
        if p < x.s { let h = try FileHandle(forWritingTo: tmp); try h.seek(toOffset: UInt64(p)); do { let hay = try await trae(p, h); try h.close(); if !hay { try? fm.removeItem(at: tmp); return } } catch { try? h.close(); throw error } }
        dentro { if todo[x.id] != nil { try? fm.removeItem(at: tmp); return }; let a = libre(x.n), d = dir.appendingPathComponent(a); guard (try? fm.moveItem(at: tmp, to: d)) != nil else { return }; if x.d > 0 { try? fm.setAttributes([.modificationDate: Date(timeIntervalSince1970: Double(x.d) / 1000)], ofItemAtPath: d.path) }; var y = x; y.a = a; todo[x.id] = y; guardar() }
        cambio()
    }
}

/// Lo que se guarda aparte: lo que va con Face ID y lo que se borra solo después de verlo. Vive en la carpeta privada de la app. Igual a Reserva en Carpeta.kt.
final class Reserva: Destino, @unchecked Sendable {
    /// [borra]: segundos que se puede ver; 0 si se queda. [abierta]: cuándo se abrió por primera vez.
    struct Cosa: Codable, Identifiable, Equatable { var id: String, item: Item, de: String, cuando: Int64, borra = 0, abierta: Int64 = 0
        /// Si nadie la abre, se borra a los 3 días.
        var vence: Int64 { borra == 0 ? .max : abierta > 0 ? abierta + Int64(borra) * 1000 : cuando + 3 * 86_400_000 } }
    let dir: URL; private let cambio: () -> Void, l = NSRecursiveLock(); private var todo: [Cosa] = []
    private var indice: URL { dir.appendingPathComponent("indice.json") }
    init(_ d: URL, _ f: @escaping () -> Void = {}) {
        dir = d; cambio = f; let fm = FileManager.default; try? fm.createDirectory(at: d.appendingPathComponent("partes"), withIntermediateDirectories: true, attributes: [.protectionKey: FileProtectionType.completeUnlessOpen])
        var u = d, v = URLResourceValues(); v.isExcludedFromBackup = true; try? u.setResourceValues(v); todo = (try? JSONDecoder().decode([Cosa].self, from: Data(contentsOf: indice))) ?? []; _ = limpiar()
    }
    private func dentro<T>(_ f: () throws -> T) rethrows -> T { l.lock(); defer { l.unlock() }; return try f() }
    private func anotar() { try? JSONEncoder().encode(todo).write(to: indice, options: [.atomic, .completeFileProtectionUnlessOpen]) }
    private func parte(_ de: String, _ i: Item) -> URL { dir.appendingPathComponent("partes/" + sha(Data("\(de)|\(i.n)|\(i.s)|\(i.d)".utf8)).prefix(10).hex) }

    func avance(_ de: String, _ i: Item) -> Int64 { max(0, pesoEn(parte(de, i))) }
    func abrir(_ de: String, _ i: Item, _ desde: Int64) throws -> FileHandle { let u = parte(de, i); if !FileManager.default.fileExists(atPath: u.path) { guard FileManager.default.createFile(atPath: u.path, contents: nil) else { throw Falla.puente("No se pudo guardar") } }; let h = try FileHandle(forWritingTo: u); try h.truncate(atOffset: UInt64(desde)); return h }
    func terminar(_ de: String, _ i: Item, _ x: String, _ indice: Int) async throws -> String { try guardar(de, de, i, 0) }
    func libre() -> Int64 { espacio(dir) }
    /// Se llama cuando ya llegó completo. [quien] es su id y [de] su nombre.
    func guardar(_ quien: String, _ de: String, _ i: Item, _ borra: Int) throws -> String {
        let id = azar(8).hex; if !i.enOferta { let p = parte(quien, i), d = archivo(id); if i.s == 0 { FileManager.default.createFile(atPath: d.path, contents: nil) } else { try FileManager.default.moveItem(at: p, to: d) } }
        dentro { todo.append(Cosa(id: id, item: i, de: de, cuando: ahora(), borra: borra)); anotar() }; cambio(); return "aparte:" + id
    }
    /// Guarda aquí una copia de algo que ya estaba en el aparato.
    func meter(_ f: Fuente, _ de: String) throws { let id = azar(8).hex; var i = f.item; if !i.enOferta { try copiar(f, a: archivo(id)); i.s = pesoEn(archivo(id)) }; dentro { todo.append(Cosa(id: id, item: i, de: de, cuando: ahora())); anotar() }; cambio() }

    private func archivo(_ id: String) -> URL { dir.appendingPathComponent(id) }
    /// Con su extensión, para que iOS sepa qué es al enseñarlo.
    func archivo(_ x: Cosa) -> URL { let u = archivo(x.id), e = (x.item.n as NSString).pathExtension; if e.isEmpty { return u }; let v = dir.appendingPathComponent(x.id + "." + e); if FileManager.default.fileExists(atPath: u.path) { try? FileManager.default.moveItem(at: u, to: v) }; return v }
    func lista() -> [Cosa] { dentro { todo.sorted { $0.cuando > $1.cuando } } }
    func buscar(_ id: String) -> Cosa? { let k = id.replacingOccurrences(of: "aparte:", with: ""); return dentro { todo.first { $0.id == k } } }
    /// Empieza a correr su tiempo.
    func ver(_ x: Cosa) -> Cosa { var hubo = false; let y = dentro { () -> Cosa in guard let i = todo.firstIndex(where: { $0.id == x.id }) else { return x }; if todo[i].borra > 0 && todo[i].abierta == 0 { todo[i].abierta = ahora(); anotar(); hubo = true }; return todo[i] }; if hubo { cambio() }; return y }
    func quitar(_ x: Cosa) { dentro { try? FileManager.default.removeItem(at: archivo(x)); todo.removeAll { $0.id == x.id }; anotar() }; cambio() }
    /// Borra lo que ya cumplió su tiempo. Devuelve cuándo toca volver a revisar.
    func limpiar() -> Int64 { var hubo = false; let v = dentro { () -> Int64 in let t = ahora(); for x in todo where x.vence <= t { try? FileManager.default.removeItem(at: archivo(x)); hubo = true }; if hubo { todo.removeAll { $0.vence <= t }; anotar() }; return todo.map(\.vence).min() ?? .max }; if hubo { cambio() }; return v }
}

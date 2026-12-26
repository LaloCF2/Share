import Foundation

/// Un enlace ya creado. [dueno] es lo que permite borrarlo; solo lo tiene este iPhone.
struct Enlace: Codable, Identifiable, Equatable { var url: String, id: String, coleccion: Bool, dueno: String, caduca: Date, nombre: String, bytes: Int64, clave: Bool; var vivo: Bool { caduca > Date() } }

/// Enlaces para quien está lejos, con la API pública de storage.to. Igual a Enlaces.kt.
final class Enlaces: @unchecked Sendable {
    static let agente = "Zas/0.2 (+https://github.com/LaloCF2/Share)", no: Set = ["apk", "apks", "ipa", "exe", "scr", "com", "pif"]
    private let base = "https://storage.to/api"
    private let visitante: String = { let d = UserDefaults.standard; if let v = d.string(forKey: "visitante") { return v }; let v = "zas-" + azar(16).hex; d.set(v, forKey: "visitante"); return v }()
    private let red: URLSession = { let c = URLSessionConfiguration.ephemeral; c.timeoutIntervalForRequest = 90; c.httpMaximumConnectionsPerHost = 6; c.waitsForConnectivity = false; return URLSession(configuration: c) }()

    static func rechazados(_ l: [Item]) -> [Item] { l.filter { $0.c == "app" || no.contains(($0.n as NSString).pathExtension.lowercased()) } }

    private func pedir(_ m: String, _ ruta: String, _ dueno: String?, _ o: Obj? = nil) async throws -> Obj {
        for i in 0..<3 {
            var r = URLRequest(url: URL(string: base + ruta)!, timeoutInterval: 40); r.httpMethod = m; r.setValue("application/json", forHTTPHeaderField: "Accept"); r.setValue(visitante, forHTTPHeaderField: "X-Visitor-Token"); r.setValue(Enlaces.agente, forHTTPHeaderField: "User-Agent")
            if let d = dueno { r.setValue(d, forHTTPHeaderField: "X-Owner-Token") }; if m == "POST" { r.setValue("application/json", forHTTPHeaderField: "Content-Type"); r.httpBody = json(o ?? [:]) }
            if let (d, x) = try? await red.data(for: r), let h = x as? HTTPURLResponse {
                let j = objeto(d) ?? [:]; if h.statusCode < 400 { return j }
                if h.statusCode == 429 { let e = Double(h.value(forHTTPHeaderField: "Retry-After") ?? "") ?? 5; if e > 20 { throw Falla.puente("Hoy ya se hicieron muchos enlaces desde esta red. Intenta más tarde") }; try await Task.sleep(nanoseconds: UInt64(e * 1e9)); continue }
                if h.statusCode < 500 { throw Falla.puente("No se pudo crear el enlace: \(j.s("error") ?? "error \(h.statusCode)")") }
            }
            try await Task.sleep(nanoseconds: UInt64(i + 1) * 800_000_000)
        }
        throw Falla.puente("No se pudo crear el enlace. Revisa tu internet")
    }
    private func pedazo(_ f: Fuente, _ desde: Int64, _ n: Int64) throws -> Data {
        guard let u = f.url else { throw Falla.fuente("No se pudo leer " + f.item.corto) }; let s = f.raiz ?? u, a = s.startAccessingSecurityScopedResource(); defer { if a { s.stopAccessingSecurityScopedResource() } }
        guard n > 0 else { return Data() }; guard let h = try? FileHandle(forReadingFrom: u) else { throw Falla.fuente("No se pudo leer " + f.item.corto) }; defer { try? h.close() }
        try h.seek(toOffset: UInt64(desde)); guard let d = try h.read(upToCount: Int(n)), d.count == Int(n) else { throw Falla.fuente(f.item.corto + " cambió mientras se subía") }; return d
    }
    private func poner(_ url: String, _ d: Data, _ tipo: String?, _ cab: Obj?, _ avance: @escaping (Int64) -> Void) async throws -> String {
        guard let u = URL(string: url) else { throw Falla.red("dirección rara") }; var r = URLRequest(url: u, timeoutInterval: 180); r.httpMethod = "PUT"; if let t = tipo { r.setValue(t, forHTTPHeaderField: "Content-Type") }
        cab?.forEach { k, v in r.setValue(((v as? [Any])?.first ?? v) as? String, forHTTPHeaderField: k) }
        let g = Subida(avance); let (_, x) = try await red.upload(for: r, from: d, delegate: g); guard let h = x as? HTTPURLResponse, h.statusCode < 300 else { avance(-g.van); throw Falla.red("al subir") }
        avance(Int64(d.count) - g.van); return h.value(forHTTPHeaderField: "ETag") ?? ""
    }
    private final class Subida: NSObject, URLSessionTaskDelegate, @unchecked Sendable { var van: Int64 = 0; let f: (Int64) -> Void; init(_ f: @escaping (Int64) -> Void) { self.f = f }
        func urlSession(_ s: URLSession, task: URLSessionTask, didSendBodyData b: Int64, totalBytesSent t: Int64, totalBytesExpectedToSend e: Int64) { let d = t - van; van = t; f(d) } }
    private final class Cuenta: @unchecked Sendable { let l = NSLock(); var n: Int64 = 0; func suma(_ x: Int64) -> Int64 { l.lock(); defer { l.unlock() }; n += x; return n } }

    /// Sube todo. Los archivos grandes van en pedazos, tres a la vez, para llenar la conexión.
    func crear(_ fuentes: [Fuente], _ nombre: String, dias: Int, clave: String?, tope: Int?, _ t: Traspaso) async throws -> Enlace {
        let cuenta = Cuenta(); let suma: (Int64) -> Void = { t.hecho = cuenta.suma($0); t.medir() }
        func seguir() async throws { if t.cancelado { throw Falla.alto(porElOtro: false) }; while t.pausaMia && !t.cancelado { try await Task.sleep(nanoseconds: 200_000_000) } }
        func insistir<T>(_ x: (Int) async throws -> T) async throws -> T { var k = 0; while true { do { try await seguir(); return try await x(k) } catch { if let f = error as? Falla { switch f { case .alto, .fuente: throw f; default: break } }; k += 1; if k > 4 { throw error }; try await Task.sleep(nanoseconds: UInt64(k) * 900_000_000) } } }
        var col: Obj?; if fuentes.count > 1 { col = try await pedir("POST", "/collection", nil, ["expected_file_count": fuentes.count]) }
        let cid = (col?["collection"] as? Obj)?.s("id"); var dueno = col?.s("owner_token") ?? "", que = col?["collection"] as? Obj
        do {
            for f in fuentes {
                let i = f.item, n = String(i.n.replacingOccurrences(of: "/", with: "-").suffix(200)), tipo = i.m.isEmpty ? "application/octet-stream" : i.m
                let ini = try await pedir("POST", "/upload/init", nil, ["filename": n, "content_type": tipo, "size": i.s]); guard let llave = ini.s("r2_key") else { throw Falla.red("sin llave") }
                if ini.s("type") == "multipart" {
                    guard let sub = ini.s("upload_id"), let tok = ini.s("owner_token"), ini.n("part_size") > 0, ini.n("total_parts") > 0 else { throw Falla.red("pedazos raros") }
                    let tam = ini.n("part_size"), total = Int(ini.n("total_parts")), primeras = ini["initial_urls"] as? Obj ?? [:]
                    let uno: (Int) async throws -> Obj = { k in
                        let a = Int64(k - 1) * tam, e: String = try await insistir { v in
                            var u = v == 0 ? primeras.s("\(k)") : nil
                            if u == nil { u = (try await self.pedir("POST", "/upload/parts", tok, ["upload_id": sub, "part_numbers": [k]])["part_urls"] as? [Obj])?.first?.s("url") }
                            guard let w = u else { throw Falla.red("sin dirección") }; return try await self.poner(w, try self.pedazo(f, a, min(tam, i.s - a)), nil, nil, suma) }
                        return ["partNumber": k, "etag": e] }
                    do {
                        var partes: [Obj] = []
                        try await withThrowingTaskGroup(of: Obj.self) { g in var k = 1; while k <= min(3, total) { let q = k; g.addTask { try await uno(q) }; k += 1 }
                            while let p = try await g.next() { partes.append(p); if k <= total { let q = k; g.addTask { try await uno(q) }; k += 1 } } }
                        _ = try await pedir("POST", "/upload/complete-multipart", tok, ["upload_id": sub, "parts": partes.sorted { $0.n("partNumber") < $1.n("partNumber") }])
                    } catch { _ = try? await pedir("POST", "/upload/abort", tok, ["upload_id": sub]); throw error }
                } else { guard let u = ini.s("upload_url") else { throw Falla.red("sin dirección") }; _ = try await insistir { _ in try await self.poner(u, try self.pedazo(f, 0, i.s), tipo, ini["headers"] as? Obj, suma) } }
                var o: Obj = ["filename": n, "size": i.s, "content_type": tipo, "r2_key": llave]; if let c = cid { o["collection_id"] = c }
                let c = try await pedir("POST", "/upload/confirm", nil, o); if col == nil { que = c["file"] as? Obj; dueno = c.s("owner_token") ?? "" }
            }
        } catch { if let c = cid { _ = try? await pedir("DELETE", "/collection/" + c, dueno) }; throw error }
        guard let id = que?.s("id"), let url = que?.s("url"), url.hasPrefix("https://storage.to/") else { throw Falla.red("respuesta rara") }
        let r = (col != nil ? "/collection/" : "/file/") + id; if col != nil { _ = try await pedir("POST", r + "/ready", dueno) }
        do { // Primero la contraseña: el enlace no debe salir de aquí sin ella
            if let k = clave { _ = try await pedir("POST", r + "/password", dueno, ["password": k]) }
            _ = try await pedir("POST", r + "/expiry", dueno, ["days": dias]); if let k = tope { _ = try await pedir("POST", r + "/max-downloads", dueno, ["max_downloads": k]) }
        } catch { _ = try? await pedir("DELETE", r, dueno); throw error }
        return Enlace(url: url, id: id, coleccion: col != nil, dueno: dueno, caduca: Date().addingTimeInterval(Double(dias) * 86400), nombre: nombre, bytes: fuentes.reduce(0) { $0 + $1.item.s }, clave: clave != nil)
    }
    func borrar(_ e: Enlace) async throws { _ = try await pedir("DELETE", (e.coleccion ? "/collection/" : "/file/") + e.id, e.dueno) }
}

/// Nimbo, la nube personal, como si fuera un aparato más. [huella] identifica su certificado: se aprende al entrar y desde entonces no se acepta otro.
struct Nimbo: Codable, Equatable {
    var lugar: String, puerto: Int, nombre: String, huella: String, ficha: String
    private final class Guardia: NSObject, URLSessionDelegate, @unchecked Sendable { let espera: String; var vista = ""; init(_ h: String) { espera = h }
        func urlSession(_ s: URLSession, didReceive r: URLAuthenticationChallenge) async -> (URLSession.AuthChallengeDisposition, URLCredential?) {
            guard r.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust, let t = r.protectionSpace.serverTrust, let c = (SecTrustCopyCertificateChain(t) as? [SecCertificate])?.first else { return (.performDefaultHandling, nil) }
            let h = sha(SecCertificateCopyData(c) as Data).hex; vista = h; return espera.isEmpty || espera == h ? (.useCredential, URLCredential(trust: t)) : (.cancelAuthenticationChallenge, nil)
        } }
    private static func sesion(_ g: Guardia) -> URLSession { let c = URLSessionConfiguration.ephemeral; c.timeoutIntervalForRequest = 60; return URLSession(configuration: c, delegate: g, delegateQueue: nil) }
    private func pedido(_ m: String, _ r: String, _ q: [URLQueryItem] = [], espera: Double = 60) throws -> URLRequest {
        var u = URLComponents(); u.scheme = "https"; u.host = lugar; u.port = puerto; u.path = "/api/" + r; if !q.isEmpty { u.queryItems = q; u.percentEncodedQuery = u.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B") }
        guard let l = u.url else { throw Falla.puente("Esa dirección no es válida") }; var x = URLRequest(url: l, timeoutInterval: espera); x.httpMethod = m; x.setValue("1", forHTTPHeaderField: "X-Nimbo"); if !ficha.isEmpty { x.setValue("Bearer " + ficha, forHTTPHeaderField: "Authorization") }; return x
    }
    private static func leer(_ d: Data, _ r: URLResponse, _ dentro: Bool) throws -> Obj { let o = objeto(d) ?? [:], c = (r as? HTTPURLResponse)?.statusCode ?? 0; if c == 401 && dentro { throw Falla.puente("Nimbo pide la contraseña otra vez. Vuelve a conectarlo en Ajustes") }; if c >= 400 || c == 0 { throw Falla.puente(o.s("error") ?? "Nimbo contestó \(c)") }; return o }

    static func entrar(_ lugar: String, _ clave: String, _ aparato: String) async throws -> Nimbo {
        var h = lugar.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "https://", with: "").replacingOccurrences(of: "http://", with: ""); if let i = h.firstIndex(where: { $0 == "/" || $0 == ":" }) { h = String(h[..<i]) }
        var n = Nimbo(lugar: h.isEmpty ? "nimbo.local" : h, puerto: 4849, nombre: "Nimbo", huella: "", ficha: ""); let g = Guardia(""), s = sesion(g); defer { s.finishTasksAndInvalidate() }
        var r = try n.pedido("POST", "entrar", espera: 12); r.httpBody = json(["clave": clave, "nombre": "Zas en " + aparato, "app": true] as Obj)
        let d: Data, x: URLResponse; do { (d, x) = try await s.data(for: r) } catch { throw Falla.puente("No se encontró a Nimbo. Revisa que esté encendido y en tu mismo Wi-Fi") }
        let o = try leer(d, x, false); guard let f = o.s("ficha"), !f.isEmpty else { throw Falla.puente("Nimbo no contestó bien") }; n.ficha = f; n.nombre = o.s("nombre") ?? "Nimbo"; n.huella = g.vista; return n
    }
    func vive() async -> Bool { let s = Nimbo.sesion(Guardia(huella)); defer { s.finishTasksAndInvalidate() }; guard let r = try? pedido("GET", "hola", espera: 4), let (_, x) = try? await s.data(for: r) else { return false }; return (x as? HTTPURLResponse)?.statusCode == 200 }

    /// Sube a una carpeta de "Mi nube", en pedazos de 8 MB; si se corta, sigue donde iba. Con [saltar], lo que ya no se puede leer no detiene a lo demás.
    func subir(_ l: [Fuente], _ t: Traspaso, raiz: String = "Zas", saltar: Bool = false, _ hecha: (Int) async -> Void = { _ in }) async throws {
        let s = Nimbo.sesion(Guardia(huella)); defer { s.finishTasksAndInvalidate() }; var antes: Int64 = 0
        for (num, f) in l.enumerated() {
            var prestada: URL?; defer { if let z = prestada { try? FileManager.default.removeItem(at: z) } }; if f.url == nil, let g = f.pedir { prestada = try? await g() }
            var i = f.item; if let z = prestada { i.s = ((try? FileManager.default.attributesOfItem(atPath: z.path))?[.size] as? NSNumber)?.int64Value ?? i.s }
            guard let u = f.url ?? prestada else { antes += f.item.s; t.hecho = antes; if saltar { await hecha(num); continue }; throw Falla.fuente("No se pudo leer " + i.corto) }; let ns = i.n as NSString, dir = ns.deletingLastPathComponent, carpeta = dir.isEmpty ? raiz : raiz + "/" + dir, n = ns.lastPathComponent, k = String(sha(Data("\(carpeta)|\(n)|\(i.s)|\(i.d)|\(t.x)".utf8)).hex.prefix(32)); var off: Int64 = 0, mal = 0
            let sc = f.raiz ?? u, a = sc.startAccessingSecurityScopedResource(); defer { if a { sc.stopAccessingSecurityScopedResource() } }
            while true {
                if t.cancelado { throw Falla.alto(porElOtro: false) }; while t.pausaMia && !t.cancelado { try await Task.sleep(nanoseconds: 200_000_000) }
                do {
                    let q = min(8 << 20, i.s - off); var d = Data(); if q > 0 { guard let h = try? FileHandle(forReadingFrom: u) else { throw Falla.fuente("No se pudo leer " + n) }; defer { try? h.close() }; try h.seek(toOffset: UInt64(off)); d = try h.read(upToCount: Int(q)) ?? Data(); if d.count != Int(q) { throw Falla.fuente(n + " cambió mientras se mandaba") } }
                    let r = try pedido("POST", "subir", [.init(name: "v", value: "nube"), .init(name: "p", value: carpeta), .init(name: "n", value: n), .init(name: "id", value: k), .init(name: "off", value: "\(off)"), .init(name: "total", value: "\(i.s)"), .init(name: "m", value: "\(i.d)"), .init(name: "modo", value: "")])
                    let (e, x) = try await s.upload(for: r, from: d); let o = try Nimbo.leer(e, x, true); if o["listo"] as? Bool == true { break }
                    let v = o.n("tengo"); if v == off { mal += 1; if mal > 4 { throw Falla.puente("La subida a Nimbo no avanza") } }; off = v; t.hecho = antes + off; t.medir()
                } catch { if error is Falla { throw error }; mal += 1; if mal > 4 { throw Falla.puente("Se perdió la conexión con Nimbo") }; try await Task.sleep(nanoseconds: UInt64(mal) * 800_000_000)
                    if let r = try? pedido("GET", "subir", [.init(name: "v", value: "nube"), .init(name: "id", value: k)]), let (e, _) = try? await s.data(for: r), let o = objeto(e) { off = o.n("tengo") } }
            }
            antes += f.item.s; t.hecho = min(t.total, antes); t.medir(); await hecha(num)
        }
    }
}

/// Un zip sin comprimir que se arma al vuelo. Igual a Zip.kt.
enum Zip {
    private static let tabla: [UInt32] = (0..<256).map { var c = UInt32($0); for _ in 0..<8 { c = c & 1 == 1 ? 0xEDB88320 ^ (c >> 1) : c >> 1 }; return c }
    private static func crc(_ c: UInt32, _ d: Data) -> UInt32 { d.withUnsafeBytes { b in tabla.withUnsafeBufferPointer { t in var c = c; for x in b { c = t[Int((c ^ UInt32(x)) & 255)] ^ (c >> 8) }; return c } } }
    private static func nombres(_ l: [Fuente]) -> [Data] { var ya = Set<String>(); return l.map { f in let p = f.item.n; var n = p, k = 1; while !ya.insert(n.lowercased()).inserted { let e = (p as NSString).pathExtension; n = (e.isEmpty ? p : String(p.dropLast(e.count + 1))) + " (\(k))" + (e.isEmpty ? "" : "." + e); k += 1 }; return Data(n.utf8) } }
    static func peso(_ l: [Fuente]) -> Int64 { let t = zip(l, nombres(l)).reduce(Int64(22)) { $0 + 92 + 2 * Int64($1.1.count) + $1.0.item.s }; return t > 0xFFFF0000 || l.count > 65000 ? -1 : t }
    private static func num(_ p: (UInt64, Int)...) -> Data { var d = Data(); for (v, n) in p { for k in 0..<n { d.append(UInt8(truncatingIfNeeded: v >> UInt64(8 * k))) } }; return d }
    /// [sale] recibe los bytes listos y cuántos son de los archivos.
    static func escribir(_ l: [Fuente], _ sale: (Data, Int) async throws -> Void) async throws {
        let n = nombres(l), h = Calendar(identifier: .gregorian).dateComponents([.year, .month, .day, .hour, .minute, .second], from: Date())
        let hora = UInt64(h.hour! << 11 | h.minute! << 5 | h.second! / 2), dia = UInt64((h.year! - 1980) << 9 | h.month! << 5 | h.day!); var van: UInt64 = 0, indice = Data()
        for (f, q) in zip(l, n) {
            let ini = van, s = UInt64(f.item.s); let cab = num((0x04034b50, 4), (20, 2), (0x0808, 2), (0, 2), (hora, 2), (dia, 2), (0, 12), (UInt64(q.count), 2), (0, 2)) + q; try await sale(cab, 0); van += UInt64(cab.count)
            var c: UInt32 = 0xFFFFFFFF
            if s > 0 { guard let u = f.url else { throw Falla.fuente("No se pudo leer " + f.item.corto) }; let sc = f.raiz ?? u, a = sc.startAccessingSecurityScopedResource(); defer { if a { sc.stopAccessingSecurityScopedResource() } }
                let e = try FileHandle(forReadingFrom: u); defer { try? e.close() }; var r = f.item.s; while r > 0 { guard let d = try e.read(upToCount: Int(min(r, Int64(Canal.bloque)))), !d.isEmpty else { throw Falla.fuente(f.item.corto + " cambió") }; c = crc(c, d); try await sale(d, d.count); r -= Int64(d.count) }; van += s }
            let k = UInt64(c ^ 0xFFFFFFFF), des = num((0x08074b50, 4), (k, 4), (s, 4), (s, 4)); try await sale(des, 0); van += 16
            indice += num((0x02014b50, 4), (20, 2), (20, 2), (0x0808, 2), (0, 2), (hora, 2), (dia, 2), (k, 4), (s, 4), (s, 4), (UInt64(q.count), 2), (0, 2), (0, 2), (0, 2), (0, 2), (0, 4), (ini, 4)) + q
        }
        try await sale(indice + num((0x06054b50, 4), (0, 4), (UInt64(l.count), 2), (UInt64(l.count), 2), (UInt64(indice.count), 4), (van, 4), (0, 2)), 0)
    }
    static func guardar(_ l: [Fuente], en u: URL) async throws { FileManager.default.createFile(atPath: u.path, contents: nil); let h = try FileHandle(forWritingTo: u); defer { try? h.close() }; try await escribir(l) { d, _ in try h.write(contentsOf: d) } }
}

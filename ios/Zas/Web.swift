import Foundation
import Network

/// El modo sin app: una página que solo existe mientras la persona la tiene abierta. Igual a Web.kt.
final class Web: @unchecked Sendable {
    private unowned let nodo: Nodo; private(set) var clave: String?; var ofrece: [Fuente] = []
    /// El álbum entre varios: lo que sube cada quien se ofrece a todos los demás.
    final class Album: @unchecked Sendable { let nombre: String; private let l = NSLock(); private var cosas: [(Fuente, String)] = []; init(_ n: String) { nombre = n }
        func agregar(_ f: Fuente, _ de: String) { l.lock(); cosas.append((f, de)); l.unlock() }
        var todo: [(Fuente, String)] { l.lock(); defer { l.unlock() }; return cosas } }
    var album: Album?
    private var todo: [(Fuente, String)] { ofrece.map { ($0, nodo.nombre()) } + (album?.todo ?? []) }
    static let navegador = Persona(id: "web", nombre: "Navegador", tipo: "web")
    init(nodo: Nodo) { self.nodo = nodo }
    func abrir() { clave = azar(5).hex }
    func cerrar() { clave = nil; ofrece = []; album = nil }
    /// El mismo QR sirve para la cámara (abre la página) y para la app (se reconocen).
    func enlace(_ ip: String) -> String { "http://\(ip):\(nodo.puerto)/\(clave ?? "")#" + (album != nil ? "album" : nodo.yo.id) }
    private static let pagina: Data = Bundle.main.url(forResource: "zas-web", withExtension: "html").flatMap { try? Data(contentsOf: $0) } ?? Data()

    func atender(_ c: NWConnection, _ ya: Data) async {
        var b = ya; let corte = Data("\r\n\r\n".utf8)
        do {
            while b.range(of: corte) == nil { if b.count > 16000 { return }; b.append(try await Red.leer(c, min: 1, max: 8192)) }
            let r = b.range(of: corte)!; let cab = String(decoding: b[b.startIndex..<r.lowerBound], as: UTF8.self).components(separatedBy: "\r\n"); let resto = Data(b[r.upperBound...])
            let l = cab[0].split(separator: " ").map(String.init); guard l.count >= 3, ["GET", "HEAD", "POST"].contains(l[0]), let u = URLComponents(string: l[1]) else { return }
            var h: [String: String] = [:]; for x in cab.dropFirst() { if let i = x.firstIndex(of: ":") { h[x[..<i].lowercased()] = x[x.index(after: i)...].trimmingCharacters(in: .whitespaces) } }
            try await responder(c, l[0], u, h, resto)
        } catch {}
    }

    private func cabeza(_ cod: String, _ tipo: String, _ n: Int64, _ mas: [String] = []) -> Data { Data(("HTTP/1.1 \(cod)\r\nContent-Type: \(tipo)\r\nContent-Length: \(n)\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n" + mas.map { $0 + "\r\n" }.joined() + "\r\n").utf8) }

    private func responder(_ c: NWConnection, _ met: String, _ u: URLComponents, _ h: [String: String], _ resto: Data) async throws {
        func di(_ cod: String, _ d: Data, _ tipo: String = "text/plain; charset=utf-8", _ mas: [String] = []) async throws { try await Red.escribir(c, cabeza(cod, tipo, Int64(d.count), mas) + (met == "HEAD" ? Data() : d)) }
        let p = u.path.split(separator: "/").map(String.init); let k = clave
        guard let k = k, let a = p.first, sha(Data(a.utf8)) == sha(Data(k.utf8)) else {
            try? await Task.sleep(nanoseconds: 300_000_000)
            try await di("404 Not Found", Data("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'><title>Zas</title><body style='font:18px system-ui;margin:3em auto;max-width:26em;padding:0 1.5em'><p>Esta página ya se cerró. Pide que abran otra vez <b>Sin app</b> en Zas y escanea el QR nuevo.".utf8), "text/html; charset=utf-8"); return
        }
        let varios = todo, lista = varios.map { $0.0 }
        let clave0: String? = k
        switch p.count > 1 ? p[1] : "" {
        case "": try await di("200 OK", Web.pagina, "text/html; charset=utf-8", ["Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; img-src 'self' data:"])
        case "lista": try await di("200 OK", json(["de": nodo.nombre(), "album": album?.nombre as Any? ?? NSNull(), "zip": Zip.peso(lista.filter { $0.url != nil }) > 0, "items": varios.map { x -> Obj in var o = x.0.item.mapa; o["a"] = x.1; return o }] as Obj), "application/json; charset=utf-8")
        case "f":
            guard p.count > 2, let i = Int(p[2]), lista.indices.contains(i), let url = lista[i].url else { try await di("404 Not Found", Data("No está".utf8)); return }
            let f = lista[i], total = f.item.s; var a: Int64 = 0, z = total - 1, parcial = false
            if let r = h["range"], r.hasPrefix("bytes="), !r.contains(",") { let q = r.dropFirst(6).split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false).map(String.init)
                if q.count == 2 { if q[0].isEmpty, let n = Int64(q[1]) { a = max(0, total - n); parcial = true } else if let n = Int64(q[0]) { a = max(0, n); parcial = true; if let m = Int64(q[1]) { z = min(z, m) } } }
                if a > z { try await di("416 Range Not Satisfiable", Data(), "text/plain", ["Content-Range: bytes */\(total)"]); return } }
            let n = f.item.corto.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "archivo"; var mas = ["Accept-Ranges: bytes", "Content-Disposition: attachment; filename*=UTF-8''\(n)"]; if parcial { mas.append("Content-Range: bytes \(a)-\(z)/\(total)") }
            let m = f.item.m.range(of: "^[\\w.+-]+/[\\w.+-]+$", options: .regularExpression) != nil ? f.item.m : "application/octet-stream"
            try await Red.escribir(c, cabeza(parcial ? "206 Partial Content" : "200 OK", m, z - a + 1, mas)); if met == "HEAD" { return }
            var t: Traspaso?; if a == 0 { t = await empezar(Traspaso(x: azar(8).hex, envia: true, con: Web.navegador, items: [f.item])) }
            do {
                let ace = (f.raiz ?? url).startAccessingSecurityScopedResource(); defer { if ace { (f.raiz ?? url).stopAccessingSecurityScopedResource() } }
                let e = try FileHandle(forReadingFrom: url); defer { try? e.close() }; try e.seek(toOffset: UInt64(a)); var q = z - a + 1
                while q > 0 { if clave != k || t?.cancelado == true { throw Falla.alto(porElOtro: false) }; guard let d = try e.read(upToCount: Int(min(q, Int64(Canal.bloque)))), !d.isEmpty else { throw Falla.red("corto") }; try await Red.escribir(c, d); q -= Int64(d.count); t?.hecho += Int64(d.count); t?.medir() }
                await acabar(t, .listo, nil)
            } catch { await acabar(t, t?.cancelado == true ? .cancelado : .error, "La descarga se cortó"); throw error }
        case "m":
            guard p.count > 2, let i = Int(p[2]), lista.indices.contains(i), let u = lista[i].url, ["foto", "video"].contains(lista[i].item.c), let d = Miniaturas.de(u, lista[i].item.c, 320)?.jpegData(compressionQuality: 0.76) else { try await di("404 Not Found", Data("No hay".utf8)); return }
            try await di("200 OK", d, "image/jpeg")
        case "zip":
            let l = lista.filter { $0.url != nil }, n = Zip.peso(l); guard n > 0, !l.isEmpty else { try await di("404 Not Found", Data("Descarga uno por uno".utf8)); return }
            let nom = Item.limpiar(album?.nombre ?? "Zas").replacingOccurrences(of: "/", with: " ").addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "Zas"
            try await Red.escribir(c, cabeza("200 OK", "application/zip", n, ["Content-Disposition: attachment; filename*=UTF-8''\(nom).zip"])); if met == "HEAD" { return }
            let t = await empezar(Traspaso(x: azar(8).hex, envia: true, con: Web.navegador, items: l.map(\.item)))
            do { try await Zip.escribir(l) { d, k in if self.clave != clave0 || t.cancelado { throw Falla.alto(porElOtro: false) }; try await Red.escribir(c, d); t.hecho += Int64(k); t.medir() }; await acabar(t, .listo, nil) } catch { await acabar(t, t.cancelado ? .cancelado : .error, "La descarga se cortó"); throw error }
        case "subir":
            // Una página de otro sitio no puede mandar esta cabecera sin permiso, y aquí no se le da
            guard met == "POST", h["x-zas"] == "1", let largo = Int64(h["content-length"] ?? ""), largo >= 0 else { try await di("405 Method Not Allowed", Data("No".utf8)); return }
            func q(_ s: String) -> String? { u.queryItems?.first { $0.name == s }?.value }; let m = h["content-type"] ?? ""
            if q("c") == "texto" {
                guard largo < 200_000 else { try await di("413 Payload Too Large", Data()); return }; var d = resto; while d.count < Int(largo) { d.append(try await Red.leer(c, min: 1, max: Int(largo) - d.count)) }
                let v = String(decoding: d, as: UTF8.self); let t = await empezar(Traspaso(x: azar(8).hex, envia: false, con: Web.navegador, items: [Fuente.texto(v).item])); await acabar(t, .listo, nil); try await di("200 OK", Data("ok".utf8)); return
            }
            guard let des = nodo.destino else { return }; if largo > des.libre() - 50_000_000 { try await di("507 Insufficient Storage", Data()); return }
            let i = Item(n: Item.limpiar(q("n") ?? "archivo"), s: largo, m: m, d: Int64(q("d") ?? "") ?? 0, c: m.hasPrefix("image/") ? "foto" : m.hasPrefix("video/") ? "video" : "archivo")
            let autor = String((q("de") ?? "").filter { !$0.isNewline }.prefix(30)).trimmingCharacters(in: .whitespaces)
            let t = await empezar(Traspaso(x: azar(8).hex, envia: false, con: autor.isEmpty ? Web.navegador : Persona(id: "web", nombre: autor, tipo: "web"), items: [i]))
            do {
                let f = try des.abrir("web", i, 0); defer { try? f.close() }; var d = Data(resto.prefix(Int(clamping: largo)))
                while true { if !d.isEmpty { try f.write(contentsOf: d); t.hecho += Int64(d.count); t.medir() }; if t.hecho >= largo { break }; if t.cancelado || clave != k { throw Falla.alto(porElOtro: false) }; d = try await Red.leer(c, min: 1, max: Int(min(largo - t.hecho, Int64(Canal.bloque)))) }
                try? f.close(); let l: String
                if let a = album { l = try await (des as! Guardado).terminar("web", i, t.x, 0, dejar: true); if let u = Guardado.url(l) { a.agregar(Fuente(item: i, url: u), autor.isEmpty ? "Alguien" : autor) } } else { l = try await des.terminar("web", i, t.x, 0) }; await MainActor.run { t.lugares[0] = l }; await acabar(t, .listo, nil); try await di("200 OK", Data("ok".utf8))
            } catch { await acabar(t, t.cancelado ? .cancelado : .error, t.cancelado ? "Lo cancelaste" : "La subida se cortó"); throw error }
        default: try await di("404 Not Found", Data("No está".utf8))
        }
    }
    @MainActor private func empezar(_ t: Traspaso) -> Traspaso { t.estado = .pasando; t.inicio = Date(); nodo.oyente?.cambio(t); return t }
    @MainActor private func acabar(_ t: Traspaso?, _ e: Estado, _ m: String?) { guard let t = t, t.estado.vivo else { return }; t.estado = e; t.error = m; t.fin = Date(); nodo.oyente?.cambio(t) }
}

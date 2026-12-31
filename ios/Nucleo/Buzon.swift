import CryptoKit
import Foundation

/// Mensajes de texto para alguien que está lejos, cifrados en un buzón público (ntfy). Igual a Buzon.kt.
struct Buzon {
    let yo: Llave; var base = "https://ntfy.sh"
    /// Lo más que cabe en un recado.
    static let tope = 2500

    private func secreto(_ otra: Data) throws -> Data { hmac(Data("zas buzon 1".utf8), try yo.acordar(otra)) }
    /// El buzón de [para] dentro de esta pareja. Nadie más puede adivinar su nombre.
    func tema(_ otra: Data, _ para: String) throws -> String { "zas" + String(hmac(try secreto(otra), Data("tema \(para)".utf8)).hex.prefix(40)) }
    private func sello(_ otra: Data) throws -> SymmetricKey { SymmetricKey(data: hmac(try secreto(otra), Data("sello".utf8))) }

    func sellar(_ otra: Data, _ para: String, _ o: Obj) throws -> String {
        let s = try AES.GCM.seal(json(o), using: sello(otra), nonce: AES.GCM.Nonce(data: azar(12)), authenticating: Data(try tema(otra, para).utf8))
        guard let c = s.combined else { throw Falla.red("no se pudo cifrar") }
        return c.base64EncodedString()
    }
    /// nil si no era para aquí o viene alterado.
    func abrir(_ otra: Data, _ para: String, _ s: String) -> Obj? {
        guard let d = Data(base64Encoded: s), let caja = try? AES.GCM.SealedBox(combined: d), let k = try? sello(otra), let t = try? tema(otra, para), let claro = try? AES.GCM.open(caja, using: k, authenticating: Data(t.utf8)) else { return nil }
        return objeto(claro)
    }
    private func pedir(_ ruta: String, _ cuerpo: String?) async throws -> Data {
        guard let u = URL(string: base + ruta) else { throw Falla.red("dirección inválida") }
        var p = URLRequest(url: u, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20); p.setValue("Zas", forHTTPHeaderField: "User-Agent")
        if let c = cuerpo { p.httpMethod = "POST"; p.httpBody = Data(c.utf8) }
        let (d, r) = try await URLSession.shared.data(for: p)
        guard let h = r as? HTTPURLResponse, (200..<300).contains(h.statusCode) else { throw Falla.red("el buzón no contestó bien") }
        return d
    }
    /// Deja un recado en el buzón del otro.
    func mandar(_ otra: Data, _ o: Obj) async throws { let para = Llave.idDe(otra); _ = try await pedir("/" + tema(otra, para), sellar(otra, para, o)) }
    /// Lo que hay para este aparato de parte de [contactos], desde [desde] (segundos).
    func leer(_ contactos: [Data], desde: Int64) async throws -> ([(String, Obj)], Int64) {
        var temas: [String: Data] = [:]; for k in contactos.prefix(40) { if let t = try? tema(k, yo.id) { temas[t] = k } }
        if temas.isEmpty { return ([], desde) }
        let d = try await pedir("/" + temas.keys.joined(separator: ",") + "/json?poll=1&since=" + (desde > 0 ? String(desde) : "all"), nil)
        var hasta = desde, r: [(String, Obj)] = []
        for linea in String(decoding: d, as: UTF8.self).split(separator: "\n") {
            guard let m = objeto(Data(linea.utf8)), m.s("event") == "message", let t = m.s("topic"), let k = temas[t] else { continue }
            hasta = max(hasta, m.n("time"))
            if let s = m.s("message"), let o = abrir(k, yo.id, s) { r.append((Llave.idDe(k), o)) }
        }
        return (r, hasta)
    }
}

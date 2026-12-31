import CryptoKit
import Foundation
import Network

enum Falla: LocalizedError {
    case alto(porElOtro: Bool), rechazo(String), fuente(String), puente(String), red(String)
    var errorDescription: String? { switch self { case .alto: return "Cancelado"; case .rechazo(let s), .fuente(let s), .puente(let s), .red(let s): return s } }
}

/// Llave P-256. La del aparato es fija (es su identidad); la de cada conexión se tira al terminar.
struct Llave {
    let priv: P256.KeyAgreement.PrivateKey
    let pub: Data, id: String
    init(_ p: P256.KeyAgreement.PrivateKey = .init()) { priv = p; pub = p.publicKey.x963Representation; id = Llave.idDe(pub) }
    func acordar(_ otra: Data) throws -> Data { try priv.sharedSecretFromKeyAgreement(with: .init(x963Representation: otra)).withUnsafeBytes { Data($0) } }
    static func idDe(_ p: Data) -> String { sha(p).prefix(8).hex }
}
func sha(_ d: Data) -> Data { Data(SHA256.hash(data: d)) }
func hmac(_ k: Data, _ d: Data) -> Data { Data(HMAC<SHA256>.authenticationCode(for: d, using: SymmetricKey(data: k))) }
func azar(_ n: Int) -> Data { SymmetricKey(size: .init(bitCount: n * 8)).withUnsafeBytes { Data($0) } }
extension Data {
    var hex: String { map { String(format: "%02x", $0) }.joined() }
    init(hex s: String) { self.init(); var i = s.startIndex; while let j = s.index(i, offsetBy: 2, limitedBy: s.endIndex), i < j { append(UInt8(s[i..<j], radix: 16) ?? 0); i = j } }
}

typealias Obj = [String: Any]
func json(_ v: Any) -> Data { (try? JSONSerialization.data(withJSONObject: v)) ?? Data("{}".utf8) }
func objeto(_ d: Data) -> Obj? { (try? JSONSerialization.jsonObject(with: d)) as? Obj }
extension Dictionary where Key == String, Value == Any {
    func s(_ k: String) -> String? { self[k] as? String }
    func n(_ k: String) -> Int64 { (self[k] as? NSNumber)?.int64Value ?? 0 }
}

/// Deja resolver una sola vez algo que podría contestar por varios lados.
final class UnaVez: @unchecked Sendable { private let l = NSLock(); private var ya = false; func va() -> Bool { l.lock(); defer { l.unlock() }; if ya { return false }; ya = true; return true } }

/// Deja pasar varios bloques a la vez para que la red nunca se quede esperando.
private final class Turno: @unchecked Sendable {
    private let l = NSLock(); private var libres = 6; private var cola: [CheckedContinuation<Void, Error>] = []; private var error: Error?
    func tomar() async throws {
        try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, Error>) in
            l.lock()
            if let e = error { l.unlock(); c.resume(throwing: e) } else if libres > 0 { libres -= 1; l.unlock(); c.resume() } else { cola.append(c); l.unlock() }
        }
    }
    func soltar(_ e: Error?) {
        l.lock()
        if let e = e { error = e; let q = cola; cola = []; l.unlock(); q.forEach { $0.resume(throwing: e) } }
        else if !cola.isEmpty { let s = cola.removeFirst(); l.unlock(); s.resume() } else { libres += 1; l.unlock() }
    }
}

enum Red {
    static func parametros() -> NWParameters {
        let t = NWProtocolTCP.Options(); t.noDelay = true; t.enableKeepalive = true; t.keepaliveIdle = 10; t.connectionTimeout = 8
        let p = NWParameters(tls: nil, tcp: t); p.includePeerToPeer = true; p.serviceClass = .responsiveData; return p
    }
    static func punto(_ ip: String, _ puerto: Int) -> NWEndpoint? { guard let p = NWEndpoint.Port(rawValue: UInt16(clamping: puerto)), p.rawValue > 0 else { return nil }; return .hostPort(host: .init(ip), port: p) }

    static func arrancar(_ c: NWConnection, limite: Double) async throws {
        let q = DispatchQueue(label: "zas.con", qos: .userInitiated)
        try await withTaskCancellationHandler { try await withCheckedThrowingContinuation { (k: CheckedContinuation<Void, Error>) in
            let una = UnaVez()
            c.stateUpdateHandler = { s in
                switch s {
                case .ready: if una.va() { k.resume() }
                case .failed(let e): if una.va() { k.resume(throwing: e) }; c.cancel()
                case .cancelled: if una.va() { k.resume(throwing: Falla.red("no contesta")) }
                default: break
                }
            }
            c.start(queue: q)
            q.asyncAfter(deadline: .now() + limite) { if una.va() { c.cancel(); k.resume(throwing: Falla.red("no contesta")) } }
        } } onCancel: { c.cancel() }
    }
    /// Prueba todos los caminos a la vez e insiste cada segundo: un teléfono con el Wi-Fi dormido puede no contestar a la primera.
    static func conectar(_ e: [NWEndpoint], limite: Double) async throws -> NWConnection { try await carrera(e, limite: limite).0 }
    static func carrera(_ e: [NWEndpoint], limite: Double) async throws -> (NWConnection, NWEndpoint) {
        try await withThrowingTaskGroup(of: (NWConnection, NWEndpoint).self) { g in
            for x in e { for k in 0..<max(1, Int(limite)) { g.addTask {
                if k > 0 { try await Task.sleep(nanoseconds: UInt64(k) * 1_000_000_000) }
                let c = NWConnection(to: x, using: parametros()); try await arrancar(c, limite: limite - Double(k)); return (c, x) } } }
            var gana: (NWConnection, NWEndpoint)?
            while let r = await g.nextResult() { if case .success(let c) = r { if gana == nil { gana = c; g.cancelAll() } else { c.0.cancel() } } }
            if let x = gana { return x }; throw Falla.red("no contesta")
        }
    }
    static func leer(_ c: NWConnection, min: Int, max: Int) async throws -> Data {
        try await withCheckedThrowingContinuation { k in
            c.receive(minimumIncompleteLength: min, maximumLength: max) { d, _, fin, e in
                if let d = d, d.count >= min { k.resume(returning: d) } else { k.resume(throwing: e ?? Falla.red(fin ? "se cerró" : "se cortó")) }
            }
        }
    }
    static func leer(_ c: Camino, _ n: Int) async throws -> Data { try await c.trae(min: n, max: n) }
    static func escribir(_ c: Camino, _ d: Data) async throws {
        try await withCheckedThrowingContinuation { (k: CheckedContinuation<Void, Error>) in c.lleva(d) { e in if let e = e { k.resume(throwing: e) } else { k.resume() } } }
    }
    /// De una conexión, la dirección del otro si es de una red de casa.
    static func ipDe(_ c: Camino) -> String? {
        guard let n = c as? NWConnection, case .hostPort(let h, _)? = n.currentPath?.remoteEndpoint, case .ipv4(let a) = h else { return nil }
        let t = String("\(a)".split(separator: "%")[0]); return privada(t) ? t : nil
    }
    static func privada(_ ip: String) -> Bool { ip.range(of: "^(10|192\\.168|172\\.(1[6-9]|2\\d|3[01])|169\\.254|100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7]))(\\.\\d{1,3}){1,3}$", options: .regularExpression) != nil }
    /// ¿Alguna dirección es de la misma red que una de las nuestras?
    static func misma(_ l: [String]) -> Bool { func b(_ s: String) -> String { s.split(separator: ".").prefix(3).joined(separator: ".") }; let m = Set(direcciones().map(b)); return l.contains { m.contains(b($0)) } }
    /// iOS no dice si el Wi-Fi está encendido, pero la interfaz de AirDrop solo tiene dirección cuando lo está.
    static var wifiPrendido: Bool {
        if !direcciones().isEmpty { return true }; var p: UnsafeMutablePointer<ifaddrs>?; guard getifaddrs(&p) == 0 else { return false }; defer { freeifaddrs(p) }
        var q = p; while let i = q { q = i.pointee.ifa_next; if let a = i.pointee.ifa_addr, a.pointee.sa_family == UInt8(AF_INET6), i.pointee.ifa_flags & UInt32(IFF_UP) != 0, String(cString: i.pointee.ifa_name) == "awdl0" { return true } }
        return false
    }
    static func direcciones() -> [String] {
        var r: [(String, String)] = []; var p: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&p) == 0 else { return [] }; defer { freeifaddrs(p) }
        var q = p
        while let i = q { q = i.pointee.ifa_next
            guard let a = i.pointee.ifa_addr, a.pointee.sa_family == UInt8(AF_INET), i.pointee.ifa_flags & UInt32(IFF_UP) != 0, i.pointee.ifa_flags & UInt32(IFF_LOOPBACK) == 0 else { continue }
            let n = String(cString: i.pointee.ifa_name); guard n.hasPrefix("en") || n.hasPrefix("bridge") else { continue }
            var h = [CChar](repeating: 0, count: Int(NI_MAXHOST)); getnameinfo(a, socklen_t(a.pointee.sa_len), &h, socklen_t(h.count), nil, 0, NI_NUMERICHOST)
            let ip = String(cString: h); if !ip.hasPrefix("169.254") { r.append((n, ip)) }
        }
        return r.sorted { $0.0 < $1.0 }.map { $0.1 }
    }
}

/// Conexión cifrada de punta a punta. Es el mismo idioma que habla Android: ver PROTOCOLO.md.
final class Canal: @unchecked Sendable {
    static let bloque = 256 * 1024, maximo = 4 * 1024 * 1024
    static let magia = Data("ZAS1".utf8)
    let con: Camino, llaveOtro: Data, pin: String
    /// Por dónde va: "wifi", "directa" (la red que arma un Android) o "bluetooth".
    var via = "wifi"
    /// Por Bluetooth los bloques son chicos para que el avance y la pausa respondan.
    var trozo: Int { con is Tubo ? 8 * 1024 : Canal.bloque }
    /// Lo que dijo el otro al saludar, si ya saludó.
    var hola: Obj?
    /// Qué versión del idioma habla el otro. La 2 sabe pausar.
    var version = 1
    var idOtro: String { Llave.idDe(llaveOtro) }
    private let kEnv: SymmetricKey, kRec: SymmetricKey; private var nEnv: UInt64 = 0, nRec: UInt64 = 0
    private let candado = NSLock(), turno = Turno(); private var reloj: DispatchWorkItem?

    private init(_ c: Camino, env: Data, rec: Data, otro: Data, pin: String) { con = c; via = c is Tubo ? "bluetooth" : "wifi"; kEnv = .init(data: env); kRec = .init(data: rec); llaveOtro = otro; self.pin = pin }

    private static func iv(_ n: UInt64) throws -> AES.GCM.Nonce { var d = Data(count: 4); withUnsafeBytes(of: n.bigEndian) { d.append(contentsOf: $0) }; return try AES.GCM.Nonce(data: d) }

    /// Si pasan [s] segundos sin avanzar, se cuelga. Con 0 se espera sin límite.
    func limite(_ s: Double) {
        candado.lock(); defer { candado.unlock() }
        reloj?.cancel(); reloj = nil; if s <= 0 { return }
        let w = DispatchWorkItem { [weak self] in self?.cerrado = true; self?.con.cancel() }; reloj = w; DispatchQueue.global().asyncAfter(deadline: .now() + s, execute: w)
    }

    private func sellarYMandar(_ tipo: UInt8, _ d: Data) throws {
        candado.lock(); defer { candado.unlock() }
        var claro = Data(capacity: d.count + 1); claro.append(tipo); claro.append(d)
        let s = try AES.GCM.seal(claro, using: kEnv, nonce: Canal.iv(nEnv)); nEnv += 1
        var o = Data(capacity: d.count + 21); withUnsafeBytes(of: UInt32(claro.count + 16).bigEndian) { o.append(contentsOf: $0) }; o.append(s.ciphertext); o.append(s.tag)
        con.lleva(o) { [turno] e in turno.soltar(e) }
    }
    func mandar(_ tipo: Character, _ d: Data) async throws {
        // Por Bluetooth, lo que se pueda apretar (texto, XML, JSON) viaja apretado y pesa mucho menos
        var t = tipo, x = d
        if tipo == "D", version >= 5, con is Tubo, let z = Aprieta.apretar(d) { t = "Z"; x = z }
        try await turno.tomar(); try sellarYMandar(t.asciiValue!, x)
    }
    func mandar(_ o: Obj) async throws { try await mandar("J", json(o)) }

    func leer() async throws -> (Character, Data) {
        let l = try await Red.leer(con, 4).reduce(0) { $0 << 8 | Int($1) }
        guard l >= 17, l <= Canal.maximo else { throw Falla.red("registro inválido") }
        let d = try await Red.leer(con, l)
        let c = try AES.GCM.open(.init(nonce: Canal.iv(nRec), ciphertext: d.prefix(l - 16), tag: d.suffix(16)), using: kRec); nRec += 1
        let tipo = Character(UnicodeScalar(c[c.startIndex]))
        if tipo == "Z" { return ("D", try Aprieta.soltar(Data(c.dropFirst()), tope: Canal.bloque)) }
        return (tipo, c.dropFirst())
    }
    func leerJson() async throws -> Obj {
        let (t, d) = try await leer(); guard t == "J", let o = objeto(Data(d)) else { throw Falla.red("se esperaba un mensaje") }
        if o.s("t") == "alto" { throw Falla.alto(porElOtro: true) }; return o
    }
    private(set) var cerrado = false
    func cerrar() { cerrado = true; limite(0); con.cancel() }

    static func cliente(_ c: Camino, _ yo: Llave) async throws -> Canal {
        let e = Llave(), mio = e.pub + yo.pub + azar(16), commit = sha(mio)
        try await Red.escribir(c, magia + commit)
        let r = try await Red.leer(c, 146); try await Red.escribir(c, mio)
        let eO = Data(r.prefix(65)), sO = Data(r.dropFirst(65).prefix(65))
        return try armar(c, h: sha(magia + commit + r + mio), e.acordar(eO) + yo.acordar(eO) + e.acordar(sO), sO, true)
    }
    static func servidor(_ c: Camino, _ yo: Llave) async throws -> Canal {
        let commit = try await Red.leer(c, 32); let e = Llave(), r = e.pub + yo.pub + azar(16)
        try await Red.escribir(c, r); let mio = try await Red.leer(c, 146)
        guard sha(mio) == commit else { throw Falla.red("el otro cambió sus llaves") }
        let eO = Data(mio.prefix(65)), sO = Data(mio.dropFirst(65).prefix(65))
        return try armar(c, h: sha(magia + commit + r + mio), e.acordar(eO) + e.acordar(sO) + yo.acordar(eO), sO, false)
    }
    private static func armar(_ c: Camino, h: Data, _ secreto: Data, _ otro: Data, _ cliente: Bool) throws -> Canal {
        let b = hmac(h, secreto); func k(_ s: String) -> Data { hmac(b, Data(s.utf8) + Data([1])) }
        let n = k("zas pin").prefix(4).reduce(UInt32(0)) { $0 << 8 | UInt32($1) }
        return Canal(c, env: k(cliente ? "zas c>s" : "zas s>c"), rec: k(cliente ? "zas s>c" : "zas c>s"), otro: otro, pin: String(format: "%04d", n % 10000))
    }
}

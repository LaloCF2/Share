import Compression
import Foundation

/// DEFLATE sin encabezados, el mismo que usa Android. Solo por Bluetooth, donde cada byte cuenta. Igual a Rapido.kt.
enum Aprieta {
    /// nil si no vale la pena: fotos, videos y zips ya vienen apretados.
    static func apretar(_ d: Data) -> Data? {
        let n = d.count, tope = n - n / 10; if n < 512 { return nil }
        var o = Data(count: tope)
        let m = o.withUnsafeMutableBytes { (s: UnsafeMutableRawBufferPointer) -> Int in
            d.withUnsafeBytes { (e: UnsafeRawBufferPointer) -> Int in
                compression_encode_buffer(s.bindMemory(to: UInt8.self).baseAddress!, tope, e.bindMemory(to: UInt8.self).baseAddress!, n, nil, COMPRESSION_ZLIB)
            }
        }
        return m > 0 ? Data(o.prefix(m)) : nil
    }
    static func soltar(_ d: Data, tope: Int) throws -> Data {
        if d.isEmpty { throw Falla.red("datos apretados dañados") }
        for cabe in [64 * 1024, tope + 1] {
            var o = Data(count: cabe)
            let m = o.withUnsafeMutableBytes { (s: UnsafeMutableRawBufferPointer) -> Int in
                d.withUnsafeBytes { (e: UnsafeRawBufferPointer) -> Int in
                    compression_decode_buffer(s.bindMemory(to: UInt8.self).baseAddress!, cabe, e.bindMemory(to: UInt8.self).baseAddress!, d.count, nil, COMPRESSION_ZLIB)
                }
            }
            if m == 0 { throw Falla.red("datos apretados dañados") }
            if m < cabe { if m > tope { break }; return Data(o.prefix(m)) }
        }
        throw Falla.red("datos de más")
    }
}

/// Escribe al disco en otra cola, para que la red no se quede esperando a la memoria del teléfono.
/// Al cerrar termina de escribir todo lo que le dieron: lo que quede a medias sirve para continuar.
final class Escritor: @unchecked Sendable {
    private let h: FileHandle, cola = DispatchQueue(label: "zas.escribe", qos: .userInitiated), libres = DispatchSemaphore(value: 8), l = NSLock()
    private var falla: Error?, cerrado = false
    init(_ h: FileHandle) { self.h = h }
    private func revisa() throws { l.lock(); let e = falla; l.unlock(); if let e = e { throw e } }
    func escribe(_ d: Data) throws {
        try revisa(); libres.wait()
        cola.async { [self] in
            l.lock(); let ya = falla != nil; l.unlock()
            if !ya { do { try h.write(contentsOf: d) } catch { l.lock(); falla = error; l.unlock() } }
            libres.signal()
        }
    }
    func cerrar() throws { if !cerrado { cerrado = true; cola.sync {}; try? h.close() }; try revisa() }
}

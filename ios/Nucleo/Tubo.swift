import Foundation
import Network

/// Un camino de datos: una conexión de red o un tubo de Bluetooth. El canal cifrado no nota la diferencia.
protocol Camino: AnyObject {
    func trae(min: Int, max: Int) async throws -> Data
    func lleva(_ d: Data, _ listo: @escaping (Error?) -> Void)
    func cancel()
}
extension NWConnection: Camino {
    func trae(min: Int, max: Int) async throws -> Data { try await Red.leer(self, min: min, max: max) }
    func lleva(_ d: Data, _ listo: @escaping (Error?) -> Void) { send(content: d, completion: .contentProcessed { listo($0) }) }
}

/// Los dos chorros de un canal L2CAP. Todo corre en el hilo principal: por aquí pasa muy poco.
final class Tubo: NSObject, StreamDelegate, Camino, @unchecked Sendable {
    private let ent: InputStream, sal: OutputStream; private var guarda: AnyObject?, alCerrar: (() -> Void)?
    private var llego = Data(), fin = false, pide: (Int, Int, CheckedContinuation<Data, Error>)?
    private var cola: [(Data, Int, (Error?) -> Void)] = []
    init(_ e: InputStream, _ s: OutputStream, guarda: AnyObject?, alCerrar: @escaping () -> Void) {
        ent = e; sal = s; self.guarda = guarda; self.alCerrar = alCerrar; super.init()
        for x in [e, s] as [Stream] { x.delegate = self; x.schedule(in: .main, forMode: .common); x.open() }
    }
    func trae(min: Int, max: Int) async throws -> Data { try await withCheckedThrowingContinuation { k in DispatchQueue.main.async { self.pide = (min, max, k); self.beber(); self.servir() } } }
    func lleva(_ d: Data, _ listo: @escaping (Error?) -> Void) { DispatchQueue.main.async { if self.fin { listo(Falla.red("se cerró")) } else { self.cola.append((d, 0, listo)); self.empujar() } } }
    func cancel() { DispatchQueue.main.async { self.cerrar() } }

    private func servir() {
        guard let (min, max, k) = pide else { return }
        if llego.count >= min { let n = Swift.min(max, llego.count); let d = Data(llego.prefix(n)); llego = Data(llego.dropFirst(n)); pide = nil; k.resume(returning: d) }
        else if fin { pide = nil; k.resume(throwing: Falla.red("se cerró")) }
    }
    private func beber() {
        var b = [UInt8](repeating: 0, count: 16 * 1024)
        while !fin, llego.count < 300_000, ent.hasBytesAvailable { let n = ent.read(&b, maxLength: b.count); if n > 0 { llego.append(contentsOf: b[0..<n]) } else { if n < 0 { cerrar() }; break } }
    }
    private func empujar() {
        while !fin, let (d, o, listo) = cola.first, sal.hasSpaceAvailable {
            let n = d.withUnsafeBytes { sal.write($0.bindMemory(to: UInt8.self).baseAddress! + o, maxLength: d.count - o) }
            if n < 0 { cerrar(); return }; if n == 0 { return }
            if o + n == d.count { cola.removeFirst(); listo(nil) } else { cola[0].1 = o + n }
        }
    }
    func stream(_ s: Stream, handle e: Stream.Event) {
        switch e { case .hasBytesAvailable: beber(); servir()
        case .hasSpaceAvailable: empujar()
        case .endEncountered, .errorOccurred: beber(); cerrar()
        default: break }
    }
    private func cerrar() {
        guard !fin else { return }; fin = true
        for x in [ent, sal] as [Stream] { x.delegate = nil; x.close(); x.remove(from: .main, forMode: .common) }
        let c = cola; cola = []; c.forEach { $0.2(Falla.red("se cerró")) }; servir(); guarda = nil; let f = alCerrar; alCerrar = nil; f?()
    }
}

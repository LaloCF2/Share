import AVFoundation
import SwiftUI

/// Lo que suena y lo que graba el walkie-talkie.
final class Audio: @unchecked Sendable {
    static let yo = Audio()
    private let motor = AVAudioEngine(), bocina = AVAudioPlayerNode()
    private let formato = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: Double(Voces.hz), channels: 1, interleaved: false)!
    private let l = NSLock(); private var abierto = false, graba = false, enCola = 0

    func abrir() {
        if abierto { return }
        let s = AVAudioSession.sharedInstance()
        try? s.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker, .allowBluetooth, .mixWithOthers]); try? s.setActive(true)
        if bocina.engine == nil { motor.attach(bocina); motor.connect(bocina, to: motor.mainMixerNode, format: formato) }
        abierto = true
        // La entrada se prepara antes de arrancar, si ya hay permiso
        if s.recordPermission == .granted { _ = motor.inputNode }
        arrancar()
    }
    private func arrancar() { if !motor.isRunning { motor.prepare(); try? motor.start() }; if motor.isRunning && !bocina.isPlaying { bocina.play() } }
    func oye(_ d: Data) {
        let pcm = Voces.abrir(d)
        guard abierto, !pcm.isEmpty, let b = AVAudioPCMBuffer(pcmFormat: formato, frameCapacity: AVAudioFrameCount(pcm.count)) else { return }
        l.lock(); let lleno = enCola > 25; if !lleno { enCola += 1 }; l.unlock()
        if lleno { return }
        b.frameLength = AVAudioFrameCount(pcm.count)
        for i in 0..<pcm.count { b.floatChannelData![0][i] = Float(pcm[i]) / 32768 }
        DispatchQueue.main.async { [self] in arrancar(); if motor.isRunning { bocina.scheduleBuffer(b) { [self] in l.lock(); enCola -= 1; l.unlock() } } else { l.lock(); enCola -= 1; l.unlock() } }
    }
    /// Graba mientras no se llame a [callar]; cada pedacito sale ya apretado.
    func hablar(_ sale: @escaping (Data) -> Void) {
        guard abierto, !graba, AVAudioSession.sharedInstance().recordPermission == .granted else { return }
        let entrada = motor.inputNode
        guard entrada.outputFormat(forBus: 0).sampleRate > 0, let a = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: Double(Voces.hz), channels: 1, interleaved: true) else { return }
        graba = true
        entrada.removeTap(onBus: 0)
        var con: AVAudioConverter?
        entrada.installTap(onBus: 0, bufferSize: 2048, format: nil) { b, _ in
            let de = b.format
            if con?.inputFormat != de { con = AVAudioConverter(from: de, to: a) }
            guard let con = con else { return }
            let cap = AVAudioFrameCount(Double(b.frameLength) * a.sampleRate / de.sampleRate) + 64
            guard let x = AVAudioPCMBuffer(pcmFormat: a, frameCapacity: cap) else { return }
            var dado = false, e: NSError?
            con.convert(to: x, error: &e) { _, estado in if dado { estado.pointee = .noDataNow; return nil }; dado = true; estado.pointee = .haveData; return b }
            guard e == nil, x.frameLength > 0, let p = x.int16ChannelData else { return }
            sale(Voces.apretar(Array(UnsafeBufferPointer(start: p[0], count: Int(x.frameLength)))))
        }
        if !motor.isRunning { arrancar() } else { motor.stop(); arrancar() }
    }
    func callar() { guard graba else { return }; graba = false; motor.inputNode.removeTap(onBus: 0) }
    func cerrar() {
        guard abierto else { return }
        callar(); abierto = false; bocina.stop(); motor.stop(); l.lock(); enCola = 0; l.unlock()
        // Se suelta el audio si nada más lo está usando
        Task { @MainActor in if !self.abierto && !Despierto.yo.activo { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) } }
    }
}

struct Dicho: Identifiable { let id = UUID(); let de: String, texto: String, mio: Bool }

/// La sala en la que está este iPhone: walkie-talkie y chat, de dos o de varios.
@MainActor final class SalaZas: ObservableObject {
    static let yo = SalaZas()
    private(set) var sala: Sala?
    @Published var activa = false
    @Published var dicho: [Dicho] = []
    @Published var gente: [String] = []
    @Published var habla: String?
    @Published var con = ""
    @Published var centro = false
    /// La pantalla de la sala está abierta.
    @Published var viendo = false
    private var quita: Task<Void, Never>?

    private func nueva(_ soyCentro: Bool, _ titulo: String) -> Sala {
        sala?.cerrar(); dicho = []; gente = []; habla = nil; con = titulo; centro = soyCentro
        let s = Sala(String(Zas.nombreActual().prefix(40)), soyCentro: soyCentro); sala = s; activa = true
        s.alDice = { de, t in Task { @MainActor in let y = SalaZas.yo; guard y.sala === s else { return }; y.dicho.append(Dicho(de: de, texto: t, mio: false)); if UIApplication.shared.applicationState != .active { Zas.yo.notificar(de, t) } else { Sonidos.llego() } } }
        s.alVoz = { de, d in Audio.yo.oye(d); Task { @MainActor in SalaZas.yo.oyendo(de) } }
        s.alGente = { l in Task { @MainActor in let y = SalaZas.yo; if y.sala === s { y.gente = l } } }
        s.alCerrar = { Task { @MainActor in let y = SalaZas.yo; if y.sala === s { y.activa = false; y.gente = []; Audio.yo.cerrar() } } }
        Audio.yo.abrir(); return s
    }
    private func oyendo(_ de: String) {
        if habla != de { habla = de }
        quita?.cancel(); quita = Task { try? await Task.sleep(nanoseconds: 500_000_000); if !Task.isCancelled { habla = nil } }
    }
    /// Abre la sala, o suma a la que ya se tiene abierta como centro, e invita a [e].
    func invitar(_ e: Equipo) {
        let s = (activa && centro ? sala : nil) ?? nueva(true, e.nombre)
        AVAudioSession.sharedInstance().requestRecordPermission { _ in }
        viendo = true
        Task {
            do {
                let v = try await Zas.yo.nodo.abrirVivo(try await Zas.yo.canal(e), Persona(id: e.id, nombre: e.nombre, tipo: e.tipo), ["q": "sala"]) { s.sumar($0) }
                if v == nil { Zas.yo.aviso = "\(e.nombre) no entró" }
            } catch { Zas.yo.aviso = error.localizedDescription.contains("versión") ? error.localizedDescription : "No se pudo llamar a \(e.nombre)" }
        }
    }
    func entra(_ v: Vivo) { nueva(false, v.con.nombre).sumar(v); viendo = true }
    func dice(_ t: String) { let v = String(t.trimmingCharacters(in: .whitespacesAndNewlines).prefix(4000)); if v.isEmpty { return }; sala?.dice(v); dicho.append(Dicho(de: Zas.nombreActual(), texto: v, mio: true)) }
    func apretar() { guard let s = sala else { return }; Audio.yo.hablar { s.voz($0) } }
    func soltar() { Audio.yo.callar() }
    func colgar() { sala?.cerrar(); sala = nil; activa = false; gente = []; Audio.yo.cerrar() }
}

/// La cámara de este iPhone mientras se presta, o la que se ve del otro.
final class Camara: NSObject, AVCaptureVideoDataOutputSampleBufferDelegate, AVCapturePhotoCaptureDelegate, @unchecked Sendable {
    let sesion = AVCaptureSession()
    private let salida = AVCaptureVideoDataOutput(), foto = AVCapturePhotoOutput(), cola = DispatchQueue(label: "zas.camara")
    private let contexto = CIContext()
    var cuadro: (Data) -> Void = { _ in }
    var tomada: (Data) -> Void = { _ in }
    /// El otro ya pintó el anterior y pide otro: así no se junta atraso.
    private let l = NSLock(); private var si = true
    var listo: Bool { get { l.lock(); defer { l.unlock() }; return si } set { l.lock(); si = newValue; l.unlock() } }

    func abrir(frente: Bool) {
        cola.async { [self] in
            sesion.beginConfiguration()
            sesion.inputs.forEach { sesion.removeInput($0) }
            sesion.sessionPreset = .photo
            let d = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: frente ? .front : .back) ?? AVCaptureDevice.default(for: .video)
            if let d = d, let e = try? AVCaptureDeviceInput(device: d), sesion.canAddInput(e) { sesion.addInput(e) }
            if sesion.outputs.isEmpty {
                salida.alwaysDiscardsLateVideoFrames = true
                salida.setSampleBufferDelegate(self, queue: cola)
                if sesion.canAddOutput(salida) { sesion.addOutput(salida) }
                if sesion.canAddOutput(foto) { sesion.addOutput(foto) }
            }
            if let c = salida.connection(with: .video), c.isVideoOrientationSupported { c.videoOrientation = .portrait }
            if let c = foto.connection(with: .video), c.isVideoOrientationSupported { c.videoOrientation = .portrait }
            sesion.commitConfiguration()
            if !sesion.isRunning { sesion.startRunning() }
            listo = true
        }
    }
    func cerrar() { cola.async { [self] in if sesion.isRunning { sesion.stopRunning() } } }
    func disparar() { cola.async { [self] in if sesion.isRunning, foto.connection(with: .video) != nil { foto.capturePhoto(with: AVCapturePhotoSettings(), delegate: self) } } }
    func captureOutput(_ o: AVCaptureOutput, didOutput s: CMSampleBuffer, from c: AVCaptureConnection) {
        guard listo, let p = CMSampleBufferGetImageBuffer(s) else { return }
        var i = CIImage(cvPixelBuffer: p)
        let k = min(1, 640 / max(i.extent.width, i.extent.height))
        i = i.transformed(by: CGAffineTransform(scaleX: k, y: k))
        guard let g = contexto.createCGImage(i, from: i.extent), let d = UIImage(cgImage: g).jpegData(compressionQuality: 0.55), d.count < 250_000 else { return }
        listo = false; cuadro(d)
    }
    func photoOutput(_ o: AVCapturePhotoOutput, didFinishProcessingPhoto p: AVCapturePhoto, error: Error?) {
        guard error == nil, let d = p.fileDataRepresentation(), let i = UIImage(data: d), let j = i.jpegData(compressionQuality: 0.9) else { return }
        tomada(j)
    }
}

/// La cámara a distancia: de este lado se ve la del otro, o se presta la de aquí.
@MainActor final class CamaraZas: ObservableObject {
    static let yo = CamaraZas()
    /// La conexión mientras yo veo la cámara del otro.
    @Published var veo: Vivo?
    @Published var cuadro: UIImage?
    @Published var foto: UIImage?
    /// La conexión mientras el otro ve la mía.
    @Published var presto: Vivo?
    @Published var viendo = false
    let camara = Camara()
    private var frente = false, llega: Data?, fotoURL: URL?

    func pedir(_ e: Equipo) {
        cuadro = nil; foto = nil; viendo = true
        Task {
            do {
                let v = try await Zas.yo.nodo.abrirVivo(try await Zas.yo.canal(e), Persona(id: e.id, nombre: e.nombre, tipo: e.tipo), ["q": "camara"]) { x in
                    var junta: Data?
                    x.alDatos = { [weak x] clase, _, d in
                        if clase == "f" { if let i = UIImage(data: d) { Task { @MainActor in CamaraZas.yo.cuadro = i } }; x?.mandar(["t": "otro"]) }
                        else if clase == "F" { junta?.append(d) }
                    }
                    x.alMensaje = { m in
                        if m.s("t") == "foto" { junta = Data() }
                        else if m.s("t") == "finfoto", let d = junta, !d.isEmpty { junta = nil; Task { @MainActor in await CamaraZas.yo.guardar(d) } }
                    }
                    x.alCerrar = { [weak x] in Task { @MainActor in let y = CamaraZas.yo; if y.veo === x { y.veo = nil; y.viendo = false } } }
                    Task { @MainActor in CamaraZas.yo.veo = x }
                }
                if v == nil { Zas.yo.aviso = "\(e.nombre) no quiso"; viendo = false }
            } catch { Zas.yo.aviso = error.localizedDescription.contains("versión") ? error.localizedDescription : "No se pudo conectar con \(e.nombre)"; viendo = false }
        }
    }
    func guardar(_ d: Data) async {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd HH.mm.ss"
        let item = Item(n: "Camara \(f.string(from: Date())).jpg", s: Int64(d.count), m: "image/jpeg", d: Int64(Date().timeIntervalSince1970 * 1000), c: "foto")
        do {
            let g = Zas.yo.guardado, h = try g.abrir("camara", item, 0)
            try h.write(contentsOf: d); try h.close()
            _ = try await g.terminar("camara", item, "camara", 0)
            foto = UIImage(data: d); Zas.yo.aviso = "Foto guardada en este iPhone"
        } catch { Zas.yo.aviso = "No se pudo guardar la foto" }
    }
    func prestar(_ v: Vivo) {
        presto?.cerrar(); frente = false
        let c = camara
        c.cuadro = { [weak v] d in v?.datos("f", 0, d) }
        c.tomada = { [weak v] d in
            guard let v = v else { return }
            v.mandar(["t": "foto", "s": d.count])
            var p = 0; while p < d.count { let n = min(200_000, d.count - p); v.datos("F", 0, d.subdata(in: (d.startIndex + p)..<(d.startIndex + p + n))); p += n }
            v.mandar(["t": "finfoto"])
            Task { @MainActor in await CamaraZas.yo.guardar(d) }
        }
        v.alMensaje = { m in
            if m.s("t") == "otro" { c.listo = true }
            else if m.s("t") == "dispara" { c.disparar() }
            else if m.s("t") == "voltea" { Task { @MainActor in CamaraZas.yo.voltear() } }
        }
        v.alCerrar = { [weak v] in Task { @MainActor in let y = CamaraZas.yo; if y.presto === v { y.presto = nil; y.viendo = false; y.camara.cerrar() } } }
        presto = v; viendo = true
        AVCaptureDevice.requestAccess(for: .video) { ok in Task { @MainActor in let y = CamaraZas.yo; if ok { y.camara.abrir(frente: y.frente) } else { Zas.yo.aviso = "Sin el permiso de cámara no se puede mostrar"; y.colgar() } } }
    }
    func voltear() { frente.toggle(); camara.abrir(frente: frente) }
    func colgar() { veo?.cerrar(); presto?.cerrar(); veo = nil; presto = nil; cuadro = nil; viendo = false; camara.cerrar() }
}

/// Alguien pide entrar en vivo: se pregunta antes.
struct PideVivo: Identifiable { let id = UUID(); let quien: Persona, que: String; let responder: (Bool) -> Void }

import CoreBluetooth
import NetworkExtension
import UIKit

/// Bluetooth de bajo consumo: encuentra aparatos sin Wi-Fi en común y pasa los datos de la red directa. Todo corre en el hilo principal.
final class Radio: NSObject, CBCentralManagerDelegate, CBPeripheralManagerDelegate {
    static let servicio = CBUUID(string: "5a617300-9b1e-4c1d-8a53-6c616c6f6366"), fichaU = CBUUID(string: "5a617301-9b1e-4c1d-8a53-6c616c6f6366"), buzonU = CBUUID(string: "5a617302-9b1e-4c1d-8a53-6c616c6f6366"), redU = CBUUID(string: "5a617303-9b1e-4c1d-8a53-6c616c6f6366")
    private let mio: String; private var c: CBCentralManager?, p: CBPeripheralManager?; private var anuncia = false, prendido = false
    private var vistos: [UUID: CBPeripheral] = [:], conocidos: [UUID: String] = [:], intentos: [UUID: Date] = [:], enlaces: [UUID: EnlaceBle] = [:], leyendo = false
    var respuestas: [UUID: Obj] = [:]; private var lecturas: [UUID: Data] = [:]
    var vi: ((Equipo) -> Void)?, mensaje: ((UUID, Obj) -> Void)?, ficha: (() -> Data)?, conozco: ((String) -> Equipo?)?
    /// Qué tan fuerte llega cada aparato, y los tubos que otros abren para mandar sin Wi-Fi.
    var senal: ((String, Int) -> Void)?, entra: ((Tubo) -> Void)?; private(set) var psm = 0
    init(mio: String) { self.mio = mio }
    var apagado: Bool { c?.state == .poweredOff }; var negado: Bool { CBManager.authorization == .denied }

    func encender(anunciar: Bool) { prendido = true; anuncia = anunciar
        if c == nil { c = CBCentralManager(delegate: self, queue: .main, options: [CBCentralManagerOptionShowPowerAlertKey: false]); p = CBPeripheralManager(delegate: self, queue: .main, options: [CBPeripheralManagerOptionShowPowerAlertKey: false]) } else { centralManagerDidUpdateState(c!); peripheralManagerDidUpdateState(p!) } }
    func apagar() { prendido = false; if c?.state == .poweredOn { c?.stopScan() }; if p?.state == .poweredOn { p?.stopAdvertising() } }
    private var callado = false
    /// Mientras algo pasa por Bluetooth se deja de buscar: escuchar anuncios le roba velocidad.
    func callar(_ si: Bool) { guard callado != si else { return }; callado = si; guard let m = c, m.state == .poweredOn else { return }; if si { m.stopScan() } else { centralManagerDidUpdateState(m) } }
    func anunciar(_ si: Bool) { anuncia = si; if let p = p { peripheralManagerDidUpdateState(p) } }

    // MARK: Buscar
    func centralManagerDidUpdateState(_ m: CBCentralManager) { if m.state == .poweredOn && prendido && !callado { m.scanForPeripherals(withServices: [Radio.servicio], options: [CBCentralManagerScanOptionAllowDuplicatesKey: true]) } }
    func centralManager(_ m: CBCentralManager, didDiscover x: CBPeripheral, advertisementData a: [String: Any], rssi: NSNumber) {
        vistos[x.identifier] = x
        if let i = conocidos[x.identifier] { senal?(i, rssi.intValue); vi?(Equipo(id: i, nombre: "", tipo: "", ble: x.identifier)); return }
        var corto = (a[CBAdvertisementDataServiceDataKey] as? [CBUUID: Data])?[Radio.servicio].flatMap { $0.count == 6 ? $0.hex : nil }
        if corto == nil, let n = a[CBAdvertisementDataLocalNameKey] as? String, n.count == 8 { corto = Data(base64Encoded: n.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/"))?.hex }
        if let k = corto { senal?(k, rssi.intValue) }
        if let k = corto, let e = conozco?(k), e.id.count == 16, !e.nombre.isEmpty { conocidos[x.identifier] = e.id; vi?(Equipo(id: e.id, nombre: "", tipo: "", ble: x.identifier)); return }
        if leyendo || Date().timeIntervalSince(intentos[x.identifier] ?? .distantPast) < 6 { return }
        intentos[x.identifier] = Date(); leyendo = true
        Task { @MainActor in defer { leyendo = false; if enlaces[x.identifier] != nil { soltar(x.identifier) } }
            guard let k = try? await enlazar(x.identifier), let f = try? await k.leer(Radio.fichaU), let i = f.s("i"), i.count == 16 else { return }
            conocidos[x.identifier] = i; vi?(Equipo(id: i, nombre: String((f.s("n") ?? "").prefix(40)), tipo: f.s("k") ?? "", ips: f["a"] as? [String] ?? [], puerto: Int(f.n("p")), ble: x.identifier)) }
    }
    @MainActor func enlazar(_ u: UUID) async throws -> EnlaceBle {
        guard let c = c, c.state == .poweredOn, let x = vistos[u] else { throw Falla.puente("Enciende el Bluetooth") }
        for _ in 0..<50 where enlaces[u] != nil { try await Task.sleep(nanoseconds: 200_000_000) }
        let e = EnlaceBle(x); enlaces[u] = e; do { try await e.abrir { c.connect(x) }; return e } catch { soltar(u); throw error }
    }
    func soltar(_ u: UUID) { if let e = enlaces.removeValue(forKey: u) { c?.cancelPeripheralConnection(e.p) } }
    func centralManager(_ m: CBCentralManager, didConnect x: CBPeripheral) { x.delegate = enlaces[x.identifier]; x.discoverServices([Radio.servicio]) }
    func centralManager(_ m: CBCentralManager, didFailToConnect x: CBPeripheral, error: Error?) { enlaces[x.identifier]?.fallo() }
    func centralManager(_ m: CBCentralManager, didDisconnectPeripheral x: CBPeripheral, error: Error?) { enlaces[x.identifier]?.fallo() }

    // MARK: Dejarse encontrar
    func peripheralManagerDidUpdateState(_ m: CBPeripheralManager) {
        guard m.state == .poweredOn else { psm = 0; return }; if psm == 0 { m.publishL2CAPChannel(withEncryption: false) }; m.stopAdvertising(); m.removeAllServices(); guard anuncia && prendido else { return }
        let s = CBMutableService(type: Radio.servicio, primary: true)
        s.characteristics = [CBMutableCharacteristic(type: Radio.fichaU, properties: .read, value: nil, permissions: .readable), CBMutableCharacteristic(type: Radio.buzonU, properties: .write, value: nil, permissions: .writeable), CBMutableCharacteristic(type: Radio.redU, properties: .read, value: nil, permissions: .readable)]
        m.add(s)
        // En el nombre caben 8 letras: el principio del id, para no tener que conectarse si ya se conoce
        m.startAdvertising([CBAdvertisementDataServiceUUIDsKey: [Radio.servicio], CBAdvertisementDataLocalNameKey: Data(hex: String(mio.prefix(12))).base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")])
    }
    func peripheralManager(_ m: CBPeripheralManager, didPublishL2CAPChannel p: CBL2CAPPSM, error: Error?) { if error == nil { psm = Int(p) } }
    func peripheralManager(_ m: CBPeripheralManager, didUnpublishL2CAPChannel p: CBL2CAPPSM, error: Error?) { psm = 0 }
    func peripheralManager(_ m: CBPeripheralManager, didOpen c: CBL2CAPChannel?, error: Error?) { if let c = c, let e = c.inputStream, let s = c.outputStream { entra?(Tubo(e, s, guarda: c) {}) } }
    func peripheralManager(_ m: CBPeripheralManager, didReceiveRead r: CBATTRequest) {
        // Una respuesta larga se lee en pedazos: todos deben salir de la misma copia
        if r.offset == 0 || lecturas[r.central.identifier] == nil { lecturas[r.central.identifier] = r.characteristic.uuid == Radio.fichaU ? ficha?() ?? Data() : json(respuestas[r.central.identifier] ?? [:]) }
        let d = lecturas[r.central.identifier]!; if r.offset > d.count { m.respond(to: r, withResult: .invalidOffset); return }; r.value = d.subdata(in: r.offset..<d.count); m.respond(to: r, withResult: .success)
    }
    func peripheralManager(_ m: CBPeripheralManager, didReceiveWrite l: [CBATTRequest]) {
        guard let r = l.first else { return }; let d = l.sorted { $0.offset < $1.offset }.reduce(into: Data()) { $0.append($1.value ?? Data()) }; m.respond(to: r, withResult: .success)
        if d.count < 2000, let o = objeto(d) { mensaje?(r.central.identifier, o) }
    }
}

/// Una plática por Bluetooth con otro aparato, paso por paso.
final class EnlaceBle: NSObject, CBPeripheralDelegate {
    let p: CBPeripheral; private var sigue: CheckedContinuation<Data, Error>?, turno = 0
    init(_ p: CBPeripheral) { self.p = p }
    @MainActor private func paso(_ seg: Double, _ f: () -> Void) async throws -> Data {
        try await withCheckedThrowingContinuation { k in if sigue != nil { k.resume(throwing: Falla.puente("El Bluetooth está ocupado")); return }; turno += 1; let t = turno; sigue = k; f(); DispatchQueue.main.asyncAfter(deadline: .now() + seg) { [weak self] in if self?.turno == t { self?.fin(.failure(Falla.puente("El otro aparato no contestó por Bluetooth"))) } } }
    }
    private func dar(_ e: Error?, _ d: Data?) { if let e = e { fin(.failure(e)) } else { fin(.success(d ?? Data())) } }
    private func fin(_ r: Result<Data, Error>) { let k = sigue; sigue = nil; k?.resume(with: r) }
    func fallo() { fin(.failure(Falla.puente("Se cortó el Bluetooth. Acérquense un poco más"))) }
    @MainActor func abrir(_ f: () -> Void) async throws { _ = try await paso(15, f) }
    private func car(_ u: CBUUID) -> CBCharacteristic? { p.services?.first { $0.uuid == Radio.servicio }?.characteristics?.first { $0.uuid == u } }
    @MainActor func leer(_ u: CBUUID) async throws -> Obj { guard let x = car(u) else { throw Falla.puente("El otro aparato no contestó por Bluetooth") }; guard let o = objeto(try await paso(8, { p.readValue(for: x) })) else { throw Falla.puente("El otro aparato no contestó por Bluetooth") }; return o }
    @MainActor func escribir(_ o: Obj) async throws { guard let x = car(Radio.buzonU) else { throw Falla.puente("El otro aparato no contestó por Bluetooth") }; _ = try await paso(10) { p.writeValue(json(o), for: x, type: .withResponse) } }
    private var canal: CBL2CAPChannel?
    /// Abre un tubo de datos con el otro: así se puede mandar aunque no haya Wi-Fi.
    @MainActor func tubo(_ psm: Int, alCerrar: @escaping () -> Void) async throws -> Tubo {
        _ = try await paso(12) { p.openL2CAPChannel(CBL2CAPPSM(psm)) }
        guard let c = canal, let e = c.inputStream, let s = c.outputStream else { throw Falla.puente("No se pudo mandar por Bluetooth. Acérquense un poco más") }
        canal = nil; return Tubo(e, s, guarda: c, alCerrar: alCerrar)
    }
    func peripheral(_ p: CBPeripheral, didOpen c: CBL2CAPChannel?, error e: Error?) { canal = c; dar(e, nil) }
    func peripheral(_ p: CBPeripheral, didDiscoverServices e: Error?) { if let s = p.services?.first(where: { $0.uuid == Radio.servicio }) { p.discoverCharacteristics(nil, for: s) } else { fallo() } }
    func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor s: CBService, error e: Error?) { dar(e, nil) }
    func peripheral(_ p: CBPeripheral, didUpdateValueFor x: CBCharacteristic, error e: Error?) { dar(e, x.value) }
    func peripheral(_ p: CBPeripheral, didWriteValueFor x: CBCharacteristic, error e: Error?) { dar(e, nil) }
}

/// Entrar a la red directa que armó el Android.
enum Puente {
    @MainActor static func unir(_ s: String, _ c: String, manual: @escaping (RedManual) -> Void) async throws {
        guard !s.isEmpty, s.count <= 32, (8...63).contains(c.count) else { throw Falla.puente("La red del otro aparato no es válida") }
        let n = NEHotspotConfiguration(ssid: s, passphrase: c, isWEP: false); n.joinOnce = true
        do { try await NEHotspotConfigurationManager.shared.apply(n); try? await Task.sleep(nanoseconds: 1_200_000_000) } catch {
            let e = error as NSError
            if e.domain == NEHotspotConfigurationErrorDomain, e.code == NEHotspotConfigurationError.alreadyAssociated.rawValue { return }
            if e.domain == NEHotspotConfigurationErrorDomain, e.code == NEHotspotConfigurationError.userDenied.rawValue { throw Falla.puente("Hay que aceptar entrar a la red para pasarlo") }
            // Según cómo se firmó la app, iOS no la deja cambiar de red: entonces lo hace la persona
            manual(RedManual(ssid: s, clave: c))
        }
    }
    static func salir(_ s: String) { NEHotspotConfigurationManager.shared.removeConfiguration(forSSID: s) }
}

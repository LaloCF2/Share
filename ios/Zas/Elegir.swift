import AVFoundation
import Contacts
import ContactsUI
import CoreLocation
import PhotosUI
import QuickLook
import SwiftUI
import UniformTypeIdentifiers

/// Las ventanas del sistema para escoger cosas. Se abren encima de lo que haya en pantalla.
@MainActor enum Elegir {
    static var guarda: NSObject?
    static var arriba: UIViewController? { var v = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows).first { $0.isKeyWindow }?.rootViewController; while let p = v?.presentedViewController, !p.isBeingDismissed { v = p }; return v }
    static func mostrar(_ v: UIViewController) { if let p = v.popoverPresentationController, let a = arriba { p.sourceView = a.view; p.sourceRect = CGRect(x: a.view.bounds.midX, y: a.view.bounds.midY, width: 1, height: 1); p.permittedArrowDirections = [] }; arriba?.present(v, animated: true) }
    nonisolated static func cache(_ n: String) -> URL { let d = Origen.raiz.appendingPathComponent(UUID().uuidString); try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true); return d.appendingPathComponent(n) }

    static func fotos(_ f: @escaping ([Fuente]) -> Void) {
        var c = PHPickerConfiguration(photoLibrary: .shared()); c.selectionLimit = 100; c.filter = .any(of: [.images, .videos]); c.preferredAssetRepresentationMode = UserDefaults.standard.bool(forKey: "compatible") ? .compatible : .current
        let v = PHPickerViewController(configuration: c), d = Fotos(f); guarda = d; v.delegate = d; mostrar(v)
    }
    @MainActor private final class Fotos: NSObject, PHPickerViewControllerDelegate { let f: ([Fuente]) -> Void; init(_ f: @escaping ([Fuente]) -> Void) { self.f = f }
        func picker(_ p: PHPickerViewController, didFinishPicking r: [PHPickerResult]) { p.dismiss(animated: true); guard !r.isEmpty else { return }; if r.count > 3 { Zas.yo.aviso = "Preparando \(r.count) elementos…" }
            Task { var l: [Fuente] = []; for x in r { if let q = await Fotos.traer(x.itemProvider) { l.append(q); if let id = x.assetIdentifier, let u = q.url { Liberar.yo.anotar(u, id) } } }; if l.isEmpty { Zas.yo.aviso = "No se pudo leer" }; f(l) } }
        static func traer(_ p: NSItemProvider) async -> Fuente? {
            let video = p.hasItemConformingToTypeIdentifier(UTType.movie.identifier); let t = p.registeredTypeIdentifiers.first { UTType($0)?.conforms(to: video ? .movie : .image) == true } ?? (video ? UTType.movie : .image).identifier
            return await withCheckedContinuation { k in p.loadFileRepresentation(forTypeIdentifier: t) { u, _ in
                guard let u = u else { k.resume(returning: nil); return }; let d = Elegir.cache(u.lastPathComponent)
                k.resume(returning: (try? FileManager.default.copyItem(at: u, to: d)) == nil ? nil : Fuente.archivo(d, clase: video ? "video" : "foto")) } }
        } }

    static func archivos(_ f: @escaping ([Fuente]) -> Void) { let v = UIDocumentPickerViewController(forOpeningContentTypes: [.item, .folder]), d = Archivos(f); v.allowsMultipleSelection = true; guarda = d; v.delegate = d; mostrar(v) }
    @MainActor private final class Archivos: NSObject, UIDocumentPickerDelegate { let f: ([Fuente]) -> Void; init(_ f: @escaping ([Fuente]) -> Void) { self.f = f }
        func documentPicker(_ c: UIDocumentPickerViewController, didPickDocumentsAt u: [URL]) { Task { let l = await Task.detached { u.flatMap { x -> [Fuente] in let a = x.startAccessingSecurityScopedResource(); defer { if a { x.stopAccessingSecurityScopedResource() } }; return (try? x.resourceValues(forKeys: [.isDirectoryKey]))?.isDirectory == true ? Fuente.carpeta(x) : [Fuente.archivo(x)].compactMap { $0 } } }.value; if l.isEmpty { Zas.yo.aviso = "No se pudo leer" }; f(l) } } }

    static func contacto(_ f: @escaping ([Fuente]) -> Void) { let v = CNContactPickerViewController(), d = Contacto(f); guarda = d; v.delegate = d; mostrar(v) }
    @MainActor private final class Contacto: NSObject, CNContactPickerDelegate { let f: ([Fuente]) -> Void; init(_ f: @escaping ([Fuente]) -> Void) { self.f = f }
        func contactPicker(_ p: CNContactPickerViewController, didSelect l: [CNContact]) { f(l.compactMap { c in
            var x = c; if !c.areKeysAvailable([CNContactVCardSerialization.descriptorForRequiredKeys()]) { let m = CNMutableContact(); m.givenName = c.givenName; m.familyName = c.familyName; m.phoneNumbers = c.phoneNumbers; if c.isKeyAvailable(CNContactEmailAddressesKey) { m.emailAddresses = c.emailAddresses }; x = m }
            guard let d = try? CNContactVCardSerialization.data(with: [x]) else { return nil }; let n = CNContactFormatter.string(from: x, style: .fullName) ?? "Contacto"; let u = Elegir.cache(Item.limpiar(n.replacingOccurrences(of: "/", with: " ")) + ".vcf"); try? d.write(to: u); return Fuente.archivo(u, clase: "contacto") }) } }

    static func texto(_ f: @escaping ([Fuente]) -> Void) { mostrar(UIHostingController(rootView: EscribirV { f([Fuente.texto($0)]) }.tint(.jamaica))) }
    static func wifi(_ f: @escaping ([Fuente]) -> Void) { mostrar(UIHostingController(rootView: WifiV { s, p in f([Fuente(item: Item(n: s, c: "wifi", v: String(decoding: json(["s": s, "p": p]), as: UTF8.self)))]) })) }
    static func copiado(_ f: @escaping ([Fuente]) -> Void) { let p = UIPasteboard.general
        if p.hasImages, let i = p.image, let d = i.pngData() { let u = cache("Imagen copiada.png"); try? d.write(to: u); f([Fuente.archivo(u)].compactMap { $0 }) } else if let t = p.string ?? p.url?.absoluteString, !t.isEmpty { f([Fuente.texto(t)]) } else { Zas.yo.aviso = "No hay nada copiado" } }

    static func lugar(_ f: @escaping ([Fuente]) -> Void) { let l = Lugar(f); guarda = l; l.empezar() }
    @MainActor private final class Lugar: NSObject, CLLocationManagerDelegate { let f: ([Fuente]) -> Void, m = CLLocationManager(); var ya = false; init(_ f: @escaping ([Fuente]) -> Void) { self.f = f }
        func empezar() { m.delegate = self; m.desiredAccuracy = kCLLocationAccuracyNearestTenMeters; if m.authorizationStatus == .notDetermined { m.requestWhenInUseAuthorization() } }
        func locationManagerDidChangeAuthorization(_ m: CLLocationManager) { switch m.authorizationStatus { case .authorizedWhenInUse, .authorizedAlways: Zas.yo.aviso = "Buscando dónde estás…"; m.requestLocation(); case .denied, .restricted: Zas.yo.aviso = "Permite la ubicación en Ajustes para mandar dónde estás"; default: break } }
        func locationManager(_ m: CLLocationManager, didUpdateLocations l: [CLLocation]) { guard !ya, let x = l.last else { return }; ya = true; f([Fuente(item: Item(n: "Ubicación", c: "lugar", v: String(format: "%.6f,%.6f", locale: Locale(identifier: "en_US_POSIX"), x.coordinate.latitude, x.coordinate.longitude)))]) }
        func locationManager(_ m: CLLocationManager, didFailWithError e: Error) { if !ya { Zas.yo.aviso = "No se pudo saber dónde estás" } } }

    static func qr(_ f: @escaping (URL) -> Void) { AVCaptureDevice.requestAccess(for: .video) { ok in Task { @MainActor in if ok { mostrar(Lector(f)) } else { Zas.yo.aviso = "Permite la cámara en Ajustes para leer el QR" } } } }
    private final class Lector: UIViewController, AVCaptureMetadataOutputObjectsDelegate { let f: (URL) -> Void, s = AVCaptureSession(); var capa: AVCaptureVideoPreviewLayer?; init(_ f: @escaping (URL) -> Void) { self.f = f; super.init(nibName: nil, bundle: nil) }; required init?(coder: NSCoder) { fatalError() }
        override func viewDidLoad() { super.viewDidLoad(); view.backgroundColor = .black
            guard let c = AVCaptureDevice.default(for: .video), let e = try? AVCaptureDeviceInput(device: c), s.canAddInput(e) else { return }; s.addInput(e); let o = AVCaptureMetadataOutput(); s.addOutput(o); o.setMetadataObjectsDelegate(self, queue: .main); o.metadataObjectTypes = [.qr]
            let l = AVCaptureVideoPreviewLayer(session: s); l.videoGravity = .resizeAspectFill; view.layer.addSublayer(l); capa = l
            let t = UILabel(); t.text = "Apunta al QR que sale en “Sin app” del otro aparato"; t.numberOfLines = 0; t.textAlignment = .center; t.textColor = .white; t.font = .preferredFont(forTextStyle: .headline); t.translatesAutoresizingMaskIntoConstraints = false; view.addSubview(t); NSLayoutConstraint.activate([t.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 36), t.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -36), t.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor, constant: -36)]); let s = self.s; DispatchQueue.global().async { s.startRunning() } }
        override func viewDidLayoutSubviews() { super.viewDidLayoutSubviews(); capa?.frame = view.bounds }
        override func viewWillDisappear(_ a: Bool) { super.viewWillDisappear(a); let s = self.s; DispatchQueue.global().async { s.stopRunning() } }
        func metadataOutput(_ o: AVCaptureMetadataOutput, didOutput m: [AVMetadataObject], from c: AVCaptureConnection) { guard let t = (m.first as? AVMetadataMachineReadableCodeObject)?.stringValue, s.isRunning else { return }; let s = self.s; DispatchQueue.global().async { s.stopRunning() }; UIImpactFeedbackGenerator(style: .medium).impactOccurred(); dismiss(animated: true) { if let u = URL(string: t) { self.f(u) } else { Zas.yo.aviso = "Ese QR no es de Zas" } } } }
}

/// Qué se hace con cada cosa que llegó.
@MainActor enum Acciones {
    static func wifi(_ i: Item) -> (String, String) { let o = objeto(Data((i.v ?? "").utf8)) ?? [:]; return (o.s("s") ?? i.n, o.s("p") ?? "") }
    static func abrir(_ i: Item, _ l: String?) {
        if let k = l, k.hasPrefix("aparte:") { guard let x = Zas.yo.reserva.buscar(k) else { Zas.yo.aviso = "Ya se borró"; return }; if x.borra > 0 { Zas.yo.fugaz = x } else { Zas.yo.aviso = "Está en Historial, Con Face ID" }; return }
        switch i.c {
        case "texto": UIPasteboard.general.string = i.v; Zas.yo.aviso = "Copiado"
        case "enlace": if let u = URL(string: i.v ?? ""), ["http", "https", "mailto", "tel"].contains(u.scheme?.lowercased() ?? "") { UIApplication.shared.open(u) } else { UIPasteboard.general.string = i.v; Zas.yo.aviso = "Copiado" }
        case "lugar": if let v = i.v, v.range(of: "^-?[0-9.]+,-?[0-9.]+$", options: .regularExpression) != nil, let u = URL(string: "http://maps.apple.com/?ll=\(v)&q=Ubicaci%C3%B3n") { UIApplication.shared.open(u) }
        case "wifi": let (s, p) = wifi(i); UIPasteboard.general.string = p; Zas.yo.aviso = p.isEmpty ? "La red \(s) no tiene contraseña" : "Contraseña de \(s) copiada"
        default:
            if l == "fotos:" { if let u = URL(string: "photos-redirect://") { UIApplication.shared.open(u) }; return }
            guard let u = Guardado.url(l) else { Zas.yo.aviso = "Ya no está en el iPhone"; return }
            if i.c == "contacto", let d = try? Data(contentsOf: u), let c = try? CNContactVCardSerialization.contacts(with: d).first { let v = CNContactViewController(forUnknownContact: c); v.contactStore = CNContactStore(); let n = UINavigationController(rootViewController: v); v.navigationItem.leftBarButtonItem = UIBarButtonItem(systemItem: .close, primaryAction: UIAction { [weak n] _ in n?.dismiss(animated: true) }); Elegir.mostrar(n); return }
            ver(u)
        }
    }
    static func ver(_ u: URL) { let v = QLPreviewController(), d = Vista(u); Elegir.guarda = d; v.dataSource = d; Elegir.mostrar(v) }
    @MainActor private final class Vista: NSObject, QLPreviewControllerDataSource { let u: URL; init(_ u: URL) { self.u = u }; func numberOfPreviewItems(in c: QLPreviewController) -> Int { 1 }; func previewController(_ c: QLPreviewController, previewItemAt i: Int) -> QLPreviewItem { u as NSURL } }
    static func compartir(_ r: Registro) { if r.lugares.values.contains(where: { $0.hasPrefix("aparte:") }) { Zas.yo.aviso = "Está guardado con Face ID. Sácalo de ahí para compartirlo"; return }; let a: [Any] = r.lugares.sorted { $0.key < $1.key }.compactMap { Guardado.url($0.value) } + r.items.filter { $0.c != "wifi" }.compactMap(\.v); if a.isEmpty { Zas.yo.aviso = "Está en la app Fotos" } else { Elegir.mostrar(UIActivityViewController(activityItems: a, applicationActivities: nil)) } }
}

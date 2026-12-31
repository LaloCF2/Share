import XCTest

/// Recorre la app en el simulador. En la Mac corre otro Zas (el de Kotlin) con el que se manda y recibe de verdad.
final class Pruebas: XCTestCase {
    let app = XCUIApplication(); let dir = "/tmp/capturas-ios/"
    func foto(_ n: String) { Thread.sleep(forTimeInterval: 0.6); try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: dir + n + ".png")) }
    func hay(_ t: String, _ s: Double = 15) -> Bool { app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", t)).firstMatch.waitForExistence(timeout: s) }
    func abre(_ e: [String: String]) { app.launchEnvironment = ["ZAS_LISTO": "1"].merging(e) { $1 }; app.launch() }
    var sufijo: String { ProcessInfo.processInfo.environment["SUFIJO"] ?? "" }

    func test1Bienvenida() { app.launchEnvironment = [:]; app.launch(); XCTAssert(app.buttons["Continuar"].waitForExistence(timeout: 20)); foto("01-bienvenida" + sufijo) }

    func test2Mandar() {
        continueAfterFailure = true; abre([:]); foto("02-inicio" + sufijo)
        abre(["ZAS_ARCHIVOS": "/tmp/envia/foto.png:/tmp/envia/grande.bin"])
        let e = app.buttons.containing(NSPredicate(format: "label CONTAINS 'Compu de prueba'")).firstMatch
        XCTAssert(e.waitForExistence(timeout: 25), "no apareció por Bonjour"); foto("03-bandeja" + sufijo); e.tap(); foto("04-mandando" + sufijo)
        XCTAssert(app.buttons.containing(NSPredicate(format: "label CONTAINS 'Enviado'")).firstMatch.waitForExistence(timeout: 180), "no terminó de mandar"); foto("05-enviado" + sufijo)
    }
    func test3Recibir() {
        continueAfterFailure = true; abre([:]); FileManager.default.createFile(atPath: "/tmp/lista-para-recibir", contents: nil)
        let b = app.buttons["Aceptar"]; XCTAssert(b.waitForExistence(timeout: 60), "no llegó la oferta"); foto("06-oferta" + sufijo); b.tap()
        let p = app.buttons["Pausar"]; if p.waitForExistence(timeout: 3) { p.tap(); if app.buttons["Seguir"].waitForExistence(timeout: 4) { Thread.sleep(forTimeInterval: 2); foto("06-pausa" + sufijo); app.buttons["Seguir"].tap() } }
        XCTAssert(hay("Llegó de", 60), "no llegó"); foto("07-llego" + sufijo)
        app.tabBars.buttons["Historial"].tap(); foto("08-historial" + sufijo); app.tabBars.buttons["Ajustes"].tap(); foto("09-ajustes" + sufijo); app.tabBars.buttons["Compartir"].tap()
        let s = app.buttons["Sin app"].firstMatch; if !s.isHittable { app.swipeUp() }; s.tap(); XCTAssert(app.navigationBars["Sin app"].waitForExistence(timeout: 8)); foto("10-sin-app" + sufijo)
        FileManager.default.createFile(atPath: "/tmp/sin-app-abierta", contents: nil); Thread.sleep(forTimeInterval: 14)
    }
    /// Sube una foto de verdad a storage.to, revisa el enlace y lo borra.
    func test4Lejos() {
        continueAfterFailure = true; abre(["ZAS_ARCHIVOS": "/tmp/envia/foto.png"])
        let e = app.buttons["Enlace"].firstMatch; XCTAssert(e.waitForExistence(timeout: 15), "no está Enlace"); e.tap()
        XCTAssert(app.navigationBars["Enlace para alguien lejos"].waitForExistence(timeout: 8)); foto("11-enlace"); app.navigationBars.buttons["Crear"].tap()
        XCTAssert(app.navigationBars["Tu enlace está listo"].waitForExistence(timeout: 60), "no se creó el enlace"); foto("12-enlace-listo")
        let b = app.buttons["Borrar ahora"]; if !b.isHittable { app.swipeUp() }; b.tap(); XCTAssert(hay("Enlace borrado", 20), "no se borró el enlace")
    }
    func test5Album() {
        continueAfterFailure = true; abre([:]); let a = app.buttons["Álbum"].firstMatch; XCTAssert(a.waitForExistence(timeout: 15)); if !a.isHittable { app.swipeUp() }; a.tap()
        XCTAssert(app.buttons["Abrir el álbum"].waitForExistence(timeout: 8)); foto("13-album"); app.buttons["Abrir el álbum"].tap(); Thread.sleep(forTimeInterval: 2); foto("14-album-abierto")
        XCTAssert(app.buttons["Cerrar álbum"].exists, "no se abrió el álbum")
    }
    func test6Ubicar() {
        continueAfterFailure = true; abre([:]); let u = app.buttons["Ubicar aparatos"]; XCTAssert(u.waitForExistence(timeout: 15)); Thread.sleep(forTimeInterval: 3); u.tap()
        let c = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Está cerca'")).firstMatch; XCTAssert(c.waitForExistence(timeout: 10), "no sale en la lista"); foto("15-aparatos"); c.tap()
        let s = app.buttons["Sonar"]; XCTAssert(s.waitForExistence(timeout: 8)); foto("16-ubicar"); s.tap()
        let k = app.buttons["Callar"]; XCTAssert(k.waitForExistence(timeout: 12), "no sonó"); Thread.sleep(forTimeInterval: 0.6); foto("17-sonando"); k.tap()
        app.buttons["Más"].tap(); let p = app.buttons["Probar la conexión"]; XCTAssert(p.waitForExistence(timeout: 6)); p.tap(); XCTAssert(hay("mismo Wi-Fi", 15), "la prueba de conexión no terminó"); Thread.sleep(forTimeInterval: 1); foto("18-probar")
    }
    /// Escribe, y la compu contesta.
    func test8Chat() {
        continueAfterFailure = true; abre([:]); app.tabBars.buttons["Chat"].tap(); let e = app.buttons.containing(NSPredicate(format: "label CONTAINS 'Compu de prueba'")).firstMatch; XCTAssert(e.waitForExistence(timeout: 20), "no sale para platicar"); foto("20-chat"); e.tap()
        let c = app.descendants(matching: .any).matching(NSPredicate(format: "placeholderValue == 'Mensaje'")).firstMatch; XCTAssert(c.waitForExistence(timeout: 8)); c.tap(); c.typeText("Hola desde el iPhone"); app.buttons["Mandar"].tap(); XCTAssert(hay("Entregado", 15), "no se entregó")
        FileManager.default.createFile(atPath: "/tmp/listo-chat", contents: nil); XCTAssert(app.buttons.containing(NSPredicate(format: "label CONTAINS 'mod nuevo'")).firstMatch.waitForExistence(timeout: 25), "no llegó la respuesta"); foto("21-platica" + sufijo)
    }
    /// Tres fotos: las mira antes de bajarlas y se queda con dos.
    func test9VerAntes() {
        continueAfterFailure = true; abre([:]); Thread.sleep(forTimeInterval: 2); FileManager.default.createFile(atPath: "/tmp/listo-ver", contents: nil); let v = app.buttons["Ver y elegir cuáles"]; XCTAssert(v.waitForExistence(timeout: 40), "no deja ver antes"); foto("22-oferta-ver"); v.tap()
        let q = app.buttons["Quitar ver1.png"]; XCTAssert(q.waitForExistence(timeout: 10)); Thread.sleep(forTimeInterval: 2); foto("23-ver-antes"); q.tap(); foto("24-una-menos"); app.navigationBars.buttons["Listo"].tap(); let a = app.buttons["Aceptar 2"]; XCTAssert(a.waitForExistence(timeout: 6), "no cuenta bien"); a.tap(); XCTAssert(hay("Llegó de", 30), "no llegaron")
    }
    /// Una foto que se borra a los 10 segundos.
    func testAFugaz() {
        continueAfterFailure = true; abre([:]); Thread.sleep(forTimeInterval: 2); FileManager.default.createFile(atPath: "/tmp/listo-borra", contents: nil); let a = app.buttons["Aceptar"]; XCTAssert(a.waitForExistence(timeout: 40)); foto("25-oferta-borra"); a.tap()
        let v = app.buttons["Ver"]; XCTAssert(v.waitForExistence(timeout: 20), "no quedó por ver"); foto("26-por-ver"); v.tap(); XCTAssert(app.buttons["Cerrar"].waitForExistence(timeout: 6)); Thread.sleep(forTimeInterval: 1.5); foto("27-se-borra"); XCTAssert(hay("Se borró", 16), "no se borró"); XCTAssertFalse(app.buttons["Ver"].exists)
    }
    /// Lo demás: la carpeta, lo guardado con Face ID, el cambio de teléfono y mandar a varios.
    func testBPantallas() {
        continueAfterFailure = true; abre(["ZAS_ARCHIVOS": "/tmp/envia/foto.png"]); Thread.sleep(forTimeInterval: 4); let b = app.buttons["Que se borre solo"]; XCTAssert(b.waitForExistence(timeout: 8)); b.tap(); Thread.sleep(forTimeInterval: 0.8); foto("28-borra"); app.buttons["Se ve 1 minuto"].tap(); Thread.sleep(forTimeInterval: 0.8); foto("29-bandeja-borra")
        app.tabBars.buttons["Historial"].tap(); foto("30-historial"); app.buttons.containing(NSPredicate(format: "label CONTAINS 'Carpeta compartida'")).firstMatch.tap(); Thread.sleep(forTimeInterval: 1); foto("31-carpeta"); app.navigationBars.buttons.firstMatch.tap()
        app.buttons.containing(NSPredicate(format: "label CONTAINS 'Con Face ID'")).firstMatch.tap(); Thread.sleep(forTimeInterval: 1.5); foto("32-face-id")
    }
    func abrirMudanza() { app.tabBars.buttons["Ajustes"].tap(); let m = app.buttons["Cambiar de teléfono"]; for _ in 0..<5 where !(m.exists && m.isHittable) { app.swipeUp(velocity: .slow) }; XCTAssert(m.exists, "no está Cambiar de teléfono"); m.tap(); Thread.sleep(forTimeInterval: 1) }
    /// Todas las fotos del simulador a la compu, y otra vez: la segunda ya no debe repetir nada en un Zas de verdad.
    func testCMudanza() {
        continueAfterFailure = true; abre([:]); Thread.sleep(forTimeInterval: 4); abrirMudanza(); let c = app.buttons.containing(NSPredicate(format: "label CONTAINS 'Compu de prueba'")).firstMatch; XCTAssert(c.waitForExistence(timeout: 10)); c.tap(); let b = app.buttons["Empezar"]; if !b.isHittable { app.swipeUp() }; app.switches["Contactos"].firstMatch.tap(); foto("33-mudanza"); b.tap()
        let sb = XCUIApplication(bundleIdentifier: "com.apple.springboard"), si = sb.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Allow Full' OR label BEGINSWITH 'Allow Access to All'")).firstMatch; if si.waitForExistence(timeout: 10) { si.tap() }
        XCTAssert(hay("Ya pasó todo", 90), "no terminó la mudanza"); foto("34-mudanza-lista")
    }
    /// La carpeta se empareja con el motor de Kotlin en los dos sentidos.
    func testDCarpeta() {
        continueAfterFailure = true; abre(["ZAS_CARPETA": (try? String(contentsOfFile: "/tmp/id-carpeta", encoding: .utf8))?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""]); Thread.sleep(forTimeInterval: 3); FileManager.default.createFile(atPath: "/tmp/listo-carpeta", contents: nil)
        app.tabBars.buttons["Historial"].tap(); app.buttons.containing(NSPredicate(format: "label CONTAINS 'Carpeta compartida'")).firstMatch.tap(); XCTAssert(app.buttons.containing(NSPredicate(format: "label CONTAINS 'otro.bin'")).firstMatch.waitForExistence(timeout: 30), "no llegó lo de la compu"); foto("35-carpeta-llena")
    }
    /// La compu, que es de confianza, hace sonar a este iPhone.
    func test7Timbre() {
        continueAfterFailure = true; abre(["ZAS_CONFIAR": (try? String(contentsOfFile: "/tmp/id-timbre", encoding: .utf8))?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""]); Thread.sleep(forTimeInterval: 3); FileManager.default.createFile(atPath: "/tmp/listo-timbre", contents: nil)
        let b = app.buttons["Aquí está"]; XCTAssert(b.waitForExistence(timeout: 30), "no sonó"); foto("19-timbre"); b.tap(); Thread.sleep(forTimeInterval: 1.5); XCTAssertFalse(b.exists)
    }
}

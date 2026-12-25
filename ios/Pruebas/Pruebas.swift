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
        XCTAssert(app.buttons.containing(NSPredicate(format: "label CONTAINS 'Enviado'")).firstMatch.waitForExistence(timeout: 60), "no terminó de mandar"); foto("05-enviado" + sufijo)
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
    /// La compu, que es de confianza, hace sonar a este iPhone.
    func test7Timbre() {
        continueAfterFailure = true; abre(["ZAS_CONFIAR": (try? String(contentsOfFile: "/tmp/id-timbre", encoding: .utf8))?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""]); Thread.sleep(forTimeInterval: 3); FileManager.default.createFile(atPath: "/tmp/listo-timbre", contents: nil)
        let b = app.buttons["Aquí está"]; XCTAssert(b.waitForExistence(timeout: 30), "no sonó"); foto("19-timbre"); b.tap(); Thread.sleep(forTimeInterval: 1.5); XCTAssertFalse(b.exists)
    }
}

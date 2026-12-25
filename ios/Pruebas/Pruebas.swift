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
        XCTAssert(hay("Llegó de", 60), "no llegó"); foto("07-llego" + sufijo)
        app.tabBars.buttons["Historial"].tap(); foto("08-historial" + sufijo); app.tabBars.buttons["Ajustes"].tap(); foto("09-ajustes" + sufijo); app.tabBars.buttons["Compartir"].tap()
        let s = app.buttons["Sin app"].firstMatch; if !s.isHittable { app.swipeUp() }; s.tap(); XCTAssert(app.navigationBars["Sin app"].waitForExistence(timeout: 8)); foto("10-sin-app" + sufijo)
        FileManager.default.createFile(atPath: "/tmp/sin-app-abierta", contents: nil); Thread.sleep(forTimeInterval: 14)
    }
}

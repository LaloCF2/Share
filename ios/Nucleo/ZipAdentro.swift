import Foundation

/// Lee lo que trae un zip y arma otro solo con una parte, sin descomprimir nada. Igual a Zip.kt.
enum ZipAdentro {
    struct Entrada { let nombre: Data; let comprimido: Int64, tam: Int64; let metodo: Int, banderas: Int, hora: Int, dia: Int; let crc: UInt32; let en: Int64; var texto: String { String(decoding: nombre, as: UTF8.self) } }

    private static func u(_ b: [UInt8], _ p: Int, _ n: Int) -> UInt64 { var v: UInt64 = 0; for k in 0..<n { v |= UInt64(b[p + k]) << UInt64(8 * k) }; return v }
    private static func lee(_ h: FileHandle, _ en: UInt64, _ k: Int) -> [UInt8] {
        guard k > 0, (try? h.seek(toOffset: en)) != nil else { return [] }
        var r: [UInt8] = []; while r.count < k { guard let d = try? h.read(upToCount: k - r.count), !d.isEmpty else { break }; r.append(contentsOf: d) }; return r
    }

    /// El índice completo, o vacío si no se entiende o es de los de más de 4 GB.
    static func entradas(_ url: URL, tope: Int = 6000) -> [Entrada] {
        guard let h = try? FileHandle(forReadingFrom: url), let t = try? h.seekToEnd() else { return [] }
        defer { try? h.close() }
        let n = Int(min(t, 65_557)); if n < 22 { return [] }
        let cola = lee(h, t - UInt64(n), n); if cola.count < n { return [] }
        var i = n - 22; while i >= 0 && u(cola, i, 4) != 0x06054b50 { i -= 1 }
        if i < 0 { return [] }
        let cuantas = Int(u(cola, i + 10, 2)), largo = Int(min(u(cola, i + 12, 4), 8_000_000)), inicio = u(cola, i + 16, 4)
        if cuantas == 0xFFFF || inicio == 0xFFFFFFFF || cuantas > tope { return [] }
        let b = lee(h, inicio, largo); var r: [Entrada] = [], p = 0
        while p + 46 <= b.count && r.count < cuantas && u(b, p, 4) == 0x02014b50 {
            let a = Int(u(b, p + 28, 2)); if p + 46 + a > b.count { break }
            r.append(Entrada(nombre: Data(b[(p + 46)..<(p + 46 + a)]), comprimido: Int64(u(b, p + 20, 4)), tam: Int64(u(b, p + 24, 4)), metodo: Int(u(b, p + 10, 2)), banderas: Int(u(b, p + 8, 2)), hora: Int(u(b, p + 12, 2)), dia: Int(u(b, p + 14, 2)), crc: UInt32(u(b, p + 16, 4)), en: Int64(u(b, p + 42, 4))))
            p += 46 + a + Int(u(b, p + 30, 2)) + Int(u(b, p + 32, 2))
        }
        return r.count == cuantas ? r : []
    }

    private static func num(_ p: [(UInt64, Int)]) -> Data { var d = Data(); for (v, n) in p { for k in 0..<n { d.append(UInt8(truncatingIfNeeded: v >> UInt64(8 * k))) } }; return d }

    /// Un zip nuevo solo con [quedan]. Los datos se copian como están.
    static func recortar(_ url: URL, _ quedan: [Entrada], en destino: URL) throws {
        let h = try FileHandle(forReadingFrom: url); defer { try? h.close() }
        FileManager.default.createFile(atPath: destino.path, contents: nil)
        let o = try FileHandle(forWritingTo: destino); defer { try? o.close() }
        var van: UInt64 = 0, indice = Data()
        func pon(_ d: Data) throws { try o.write(contentsOf: d); van += UInt64(d.count) }
        for e in quedan {
            let c = lee(h, UInt64(e.en), 30); guard c.count == 30, u(c, 0, 4) == 0x04034b50 else { throw Falla.fuente("El zip está dañado") }
            let ini = van, f = UInt64(e.banderas & ~8), s = UInt64(e.comprimido), crc = UInt64(e.crc), tam = UInt64(e.tam), largo = UInt64(e.nombre.count)
            try pon(num([(0x04034b50, 4), (20, 2), (f, 2), (UInt64(e.metodo), 2), (UInt64(e.hora), 2), (UInt64(e.dia), 2), (crc, 4), (s, 4), (tam, 4), (largo, 2), (0, 2)])); try pon(e.nombre)
            try h.seek(toOffset: UInt64(e.en) + 30 + u(c, 26, 2) + u(c, 28, 2))
            var queda = Int(e.comprimido)
            while queda > 0 { guard let d = try h.read(upToCount: min(queda, 256 * 1024)), !d.isEmpty else { throw Falla.fuente("El zip cambió") }; try pon(d); queda -= d.count }
            indice += num([(0x02014b50, 4), (20, 2), (20, 2), (f, 2), (UInt64(e.metodo), 2), (UInt64(e.hora), 2), (UInt64(e.dia), 2), (crc, 4), (s, 4), (tam, 4), (largo, 2), (0, 2), (0, 2), (0, 2), (0, 2), (0, 4), (ini, 4)]); indice += e.nombre
        }
        let ini = van, c = UInt64(quedan.count)
        try pon(indice); try pon(num([(0x06054b50, 4), (0, 4), (c, 2), (c, 2), (UInt64(indice.count), 4), (ini, 4), (0, 2)]))
    }
}

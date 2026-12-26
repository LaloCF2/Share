import AVFoundation
import ImageIO
import UIKit

enum Miniaturas {
    static func de(_ u: URL, _ clase: String, _ lado: CGFloat) -> UIImage? {
        let a = u.startAccessingSecurityScopedResource(); defer { if a { u.stopAccessingSecurityScopedResource() } }
        if clase == "video" { let g = AVAssetImageGenerator(asset: AVURLAsset(url: u)); g.appliesPreferredTrackTransform = true; g.maximumSize = CGSize(width: lado, height: lado); return (try? g.copyCGImage(at: CMTime(seconds: 0.5, preferredTimescale: 600), actualTime: nil)).map { UIImage(cgImage: $0) } }
        guard clase == "foto", let s = CGImageSourceCreateWithURL(u as CFURL, nil) else { return nil }
        return CGImageSourceCreateThumbnailAtIndex(s, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: lado, kCGImageSourceCreateThumbnailWithTransform: true] as CFDictionary).map { UIImage(cgImage: $0) }
    }
    static func jpeg(_ f: Fuente, _ lado: CGFloat) async -> Data? { guard let u = f.url, f.item.c == "foto" || f.item.c == "video" else { return nil }; return await Task.detached { let r = f.raiz, a = r?.startAccessingSecurityScopedResource() ?? false; defer { if a { r?.stopAccessingSecurityScopedResource() } }; return de(u, f.item.c, lado)?.jpegData(compressionQuality: lado > 500 ? 0.84 : 0.74) }.value }
    static func enTexto(_ f: Fuente?) async -> String? {
        guard let f = f, let u = f.url else { return nil }
        return await Task.detached { de(u, f.item.c, 320)?.jpegData(compressionQuality: 0.7)?.base64EncodedString() }.value.flatMap { $0.count < 60000 ? $0 : nil }
    }
    static func deTexto(_ t: String?) -> UIImage? {
        guard let t = t, let d = Data(base64Encoded: t), let s = CGImageSourceCreateWithData(d as CFData, nil) else { return nil }
        return CGImageSourceCreateThumbnailAtIndex(s, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: 640] as CFDictionary).map { UIImage(cgImage: $0) }
    }
    static func archivo(_ x: String, _ n: Int) -> URL { FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("zas/minis/\(x.filter { $0.isLetter || $0.isNumber })-\(n).jpg") }
    static func guardar(_ u: URL, _ c: String, _ x: String, _ n: Int) async { guard n < 60 else { return }; await Task.detached { try? de(u, c, 300)?.jpegData(compressionQuality: 0.75)?.write(to: archivo(x, n)) }.value }
}

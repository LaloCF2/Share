# Zas

Pasa lo que sea entre Android y iPhone, a quien esté cerca. Fotos, videos, archivos, carpetas, contactos, enlaces, textos, ubicación, redes Wi-Fi y apps.

- **Se encuentran solos** por Wi-Fi y por Bluetooth, con la app abierta en los dos.
- **Con Wi-Fi o sin él.** Si no comparten red, el Android arma una red directa (5 GHz si se puede) y el otro entra.
- **Cifrado de punta a punta**, con un código de 4 números que debe ser igual en los dos. Nada pasa por internet.
- **Si se corta, sigue donde se quedó.**
- **Sin app:** el otro escanea un QR y descarga o manda desde su navegador.

| | Android | iPhone |
|---|---|---|
| Desde | Android 8 | iOS 15 |
| Descarga | *Actions › Compilar APK › Artifacts › Zas-apk* | *Actions › Compilar IPA › Artifacts › Zas-ipa* |
| Desde otras apps | Compartir › Zas | Compartir › Zas |
| Recibir con la app cerrada | Sí | No: iOS duerme las apps que no están en pantalla |

No aparece dentro de AirDrop ni de Quick Share: los dos aparatos usan Zas, o uno de ellos usa **Sin app**.

## Código

- `core/`: el motor en Kotlin, sin nada de Android. `gradle :core:probar` corre sus pruebas.
- `app/`: Android, con Compose.
- `ios/`: iPhone, con SwiftUI. `Nucleo/` es el mismo motor en Swift; lo usan la app y la extensión de compartir. El proyecto se genera con XcodeGen.
- `PROTOCOLO.md`: cómo se hablan. Si cambia en un lado, cambia en el otro.

De [LaloCF](https://www.youtube.com/@lalo_cf).

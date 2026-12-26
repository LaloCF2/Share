# Zas

Pasa lo que sea entre Android y iPhone, a quien esté cerca. Fotos, videos, archivos, carpetas, contactos, enlaces, textos, ubicación, redes Wi-Fi y apps.

- **Se encuentran solos** por Wi-Fi y por Bluetooth, con la app abierta en los dos.
- **Con Wi-Fi o sin él.** Si no comparten red, el Android arma una red directa (5 GHz si se puede) y el otro entra.
- **Cifrado de punta a punta**, con un código de 4 números que debe ser igual en los dos. Nada pasa por internet.
- **Si se corta, sigue donde se quedó.**
- **Usa el Wi-Fi que ya comparten.** Solo si no hay uno en común se conectan directo.
- **Con el Wi-Fi apagado también manda**, por Bluetooth. Es más lento; en cuanto comparten Wi-Fi se cambia solo sin empezar de nuevo.
- **Ubicar:** qué tan cerca está un aparato, hacerlo sonar y dónde lo viste por última vez.
- **Si no está cerca, espera:** se manda solo cuando aparezca.
- **Enlace para alguien lejos:** con QR, de 1 a 7 días, contraseña y límite de descargas. Usa [storage.to](https://storage.to), que no acepta apps ni programas.
- **Álbum entre varios:** todos escanean un QR, suben sus fotos y se llevan las de los demás.
- **Juntar los teléfonos:** pones uno junto al otro y se abre el envío en los dos.
- **A varios de un toque**, y **ver antes de bajar** para quedarte solo con lo que quieras.
- **Chat sin internet**, con notas de voz y archivos, por Wi-Fi o Bluetooth.
- **Carpeta compartida** entre tus aparatos de confianza.
- **Fotos que se borran solas** y una **bandeja con huella o Face ID**.
- **Cambiar de teléfono:** fotos, contactos y carpetas; si se corta, sigue donde iba.
- **Respaldo de fotos a Nimbo.** En Android solo, al llegar a tu Wi-Fi; en iPhone, con Zas abierta.
- **Pasarle Zas a otro Android** con un QR, sin internet.
- **Pausar y seguir**, desde cualquiera de los dos aparatos, y mandar otra vez desde el historial.
- **Pasar lo copiado** a tus aparatos de confianza con un toque.
- **Nimbo** aparece como un aparato más, y los mods de FNF se abren en **FunkVault** (Android).
- **Sin app:** el otro escanea un QR y descarga o manda desde su navegador.

| | Android | iPhone |
|---|---|---|
| Desde | Android 8 | iOS 15 |
| Descarga | *Actions › Compilar APK › Artifacts › Zas-apk* | *Actions › Compilar IPA › Artifacts › Zas-ipa* |
| Desde otras apps | Compartir › Zas | Compartir › Zas |
| Recibir con la app cerrada | Sí | No, pero si sales a la mitad termina de pasar y se ve en la pantalla de bloqueo |

No aparece dentro de AirDrop ni de Quick Share: los dos aparatos usan Zas, o uno de ellos usa **Sin app**.

## Código

- `core/`: el motor en Kotlin, sin nada de Android. `gradle :core:probar` corre sus pruebas.
- `app/`: Android, con Compose.
- `ios/`: iPhone, con SwiftUI. `Nucleo/` es el mismo motor en Swift; lo usan la app y la extensión de compartir. El proyecto se genera con XcodeGen.
- `PROTOCOLO.md`: cómo se hablan. Si cambia en un lado, cambia en el otro.

De [LaloCF](https://www.youtube.com/@lalo_cf).

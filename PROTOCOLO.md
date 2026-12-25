# Cómo se hablan dos Zas

Está escrito dos veces: `core/` (Kotlin) e `ios/Nucleo` (Swift). Deben cambiar juntos.

## Encontrarse
- **Bonjour:** servicio `_zas._tcp`, TXT `i` (id), `n` (nombre), `k` (`android`, `tablet`, `iphone`, `ipad`, `pc`). En iPhone, también por AWDL (iPhone con iPhone sin Wi-Fi).
- **Bluetooth:** servicio `5a617300-9b1e-4c1d-8a53-6c616c6f6366`. El anuncio trae los primeros 6 bytes del id (Android: datos del servicio; iPhone: nombre, en base64url).
  - `…01` ficha (leer): `{i,n,k,p:puerto,a:[ip]}`
  - `…02` buzón (escribir): `{t:"unete",s:red,c:clave,h:ip,p:puerto,k:token,i,n,q:resumen,b:bytes}` o `{t:"pide",i,n,q,b}`
  - `…03` red (leer): `{}` todavía no, `{no:1}` rechazado, `{s,c,h,p}` la red directa
- El id es el principio (8 bytes) del SHA-256 de la llave fija del aparato.

## Sin Wi-Fi en común
- Manda un Android: arma la red, escribe `unete`; el otro entra y le llama con el `token`. Se manda por esa misma conexión.
- Manda un iPhone a un Android: escribe `pide`; el Android arma la red y la deja en `red`.

## Conexión (TCP, puerto 48900 o el que esté libre)
Los primeros 4 bytes deciden: `ZAS1` es la app; `GET`, `HEAD` o `POST` es el navegador del modo sin app.

1. → `ZAS1` + SHA256(eC ‖ sC ‖ nC)
2. ← eS ‖ sS ‖ nS
3. → eC ‖ sC ‖ nC

`e` es una llave P-256 de un solo uso, `s` la fija (65 bytes cada una) y `n` 16 bytes al azar. El que llama se compromete antes de ver las del otro; por eso nadie en medio puede acomodar las suyas para que el código coincida.

- h = SHA256(todo lo anterior, en orden)
- base = HMAC(h, ECDH(eC,eS) ‖ ECDH(sC,eS) ‖ ECDH(eC,sS))
- llaves = HMAC(base, `"zas c>s"` ‖ 1) y HMAC(base, `"zas s>c"` ‖ 1)
- código = primeros 4 bytes de HMAC(base, `"zas pin"` ‖ 1), módulo 10000

Cada registro: largo (4 bytes) + AES-256-GCM(tipo ‖ contenido). El nonce es 4 ceros + contador de 8 bytes por sentido. Tipo `J`: JSON. Tipo `D`: datos, hasta 256 KB.

## Conversación
- Los dos: `{t:"hola",v:2,n,k,tok?}`
- Manda: `{t:"oferta",x:id,items:[{n,s,m,d,c,v?}],mini?}`. Texto, enlace, lugar y wifi viajan en `v`.
- Recibe: `{t:"si",desde:[bytes que ya tiene]}` o `{t:"no",por:"rechazo"|"espacio"}`
- Por cada archivo: `{t:"item",i,desde}`, datos, `{t:"fin",i}`
- Recibe: `{t:"listo"}`. Cualquiera puede decir `{t:"alto"}`.
- **Pausa (v2):** cualquiera manda `{t:"pausa"}` y `{t:"sigue"}`. Mientras dura, el que manda suelta `{t:"late"}` cada 5 segundos para que la conexión siga viva. Solo se usa si el otro dijo `v` 2 o más.
- Si se corta, el que manda vuelve a llamar con el mismo `x` y sigue sin preguntar otra vez.

## Página del navegador
Todo cuelga de `/<clave>/`, que va en el QR y muere al cerrar. `#<id>` al final deja que otra app Zas se conecte; `#album` dice que es para el navegador.

- `lista`: `{de,album?,zip,items:[{…,a:quién lo puso}]}`
- `f/<n>`: el archivo, acepta `Range`. `m/<n>`: miniatura JPEG. `zip`: todo junto, sin comprimir.
- `POST subir?n=&d=&de=` con la cabecera `X-Zas: 1`. `subir?c=texto` para textos.

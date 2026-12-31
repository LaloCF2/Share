# Cómo se hablan dos Zas

Está escrito dos veces: `core/` (Kotlin) e `ios/Nucleo` (Swift). Deben cambiar juntos.

## Encontrarse
- **Bonjour:** servicio `_zas._tcp`, TXT `i` (id), `n` (nombre), `k` (`android`, `tablet`, `iphone`, `ipad`, `pc`). En iPhone, también por AWDL (iPhone con iPhone sin Wi-Fi).
- **Bluetooth:** servicio `5a617300-9b1e-4c1d-8a53-6c616c6f6366`. El anuncio trae los primeros 6 bytes del id (Android: datos del servicio; iPhone: nombre, en base64url).
  - `…01` ficha (leer): `{i,n,k,p:puerto,a:[ip],v:4,w:Wi-Fi encendido,l:PSM del tubo o 0}`
  - `…02` buzón (escribir): `{t:"unete",s:red,c:clave,h:ip,p:puerto,k:token,i,n,q:resumen,b:bytes}` o `{t:"pide",i,n,q,b}`
  - También en el buzón (v4): `{t:"junta",i}`, "se juntaron los teléfonos". El otro solo hace caso si también siente fuerte la señal.
  - `…03` red (leer): `{}` todavía no, `{no:1}` rechazado, `{no:2}` aceptó pero no se pudo por la red (que siga por Bluetooth), `{s,c,h,p}` la red directa
- El id es el principio (8 bytes) del SHA-256 de la llave fija del aparato.

## Por dónde se manda
El que manda prueba en este orden y se queda con el primero que sirva:
1. **El mismo Wi-Fi**, con lo que se sabe del otro. Se insiste cada segundo.
2. Por Bluetooth lee la ficha (la dirección o el puerto pudieron cambiar) y prueba otra vez.
3. **Llamada de regreso (v3):** escribe `{t:"ven",a:[mis ip],p,k:token,i}` en el buzón y el otro le llama con ese `token`.
4. **Tubo de Bluetooth (v3):** canal L2CAP sin emparejar, al PSM `l` de la ficha. Por él va la misma conversación cifrada. Se usa si pesa hasta 1 MB, si alguien tiene apagado el Wi-Fi o si son dos iPhone.
5. **Red directa**, la de abajo. Si no se puede, se regresa al tubo.

Si va por Bluetooth y aparece un Wi-Fi en común, el que manda cuelga y vuelve a llamar por ahí: sigue donde iba. Si se fue por Bluetooth porque alguien tenía el Wi-Fi apagado y ya lo encendieron los dos (y no caen en la misma red), cuelga y pasa a la red directa. En `unete` y `pide` va `x`, el envío que ya iba: así el que recibe no vuelve a preguntar y lo espera hasta 150 segundos.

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

Cada registro: largo (4 bytes) + AES-256-GCM(tipo ‖ contenido). El nonce es 4 ceros + contador de 8 bytes por sentido. Tipo `J`: JSON. Tipo `D`: datos, hasta 256 KB. Tipo `Z` (v5): un `D` apretado con DEFLATE sin cabecera; solo por Bluetooth y solo si ahorra al menos un 10 %.

## Conversación
- Los dos: `{t:"hola",v:5,n,k,p:puerto,tok?}`
- Manda: `{t:"oferta",x:id,items:[{n,s,m,d,c,v?}],mini?}`. Texto, enlace, lugar y wifi viajan en `v`.
- Recibe: `{t:"si",desde:[bytes que ya tiene]}` o `{t:"no",por:"rechazo"|"espacio"}`
- Por cada archivo: `{t:"item",i,desde}`, datos, `{t:"fin",i}`
- Recibe: `{t:"listo"}`. Cualquiera puede decir `{t:"alto"}`.
- **Pausa (v2):** cualquiera manda `{t:"pausa"}` y `{t:"sigue"}`. Mientras dura, el que manda suelta `{t:"late"}` cada 5 segundos para que la conexión siga viva. Solo se usa si el otro dijo `v` 2 o más.
- **Acuse (v3, solo por Bluetooth):** el que recibe dice `{t:"voy",n:bytes}` cada 24 KB. El que manda no se adelanta más de 192 KB.
- **Sonar (v3):** en lugar de la oferta, `{t:"suena"}`. Contesta `{t:"si"}` o `{t:"no"}` (solo suena para aparatos de confianza). Cualquiera lo para con `{t:"calla"}`.
- Si se corta, el que manda vuelve a llamar con el mismo `x` y sigue sin preguntar otra vez. Si el que recibe ya había cancelado ese `x`, contesta `{t:"no",por:"alto"}`.

### Lo de la versión 4
- **La oferta** puede traer `borra` (segundos que se puede ver antes de borrarse), `ch:true` (va en una plática) y `mu` (id de una mudanza). Lo que lleva `borra` nunca se le manda a una versión anterior, no lleva `mini` y no se puede ver antes.
- **Ver antes:** en vez de contestar la oferta, el que recibe puede pedir `{t:"mini",i,l:lado}` (JPEG) o `{t:"trozo",i,a:desde,n:bytes}`. Cada petición recibe **un solo** registro `D`, en el mismo orden, vacío si no se pudo. Después contesta `si` o `no` como siempre.
- **Quedarse con algunas:** en `desde` se pone el tamaño completo de las que no se quieren, así las versiones viejas también se las saltan, y `no:[índices]` dice cuáles fueron.
- **Mudanza:** varias ofertas con el mismo `mu`; aceptada la primera, las demás entran solas. El que recibe recuerda lo que ya tiene de ese aparato y lo da por hecho en `desde`. `{t:"item",i,desde,falta:true}` dice que esa cosa ya no se pudo leer; no lleva datos ni `fin`.
- **Plática:** en lugar de la oferta, `{t:"chat",l:[{x:id,v:texto,d:ms}]}`. Contesta `si` o `no`. Los repetidos se reconocen por `x`. Archivos y notas de voz (`audio/mp4`) van como oferta con `ch`.
- **Carpeta compartida:** en lugar de la oferta, `{t:"carpeta",l:[cosas]}`; contesta `{t:"si",l:[cosas]}` o `{t:"no"}` si no la comparte con ese aparato. Cada cosa es `{id,n,s,d,m,c,de,t,b?}`; `b:true` es una marca de que se quitó para todos. Primero baja el que llamó y luego el otro: `{t:"trae",id,a:desde}` recibe datos hasta completar `s`, o `{t:"falta"}`; termina con `{t:"ya"}`. Los archivos nunca se editan, así que no hay choques: mismo nombre con otro `id` son dos cosas.

### Lo de la versión 5
Nada de esto se le manda a una versión anterior.

- **Ver qué trae un ZIP:** antes de contestar la oferta, `{t:"zip",i}`. Contesta un registro `D` con `{l:[{n,s}]}`, vacío si no se puede.
- **Bajar solo una parte:** en vez de `si`, el que recibe manda `{t:"recorta",l:[{i,q:[renglones que SÍ quiere]}]}`. El que manda arma esos zips y vuelve a mandar la oferta con el mismo `x`. Solo pueden cambiar los zips pedidos, y solo para pesar menos.
- **Lista compartida:** en lugar de la oferta, `{t:"lista",l:[renglones]}`; contesta `{t:"si",l:[renglones]}` o `{t:"no"}` (solo entre aparatos de confianza). En cada renglón gana el cambio más nuevo (`d`, en milisegundos); lo borrado queda marcado un mes.
- **Sesión en vivo:** en lugar de la oferta, `{t:"vivo",q:"sala"|"camara"}`; contesta `si` o `no` y la conexión se queda abierta. `{t:"late"}` cada 5 segundos sin nada que mandar; `{t:"adios"}` cuelga. Los registros `D` son `[clase, quién, datos]`.
  - *Sala* (walkie y grupo): `{t:"dice",de,v}` y `{t:"gente",l:[{n,v}],tu}`. Clase `a`: voz µ-law a 16 kHz. Quien la abre reparte a los demás.
  - *Cámara*: clase `f` es un cuadro JPEG (se contesta `{t:"otro"}` para pedir el siguiente); al disparar, `{t:"foto",s}`, pedazos de clase `F` y `{t:"finfoto"}`.

## Mensajes para alguien que está lejos
Por un buzón público (ntfy.sh), que guarda 12 horas. Hace falta que los dos aparatos se hayan visto una vez, para conocer la llave pública del otro, y que cada uno tenga internet en algún momento.

- secreto = HMAC(`"zas buzon 1"`, ECDH de las llaves fijas)
- buzón de quien recibe: `zas` + los primeros 40 caracteres hex de HMAC(secreto, `"tema "` ‖ su id)
- cada recado: base64 de iv(12) ‖ AES-256-GCM, con llave HMAC(secreto, `"sello"`) y el nombre del buzón como dato autenticado
- `{t:"m",x,v,d,n}` es un mensaje; `{t:"a",x:[ids]}` avisa que llegaron

## Página del navegador
Todo cuelga de `/<clave>/`, que va en el QR y muere al cerrar. `#<id>` al final deja que otra app Zas se conecte; `#album` y `#app` dicen que es para el navegador.

- `lista`: `{de,album?,zip,items:[{…,a:quién lo puso}]}`
- `f/<n>`: el archivo, acepta `Range`. `m/<n>`: miniatura JPEG. `zip`: todo junto, sin comprimir.
- Cuando se está pasando la app: la portada es una página para bajarla y `Zas.apk` es el propio APK instalado (solo Android).
- `POST subir?n=&d=&de=` con la cabecera `X-Zas: 1`. `subir?c=texto` para textos.

"""Recorre el APK de verdad (el firmado) en un Android virtual y lo hace hablar con otro Zas que corre en esta máquina."""
import hashlib, os, re, subprocess, sys, time, urllib.request
import uiautomator2 as u2
API = int(sys.argv[1]); PK = 'com.lalocf.zas'; JAR = 'core/build/libs/zas-compa.jar'; OUT = 'capturas'; os.makedirs(OUT, exist_ok=True)
fallas = []; n = 0
def sh(c, **k): return subprocess.run(c, shell=True, capture_output=True, text=True, **k).stdout.strip()
def adb(c): return sh('adb shell ' + repr(c) if "'" not in c else 'adb shell "' + c.replace('"', '\\"') + '"')
def ver(t, b, x=''):
    print(('bien  ' if b else 'FALLA ') + t + ('' if b else f'  -> {x}'), flush=True)
    if not b: fallas.append(t); foto('FALLA')
def foto(t):
    global n; n += 1; time.sleep(.9); f = f'{OUT}/{n:02d}-{t}.png'; subprocess.run(f'adb exec-out screencap -p > {f}', shell=True)
    from PIL import Image
    try: i = Image.open(f).convert('RGB'); i.thumbnail((1100, 1100)); i.save(f[:-3] + 'jpg', quality=80); os.remove(f)
    except Exception as e: print('captura', e)
def md5(p): return hashlib.md5(open(p, 'rb').read()).hexdigest()

adb('settings put global hide_error_dialogs 1'); sh('adb install -g -r app/build/outputs/apk/release/app-release.apk'); os.makedirs('/tmp/envia', exist_ok=True); os.makedirs('/tmp/recibe', exist_ok=True)
from PIL import Image
im = Image.effect_mandelbrot((1200, 900), (-2.2, -1.2, 1.0, 1.2), 60).convert('L'); Image.merge('RGB', (im.point(lambda v: min(255, v * 2)), im, im.point(lambda v: 255 - v))).save('/tmp/envia/foto.png')
open('/tmp/envia/grande.bin', 'wb').write(os.urandom(80_000_000)); open('/tmp/envia/otro.bin', 'wb').write(os.urandom(3_000_000))
os.environ['ZAS_LLAVE'] = '/tmp/llave'
def otro(): return subprocess.Popen(['java', '-jar', JAR, 'recibir', '/tmp/recibe'], stdout=open('/tmp/compa.txt', 'a'), stderr=subprocess.STDOUT, env={**os.environ, 'ZAS_LLAVE': '/tmp/llave-compu'})
compa = otro(); sh('adb forward tcp:49900 tcp:48900')
def mandar(*a, nombre='Laptop de Ana', llave='/tmp/llave'): sh('adb forward tcp:49900 tcp:48900'); return subprocess.Popen(['java', '-jar', JAR, 'mandar', '127.0.0.1:49900', *a], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, env={**os.environ, 'ZAS_NOMBRE': nombre, 'ZAS_LLAVE': llave})

d = u2.connect(); d.implicitly_wait(12); adb('settings put system font_scale 1.0'); d.app_start(PK)
def toca(t, s=12, parte=False):
    e = d(textContains=t) if parte else d(text=t)
    if e.wait(timeout=s): e.click(); return True
    ver(f'está el botón "{t}"', False); return False
def limpia(): [os.remove('/tmp/recibe/' + f) for f in os.listdir('/tmp/recibe') if os.path.isfile('/tmp/recibe/' + f)]
def baja(t):
    if not d(text=t).exists and d(scrollable=True).exists: d(scrollable=True).scroll.to(text=t)
    toca(t)
ver('abre', d(text='Empezar').wait(timeout=40)); foto('bienvenida'); toca('Empezar'); time.sleep(2)
for t in ('Allow', 'While using the app', 'Permitir'):
    if d(text=t).exists: d(text=t).click(); time.sleep(1)
ver('inicio', d(textContains='¿Qué quieres mandar?').wait(timeout=15)); foto('inicio')
ver('el servicio queda atento', 'Servicio' in adb(f'dumpsys activity services {PK}'))

adb("am start -a android.intent.action.VIEW -d 'zas://conectar?h=10.0.2.2&p=48900'"); ver('aparece el otro aparato', d(text='Compu de prueba').wait(timeout=20)); time.sleep(4); foto('con-aparato')
sh('adb push /tmp/envia/foto.png /sdcard/Pictures/foto.png'); adb('content call --uri content://media --method scan_volume --arg external_primary' if API >= 30 else 'am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/foto.png'); time.sleep(4)
i = re.search(r'_id=(\d+)', adb('content query --uri content://media/external/images/media --projection _id'))
if i:
    q = adb(f'am start -a android.intent.action.SEND -d content://media/external/images/media/{i[1]} -t image/png --eu android.intent.extra.STREAM content://media/external/images/media/{i[1]} --grant-read-uri-permission -n {PK}/.MainActivity')
    if d(textContains='Toca a quién').wait(timeout=12):
        foto('bandeja'); toca('Compu de prueba'); time.sleep(4); f = '/tmp/recibe/foto.png'; ver('manda una foto desde el menú de compartir', os.path.exists(f) and md5(f) == md5('/tmp/envia/foto.png'), sh('tail -3 /tmp/compa.txt')); foto('enviado')
        d(description='Quitar todo').click()
    else:
        print('compartir:', q[-400:]); foto('sin-bandeja'); toca('Fotos'); time.sleep(4); foto('selector'); d(descriptionContains='hoto taken').click(); toca('A(dd|ñadir)' if False else 'Add', parte=True)
        ver('fotos elegidas', d(textContains='Toca a quién').wait(timeout=12)); foto('bandeja'); toca('Compu de prueba'); time.sleep(4); f = [x for x in os.listdir('/tmp/recibe') if x.endswith('.png')]; ver('manda una foto escogida', bool(f) and md5('/tmp/recibe/' + f[0]) == md5('/tmp/envia/foto.png'), f); d(description='Quitar todo').click()
else: print('sin foto en la galería')
toca('App'); time.sleep(2); foto('apps'); d(className='android.widget.EditText').set_text('Zas'); time.sleep(3); d(checkable=True).click(); toca('Agregar 1')
ver('app en la bandeja', d(textContains='Zas.apk').wait(timeout=20)); toca('Compu de prueba'); time.sleep(6); f = '/tmp/recibe/Zas.apk'; ver('manda una app', os.path.exists(f) and md5(f) == md5('app/build/outputs/apk/release/app-release.apk'), sh('ls -la /tmp/recibe; tail -3 /tmp/compa.txt'))
d(description='Quitar todo').click(); toca('Texto'); d(className='android.widget.EditText').set_text('https://lalocf-ports.xubi.org'); time.sleep(2); toca('Agregar'); toca('Compu de prueba'); time.sleep(3); ver('manda un enlace', 'lalocf-ports' in open('/tmp/compa.txt').read()); d(description='Quitar todo').click()

p = mandar('/tmp/envia/foto.png', '/tmp/envia/grande.bin', 'texto:Hola desde la laptop'); ver('pregunta antes de recibir', d(textContains='quiere mandarte algo').wait(timeout=25)); foto('oferta'); toca('Aceptar'); time.sleep(.4); foto('recibiendo')
o, _ = p.communicate(timeout=90); ver('recibe tres cosas', p.returncode == 0, o[-600:]); print('     ', o.strip().splitlines()[-1]); foto('llego')
q = subprocess.run('adb pull /sdcard/Download/Zas/grande.bin /tmp/vuelta.bin', shell=True, capture_output=True, text=True); print('     ', (q.stdout + q.stderr).strip()[-200:]); ver('llegó idéntico', os.path.exists('/tmp/vuelta.bin') and md5('/tmp/vuelta.bin') == md5('/tmp/envia/grande.bin'), adb('ls -laR /sdcard/Download/Zas /sdcard/Pictures/Zas'))
ver('la foto cae en la galería', 'foto' in adb('ls /sdcard/Pictures/Zas' if API >= 29 else 'ls /sdcard/Download/Zas'))
p = mandar('/tmp/envia/otro.bin'); toca('Rechazar', 25); p.communicate(timeout=30); ver('rechaza', p.returncode == 1 and 'otro' not in adb('ls /sdcard/Download/Zas'))
d.press('home'); time.sleep(2); p = mandar('/tmp/envia/otro.bin', nombre='Compu del cuarto'); time.sleep(3); d.open_notification(); time.sleep(1); foto('aviso')
ver('avisa con la app cerrada', d(textMatches='(?i)aceptar').wait(timeout=12)); d(textMatches='(?i)aceptar').click(); p.communicate(timeout=60); ver('acepta desde la notificación', p.returncode == 0 and 'otro.bin' in adb('ls /sdcard/Download/Zas')); d.press('back')
d.app_start(PK); time.sleep(1); toca('Sin app'); time.sleep(2); foto('sin-app')
u = next((x.info['text'] for x in d(textStartsWith='http://')), ''); k = u.rsplit('/', 1)[-1]
try:
    B = f'http://127.0.0.1:49900/{k}/'; ver('la página abre', 'Zas' in urllib.request.urlopen(B, timeout=8).read().decode())
    urllib.request.urlopen(urllib.request.Request(B + 'subir?n=desde%20navegador.txt', b'hola', {'X-Zas': '1'}), timeout=8).read(); time.sleep(1); ver('el navegador sube', 'navegador' in adb('ls /sdcard/Download/Zas'))
except Exception as e: ver('modo sin app', False, f'{u} {e}')
# Red directa: en el emulador puede no haber, así que solo se informa
toca('No compartimos Wi-Fi'); r = d(textContains='Que entre a esta red').wait(timeout=45); print('red directa:', d(textContains='Contraseña ').info['text'].replace('\n', ' ') if r else 'no disponible aquí'); foto('red-directa')
d.press('back'); time.sleep(1); toca('Historial'); time.sleep(1); foto('historial'); toca('Ajustes'); foto('ajustes')
toca('Compartir')
# Enlace de verdad, con el internet del emulador
adb("am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'nota' -n com.lalocf.zas/.MainActivity"); time.sleep(2); d(description='Quitar todo').click(); toca('App'); time.sleep(3); d(className='android.widget.EditText').set_text('Zas'); time.sleep(3); d(checkable=True).click(); toca('Agregar 1'); time.sleep(3); toca('Enlace'); time.sleep(1.5)
ver('el enlace no acepta apps', d(textContains='no acepta apps').wait(timeout=5)); foto('enlace-app'); d.press('back'); d(description='Quitar todo').click()
if i and API >= 30:
    adb(f'am start -a android.intent.action.SEND -d content://media/external/images/media/{i[1]} -t image/png --eu android.intent.extra.STREAM content://media/external/images/media/{i[1]} --grant-read-uri-permission -n {PK}/.MainActivity')
    if d(text='Enlace').wait(timeout=12):
        d(text='Enlace').click(); time.sleep(1.5); toca('5 días'); foto('enlace'); baja('Crear enlace'); ok = d(text='Tu enlace está listo').wait(timeout=60); ver('crea el enlace', ok); foto('enlace-listo')
        if ok: baja('Borrar ahora'); ver('borra el enlace', d(textContains='Enlace borrado').wait(timeout=20))
        # En espera: el otro se va y luego regresa
        compa.kill(); ver('el que se fue desaparece', d(text='Compu de prueba').wait_gone(timeout=60) or d(textContains='No están cerca').wait(timeout=30)); foto('no-esta'); d(text='Compu de prueba').click(); ver('queda en espera', d(textContains='cuando aparezca').wait(timeout=10)); d(description='Quitar todo').click(); foto('en-espera')
        limpia()
        compa = otro(); time.sleep(3); adb("am start -a android.intent.action.VIEW -d 'zas://conectar?h=10.0.2.2&p=48900'"); time.sleep(12); ver('al aparecer se manda solo', any(x.endswith('.png') for x in os.listdir('/tmp/recibe')), sh('tail -3 /tmp/compa.txt'))
        # Desde el menú Compartir, directo a la persona
        k = re.search(r'id=(\w{16})', open('/tmp/compa.txt').read())[1]; limpia()
        ver('sale en el menú Compartir', 'zas-' + k in adb('dumpsys shortcut com.lalocf.zas'))
        adb(f'am start -a android.intent.action.SEND -d content://media/external/images/media/{i[1]} -t image/png --eu android.intent.extra.STREAM content://media/external/images/media/{i[1]} --es android.intent.extra.shortcut.ID zas-{k} --grant-read-uri-permission -n {PK}/.MainActivity'); time.sleep(7); ver('compartir directo a una persona', any(x.endswith('.png') for x in os.listdir('/tmp/recibe')))
# Ubicar y sonar
d(description='Ubicar aparatos').click(); ver('lista para ubicar', d(text='Está cerca').wait(timeout=8)); foto('aparatos'); d(text='Compu de prueba').click(); ver('abre ubicar', d(text='Hacer sonar').wait(timeout=8)); time.sleep(1); foto('ubicar')
d(text='Hacer sonar').click(); ver('hace sonar al otro', d(text='Dejar de sonar').wait(timeout=12) and 'SUENA' in open('/tmp/compa.txt').read()); foto('sonando'); d(text='Dejar de sonar').click(); time.sleep(2); ver('lo calla', 'CALLO' in open('/tmp/compa.txt').read())
toca('Probar la conexión'); ver('prueba la conexión', d(textContains='mismo Wi-Fi').wait(timeout=20)); time.sleep(1); d.swipe_ext('up', .7); foto('probar'); d.press('back'); time.sleep(1)
def sonar(): return subprocess.Popen(['java', '-jar', JAR, 'sonar', '127.0.0.1:49900', '20'], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, env={**os.environ, 'ZAS_NOMBRE': 'Tablet de Leo', 'ZAS_LLAVE': '/tmp/llave-leo'})
p = sonar(); o, _ = p.communicate(timeout=40); ver('sin confianza no suena', 'TIMBRE no' in o, o[-300:])
p = mandar('texto:confía en mí', nombre='Tablet de Leo', llave='/tmp/llave-leo'); d(textContains='Aceptar siempre').wait(timeout=20); d(textContains='Aceptar siempre').click(); toca('Aceptar'); p.communicate(timeout=30)
p = sonar(); ver('suena si es de confianza', d(text='Aquí está').wait(timeout=15)); foto('timbre'); d(text='Aquí está').click(); o, _ = p.communicate(timeout=40); ver('avisa que lo encontraron', 'TIMBRE listo' in o, o[-300:])
# Pausa
open('/tmp/envia/pesado.bin', 'wb').write(os.urandom(1000) * 1_500_000); p = mandar('/tmp/envia/pesado.bin'); d(text='Aceptar').wait(timeout=25); d.jsonrpc.setConfigurator({'waitForIdleTimeout': 50}); toca('Aceptar'); t0 = time.time(); ver('la pregunta se quita al aceptar', d(textContains='quiere mandarte algo').wait_gone(timeout=3))
if d(description='Pausar').wait(timeout=8):
    d(description='Pausar').click(); ok = d(description='Seguir').wait(timeout=5); foto('en-pausa'); time.sleep(3); ver('pausa', ok and p.poll() is None); d(description='Seguir').click()
else: print('pasó tan rápido que no dio tiempo de pausar', p.poll(), round(time.time() - t0, 1)); foto('sin-pausar')
d.jsonrpc.setConfigurator({'waitForIdleTimeout': 10000}); p.communicate(timeout=120); ver('sigue después de la pausa', p.returncode == 0)
# Álbum
toca('Álbum'); d(className='android.widget.EditText').set_text('Fiesta'); time.sleep(2); toca('Abrir el álbum'); time.sleep(2); foto('album'); u = next((x.info['text'] for x in d(textStartsWith='http://')), ''); B = f"http://127.0.0.1:49900/{u.rsplit('/', 1)[-1]}/"
try:
    for q in ('Beto', 'Caro'): urllib.request.urlopen(urllib.request.Request(B + f'subir?n={q}.png&de={q}', open('/tmp/envia/foto.png', 'rb').read(), {'X-Zas': '1', 'Content-Type': 'image/png'}), timeout=20).read()
    time.sleep(1.5); import json, io, zipfile; j = json.loads(urllib.request.urlopen(B + 'lista', timeout=8).read()); ver('álbum: todos ven lo de todos', j['album'] == 'Fiesta' and [x['a'] for x in j['items']] == ['Beto', 'Caro'], j)
    ver('álbum: miniatura', urllib.request.urlopen(B + 'm/0', timeout=8).read()[:2] == b'\xff\xd8'); z = zipfile.ZipFile(io.BytesIO(urllib.request.urlopen(B + 'zip', timeout=20).read())); ver('álbum: zip', z.testzip() is None and len(z.namelist()) == 2); ver('álbum: cuenta', d(textContains='Ya llegaron 2').wait(timeout=8))
except Exception as e: ver('álbum', False, repr(e))
d.press('back'); time.sleep(1); ver('el álbum sigue abierto atrás', d(textContains='Álbum abierto').wait(timeout=8)); foto('album-atras'); d(text='Cerrar').click()
adb('cmd uimode night yes'); toca('Compartir'); foto('oscuro'); toca('Compu de prueba'); time.sleep(1); foto('oscuro-elegir'); d.press('back'); toca('Ajustes'); foto('oscuro-ajustes'); toca('Compartir')
adb('wm size 1600x2560'); adb('wm density 240'); time.sleep(3); adb('settings put system accelerometer_rotation 0'); adb('settings put system user_rotation 1'); time.sleep(3); foto('tablet'); adb('wm size reset'); adb('wm density reset')
r = sh("adb logcat -d -b crash"); ver('sin cierres', PK not in r, r[-1500:]); compa.kill()
print('TODO BIEN' if not fallas else f'{len(fallas)} FALLAS: {fallas}'); sys.exit(bool(fallas))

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
compa = subprocess.Popen(['java', '-jar', JAR, 'recibir', '/tmp/recibe'], stdout=open('/tmp/compa.txt', 'w'), stderr=subprocess.STDOUT); sh('adb forward tcp:49900 tcp:48900')
def mandar(*a, nombre='Laptop de Ana'): return subprocess.Popen(['java', '-jar', JAR, 'mandar', '127.0.0.1:49900', *a], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, env={**os.environ, 'ZAS_NOMBRE': nombre})

d = u2.connect(); d.implicitly_wait(12); adb('settings put system font_scale 1.0'); d.app_start(PK)
def toca(t, s=12, parte=False):
    e = d(textContains=t) if parte else d(text=t)
    if e.wait(timeout=s): e.click(); return True
    ver(f'está el botón "{t}"', False); return False
ver('abre', d(text='Empezar').wait(timeout=40)); foto('bienvenida'); toca('Empezar'); time.sleep(2)
for t in ('Allow', 'While using the app', 'Permitir'):
    if d(text=t).exists: d(text=t).click(); time.sleep(1)
ver('inicio', d(textContains='Buscando aparatos').wait(timeout=15)); foto('inicio')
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
d(description='Quitar todo').click(); toca('Texto'); d(className='android.widget.EditText').set_text('https://lalocf-ports.xubi.org'); toca('Agregar'); toca('Compu de prueba'); time.sleep(3); ver('manda un enlace', 'lalocf-ports' in open('/tmp/compa.txt').read()); d(description='Quitar todo').click()

p = mandar('/tmp/envia/foto.png', '/tmp/envia/grande.bin', 'texto:Hola desde la laptop'); ver('pregunta antes de recibir', d(textContains='quiere mandarte algo').wait(timeout=25)); foto('oferta'); toca('Aceptar'); time.sleep(.4); foto('recibiendo')
o, _ = p.communicate(timeout=90); ver('recibe tres cosas', p.returncode == 0, o[-600:]); print('     ', o.strip().splitlines()[-1]); foto('llego')
sh('adb pull /sdcard/Download/Zas/grande.bin /tmp/vuelta.bin'); ver('llegó idéntico', os.path.exists('/tmp/vuelta.bin') and md5('/tmp/vuelta.bin') == md5('/tmp/envia/grande.bin'), adb('ls -laR /sdcard/Download/Zas /sdcard/Pictures/Zas'))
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
adb('cmd uimode night yes'); toca('Compartir'); foto('oscuro'); toca('Compu de prueba'); time.sleep(1); foto('oscuro-elegir'); d.press('back'); toca('Ajustes'); foto('oscuro-ajustes'); toca('Compartir')
adb('wm size 1600x2560'); adb('wm density 240'); time.sleep(3); adb('settings put system accelerometer_rotation 0'); adb('settings put system user_rotation 1'); time.sleep(3); foto('tablet'); adb('wm size reset'); adb('wm density reset')
r = sh("adb logcat -d -b crash"); ver('sin cierres', PK not in r, r[-1500:]); compa.kill()
print('TODO BIEN' if not fallas else f'{len(fallas)} FALLAS: {fallas}'); sys.exit(bool(fallas))

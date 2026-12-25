"""Dos Android virtuales sin Wi-Fi en común: se deben encontrar por Bluetooth y, si el emulador deja, mandar por la red directa."""
import os, re, subprocess, sys, time
import uiautomator2 as u2
from PIL import Image
os.makedirs('capturas', exist_ok=True); H = os.environ['ANDROID_HOME']; mal = []
def sh(c): return subprocess.run(c, shell=True, capture_output=True, text=True).stdout.strip()
def ver(t, b):
    print(('bien  ' if b else 'FALLA ') + t, flush=True); fotos(t)
    if not b: mal.append(t)
n = 0
def fotos(t):
    global n; n += 1
    for s in S:
        f = f'capturas/{n:02d}-{s[-4:]}.png'; subprocess.run(f'adb -s {s} exec-out screencap -p > {f}', shell=True)
        try: i = Image.open(f).convert('RGB'); i.thumbnail((900, 900)); i.save(f[:-3] + 'jpg', quality=78); os.remove(f)
        except Exception as e: print(e)
print(sh(f'echo no | {H}/cmdline-tools/latest/bin/avdmanager create avd -n dos -k "system-images;android-35;google_apis;x86_64" -d pixel_6 --force')[-200:])
subprocess.Popen(f'{H}/emulator/emulator -avd dos -port 5556 -no-window -gpu swiftshader_indirect -no-snapshot -noaudio -no-boot-anim -memory 2560 > /tmp/dos.txt 2>&1', shell=True)
S = ['emulator-5554', 'emulator-5556']
for _ in range(100):
    if sh('adb -s emulator-5556 shell getprop sys.boot_completed') == '1': break
    time.sleep(4)
time.sleep(15); D = []
for i, s in enumerate(S):
    print(s, sh(f'adb -s {s} install -g -r app/build/outputs/apk/release/app-release.apk')); sh(f'adb -s {s} shell cmd bluetooth_manager enable'); sh(f"adb -s {s} shell settings put global device_name {'Uno Dos'.split()[i]}")
    d = u2.connect(s); D.append(d); d.app_start('com.lalocf.zas'); d(text='Empezar').click(timeout=40)
a, b = D; ver('se encuentran por Bluetooth', a(text='Dos').wait(timeout=60) and b(text='Uno').wait(timeout=60)); print([x.info['text'] for x in a(textMatches='Por Bluetooth|Mismo Wi-Fi')])
if not mal:
    a(text='Texto').click(); a(className='android.widget.EditText').set_text('Hola sin Wi-Fi'); time.sleep(2); a(text='Agregar').click(); time.sleep(1); a(text='Dos').click()
    ver('llega la pregunta por Bluetooth', b(textContains='quiere mandarte algo').wait(timeout=60))
    if b(text='Aceptar').exists:
        b(text='Aceptar').click(); time.sleep(8); fotos('')
        for t in ('CONNECT', 'Connect', 'Conectar'):
            if b(text=t).exists: b(text=t).click(); break
        print('por la red directa:', 'llegó' if b(textContains='Llegó de').wait(timeout=60) else 'el emulador no une las dos redes'); fotos('')
for s in S:
    r = sh(f'adb -s {s} logcat -d -b crash')
    if 'com.lalocf.zas' in r: mal.append('se cerró'); print(r[-2500:])
sh('adb -s emulator-5556 emu kill'); sys.exit(bool(mal))

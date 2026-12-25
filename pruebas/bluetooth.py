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
try:
    for s in S: sh(f'adb -s {s} shell settings put global hide_error_dialogs 1')
    time.sleep(25); D = []
    for i, s in enumerate(S):
        print(s, sh(f'adb -s {s} install -g -r app/build/outputs/apk/release/app-release.apk')); sh(f'adb -s {s} shell cmd bluetooth_manager enable'); sh(f"adb -s {s} shell settings put global device_name {'Uno Dos'.split()[i]}")
        d = u2.connect(s); D.append(d); d.app_start('com.lalocf.zas'); 
        for _ in range(12):
            if d(text='Empezar').exists: d(text='Empezar').click(); break
            for x in ('Wait', 'Close app'):
                if d(text=x).exists: print('Android está lento:', x); d(text=x).click()
            time.sleep(6)
            if d.app_current()['package'] != 'com.lalocf.zas': d.app_start('com.lalocf.zas')
        else: ver('abre en ' + s, False)
    a, b = D
    def manda(t, directo, app=False, espera=75):
        if a(description='Quitar todo').exists: a(description='Quitar todo').click(); time.sleep(1)
        if app: a(text='App').click(); time.sleep(3); a(className='android.widget.EditText').set_text('Zas'); time.sleep(4); a(checkable=True).click(); a(text='Agregar 1').click()
        else: a(text='Texto').click(); a(className='android.widget.EditText').set_text(t); time.sleep(3); a(text='Agregar').click()
        time.sleep(5); a(text='Dos').click()
        if not b(textContains='quiere mandarte algo').wait(timeout=60): ver('llega la pregunta: ' + t, False); return
        ver('llega la pregunta: ' + t, True); b(text='Aceptar').click(); t0 = ult = time.time(); fin = t0 + espera
        while time.time() < fin:
            if b(textContains='Llegó de').exists: ver('llegó: ' + t, True); print('     ', round(time.time() - t0, 1), 's', sh(f"adb -s {S[0]} logcat -d -s Zas | grep -E 'por Bluetooth|mismo Wi-Fi|red directa lista|regreso' | tail -2")); return
            if app and not directo and time.time() - ult > 15: ult = time.time(); x = b(textContains=' de 1').info['text'] if b(textContains=' de 1').exists else '-'; y = a(textContains=' de 1').info['text'] if a(textContains=' de 1').exists else '-'; print('     ', round(ult - t0), 's, manda:', y, '| recibe:', x, flush=True)
            if directo:
                for x in ('CONNECT', 'Connect', 'Conectar'):
                    if b(text=x).exists: fotos('android pregunta'); b(text=x).click(); break
            time.sleep(.5)
        ver('llegó: ' + t, False); [print(q, sh(f'adb -s {q} logcat -d -s Zas | tail -25')) for q in S]
        if app and not directo: a(description='Cancelar').click()
    ver('se encuentran en el mismo Wi-Fi', a(text='Dos').wait(timeout=60) and b(text='Uno').wait(timeout=60)); manda('Hola con Wi-Fi', False)
    for s in S:
        for i in range(6): sh(f'adb -s {s} shell cmd wifi forget-network {i}')
    time.sleep(25); print([sh(f'adb -s {s} shell cmd wifi status')[:160] for s in S])
    # Los dos emuladores tienen la misma dirección, así que a veces creen que comparten red
    print('dicen Por Bluetooth:', a(text='Por Bluetooth').wait(timeout=60), b(text='Por Bluetooth').wait(timeout=30)); ver('se siguen viendo sin Wi-Fi', a(text='Dos').exists and b(text='Uno').exists); manda('Hola sin Wi-Fi', True); ver('lo chico va por Bluetooth', 'por Bluetooth' in sh(f"adb -s {S[0]} logcat -d -s Zas"))
    for s in S: sh(f'adb -s {s} shell svc wifi disable')
    time.sleep(15); print([sh(f'adb -s {s} shell cmd wifi status')[:60] for s in S]); manda('una app con el Wi-Fi apagado', False, app=True, espera=700)
    for s in S:
        w = [x for x in sh(f"adb -s {s} logcat -d -s Zas | grep 'se cort'").splitlines()]; print(s, 'cortes:', len(w))
        if w: h = w[0][6:14]; print('REG', s, w[0]); [print('REG', x[:230]) for x in sh(f"adb -s {s} logcat -d -v time -t '{w[0][:5]} {h}.000' 2>/dev/null | head -0; adb -s {s} logcat -d | grep -iE 'bluetooth|l2c|btsock|bt_|gatt|rootcanal' | awk '$2 <= \"{h}.999\"' | tail -45").splitlines()]
    for s in S: sh(f'adb -s {s} shell svc wifi enable')
    time.sleep(15)
    time.sleep(12); manda('una app por la red directa', True, app=True)
    # Un iPhone que manda sin Wi-Fi en común: su parte la hace una app aparte, con los mismos pasos de Zas.swift
    a.app_stop('com.lalocf.zas'); time.sleep(3); print(sh('adb -s emulator-5554 install -g -r pruebas/finge/build/outputs/apk/debug/finge-debug.apk')); a.app_start('com.lalocf.finge')
    ok = b(textContains='iPhone de mentira quiere').wait(timeout=70); ver('iPhone de mentira: llega la pregunta', ok)
    if ok:
        b(text='Aceptar').click(); fin = time.time() + 100; r = ''
        while time.time() < fin and 'BIEN' not in r and 'FALLA' not in r:
            for x in ('CONNECT', 'Connect'):
                if a(text=x).exists: a(text=x).click()
            time.sleep(1); r = sh('adb -s emulator-5554 logcat -d -s FINGE')
        ver('iPhone de mentira: entra a la red del Android y manda', 'BIEN' in r); print(r[-1500:]); ver('no pregunta dos veces y llega', b(textContains='Llegó de iPhone').wait(timeout=5))
    for s in S:
        r = sh(f'adb -s {s} logcat -d -b crash'); print(s, sh(f"adb -s {s} logcat -d | grep -E ' (Zas|BluetoothGatt|BtGatt.GattService|BtGatt.ContextMap) *:|DIRECT-Zs|p2p.*(fail|error)' | tail -45")[-6000:] if mal else '')
        if 'com.lalocf.zas' in r: mal.append('se cerró'); print(r[-2500:])
except Exception as e: print('se rompió la prueba:', repr(e)[:400]); mal.append('prueba'); fotos('fin')
sh('adb -s emulator-5556 emu kill'); os.system('pkill -9 -f "avd dos"'); sys.exit(bool(mal))

"""Mide qué almacenes temporales públicos sirven para los enlaces de Zas: que dejen bajar desde una página (CORS), por pedazos y rápido."""
import json, os, re, subprocess, sys, time
MB = int(sys.argv[1]) if len(sys.argv) > 1 else 24
open('/tmp/p.bin', 'wb').write(os.urandom(MB << 20)); O = 'https://lalocf2.github.io'; UA = 'Zas/0.2 (+https://github.com/LaloCF2/Share)'
def sh(*a, t=240): 
    r = subprocess.run(a, capture_output=True, text=True, timeout=t); return r.stdout
def curl(*a): return sh('curl', '-sS', '-m', '200', '-A', UA, *a)
def bajar(n, u, *mas):
    h = curl('-D', '-', '-o', '/tmp/b.bin', '-L', '-H', f'Origin: {O}', *mas, '-w', '\nZZ %{http_code} %{size_download} %{speed_download} %{time_total}\n', u)
    print(n, 'BAJAR', u); print('\n'.join('    ' + l for l in h.replace('\r', '').split('\n') if re.match(r'(?i)HTTP/|access-control|content-(type|length|range)|accept-ranges|location|cf-|ZZ|server|expires|set-cookie', l)))
    print('    igual' if open('/tmp/b.bin', 'rb').read() == open('/tmp/p.bin', 'rb').read() else '    DISTINTO ' + repr(open('/tmp/b.bin', 'rb').read()[:120])); r = curl('-D', '-', '-o', '/dev/null', '-L', '-H', f'Origin: {O}', '-r', '0-99', *mas, u); print('    rango:', re.findall(r'HTTP/\S+ \d+', r))
def subir(n, *a):
    t = time.time(); r = curl('-D', '/tmp/h', *a); d = time.time() - t; h = open('/tmp/h').read() if os.path.exists('/tmp/h') else ''; print(f'== {n} SUBIR {d:.1f}s {MB/d:.1f} MB/s', re.findall(r'HTTP/\S+ \d+', h), re.findall(r'(?i)access-control-allow-origin: \S+', h), r[:500].replace('\n', ' ')); return r
def prueba(f):
    try: f()
    except Exception as e: print(f.__name__, 'ERROR', repr(e)[:300])
def litterbox():
    u = subir('litterbox', '-F', 'reqtype=fileupload', '-F', 'time=1h', '-F', 'fileToUpload=@/tmp/p.bin;filename=p.bin', 'https://litterbox.catbox.moe/resources/internals/api.php').strip(); bajar('litterbox', u)
def filebin():
    b = 'zas' + os.urandom(8).hex(); subir('filebin', '-H', 'Content-Type: application/octet-stream', '--data-binary', '@/tmp/p.bin', f'https://filebin.net/{b}/p.bin'); bajar('filebin', f'https://filebin.net/{b}/p.bin'); print('    borrar:', curl('-X', 'DELETE', '-w', '%{http_code}', f'https://filebin.net/{b}')[-60:])
def tempsh():
    u = subir('temp.sh', '-F', 'file=@/tmp/p.bin', 'https://temp.sh/upload').strip(); bajar('temp.sh', u, '-X', 'POST')
def gofile():
    r = json.loads(subir('gofile', '-F', 'file=@/tmp/p.bin', 'https://upload.gofile.io/uploadfile')); print('   ', r)
def buzz():
    r = subir('buzzheavier', '-T', '/tmp/p.bin', 'https://w.buzzheavier.com/p.bin'); print('   ', r[:300])
def tmpfilelink():
    r = json.loads(subir('tmpfile.link', '-F', 'file=@/tmp/p.bin', 'https://tmpfile.link/api/upload')); bajar('tmpfile.link', r.get('downloadLink'))
def x0():
    u = subir('0x0', '-F', 'file=@/tmp/p.bin', '-F', 'expires=2', 'https://0x0.st').strip(); bajar('0x0', u)
def tempfileorg():
    r = json.loads(subir('tempfile.org', '-F', 'files=@/tmp/p.bin', '-F', 'expiryHours=48', 'https://tempfile.org/api/upload/local')); print('   ', r); bajar('tempfile.org', r['files'][0]['url'].rstrip('/') + '/download')
for f in (litterbox, filebin, tempsh, gofile, buzz, tmpfilelink, x0, tempfileorg): prueba(f); print(flush=True)

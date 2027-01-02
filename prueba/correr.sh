python3 prueba/nube.py > nube.txt 2>&1 < /dev/null &
N=$!
sleep 2
python3 -u prueba/probar.py > salida.txt 2>&1
cat salida.txt
pip install --break-system-packages -q pillow >/dev/null 2>&1 || pip install -q pillow
python3 - <<'P'
import glob,io,base64
from PIL import Image
for f in sorted(glob.glob('fotos/*.png')):
    if f[6]=='0': continue
    i=Image.open(f).convert('RGB'); i.thumbnail((430,940)); b=io.BytesIO(); i.save(b,'JPEG',quality=55); d=base64.b64encode(b.getvalue()).decode()
    for k in range(0,len(d),4000): print('FOTO',f[6:-4],d[k:k+4000])
P
kill $N; tail -5 nube.txt; exit 0

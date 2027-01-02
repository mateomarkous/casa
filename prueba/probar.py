import subprocess as sp,time,json,re,urllib.request,os,sys,xml.etree.ElementTree as ET
P='ar.mateo.casa'; R=[]; os.makedirs('fotos',exist_ok=True)
def sh(c,t=60): 
    try: return sp.run(['adb','shell',c],capture_output=True,text=True,timeout=t).stdout
    except sp.TimeoutExpired: return ''
def sim(**k):
    q='&'.join(f'{a.replace("__",":")}={json.dumps(b)}' for a,b in k.items()); return json.load(urllib.request.urlopen('http://127.0.0.1:8099/sim?'+q.replace(' ','%20')))
def ok(n,c,d=''): R.append(bool(c)); print(('BIEN ' if c else 'MAL  ')+n+(f'  [{d}]' if d!='' else ''),flush=True)
def foto(n): open(f'fotos/{n}.png','wb').write(sp.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
def nodos():
    for _ in range(4):
        sh('uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
        try: return [(n.get('text'),list(map(int,re.findall(r'\d+',n.get('bounds'))))) for n in ET.fromstring(x[x.index('<'):]).iter('node') if n.get('text')]
        except Exception: time.sleep(1)
    return []
def hay(t): return [b for a,b in nodos() if t in a]
def tocar(t,i=0,exacto=True):
    for _ in range(3):
        l=[b for a,b in nodos() if (a==t if exacto else t in a)]
        if l and len(l)>i>=-len(l): b=l[i]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); return True
        time.sleep(1)
    print('   no encontré',t,[a for a,_ in nodos()]); return False
def abrir(): sh(f'am start -n {P}/.MainActivity'); time.sleep(4)
def frames(s=6):
    sh(f'dumpsys gfxinfo {P} reset'); time.sleep(s); m=re.search(r'Total frames rendered: (\d+)',sh(f'dumpsys gfxinfo {P}')); return int(m.group(1)) if m else -1
def cpu(t=30):
    f=lambda:sum(map(int,sh(f'cat /proc/$(pidof {P})/stat').split(') ')[1].split()[11:13]))
    a=f(); time.sleep(t); return f()-a
def esperar(f,t):
    e=time.time()+t
    while time.time()<e:
        s=sim()
        if f(s): return s
        time.sleep(1)
    return sim()
def reset(**k):
    sim(larga=False,escenas=True,demora=0,falla=False,gen=int(time.time())%10**6,vac__status='charging',vac__power_go=False,vac__electricity_left=80,vac__mode='smart',limpiar=1,**k)
def prefs(extra=''):
    lay={"root":["vac","f:a","f:b","f:c"],"folders":[{"id":"a","name":"Cargadores","items":["c1#switch_1","c2#switch_1"]},{"id":"b","name":"Luz Enchufes","items":["l1#switch_1","l2#switch_1"]},{"id":"c","name":"Luz Techo","items":["t1#switch_1","t1#switch_2"]}]}
    sch=[dict(id=123,deviceId='vac',deviceName='Aspiradora TT',hour=3,minute=0,days=127,label='Volver a la base',commands=[dict(code='mode',value='chargego')],enabled=True,at=0,temp=False)]
    v=dict(userCode='x',endpoint='http://10.0.2.2:8099',terminal='t',access='acc',refresh='refresh-prueba',uid='u',layout2=json.dumps(lay),schedules=json.dumps(sch))
    from xml.sax.saxutils import escape
    x="<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"+''.join(f'<string name="{k}">{escape(w)}</string>\n' for k,w in v.items())+f'<long name="expire" value="{int(time.time()*1000)+10**10}" />\n</map>\n'
    open('/tmp/casa.xml','w').write(x); sh(f'am force-stop {P}'); sp.run(['adb','push','/tmp/casa.xml','/data/local/tmp/casa.xml'],capture_output=True); sh('chmod 644 /data/local/tmp/casa.xml')
    print(sp.run(['adb','shell',f"cat /data/local/tmp/casa.xml | run-as {P} sh -c 'mkdir -p shared_prefs; cat > shared_prefs/casa.xml; ls -l shared_prefs'"],capture_output=True,text=True))
def instalar(apk):
    sp.run(['adb','uninstall',P],capture_output=True); print(sp.run(['adb','install','-g',apk],capture_output=True,text=True).stdout.strip())
    sh(f'appops set {P} SCHEDULE_EXACT_ALARM allow'); prefs()
def alarmas():
    d=sh('dumpsys alarm'); i=d.find('pending alarms'); return [l.strip() for l in d[i:].split('\n') if re.search(r'(RTC|ELAPSED)(_WAKEUP)? #\d+.*'+P,l)]
sp.run(['adb','root'],capture_output=True); time.sleep(4)
sh('settings put global hide_error_dialogs 1; wm size 1080x2340; wm density 440; settings put system screen_off_timeout 1800000; cmd overlay enable com.android.internal.systemui.navbar.gestural; dumpsys battery unplug; dumpsys battery set level 60; cmd uimode night no'); time.sleep(45); sh('am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS; input keyevent HOME'); time.sleep(5); sp.run(['adb','logcat','-c'])

def bat(l,ac=True): sh(f'dumpsys battery set ac {int(ac)}; dumpsys battery set status {2 if ac else 3}; dumpsys battery set level {l}'); time.sleep(3)
def act(a,t=4): sh(f'am start -n {P}/.ShortcutActivity --es a {a}'); time.sleep(t)
def pc(): return [l for l in alarmas() if 'PC_CHECK' in l] or [l for l in sh('dumpsys alarm').split('\n') if 'PC_CHECK' in l and '*walarm*' in l and False]
def vigila(): return 'ar.mateo.casa.PC_CHECK' in (lambda d:d[d.find('pending alarms'):d.find('pending alarms')+60000])(sh('dumpsys alarm'))
def log(): 
    x=sh(f'run-as {P} cat shared_prefs/casa.xml'); m=re.search(r'name="pc_log">([^<]*)',x); return m.group(1).replace('&#10;','\n').split('\n')[:4] if m else []
def cero(): bat(60,False); reset(); sim(c1__switch_1=True,c2__switch_1=False)
def actualizar(apk): print('  ',sp.run(['adb','install','-r','-g',apk],capture_output=True,text=True).stdout.strip()); time.sleep(12)
def corta(n,t=60,espero=True):
    s=esperar(lambda s:not s['on']['c1'],t); c=not s['on']['c1']; ok(n,c==espero,('cortó' if c else 'NO cortó',log()))

F='-a android.intent.action.VIEW -f 0x10008000'
for nombre,apk in(('v91 actual','vieja.apk'),('corregida','nueva.apk')):
    print('==',nombre)
    cero(); instalar(apk); abrir(); time.sleep(10); sh('input keyevent HOME'); time.sleep(4)
    cero(); act('unchg'); act('sleep'); bat(80); act('chg'); bat(100); act('sleep',0); corta('Llega al 100% y Samsung solo ejecuta "Apagar Casa"',25); time.sleep(8); print('   ',log()[0][:160])
    cero(); act('unchg'); act('sleep'); bat(80); act('chg'); bat(100); sh(f'am start {F} -n {P}/.ShortcutActivity --es a cut; am start {F} -n {P}/.ShortcutActivity --es a sleep'); corta('Las dos acciones casi juntas',25); time.sleep(10)
    perd=0
    for k in range(6):
        cero(); act('chg',2); bat(100); sh(f'am start {F} -n {P}/.ShortcutActivity --es a cut & am start {F} -n {P}/.ShortcutActivity --es a sleep & wait'); time.sleep(5); perd+=sim()['on']['c1']!=[]; time.sleep(4)
    print('   acciones simultáneas: no cortó en 5 s en',perd,'de 6')
    cero(); act('unchg'); act('sleep'); bat(95); act('chg'); bat(100); corta('Sin ninguna rutina al final: de 95 a 100%, el respaldo corta en menos de 95 s',95)
    cero(); act('unchg'); act('sleep'); bat(97); act('chg'); bat(100); corta('Carga normal con la app cerrada',40)
    cero(); act('unchg'); act('sleep'); bat(70); act('chg'); act('sleep',12); s=sim(); ok('"Apagar Casa" al 70% enchufado: no corta',s['on']['c1']==['switch_1'])
    cero(); act('unchg'); act('sleep'); bat(80); act('chg'); bat(85,False); act('unchg'); act('sleep',10); s=sim(); ok('Desenchufar antes del 100%: no toca los enchufes y Casa duerme',s['on']['c1']==['switch_1'] and not vigila())
    cero(); act('unchg'); bat(90); act('chg'); bat(100); act('cut'); sim(c1__switch_1=True); act('sleep',12); s=sim(); ok('Si lo prendés a mano con el celu lleno, no lo vuelve a cortar',s['on']['c1']==['switch_1'])
    cero(); act('unchg'); bat(90); act('chg'); sim(falla=True); bat(100); act('sleep',12); sim(falla=False); corta('Tuya caída justo al 100%: reintenta y corta',75)
    cero(); act('unchg'); act('sleep'); sim(c1__switch_1=False); bat(20,False); act('on_chg',6); s=sim(); ok('Batería baja: prende los cargadores',s['on']['c1']==['switch_1']); bat(60); act('chg'); bat(100); act('sleep',0); corta('...y después corta al 100%',25)
lc=sp.run(['adb','logcat','-d'],capture_output=True,text=True,errors='ignore').stdout; f=[l for l in lc.split('\n') if 'FATAL EXCEPTION' in l or ('ANR in '+P) in l]; ok('Ningún cierre ni cuelgue',not f,f)
print(f'== {sum(R)} de {len(R)} bien')

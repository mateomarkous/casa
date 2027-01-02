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


def suc(): return sim()['vac']['suction']
def suave(**k):
    reset(vac__suction='gentle')
    if k: sim(**k)
    time.sleep(9)
def fuerte(n,t=15,larga=False):
    s=esperar(lambda s:s['vac']['suction']=='fresh' and s['vac']['status']=='smart' and (s['larga'] or not larga),t)
    ok(n,s['vac']['suction']=='fresh' and s['vac']['status']=='smart' and s['larga']==larga,(s['vac']['suction'],s['vac']['status'],s['larga'],[x for x in s['log'] if 'suction' in x]))

def reg(): return [l.split('|',3) for l in sh(f'run-as {P} cat files/registro.txt').split('\n') if l.count('|')>=3]
def dice(n,*t,desde=0):
    time.sleep(2); r=reg()[desde:]; falta=[x for x in t if not any(x in l[3] for l in r)]; ok('Registro: '+n,not falta,('falta',falta,[l[3][:110] for l in r[-14:]]) if falta else '')
def marca(): return len(reg())
def corta(n,t=60):
    s=esperar(lambda s:not s['on']['c1'],t); ok(n,not s['on']['c1'])
cero(); reset(vac__suction='gentle'); instalar('nueva.apk'); abrir(); time.sleep(12)
dice('instalación, apertura y estado inicial','instalada','Abriste Casa','Aspiradora TT está: cargando en la base','Cargador del Cel está: prendido')
m=marca(); suave(); tocar('Prender'); fuerte('Prender: arranca y Max'); time.sleep(9); dice('Prender','prender → Tuya la aceptó','potencia Máx → Tuya la aceptó','está: limpiando',desde=m)
m=marca(); suave(); tocar('Larga'); fuerte('Larga: Max y rearranque',30,True); time.sleep(8); sim(tuya_base=1); time.sleep(22); s=sim(); ok('El rearranque sigue andando',s['vac']['status']=='smart')
dice('Larga con rearranque','Pediste: Limpieza larga','«Iniciar limpieza larga» → Tuya la aceptó','quieta (en espera)',desde=m); print('\n'.join('     '+' '.join(l) for l in reg()[m:]))
m=marca(); tocar('Aspiradora TT'); time.sleep(2); tocar('Volver a la base'); time.sleep(28); s=sim(); ok('Volver a la base: se queda',s['vac']['status']=='charging'); dice('Volver','Tocaste: Volver a la base','«Volver a base» → Tuya la aceptó','volviendo a la base','cargando en la base',desde=m); sh('input keyevent BACK'); time.sleep(2)
m=marca(); sim(falla=True); tocar('Prender'); time.sleep(25); sim(falla=False); time.sleep(25); dice('Tuya caída y vuelta','falló (','No pude actualizar','Volvió la conexión',desde=m); ok('Las fallas quedan marcadas',any(l[2]=='1' for l in reg()[m:])); n=sum('No pude actualizar' in l[3] for l in reg()[m:]); ok('No repite la misma falla',n<=2,n)
suave(); tocar('Me voy'); time.sleep(1); tocar('Me voy',-1); m=marca(); fuerte('Me voy: larga y Max',35,True)
a=marca(); time.sleep(40); b=marca(); ok('App abierta sin cambios: no llena el registro',b-a<=3,b-a)
print('== Pantalla')
def ajustes():
    sh(f'am force-stop {P}'); abrir(); time.sleep(6); foto('0_inicio')
    for d in [n for n in ('Ajustes',) ]:
        sh('uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml'); ns=[n for n in ET.fromstring(x[x.index('<'):]).iter('node') if 'just' in (n.get('content-desc') or '')+(n.get('text') or '')]
        if ns: b=list(map(int,re.findall(r'\d+',ns[0].get('bounds')))); sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}')
        else: sh('input tap 1000 190')
    time.sleep(3)
ajustes(); print('  ',[t for t,_ in nodos()][:12])
for _ in range(5):
    if hay('Registro y diagnóstico'): break
    sh('input swipe 540 1900 540 900 500'); time.sleep(1)
ok('Ajustes tiene la sección',hay('Registro y diagnóstico')); foto('1_plegado'); tocar('Registro y diagnóstico'); time.sleep(2); sh('input swipe 540 1900 540 900 500'); time.sleep(2); foto('2_abierto'); ok('Muestra lo que pasó',hay('Tuya la aceptó') or hay('está:'))
tocar('Aspirad.'); time.sleep(1); foto('3_aspiradora'); tocar('Fallas'); time.sleep(1); foto('4_fallas'); sh('cmd uimode night yes'); time.sleep(4); tocar('Todo'); time.sleep(1); foto('5_oscuro'); sh('cmd uimode night no'); time.sleep(3)
tocar('Enviar diagnóstico'); time.sleep(4); foto('6_enviar'); ok('Enviar abre para compartir',hay('REGISTRO') or hay('Copy') or hay('Enviar diagnóstico') ); sh('input keyevent BACK'); time.sleep(2)
x=sh(f'run-as {P} cat files/registro.txt'); ok('Sin claves en el registro','refresh-prueba' not in x and 'acc' not in re.findall(r'\bacc\b',x) and '10.0.2.2' not in x,[l for l in x.split('\n') if '10.0.2.2' in l][:2])
print('== App cerrada y cargador')
sh('input keyevent HOME'); time.sleep(4); cero(); act('unchg'); act('sleep',8); m=marca(); sim(limpiar=1); time.sleep(90); s=sim(); ok('Dormida: no anota ni usa internet',marca()==m and not s['log'],(marca()-m,s['log'][:3]))
bat(80); act('chg'); bat(100); act('sleep',0); corta('Solo "Apagar Casa": corta',25); time.sleep(5); dice('ese caso','Llegó la acción: Apagar Casa','faltaba cortar','Cargador del Cel: apagar → Tuya la aceptó',desde=m); ok('Y se nota que faltó Apagar cargadores',not any('acción: Apagar cargadores' in l[3] for l in reg()[m:]))
cero(); act('unchg'); act('sleep'); bat(97); act('chg'); bat(100); act('cut',0); corta('Rutina normal: corta',20); act('sleep')
cero(); act('unchg'); act('sleep'); bat(95); act('chg'); bat(100); corta('Respaldo sin rutina',95)
cero(); act('unchg'); act('sleep'); sim(c1__switch_1=False); bat(20,False); act('on_chg',6); ok('Batería baja: prende',sim()['on']['c1']==['switch_1'])
m=marca(); sh(f'am broadcast --include-stopped-packages -n {P}/.AlarmReceiver --el id 123'); time.sleep(10); dice('horario','Horario 03:00',desde=m)
print('== Tamaño'); sh(f"""run-as {P} sh -c 'i=0; while [ $i -lt 2600 ]; do echo "01/01 00:00:00|Equipos|0|relleno de prueba para ver que no crezca sin limite $i"; i=$((i+1)); done >> files/registro.txt'"""); act('unchg',3); act('chg',3); n=marca(); ok('Se recorta solo',n<1000,n)
lc=sp.run(['adb','logcat','-d'],capture_output=True,text=True,errors='ignore').stdout; f=[l for l in lc.split('\n') if 'FATAL EXCEPTION' in l or ('ANR in '+P) in l]; i=lc.find('FATAL EXCEPTION'); ok('Ningún cierre ni cuelgue',not f,f); print(lc[i:i+2500] if i>=0 else '')
print(f'== {sum(R)} de {len(R)} bien')

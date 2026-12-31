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

def suc(): return sim()['vac']['suction']
def suave(**k):
    reset(vac__suction='gentle')
    if k: sim(**k)
    time.sleep(9)
def fuerte(n,t=15,larga=False):
    s=esperar(lambda s:s['vac']['suction']=='fresh' and s['vac']['status']=='smart' and (s['larga'] or not larga),t)
    ok(n,s['vac']['suction']=='fresh' and s['vac']['status']=='smart' and s['larga']==larga,(s['vac']['suction'],s['vac']['status'],s['larga'],[x for x in s['log'] if 'suction' in x]))
reset(vac__suction='gentle'); instalar('nueva.apk'); abrir(); time.sleep(12)
ok('Abrir la app no cambia la potencia',suc()=='gentle')
suave(); tocar('Prender'); fuerte('Prender: arranca y queda en Max')
time.sleep(6); tocar('Aspiradora TT'); time.sleep(2); sh('input swipe 540 1900 540 500 400'); time.sleep(2); ok('La pantalla muestra Potencia',hay('Potencia de succión')); tocar('Suave'); time.sleep(8); ok('Si la bajás a mano mientras limpia, se respeta',suc()=='gentle',suc()); sh('input keyevent BACK'); time.sleep(2)
suave(); tocar('Larga'); fuerte('Larga: queda en Max y con rearranque',30,True)
sim(vac__suction='fresh',tuya_base=1); time.sleep(16); s=sim(); ok('Larga: el rearranque sigue andando',s['vac']['status']=='smart' and s['vac']['suction']=='fresh',s['hist'][-4:])
suave(); tocar('Prender'); time.sleep(5); sim(vac__suction='gentle'); time.sleep(9); tocar('Larga'); fuerte('Larga con la aspiradora ya limpiando: Max',30,True)
suave(vac__status='standby',vac__power_go=True); tocar('Prender'); fuerte('Si estaba trabada: arranca y Max',20)
suave(); tocar('Aspiradora TT'); time.sleep(2); tocar('Prender'); fuerte('Prender desde su pantalla: Max'); sh('input keyevent BACK'); time.sleep(2)
suave(); sim(sinmax=True); tocar('Prender'); s=esperar(lambda s:s['vac']['suction']=='strong',15); ok('Si Tuya rechaza Max: limpia igual, en Fuerte',s['vac']['suction']=='strong' and s['vac']['status']=='smart',s['vac']); ok('Sin cartel de error',not hay('No se pudo')); sim(sinmax=False)
suave(); tocar('Me voy'); time.sleep(1); tocar('Me voy',-1); fuerte('Me voy: larga y Max',35,True)
suave(); tocar('Prender'); time.sleep(1); tocar('Aspiradora TT'); time.sleep(1); tocar('Volver a la base'); time.sleep(20); s=sim(); ok('Prender y enseguida Volver: se queda en la base',s['vac']['status']=='charging',s['hist'][-3:]); sh('input keyevent BACK'); time.sleep(2)
print('== App cerrada')
suave(); sh('input keyevent HOME'); time.sleep(3); sh(f'cmd statusbar add-tile {P}/.MeVoyTile'); time.sleep(3); sh('cmd statusbar expand-settings'); time.sleep(3); sh(f'cmd statusbar click-tile {P}/.MeVoyTile'); fuerte('Me voy desde la cortina: larga y Max',35,True); sh('cmd statusbar collapse')
reset(vac__suction='gentle')
_o=json.dumps
sh(f'am force-stop {P}'); x=sh(f'run-as {P} cat shared_prefs/casa.xml')
x=x.replace('mode','power_go',1) if False else re.sub(r'(&quot;|")code\1: ?\1mode\1, ?\1value\1: ?\1chargego\1',lambda m:m.group(0).replace('mode','power_go').replace(m.group(1)+'chargego'+m.group(1),'true'),x)
x=re.sub(r'(&quot;|")code\1:\1mode\1,\1value\1:\1chargego\1',lambda m:m.group(0).replace('mode','power_go').replace(m.group(1)+'chargego'+m.group(1),'true'),x)
open('/tmp/c2.xml','w').write(x); sp.run(['adb','push','/tmp/c2.xml','/data/local/tmp/c2.xml'],capture_output=True); sh(f"chmod 644 /data/local/tmp/c2.xml; cat /data/local/tmp/c2.xml | run-as {P} sh -c 'cat > shared_prefs/casa.xml'")
print('   horario:',re.findall(r'name="schedules">([^<]*)',x))
sh(f'am broadcast --include-stopped-packages -n {P}/.AlarmReceiver --el id 123'); fuerte('Horario Limpiar con la app cerrada: Max',30)
reset(vac__suction='gentle'); sh(f'am broadcast -n {P}/.ShortcutActivity'); time.sleep(3)
sim(limpiar=1); time.sleep(40); s=sim(); ok('En segundo plano no consulta internet',not s['log'],s['log'][:4])
lc=sp.run(['adb','logcat','-d'],capture_output=True,text=True,errors='ignore').stdout; f=[l for l in lc.split('\n') if 'FATAL EXCEPTION' in l or ('ANR in '+P) in l]; i=lc.find('FATAL EXCEPTION'); ok('Ningún cierre ni cuelgue',not f,f); print(lc[i:i+2500] if i>=0 else '')
print(f'== {sum(R)} de {len(R)} bien')

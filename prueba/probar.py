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
print('== Antes (v88), solo para comparar'); reset(); instalar('vieja.apk'); abrir(); time.sleep(12); foto('0-antes'); time.sleep(20); a=[cpu(),cpu()]; print('   procesador en 30 s con la pantalla quieta (centésimas de segundo):',a)
print('== Versión corregida'); reset(); instalar('nueva.apk'); abrir(); time.sleep(12)
n=nodos(); foto('1-inicio'); t=[x for x,_ in n]
ok('El inicio muestra todo',all(x in t for x in['Toda la casa','Off','On','Aspiradora TT','Prender','Larga','Cargadores','Luz Enchufes','Luz Techo','Me voy']),t)
if not R[0]: print(sp.run(['adb','logcat','-d','-t','400','*:W'],capture_output=True,text=True).stdout[-6000:]); sys.exit('No cargó el inicio')
antes=hay('Me voy'); sh('input swipe 540 1700 540 900 300'); time.sleep(1.5); ok('El inicio no desliza',antes==hay('Me voy'),antes)
time.sleep(20); b=[cpu(),cpu()]; ok('Pantalla quieta: usa menos procesador que antes',sum(b)<sum(a),f'antes {a}, ahora {b}')
print('== Aspiradora'); reset(); time.sleep(9)
tocar('Prender'); s=esperar(lambda s:s['vac']['status']=='smart',10); time.sleep(2); ok('Prender arranca limpieza normal',s['vac']['status']=='smart' and not s['larga']); ok('El botón pasa a Apagar',hay('Apagar')); foto('2-limpiando')
sim(tuya_base=1); time.sleep(20); s=sim(); ok('Normal: corta sola y se queda en la base',s['vac']['status']=='charging',s['hist'][-3:])
time.sleep(9); reset(); tocar('Larga'); time.sleep(1); foto('3-larga'); s=esperar(lambda s:s['larga'],25); ok('Larga activa el rearranque',s['larga'] and s['vac']['status']=='smart')
sh('logcat -c'); sim(tuya_base=1); time.sleep(16); s=sim(); ok('Larga: corta sola y vuelve a salir',s['vac']['status']=='smart',s['hist'][-4:])
ok('La pausa de 5 s no da un aviso falso','se detuvo' not in sh('dumpsys notification --noredact'))
sim(vac__electricity_left=15); sim(tuya_base=1); time.sleep(12); s=sim(); ok('Larga con 15%: se queda cargando y la próxima es normal',s['vac']['status']=='charging' and not s['larga'])
reset(); time.sleep(9); tocar('Larga'); esperar(lambda s:s['larga'],25); time.sleep(8); tocar('Aspiradora TT'); time.sleep(2); foto('4-pantalla-aspiradora'); tocar('Volver a la base'); time.sleep(25); s=sim(); ok('Volver a la base desde Casa: se queda',s['vac']['status']=='charging' and not s['larga'],s['hist'][-3:])
reset(); time.sleep(9); tocar('Limpieza larga'); time.sleep(2); tocar('Volver a la base'); time.sleep(42); s=sim(); ok('Larga y enseguida Volver: igual se queda',s['vac']['status']=='charging' and not s['larga'],s['hist'][-4:]); sh('input keyevent BACK'); time.sleep(2)
reset(); sim(escenas=False); time.sleep(9); tocar('Larga'); time.sleep(6); s=sim(); ok('Si falta la escena, limpia normal',s['vac']['status']=='smart' and not s['larga'])
print('== Toda la casa y Me voy'); reset(c2__switch_1=True,l1__switch_1=True); time.sleep(10)
tocar('Off'); time.sleep(1); foto('5-confirmar'); s=sim(); ok('Off pide confirmación',s['on']['l1']==['switch_1']); tocar('Sí'); time.sleep(1); u=tocar('Deshacer'); time.sleep(7); s=sim(); ok('Deshacer vuelve a como estaba',u and s['on']['l1'] and s['on']['c2'] and not s['on']['l2'],s['on'])
tocar('Off'); time.sleep(1); tocar('Sí'); time.sleep(5); s=sim(); ok('Off apaga todo',not any(s['on'].values()),s['on'])
reset(c2__switch_1=True,l1__switch_1=True); time.sleep(10); tocar('Me voy'); time.sleep(1); foto('6-me-voy'); tocar('Me voy',-1); s=esperar(lambda s:s['larga'],30); ok('Me voy: apaga todo y limpieza larga',s['larga'] and s['vac']['status']=='smart' and not any(s['on'].values()),(s['vac']['status'],s['on']))
reset(l1__switch_1=True); time.sleep(10); tocar('Me voy'); time.sleep(1); tocar('Me voy',-1); time.sleep(1); tocar('Deshacer'); time.sleep(45); s=sim(); ok('Deshacer Me voy: prende lo que estaba y queda en la base',s['on']['l1'] and s['vac']['status']=='charging' and not s['larga'],s['hist'][-4:])
tocar('prendido',0,False); time.sleep(1.5); foto('7-solo-prendido'); ok('Ver solo lo prendido',hay('ver todo')); sh('input keyevent BACK'); time.sleep(1.5); ok('Atrás vuelve a todo',hay('Luz Techo'))
print('== App cerrada'); reset();  time.sleep(3); sh('input keyevent HOME'); time.sleep(12); sim(limpiar=1); z=cpu(60); s=sim(); ok('App en segundo plano: procesador casi en cero',z<=5,z); ok('App en segundo plano: 0 consultas a internet en 60 s',not s['log'],s['log'][:4])
al=alarmas(); ok('Desenchufado: nada que despierte al celu salvo los horarios',sum('WAKEUP' in x for x in al)<=1,al)
ok('Sin candados de batería ni servicios andando',P not in sh('dumpsys power | grep -i "wake_lock"') and 'ServiceRecord' not in sh(f'dumpsys activity services {P}'))
sh(f'am broadcast -n {P}/.AlarmReceiver --el id 123'); time.sleep(16); s=sim(); ok('Horario "Volver a la base" con la app cerrada usa la escena','ESCENA Volver a base' in s['log'],[x for x in s['log'] if 'ESCENA' in x])
sim(l1__switch_1=True); reset(); sh(f'cmd statusbar add-tile {P}/.MeVoyTile'); time.sleep(3); sh('cmd statusbar expand-settings'); time.sleep(3); sh(f'cmd statusbar click-tile {P}/.MeVoyTile'); s=esperar(lambda s:s['larga'],35); sh('cmd statusbar collapse'); ok('Me voy desde la cortina: apaga y larga',s['larga'] and not any(s['on'].values()),(s['larga'],s['on']))
print('== Cargador'); reset(c1__switch_1=True,c2__switch_1=False); sh('dumpsys battery set level 97; dumpsys battery set ac 1; dumpsys battery set status 2'); time.sleep(2); sh(f'am start -n {P}/.ShortcutActivity --es a chg'); time.sleep(25); s=sim(); ok('Cargando al 97%: no corta ni usa internet',s['on']['c1'] and not s['log'],s['log'][:3])
sh('dumpsys battery set level 100'); s=esperar(lambda s:not s['on']['c1'],60); ok('Al 100% corta el cargador con la app cerrada',not s['on']['c1'])
sh('dumpsys battery set ac 0; dumpsys battery set status 3'); sh(f'am start -n {P}/.ShortcutActivity --es a unchg'); time.sleep(3); sh(f'am start -n {P}/.ShortcutActivity --es a sleep'); time.sleep(6); al=[x for x in alarmas()]; ok('Rutina "Apagar Casa": solo queda el horario',len(al)<=1,al)
print('== Internet lento o caído'); reset(); sim(demora=15); abrir(); sim(limpiar=1); time.sleep(60); s=sim(); ok('Con internet lento no junta pedidos',s['max']<=2,s['max'])
sim(demora=0,falla=True); time.sleep(25); foto('8-tuya-caida'); ok('Tuya caída: la app sigue y muestra los equipos',hay('Aspiradora TT')); sim(falla=False); time.sleep(12)
print('== Modo oscuro y ajustes'); sh('cmd uimode night yes'); time.sleep(4); foto('9-oscuro'); sh('input tap 965 195'); time.sleep(2); ok('Ajustes tiene Ordenar el inicio',hay('Ordenar el inicio')); foto('10-ajustes'); tocar('Ordenar el inicio'); time.sleep(2); foto('11-ordenar'); c=frames(3); ok('Ordenar abre y tiembla solo ahí',hay('Listo') and c>60,c); tocar('Listo'); time.sleep(2)
print('== Toques al azar'); sh(f'monkey -p {P} --pct-syskeys 0 --throttle 60 -s 7 2500',300); time.sleep(3)
lc=sp.run(['adb','logcat','-d'],capture_output=True,text=True,errors='ignore').stdout; f=[l for l in lc.split('\n') if 'FATAL EXCEPTION' in l or ('ANR in '+P) in l]; i=lc.find('FATAL EXCEPTION'); ok('Ningún cierre ni cuelgue',not f,f); print(lc[i:i+2500] if i>=0 else '')
print(f'== {sum(R)} de {len(R)} bien')

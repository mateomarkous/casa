"""Nube de Tuya de mentira: mismo cifrado que usa Casa, con una aspiradora y las 4 piezas de Tuya simuladas."""
import json,time,threading,hashlib,hmac,base64,os,re
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from urllib.parse import urlparse,parse_qs
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
RT='refresh-prueba'; L=threading.RLock()
B=lambda c:{'code':c,'type':'Boolean','values':'{}'}
def plug(i,n,on): return dict(id=i,name=n,category='cz',product_name='Enchufe',online=True,st={'switch_1':on,'countdown_1':0},fn=[B('switch_1'),{'code':'countdown_1','type':'Integer','values':'{"min":0,"max":86400,"scale":0,"step":1,"unit":"s"}'}])
MODES='{"range":["standby","smart","wall_follow","spiral","chargego","random"]}'
D={d['id']:d for d in [
 dict(id='vac',name='Aspiradora TT',category='sd',product_name='AWH',online=True,st={'power_go':False,'mode':'smart','status':'charging','electricity_left':80,'clean_time':0,'clean_area':0,'suction':'normal','cistern':'middle','fault':0},
  fn=[B('power_go'),{'code':'mode','type':'Enum','values':MODES},{'code':'suction','type':'Enum','values':'{"range":["gentle","normal","strong"]}'},{'code':'cistern','type':'Enum','values':'{"range":["low","middle","high"]}'},B('seek'),{'code':'direction_control','type':'Enum','values':'{"range":["forward","backward","turn_left","turn_right","stop"]}'}]),
 plug('c1','Cargador del Cel',False),plug('c2','Cargador Living',True),plug('l1','Lampara Living',False),plug('l2','LED Cocina',False),
 dict(id='t1',name='Living TT',category='tdq',product_name='Llave',online=True,st={'switch_1':False,'switch_2':False},fn=[B('switch_1'),B('switch_2')])]}
S=dict(larga=False,terminar=True,escenas=True,demora=0,falla=False,gen=0,vivos=0,max=0,sinmax=False); LOG=[]; HIST=[]
V=D['vac']['st']
def est(x):
    V['status']=x; HIST.append((round(time.time(),1),x))
    if x=='charging':
        V['power_go']=False
        if S['terminar']: S['larga']=False
def later(s,f):
    g=S['gen']
    def r():
        time.sleep(s)
        with L:
            if S['gen']==g: f()
    threading.Thread(target=r,daemon=True).start()
def a_base():
    S['gen']+=1; est('goto_charge')
    if S['larga'] and V['electricity_left']>15:
        LOG.append('TUYA rearranque')
        def off():
            V['power_go']=False; est('standby'); later(5,on)
        later(1,off)
    else: later(8,lambda:est('charging'))
def on():
    if V['power_go'] and V['status'] in('standby','sleep'): return   # trabada
    if V['status']=='smart': return
    S['gen']+=1; V['power_go']=True
    if V['mode'] in('chargego','standby'): V['mode']='smart'
    est('smart')
def cmd(i,c,v):
    st=D[i]['st']; st[c]=v
    if i!='vac': return
    if c=='power_go':
        if v: V['power_go']=V['status']=='smart'; on()
        else: S['gen']+=1; V['power_go']=False; est('standby')
    if c=='mode' and v=='chargego': a_base()
SC=[('s1','Volver a base'),('s2','Iniciar limpieza larga'),('s3','Otra cosa')]
def scene(s):
    LOG.append('ESCENA '+dict(SC)[s])
    if s=='s1':
        S['larga']=False; threading.Timer(2,lambda:cmd('vac','mode','chargego')).start()
    if s=='s2':
        cmd('vac','power_go',True)
        def act(): S['larga']=True
        threading.Timer(10,act).start()
def dev(d): return dict(id=d['id'],name=d['name'],category=d['category'],product_name=d['product_name'],online=d['online'],status=[{'code':k,'value':v} for k,v in d['st'].items()])
class H(BaseHTTPRequestHandler):
    def log_message(s,*a):pass
    def out(s,o):
        b=json.dumps(o).encode(); s.send_response(200); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b)
    def go(s):
        u=urlparse(s.path); n=int(s.headers.get('Content-Length') or 0); body=s.rfile.read(n)
        if u.path=='/sim':
            q={k:v[0] for k,v in parse_qs(u.query).items()}
            with L:
                for k,v in q.items():
                    if k=='tuya_base': a_base()
                    elif k=='limpiar': LOG.clear(); HIST.clear(); S['max']=0
                    elif k in S: S[k]=json.loads(v)
                    elif ':' in k: i,c=k.split(':'); D[i]['st'][c]=json.loads(v)
                return s.out(dict(S,log=list(LOG),hist=list(HIST),vac=dict(V),on={i:[k for k,v in d['st'].items() if v is True] for i,d in D.items() if i!='vac'}))
        with L: S['vivos']+=1; S['max']=max(S['max'],S['vivos'])
        try:
            if S['demora']: time.sleep(S['demora'])
            if S['falla']: s.send_response(500); s.end_headers(); return
            rid=s.headers['X-requestId']; hk=hashlib.md5((rid+RT).encode()).hexdigest(); sec=hmac.new(rid.encode(),hk.encode(),hashlib.sha256).hexdigest()[:16].encode()
            def dec(x): return json.loads(AESGCM(sec).decrypt(base64.b64decode(x[:16]),base64.b64decode(x[16:]),None))
            q=parse_qs(u.query); P=dec(q['encdata'][0]) if 'encdata' in q else {}
            if body: P=dec(json.loads(body)['encdata'])
            p=u.path
            with L:
                LOG.append(s.command+' '+p+((' '+json.dumps(P['commands'])) if 'commands' in P else ''))
                if p.endswith('/users/homes'): r=[dict(ownerId='h1',name='Mi hogar')]
                elif p.endswith('/home/devices'): r=[dev(d) for d in D.values()]
                elif p.endswith('/devices/detail'): r=[dev(D[i]) for i in P['devIds'].split(',') if i in D]
                elif p.endswith('/specifications'): d=D[p.split('/')[-2]]; r=dict(functions=d['fn'],status=d['fn'])
                elif p.endswith('/room'): r=dict(name='Living')
                elif p.endswith('/home/scenes'): r=[dict(scene_id=a,name=b,enabled=True) for a,b in SC if S['escenas'] or a=='s3']
                elif p.endswith('/ha/trigger'): scene(P['sceneId']); r=True
                elif p.endswith('/commands'):
                    if any(c['value']=='fresh' for c in P['commands']): return s.out(dict(success=False,code='2008',msg='command or value not support',t=int(time.time()*1000)))
                    for c in P['commands']: cmd(p.split('/')[-2],c['code'],c['value'])
                    r=True
                elif p.endswith('/shadow/properties/issue'):
                    if S['sinmax']: return s.out(dict(success=False,code='2008',msg='no',t=int(time.time()*1000)))
                    LOG.append('PROPIEDAD '+P['properties'])
                    for c,v in json.loads(P['properties']).items(): cmd(p.split('/')[-4],c,v)
                    r=True
                else: return s.out(dict(success=False,code='404',msg='no '+p,t=int(time.time()*1000)))
            nn=os.urandom(12); e=base64.b64encode(nn+AESGCM(sec).encrypt(nn,json.dumps(r).encode(),None)).decode()
            s.out(dict(success=True,result=e,t=int(time.time()*1000)))
        except BrokenPipeError: pass
        finally:
            with L: S['vivos']-=1
    do_GET=do_POST=go
if __name__=='__main__': ThreadingHTTPServer(('0.0.0.0',8099),H).serve_forever()

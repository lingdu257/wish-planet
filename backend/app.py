"""Wish Planet RC16: single-pair local core. No media collection endpoints."""
import hashlib, hmac, json, os, secrets, sqlite3
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from pathlib import Path
from uuid import uuid4
from fastapi import FastAPI, Depends, Header, HTTPException, Response
from pydantic import BaseModel, Field, model_validator
from . import fees, game, progress, messages, sessions, spin, accounts, wheel_choices, growth

RULES=json.loads(Path(__file__).with_name('rules.json').read_text())
PRIZES={p['id']:p for p in RULES['prizes']}
LIMITS=RULES['limits']
if any(type(p['points']) is not int or not 0<p['points']<=2880 for p in PRIZES.values()):
    raise ValueError('reward price exceeds 288 yuan limit')
TZ=timezone(timedelta(hours=8))

def fail(code,msg): raise HTTPException(code,msg)
def now(): return datetime.now(TZ)
def periods():
    d=now().date(); return str(d),str(d-timedelta(days=d.weekday()))
def digest(s): return hashlib.sha256(s.encode()).hexdigest()

def create_app(db_path, admin_token, player_token, initial_budget=0, allow_legacy=True):
    if min(len(admin_token),len(player_token))<32 or hmac.compare_digest(admin_token,player_token):
        raise ValueError('distinct tokens of at least 32 characters required')
    app=FastAPI(title='Wish Planet RC16',version='0.16.0',docs_url=None,redoc_url=None,openapi_url=None)
    @contextmanager
    def tx():
        c=sqlite3.connect(db_path,timeout=10,isolation_level=None)
        c.row_factory=sqlite3.Row
        try:
            c.execute('PRAGMA foreign_keys=ON'); c.execute('BEGIN IMMEDIATE')
            yield c
            c.commit()
        except BaseException:
            c.rollback(); raise
        finally: c.close()
    c=sqlite3.connect(db_path)
    c.executescript('''PRAGMA journal_mode=WAL;
    CREATE TABLE IF NOT EXISTS wallet(id INTEGER PRIMARY KEY CHECK(id=1), battle INTEGER NOT NULL CHECK(battle>=0), promo INTEGER NOT NULL CHECK(promo>=0), heart INTEGER NOT NULL CHECK(heart>=0), budget INTEGER NOT NULL CHECK(budget>=0), misses INTEGER NOT NULL CHECK(misses BETWEEN 0 AND 6));
    CREATE TABLE IF NOT EXISTS budget_ledger(id TEXT PRIMARY KEY, day TEXT NOT NULL, week TEXT NOT NULL, kind TEXT NOT NULL, amount INTEGER NOT NULL, ref TEXT NOT NULL, created TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS operations(role TEXT,key TEXT,fingerprint TEXT,response TEXT,PRIMARY KEY(role,key));
    CREATE TABLE IF NOT EXISTS admin_audit(id TEXT PRIMARY KEY,action TEXT NOT NULL,target TEXT NOT NULL,request TEXT NOT NULL,result TEXT NOT NULL,created TEXT NOT NULL);
    CREATE TRIGGER IF NOT EXISTS admin_audit_immutable_update BEFORE UPDATE ON admin_audit BEGIN SELECT RAISE(ABORT,'admin audit is append-only'); END;
    CREATE TRIGGER IF NOT EXISTS admin_audit_immutable_delete BEFORE DELETE ON admin_audit BEGIN SELECT RAISE(ABORT,'admin audit is append-only'); END;
    CREATE TABLE IF NOT EXISTS ledger(id TEXT PRIMARY KEY,day TEXT,week TEXT,kind TEXT,battle INTEGER,promo INTEGER,heart INTEGER,rule TEXT,ref TEXT);
    CREATE TABLE IF NOT EXISTS matches(id TEXT PRIMARY KEY, day TEXT, week TEXT,earned INTEGER NOT NULL,detail TEXT);
    CREATE TABLE IF NOT EXISTS draws(id TEXT PRIMARY KEY,day TEXT,week TEXT,kind TEXT,prize TEXT,selection TEXT,state TEXT,rule TEXT);
    CREATE TABLE IF NOT EXISTS exchange_discounts(order_id TEXT PRIMARY KEY REFERENCES orders(id), card_id TEXT NOT NULL, discount INTEGER NOT NULL CHECK(discount>0));
    CREATE UNIQUE INDEX IF NOT EXISTS one_daily ON draws(day) WHERE kind='free';
    CREATE TABLE IF NOT EXISTS orders(id TEXT PRIMARY KEY,prize TEXT,points INTEGER,source TEXT,state TEXT,draw_id TEXT UNIQUE REFERENCES draws(id),created TEXT);
    ''')
    c.executescript(fees.SCHEMA)
    c.executescript(game.SCHEMA)
    c.executescript(progress.SCHEMA)
    c.executescript(messages.SCHEMA)
    c.executescript(sessions.SCHEMA)
    c.executescript(accounts.SCHEMA)
    c.executescript(spin.SCHEMA)
    c.executescript(wheel_choices.SCHEMA)
    c.executescript(growth.SCHEMA)
    created=c.execute('INSERT OR IGNORE INTO wallet VALUES(1,0,50,0,?,0)',(initial_budget,)).rowcount
    if created:
        d,w=periods(); c.execute('INSERT INTO ledger VALUES(?,?,?,?,?,?,?,?,?)',(uuid4().hex,d,w,'welcome',0,50,0,RULES['version'],'initial-welcome'))
    if c.execute('SELECT COUNT(*) FROM budget_ledger').fetchone()[0]==0:
        d,w=periods(); opening=c.execute('SELECT budget FROM wallet WHERE id=1').fetchone()[0]
        kind='initial_funding' if created else 'migration_opening_balance'
        c.execute('INSERT INTO budget_ledger VALUES(?,?,?,?,?,?,?)',(uuid4().hex,d,w,kind,opening,'opening-balance',now().isoformat()))
    c.commit(); c.close()
    hashes={r:digest(t) for r,t in [('admin',admin_token),('player',player_token)]}
    def audit_safe(value):
        blocked={'authorization','token','access_token','refresh_token','secret','password','device','device_hash','device_token','payment_ref','phone','question','detail'}
        if isinstance(value,dict):
            return {str(k)[:64]:audit_safe(v) for k,v in value.items()
                    if str(k).lower() not in blocked and not any(word in str(k).lower() for word in ('password','token','secret','credential'))}
        if isinstance(value,(list,tuple)):
            return [audit_safe(v) for v in value[:20]]
        if isinstance(value,str): return value[:160]
        if value is None or type(value) in (int,float,bool): return value
        return str(value)[:160]
    def audit(c,action,target,request,result):
        action=str(action)[:64]
        target=str(target)[:128]
        if action=='account_activate' and len(target)>=7:
            target=target[:3]+'****'+target[-4:]
        safe_request=audit_safe(request)
        if action=='truth_preset':
            safe_request={'question_configured':request.get('question') is not None}
        c.execute('INSERT INTO admin_audit VALUES(?,?,?,?,?,?)',
                  (uuid4().hex,action,target,json.dumps(safe_request,ensure_ascii=False),
                   json.dumps(audit_safe(result),ensure_ascii=False),now().isoformat()))
    auth=sessions.register(app,tx,fail,now,hashes,allow_legacy,audit)
    def permit(role,expected):
        if role!=expected: fail(403,'role not permitted')
    def wallet(c): return dict(c.execute('SELECT battle,promo,heart,budget,misses FROM wallet WHERE id=1').fetchone())
    def public_wallet(c):
        w=wallet(c); return {k:w[k] for k in ('battle','promo','heart')}
    def change(c,kind,ref,battle=0,promo=0,heart=0):
        d,w=periods(); c.execute('UPDATE wallet SET battle=battle+?,promo=promo+?,heart=heart+? WHERE id=1',(battle,promo,heart))
        c.execute('INSERT INTO ledger VALUES(?,?,?,?,?,?,?,?,?)',(uuid4().hex,d,w,kind,battle,promo,heart,RULES['version'],ref))
    def budget_change(c,kind,ref,amount):
        if type(amount) is not int: fail(422,'budget amount must be an integer')
        if amount==0: return wallet(c)['budget']
        if amount<0 and wallet(c)['budget'] < -amount: fail(409,'reward funding insufficient; budget change rejected')
        d,w=periods()
        c.execute('UPDATE wallet SET budget=budget+? WHERE id=1',(amount,))
        c.execute('INSERT INTO budget_ledger VALUES(?,?,?,?,?,?,?)',(uuid4().hex,d,w,kind,amount,ref,now().isoformat()))
        return wallet(c)['budget']
    def gross(c,day,week):
        # gross receipts never reset on expenditure; match + free comfort count
        rows=c.execute("SELECT COALESCE(SUM(CASE WHEN day=? THEN battle+promo ELSE 0 END),0),COALESCE(SUM(battle+promo),0) FROM ledger WHERE week=? AND kind IN ('match','comfort','achievement')",(day,week)).fetchone()
        return tuple(rows)
    def cap(c,n,per_match=False):
        d,w=periods(); gd,gw=gross(c,d,w)
        return max(0,min(n,80-gd,400-gw,30 if per_match else n))
    def once(role,key,body,fn):
        if not (8<=len(key)<=128): fail(400,'valid Idempotency-Key required')
        fp=digest(json.dumps(body,sort_keys=True,ensure_ascii=False))
        with tx() as c:
            old=c.execute('SELECT fingerprint,response FROM operations WHERE role=? AND key=?',(role,key)).fetchone()
            if old:
                if not hmac.compare_digest(fp,old['fingerprint']): fail(409,'idempotency key reused with different input')
                return json.loads(old['response'])
            result=fn(c)
            if role=='admin':
                target=body.get('phone') or body.get('match_id') or body.get('order_id') or body.get('id') or body.get('kind') or ''
                audit(c,body.get('op','admin_action'),target,body,result)
            c.execute('INSERT INTO operations VALUES(?,?,?,?)',(role,key,fp,json.dumps(result,ensure_ascii=False)))
            messages.emit(c,role,body,result,now)
            return result
    @app.get('/admin/audit')
    def admin_audit(response:Response,limit:int=50,before:int|None=None,role=Depends(auth)):
        permit(role,'admin')
        response.headers['Cache-Control']='no-store'
        if not 1<=limit<=100 or (before is not None and before<1): fail(422,'invalid audit cursor')
        with tx() as c:
            if before is None:
                rows=c.execute('SELECT rowid AS cursor,* FROM admin_audit ORDER BY rowid DESC LIMIT ?',(limit,)).fetchall()
            else:
                rows=c.execute('SELECT rowid AS cursor,* FROM admin_audit WHERE rowid<? ORDER BY rowid DESC LIMIT ?',(before,limit)).fetchall()
            out=[]
            for row in rows:
                item=dict(row)
                item['request']=json.loads(item['request'])
                item['result']=json.loads(item['result'])
                out.append(item)
            return {'events':out,'next_cursor':out[-1]['cursor'] if len(out)==limit else None}
    def reserve(c,amount,kind,ref):
        if amount<0: fail(500,'invalid negative budget reservation')
        if wallet(c)['budget']<amount: fail(409,'reward funding insufficient; draw or exchange paused')
        budget_change(c,kind,ref,-amount)
    def order(c,p,source,draw_id=None):
        ident=uuid4().hex
        c.execute('INSERT INTO orders VALUES(?,?,?,?,?,?,?)',(ident,p['id'],p['points'],source,'pending',draw_id,now().isoformat()))
        return ident
    def select_prize(selection,kind):
        n=secrets.randbelow(1_000_000); field=kind+'_ppm'
        for p in selection:
            n-=p[field]
            if n<0: return p
        return None
    class Match(BaseModel):
        match_id:str=Field(min_length=8,max_length=128)
        kills:int=Field(ge=0,le=100)
        rank:int=Field(ge=1,le=100)
        boss_alive:bool=False
        boss_zero:bool=False
        rescues:int=Field(default=0,ge=0,le=2)
        revenge:int=Field(default=0,ge=0,le=2)
        task:int=Field(default=0,ge=0,le=5)
        teamwork:bool=False
        grenades:int=Field(default=0,ge=0,le=100)
        squad_wipes:int=Field(default=0,ge=0,le=25)
        social_completed:bool=False
        @model_validator(mode='after')
        def valid(self):
            if self.boss_zero and not self.boss_alive: raise ValueError('boss_zero requires boss_alive')
            if self.grenades+4*self.squad_wipes>self.kills: raise ValueError('overlapping or impossible kill bonuses')
            if self.task==1: raise ValueError('task is 0 or 2–5')
            return self
    class Choice(BaseModel):
        prize_ids:list[str]=Field(min_length=1,max_length=8)
        @model_validator(mode='after')
        def valid(self):
            if len(set(self.prize_ids))!=len(self.prize_ids) or any(i not in PRIZES for i in self.prize_ids): raise ValueError('unique known prize IDs required')
            return self
    class Prize(BaseModel):
        prize_id:str
        use_heart:bool=False
        expected_price:int|None=Field(default=None,ge=0,strict=True)
        expected_heart:int|None=Field(default=None,ge=0,strict=True)
        discount_card_id:str|None=Field(default=None,min_length=1,max_length=128)
    class Resolution(BaseModel): accept:bool
    class Funding(BaseModel): points:int=Field(gt=0,le=1000000)
    allocate_principal=fees.register(app,auth,permit,tx,once,wallet,public_wallet,change,fail,periods,now)
    game_match=game.register(app,RULES,auth,permit,tx,once,wallet,public_wallet,change,fail,periods,now,cap)
    progress.register(app,PRIZES,auth,permit,tx,once,wallet,change,fail,cap)
    messages.register(app,auth,tx,once,fail)
    spin.register(app,auth,permit,tx,once,fail,change,periods)
    wheel_choices.register(app,RULES,auth,permit,tx,once,fail)
    growth.register(app,auth,tx)
    @app.get('/health')
    def health(): return {'status':'ok','version':'0.16.0'}
    @app.get('/rules')
    def rules(role=Depends(auth)): return RULES
    @app.get('/wallet')
    def get_wallet(role=Depends(auth)):
        with tx() as c: return wallet(c) if role=='admin' else public_wallet(c)
    @app.get('/ledger')
    def get_ledger(role=Depends(auth)):
        with tx() as c: return [dict(r) for r in c.execute('SELECT * FROM ledger ORDER BY rowid DESC LIMIT 200')]
    @app.get('/admin/budget-ledger')
    def get_budget_ledger(role=Depends(auth)):
        permit(role,'admin')
        with tx() as c: return [dict(r) for r in c.execute('SELECT * FROM budget_ledger ORDER BY rowid DESC LIMIT 200')]
    @app.post('/admin/fund')
    def fund(body:Funding,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'admin')
        def f(c):
            budget_change(c,'fund',key,body.points); return {'budget':wallet(c)['budget']}
        return once(role,key,{'op':'fund',**body.model_dump()},f)
    @app.post('/admin/matches')
    def settle(body:Match,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'admin')
        def f(c):
            if c.execute('SELECT 1 FROM matches WHERE id=?',(body.match_id,)).fetchone(): fail(409,'match already settled')
            d,w=periods(); k=body.kills;r=body.rank
            rank=5 if r==1 else 3 if r<=3 else 2 if r<=5 else 1 if r<=10 else 0
            milestone=6 if k>=20 else 4 if k>=15 else 2 if k>=10 else 0
            score=k+rank+milestone+2*int(r==1 and body.boss_alive)+2*int(r==1 and body.boss_alive and body.boss_zero)+2*(body.rescues+body.revenge)+body.task+2*int(body.teamwork)
            score+=body.grenades+3*body.squad_wipes
            bonus,details=game_match(c,body,score)
            score+=bonus
            gain=cap(c,score,True)
            c.execute('INSERT INTO matches VALUES(?,?,?,?,?)',(body.match_id,d,w,gain,body.model_dump_json()))
            change(c,'match',body.match_id,battle=gain)
            spin.allocate(c,body.match_id)
            spin.release_due(c,change,periods)
            return {'earned':gain,'raw':score,'wallet':public_wallet(c),'game':details}
        return once(role,key,{'op':'match',**body.model_dump()},f)
    @app.post('/shop/exchange')
    def exchange(body:Prize,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        if body.prize_id not in PRIZES: fail(404,'unknown prize')
        p=PRIZES[body.prize_id]
        def f(c):
            discount=0
            if body.discount_card_id:
                card=c.execute("SELECT * FROM game_cards WHERE id=? AND code IN (14,29,31) AND state='owned'",(body.discount_card_id,)).fetchone()
                if not card: fail(409,'discount card unavailable')
                if body.expected_price is None or body.expected_heart is None: fail(409,'confirm exact discounted price and principal amount')
                discount={14:min(p['points']//10,30),29:min(p['points']//5,60),31:min(p['points'],100)}[card['code']]
            w=wallet(c); price=p['points']-discount; promo=min(w['promo'],price); battle=min(w['battle'],price-promo); heart=price-promo-battle
            if heart and (not body.use_heart or w['heart']<heart): fail(409,'insufficient points or principal not authorized')
            if body.expected_price is not None and body.expected_price!=price: fail(409,'price changed; reconfirm')
            if body.expected_heart is not None and body.expected_heart!=heart: fail(409,'principal amount changed; reconfirm')
            if not allow_legacy and (body.expected_price is None or body.expected_heart is None): fail(409,'confirm exact price and principal amount')
            oid=order(c,dict(p,points=price),'exchange'); reserve(c,p['points']-heart,'exchange_reserve',oid)
            if discount:
                c.execute("UPDATE game_cards SET state='reserved',match_id=NULL WHERE id=? AND state='owned'",(body.discount_card_id,))
                c.execute('INSERT INTO exchange_discounts VALUES(?,?,?)',(oid,body.discount_card_id,discount))
            change(c,'exchange',oid,battle=-battle,promo=-promo,heart=-heart)
            return {'order_id':oid,'wallet':public_wallet(c),'heart_used':heart,'bonus_released':0,**({'discount':discount,'price':price} if discount else {})}
        return once(role,key,{'op':'exchange',**body.model_dump(exclude_none=True)},f)
    @app.post('/draw/free')
    def free(key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            d,w=periods()
            if c.execute("SELECT 1 FROM draws WHERE day=? AND kind='free'",(d,)).fetchone(): fail(409,'daily draw already used')
            if wallet(c)['budget']<max(p['points'] for p in PRIZES.values()): fail(409,'full prize pool not funded')
            p=select_prize(list(PRIZES.values()),'free'); did=uuid4().hex; misses=wallet(c)['misses']; comfort=0; pity=False
            if not p:
                comfort=cap(c,1); change(c,'comfort',did,promo=comfort); misses+=1
                if misses==7: p=PRIZES['G01'];pity=True
            if p: misses=0
            c.execute('UPDATE wallet SET misses=? WHERE id=1',(misses,))
            c.execute('INSERT INTO draws VALUES(?,?,?,?,?,?,?,?)',(did,d,w,'free',p['id'] if p else None,'all','awarded' if p else 'miss',RULES['version']))
            oid=None
            if p:
                oid=order(c,p,'free',did); reserve(c,p['points'],'free_draw_reserve',oid)
            return {'draw_id':did,'prize':p,'order_id':oid,'pity':pity,'comfort':comfort,'misses':misses}
        return once(role,key,{'op':'free'},f)
    @app.post('/draw/custom')
    def custom(body:Choice,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player'); selected=[PRIZES[i] for i in sorted(body.prize_ids)]
        def f(c):
            d,w=periods()
            if c.execute("SELECT COUNT(*) FROM draws WHERE week=? AND kind='custom'",(w,)).fetchone()[0]>=2: fail(409,'weekly draw quota used')
            if wallet(c)['battle']<20: fail(409,'20 earned battle points required; no charge for draw')
            if wallet(c)['budget']<max(p['points'] for p in selected): fail(409,'selected prize pool not funded')
            p=select_prize(selected,'custom'); did=uuid4().hex
            c.execute('INSERT INTO draws VALUES(?,?,?,?,?,?,?,?)',(did,d,w,'custom',p['id'] if p else None,json.dumps(sorted(body.prize_ids)),'offer' if p else 'miss',RULES['version']))
            if p: reserve(c,p['points'],'custom_draw_reserve',did)
            return {'draw_id':did,'prize':p,'state':'offer' if p else 'miss','claim_price':20 if p else 0}
        return once(role,key,{'op':'custom','ids':sorted(body.prize_ids)},f)
    @app.post('/draw/{draw_id}/resolve')
    def resolve(draw_id:str,body:Resolution,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            r=c.execute("SELECT * FROM draws WHERE id=? AND kind='custom'",(draw_id,)).fetchone()
            if not r: fail(404,'draw not found')
            if r['state']!='offer': fail(409,'offer already resolved or absent')
            # Preserve the exact funded prize from the original successful draw receipt,
            # including offers created under an earlier price schedule.
            original=c.execute("SELECT response FROM operations WHERE role='player' AND json_extract(response,'$.draw_id')=? AND json_extract(response,'$.state')='offer'",(draw_id,)).fetchone()
            if not original: fail(409,'original prize receipt missing; reconcile before resolving')
            p=json.loads(original['response']).get('prize')
            if not isinstance(p,dict) or p.get('id')!=r['prize'] or type(p.get('points')) is not int or p['points']<=0: fail(409,'original prize receipt invalid')
            oid=None
            if body.accept:
                if wallet(c)['battle']<20: fail(409,'insufficient battle points')
                change(c,'claim',draw_id,battle=-20);oid=order(c,p,'custom',draw_id);state='awarded'
            else:
                budget_change(c,'custom_draw_decline',draw_id,p['points']);state='declined'
            c.execute('UPDATE draws SET state=? WHERE id=?',(state,draw_id));return {'state':state,'order_id':oid}
        return once(role,key,{'op':'resolve','id':draw_id,**body.model_dump()},f)
    @app.get('/draws')
    def draws(role=Depends(auth)):
        with tx() as c: return [dict(r) for r in c.execute('SELECT * FROM draws ORDER BY rowid DESC LIMIT 200')]
    @app.get('/orders')
    def orders(role=Depends(auth)):
        with tx() as c: return [dict(r) for r in c.execute('SELECT * FROM orders ORDER BY rowid DESC LIMIT 200')]
    @app.post('/orders/{order_id}/cancel')
    def cancel_order(order_id:str,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            r=c.execute("SELECT * FROM orders WHERE id=? AND state='pending' AND source='exchange'",(order_id,)).fetchone()
            if not r: fail(409,'exchange order not pending')
            original=c.execute("SELECT battle,promo,heart FROM ledger WHERE kind='exchange' AND ref=?",(order_id,)).fetchone()
            if not original: fail(409,'exchange ledger missing')
            b,p,h=(-original['battle'],-original['promo'],-original['heart'])
            c.execute("UPDATE orders SET state='cancelled' WHERE id=?",(order_id,))
            disc=c.execute('SELECT * FROM exchange_discounts WHERE order_id=?',(order_id,)).fetchone()
            if disc:
                if c.execute("UPDATE game_cards SET state='owned' WHERE id=? AND code IN (14,29,31) AND state='reserved' AND match_id IS NULL",(disc['card_id'],)).rowcount!=1: fail(409,'discount card reservation missing')
            budget_change(c,'exchange_cancel',order_id,b+p+(disc['discount'] if disc else 0))
            change(c,'exchange_cancel',order_id,battle=b,promo=p,heart=h)
            return {'state':'cancelled','wallet':public_wallet(c)}
        return once(role,key,{'op':'exchange_cancel','id':order_id},f)
    @app.post('/admin/orders/{order_id}/fulfill')
    def fulfill(order_id:str,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'admin')
        def f(c):
            order_row=c.execute("SELECT * FROM orders WHERE id=? AND state='pending'",(order_id,)).fetchone()
            if order_row is None: fail(409,'order not pending')
            original=c.execute("SELECT heart FROM ledger WHERE kind='exchange' AND ref=?",(order_id,)).fetchone()
            if order_row['source']=='exchange' and original is None: fail(409,'exchange ledger missing; reconcile before fulfillment')
            disc=c.execute('SELECT * FROM exchange_discounts WHERE order_id=?',(order_id,)).fetchone()
            if disc:
                if c.execute("UPDATE game_cards SET state='used' WHERE id=? AND code IN (14,29,31) AND state='reserved' AND match_id IS NULL",(disc['card_id'],)).rowcount!=1: fail(409,'discount card reservation missing')
            bonus=allocate_principal(c,-original['heart'],True) if original and original['heart']<0 else 0
            n=c.execute("UPDATE orders SET state='fulfilled' WHERE id=? AND state='pending'",(order_id,)).rowcount
            if n!=1: fail(409,'order state changed; retry after refresh')
            if bonus: change(c,'fee_bonus',order_id,promo=bonus)
            return {'state':'fulfilled','order_id':order_id,'bonus_released':bonus}
        return once(role,key,{'op':'fulfill','id':order_id},f)
    return app

def from_env():
    return create_app(os.environ['WISH_DB'],os.environ['WISH_ADMIN_TOKEN'],os.environ['WISH_PLAYER_TOKEN'],allow_legacy=False)

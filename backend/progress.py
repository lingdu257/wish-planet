"""RC5: server-derived lifetime stats, one-time achievements, and wish slots."""
import json
from typing import Literal
from fastapi import Depends, Header
from pydantic import BaseModel

SCHEMA = '''
CREATE TABLE IF NOT EXISTS achievement_claims(code TEXT PRIMARY KEY, paid INTEGER NOT NULL CHECK(paid>=0));
CREATE TABLE IF NOT EXISTS wishes(slot TEXT PRIMARY KEY CHECK(slot IN ('short','medium','long')), prize_id TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS wish_badges(slot TEXT NOT NULL, threshold INTEGER NOT NULL, PRIMARY KEY(slot,threshold));
CREATE TABLE IF NOT EXISTS wish_goals(slot TEXT PRIMARY KEY, points INTEGER NOT NULL CHECK(points>0));
CREATE TRIGGER IF NOT EXISTS wish_badges_on_reward_balance_growth
AFTER UPDATE OF battle,promo ON wallet
WHEN NEW.battle+NEW.promo > OLD.battle+OLD.promo
BEGIN
    INSERT OR IGNORE INTO wish_badges(slot,threshold)
    SELECT g.slot,t.threshold FROM wish_goals g
    JOIN (SELECT 25 AS threshold UNION ALL SELECT 50 UNION ALL SELECT 75 UNION ALL SELECT 100) t
    WHERE (NEW.battle+NEW.promo)*100 >= g.points*t.threshold;
END;
'''
LEVELS = [(0,'青铜萌新'),(100,'白银护卫'),(300,'黄金精英'),(600,'铂金守护者'),(1000,'钻石女战神'),(2000,'星耀守护者'),(3500,'至尊女王'),(5000,'传奇女王'),(8000,'神话女战神'),(12000,'无双女战神')]
ACHIEVEMENTS = [
    ('kills100','初露锋芒','kills',100,10),('rescues20','贴身护卫','rescues',20,15),
    ('revenge30','复仇女神','revenge',30,20),('escort20','完美护航','escort',20,30),
    ('matches100','百战女王','matches',100,30),('kills1000','千人斩','kills',1000,50),
    ('wins100','百胜战神','wins',100,80),('matches500','传奇女战神','matches',500,100),
    ('wins500','神话女战神','wins',500,200),('kills10000','万人斩','kills',10000,300),
    ('teamwork50','默契搭档','teamwork',50,100),('food5','美食收藏家','foods',5,0),
    ('experience3','快乐旅行家','experiences',3,0),
    ('draw3','幸运新星','collection',3,0),('draw5','幸运达人','collection',5,10),
    ('draw8','幸运收藏者','collection',8,0),('draw10','幸运大师','collection',10,20),
    ('draw15','幸运探索者','collection',15,0),('draw20','幸运专家','collection',20,50),
    ('draw25','幸运女王','collection',25,0),('draw33','终极收藏家','collection',33,200),
]
FOODS = {'G01','G02','G03','G04','G05','G06','G07','G08','G12','G15','G16','G19','G21','G23'}

def register(app, prizes, auth, permit, tx, once, wallet, change, fail, cap):
    def stats(c):
        s=dict(matches=0,kills=0,rescues=0,revenge=0,wins=0,escort=0,teamwork=0,lifetime=0)
        for r in c.execute('SELECT earned,detail FROM matches'):
            d=json.loads(r['detail']); s['matches']+=1; s['lifetime']+=r['earned']
            for k in ('kills','rescues','revenge'): s[k]+=d.get(k,0)
            win=d.get('rank')==1
            s['wins']+=int(win); s['escort']+=int(win and d.get('boss_alive',False)); s['teamwork']+=int(d.get('teamwork',False))
        fulfilled={r[0] for r in c.execute("SELECT DISTINCT prize FROM orders WHERE state='fulfilled' AND source='exchange'")}
        s['foods']=len(fulfilled & FOODS)
        s['experiences']=sum(prizes.get(p,{}).get('category')=='体验/自选' for p in fulfilled)
        # Only awarded draws count, not offers, declined draws, or direct purchases.
        won={r[0] for r in c.execute("SELECT DISTINCT prize FROM orders WHERE source IN ('free','custom') AND state IN ('pending','fulfilled')") if r[0] in prizes}
        s['collection']=len(won)
        return s,won
    def achievements(c,s):
        paid=dict(c.execute('SELECT code,paid FROM achievement_claims'))
        return [dict(code=code,title=title,metric=metric,target=target,progress=min(s[metric],target),unlocked=s[metric]>=target,reward=reward,paid=paid.get(code,0),claimable=max(0,reward-paid.get(code,0)) if s[metric]>=target else 0) for code,title,metric,target,reward in ACHIEVEMENTS]
    def sync_badges(c):
        w=wallet(c); earned=w['battle']+w['promo']
        for row in c.execute('SELECT slot,prize_id FROM wishes').fetchall():
            p=prizes.get(row['prize_id'])
            if not p: continue
            points=p['points']
            c.execute('INSERT INTO wish_goals VALUES(?,?) ON CONFLICT(slot) DO UPDATE SET points=excluded.points',(row['slot'],points))
            for threshold in (25,50,75,100):
                if earned*100>=points*threshold:
                    c.execute('INSERT OR IGNORE INTO wish_badges VALUES(?,?)',(row['slot'],threshold))
    def wishes(c):
        sync_badges(c)
        w=wallet(c); total=w['battle']+w['promo']+w['heart']; earned=w['battle']+w['promo']
        selected=dict(c.execute('SELECT slot,prize_id FROM wishes'))
        rows=[]
        for slot in ('short','medium','long'):
            p=prizes.get(selected.get(slot))
            if not p: continue
            # Cosmetic badges are per slot and permanent; cash principal cannot unlock them.
            for threshold in (25,50,75,100):
                if earned*100>=p['points']*threshold:
                    c.execute('INSERT OR IGNORE INTO wish_badges VALUES(?,?)',(slot,threshold))
            badges=[r[0] for r in c.execute('SELECT threshold FROM wish_badges WHERE slot=? ORDER BY threshold',(slot,))]
            rows.append(dict(slot=slot,prize=p,available=total,progress=min(100,total*100//p['points']),badges=badges))
        return rows
    # Migrate existing selected wishes and immediately snapshot any already-earned badges.
    with tx() as c:
        sync_badges(c)
    class Wish(BaseModel):
        slot:Literal['short','medium','long']
        prize_id:str
    @app.get('/progress')
    def progress(role=Depends(auth)):
        with tx() as c:
            s,won=stats(c); level=max(i for i,(n,_) in enumerate(LEVELS) if s['lifetime']>=n)
            return {'stats':s,'honor':{'level':level+1,'name':LEVELS[level][1],'next':LEVELS[level+1][0] if level+1<len(LEVELS) else None},'achievements':achievements(c,s),'collection':[dict(p,lit=p['id'] in won) for p in prizes.values()],'wishes':wishes(c),'shared_balance':True}
    @app.post('/progress/achievements/{code}/claim')
    def claim(code:str,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            s,_=stats(c); a=next((x for x in achievements(c,s) if x['code']==code),None)
            if not a: fail(404,'unknown achievement')
            if not a['claimable']: fail(409,'achievement locked, cosmetic, or already paid')
            gain=cap(c,a['claimable'])
            if not gain: fail(409,'daily or weekly limit reached; claim later')
            c.execute('INSERT INTO achievement_claims VALUES(?,?) ON CONFLICT(code) DO UPDATE SET paid=paid+excluded.paid',(code,gain))
            change(c,'achievement',code,promo=gain)
            return {'code':code,'credited':gain,'remaining':a['claimable']-gain}
        return once(role,key,{'op':'achievement_claim','code':code},f)
    @app.post('/progress/wishes')
    def set_wish(body:Wish,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        if body.prize_id not in prizes: fail(404,'unknown prize')
        def f(c):
            c.execute('INSERT INTO wishes VALUES(?,?) ON CONFLICT(slot) DO UPDATE SET prize_id=excluded.prize_id',(body.slot,body.prize_id))
            return {'wishes':wishes(c),'shared_balance':True}
        return once(role,key,{'op':'wish_set',**body.model_dump()},f)

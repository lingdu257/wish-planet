"""One free settlement draw per recorded match; voluntary truth invitations."""
import json
from typing import Literal
import secrets
from fastapi import Depends, Header
from pydantic import BaseModel, Field

SCHEMA = '''
CREATE TABLE IF NOT EXISTS spin_state(id INTEGER PRIMARY KEY CHECK(id=1), rounds TEXT NOT NULL, roles TEXT NOT NULL);
INSERT OR IGNORE INTO spin_state VALUES(1,'[]','[]');
CREATE TABLE IF NOT EXISTS match_spins(match_id TEXT PRIMARY KEY REFERENCES matches(id), kind TEXT NOT NULL, asker TEXT, points INTEGER NOT NULL, credited INTEGER NOT NULL DEFAULT 0, state TEXT NOT NULL DEFAULT 'pending');
CREATE TABLE IF NOT EXISTS truth_preset(id INTEGER PRIMARY KEY CHECK(id=1), question INTEGER CHECK(question BETWEEN 0 AND 49));
INSERT OR IGNORE INTO truth_preset VALUES(1,NULL);
CREATE TABLE IF NOT EXISTS truth_reversals(match_id TEXT PRIMARY KEY REFERENCES match_spins(match_id), card_id TEXT NOT NULL REFERENCES game_cards(id), state TEXT NOT NULL CHECK(state IN ('pending','accepted','declined','withdrawn')));
CREATE TABLE IF NOT EXISTS truth_topics(match_id TEXT PRIMARY KEY REFERENCES match_spins(match_id), suggestion INTEGER CHECK(suggestion BETWEEN 0 AND 49), question INTEGER CHECK(question BETWEEN 0 AND 49), mode TEXT CHECK(mode IN ('random','designated')));

'''
WEIGHTS = [120,100,80,60,50,35,25,15,10,5]  # sum 500; conditional on points

def allocate(c, match_id):
    row=c.execute('SELECT rounds,roles FROM spin_state WHERE id=1').fetchone()
    rounds=json.loads(row['rounds']); roles=json.loads(row['roles'])
    rng=secrets.SystemRandom()
    if not rounds:
        count=2+secrets.randbelow(2)
        rounds=[True]*count+[False]*(5-count); rng.shuffle(rounds)
    truth=rounds.pop(0); asker=None; points=0
    if truth:
        if not roles:
            roles=['admin']*5+['player']*2; rng.shuffle(roles)
        asker=roles.pop(0)
    else:
        n=secrets.randbelow(sum(WEIGHTS))
        for i,w in enumerate(WEIGHTS,1):
            n-=w
            if n<0: points=i; break
    c.execute('UPDATE spin_state SET rounds=?,roles=? WHERE id=1',(json.dumps(rounds),json.dumps(roles)))
    c.execute('INSERT INTO match_spins(match_id,kind,asker,points) VALUES(?,?,?,?)',(match_id,'truth' if truth else 'points',asker,points))

def release_due(c,change,periods):
    day,week=periods()
    daily,weekly=c.execute("SELECT COALESCE(SUM(CASE WHEN day=? THEN promo ELSE 0 END),0),COALESCE(SUM(promo),0) FROM ledger WHERE week=? AND kind='spin_reward'",(day,week)).fetchone()
    room=max(0,min(30-daily,150-weekly)); released=0
    for r in c.execute("SELECT * FROM match_spins WHERE state='revealed' AND kind='points' AND credited<points ORDER BY rowid").fetchall():
        n=min(room,r['points']-r['credited'])
        if not n: break
        change(c,'spin_reward',r['match_id'],promo=n)
        c.execute('UPDATE match_spins SET credited=credited+? WHERE match_id=?',(n,r['match_id']))
        released+=n;room-=n
    return released

def register(app,auth,permit,tx,once,fail,change,periods):
    class Finish(BaseModel):
        completed:bool=False
    class Preset(BaseModel):
        question:int|None=Field(default=None,ge=0,le=49,strict=True)
    class Topic(BaseModel):
        designated:bool=False
        replace:bool=False
    class Reversal(BaseModel):
        action:Literal['request','accept','decline']
        card_id:str|None=Field(default=None,min_length=1,max_length=128)
    def close_reversal(c,mid,state='withdrawn'):
        pending=c.execute("SELECT card_id FROM truth_reversals WHERE match_id=? AND state='pending'",(mid,)).fetchone()
        if pending:
            if c.execute("UPDATE game_cards SET state='owned',match_id=NULL WHERE id=? AND code=28 AND state='reserved' AND match_id=?",(pending['card_id'],mid)).rowcount!=1: fail(409,'reversal reservation missing')
            c.execute('UPDATE truth_reversals SET state=? WHERE match_id=?',(state,mid))
    def spin_record(c,mid):
        row=dict(c.execute('SELECT * FROM match_spins WHERE match_id=?',(mid,)).fetchone())
        topic=c.execute('SELECT suggestion,question,mode FROM truth_topics WHERE match_id=?',(mid,)).fetchone()
        if topic: row.update(dict(topic))
        reversal=c.execute('SELECT state FROM truth_reversals WHERE match_id=?',(mid,)).fetchone()
        if reversal: row['reversal_state']=reversal['state']
        if row['kind']=='truth' and row['state']=='revealed' and not reversal and row.get('question') is None:
            available=c.execute("SELECT id FROM game_cards WHERE code=28 AND state='owned' ORDER BY rowid LIMIT 1").fetchone()
            if available: row['reversal_card_id']=available['id']
        return row
    @app.post('/spin/topic-preset')
    def preset(body:Preset,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'admin')
        def f(c):
            c.execute('UPDATE truth_preset SET question=? WHERE id=1',(body.question,))
            return {'question':body.question,'mode':'designated'}
        return once(role,key,{'op':'truth_preset',**body.model_dump()},f)
    @app.post('/spin/{match_id}/reverse')
    def reverse(match_id:str,body:Reversal,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        def f(c):
            row=c.execute("SELECT * FROM match_spins WHERE match_id=? AND kind='truth' AND state='revealed'",(match_id,)).fetchone()
            if not row: fail(409,'truth invitation not open')
            topic=c.execute('SELECT question FROM truth_topics WHERE match_id=?',(match_id,)).fetchone()
            if topic and topic['question'] is not None: fail(409,'choose reversal before selecting question')
            previous=c.execute('SELECT * FROM truth_reversals WHERE match_id=?',(match_id,)).fetchone()
            if body.action=='request':
                permit(role,'player')
                if previous or not body.card_id: fail(409,'reversal unavailable for this round')
                if c.execute("UPDATE game_cards SET state='reserved',match_id=? WHERE id=? AND code=28 AND state='owned'",(match_id,body.card_id)).rowcount!=1: fail(409,'reversal card unavailable')
                c.execute("INSERT INTO truth_reversals VALUES(?,?,'pending')",(match_id,body.card_id))
            else:
                if body.card_id or not previous or previous['state']!='pending': fail(409,'no pending reversal')
                if body.action=='accept':
                    permit(role,'admin')
                    if c.execute("UPDATE game_cards SET state='used',match_id=NULL WHERE id=? AND code=28 AND state='reserved' AND match_id=?",(previous['card_id'],match_id)).rowcount!=1: fail(409,'reversal reservation missing')
                    c.execute("UPDATE match_spins SET asker=? WHERE match_id=?",('player' if row['asker']=='admin' else 'admin',match_id))
                    c.execute("UPDATE truth_reversals SET state='accepted' WHERE match_id=?",(match_id,))
                else: close_reversal(c,match_id,'declined' if role=='admin' else 'withdrawn')
            return spin_record(c,match_id)
        return once(role,key,{'op':'truth_reverse','id':match_id,**body.model_dump(exclude_none=True)},f)
    @app.post('/spin/{match_id}/topic')
    def topic(match_id:str,body:Topic,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        def f(c):
            row=c.execute("SELECT kind,state,asker FROM match_spins WHERE match_id=?",(match_id,)).fetchone()
            if not row or row['kind']!='truth' or row['state']!='revealed': fail(409,'truth invitation not open')
            if role!=row['asker']: fail(403,'only the assigned asker may choose or replace the topic')
            c.execute('INSERT OR IGNORE INTO truth_topics(match_id) VALUES(?)',(match_id,))
            old=c.execute('SELECT * FROM truth_topics WHERE match_id=?',(match_id,)).fetchone()
            if old['question'] is not None and not body.replace: return spin_record(c,match_id)
            if body.designated:
                if old['suggestion'] is None: fail(409,'no designated topic')
                q=old['suggestion']; mode='designated'
            else:
                weights=[25,25,20,20,10]; n=secrets.randbelow(100); group=0
                for i,w in enumerate(weights):
                    n-=w
                    if n<0: group=i; break
                q=group*10+secrets.randbelow(10); mode='random'
                if old['question']==q: q=group*10+(q%10+1)%10
            close_reversal(c,match_id)
            c.execute('UPDATE truth_topics SET question=?,mode=? WHERE match_id=?',(q,mode,match_id))
            return spin_record(c,match_id)
        return once(role,key,{'op':'truth_topic','id':match_id,**body.model_dump()},f)
    @app.get('/spin')
    def status(role=Depends(auth)):
        with tx() as c:
            pending=c.execute("SELECT COUNT(*) FROM match_spins WHERE state='pending'").fetchone()[0]
            outstanding=c.execute("SELECT COALESCE(SUM(points-credited),0) FROM match_spins WHERE state='revealed' AND kind='points'").fetchone()[0]
            history=[spin_record(c,r['match_id']) for r in c.execute("SELECT match_id FROM match_spins WHERE state<>'pending' ORDER BY rowid DESC LIMIT 100")]
            preset=c.execute('SELECT question FROM truth_preset WHERE id=1').fetchone()['question']
            return {'pending':pending,'deferred_points':outstanding,'history':history,'next_designated_question':preset}
    @app.post('/spin/claim')
    def claim(key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            r=c.execute("SELECT * FROM match_spins WHERE state='pending' ORDER BY rowid LIMIT 1").fetchone()
            if not r: fail(409,'no free spin available')
            c.execute("UPDATE match_spins SET state='revealed' WHERE match_id=?",(r['match_id'],))
            if r['kind']=='truth':
                q=c.execute('SELECT question FROM truth_preset WHERE id=1').fetchone()['question']
                c.execute('INSERT OR IGNORE INTO truth_topics(match_id,suggestion) VALUES(?,?)',(r['match_id'],q))
                c.execute('UPDATE truth_preset SET question=NULL WHERE id=1')
            release_due(c,change,periods)
            return spin_record(c,r['match_id'])
        return once(role,key,{'op':'spin_claim'},f)
    @app.post('/spin/release')
    def release(key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        return once(role,key,{'op':'spin_release'},lambda c:{'released':release_due(c,change,periods)})
    @app.post('/spin/{match_id}/finish')
    def finish(match_id:str,body:Finish,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        def f(c):
            state='completed' if body.completed else 'skipped'
            if c.execute("UPDATE match_spins SET state=? WHERE match_id=? AND kind='truth' AND state='revealed'",(state,match_id)).rowcount!=1: fail(409,'invitation not open')
            close_reversal(c,match_id)
            return {'state':state}
        return once(role,key,{'op':'spin_finish','id':match_id,**body.model_dump()},f)

"""One free settlement draw per recorded match; voluntary truth invitations."""
import json
import secrets
from fastapi import Depends, Header
from pydantic import BaseModel

SCHEMA = '''
CREATE TABLE IF NOT EXISTS spin_state(id INTEGER PRIMARY KEY CHECK(id=1), rounds TEXT NOT NULL, roles TEXT NOT NULL);
INSERT OR IGNORE INTO spin_state VALUES(1,'[]','[]');
CREATE TABLE IF NOT EXISTS match_spins(match_id TEXT PRIMARY KEY REFERENCES matches(id), kind TEXT NOT NULL, asker TEXT, points INTEGER NOT NULL, credited INTEGER NOT NULL DEFAULT 0, state TEXT NOT NULL DEFAULT 'pending');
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
    @app.get('/spin')
    def status(role=Depends(auth)):
        with tx() as c:
            pending=c.execute("SELECT COUNT(*) FROM match_spins WHERE state='pending'").fetchone()[0]
            outstanding=c.execute("SELECT COALESCE(SUM(points-credited),0) FROM match_spins WHERE state='revealed' AND kind='points'").fetchone()[0]
            history=[dict(r) for r in c.execute("SELECT * FROM match_spins WHERE state<>'pending' ORDER BY rowid DESC LIMIT 100")]
            return {'pending':pending,'deferred_points':outstanding,'history':history}
    @app.post('/spin/claim')
    def claim(key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            r=c.execute("SELECT * FROM match_spins WHERE state='pending' ORDER BY rowid LIMIT 1").fetchone()
            if not r: fail(409,'no free spin available')
            c.execute("UPDATE match_spins SET state='revealed' WHERE match_id=?",(r['match_id'],))
            release_due(c,change,periods)
            return dict(c.execute('SELECT * FROM match_spins WHERE match_id=?',(r['match_id'],)).fetchone())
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
            return {'state':state}
        return once(role,key,{'op':'spin_finish','id':match_id,**body.model_dump()},f)

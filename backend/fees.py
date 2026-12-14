"""Voluntary fee settlement. Records external cash transfers; never initiates them."""
from fastapi import Depends, Header
from pydantic import BaseModel, Field
from uuid import uuid4

SCHEMA='''
CREATE TABLE IF NOT EXISTS fees(id TEXT PRIMARY KEY, cents INTEGER NOT NULL CHECK(cents>0), state TEXT NOT NULL, selected INTEGER NOT NULL DEFAULT 0, bonus INTEGER NOT NULL DEFAULT 0, week TEXT, remaining INTEGER NOT NULL DEFAULT 0, spent INTEGER NOT NULL DEFAULT 0, released INTEGER NOT NULL DEFAULT 0, created TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS refunds(id TEXT PRIMARY KEY, points INTEGER NOT NULL CHECK(points>0), state TEXT NOT NULL, created TEXT NOT NULL, payment_ref TEXT);
CREATE TABLE IF NOT EXISTS fee_payments(ref TEXT PRIMARY KEY, kind TEXT NOT NULL, record_id TEXT NOT NULL);
'''

def register(app, auth, permit, tx, once, wallet, public_wallet, change, fail, periods, now):
    class Bill(BaseModel):
        fee_id:str=Field(min_length=8,max_length=128)
        cents:int=Field(gt=0,le=1000000,strict=True)
    class Choice(BaseModel):
        points:int=Field(ge=0,le=100000,strict=True)
    class Payment(BaseModel):
        payment_ref:str=Field(min_length=8,max_length=128)
    class FeePayment(Payment):
        expected_points:int=Field(ge=0,le=100000,strict=True)
    class Refund(BaseModel):
        points:int=Field(gt=0,le=100000,strict=True)
    def row(c, table, ident):
        r=c.execute(f'SELECT * FROM {table} WHERE id=?',(ident,)).fetchone()
        if r is None: fail(404,'record not found')
        return dict(r)
    def payment(c,ref,kind,ident):
        if c.execute('SELECT 1 FROM fee_payments WHERE ref=?',(ref,)).fetchone(): fail(409,'payment reference already used')
        c.execute('INSERT INTO fee_payments VALUES(?,?,?)',(ref,kind,ident))
    @app.get('/fees')
    def fees(role=Depends(auth)):
        with tx() as c: return [dict(r) for r in c.execute('SELECT * FROM fees ORDER BY rowid DESC LIMIT 200')]
    @app.post('/admin/fees')
    def create(body:Bill,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'admin')
        def f(c):
            if c.execute('SELECT 1 FROM fees WHERE id=?',(body.fee_id,)).fetchone(): fail(409,'fee already exists')
            c.execute("INSERT INTO fees(id,cents,state,created) VALUES(?,?,'offered',?)",(body.fee_id,body.cents,now().isoformat()))
            return row(c,'fees',body.fee_id)
        return once(role,key,{'op':'fee_create',**body.model_dump()},f)
    @app.post('/fees/{ident}/choose')
    def choose(ident:str,body:Choice,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            r=row(c,'fees',ident)
            if r['state'] not in ('offered','chosen'): fail(409,'fee closed')
            if body.points*10>r['cents']: fail(422,'conversion exceeds fee')
            c.execute("UPDATE fees SET state='chosen',selected=? WHERE id=?",(body.points,ident))
            return {'fee_id':ident,'heart_points':body.points,'cash_cents':r['cents']-body.points*10}
        return once(role,key,{'op':'fee_choose','id':ident,**body.model_dump()},f)
    @app.post('/admin/fees/{ident}/settle')
    def settle(ident:str,body:FeePayment,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'admin')
        def f(c):
            r=row(c,'fees',ident)
            if r['state'] not in ('offered','chosen'): fail(409,'fee closed')
            # No player selection means 100% cash; the admin cannot set conversion.
            p=r['selected']; _,w=periods()
            if p!=body.expected_points: fail(409,'conversion choice changed; reconfirm settlement')
            b=p*15//100 if p>=500 else p*2//15 if p>=300 else p//8 if p>=200 else p//10
            used=c.execute("SELECT COALESCE(SUM(bonus),0) FROM fees WHERE week=? AND state='settled'",(w,)).fetchone()[0]
            b=max(0,min(b,150-used))
            payment(c,body.payment_ref,'fee',ident)
            c.execute("UPDATE fees SET state='settled',week=?,remaining=?,bonus=? WHERE id=?",(w,p,b,ident))
            if p: change(c,'fee_principal',ident,heart=p)
            return {'fee_id':ident,'cash_cents':r['cents']-10*p,'heart_points':p,'pending_bonus':b,'wallet':public_wallet(c),'external_payment_recorded':True}
        return once(role,key,{'op':'fee_settle','id':ident,**body.model_dump()},f)
    def allocate(c, points, spend):
        left=points; bonus=0
        for r in c.execute("SELECT * FROM fees WHERE state='settled' AND remaining>0 ORDER BY rowid").fetchall():
            n=min(left,r['remaining']); used=r['spent']+n if spend else r['spent']
            granted=r['bonus']*used//r['selected'] if spend else r['released']
            bonus+=granted-r['released']
            c.execute('UPDATE fees SET remaining=remaining-?,spent=?,released=? WHERE id=?',(n,used,granted,r['id']))
            left-=n
            if not left: break
        if left: fail(409,'principal ledger mismatch')
        return bonus
    @app.get('/refunds')
    def refunds(role=Depends(auth)):
        with tx() as c: return [dict(r) for r in c.execute('SELECT * FROM refunds ORDER BY rowid DESC LIMIT 200')]
    @app.post('/refunds')
    def request(body:Refund,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            if wallet(c)['heart']<body.points: fail(409,'insufficient principal')
            i=uuid4().hex
            c.execute("INSERT INTO refunds VALUES(?,?,'pending',?,NULL)",(i,body.points,now().isoformat()))
            change(c,'refund_hold',i,heart=-body.points)
            return {'refund_id':i,'cash_cents':body.points*10,'state':'pending'}
        return once(role,key,{'op':'refund_request',**body.model_dump()},f)
    @app.post('/refunds/{ident}/cancel')
    def cancel(ident:str,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            r=row(c,'refunds',ident)
            if r['state']!='pending': fail(409,'refund closed')
            c.execute("UPDATE refunds SET state='cancelled' WHERE id=?",(ident,))
            change(c,'refund_cancel',ident,heart=r['points']);return {'state':'cancelled'}
        return once(role,key,{'op':'refund_cancel','id':ident},f)
    @app.post('/admin/refunds/{ident}/paid')
    def paid(ident:str,body:Payment,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'admin')
        def f(c):
            r=row(c,'refunds',ident)
            if r['state']!='pending': fail(409,'refund closed')
            payment(c,body.payment_ref,'refund',ident);allocate(c,r['points'],False)
            c.execute("UPDATE refunds SET state='paid',payment_ref=? WHERE id=?",(body.payment_ref,ident))
            return {'state':'paid','cash_cents':r['points']*10,'external_payment_recorded':True}
        return once(role,key,{'op':'refund_paid','id':ident,**body.model_dump()},f)
    return allocate

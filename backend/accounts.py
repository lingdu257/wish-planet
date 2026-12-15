"""Unverified phone identifiers, device credentials and explicit single-player binding."""
import hashlib
import hmac
import re
from fastapi import Header, Depends, Response
from pydantic import BaseModel, Field

SCHEMA = '''
CREATE TABLE IF NOT EXISTS account_profiles(
 phone TEXT PRIMARY KEY, nickname TEXT NOT NULL, device_hash TEXT NOT NULL UNIQUE,
 state TEXT NOT NULL CHECK(state IN ('pending','active')), created TEXT NOT NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS one_active_profile ON account_profiles(state) WHERE state='active';
'''

def normalize(phone):
    phone=phone.strip().replace(' ','').replace('-','')
    if re.fullmatch(r'1[3-9][0-9]{9}',phone): phone='+86'+phone
    if not re.fullmatch(r'\+[1-9][0-9]{7,14}',phone): return None
    return phone

def digest(s): return hashlib.sha256(s.encode()).hexdigest()

def register(app,tx,fail,now,auth,issue,audit=None):
    class Profile(BaseModel):
        phone:str=Field(min_length=8,max_length=32)
        nickname:str=Field(min_length=1,max_length=24)
    class Phone(BaseModel):
        phone:str=Field(min_length=8,max_length=32)
    def identify(phone,authorization):
        p=normalize(phone)
        if not p: fail(422,'invalid phone format')
        key=authorization.removeprefix('Bearer ')
        if not authorization.startswith('Bearer ') or not re.fullmatch(r'dev_[A-Za-z0-9_-]{43,64}',key): fail(401,'device credential required')
        return p,digest(key)
    def reply(c,row,response):
        response.headers['Cache-Control']='no-store'
        out={'phone':row['phone'],'nickname':row['nickname'],'state':row['state']}
        if row['state']=='active': out.update(issue(c,'player','device:'+row['device_hash']))
        return out
    @app.post('/auth/register')
    def create(body:Profile,response:Response,authorization:str=Header(default='')):
        p,h=identify(body.phone,authorization); name=body.nickname.strip()
        if not name or any(ord(ch)<32 for ch in name): fail(422,'invalid nickname')
        with tx() as c:
            row=c.execute('SELECT * FROM account_profiles WHERE phone=?',(p,)).fetchone()
            if row:
                if not hmac.compare_digest(row['device_hash'],h): fail(409,'account unavailable; contact administrator')
                return reply(c,row,response)
            if c.execute('SELECT 1 FROM account_profiles WHERE device_hash=?',(h,)).fetchone(): fail(409,'device already registered')
            if c.execute('SELECT COUNT(*) FROM account_profiles').fetchone()[0]>=50: fail(409,'registration temporarily closed')
            c.execute("INSERT INTO account_profiles VALUES(?,?,?,'pending',?)",(p,name,h,now().isoformat()))
            return reply(c,c.execute('SELECT * FROM account_profiles WHERE phone=?',(p,)).fetchone(),response)
    @app.post('/auth/device-login')
    def login(body:Phone,response:Response,authorization:str=Header(default='')):
        p,h=identify(body.phone,authorization)
        with tx() as c:
            row=c.execute('SELECT * FROM account_profiles WHERE phone=?',(p,)).fetchone()
            if not row or not hmac.compare_digest(row['device_hash'],h): fail(401,'account or device unavailable')
            return reply(c,row,response)
    @app.get('/admin/accounts')
    def profiles(response:Response,role=Depends(auth)):
        if role!='admin': fail(403,'role not permitted')
        response.headers['Cache-Control']='no-store'
        with tx() as c: return [dict(r) for r in c.execute('SELECT phone,nickname,state,created FROM account_profiles ORDER BY created DESC')]
    @app.post('/admin/accounts/activate')
    def activate(body:Phone,role=Depends(auth)):
        if role!='admin': fail(403,'role not permitted')
        p=normalize(body.phone)
        if not p: fail(422,'invalid phone format')
        with tx() as c:
            active=c.execute("SELECT phone FROM account_profiles WHERE state='active'").fetchone()
            if active:
                if active['phone']==p: return {'state':'active'}
                fail(409,'single existing ledger already bound; no reassignment')
            if c.execute("UPDATE account_profiles SET state='active' WHERE phone=? AND state='pending'",(p,)).rowcount!=1: fail(404,'account not found')
            c.execute("DELETE FROM auth_sessions WHERE role='player'")
            if audit: audit(c,'account_activate',p,{'phone':p},{'state':'active'})
            return {'state':'active'}

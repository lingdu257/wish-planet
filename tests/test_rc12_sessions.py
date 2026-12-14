import sqlite3
from datetime import timedelta
from fastapi.testclient import TestClient
from backend.app import create_app
from backend import app as module


def setup(tmp_path):
    path=tmp_path/'rc12.db'
    return path,TestClient(create_app(path,'a'*40,'b'*40,100000,allow_legacy=False))

def h(token,key='test-key-0001'):
    return {'Authorization':'Bearer '+token,'Idempotency-Key':key}

def login(c,role):
    r=c.post('/auth/login',headers=h(('a' if role=='admin' else 'b')*40))
    assert r.status_code==200 and r.json()['role']==role
    return r.json()['token']

def test_production_auth_and_role_isolation(tmp_path):
    path,c=setup(tmp_path)
    assert c.get('/wallet',headers=h('a'*40)).status_code==401
    assert c.post('/auth/login',headers=h('wrong')).status_code==401
    a=login(c,'admin'); p=login(c,'player')
    assert c.get('/auth/me',headers=h(a)).json()=={'role':'admin'}
    assert c.get('/auth/me',headers=h(p)).json()=={'role':'player'}
    assert c.post('/admin/fund',headers=h(p),json={'points':1}).status_code==403
    with sqlite3.connect(path) as db:
        rows=db.execute('SELECT token_hash FROM auth_sessions').fetchall()
        assert len(rows)==2 and all(len(x[0])==64 and x[0] not in (a,p) for x in rows)

def test_session_rotation_and_logout(tmp_path):
    _,c=setup(tmp_path); a=login(c,'admin'); p=login(c,'player'); p2=login(c,'player')
    assert p!=p2 and c.get('/wallet',headers=h(p)).status_code==401
    assert c.get('/wallet',headers=h(a)).status_code==200
    assert c.post('/auth/logout',headers=h(p2)).json()=={'logged_out':True}
    assert c.get('/wallet',headers=h(p2)).status_code==401

def test_session_expiry_and_restart(tmp_path,monkeypatch):
    path,c=setup(tmp_path); p=login(c,'player')
    c=TestClient(create_app(path,'a'*40,'b'*40,allow_legacy=False))
    assert c.get('/wallet',headers=h(p)).status_code==200
    old=module.now
    monkeypatch.setattr(module,'now',lambda:old()+timedelta(hours=25))
    # register captures the clock at startup; restart with advanced clock.
    c=TestClient(create_app(path,'a'*40,'b'*40,allow_legacy=False))
    assert c.get('/wallet',headers=h(p)).status_code==401

def test_exact_principal_confirmation_and_retry(tmp_path):
    _,c=setup(tmp_path); a=login(c,'admin');p=login(c,'player')
    fid='rc12-fee-0001'
    assert c.post('/admin/fees',headers=h(a,'bill-key-01'),json={'fee_id':fid,'cents':3000}).status_code==200
    assert c.post(f'/fees/{fid}/choose',headers=h(p,'choice-key-01'),json={'points':300}).status_code==200
    assert c.post(f'/admin/fees/{fid}/settle',headers=h(a,'settle-key-01'),json={'expected_points':300,'payment_ref':'external-0001'}).status_code==200
    body={'prize_id':'G06','use_heart':True}
    assert c.post('/shop/exchange',headers=h(p,'no-confirm-01'),json=body).status_code==409
    assert c.post('/shop/exchange',headers=h(p,'wrong-price-01'),json=dict(body,expected_price=200,expected_heart=200)).status_code==409
    assert c.post('/shop/exchange',headers=h(p,'wrong-heart-01'),json=dict(body,expected_price=250,expected_heart=199)).status_code==409
    exact=dict(body,expected_price=250,expected_heart=200)
    result=c.post('/shop/exchange',headers=h(p,'exact-confirm-01'),json=exact)
    assert result.status_code==200 and result.json()['heart_used']==200
    p2=login(c,'player')
    assert c.post('/shop/exchange',headers=h(p2,'exact-confirm-01'),json=exact).json()==result.json()
    assert c.get('/wallet',headers=h(p2)).json()['heart']==100


def test_rotated_login_code_invalidates_old_session(tmp_path):
    path,c=setup(tmp_path); a=login(c,'admin'); p=login(c,'player')
    c=TestClient(create_app(path,'c'*40,'b'*40,allow_legacy=False))
    assert c.get('/wallet',headers=h(a)).status_code==401
    assert c.get('/wallet',headers=h(p)).status_code==200
    assert c.post('/auth/login',headers=h('a'*40)).status_code==401
    r=c.post('/auth/login',headers=h('c'*40))
    assert r.status_code==200 and r.headers['cache-control']=='no-store'
    assert c.get('/auth/me',headers=h(r.json()['token'])).json()=={'role':'admin'}


def test_balance_changes_after_confirmation(tmp_path):
    _,c=setup(tmp_path); a=login(c,'admin');p=login(c,'player')
    fid='rc12-fee-0002'
    assert c.post('/admin/fees',headers=h(a,'bill-key-02'),json={'fee_id':fid,'cents':3000}).status_code==200
    assert c.post(f'/fees/{fid}/choose',headers=h(p,'choice-key-02'),json={'points':300}).status_code==200
    assert c.post(f'/admin/fees/{fid}/settle',headers=h(a,'settle-key-02'),json={'expected_points':300,'payment_ref':'external-0002'}).status_code==200
    expected={'prize_id':'G06','use_heart':True,'expected_price':250,'expected_heart':200}
    assert c.post('/shop/exchange',headers=h(p,'other-order-01'),json={'prize_id':'G01','use_heart':False,'expected_price':20,'expected_heart':0}).status_code==200
    before=c.get('/wallet',headers=h(p)).json()
    assert c.post('/shop/exchange',headers=h(p,'stale-confirm-01'),json=expected).status_code==409
    assert c.get('/wallet',headers=h(p)).json()==before
    assert c.post('/shop/exchange',headers=h(p,'new-confirm-01'),json=dict(expected,expected_heart=220)).json()['heart_used']==220

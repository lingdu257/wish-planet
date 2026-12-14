import sqlite3
from fastapi.testclient import TestClient
from backend import app as module
from backend import spin

def h(role='player',key='request-spin'):
    return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key}
def settle(c,i):
    return c.post('/admin/matches',headers=h('admin',f'settle-spin-{i}'),json={'match_id':f'spin-match-{i:04}','kills':0,'rank':100})
def claim(c,i):
    return c.post('/spin/claim',headers=h(key=f'claim-spin-{i}'))
def test_groups_and_roles_and_replay(tmp_path):
    path=tmp_path/'spin.db'; c=TestClient(module.create_app(path,'a'*40,'b'*40,100000)); results=[]
    for i in range(40):
        assert settle(c,i).status_code==200
        assert settle(c,i).status_code==200
        assert c.get('/spin',headers=h()).json()['pending']==1
        r=claim(c,i).json();assert claim(c,i).json()==r;results.append(r)
        if i==19:c=TestClient(module.create_app(path,'a'*40,'b'*40))
    for i in range(0,40,5):assert sum(r['kind']=='truth' for r in results[i:i+5]) in (2,3)
    roles=[r['asker'] for r in results if r['kind']=='truth']
    for i in range(0,len(roles)-6,7):assert roles[i:i+7].count('admin')==5
    assert c.get('/spin',headers=h()).json()['pending']==0
    assert claim(c,41).status_code==409
    assert all(1<=r['points']<=10 for r in results if r['kind']=='points')

def test_caps_and_deferred(tmp_path,monkeypatch):
    path=tmp_path/'spin.db'; c=TestClient(module.create_app(path,'a'*40,'b'*40))
    # deterministic 10-point selection, preserving actual group logic
    monkeypatch.setattr(spin.secrets,'randbelow',lambda n:n-1)
    for i in range(20):assert settle(c,i).status_code==200;assert claim(c,i).status_code==200
    f=c.get('/spin',headers=h()).json(); assert f['deferred_points']==50
    assert sum(r['credited'] for r in f['history'])==30
    assert c.post('/spin/release',headers=h(key='release-today')).json()['released']==0
    old=module.now
    from datetime import timedelta
    monkeypatch.setattr(module,'now',lambda:old()+timedelta(days=1))
    assert c.post('/spin/release',headers=h(key='release-next-day')).json()['released']==30
    assert c.get('/spin',headers=h()).json()['deferred_points']==20

def test_skip_no_cost_and_role(tmp_path):
    path=tmp_path/'spin.db'; c=TestClient(module.create_app(path,'a'*40,'b'*40))
    for i in range(5):assert settle(c,i).status_code==200
    assert c.post('/spin/claim',headers=h('admin')).status_code==403
    truth=None
    for i in range(5):
        r=claim(c,i).json()
        if r['kind']=='truth':truth=r
    assert truth is not None
    before=c.get('/wallet',headers=h()).json()
    assert c.post('/spin/'+truth['match_id']+'/finish',headers=h('admin','skip-truth-1'),json={'completed':False}).json()['state']=='skipped'
    assert c.get('/wallet',headers=h()).json()==before

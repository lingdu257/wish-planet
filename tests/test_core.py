from concurrent.futures import ThreadPoolExecutor
import pytest
from fastapi.testclient import TestClient
from backend.app import create_app, RULES

@pytest.fixture
def client(tmp_path):
    return TestClient(create_app(tmp_path/'test.db','a'*40,'b'*40,100000))
def h(role='admin',key='unique-key-0001'):
    return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key}
def match(client,i=0,**kwargs):
    return client.post('/admin/matches',headers=h(key=f'match-key-{i:04}'),json={'match_id':f'match-{i:04}','kills':20,'rank':1,**kwargs})
def test_roles(client):
    assert client.get('/wallet').status_code==401
    assert client.post('/admin/fund',headers=h('player'),json={'points':100}).status_code==403
    assert client.post('/draw/free',headers=h()).status_code==403
    assert 'budget' not in client.get('/wallet',headers=h('player')).json()
def test_match_caps_and_idempotency(client):
    assert match(client,1).json()['earned']==30
    assert match(client,1).json()['earned']==30
    assert match(client,2).json()['earned']==30
    assert match(client,3).json()['earned']==20
    assert match(client,4).json()['earned']==0
    assert client.get('/wallet',headers=h()).json()['battle']==80
    assert match(client,1,kills=1).status_code==409
    assert client.post('/admin/matches',headers=h(key='new-request-key'),json={'match_id':'match-0001','kills':20,'rank':1}).status_code==409
def test_validation(client):
    assert match(client,9,kills=-1).status_code==422
    assert match(client,9,boss_zero=True).status_code==422
    assert client.post('/draw/custom',headers=h('player'),json={'prize_ids':['G01','G01']}).status_code==422
    assert client.post('/draw/custom',headers=h('player'),json={'prize_ids':['no']}).status_code==422
def test_exchange(client):
    a=client.post('/shop/exchange',headers=h('player'),json={'prize_id':'G01'}); assert a.status_code==200
    assert client.post('/shop/exchange',headers=h('player'),json={'prize_id':'G01'}).json()==a.json()
    assert client.get('/wallet',headers=h()).json()['promo']==30
    assert client.post('/shop/exchange',headers=h('player','second-request'),json={'prize_id':'G33'}).status_code==409
    oid=a.json()['order_id']; assert client.post(f'/admin/orders/{oid}/fulfill',headers=h()).status_code==200
    assert client.post(f'/admin/orders/{oid}/fulfill',headers=h(key='fulfill-again')).status_code==409
def test_free_once_and_concurrency(client,monkeypatch):
    monkeypatch.setattr('backend.app.secrets.randbelow',lambda n:0)
    def draw(i): return client.post('/draw/free',headers=h('player',f'free-request-{i}'))
    with ThreadPoolExecutor(8) as pool: results=list(pool.map(draw,range(8)))
    assert sum(r.status_code==200 for r in results)==1
    assert sum(r.status_code==409 for r in results)==7
    assert len(client.get('/orders',headers=h()).json())==1
    assert client.get('/wallet',headers=h()).json()['budget']==99980
def test_custom_no_charge_on_miss(client,monkeypatch):
    match(client,1); monkeypatch.setattr('backend.app.secrets.randbelow',lambda n:n-1)
    for i in range(2):
        r=client.post('/draw/custom',headers=h('player',f'custom-request-{i}'),json={'prize_ids':['G33']});assert r.json()['state']=='miss'
    assert client.get('/wallet',headers=h()).json()['battle']==30
    assert client.post('/draw/custom',headers=h('player','custom-request-3'),json={'prize_ids':['G33']}).status_code==409
def test_custom_opt_in_claim(client,monkeypatch):
    match(client,1); monkeypatch.setattr('backend.app.secrets.randbelow',lambda n:0)
    r=client.post('/draw/custom',headers=h('player'),json={'prize_ids':['G33']}).json()
    assert r['state']=='offer' and client.get('/wallet',headers=h()).json()['battle']==30
    d=r['draw_id']; q=client.post(f'/draw/{d}/resolve',headers=h('player','claim-request'),json={'accept':True});assert q.json()['state']=='awarded'
    assert client.get('/wallet',headers=h()).json()['battle']==10
    assert client.post(f'/draw/{d}/resolve',headers=h('player','claim-again'),json={'accept':True}).status_code==409
def test_decline_refund_budget(client,monkeypatch):
    match(client,1); monkeypatch.setattr('backend.app.secrets.randbelow',lambda n:0)
    r=client.post('/draw/custom',headers=h('player'),json={'prize_ids':['G33']}).json(); assert client.get('/wallet',headers=h()).json()['budget']==80000
    assert client.post('/draw/'+r['draw_id']+'/resolve',headers=h('player','decline-001'),json={'accept':False}).status_code==200
    assert client.get('/wallet',headers=h()).json()['budget']==100000
    assert client.get('/wallet',headers=h()).json()['battle']==30
def test_unfunded(tmp_path):
    c=TestClient(create_app(tmp_path/'empty.db','a'*40,'b'*40))
    assert c.post('/draw/free',headers=h('player')).status_code==409
    assert c.get('/draws',headers=h()).json()==[]
def test_probabilities():
    p=RULES['prizes'];assert len(p)==33 and sum(x['free_ppm'] for x in p)==71830
    assert sum(sorted([x['custom_ppm'] for x in p],reverse=True)[:8])==303905

def test_pity_and_missed_days(client,monkeypatch):
    from datetime import datetime,timedelta,timezone
    base=datetime(2026,12,1,12,tzinfo=timezone(timedelta(hours=8)))
    monkeypatch.setattr('backend.app.secrets.randbelow',lambda n:n-1)
    for i in range(7):
        monkeypatch.setattr('backend.app.now',lambda i=i:base+timedelta(days=i*2))
        r=client.post('/draw/free',headers=h('player',f'pity-draw-{i}')).json()
        assert r['pity']==(i==6)
    assert r['prize']['id']=='G01' and r['misses']==0
    assert len(client.get('/orders',headers=h()).json())==1

def test_weekly_cap_and_new_week(client,monkeypatch):
    from datetime import datetime,timedelta,timezone
    base=datetime(2026,12,7,12,tzinfo=timezone(timedelta(hours=8)))
    for day in range(7):
        monkeypatch.setattr('backend.app.now',lambda day=day:base+timedelta(days=day))
        for i in range(3): match(client,day*3+i)
    assert client.get('/wallet',headers=h()).json()['battle']==400
    monkeypatch.setattr('backend.app.now',lambda:base+timedelta(days=7))
    assert match(client,100).json()['earned']==30

def test_restart(tmp_path):
    path=tmp_path/'persist.db'; a=TestClient(create_app(path,'a'*40,'b'*40,100000))
    assert match(a,1).json()['earned']==30
    b=TestClient(create_app(path,'a'*40,'b'*40,0))
    assert b.get('/wallet',headers=h()).json()['battle']==30
    assert b.get('/wallet',headers=h()).json()['promo']==50
    assert b.get('/wallet',headers=h()).json()['budget']==100000
    assert match(b,1).json()['earned']==30
    assert len(b.get('/ledger',headers=h()).json())==2

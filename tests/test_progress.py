from concurrent.futures import ThreadPoolExecutor
from datetime import datetime,timedelta,timezone
import pytest
from fastapi.testclient import TestClient
from backend.app import create_app

@pytest.fixture
def c(tmp_path): return TestClient(create_app(tmp_path/'test.db','a'*40,'b'*40,100000))
def h(role='player',key='request-default'): return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key}
def post(c,path,body=None,key='request-default',role='player'): return c.post(path,json=body,headers=h(role,key))
def read(c): return c.get('/progress',headers=h()).json()
def achievement(c,code): return next(a for a in read(c)['achievements'] if a['code']==code)
def match(c,i,kills=100): return post(c,'/admin/matches',{'match_id':f'progress-match-{i}','kills':kills,'rank':1},f'match-request-{i}','admin')
def claim(c,key='claim-achievement'): return post(c,'/progress/achievements/kills100/claim',key=key)
def choose(c,slot='short',prize='G01',key='choose-wish'): return post(c,'/progress/wishes',{'slot':slot,'prize_id':prize},key)
def clock(monkeypatch,day=1): monkeypatch.setattr('backend.app.now',lambda:datetime(2026,12,day,12,tzinfo=timezone(timedelta(hours=8))))
def test_locked_and_authorization(c):
    assert c.get('/progress').status_code==401
    assert claim(c).status_code==409
    assert post(c,'/progress/achievements/kills100/claim',role='admin').status_code==403
    assert post(c,'/progress/achievements/missing/claim').status_code==404
    assert choose(c,prize='unknown').status_code==404
    assert choose(c,slot='other').status_code==422

def test_achievement_unique(c):
    match(c,1); assert achievement(c,'kills100')['claimable']==10
    r=claim(c); assert r.json()['credited']==10
    assert claim(c).json()==r.json()
    assert claim(c,'new-claim-key').status_code==409
    assert achievement(c,'kills100')['paid']==10

def test_partial_claim_respects_caps(c,monkeypatch):
    clock(monkeypatch);match(c,1);match(c,2)
    # 60 battle + 10 achievement + 10 next match =80 gross; locked remainder can wait.
    assert claim(c).json()['credited']==10
    assert match(c,3).json()['earned']==10
    clock(monkeypatch,2)
    for i in range(4,11): match(c,i)
    assert achievement(c,'kills1000')['claimable']==50
    assert post(c,'/progress/achievements/kills1000/claim',key='thousand-claim').status_code==409
    clock(monkeypatch,3);match(c,11);match(c,12)
    r=post(c,'/progress/achievements/kills1000/claim',key='thousand-partial')
    assert r.json()['credited']==20 and r.json()['remaining']==30
    clock(monkeypatch,4)
    assert post(c,'/progress/achievements/kills1000/claim',key='thousand-final').json()['credited']==30

def test_honor_ignores_spend_and_bonus(c,monkeypatch):
    clock(monkeypatch);match(c,1);match(c,2);match(c,3);clock(monkeypatch,2);match(c,4)
    before=read(c);assert before['stats']['lifetime']==110 and before['honor']['level']==2
    claim(c);post(c,'/shop/exchange',{'prize_id':'G01'},'exchange-item')
    after=read(c); assert after['honor']==before['honor'] and after['stats']['lifetime']==110

def test_concurrent_claim(c):
    match(c,1)
    with ThreadPoolExecutor(8) as pool: results=list(pool.map(lambda i:claim(c,f'claim-thread-{i}'),range(8)))
    assert sum(r.status_code==200 for r in results)==1
    assert achievement(c,'kills100')['paid']==10

def test_collection_only_awarded(c,monkeypatch):
    monkeypatch.setattr('backend.app.secrets.randbelow',lambda n:0)
    post(c,'/shop/exchange',{'prize_id':'G01'},'buy-candy'); assert read(c)['stats']['collection']==0
    post(c,'/draw/free',key='daily-free'); assert read(c)['stats']['collection']==1
    match(c,1)
    r=post(c,'/draw/custom',{'prize_ids':['G33']},'custom-1').json(); assert read(c)['stats']['collection']==1
    post(c,f"/draw/{r['draw_id']}/resolve",{'accept':False},'decline-prize'); assert read(c)['stats']['collection']==1
    r=post(c,'/draw/custom',{'prize_ids':['G33']},'custom-2').json()
    post(c,f"/draw/{r['draw_id']}/resolve",{'accept':True},'accept-prize'); assert read(c)['stats']['collection']==2

def test_wish_badges_are_per_slot(c):
    r=choose(c).json(); assert r['wishes'][0]['badges']==[25,50,75,100]
    assert choose(c,prize='G33',key='new-wish').json()['wishes'][0]['badges']==[25,50,75,100]
    assert read(c)['wishes'][0]['progress']==1
    assert c.get('/wallet',headers=h()).json()['promo']==50

def test_cash_principal_excluded_from_badges(c):
    fid='fee-progress-1';post(c,'/admin/fees',{'fee_id':fid,'cents':100000},'create-fee','admin')
    post(c,f'/fees/{fid}/choose',{'points':10000},'choose-fee')
    post(c,f'/admin/fees/{fid}/settle',{'expected_points':10000,'payment_ref':'fee-progress-payment'},'settle-fee','admin')
    w=choose(c,prize='G24').json()['wishes'][0];assert w['progress']==100 and w['badges']==[]
    assert read(c)['honor']['level']==1

def test_restart_and_schema_upgrade(tmp_path):
    import sqlite3
    path=tmp_path/'old.db'; a=TestClient(create_app(path,'a'*40,'b'*40,100000));match(a,1)
    with sqlite3.connect(path) as db:
        for table in ('achievement_claims','wishes','wish_badges'): db.execute('DROP TABLE '+table)
    b=TestClient(create_app(path,'a'*40,'b'*40));assert read(b)['stats']['lifetime']==30
    assert claim(b).json()['credited']==10;choose(b)
    d=TestClient(create_app(path,'a'*40,'b'*40));assert achievement(d,'kills100')['paid']==10 and len(read(d)['wishes'])==1

def test_unique_fulfilled_foods(c):
    match(c,1);match(c,2)
    for i in range(2):
        r=post(c,'/shop/exchange',{'prize_id':'G01'},f'order-food-{i}').json()
        assert read(c)['stats']['foods']==min(i,1)
        post(c,f"/admin/orders/{r['order_id']}/fulfill",key=f'fulfill-food-{i}',role='admin')
    assert read(c)['stats']['foods']==1


def test_wish_badge_is_snapshotted_before_later_spending(c):
    # A badge is a permanent milestone; the live wish percentage may later fall.
    choose(c,prize='G08')
    assert read(c)['wishes'][0]['badges']==[]
    # Three valid matches cross 25% using reward points only.
    for i in range(1,4):
        assert match(c,i,kills=20).status_code==200
    assert c.get('/wallet',headers=h()).json()['battle']+c.get('/wallet',headers=h()).json()['promo']>=113
    # Spend enough reward points to fall below the 25% live-progress line.
    for code in (9,10,11):
        assert post(c,'/game/cards/buy',{'code':code},f'wish-spend-{code}').status_code==200
    current=read(c)['wishes'][0]
    assert current['progress']<25
    assert current['badges']==[25]

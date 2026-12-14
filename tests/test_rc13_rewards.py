from fastapi.testclient import TestClient
from backend import app as module
import json, sqlite3


def h(role='player',key='request-rc13'):
    return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key}

def test_catalog_cap_and_monotone_odds():
    prizes=module.RULES['prizes']
    assert len(prizes)==33 and max(p['points'] for p in prizes)==2880
    assert all(0<p['points']<=2880 for p in prizes)
    for low in prizes:
        for high in prizes:
            if low['points']<high['points']:
                assert low['free_ppm']>high['free_ppm'] and low['custom_ppm']>high['custom_ppm']
    assert sum(p['free_ppm'] for p in prizes)==71614
    assert max(p['points'] for p in prizes)==module.LIMITS['reward_max_points']

def test_pool_funding_boundary(tmp_path,monkeypatch):
    c=TestClient(module.create_app(tmp_path/'fund.db','a'*40,'b'*40,2879))
    assert c.post('/draw/free',headers=h()).status_code==409
    assert c.post('/admin/fund',headers=h('admin'),json={'points':1}).status_code==200
    monkeypatch.setattr(module.secrets,'randbelow',lambda n:0)
    assert c.post('/draw/free',headers=h()).json()['prize']['id']=='G01'


def test_old_offer_original_budget_and_order_value(tmp_path,monkeypatch):
    path=tmp_path/'old.db'; c=TestClient(module.create_app(path,'a'*40,'b'*40,100000))
    # Simulate offers actually issued at the previous configured 20000-point price.
    old=module.PRIZES['G33']; monkeypatch.setitem(module.PRIZES,'G33',dict(old,points=20000))
    monkeypatch.setattr(module.secrets,'randbelow',lambda n:0)
    assert c.post('/admin/matches',headers=h('admin'),json={'match_id':'old-match-001','kills':20,'rank':1}).status_code==200
    draws=[]
    for i in range(2):
        draws.append(c.post('/draw/custom',headers=h(key=f'old-draw-{i}'),json={'prize_ids':['G33']}).json()['draw_id'])
    assert c.get('/wallet',headers=h('admin')).json()['budget']==60000
    monkeypatch.setitem(module.PRIZES,'G33',old)
    c=TestClient(module.create_app(path,'a'*40,'b'*40))
    assert c.post(f'/draw/{draws[0]}/resolve',headers=h(key='old-decline'),json={'accept':False}).status_code==200
    assert c.get('/wallet',headers=h('admin')).json()['budget']==80000
    reply=c.post(f'/draw/{draws[1]}/resolve',headers=h(key='old-accept'),json={'accept':True}).json()
    assert reply['state']=='awarded'
    assert c.get('/orders',headers=h()).json()[0]['points']==20000


def test_free_draw_seven_miss_pity_survives_restart(tmp_path,monkeypatch):
    from datetime import timedelta
    path=tmp_path/'pity.db'
    c=TestClient(module.create_app(path,'a'*40,'b'*40,100000))
    base=module.now()
    monkeypatch.setattr(module.secrets,'randbelow',lambda n:n-1)
    for day in range(6):
        monkeypatch.setattr(module,'now',lambda day=day:base+timedelta(days=day))
        result=c.post('/draw/free',headers=h(key=f'pity-miss-{day}'))
        assert result.status_code==200
        assert result.json()['prize'] is None
        assert result.json()['misses']==day+1
        c=TestClient(module.create_app(path,'a'*40,'b'*40))
    monkeypatch.setattr(module,'now',lambda:base+timedelta(days=6))
    pity=c.post('/draw/free',headers=h(key='pity-seventh')).json()
    assert pity['pity'] is True
    assert pity['prize']['id']=='G01'
    assert pity['misses']==0
    assert c.get('/wallet',headers=h('admin','pity-admin-wallet')).json()['misses']==0


def test_custom_draw_keeps_unselected_probability_as_miss_and_charges_only_on_accept(tmp_path,monkeypatch):
    c=TestClient(module.create_app(tmp_path/'custom-prob.db','a'*40,'b'*40,100000))
    assert c.post('/admin/matches',headers=h('admin','custom-prob-match'),
                  json={'match_id':'custom-prob-match','kills':20,'rank':1}).status_code==200
    before=c.get('/wallet',headers=h()).json()
    selected=['G06','G14','G15']
    expected=sum(module.PRIZES[x]['custom_ppm'] for x in selected)
    assert expected==20750
    monkeypatch.setattr(module.secrets,'randbelow',lambda n:n-1)
    miss=c.post('/draw/custom',headers=h(key='custom-prob-miss'),
                json={'prize_ids':selected}).json()
    assert miss['state']=='miss' and miss['prize'] is None
    assert c.get('/wallet',headers=h()).json()['battle']==before['battle']
    assert c.get('/wallet',headers=h()).json()['heart']==before['heart']
    assert c.get('/wallet',headers=h()).json()['promo']==before['promo']


def test_custom_draw_weekly_quota_and_claim_cost(tmp_path,monkeypatch):
    c=TestClient(module.create_app(tmp_path/'custom-quota.db','a'*40,'b'*40,100000))
    assert c.post('/admin/matches',headers=h('admin','custom-quota-match'),
                  json={'match_id':'custom-quota-match','kills':20,'rank':1}).status_code==200
    before=c.get('/wallet',headers=h()).json()
    monkeypatch.setattr(module.secrets,'randbelow',lambda n:0)
    selected=['G01']
    first=c.post('/draw/custom',headers=h(key='custom-quota-1'),json={'prize_ids':selected}).json()
    assert first['state']=='offer' and first['prize']['id']=='G01'
    assert c.get('/wallet',headers=h()).json()['battle']==before['battle']
    accepted=c.post(f"/draw/{first['draw_id']}/resolve",headers=h(key='custom-accept-1'),
                    json={'accept':True})
    assert accepted.status_code==200 and accepted.json()['state']=='awarded'
    assert c.get('/wallet',headers=h()).json()['battle']==before['battle']-20
    assert c.post('/admin/matches',headers=h('admin','custom-quota-match-2'),
                    json={'match_id':'custom-quota-match-2','kills':20,'rank':1}).status_code==200
    second=c.post('/draw/custom',headers=h(key='custom-quota-2'),json={'prize_ids':selected})
    assert second.status_code==200
    third=c.post('/draw/custom',headers=h(key='custom-quota-3'),json={'prize_ids':selected})
    assert third.status_code==409


def test_all_33_prize_prices_and_odds_match_v7_pages_12_13():
    expected=[
        (20,30000,150000),(50,12000,60000),(100,6000,30000),(150,4000,20000),
        (180,3333,16667),(250,2400,12000),(350,1714,8571),(450,1333,6667),
        (500,1200,6000),(600,1000,5000),(880,682,3409),(980,612,3061),
        (500,1200,6000),(600,1000,5000),(800,750,3750),(1200,347,1736),
        (680,882,4412),(980,612,3061),(850,706,3529),(1000,600,3000),
        (1300,273,1365),(1480,185,925),(1680,127,633),(1880,90,451),
        (1680,127,633),(1780,106,532),(1980,77,386),(2380,45,223),
        (2080,67,333),(2280,51,253),(2480,39,197),(2680,31,156),(2880,25,126)
    ]
    assert len(module.RULES['prizes'])==33
    actual=[(p['points'],p['free_ppm'],p['custom_ppm']) for p in module.RULES['prizes']]
    assert actual==expected
    assert sum(x[1] for x in actual)==71614

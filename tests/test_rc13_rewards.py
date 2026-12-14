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

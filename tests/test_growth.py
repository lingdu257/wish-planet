import json
import pytest
from fastapi.testclient import TestClient
from backend.app import create_app


@pytest.fixture
def c(tmp_path):
    return TestClient(create_app(tmp_path/'growth.db','a'*40,'b'*40,100000))


def h(role='player',key='growth-read'):
    return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key}


def post(c,path,body=None,key='growth-post',role='player'):
    return c.post(path,json=body,headers=h(role,key))


def events(c,**params):
    return c.get('/growth/events',params=params,headers=h()).json()['events']


def match(c,i,kills=0,rank=100):
    body={'match_id':f'growth-match-{i:04}','kills':kills,'rank':rank}
    return post(c,'/admin/matches',body,f'growth-match-key-{i:04}','admin')


def test_match_honor_and_idempotency_events(c,monkeypatch):
    from datetime import datetime,timedelta,timezone
    from backend import app as module
    day=datetime(2026,12,15,12,tzinfo=timezone(timedelta(hours=8)))
    monkeypatch.setattr(module,'now',lambda:day)
    first=match(c,1,20,1)
    assert first.status_code==200
    assert match(c,1,20,1).json()==first.json()
    day+=timedelta(days=1)
    assert match(c,2,20,1).status_code==200
    day+=timedelta(days=1)
    assert match(c,3,20,1).status_code==200
    day+=timedelta(days=1)
    assert match(c,4,20,1).status_code==200
    rows=events(c,limit=100)
    assert sum(x['event_type']=='match_settled' for x in rows)==4
    assert sum(x['event_type']=='honor_level_up' for x in rows)==1
    honor=next(x for x in rows if x['event_type']=='honor_level_up')
    assert honor['payload']['level']==2 and honor['payload']['title']=='白银护卫'
    assert post(c,'/growth/events',{},'growth-write').status_code==405


def test_wish_changes_and_achievement_claim_are_recorded(c):
    assert post(c,'/progress/wishes',{'slot':'short','prize_id':'G06'},'wish-first').status_code==200
    assert post(c,'/progress/wishes',{'slot':'short','prize_id':'G08'},'wish-second').status_code==200
    assert match(c,1,100,1).status_code==200
    result=post(c,'/progress/achievements/kills100/claim',{},'achievement-growth')
    assert result.status_code==200
    rows=events(c,limit=100)
    wishes=[x for x in rows if x['event_type']=='wish_changed']
    assert [x['payload']['prize_id'] for x in sorted(wishes,key=lambda x:x['id'])]==['G06','G08']
    claim=next(x for x in rows if x['event_type']=='achievement_claimed')
    assert claim['payload']=={'code':'kills100','points':10}


def test_prize_won_and_fulfilled_events_distinguish_states(c,monkeypatch):
    monkeypatch.setattr('backend.app.secrets.randbelow',lambda n:0)
    draw=post(c,'/draw/free',{},'growth-free-draw').json()
    assert draw['order_id']
    rows=events(c,limit=100)
    won=next(x for x in rows if x['event_type']=='prize_won')
    assert won['payload']['prize_id']==draw['prize']['id']
    assert not any(x['event_type']=='prize_fulfilled' for x in rows)
    result=post(c,f"/admin/orders/{draw['order_id']}/fulfill",{},'growth-fulfill','admin')
    assert result.status_code==200
    rows=events(c,limit=100)
    fulfilled=next(x for x in rows if x['event_type']=='prize_fulfilled')
    assert fulfilled['source_id']==draw['order_id']
    assert len([x for x in rows if x['event_type']=='prize_won'])==1


def test_rare_card_claim_and_contract_completion_events(c):
    for i in range(1,11): assert match(c,i).status_code==200
    claimed=post(c,'/game/cards/rare-claim',{'code':24},'growth-rare-claim')
    assert claimed.status_code==200
    card_id=claimed.json()['card_id']
    rows=events(c,limit=100)
    received=next(x for x in rows if x['event_type']=='card_received' and x['source_id']==card_id)
    rare=next(x for x in rows if x['event_type']=='rare_card_claimed')
    assert received['payload']['source']=='rare_milestone' and rare['payload']['code']==24


def test_growth_timeline_is_read_only_cursor_paged_and_immutable(c):
    for i in range(1,4): assert match(c,i).status_code==200
    first=c.get('/growth/events',params={'limit':2},headers=h()).json()
    assert len(first['events'])==2 and first['next_cursor'] is not None
    second=c.get('/growth/events',params={'limit':2,'before':first['next_cursor']},headers=h()).json()
    assert len(second['events'])==2
    assert c.get('/growth/events',params={'limit':101},headers=h()).status_code==422
    assert c.post('/growth/events',headers=h()).status_code==405


def test_growth_event_rows_cannot_be_updated_or_deleted(tmp_path):
    import sqlite3
    path=tmp_path/'immutable.db'
    c=TestClient(create_app(path,'a'*40,'b'*40,100000))
    assert match(c,1).status_code==200
    with sqlite3.connect(path) as db:
        with pytest.raises(sqlite3.IntegrityError):
            db.execute("UPDATE growth_events SET payload='{}' WHERE id=1")
        with pytest.raises(sqlite3.IntegrityError):
            db.execute("DELETE FROM growth_events WHERE id=1")


def test_contract_challenge_and_vault_events_are_source_triggered(c):
    assert post(c,'/game/plans',{'match_id':'growth-match-0002','tier':1},'growth-contract-plan').status_code==200
    assert match(c,2,3,100).status_code==200
    assert match(c,3,0,100).status_code==200
    assert post(c,'/admin/game/offers',{'match_id':'growth-match-0003','level':1,'reason':'optional_challenge','task':0},'growth-offer','admin').status_code==200
    assert post(c,'/game/offers/growth-match-0003/choose',{'choice':'entertainment'},'growth-challenge-choose').status_code==200
    assert post(c,'/game/offers/growth-match-0003/finish',{'completed':True},'growth-challenge-finish').status_code==200
    assert match(c,4,0,100).status_code==200
    assert post(c,'/admin/game/offers',{'match_id':'growth-match-0004','level':2,'reason':'optional_challenge','task':12},'growth-vault-offer','admin').status_code==200
    chosen=post(c,'/game/offers/growth-match-0004/choose',{'choice':'virtual_collection'},'growth-vault-choose').json()
    assert post(c,'/game/plans',{'match_id':'growth-vault-0005','tier':0,'vault_id':chosen['virtual_collection']},'growth-vault-plan').status_code==200
    assert match(c,5,6,100).status_code==200
    rows=events(c,limit=100)
    assert any(x['event_type']=='contract_completed' for x in rows)
    assert any(x['event_type']=='challenge_completed' for x in rows)
    assert any(x['event_type']=='vault_restored' for x in rows)

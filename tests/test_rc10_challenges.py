"""RC10 client-facing challenge and virtual collection contracts."""
from fastapi.testclient import TestClient
from backend.app import create_app


def client(tmp_path):
    return TestClient(create_app(tmp_path/'rc10.db','a'*40,'b'*40,100000))


def headers(role, key):
    return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,
            'Idempotency-Key':key}


def get(c, path, role='player'):
    return c.get(path, headers=headers(role,'read-only')).json()


def post(c, path, role, key, body):
    return c.post(path, headers=headers(role,key), json=body)


def settle(c, mid, kills=6, rank=5):
    return post(c,'/admin/matches','admin','settle-'+mid,
                {'match_id':mid,'kills':kills,'rank':rank})


def offer(c, mid, level=2):
    return post(c,'/admin/game/offers','admin','offer-'+mid,
                {'match_id':mid,'level':level,'reason':'optional_challenge'})


def test_latest_match_and_unique_offer(tmp_path):
    c=client(tmp_path)
    assert c.get('/game/latest-match').status_code==401
    assert get(c,'/game/latest-match')=={'match':None,'can_offer':False}
    mid='rc10-match-0001'
    earned=settle(c,mid).json()['earned']
    latest=get(c,'/game/latest-match','admin')
    assert latest=={'match':{'id':mid,'kills':6,'rank':5,'earned':earned},'can_offer':True}
    first=offer(c,mid)
    assert first.status_code==200 and 12<=first.json()['task']<26
    assert offer(c,mid).json()==first.json()
    assert get(c,'/game/latest-match')['can_offer'] is False
    assert post(c,'/admin/game/offers','admin','new-offer-01',{'match_id':mid,'level':2,'reason':'optional_challenge'}).status_code==409
    assert settle(c,'rc10-match-0002').status_code==200
    assert get(c,'/game/latest-match')['match']['id']=='rc10-match-0002'
    assert get(c,'/game/offers')[0]['state']=='expired'


def test_decline_and_withdrawal_without_deductions(tmp_path):
    c=client(tmp_path); mid='rc10-match-0001'
    settle(c,mid); offer(c,mid)
    before=get(c,'/wallet')
    path=f'/game/offers/{mid}/choose'
    assert post(c,path,'admin','admin-choice',{'choice':'entertainment','shield':False}).status_code==403
    assert post(c,path,'player','player-decline',{'choice':'decline','shield':False}).json()['deduction']==0
    assert get(c,'/wallet')==before
    mid='rc10-match-0002';settle(c,mid);offer(c,mid)
    before=get(c,'/wallet')
    assert post(c,f'/game/offers/{mid}/choose','player','player-accept',{'choice':'entertainment','shield':False}).json()['state']=='accepted'
    assert post(c,f'/game/offers/{mid}/finish','player','player-withdraw',{'completed':False}).json()=={'state':'withdrawn','deduction':0}
    assert get(c,'/wallet')==before


def test_virtual_collection_recovery_and_free_release(tmp_path):
    c=client(tmp_path); mid='rc10-match-0001'
    settle(c,mid);offer(c,mid)
    before=get(c,'/wallet')
    result=post(c,f'/game/offers/{mid}/choose','player','collection-choice',{'choice':'virtual_collection','shield':False}).json()
    vid=result['virtual_collection']
    assert get(c,'/wallet')==before
    assert get(c,'/game/vault')[0]['level']=='N'
    nextid='rc10-match-0002'
    plan={'match_id':nextid,'tier':0,'vault_id':vid}
    assert post(c,'/game/plans','player','recover-plan',plan).json()['vault_goal']==[6,100]
    assert settle(c,nextid,5,5).json()['game']['vault_restored'] is False
    assert get(c,'/game/vault')[0]['state']=='open'
    before=get(c,'/wallet')
    assert post(c,f'/game/vault/{vid}/release','player','free-release',{}).json()['state']=='released'
    assert get(c,'/wallet')==before
    assert post(c,'/game/plans','player','recover-closed',{'match_id':'rc10-match-0003','tier':0,'vault_id':vid}).status_code==409

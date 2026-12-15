from fastapi.testclient import TestClient
from backend.app import create_app

def h(role='player',key='rc16-request'):
    return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key}
def post(c,path,role,key,body=None):
    return c.post(path,headers=h(role,key),json=body)
def setup(tmp_path):
    return TestClient(create_app(tmp_path/'rc16.db','a'*40,'b'*40,100000))
def truth(c):
    for i in range(5):
        assert post(c,'/admin/matches','admin',f'match-key-{i}',{'match_id':f'rc16-match-{i:04}','kills':0,'rank':100}).status_code==200
        r=post(c,'/spin/claim','player',f'claim-key-{i}').json()
        if r['kind']=='truth': return r
    raise AssertionError('truth group missing')

def test_second_wheel_preset_visible_and_one_shot(tmp_path):
    c=setup(tmp_path)
    assert post(c,'/spin/topic-preset','player','bad-preset',{'question':49}).status_code==403
    assert post(c,'/spin/topic-preset','admin','set-preset',{'question':18}).status_code==200
    assert c.get('/spin',headers=h()).json()['next_designated_question']==18
    r=truth(c)
    assert r['suggestion']==18 and r['question'] is None
    assert c.get('/spin',headers=h()).json()['next_designated_question'] is None
    mid=r['match_id']
    path=f'/spin/{mid}/topic'
    before=c.get('/wallet',headers=h()).json()
    asker=r['asker']
    wrong='player' if asker=='admin' else 'admin'
    right='admin' if asker=='admin' else 'player'
    assert post(c,path,wrong,'wrong-role',{'designated':True}).status_code==403
    out=post(c,path,right,'accept-topic',{'designated':True}).json()
    assert out['question']==18 and out['mode']=='designated'
    assert post(c,path,right,'accept-topic',{'designated':True}).json()==out
    assert post(c,path,right,'same-topic',{'designated':False}).json()==out
    assert c.get('/spin',headers=h('admin')).json()['history'][0]['question']==18
    assert c.get('/wallet',headers=h()).json()==before
    assert post(c,f'/spin/{mid}/finish','player','end-topic',{'completed':False}).status_code==200
    assert post(c,path,'player','closed-topic',{'replace':True}).status_code==409

def test_random_topic_does_not_apply_preset(tmp_path):
    c=setup(tmp_path)
    post(c,'/spin/topic-preset','admin','preset-two',{'question':49})
    r=truth(c);path='/spin/'+r['match_id']+'/topic'
    right='admin' if r['asker']=='admin' else 'player'
    out=post(c,path,right,'random-topic',{'designated':False}).json()
    assert out['mode']=='random' and 0<=out['question']<50
    out2=post(c,path,right,'replace-topic',{'replace':True}).json()
    assert out2['question']!=out['question'] and out2['mode']=='random'
    c=setup(tmp_path)
    assert c.get('/spin',headers=h()).json()['history'][0]['question']==out2['question']

def test_visible_recommendation_no_spend_and_stale_rejection(tmp_path):
    c=setup(tmp_path)
    path='/admin/wheel/preset'; choose='/wheel/recommend'
    assert post(c,path,'player','wrong-role',{'kind':'gift','value':'G33'}).status_code==403
    assert post(c,path,'admin','invalid-preset',{'kind':'gift','value':'not-real'}).status_code==409
    assert post(c,path,'admin','preset-one',{'kind':'gift','value':'G33'}).status_code==200
    feed=c.get('/wheel/recommendations',headers=h()).json()['categories']
    assert feed[0]['preset']['value']=='G33'
    assert post(c,choose,'player','stale-choice',{'kind':'gift','mode':'designated','expected':'G01'}).status_code==409
    before=c.get('/wallet',headers=h()).json()
    r=post(c,choose,'player','take-gift',{'kind':'gift','mode':'designated','expected':'G33'}).json()
    assert r['value']=='G33' and r['mode']=='designated'
    assert post(c,choose,'player','take-gift',{'kind':'gift','mode':'designated','expected':'G33'}).json()==r
    assert post(c,choose,'player','used-preset',{'kind':'gift','mode':'designated','expected':'G33'}).status_code==409
    assert c.get('/wallet',headers=h()).json()==before and c.get('/orders',headers=h()).json()==[]
    feed=c.get('/wheel/recommendations',headers=h('admin')).json()['categories']
    assert feed[0]['preset'] is None and feed[0]['latest']['value']=='G33'
    assert len(feed[0]['options'])==33 and len(feed[1]['options'])==6 and len(feed[4]['options'])==40
    assert post(c,choose,'player','no-inventory',{'kind':'card'}).status_code==409

def test_random_recommendation_ignores_admin_choice(tmp_path):
    c=setup(tmp_path)
    post(c,'/admin/wheel/preset','admin','preset-random',{'kind':'contract','value':'6'})
    r=post(c,'/wheel/recommend','player','random-contract',{'kind':'contract','mode':'random'}).json()
    assert r['mode']=='random' and r['value'] in [str(i) for i in range(1,7)]
    assert c.get('/game/plans',headers=h()).json()==[]
    assert c.get('/wheel/recommendations',headers=h()).json()['categories'][1]['preset'] is None


def test_truth_second_wheel_is_controlled_by_assigned_asker(tmp_path):
    import sqlite3
    path=tmp_path/'asker.db'
    c=TestClient(create_app(path,'a'*40,'b'*40,100000))
    assert post(c,'/admin/matches','admin','asker-match-0001',
                {'match_id':'asker-match-0001','kills':0,'rank':100}).status_code==200
    with sqlite3.connect(path) as db:
        db.execute("UPDATE match_spins SET kind='truth',asker='admin',points=0 WHERE match_id='asker-match-0001'")
    r=post(c,'/spin/claim','player','asker-claim-0001').json()
    assert r['kind']=='truth' and r['asker']=='admin'
    topic='/spin/asker-match-0001/topic'
    assert post(c,topic,'player','asker-wrong-player',{'designated':False}).status_code==403
    chosen=post(c,topic,'admin','asker-admin-choice',{'designated':False}).json()
    assert chosen['mode']=='random' and 0<=chosen['question']<50
    assert post(c,topic,'player','asker-player-replace',{'replace':True}).status_code==403
    assert post(c,'/spin/asker-match-0001/finish','player','asker-finish',{'completed':False}).status_code==200


def test_stale_inventory_preset_is_visible_and_can_be_cleared(tmp_path):
    import sqlite3
    path=tmp_path/'stale-preset.db'
    c=TestClient(create_app(path,'a'*40,'b'*40,100000))
    card_id='stale-card-0001'
    with sqlite3.connect(path) as db:
        db.execute("INSERT INTO game_cards VALUES(?,1,'owned','2026-W50','test',NULL)",(card_id,))
    assert post(c,'/admin/wheel/preset','admin','stale-preset-set',
                {'kind':'card','value':card_id}).status_code==200
    feed=c.get('/wheel/recommendations',headers=h('admin')).json()['categories']
    card=next(x for x in feed if x['kind']=='card')
    assert card['preset']['value']==card_id and card['preset_invalid'] is False
    with sqlite3.connect(path) as db:
        db.execute("UPDATE game_cards SET state='used' WHERE id=?",(card_id,))
    feed=c.get('/wheel/recommendations',headers=h('admin')).json()['categories']
    card=next(x for x in feed if x['kind']=='card')
    assert card['preset'] is None and card['preset_invalid'] is True
    assert post(c,'/wheel/recommend','player','stale-preset-reject',
                {'kind':'card','mode':'designated','expected':card_id}).status_code==409
    assert post(c,'/admin/wheel/preset','admin','stale-preset-clear',
                {'kind':'card','value':None}).status_code==200
    feed=c.get('/wheel/recommendations',headers=h('admin')).json()['categories']
    card=next(x for x in feed if x['kind']=='card')
    assert card['preset'] is None and card['preset_invalid'] is False

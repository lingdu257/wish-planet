from concurrent.futures import ThreadPoolExecutor
import pytest
from fastapi.testclient import TestClient
from backend.app import create_app

@pytest.fixture
def c(tmp_path): return TestClient(create_app(tmp_path/'test.db','a'*40,'b'*40,100000))
def headers(role,key): return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key}
def post(c,path,role='player',key='request-0001',data=None): return c.post(path,headers=headers(role,key),json=data)
def get(c,path): return c.get(path,headers=headers('player','read-only')).json()
def match(c,i=1,kills=10,rank=3,**extra): return post(c,'/admin/matches','admin',f'match-key-{i:04}',{'match_id':f'match-id-{i:04}','kills':kills,'rank':rank,**extra})
def plan(c,i=1,**extra): return post(c,'/game/plans',key=f'plan-key-{i:04}',data={'match_id':f'match-id-{i:04}',**extra})
def offer(c,i=1,level=2,task=12): return post(c,'/admin/game/offers','admin',f'offer-key-{i:04}',{'match_id':f'match-id-{i:04}','level':level,'reason':'optional_challenge','task':task})
def choose(c,i=1,choice='decline',**extra): return post(c,f'/game/offers/match-id-{i:04}/choose',key=f'choice-key-{i:04}',data={'choice':choice,**extra})
def buy(c,code,key='buy-card-001'): return post(c,'/game/cards/buy',key=key,data={'code':code})
def card(c,ident): return next(x for x in get(c,'/game/cards')['inventory'] if x['id']==ident)

def test_match_bonuses(c):
    assert match(c,kills=8,rank=8,grenades=2,squad_wipes=1).json()['earned']==14
    assert match(c,2,kills=4,grenades=1,squad_wipes=1).status_code==422

def test_streak_and_free_cards(c):
    assert match(c,1,kills=1,rank=1).json()['game']['streak_bonus']==0
    assert match(c,2,kills=1,rank=1).json()['game']['streak_bonus']==2
    assert match(c,3,kills=1,rank=1).json()['game']['streak_bonus']==3
    assert match(c,4,kills=1,rank=3).json()['game']['streak_bonus']==0
    assert len(get(c,'/game/cards')['inventory'])==2
    assert match(c,5,kills=1,rank=1).json()['game']['streak_bonus']==0

def test_buy_limits_and_balance(c):
    assert buy(c,9).status_code==409
    match(c,kills=20,rank=1)
    assert buy(c,5).status_code==200
    assert buy(c,23).status_code==409
    assert buy(c,9,'buy-boost-1').status_code==200
    assert buy(c,10,'buy-boost-2').status_code==200
    assert buy(c,11,'buy-boost-3').status_code==200
    assert buy(c,9,'buy-boost-4').status_code==409
    assert get(c,'/wallet')['heart']==0

def test_card_equipped_and_consumed(c):
    match(c,kills=10)
    ident=buy(c,9).json()['card_id']
    assert plan(c,2,card_id=ident).status_code==200
    assert plan(c,3,card_id=ident).status_code==409
    assert match(c,3).status_code==409
    r=match(c,2,kills=4,rank=8).json()
    assert r['game']['card_bonus']==4 and r['earned']==9
    assert card(c,ident)['state']=='used'
    assert plan(c,4,card_id=ident).status_code==409

def test_cap_no_waste(c):
    match(c,kills=20,rank=1)
    ident=buy(c,9).json()['card_id']; plan(c,2,card_id=ident)
    r=match(c,2,kills=20,rank=1).json()
    assert r['earned']==30 and r['game']['card_bonus']==0
    assert card(c,ident)['state']=='owned'

def test_cancel_plan(c):
    match(c,kills=10); ident=buy(c,9).json()['card_id']; plan(c,2,card_id=ident)
    assert post(c,'/game/plans/match-id-0002/cancel').status_code==200
    assert card(c,ident)['state']=='owned'
    assert post(c,'/game/plans/match-id-0002/cancel',key='cancel-again').status_code==409

def test_contract_no_automatic_penalty(c):
    plan(c,1,tier=3)
    r=match(c,kills=8,rank=10).json()
    assert r['game']['contract_success'] is True and r['game']['contract_bonus']==10
    before=get(c,'/wallet')['battle']; plan(c,2,tier=6)
    r=match(c,2,kills=0,rank=100).json()
    assert r['game']['contract_success'] is False and r['earned']==0
    assert get(c,'/wallet')['battle']==before

def test_offer_decline_and_replay(c):
    match(c); before=get(c,'/wallet')['battle']; assert offer(c).status_code==200
    assert post(c,'/game/offers/match-id-0001/choose','admin',data={'choice':'points'}).status_code==403
    assert choose(c).json()['state']=='declined'
    assert choose(c).json()['state']=='declined'
    assert get(c,'/wallet')['battle']==before
    assert post(c,'/game/offers/match-id-0001/choose',key='change-choice',data={'choice':'points'}).status_code==409

def test_shield_and_scope(c):
    match(c); ident=buy(c,1).json()['card_id']; plan(c,2,card_id=ident)
    match(c,2); assert offer(c,2).status_code==200
    before=get(c,'/wallet')['battle']
    assert choose(c,2,'points',shield=True).json()['deduction']==0
    assert get(c,'/wallet')['battle']==before and card(c,ident)['state']=='used'

def test_daily_deduction_cap(c):
    for i in range(1,4):
        match(c,i,20,1);offer(c,i,4,36)
        r=choose(c,i,'points').json()
        assert r['deduction']==[15,5,0][i-1]
    assert get(c,'/wallet')['battle']==60

def test_entertainment_withdrawal(c):
    match(c);offer(c);before=get(c,'/wallet')['battle']
    assert choose(c,choice='entertainment').json()['state']=='accepted'
    assert post(c,'/game/offers/match-id-0001/finish',data={'completed':False}).json()['state']=='withdrawn'
    assert get(c,'/wallet')['battle']==before

def test_virtual_collection_restore(c):
    match(c);offer(c);ident=choose(c,choice='virtual_collection').json()['virtual_collection']
    assert plan(c,2,vault_id=ident).status_code==200
    assert match(c,2,kills=5).json()['game']['vault_restored'] is False
    assert len(get(c,'/game/vault'))==1
    assert plan(c,3,vault_id=ident).status_code==200
    assert match(c,3,kills=6).json()['game']['vault_restored'] is True
    assert get(c,'/game/vault')[0]['state']=='restored'

def test_free_release(c):
    match(c);offer(c);ident=choose(c,choice='virtual_collection').json()['virtual_collection']
    assert post(c,f'/game/vault/{ident}/release').json()['state']=='released'
    assert plan(c,2,vault_id=ident).status_code==409

def test_offer_expiry(c):
    match(c);offer(c);match(c,2)
    assert choose(c,choice='points').status_code==409
    assert get(c,'/game/offers')[0]['state']=='expired'

def test_concurrent_cards(c):
    match(c,kills=20,rank=1)
    def f(i): return buy(c,9,f'buy-concurrent-{i}')
    with ThreadPoolExecutor(8) as pool: result=list(pool.map(f,range(8)))
    assert sum(r.status_code==200 for r in result)==3
    assert get(c,'/wallet')['battle']==15

def test_random_offer_is_fixed_on_replay(c):
    match(c)
    data={'match_id':'match-id-0001','level':2,'reason':'optional_challenge'}
    a=post(c,'/admin/game/offers','admin','random-offer',data)
    b=post(c,'/admin/game/offers','admin','random-offer',data)
    assert a.status_code==200 and 12<=a.json()['task']<26 and a.json()==b.json()
    assert post(c,'/admin/game/offers','admin','random-again',data).status_code==409

def test_heart_isolated_from_game_points(c):
    fid='fee-123456'
    assert post(c,'/admin/fees','admin','fee-create',{'fee_id':fid,'cents':1000}).status_code==200
    assert post(c,f'/fees/{fid}/choose',key='fee-choice',data={'points':100}).status_code==200
    assert post(c,f'/admin/fees/{fid}/settle','admin','fee-settle',{'expected_points':100,'payment_ref':'payment-123456'}).status_code==200
    assert buy(c,9).status_code==409
    match(c,kills=0,rank=100);offer(c,1,4,36)
    assert choose(c,choice='points').json()['deduction']==0
    assert get(c,'/wallet')['heart']==100


def test_streak_guard_preserves_streak_and_consumes_only_on_loss(c):
    assert match(c,1,kills=10,rank=1).status_code==200
    ident=buy(c,12,'buy-streak-guard').json()['card_id']
    assert plan(c,2,card_id=ident).status_code==200
    assert match(c,2,kills=1,rank=1).json()['game']['streak_guard_used'] is False
    assert card(c,ident)['state']=='owned'
    assert plan(c,3,card_id=ident).status_code==200
    result=match(c,3,kills=0,rank=100).json()
    assert result['game']['streak_guard_used'] is True
    assert result['earned']==0 and card(c,ident)['state']=='used'
    assert match(c,4,kills=1,rank=1).json()['game']['streak_bonus']==3

@pytest.mark.parametrize('kills,restored,used',[(4,False,False),(5,True,True),(6,True,False)])
def test_collection_discount_applies_only_when_needed(c,kills,restored,used):
    match(c,1,kills=10)
    assert offer(c).status_code==200
    vid=choose(c,choice='virtual_collection').json()['virtual_collection']
    ident=buy(c,13,'buy-vault-discount').json()['card_id']
    assert plan(c,2,card_id=ident).status_code==409
    p=plan(c,3,vault_id=vid,card_id=ident)
    assert p.status_code==200 and p.json()['vault_goal']==[5,100]
    result=match(c,3,kills=kills,rank=100).json()
    assert result['game']['vault_restored'] is restored
    assert result['game']['vault_discount_used'] is used
    assert card(c,ident)['state']==('used' if used else 'owned')

def test_collection_discount_cancel_returns_card(c):
    match(c);offer(c)
    vid=choose(c,choice='virtual_collection').json()['virtual_collection']
    ident=buy(c,13,'buy-discount-cancel').json()['card_id']
    assert plan(c,2,vault_id=vid,card_id=ident).status_code==200
    assert post(c,'/game/plans/match-id-0002/cancel',key='cancel-discount-plan').status_code==200
    assert card(c,ident)['state']=='owned'

def test_v7_base_card_and_challenge_catalog(c):
    rules=get(c,'/rules')
    assert len(rules['cards'])==23
    assert [len(x) for x in rules['penalties']]==[12,14,10,4]
    assert rules['penalties'][0][7]=='游戏内观察员'
    catalog=get(c,'/game/cards')['catalog']
    assert catalog[11]['purchasable'] and catalog[12]['purchasable']
    assert not catalog[14]['purchasable']
    assert not catalog[22]['purchasable']


def test_rare_catalog_is_visible_but_not_sold(c):
    rare=get(c,'/rules')['rare_cards']
    assert len(rare)==8 and len({r['id'] for r in rare})==8
    assert [r['rarity'] for r in rare]==['SR','SR','SSR','SSR','SSR','SSR','UR','UR']
    assert all(not r['paid'] for r in rare)
    assert {r['id'] for r in rare if r['availability']=='milestone_only'}=={'R01','R02','R03','R04','R05','R06','R07','R08'}
    assert buy(c,24,'rare-not-sold').status_code==422


def test_shop_discount_reserves_full_budget_and_returns_on_cancel(c):
    match(c,1,kills=12,rank=3)
    ident=buy(c,14,'shop-card-buy').json()['card_id']
    before=get(c,'/wallet')
    budget=c.get('/wallet',headers=headers('admin','budget-read')).json()['budget']
    assert plan(c,2,card_id=ident).status_code==409
    body={'prize_id':'G01','expected_price':18,'expected_heart':0,'discount_card_id':ident}
    assert post(c,'/shop/exchange',key='shop-discount-stale',data=dict(body,expected_price=20)).status_code==409
    assert card(c,ident)['state']=='owned'
    first=post(c,'/shop/exchange',key='shop-discount-first',data=body)
    assert first.status_code==200
    out=first.json(); oid=out['order_id']
    assert out['discount']==2 and out['price']==18
    assert post(c,'/shop/exchange',key='shop-discount-first',data=body).json()==out
    assert card(c,ident)['state']=='reserved'
    assert post(c,'/shop/exchange',key='shop-discount-second',data=body).status_code==409
    assert c.get('/wallet',headers=headers('admin','budget-read')).json()['budget']==budget-20
    assert get(c,'/wallet')['promo']==before['promo']-18
    assert post(c,f'/orders/{oid}/cancel',key='shop-discount-cancel').status_code==200
    assert get(c,'/wallet')==before and card(c,ident)['state']=='owned'
    assert c.get('/wallet',headers=headers('admin','budget-read')).json()['budget']==budget
    oid=post(c,'/shop/exchange',key='shop-discount-again',data=body).json()['order_id']
    assert post(c,f'/admin/orders/{oid}/fulfill','admin','shop-discount-fulfill').status_code==200
    assert card(c,ident)['state']=='used'
    assert post(c,f'/orders/{oid}/cancel',key='shop-discount-late-cancel').status_code==409
    assert sum(row['amount'] for row in c.get('/admin/budget-ledger',headers=headers('admin','budget-ledger-read')).json())==budget-20


def test_shop_discount_cap_with_principal(c):
    match(c,1,kills=20,rank=1)
    ident=buy(c,14,'coupon-cap-buy').json()['card_id']
    fid='coupon-fee-001'
    assert post(c,'/admin/fees','admin','coupon-fee-create',{'fee_id':fid,'cents':5000}).status_code==200
    assert post(c,f'/fees/{fid}/choose',key='coupon-fee-choice',data={'points':500}).status_code==200
    assert post(c,f'/admin/fees/{fid}/settle','admin','coupon-fee-settle',{'expected_points':500,'payment_ref':'coupon-external-pay'}).status_code==200
    before=get(c,'/wallet')
    principal=420-before['battle']-before['promo']
    budget=c.get('/wallet',headers=headers('admin','budget-before')).json()['budget']
    body={'prize_id':'G08','use_heart':True,'expected_price':420,'expected_heart':principal,'discount_card_id':ident}
    result=post(c,'/shop/exchange',key='coupon-principal',data=body)
    assert result.status_code==200 and result.json()['discount']==30
    assert result.json()['heart_used']==principal
    assert c.get('/wallet',headers=headers('admin','budget-after')).json()['budget']==budget-450+principal
    oid=result.json()['order_id']
    assert post(c,f'/orders/{oid}/cancel',key='coupon-principal-cancel').status_code==200
    assert get(c,'/wallet')==before and card(c,ident)['state']=='owned'
    assert c.get('/wallet',headers=headers('admin','budget-end')).json()['budget']==budget


def test_lucky_chest_task_is_free_fixed_and_consumed_only_for_actual_reward(c,monkeypatch):
    monkeypatch.setattr('backend.game.randbelow',lambda n:0)
    result=match(c,1,kills=20,rank=1).json()
    ident=next(d['id'] for d in result['game']['drops'] if d['code']==15)
    task=card(c,ident)
    assert (task['task_reward'],task['task_kills'],task['task_rank'])==(8,5,100)
    assert buy(c,15,'cannot-buy-lucky').status_code==409
    assert plan(c,2,card_id=ident,tier=1).status_code==409
    assert plan(c,3,card_id=ident).json()['card_task']=={'reward':8,'kills':5,'rank':100}
    assert post(c,'/game/plans/match-id-0003/cancel',key='lucky-cancel-plan').status_code==200
    assert card(c,ident)['task_reward']==8 and card(c,ident)['state']=='owned'
    assert plan(c,4,card_id=ident).status_code==200
    failed=match(c,4,kills=4,rank=100).json()
    assert failed['game']['card_task_success'] is False and card(c,ident)['state']=='owned'
    assert plan(c,5,card_id=ident).status_code==200
    success=match(c,5,kills=5,rank=100).json()
    assert success['game']['card_bonus']==8 and success['earned']==13
    assert card(c,ident)['state']=='used'
    result=match(c,6,kills=20,rank=1).json()
    assert all(d['code']!=15 for d in result['game']['drops'])


def test_ssr_collection_explicit_choice_restore_and_release(c):
    match(c,1,kills=12)
    offer(c,1,2,12)
    assert choose(c,1,'virtual_collection_ssr').status_code==422
    assert choose(c,1,'decline').status_code==200
    match(c,2,kills=12)
    assert offer(c,2,4,36).status_code==200
    before=get(c,'/wallet')
    created=choose(c,2,'virtual_collection_ssr')
    assert created.status_code==200
    vid=created.json()['virtual_collection']
    assert get(c,'/wallet')==before
    v=next(v for v in get(c,'/game/vault') if v['id']==vid)
    assert v['level']=='SSR' and v['state']=='open'
    assert plan(c,3,vault_id=vid).json()['vault_goal']==[12,1]
    assert match(c,3,kills=12,rank=2).json()['game']['vault_restored'] is False
    assert plan(c,4,vault_id=vid).status_code==200
    assert match(c,4,kills=11,rank=1).json()['game']['vault_restored'] is False
    assert plan(c,5,vault_id=vid).status_code==200
    assert match(c,5,kills=12,rank=1).json()['game']['vault_restored'] is True
    assert next(v for v in get(c,'/game/vault') if v['id']==vid)['state']=='restored'


def test_ssr_discount_requires_win_and_nine_eliminations(c):
    match(c,1,kills=12)
    offer(c,1,4,36)
    vid=choose(c,1,'virtual_collection_ssr').json()['virtual_collection']
    ident=buy(c,13,'ssr-discount-buy').json()['card_id']
    assert plan(c,2,vault_id=vid,card_id=ident).json()['vault_goal']==[9,1]
    assert match(c,2,kills=9,rank=2).json()['game']['vault_restored'] is False
    assert card(c,ident)['state']=='owned'
    assert plan(c,3,vault_id=vid,card_id=ident).status_code==200
    result=match(c,3,kills=9,rank=1).json()
    assert result['game']['vault_restored'] is True
    assert result['game']['vault_discount_used'] is True
    assert card(c,ident)['state']=='used'


def reward_action(c,ident,key,**body):
    return post(c,'/game/reward-actions',key=key,data={'card_id':ident,**body})


def reward_task(c,ident):
    return next(x for x in get(c,'/game/cards')['reward_tasks'] if x['id']==ident)


def test_rebirth_retries_original_failed_contract_once(c):
    assert match(c,1,kills=12).status_code==200
    ident=buy(c,5,'rebirth-purchase').json()['card_id']
    second=buy(c,5,'rebirth-purchase-2').json()['card_id']
    assert plan(c,2,tier=3).status_code==200
    assert match(c,2,kills=0,rank=100).json()['game']['contract_success'] is False
    before=get(c,'/wallet')
    assert plan(c,3,card_id=ident).status_code==409
    assert reward_action(c,ident,'rebirth-invalid',source_match='match-id-0001').status_code==409
    body={'source_match':'match-id-0002'}
    assert post(c,'/game/reward-actions','admin','rebirth-admin',{'card_id':ident,**body}).status_code==403
    out=reward_action(c,ident,'rebirth-use',**body)
    assert out.status_code==200
    data=out.json();tid=data['task_id']
    assert data['tier']==3 and card(c,ident)['state']=='used'
    assert reward_action(c,ident,'rebirth-use',**body).json()==data
    assert reward_action(c,second,'rebirth-duplicate',**body).status_code==409
    assert plan(c,4,reward_task_id=tid,tier=1).status_code==422
    assert plan(c,5,reward_task_id=tid).status_code==200
    assert reward_task(c,tid)['state']=='reserved'
    assert post(c,f'/game/reward-tasks/{tid}/release',key='rebirth-release-early').status_code==409
    assert post(c,'/game/plans/match-id-0005/cancel',key='rebirth-cancel').status_code==200
    assert reward_task(c,tid)['state']=='ready'
    assert get(c,'/wallet')==before
    assert plan(c,6,reward_task_id=tid).status_code==200
    final=match(c,6,kills=8,rank=100).json()
    assert final['game']['reward_task']['success'] is True
    assert final['game']['reward_task']['bonus']==10
    assert final['earned']==18 and reward_task(c,tid)['state']=='completed'
    assert reward_action(c,second,'rebirth-duplicate-final',**body).status_code==409
    assert card(c,second)['state']=='owned'


def test_amnesty_and_task_change_preserve_free_exit(c):
    match(c,1,kills=12);offer(c,1)
    amnesty=buy(c,6,'amnesty-purchase').json()['card_id']
    change=buy(c,7,'change-purchase').json()['card_id']
    other=buy(c,7,'change-purchase-2').json()['card_id']
    assert reward_action(c,amnesty,'amnesty-before-choice',source_match='match-id-0001').status_code==409
    assert choose(c,1,'entertainment').status_code==200
    before=get(c,'/wallet')
    tid=reward_action(c,amnesty,'amnesty-use',source_match='match-id-0001').json()['task_id']
    assert get(c,'/game/offers')[0]['state']=='withdrawn'
    assert reward_task(c,tid)['tier']==1
    assert reward_action(c,change,'change-same',task_id=tid,tier=1).status_code==409
    assert card(c,change)['state']=='owned'
    assert reward_action(c,change,'change-new',task_id=tid,tier=3).status_code==200
    assert reward_task(c,tid)['tier']==3 and card(c,change)['state']=='used'
    assert reward_action(c,other,'change-again',task_id=tid,tier=2).status_code==409
    assert post(c,f'/game/reward-tasks/{tid}/release',key='amnesty-release').status_code==200
    assert reward_task(c,tid)['state']=='released' and get(c,'/wallet')==before
    assert card(c,other)['state']=='owned'
    match(c,2,kills=0,rank=100);offer(c,2)
    assert choose(c,2,'entertainment').status_code==200
    before=get(c,'/wallet')
    assert post(c,'/game/offers/match-id-0002/finish',key='free-exit',data={'completed':False}).status_code==200
    assert get(c,'/wallet')==before


def test_upgrade_reward_task_is_optional_and_capped(c):
    match(c,1,kills=12);offer(c,1,4,36)
    ident=buy(c,8,'upgrade-buy').json()['card_id']
    assert choose(c,1,'entertainment').status_code==200
    tid=reward_action(c,ident,'upgrade-use',source_match='match-id-0001').json()['task_id']
    assert get(c,'/game/offers')[0]['state']=='upgraded'
    assert reward_task(c,tid)['tier']==4
    assert plan(c,2,reward_task_id=tid).status_code==200
    result=match(c,2,kills=10,rank=3).json()
    assert result['game']['reward_task']['success'] is True
    assert result['game']['reward_task']['bonus']==15
    assert result['earned']==30
    assert reward_task(c,tid)['state']=='completed'


def test_reward_task_failure_no_deduction_or_duplicate(c):
    match(c,1,kills=12);offer(c,1,2,12)
    ident=buy(c,8,'failed-upgrade-buy').json()['card_id']
    choose(c,1,'entertainment')
    tid=reward_action(c,ident,'failed-upgrade-use',source_match='match-id-0001').json()['task_id']
    assert plan(c,2,reward_task_id=tid).status_code==200
    before=get(c,'/wallet')
    result=match(c,2,kills=0,rank=100).json()
    assert result['game']['reward_task']['success'] is False and result['earned']==0
    assert reward_task(c,tid)['state']=='failed' and get(c,'/wallet')==before
    assert plan(c,3,reward_task_id=tid).status_code==409


def test_change_lucky_chest_goal_once_without_rerolling_on_cancel(c,monkeypatch):
    monkeypatch.setattr('backend.game.randbelow',lambda n:0)
    ident=next(d['id'] for d in match(c,1,kills=20,rank=1).json()['game']['drops'] if d['code']==15)
    first=buy(c,7,'lucky-change-buy').json()['card_id']
    second=buy(c,7,'lucky-change-buy-2').json()['card_id']
    assert reward_action(c,first,'lucky-change-same',task_id=ident,tier=1).status_code==409
    assert card(c,first)['state']=='owned'
    assert plan(c,2,card_id=ident).status_code==200
    assert reward_action(c,first,'lucky-change-reserved',task_id=ident,tier=2).status_code==409
    assert post(c,'/game/plans/match-id-0002/cancel',key='lucky-change-cancel').status_code==200
    out=reward_action(c,first,'lucky-change-use',task_id=ident,tier=2)
    assert out.status_code==200
    assert out.json()['goal']=={'kills':8,'rank':100,'bonus':11}
    assert card(c,first)['state']=='used'
    assert card(c,ident)['task_changed']==1
    assert reward_action(c,second,'lucky-change-again',task_id=ident,tier=3).status_code==409
    assert card(c,second)['state']=='owned'
    assert plan(c,3,card_id=ident).json()['card_task']=={'reward':11,'kills':8,'rank':100}
    assert post(c,'/game/plans/match-id-0003/cancel',key='lucky-change-cancel2').status_code==200
    assert card(c,ident)['task_reward']==11


def test_reward_task_persists_after_restart(tmp_path):
    db=tmp_path/'reward-task.db'
    first=TestClient(create_app(db,'a'*40,'b'*40,100000))
    match(first,1,kills=12)
    ident=buy(first,5,'persist-rebirth-buy').json()['card_id']
    assert plan(first,2,tier=2).status_code==200
    match(first,2,kills=0,rank=100)
    tid=reward_action(first,ident,'persist-rebirth-use',source_match='match-id-0002').json()['task_id']
    assert plan(first,3,reward_task_id=tid).json()['reward_task']['state']=='reserved'
    second=TestClient(create_app(db,'a'*40,'b'*40,0))
    assert reward_task(second,tid)['state']=='reserved'
    assert match(second,3,kills=5,rank=100).json()['game']['reward_task']['bonus']==5
    assert reward_task(second,tid)['state']=='completed'
    assert card(second,ident)['state']=='used'


def rare_claim(c,code,key):
    return post(c,'/game/cards/rare-claim',key=key,data={'code':code})

def test_rare_gold_real_milestone_once_and_effect(tmp_path):
    db=tmp_path/'rare-gold.db'
    c=TestClient(create_app(db,'a'*40,'b'*40,100000))
    assert rare_claim(c,24,'rare-before-goal').status_code==409
    assert post(c,'/game/cards/rare-claim','admin','rare-admin-forbidden',{'code':24}).status_code==403
    for i in range(1,11):
        assert match(c,i,kills=0,rank=100).status_code==200
    before=get(c,'/wallet')
    assert next(x for x in get(c,'/game/cards')['rare_catalog'] if x['code']==24)['claimable']
    out=rare_claim(c,24,'rare-gold-claim')
    assert out.status_code==200
    ident=out.json()['card_id']
    assert get(c,'/wallet')==before
    assert rare_claim(c,24,'rare-gold-claim').json()==out.json()
    assert rare_claim(c,24,'rare-gold-replay').status_code==409
    assert plan(c,11,card_id=ident).status_code==200
    assert match(c,11,kills=0,rank=100).json()['game']['card_bonus']==0
    assert card(c,ident)['state']=='owned'
    assert plan(c,12,card_id=ident).status_code==200
    c=TestClient(create_app(db,'a'*40,'b'*40,0))
    result=match(c,12,kills=4,rank=100).json()
    assert result['earned']==8 and result['game']['card_bonus']==4
    assert card(c,ident)['state']=='used'
    assert rare_claim(c,24,'rare-after-use').status_code==409


def test_starlight_rare_guard(c,monkeypatch):
    monkeypatch.setitem(__import__('backend.game',fromlist=['RARE_MILESTONES']).RARE_MILESTONES,25,1)
    match(c,1,kills=0,rank=1)
    ident=rare_claim(c,25,'rare-guard-claim').json()['card_id']
    assert plan(c,2,card_id=ident).status_code==200
    assert match(c,2,kills=0,rank=100).json()['game']['streak_guard_used']
    assert card(c,ident)['state']=='used'
    assert match(c,3,kills=0,rank=1).json()['game']['streak_bonus']==2


@pytest.mark.parametrize('code,prize,price,discount',[(29,'G01',16,4),(31,'G01',0,20)])
def test_rare_coupons_atomic_free_or_discounted_order(c,monkeypatch,code,prize,price,discount):
    monkeypatch.setitem(__import__('backend.game',fromlist=['RARE_MILESTONES']).RARE_MILESTONES,code,1)
    match(c,1,kills=0,rank=100)
    ident=rare_claim(c,code,'rare-coupon-claim').json()['card_id']
    before=get(c,'/wallet')
    budget=c.get('/wallet',headers=headers('admin','read-budget')).json()['budget']
    assert plan(c,2,card_id=ident).status_code==409
    body={'prize_id':prize,'discount_card_id':ident,'expected_price':price,'expected_heart':0}
    r=post(c,'/shop/exchange',key='rare-coupon-order',data=body)
    assert r.status_code==200 and r.json()['discount']==discount
    oid=r.json()['order_id']
    assert card(c,ident)['state']=='reserved'
    assert post(c,'/shop/exchange',key='rare-coupon-double',data=body).status_code==409
    assert get(c,'/wallet')['promo']==before['promo']-price
    assert c.get('/wallet',headers=headers('admin','read-budget')).json()['budget']==budget-20
    assert post(c,f'/orders/{oid}/cancel',key='rare-coupon-cancel').status_code==200
    assert get(c,'/wallet')==before and card(c,ident)['state']=='owned'
    assert c.get('/wallet',headers=headers('admin','read-budget')).json()['budget']==budget
    oid=post(c,'/shop/exchange',key='rare-coupon-reorder',data=body).json()['order_id']
    assert post(c,f'/admin/orders/{oid}/fulfill','admin','rare-coupon-fulfill').status_code==200
    assert card(c,ident)['state']=='used'
    assert rare_claim(c,code,'rare-coupon-reclaim').status_code==409


def test_double_contract_distinct_goals_and_no_extra_reward_return(c,monkeypatch):
    monkeypatch.setitem(__import__('backend.game',fromlist=['RARE_MILESTONES']).RARE_MILESTONES,26,1)
    match(c,1,kills=0,rank=100)
    ident=rare_claim(c,26,'rare-double-claim').json()['card_id']
    assert plan(c,2,tier=1,card_id=ident,extra_tier=1).status_code==422
    assert plan(c,3,tier=1,extra_tier=2).status_code==422
    assert plan(c,4,tier=1,card_id=ident).status_code==422
    assert plan(c,5,tier=1,card_id=ident,extra_tier=3).status_code==200
    result=match(c,5,kills=3,rank=100).json()
    assert result['game']['contract_bonus']==3 and result['game']['second_contract']['success'] is False
    assert card(c,ident)['state']=='owned'
    assert plan(c,6,tier=1,card_id=ident,extra_tier=2).status_code==200
    assert post(c,'/game/plans/match-id-0006/cancel',key='rare-double-cancel').status_code==200
    assert card(c,ident)['state']=='owned'
    assert plan(c,7,tier=1,card_id=ident,extra_tier=2).status_code==200
    result=match(c,7,kills=5,rank=100).json()
    assert result['earned']==13
    assert result['game']['second_contract']=={'tier':2,'success':True,'bonus':5}
    assert card(c,ident)['state']=='used'


def test_dream_chest_free_single_open_and_replay(c,monkeypatch):
    monkeypatch.setitem(__import__('backend.game',fromlist=['RARE_MILESTONES']).RARE_MILESTONES,30,1)
    monkeypatch.setattr('backend.game.randbelow',lambda n:0)
    match(c,1,kills=0,rank=100)
    ident=rare_claim(c,30,'rare-dream-claim').json()['card_id']
    before=get(c,'/wallet')
    body={'card_id':ident}
    assert plan(c,2,card_id=ident).status_code==409
    assert post(c,'/game/cards/rare-open','admin','rare-dream-admin',body).status_code==403
    r=post(c,'/game/cards/rare-open',key='rare-dream-open',data=body)
    assert r.status_code==200
    assert r.json()['code']==1
    assert r.json()['options'][0]['code']==1
    assert r.json()['name']==r.json()['options'][0]['label']
    assert card(c,ident)['state']=='used'
    assert card(c,r.json()['card_id'])['source']=='rare_chest'
    assert post(c,'/game/cards/rare-open',key='rare-dream-open',data=body).json()==r.json()
    assert post(c,'/game/cards/rare-open',key='rare-dream-again',data=body).status_code==409
    assert get(c,'/wallet')==before


def test_queen_selects_any_catalog_challenge_and_returns_if_incomplete(c,monkeypatch):
    monkeypatch.setitem(__import__('backend.game',fromlist=['RARE_MILESTONES']).RARE_MILESTONES,27,1)
    match(c,1,kills=0,rank=100)
    ident=rare_claim(c,27,'rare-queen-claim').json()['card_id']
    assert plan(c,2,card_id=ident).status_code==422
    assert plan(c,3,card_id=ident,challenge_task=40).status_code==422
    assert plan(c,4,card_id=ident,tier=1,challenge_task=0).status_code==422
    assert plan(c,5,challenge_task=1).status_code==422
    assert plan(c,6,card_id=ident,challenge_task=39).status_code==200
    before=get(c,'/wallet')
    out=match(c,6,kills=0,rank=100,social_completed=False).json()
    assert out['game']['queen_task']=={'task':39,'completed':False}
    assert card(c,ident)['state']=='owned' and get(c,'/wallet')==before
    assert plan(c,7,card_id=ident,challenge_task=0).status_code==200
    assert get(c,'/game/plans')[0]['challenge_task']==0
    assert post(c,'/game/plans/match-id-0007/cancel',key='queen-cancel').status_code==200
    assert card(c,ident)['state']=='owned'
    assert plan(c,8,card_id=ident,challenge_task=17).status_code==200
    assert match(c,8,kills=0,rank=100,social_completed=True).json()['game']['queen_task']=={'task':17,'completed':True}
    assert card(c,ident)['state']=='used' and get(c,'/wallet')==before


def test_truth_reversal_requires_both_participants_and_returns_on_decline(tmp_path,monkeypatch):
    import sqlite3
    monkeypatch.setitem(__import__('backend.game',fromlist=['RARE_MILESTONES']).RARE_MILESTONES,28,1)
    db=tmp_path/'rare-truth.db'
    c=TestClient(create_app(db,'a'*40,'b'*40,100000))
    match(c,1,kills=0,rank=100)
    ident=rare_claim(c,28,'rare-truth-claim').json()['card_id']
    def open_truth(i):
        if i!=1: match(c,i,kills=0,rank=100)
        mid=f'match-id-{i:04}'
        with sqlite3.connect(db) as conn:
            conn.execute("UPDATE match_spins SET kind='truth',asker='admin',points=0 WHERE match_id=?",(mid,))
        result=post(c,'/spin/claim',key=f'rare-truth-spin-{i}').json()
        assert result['match_id']==mid
        return '/spin/'+mid
    path=open_truth(1)
    before=get(c,'/wallet')
    body={'action':'request','card_id':ident}
    assert post(c,path+'/reverse','admin','rare-reverse-admin-request',body).status_code==403
    assert post(c,path+'/reverse',key='rare-reverse-ask-1',data=body).json()['reversal_state']=='pending'
    assert card(c,ident)['state']=='reserved'
    assert post(c,path+'/reverse',key='rare-reverse-self',data={'action':'accept'}).status_code==403
    assert post(c,path+'/reverse','admin','rare-reverse-reject',{'action':'decline'}).json()['reversal_state']=='declined'
    assert card(c,ident)['state']=='owned'
    assert post(c,path+'/reverse',key='rare-reverse-reask',data=body).status_code==409
    path=open_truth(2)
    assert post(c,path+'/reverse',key='rare-reverse-ask-2',data=body).status_code==200
    assert post(c,path+'/finish',key='rare-reverse-finish',data={'completed':False}).status_code==200
    assert card(c,ident)['state']=='owned'
    path=open_truth(3)
    assert post(c,path+'/reverse',key='rare-reverse-ask-3',data=body).status_code==200
    c=TestClient(create_app(db,'a'*40,'b'*40,0))
    result=post(c,path+'/reverse','admin','rare-reverse-confirm',{'action':'accept'})
    assert result.status_code==200 and result.json()['asker']=='player'
    assert result.json()['reversal_state']=='accepted' and card(c,ident)['state']=='used'
    assert post(c,path+'/topic','admin','old-asker-rejected',{'designated':False}).status_code==403
    assert post(c,path+'/topic',key='new-asker-topic',data={'designated':False}).status_code==200
    assert get(c,'/wallet')==before


@pytest.mark.parametrize('tier,kills,rank,bonus',[
    (1,3,100,3),(2,5,100,5),(3,8,100,10),
    (4,10,3,15),(5,12,1,25),(6,15,1,40)
])
def test_all_six_v7_contracts_exact_boundaries(c,tier,kills,rank,bonus):
    rules=get(c,'/rules')
    contract=rules['contracts'][tier-1]
    assert (contract['kills'],contract['rank'],contract['bonus'])==(kills,rank,bonus)
    plan(c,1,tier=tier)
    result=match(c,1,kills=kills,rank=rank).json()
    assert result['game']['contract_success'] is True
    assert result['game']['contract_bonus']==bonus
    assert result['earned']<=30
    plan(c,2,tier=tier)
    short=match(c,2,kills=max(0,kills-1),rank=rank).json()
    assert short['game']['contract_success'] is False
    assert short['game']['contract_bonus']==0


def test_all_forty_challenges_match_v7_groups_and_random_wheel(c):
    rules=get(c,'/rules')
    groups=rules['penalties']
    assert [len(g) for g in groups]==[12,14,10,4]
    names=[name for group in groups for name in group]
    assert len(names)==40 and len(set(names))==40
    assert names[7]=='游戏内观察员'
    categories=get(c,'/wheel/recommendations')['categories']
    challenges=next(x for x in categories if x['kind']=='challenge')
    assert [x['label'] for x in challenges['options']]==names
    for level,group in enumerate(groups,1):
        match(c,level)
        start=sum(len(g) for g in groups[:level-1])
        assert post(c,'/admin/game/offers','admin',f'bad-level-{level:02}',
            {'match_id':f'match-id-{level:04}','level':level,'reason':'optional_challenge','task':start+len(group)}).status_code==422
        response=post(c,'/admin/game/offers','admin',f'challenge-{level:02}-00',
            {'match_id':f'match-id-{level:04}','level':level,'reason':'optional_challenge','task':start})
        assert response.status_code==200 and response.json()['task']==start
        assert post(c,f'/game/offers/match-id-{level:04}/choose',key=f'decline-{level:02}-00',
            data={'choice':'decline'}).status_code==200


def test_double_contract_uses_two_distinct_tiers_and_one_shared_cap(c):
    for i in range(1,31): match(c,i,kills=0,rank=100)
    ident=post(c,'/game/cards/rare-claim',key='double-contract-claim',data={'code':26}).json()['card_id']
    result=plan(c,31,tier=2,extra_tier=5,card_id=ident)
    assert result.status_code==200
    assert result.json()['contract']['bonus']==5
    assert result.json()['second_contract']['bonus']==25
    assert plan(c,3,tier=2,extra_tier=2,card_id=ident).status_code==409
    settled=match(c,31,kills=12,rank=1).json()
    assert settled['game']['contract_bonus']==5
    assert settled['game']['second_contract']=={'tier':5,'success':True,'bonus':6}
    assert settled['earned']<=30
    assert card(c,ident)['state']=='used'


def test_double_contract_no_waste_returns_card_when_second_contract_capped(c):
    for i in range(1,31): match(c,i,kills=0,rank=100)
    ident=post(c,'/game/cards/rare-claim',key='double-contract-cap-claim',data={'code':26}).json()['card_id']
    plan(c,31,tier=1,extra_tier=2,card_id=ident)
    result=match(c,31,kills=20,rank=1).json()
    assert result['earned']==30
    assert result['game']['second_contract']['bonus']==0
    assert card(c,ident)['state']=='owned'


def test_challenge_decline_and_withdraw_never_change_points(c):
    match(c,1,kills=10,rank=1)
    before=get(c,'/wallet')
    assert offer(c,1,4,39).status_code==200
    assert choose(c,1,'decline').json()['state']=='declined'
    assert get(c,'/wallet')==before
    match(c,2,kills=10,rank=1)
    assert offer(c,2,3,26).status_code==200
    before=get(c,'/wallet')
    assert choose(c,2,'entertainment').json()['state']=='accepted'
    assert post(c,'/game/offers/match-id-0002/finish',key='challenge-withdraw',
        data={'completed':False}).json()=={'state':'withdrawn','deduction':0}
    assert get(c,'/wallet')==before
    assert post(c,'/game/offers/match-id-0002/finish',key='challenge-finish-twice',
        data={'completed':True}).status_code==409


def test_ten_and_fifteen_kill_milestones_are_independent_weekly_drops(c):
    result=match(c,1,kills=15,rank=10).json()
    events={d['event'] for d in result['game']['drops']}
    assert {'first_match','kills_10','kills_15'} <= events
    assert len(result['game']['drops'])==3


def test_basic_free_drops_have_five_per_week_cap_and_no_event_replay(c):
    first=match(c,1,kills=20,rank=1).json()
    assert {d['event'] for d in first['game']['drops']}=={'first_match','kills_10','kills_15','kills_20'}
    second=match(c,2,kills=10,rank=1).json()
    assert second['game']['drops']==[]
    third=match(c,3,kills=10,rank=1).json()
    assert [d['event'] for d in third['game']['drops']]==['streak_3']
    fourth=match(c,4,kills=20,rank=1).json()
    assert fourth['game']['drops']==[]
    assert len(get(c,'/game/cards')['inventory'])==5


def test_all_eight_rare_cards_use_documented_free_milestones_once(tmp_path):
    c=TestClient(create_app(tmp_path/'all-rare.db','a'*40,'b'*40,100000))
    milestones={24:10,25:20,26:30,27:40,29:50,28:60,30:75,31:100}
    claimed=[]
    for i in range(1,101):
        assert match(c,i,kills=0,rank=100).status_code==200
        for code,threshold in milestones.items():
            if i==threshold:
                row=next(x for x in get(c,'/game/cards')['rare_catalog'] if x['code']==code)
                assert row['claimable'] and row['required_matches']==threshold
                before=get(c,'/wallet')
                result=rare_claim(c,code,f'all-rare-{code}')
                assert result.status_code==200
                assert get(c,'/wallet')==before
                assert rare_claim(c,code,f'all-rare-replay-{code}').status_code==409
                claimed.append(result.json()['card_id'])
    assert len(claimed)==8
    assert len(get(c,'/game/cards')['inventory'])==9


def test_inventory_twelve_and_three_same_kind_limits_include_reserved_cards(c):
    for i in range(1,4): match(c,i,kills=20,rank=1)
    assert get(c,'/wallet')['battle']>=80
    for i in range(3):
        assert buy(c,7,f'inventory-same-{i}').status_code==200
    assert buy(c,7,'inventory-same-fourth').status_code==409
    # The three matches also issued five free milestone cards; four purchases fill 12.
    for code in (1,2,3,4):
        assert buy(c,code,f'inventory-fill-{code}').status_code==200
    inventory=get(c,'/game/cards')['inventory']
    assert len(inventory)==12
    assert sum(x['code']==7 for x in inventory)==3
    assert buy(c,14,'inventory-thirteenth').status_code==409
    reserved=next(x for x in inventory if x['code']==1)
    assert plan(c,4,card_id=reserved['id']).status_code==200
    assert buy(c,14,'inventory-full-with-reserved').status_code==409

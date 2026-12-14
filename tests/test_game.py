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
    assert buy(c,5).status_code==409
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


def test_player_only_plan_cancellation(c):
    match(c,kills=20,rank=1)
    ident=buy(c,9).json()['card_id']
    assert plan(c,2,card_id=ident).status_code==200
    forbidden=post(c,'/game/plans/match-id-0002/cancel','admin','admin-cancel-plan')
    assert forbidden.status_code==403
    assert card(c,ident)['state']=='reserved'
    assert post(c,'/game/plans/match-id-0002/cancel','player','player-cancel-plan').status_code==200
    assert card(c,ident)['state']=='owned'


def test_card_catalog_matches_confirmed_base_inventory(c):
    catalog=get(c,'/game/cards')['catalog']
    assert len(catalog)==23
    assert sum(1 for item in catalog if item['purchasable'])==16
    assert [item['code'] for item in catalog if item['availability']=='preview_only']==[5,6,7,8,14,15]
    assert catalog[14]['availability']=='preview_only'
    assert catalog[14]['purchasable'] is False
    assert catalog[14]['price']==0
    assert catalog[14]['price_label']=='仅免费掉落获得'
    assert catalog[14]['acquisition']=='drop_only'
    assert catalog[22]['availability']=='free_action'
    assert catalog[22]['purchasable'] is False


def test_all_six_contract_success_thresholds(c):
    from backend.app import RULES
    for tier,contract in enumerate(RULES['contracts'],1):
        match_id=f'contract-boundary-{tier:02}'
        assert post(c,'/game/plans','player',f'contract-plan-{tier:02}',
                    {'match_id':match_id,'tier':tier}).status_code==200
        result=post(c,'/admin/matches','admin',f'contract-match-{tier:02}',
                    {'match_id':match_id,'kills':contract['kills'],'rank':contract['rank']}).json()
        assert result['game']['contract_success'] is True
        assert result['game']['contract_bonus']==contract['bonus']


def test_free_drop_milestones_issue_expected_card_codes(c):
    first=match(c,1,kills=15,rank=3).json()
    assert {x['code'] for x in first['game']['drops']}=={1,2}
    second=match(c,2,kills=10,rank=3).json()
    assert [x['code'] for x in second['game']['drops']]==[19]
    match(c,3,kills=1,rank=1)
    match(c,4,kills=1,rank=1)
    streak=match(c,5,kills=1,rank=1).json()
    assert [x['code'] for x in streak['game']['drops']]==[3]
    assert len(get(c,'/game/cards')['inventory'])==4


def test_social_card_is_returned_unless_both_sides_confirm_completion(c):
    match(c,kills=20,rank=1)
    first=buy(c,16,'social-card-001').json()['card_id']
    assert plan(c,2,card_id=first).status_code==200
    result=match(c,2,kills=1,rank=3,social_completed=False).json()
    assert result['game']['card_bonus']==0
    assert result['game']['social_card']=={'code':16,'name':'女王令','effect':'下一局由陪玩担任战术指挥','completed':False}
    assert card(c,first)['state']=='owned'

    second=buy(c,17,'social-card-002').json()['card_id']
    assert plan(c,3,card_id=second).status_code==200
    completed=match(c,3,kills=1,rank=3,social_completed=True).json()
    assert completed['game']['social_card']=={'code':17,'name':'老板保镖卡','effect':'下一局老板负责保护陪玩','completed':True}
    assert card(c,second)['state']=='used'


def test_streak_guard_preserves_one_non_chicken_match_and_is_consumed(c):
    match(c,1,kills=1,rank=1)
    match(c,2,kills=1,rank=1)
    match(c,3,kills=1,rank=1)
    ident=buy(c,12,'streak-guard-buy').json()['card_id']
    assert plan(c,4,card_id=ident).status_code==200
    failed_chicken=match(c,4,kills=0,rank=3).json()
    assert failed_chicken['game']['streak_guard_used'] is True
    assert failed_chicken['game']['streak_bonus']==0
    assert card(c,ident)['state']=='used'
    next_win=match(c,5,kills=1,rank=1).json()
    assert next_win['game']['streak_bonus']==3


def test_streak_guard_returns_when_it_cannot_protect_a_streak(c):
    match(c,1,kills=20,rank=3)
    ident=buy(c,12,'streak-guard-no-streak').json()['card_id']
    assert plan(c,2,card_id=ident).status_code==200
    result=match(c,2,kills=1,rank=3).json()
    assert result['game']['streak_guard_used'] is False
    assert card(c,ident)['state']=='owned'


def test_same_card_type_limit_is_three(c):
    match(c,kills=20,rank=3)
    assert sum(1 for item in get(c,'/game/cards')['inventory'] if item['code']==1)==1
    assert buy(c,1,'same-card-buy-002').status_code==200
    assert buy(c,1,'same-card-buy-003').status_code==200
    assert buy(c,1,'same-card-buy-004').status_code==409
    assert sum(1 for item in get(c,'/game/cards')['inventory'] if item['code']==1)==3


def test_total_inventory_limit_is_twelve(c):
    match(c,1,kills=20,rank=1)
    match(c,2,kills=20,rank=3)
    match(c,3,kills=20,rank=3)
    for code in [9,10,11,16,17,18,19,20,21,22]:
        assert buy(c,code,f'inventory-card-{code:02}').status_code==200
    assert len(get(c,'/game/cards')['inventory'])==12
    assert buy(c,1,'inventory-overflow-001').status_code==409
    assert len(get(c,'/game/cards')['inventory'])==12


@pytest.mark.parametrize(
    ('level','start','end'),
    [(1,0,12),(2,12,26),(3,26,36),(4,36,40)],
)
def test_random_challenge_task_stays_inside_each_level(c,monkeypatch,level,start,end):
    from backend import game as game_module
    match(c,kills=1,rank=3)
    monkeypatch.setattr(game_module,'randbelow',lambda upper:upper-1)
    result=post(
        c,'/admin/game/offers','admin',f'challenge-level-{level:02}',
        {'match_id':'match-id-0001','level':level,'reason':'optional_challenge'},
    )
    assert result.status_code==200
    assert result.json()['task']==end-1
    assert start<=result.json()['task']<end


def test_challenge_catalog_has_exact_four_level_counts(c):
    from backend.app import RULES
    assert [len(group) for group in RULES['penalties']]==[12,14,10,4]
    assert sum(len(group) for group in RULES['penalties'])==40
    assert RULES['penalties'][0][7]=='游戏内观察员'


def test_vault_discount_card_reduces_n_restore_kills_by_thirty_percent(c):
    match(c,1,kills=10,rank=3)
    offer(c,1,level=2)
    ident=choose(c,1,choice='virtual_collection').json()['virtual_collection']
    discount=buy(c,13,'vault-discount-buy').json()['card_id']
    assert plan(c,2,vault_id=ident,card_id=discount).status_code==200
    result=match(c,2,kills=5,rank=100).json()
    assert result['game']['vault_goal']=={'level':'N','kills':5,'rank':100,'discounted':True}
    assert result['game']['vault_restored'] is True
    assert card(c,discount)['state']=='used'


def test_vault_discount_card_returns_if_not_used_for_vault(c):
    match(c,1,kills=20,rank=3)
    discount=buy(c,13,'vault-discount-unused').json()['card_id']
    assert plan(c,2,card_id=discount).status_code==200
    match(c,2,kills=1,rank=3)
    assert card(c,discount)['state']=='owned'


@pytest.mark.parametrize(
    ('level','vault_level','required_kills','rank'),
    [(3,'R',6,5),(4,'SR',7,3)],
)
def test_vault_discount_card_uses_ceiling_for_all_supported_vault_levels(c,level,vault_level,required_kills,rank):
    match(c,1,kills=20,rank=3)
    offer(c,1,level=level)
    ident=choose(c,1,choice='virtual_collection').json()['virtual_collection']
    discount=buy(c,13,f'vault-discount-{level}').json()['card_id']
    assert plan(c,2,vault_id=ident,card_id=discount).status_code==200
    result=match(c,2,kills=required_kills,rank=rank).json()
    assert result['game']['vault_goal']=={'level':vault_level,'kills':required_kills,'rank':rank,'discounted':True}
    assert result['game']['vault_restored'] is True
    assert card(c,discount)['state']=='used'

"""RC4: voluntary in-game plans, fixed perks, and virtual collectibles only."""
from typing import Literal
from uuid import uuid4
from secrets import randbelow
from fastapi import Depends, Header
from pydantic import BaseModel, Field

SCHEMA = '''
CREATE TABLE IF NOT EXISTS game_cards(id TEXT PRIMARY KEY, code INTEGER NOT NULL, state TEXT NOT NULL, week TEXT NOT NULL, source TEXT NOT NULL, match_id TEXT);
CREATE TABLE IF NOT EXISTS game_plans(match_id TEXT PRIMARY KEY, tier INTEGER NOT NULL, card_id TEXT REFERENCES game_cards(id), vault_id TEXT, state TEXT NOT NULL, result TEXT, created TEXT NOT NULL);
CREATE UNIQUE INDEX IF NOT EXISTS game_one_open_plan ON game_plans(state) WHERE state='open';
CREATE TABLE IF NOT EXISTS game_card_tasks(card_id TEXT PRIMARY KEY REFERENCES game_cards(id), reward INTEGER NOT NULL CHECK(reward BETWEEN 8 AND 15), kills INTEGER NOT NULL, rank INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS game_reward_tasks(id TEXT PRIMARY KEY, source_match TEXT NOT NULL, source_kind TEXT NOT NULL, source_card TEXT NOT NULL UNIQUE REFERENCES game_cards(id), tier INTEGER NOT NULL CHECK(tier BETWEEN 1 AND 6), state TEXT NOT NULL, match_id TEXT UNIQUE, rerolled INTEGER NOT NULL DEFAULT 0, created TEXT NOT NULL, UNIQUE(source_match,source_kind));
CREATE UNIQUE INDEX IF NOT EXISTS game_one_pending_reward_task ON game_reward_tasks((1)) WHERE state IN ('ready','reserved');
CREATE TABLE IF NOT EXISTS game_task_changes(target_id TEXT PRIMARY KEY, card_id TEXT NOT NULL UNIQUE, created TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS game_queen_tasks(match_id TEXT PRIMARY KEY REFERENCES game_plans(match_id), task INTEGER NOT NULL CHECK(task BETWEEN 0 AND 39));
CREATE TABLE IF NOT EXISTS game_double_contracts(match_id TEXT PRIMARY KEY REFERENCES game_plans(match_id), tier INTEGER NOT NULL CHECK(tier BETWEEN 1 AND 6));
CREATE TABLE IF NOT EXISTS game_rare_claims(code INTEGER PRIMARY KEY, card_id TEXT NOT NULL UNIQUE REFERENCES game_cards(id), created TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS game_drops(week TEXT, event TEXT, card_id TEXT REFERENCES game_cards(id), PRIMARY KEY(week,event));
CREATE TABLE IF NOT EXISTS game_progress(id INTEGER PRIMARY KEY CHECK(id=1), streak INTEGER NOT NULL DEFAULT 0);
INSERT OR IGNORE INTO game_progress(id,streak) VALUES(1,0);
CREATE TABLE IF NOT EXISTS game_offers(match_id TEXT PRIMARY KEY REFERENCES matches(id), level INTEGER NOT NULL, reason TEXT NOT NULL, task INTEGER NOT NULL, state TEXT NOT NULL, deduction INTEGER NOT NULL DEFAULT 0, day TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS game_vault(id TEXT PRIMARY KEY, source_match TEXT UNIQUE REFERENCES matches(id), level TEXT NOT NULL, title TEXT NOT NULL, state TEXT NOT NULL, created TEXT NOT NULL);
'''
# Only implemented effects may be purchased. Other configured cards remain preview-only.
SHIELDS = {1:5, 2:10, 3:15, 4:25}
BOOSTS = {9:1, 10:2, 11:0}
SOCIAL = {16,17,18,19,20,21,22}
ACTIVE = set(SHIELDS) | set(BOOSTS) | SOCIAL | {5,6,7,8,12,13,14,15,23}
RARE_MILESTONES = {24:10,25:20,26:30,27:40,28:60,29:50,30:75,31:100}
PENALTIES = {1:2,2:5,3:10,4:15}
VAULT_LEVEL = {2:'N',3:'R',4:'SR'}
VAULT_GOALS = {'N':(6,100),'R':(8,5),'SR':(10,3),'SSR':(12,1)}

def register(app, rules, auth, permit, tx, once, wallet, public_wallet, change, fail, periods, now, cap):
    import json
    def get(c, sql, args=()): return c.execute(sql,args).fetchone()
    def latest(c): return get(c,'SELECT id FROM matches ORDER BY rowid DESC LIMIT 1')
    def count_owned(c, code=None):
        return get(c,"SELECT COUNT(*) FROM game_cards WHERE state IN ('owned','reserved')"+(' AND code=?' if code else ''), (code,) if code else ())[0]
    def issue(c,code,source):
        if count_owned(c)>=12 or count_owned(c,code)>=(1 if code>=24 else 3): return None
        _,week=periods()
        if code in BOOSTS and get(c,'SELECT COUNT(*) FROM game_cards WHERE code IN (9,10,11) AND week=?',(week,))[0]>=3: return None
        ident=uuid4().hex
        c.execute("INSERT INTO game_cards VALUES(?,?,'owned',?,?,NULL)",(ident,code,week,source))
        if code==15:
            reward=8+randbelow(8)
            kills,rank=(5,100) if reward<=10 else ((8,100) if reward<=13 else (10,3))
            c.execute('INSERT INTO game_card_tasks VALUES(?,?,?,?)',(ident,reward,kills,rank))
        return ident
    def release(c,card_id,consume=False):
        if card_id: c.execute("UPDATE game_cards SET state=?,match_id=NULL WHERE id=? AND state='reserved'",('used' if consume else 'owned',card_id))
    def expire_old(c,match_id):
        for r in c.execute("SELECT id FROM game_cards WHERE state='reserved' AND code IN (1,2,3,4) AND match_id<>? AND match_id IN (SELECT match_id FROM game_plans WHERE state='settled')",(match_id,)).fetchall(): release(c,r['id'])
        c.execute("UPDATE game_offers SET state='expired' WHERE state='offered' AND match_id<>?",(match_id,))
    def apply_match(c, body, base):
        # Before base match insert; effects and match ledger share the same transaction.
        pending=get(c,"SELECT match_id FROM game_plans WHERE state='open'")
        if pending and pending['match_id']!=body.match_id: fail(409,'resolve the open match plan first')
        expire_old(c,body.match_id)
        plan=get(c,"SELECT * FROM game_plans WHERE match_id=? AND state='open'",(body.match_id,))
        bonus=0; result={'contract_bonus':0,'card_bonus':0,'streak_bonus':0,'drops':[]}
        streak=get(c,'SELECT streak FROM game_progress WHERE id=1')[0]
        card=get(c,"SELECT * FROM game_cards WHERE id=? AND state='reserved' AND match_id=?",(plan['card_id'],body.match_id)) if plan and plan['card_id'] else None
        guarded=bool(card and card['code'] in (12,25) and body.rank!=1 and streak>0)
        next_streak=min(10,streak+1) if body.rank==1 else (streak if guarded else 0)
        streak_bonus=rules['streak'][next_streak]-rules['streak'][streak] if body.rank==1 else 0
        c.execute('UPDATE game_progress SET streak=? WHERE id=1',(next_streak,))
        result['streak_bonus']=streak_bonus; bonus+=streak_bonus
        if plan:
            if plan['tier']:
                contract=rules['contracts'][plan['tier']-1]
                success=body.kills>=contract['kills'] and body.rank<=contract['rank']
                result['contract_success']=success
                result['contract_bonus']=contract['bonus'] if success else 0
                bonus+=result['contract_bonus']
            if plan['vault_id']:
                v=get(c,"SELECT * FROM game_vault WHERE id=? AND state='open'",(plan['vault_id'],))
                if v:
                    k,r=VAULT_GOALS[v['level']]
                    discounted=(k*7+9)//10 if card and card['code']==13 else k
                    restored=body.kills>=discounted and body.rank<=r
                    result['vault_discount_used']=bool(restored and discounted<k and body.kills<k)
                    if restored: c.execute("UPDATE game_vault SET state='restored' WHERE id=?",(v['id'],))
                    result['vault_restored']=restored
            extra=get(c,"SELECT * FROM game_reward_tasks WHERE match_id=? AND state='reserved'",(body.match_id,))
            if extra:
                goal=rules['contracts'][extra['tier']-1]
                ok=body.kills>=goal['kills'] and body.rank<=goal['rank']
                benefit=cap(c,base+bonus+goal['bonus'],True)-cap(c,base+bonus,True) if ok else 0
                if benefit: bonus+=goal['bonus']
                result['reward_task']={'id':extra['id'],'success':ok,'bonus':benefit}
                c.execute("UPDATE game_reward_tasks SET state=? WHERE id=?",('completed' if ok else 'failed',extra['id']))
            if card:
                code=card['code']
                if code in BOOSTS:
                    b=min(body.kills*BOOSTS[code],10*BOOSTS[code]) if code!=11 else (8 if body.rank==1 else 0)
                    benefit=cap(c,base+bonus+b,True)-cap(c,base+bonus,True)
                    result['card_bonus']=benefit
                    if benefit: bonus+=b
                    release(c,card['id'],consume=benefit>0)
                elif code==15:
                    task=get(c,'SELECT * FROM game_card_tasks WHERE card_id=?',(card['id'],))
                    if not task: fail(409,'card task missing')
                    success=body.kills>=task['kills'] and body.rank<=task['rank']
                    benefit=cap(c,base+bonus+task['reward'],True)-cap(c,base+bonus,True) if success else 0
                    result['card_task_success']=success
                    result['card_bonus']=benefit
                    if benefit: bonus+=task['reward']
                    release(c,card['id'],consume=benefit>0)
                elif code==24:
                    b=min(body.kills,15)
                    benefit=cap(c,base+bonus+b,True)-cap(c,base+bonus,True)
                    result['card_bonus']=benefit
                    if benefit: bonus+=b
                    release(c,card['id'],consume=benefit>0)
                elif code==26:
                    second=get(c,'SELECT tier FROM game_double_contracts WHERE match_id=?',(body.match_id,))
                    if not second: fail(409,'second contract missing')
                    goal=rules['contracts'][second['tier']-1]
                    success=body.kills>=goal['kills'] and body.rank<=goal['rank']
                    benefit=cap(c,base+bonus+goal['bonus'],True)-cap(c,base+bonus,True) if success else 0
                    if benefit: bonus+=goal['bonus']
                    result['second_contract']={'tier':second['tier'],'success':success,'bonus':benefit}
                    result['card_bonus']=benefit
                    release(c,card['id'],consume=benefit>0)
                elif code in (12,25):
                    result['streak_guard_used']=guarded
                    release(c,card['id'],consume=guarded)
                elif code==13:
                    release(c,card['id'],consume=result.get('vault_discount_used',False))
                elif code==27:
                    task=get(c,'SELECT task FROM game_queen_tasks WHERE match_id=?',(body.match_id,))
                    if not task: fail(409,'queen task missing')
                    result['queen_task']={'task':task['task'],'completed':bool(body.social_completed)}
                    release(c,card['id'],consume=bool(body.social_completed))
                elif code in SOCIAL:
                    # Both participants must agree; no score impact or forced instruction.
                    release(c,card['id'],consume=bool(body.social_completed and plan['state']=='open'))
                # Shields stay reserved for the current match's optional settlement.
        _,week=periods()
        events=[('first_match',1)]
        if body.kills>=15: events.append(('kills_15',2))
        elif body.kills>=10: events.append(('kills_10',19))
        if next_streak>=3: events.append(('streak_3',3))
        if body.kills>=20: events.append(('kills_20',15))
        for event,code in events:
            if get(c,'SELECT COUNT(*) FROM game_drops WHERE week=?',(week,))[0]>=5: break
            if get(c,'SELECT 1 FROM game_drops WHERE week=? AND event=?',(week,event)): continue
            ident=issue(c,code,'drop')
            if ident:
                c.execute('INSERT INTO game_drops VALUES(?,?,?)',(week,event,ident));result['drops'].append({'id':ident,'code':code,'event':event})
        if plan: c.execute("UPDATE game_plans SET state='settled',result=? WHERE match_id=?",(json.dumps(result),body.match_id))
        return bonus,result
    class Buy(BaseModel):
        code:int=Field(ge=1,le=23,strict=True)
    class RareClaim(BaseModel):
        code:int=Field(ge=24,le=31,strict=True)
    class RareOpen(BaseModel):
        card_id:str=Field(min_length=1,max_length=128)
    class Plan(BaseModel):
        match_id:str=Field(min_length=8,max_length=128)
        tier:int=Field(default=0,ge=0,le=6,strict=True)
        card_id:str|None=None
        vault_id:str|None=None
        reward_task_id:str|None=None
        extra_tier:int|None=Field(default=None,ge=1,le=6,strict=True)
        challenge_task:int|None=Field(default=None,ge=0,le=39,strict=True)
    class RewardAction(BaseModel):
        card_id:str=Field(min_length=1,max_length=128)
        source_match:str|None=Field(default=None,max_length=128)
        task_id:str|None=Field(default=None,max_length=128)
        tier:int|None=Field(default=None,ge=1,le=4,strict=True)
    class Offer(BaseModel):
        match_id:str=Field(min_length=8,max_length=128)
        level:int=Field(ge=1,le=4,strict=True)
        reason:Literal['missed_agreed_task','teamwork_rule','optional_challenge']
        task:int|None=Field(default=None,ge=0,le=39,strict=True)
    class Response(BaseModel):
        choice:Literal['decline','entertainment','points','virtual_collection','virtual_collection_ssr']
        shield:bool=False
    class Finish(BaseModel):
        completed:bool
    @app.get('/game/cards')
    def cards(role=Depends(auth)):
        with tx() as c:
            played=get(c,'SELECT COUNT(*) FROM matches')[0]
            claimed={row['code'] for row in c.execute('SELECT code FROM game_rare_claims')}
            rare=[dict(item,code=i,required_matches=RARE_MILESTONES.get(i),played=played,claimed=i in claimed,claimable=i in RARE_MILESTONES and played>=RARE_MILESTONES[i] and i not in claimed and count_owned(c)<12 and count_owned(c,i)==0) for i,item in enumerate(rules['rare_cards'],24)]
            return {'rare_catalog':rare,'catalog':[dict(card,code=i,purchasable=i in ACTIVE and i not in (15,23)) for i,card in enumerate(rules['cards'],1)],'inventory':[dict(r) for r in c.execute('SELECT game_cards.*, game_card_tasks.reward AS task_reward, game_card_tasks.kills AS task_kills, game_card_tasks.rank AS task_rank, EXISTS(SELECT 1 FROM game_task_changes WHERE target_id=game_cards.id) AS task_changed FROM game_cards LEFT JOIN game_card_tasks ON game_card_tasks.card_id=game_cards.id ORDER BY game_cards.rowid DESC')],'rest_free':True,'reward_tasks':[dict(row,goal=rules['contracts'][row['tier']-1]) for row in c.execute('SELECT * FROM game_reward_tasks ORDER BY rowid DESC LIMIT 200')]}
    @app.post('/game/cards/rare-claim')
    def rare_claim(body:RareClaim,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            goal=RARE_MILESTONES.get(body.code)
            if goal is None: fail(409,'rare card not available')
            if get(c,'SELECT COUNT(*) FROM matches')[0]<goal: fail(409,'milestone not reached')
            if get(c,'SELECT 1 FROM game_rare_claims WHERE code=?',(body.code,)): fail(409,'milestone already claimed')
            ident=issue(c,body.code,'rare_milestone')
            if not ident: fail(409,'inventory full; claim remains available')
            c.execute('INSERT INTO game_rare_claims VALUES(?,?,?)',(body.code,ident,now().isoformat()))
            return {'card_id':ident,'code':body.code,'wallet':public_wallet(c)}
        return once(role,key,{'op':'rare_claim',**body.model_dump()},f)
    @app.post('/game/cards/rare-open')
    def rare_open(body:RareOpen,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            card=get(c,"SELECT * FROM game_cards WHERE id=? AND code=30 AND state='owned'",(body.card_id,))
            if not card: fail(409,'dream chest unavailable')
            choices=[code for code in sorted(ACTIVE-{15,23}-set(BOOSTS)) if count_owned(c,code)<3]
            if not choices: fail(409,'no eligible basic cards')
            c.execute("UPDATE game_cards SET state='used' WHERE id=? AND state='owned'",(card['id'],))
            code=choices[randbelow(len(choices))]
            ident=issue(c,code,'rare_chest')
            if not ident: fail(409,'inventory unavailable')
            return {'card_id':ident,'code':code,'name':rules['cards'][code-1]['name'],'options':[{'code':v,'label':rules['cards'][v-1]['name']} for v in choices]}
        return once(role,key,{'op':'rare_open',**body.model_dump()},f)
    @app.post('/game/cards/buy')
    def buy(body:Buy,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            if body.code not in ACTIVE or body.code in (15,23): fail(409,'card not sold; rest is free')
            price=rules['cards'][body.code-1]['price']
            if wallet(c)['battle']<price: fail(409,'earned game points required')
            ident=issue(c,body.code,'purchase')
            if not ident: fail(409,'card inventory or weekly limit reached')
            change(c,'card_buy',ident,battle=-price)
            return {'card_id':ident,'wallet':public_wallet(c)}
        return once(role,key,{'op':'card_buy',**body.model_dump()},f)
    @app.post('/game/reward-actions')
    def reward_action(body:RewardAction,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            card=get(c,"SELECT * FROM game_cards WHERE id=? AND state='owned' AND code IN (5,6,7,8)",(body.card_id,))
            if not card: fail(409,'reward action card unavailable')
            code=card['code']
            if code==7:
                if not body.task_id or body.source_match or body.tier is None: fail(422,'choose an existing reward task and new tier')
                task=get(c,"SELECT * FROM game_reward_tasks WHERE id=? AND state='ready' AND source_kind<>'retry'",(body.task_id,))
                if get(c,'SELECT 1 FROM game_task_changes WHERE target_id=?',(body.task_id,)): fail(409,'task already changed')
                if task:
                    if task['rerolled'] or task['tier']==body.tier: fail(409,'task unavailable or unchanged')
                    c.execute('UPDATE game_reward_tasks SET tier=?,rerolled=1 WHERE id=?',(body.tier,task['id']))
                    ident=task['id']; tier=body.tier
                    goal=rules['contracts'][tier-1]
                else:
                    lucky=get(c,"SELECT t.* FROM game_card_tasks t JOIN game_cards g ON g.id=t.card_id WHERE t.card_id=? AND g.code=15 AND g.state='owned'",(body.task_id,))
                    if not lucky or body.tier not in (1,2,3): fail(409,'task unavailable')
                    reward,kills,rank={1:(8,5,100),2:(11,8,100),3:(14,10,3)}[body.tier]
                    if (lucky['kills'],lucky['rank'])==(kills,rank): fail(409,'task goal unchanged')
                    c.execute('UPDATE game_card_tasks SET reward=?,kills=?,rank=? WHERE card_id=?',(reward,kills,rank,lucky['card_id']))
                    ident=lucky['card_id']; tier=body.tier
                    goal={'bonus':reward,'kills':kills,'rank':rank}
                c.execute('INSERT INTO game_task_changes VALUES(?,?,?)',(ident,card['id'],now().isoformat()))
            else:
                if not body.source_match or body.task_id or body.tier is not None: fail(422,'choose source match only')
                if get(c,"SELECT 1 FROM game_reward_tasks WHERE state IN ('ready','reserved')"): fail(409,'finish or release existing reward task first')
                if code==5:
                    old=get(c,"SELECT * FROM game_plans WHERE match_id=? AND state='settled' AND tier>0",(body.source_match,))
                    if not old or json.loads(old['result'] or '{}').get('contract_success') is not False: fail(409,'failed original contract required')
                    kind='retry'; tier=old['tier']
                else:
                    offer=get(c,"SELECT * FROM game_offers WHERE match_id=? AND state='accepted'",(body.source_match,))
                    if not offer: fail(409,'accepted voluntary challenge required')
                    kind='amnesty' if code==6 else 'upgrade'; tier=1 if code==6 else offer['level']
                if get(c,'SELECT 1 FROM game_reward_tasks WHERE source_match=? AND source_kind=?',(body.source_match,kind)): fail(409,'source already used')
                ident=uuid4().hex
                c.execute("INSERT INTO game_reward_tasks VALUES(?,?,?,?,?,'ready',NULL,0,?)",(ident,body.source_match,kind,card['id'],tier,now().isoformat()))
                if code in (6,8): c.execute("UPDATE game_offers SET state=? WHERE match_id=?",('withdrawn' if code==6 else 'upgraded',body.source_match))
                goal=rules['contracts'][tier-1]
            c.execute("UPDATE game_cards SET state='used',match_id=NULL WHERE id=? AND state='owned'",(card['id'],))
            return {'task_id':ident,'tier':tier,'goal':goal,'state':'ready'}
        return once(role,key,{'op':'reward_action',**body.model_dump(exclude_none=True)},f)
    @app.post('/game/reward-tasks/{ident}/release')
    def release_reward_task(ident:str,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            if c.execute("UPDATE game_reward_tasks SET state='released' WHERE id=? AND state='ready'",(ident,)).rowcount!=1: fail(409,'task not ready; cancel its plan first')
            return {'state':'released'}
        return once(role,key,{'op':'reward_task_release','id':ident},f)
    @app.get('/game/plans')
    def plans(role=Depends(auth)):
        with tx() as c: return [dict(r) for r in c.execute('SELECT game_plans.*,game_double_contracts.tier AS extra_tier,game_queen_tasks.task AS challenge_task FROM game_plans LEFT JOIN game_double_contracts USING(match_id) LEFT JOIN game_queen_tasks USING(match_id) ORDER BY game_plans.rowid DESC LIMIT 200')]
    @app.post('/game/plans')
    def plan(body:Plan,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            if get(c,'SELECT 1 FROM matches WHERE id=?',(body.match_id,)) or get(c,'SELECT 1 FROM game_plans WHERE match_id=?',(body.match_id,)) or get(c,"SELECT 1 FROM game_plans WHERE state='open'"): fail(409,'match or open plan already exists')
            if body.extra_tier is not None and not body.card_id: fail(422,'second contract requires double contract card')
            if body.challenge_task is not None and not body.card_id: fail(422,'chosen task requires queen privilege card')
            if body.reward_task_id:
                if body.tier or body.vault_id or body.card_id: fail(422,'reward task must be the sole goal')
                extra=get(c,"SELECT * FROM game_reward_tasks WHERE id=? AND state='ready'",(body.reward_task_id,))
                if not extra: fail(409,'reward task not ready')
            if body.vault_id:
                if body.tier: fail(422,'choose either a contract or a collection challenge')
                v=get(c,"SELECT * FROM game_vault WHERE id=? AND state='open'",(body.vault_id,))
                if not v: fail(409,'virtual collection unavailable')
            if body.card_id:
                card=get(c,"SELECT * FROM game_cards WHERE id=? AND state='owned'",(body.card_id,))
                if not card: fail(409,'card unavailable')
                if card['code'] in (5,6,7,8): fail(409,'use this card from reward task page')
                if card['code'] not in ACTIVE and card['code'] not in (24,25,26,27): fail(409,'card cannot be equipped for a match')
                if card['code']==27:
                    if body.challenge_task is None or body.tier or body.vault_id: fail(422,'select one optional challenge instead of another goal')
                elif body.challenge_task is not None: fail(422,'chosen task requires queen privilege card')
                if card['code']==26:
                    if not body.tier or body.extra_tier is None or body.extra_tier==body.tier or body.vault_id: fail(422,'choose two distinct contracts')
                elif body.extra_tier is not None: fail(422,'second contract requires double contract card')
                if card['code']==14: fail(409,'shop card cannot be equipped for a match')
                if card['code']==15 and (body.tier or body.vault_id): fail(409,'choose the card task instead of another goal')
                if card['code']==13 and not body.vault_id: fail(409,'collection recovery required for this card')
                c.execute("UPDATE game_cards SET state='reserved',match_id=? WHERE id=?",(body.match_id,body.card_id))
            c.execute("INSERT INTO game_plans VALUES(?,?,?,?,'open',NULL,?)",(body.match_id,body.tier,body.card_id,body.vault_id,now().isoformat()))
            if body.extra_tier is not None:
                c.execute('INSERT INTO game_double_contracts VALUES(?,?)',(body.match_id,body.extra_tier))
            if body.challenge_task is not None:
                c.execute('INSERT INTO game_queen_tasks VALUES(?,?)',(body.match_id,body.challenge_task))
            if body.reward_task_id:
                c.execute("UPDATE game_reward_tasks SET state='reserved',match_id=? WHERE id=?",(body.match_id,body.reward_task_id))
            goal=VAULT_GOALS[v['level']] if body.vault_id else None
            if goal and body.card_id and card['code']==13: goal=((goal[0]*7+9)//10,goal[1])
            task=get(c,'SELECT reward,kills,rank FROM game_card_tasks WHERE card_id=?',(body.card_id,)) if body.card_id else None
            return {'match_id':body.match_id,'state':'open','contract':rules['contracts'][body.tier-1] if body.tier else None,'failure_deduction':0,'vault_goal':goal,**({'challenge_task':body.challenge_task} if body.challenge_task is not None else {}),**({'second_contract':rules['contracts'][body.extra_tier-1]} if body.extra_tier else {}),**({'card_task':dict(task)} if task else {}),**({'reward_task':dict(extra,state='reserved',match_id=body.match_id,goal=rules['contracts'][extra['tier']-1])} if body.reward_task_id else {})}
        return once(role,key,{'op':'game_plan',**body.model_dump(exclude={'reward_task_id','extra_tier','challenge_task'}),**({'reward_task_id':body.reward_task_id} if body.reward_task_id else {}),**({'extra_tier':body.extra_tier} if body.extra_tier else {}),**({'challenge_task':body.challenge_task} if body.challenge_task is not None else {})},f)
    @app.post('/game/plans/{match_id}/cancel')
    def cancel(match_id:str,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        def f(c):
            row=get(c,"SELECT * FROM game_plans WHERE match_id=? AND state='open'",(match_id,))
            if not row: fail(409,'plan not open')
            c.execute("UPDATE game_reward_tasks SET state='ready',match_id=NULL WHERE match_id=? AND state='reserved'",(match_id,))
            release(c,row['card_id']);c.execute("UPDATE game_plans SET state='cancelled' WHERE match_id=?",(match_id,));return {'state':'cancelled'}
        return once(role,key,{'op':'game_cancel','match_id':match_id},f)
    @app.get('/game/latest-match')
    def latest_match(role=Depends(auth)):
        with tx() as c:
            row=get(c,'SELECT id,earned,detail FROM matches ORDER BY rowid DESC LIMIT 1')
            if not row: return {'match':None,'can_offer':False}
            detail=json.loads(row['detail'])
            return {'match':{'id':row['id'],'kills':detail['kills'],'rank':detail['rank'],'earned':row['earned']},
                    'can_offer':not bool(get(c,'SELECT 1 FROM game_offers WHERE match_id=?',(row['id'],)))}
    @app.post('/admin/game/offers')
    def offer(body:Offer,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'admin')
        def f(c):
            last=latest(c)
            if not last or last['id']!=body.match_id: fail(409,'only most recent settled match is eligible')
            if get(c,'SELECT 1 FROM game_offers WHERE match_id=?',(body.match_id,)): fail(409,'one offer per match')
            start=sum(map(len,rules['penalties'][:body.level-1]));end=start+len(rules['penalties'][body.level-1])
            task=body.task if body.task is not None else start+randbelow(end-start)
            if not start<=task<end: fail(422,'task not in selected level')
            day,_=periods()
            c.execute("INSERT INTO game_offers(match_id,level,reason,task,state,day) VALUES(?,?,?,?,'offered',?)",(body.match_id,body.level,body.reason,task,day))
            return {'match_id':body.match_id,'state':'offered','points':PENALTIES[body.level],'task':task}
        return once(role,key,{'op':'offer',**body.model_dump()},f)
    @app.get('/game/offers')
    def offers(role=Depends(auth)):
        with tx() as c: return [dict(r) for r in c.execute('SELECT * FROM game_offers ORDER BY rowid DESC LIMIT 200')]
    @app.post('/game/offers/{match_id}/choose')
    def choose(match_id:str,body:Response,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            r=get(c,"SELECT * FROM game_offers WHERE match_id=? AND state='offered'",(match_id,))
            if not r: fail(409,'offer closed')
            last=latest(c)
            if not last or last['id']!=match_id: fail(409,'offer expired')
            shield=get(c,"SELECT * FROM game_cards WHERE state='reserved' AND match_id=? AND code IN (1,2,3,4)",(match_id,))
            deduction=0;ident=None;use=False
            if body.choice=='points':
                day,_=periods(); spent=get(c,"SELECT COALESCE(SUM(-battle),0) FROM ledger WHERE kind='game_choice' AND day=?",(day,))[0]
                amount=min(PENALTIES[r['level']],max(0,20-spent),wallet(c)['battle'])
                if body.shield and not shield: fail(409,'no shield equipped before this match')
                deduction=max(0,amount-(SHIELDS[shield['code']] if body.shield else 0));use=bool(body.shield and amount)
                if deduction: change(c,'game_choice',match_id,battle=-deduction)
            elif body.shield: fail(422,'shield applies only to voluntary points choice')
            if body.choice in ('virtual_collection','virtual_collection_ssr'):
                if r['level'] not in VAULT_LEVEL: fail(422,'virtual collection unavailable at this level')
                if body.choice=='virtual_collection_ssr' and r['level']!=4: fail(422,'SSR is an optional P4 collection')
                level='SSR' if body.choice=='virtual_collection_ssr' else VAULT_LEVEL[r['level']]
                if get(c,"SELECT COUNT(*) FROM game_vault WHERE state='open'")[0]>=5: fail(409,'virtual collection full')
                ident=uuid4().hex;c.execute("INSERT INTO game_vault VALUES(?,?,?,?,'open',?)",(ident,match_id,level,f'虚拟收藏·{level}',now().isoformat()))
            if shield: release(c,shield['id'],use)
            state={'decline':'declined','points':'settled','entertainment':'accepted','virtual_collection':'settled','virtual_collection_ssr':'settled'}[body.choice]
            c.execute('UPDATE game_offers SET state=?,deduction=? WHERE match_id=?',(state,deduction,match_id))
            return {'state':state,'deduction':deduction,'virtual_collection':ident,'wallet':public_wallet(c)}
        return once(role,key,{'op':'offer_choose','match_id':match_id,**body.model_dump()},f)
    @app.post('/game/offers/{match_id}/finish')
    def finish(match_id:str,body:Finish,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            state='completed' if body.completed else 'withdrawn'
            if c.execute("UPDATE game_offers SET state=? WHERE match_id=? AND state='accepted'",(state,match_id)).rowcount!=1: fail(409,'challenge not accepted')
            return {'state':state,'deduction':0}
        return once(role,key,{'op':'offer_finish','match_id':match_id,**body.model_dump()},f)
    @app.get('/game/vault')
    def vault(role=Depends(auth)):
        with tx() as c: return [dict(r) for r in c.execute('SELECT * FROM game_vault ORDER BY rowid DESC LIMIT 200')]
    @app.post('/game/vault/{ident}/release')
    def vault_release(ident:str,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            if c.execute("UPDATE game_vault SET state='released' WHERE id=? AND state='open'",(ident,)).rowcount!=1: fail(409,'virtual collection closed')
            return {'state':'released'}
        return once(role,key,{'op':'vault_release','id':ident},f)
    return apply_match

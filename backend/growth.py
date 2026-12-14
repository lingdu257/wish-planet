"""Append-only, server-derived personal growth timeline. No media or free-text capture."""
import json
from fastapi import Depends, Query

SCHEMA = '''
CREATE TABLE IF NOT EXISTS growth_events(
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    event_type TEXT NOT NULL,
    source_type TEXT NOT NULL,
    source_id TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
    payload TEXT NOT NULL DEFAULT '{}',
    UNIQUE(event_type,source_type,source_id)
);
CREATE TRIGGER IF NOT EXISTS growth_events_immutable_update
BEFORE UPDATE ON growth_events BEGIN SELECT RAISE(ABORT,'growth events are append-only'); END;
CREATE TRIGGER IF NOT EXISTS growth_events_immutable_delete
BEFORE DELETE ON growth_events BEGIN SELECT RAISE(ABORT,'growth events are append-only'); END;

CREATE TRIGGER IF NOT EXISTS growth_match_settled
AFTER INSERT ON matches
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('match_settled','matches',NEW.id,json_object('earned',NEW.earned,'kills',json_extract(NEW.detail,'$.kills'),'rank',json_extract(NEW.detail,'$.rank')));
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    SELECT 'honor_level_up','matches',NEW.id||':'||t.level,
           json_object('level',t.level,'title',t.title,'lifetime',(SELECT COALESCE(SUM(earned),0) FROM matches))
    FROM (
      SELECT 2 AS level,100 AS threshold,'白银护卫' AS title UNION ALL
      SELECT 3,300,'黄金精英' UNION ALL SELECT 4,600,'铂金守护者' UNION ALL
      SELECT 5,1000,'钻石女战神' UNION ALL SELECT 6,2000,'星耀守护者' UNION ALL
      SELECT 7,3500,'至尊女王' UNION ALL SELECT 8,5000,'传奇女王' UNION ALL
      SELECT 9,8000,'神话女战神' UNION ALL SELECT 10,12000,'无双女战神'
    ) t
    WHERE (SELECT COALESCE(SUM(earned),0) FROM matches)>=t.threshold
      AND (SELECT COALESCE(SUM(earned),0) FROM matches)-NEW.earned<t.threshold;
END;

CREATE TRIGGER IF NOT EXISTS growth_achievement_claim
AFTER INSERT ON ledger WHEN NEW.kind='achievement' AND NEW.promo>0
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('achievement_claimed','ledger',NEW.id,json_object('code',NEW.ref,'points',NEW.promo));
END;

CREATE TRIGGER IF NOT EXISTS growth_card_received
AFTER INSERT ON game_cards WHEN NEW.source IN ('drop','rare_milestone','rare_chest')
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('card_received','game_cards',NEW.id,json_object('code',NEW.code,'source',NEW.source));
END;

CREATE TRIGGER IF NOT EXISTS growth_rare_claim
AFTER INSERT ON game_rare_claims
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('rare_card_claimed','game_rare_claims',NEW.card_id,json_object('code',NEW.code));
END;

CREATE TRIGGER IF NOT EXISTS growth_wish_insert
AFTER INSERT ON wishes
BEGIN
    INSERT INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('wish_changed','wishes',lower(hex(randomblob(16))),json_object('slot',NEW.slot,'prize_id',NEW.prize_id));
END;
CREATE TRIGGER IF NOT EXISTS growth_wish_update
AFTER UPDATE OF prize_id ON wishes WHEN OLD.prize_id<>NEW.prize_id
BEGIN
    INSERT INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('wish_changed','wishes',lower(hex(randomblob(16))),json_object('slot',NEW.slot,'prize_id',NEW.prize_id));
END;

CREATE TRIGGER IF NOT EXISTS growth_prize_won
AFTER INSERT ON orders WHEN NEW.source IN ('free','custom')
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('prize_won','orders',NEW.id,json_object('prize_id',NEW.prize,'source',NEW.source,'points',NEW.points));
END;
CREATE TRIGGER IF NOT EXISTS growth_prize_fulfilled
AFTER UPDATE OF state ON orders WHEN NEW.state='fulfilled' AND OLD.state<>'fulfilled'
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('prize_fulfilled','orders',NEW.id,json_object('prize_id',NEW.prize,'source',NEW.source,'points',NEW.points));
END;
CREATE TRIGGER IF NOT EXISTS growth_prize_declined
AFTER UPDATE OF state ON orders WHEN NEW.state IN ('cancelled','declined','abandoned') AND OLD.state<>NEW.state
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('prize_declined','orders',NEW.id,json_object('prize_id',NEW.prize,'state',NEW.state));
END;

CREATE TRIGGER IF NOT EXISTS growth_contract_completed
AFTER UPDATE OF state,result ON game_plans WHEN NEW.state='settled' AND OLD.state<>'settled' AND json_valid(NEW.result)
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    SELECT 'contract_completed','game_plans',NEW.match_id||':primary',
           json_object('match_id',NEW.match_id,'tier',NEW.tier,'bonus',json_extract(NEW.result,'$.contract_bonus'))
    WHERE json_extract(NEW.result,'$.contract_success')=1;
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    SELECT 'contract_completed','game_plans',NEW.match_id||':second',
           json_object('match_id',NEW.match_id,'tier',json_extract(NEW.result,'$.second_contract.tier'),
                       'bonus',json_extract(NEW.result,'$.second_contract.bonus'))
    WHERE json_extract(NEW.result,'$.second_contract.success')=1;
END;

CREATE TRIGGER IF NOT EXISTS growth_vault_restored
AFTER UPDATE OF state ON game_vault WHEN NEW.state='restored' AND OLD.state<>'restored'
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('vault_restored','game_vault',NEW.id,json_object('level',NEW.level,'title',NEW.title));
END;

CREATE TRIGGER IF NOT EXISTS growth_reward_task_completed
AFTER UPDATE OF state ON game_reward_tasks WHEN NEW.state='completed' AND OLD.state<>'completed'
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('reward_task_completed','game_reward_tasks',NEW.id,json_object('tier',NEW.tier,'source_kind',NEW.source_kind));
END;

CREATE TRIGGER IF NOT EXISTS growth_challenge_completed
AFTER UPDATE OF state ON game_offers WHEN NEW.state='completed' AND OLD.state<>'completed'
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('challenge_completed','game_offers',NEW.match_id,json_object('level',NEW.level,'task',NEW.task));
END;

CREATE TRIGGER IF NOT EXISTS growth_truth_round_completed
AFTER UPDATE OF state ON match_spins WHEN NEW.kind='truth' AND NEW.state='completed' AND OLD.state<>'completed'
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('truth_round_completed','match_spins',NEW.match_id,json_object('kind','truth'));
END;
CREATE TRIGGER IF NOT EXISTS growth_truth_reversal
AFTER UPDATE OF state ON truth_reversals WHEN NEW.state='accepted' AND OLD.state<>'accepted'
BEGIN
    INSERT OR IGNORE INTO growth_events(event_type,source_type,source_id,payload)
    VALUES('truth_reversal_accepted','truth_reversals',NEW.match_id,json_object('state','accepted'));
END;
'''

def register(app, auth, tx):
    @app.get('/growth/events')
    def events(limit:int=Query(default=50,ge=1,le=100),before:int|None=Query(default=None,ge=1),role=Depends(auth)):
        with tx() as c:
            if before is None:
                rows=c.execute('SELECT * FROM growth_events ORDER BY id DESC LIMIT ?',(limit,)).fetchall()
            else:
                rows=c.execute('SELECT * FROM growth_events WHERE id<? ORDER BY id DESC LIMIT ?',(before,limit)).fetchall()
            items=[]
            for row in rows:
                item=dict(row)
                item['payload']=json.loads(item['payload'])
                items.append(item)
            return {'events':items,'next_cursor':items[-1]['id'] if len(items)==limit else None,'append_only':True}

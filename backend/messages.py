"""Transactional, role-scoped business notifications; no free-form messages."""
from fastapi import Depends, Header, Query
from pydantic import BaseModel, Field

SCHEMA = '''
CREATE TABLE IF NOT EXISTS business_messages(
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    recipient TEXT NOT NULL CHECK(recipient IN ('admin','player')),
    kind TEXT NOT NULL,
    created TEXT NOT NULL,
    read INTEGER NOT NULL DEFAULT 0 CHECK(read IN (0,1))
);
CREATE INDEX IF NOT EXISTS messages_recipient_id ON business_messages(recipient,id);
CREATE INDEX IF NOT EXISTS messages_unread ON business_messages(recipient,read,id);
'''
EVENTS = {
    ('admin','fee_create'): ('player','fee_created','新的陪玩费账单','费用'),
    ('player','fee_choose'): ('admin','fee_chosen','陪玩已选择结算方式','费用'),
    ('admin','fee_settle'): ('player','fee_settled','陪玩费已登记结算','费用'),
    ('player','refund_request'): ('admin','refund_requested','收到本金退款申请','费用'),
    ('player','refund_cancel'): ('admin','refund_cancelled','退款申请已取消','费用'),
    ('admin','refund_paid'): ('player','refund_recorded','已登记外部退款，请核实到账','费用'),
    ('admin','match'): ('player','match_settled','新的战绩已结算','战绩'),
    ('player','exchange'): ('admin','exchange_created','收到奖励兑换订单','订单'),
    ('player','exchange_cancel'): ('admin','exchange_cancelled','兑换订单已取消','订单'),
    ('admin','fulfill'): ('player','order_fulfilled','奖励已登记兑现，请核实','订单'),
    ('player','game_plan'): ('admin','plan_created','下一局计划已创建','计划'),
    ('player','game_cancel'): ('admin','plan_cancelled','下一局计划已取消','计划'),
    ('admin','game_cancel'): ('player','plan_cancelled','下一局计划已取消','计划'),
    ('admin','offer'): ('player','challenge_offered','收到自愿趣味挑战邀请','挑战'),
    ('player','offer_choose'): ('admin','challenge_chosen','挑战选择已更新','挑战'),
    ('player','offer_finish'): ('admin','challenge_finished','挑战状态已更新','挑战'),
    ('player','vault_release'): ('admin','vault_released','虚拟收藏状态已更新','藏宝阁'),
}
LABELS = {kind:(title,section) for _,kind,title,section in EVENTS.values()}
LABELS['draw_awarded'] = ('抽奖奖励已生成订单','订单')


def emit(c, role, body, result, now):
    """Called only once, in the successful business transaction."""
    event = EVENTS.get((role,body.get('op')))
    if role=='player' and body.get('op') in ('free','resolve') and result.get('order_id'):
        event = ('admin','draw_awarded',*LABELS['draw_awarded'])
    if event:
        recipient,kind,_,_ = event
        c.execute('INSERT INTO business_messages(recipient,kind,created) VALUES(?,?,?)',
                  (recipient,kind,now().isoformat()))


def register(app,auth,tx,once,fail):
    class ReadThrough(BaseModel):
        through:int=Field(gt=0,strict=True)

    @app.get('/messages')
    def list_messages(before:int|None=Query(default=None,gt=0),role=Depends(auth)):
        with tx() as c:
            args=(role,before) if before is not None else (role,)
            rows=c.execute('SELECT id,kind,created,read FROM business_messages WHERE recipient=?'+
                           (' AND id<?' if before is not None else '')+
                           ' ORDER BY id DESC LIMIT 101',args).fetchall()
            result=[]
            for r in rows[:100]:
                title,section=LABELS.get(r['kind'],('业务状态更新','首页'))
                result.append(dict(id=r['id'],kind=r['kind'],created=r['created'],
                                   read=bool(r['read']),title=title,section=section))
            count,latest=c.execute('SELECT COALESCE(SUM(1-read),0),COALESCE(MAX(id),0) FROM business_messages WHERE recipient=?',(role,)).fetchone()
            return {'items':result,'unread':count,'latest_id':latest,
                    'next_before':rows[99]['id'] if len(rows)>100 else None}

    @app.post('/messages/read')
    def read_messages(body:ReadThrough,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        def f(c):
            if not c.execute('SELECT 1 FROM business_messages WHERE recipient=? AND id=?',(role,body.through)).fetchone():
                fail(404,'message not found')
            updated=c.execute('UPDATE business_messages SET read=1 WHERE recipient=? AND id<=? AND read=0',(role,body.through)).rowcount
            return {'marked':updated,'through':body.through}
        return once(role,key,{'op':'messages_read','through':body.through},f)

"""Server contracts for RC8 fee and game plan screens (not Android tests)."""
from fastapi.testclient import TestClient
from backend.app import create_app


def client(tmp_path):
    return TestClient(create_app(tmp_path/'rc8.db','a'*40,'b'*40,100000))


def post(c, route, role, key, body):
    return c.post(route,json=body,headers={'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key})


def get(c, route, role='player'):
    return c.get(route,headers={'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40}).json()


def test_fee_screen_cash_and_conversion(tmp_path):
    c=client(tmp_path); fid='rc8-fee-0001'
    body={'fee_id':fid,'cents':2599}
    assert post(c,'/admin/fees','admin','rc8-bill-0001',body).status_code==200
    assert get(c,'/fees')[0]['selected']==0
    assert post(c,f'/fees/{fid}/choose','admin','rc8-admin-choice',{'points':200}).status_code==403
    assert post(c,f'/fees/{fid}/choose','player','rc8-choice-0001',{'points':200}).json()['cash_cents']==599
    assert post(c,f'/admin/fees/{fid}/settle','admin','rc8-stale-choice',{'expected_points':0,'payment_ref':'external-0001'}).status_code==409
    r=post(c,f'/admin/fees/{fid}/settle','admin','rc8-settle-0001',{'expected_points':200,'payment_ref':'external-0001'})
    assert r.status_code==200 and r.json()['heart_points']==200
    assert get(c,'/fees')[0]['state']=='settled'
    assert get(c,'/wallet')['heart']==200


def test_refund_screen_lock_cancel_and_paid(tmp_path):
    c=client(tmp_path); fid='rc8-fee-0002'
    assert post(c,'/admin/fees','admin','rc8-bill-0002',{'fee_id':fid,'cents':2000}).status_code==200
    assert post(c,f'/fees/{fid}/choose','player','rc8-choice-0002',{'points':200}).status_code==200
    assert post(c,f'/admin/fees/{fid}/settle','admin','rc8-settle-0002',{'expected_points':200,'payment_ref':'external-0002'}).status_code==200
    r=post(c,'/refunds','player','rc8-refund-0001',{'points':100}).json(); rid=r['refund_id']
    assert get(c,'/wallet')['heart']==100 and get(c,'/refunds')[0]['state']=='pending'
    assert post(c,f'/refunds/{rid}/cancel','player','rc8-cancel-0001',{}).status_code==200
    assert get(c,'/wallet')['heart']==200
    r=post(c,'/refunds','player','rc8-refund-0002',{'points':200}).json(); rid=r['refund_id']
    assert post(c,f'/admin/refunds/{rid}/paid','player','rc8-forbidden-paid',{'payment_ref':'external-0003'}).status_code==403
    assert post(c,f'/admin/refunds/{rid}/paid','admin','rc8-paid-0001',{'payment_ref':'external-0003'}).json()['cash_cents']==2000
    assert get(c,'/wallet')['heart']==0
    assert get(c,'/refunds')[0]['state']=='paid'


def test_plan_screen_card_reservation_cancel(tmp_path):
    c=client(tmp_path)
    assert post(c,'/admin/matches','admin','rc8-match-0001',{'match_id':'rc8-match-id-1','kills':10,'rank':3}).status_code==200
    card=post(c,'/game/cards/buy','player','rc8-buy-0001',{'code':9}).json()['card_id']
    body={'match_id':'rc8-match-id-2','tier':2,'card_id':card}
    assert post(c,'/game/plans','admin','rc8-admin-plan',body).status_code==403
    assert post(c,'/game/plans','player','rc8-plan-0001',body).status_code==200
    assert get(c,'/game/plans','admin')[0]['match_id']==body['match_id']
    assert next(r for r in get(c,'/game/cards')['inventory'] if r['id']==card)['state']=='reserved'
    assert post(c,'/game/plans/rc8-match-id-2/cancel','player','rc8-cancel-plan',{}).status_code==200
    assert next(r for r in get(c,'/game/cards')['inventory'] if r['id']==card)['state']=='owned'

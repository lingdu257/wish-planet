from concurrent.futures import ThreadPoolExecutor
import pytest
from fastapi.testclient import TestClient
from backend.app import create_app

@pytest.fixture
def c(tmp_path):
    return TestClient(create_app(tmp_path/'test.db','a'*40,'b'*40,100000))
def h(role,key): return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key}
def post(c,path,role,key,body=None): return c.post(path,headers=h(role,key),json=body)
def balance(c): return c.get('/wallet',headers=h('admin','read-wallet')).json()
def fee(c,i='0001',cents=2000,points=200):
    fid='fee-id-'+i
    assert post(c,'/admin/fees','admin','bill-'+i,{'fee_id':fid,'cents':cents}).status_code==200
    assert post(c,f'/fees/{fid}/choose','player','choice-'+i,{'points':points}).status_code==200
    return fid,post(c,f'/admin/fees/{fid}/settle','admin','settle-'+i,{'expected_points':points,'payment_ref':'payment-'+i})
def test_consent_cash_default(c):
    fid='fee-cash-only'
    assert post(c,'/admin/fees','admin','bill-cash',{'fee_id':fid,'cents':2599}).status_code==200
    assert post(c,f'/fees/{fid}/choose','admin','admin-choice',{'points':200}).status_code==403
    assert post(c,f'/admin/fees/{fid}/settle','admin','bad-settlement',{'expected_points':200,'payment_ref':'cash-payment'}).status_code==409
    r=post(c,f'/admin/fees/{fid}/settle','admin','ok-settlement',{'expected_points':0,'payment_ref':'cash-payment'})
    assert r.json()['cash_cents']==2599 and balance(c)['heart']==0

def test_bonus_and_replay(c):
    fid,r=fee(c); assert r.json()['pending_bonus']==25 and balance(c)['heart']==200 and balance(c)['promo']==50
    assert post(c,f'/admin/fees/{fid}/settle','admin','settle-0001',{'expected_points':200,'payment_ref':'payment-0001'}).json()==r.json()
    assert post(c,f'/admin/fees/{fid}/settle','admin','different-key',{'expected_points':200,'payment_ref':'payment-0001'}).status_code==409
    assert balance(c)['heart']==200

def test_explicit_principal_and_no_bonus_loop(c):
    fee(c)
    assert post(c,'/shop/exchange','player','no-principal',{'prize_id':'G06'}).status_code==409
    r=post(c,'/shop/exchange','player','use-principal',{'prize_id':'G06','use_heart':True})
    assert r.json()['heart_used']==200 and r.json()['bonus_released']==0
    assert balance(c)['heart']==0 and balance(c)['promo']==0 and balance(c)['budget']==99950
    oid=r.json()['order_id']
    assert post(c,f'/admin/orders/{oid}/fulfill','admin','fulfill-fee-order').json()['bonus_released']==25
    assert balance(c)['promo']==25

def test_refund_reservation_and_cancel(c):
    fee(c)
    r=post(c,'/refunds','player','refund-request',{'points':200}); rid=r.json()['refund_id']
    assert balance(c)['heart']==0
    assert post(c,'/shop/exchange','player','cannot-spend',{'prize_id':'G06','use_heart':True}).status_code==409
    assert post(c,f'/refunds/{rid}/cancel','player','cancel-refund').status_code==200
    assert balance(c)['heart']==200
    assert post(c,f'/admin/refunds/{rid}/paid','admin','late-payment',{'payment_ref':'refund-payment'}).status_code==409

def test_refund_no_bonus_and_no_reuse(c):
    fee(c)
    r=post(c,'/refunds','player','refund-request',{'points':200}); rid=r.json()['refund_id']
    assert post(c,f'/admin/refunds/{rid}/paid','admin','wrong-payment',{'payment_ref':'payment-0001'}).status_code==409
    assert post(c,f'/admin/refunds/{rid}/paid','admin','refund-paid',{'payment_ref':'refund-payment'}).json()['cash_cents']==2000
    assert balance(c)['promo']==50 and balance(c)['heart']==0
    assert post(c,f'/refunds/{rid}/cancel','player','late-cancel').status_code==409
    assert post(c,'/refunds','player','another-refund',{'points':1}).status_code==409

def test_weekly_bonus_cap(c):
    for i in range(3):
        _,r=fee(c,str(i).zfill(4),10000,1000); assert r.json()['pending_bonus']==(150 if i==0 else 0)
    assert balance(c)['heart']==3000 and balance(c)['promo']==50

def test_concurrent_refunds(c):
    fee(c)
    def call(i): return post(c,'/refunds','player',f'refund-concurrent-{i}',{'points':200})
    with ThreadPoolExecutor(8) as pool: results=list(pool.map(call,range(8)))
    assert sum(r.status_code==200 for r in results)==1
    assert balance(c)['heart']==0

def test_principal_not_draw_funds(c):
    fee(c)
    assert post(c,'/draw/custom','player','draw-request',{'prize_ids':['G33']}).status_code==409
    assert balance(c)['heart']==200

def test_fee_validation(c):
    assert post(c,'/admin/fees','admin','bad-fee-cents',{'fee_id':'fee-0000001','cents':-1}).status_code==422
    fid,r=fee(c); assert r.status_code==200
    assert post(c,f'/fees/{fid}/choose','player','late-choice',{'points':0}).status_code==409

def test_order_cancellation_returns_sources(c):
    fee(c)
    order=post(c,'/shop/exchange','player','place-order',{'prize_id':'G06','use_heart':True}).json()['order_id']
    assert post(c,'/refunds','player','no-double-refund',{'points':200}).status_code==409
    assert post(c,f'/orders/{order}/cancel','player','cancel-order').status_code==200
    assert balance(c)['heart']==200 and balance(c)['promo']==50 and balance(c)['budget']==100000
    assert post(c,f'/orders/{order}/cancel','player','cancel-again').status_code==409
    assert post(c,f'/admin/orders/{order}/fulfill','admin','late-fulfill').status_code==409
    assert post(c,'/refunds','player','refund-after-cancel',{'points':200}).status_code==200

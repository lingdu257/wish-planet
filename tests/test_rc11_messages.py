from concurrent.futures import ThreadPoolExecutor
from fastapi.testclient import TestClient
from backend.app import create_app


def setup(path): return TestClient(create_app(path,'a'*40,'b'*40,100000))
def h(role,key='read-only'): return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key}
def post(c,path,role,key,body): return c.post(path,headers=h(role,key),json=body)
def feed(c,role='player'): return c.get('/messages',headers=h(role)).json()
def bill(c,i): return post(c,'/admin/fees','admin',f'bill-key-{i}',{'fee_id':f'fee-id-{i:04}','cents':1000})


def test_role_isolation_and_no_sensitive_fields(tmp_path):
    c=setup(tmp_path/'db'); assert c.get('/messages').status_code==401
    assert bill(c,1).status_code==200
    p=feed(c); assert p['unread']==1 and p['items'][0]['kind']=='fee_created'
    assert set(p['items'][0])=={'id','kind','created','read','title','section'}
    assert feed(c,'admin')['items']==[]
    assert post(c,'/messages/read','admin','wrong-recipient',{'through':p['latest_id']}).status_code==404
    assert feed(c)['unread']==1


def test_replay_and_failed_operation_no_duplicate(tmp_path):
    c=setup(tmp_path/'db'); a=bill(c,1); assert a.status_code==200
    assert bill(c,1).json()==a.json()
    assert post(c,'/admin/fees','admin','new-bill-key',{'fee_id':'fee-id-0001','cents':1000}).status_code==409
    assert feed(c)['unread']==1
    assert post(c,'/fees/fee-id-0001/choose','admin','wrong-role',{'points':0}).status_code==403
    assert feed(c,'admin')['unread']==0


def test_read_watermark_restart_and_new_event(tmp_path):
    path=tmp_path/'db'; c=setup(path); bill(c,1); old=feed(c)['latest_id']; bill(c,2)
    r=post(c,'/messages/read','player','mark-read-01',{'through':old}); assert r.json()['marked']==1
    c=setup(path); f=feed(c); assert f['unread']==1 and not f['items'][0]['read'] and f['items'][1]['read']
    assert post(c,'/messages/read','player','mark-read-01',{'through':old}).json()==r.json()
    assert feed(c)['unread']==1


def test_concurrent_replay_single_message(tmp_path):
    c=setup(tmp_path/'db')
    with ThreadPoolExecutor(8) as pool: results=list(pool.map(lambda _:bill(c,1),range(8)))
    assert all(r.status_code==200 for r in results) and feed(c)['unread']==1


def test_draw_order_and_read_pagination(tmp_path,monkeypatch):
    c=setup(tmp_path/'db'); monkeypatch.setattr('backend.app.secrets.randbelow',lambda _:0)
    assert post(c,'/draw/free','player','free-draw-01',{}).status_code==200
    assert feed(c,'admin')['items'][0]['kind']=='draw_awarded'
    for i in range(101): assert bill(c,i).status_code==200
    f=feed(c); assert len(f['items'])==100 and f['unread']==101 and f['next_before']
    second=c.get('/messages',params={'before':f['next_before']},headers=h('player')).json()
    assert len(second['items'])==1 and second['items'][0]['id']<f['next_before']
    assert post(c,'/messages/read','player','mark-all-01',{'through':f['latest_id']}).json()['marked']==101
    assert feed(c)['unread']==0

from fastapi.testclient import TestClient
from backend.app import create_app


def h(key): return {'Authorization':'Bearer '+key}

def test_register_and_admin_pair(tmp_path):
    path=tmp_path/'db'; c=TestClient(create_app(path,'a'*40,'b'*40,100000,allow_legacy=False))
    device='dev_'+'A'*43; other='dev_'+'B'*43
    phone='13800000000'; normalized='+8613800000000'
    data={'phone':phone,'nickname':'小星星'}
    assert c.post('/auth/register',headers=h(device),json=data).json()=={'phone':normalized,'nickname':'小星星','state':'pending'}
    assert c.post('/auth/register',headers=h(device),json=data).json()['state']=='pending'
    assert c.post('/auth/register',headers=h(other),json=data).status_code==409
    assert c.post('/auth/device-login',headers=h(other),json={'phone':phone}).status_code==401
    assert c.get('/wallet',headers=h(device)).status_code==401
    assert c.get('/admin/accounts',headers=h(device)).status_code==401
    admin=c.post('/auth/login',headers=h('a'*40)).json()['token']
    old=c.post('/auth/login',headers=h('b'*40)).json()['token']
    rows=c.get('/admin/accounts',headers=h(admin)).json()
    assert rows[0]['phone']==normalized and rows[0]['nickname']=='小星星' and 'device_hash' not in rows[0]
    assert c.post('/admin/accounts/activate',headers=h(old),json={'phone':phone}).status_code==403
    assert c.post('/admin/accounts/activate',headers=h(admin),json={'phone':phone}).json()=={'state':'active'}
    assert c.get('/wallet',headers=h(old)).status_code==401
    assert c.post('/auth/login',headers=h('b'*40)).status_code==401
    login=c.post('/auth/device-login',headers=h(device),json={'phone':phone}).json()
    assert login['role']=='player' and login['state']=='active'
    assert c.get('/wallet',headers=h(login['token'])).status_code==200
    assert c.get('/admin/accounts',headers=h(login['token'])).status_code==403
    assert c.post('/auth/register',headers=h(other),json={'phone':'13900000000','nickname':'另一位'}).json()['state']=='pending'
    assert c.post('/admin/accounts/activate',headers=h(admin),json={'phone':'13900000000'}).status_code==409
    c=TestClient(create_app(path,'a'*40,'b'*40,allow_legacy=False))
    assert c.post('/auth/device-login',headers=h(device),json={'phone':phone}).json()['state']=='active'


def test_registration_needs_device_and_valid_fields(tmp_path):
    c=TestClient(create_app(tmp_path/'db','a'*40,'b'*40,allow_legacy=False))
    assert c.post('/auth/register',json={'phone':'13800000000','nickname':'a'}).status_code==401
    assert c.post('/auth/register',headers=h('dev_'+'A'*43),json={'phone':'12345678900','nickname':'a'}).status_code==422
    assert c.post('/auth/register',headers=h('dev_'+'A'*43),json={'phone':'13800000000','nickname':' '}).status_code==422

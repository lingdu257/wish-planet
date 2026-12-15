from fastapi.testclient import TestClient
from backend.app import create_app


def h(role='player',key='admin-audit-test'):
    return {'Authorization':'Bearer '+('a' if role=='admin' else 'b')*40,'Idempotency-Key':key}


def post(c,path,role='player',key='audit-post',body=None,authorization=None):
    headers=h(role,key)
    if authorization: headers['Authorization']=authorization
    return c.post(path,json=body,headers=headers)


def test_admin_operations_are_audited_once_and_private(tmp_path):
    c=TestClient(create_app(tmp_path/'audit.db','a'*40,'b'*40,100000))
    assert c.get('/admin/audit',headers=h()).status_code==403
    body={'kind':'gift','value':'G33'}
    result=post(c,'/admin/wheel/preset','admin','audit-preset',body)
    assert result.status_code==200
    assert post(c,'/admin/wheel/preset','admin','audit-preset',body).json()==result.json()
    audit_response=c.get('/admin/audit',headers=h('admin'))
    assert audit_response.headers['cache-control']=='no-store'
    rows=audit_response.json()['events']
    assert len(rows)==1
    assert rows[0]['action']=='wheel_preset'
    assert rows[0]['target']=='gift'
    assert rows[0]['request']['value']=='G33'
    assert 'token' not in rows[0]['request']
    assert post(c,'/admin/audit','admin','no-write',{}).status_code==405


def test_account_activation_is_audited_and_phone_is_admin_only(tmp_path):
    c=TestClient(create_app(tmp_path/'accounts.db','a'*40,'b'*40,100000))
    device='dev_'+'A'*43
    registered=post(c,'/auth/register','player','register-audit',
        {'phone':'+8613800138000','nickname':'小愿'},authorization='Bearer '+device)
    assert registered.status_code==200
    assert registered.json()['state']=='pending'
    assert post(c,'/admin/accounts/activate','admin','activate-audit',
        {'phone':'+8613800138000'}).status_code==200
    rows=c.get('/admin/audit',headers=h('admin')).json()['events']
    row=next(x for x in rows if x['action']=='account_activate')
    assert row['target']=='+8613800138000'
    assert row['request']['phone']=='+8613800138000'
    assert c.get('/admin/audit',headers=h()).status_code==403
    assert c.get('/admin/accounts',headers=h()).status_code==403
    assert c.get('/admin/accounts',headers=h('admin')).headers['cache-control']=='no-store'

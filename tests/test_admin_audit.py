import pytest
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
    assert post(c,'/admin/wheel/preset','admin','audit-invalid',{'kind':'gift','value':'NOT-A-PRIZE'}).status_code==409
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
    activation={'phone':'+8613800138000'}
    assert post(c,'/admin/accounts/activate','admin','activate-audit',activation).status_code==200
    assert post(c,'/admin/accounts/activate','admin','activate-replay',activation).json()=={'state':'active'}
    rows=c.get('/admin/audit',headers=h('admin')).json()['events']
    row=next(x for x in rows if x['action']=='account_activate')
    assert row['target']=='+86****8000'
    assert 'phone' not in row['request']
    assert c.get('/admin/audit',headers=h()).status_code==403
    assert c.get('/admin/accounts',headers=h()).status_code==403
    assert c.get('/admin/accounts',headers=h('admin')).headers['cache-control']=='no-store'


def test_admin_audit_cursor_and_append_only(tmp_path):
    import sqlite3
    path=tmp_path/'audit-cursor.db'
    c=TestClient(create_app(path,'a'*40,'b'*40,100000))
    for i in range(3):
        body={'kind':'gift','value':f'G{33-i:02}'}
        assert post(c,'/admin/wheel/preset','admin',f'audit-page-{i}',body).status_code==200
    first=c.get('/admin/audit',params={'limit':2},headers=h('admin')).json()
    assert len(first['events'])==2 and isinstance(first['next_cursor'],int)
    second=c.get('/admin/audit',params={'limit':2,'before':first['next_cursor']},headers=h('admin')).json()
    assert len(second['events'])==1
    assert c.get('/admin/audit',params={'limit':101},headers=h('admin')).status_code==422
    with sqlite3.connect(path) as db:
        with pytest.raises(sqlite3.IntegrityError):
            db.execute("UPDATE admin_audit SET target='tampered' WHERE rowid=1")
        with pytest.raises(sqlite3.IntegrityError):
            db.execute("DELETE FROM admin_audit WHERE rowid=1")


def test_truth_question_and_payment_references_are_not_copied_to_audit(tmp_path):
    c=TestClient(create_app(tmp_path/'redacted.db','a'*40,'b'*40,100000))
    response=post(c,'/spin/topic-preset','admin','truth-preset-audit',{'question':17})
    assert response.status_code==200 and response.json()['question']==17
    rows=c.get('/admin/audit',headers=h('admin')).json()['events']
    row=next(x for x in rows if x['action']=='truth_preset')
    assert row['request']=={'question_configured':True}
    assert 'question' not in row['result']
    assert '17' not in str(row['request'])+str(row['result'])


def test_external_payment_reference_is_not_persisted_in_admin_audit(tmp_path):
    c=TestClient(create_app(tmp_path/'payment-redaction.db','a'*40,'b'*40,100000))
    fee_id='audit-fee-001'
    assert post(c,'/admin/fees','admin','audit-fee-create',{'fee_id':fee_id,'cents':2599}).status_code==200
    response=post(c,f'/admin/fees/{fee_id}/settle','admin','audit-fee-settle',
        {'expected_points':0,'payment_ref':'external-payment-ref-2026'})
    assert response.status_code==200
    rows=c.get('/admin/audit',headers=h('admin')).json()['events']
    row=next(x for x in rows if x['action']=='fee_settle')
    assert row['request']=={'op':'fee_settle','id':fee_id,'expected_points':0}
    assert 'external-payment-ref-2026' not in str(row)

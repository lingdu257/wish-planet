"""RC9 manual match entry API regressions; no Android runtime tests."""
from fastapi.testclient import TestClient
from backend.app import create_app


def setup(tmp_path):
    app = create_app(tmp_path/'manual.db', 'a'*40, 'b'*40, 100000)
    return app, TestClient(app)


def headers(role, key):
    return {'Authorization': 'Bearer '+('a' if role=='admin' else 'b')*40,
            'Idempotency-Key': key}


def test_manual_match_no_photo_required(tmp_path):
    _, c = setup(tmp_path)
    body = {'match_id':'manual-match-0001', 'kills':5, 'rank':10}
    r = c.post('/admin/matches', json=body, headers=headers('admin','manual-submit-01'))
    assert r.status_code == 200 and r.json()['earned'] == 6
    assert c.post('/admin/matches', json=body, headers=headers('admin','manual-submit-01')).json() == r.json()
    assert c.post('/admin/matches', json=body, headers=headers('admin','manual-submit-02')).status_code == 409


def test_manual_match_uses_agreed_plan_id(tmp_path):
    _, c = setup(tmp_path)
    mid = 'agreed-plan-0001'
    assert c.post('/game/plans', json={'match_id':mid,'tier':1}, headers=headers('player','manual-plan-01')).status_code == 200
    body = {'match_id':mid,'kills':3,'rank':10,'rescues':0,'revenge':0,'grenades':0,'squad_wipes':0,'task':0,'boss_alive':False,'boss_zero':False,'teamwork':False,'social_completed':False}
    result = c.post('/admin/matches', json=body, headers=headers('admin','manual-plan-match')).json()
    assert result['game']['contract_success'] is True
    assert result['game']['contract_bonus'] == 3
    plans = c.get('/game/plans', headers=headers('player','manual-plan-list')).json()
    assert plans[0]['match_id']==mid and plans[0]['state']=='settled'


def test_no_media_upload_route_and_invalid_bonus(tmp_path):
    app,c = setup(tmp_path)
    assert not any(any(part in r.path.lower() for part in ('photo','upload','image','album','media')) for r in app.routes)
    body={'match_id':'manual-invalid-01','kills':3,'rank':4,'grenades':1,'squad_wipes':1}
    assert c.post('/admin/matches',json=body,headers=headers('admin','manual-invalid-01')).status_code == 422
    body={'match_id':'manual-invalid-02','kills':0,'rank':1,'boss_alive':False,'boss_zero':True}
    assert c.post('/admin/matches',json=body,headers=headers('admin','manual-invalid-02')).status_code == 422

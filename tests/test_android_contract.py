"""Request shapes used by the RC6 Android client; not Android runtime tests."""
from fastapi.testclient import TestClient
from backend.app import create_app


def client(path, budget=100000):
    return TestClient(create_app(path, 'a'*40, 'b'*40, budget))


def post(c, path, key, body, admin=False):
    headers = {'Authorization': 'Bearer '+('a' if admin else 'b')*40,
               'Idempotency-Key': key}
    return c.post(path, json=body, headers=headers)


def get(c, path, admin=False):
    return c.get(path, headers={'Authorization': 'Bearer '+('a' if admin else 'b')*40}).json()


def test_android_exchange_response_lost_then_restart(tmp_path):
    path = tmp_path/'db.sqlite'
    a = client(path)
    body = {'prize_id':'G01', 'use_heart':False}
    result = post(a, '/shop/exchange', 'android-exchange-01', body).json()
    b = client(path, 0)
    assert post(b, '/shop/exchange', 'android-exchange-01', body).json() == result
    assert get(b, '/wallet')['promo'] == 30
    assert len(get(b, '/orders')) == 1
    assert post(b, '/shop/exchange', 'android-exchange-01', dict(body, prize_id='G02')).status_code == 409
    oid = result['order_id']
    assert post(b, f'/orders/{oid}/cancel', 'android-cancel-01', {}).status_code == 200
    assert get(b, '/wallet')['promo'] == 50


def test_android_draw_offer_and_readback(tmp_path, monkeypatch):
    c = client(tmp_path/'db.sqlite')
    match = {'match_id':'android-match-01', 'kills':20, 'rank':1, 'grenades':0,
             'squad_wipes':0, 'rescues':0, 'revenge':0, 'task':0, 'teamwork':False,
             'boss_alive':False, 'boss_zero':False, 'social_completed':False}
    assert post(c, '/admin/matches', 'android-settle-01', match, True).json()['earned'] == 30
    monkeypatch.setattr('backend.app.secrets.randbelow', lambda n: 0)
    assert post(c, '/draw/free', 'android-free-01', {}).status_code == 200
    before = get(c, '/wallet')['battle']
    result = post(c, '/draw/custom', 'android-custom-01', {'prize_ids':['G33']}).json()
    assert result['state'] == 'offer' and get(c, '/wallet')['battle'] == before
    assert any(d['id'] == result['draw_id'] and d['state'] == 'offer' for d in get(c, '/draws'))
    route = '/draw/'+result['draw_id']+'/resolve'
    reply = post(c, route, 'android-decline-01', {'accept':False}).json()
    assert post(c, route, 'android-decline-01', {'accept':False}).json() == reply
    assert get(c, '/wallet')['battle'] == before


def test_android_snapshot_and_role_routes(tmp_path):
    c = client(tmp_path/'db.sqlite')
    for admin in (False, True):
        assert ('budget' in get(c, '/wallet', admin)) == admin
        assert len(get(c, '/rules', admin)['prizes']) == 33
        assert 'achievements' in get(c, '/progress', admin)
        assert 'catalog' in get(c, '/game/cards', admin)
        assert isinstance(get(c, '/orders', admin), list)
        assert isinstance(get(c, '/draws', admin), list)
    wish = {'slot':'short', 'prize_id':'G06'}
    assert post(c, '/progress/wishes', 'android-wish-01', wish, True).status_code == 403
    assert post(c, '/progress/wishes', 'android-wish-02', wish).status_code == 200
    assert get(c, '/progress')['wishes'][0]['prize']['id'] == 'G06'
    assert post(c, '/progress/achievements/kills100/claim', 'android-claim-01', {}).status_code == 409

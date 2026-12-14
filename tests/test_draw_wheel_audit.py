from datetime import datetime, timedelta, timezone
import sqlite3

import pytest
from fastapi.testclient import TestClient

from backend import app as module


def headers(role="player", key="draw-wheel-audit"):
    token = "a" * 40 if role == "admin" else "b" * 40
    return {"Authorization": "Bearer " + token, "Idempotency-Key": key}


def post(client, path, role, key, body=None):
    kwargs = {} if body is None else {"json": body}
    return client.post(path, headers=headers(role, key), **kwargs)


def make_client(path, budget=100000):
    return TestClient(module.create_app(path, "a" * 40, "b" * 40, budget))


def settle_match(client, match_id):
    return post(
        client,
        "/admin/matches",
        "admin",
        "settle-" + match_id,
        {"match_id": match_id, "kills": 20, "rank": 1},
    )


def test_prize_probability_tables_are_absolute_and_not_normalized():
    prizes = module.RULES["prizes"]
    assert len(prizes) == 33
    assert sum(p["free_ppm"] for p in prizes) == 71614
    assert sum(p["custom_ppm"] for p in prizes) == 358076
    assert 1_000_000 - sum(p["free_ppm"] for p in prizes) == 928386
    assert 1_000_000 - sum(p["custom_ppm"] for p in prizes) == 641924
    assert all(0 < p["free_ppm"] <= 1_000_000 for p in prizes)
    assert all(0 < p["custom_ppm"] <= 1_000_000 for p in prizes)
    for low in prizes:
        for high in prizes:
            if low["points"] < high["points"]:
                assert low["free_ppm"] > high["free_ppm"]
                assert low["custom_ppm"] > high["custom_ppm"]
    assert module.RULES["version"] == "0.16.0"


@pytest.mark.parametrize(
    ("roll", "expected"),
    [(0, "G01"), (29999, "G01"), (30000, "G02"), (71613, "G33"), (71614, None)],
)
def test_free_draw_uses_absolute_probability_boundaries(tmp_path, monkeypatch, roll, expected):
    client = make_client(tmp_path / f"free-{roll}.db")
    original_randbelow = module.secrets.randbelow
    monkeypatch.setattr(module.secrets, "randbelow", lambda upper: roll if upper == 1_000_000 else original_randbelow(upper))
    response = post(client, "/draw/free", "player", f"free-boundary-{roll}")
    assert response.status_code == 200, response.text
    result = response.json()
    assert (result["prize"]["id"] if result["prize"] else None) == expected
    if expected is None:
        assert result["comfort"] == 1
        assert result["misses"] == 1
    else:
        assert result["misses"] == 0


@pytest.mark.parametrize(
    ("roll", "expected"),
    [(0, "G01"), (149999, "G01"), (150000, "G02"), (209999, "G02"), (210000, None)],
)
def test_custom_draw_uses_selected_absolute_weights_without_renormalizing(
    tmp_path, monkeypatch, roll, expected
):
    client = make_client(tmp_path / f"custom-{roll}.db")
    assert settle_match(client, "custom-boundary-match").status_code == 200
    monkeypatch.setattr(module.secrets, "randbelow", lambda upper: roll)
    response = post(
        client,
        "/draw/custom",
        "player",
        f"custom-{roll}",
        {"prize_ids": ["G02", "G01"]},
    )
    assert response.status_code == 200
    result = response.json()
    assert (result["prize"]["id"] if result["prize"] else None) == expected
    if expected is None:
        assert result["state"] == "miss"
        assert client.get("/wallet", headers=headers()).json()["battle"] == 30
    else:
        assert result["state"] == "offer"


def test_free_draw_pity_streak_survives_process_recreation(tmp_path, monkeypatch):
    path = tmp_path / "pity-restart.db"
    base = datetime(2026, 12, 1, 12, tzinfo=timezone(timedelta(hours=8)))
    original_randbelow = module.secrets.randbelow
    monkeypatch.setattr(module.secrets, "randbelow", lambda upper: upper - 1 if upper == 1_000_000 else original_randbelow(upper))
    client = make_client(path)
    for i in range(7):
        monkeypatch.setattr(module, "now", lambda i=i: base + timedelta(days=i))
        result = post(client, "/draw/free", "player", f"pity-restart-{i}").json()
        if i < 6:
            assert result["prize"] is None
            assert result["misses"] == i + 1
        else:
            assert result["pity"] is True
            assert result["prize"]["id"] == "G01"
            assert result["misses"] == 0
        if i in (2, 5):
            client = make_client(path, budget=0)
    assert client.get("/wallet", headers=headers("admin")).json()["misses"] == 0
    assert len(client.get("/orders", headers=headers()).json()) == 1


@pytest.mark.parametrize(
    ("roll", "expected_points"),
    [
        (0, 1), (119, 1), (120, 2), (219, 2), (220, 3),
        (299, 3), (300, 4), (359, 4), (360, 5), (409, 5),
        (410, 6), (444, 6), (445, 7), (469, 7), (470, 8),
        (484, 8), (485, 9), (494, 9), (495, 10), (499, 10),
    ],
)
def test_settlement_point_wheel_weight_boundaries(tmp_path, monkeypatch, roll, expected_points):
    path = tmp_path / f"spin-point-{roll}.db"
    client = make_client(path)
    with sqlite3.connect(path) as db:
        db.execute("UPDATE spin_state SET rounds='[false]', roles='[]' WHERE id=1")
    monkeypatch.setattr(module.secrets, "randbelow", lambda upper: roll)
    assert settle_match(client, f"spin-point-match-{roll:03}").status_code == 200
    result = post(client, "/spin/claim", "player", f"spin-point-claim-{roll}").json()
    assert result["kind"] == "points"
    assert result["points"] == expected_points


@pytest.mark.parametrize(
    ("roll", "group"),
    [(0, 0), (24, 0), (25, 1), (49, 1), (50, 2),
     (69, 2), (70, 3), (89, 3), (90, 4), (99, 4)],
)
def test_truth_topic_category_weight_boundaries(tmp_path, monkeypatch, roll, group):
    path = tmp_path / f"truth-topic-{roll}.db"
    client = make_client(path)
    with sqlite3.connect(path) as db:
        db.execute("UPDATE spin_state SET rounds='[true]', roles='[\"admin\"]' WHERE id=1")
    assert settle_match(client, f"truth-topic-match-{roll:03}").status_code == 200
    result = post(client, "/spin/claim", "player", f"truth-topic-claim-{roll}").json()
    assert result["kind"] == "truth"
    values = iter([roll, 9])
    monkeypatch.setattr(module.secrets, "randbelow", lambda upper: next(values))
    topic = post(
        client,
        f"/spin/{result['match_id']}/topic",
        "player",
        f"truth-topic-select-{roll}",
        {"designated": False},
    ).json()
    assert topic["mode"] == "random"
    assert topic["question"] == group * 10 + 9


def test_stale_wheel_preset_can_be_seen_and_cleared_and_labels_are_correct(tmp_path):
    path = tmp_path / "wheel-presets.db"
    client = make_client(path)
    card_id = "stale-wheel-card-001"
    with sqlite3.connect(path) as db:
        db.execute(
            "INSERT INTO game_cards(id,code,state,week,source,match_id) VALUES(?,1,'owned','2026-W50','audit',NULL)",
            (card_id,),
        )

    saved = post(
        client, "/admin/wheel/preset", "admin", "set-stale-card",
        {"kind": "card", "value": card_id},
    )
    assert saved.status_code == 200

    with sqlite3.connect(path) as db:
        db.execute("UPDATE game_cards SET state='used' WHERE id=?", (card_id,))

    feed = client.get("/wheel/recommendations", headers=headers()).json()["categories"]
    card = next(item for item in feed if item["kind"] == "card")
    assert card["preset"] is None
    assert card["preset_value"] == card_id
    assert card["preset_unavailable"] is True

    cleared = post(
        client, "/admin/wheel/preset", "admin", "clear-stale-card",
        {"kind": "card", "value": None},
    )
    assert cleared.status_code == 200
    feed = client.get("/wheel/recommendations", headers=headers()).json()["categories"]
    card = next(item for item in feed if item["kind"] == "card")
    assert card["preset_value"] is None
    assert card["preset_unavailable"] is False

    contract = next(item for item in feed if item["kind"] == "contract")
    assert "无排名要求" in contract["options"][0]["label"]
    assert "前100" not in contract["options"][0]["label"]

    challenge = next(item for item in feed if item["kind"] == "challenge")
    assert challenge["options"][7]["label"] == "游戏内观察员"

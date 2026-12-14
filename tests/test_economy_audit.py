import sqlite3

import pytest
from fastapi.testclient import TestClient

from backend.app import create_app


ADMIN = "a" * 40
PLAYER = "b" * 40


def headers(role, key, token=None):
    value = token or (ADMIN if role == "admin" else PLAYER)
    return {"Authorization": "Bearer " + value, "Idempotency-Key": key}


def post(client, path, role, key, body=None, token=None):
    return client.post(path, headers=headers(role, key, token), json=body)


def wallet(client):
    return client.get("/wallet", headers=headers("admin", "wallet-read-0001")).json()


def settle_fee(client, suffix, points=200, cents=2000):
    fee_id = "audit-fee-" + suffix
    created = post(client, "/admin/fees", "admin", "bill-" + suffix,
                   {"fee_id": fee_id, "cents": cents})
    assert created.status_code == 200
    chosen = post(client, f"/fees/{fee_id}/choose", "player", "choose-" + suffix,
                  {"points": points})
    assert chosen.status_code == 200
    settled = post(client, f"/admin/fees/{fee_id}/settle", "admin", "settle-" + suffix,
                   {"expected_points": points, "payment_ref": "pay-ref-" + suffix})
    assert settled.status_code == 200
    return fee_id, settled.json()


@pytest.mark.parametrize(
    ("points", "expected_bonus"),
    [(199, 19), (200, 25), (299, 37), (300, 40), (499, 66), (500, 75)],
)
def test_fee_bonus_tier_boundaries(tmp_path, points, expected_bonus):
    client = TestClient(create_app(tmp_path / f"tier-{points}.db", ADMIN, PLAYER, 100000))
    fee_id, result = settle_fee(client, str(points), points=points, cents=points * 10)
    assert result["pending_bonus"] == expected_bonus
    assert wallet(client)["heart"] == points
    assert client.get("/fees", headers=headers("admin", "fees-read-0001")).json()[0]["id"] == fee_id


def test_fee_choice_change_requires_fresh_admin_confirmation(tmp_path):
    client = TestClient(create_app(tmp_path / "choice.db", ADMIN, PLAYER, 100000))
    fee_id = "audit-fee-choice"
    assert post(client, "/admin/fees", "admin", "bill-choice",
                {"fee_id": fee_id, "cents": 3000}).status_code == 200
    assert post(client, f"/fees/{fee_id}/choose", "player", "choice-old",
                {"points": 200}).status_code == 200
    assert post(client, f"/fees/{fee_id}/choose", "player", "choice-new",
                {"points": 250}).status_code == 200
    stale = post(client, f"/admin/fees/{fee_id}/settle", "admin", "settle-stale",
                 {"expected_points": 200, "payment_ref": "stale-payment-ref"})
    assert stale.status_code == 409
    assert wallet(client)["heart"] == 0
    fresh = post(client, f"/admin/fees/{fee_id}/settle", "admin", "settle-fresh",
                 {"expected_points": 250, "payment_ref": "fresh-payment-ref"})
    assert fresh.status_code == 200
    assert fresh.json()["cash_cents"] == 500
    assert wallet(client)["heart"] == 250


def test_principal_allocation_across_fee_lots_and_refund(tmp_path):
    client = TestClient(create_app(tmp_path / "lots.db", ADMIN, PLAYER, 100000))
    first, _ = settle_fee(client, "lot-01")
    second, _ = settle_fee(client, "lot-02")

    order = post(client, "/shop/exchange", "player", "lot-order-0001",
                 {"prize_id": "G07", "use_heart": True}).json()["order_id"]
    assert wallet(client)["heart"] == 100
    fulfilled = post(client, f"/admin/orders/{order}/fulfill", "admin", "lot-fulfill-01")
    assert fulfilled.status_code == 200
    assert fulfilled.json()["bonus_released"] == 37
    assert wallet(client)["promo"] == 37

    refund = post(client, "/refunds", "player", "lot-refund-0001", {"points": 100}).json()
    paid = post(client, f"/admin/refunds/{refund['refund_id']}/paid", "admin",
                "lot-refund-paid", {"payment_ref": "lot-refund-payment"})
    assert paid.status_code == 200
    assert wallet(client)["heart"] == 0
    assert wallet(client)["promo"] == 37

    fees = {row["id"]: row for row in client.get(
        "/fees", headers=headers("admin", "lots-fees-read")).json()}
    assert (fees[first]["remaining"], fees[first]["spent"], fees[first]["released"]) == (0, 200, 25)
    assert (fees[second]["remaining"], fees[second]["spent"], fees[second]["released"]) == (0, 100, 12)


def test_budget_ledger_reconciles_funding_reserve_cancel_and_decline(tmp_path, monkeypatch):
    client = TestClient(create_app(tmp_path / "budget.db", ADMIN, PLAYER, 100000))
    funded = post(client, "/admin/fund", "admin", "fund-budget-01", {"points": 500})
    assert funded.status_code == 200

    order = post(client, "/shop/exchange", "player", "budget-order-01",
                 {"prize_id": "G01"}).json()["order_id"]
    assert wallet(client)["budget"] == 100480
    cancelled = post(client, f"/orders/{order}/cancel", "player", "budget-cancel-01")
    assert cancelled.status_code == 200
    assert wallet(client)["budget"] == 100500

    match = post(client, "/admin/matches", "admin", "budget-match-01",
                 {"match_id": "budget-match-01", "kills": 20, "rank": 1})
    assert match.status_code == 200
    monkeypatch.setattr("backend.app.secrets.randbelow", lambda n: 0)
    draw = post(client, "/draw/custom", "player", "budget-draw-01",
                {"prize_ids": ["G33"]}).json()
    assert draw["state"] == "offer"
    assert wallet(client)["budget"] == 100500 - 2880
    declined = post(client, f"/draw/{draw['draw_id']}/resolve", "player", "budget-decline-01",
                    {"accept": False})
    assert declined.status_code == 200
    assert wallet(client)["budget"] == 100500

    accepted_draw = post(client, "/draw/custom", "player", "budget-draw-02",
                         {"prize_ids": ["G33"]}).json()
    assert accepted_draw["state"] == "offer"
    assert wallet(client)["budget"] == 100500 - 2880
    accepted = post(client, f"/draw/{accepted_draw['draw_id']}/resolve", "player",
                    "budget-accept-02", {"accept": True})
    assert accepted.status_code == 200
    assert wallet(client)["budget"] == 100500 - 2880
    accepted_order = accepted.json()["order_id"]
    assert post(client, f"/admin/orders/{accepted_order}/fulfill", "admin",
                "budget-accepted-fulfill").status_code == 200
    assert wallet(client)["budget"] == 100500 - 2880

    monkeypatch.setattr("backend.app.secrets.randbelow", lambda n: 0)
    free_draw = post(client, "/draw/free", "player", "budget-free-draw-01").json()
    assert free_draw["prize"]["id"] == "G01"
    assert wallet(client)["budget"] == 100480
    free_order = free_draw["order_id"]
    assert post(client, f"/admin/orders/{free_order}/fulfill", "admin",
                "budget-free-fulfill").status_code == 200

    rows = client.get("/admin/budget-ledger", headers=headers("admin", "budget-ledger-read")).json()
    assert sum(row["amount"] for row in rows) == wallet(client)["budget"] == 97600
    kinds = {row["kind"] for row in rows}
    assert {"initial_funding", "fund", "exchange_reserve", "exchange_cancel",
            "custom_draw_reserve", "custom_draw_decline", "free_draw_reserve"} <= kinds
    assert client.get("/admin/budget-ledger", headers=headers("player", "budget-ledger-denied")).status_code == 403


def test_budget_ledger_migration_records_existing_opening_balance(tmp_path):
    path = tmp_path / "legacy-budget.db"
    first = TestClient(create_app(path, ADMIN, PLAYER, 1200))
    assert wallet(first)["budget"] == 1200
    with sqlite3.connect(path) as db:
        db.execute("DROP TABLE budget_ledger")

    migrated = TestClient(create_app(path, ADMIN, PLAYER, 0))
    rows = migrated.get("/admin/budget-ledger", headers=headers("admin", "migrated-budget-read")).json()
    assert len(rows) == 1
    assert rows[0]["kind"] == "migration_opening_balance"
    assert rows[0]["amount"] == wallet(migrated)["budget"] == 1200


def test_exchange_fulfillment_rejects_missing_source_ledger(tmp_path):
    path = tmp_path / "missing-exchange-ledger.db"
    client = TestClient(create_app(path, ADMIN, PLAYER, 100000))
    order = post(client, "/shop/exchange", "player", "missing-ledger-order",
                 {"prize_id": "G01"}).json()["order_id"]
    with sqlite3.connect(path) as db:
        db.execute("DELETE FROM ledger WHERE kind='exchange' AND ref=?", (order,))

    result = post(client, f"/admin/orders/{order}/fulfill", "admin", "missing-ledger-fulfill")
    assert result.status_code == 409
    rows = client.get("/orders", headers=headers("admin", "missing-ledger-orders")).json()
    assert next(row for row in rows if row["id"] == order)["state"] == "pending"


def test_production_exchange_requires_explicit_price_and_principal_confirmation(tmp_path):
    client = TestClient(create_app(tmp_path / "production.db", ADMIN, PLAYER, 100000,
                                   allow_legacy=False))
    admin_token = client.post("/auth/login", headers={"Authorization": "Bearer " + ADMIN}).json()["token"]
    player_token = client.post("/auth/login", headers={"Authorization": "Bearer " + PLAYER}).json()["token"]

    missing = post(client, "/shop/exchange", "player", "production-missing-confirm",
                   {"prize_id": "G01"}, token=player_token)
    assert missing.status_code == 409
    assert client.get("/wallet", headers=headers("admin", "production-wallet-before", admin_token)).json()["promo"] == 50

    confirmed = post(client, "/shop/exchange", "player", "production-confirmed",
                     {"prize_id": "G01", "use_heart": False,
                      "expected_price": 20, "expected_heart": 0}, token=player_token)
    assert confirmed.status_code == 200
    assert client.get("/wallet", headers=headers("admin", "production-wallet", admin_token)).json()["promo"] == 30

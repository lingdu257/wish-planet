"""Rehearse an upgrade and rollback on a generated historical database."""
import hashlib
import importlib
import json
import secrets
import sqlite3
import subprocess
import sys
import tarfile
import tempfile
from contextlib import closing
from pathlib import Path

from fastapi.testclient import TestClient

ROOT = Path(__file__).resolve().parents[1]
OLD = "9aae1e1cbe28025d537ba9e149185e3c3c2eb6ab"


def main(directory):
    archive = directory / "historical.tar"
    with archive.open("wb") as out:
        subprocess.run(["git", "archive", OLD, "backend"], cwd=ROOT, stdout=out, check=True)
    with tarfile.open(archive) as files:
        files.extractall(directory, filter="data")
    (directory / "backend").rename(directory / "prior_backend")
    sys.path[:0] = [str(directory), str(ROOT)]
    old_factory = importlib.import_module("prior_backend.app").create_app
    new_factory = importlib.import_module("backend.app").create_app
    db = directory / "fixture.db"
    snapshot = directory / "snapshot.db"
    restored = directory / "restored.db"
    admin, player = secrets.token_urlsafe(48), secrets.token_urlsafe(48)
    headers = {"Authorization": "Bearer " + player}
    request_headers = {**headers, "Idempotency-Key": "migration-fixture-order"}
    body = {"prize_id": "G01", "expected_price": 20, "expected_heart": 0}

    def read(client, path):
        reply = client.get(path, headers=headers)
        reply.raise_for_status()
        return reply.json()

    def state(client):
        return {path: read(client, path) for path in ("/wallet", "/ledger", "/orders")}

    def replay(client):
        reply = client.post("/shop/exchange", headers=request_headers, json=body)
        reply.raise_for_status()
        return reply.json()

    # Keep a WAL connection open across the write and the online backup.
    with TestClient(old_factory(db, admin, player, 100000)) as old:
        with closing(sqlite3.connect(db)) as live, closing(sqlite3.connect(snapshot)) as backup:
            assert live.execute("PRAGMA journal_mode").fetchone()[0] == "wal"
            original_reply = replay(old)
            original = state(old)
            assert len(original["/orders"]) == 1
            live.backup(backup)
            assert backup.execute("PRAGMA integrity_check").fetchall() == [("ok",)]
    for _ in range(2):
        with TestClient(new_factory(db, admin, player)) as upgraded:
            assert replay(upgraded) == original_reply
            assert state(upgraded) == original
    with closing(sqlite3.connect(db)) as migrated:
        assert migrated.execute("PRAGMA foreign_key_check").fetchall() == []
        assert migrated.execute("PRAGMA integrity_check").fetchall() == [("ok",)]
    with closing(sqlite3.connect(snapshot)) as backup, closing(sqlite3.connect(restored)) as target:
        backup.backup(target)
    with TestClient(old_factory(restored, admin, player)) as rollback:
        assert state(rollback) == original and replay(rollback) == original_reply
        assert state(rollback) == original
    print(json.dumps({"source_revision": OLD, "fixture_orders": 1, "migration_starts": 2,
                      "integrity_check": "ok", "foreign_key_violations": 0,
                      "wallet_orders_ledger_preserved": True, "idempotent_replay": True,
                      "restored_old_server": True,
                      "snapshot_sha256": hashlib.sha256(snapshot.read_bytes()).hexdigest()}, indent=2))


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(prefix="wish-migration-") as folder:
        main(Path(folder))

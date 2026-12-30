"""SQLite connection helpers and schema initialisation."""

from __future__ import annotations

import sqlite3
from pathlib import Path

from .util import utc_now

SCHEMA_PATH = Path(__file__).parent / "schema" / "sqlite.sql"
SCHEMA_VERSION = "1"
SYSTEM_ISSUANCE = "sys:issuance"
ZERO_HASH = "0" * 64


def connect(db_path: str) -> sqlite3.Connection:
    conn = sqlite3.connect(str(db_path), timeout=15.0, isolation_level=None)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys = ON")
    conn.execute("PRAGMA busy_timeout = 15000")
    conn.execute("PRAGMA journal_mode = WAL")
    conn.execute("PRAGMA synchronous = FULL")
    return conn


def init_db(conn: sqlite3.Connection) -> None:
    conn.executescript(SCHEMA_PATH.read_text(encoding="utf-8"))
    conn.execute("BEGIN IMMEDIATE")
    try:
        conn.execute(
            "INSERT OR IGNORE INTO meta (key, value) VALUES ('schema_version', ?)",
            (SCHEMA_VERSION,),
        )
        conn.execute(
            """INSERT OR IGNORE INTO accounts
                   (id, kind, status, balance_units, next_nonce, label, created_at)
               VALUES (?, 'system', 'active', 0, 0, 'simulated issuance', ?)""",
            (SYSTEM_ISSUANCE, utc_now()),
        )
        conn.execute("COMMIT")
    except BaseException:
        conn.execute("ROLLBACK")
        raise

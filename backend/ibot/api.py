"""IBOT Phase 1 HTTP API (FastAPI).

Run locally:
    IBOT_DB_PATH=./data/ibot.db IBOT_MODE=sandbox \
        uvicorn ibot.api:create_app_from_env --factory --port 8000
"""

from __future__ import annotations

import os
from pathlib import Path

from fastapi import FastAPI, Query, Request, Response
from fastapi.encoders import jsonable_encoder
from fastapi.exceptions import RequestValidationError
from fastapi.responses import HTMLResponse, JSONResponse
from pydantic import BaseModel, ConfigDict

from . import __version__
from .ledger import Ledger, LedgerError
from .money import MoneyError, parse_ibt

WEB_DIR = Path(__file__).parent / "web"
DEFAULT_DB_PATH = "data/ibot.db"


class WalletRegisterBody(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    public_key: str
    signature: str
    label: str | None = None


class TransferBody(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    tx: dict
    tx_id: str
    signature: str


class SandboxIssueBody(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    to: str
    amount_units: int | None = None
    amount_ibt: str | None = None
    issuance_id: str | None = None


def create_ledger_from_env() -> Ledger:
    db_path = os.environ.get("IBOT_DB_PATH", DEFAULT_DB_PATH)
    mode = os.environ.get("IBOT_MODE", "sandbox").strip().lower()
    return Ledger(db_path, mode=mode)


def create_app(ledger: Ledger | None = None) -> FastAPI:
    if ledger is None:
        ledger = create_ledger_from_env()

    app = FastAPI(
        title="IBOT Ledger API",
        version=__version__,
        description=(
            "Phase 1 of IBOT: simulated IBT ledger with Ed25519-signed transfers, "
            "double-entry accounting, a fixed 21,000,000 IBT supply cap and "
            "hash-chained audit records. Simulated funds have no monetary value."
        ),
    )
    app.state.ledger = ledger

    @app.exception_handler(LedgerError)
    async def handle_ledger_error(_request: Request, exc: LedgerError) -> JSONResponse:
        return JSONResponse(
            status_code=exc.http_status,
            content={"error": {"code": exc.code, "message": exc.message}},
        )

    @app.exception_handler(RequestValidationError)
    async def handle_validation_error(_request: Request, exc: RequestValidationError) -> JSONResponse:
        return JSONResponse(
            status_code=422,
            content={
                "error": {
                    "code": "INVALID_REQUEST",
                    "message": "request validation failed",
                    "details": jsonable_encoder(exc.errors()),
                }
            },
        )

    @app.get("/", response_class=HTMLResponse, include_in_schema=False)
    def explorer() -> HTMLResponse:
        return HTMLResponse((WEB_DIR / "explorer.html").read_text(encoding="utf-8"))

    @app.get("/health", tags=["system"])
    def health() -> dict:
        return {"status": "ok", "mode": ledger.mode, "version": __version__}

    @app.get("/v1/network", tags=["system"])
    def network() -> dict:
        return ledger.network_state()

    @app.post("/v1/wallets", status_code=201, tags=["wallets"])
    def register_wallet(body: WalletRegisterBody, response: Response) -> dict:
        wallet, created = ledger.register_wallet(body.public_key, body.signature, body.label)
        if not created:
            response.status_code = 200
        return wallet

    @app.get("/v1/wallets/{wallet_id}", tags=["wallets"])
    def get_wallet(wallet_id: str) -> dict:
        return ledger.get_wallet(wallet_id)

    @app.get("/v1/wallets/{wallet_id}/balance", tags=["wallets"])
    def get_balance(wallet_id: str) -> dict:
        wallet = ledger.get_wallet(wallet_id)
        return {
            "wallet_id": wallet["id"],
            "balance_units": wallet["balance_units"],
            "balance_ibt": wallet["balance_ibt"],
            "next_nonce": wallet["next_nonce"],
            "status": wallet["status"],
        }

    @app.get("/v1/wallets/{wallet_id}/transactions", tags=["wallets"])
    def wallet_transactions(
        wallet_id: str,
        limit: int = Query(default=50, ge=1, le=200),
        before_seq: int | None = Query(default=None, ge=1),
    ) -> dict:
        items = ledger.list_wallet_transactions(wallet_id, limit=limit, before_seq=before_seq)
        return {"wallet_id": wallet_id, "transactions": items}

    @app.post("/v1/transactions", status_code=201, tags=["transactions"])
    def submit_transfer(body: TransferBody, response: Response) -> dict:
        envelope = body.model_dump()
        record, created = ledger.apply_transfer(envelope)
        if not created:
            response.status_code = 200
        return {
            "transaction": record,
            "created": created,
            "duplicate": not created,
        }

    @app.get("/v1/transactions/{tx_id}", tags=["transactions"])
    def get_transaction(tx_id: str) -> dict:
        return ledger.get_transaction(tx_id)

    @app.get("/v1/transactions", tags=["transactions"])
    def list_transactions(
        limit: int = Query(default=50, ge=1, le=200),
        before_seq: int | None = Query(default=None, ge=1),
    ) -> dict:
        return {"transactions": ledger.list_transactions(limit=limit, before_seq=before_seq)}

    @app.post("/v1/sandbox/issue", status_code=201, tags=["sandbox"])
    def sandbox_issue(body: SandboxIssueBody, response: Response) -> dict:
        has_units = body.amount_units is not None
        has_ibt = body.amount_ibt is not None
        if has_units == has_ibt:
            raise LedgerError(
                "INVALID_REQUEST",
                "provide exactly one of amount_units or amount_ibt",
                422,
            )
        if has_ibt:
            try:
                amount_units = parse_ibt(body.amount_ibt)
            except MoneyError as exc:
                raise LedgerError("INVALID_AMOUNT", str(exc), 400) from exc
        else:
            amount_units = body.amount_units
        record, created = ledger.sandbox_issue(body.to, amount_units, body.issuance_id)
        if not created:
            response.status_code = 200
        return {
            "transaction": record,
            "created": created,
            "duplicate": not created,
            "warning": "sandbox issuance: simulated IBT with no monetary value",
        }

    @app.get("/v1/ledger/verify", tags=["ledger"])
    def verify_ledger() -> dict:
        return ledger.verify_ledger()

    return app


def create_app_from_env() -> FastAPI:
    return create_app(create_ledger_from_env())

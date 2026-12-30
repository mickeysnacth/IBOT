import pytest
from fastapi.testclient import TestClient

from ibot.api import create_app
from ibot.crypto import WalletKeypair
from ibot.ledger import Ledger
from ibot.money import parse_ibt
from ibot.protocol import create_transfer, create_wallet_registration


@pytest.fixture
def client(tmp_path):
    return TestClient(create_app(Ledger(str(tmp_path / "api.db"), mode="sandbox")))


def register(client, kp, label=None):
    reg = create_wallet_registration(kp, label=label)
    response = client.post("/v1/wallets", json=reg)
    assert response.status_code == 201, response.text
    return response.json()


def test_health_network_and_explorer(client):
    assert client.get("/health").json()["status"] == "ok"
    network = client.get("/v1/network").json()
    assert network["symbol"] == "IBT"
    assert network["max_supply_units"] == parse_ibt("21000000")
    assert network["issued_units"] == 0
    assert network["mode"] == "sandbox" and network["simulated"] is True

    explorer = client.get("/")
    assert explorer.status_code == 200
    assert "IBOT" in explorer.text and "<script" in explorer.text
    docs = client.get("/openapi.json")
    assert docs.status_code == 200
    assert "/v1/transactions" in docs.json()["paths"]


def test_wallet_registration_is_idempotent(client):
    kp = WalletKeypair.generate()
    reg = create_wallet_registration(kp, label="Alice")
    first = client.post("/v1/wallets", json=reg)
    second = client.post("/v1/wallets", json=reg)
    assert first.status_code == 201 and second.status_code == 200
    wallet = first.json()
    assert wallet["id"] == kp.wallet_id and wallet["balance_ibt"] == "0.00000000"

    fetched = client.get(f"/v1/wallets/{kp.wallet_id}").json()
    assert fetched == wallet
    balance = client.get(f"/v1/wallets/{kp.wallet_id}/balance").json()
    assert balance["balance_units"] == 0 and balance["status"] == "active"


def test_register_wallet_validation_error_shape(client):
    response = client.post("/v1/wallets", json={"public_key": "x", "signature": "y", "extra": 1})
    assert response.status_code == 422
    body = response.json()
    assert body["error"]["code"] == "INVALID_REQUEST"


def test_sandbox_issue_transfer_and_fee(client):
    alice, bob = WalletKeypair.generate(), WalletKeypair.generate()
    register(client, alice, "Alice")
    register(client, bob, "Bob")

    issue = client.post("/v1/sandbox/issue", json={"to": alice.wallet_id, "amount_ibt": "500"})
    assert issue.status_code == 201, issue.text
    assert issue.json()["transaction"]["amount_units"] == parse_ibt("500")
    duplicate = client.post("/v1/sandbox/issue", json={"to": alice.wallet_id, "amount_ibt": "500"})
    assert duplicate.status_code == 201  # no issuance_id supplied -> a distinct issuance

    bad = client.post("/v1/sandbox/issue", json={"to": alice.wallet_id, "amount_ibt": "1.5", "amount_units": 1})
    assert bad.status_code == 422 and bad.json()["error"]["code"] == "INVALID_REQUEST"
    bad_amount = client.post("/v1/sandbox/issue", json={"to": alice.wallet_id, "amount_ibt": "1.123456789"})
    assert bad_amount.status_code == 400 and bad_amount.json()["error"]["code"] == "INVALID_AMOUNT"

    envelope = create_transfer(alice, to=bob.wallet_id, amount_units=parse_ibt("125.5"), nonce=0)
    sent = client.post("/v1/transactions", json=envelope)
    assert sent.status_code == 201, sent.text
    record = sent.json()["transaction"]
    assert sent.json()["created"] is True and sent.json()["duplicate"] is False
    assert record["amount_ibt"] == "125.50000000" and record["status"] == "settled"

    replay = client.post("/v1/transactions", json=envelope)
    assert replay.status_code == 200
    assert replay.json()["duplicate"] is True and replay.json()["transaction"]["id"] == record["id"]

    assert client.get(f"/v1/wallets/{alice.wallet_id}/balance").json()["balance_units"] == parse_ibt("1000") - parse_ibt("125.5")
    assert client.get(f"/v1/wallets/{bob.wallet_id}/balance").json()["balance_units"] == parse_ibt("125.5")

    history = client.get(f"/v1/wallets/{bob.wallet_id}/transactions").json()["transactions"]
    assert history[0]["id"] == record["id"]
    tx = client.get(f"/v1/transactions/{record['id']}").json()
    assert len(tx["entries"]) == 2

    verify = client.get("/v1/ledger/verify").json()
    assert verify["valid"] is True and verify["checked"]["transactions"] == 3
    assert client.get("/v1/network").json()["issued_units"] == parse_ibt("1000")


def test_transfer_error_codes_over_http(client):
    alice, mallory = WalletKeypair.generate(), WalletKeypair.generate()
    register(client, alice)
    register(client, mallory)
    client.post("/v1/sandbox/issue", json={"to": alice.wallet_id, "amount_units": parse_ibt("10")})

    overdraft = create_transfer(mallory, to=alice.wallet_id, amount_units=parse_ibt("1"), nonce=0)
    response = client.post("/v1/transactions", json=overdraft)
    assert response.status_code == 409
    assert response.json() == {
        "error": {"code": "INSUFFICIENT_FUNDS", "message": "sender balance is insufficient"}
    }

    malformed = {"tx": {"v": 1}, "tx_id": "tx_x", "signature": "x"}
    response = client.post("/v1/transactions", json=malformed)
    assert response.status_code == 400 and response.json()["error"]["code"] == "INVALID_REQUEST"

    missing = client.get(f"/v1/transactions/{'tx_' + '0' * 64}")
    assert missing.status_code == 404 and missing.json()["error"]["code"] == "UNKNOWN_TRANSACTION"


def test_production_mode_disables_sandbox_issuance(tmp_path):
    ledger = Ledger(str(tmp_path / "prod-api.db"), mode="production")
    client = TestClient(create_app(ledger))
    kp = WalletKeypair.generate()
    reg = create_wallet_registration(kp)
    assert client.post("/v1/wallets", json=reg).status_code == 201
    response = client.post("/v1/sandbox/issue", json={"to": kp.wallet_id, "amount_ibt": "1"})
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "SANDBOX_ONLY"
    assert client.get("/v1/network").json()["mode"] == "production"

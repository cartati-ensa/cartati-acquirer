"""La préparation, contre une fausse banque en mémoire ; aucune VM ni API réelle."""
import datetime as dt
import json
from pathlib import Path
import stat
import tempfile
import unittest
from unittest.mock import patch

import cfl71
import cfl71_prepare as prepare

CREDENTIALS = {role: {"phoneNumber": role, "password": "secret"} for role in ("staff", "client", "merchant")}
ROLES = {"staff": "ADMIN", "client": "CLIENT", "merchant": "MERCHANT"}


class FakeBank:
    def __init__(self, virtual_age_hours=0, refuse=None):
        self.calls, self.cards, self.refuse = [], 0, refuse
        self.expires = dt.datetime.now(dt.timezone.utc) + dt.timedelta(hours=2 - virtual_age_hours)

    def request(self, service, method, path, token=None, body=None, transaction_id=None, expect_json=True):
        self.calls.append((method, path, token, body))
        if path == self.refuse:
            return 403, {}
        if path == "/api/auth/login":
            who = body["phoneNumber"]
            return 200, {"token": "jeton-" + who, "userId": "id-" + who, "role": ROLES[who],
                         "passwordChangeRequired": False}
        if path in ("/api/issuer/cards", "/api/v1/cardholder/virtual-cards"):
            self.cards += 1
            card = {"cardToken": "carte-%d" % self.cards, "pan": str(4000000000000000 + self.cards), "cvv": "123",
                    "expiryMonth": 12, "expiryYear": 2099, "accountNumber": body["accountNumber"]}
            if "virtual" in path:
                card["virtualExpiresAt"] = self.expires.strftime("%Y-%m-%dT%H:%M:%S.123456789Z")
            return 201, card
        return (201 if path == "/api/issuer/accounts" else 200), {}


class PrepareTest(unittest.TestCase):

    def fixtures(self, bank):
        return {"fixtures": prepare.prepare(prepare.Bank(bank), CREDENTIALS)[0]}

    def test_every_scenario_is_ready_once_the_virtual_card_has_expired(self):
        config = self.fixtures(FakeBank(virtual_age_hours=3))
        self.assertEqual({key for key, _, _ in cfl71.CASES}, set(config["fixtures"]))
        for key, _, _ in cfl71.CASES:
            if key == "missing_reconciliation":
                cfl71.reconciliation_config(config)
            else:
                cfl71.fixture(config, key)

    def test_the_expired_card_waits_two_hours(self):
        with self.assertRaisesRegex(cfl71.Blocked, "strictement passé"):
            cfl71.fixture(self.fixtures(FakeBank()), "expired_card")

    def test_one_card_per_scenario_and_only_the_right_one_is_blocked(self):
        bank = FakeBank()
        fixtures = self.fixtures(bank)["fixtures"]
        numbers = [item["cardNumber"] for item in fixtures.values() if "cardNumber" in item]
        self.assertEqual(12, len(set(numbers)))
        blocked = [path for _, path, _, _ in bank.calls if path.endswith("/block")]
        token = "carte-%d" % (int(fixtures["blocked_card"]["cardNumber"]) - 4000000000000000)
        self.assertEqual(["/api/issuer/cards/" + token + "/block"], blocked)

    def test_the_client_creates_the_virtual_card_the_staff_the_others(self):
        bank = FakeBank()
        self.fixtures(bank)
        for _, path, token, _ in bank.calls:
            if path.startswith("/api/issuer/"):
                self.assertEqual("jeton-staff", token)
            if path.endswith("/virtual-cards"):
                self.assertEqual("jeton-client", token)

    def test_a_refusal_stops_before_writing_anything(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "cfl71.json"
            with patch.object(prepare, "ask", return_value=CREDENTIALS), \
                    patch.object(cfl71, "CurlTransport", return_value=FakeBank(refuse="/api/issuer/cards")):
                self.assertEqual(1, prepare.main([str(path)]))
            self.assertFalse(path.exists())

    def test_the_file_is_private_accepted_by_the_runner_and_never_overwritten(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "cfl71.json"
            with patch.object(prepare, "ask", return_value=CREDENTIALS), \
                    patch.object(cfl71, "CurlTransport", return_value=FakeBank()):
                self.assertEqual(0, prepare.main([str(path)]))
                self.assertEqual(0o600, stat.S_IMODE(path.stat().st_mode))
                self.assertIs(False, cfl71.load_config(path)["faultModeSlotConfirmed"])
                self.assertEqual(1, prepare.main([str(path)]))

    def test_the_example_lists_every_scenario(self):
        example = json.loads((Path(__file__).parent / "cfl71.example.json").read_text(encoding="utf-8"))
        self.assertEqual({key for key, _, _ in cfl71.CASES}, set(example["fixtures"]))


if __name__ == "__main__":
    unittest.main()

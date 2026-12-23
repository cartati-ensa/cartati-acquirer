"""Tests du runner et de ses preuves avec transport en mémoire; aucune VM ni API réelle."""
import contextlib
import copy
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import uuid

import cfl71


def config():
    result = {"gatewayUrl": "http://127.0.0.1:8080", "issuerUrl": "http://cartati-issuer:8085",
              "issuerTransport": "docker-curl", "dockerNetwork": "cartati_cartati-network",
              "merchantId": "test-merchant", "exclusiveUseConfirmed": True, "merchantBindingConfirmed": True,
              "faultModeSlotConfirmed": True,
              "credentials": {role: {"phoneNumber": role + "-private-login", "password": "secret-password"}
                              for role in ("staff", "client", "merchant")}, "fixtures": {}}
    for index, (key, _, _) in enumerate(cfl71.CASES):
        if key in cfl71.BLOCKERS:
            continue
        result["fixtures"][key] = {"cardNumber": str(4000000000000000 + index), "cvv": "987",
                                   "expiryMonth": 1, "expiryYear": 2000 if key == "expired_card" else 2099,
                                   "accountNumber": "private-account-" + key.replace("_", "-"), "amountCents": 1000,
                                   "cardState": {"blocked_card": "BLOCKED", "expired_card": "EXPIRED"}.get(key, "ACTIVE"),
                                   "dailyLimitCents": 500 if key == "limit_exceeded" else 100000}
    return result


class MemoryTransport:
    """Petit fournisseur contractuel: sert à éprouver le runner, pas le produit CARTATI."""
    def __init__(self, conf, double_reserve=False, double_capture=False, creation_http=201, staff_role="ADMIN"):
        self.conf = conf
        self.calls, self.orders, self.transactions = [], {}, {}
        self.double_reserve, self.double_capture, self.creation_http = double_reserve, double_capture, creation_http
        self.balances = {key: [500 if key == "insufficient_funds" else 10000, 0] for key in conf["fixtures"]}
        self.otp = "654321"
        self.staff_role = staff_role
        self.fault = None

    def request(self, service, method, path, token=None, body=None, transaction_id=None, expect_json=True):
        self.calls.append((service, method, path))
        if path == "/api/auth/login":
            role = body["phoneNumber"].split("-")[0]
            return 200, {"token": "jwt-private-" + role, "role": {"staff": self.staff_role, "client": "CLIENT", "merchant": "MERCHANT"}[role],
                         "userId": "client-id", "passwordChangeRequired": False}
        if path == "/api/transactions?size=1":
            return 200, {"content": []}
        if path.startswith(cfl71.FAULT_MODE_PATH):
            if method == "GET":
                return 200, {"mode": self.fault}
            if method == "PUT":
                self.fault = path.split("mode=", 1)[1]
                return 200, {}
            if method == "DELETE":
                self.fault = None
                return 200, {}
        if path.startswith("/api/issuer/accounts/"):
            key = next(k for k, item in self.conf["fixtures"].items() if path.endswith(item["accountNumber"]))
            balance, reserved = self.balances[key]
            return 200, {"balanceCents": balance, "reservedBalanceCents": reserved, "currency": "MAD", "status": "ACTIVE", "ownerUserId": "client-id"}
        if path == "/api/transactions" and method == "POST":
            key = next(k for k, item in self.conf["fixtures"].items() if item["cardNumber"] == body["cardNumber"])
            order = body["orderReference"]
            if order in self.orders:
                if self.double_reserve:
                    self.balances[key][1] += body["amountCents"]
                return self.creation_http, copy.deepcopy(self.transactions[self.orders[order]]["response"])
            tx = str(uuid.uuid5(uuid.NAMESPACE_URL, order))
            if key == "timeout_reversal" and self.fault == "BANQUE_LENTE":
                # B expire puis annule: C réserve et libère aussitôt (effet net nul côté soldes).
                response = {"transactionId": tx, "status": "ANNULEE", "refusalCode": "BANQUE_INDISPONIBLE",
                            "otpRequired": False, "amountCents": body["amountCents"], "currency": "MAD",
                            "message": "private-upstream-message", "maskedPan": "private-pan-value"}
                self.transactions[tx] = {"response": response, "key": key, "attempts": 0}
                self.orders[order] = tx
                return self.creation_http, copy.deepcopy(response)
            code = cfl71.REFUSALS.get(key)
            response = {"transactionId": tx, "status": "REFUSEE" if code else "EN_ATTENTE", "refusalCode": code,
                        "otpRequired": code is None, "amountCents": body["amountCents"], "currency": "MAD",
                        "message": "private-upstream-message", "maskedPan": "private-pan-value"}
            self.transactions[tx] = {"response": response, "key": key, "attempts": 0}
            self.orders[order] = tx
            if not code:
                self.balances[key][1] += body["amountCents"]
            return self.creation_http, copy.deepcopy(response)
        tx = next((tx for tx in self.transactions if tx in path), None)
        if tx is None:
            raise AssertionError("Route inattendue dans le fournisseur mémoire")
        entry = self.transactions[tx]
        response, key = entry["response"], entry["key"]
        if method == "GET":
            if path.endswith("/otp"):
                return 200, {"otp": self.otp}
            value = copy.deepcopy(response)
            refusal = value.pop("refusalCode", None)
            # Après reversal, l'autorisation C est ANNULEE sans declineCode (contrat réel).
            value["declineCode"] = None if key == "timeout_reversal" else refusal
            return 200, value
        if path.endswith("/otp"):
            entry["attempts"] += 1
            if body["otp"] == self.otp:
                response.update(status="AUTORISEE", otpRequired=False)
            elif entry["attempts"] == 3:
                response.update(status="REFUSEE", refusalCode="OTP_INVALIDE", otpRequired=False)
                self.balances[key][1] -= 1000
            return 200, copy.deepcopy(response)
        if path.endswith("/capture"):
            if response["status"] != "CAPTUREE":
                self.balances[key][0] -= 1000
                self.balances[key][1] -= 1000
            elif self.double_capture:
                self.balances[key][0] -= 1000
            response.update(status="CAPTUREE", otpRequired=False)
            return 200, copy.deepcopy(response)
        raise AssertionError("Route inattendue dans le fournisseur mémoire")


class RunnerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.conf = config()

    def run_memory(self, transport=None):
        report = cfl71.Report(Path(self.temp.name) / "results", "test-run", executing=True)
        transport = transport or MemoryTransport(self.conf)
        cfl71.Runner(self.conf, transport, report).execute()
        return report, transport

    def test_default_cli_has_no_network_and_never_claims_success(self):
        target = Path(self.temp.name) / "plan"
        with patch.object(cfl71.CurlTransport, "request", side_effect=AssertionError("Réseau interdit")), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(cfl71.main(["--output", str(target)]), 2)
        rows = json.loads((target / "results.json").read_text())["cases"]
        self.assertEqual(len(rows), 13)
        self.assertEqual(sum(row["result"] == "BLOQUE" for row in rows), 4)
        self.assertFalse(any(row["result"] == "REUSSI" for row in rows))

    def test_supported_cases_check_effects_but_full_suite_stays_incomplete(self):
        report, transport = self.run_memory()
        self.assertEqual(sum(row["result"] == "REUSSI" for row in report.data["cases"]), 9)
        self.assertEqual(report.exit_code(), 2)
        self.assertEqual(transport.balances["invalid_otp"], [10000, 0])
        self.assertEqual(transport.balances["duplicate"], [9000, 0])
        self.assertEqual(transport.balances["timeout_reversal"], [10000, 0])
        # Le runner ne déclenche jamais lui-même refund/reversal/cancel: B gère l'annulation en interne.
        operations = ("/refunds", "/reversals", "/cancel")
        self.assertFalse(any(path.endswith(op) for op in operations for _, _, path in transport.calls))
        self.assertIsNone(transport.fault)

    def test_second_reservation_is_detected(self):
        report, _ = self.run_memory(MemoryTransport(self.conf, double_reserve=True))
        duplicate = next(row for row in report.data["cases"] if row["id"] == "duplicate")
        self.assertEqual(duplicate["result"], "ECHEC")
        self.assertEqual(report.exit_code(), 1)

    def test_second_debit_is_detected(self):
        report, _ = self.run_memory(MemoryTransport(self.conf, double_capture=True))
        self.assertEqual(report.exit_code(), 1)
        self.assertIn("solde et réservation", next(row for row in report.data["cases"] if row["id"] == "duplicate")["reason"])

    def test_wrong_amount_in_response_is_detected(self):
        class WrongAmount(MemoryTransport):
            def request(self, *args, **kwargs):
                status, body = super().request(*args, **kwargs)
                if "amountCents" in body:
                    body["amountCents"] += 1
                return status, body
        report, transport = self.run_memory(WrongAmount(self.conf))
        self.assertEqual(report.exit_code(), 1)
        self.assertEqual(len(transport.orders), 1)

    def test_absent_nullable_decline_code_is_accepted_when_there_is_no_refusal(self):
        class NoNullableCode(MemoryTransport):
            def request(self, *args, **kwargs):
                status, body = super().request(*args, **kwargs)
                for key in ("declineCode", "refusalCode"):
                    if body.get(key, 1) is None:
                        body.pop(key)
                return status, body
        report, _ = self.run_memory(NoNullableCode(self.conf))
        self.assertEqual(sum(row["result"] == "REUSSI" for row in report.data["cases"]), 9)

    def test_http_200_on_creation_fails_and_stops_later_payments(self):
        report, transport = self.run_memory(MemoryTransport(self.conf, creation_http=200))
        self.assertEqual(report.data["cases"][0]["result"], "ECHEC")
        self.assertEqual(report.data["cases"][1]["result"], "NON_EXECUTE")
        self.assertEqual(len(transport.orders), 1)
        self.assertIn("orderReference", report.data["cases"][0])

    def test_missing_fixture_creates_no_payment(self):
        self.conf["fixtures"] = {}
        report, transport = self.run_memory()
        self.assertFalse(transport.orders)
        self.assertTrue(all(row["result"] == "BLOQUE" for row in report.data["cases"]))

    def test_wrong_owner_blocks_before_payment(self):
        class WrongOwner(MemoryTransport):
            def request(self, *args, **kwargs):
                status, body = super().request(*args, **kwargs)
                if "ownerUserId" in body:
                    body["ownerUserId"] = "someone-else"
                return status, body
        report, transport = self.run_memory(WrongOwner(self.conf))
        self.assertEqual(report.data["cases"][0]["result"], "BLOQUE")
        self.assertNotIn("accepted", [entry["key"] for entry in transport.transactions.values()])

    def test_reports_do_not_contain_private_inputs_or_upstream_message(self):
        report, _ = self.run_memory()
        evidence = (report.directory / "results.json").read_text() + (report.directory / "results.md").read_text()
        for secret in ("secret-password", "jwt-private", "private-login", "private-account", "private-upstream-message", "private-pan-value", '"otp":', '"cvv":'):
            self.assertNotIn(secret, evidence)
        for item in self.conf["fixtures"].values():
            self.assertNotIn(item["cardNumber"], evidence)

    def test_transport_passes_secrets_only_on_stdin_and_never_pulls_image(self):
        reply = subprocess.CompletedProcess([], 0, '{}\n200', "ignored-private-stderr")
        with patch("cfl71.subprocess.run", return_value=reply) as process:
            cfl71.CurlTransport(self.conf).request("issuer", "POST", "/api/v1/authorizations", "private-token", {"cvv": "987"})
        args, kwargs = process.call_args
        self.assertNotIn("private-token", " ".join(args[0]))
        self.assertNotIn("987", " ".join(args[0]))
        self.assertIn("private-token", kwargs["input"])
        self.assertIn("--pull=never", args[0])
        self.assertEqual(kwargs["timeout"], 30)

    def test_transport_error_discards_sensitive_stderr(self):
        reply = subprocess.CompletedProcess([], 7, "private-body", "private-stderr")
        with patch("cfl71.subprocess.run", return_value=reply):
            with self.assertRaises(cfl71.CheckFailed) as error:
                cfl71.CurlTransport(self.conf).request("gateway", "GET", "/")
        self.assertNotIn("private", str(error.exception))

    def test_private_config_permissions_and_preconditions_are_enforced(self):
        path = Path(self.temp.name) / "private.json"
        path.write_text(json.dumps(self.conf))
        path.chmod(0o644)
        with self.assertRaises(cfl71.CheckFailed):
            cfl71.load_config(path)
        path.chmod(0o600)
        cfl71.load_config(path)
        self.conf["exclusiveUseConfirmed"] = False
        with self.assertRaises(cfl71.CheckFailed):
            cfl71.validate_config(self.conf)

    def test_existing_results_are_not_overwritten(self):
        report = cfl71.Report(Path(self.temp.name) / "plan")
        with self.assertRaises(FileExistsError):
            cfl71.Report(report.directory)

    def test_malformed_remote_decision_is_not_echoed(self):
        value = cfl71.public_decision({"status": "private-data", "transactionId": "not-a-uuid",
                                       "refusalCode": "private-code", "message": "private-message", "otp": "654321"})
        self.assertEqual(value, {"status": "INCONNU", "refusalCode": "INCONNU"})

    def test_unexpected_json_types_are_treated_as_unknown(self):
        self.assertEqual(cfl71.public_decision({"status": [], "declineCode": {}}),
                         {"status": "INCONNU", "declineCode": "INCONNU"})

    def test_interrupt_after_creation_stops_without_an_automatic_retry(self):
        class Interrupted(MemoryTransport):
            def request(self, *args, **kwargs):
                response = super().request(*args, **kwargs)
                if args[:3] == ("gateway", "POST", "/api/transactions"):
                    raise KeyboardInterrupt()
                return response
        report, transport = self.run_memory(Interrupted(self.conf))
        self.assertEqual(report.exit_code(), 1)
        self.assertEqual(len(transport.orders), 1)
        self.assertIn("orderReference", report.data["cases"][0])
        self.assertEqual(report.data["cases"][1]["result"], "NON_EXECUTE")

    def test_fixture_does_not_replace_real_expiry_with_mismatched_valid_card(self):
        self.conf["fixtures"]["expired_card"]["expiryYear"] = 2099
        with self.assertRaises(cfl71.Blocked):
            cfl71.fixture(self.conf, "expired_card")

    def test_each_blocker_reason_names_its_remaining_prerequisite(self):
        prerequisites = {"bank_unavailable": "CFL-41",
                         "full_refund": "CFL-58", "partial_refund": "CFL-58",
                         "missing_reconciliation": "CFL-62"}
        self.assertEqual(set(cfl71.BLOCKERS), set(prerequisites))
        for key, ticket in prerequisites.items():
            self.assertIn(ticket, cfl71.BLOCKERS[key])

    def timeout_row(self, report):
        return next(row for row in report.data["cases"] if row["id"] == "timeout_reversal")

    def test_timeout_reversal_triggers_then_clears_the_fault_without_moving_funds(self):
        report, transport = self.run_memory()
        self.assertEqual(self.timeout_row(report)["result"], "REUSSI")
        fault_methods = [method for _, method, path in transport.calls if cfl71.FAULT_MODE_PATH in path]
        self.assertIn("PUT", fault_methods)
        self.assertIn("DELETE", fault_methods)
        self.assertTrue(any(path.endswith("mode=BANQUE_LENTE")
                            for _, method, path in transport.calls if method == "PUT"))
        # Retour à mode=null confirmé: aucun drapeau de nettoyage non confirmé.
        self.assertIsNone(transport.fault)
        self.assertNotEqual(report.data.get("faultModeCleanupConfirmed"), False)
        self.assertEqual(transport.balances["timeout_reversal"], [10000, 0])

    def test_timeout_reversal_blocked_without_admin_and_no_fault_injected(self):
        report, transport = self.run_memory(MemoryTransport(self.conf, staff_role="AGENT"))
        self.assertEqual(self.timeout_row(report)["result"], "BLOQUE")
        self.assertIn("ADMIN", self.timeout_row(report)["reason"])
        self.assertFalse(any(method == "PUT" for _, method, path in transport.calls if cfl71.FAULT_MODE_PATH in path))

    def test_timeout_reversal_blocked_when_slot_not_confirmed(self):
        self.conf["faultModeSlotConfirmed"] = False
        report, transport = self.run_memory()
        self.assertEqual(self.timeout_row(report)["result"], "BLOQUE")
        self.assertFalse(any("PUT" == method for _, method, path in transport.calls if cfl71.FAULT_MODE_PATH in path))

    def test_fault_is_cleared_even_when_the_annulee_check_fails(self):
        class WrongReversal(MemoryTransport):
            def request(self, *args, **kwargs):
                status, body = super().request(*args, **kwargs)
                if body.get("status") == "ANNULEE":
                    body["status"] = "AUTORISEE"  # décision inattendue pendant la fenêtre de panne
                return status, body
        report, transport = self.run_memory(WrongReversal(self.conf))
        self.assertEqual(self.timeout_row(report)["result"], "ECHEC")
        self.assertIsNone(transport.fault)
        self.assertNotEqual(report.data.get("faultModeCleanupConfirmed"), False)
        self.assertTrue(any(method == "DELETE" for _, method, path in transport.calls if cfl71.FAULT_MODE_PATH in path))

    def test_a_preexisting_fault_stops_and_is_never_touched(self):
        class PreexistingFault(MemoryTransport):
            def __init__(self, *a, **k):
                super().__init__(*a, **k)
                self.fault = "BANQUE_LENTE"  # panne d'un tiers déjà active
        report, transport = self.run_memory(PreexistingFault(self.conf))
        self.assertEqual(self.timeout_row(report)["result"], "ECHEC")
        self.assertEqual(transport.fault, "BANQUE_LENTE")  # on ne désactive pas une panne qu'on n'a pas créée
        self.assertFalse(any(method in ("PUT", "DELETE")
                             for _, method, path in transport.calls if cfl71.FAULT_MODE_PATH in path))

    def test_a_lost_put_response_still_triggers_a_deactivation_attempt(self):
        class LostPut(MemoryTransport):
            def request(self, service, method, path, *a, **k):
                if method == "PUT" and cfl71.FAULT_MODE_PATH in path:
                    self.calls.append((service, method, path))
                    raise cfl71.CheckFailed("Transport interrompu; réponse PUT perdue")
                return super().request(service, method, path, *a, **k)
        report, transport = self.run_memory(LostPut(self.conf))
        self.assertEqual(self.timeout_row(report)["result"], "ECHEC")
        self.assertTrue(any(method == "DELETE" for _, method, path in transport.calls if cfl71.FAULT_MODE_PATH in path))

    def test_a_failed_delete_is_reported_as_unconfirmed_and_not_claimed_clean(self):
        class BrokenDelete(MemoryTransport):
            def request(self, service, method, path, *a, **k):
                if method == "DELETE" and cfl71.FAULT_MODE_PATH in path:
                    self.calls.append((service, method, path))
                    return 503, {}  # désactivation en échec
                return super().request(service, method, path, *a, **k)
        report, transport = self.run_memory(BrokenDelete(self.conf))
        self.assertIs(report.data.get("faultModeCleanupConfirmed"), False)
        self.assertEqual(transport.fault, "BANQUE_LENTE")  # panne laissée active, non masquée
        # Jamais REUSSI et sortie d'échec malgré un parcours A/C correct.
        self.assertEqual(self.timeout_row(report)["result"], "ECHEC")
        self.assertEqual(report.exit_code(), 1)
        evidence = (report.directory / "results.md").read_text()
        self.assertIn("NON confirmée", evidence)

    def test_report_records_reverified_interfaces_without_claiming_deployment(self):
        report = cfl71.Report(Path(self.temp.name) / "plan")
        data = json.loads((report.directory / "results.json").read_text())
        self.assertEqual(data["reverifiedAgainst"], cfl71.REVERIFIED_AGAINST)
        self.assertFalse(data["deployedVersionsVerified"])


if __name__ == "__main__":
    unittest.main()

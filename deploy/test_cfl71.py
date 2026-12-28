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
        if key in cfl71.BLOCKERS or key == "missing_reconciliation":
            continue
        result["fixtures"][key] = {"cardNumber": str(4000000000000000 + index), "cvv": "987",
                                   "expiryMonth": 1, "expiryYear": 2000 if key == "expired_card" else 2099,
                                   "accountNumber": "private-account-" + key.replace("_", "-"), "amountCents": 1000,
                                   "cardState": {"blocked_card": "BLOCKED", "expired_card": "EXPIRED"}.get(key, "ACTIVE"),
                                   "dailyLimitCents": 500 if key == "limit_exceeded" else 100000}
    result["fixtures"]["partial_refund"]["refundAmountCents"] = 400  # < amountCents=1000
    result["fixtures"]["missing_reconciliation"] = {
        "issuerId": "issuer-service",
        "fictionalDate": "2025-01-01",
        "accountNumber": "private-account-reconciliation",
    }
    return result


class MemoryTransport:
    """Petit fournisseur contractuel: sert à éprouver le runner, pas le produit CARTATI."""
    def __init__(self, conf, double_reserve=False, double_capture=False, creation_http=201,
                 staff_role="ADMIN", double_refund=False, bank_unavailable_trigger=0):
        self.conf = conf
        self.calls, self.orders, self.transactions = [], {}, {}
        self.double_reserve, self.double_capture, self.creation_http = double_reserve, double_capture, creation_http
        self.double_refund = double_refund
        self.bank_unavailable_trigger = bank_unavailable_trigger
        self.bank_unavailable_attempts = 0
        self.balances = {key: [500 if key == "insufficient_funds" else 10000, 0] for key in conf["fixtures"]}
        self.otp = "654321"
        self.staff_role = staff_role
        self.fault = None
        self.reconciliation_files = []

    def request(self, service, method, path, token=None, body=None, transaction_id=None, expect_json=True):
        self.calls.append((service, method, path))
        if service == "issuer" and "/api/v1/reconciliation/files" in path:
            if method == "GET":
                if "settlementDate=" in path:
                    return 500, {"status": 500}  # comportement réel de C sur PostgreSQL (vu sur la VM)
                content = [{key: f[key] for key in ("sequenceNumber", "issuerId", "settlementDate")}
                           for f in self.reconciliation_files]
                return 200, {"content": content, "totalElements": len(content)}
            if method == "POST":
                csv_content = body.get("csvContent", "") if isinstance(body, dict) else ""
                invented_tx_id = None
                for line in csv_content.split("\n"):
                    if line.startswith("D;"):
                        parts = line.split(";")
                        if len(parts) > 3:
                            invented_tx_id = parts[3]
                            break
                filename = body.get("filename", "") if isinstance(body, dict) else ""
                seq_str = filename.rsplit("_", 1)[-1].replace(".csv", "")
                seq = int(seq_str) if seq_str.isdigit() else 1
                issuer_id, day, _ = filename.removeprefix("CARTATI_SETTLEMENT_").rsplit("_", 2)
                self.reconciliation_files.append({"sequenceNumber": seq, "filename": filename, "issuerId": issuer_id,
                                                   "settlementDate": f"{day[:4]}-{day[4:6]}-{day[6:]}",
                                                   "fictionalTxId": invented_tx_id})
                return 200, {
                    "validationStatus": "VALID",
                    "processingStatus": "RECONCILED",
                    "fileId": str(uuid.uuid5(uuid.NAMESPACE_URL, filename)),
                    "discrepancies": [{
                        "transactionId": invented_tx_id, "refundId": None,
                        "movementType": "CAPTURE", "discrepancyType": "MISSING_AT_ISSUER",
                        "explanation": "test-not-found",
                    }],
                }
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
            key = next(k for k, item in self.conf["fixtures"].items()
                       if isinstance(item, dict) and item.get("cardNumber") == body["cardNumber"])
            order = body["orderReference"]
            if order in self.orders:
                if self.double_reserve:
                    self.balances[key][1] += body["amountCents"]
                return self.creation_http, copy.deepcopy(self.transactions[self.orders[order]]["response"])
            tx = str(uuid.uuid5(uuid.NAMESPACE_URL, order))
            if key == "bank_unavailable" and self.fault == "BANQUE_INDISPONIBLE":
                self.bank_unavailable_attempts += 1
                if self.bank_unavailable_attempts <= self.bank_unavailable_trigger:
                    return 503, {}   # circuit fermé
                # Circuit ouvert : refus immédiat, C n'est pas contactée
                response = {"transactionId": tx, "status": "REFUSEE", "refusalCode": "BANQUE_INDISPONIBLE",
                            "otpRequired": False, "amountCents": body["amountCents"], "currency": "MAD"}
                self.transactions[tx] = {"response": response, "key": key, "attempts": 0,
                                         "not_at_issuer": True}
                self.orders[order] = tx
                return 201, copy.deepcopy(response)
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
            # C ne connaît pas les transactions refusées par le circuit disjoncteur
            if service == "issuer" and entry.get("not_at_issuer"):
                return 404, {}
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
        if path.endswith("/refunds"):
            refund_id = body.get("refundId") if isinstance(body, dict) else None
            refund_amount = body.get("amountCents", 0) if isinstance(body, dict) else 0
            # Idempotence : même refundId → même réponse, sauf double_refund (crédite quand même)
            if refund_id and refund_id == entry.get("lastRefundId"):
                if self.double_refund:
                    self.balances[key][0] += refund_amount   # second crédit silencieux
                return 200, copy.deepcopy(entry["refundResponse"])
            captured = entry.get("capturedAmount", 1000)
            entry["refundedAmount"] = entry.get("refundedAmount", 0) + refund_amount
            entry["lastRefundId"] = refund_id
            self.balances[key][0] += refund_amount
            if entry["refundedAmount"] >= captured:
                response.update(status="REMBOURSEE")
            result = copy.deepcopy(response)
            result["refundedAmountCents"] = entry["refundedAmount"]
            result["capturedAmountCents"] = captured
            entry["refundResponse"] = copy.deepcopy(result)
            return 200, result
        if path.endswith("/capture"):
            entry["capturedAmount"] = entry.get("capturedAmount", 0) + (body.get("amountCents", 1000) if body else 1000)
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
        self.assertEqual(sum(row["result"] == "BLOQUE" for row in rows), 0)
        self.assertFalse(any(row["result"] == "REUSSI" for row in rows))

    def test_all_cases_succeed_in_memory_with_exit_code_zero(self):
        report, transport = self.run_memory()
        self.assertEqual(sum(row["result"] == "REUSSI" for row in report.data["cases"]), 13)
        self.assertEqual(report.exit_code(), 0)
        self.assertEqual(transport.balances["invalid_otp"], [10000, 0])
        self.assertEqual(transport.balances["duplicate"], [9000, 0])
        self.assertEqual(transport.balances["timeout_reversal"], [10000, 0])
        self.assertEqual(transport.balances["bank_unavailable"], [10000, 0])
        # Le runner ne déclenche jamais reversal ou cancel.
        operations = ("/reversals", "/cancel")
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
        self.assertEqual(sum(row["result"] == "REUSSI" for row in report.data["cases"]), 13)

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
            if "cardNumber" in item:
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

    def test_virtual_expired_card_is_accepted(self):
        # Carte virtuelle CFL-53 : mois/année encore valides + virtualExpiresAt passé
        self.conf["fixtures"]["expired_card"]["expiryYear"] = 2099
        self.conf["fixtures"]["expired_card"]["virtualExpiresAt"] = "2026-01-01T00:00:00Z"
        item = cfl71.fixture(self.conf, "expired_card")
        self.assertIsNotNone(item)

    def test_virtual_expired_card_future_is_blocked(self):
        self.conf["fixtures"]["expired_card"]["expiryYear"] = 2099
        self.conf["fixtures"]["expired_card"]["virtualExpiresAt"] = "2099-01-01T00:00:00Z"
        with self.assertRaises(cfl71.Blocked):
            cfl71.fixture(self.conf, "expired_card")

    def test_virtual_expired_card_malformed_is_blocked(self):
        self.conf["fixtures"]["expired_card"]["expiryYear"] = 2099
        self.conf["fixtures"]["expired_card"]["virtualExpiresAt"] = "2026-01-01"  # sans Z
        with self.assertRaises(cfl71.Blocked):
            cfl71.fixture(self.conf, "expired_card")

    def test_physical_expired_card_still_works(self):
        # La forme standard (expiryYear passé, sans virtualExpiresAt) reste valide
        item = cfl71.fixture(self.conf, "expired_card")
        self.assertIsNotNone(item)
        self.assertIsNone(item.get("virtualExpiresAt"))

    def test_virtual_expired_card_nine_decimals_accepted(self):
        # Java peut renvoyer 9 décimales ; Python 3.10 refuse fromisoformat sur ce format
        self.conf["fixtures"]["expired_card"]["expiryYear"] = 2099
        self.conf["fixtures"]["expired_card"]["virtualExpiresAt"] = "2026-01-01T00:00:00.123456789Z"
        item = cfl71.fixture(self.conf, "expired_card")
        self.assertIsNotNone(item)

    def test_virtual_expired_card_date_only_blocked(self):
        # "2026-01-01Z" sans partie heure ne correspond pas au regex
        self.conf["fixtures"]["expired_card"]["expiryYear"] = 2099
        self.conf["fixtures"]["expired_card"]["virtualExpiresAt"] = "2026-01-01Z"
        with self.assertRaises(cfl71.Blocked):
            cfl71.fixture(self.conf, "expired_card")

    def test_virtual_expired_card_invalid_month_blocked(self):
        # Mois 13 passe le regex mais échoue à strptime
        self.conf["fixtures"]["expired_card"]["expiryYear"] = 2099
        self.conf["fixtures"]["expired_card"]["virtualExpiresAt"] = "2026-13-01T00:00:00Z"
        with self.assertRaises(cfl71.Blocked):
            cfl71.fixture(self.conf, "expired_card")

    def test_virtual_expired_card_full_scenario_succeeds(self):
        # Scénario complet en mémoire : carte virtuelle expirée => expired_card REUSSI
        fixture = self.conf["fixtures"]["expired_card"]
        fixture["expiryYear"] = 2099
        fixture["virtualExpiresAt"] = "2026-01-01T00:00:00Z"
        report, _ = self.run_memory()
        row = next(r for r in report.data["cases"] if r["id"] == "expired_card")
        self.assertEqual(row["result"], "REUSSI")

    def test_no_blocker_remains(self):
        self.assertEqual(cfl71.BLOCKERS, {})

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


    def test_bank_unavailable_refuses_after_five_503s(self):
        report, transport = self.run_memory(MemoryTransport(self.conf, bank_unavailable_trigger=5))
        row = next(r for r in report.data["cases"] if r["id"] == "bank_unavailable")
        self.assertEqual(row["result"], "REUSSI")
        self.assertEqual(transport.bank_unavailable_attempts, 6)  # 5 × 503, 1 × 201
        self.assertEqual(transport.balances["bank_unavailable"], [10000, 0])
        self.assertIsNone(transport.fault)

    def test_bank_unavailable_refuses_immediately(self):
        report, transport = self.run_memory(MemoryTransport(self.conf, bank_unavailable_trigger=0))
        row = next(r for r in report.data["cases"] if r["id"] == "bank_unavailable")
        self.assertEqual(row["result"], "REUSSI")
        self.assertEqual(transport.bank_unavailable_attempts, 1)
        self.assertIsNone(transport.fault)

    def test_bank_unavailable_no_refusal_gives_echec(self):
        report, transport = self.run_memory(MemoryTransport(self.conf, bank_unavailable_trigger=999))
        row = next(r for r in report.data["cases"] if r["id"] == "bank_unavailable")
        self.assertEqual(row["result"], "ECHEC")
        self.assertEqual(report.exit_code(), 1)
        self.assertIsNone(transport.fault)  # panne désactivée même en cas d'échec

    def test_bank_unavailable_blocked_without_admin(self):
        report, transport = self.run_memory(MemoryTransport(self.conf, staff_role="AGENT"))
        row = next(r for r in report.data["cases"] if r["id"] == "bank_unavailable")
        self.assertEqual(row["result"], "BLOQUE")
        self.assertIn("ADMIN", row["reason"])
        self.assertFalse(any(method == "PUT" for _, method, path in transport.calls
                             if cfl71.FAULT_MODE_PATH in path))

    def test_bank_unavailable_blocked_without_slot(self):
        self.conf["faultModeSlotConfirmed"] = False
        report, transport = self.run_memory()
        row = next(r for r in report.data["cases"] if r["id"] == "bank_unavailable")
        self.assertEqual(row["result"], "BLOQUE")
        self.assertFalse(any(method == "PUT" for _, method, path in transport.calls
                             if cfl71.FAULT_MODE_PATH in path))

    def test_bank_unavailable_executed_last(self):
        report, transport = self.run_memory(MemoryTransport(self.conf, bank_unavailable_trigger=0))
        # 13 cas réussis, bank_unavailable toujours à l'index 7 dans le rapport
        self.assertEqual(sum(r["result"] == "REUSSI" for r in report.data["cases"]), 13)
        rows = report.data["cases"]
        self.assertEqual(rows[7]["id"], "bank_unavailable")
        # Ses orderReferences apparaissent en dernier dans transport.orders
        orders_list = list(transport.orders.keys())
        last_other = max((i for i, o in enumerate(orders_list) if "bank_unavailable" not in o), default=-1)
        first_bank = min((i for i, o in enumerate(orders_list) if "bank_unavailable" in o), default=len(orders_list))
        self.assertGreater(first_bank, last_other)

    def test_full_refund_credits_account_and_marks_remboursee(self):
        report, transport = self.run_memory()
        row = next(r for r in report.data["cases"] if r["id"] == "full_refund")
        self.assertEqual(row["result"], "REUSSI")
        self.assertEqual(transport.balances["full_refund"], [10000, 0])  # solde restauré

    def test_partial_refund_keeps_capturee_and_credits_partial_amount(self):
        report, transport = self.run_memory()
        row = next(r for r in report.data["cases"] if r["id"] == "partial_refund")
        self.assertEqual(row["result"], "REUSSI")
        # débit net = amountCents(1000) - refundAmountCents(400) = 600
        self.assertEqual(transport.balances["partial_refund"], [9400, 0])

    def test_second_refund_is_detected_via_balance_check(self):
        report, _ = self.run_memory(MemoryTransport(self.conf, double_refund=True))
        row = next(r for r in report.data["cases"] if r["id"] == "full_refund")
        self.assertEqual(row["result"], "ECHEC")
        self.assertIn("solde et réservation", row["reason"])
        self.assertEqual(report.exit_code(), 1)

    def test_missing_reconciliation_reports_missing_at_issuer_without_balance_change(self):
        report, transport = self.run_memory()
        row = next(r for r in report.data["cases"] if r["id"] == "missing_reconciliation")
        self.assertEqual(row["result"], "REUSSI")
        self.assertNotIn("missing_reconciliation",
                         [e["key"] for e in transport.transactions.values()])
        self.assertEqual(transport.balances["missing_reconciliation"], [10000, 0])

    def test_missing_at_issuer_absent_gives_echec(self):
        class NoDiscrepancy(MemoryTransport):
            def request(self, service, method, path, *args, **kwargs):
                status, body = super().request(service, method, path, *args, **kwargs)
                if service == "issuer" and "/api/v1/reconciliation/files" in path and method == "POST":
                    body["discrepancies"] = []
                return status, body
        report, _ = self.run_memory(NoDiscrepancy(self.conf))
        row = next(r for r in report.data["cases"] if r["id"] == "missing_reconciliation")
        self.assertEqual(row["result"], "ECHEC")

    def test_reconciliation_bad_processing_status_gives_echec(self):
        class BadStatus(MemoryTransport):
            def request(self, service, method, path, *args, **kwargs):
                status, body = super().request(service, method, path, *args, **kwargs)
                if service == "issuer" and "/api/v1/reconciliation/files" in path and method == "POST":
                    body["processingStatus"] = "FAILED_VALIDATION"
                return status, body
        report, _ = self.run_memory(BadStatus(self.conf))
        row = next(r for r in report.data["cases"] if r["id"] == "missing_reconciliation")
        self.assertEqual(row["result"], "ECHEC")

    def test_two_reconciliation_runs_use_consecutive_sequence_numbers(self):
        # Première exécution
        transport1 = MemoryTransport(self.conf)
        report1 = cfl71.Report(Path(self.temp.name) / "run1", "test-run-1", executing=True)
        cfl71.Runner(self.conf, transport1, report1).execute()
        self.assertEqual(len(transport1.reconciliation_files), 1)
        self.assertEqual(transport1.reconciliation_files[0]["sequenceNumber"], 1)

        # Deuxième exécution avec l'état de la première (simule une relance)
        transport2 = MemoryTransport(self.conf)
        transport2.reconciliation_files = list(transport1.reconciliation_files)
        report2 = cfl71.Report(Path(self.temp.name) / "run2", "test-run-2", executing=True)
        cfl71.Runner(self.conf, transport2, report2).execute()
        self.assertEqual(transport2.reconciliation_files[-1]["sequenceNumber"], 2)
        row2 = next(r for r in report2.data["cases"] if r["id"] == "missing_reconciliation")
        self.assertEqual(row2["result"], "REUSSI")

    def reconciliation_with(self, files):
        transport = MemoryTransport(self.conf)
        transport.reconciliation_files = list(files)
        report = cfl71.Report(Path(self.temp.name) / "liste", "test-liste", executing=True)
        cfl71.Runner(self.conf, transport, report).execute()
        return transport, next(r for r in report.data["cases"] if r["id"] == "missing_reconciliation")

    def test_reconciliation_ignores_files_of_other_days_and_issuers(self):
        item = self.conf["fixtures"]["missing_reconciliation"]
        transport, row = self.reconciliation_with([
            {"sequenceNumber": 7, "issuerId": item["issuerId"], "settlementDate": "2026-12-23"},
            {"sequenceNumber": 9, "issuerId": "autre-banque", "settlementDate": item["fictionalDate"]}])
        self.assertEqual("REUSSI", row["result"])
        self.assertEqual(1, transport.reconciliation_files[-1]["sequenceNumber"])

    def test_reconciliation_is_blocked_when_the_list_may_be_incomplete(self):
        item = self.conf["fixtures"]["missing_reconciliation"]
        transport, row = self.reconciliation_with(
            [{"sequenceNumber": 1, "issuerId": item["issuerId"], "settlementDate": "2026-12-23"}] * 100)
        self.assertEqual("BLOQUE", row["result"])
        self.assertEqual(100, len(transport.reconciliation_files))


if __name__ == "__main__":
    unittest.main()

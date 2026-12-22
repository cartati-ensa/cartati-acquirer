#!/usr/bin/env python3
"""CFL-71: plan hors ligne par défaut; exécution explicite sur des fixtures réservées."""
import argparse
import datetime as dt
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
from urllib.parse import quote, urlsplit
import uuid


PREPARED_AGAINST = {
    "acquirer": "01df550dbe9ab34b907bb5713ed83562845b078e",
    "switch": "1c2c9e38ad6df7934a566e08b7457227bffad6c2",
    "issuer": "d5104483b64f8b3edff7e8ea05c7649653b073ae",
}
# Re-vérification des interfaces publiées le 22/12/2026 sur main (routes uniquement, pas les
# images déployées): acquirer d624db1, switch 53c020c, issuer 93a330a. Les endpoints utilisés par
# les huit cas exécutables sont inchangés. La chaîne aval reversal/refund existe désormais (voir
# BLOCKERS); les maillons manquants restent chez leurs responsables (acquéreur A: CFL-58; switch B:
# CFL-41; B/C: CFL-61/CFL-62). Détail daté dans docs/cfl71-scenarios.md.
REVERIFIED_AGAINST = {
    "date": "2026-12-22",
    "acquirer": "d624db1",
    "switch": "53c020c",
    "issuer": "93a330a",
}
# Aucun endpoint manquant n'est simulé en mode réel.
CASES = (
    ("accepted", "Paiement accepté", "201 EN_ATTENTE; OTP 200 AUTORISEE; capture 200 CAPTUREE; débit unique"),
    ("insufficient_funds", "Solde insuffisant", "201 REFUSEE / SOLDE_INSUFFISANT; aucun mouvement"),
    ("blocked_card", "Carte bloquée", "201 REFUSEE / CARTE_BLOQUEE; aucun mouvement"),
    ("expired_card", "Carte expirée", "201 REFUSEE / CARTE_EXPIREE; aucun mouvement"),
    ("limit_exceeded", "Plafond dépassé", "201 REFUSEE / PLAFOND_DEPASSE; aucun mouvement"),
    ("invalid_otp", "OTP invalide", "2 OTP: 200 EN_ATTENTE sans refus; 3e: 200 REFUSEE / OTP_INVALIDE; réservation libérée"),
    ("fraud", "Suspicion de fraude (CVV invalide)", "201 REFUSEE / SUSPICION_FRAUDE; aucun mouvement"),
    ("bank_unavailable", "Banque indisponible", "A→B cible: 200 ANNULEE / BANQUE_INDISPONIBLE après reversal; aucune réservation résiduelle"),
    ("timeout_reversal", "Timeout puis annulation automatique", "B→C > 5 s; reversal; ANNULEE / BANQUE_INDISPONIBLE; aucun débit"),
    ("duplicate", "Demande en doublon", "2 créations identiques: 201, même réponse et transactionId; une réservation; capture rejouée sans double débit"),
    ("full_refund", "Remboursement total", "B→C: 200 SUCCESS; A→B: 200 ACCEPTE / REMBOURSEE; cumul = capturé; crédit exact"),
    ("partial_refund", "Remboursement partiel", "B→C: 200 SUCCESS; A→B: 200 ACCEPTE / CAPTUREE; cumul < capturé; crédit exact"),
    ("missing_reconciliation", "Transaction manquante en réconciliation", "Transaction manquante signalée avec transactionId; format/API encore à livrer"),
)
BLOCKERS = {
    "bank_unavailable": "CFL-41 (switch B): déclencheur de panne ciblé et annulation automatique à livrer côté B. Reversal C (CFL-49) et relais B cancel (CFL-69) fusionnés, mais B répond 503 SERVICE_UNAVAILABLE; aucune panne déclenchée.",
    "timeout_reversal": "CFL-41 (switch B): timeout contrôlé et annulation automatique à livrer côté B. Reversal C (CFL-49) et relais B cancel (CFL-69) disponibles mais non déclenchés automatiquement; aucune latence ou panne injectée.",
    "full_refund": "CFL-58 (acquéreur A): route de remboursement commerçant absente chez A. Relais B refunds (CFL-69) et fournisseur C refunds (CFL-50) fusionnés, mais ne prouvent pas A→B→C sans l'entrée A.",
    "partial_refund": "CFL-58 (acquéreur A): route de remboursement commerçant absente chez A; ne pas appeler directement B ou C pour déclarer le cas complet.",
    "missing_reconciliation": "CFL-61 (switch B)/CFL-62 (issuer C): compensation et réconciliation indisponibles dans les sources examinées; aucun endpoint inventé, aucun SQL destructif.",
}
CODES = {"SOLDE_INSUFFISANT", "CARTE_BLOQUEE", "CARTE_EXPIREE", "PLAFOND_DEPASSE",
         "OTP_INVALIDE", "SUSPICION_FRAUDE", "BANQUE_INDISPONIBLE"}
STATUSES = {"EN_ATTENTE", "AUTORISEE", "REFUSEE", "ANNULEE", "CAPTUREE", "REMBOURSEE"}
REFUSALS = {"insufficient_funds": "SOLDE_INSUFFISANT", "blocked_card": "CARTE_BLOQUEE",
            "expired_card": "CARTE_EXPIREE", "limit_exceeded": "PLAFOND_DEPASSE", "fraud": "SUSPICION_FRAUDE"}


class CheckFailed(Exception):
    """Message statique uniquement: aucune donnée distante/sensible dans les exceptions."""


class Blocked(CheckFailed):
    pass


def require(condition, message):
    if not condition:
        raise CheckFailed(message)


def integer(value):
    return type(value) is int


def public_decision(body):
    """Liste blanche: ne jamais conserver corps brut, message, PAN, CVV, OTP ou JWT."""
    result = {}
    if isinstance(body, dict):
        value = body.get("transactionId")
        if isinstance(value, str):
            try:
                result["transactionId"] = str(uuid.UUID(value))
            except ValueError:
                pass
        status = body.get("status")
        result["status"] = status if isinstance(status, str) and status in STATUSES else "INCONNU"
        for key in ("refusalCode", "declineCode"):
            if key in body:
                value = body[key]
                result[key] = value if value is None or isinstance(value, str) and value in CODES else "INCONNU"
        if type(body.get("otpRequired")) is bool:
            result["otpRequired"] = body["otpRequired"]
        if integer(body.get("amountCents")):
            result["amountCents"] = body["amountCents"]
        if "currency" in body:
            result["currency"] = "MAD" if body["currency"] == "MAD" else "INCONNU"
    return result


def validate_config(config):
    require(isinstance(config, dict), "Configuration JSON objet attendue.")
    for name in ("gatewayUrl", "issuerUrl"):
        value = config.get(name)
        require(isinstance(value, str) and not re.search(r"[\s\x00-\x1f]", value), "URL invalide.")
        url = urlsplit(value)
        require(url.scheme in ("http", "https") and bool(url.hostname) and not url.username
                and not url.password and not url.query and not url.fragment and url.path in ("", "/"),
                "URL HTTP(S) sans identifiants, chemin ni paramètres attendue.")
    require(config.get("issuerTransport") in ("docker-curl", "curl"), "Transport émetteur invalide.")
    require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,127}", config.get("dockerNetwork", "")) is not None,
            "Nom de réseau Docker invalide.")
    require(re.fullmatch(r"[A-Za-z0-9-]{1,64}", config.get("merchantId", "")) is not None,
            "merchantId invalide.")
    require(config.get("exclusiveUseConfirmed") is True, "Réserver les fixtures: exclusiveUseConfirmed doit être true.")
    require(config.get("merchantBindingConfirmed") is True, "Vérifier le rattachement commerçant: merchantBindingConfirmed doit être true.")
    credentials = config.get("credentials")
    require(isinstance(credentials, dict), "Identifiants privés requis.")
    for role in ("staff", "client", "merchant"):
        item = credentials.get(role, {})
        require(isinstance(item, dict) and all(isinstance(item.get(k), str) and item[k]
                for k in ("phoneNumber", "password")), "Identifiants privés incomplets.")
    require(isinstance(config.get("fixtures"), dict), "Objet fixtures requis (les cas sans fixture restent bloqués).")


def load_config(path):
    require(path is not None, "--config est requis pour ce mode.")
    path = Path(path).expanduser()
    info = path.stat()
    require(stat.S_ISREG(info.st_mode) and info.st_uid == os.getuid() and not info.st_mode & 0o077,
            "Le fichier privé doit appartenir à l'utilisateur et être lisible par lui seul (chmod 600).")
    require(info.st_size <= 100000, "Configuration trop volumineuse.")
    config = json.loads(path.read_text(encoding="utf-8"))
    validate_config(config)
    return config


def fixture(config, key):
    item = config["fixtures"].get(key)
    if not isinstance(item, dict):
        raise Blocked("Fixture dédiée absente; aucun paiement créé pour ce cas.")
    valid = (isinstance(item.get("cardNumber"), str) and re.fullmatch(r"\d{13,19}", item["cardNumber"])
             and isinstance(item.get("cvv"), str) and re.fullmatch(r"\d{3,4}", item["cvv"])
             and integer(item.get("expiryMonth")) and 1 <= item["expiryMonth"] <= 12
             and integer(item.get("expiryYear")) and 2000 <= item["expiryYear"] <= 2099
             and integer(item.get("amountCents")) and 0 < item["amountCents"] <= 100000000
             and isinstance(item.get("accountNumber"), str) and re.fullmatch(r"[A-Za-z0-9-]{1,64}", item["accountNumber"]))
    if not valid:
        raise Blocked("Fixture incomplète/invalide; aucun paiement créé pour ce cas.")
    expected_state = {"blocked_card": "BLOCKED", "expired_card": "EXPIRED"}.get(key, "ACTIVE")
    if item.get("cardState") != expected_state:
        raise Blocked("L'état déclaré de la fixture ne correspond pas au scénario.")
    now = dt.datetime.now(dt.timezone.utc)
    expired = (item["expiryYear"], item["expiryMonth"]) < (now.year, now.month)
    if expired != (key == "expired_card"):
        raise Blocked("Utiliser une vraie carte expirée pour ce cas et une date valide pour les autres.")
    if key == "limit_exceeded" and not (integer(item.get("dailyLimitCents"))
            and 0 < item["dailyLimitCents"] < item["amountCents"]):
        raise Blocked("Fixture plafond: déclarer le plafond réel et un montant strictement supérieur.")
    return item


class CurlTransport:
    """Même réseau et image curl que seed-test-cards.sh; secrets transmis sur stdin."""
    def __init__(self, config):
        self.config = config

    def request(self, service, method, path, token=None, body=None, transaction_id=None):
        url = self.config["gatewayUrl" if service == "gateway" else "issuerUrl"].rstrip("/") + path
        options = ["silent", "show-error", "connect-timeout = 5", "max-time = 20",
                   'proto = "=http,https"', 'write-out = "\\n%{http_code}"',
                   "url = " + json.dumps(url), "request = " + json.dumps(method),
                   'header = "Content-Type: application/json"']
        if token:
            options.append("header = " + json.dumps("Authorization: Bearer " + token))
        if transaction_id:
            options.append("header = " + json.dumps("X-Transaction-Id: " + transaction_id))
        if body is not None:
            options.append("data = " + json.dumps(json.dumps(body, separators=(",", ":"))))
        command = ["curl", "-q", "--config", "-"]
        if service == "issuer" and self.config["issuerTransport"] == "docker-curl":
            command = ["docker", "run", "--rm", "-i", "--pull=never", "--network",
                       self.config["dockerNetwork"], "curlimages/curl", "-q", "--config", "-"]
        try:
            result = subprocess.run(command, input="\n".join(options) + "\n", text=True,
                                    stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=30, check=False)
        except (OSError, subprocess.TimeoutExpired):
            raise CheckFailed("Transport interrompu/indisponible; aucun nouvel essai automatique.") from None
        require(result.returncode == 0, "Transport en échec; aucun nouvel essai automatique (ne pas recopier stderr).")
        try:
            raw, status = result.stdout.rsplit("\n", 1)
            status = int(status)
            value = json.loads(raw) if raw else {}
        except (ValueError, TypeError):
            raise CheckFailed("Réponse HTTP/JSON invalide; corps écarté des preuves.") from None
        require(isinstance(value, dict), "Réponse JSON objet attendue; corps écarté des preuves.")
        return status, value


class Report:
    def __init__(self, directory, run_id=None, executing=False):
        self.directory = Path(directory)
        self.directory.mkdir(mode=0o700, parents=True, exist_ok=False)
        self.data = {"runId": run_id or uuid.uuid4().hex[:12],
                     "startedAt": dt.datetime.now(dt.timezone.utc).isoformat(),
                     "mode": "EXECUTION" if executing else "PREPARATION_HORS_LIGNE",
                     "preparedAgainst": PREPARED_AGAINST,
                     "reverifiedAgainst": REVERIFIED_AGAINST,
                     "deployedVersionsVerified": False,
                     "cases": [{"id": key, "scenario": title, "expected": expected,
                                "result": "BLOQUE" if key in BLOCKERS else "NON_EXECUTE",
                                "reason": BLOCKERS.get(key, "Aucune exécution réelle pour ce cas."), "steps": []}
                               for key, title, expected in CASES]}
        self.save()

    def save(self):
        lines = ["# CFL-71 — résultats", "", "Mode: " + self.data["mode"],
                 "", "Les références preparedAgainst décrivent le code lu; les versions déployées restent à vérifier.",
                 "", "| Scénario | Attendu | Obtenu | Motif |", "|---|---|---|---|"]
        for row in self.data["cases"]:
            lines.append("| " + " | ".join(str(row[k]).replace("|", "/").replace("\n", " ")
                         for k in ("scenario", "expected", "result", "reason")) + " |")
        lines += ["", "Les contrôles détaillés attendu/obtenu sont dans results.json.",
                  "Aucun reset automatique: conserver les identifiants et contrôler toute transaction interrompue.", ""]
        for name, content in (("results.json", json.dumps(self.data, ensure_ascii=False, indent=2) + "\n"),
                              ("results.md", "\n".join(lines))):
            tmp = self.directory / (name + ".tmp")
            with tmp.open("w", encoding="utf-8") as output:
                os.chmod(tmp, 0o600)
                output.write(content)
            tmp.replace(self.directory / name)

    def exit_code(self):
        states = [row["result"] for row in self.data["cases"]]
        return 1 if "ECHEC" in states else (0 if all(x == "REUSSI" for x in states) else 2)


class Runner:
    def __init__(self, config, transport, report):
        self.config, self.transport, self.report = config, transport, report
        self.tokens = {}
        self.client_id = None
        self.row = None

    def check(self, label, expected, obtained):
        self.row["steps"].append({"check": label, "expected": expected, "obtained": obtained})
        self.report.save()
        require(expected == obtained, "Écart au contrôle: " + label + ". Arrêt avant le scénario suivant.")

    def call(self, service, method, path, expected_http, role=None, body=None, transaction_id=None):
        status, response = self.transport.request(service, method, path, self.tokens.get(role), body, transaction_id)
        # Ne pas enregistrer le chemin du compte, les paramètres privés ou la réponse brute.
        self.check("HTTP " + service + " " + method, expected_http, status)
        return response

    def login(self):
        for role, allowed in (("staff", {"ADMIN", "AGENT"}), ("client", {"CLIENT"}), ("merchant", {"MERCHANT"})):
            status, response = self.transport.request("gateway", "POST", "/api/auth/login", body=self.config["credentials"][role])
            actual_role = response.get("role")
            if (status != 200 or response.get("passwordChangeRequired") is not False
                    or not isinstance(actual_role, str) or actual_role not in allowed):
                raise Blocked("Connexion/rôle/mot de passe définitif requis; aucun compte modifié.")
            token = response.get("token")
            if not isinstance(token, str) or not re.fullmatch(r"[A-Za-z0-9_.-]+", token):
                raise Blocked("Jeton de connexion absent/invalide; aucun paiement créé.")
            self.tokens[role] = token
            if role == "client":
                self.client_id = response.get("userId")
        status, _ = self.transport.request("gateway", "GET", "/api/transactions?size=1", self.tokens["merchant"])
        if status != 200:
            raise Blocked("Espace commerçant inaccessible: vérifier le rattachement existant; aucun rattachement créé.")

    def account(self, item):
        value = self.call("issuer", "GET", "/api/issuer/accounts/" + quote(item["accountNumber"], safe=""), 200, "staff")
        require(value.get("currency") == "MAD" and value.get("status") == "ACTIVE", "Compte actif en MAD requis.")
        balance, reserved = value.get("balanceCents"), value.get("reservedBalanceCents")
        require(integer(balance) and integer(reserved) and 0 <= reserved <= balance, "Soldes entiers et invariants de compte requis.")
        return {"balanceCents": balance, "reservedBalanceCents": reserved}, value.get("ownerUserId")

    def decision(self, response, status, code=None, pending=False, transaction_id=None, issuer=False):
        expected = {"status": status, "declineCode" if issuer else "refusalCode": code, "otpRequired": pending}
        if not issuer and "amountCents" in self.row:
            expected.update(amountCents=self.row["amountCents"], currency="MAD")
        if transaction_id:
            expected["transactionId"] = transaction_id
        actual = public_decision(response)
        self.check("décision " + ("C" if issuer else "A"), expected,
                   {key: actual.get(key, None if key in ("declineCode", "refusalCode") else "ABSENT") for key in expected})

    def issuer_state(self, transaction_id, status, code=None, pending=False):
        value = self.call("issuer", "GET", "/api/v1/authorizations/" + transaction_id, 200, transaction_id=transaction_id)
        self.decision(value, status, code, pending, transaction_id, issuer=True)

    def balances(self, item, before, debit=0, reservation=0):
        after, _ = self.account(item)
        self.check("solde et réservation C", {"balanceCents": before["balanceCents"] - debit,
                   "reservedBalanceCents": before["reservedBalanceCents"] + reservation}, after)

    def run_case(self, key):
        item = fixture(self.config, key)
        # Les contrôles de préconditions ont lieu avant le premier POST de paiement.
        before, owner = self.account(item)
        amount = item["amountCents"]
        self.row.update(before=before, amountCents=amount)
        self.report.save()
        available = before["balanceCents"] - before["reservedBalanceCents"]
        if (key == "insufficient_funds") != (available < amount):
            raise Blocked("Solde disponible incompatible avec la fixture; aucun paiement créé.")
        if key in ("accepted", "duplicate", "invalid_otp") and (not self.client_id or owner != self.client_id):
            raise Blocked("La carte doit appartenir au porteur connecté; aucun paiement créé.")
        order = "CFL71-" + self.report.data["runId"] + "-" + key
        self.row["orderReference"] = order
        self.report.save()  # Retrouver une création dont la réponse serait perdue.
        cvv = item["cvv"]
        if key == "fraud":
            cvv = cvv[:-1] + str((int(cvv[-1]) + 1) % 10)
        body = {"merchantId": self.config["merchantId"], "orderReference": order,
                "amountCents": amount, "currency": "MAD", "cardNumber": item["cardNumber"],
                "expiryMonth": item["expiryMonth"], "expiryYear": item["expiryYear"], "cvv": cvv}
        response = self.call("gateway", "POST", "/api/transactions", 201, body=body)
        transaction_id = public_decision(response).get("transactionId")
        require(transaction_id is not None, "transactionId UUID absent de la création; conserver orderReference.")
        self.row["transactionId"] = transaction_id
        self.report.save()
        base = "/api/transactions/" + transaction_id
        if key in REFUSALS:
            code = REFUSALS[key]
            self.decision(response, "REFUSEE", code, transaction_id=transaction_id)
            self.issuer_state(transaction_id, "REFUSEE", code)
            self.balances(item, before)
            return
        self.decision(response, "EN_ATTENTE", pending=True, transaction_id=transaction_id)
        self.issuer_state(transaction_id, "EN_ATTENTE", pending=True)
        self.balances(item, before, reservation=amount)
        if key == "duplicate":
            replay = self.call("gateway", "POST", "/api/transactions", 201, body=body)
            self.decision(replay, "EN_ATTENTE", pending=True, transaction_id=transaction_id)
            self.check("réponse de création rejouée à état constant", True, response == replay)
            self.balances(item, before, reservation=amount)
        otp_response = self.call("gateway", "GET", "/api/v1/cardholder/authorizations/" + transaction_id + "/otp", 200, "client")
        otp = otp_response.get("otp")
        require(isinstance(otp, str) and re.fullmatch(r"\d{6}", otp) is not None, "OTP porteur absent ou mal formé (valeur non enregistrée).")
        if key == "invalid_otp":
            wrong = str((int(otp[0]) + 1) % 10) + otp[1:]
            for attempt in range(1, 4):
                result = self.call("gateway", "POST", base + "/otp", 200, body={"otp": wrong})
                final = attempt == 3
                self.decision(result, "REFUSEE" if final else "EN_ATTENTE", "OTP_INVALIDE" if final else None,
                              not final, transaction_id)
                self.balances(item, before, reservation=0 if final else amount)
            self.issuer_state(transaction_id, "REFUSEE", "OTP_INVALIDE")
            return
        result = self.call("gateway", "POST", base + "/otp", 200, body={"otp": otp})
        self.decision(result, "AUTORISEE", transaction_id=transaction_id)
        self.issuer_state(transaction_id, "AUTORISEE")
        self.balances(item, before, reservation=amount)
        for _ in range(2 if key == "duplicate" else 1):
            result = self.call("gateway", "POST", base + "/capture", 200, "merchant", {"amountCents": amount})
            self.decision(result, "CAPTUREE", transaction_id=transaction_id)
            self.issuer_state(transaction_id, "CAPTUREE")
            self.balances(item, before, debit=amount)

    def execute(self):
        try:
            self.login()
        except CheckFailed as error:
            for row in self.report.data["cases"]:
                if row["id"] not in BLOCKERS:
                    row.update(result="BLOQUE", reason=str(error))
            self.report.save()
            return
        stopped = False
        for row in self.report.data["cases"]:
            self.row = row
            if row["id"] in BLOCKERS or stopped:
                continue
            try:
                self.run_case(row["id"])
                row.update(result="REUSSI", reason="HTTP, états A/C et effets financiers vérifiés pendant cette exécution.")
            except Blocked as error:
                row.update(result="BLOQUE", reason=str(error))
            except (CheckFailed, KeyboardInterrupt) as error:
                row.update(result="ECHEC", reason=str(error) if isinstance(error, CheckFailed) else "Interruption opérateur.")
                stopped = True
            self.report.save()


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", help="JSON privé chmod 600, hors dépôt")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--execute", action="store_true", help="Crée/capture des paiements de test; à lancer seulement dans un créneau coordonné")
    mode.add_argument("--check-config", action="store_true", help="Valide la structure et les fixtures hors ligne; aucun appel réseau")
    parser.add_argument("--output", help="Nouveau dossier de résultats (aucun écrasement)")
    args = parser.parse_args(argv)
    try:
        if args.check_config:
            config = load_config(args.config)
            for key, _, _ in CASES:
                if key not in BLOCKERS:
                    try:
                        fixture(config, key)
                        print(key + ": fixture déclarée complète (état serveur non vérifié)")
                    except Blocked as error:
                        print(key + ": BLOQUE — " + str(error))
            print("Configuration vérifiée hors ligne; aucun scénario validé.")
            return 0
        config = load_config(args.config) if args.execute else None
        run_id = uuid.uuid4().hex[:12]
        directory = Path(args.output).expanduser() if args.output else Path.home() / "cartati-cfl71-results" / run_id
        report = Report(directory, run_id, executing=args.execute)
        if args.execute:
            Runner(config, CurlTransport(config), report).execute()
        for row in report.data["cases"]:
            print(row["id"] + ": " + row["result"])
        print("Résultats: " + str(directory.resolve()))
        print("13 scénarios obligatoires; code 0 = tous réussis, 1 = échec, 2 = couverture incomplète.")
        return report.exit_code()
    except (CheckFailed, OSError, ValueError, TypeError):
        print("Configuration/fichier invalide ou résultat inaccessible; aucune donnée privée affichée.", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())

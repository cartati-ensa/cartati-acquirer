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
# Re-vérification des interfaces publiées le 23/12/2026 sur main (routes uniquement, pas les
# images déployées): acquirer ac8a096, switch 3745919, issuer fd01a79. Les endpoints des huit cas
# déjà exécutables sont inchangés. NOUVEAU: le timeout/annulation automatique est désormais livré
# côté switch B (CFL-41) et pilotable via la route encadrant de la Gateway A (CFL-43,
# PUT/DELETE /api/v1/admin/failure-mode, ADMIN): le cas timeout_reversal devient exécutable dans un
# créneau coordonné. Restent bloqués: banque indisponible (CFL-41 livré mais mode BANQUE_INDISPONIBLE
# renvoie 503 sans reversal -> attendu à arbitrer), remboursements (acquéreur A: CFL-58), réconciliation
# (CFL-61 côté B expose un déclencheur interne POST /api/v1/admin/settlements non exposé par la Gateway;
# la réconciliation CFL-62 côté émetteur C reste à faire). Détail daté dans docs/cfl71-scenarios.md.
# Aucune panne déclenchée dans cette préparation.
# Re-vérification du 28/12/2026 sur main: acquirer aa9df85, switch 489846d, issuer b8f5892.
# NOUVEAU: CFL-58 (acquéreur A) fusionné: POST /api/transactions/{id}/refunds disponible; full_refund
# et partial_refund désormais exécutables. CFL-62 (émetteur C) fusionné: POST
# /api/v1/reconciliation/files accepte {filename,csvContent} JSON + Bearer staff; missing_reconciliation
# désormais exécutable. bank_unavailable également exécutable: circuit disjoncteur (≤6 tentatives,
# 503 puis 201 REFUSEE/BANQUE_INDISPONIBLE), exécuté en dernier (circuit ouvert ~15 s).
# Plus aucun cas bloqué.
REVERIFIED_AGAINST = {
    "date": "2026-12-28",
    "acquirer": "aa9df85",
    "switch": "489846d",
    "issuer": "b8f5892",
}
# CFL-43 (Gateway A) : route encadrant vers le mode panne du switch, protégée par rôle ADMIN.
FAULT_MODE_PATH = "/api/v1/admin/failure-mode"
# Aucun endpoint manquant n'est simulé en mode réel.
CASES = (
    ("accepted", "Paiement accepté", "201 EN_ATTENTE; OTP 200 AUTORISEE; capture 200 CAPTUREE; débit unique"),
    ("insufficient_funds", "Solde insuffisant", "201 REFUSEE / SOLDE_INSUFFISANT; aucun mouvement"),
    ("blocked_card", "Carte bloquée", "201 REFUSEE / CARTE_BLOQUEE; aucun mouvement"),
    ("expired_card", "Carte expirée", "201 REFUSEE / CARTE_EXPIREE; aucun mouvement"),
    ("limit_exceeded", "Plafond dépassé", "201 REFUSEE / PLAFOND_DEPASSE; aucun mouvement"),
    ("invalid_otp", "OTP invalide", "2 OTP: 200 EN_ATTENTE sans refus; 3e: 200 REFUSEE / OTP_INVALIDE; réservation libérée"),
    ("fraud", "Suspicion de fraude (CVV invalide)", "201 REFUSEE / SUSPICION_FRAUDE; aucun mouvement"),
    ("bank_unavailable", "Banque indisponible", "fault BANQUE_INDISPONIBLE; ≤6 tentatives; 503 (circuit fermé) puis 201 REFUSEE/BANQUE_INDISPONIBLE (circuit ouvert); C: 404 (rien n'est parti à la banque); aucun débit"),
    ("timeout_reversal", "Timeout puis annulation automatique", "Mode BANQUE_LENTE (CFL-43): B expire à 5 s, reversal auto; A 201 ANNULEE / BANQUE_INDISPONIBLE; C ANNULEE; aucun débit; réservation libérée"),
    ("duplicate", "Demande en doublon", "2 créations identiques: 201, même réponse et transactionId; une réservation; capture rejouée sans double débit"),
    ("full_refund", "Remboursement total", "paiement+OTP+capture; POST /refunds total; REMBOURSEE; refundedAmountCents=capturé; crédit exact; replay refundId sans second crédit"),
    ("partial_refund", "Remboursement partiel", "paiement+OTP+capture; POST /refunds montant partiel; CAPTUREE; refundedAmountCents<capturé; crédit partiel; replay sans second crédit"),
    ("missing_reconciliation", "Transaction manquante en réconciliation", "POST /api/v1/reconciliation/files (JWT staff, réseau interne); transaction fictive absente signalée MISSING_AT_ISSUER; aucun solde modifié"),
)
BLOCKERS = {}
# Cas différé : exécuté EN DERNIER car le circuit disjoncteur reste ouvert ~15 s après BANQUE_INDISPONIBLE,
# ce qui ferait échouer les paiements suivants sur le switch commun.
DEFERRED_LAST = frozenset({"bank_unavailable"})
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
        if integer(body.get("refundedAmountCents")):
            result["refundedAmountCents"] = body["refundedAmountCents"]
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
    # Garde du mode panne (CFL-43): global au switch, donc opt-in explicite par créneau coordonné.
    require(isinstance(config.get("faultModeSlotConfirmed", False), bool), "faultModeSlotConfirmed doit être un booléen.")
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
    if key == "expired_card":
        virtual_expires_at = item.get("virtualExpiresAt")
        if virtual_expires_at is not None:
            # Carte virtuelle CFL-53 : expiryMonth/Year encore valides, virtualExpiresAt strictement passé.
            if expired:
                raise Blocked("Carte virtuelle expirée : expiryMonth/Year doivent être encore valides ; utiliser la forme standard pour une carte physique expirée.")
            _VAT_RE = r"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\.[0-9]{1,9})?Z"
            if not (isinstance(virtual_expires_at, str) and re.fullmatch(_VAT_RE, virtual_expires_at)):
                raise Blocked("virtualExpiresAt doit être ISO 8601 UTC avec secondes et suffixe Z (ex. 2026-12-28T10:00:00Z).")
            try:
                vat = dt.datetime.strptime(virtual_expires_at[:19], "%Y-%m-%dT%H:%M:%S").replace(tzinfo=dt.timezone.utc)
            except ValueError:
                raise Blocked("virtualExpiresAt malformé (ISO 8601 UTC attendu, ex. 2026-12-28T10:00:00Z).")
            if vat >= now:
                raise Blocked("virtualExpiresAt doit être strictement passé (carte virtuelle non encore expirée).")
        elif not expired:
            raise Blocked("Utiliser une vraie carte expirée (mois/année passés) ou une carte virtuelle expirée (virtualExpiresAt).")
    elif expired:
        raise Blocked("Utiliser une vraie carte expirée pour ce cas et une date valide pour les autres.")
    if key == "limit_exceeded" and not (integer(item.get("dailyLimitCents"))
            and 0 < item["dailyLimitCents"] < item["amountCents"]):
        raise Blocked("Fixture plafond: déclarer le plafond réel et un montant strictement supérieur.")
    if key == "partial_refund":
        if not (integer(item.get("refundAmountCents")) and 0 < item["refundAmountCents"] < item["amountCents"]):
            raise Blocked("Fixture remboursement partiel: refundAmountCents requis et < amountCents.")
    return item


def reconciliation_config(config):
    item = config["fixtures"].get("missing_reconciliation")
    if not isinstance(item, dict):
        raise Blocked("Fixture réconciliation absente; aucun fichier envoyé.")
    issuer_id = item.get("issuerId")
    if not (isinstance(issuer_id, str) and re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,127}", issuer_id)):
        raise Blocked("issuerId invalide dans la fixture réconciliation.")
    fictional_date = item.get("fictionalDate")
    if not (isinstance(fictional_date, str) and re.fullmatch(r"\d{4}-\d{2}-\d{2}", fictional_date)):
        raise Blocked("fictionalDate invalide (YYYY-MM-DD requis).")
    try:
        date = dt.date.fromisoformat(fictional_date)
        if date >= dt.date.today() - dt.timedelta(days=10):
            raise Blocked("fictionalDate doit être antérieure à J-10 (le switch B revérifie les fichiers des 7 derniers jours chaque nuit).")
    except ValueError:
        raise Blocked("fictionalDate malformée.")
    if not (isinstance(item.get("accountNumber"), str)
            and re.fullmatch(r"[A-Za-z0-9-]{1,64}", item["accountNumber"])):
        raise Blocked("accountNumber invalide dans la fixture réconciliation.")
    return item


class CurlTransport:
    """Même réseau et image curl que seed-test-cards.sh; secrets transmis sur stdin."""
    def __init__(self, config):
        self.config = config

    def request(self, service, method, path, token=None, body=None, transaction_id=None, expect_json=True):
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
            # Les routes encadrant (CFL-43) répondent en texte: on ne retient que le code HTTP.
            value = json.loads(raw) if (raw and expect_json) else {}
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
                  "Aucun reset automatique: conserver les identifiants et contrôler toute transaction interrompue."]
        if self.data.get("faultModeCleanupConfirmed") is False:
            lines += ["", "**ALERTE: désactivation du mode panne NON confirmée.** Arrêter la panne "
                      "manuellement (DELETE " + FAULT_MODE_PATH + ") et vérifier mode=null avant toute suite."]
        lines.append("")
        for name, content in (("results.json", json.dumps(self.data, ensure_ascii=False, indent=2) + "\n"),
                              ("results.md", "\n".join(lines))):
            tmp = self.directory / (name + ".tmp")
            with tmp.open("w", encoding="utf-8") as output:
                os.chmod(tmp, 0o600)
                output.write(content)
            tmp.replace(self.directory / name)

    def exit_code(self):
        # Un mode panne laissé actif sans confirmation ne peut jamais produire une sortie de succès.
        if self.data.get("faultModeCleanupConfirmed") is False:
            return 1
        states = [row["result"] for row in self.data["cases"]]
        return 1 if "ECHEC" in states else (0 if all(x == "REUSSI" for x in states) else 2)


class Runner:
    def __init__(self, config, transport, report):
        self.config, self.transport, self.report = config, transport, report
        self.tokens = {}
        self.client_id = None
        self.staff_role = None
        self.fault_active = False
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
            if role == "staff":
                self.staff_role = actual_role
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

    def activate_fault(self, mode):
        """CFL-43: active une panne ciblée via la Gateway (ADMIN). Opt-in explicite car globale au switch."""
        if self.staff_role != "ADMIN":
            raise Blocked("Le mode panne exige un encadrant ADMIN; aucune panne déclenchée.")
        if self.config.get("faultModeSlotConfirmed") is not True:
            raise Blocked("Créneau panne non confirmé (faultModeSlotConfirmed=true requis); aucune panne déclenchée.")
        # Ne jamais toucher une panne qu'on n'a pas créée: on exige l'absence de panne avant d'activer.
        status, value = self.transport.request("gateway", "GET", FAULT_MODE_PATH, self.tokens.get("staff"))
        require(status == 200, "État du mode panne illisible; aucune panne déclenchée.")
        require(value.get("mode") is None, "Une panne est déjà active côté switch: l'arrêter avant d'exécuter ce cas.")
        # On marque la panne possiblement active AVANT le PUT: une réponse perdue peut l'avoir activée
        # côté switch sans qu'on le sache, et il faut alors tenter malgré tout la désactivation.
        self.fault_active = True
        self.report.save()
        status, _ = self.transport.request("gateway", "PUT", FAULT_MODE_PATH + "?mode=" + mode,
                                           self.tokens.get("staff"), expect_json=False)
        require(status == 200, "Activation du mode panne refusée (voir désactivation); aucun paiement attendu.")

    def deactivate_fault(self):
        """Désactivation au mieux, jamais présentée comme garantie: on confirme le retour à mode=null par
        un GET. Toute désactivation non confirmée (réseau en échec, mode encore actif) reste explicite dans
        le résultat (faultModeCleanupConfirmed=false) et doit être traitée manuellement; un arrêt brutal
        n'exécute même pas ce nettoyage."""
        if not self.fault_active:
            return
        confirmed = False
        try:
            status, _ = self.transport.request("gateway", "DELETE", FAULT_MODE_PATH,
                                                self.tokens.get("staff"), expect_json=False)
            if status == 200:
                check, value = self.transport.request("gateway", "GET", FAULT_MODE_PATH, self.tokens.get("staff"))
                confirmed = check == 200 and value.get("mode") is None
        except CheckFailed:
            confirmed = False
        if confirmed:
            self.fault_active = False
            return
        # Nettoyage incertain: on le consigne dans les preuves et on alerte sans prétendre l'avoir réussi.
        self.report.data["faultModeCleanupConfirmed"] = False
        self.report.save()
        print("ALERTE: désactivation du mode panne NON confirmée (mode != null ou réseau en échec). "
              "Arrêter la panne manuellement: DELETE " + FAULT_MODE_PATH + " puis vérifier mode=null.",
              file=sys.stderr)

    def run_timeout_reversal(self, item, before, body):
        """Cas 9: panne BANQUE_LENTE -> timeout B (5 s) -> reversal auto -> A 201 ANNULEE / BANQUE_INDISPONIBLE."""
        self.activate_fault("BANQUE_LENTE")
        try:
            response = self.call("gateway", "POST", "/api/transactions", 201, body=body)
            transaction_id = public_decision(response).get("transactionId")
            require(transaction_id is not None, "transactionId UUID absent de la création; conserver orderReference.")
            self.row["transactionId"] = transaction_id
            self.report.save()
            self.decision(response, "ANNULEE", "BANQUE_INDISPONIBLE", transaction_id=transaction_id)
        finally:
            self.deactivate_fault()
        # L'annulation automatique côté B/C est synchrone avant la réponse à A: état et soldes relus ensuite.
        self.issuer_state(transaction_id, "ANNULEE")
        self.balances(item, before)
        # Même si le parcours A/C est correct, un mode panne non désactivé de façon confirmée interdit
        # de déclarer le cas REUSSI: on le marque en échec pour forcer un contrôle manuel.
        require(not self.fault_active,
                "Parcours vérifié mais mode panne non désactivé de façon confirmée: cas non validé, arrêter la panne manuellement.")

    def run_case(self, key):
        if key == "missing_reconciliation":
            self.run_missing_reconciliation(reconciliation_config(self.config))
            return
        item = fixture(self.config, key)
        # Les contrôles de préconditions ont lieu avant le premier POST de paiement.
        before, owner = self.account(item)
        amount = item["amountCents"]
        self.row.update(before=before, amountCents=amount)
        self.report.save()
        if key == "bank_unavailable":
            self.run_bank_unavailable(item, before)
            return
        available = before["balanceCents"] - before["reservedBalanceCents"]
        if (key == "insufficient_funds") != (available < amount):
            raise Blocked("Solde disponible incompatible avec la fixture; aucun paiement créé.")
        if key in ("accepted", "duplicate", "invalid_otp", "full_refund", "partial_refund") \
                and (not self.client_id or owner != self.client_id):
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
        if key == "timeout_reversal":
            self.run_timeout_reversal(item, before, body)
            return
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
        if key in ("full_refund", "partial_refund"):
            self._run_refund_after_capture(item, before, transaction_id, base, key)

    def run_bank_unavailable(self, item, before):
        """Cas 8 : active BANQUE_INDISPONIBLE, enchaîne ≤6 paiements avec la même carte.
        Le circuit disjoncteur du switch renvoie 503 (fermé) puis 201 REFUSEE/BANQUE_INDISPONIBLE
        (ouvert). Un refus dès le premier essai est valide. Désactivation en finally.
        Exécuté en dernier (DEFERRED_LAST) : le circuit reste ouvert ~15 s.
        """
        self.activate_fault("BANQUE_INDISPONIBLE")
        refused_id = None
        try:
            for attempt in range(1, 7):
                order = "CFL71-" + self.report.data["runId"] + "-bank_unavailable-" + str(attempt)
                self.row["orderReference_" + str(attempt)] = order
                self.report.save()
                body = {"merchantId": self.config["merchantId"], "orderReference": order,
                        "amountCents": item["amountCents"], "currency": "MAD",
                        "cardNumber": item["cardNumber"],
                        "expiryMonth": item["expiryMonth"], "expiryYear": item["expiryYear"],
                        "cvv": item["cvv"]}
                status, response = self.transport.request(
                    "gateway", "POST", "/api/transactions",
                    self.tokens.get(None), body)
                self.row["steps"].append({
                    "check": "HTTP gateway POST tentative " + str(attempt),
                    "expected": "503 (circuit fermé) ou 201 REFUSEE/BANQUE_INDISPONIBLE",
                    "obtained": status,
                })
                self.report.save()
                if status == 503:
                    continue
                require(status == 201,
                        "HTTP " + str(status) + " inattendu (attendu 503 ou 201); parcours invalide.")
                decision = public_decision(response)
                require(
                    decision.get("status") == "REFUSEE"
                    and decision.get("refusalCode") == "BANQUE_INDISPONIBLE",
                    "201 reçu mais décision inattendue; attendu REFUSEE/BANQUE_INDISPONIBLE.",
                )
                refused_id = decision.get("transactionId")
                require(refused_id is not None,
                        "transactionId absent de la réponse 201 REFUSEE; conserver l'orderReference.")
                self.row["transactionId"] = refused_id
                self.report.save()
                break
        finally:
            self.deactivate_fault()
        require(refused_id is not None,
                "Aucun refus BANQUE_INDISPONIBLE en 6 tentatives; le circuit ne s'est pas ouvert.")
        require(not self.fault_active,
                "Parcours vérifié mais mode panne non désactivé de façon confirmée: cas non validé, arrêter la panne manuellement.")
        # C ne connaît pas la transaction : rien n'est parti vers la banque
        self.call("issuer", "GET", "/api/v1/authorizations/" + refused_id, 404,
                  transaction_id=refused_id)
        self.balances(item, before)

    def _run_refund_after_capture(self, item, before, transaction_id, base, key):
        is_full = (key == "full_refund")
        refund_amount = item["amountCents"] if is_full else item["refundAmountCents"]
        refund_id = str(uuid.uuid4())
        self.row["refundId"] = refund_id
        self.report.save()
        result = self.call("gateway", "POST", base + "/refunds", 200, "merchant",
                           {"refundId": refund_id, "amountCents": refund_amount})
        expected_status = "REMBOURSEE" if is_full else "CAPTUREE"
        self.decision(result, expected_status, transaction_id=transaction_id)
        actual = public_decision(result)
        self.check("refundedAmountCents", refund_amount, actual.get("refundedAmountCents"))
        self.issuer_state(transaction_id, expected_status)
        net_debit = item["amountCents"] - refund_amount   # 0 pour full, montant net pour partial
        self.balances(item, before, debit=net_debit)
        # Idempotence : rejouer le même refundId → même réponse, même solde (aucun second crédit)
        replay = self.call("gateway", "POST", base + "/refunds", 200, "merchant",
                           {"refundId": refund_id, "amountCents": refund_amount})
        self.check("remboursement idempotent (même refundId, même réponse)", True, result == replay)
        self.balances(item, before, debit=net_debit)

    def run_missing_reconciliation(self, item):
        issuer_id = item["issuerId"]
        fictional_date = item["fictionalDate"]
        # Vérifier l'absence de mouvement financier
        before, _ = self.account(item)
        # Déterminer le prochain numéro de séquence pour cette journée fictive
        # Sans les filtres issuerId/settlementDate : sur PostgreSQL, C répond 500 dès qu'une date est fournie (CFL-62).
        list_response = self.call("issuer", "GET", "/api/v1/reconciliation/files?size=100", 200, "staff")
        files = list_response.get("content", []) if isinstance(list_response, dict) else []
        if len(files) >= 100:
            raise Blocked("Liste de réconciliation incomplète (100 fichiers ou plus) : numéro de séquence incertain, aucun fichier envoyé.")
        existing = [f for f in files if isinstance(f, dict)
                    and f.get("issuerId") == issuer_id and f.get("settlementDate") == fictional_date]
        max_seq = max((f.get("sequenceNumber", 0) for f in existing), default=0)
        next_seq = max_seq + 1
        if next_seq > 999:
            raise Blocked("Trop de fichiers pour cette journée fictive (> 999) : choisir une autre fictionalDate.")
        # UUID générés à l'exécution (jamais dans la fixture)
        fictional_tx_id = str(uuid.uuid4())
        file_id = str(uuid.uuid4())
        self.row["reconciliationFileId"] = file_id
        self.row["fictionalTransactionId"] = fictional_tx_id  # UUID inventé, non sensible
        self.report.save()
        # CSV conforme au contrat: LF, pas de CR, BIN fictif, PAN masqué, lendemain 00:05 UTC
        date_obj = dt.date.fromisoformat(fictional_date)
        generated_at = (date_obj + dt.timedelta(days=1)).isoformat() + "T00:05:00Z"
        seq_str = f"{next_seq:03d}"
        csv_lines = [
            "H;1.0;" + issuer_id + ";" + fictional_date + ";" + generated_at + ";" + file_id,
            ("D;1;CAPTURE;" + fictional_tx_id + ";;A1B2C3;497010;497010******1234;M-TEST;WEB-TEST;"
             "10000;MAD;CAPTUREE;" + fictional_date + "T10:00:00Z;" + fictional_date + "T10:00:05Z"),
            "T;1;1;10000;0;0;10000",
        ]
        csv_content = "\n".join(csv_lines) + "\n"
        filename = ("CARTATI_SETTLEMENT_" + issuer_id + "_"
                    + fictional_date.replace("-", "") + "_" + seq_str + ".csv")
        response = self.call("issuer", "POST", "/api/v1/reconciliation/files", 200, "staff",
                             {"filename": filename, "csvContent": csv_content})
        self.check("validationStatus VALID", "VALID",
                   response.get("validationStatus") if isinstance(response, dict) else None)
        self.check("processingStatus RECONCILED", "RECONCILED",
                   response.get("processingStatus") if isinstance(response, dict) else None)
        discrepancies = response.get("discrepancies", []) if isinstance(response, dict) else []
        self.check("exactement un écart signalé", 1, len(discrepancies))
        missing = [d for d in discrepancies
                   if d.get("discrepancyType") == "MISSING_AT_ISSUER"
                   and str(d.get("transactionId")) == fictional_tx_id]
        self.check("MISSING_AT_ISSUER pour la transaction fictive", True, len(missing) == 1)
        # Prouver qu'aucun solde n'a changé
        self.balances(item, before)

    def execute(self):
        try:
            self.login()
        except CheckFailed as error:
            for row in self.report.data["cases"]:
                if row["id"] not in BLOCKERS:
                    row.update(result="BLOQUE", reason=str(error))
            self.report.save()
            return
        try:
            stopped = False
            for row in self.report.data["cases"]:
                self.row = row
                if row["id"] in BLOCKERS or row["id"] in DEFERRED_LAST or stopped:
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
            # Exécuté en dernier : le circuit disjoncteur reste ouvert ~15 s après BANQUE_INDISPONIBLE.
            if not stopped:
                for row in self.report.data["cases"]:
                    self.row = row
                    if row["id"] not in DEFERRED_LAST or row["id"] in BLOCKERS:
                        continue
                    try:
                        self.run_case(row["id"])
                        row.update(result="REUSSI", reason="HTTP, états A/C et effets financiers vérifiés pendant cette exécution.")
                    except Blocked as error:
                        row.update(result="BLOQUE", reason=str(error))
                    except (CheckFailed, KeyboardInterrupt) as error:
                        row.update(result="ECHEC", reason=str(error) if isinstance(error, CheckFailed) else "Interruption opérateur.")
                    self.report.save()
        finally:
            # Dernier recours au mieux: nouvelle tentative de désactivation si une panne reste marquée
            # active. Un arrêt brutal (kill, coupure) n'exécute pas ce bloc: la panne peut rester active.
            self.deactivate_fault()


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
                        if key == "missing_reconciliation":
                            reconciliation_config(config)
                        else:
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

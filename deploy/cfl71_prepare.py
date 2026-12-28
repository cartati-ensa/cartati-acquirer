#!/usr/bin/env python3
"""CFL-71 : crée les comptes et les cartes réservés aux treize scénarios, puis écrit la configuration privée.

    sudo python3 cfl71_prepare.py /root/cfl71.json

Le porteur et le commerçant de démonstration doivent déjà exister (seed-test-cards.sh, seed-merchant.sh).
Tout passe par les API de la Gateway, jamais par la base. Les mots de passe sont demandés au clavier.
Aucun numéro de carte n'est affiché : ils sont seulement dans le fichier privé (chmod 600), à garder hors du dépôt.

La carte virtuelle du cas « carte expirée » expire 2 h après sa création : avant cela, ce cas est BLOQUE.
"""
import getpass
import json
import os
from pathlib import Path
import sys
import uuid

import cfl71

GATEWAY = os.environ.get("GATEWAY_URL", "http://127.0.0.1:8080")
AMOUNT = 1000          # 10 MAD par paiement
TOO_MUCH = 5000        # 50 MAD : plus que le solde du compte presque vide, et plus que le petit plafond
SMALL = 1000
# Une carte par scénario : les refus d'un cas ne doivent pas rendre la carte du suivant suspecte (CFL-75).
NORMAL_CASES = ("accepted", "invalid_otp", "fraud", "timeout_reversal", "duplicate", "full_refund",
                "partial_refund", "bank_unavailable")


class Stop(Exception):
    pass


class Bank:
    def __init__(self, transport):
        self.transport = transport

    def call(self, what, method, path, token, body, expected):
        status, response = self.transport.request("gateway", method, path, token, body)
        if status != expected:
            raise Stop("%s : HTTP %s au lieu de %s." % (what, status, expected))
        return response

    def login(self, who, credentials, role):
        response = self.call("Connexion " + who, "POST", "/api/auth/login", None, credentials, 200)
        if response.get("role") != role or response.get("passwordChangeRequired") is not False:
            raise Stop("Connexion %s : il faut un compte %s avec son mot de passe définitif." % (who, role))
        return response

    def account(self, token, number, owner, cents):
        self.call("Compte " + number, "POST", "/api/issuer/accounts", token,
                  {"accountNumber": number, "accountHolderName": "Scenarios CFL-71", "ownerUserId": owner,
                   "initialBalanceCents": cents, "currency": "MAD"}, 201)

    def card(self, token, account, daily_limit=500000):
        return self.call("Carte", "POST", "/api/issuer/cards", token,
                         {"accountNumber": account, "cardType": "DEBIT",
                          "dailyLimitCents": daily_limit, "monthlyLimitCents": 2000000}, 201)


def fixture(card, amount=AMOUNT, state="ACTIVE", **more):
    return {"cardNumber": card["pan"], "cvv": card["cvv"], "expiryMonth": card["expiryMonth"],
            "expiryYear": card["expiryYear"], "accountNumber": card["accountNumber"],
            "cardState": state, "amountCents": amount, **more}


def prepare(bank, credentials):
    staff = bank.login("administrateur", credentials["staff"], "ADMIN")
    client = bank.login("porteur", credentials["client"], "CLIENT")
    merchant = bank.login("commerçant", credentials["merchant"], "MERCHANT")
    bank.call("Espace commerçant", "GET", "/api/transactions?size=1", merchant["token"], None, 200)

    admin, owner = staff["token"], client["userId"]
    run = uuid.uuid4().hex[:6].upper()
    normal, empty = "ACC-CFL71-%s-1" % run, "ACC-CFL71-%s-2" % run
    bank.account(admin, normal, owner, 500000)
    bank.account(admin, empty, owner, SMALL)

    fixtures = {key: fixture(bank.card(admin, normal)) for key in NORMAL_CASES}
    fixtures["partial_refund"]["refundAmountCents"] = AMOUNT * 4 // 10
    fixtures["insufficient_funds"] = fixture(bank.card(admin, empty), TOO_MUCH)
    fixtures["limit_exceeded"] = fixture(bank.card(admin, normal, SMALL), TOO_MUCH, dailyLimitCents=SMALL)

    blocked = bank.card(admin, normal)
    bank.call("Opposition", "POST", "/api/issuer/cards/" + blocked["cardToken"] + "/block", admin, None, 200)
    fixtures["blocked_card"] = fixture(blocked, state="BLOCKED")

    virtual = bank.call("Carte virtuelle", "POST", "/api/v1/cardholder/virtual-cards", client["token"],
                        {"accountNumber": normal, "maxAmountCents": TOO_MUCH}, 201)
    # Le runner lit les secondes ; les décimales ne servent à rien ici.
    expires_at = virtual["virtualExpiresAt"][:19] + "Z"
    fixtures["expired_card"] = fixture(virtual, state="EXPIRED", virtualExpiresAt=expires_at)

    fixtures["missing_reconciliation"] = {
        "issuerId": os.environ.get("ISSUER_ID", "issuer-service"), "fictionalDate": "2025-01-01",
        "accountNumber": normal}
    return fixtures, expires_at


def ask():
    credentials = {}
    for role, label, default in (("staff", "Administrateur", ""), ("client", "Porteur", "0611223344"),
                                 ("merchant", "Commerçant", "0622334455")):
        phone = input("%s, téléphone%s : " % (label, " [%s]" % default if default else "")).strip() or default
        credentials[role] = {"phoneNumber": phone, "password": getpass.getpass("%s, mot de passe : " % label)}
    return credentials


def write_private(path, config):
    """Créé en 600 dès l'ouverture ; un fichier existant n'est jamais écrasé."""
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w", encoding="utf-8") as output:
        json.dump(config, output, ensure_ascii=False, indent=2)
        output.write("\n")


def main(argv):
    if len(argv) != 1:
        print("Usage : python3 cfl71_prepare.py /chemin/prive/cfl71.json", file=sys.stderr)
        return 1
    path = Path(argv[0]).expanduser()
    if path.exists():
        print("%s existe déjà : le supprimer, ou choisir un autre nom." % path, file=sys.stderr)
        return 1
    config = {"gatewayUrl": GATEWAY, "issuerUrl": "http://cartati-issuer:8085", "issuerTransport": "docker-curl",
              "dockerNetwork": os.environ.get("DOCKER_NETWORK", "cartati_cartati-network"),
              "merchantId": os.environ.get("MERCHANT_ID", "M-0001"),
              "exclusiveUseConfirmed": True, "merchantBindingConfirmed": True,
              # À passer à true seulement quand personne d'autre n'utilise la VM : la panne touche tout le monde.
              "faultModeSlotConfirmed": False}
    try:
        config["credentials"] = ask()
        config["fixtures"], expires_at = prepare(Bank(cfl71.CurlTransport(config)), config["credentials"])
        write_private(path, config)
    except (Stop, cfl71.CheckFailed, OSError) as error:
        print("ERREUR : %s" % error, file=sys.stderr)
        return 1
    print("Configuration privée écrite dans %s." % path)
    print("Carte virtuelle expirée à partir de %s UTC : lancer les treize scénarios après cette heure."
          % expires_at[11:16])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

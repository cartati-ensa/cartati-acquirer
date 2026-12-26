# QR code du portefeuille (CFL-37 / CFL-55)

Le client affiche un QR code dans Atlas Banque, le commerçant le lit au terminal de la boutique.

## Contenu du QR

Un texte, sans espace :

```
CARTATI1:<token>:<cryptogram>
```

- `token` et `cryptogram` sont ceux de `token-service`, recopiés tels quels (`cartati-switch/contracts/tokenization.md`).
- 8 à 64 caractères chacun : lettres, chiffres, `_` ou `-`.
- `CARTATI1` est le numéro de version : un autre QR (menu, lien) est reconnu et ignoré, rien ne part.
- Jamais de numéro de carte ni de montant dans le QR. Le montant est tapé par le commerçant.

## Pour l'application porteur (CFL-55)

- Un nouveau cryptogramme à chaque affichage : il sert **une fois**, pendant **2 minutes** (`expiresAt`).
- QR noir sur fond blanc, avec sa marge blanche, au moins 220 px de côté : l'application a un fond coloré.

## Trajet

```
Téléphone (QR) → terminal A → POST /api/transactions/terminal/qr → switch B (MOBILE_WALLET) → token-service → banque C
```

QR déjà utilisé, expiré ou inconnu : `REFUSEE` / `SUSPICION_FRAUDE`, et le terminal demande un nouveau QR.
A ne garde ni le token ni le cryptogramme. La carte masquée vient de la réponse de la banque ; sans elle (refus), la
transaction affiche « Téléphone ».

La caméra demande HTTPS (ou `localhost`) et l'accord du commerçant. Sans caméra : « Lire une image du QR code ».

# merchant-front

Front commerçant (Angular) : boutique démo CFL-36, terminal QR CFL-37, liste des transactions CFL-57, relevé CFL-59.

Pas encore généré : la première personne qui commence le front lance, **depuis la racine du dépôt** :
```bash
npx @angular/cli@18 new merchant-front --routing --style=scss --skip-git
```
puis supprime ce README (Angular en crée un) et ouvre une PR.

- Appels backend **uniquement via la Gateway** : `http://localhost:8080/api/...`
- Montants affichés depuis des centimes, PAN toujours masqué (`**** **** **** 1234`)


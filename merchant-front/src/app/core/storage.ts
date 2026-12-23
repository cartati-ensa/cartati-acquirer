/**
 * Accès au stockage du navigateur qui n'échoue jamais : navigation privée, quota atteint ou contenu
 * modifié à la main → la boutique continue, simplement sans mémoire.
 * Règle : on n'y met JAMAIS de numéro de carte complet, de date d'expiration, de CVV ni d'OTP. Le jeton du
 * commerçant (merchant-session.ts) n'y va que dans la session de l'onglet, jamais dans `local`.
 */
export function readJson(storage: () => Storage, key: string): unknown {
  try {
    return JSON.parse(storage().getItem(key) ?? 'null');
  } catch {
    return null;
  }
}

export function writeJson(storage: () => Storage, key: string, value: unknown): void {
  try {
    if (value === null) {
      storage().removeItem(key);
    } else {
      storage().setItem(key, JSON.stringify(value));
    }
  } catch {
    // stockage indisponible : sans conséquence sur le paiement
  }
}

export const local = () => window.localStorage;
export const session = () => window.sessionStorage;

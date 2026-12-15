/** Utilitaires carte côté navigateur. Le PAN complet n'est jamais journalisé ni stocké. */

export function digitsOnly(value: string): string {
  return (value ?? '').replace(/\D/g, '');
}

/** Groupes de 4 pour la saisie : "4000000000000010" → "4000 0000 0000 0010". */
export function formatCardNumber(value: string): string {
  return digitsOnly(value).slice(0, 19).replace(/(\d{4})(?=\d)/g, '$1 ');
}

/** Algorithme de Luhn (même règle que l'émetteur, CFL-46). */
export function isLuhnValid(value: string): boolean {
  const digits = digitsOnly(value);
  if (digits.length < 13 || digits.length > 19) {
    return false;
  }
  let sum = 0;
  let double = false;
  for (let i = digits.length - 1; i >= 0; i--) {
    let d = digits.charCodeAt(i) - 48;
    if (double) {
      d *= 2;
      if (d > 9) {
        d -= 9;
      }
    }
    sum += d;
    double = !double;
  }
  return sum % 10 === 0;
}

/** Format d'affichage écran : uniquement les 4 derniers chiffres. */
export function maskForDisplay(value: string): string {
  const digits = digitsOnly(value);
  return digits.length < 4 ? '****' : `**** **** **** ${digits.slice(-4)}`;
}

/** "MM/AA" → { month, year } ; null si invalide ou expirée. */
export function parseExpiry(value: string, now = new Date()): { month: number; year: number } | null {
  const match = /^(\d{2})\s*\/\s*(\d{2})$/.exec((value ?? '').trim());
  if (!match) {
    return null;
  }
  const month = Number(match[1]);
  const year = 2000 + Number(match[2]);
  if (month < 1 || month > 12) {
    return null;
  }
  const currentMonthIndex = now.getUTCFullYear() * 12 + now.getUTCMonth();
  if (year * 12 + (month - 1) < currentMonthIndex) {
    return null;
  }
  return { month, year };
}

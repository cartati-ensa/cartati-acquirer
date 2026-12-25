/**
 * Les montants circulent TOUJOURS en centimes (entiers). La conversion en dirhams
 * ne sert qu'à l'affichage : jamais de calcul en double sur un montant.
 */
const formatter = new Intl.NumberFormat('fr-MA', { style: 'currency', currency: 'MAD' });

export function formatMad(amountCents: number): string {
  if (!Number.isInteger(amountCents)) {
    throw new Error('Montant attendu en centimes entiers');
  }
  return formatter.format(amountCents / 100);
}

/** « 12,50 » → 1250, sans passer par un nombre décimal ; null si la saisie n'est pas un montant positif. */
export function parseMad(input: string): number | null {
  const match = /^(\d{1,9})(?:[.,](\d{1,2}))?$/.exec(input.replace(/\s/g, ''));
  if (!match) return null;
  const cents = Number(match[1]) * 100 + Number((match[2] ?? '').padEnd(2, '0'));
  return cents > 0 ? cents : null;
}

export function sumCents(values: number[]): number {
  return values.reduce((total, v) => total + v, 0);
}

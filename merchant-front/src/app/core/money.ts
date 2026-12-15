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

export function sumCents(values: number[]): number {
  return values.reduce((total, v) => total + v, 0);
}

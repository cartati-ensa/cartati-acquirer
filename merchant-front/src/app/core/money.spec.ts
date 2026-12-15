import { formatMad, sumCents } from './money';

describe('money', () => {
  it('additionne en centimes entiers (pas d’erreur d’arrondi)', () => {
    expect(sumCents([10, 20])).toBe(30);
    expect(sumCents([4_550, 12_000])).toBe(16_550);
  });

  it('formate en dirhams pour l’affichage', () => {
    expect(formatMad(12_550)).toContain('125,50');
  });

  it('refuse un montant non entier', () => {
    expect(() => formatMad(12.5)).toThrowError(/centimes/);
  });
});

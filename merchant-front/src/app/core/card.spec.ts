import { formatCardNumber, isLuhnValid, maskForDisplay, parseExpiry } from './card';

describe('card utils', () => {
  it('valide les numéros Luhn', () => {
    expect(isLuhnValid('4000000000000010')).toBeTrue();
    expect(isLuhnValid('4000 0000 0000 0010')).toBeTrue();
    expect(isLuhnValid('4000000000000011')).toBeFalse();
    expect(isLuhnValid('1234')).toBeFalse();
  });

  it('formate par groupes de 4', () => {
    expect(formatCardNumber('4000000000000010')).toBe('4000 0000 0000 0010');
    expect(formatCardNumber('4000abc0000')).toBe('4000 0000');
  });

  it('masque pour l’écran avec les 4 derniers chiffres', () => {
    expect(maskForDisplay('4000000000000010')).toBe('**** **** **** 0010');
  });

  it('refuse une date expirée ou invalide', () => {
    const now = new Date(Date.UTC(2026, 11, 15));
    expect(parseExpiry('12/26', now)).toEqual({ month: 12, year: 2026 });
    expect(parseExpiry('11/26', now)).toBeNull();
    expect(parseExpiry('13/30', now)).toBeNull();
    expect(parseExpiry('1230', now)).toBeNull();
  });
});

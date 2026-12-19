import { detectNetwork, formatExpiry, formatCardNumber, isLuhnValid, maskForDisplay, parseExpiry } from './card';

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

  it('formate la date d\'expiration sans saisir « / »', () => {
    expect(formatExpiry('1')).toBe('1');
    expect(formatExpiry('4')).toBe('04/');
    expect(formatExpiry('12')).toBe('12/');
    expect(formatExpiry('123')).toBe('12/3');
    expect(formatExpiry('12/30')).toBe('12/30');
    expect(formatExpiry('123099')).toBe('12/30');
    expect(formatExpiry('12', true)).toBe('12');
  });

  it('détecte le réseau de la carte', () => {
    expect(detectNetwork('4000 0000')).toBe('VISA');
    expect(detectNetwork('5312')).toBe('Mastercard');
    expect(detectNetwork('2221 00')).toBe('Mastercard');
    expect(detectNetwork('2720')).toBe('Mastercard');
    expect(detectNetwork('2721')).toBe('');
    expect(detectNetwork('6011')).toBe('');
  });
});

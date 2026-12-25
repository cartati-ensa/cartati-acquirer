import { inWords } from './words';

describe('Montant en lettres', () => {
  const cases: [number, string][] = [
    [0, 'zéro dirham'], [100, 'un dirham'], [15000, 'cent cinquante dirhams'], [16000, 'cent soixante dirhams'],
    [2100, 'vingt et un dirhams'], [7100, 'soixante et onze dirhams'], [7700, 'soixante-dix-sept dirhams'],
    [8000, 'quatre-vingts dirhams'], [8100, 'quatre-vingt-un dirhams'], [9900, 'quatre-vingt-dix-neuf dirhams'],
    [20000, 'deux cents dirhams'], [20100, 'deux cent un dirhams'], [28000, 'deux cent quatre-vingts dirhams'],
    [100000, 'mille dirhams'], [8000000, 'quatre-vingt mille dirhams'], [20000000, 'deux cent mille dirhams'],
    [99999999, 'neuf cent quatre-vingt-dix-neuf mille neuf cent quatre-vingt-dix-neuf dirhams et quatre-vingt-dix-neuf centimes'],
    [100000000, 'un million de dirhams'], [200050000, 'deux millions cinq cents dirhams'],
    [50, 'cinquante centimes'], [101, 'un dirham et un centime'], [5050, 'cinquante dirhams et cinquante centimes'],
  ];
  for (const [cents, words] of cases) {
    it(`${cents} centimes : ${words}`, () => expect(inWords(cents)).toBe(words));
  }
});

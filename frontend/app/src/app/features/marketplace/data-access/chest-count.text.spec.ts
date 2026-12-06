import { englishI18n, portugueseI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { chestCountText, chestPrizeCountText } from './chest-count.text';

describe('chest count texts', () => {
  describe('chestPrizeCountText', () => {
    it('uses the singular only for exactly one prize', () => {
      const i18n = spanishI18n();
      expect(chestPrizeCountText(1, i18n)).toBe('1 premio');
      expect(chestPrizeCountText(0, i18n)).toBe('0 premios');
      expect(chestPrizeCountText(2, i18n)).toBe('2 premios');
      expect(chestPrizeCountText(100, i18n)).toBe('100 premios');
    });

    it('follows the active language', () => {
      expect(chestPrizeCountText(1, englishI18n())).toBe('1 prize');
      expect(chestPrizeCountText(3, englishI18n())).toBe('3 prizes');
      expect(chestPrizeCountText(1, portugueseI18n())).toBe('1 prêmio');
      expect(chestPrizeCountText(3, portugueseI18n())).toBe('3 prêmios');
    });
  });

  describe('chestCountText', () => {
    it('uses the singular only for exactly one chest', () => {
      const i18n = spanishI18n();
      expect(chestCountText(1, i18n)).toBe('1 cofre');
      expect(chestCountText(0, i18n)).toBe('0 cofres');
      expect(chestCountText(8, i18n)).toBe('8 cofres');
    });

    it('follows the active language', () => {
      expect(chestCountText(1, englishI18n())).toBe('1 chest');
      expect(chestCountText(2, englishI18n())).toBe('2 chests');
      expect(chestCountText(1, portugueseI18n())).toBe('1 baú');
      expect(chestCountText(2, portugueseI18n())).toBe('2 baús');
    });
  });
});

import { derivedIconShape, itemIconOf, pickableIconVariants } from './item-icon';

describe('item icon', () => {
  describe('derivedIconShape', () => {
    it('grows the shield with its charges up to 4', () => {
      expect(derivedIconShape('SHIELD', { charges: 1 })).toBe(1);
      expect(derivedIconShape('SHIELD', { charges: 3 })).toBe(3);
      expect(derivedIconShape('SHIELD', { charges: 9 })).toBe(4);
    });

    it('grows the life with its lives up to 3', () => {
      expect(derivedIconShape('LIFE', { livesGranted: 2 })).toBe(2);
      expect(derivedIconShape('LIFE', { livesGranted: 5 })).toBe(3);
    });

    it('steps the boosts by multiplier', () => {
      expect(derivedIconShape('BOOST_XP', { multiplier: 1.25 })).toBe(1);
      expect(derivedIconShape('BOOST_XP', { multiplier: 1.5 })).toBe(2);
      expect(derivedIconShape('BOOST_COINS', { multiplier: 2 })).toBe(3);
    });

    it('draws shape 1 without a configuration', () => {
      expect(derivedIconShape('SHIELD')).toBe(1);
      expect(derivedIconShape('BOOST_COINS', null)).toBe(1);
    });
  });

  describe('itemIconOf', () => {
    it('uses the stored shape and colour', () => {
      expect(
        itemIconOf('LIFE', { iconShape: 2, iconVariant: 'emerald' }, { livesGranted: 3 }),
      ).toEqual({ shape: 2, variant: 'emerald' });
    });

    it('falls back to the derived shape and default when the backend sends no icon', () => {
      expect(itemIconOf('SHIELD', {}, { charges: 3 })).toEqual({ shape: 3, variant: 'default' });
      expect(itemIconOf('SHIELD', { iconShape: null, iconVariant: null }, { charges: 2 })).toEqual({
        shape: 2,
        variant: 'default',
      });
    });

    it('brings a stored shape into the range of its type', () => {
      expect(itemIconOf('LIFE', { iconShape: 4 }).shape).toBe(3);
      expect(itemIconOf('SHIELD', { iconShape: 0 }).shape).toBe(1);
    });

    it('draws an unknown colour as default', () => {
      expect(itemIconOf('SHIELD', { iconShape: 1, iconVariant: 'pink' }).variant).toBe('default');
    });

    it('keeps the stored shape, or 1, when the item type is unknown', () => {
      expect(itemIconOf(undefined, { iconShape: 3, iconVariant: 'amber' })).toEqual({
        shape: 3,
        variant: 'amber',
      });
      expect(itemIconOf(null, undefined)).toEqual({ shape: 1, variant: 'default' });
    });
  });

  describe('pickableIconVariants', () => {
    it('offers five colours per type, leaving out the one that repeats its artwork', () => {
      expect(pickableIconVariants('SHIELD')).toEqual([
        'default',
        'amethyst',
        'amber',
        'emerald',
        'crimson',
      ]);
      expect(pickableIconVariants('LIFE')).not.toContain('crimson');
      expect(pickableIconVariants('BOOST_XP')).not.toContain('amethyst');
      expect(pickableIconVariants('BOOST_COINS')).not.toContain('amber');
      expect(pickableIconVariants('BOOST_COINS').length).toBe(5);
    });
  });
});

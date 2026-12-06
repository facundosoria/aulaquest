import {
  bestPrizeRarity,
  chestRarityBadgeStyle,
  chestRarityClass,
  chestRarityLabelKey,
  chestRarityTone,
  chestRarityToken,
  CHEST_RARITY_TOKENS,
  CHEST_RARITY_TONES,
} from './chest-rarity';

describe('chest-rarity helpers', () => {
  it('maps each rarity to the correct semantic UI kit tone', () => {
    expect(chestRarityTone('COMMON')).toBe('primary');
    expect(chestRarityTone('RARE')).toBe('primary');
    expect(chestRarityTone('EPIC')).toBe('primary');
    expect(chestRarityTone('LEGENDARY')).toBe('primary');
    expect(chestRarityTone(null)).toBe('primary');
    expect(chestRarityTone(undefined)).toBe('primary');
    expect(chestRarityTone('UNKNOWN')).toBe('primary');
  });

  it('provides a complete mapping in CHEST_RARITY_TONES', () => {
    expect(CHEST_RARITY_TONES).toEqual({
      COMMON: 'primary',
      RARE: 'primary',
      EPIC: 'primary',
      LEGENDARY: 'primary',
    });
  });

  it('maps each rarity to its expected css token', () => {
    expect(chestRarityToken('COMMON')).toBe('var(--text-muted)');
    expect(chestRarityToken('RARE')).toBe('var(--category-1)');
    expect(chestRarityToken('EPIC')).toBe('var(--category-5)');
    expect(chestRarityToken('LEGENDARY')).toBe('var(--category-6)');
    expect(chestRarityToken(undefined)).toBe('var(--text-muted)');
    expect(chestRarityToken(null)).toBe('var(--text-muted)');
  });

  it('provides a complete mapping in CHEST_RARITY_TOKENS', () => {
    expect(CHEST_RARITY_TOKENS).toEqual({
      COMMON: 'var(--text-muted)',
      RARE: 'var(--category-1)',
      EPIC: 'var(--category-5)',
      LEGENDARY: 'var(--category-6)',
    });
  });

  it('generates the right CSS class per rarity tier', () => {
    expect(chestRarityClass('COMMON')).toBe('rarity-common');
    expect(chestRarityClass('RARE')).toBe('rarity-rare');
    expect(chestRarityClass('EPIC')).toBe('rarity-epic');
    expect(chestRarityClass('LEGENDARY')).toBe('rarity-legendary');
    expect(chestRarityClass(null)).toBe('rarity-common');
    expect(chestRarityClass(undefined)).toBe('rarity-common');
  });

  it('generates the lowercase i18n label key per rarity tier', () => {
    expect(chestRarityLabelKey('COMMON')).toBe('marketplace.chests.rarity.common');
    expect(chestRarityLabelKey('RARE')).toBe('marketplace.chests.rarity.rare');
    expect(chestRarityLabelKey('EPIC')).toBe('marketplace.chests.rarity.epic');
    expect(chestRarityLabelKey('LEGENDARY')).toBe('marketplace.chests.rarity.legendary');
    expect(chestRarityLabelKey(null)).toBe('marketplace.chests.rarity.common');
    expect(chestRarityLabelKey(undefined)).toBe('marketplace.chests.rarity.common');
  });

  it('identifies the best rarity among prizes', () => {
    expect(bestPrizeRarity([])).toBe('COMMON');
    expect(bestPrizeRarity(null)).toBe('COMMON');
    expect(bestPrizeRarity(undefined)).toBe('COMMON');
    expect(bestPrizeRarity([{ rarity: 'COMMON' }, { rarity: 'RARE' }])).toBe('RARE');
    expect(bestPrizeRarity([{ rarity: 'RARE' }, { rarity: 'LEGENDARY' }, { rarity: 'EPIC' }])).toBe(
      'LEGENDARY',
    );
  });

  it('colours a rarity badge through the variables of the primary tone (#14228)', () => {
    const style = chestRarityBadgeStyle('EPIC');

    expect(Object.keys(style)).toEqual(['--badge-bg', '--badge-text', '--badge-border']);
    expect(Object.values(style).every(value => value.includes('var(--category-5)'))).toBe(true);
    expect(chestRarityBadgeStyle('UNKNOWN')['--badge-bg']).toContain('var(--text-muted)');
  });
});

import { describe, expect, it } from 'vitest';
import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { BIOME_LABEL, SELECTABLE_BIOMES, materialTypeLabel } from './labels';

const i18n = spanishI18n();
const label = (biome: keyof typeof BIOME_LABEL): { icon: string; label: string } => ({
  icon: BIOME_LABEL[biome].icon,
  label: i18n.t(BIOME_LABEL[biome].label),
});

describe('BIOME_LABEL', () => {
  it('defines labels and emojis for all active roadmap biomes', () => {
    expect(label('Forest')).toEqual({ icon: '🌲', label: 'Bosque' });
    expect(label('Desert')).toEqual({ icon: '🏜️', label: 'Desierto' });
    expect(label('Snow')).toEqual({ icon: '❄️', label: 'Nieve' });
    expect(label('Nether')).toEqual({ icon: '🌋', label: 'Lava' });
    expect(label('Space')).toEqual({ icon: '🚀', label: 'Espacio' });
    expect(label('Japan')).toEqual({ icon: '⛩️', label: 'Japón' });
    expect(label('Cyberpunk')).toEqual({ icon: '🌃', label: 'Cyberpunk' });
  });

  it('provides an icon and human-readable label for Japan', () => {
    expect(BIOME_LABEL.Japan.icon).toBe('⛩️');
    expect(i18n.t(BIOME_LABEL.Japan.label)).toBe('Japón');
  });
});

describe('SELECTABLE_BIOMES', () => {
  it('does not offer Sandstone, which has no world and would be saved as meadow', () => {
    expect(SELECTABLE_BIOMES).not.toContain('Sandstone');
    // it can still be named when a stored value carries it
    expect(BIOME_LABEL.Sandstone).toBeDefined();
  });

  it('offers every other biome', () => {
    const others = (Object.keys(BIOME_LABEL) as (keyof typeof BIOME_LABEL)[]).filter(
      biome => biome !== 'Sandstone',
    );
    expect([...SELECTABLE_BIOMES].sort()).toEqual([...others].sort());
  });
});

describe('materialTypeLabel', () => {
  it('names the known types and gives an unknown one a neutral name', () => {
    expect(materialTypeLabel(i18n, 'FILE')).toBe('Archivo');
    expect(materialTypeLabel(i18n, 'VIDEO_EXTERNAL')).toBe('Video');
    expect(materialTypeLabel(i18n, 'GITHUB_REPO')).toBe('Repositorio de GitHub');
    expect(materialTypeLabel(i18n, 'WEIRD')).toBe('Material complementario');
  });
});

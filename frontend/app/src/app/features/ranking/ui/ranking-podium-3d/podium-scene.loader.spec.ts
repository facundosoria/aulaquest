import { describe, expect, it } from 'vitest';

import { standInConfig } from './podium-scene.loader';

describe('standInConfig', () => {
  it('gives the same stand-in to the same alias, and different ones across aliases', () => {
    expect(standInConfig('Stack inmutable')).toEqual(standInConfig('Stack inmutable'));
    const classes = new Set(
      ['Stack inmutable', 'Módulo global', 'Parser veloz', 'Linker sereno', 'Token curioso'].map(
        alias => standInConfig(alias)['characterClass'],
      ),
    );
    expect(classes.size).toBeGreaterThan(1);
  });

  it('is a plain human character with no pet nor items of anybody', () => {
    const config = standInConfig('Compilador ágil');

    expect(['Knight', 'Barbarian', 'Mage', 'Ranger', 'Rogue']).toContain(config['characterClass']);
    expect(config['pet']).toBe('none');
    expect(config['rightHandItem']).toBe('none');
  });
});

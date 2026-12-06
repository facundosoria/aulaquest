import { describe, expect, it } from 'vitest';

import { tagTone } from './tag-tone';

describe('tagTone', () => {
  it('is the same for the same tag, however it is written', () => {
    expect(tagTone('Spring')).toBe(tagTone('  spring '));
    expect(tagTone('java')).toBe(tagTone('java'));
  });

  it('stays inside the tones that paint a different color: never red, grey or secondary', () => {
    const names = Array.from({ length: 200 }, (_, index) => `tag-${index}`);
    const tones = new Set(names.map(tagTone));

    expect([...tones].sort()).toEqual(['gold', 'primary', 'success']);
  });

  it('also takes emoji and accents without breaking', () => {
    expect(() => ['🔥urgente', 'ñandú', 'c++', '', '   '].map(tagTone)).not.toThrow();
  });
});

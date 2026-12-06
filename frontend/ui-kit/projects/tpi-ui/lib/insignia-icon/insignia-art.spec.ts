import { describe, expect, it } from 'vitest';
import { INSIGNIA_ART, INSIGNIA_KINDS } from './insignia-art';

describe('insignia art', () => {
  it('exposes every drawn kind in INSIGNIA_KINDS', () => {
    expect([...INSIGNIA_KINDS].sort()).toEqual(Object.keys(INSIGNIA_ART).sort());
  });

  it.each(INSIGNIA_KINDS)('%s is an 8x8 grid', kind => {
    const rows = INSIGNIA_ART[kind];
    expect(rows).toHaveLength(8);
    for (const row of rows) expect(row).toHaveLength(8);
  });

  it.each(INSIGNIA_KINDS)('%s only uses known palette codes', kind => {
    // a base, b outline, c highlight, d gold accent, "." transparent.
    for (const row of INSIGNIA_ART[kind]) expect(row).toMatch(/^[abcd.]{8}$/);
  });

  it.each(INSIGNIA_KINDS)('%s draws something with its base colour', kind => {
    expect(INSIGNIA_ART[kind].join('')).toContain('a');
  });
});

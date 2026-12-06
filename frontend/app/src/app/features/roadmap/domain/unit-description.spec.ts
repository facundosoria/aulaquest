import { describe, expect, it } from 'vitest';

import { unitDescriptionOf } from './unit-description';

const UNITS = [
  { id: 'u1', courseSectionId: 'c1' },
  { id: 'u2', courseSectionId: 'c2' },
  { id: 'u3' },
];
const DESCRIPTIONS = new Map([
  ['c1', 'Conceptos fundamentales'],
  ['c2', '   '],
]);

describe('unitDescriptionOf', () => {
  it('reads the description from the Courses section the unit follows', () => {
    expect(unitDescriptionOf('u1', UNITS, DESCRIPTIONS)).toBe('Conceptos fundamentales');
  });

  it('is empty for a unit whose section has a blank description', () => {
    expect(unitDescriptionOf('u2', UNITS, DESCRIPTIONS)).toBe('');
  });

  it('is empty for a unit that follows no Courses section, or that is not there', () => {
    expect(unitDescriptionOf('u3', UNITS, DESCRIPTIONS)).toBe('');
    expect(unitDescriptionOf('u9', UNITS, DESCRIPTIONS)).toBe('');
  });

  it('is empty while the descriptions are loading, or when Courses had none', () => {
    expect(unitDescriptionOf('u1', UNITS, undefined)).toBe('');
    expect(unitDescriptionOf('u1', UNITS, new Map())).toBe('');
  });
});

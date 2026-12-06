import { describe, expect, it } from 'vitest';
import { GENERIC_MASCOT_MOODS, GENERIC_MASCOTS } from './mascot.models';

describe('mascot models', () => {
  it('lists each mascot kind once, because kinds are stored by other services', () => {
    const kinds = GENERIC_MASCOTS.map(option => option.kind);
    expect(new Set(kinds).size).toBe(kinds.length);
  });

  it('stores kinds in upper case and gives each one a non-empty label', () => {
    for (const option of GENERIC_MASCOTS) {
      expect(option.kind).toBe(option.kind.toUpperCase());
      expect(option.label.trim()).not.toBe('');
    }
  });

  it('lists each mood once, in lower case, including the two LLM moods', () => {
    expect(new Set(GENERIC_MASCOT_MOODS).size).toBe(GENERIC_MASCOT_MOODS.length);
    for (const mood of GENERIC_MASCOT_MOODS) expect(mood).toBe(mood.toLowerCase());
    expect(GENERIC_MASCOT_MOODS).toContain('thinking');
    expect(GENERIC_MASCOT_MOODS).toContain('offline');
  });
});

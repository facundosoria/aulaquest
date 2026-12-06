import { describe, expect, it } from 'vitest';

import { MAX_CASES, MIN_CASES } from './calibration.models';

describe('golden set case limits', () => {
  it('follow the llm-service limits: from 3 to 12 cases', () => {
    expect(MIN_CASES).toBe(3);
    expect(MAX_CASES).toBe(12);
  });

  it('leave room for the 6th to the 12th case of a draft', () => {
    for (const existing of [5, 6, 11]) {
      expect(Math.max(0, MAX_CASES - existing)).toBe(MAX_CASES - existing);
    }
    expect(Math.max(0, MAX_CASES - 12)).toBe(0);
  });
});

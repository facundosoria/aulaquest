import { describe, expect, it } from 'vitest';

import { startingTerms } from './corrector-inputs.models';

describe('corrector inputs models', () => {
  describe('startingTerms', () => {
    it('starts from the terms the professor kept, as copies', () => {
      const saved = [{ term: 'interceptor', synonyms: ['middleware'] }];

      const terms = startingTerms(saved, ['otro']);

      expect(terms).toEqual(saved);
      expect(terms[0]).not.toBe(saved[0]);
      expect(terms[0].synonyms).not.toBe(saved[0].synonyms);
    });

    it('starts from the terms of the suggestion when none were kept, once each', () => {
      expect(startingTerms(undefined, ['Signal', ' signal ', 'computed', '', '  '])).toEqual([
        { term: 'Signal', synonyms: [] },
        { term: 'computed', synonyms: [] },
      ]);
      expect(startingTerms([], ['effect'])).toEqual([{ term: 'effect', synonyms: [] }]);
    });

    it('starts empty when there is nothing to start from', () => {
      expect(startingTerms(undefined, [])).toEqual([]);
    });
  });
});

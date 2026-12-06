import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import { THEORY_ITEM_TYPES } from './theory-bank.models';

describe('myQuiz.types labels (H1)', () => {
  it.each([
    ['es', es],
    ['en', en],
  ])('has a translation for every question type in %s', (_lang, dictionary) => {
    const types = dictionary.myQuiz.types as Record<string, string>;
    for (const type of THEORY_ITEM_TYPES) {
      expect(types[type], type).toBeTruthy();
    }
  });
});

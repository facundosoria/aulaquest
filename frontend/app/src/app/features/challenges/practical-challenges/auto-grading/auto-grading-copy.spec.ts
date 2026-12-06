import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';

const dictionaries = { es, en, pt } as const;

describe('auto-grading copy', () => {
  it.each(Object.entries(dictionaries))(
    'ends the "choose a method" error with a period in %s, like its siblings',
    (_lang, dictionary) => {
      expect(dictionary.autoGrading.testTree.errors.methodsRequired.endsWith('.')).toBe(true);
    },
  );
});

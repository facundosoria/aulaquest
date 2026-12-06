import en from '../../../../assets/i18n/en.json';
import es from '../../../../assets/i18n/es.json';
import pt from '../../../../assets/i18n/pt.json';

function entries(value: unknown, path = ''): [string, string][] {
  if (typeof value === 'string') return [[path, value]];
  if (typeof value !== 'object' || value === null) return [];
  return Object.entries(value).flatMap(([key, child]) =>
    entries(child, path ? `${path}.${key}` : key),
  );
}

function placeholders(text: string): string[] {
  return [...text.matchAll(/\{\{\s*(\w+)\s*\}\}/g)].map(match => match[1]).sort();
}

describe('course streak translations', () => {
  const source = entries(es.courses.streaks);
  const editedChallengeSource = entries(es.courses.editedChallenge);
  for (const [language, dictionary] of [
    ['English', en],
    ['Portuguese', pt],
  ] as const) {
    it(`provides every streak message with matching placeholders in ${language}`, () => {
      const translated = new Map(entries(dictionary.courses.streaks));
      expect([...translated.keys()].sort()).toEqual(source.map(([key]) => key).sort());
      for (const [key, text] of source) {
        const translation = translated.get(key) ?? '';
        expect(translation.trim()).not.toBe('');
        expect(placeholders(translation)).toEqual(placeholders(text));
      }
    });

    it(`keeps edited challenge messages at courses.editedChallenge in ${language}`, () => {
      const translated = new Map(entries(dictionary.courses));
      const expectedKeys = editedChallengeSource.map(([key]) => `editedChallenge.${key}`);
      expect(
        [...translated.keys()].filter(key => key.startsWith('editedChallenge.')).sort(),
      ).toEqual(expectedKeys.sort());
      expect(
        [...translated.keys()].some(key => key.startsWith('reviewQueue.editedChallenge.')),
      ).toBe(false);
      for (const [key, text] of editedChallengeSource) {
        expect(placeholders(translated.get(`editedChallenge.${key}`) ?? '')).toEqual(
          placeholders(text),
        );
      }
    });
  }
});

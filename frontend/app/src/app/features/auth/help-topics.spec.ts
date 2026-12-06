import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';
import { AUTH_HELP_SOURCES } from './help-sources';
import { AUTH_HELP_TOPICS } from './help-topics';

/** Reads a dot-separated key out of a nested dictionary; `undefined` when it is not there. */
function lookup(dictionary: unknown, key: string): unknown {
  return key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        node !== null && typeof node === 'object'
          ? (node as Record<string, unknown>)[part]
          : undefined,
      dictionary,
    );
}

describe('AUTH_HELP_TOPICS', () => {
  for (const topic of Object.values(AUTH_HELP_TOPICS)) {
    it(`has the texts of "${topic.id}" in Spanish and English`, () => {
      for (const key of [topic.titleKey, ...topic.stepKeys]) {
        expect(typeof lookup(es, key)).toBe('string');
        expect(typeof lookup(en, key)).toBe('string');
      }
    });

    it(`keeps "${topic.id}" brief and backs it with a source`, () => {
      expect(topic.stepKeys.length).toBeGreaterThanOrEqual(1);
      expect(topic.stepKeys.length).toBeLessThanOrEqual(3);
      const sources = AUTH_HELP_SOURCES[topic.id as keyof typeof AUTH_HELP_SOURCES];
      expect(sources.length).toBeGreaterThanOrEqual(1);
    });
  }

  it('has sources for the topics that exist and for no other', () => {
    expect(Object.keys(AUTH_HELP_SOURCES).sort()).toEqual(Object.keys(AUTH_HELP_TOPICS).sort());
  });
});

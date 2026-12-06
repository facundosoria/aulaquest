import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';
import { CHEST_EDITOR_HELP_TOPICS } from './chest-editor-help';
import { CHEST_EDITOR_HELP_SOURCES } from './chest-editor-help-sources';

/** The text of a dot-separated key, or an empty string when it is missing or not a text. */
function textOf(dictionary: unknown, key: string): string {
  const value = key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        typeof node === 'object' && node !== null
          ? (node as Record<string, unknown>)[part]
          : undefined,
      dictionary,
    );
  return typeof value === 'string' ? value.trim() : '';
}

describe('CHEST_EDITOR_HELP_TOPICS (#14228)', () => {
  const topics = Object.values(CHEST_EDITOR_HELP_TOPICS);

  for (const topic of topics) {
    it(`has "${topic.id}" in the three languages, brief and with a source`, () => {
      const keys = [topic.titleKey, ...topic.stepKeys];
      for (const dictionary of [es, en, pt]) {
        expect(keys.filter(key => textOf(dictionary, key) === '')).toEqual([]);
      }
      expect(topic.stepKeys.length).toBeGreaterThanOrEqual(1);
      expect(topic.stepKeys.length).toBeLessThanOrEqual(3);
      expect(CHEST_EDITOR_HELP_SOURCES[topic.id].length).toBeGreaterThan(0);
    });
  }

  it('has sources for the topics that exist and for no other, and repeats no key', () => {
    expect(Object.keys(CHEST_EDITOR_HELP_SOURCES).sort()).toEqual(
      Object.keys(CHEST_EDITOR_HELP_TOPICS).sort(),
    );
    const keys = topics.flatMap(topic => [topic.titleKey, ...topic.stepKeys]);
    expect(new Set(keys).size).toBe(keys.length);
  });
});

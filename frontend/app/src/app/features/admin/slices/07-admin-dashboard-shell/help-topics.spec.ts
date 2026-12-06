import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import { ADMIN_DASHBOARD_HELP_SOURCES } from './help-sources';
import { ADMIN_DASHBOARD_HELP_TOPICS } from './help-topics';

/** Reads a dot-separated key out of a nested dictionary; `undefined` when it is not there. */
function lookup(dictionary: unknown, key: string): unknown {
  return key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        typeof node === 'object' && node !== null
          ? (node as Record<string, unknown>)[part]
          : undefined,
      dictionary,
    );
}

/** The text of a key, or an empty string when it is missing or not a text. */
function textOf(dictionary: unknown, key: string): string {
  const value = lookup(dictionary, key);
  return typeof value === 'string' ? value.trim() : '';
}

describe('ADMIN_DASHBOARD_HELP_TOPICS', () => {
  const topics = Object.values(ADMIN_DASHBOARD_HELP_TOPICS);

  it('has a help for exactly the concepts approved for the overview', () => {
    // GIVEN / WHEN
    const topicKeys = Object.keys(ADMIN_DASHBOARD_HELP_TOPICS).sort();

    // THEN
    expect(topicKeys).toEqual([
      'academicRisk',
      'attentionQueue',
      'courseSatisfaction',
      'dataFreshness',
      'recentChanges',
    ]);
  });

  for (const topic of topics) {
    it(`has the title and each step of "${topic.id}" written in Spanish and in English`, () => {
      // GIVEN
      const keys = [topic.titleKey, ...topic.stepKeys, ...(topic.staffKey ? [topic.staffKey] : [])];

      // WHEN
      const missingSpanish = keys.filter(key => textOf(es, key) === '');
      const missingEnglish = keys.filter(key => textOf(en, key) === '');

      // THEN
      expect(missingSpanish).toEqual([]);
      expect(missingEnglish).toEqual([]);
    });

    it(`keeps "${topic.id}" brief (one to three steps) and backs it with a source`, () => {
      // GIVEN
      const sources =
        ADMIN_DASHBOARD_HELP_SOURCES[topic.id as keyof typeof ADMIN_DASHBOARD_HELP_SOURCES];

      // WHEN / THEN
      expect(topic.stepKeys.length).toBeGreaterThanOrEqual(1);
      expect(topic.stepKeys.length).toBeLessThanOrEqual(3);
      expect(sources).toBeDefined();
      expect(sources.length).toBeGreaterThanOrEqual(1);
    });
  }
});

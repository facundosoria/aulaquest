import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import { BADGES_CATALOG_HELP_SOURCES } from './help-sources';
import { BADGES_CATALOG_HELP_TOPICS } from './help-topics';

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

describe('BADGES_CATALOG_HELP_TOPICS', () => {
  const topics = Object.values(BADGES_CATALOG_HELP_TOPICS);

  it('explains the editable badges, what the badges are for, the suggested ones and the statistics', () => {
    expect(Object.keys(BADGES_CATALOG_HELP_TOPICS)).toEqual([
      'teacherBadge',
      'teacherBadges',
      'suggestedBadges',
      'badgeStats',
      'studentBadges',
    ]);
  });

  for (const topic of topics) {
    it(`has approved Spanish and English copy and a source for ${topic.id}`, () => {
      const keys = [topic.titleKey, ...topic.stepKeys, ...(topic.staffKey ? [topic.staffKey] : [])];
      for (const dictionary of [es, en]) {
        expect(keys.every(key => typeof lookup(dictionary, key) === 'string')).toBe(true);
      }
      expect(topic.stepKeys.length).toBeGreaterThan(0);
      expect(
        BADGES_CATALOG_HELP_SOURCES[topic.id as keyof typeof BADGES_CATALOG_HELP_SOURCES].length,
      ).toBeGreaterThan(0);
    });
  }
});

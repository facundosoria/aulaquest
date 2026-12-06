import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';

import { EVIDENCE_HELP_SOURCES, EVIDENCE_REVIEW_FIELD_HELP_SOURCES } from './help-sources';
import { EVIDENCE_HELP_TOPICS, EVIDENCE_REVIEW_FIELD_HELP } from './help-topics';

function lookup(dictionary: unknown, key: string): unknown {
  return key.split('.').reduce<unknown>((value, part) => {
    if (typeof value !== 'object' || value === null || !Object.hasOwn(value, part))
      return undefined;
    return (value as Record<string, unknown>)[part];
  }, dictionary);
}

describe('evidence help topics', () => {
  it('keeps each approved field explanation bilingual and without step metadata', () => {
    for (const [name, help] of Object.entries(EVIDENCE_REVIEW_FIELD_HELP)) {
      expect(Object.hasOwn(help, 'stepKeys')).toBe(false);
      for (const dictionary of [es, en]) {
        for (const key of [help.titleKey, help.bodyKey]) {
          expect(typeof lookup(dictionary, key)).toBe('string');
          expect(lookup(dictionary, key)).not.toBe('');
        }
      }
      expect(
        EVIDENCE_REVIEW_FIELD_HELP_SOURCES[name as keyof typeof EVIDENCE_REVIEW_FIELD_HELP][0],
      ).toContain('Spanish and English explicitly approved');
    }
  });
  it('keeps unique topics with one to three bilingual steps and recorded approval sources', () => {
    const topics = Object.entries(EVIDENCE_HELP_TOPICS);
    expect(new Set(topics.map(([, topic]) => topic.id)).size).toBe(topics.length);
    for (const [name, topic] of topics) {
      expect(topic.stepKeys.length).toBeGreaterThanOrEqual(1);
      expect(topic.stepKeys.length).toBeLessThanOrEqual(3);
      expect(new Set(topic.stepKeys).size).toBe(topic.stepKeys.length);
      for (const dictionary of [es, en]) {
        for (const key of [
          topic.titleKey,
          ...topic.stepKeys,
          ...(topic.staffKey ? [topic.staffKey] : []),
        ]) {
          expect(typeof lookup(dictionary, key)).toBe('string');
          expect(lookup(dictionary, key)).not.toBe('');
        }
      }
      expect(
        EVIDENCE_HELP_SOURCES[name as keyof typeof EVIDENCE_HELP_TOPICS].length,
      ).toBeGreaterThan(0);
    }
  });
});

import en from '../../../../assets/i18n/en.json';
import es from '../../../../assets/i18n/es.json';
import { EVIDENCE_HELP_SOURCES } from '../practical-challenges/evidence/help-sources';
import { EVIDENCE_HELP_TOPICS } from '../practical-challenges/evidence/help-topics';

import { PRACTICAL_REVIEW_HELP_SOURCES } from './help-sources';
import { PRACTICAL_REVIEW_HELP_TOPICS } from './help-topics';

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

describe('Approved attempt review and evidence help', () => {
  const topics = [
    ...Object.entries(PRACTICAL_REVIEW_HELP_TOPICS).map(([key, topic]) => ({
      topic,
      sources: PRACTICAL_REVIEW_HELP_SOURCES[key as keyof typeof PRACTICAL_REVIEW_HELP_TOPICS],
    })),
    ...Object.entries(EVIDENCE_HELP_TOPICS).map(([key, topic]) => ({
      topic,
      sources: EVIDENCE_HELP_SOURCES[key as keyof typeof EVIDENCE_HELP_TOPICS],
    })),
  ];

  it('includes the five approved concepts and their sources', () => {
    const reviewKeys = ['aiEvaluation', 'grade', 'review', 'technicalRubric'];
    expect(Object.keys(PRACTICAL_REVIEW_HELP_TOPICS).sort()).toEqual(reviewKeys);
    expect(Object.keys(EVIDENCE_HELP_TOPICS)).toEqual(['capture', 'reviewMarks']);
    expect(Object.keys(PRACTICAL_REVIEW_HELP_SOURCES).sort()).toEqual(reviewKeys);
    expect(Object.keys(EVIDENCE_HELP_SOURCES)).toEqual(['capture', 'reviewMarks']);
  });

  for (const { topic, sources } of topics) {
    it(`provides both languages and human approval for ${topic.id}`, () => {
      for (const key of [
        topic.titleKey,
        ...topic.stepKeys,
        ...(topic.staffKey ? [topic.staffKey] : []),
      ]) {
        expect(textOf(es, key)).not.toBe('');
        expect(textOf(en, key)).not.toBe('');
      }
      expect(topic.stepKeys.length).toBeGreaterThanOrEqual(1);
      expect(topic.stepKeys.length).toBeLessThanOrEqual(3);
      if (topic.id === 'attemptReviewMarks') {
        expect(sources).toContain(
          'defined by the requesting user, 2026-10-20; Spanish and English explicitly approved',
        );
      } else {
        expect(sources.some(source => source.startsWith('2026-PIV-TPI-FE@'))).toBe(true);
      }
      expect(
        sources.some(
          source =>
            source.includes('Spanish and English explicitly approved') ||
            source.includes('Spanish explicitly approved and English translation authorized'),
        ),
      ).toBe(true);
    });
  }

  it('does not repeat topic IDs or translation keys', () => {
    const keys = topics.flatMap(({ topic }) => [
      topic.titleKey,
      ...topic.stepKeys,
      ...(topic.staffKey ? [topic.staffKey] : []),
    ]);
    expect(new Set(keys).size).toBe(keys.length);
    expect(new Set(topics.map(({ topic }) => topic.id)).size).toBe(topics.length);
  });
});

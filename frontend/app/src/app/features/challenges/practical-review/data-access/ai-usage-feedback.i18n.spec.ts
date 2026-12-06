import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';
import { AI_FEEDBACK_CODES } from '../../practical-challenges/evidence/data-access/evidence-ai-usage-profile';
import { AI_USAGE_FEEDBACK_CODES } from './ai-usage-feedback.models';

type Dictionary = Record<string, unknown>;

const read = (dictionary: Dictionary, key: string): unknown =>
  key
    .split('.')
    .reduce<unknown>((node, part) => (node as Dictionary | undefined)?.[part], dictionary);

const placeholders = (text: unknown): string[] =>
  [...String(text).matchAll(/\{\{\s*(\w+)\s*\}\}/g)].map(match => match[1]).sort();

/** Params each code of contract 3.4 carries. */
const PARAMS: Readonly<Record<string, readonly string[]>> = {
  ASKED_FOR_FULL_SOLUTION: ['count', 'total'],
  NO_ATTEMPT_BEFORE_ASKING: ['minutes'],
  ACCEPTED_WITHOUT_VERIFYING: ['count', 'total'],
  PROMPTS_WITHOUT_CONTEXT: ['count', 'total'],
  REPEATED_SAME_QUESTION: ['count'],
  PASTED_AI_CODE_UNCHANGED: ['lines'],
  ANSWERS_NOT_USED: ['count'],
  HIT_LIMITS: ['count'],
};

describe('AI usage feedback dictionaries', () => {
  const languages: [string, Dictionary][] = [
    ['es', es],
    ['en', en],
    ['pt', pt],
  ];

  it('the student and the teacher lists name the same codes', () => {
    expect([...AI_USAGE_FEEDBACK_CODES]).toEqual([...AI_FEEDBACK_CODES]);
  });

  it.each(languages)(
    '%s has the student and teacher text of every feedback code',
    (_, dictionary) => {
      for (const code of AI_FEEDBACK_CODES) {
        for (const base of [
          'practicalReview.aiUsageFeedback.items',
          'evidencePanel.aiProfile.feedback.teacher',
        ]) {
          const text = read(dictionary, `${base}.${code}`);
          expect(typeof text, `${base}.${code}`).toBe('string');
          // Cada texto interpola exactamente los params que trae el código, ni más ni menos
          expect(placeholders(text), `${base}.${code}`).toEqual([...(PARAMS[code] ?? [])].sort());
        }
      }
    },
  );
});

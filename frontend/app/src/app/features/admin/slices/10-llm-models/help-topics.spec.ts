import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import { LLM_MODELS_HELP_SOURCES } from './help-sources';
import { LLM_MODELS_HELP_TOPICS } from './help-topics';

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

function textOf(dictionary: unknown, key: string): string {
  const value = lookup(dictionary, key);
  return typeof value === 'string' ? value.trim() : '';
}

describe('LLM_MODELS_HELP_TOPICS', () => {
  const topics = Object.values(LLM_MODELS_HELP_TOPICS);

  it('has a help topic for each function and chat moderation', () => {
    const topicKeys = Object.keys(LLM_MODELS_HELP_TOPICS).sort();
    expect(topicKeys).toEqual([
      'agent',
      'authoring',
      'chatModeration',
      'codeAgent',
      'embedding',
      'evaluator',
      'generator',
      'moderator',
      'openAnswerGrader',
      'practicalGrader',
      'tutor',
    ]);
  });

  for (const topic of topics) {
    it(`has the title and each step of "${topic.id}" in es and en`, () => {
      const keys = [topic.titleKey, ...topic.stepKeys];
      for (const key of keys) {
        expect(textOf(es, key)).not.toBe('');
        expect(textOf(en, key)).not.toBe('');
      }
    });

    it(`has documented sources for "${topic.id}"`, () => {
      const sources = LLM_MODELS_HELP_SOURCES[topic.id as keyof typeof LLM_MODELS_HELP_TOPICS];
      expect(sources).toBeDefined();
      expect(sources.length).toBeGreaterThanOrEqual(1);
    });
  }
});

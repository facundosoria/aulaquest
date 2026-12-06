import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';

import {
  INTEGRITY_EVENT_LABEL_KEYS,
  UNKNOWN_INTEGRITY_EVENT_KEY,
  integrityEventLabelKey,
} from './integrity-event-labels';

/** The text of a dotted key in a nested dictionary, or `undefined`. */
const textOf = (dictionary: unknown, key: string): unknown =>
  key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        typeof node === 'object' && node !== null
          ? (node as Record<string, unknown>)[part]
          : undefined,
      dictionary,
    );

describe('integrity event labels', () => {
  const dictionaries = { es, en, pt };
  const keys = [...Object.values(INTEGRITY_EVENT_LABEL_KEYS), UNKNOWN_INTEGRITY_EVENT_KEY];

  it.each(Object.entries(dictionaries))('every event type has a label in %s', (_, dictionary) => {
    for (const key of keys) {
      expect(typeof textOf(dictionary, key), key).toBe('string');
    }
  });

  it('gives each known type its key', () => {
    expect(integrityEventLabelKey('ANSWER_SNAPSHOT')).toBe('integrity.events.answerSnapshot');
    expect(integrityEventLabelKey('PASTE')).toBe('integrity.events.paste');
  });

  it('never returns a key built from an unknown type', () => {
    expect(integrityEventLabelKey('SOMETHING_NEW')).toBe(UNKNOWN_INTEGRITY_EVENT_KEY);
  });
});

import { describe, expect, it } from 'vitest';

import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';
import pt from '../../../assets/i18n/pt.json';
import { CALIBRATION_HELP_SOURCES } from './help-sources';
import { CALIBRATION_HELP } from './help-topics';

/** The text of a dot-separated key, or '' when it is missing or not a text. */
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

describe('CALIBRATION_HELP', () => {
  for (const topic of Object.values(CALIBRATION_HELP)) {
    it(`has "${topic.id}" in Spanish, English and Portuguese, brief and with a source`, () => {
      const keys = [topic.titleKey, ...topic.stepKeys];
      for (const dictionary of [es, en, pt]) {
        expect(keys.filter(key => textOf(dictionary, key) === '')).toEqual([]);
      }
      expect(topic.stepKeys.length).toBeGreaterThanOrEqual(1);
      expect(topic.stepKeys.length).toBeLessThanOrEqual(3);
      expect(
        CALIBRATION_HELP_SOURCES[topic.id as keyof typeof CALIBRATION_HELP_SOURCES].length,
      ).toBeGreaterThan(0);
    });
  }

  it('never says "Golden Set" nor "preset" on the calibration screens', () => {
    for (const dictionary of [es, en, pt]) {
      const texts = JSON.stringify((dictionary as { calibrationFlow: unknown }).calibrationFlow);
      expect(texts).not.toMatch(/golden set|preset/i);
    }
  });
});

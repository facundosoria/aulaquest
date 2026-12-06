import { describe, expect, it } from 'vitest';
import {
  buildHelpStepText,
  canShowHelpHighlights,
  resolveHelpStepSegments,
} from './steps-carousel.text';

describe('steps-carousel models', () => {
  it('prefers explicit segments over inline bold markdown', () => {
    expect(resolveHelpStepSegments({ text: 'a **b**', segments: [{ text: 'x' }] })).toEqual([
      { text: 'x' },
    ]);
    expect(resolveHelpStepSegments({ text: 'a **b**' })).toEqual([
      { text: 'a ', bold: false },
      { text: 'b', bold: true },
    ]);
  });

  it('resolves lead-in, segments and detail bullets once', () => {
    const text = buildHelpStepText({ text: 'Go', bold: 'Menu', details: ['one **two**'] });
    expect(text.bold).toBe('Menu');
    expect(text.segments).toEqual([{ text: 'Go', bold: false }]);
    expect(text.details[0]).toEqual([
      { text: 'one ', bold: false },
      { text: 'two', bold: true },
    ]);
    expect(buildHelpStepText({ text: 'x' }).details).toEqual([]);
  });

  it('hides highlights for missing, unavailable, errored or failed captures', () => {
    const failed = new Set(['bad.png']);
    expect(canShowHelpHighlights(undefined, failed)).toBe(false);
    expect(canShowHelpHighlights({ status: 'unavailable' }, failed)).toBe(false);
    expect(canShowHelpHighlights({ status: 'error' }, failed)).toBe(false);
    expect(canShowHelpHighlights({ src: 'bad.png' }, failed)).toBe(false);
    expect(canShowHelpHighlights({ src: 'ok.png' }, failed)).toBe(true);
  });
});

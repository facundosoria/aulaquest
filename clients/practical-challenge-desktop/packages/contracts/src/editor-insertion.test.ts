import { describe, expect, it } from 'vitest';
import {
  EDITOR_INSERTION,
  EDITOR_INSERTION_REASON,
  INSERTION_CONSENT_VERSION,
  consentCoversInsertion,
} from './editor-insertion';
import { consentCoversPreview } from './preview-events';

describe('editor insertion contract', () => {
  it('names the type and the reason the backend catalogs', () => {
    expect(EDITOR_INSERTION).toBe('EDITOR_INSERTION');
    expect(EDITOR_INSERTION_REASON).toBe('NO_KEYBOARD_PASTE');
  });

  it('is disclosed from consent version 4 on, one after the preview events', () => {
    expect(INSERTION_CONSENT_VERSION).toBe(4);
    expect(consentCoversInsertion('4')).toBe(true);
    expect(consentCoversInsertion('5')).toBe(true);
    expect(consentCoversInsertion('12')).toBe(true);
  });

  it('is not covered by the sessions paired under version 2 or 3', () => {
    expect(consentCoversInsertion('2')).toBe(false);
    expect(consentCoversInsertion('3')).toBe(false);
    // Version 3 still covers the preview window events: the two gates are independent.
    expect(consentCoversPreview('3')).toBe(true);
  });

  it('is not covered by an absent, legacy or malformed version', () => {
    for (const version of [undefined, '', '2026-1', 'v4', '4.0', '-4', ' 4', '1234567890']) {
      expect(consentCoversInsertion(version)).toBe(false);
    }
  });
});

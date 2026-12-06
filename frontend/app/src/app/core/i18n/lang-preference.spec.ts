// @vitest-environment jsdom
import { afterEach, describe, expect, it } from 'vitest';

import {
  detectBrowserSupportedLang,
  readStoredLang,
  resolveActiveLang,
  storeLang,
} from './lang-preference';

describe('lang preference', () => {
  afterEach(() => localStorage.clear());

  it('returns null when nothing is stored', () => {
    expect(readStoredLang()).toBeNull();
  });

  it('round-trips a supported language', () => {
    storeLang('en');
    expect(readStoredLang()).toBe('en');
  });

  it('ignores unsupported stored values', () => {
    localStorage.setItem('tpi.lang', 'fr');
    expect(readStoredLang()).toBeNull();
  });

  describe('detectBrowserSupportedLang', () => {
    it('returns the first supported language from languages list', () => {
      const nav = { languages: ['fr-FR', 'pt-BR', 'en-US'], language: 'fr-FR' };
      expect(detectBrowserSupportedLang(nav)).toBe('pt');
    });

    it('falls back to language when languages array is absent or empty', () => {
      const nav = { languages: [], language: 'en-US' };
      expect(detectBrowserSupportedLang(nav)).toBe('en');
    });

    it('returns null when no candidate language is supported', () => {
      const nav = { languages: ['de-DE', 'it-IT'], language: 'de-DE' };
      expect(detectBrowserSupportedLang(nav)).toBeNull();
    });

    it('returns null when nav is null', () => {
      expect(detectBrowserSupportedLang(null)).toBeNull();
    });
  });

  describe('resolveActiveLang', () => {
    it('favors explicitly stored preference over browser and configured default', () => {
      expect(resolveActiveLang('pt', 'en', 'es')).toBe('pt');
    });

    it('favors browser supported language over configured default when no stored preference', () => {
      expect(resolveActiveLang(null, 'en', 'es')).toBe('en');
    });

    it('falls back to configured default when no stored preference and no supported browser language', () => {
      expect(resolveActiveLang(null, null, 'pt')).toBe('pt');
    });

    it('defaults to DEFAULT_LANG (es) when configured is omitted and no others available', () => {
      expect(resolveActiveLang(null, null)).toBe('es');
    });
  });
});

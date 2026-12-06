// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  DEFAULT_VIEW_MODE_STORAGE_KEY,
  persistDefaultViewMode,
  persistViewMode,
  readDefaultViewMode,
  readPersistedViewMode,
} from './persisted-view-mode.util';

const KEY = 'tpi.test.view-mode';

describe('persisted view mode', () => {
  beforeEach(() => {
    localStorage.removeItem(KEY);
    localStorage.removeItem(DEFAULT_VIEW_MODE_STORAGE_KEY);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.removeItem(KEY);
    localStorage.removeItem(DEFAULT_VIEW_MODE_STORAGE_KEY);
  });

  describe('readDefaultViewMode and persistDefaultViewMode', () => {
    it('defaults to cards when nothing is set', () => {
      expect(readDefaultViewMode()).toBe('cards');
    });

    it('persists and retrieves the default view mode', () => {
      persistDefaultViewMode('list');
      expect(readDefaultViewMode()).toBe('list');

      persistDefaultViewMode('cards');
      expect(readDefaultViewMode()).toBe('cards');
    });

    it('falls back to cards if an invalid value is in storage', () => {
      localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'invalid');
      expect(readDefaultViewMode()).toBe('cards');
    });

    it('does not throw when storage write fails', () => {
      vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
        throw new DOMException('quota', 'QuotaExceededError');
      });

      expect(() => persistDefaultViewMode('list')).not.toThrow();
    });
  });

  describe('readPersistedViewMode', () => {
    it('uses the fallback on a first visit when no global default is set', () => {
      expect(readPersistedViewMode(KEY, 'list')).toBe('list');
      expect(readPersistedViewMode(KEY, 'cards')).toBe('cards');
    });

    it('prefers the global default view mode when set even if fallback was given', () => {
      persistDefaultViewMode('list');
      expect(readPersistedViewMode(KEY, 'cards')).toBe('list');

      persistDefaultViewMode('cards');
      expect(readPersistedViewMode(KEY, 'list')).toBe('cards');
    });

    it('falls back to default view mode when no fallback is given', () => {
      expect(readPersistedViewMode(KEY)).toBe('cards');

      persistDefaultViewMode('list');
      expect(readPersistedViewMode(KEY)).toBe('list');
    });

    it('returns what the screen remembered, whatever the fallback is', () => {
      localStorage.setItem(KEY, 'cards');
      expect(readPersistedViewMode(KEY, 'list')).toBe('cards');

      localStorage.setItem(KEY, 'list');
      expect(readPersistedViewMode(KEY, 'cards')).toBe('list');
    });

    it('ignores a corrupt or foreign value instead of rendering an unknown layout', () => {
      for (const corrupt of ['', 'grid', 'LIST', 'null', '{"mode":"cards"}', ' cards']) {
        localStorage.setItem(KEY, corrupt);
        expect(readPersistedViewMode(KEY, 'list')).toBe('list');
      }
    });

    it('falls back when browser storage cannot be read', () => {
      vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
        throw new DOMException('blocked', 'SecurityError');
      });

      expect(readPersistedViewMode(KEY, 'cards')).toBe('cards');
    });

    it('keeps the key of one screen independent from the others', () => {
      localStorage.setItem(KEY, 'cards');

      expect(readPersistedViewMode(KEY + '.other', 'list')).toBe('list');
    });
  });

  describe('persistViewMode', () => {
    it('writes the layout under the screen key', () => {
      persistViewMode(KEY, 'cards');

      expect(localStorage.getItem(KEY)).toBe('cards');
      expect(readPersistedViewMode(KEY, 'list')).toBe('cards');
    });

    it('overwrites the previous choice', () => {
      persistViewMode(KEY, 'cards');
      persistViewMode(KEY, 'list');

      expect(localStorage.getItem(KEY)).toBe('list');
    });

    it('does not throw when storage rejects the write', () => {
      vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
        throw new DOMException('quota', 'QuotaExceededError');
      });

      expect(() => persistViewMode(KEY, 'cards')).not.toThrow();
    });
  });
});

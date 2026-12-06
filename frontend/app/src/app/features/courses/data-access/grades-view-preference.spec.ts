import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { DEFAULT_VIEW_MODE_STORAGE_KEY } from '../../../core/utils/persisted-view-mode.util';
import { DEFAULT_GRADES_VIEW, readGradesView, storeGradesView } from './grades-view-preference';

describe('grades-view-preference', () => {
  const STORAGE_KEY = 'tpi.view.courses.grades';

  beforeEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  afterEach(() => {
    // What these tests save in the storage the whole test process shares is not left for the next spec.
    vi.restoreAllMocks();
    localStorage.clear();
  });

  describe('readGradesView', () => {
    it('returns DEFAULT_GRADES_VIEW (list) when nothing is in storage', () => {
      expect(readGradesView()).toBe(DEFAULT_GRADES_VIEW);
    });

    it('adopts configured default view mode when nothing is stored for this screen', () => {
      localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'cards');
      expect(readGradesView()).toBe('cards');
    });

    it('returns cards when cards is stored', () => {
      localStorage.setItem(STORAGE_KEY, 'cards');
      expect(readGradesView()).toBe('cards');
    });

    it('returns list when list is stored', () => {
      localStorage.setItem(STORAGE_KEY, 'list');
      expect(readGradesView()).toBe('list');
    });

    it('returns default when an invalid string is stored', () => {
      localStorage.setItem(STORAGE_KEY, 'invalid-mode');
      expect(readGradesView()).toBe(DEFAULT_GRADES_VIEW);
    });

    it('gracefully falls back to default when localStorage throws', () => {
      vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
        throw new Error('SecurityError: storage disabled');
      });

      expect(readGradesView()).toBe(DEFAULT_GRADES_VIEW);
    });
  });

  describe('storeGradesView', () => {
    it('saves cards mode to localStorage', () => {
      storeGradesView('cards');
      expect(localStorage.getItem(STORAGE_KEY)).toBe('cards');
    });

    it('saves list mode to localStorage', () => {
      storeGradesView('list');
      expect(localStorage.getItem(STORAGE_KEY)).toBe('list');
    });

    it('gracefully handles localStorage throwing on setItem without throwing errors', () => {
      vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
        throw new Error('QuotaExceededError');
      });

      expect(() => storeGradesView('cards')).not.toThrow();
    });
  });
});

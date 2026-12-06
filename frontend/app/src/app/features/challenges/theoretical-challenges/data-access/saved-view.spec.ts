import { afterEach, describe, expect, it, vi } from 'vitest';

import { DEFAULT_VIEW_MODE_STORAGE_KEY } from '../../../../core/utils/persisted-view-mode.util';
import { saveViewMode, savedViewMode } from './saved-view';

describe('saved view of a list', () => {
  const key = 'tpi.view.test.screen';

  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.removeItem(key);
    localStorage.removeItem(DEFAULT_VIEW_MODE_STORAGE_KEY);
  });

  it('starts on the list and remembers the choice', () => {
    expect(savedViewMode(key)).toBe('list');

    saveViewMode(key, 'cards');

    expect(savedViewMode(key)).toBe('cards');
  });

  it('adopts configured default view mode when screen has no stored preference', () => {
    localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'cards');
    expect(savedViewMode(key)).toBe('cards');
  });

  it('ignores a value that is not a view', () => {
    localStorage.setItem(key, 'other');

    expect(savedViewMode(key)).toBe('list');
  });

  it('keeps working without storage, which is only a convenience', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('blocked');
    });

    expect(savedViewMode(key)).toBe('list');
    expect(() => saveViewMode(key, 'cards')).not.toThrow();
  });
});

// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import {
  DEFAULT_VIEW_MODE_STORAGE_KEY,
  readDefaultViewMode,
} from '../../../../../core/utils/persisted-view-mode.util';
import { ViewModeSettingsService } from './view-mode-settings.service';

describe('ViewModeSettingsService', () => {
  let service: ViewModeSettingsService;

  beforeEach(() => {
    localStorage.removeItem(DEFAULT_VIEW_MODE_STORAGE_KEY);
    service = new ViewModeSettingsService();
  });

  afterEach(() => {
    localStorage.removeItem(DEFAULT_VIEW_MODE_STORAGE_KEY);
  });

  it('initializes with the stored default or cards', () => {
    expect(service.currentDefaultMode()).toBe('cards');
  });

  it('updates the default view mode, storage, and signal', () => {
    let result: string | undefined;
    service.update('list').subscribe(mode => (result = mode));

    expect(result).toBe('list');
    expect(service.currentDefaultMode()).toBe('list');
    expect(readDefaultViewMode()).toBe('list');
  });
});

// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import {
  DEFAULT_PAGE_SIZE,
  DEFAULT_PAGE_SIZE_STORAGE_KEY,
  MAX_PAGE_SIZE,
  readDefaultPageSize,
} from '../../../../../core/pagination';
import { PageSizeSettingsService } from './page-size-settings.service';

describe('PageSizeSettingsService', () => {
  let service: PageSizeSettingsService;

  beforeEach(() => {
    localStorage.removeItem(DEFAULT_PAGE_SIZE_STORAGE_KEY);
    service = new PageSizeSettingsService();
  });

  afterEach(() => {
    localStorage.removeItem(DEFAULT_PAGE_SIZE_STORAGE_KEY);
  });

  it('initializes with the stored default or 10', () => {
    expect(service.currentDefaultSize()).toBe(DEFAULT_PAGE_SIZE);
  });

  it('updates the default page size, storage, and signal', () => {
    let result: number | undefined;
    service.update(25).subscribe(size => (result = size));

    expect(result).toBe(25);
    expect(service.currentDefaultSize()).toBe(25);
    expect(readDefaultPageSize()).toBe(25);
  });

  it('supports custom page sizes within 1..MAX_PAGE_SIZE', () => {
    service.update(75).subscribe();

    expect(service.currentDefaultSize()).toBe(75);
    expect(readDefaultPageSize()).toBe(75);
  });

  it('rejects values above MAX_PAGE_SIZE and falls back to DEFAULT_PAGE_SIZE', () => {
    service.update(MAX_PAGE_SIZE + 1).subscribe();

    expect(service.currentDefaultSize()).toBe(DEFAULT_PAGE_SIZE);
    expect(readDefaultPageSize()).toBe(DEFAULT_PAGE_SIZE);
  });

  it('rejects values below 1 and falls back to DEFAULT_PAGE_SIZE', () => {
    service.update(0).subscribe();

    expect(service.currentDefaultSize()).toBe(DEFAULT_PAGE_SIZE);
    expect(readDefaultPageSize()).toBe(DEFAULT_PAGE_SIZE);
  });

  it('handles corrupt storage when initializing', () => {
    localStorage.setItem(DEFAULT_PAGE_SIZE_STORAGE_KEY, 'corrupted_value');
    const freshService = new PageSizeSettingsService();

    expect(freshService.currentDefaultSize()).toBe(DEFAULT_PAGE_SIZE);
  });
});

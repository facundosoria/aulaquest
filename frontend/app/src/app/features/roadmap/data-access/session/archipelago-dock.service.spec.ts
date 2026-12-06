import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ArchipelagoDockService } from './archipelago-dock.service';

describe('ArchipelagoDockService', () => {
  beforeEach(() => sessionStorage.clear());
  afterEach(() => {
    sessionStorage.clear();
    vi.restoreAllMocks();
  });

  it('remembers the island of each course separately', () => {
    const docks = TestBed.inject(ArchipelagoDockService);
    docks.remember('course-a', 'island-3');
    docks.remember('course-b', 'island-1');

    expect(docks.lastOf('course-a')).toBe('island-3');
    expect(docks.lastOf('course-b')).toBe('island-1');
    expect(docks.lastOf('course-c')).toBeUndefined();
  });

  it('survives a reload of the tab (sessionStorage)', () => {
    TestBed.inject(ArchipelagoDockService).remember('course-a', 'island-3');
    TestBed.resetTestingModule();

    expect(TestBed.inject(ArchipelagoDockService).lastOf('course-a')).toBe('island-3');
  });

  it('ignores a broken saved value instead of failing', () => {
    sessionStorage.setItem('roadmap.archipelago.dock', '{not json');
    expect(TestBed.inject(ArchipelagoDockService).lastOf('course-a')).toBeUndefined();
  });

  it('keeps working in memory when the browser does not let it save', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('quota');
    });
    const docks = TestBed.inject(ArchipelagoDockService);
    docks.remember('course-a', 'island-2');
    expect(docks.lastOf('course-a')).toBe('island-2');
  });

  it('ignores empty ids', () => {
    const docks = TestBed.inject(ArchipelagoDockService);
    docks.remember('', 'island-1');
    docks.remember('course-a', '');
    expect(docks.lastOf('')).toBeUndefined();
    expect(docks.lastOf('course-a')).toBeUndefined();
  });
});

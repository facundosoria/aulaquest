// @vitest-environment jsdom
import '@angular/compiler';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { AppearanceService } from '@2026-p4-fe/ui';
import { describe, expect, it } from 'vitest';

import { injectInsigniaThemeKey } from './insignia-theme-key';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

describe('injectInsigniaThemeKey', () => {
  it('changes the key when the student switches to the sober style, so the badges are drawn again', () => {
    const key = TestBed.runInInjectionContext(() => injectInsigniaThemeKey());
    const appearance = TestBed.inject(AppearanceService);

    appearance.set('arcade');
    const arcade = key();
    appearance.set('sober');

    expect(key()).not.toBe(arcade);
    expect(key()).toContain('sober');
  });
});

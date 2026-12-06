import '@angular/compiler';
import { Injector, runInInjectionContext, signal } from '@angular/core';
import { beforeEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../../../core/i18n';
import { RelativeTimePipe, formatRelativeTime } from './relative-time.pipe';

describe('RelativeTimePipe', () => {
  let pipe: RelativeTimePipe;

  beforeEach(() => {
    const fakeI18n: Partial<I18nPort> = {
      lang: signal('es' as const),
      t: (key: string) => key,
    };
    const injector = Injector.create({
      providers: [{ provide: I18nPort, useValue: fakeI18n }],
    });
    pipe = runInInjectionContext(injector, () => new RelativeTimePipe());
  });

  it('returns empty string for null or undefined or invalid date', () => {
    expect(pipe.transform(null)).toBe('');
    expect(pipe.transform(undefined)).toBe('');
    expect(pipe.transform('invalid-date')).toBe('');
  });

  it('formats recent timestamp as relative time', () => {
    const twoHoursAgo = new Date(Date.now() - 2 * 3600 * 1000).toISOString();
    const result = pipe.transform(twoHoursAgo);
    expect(result).toMatch(/2.*(hora|hour)/i);
  });

  it('formats dates into spanish and english accurately via helper', () => {
    const now = new Date('2026-10-21T12:00:00Z');
    const justNow = new Date('2026-10-21T11:59:45Z');
    const fiveMin = new Date('2026-10-21T11:55:00Z');
    const threeDays = new Date('2026-10-18T12:00:00Z');

    expect(formatRelativeTime(justNow, now, 'es')).toBe('ahora');
    expect(formatRelativeTime(justNow, now, 'en')).toBe('now');

    expect(formatRelativeTime(fiveMin, now, 'es')).toBe('hace 5 minutos');
    expect(formatRelativeTime(fiveMin, now, 'en')).toBe('5 minutes ago');

    expect(formatRelativeTime(threeDays, now, 'es')).toBe('hace 3 días');
    expect(formatRelativeTime(threeDays, now, 'en')).toBe('3 days ago');
  });
});

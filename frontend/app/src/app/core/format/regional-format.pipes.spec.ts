import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { ChangeDetectionStrategy, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { beforeAll, describe, expect, it } from 'vitest';

import { DEFAULT_SYSTEM_SETTINGS, SystemSettingsService } from '../config/system-settings';
import { createSystemSettingsStub } from '../config/system-settings/system-settings.testing';
import { AppDatePipe, AppDateTimePipe, AppNumberPipe, AppTimePipe } from './regional-format.pipes';

@Component({
  selector: 'app-regional-format-host',
  standalone: true,
  imports: [AppDatePipe, AppDateTimePipe, AppNumberPipe, AppTimePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span class="date-time">{{ instant | appDateTime }}</span>
    <span class="date">{{ instant | appDate }}</span>
    <span class="civil">{{ midnightUtc | appDate: 'UTC' }}</span>
    <span class="civil-system">{{ midnightUtc | appDate }}</span>
    <span class="time">{{ instant | appTime }}</span>
    <span class="number">{{ amount | appNumber: '1.2-2' }}</span>
    <span class="empty">{{ missing | appDateTime }}</span>
  `,
})
class HostComponent {
  readonly instant = '2026-10-20T17:30:00Z';
  readonly midnightUtc = '2026-10-20T01:00:00Z';
  readonly amount = 1234.5;
  readonly missing = null;
}

describe('regional format pipes', () => {
  beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

  it('format with the active settings and refresh an OnPush view when they change', async () => {
    const settings = createSystemSettingsStub();
    TestBed.configureTestingModule({
      providers: [{ provide: SystemSettingsService, useValue: settings }],
    });
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const text = (selector: string): string | null | undefined =>
      (fixture.nativeElement as HTMLElement).querySelector(selector)?.textContent;

    expect(text('.date-time')).toBe('20/10/2026 14:30');
    expect(text('.date')).toBe('20/10/2026');
    expect(text('.time')).toBe('14:30');
    expect(text('.number')).toBe('1.234,50');
    // 01:00 UTC is the 19th in Córdoba: the day is the 20th only when the pipe reads it in UTC
    expect(text('.civil')).toBe('20/10/2026');
    expect(text('.civil-system')).toBe('19/10/2026');
    expect(text('.empty')).toBe('');

    settings.settings.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      dateTimeFormat: 'yyyy-MM-dd HH:mm',
      numberLocale: 'en-US',
    });
    await fixture.whenStable();

    expect(text('.date-time')).toBe('2026-10-20 14:30');
    expect(text('.date')).toBe('2026-10-20');
    expect(text('.number')).toBe('1,234.50');
  });

  it('write time in 12 hours only when SYS-03 says so, and keep 24 hours by default', async () => {
    const settings = createSystemSettingsStub();
    TestBed.configureTestingModule({
      providers: [{ provide: SystemSettingsService, useValue: settings }],
    });
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const text = (selector: string): string | null | undefined =>
      (fixture.nativeElement as HTMLElement).querySelector(selector)?.textContent;

    // 17:30 UTC is 14:30 in Córdoba
    expect(text('.date-time')).toBe('20/10/2026 14:30');
    expect(text('.time')).toBe('14:30');

    settings.settings.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      dateTimeFormat: 'dd/MM/yyyy hh:mm a',
      numberLocale: 'en-US',
    });
    await fixture.whenStable();

    expect(text('.date-time')).toBe('20/10/2026 02:30 PM');
    expect(text('.time')).toBe('02:30 PM');
    expect(text('.date')).toBe('20/10/2026');
  });
});

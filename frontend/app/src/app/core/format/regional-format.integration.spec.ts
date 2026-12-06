import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { ApplicationRef, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { afterEach, beforeAll, beforeEach, describe, expect, it } from 'vitest';

import { environment } from '../../../environments/environment';
import { caseConverterInterceptor } from '../interceptors/case-converter.interceptor';
import { TokenStoreService } from '../services/token-store.service';
import { SYSTEM_SETTINGS_ENDPOINT } from '../config/system-settings';

import { RegionalFormatService } from './regional-format.service';
import { AppDatePipe, AppNumberPipe, AppTimePipe } from './regional-format.pipes';

const SETTINGS_URL = `${environment.apiUrl}${SYSTEM_SETTINGS_ENDPOINT}`;

/** 20/10/2026 17:30 UTC, 14:30 in Cordoba with the default settings. */
const INSTANT = '2026-10-20T17:30:00Z';

/** Renders the pipes of `core/format` against the settings the backend returned. */
@Component({
  selector: 'app-regional-format-host',
  imports: [AppDatePipe, AppNumberPipe, AppTimePipe],
  template: `
    {{ instant | appDate }}|{{ instant | appTime }}|{{ amount | appNumber }}
  `,
})
class RegionalFormatHostComponent {
  readonly instant = INSTANT;
  readonly amount = 1234.5;
}

/**
 * Cross-testing of S3-12 (Maximo): the regional format end to end. The unit specs replace
 * `SystemSettingsService` with a stub, so the wire shape the backend answers (`key`, `value`,
 * `version`, with SYS-05 in snake_case) never meets the formatters. This spec runs the real
 * settings service, the real case converter and the real formatters, and checks the text an
 * ADMIN reads on screen.
 */
describe('RegionalFormatService with the real system settings (cross-testing S3-12)', () => {
  let httpTesting: HttpTestingController;
  let format: RegionalFormatService;
  const isAuthenticated = signal(true);

  beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

  beforeEach(() => {
    isAuthenticated.set(true);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        {
          provide: TokenStoreService,
          useValue: { isAuthenticated, organizationId: signal('org-1') },
        },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
    format = TestBed.inject(RegionalFormatService);
  });

  afterEach(() => httpTesting.verify());

  const settle = (): Promise<void> => TestBed.inject(ApplicationRef).whenStable();

  /** Answers the settings request with the list the backend really returns. */
  async function loadSettings(body: object[]): Promise<void> {
    TestBed.tick();
    httpTesting.expectOne(SETTINGS_URL).flush(body);
    await settle();
  }

  it('datesLoadedFromTheBackend_formatsWithTheStoredPatternZoneAndLocale', async () => {
    // GIVEN the backend stores another pattern, zone and locale
    await loadSettings([
      { key: 'SYS-02', value: 'UTC', version: 2 },
      { key: 'SYS-03', value: 'yyyy-MM-dd HH:mm', version: 3 },
      { key: 'SYS-04', value: 'en-US', version: 2 },
      { key: 'SYS-05', value: { min_days: 7, default_days: 30, max_days: 180 }, version: 1 },
    ]);

    // WHEN the screen formats an instant and an amount
    // THEN it shows the SYS-03 pattern, the SYS-02 zone and the SYS-04 separators
    expect(format.dateTime(INSTANT)).toBe('2026-10-20 17:30');
    expect(format.date(INSTANT)).toBe('2026-10-20');
    expect(format.time(INSTANT)).toBe('17:30');
    expect(format.number(1234.5)).toBe('1,234.5');
  });

  it('patternWithoutDatePart_fallsBackToDayMonthYearForTheDate', async () => {
    // GIVEN SYS-03 holds only a time
    await loadSettings([{ key: 'SYS-03', value: 'HH:mm', version: 4 }]);

    // WHEN
    const date = format.date(INSTANT);

    // THEN the date keeps the agreed fallback, while the time follows SYS-03
    expect(date).toBe('20/10/2026');
    expect(format.time(INSTANT)).toBe('14:30');
  });

  it('settingsArriveLate_pipesRefreshWithTheNewFormatWithoutRemounting', async () => {
    // GIVEN a view already rendered with the defaults
    TestBed.tick();
    const pending = httpTesting.expectOne(SETTINGS_URL);
    const fixture = TestBed.createComponent(RegionalFormatHostComponent);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const before = host.textContent ?? '';
    expect(before).toContain('20/10/2026');

    // WHEN the settings arrive with another format
    pending.flush([
      { key: 'SYS-02', value: 'UTC', version: 1 },
      { key: 'SYS-03', value: 'yyyy-MM-dd HH:mm', version: 1 },
      { key: 'SYS-04', value: 'en-US', version: 1 },
    ]);
    await settle();

    // THEN the same view reads the new pattern, zone and locale
    fixture.detectChanges();
    const after = host.textContent ?? '';
    expect(after).toContain('2026-10-20|17:30|1,234.5');
    expect(after).not.toContain('20/10/2026');
  });

  it('signedOut_keepsTheDefaultsAndNeverAsksForTheSettings', () => {
    // GIVEN nobody is signed in
    isAuthenticated.set(false);

    // WHEN
    TestBed.tick();

    // THEN the request stays idle and the formatters keep the agreed defaults
    httpTesting.expectNone(SETTINGS_URL);
    expect(format.dateTime(INSTANT)).toBe('20/10/2026 14:30');
    expect(format.number(1234.5)).toBe('1.234,5');
  });
});

import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { environment } from '../../../../../../../environments/environment';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import {
  ALERT_THRESHOLDS_ENDPOINT,
  ALERTS_ENDPOINT,
  MANUAL_ALERTS_ENDPOINT,
} from '../../data-access/alerts.models';
import { AlertsPageComponent } from './alerts-page.component';

const API = environment.apiUrl;
const MANUAL_PAGE_URL = `${API}${MANUAL_ALERTS_ENDPOINT}/page`;

/** One manual alert as the backend writes it, in snake_case. */
function wireManualAlert(index: number): Record<string, unknown> {
  return {
    id: `ma-${index}`,
    course_id: 'c-1',
    title: `Aviso ${index}`,
    message: `Mensaje ${index}`,
    recipients: 'ALL_COURSE',
    notices_count: index,
    created_by: 'usr-1',
    created_at: '2026-10-21T18:00:00Z',
    replayed: false,
  };
}

const WIRE_PAGE = {
  content: [1, 2, 3].map(wireManualAlert),
  page: 0,
  size: 10,
  total_elements: 3,
};

/**
 * Sorting the manual alerts by a header, end to end: the real page, the real `AlertsService`, the
 * real list and the kit table, driven by clicks on the header. The unit specs give the page a
 * stubbed service with a fixed value, so they cannot see the table being rebuilt while a sorted
 * page loads, which lost the arrow and made the second click ask for the same order again.
 */
describe('AlertsPageComponent sorting the manual alerts with the real service', () => {
  let fixture: ComponentFixture<AlertsPageComponent>;
  let httpTesting: HttpTestingController;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  async function settle(): Promise<void> {
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
  }

  const sortOf = (url: string): string | null =>
    new URL(url, 'http://localhost').searchParams.get('sort');

  /** The pending read of the manual page, whatever its order. */
  const manualRead = (): ReturnType<HttpTestingController['expectOne']> =>
    httpTesting.expectOne(req => req.url.startsWith(MANUAL_PAGE_URL));

  function header(name: string): HTMLElement | undefined {
    return Array.from(root().querySelectorAll<HTMLElement>('app-manual-alerts-list th')).find(th =>
      (th.textContent ?? '').includes(name),
    );
  }

  function clickHeader(name: string): void {
    const button = header(name)?.querySelector<HTMLButtonElement>('button');
    if (!button) throw new Error(`The header «${name}» has no sort button`);
    button.click();
    fixture.detectChanges();
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [AlertsPageComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        {
          provide: AdminCourseCatalogService,
          useValue: { names: signal(new Map()), entries: signal([]), ensureLoaded: vi.fn() },
        },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => capability === 'manageAlertThresholds',
          },
        },
      ],
    }).overrideComponent(AlertsPageComponent, {
      set: {
        providers: [
          {
            provide: CourseLookupService,
            useValue: { names: signal(new Map([['c-1', 'Programación IV']])), request: vi.fn() },
          },
          {
            provide: UserLookupService,
            useValue: {
              users: signal(new Map()),
              unknown: signal<ReadonlySet<string>>(new Set()),
              failed: signal<ReadonlySet<string>>(new Set()),
              pending: signal(false),
              request: vi.fn(),
            },
          },
        ],
      },
    });
    httpTesting = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AlertsPageComponent);
    fixture.detectChanges();

    // The page opens on the thresholds; the manual tab reads its first page, newest first.
    TestBed.tick();
    httpTesting.expectOne(`${API}${ALERT_THRESHOLDS_ENDPOINT}`).flush([]);
    httpTesting
      .expectOne(`${API}${ALERTS_ENDPOINT}/summary`)
      .flush({ active_alerts: 0, manual_alerts: 3 });
    await settle();
    root().querySelector<HTMLButtonElement>('#alerts-tabs-tab-manual')?.click();
    fixture.detectChanges();
    TestBed.tick();
    const first = manualRead();
    expect(sortOf(first.request.url)).toBeNull();
    first.flush(WIRE_PAGE);
    await settle();
  });

  afterEach(() => {
    httpTesting.verify();
  });

  it('a second click on a header asks the backend for the other direction', async () => {
    // WHEN the admin sorts by "Avisos"
    clickHeader('Avisos');
    TestBed.tick();
    const ascending = manualRead();

    // THEN while that page loads the table stays, never the empty state
    expect(sortOf(ascending.request.url)).toBe('notices_count,asc');
    expect(root().querySelector('app-manual-alerts-list generic-table')).not.toBeNull();
    expect(root().querySelector('app-manual-alerts-list generic-empty-state')).toBeNull();
    expect(root().textContent).not.toContain('Todavía no se enviaron alertas manuales');
    ascending.flush(WIRE_PAGE);
    await settle();
    expect(header('Avisos')?.getAttribute('aria-sort')).toBe('ascending');

    // AND the second click on the same header asks for the descending order
    clickHeader('Avisos');
    TestBed.tick();
    const descending = manualRead();
    expect(sortOf(descending.request.url)).toBe('notices_count,desc');
    descending.flush(WIRE_PAGE);
    await settle();
    expect(header('Avisos')?.getAttribute('aria-sort')).toBe('descending');
  });

  it('a failed read drops the held page and the retry starts the order over', async () => {
    // GIVEN a sorted read that fails
    clickHeader('Enviada');
    TestBed.tick();
    manualRead().flush('down', { status: 500, statusText: 'Server Error' });
    await settle();
    expect(root().textContent).toContain('No se pudieron cargar las alertas manuales');

    // WHEN the admin retries
    const retry = Array.from(root().querySelectorAll('generic-button')).find(
      button => button.textContent?.trim() === 'Reintentar',
    );
    retry?.querySelector('button')?.click();
    fixture.detectChanges();
    TestBed.tick();

    // THEN the table comes back with no arrow, so the read asks for no order either
    const again = manualRead();
    expect(sortOf(again.request.url)).toBeNull();
    again.flush(WIRE_PAGE);
    await settle();
    expect(header('Enviada')?.getAttribute('aria-sort')).toBeNull();
  });
});

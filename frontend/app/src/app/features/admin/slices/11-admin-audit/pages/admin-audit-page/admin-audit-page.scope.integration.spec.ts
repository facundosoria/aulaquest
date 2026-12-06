import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { environment } from '../../../../../../../environments/environment';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { MeResponse } from '../../../../../../core/models/auth.model';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../../../data-access/admin-course-catalog.service';
import { EMPTY_AUDIT_FILTERS } from '../../data-access/admin-audit.models';
import { AUDIT_URL } from '../../data-access/admin-audit.service';
import { AUDIT_REFRESH_MS } from '../../data-access/audit-live-refresh';
import { AdminAuditPageComponent } from './admin-audit-page.component';

const AUDIT_REQUEST_URL = `${environment.apiUrl}${AUDIT_URL}`;

const PLATFORM_TITLE = 'La auditoría se consulta dentro de una organización';

/** A page of one change, as the backend writes it. */
const WIRE_PAGE = {
  items: [
    {
      event_id: 'evt-change',
      event_type: 'PARAMETER_CHANGED',
      occurred_at: '2026-10-20T17:30:00Z',
      actor_id: 'SYSTEM',
      role: 'ADMIN',
      source: 'backoffice-service',
      payload: { param_key: 'PAR-12' },
      entity_type: 'GLOBAL_PARAMETER',
      entity_key: 'PAR-12',
      summary_label: 'Vidas del alumno',
      old_value: { initial_lives: 3 },
      new_value: { initial_lives: 5 },
    },
  ],
  total: 1,
  next_offset: null,
};

function sessionOf(organizationId: string | null): MeResponse {
  return {
    id: 'adm-1',
    firstNames: 'Ada',
    lastNames: 'Lovelace',
    email: 'usuario16@example.com',
    role: 'ADMIN',
    organizationId,
    accountStatus: 'ACTIVE',
    mustChangePassword: false,
    firstLogin: false,
    guidedTourCompleted: true,
    emailVerified: true,
  };
}

/**
 * The audit is read inside an organization: the Backoffice answers 404 without one. These specs run
 * the real page, services and HTTP layer, so "asks nothing" means no request of any kind (audit,
 * users audit, people search, name lookup), and the failure specs read REAL error responses, which
 * a fake resource cannot: a real `httpResource` throws when its value is read while it is in error.
 */
describe('AdminAuditPageComponent scope and real failures', () => {
  let fixture: ComponentFixture<AdminAuditPageComponent>;
  let httpTesting: HttpTestingController;
  let tokenStore: TokenStoreService;

  /** Opens the page in a session: an organization id, null for the platform, undefined for none. */
  function open(organizationId: string | null | undefined): void {
    TestBed.configureTestingModule({
      imports: [AdminAuditPageComponent],
      providers: [
        {
          provide: AdminCourseCatalogService,
          useValue: {
            entries: signal<readonly CourseCatalogEntry[]>([]),
            names: signal<ReadonlyMap<string, string>>(new Map()),
            state: signal('ready'),
            ensureLoaded: vi.fn(),
            explainFailuresWhileOnDisplay: vi.fn(),
          },
        },
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
    tokenStore = TestBed.inject(TokenStoreService);
    if (organizationId !== undefined) {
      tokenStore.setFromMe(sessionOf(organizationId));
    }
    fixture = TestBed.createComponent(AdminAuditPageComponent);
    fixture.detectChanges();
  }

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** Runs the effects and renders, without waiting for requests: a pending one would block it. */
  function render(): void {
    TestBed.tick();
    fixture.detectChanges();
  }

  /** Waits until the answers just flushed are rendered. */
  async function settle(): Promise<void> {
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
  }

  /** Answers the open audit request with a page. */
  async function answerAudit(): Promise<void> {
    render();
    httpTesting.expectOne(candidate => candidate.url === AUDIT_REQUEST_URL).flush(WIRE_PAGE);
    await settle();
  }

  /** Answers the open audit request with a failure. */
  async function failAudit(status: number): Promise<void> {
    render();
    httpTesting
      .expectOne(candidate => candidate.url === AUDIT_REQUEST_URL)
      .flush('failure', { status, statusText: 'Failure' });
    await settle();
  }

  function retryButton(): HTMLButtonElement | undefined {
    return Array.from(root().querySelectorAll<HTMLButtonElement>('button')).find(
      button => button.textContent?.trim() === 'Reintentar',
    );
  }

  afterEach(() => {
    vi.useRealTimers();
    httpTesting.verify();
  });

  describe('platform session', () => {
    it('opening_firesNoRequestAndExplainsThatTheAuditIsReadInsideAnOrganization', () => {
      // GIVEN / WHEN a platform session (no organization) opens the page
      open(null);
      render();

      // THEN not a single request leaves
      httpTesting.expectNone(() => true);
      // AND one explanation stands in for the tabs, the filters and the history
      const text = root().textContent ?? '';
      expect(text).toContain(PLATFORM_TITLE);
      expect(text).toContain('Entrá a una organización como administrador para verlo.');
      expect(root().querySelector('generic-empty-state')).not.toBeNull();
      expect(root().querySelector('generic-tabs')).toBeNull();
      expect(root().querySelector('app-admin-audit-filters')).toBeNull();
      expect(root().querySelector('app-users-audit-panel')).toBeNull();
      // AND the page keeps its title
      expect(root().querySelector('generic-title [role="heading"]')?.textContent?.trim()).toBe(
        'Auditoría',
      );
    });

    it('changingTabFiltersAndWaiting_stillFiresNothing', () => {
      // GIVEN the platform page
      open(null);
      render();

      // WHEN somebody drives it anyway: tab, filters and the ten-second refresh
      vi.useFakeTimers();
      fixture.componentInstance.selectTab('users');
      fixture.componentInstance.applyFilters({ ...EMPTY_AUDIT_FILTERS, resource: 'PAR-13' });
      fixture.detectChanges();
      TestBed.tick();
      vi.advanceTimersByTime(3 * AUDIT_REFRESH_MS);
      TestBed.tick();

      // THEN no request, and the users tab never opened
      httpTesting.expectNone(() => true);
      expect(fixture.componentInstance.usersTabOpened()).toBe(false);
      expect(root().querySelector('app-users-audit-panel')).toBeNull();
    });

    it('thenJoiningAnOrganization_loadsTheHistoryNormally', async () => {
      // GIVEN the platform page, with the explanation on screen
      open(null);
      render();
      httpTesting.expectNone(() => true);

      // WHEN the session moves into an organization
      tokenStore.setFromMe(sessionOf('org-tup'));
      fixture.detectChanges();
      await answerAudit();

      // THEN the history loads and the explanation is gone
      expect(root().textContent).not.toContain(PLATFORM_TITLE);
      expect(root().querySelector('app-admin-audit-table')?.textContent).toContain(
        'Vidas del alumno',
      );
    });
  });

  describe('organization session', () => {
    // Without claims there is no role yet, so the users history (its own code) is not offered.
    it.each([
      ['an organization', 'org-tup', true],
      ['no claims yet', undefined, false],
    ])(
      'with%s_opening_queriesTheHistoryAndShowsNoScopeNotice',
      async (_name, organizationId, usersTab) => {
        // GIVEN / WHEN
        open(organizationId);
        await answerAudit();

        // THEN
        const text = root().textContent ?? '';
        expect(text).not.toContain(PLATFORM_TITLE);
        expect(root().querySelector('generic-tabs') !== null).toBe(usersTab);
        expect(root().querySelector('app-admin-audit-filters')).not.toBeNull();
        expect(root().querySelector('app-admin-audit-table')?.textContent).toContain(
          'Vidas del alumno',
        );
      },
    );

    it('thenLeavingForThePlatform_dropsTheScreenAndAsksNothingMore', async () => {
      // GIVEN the history on screen
      open('org-tup');
      await answerAudit();

      // WHEN the session turns into a platform one and the refresh timer runs
      tokenStore.setFromMe(sessionOf(null));
      fixture.detectChanges();
      render();
      vi.useFakeTimers();
      vi.advanceTimersByTime(3 * AUDIT_REFRESH_MS);
      TestBed.tick();

      // THEN the explanation replaces the table and nothing is asked again
      httpTesting.expectNone(() => true);
      expect(root().textContent).toContain(PLATFORM_TITLE);
      expect(root().querySelector('app-admin-audit-table')).toBeNull();
    });
  });

  describe('another organization', () => {
    it('sessionMovesToAnotherOrganization_dropsTheRowsOfTheFirstAndAsksAgain', async () => {
      // GIVEN the history of one organization on screen
      open('org-tup');
      await answerAudit();

      // WHEN the session turns into one of another organization, with the page still open
      tokenStore.setFromMe(sessionOf('org-tup-2w2'));
      render();

      // THEN the rows of the first organization are gone at once
      expect(root().textContent).not.toContain('Vidas del alumno');
      // AND the history is asked again, now answered for the new organization
      httpTesting
        .expectOne(candidate => candidate.url === AUDIT_REQUEST_URL)
        .flush({ items: [], total: 0, next_offset: null });
      await settle();
      expect(root().textContent).not.toContain('Vidas del alumno');
    });
  });

  describe('parameters tab failures (real HTTP responses)', () => {
    it('firstLoadFails_showsAnErrorStateWhoseRetryAsksAgain', async () => {
      // GIVEN the first read answers 503
      open('org-tup');
      await failAudit(503);

      // THEN the failure renders instead of crashing: an alert region and no table
      const state = root().querySelector('app-error-state');
      expect(state?.textContent).toContain('El Backoffice no está disponible.');
      expect(state?.querySelector('[role="alert"]')).not.toBeNull();
      expect(root().querySelector('app-admin-audit-table')).toBeNull();
      // AND the filters stay on screen
      expect(root().querySelector('app-admin-audit-filters')).not.toBeNull();

      // WHEN the ADMIN retries
      retryButton()?.click();
      await answerAudit();

      // THEN the history replaces the error
      expect(root().querySelector('app-error-state')).toBeNull();
      expect(root().querySelector('app-admin-audit-table')?.textContent).toContain(
        'Vidas del alumno',
      );
    });

    it('firstLoadForbidden_403_showsTheErrorStateWithoutRetry', async () => {
      // GIVEN / WHEN
      open('org-tup');
      await failAudit(403);

      // THEN
      expect(root().querySelector('app-error-state')?.textContent).toContain(
        'No tenés permisos para ver la auditoría administrativa.',
      );
      expect(retryButton()).toBeUndefined();
    });

    it('refreshFailsWithRecordsOnScreen_showsACalloutAndKeepsTheTable', async () => {
      // GIVEN the history on screen
      open('org-tup');
      await answerAudit();

      // WHEN a refresh of the same page fails
      fixture.componentInstance.retry();
      await failAudit(503);

      // THEN the failure is inline, and the records already read stay visible under it
      const callout = root().querySelector('generic-callout');
      expect(callout?.textContent).toContain('El Backoffice no está disponible.');
      expect(root().querySelector('app-error-state')).toBeNull();
      expect(root().querySelector('app-admin-audit-table')?.textContent).toContain(
        'Vidas del alumno',
      );
    });

    it('newFilterFails_doesNotKeepTheTableOfTheOldFilter', async () => {
      // GIVEN the history on screen
      open('org-tup');
      await answerAudit();

      // WHEN another filter is applied and its first answer fails
      fixture.componentInstance.applyFilters({ ...EMPTY_AUDIT_FILTERS, resource: 'PAR-99' });
      await failAudit(500);

      // THEN the old rows are not shown under the new filter: it is a first-load failure
      expect(root().querySelector('app-error-state')).not.toBeNull();
      expect(root().querySelector('app-admin-audit-table')).toBeNull();
    });
  });
});

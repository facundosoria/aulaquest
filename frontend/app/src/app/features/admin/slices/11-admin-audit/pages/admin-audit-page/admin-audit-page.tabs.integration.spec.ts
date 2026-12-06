import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { environment } from '../../../../../../../environments/environment';
import { API } from '../../../../../../core/config/api.config';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import {
  Capability,
  PermissionsService,
} from '../../../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { meWithRole } from '../../../../../../testing/me-with-role.testing';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../../../data-access/admin-course-catalog.service';
import { UserLookup, UserLookupService } from '../../../../data-access/user-lookup.service';
import { AUDIT_URL } from '../../data-access/admin-audit.service';
import { AUDIT_REFRESH_MS } from '../../data-access/audit-live-refresh';
import { AdminAuditPageComponent } from './admin-audit-page.component';

const AUDIT_REQUEST_URL = `${environment.apiUrl}${AUDIT_URL}`;

const EMPTY_PARAMETERS_PAGE = { items: [], total: 0, next_offset: null };
const EMPTY_USERS_PAGE = { items: [], total: 0 };

/**
 * The two audit tabs share one page, and the hidden one must not keep asking its service: these
 * specs run the real page, panel, services and HTTP layer with the refresh timer faked, and read
 * every request that leaves. The permission can be revoked live; the course catalog is stubbed
 * because these specs count audit reads, not the picker's catalog request.
 */
describe('AdminAuditPageComponent refreshes only the tab on screen', () => {
  let fixture: ComponentFixture<AdminAuditPageComponent>;
  let httpTesting: HttpTestingController;
  let usersAuditGranted: ReturnType<typeof signal<boolean>>;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function isAuditRequest(candidate: { url: string }): boolean {
    return candidate.url === AUDIT_REQUEST_URL;
  }

  function isUsersRequest(candidate: { url: string }): boolean {
    return candidate.url === API.usersAdminAudit;
  }

  async function settle(): Promise<void> {
    // The users tab's people pickers list the directory when it mounts: a request on its way keeps
    // the app from settling, and these specs only count the audit reads.
    httpTesting
      .match(candidate => candidate.url === API.users)
      .forEach(r => r.flush({ items: [] }));
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
  }

  /** Answers the one open request that matches, once the effects have issued it. */
  async function answer(
    matches: (candidate: { url: string }) => boolean,
    body: object,
  ): Promise<void> {
    TestBed.tick();
    httpTesting.expectOne(matches).flush(body);
    await settle();
  }

  /** Lets the refresh timer run, then issues the reads the effects queued. */
  function wait(ms: number): void {
    vi.advanceTimersByTime(ms);
    TestBed.tick();
    fixture.detectChanges();
  }

  beforeEach(async () => {
    // The timer is created by the page and the panel, so it is faked before they exist.
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    usersAuditGranted = signal(true);
    const lookupStub = {
      users: signal<ReadonlyMap<string, UserLookup>>(new Map()),
      unknown: signal<ReadonlySet<string>>(new Set()),
      failed: signal<ReadonlySet<string>>(new Set()),
      pending: signal(false),
      request: vi.fn(),
    };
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
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: Capability): boolean =>
              capability === 'readUsersAudit'
                ? usersAuditGranted()
                : capability !== 'viewOrganizationEconomy',
          },
        },
      ],
    }).overrideComponent(AdminAuditPageComponent, {
      set: { providers: [{ provide: UserLookupService, useValue: lookupStub }] },
    });
    httpTesting = TestBed.inject(HttpTestingController);
    TestBed.inject(TokenStoreService).setFromMe({
      ...meWithRole('ADMIN'),
      organizationId: 'org-tup',
    });
    fixture = TestBed.createComponent(AdminAuditPageComponent);
    fixture.detectChanges();
    await answer(isAuditRequest, EMPTY_PARAMETERS_PAGE);
  });

  afterEach(() => {
    vi.useRealTimers();
    httpTesting.verify();
  });

  it('parametersTabOnScreen_refreshesItsHistory', () => {
    // GIVEN the parameters tab on screen, the users one never opened

    // WHEN the refresh timer runs
    wait(AUDIT_REFRESH_MS);

    // THEN the parameters history is asked again, and the users one not at all
    httpTesting.expectOne(isAuditRequest).flush(EMPTY_PARAMETERS_PAGE);
    httpTesting.expectNone(isUsersRequest);
  });

  it('usersTabOnScreen_theHiddenParametersTabAsksNothing', async () => {
    // GIVEN the ADMIN moved to the users tab, whose first page was read
    fixture.componentInstance.selectTab('users');
    fixture.detectChanges();
    await answer(isUsersRequest, EMPTY_USERS_PAGE);

    // WHEN the refresh timer runs
    wait(3 * AUDIT_REFRESH_MS);

    // THEN only the users history is asked again: the parameters panel is hidden, not on screen
    httpTesting.expectNone(isAuditRequest);
    httpTesting.expectOne(isUsersRequest).flush(EMPTY_USERS_PAGE);
  });

  it('backOnTheParametersTab_theHiddenUsersPanelAsksNothing', async () => {
    // GIVEN the users tab opened and read, and the ADMIN back on the parameters one
    fixture.componentInstance.selectTab('users');
    fixture.detectChanges();
    await answer(isUsersRequest, EMPTY_USERS_PAGE);
    fixture.componentInstance.selectTab('parameters');
    fixture.detectChanges();

    // WHEN the refresh timer runs
    wait(3 * AUDIT_REFRESH_MS);

    // THEN the users panel stays mounted (it keeps its filters) but asks nothing
    expect(root().querySelector('app-users-audit-panel')).not.toBeNull();
    httpTesting.expectNone(isUsersRequest);
    httpTesting.expectOne(isAuditRequest).flush(EMPTY_PARAMETERS_PAGE);
  });

  it('usersAuditCodeRevokedWithTheUsersTabOpen_dropsThePanelAndShowsTheParametersAgain', async () => {
    // GIVEN the users tab on screen
    fixture.componentInstance.selectTab('users');
    fixture.detectChanges();
    await answer(isUsersRequest, EMPTY_USERS_PAGE);
    expect(root().querySelector('app-users-audit-panel')).not.toBeNull();

    // WHEN the session loses users.audit.read
    usersAuditGranted.set(false);
    fixture.detectChanges();

    // THEN the users panel is gone, with its tab bar
    expect(root().querySelector('app-users-audit-panel')).toBeNull();
    expect(root().querySelector('generic-tabs')).toBeNull();
    // AND the parameters history is visible again, with nothing to say it is a tab panel
    const parameters = root().querySelector<HTMLElement>('#audit-tabs-panel-parameters');
    expect(parameters?.hidden).toBe(false);
    expect(parameters?.getAttribute('role')).toBeNull();
    expect(fixture.componentInstance.activeTab()).toBe('parameters');

    // AND users-service is not asked again (it would answer 403), while the parameters refresh
    wait(3 * AUDIT_REFRESH_MS);
    httpTesting.expectNone(isUsersRequest);
    httpTesting.expectOne(isAuditRequest).flush(EMPTY_PARAMETERS_PAGE);
  });

  it('usersAuditCodeGrantedAgain_startsOnTheParametersTabWithoutAskingTheUsersHistory', async () => {
    // GIVEN the code was lost with the users tab open
    fixture.componentInstance.selectTab('users');
    fixture.detectChanges();
    await answer(isUsersRequest, EMPTY_USERS_PAGE);
    usersAuditGranted.set(false);
    fixture.detectChanges();

    // WHEN it comes back
    usersAuditGranted.set(true);
    fixture.detectChanges();
    TestBed.tick();

    // THEN the ADMIN is on the parameters tab and the users history waits to be wanted
    expect(fixture.componentInstance.activeTab()).toBe('parameters');
    expect(root().querySelector('app-users-audit-panel')).toBeNull();
    httpTesting.expectNone(isUsersRequest);
  });
});

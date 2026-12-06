import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, signal, type Signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By, Title } from '@angular/platform-browser';
import { provideRouter, Router, TitleStrategy } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { NEVER, Observable } from 'rxjs';
import { GenericPagination } from '@2026-p4-fe/ui';

import { expect, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { LocalizedTitleStrategy } from '../../../../core/i18n/localized-title.strategy';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { MiniProfileService } from '../../../../core/services/mini-profile.service';
import { ToastService } from '../../../../core/services/toast.service';
import type {
  CohortCommunity,
  CohortMe,
  CohortPermissions,
  ModerationActionResponse,
  ModerationAuditQuery,
  ReportItem,
  ReportPage,
  ReportPageQuery,
} from '../../data-access/community.models';
import { CommunityCohortLoader } from '../../data-access/community-cohort-loader';
import { CommunityService } from '../../data-access/community.service';
import { CommunityStore } from '../../data-access/community.store';
import { ModerationQueueStore } from '../../data-access/moderation-queue.store';
import { ModerationAuditTableComponent } from '../../ui/moderation-audit-table/moderation-audit-table.component';
import { ModerationPageComponent } from './moderation-page.component';
import { ModeratorsPanelComponent } from './moderators-panel/moderators-panel.component';

/** Stands in for the moderators panel, which has its own spec and store. */
@Component({ selector: 'app-community-moderators-panel', template: '' })
class ModeratorsPanelStubComponent {}

/** Every permission granted; the cases that matter switch the two the tray reads. */
const PERMISSIONS: CohortPermissions = {
  canCreatePosts: true,
  canReply: true,
  canVote: true,
  canEditTagsAndTitles: true,
  canCloseQuestions: true,
  canMarkDuplicates: true,
  canHideContent: true,
  canManageReports: true,
  canValidateOfficially: true,
  canLockPosts: true,
  canFeaturePosts: true,
  canAssignModerators: true,
  canViewAudit: true,
  canCreateForums: true,
};

const me = (overrides: Partial<CohortMe> = {}): CohortMe => ({
  userId: 'user-1',
  cohortId: 'cohort-1',
  cohortRole: 'PROFESSOR',
  isCohortModerator: true,
  isReadOnly: false,
  permissions: PERMISSIONS,
  ...overrides,
});

const community = (overrides: Partial<CohortCommunity> = {}): CohortCommunity => ({
  id: 'community-1',
  cohortId: 'cohort-1',
  courseBaseId: 'course-1',
  name: 'Programación IV',
  status: 'ACTIVE',
  createdAt: '2026-03-01T10:00:00Z',
  archivedAt: null,
  ...overrides,
});

const report = (overrides: Partial<ReportItem> = {}): ReportItem => ({
  id: 'report-1',
  cohortId: 'cohort-1',
  targetType: 'POST',
  targetId: 'post-1',
  reason: 'SPAM',
  description: null,
  status: 'PENDING',
  reporterUserId: 'user-2',
  reporterDisplayName: 'Denunciante 2',
  reporterAvatarUrl: null,
  createdAt: '2026-10-19T14:05:00Z',
  reviewedByUserId: null,
  reviewedByDisplayName: null,
  reviewedAt: null,
  resolutionNotes: null,
  lastModifiedAt: null,
  targetAuthorUserId: 'user-3',
  targetAuthorDisplayName: 'Autor 3',
  targetAuthorAvatarUrl: null,
  targetExcerpt: 'texto reportado',
  targetPostId: 'post-1',
  targetHidden: false,
  ...overrides,
});

/** Stand-in of the members the page and its store read off an `httpResource`. */
interface FakeResource<T> {
  readonly value: Signal<T | undefined>;
  readonly isLoading: Signal<boolean>;
  readonly error: Signal<unknown>;
  hasValue: () => boolean;
  reload: ReturnType<typeof vi.fn>;
  set: (next: T | undefined) => void;
  fail: (next: unknown) => void;
  setLoading: (next: boolean) => void;
}

/**
 * Resource stand-in: the page and its store only read these members. Like the real one,
 * `value()` throws while the resource is in error, so a careless read breaks the render.
 */
function fakeResource<T>(): FakeResource<T> {
  const value = signal<T | undefined>(undefined);
  const isLoading = signal(false);
  const error = signal<unknown>(undefined);
  return {
    value: computed(() => {
      if (error() !== undefined) throw new Error('ResourceValueError: the resource failed');
      return value();
    }),
    isLoading: isLoading.asReadonly(),
    error: error.asReadonly(),
    hasValue: (): boolean => error() === undefined && value() !== undefined,
    reload: vi.fn(),
    set: (next: T | undefined): void => value.set(next),
    fail: (next: unknown): void => error.set(next),
    setLoading: (next: boolean): void => isLoading.set(next),
  };
}

type PageResource = ReturnType<typeof fakeResource<ReportPage>>;

describe('ModerationPageComponent', () => {
  let fixture: ComponentFixture<ModerationPageComponent>;
  let host: HTMLElement;
  let communityStore: CommunityStore;
  const cohortLoader = { retry: vi.fn() };
  let pageResource: PageResource;
  let pageQuery: () => ReportPageQuery | undefined;
  let auditQuery: () => ModerationAuditQuery | undefined;
  let router: Router;
  let resolveReport: ReturnType<typeof vi.fn>;
  let moderate: ReturnType<typeof vi.fn>;
  let originalVisibilityState: PropertyDescriptor | undefined;

  // Only the search debounce runs on a timer; the rest of the page stays on real time.
  beforeEach(() => {
    originalVisibilityState = Object.getOwnPropertyDescriptor(document, 'visibilityState');
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
  });
  afterEach(() => {
    vi.useRealTimers();
    if (originalVisibilityState) {
      Object.defineProperty(document, 'visibilityState', originalVisibilityState);
    } else {
      Reflect.deleteProperty(document, 'visibilityState');
    }
  });

  beforeEach(async () => {
    localStorage.clear();
    pageResource = fakeResource<ReportPage>();
    pageQuery = (): ReportPageQuery | undefined => undefined;
    auditQuery = (): ModerationAuditQuery | undefined => undefined;
    resolveReport = vi.fn();
    moderate = vi.fn();

    await TestBed.configureTestingModule({
      imports: [ModerationPageComponent],
      providers: [
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        provideRouter([]),
        {
          provide: CommunityService,
          useValue: {
            reportPage: vi.fn((source: () => ReportPageQuery | undefined) => {
              pageQuery = source;
              return pageResource;
            }),
            moderationAuditPage: vi.fn(
              (source: () => ModerationAuditQuery | undefined): FakeResource<ReportPage> => {
                auditQuery = source;
                return fakeResource<ReportPage>();
              },
            ),
            resolveReport,
            moderate,
          },
        },
        { provide: CommunityCohortLoader, useValue: cohortLoader },
        {
          provide: MiniProfileService,
          useValue: {
            get: (): Observable<never> => NEVER,
          },
        },
      ],
    })
      .overrideComponent(ModerationPageComponent, {
        remove: { imports: [ModeratorsPanelComponent] },
        add: { imports: [ModeratorsPanelStubComponent] },
      })
      .compileComponents();

    // The community access guard fills this store before the route activates; the page
    // starts while it is still resolving the caller view of the cohort.
    communityStore = TestBed.inject(CommunityStore);
    communityStore.setCohortId('cohort-1');
    communityStore.setLoading(true);

    fixture = TestBed.createComponent(ModerationPageComponent);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
    router = TestBed.inject(Router);
  });

  /** The screen waits for the permissions before it shows anything else. */
  function grant(overrides: Partial<CohortMe> = {}): void {
    communityStore.setMe(me(overrides));
    communityStore.setLoading(false);
    fixture.detectChanges();
  }

  function tabSelector(id: string): HTMLButtonElement {
    const tab = host.querySelector<HTMLButtonElement>(`[data-tab-id="${id}"]`);
    if (!tab) throw new Error(`Tab "${id}" not rendered`);
    return tab;
  }

  function statusSelect(): HTMLSelectElement {
    const select = host.querySelector<HTMLSelectElement>('generic-select.moderation-status select');
    if (!select) throw new Error('Status select not rendered');
    return select;
  }

  /** Picks a report status in the select, as the moderator would. */
  function pickStatus(status: string): void {
    const select = statusSelect();
    select.value = status;
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  function callout(tone: string): HTMLElement | null {
    return host.querySelector(`generic-callout[tone="${tone}"]`);
  }

  function setVisibility(state: 'hidden' | 'visible'): void {
    Object.defineProperty(document, 'visibilityState', { configurable: true, value: state });
    document.dispatchEvent(new Event('visibilitychange'));
  }

  it('ends the breadcrumb with Comunidad then Moderación, and goes back to the community', () => {
    const bind = vi.spyOn(TestBed.inject(BreadcrumbService), 'bindPageCrumbs');
    TestBed.createComponent(ModerationPageComponent);

    const [crumbs, placement] = bind.mock.calls.at(-1)!;
    expect(placement).toBeUndefined();
    expect(crumbs()).toEqual([
      { label: 'Comunidad', path: '/courses/cohort-1/community' },
      { label: 'Moderación' },
    ]);
    // The page header draws it from the parent crumb: «‹ Comunidad», read as «Volver a Comunidad».
    fixture.detectChanges();
    const back = host.querySelector<HTMLAnchorElement>('app-page app-back-link a');
    expect(back?.textContent?.trim()).toBe('Comunidad');
    expect(back?.getAttribute('href')).toBe('/courses/cohort-1/community');
  });

  it('titles the screen with an h2: the course header owns the only h1', () => {
    fixture.detectChanges();

    expect(host.querySelectorAll('h1, [aria-level="1"]')).toHaveLength(0);
    expect(host.querySelector('app-page [aria-level="2"]')?.textContent?.trim()).toBe('Moderación');
  });

  it('leaves the course crumb to the course layout', () => {
    const bind = vi.spyOn(BreadcrumbService.prototype, 'bindPageCrumbs');
    TestBed.createComponent(ModerationPageComponent);
    const placements = bind.mock.calls.map(([, placement]) => placement);
    bind.mockRestore();

    // The course layout already puts the course in front of the trail.
    expect(placements).not.toContain('before');
  });

  it('keeps the status, page and search of the reports in the link to the thread', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 50 });
    fixture.detectChanges();
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    pickStatus('RESOLVED');
    search('spam');
    // The pager moves to the third page (zero-based 2), as the moderator would.
    pageResource.set({ items: [report()], page: 0, size: 10, total: 50 });
    fixture.detectChanges();
    Array.from(host.querySelectorAll<HTMLButtonElement>('generic-pagination button'))
      .find(button => button.textContent?.trim() === '3')
      ?.click();
    fixture.detectChanges();

    host
      .querySelector<HTMLButtonElement>('app-community-moderation-table generic-dropdown button')
      ?.click();
    fixture.detectChanges();
    Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]'))
      .find(item => item.textContent?.trim() === 'Ver hilo')
      ?.click();

    expect(navigate).toHaveBeenCalledWith(
      '/courses/cohort-1/community/posts/post-1?from=moderation&status=RESOLVED&page=2&search=spam',
    );
  });

  it('waits for the permissions with a skeleton instead of guessing', () => {
    expect(host.querySelector('generic-skeleton')).not.toBeNull();
    expect(host.querySelector('generic-callout')).toBeNull();
  });

  it('marks the tray as busy while a page is on the wire', () => {
    grant();
    pageResource.setLoading(true);
    fixture.detectChanges();

    expect(host.querySelector('.moderation-list')?.getAttribute('aria-busy')).toBe('true');
  });

  it('tells a reader without the permission why, without firing the report list', () => {
    grant({ permissions: { ...PERMISSIONS, canManageReports: false } });

    expect(callout('danger')?.textContent).toContain('No tenés permisos para moderar este curso');
    expect(host.querySelector('app-community-moderation-table')).toBeNull();
    expect(pageQuery()).toBeUndefined();
  });

  it('tells a failed permission load apart from a denial, and offers to retry', () => {
    communityStore.setLoading(false);
    communityStore.setError('community.errorState');
    fixture.detectChanges();

    const text = callout('danger')?.textContent ?? '';
    expect(text).toContain('No pudimos cargar tus permisos en este curso');
    expect(text).not.toContain('No tenés permisos para moderar este curso');
    expect(
      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-callout button')).some(
        button => button.textContent?.trim() === 'Reintentar',
      ),
    ).toBe(true);
    expect(pageQuery()).toBeUndefined();
  });

  it('reloads the report queue once on return to the visible tab, never while hidden', () => {
    grant();

    setVisibility('hidden');
    expect(pageResource.reload).not.toHaveBeenCalled();

    setVisibility('visible');
    expect(pageResource.reload).toHaveBeenCalledTimes(1);

    // A duplicate visible event does not cause another request.
    setVisibility('visible');
    expect(pageResource.reload).toHaveBeenCalledTimes(1);
  });

  it('does not reload the report queue when the moderator cannot manage reports', () => {
    grant({ permissions: { ...PERMISSIONS, canManageReports: false } });

    setVisibility('hidden');
    setVisibility('visible');

    expect(pageResource.reload).not.toHaveBeenCalled();
    expect(pageQuery()).toBeUndefined();
  });

  it('retries the permissions without reloading the document', () => {
    communityStore.setLoading(false);
    communityStore.setError('community.errorState');
    fixture.detectChanges();

    Array.from(host.querySelectorAll<HTMLButtonElement>('generic-callout button'))
      .find(button => button.textContent?.trim() === 'Reintentar')
      ?.click();

    expect(cohortLoader.retry).toHaveBeenCalledWith('cohort-1', null);
  });

  it('has no button to manage moderators in the header: they are a tab of the screen', () => {
    grant();

    expect(host.querySelector('app-page .actions a, app-page .actions button')).toBeNull();
  });

  it('opens the moderators panel in the Moderadores tab, and keeps the tab in the URL', () => {
    grant();
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    tabSelector('MODERATORS').click();
    fixture.detectChanges();

    expect(tabSelector('MODERATORS').getAttribute('aria-selected')).toBe('true');
    expect(host.querySelector('app-community-moderators-panel')).not.toBeNull();
    expect(host.querySelector('app-community-moderation-table')).toBeNull();
    const [, extras] = navigate.mock.calls[navigate.mock.calls.length - 1];
    expect(extras?.replaceUrl).toBe(true);
    expect(extras?.queryParams).toEqual(expect.objectContaining({ tab: 'moderadores' }));
  });

  describe('address', () => {
    /** Query params of the last time the screen wrote its place into the address. */
    function lastAddress(navigate: { mock: { calls: unknown[][] } }): Record<string, unknown> {
      const call = navigate.mock.calls[navigate.mock.calls.length - 1];
      return (call[1] as { queryParams: Record<string, unknown> }).queryParams;
    }

    it('writes the status, page and search of the reports, so the browser back returns to them', () => {
      grant();
      pageResource.set({ items: [report()], page: 0, size: 10, total: 30 });
      fixture.detectChanges();
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      pickStatus('RESOLVED');
      search('spam');
      fixture.detectChanges();

      expect(lastAddress(navigate)).toEqual(
        expect.objectContaining({ status: 'RESOLVED', search: 'spam', tab: null }),
      );
    });

    it('clears what belongs to another tab when the moderator changes tab', () => {
      grant();
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      pickStatus('RESOLVED');
      search('spam');

      tabSelector('AUDIT').click();
      fixture.detectChanges();

      expect(lastAddress(navigate)).toEqual(
        expect.objectContaining({ tab: 'auditoria', status: null, search: null }),
      );
    });

    it('does not navigate when the address already says it, nor while another navigation runs', () => {
      grant();
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      fixture.detectChanges();
      expect(navigate).not.toHaveBeenCalled();

      vi.spyOn(router, 'getCurrentNavigation').mockReturnValue({} as never);
      pickStatus('RESOLVED');

      expect(navigate).not.toHaveBeenCalled();
    });

    it('waits for the permissions, so a ?tab= in the link is not overwritten', () => {
      communityStore.setLoading(true);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      fixture.detectChanges();

      expect(navigate).not.toHaveBeenCalled();
    });
  });

  it('opens the tab a link names in ?tab=, as the old moderators route does', async () => {
    await router.navigateByUrl('/?tab=moderadores');
    const linked = TestBed.createComponent(ModerationPageComponent);
    communityStore.setMe(me());
    communityStore.setLoading(false);
    linked.detectChanges();

    const element = linked.nativeElement as HTMLElement;
    expect(element.querySelector('[data-tab-id="MODERATORS"]')?.getAttribute('aria-selected')).toBe(
      'true',
    );
    expect(element.querySelector('app-community-moderators-panel')).not.toBeNull();
  });

  it('falls back to the reports when ?tab= names a tab the caller cannot open', async () => {
    await router.navigateByUrl('/?tab=moderadores');
    const linked = TestBed.createComponent(ModerationPageComponent);
    communityStore.setMe(me({ permissions: { ...PERMISSIONS, canAssignModerators: false } }));
    communityStore.setLoading(false);
    linked.detectChanges();

    const element = linked.nativeElement as HTMLElement;
    expect(element.querySelector('[data-tab-id="REPORTS"]')?.getAttribute('aria-selected')).toBe(
      'true',
    );
    expect(element.querySelector('app-community-moderators-panel')).toBeNull();
  });

  it('leaves the Moderadores tab out for who cannot assign moderators', () => {
    grant({ permissions: { ...PERMISSIONS, canAssignModerators: false } });

    expect(host.querySelector('[data-tab-id="MODERATORS"]')).toBeNull();
    expect(host.querySelector('app-community-moderators-panel')).toBeNull();
  });

  it('names the community of the cohort in the subtitle', () => {
    grant();
    communityStore.setCommunity(community());
    fixture.detectChanges();

    expect(host.querySelector('generic-subtitle')?.textContent).toContain('Programación IV');
  });

  it('wraps the tray in the tabpanel of the active tab, linked both ways', () => {
    grant();

    const panel = host.querySelector<HTMLElement>('[role="tabpanel"]');
    const tab = tabSelector('REPORTS');

    expect(panel).not.toBeNull();
    expect(tab.getAttribute('aria-controls')).toBe(panel?.id ?? null);
    expect(panel?.getAttribute('aria-labelledby')).toBe(tab.id);
  });

  it('keeps the pager unwrapped so it takes the full width', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 24 });
    fixture.detectChanges();

    const pager = host.querySelector('generic-pagination');
    expect(pager).not.toBeNull();
    expect(pager?.parentElement?.classList.contains('moderation-pagination')).toBe(false);
  });

  it('offers Reportes, Auditoría and Moderadores, and opens on the reports', () => {
    grant();

    const tabs = [...host.querySelectorAll('[data-tab-id]')].map(tab => tab.textContent?.trim());
    expect(tabs).toEqual(['Reportes', 'Auditoría', 'Moderadores']);
    expect(tabSelector('REPORTS').getAttribute('aria-selected')).toBe('true');
  });

  it('offers the three statuses in a select and asks for the pending one', () => {
    grant();

    const options = [...statusSelect().options].map(option => [option.value, option.text.trim()]);
    expect(options).toEqual([
      ['PENDING', 'Pendientes'],
      ['RESOLVED', 'Resueltos'],
      ['DISMISSED', 'Rechazados'],
    ]);
    expect(statusSelect().value).toBe('PENDING');
    expect(pageQuery()?.status).toBe('PENDING');
  });

  it('lists another status when the moderator picks it in the select', () => {
    grant();

    pickStatus('RESOLVED');

    expect(statusSelect().value).toBe('RESOLVED');
    expect(pageQuery()?.status).toBe('RESOLVED');
  });

  it('keeps the status picked in the select after visiting the audit', () => {
    grant();
    pickStatus('DISMISSED');

    tabSelector('AUDIT').click();
    fixture.detectChanges();
    tabSelector('REPORTS').click();
    fixture.detectChanges();

    expect(statusSelect().value).toBe('DISMISSED');
    expect(pageQuery()?.status).toBe('DISMISSED');
  });

  it('offers the audit tab when the user has canViewAudit', () => {
    grant({ permissions: { ...PERMISSIONS, canViewAudit: true } });

    expect(tabSelector('AUDIT')).not.toBeNull();
  });

  it('shows the reports without a tab row when there is no other tab', () => {
    grant({ permissions: { ...PERMISSIONS, canViewAudit: false, canAssignModerators: false } });

    expect(host.querySelector('generic-tabs')).toBeNull();
    expect(host.querySelector('[role="tabpanel"]')).toBeNull();
    expect(statusSelect()).not.toBeNull();
    expect(host.querySelector('app-community-moderation-table')).not.toBeNull();
  });

  it('switches to the audit tab and renders the audit table component', () => {
    grant();

    tabSelector('AUDIT').click();
    fixture.detectChanges();

    expect(tabSelector('AUDIT').getAttribute('aria-selected')).toBe('true');
    expect(host.querySelector('app-community-moderation-audit-table')).not.toBeNull();
    expect(host.querySelector('app-community-moderation-table')).toBeNull();
  });

  it('shows the reports of the current page', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    expect(host.querySelector('app-community-moderation-table')?.textContent).toContain(
      'texto reportado',
    );
  });

  it('keeps the pager with a single page, so the total of reports is in sight', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    expect(host.querySelector('generic-pagination')).not.toBeNull();
  });

  it('leaves the pager out when there are no reports', () => {
    grant();
    pageResource.set({ items: [], page: 0, size: 10, total: 0 });
    fixture.detectChanges();

    expect(host.querySelector('generic-pagination')).toBeNull();
  });

  it('opens each tab with a short intro and its help, the same way in all of them', () => {
    grant();
    expect(host.querySelector('app-community-moderation-intro app-help-hint')).not.toBeNull();

    tabSelector('AUDIT').click();
    fixture.detectChanges();
    expect(host.querySelector('app-community-moderation-intro app-help-hint')).not.toBeNull();
  });

  it('offers the pager once the tray spills over one page', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 24 });
    fixture.detectChanges();

    expect(host.querySelector('generic-pagination')).not.toBeNull();
  });

  it('asks for the first page with the size the moderator picks in the pager', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 20, total: 45 });
    fixture.detectChanges();
    Array.from(host.querySelectorAll<HTMLButtonElement>('generic-pagination button'))
      .find(button => button.getAttribute('aria-label') === 'Página siguiente')
      ?.click();
    fixture.detectChanges();
    const pager = fixture.debugElement.query(By.directive(GenericPagination))
      .componentInstance as GenericPagination;
    const store = fixture.debugElement.injector.get(ModerationQueueStore);
    const selectPage = vi.spyOn(store, 'selectPage');
    const setPageSize = vi.spyOn(store, 'setPageSize');

    // The page-size picker is a generic-select since kit 0.19: the picked option goes through
    // the pager's own pickPageSize, which resets the page and then applies the size.
    expect(pager.sizeOptions().map(option => option.value)).toEqual(['20', '50', 'custom']);
    expect(pager.pageSize()).toBe(20);
    pager.pickPageSize('50');
    fixture.detectChanges();

    expect(selectPage).toHaveBeenCalledTimes(1);
    expect(selectPage).toHaveBeenCalledWith(0);
    expect(setPageSize).toHaveBeenCalledTimes(1);
    expect(setPageSize).toHaveBeenCalledWith(50);
    expect(selectPage.mock.invocationCallOrder[0]).toBeLessThan(
      setPageSize.mock.invocationCallOrder[0],
    );
    expect(pageQuery()?.page).toBe(0);
    expect(pageQuery()?.size).toBe(50);
  });

  it('warns that an archived community takes no decisions, and drops the actions', () => {
    grant({ isReadOnly: true });
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    expect(callout('warning')?.textContent).toContain('La comunidad está archivada');
    const table = host.querySelector('app-community-moderation-table');
    table?.querySelector<HTMLButtonElement>('generic-dropdown button')?.click();
    fixture.detectChanges();

    expect(
      Array.from(document.querySelectorAll('.tpi-action-dropdown-item')).map(el =>
        el.textContent?.trim(),
      ),
    ).toEqual(['Ver hilo']);
  });

  it('keeps rendering, with the error callout, when a page that was on screen fails', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 24 });
    fixture.detectChanges();

    pageResource.fail(new HttpErrorResponse({ status: 503 }));
    fixture.detectChanges();

    expect(callout('danger')?.textContent).toContain('Reintentar');
    expect(host.querySelector('app-community-moderation-table')?.textContent).not.toContain(
      'texto reportado',
    );
    expect(host.querySelector('generic-pagination')).toBeNull();
  });

  it('explains a failed list and offers to try again', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    pageResource.fail(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();

    expect(callout('danger')?.textContent).toContain(
      'El servidor tuvo un problema al leer los reportes',
    );

    const retry = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-callout button'),
    ).find(candidate => candidate.textContent?.trim() === 'Reintentar');
    retry?.click();

    expect(pageResource.reload).toHaveBeenCalled();
  });

  it('runs a hide decision with the reason the moderator wrote, and applies it to the tray', () => {
    const moderated: ModerationActionResponse = {
      targetType: 'POST',
      targetId: 'post-1',
      action: 'HIDE',
      hidden: true,
      reportId: 'report-1',
      reportStatus: 'RESOLVED',
    };
    moderate.mockReturnValue({
      subscribe: (observer: { next: (value: ModerationActionResponse) => void }) =>
        observer.next(moderated),
    });
    const applyDecision = vi
      .spyOn(fixture.debugElement.injector.get(ModerationQueueStore), 'applyDecision')
      .mockImplementation(() => undefined);
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    host
      .querySelector<HTMLButtonElement>('app-community-moderation-table generic-dropdown button')
      ?.click();
    fixture.detectChanges();
    Array.from(document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item'))
      .find(item => item.textContent?.trim() === 'Ocultar')
      ?.click();
    fixture.detectChanges();

    const textarea = host.querySelector<HTMLTextAreaElement>(
      'app-community-moderation-decision-modal generic-textarea textarea',
    );
    if (!textarea) throw new Error('Reason textarea not rendered');
    textarea.value = 'insultos';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    Array.from(
      host.querySelectorAll<HTMLButtonElement>('app-community-moderation-decision-modal button'),
    )
      .find(button => button.textContent?.trim() === 'Ocultar contenido')
      ?.click();

    expect(moderate).toHaveBeenCalledWith('POST', 'post-1', {
      action: 'HIDE',
      reason: 'insultos',
      reportId: 'report-1',
    });
    expect(applyDecision).toHaveBeenCalledWith(report(), 'RESOLVED', true);
    expect(
      TestBed.inject(ToastService)
        .toasts()
        .some(toast => toast.message.includes('Contenido oculto')),
    ).toBe(true);
  });

  it('sends one request when the confirm button is clicked twice before the answer', () => {
    moderate.mockReturnValue({ subscribe: () => undefined });
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    host
      .querySelector<HTMLButtonElement>('app-community-moderation-table generic-dropdown button')
      ?.click();
    fixture.detectChanges();
    Array.from(document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item'))
      .find(item => item.textContent?.trim() === 'Ocultar')
      ?.click();
    fixture.detectChanges();
    const textarea = host.querySelector<HTMLTextAreaElement>(
      'app-community-moderation-decision-modal generic-textarea textarea',
    );
    if (!textarea) throw new Error('Reason textarea not rendered');
    textarea.value = 'insultos';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    const confirm = Array.from(
      host.querySelectorAll<HTMLButtonElement>('app-community-moderation-decision-modal button'),
    ).find(button => button.textContent?.trim() === 'Ocultar contenido');
    confirm?.click();
    confirm?.click();

    expect(moderate).toHaveBeenCalledTimes(1);
  });

  it('closes a report as dismissed through the resolution endpoint, not the moderation one', () => {
    const dismissed = report({ status: 'DISMISSED', targetHidden: false });
    resolveReport.mockReturnValue({
      subscribe: (observer: { next: (value: ReportItem) => void }) => observer.next(dismissed),
    });
    const applyDecision = vi
      .spyOn(fixture.debugElement.injector.get(ModerationQueueStore), 'applyDecision')
      .mockImplementation(() => undefined);
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    host
      .querySelector<HTMLButtonElement>('app-community-moderation-table generic-dropdown button')
      ?.click();
    fixture.detectChanges();
    Array.from(document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item'))
      .find(item => item.textContent?.trim() === 'Rechazar')
      ?.click();
    fixture.detectChanges();

    const textarea = host.querySelector<HTMLTextAreaElement>(
      'app-community-moderation-decision-modal generic-textarea textarea',
    );
    if (!textarea) throw new Error('Reason textarea not rendered');
    textarea.value = 'no incumple';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    Array.from(
      host.querySelectorAll<HTMLButtonElement>('app-community-moderation-decision-modal button'),
    )
      .find(button => button.textContent?.trim() === 'Rechazar reporte')
      ?.click();

    expect(resolveReport).toHaveBeenCalledWith('report-1', {
      status: 'DISMISSED',
      resolutionNotes: 'no incumple',
    });
    expect(moderate).not.toHaveBeenCalled();
    expect(applyDecision).toHaveBeenCalledWith(report(), 'DISMISSED', false);
  });

  it('sends the moderator to the thread of the reported question', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    host
      .querySelector<HTMLButtonElement>('app-community-moderation-table generic-dropdown button')
      ?.click();
    fixture.detectChanges();
    Array.from(document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item'))
      .find(item => item.textContent?.trim() === 'Ver hilo')
      ?.click();

    // The thread gets where the moderator was, for its «Volver a moderación».
    expect(navigate).toHaveBeenCalledWith(
      '/courses/cohort-1/community/posts/post-1?from=moderation',
    );
  });

  describe('«Ver hilo» of an answer or a comment', () => {
    /** Opens the row menu of the only report and picks «Ver hilo»; returns where it navigated. */
    function viewThreadOf(item: ReportItem): unknown {
      grant();
      pageResource.set({ items: [item], page: 0, size: 10, total: 1 });
      fixture.detectChanges();
      const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

      host
        .querySelector<HTMLButtonElement>('app-community-moderation-table generic-dropdown button')
        ?.click();
      fixture.detectChanges();
      Array.from(document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item'))
        .find(entry => entry.textContent?.trim() === 'Ver hilo')
        ?.click();
      return navigate.mock.calls[0]?.[0];
    }

    it('opens the thread of the question at the reported answer', () => {
      const target = viewThreadOf(
        report({ targetType: 'ANSWER', targetId: 'answer-9', targetPostId: 'post-7' }),
      );

      expect(target).toBe(
        '/courses/cohort-1/community/posts/post-7?from=moderation#answer-answer-9',
      );
    });

    it('opens the thread of the question at the reported comment', () => {
      const target = viewThreadOf(
        report({ targetType: 'COMMENT', targetId: 'comment-3', targetPostId: 'post-7' }),
      );

      expect(target).toBe(
        '/courses/cohort-1/community/posts/post-7?from=moderation#comment-comment-3',
      );
    });

    it('falls back to the feed when the question of the content is gone', () => {
      const target = viewThreadOf(
        report({ targetType: 'COMMENT', targetId: 'comment-3', targetPostId: null }),
      );

      expect(target).toBe('/courses/cohort-1/community');
    });
  });

  it('filters by status through the paginated list of the backend, never in memory', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    pickStatus('DISMISSED');

    expect(pageQuery()).toEqual({
      cohortId: 'cohort-1',
      status: 'DISMISSED',
      page: 0,
      size: 20,
    });
  });

  /** Types into the search field without waiting: the term is still inside the debounce. */
  function type(text: string): void {
    const input = host.querySelector<HTMLInputElement>('generic-search-field input');
    if (!input) throw new Error('Search field not rendered');
    input.value = text;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  /** Types into the search field the way a moderator does, and waits out the debounce. */
  function search(text: string): void {
    type(text);
    vi.advanceTimersByTime(ModerationPageComponent.SEARCH_DEBOUNCE_MS);
    fixture.detectChanges();
  }

  /** Presses Enter inside the search field with the current text. */
  function submit(): void {
    const input = host.querySelector<HTMLInputElement>('generic-search-field input');
    if (!input) throw new Error('Search field not rendered');
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    fixture.detectChanges();
  }

  it('starts searching from the second character, across the fields the backend holds', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    search('d');
    expect(pageQuery()?.search).toBeUndefined();
    expect(host.querySelector('.moderation-search-feedback')?.textContent?.trim()).toBe('');

    search('du');
    expect(pageQuery()?.search).toBe('du');

    search('duplicado');
    expect(pageQuery()?.search).toBe('duplicado');
    expect(host.querySelector('.moderation-search-feedback')?.textContent).toContain(
      'Reportes encontrados: 1',
    );
  });

  it('announces the search only to screen readers, never as text under the field', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    search('duplicado');

    const feedback = host.querySelector('.moderation-search-feedback');
    expect(feedback?.getAttribute('role')).toBe('status');
    expect(feedback?.classList.contains('tpi-sr-only')).toBe(true);
  });

  it('searches a short term when the moderator presses Enter', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    search('o');
    expect(pageQuery()?.search).toBeUndefined();

    submit();
    expect(pageQuery()?.search).toBe('o');
    expect(host.querySelector('.moderation-search-feedback')?.textContent).toContain(
      'Reportes encontrados: 1',
    );
  });

  it('goes back to the automatic rule when the moderator types after pressing Enter', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    search('o');
    submit();
    expect(pageQuery()?.search).toBe('o');

    search('x');
    expect(pageQuery()?.search).toBeUndefined();

    search('xy');
    expect(pageQuery()?.search).toBe('xy');
  });

  it('forgets a short term confirmed with Enter once the field is typed again', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    search('a');
    submit();
    expect(pageQuery()?.search).toBe('a');

    search('');
    search('a');

    expect(pageQuery()?.search).toBeUndefined();
  });

  it('waits for the moderator to stop typing before it searches', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    type('dup');
    type('dupl');
    expect(pageQuery()?.search).toBeUndefined();
    expect(host.querySelector('.moderation-search-feedback')?.textContent).toContain('Buscando');

    vi.advanceTimersByTime(ModerationPageComponent.SEARCH_DEBOUNCE_MS - 1);
    fixture.detectChanges();
    expect(pageQuery()?.search).toBeUndefined();

    vi.advanceTimersByTime(1);
    fixture.detectChanges();
    expect(pageQuery()?.search).toBe('dupl');
  });

  it('searches at once on Enter, without waiting for the debounce', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 1 });
    fixture.detectChanges();

    type('spam');
    submit();

    expect(pageQuery()?.search).toBe('spam');
  });

  it('returns to the first page when the term changes, never keeping the old offset', () => {
    grant();
    pageResource.set({ items: [report()], page: 0, size: 10, total: 24 });
    fixture.detectChanges();

    const next = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-pagination button'),
    ).find(button => button.getAttribute('aria-label') === 'Página siguiente');
    next?.click();
    fixture.detectChanges();
    expect(pageQuery()?.page).toBe(1);

    search('punteros');

    expect(pageQuery()?.page).toBe(0);
    expect(pageQuery()?.search).toBe('punteros');
  });

  it('tells the filtered-out state from an empty tab, and offers to clear the search', () => {
    grant();
    pageResource.set({ items: [], page: 0, size: 10, total: 0 });
    fixture.detectChanges();

    search('inexistente');

    expect(host.querySelector('generic-empty-state')?.textContent).toContain('«inexistente»');
    expect(host.querySelector('app-community-moderation-table')).toBeNull();

    const clear = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-empty-state button'),
    ).find(button => button.textContent?.trim() === 'Limpiar búsqueda');
    clear?.click();
    fixture.detectChanges();

    expect(pageQuery()?.search).toBeUndefined();
    expect(host.querySelector('app-community-moderation-table')).not.toBeNull();
  });

  it('keeps the status empty state when nothing is filtered', () => {
    grant();
    pageResource.set({ items: [], page: 0, size: 10, total: 0 });
    fixture.detectChanges();

    expect(host.querySelector('.moderation-panel > generic-empty-state')).toBeNull();
    expect(host.querySelector('app-community-moderation-table')).not.toBeNull();
  });

  describe('audit search', () => {
    function openAudit(): void {
      grant();
      tabSelector('AUDIT').click();
      fixture.detectChanges();
    }

    it('searches the audit from the second character, once the moderator stops typing', () => {
      openAudit();

      search('o');
      expect(auditQuery()?.search).toBeUndefined();

      type('ocu');
      expect(auditQuery()?.search).toBeUndefined();
      vi.advanceTimersByTime(ModerationPageComponent.SEARCH_DEBOUNCE_MS);
      fixture.detectChanges();

      expect(auditQuery()?.search).toBe('ocu');
      expect(auditQuery()?.page).toBe(0);
    });

    it('searches a one-letter term at once when the moderator presses Enter', () => {
      openAudit();

      type('s');
      submit();

      expect(auditQuery()?.search).toBe('s');
    });

    it('drops the search at once with the × of the field, without waiting', () => {
      openAudit();
      search('sofia');

      host.querySelector<HTMLButtonElement>('generic-search-field button')?.click();
      fixture.detectChanges();

      expect(auditQuery()?.search).toBeUndefined();
      expect(host.querySelector<HTMLInputElement>('generic-search-field input')?.value).toBe('');
    });

    it('offers no reset button above the table, only in the empty state', () => {
      openAudit();
      search('sofia');

      const buttons = Array.from(
        host.querySelectorAll<HTMLButtonElement>('app-community-moderation-filters button'),
      ).map(button => button.getAttribute('aria-label') ?? button.textContent?.trim());
      expect(buttons).toEqual(['Limpiar búsqueda']);
    });

    it('lays out both tabs the same way: the search field first, then the selects', () => {
      grant();
      const reportsBar = host.querySelector('app-community-moderation-filters .filters');
      expect(reportsBar?.firstElementChild?.tagName).toBe('GENERIC-SEARCH-FIELD');

      tabSelector('AUDIT').click();
      fixture.detectChanges();
      const auditBar = host.querySelector('app-community-moderation-filters .filters');
      expect(auditBar?.firstElementChild?.tagName).toBe('GENERIC-SEARCH-FIELD');
      expect(auditBar?.querySelector('generic-select')).not.toBeNull();
    });

    it('keeps the search of each tab apart', () => {
      grant();
      search('spam');

      tabSelector('AUDIT').click();
      fixture.detectChanges();

      expect(host.querySelector<HTMLInputElement>('generic-search-field input')?.value).toBe('');
      expect(auditQuery()?.search).toBeUndefined();
      expect(pageQuery()?.search).toBe('spam');
    });
  });

  describe('audit pager', () => {
    function auditTable(): ModerationAuditTableComponent {
      grant();
      tabSelector('AUDIT').click();
      fixture.detectChanges();
      return fixture.debugElement.query(By.directive(ModerationAuditTableComponent))
        .componentInstance as ModerationAuditTableComponent;
    }

    it('asks for the first page of the audit with the size the moderator picks', () => {
      const table = auditTable();
      table.pageChange.emit(2);
      fixture.detectChanges();

      table.pageSizeChange.emit(50);
      fixture.detectChanges();

      expect(auditQuery()?.page).toBe(0);
      expect(auditQuery()?.size).toBe(50);
    });

    it('still asks for the audit page the moderator moves to', () => {
      const table = auditTable();

      table.pageChange.emit(2);
      fixture.detectChanges();

      expect(auditQuery()?.page).toBe(2);
      expect(auditQuery()?.size).toBe(20);
    });
  });
});

describe('ModerationPageComponent tab title', () => {
  const TITLE = 'Moderación · Comunidad';

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        { provide: TitleStrategy, useExisting: LocalizedTitleStrategy },
        // Like the real tree: the parent route has a title and the moderation route has none.
        provideRouter([
          {
            path: 'courses',
            title: 'Mis cursos',
            children: [{ path: 'moderation', component: ModerationPageComponent }],
          },
        ]),
        {
          provide: CommunityService,
          useValue: {
            reportPage: (): PageResource => fakeResource<ReportPage>(),
            moderationAuditPage: (): FakeResource<ReportPage> => fakeResource<ReportPage>(),
          },
        },
        { provide: CommunityCohortLoader, useValue: { retry: vi.fn() } },
        { provide: MiniProfileService, useValue: { get: (): Observable<never> => NEVER } },
      ],
    })
      .overrideComponent(ModerationPageComponent, {
        remove: { imports: [ModeratorsPanelComponent] },
        add: { imports: [ModeratorsPanelStubComponent] },
      })
      .compileComponents();
    TestBed.inject(CommunityStore).setCohortId('cohort-1');
  });

  it('keeps the page title when a query param changes without leaving the page', async () => {
    const harness = await RouterTestingHarness.create('/courses/moderation');
    const title = TestBed.inject(Title);
    expect(title.getTitle()).toBe(TITLE);

    await TestBed.inject(Router).navigate([], { queryParams: { status: 'DISMISSED' } });
    harness.detectChanges();

    expect(title.getTitle()).toBe(TITLE);
  });
});

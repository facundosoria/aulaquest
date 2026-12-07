import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Provider, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';

import { expect, vi } from 'vitest';

import { GenericPagination } from '@2026-p4-fe/ui';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../../core/format';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Role } from '../../../../core/models/auth.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ToastService } from '../../../../core/services/toast.service';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import { memoryStorage } from '../../../../testing/memory-storage.testing';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { GoalSummary } from '../../data-access/course-goals-manage.models';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import { ManageEditorDrawerComponent } from '../../ui/manage-editor-drawer/manage-editor-drawer.component';
import { GoalCardComponent } from '../../ui/goal-card/goal-card.component';
import { CourseGoalsManagePageComponent } from './course-goals-manage-page.component';

const GOALS_BASE_URL = '/api/market/courses/C1/goals';
const VIEW_KEY = 'tpi.view.marketplace';

/** Separates the visible page from the size=1 facet total queries. */
function isGoalsPageRequest(request: HttpRequest<unknown>): boolean {
  return request.url === GOALS_BASE_URL && request.params.get('size') !== '1';
}

describe('CourseGoalsManagePageComponent', () => {
  let fixture: ComponentFixture<CourseGoalsManagePageComponent>;
  let http: HttpTestingController;
  const courseClosed = signal(false);
  const readOnlyProfessor = signal(false);
  const courseName = signal<string | null>('Programación IV');
  const contextResolved = signal(true);
  const contextFailed = signal(false);
  const retryCourse = vi.fn();

  beforeEach(() => {
    vi.stubGlobal('localStorage', memoryStorage());
    courseClosed.set(false);
    readOnlyProfessor.set(false);
    courseName.set('Programación IV');
    contextResolved.set(true);
    contextFailed.set(false);
    retryCourse.mockClear();
    localStorage.removeItem(VIEW_KEY);
  });

  function element(): HTMLElement {
    return elementOf(fixture);
  }

  function text(): string {
    return textOf(fixture);
  }

  async function renderAs(role: Role, i18n: Provider = provideSpanishI18n()): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [CourseGoalsManagePageComponent],
      providers: [
        provideRouter([]),
        i18n,
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideHttpClient(),
        provideHttpClientTesting(),
        courseMarketContextDouble(courseClosed, {
          name: courseName,
          readOnly: readOnlyProfessor,
          resolved: contextResolved,
          failed: contextFailed,
          retry: retryCourse,
        }),
      ],
    }).compileComponents();

    TestBed.inject(TokenStoreService).setFromMe(meWithRole(role));
    http = TestBed.inject(HttpTestingController);

    fixture = TestBed.createComponent(CourseGoalsManagePageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.detectChanges();
  }

  afterEach(() => {
    try {
      http.verify();
    } finally {
      TestBed.resetTestingModule();
      vi.unstubAllGlobals();
    }
  });

  function answerBenefitCounts(): void {
    const requests = http.match(
      request => request.url.endsWith('/goals') && request.params.get('size') === '1',
    );
    for (const request of requests.filter(request => !request.cancelled)) {
      const count = sampleGoals.filter(
        goal =>
          (!request.request.params.get('status') ||
            goal.status === request.request.params.get('status')) &&
          (!request.request.params.get('benefit_type') ||
            goal.benefitType === request.request.params.get('benefit_type')),
      ).length;
      request.flush({
        content: [],
        page: { size: 1, number: 0, totalElements: count, totalPages: count },
      });
    }
  }

  async function settle(): Promise<void> {
    answerBenefitCounts();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function rowActionNames(): (string | null)[] {
    return Array.from(
      element().querySelectorAll('ul.goals-list app-goal-row .actions [aria-label]'),
    ).map(action => action.getAttribute('aria-label'));
  }

  function buttonNamed(label: string, root: ParentNode = element()): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find(b =>
      b.textContent?.trim().includes(label),
    );
  }

  function linkNamed(label: string, root: ParentNode = element()): HTMLAnchorElement | undefined {
    return Array.from(root.querySelectorAll<HTMLAnchorElement>('a')).find(link =>
      link.textContent?.trim().startsWith(label),
    );
  }

  /** The chips of the filter named `label`; the filters popover is opened to reach them. */
  function filterChips(label: string): HTMLButtonElement[] {
    const frame = fixture.debugElement.query(By.directive(ManageMarketFrameComponent));
    (frame.componentInstance as ManageMarketFrameComponent).filtersOpen.set(true);
    fixture.detectChanges();
    const group = Array.from(
      document.body.querySelectorAll<HTMLElement>('.filters-panel [role="group"]'),
    ).find(candidate => candidate.getAttribute('aria-label') === label);
    if (!group) throw new Error(`No ${label} filter`);
    return Array.from(group.querySelectorAll<HTMLButtonElement>('button'));
  }

  /** Presses the chip whose label starts with `option` in the filter named `label`. */
  function pickFilter(label: string, option: string): void {
    const chip = filterChips(label).find(candidate =>
      candidate.textContent?.trim().startsWith(option),
    );
    if (!chip) throw new Error(`No ${option} option in ${label}`);
    chip.click();
    fixture.detectChanges();
  }

  const sampleGoals: GoalSummary[] = [
    {
      goalId: 10,
      title: 'Meta de parcial',
      benefitType: 'ITEM',
      status: 'OPEN',
      targetAmount: 500,
      confirmedAmount: 250,
      progressPercent: 50,
      contributorsCount: 5,
      contributionMode: 'FREE',
      closesAt: '2026-11-01T12:00:00Z',
      remainingSeconds: 3600,
    },
    {
      goalId: 11,
      title: 'Borrador de meta',
      benefitType: 'EXTERNAL',
      status: 'DRAFT',
      targetAmount: 1000,
      confirmedAmount: 0,
      progressPercent: 0,
      contributorsCount: 0,
      contributionMode: 'FIXED',
      closesAt: '2026-12-01T12:00:00Z',
      remainingSeconds: 0,
    },
  ];

  it('shows forbidden state for a STUDENT and makes no request', async () => {
    await renderAs('STUDENT');
    expect(text()).toContain('No tenés permisos para gestionar esta vitrina');
    http.expectNone(() => true);
  });

  it('loads goals list for a PROFESSOR and displays goal cards', async () => {
    await renderAs('PROFESSOR');

    const req = http.expectOne(r => isGoalsPageRequest(r));
    expect(req.request.method).toBe('GET');
    req.flush({
      content: sampleGoals,
      page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
    });
    await settle();

    expect(element().querySelector('h1')?.textContent?.trim()).toContain('Metas colectivas ·');
    expect(
      element().querySelector('app-manage-market-header a[aria-current="page"]')?.textContent,
    ).toContain('Metas colectivas');
    expect(element().querySelector('p.count[role="status"]')?.textContent?.trim()).toBe('2 metas');
    expect(linkNamed('Nueva meta')?.getAttribute('href')).toBe('/courses/C1/market/goals/publish');
    expect(text()).toContain('Meta de parcial');
    expect(text()).toContain('Borrador de meta');
  });

  it('has no back link of its own: the breadcrumb goes up to the showcase management (issue #11153)', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    expect(element().querySelector('a.back')).toBeNull();
  });

  it('groups the thousands of the progress amounts in the list view (el equipo del módulo)', async () => {
    localStorage.setItem('tpi.view.marketplace', 'list');
    await renderAs('PROFESSOR');
    const big = { ...sampleGoals[0], confirmedAmount: 123456789, targetAmount: 987654321 };
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({ content: [big], page: { size: 12, number: 0, totalElements: 1, totalPages: 1 } });
    await settle();
    localStorage.removeItem('tpi.view.marketplace');

    const amounts = element().querySelector('app-goal-row .amounts')?.textContent;
    expect(amounts?.replace(/\s+/g, ' ').trim()).toBe('123.456.789 / 987.654.321 (50%)');
  });

  it('renders empty state when no goals exist and links to create', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: [],
        page: { size: 12, number: 0, totalElements: 0, totalPages: 0 },
      });
    await settle();

    expect(text()).toContain('Todavía no hay metas colectivas');
    expect(linkNamed('Crear la primera meta')?.getAttribute('href')).toBe(
      '/courses/C1/market/goals/publish',
    );
  });

  it('sends benefit and title filters to the server and clears them from the popover', async () => {
    await renderAs('PROFESSOR');
    http.expectOne(isGoalsPageRequest).flush({
      content: sampleGoals,
      page: { size: 6, number: 0, totalElements: 2, totalPages: 1 },
    });
    await settle();
    pickFilter('Beneficio', 'Beneficio externo');
    const benefit = http.expectOne(isGoalsPageRequest);
    expect(benefit.request.params.get('benefit_type')).toBe('EXTERNAL');
    expect(benefit.request.params.get('size')).toBe('12');
    benefit.flush({
      content: [sampleGoals[1]],
      page: { size: 6, number: 0, totalElements: 1, totalPages: 1 },
    });
    await settle();
    expect(text()).toContain('Borrador de meta');
    expect(text()).not.toContain('Meta de parcial');
    fixture.componentInstance.benefitFilter.set('ALL');
    fixture.componentInstance.searchQuery.set('  PARCIAL ');
    fixture.detectChanges();
    const search = http.expectOne(isGoalsPageRequest);
    expect(search.request.params.get('q')).toBe('PARCIAL');
    expect(search.request.params.has('benefit_type')).toBe(false);
    search.flush({
      content: [sampleGoals[0]],
      page: { size: 6, number: 0, totalElements: 1, totalPages: 1 },
    });
    await settle();
    fixture.componentInstance.searchQuery.set('nada');
    fixture.detectChanges();
    http
      .expectOne(isGoalsPageRequest)
      .flush({ content: [], page: { size: 6, number: 0, totalElements: 0, totalPages: 0 } });
    await settle();
    expect(text()).toContain('No hay metas con esos filtros');
    buttonNamed('Limpiar filtros')?.click();
    fixture.detectChanges();
    http.expectOne(isGoalsPageRequest).flush({
      content: sampleGoals,
      page: { size: 6, number: 0, totalElements: 2, totalPages: 1 },
    });
    await settle();
    expect(fixture.componentInstance.searchQuery()).toBe('');
    expect(text()).toContain('Meta de parcial');
  });

  it('searches and navigates beyond 100 goals using server totals without slicing a returned page', async () => {
    await renderAs('PROFESSOR');
    http.expectOne(isGoalsPageRequest).flush({
      content: sampleGoals,
      page: { size: 6, number: 0, totalElements: 121, totalPages: 21 },
    });
    await settle();
    const page = fixture.componentInstance;
    page.searchQuery.set('meta');
    fixture.detectChanges();
    http.expectOne(isGoalsPageRequest).flush({
      content: [sampleGoals[0]],
      page: { size: 6, number: 0, totalElements: 121, totalPages: 21 },
    });
    await settle();
    page.onPageChange(20);
    fixture.detectChanges();
    expect(document.activeElement).toBe(element().querySelector('.goals-results'));
    const last = http.expectOne(isGoalsPageRequest);
    expect(last.request.params.get('q')).toBe('meta');
    expect(last.request.params.get('page')).toBe('20');
    expect(last.request.params.get('size')).toBe('12');
    last.flush({
      content: [{ ...sampleGoals[0], goalId: 121, title: 'Meta 121' }],
      page: { size: 6, number: 20, totalElements: 121, totalPages: 21 },
    });
    await settle();
    expect(page.listTotal()).toBe(121);
    expect(text()).toContain('Meta 121');
    expect(page.shownPage()).toBe(20);
    expect(element().querySelector('generic-pagination')).not.toBeNull();
    page.searchQuery.set('meta 121');
    fixture.detectChanges();
    const narrow = http.expectOne(isGoalsPageRequest);
    expect(narrow.request.params.get('page')).toBe('0');
    narrow.flush({
      content: [{ ...sampleGoals[0], goalId: 121 }],
      page: { size: 6, number: 0, totalElements: 1, totalPages: 1 },
    });
    await settle();
    expect(page.shownPage()).toBe(0);
    expect(page.listTotal()).toBe(1);
  });

  it('asks for the size the professor picks, from the first page', async () => {
    await renderAs('PROFESSOR');
    http.expectOne(isGoalsPageRequest).flush({
      content: sampleGoals,
      page: { size: 6, number: 0, totalElements: 121, totalPages: 21 },
    });
    await settle();
    const page = fixture.componentInstance;
    expect(page.pageSizeOptions()).toEqual([12, 24, 48]);
    page.onPageChange(4);
    fixture.detectChanges();
    http.expectOne(isGoalsPageRequest).flush({
      content: sampleGoals,
      page: { size: 6, number: 4, totalElements: 121, totalPages: 21 },
    });
    await settle();

    page.setPageSize(24);
    fixture.detectChanges();
    const picked = http.expectOne(isGoalsPageRequest);
    expect(picked.request.params.get('size')).toBe('24');
    expect(picked.request.params.get('page')).toBe('0');
    picked.flush({
      content: sampleGoals,
      page: { size: 24, number: 0, totalElements: 121, totalPages: 6 },
    });
    await settle();
    expect(page.pageSize()).toBe(24);
  });

  it('filters by status from the filters popover on the server', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    pickFilter('Estado', 'Borradores');
    http
      .expectOne(r => isGoalsPageRequest(r) && r.params.get('status') === 'DRAFT')
      .flush({ content: [], page: { size: 12, number: 0, totalElements: 0, totalPages: 0 } });
    await settle();
    expect(fixture.componentInstance.selectedStatus()).toBe('DRAFT');
  });

  it('filters by status when tab is changed', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    // Select DRAFT tab
    fixture.componentInstance.selectedStatus.set('DRAFT');
    fixture.detectChanges();

    const req = http.expectOne(r => isGoalsPageRequest(r) && r.params.get('status') === 'DRAFT');
    req.flush({
      content: [sampleGoals[1]],
      page: { size: 12, number: 0, totalElements: 1, totalPages: 1 },
    });
    await settle();

    expect(text()).toContain('Borrador de meta');
    expect(text()).not.toContain('Meta de parcial');
  });

  it('offers and requests goals that are forfeiting', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    expect(fixture.componentInstance.statusTabs().map(tab => tab.id)).toContain('FORFEITING');
    fixture.componentInstance.onStatusChange('FORFEITING');
    fixture.detectChanges();

    const req = http.expectOne(
      r => isGoalsPageRequest(r) && r.params.get('status') === 'FORFEITING',
    );
    req.flush({ content: [], page: { size: 12, number: 0, totalElements: 0, totalPages: 0 } });
    await settle();
  });

  it('handles card menu navigation in the page', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const card = fixture.debugElement.query(By.directive(GoalCardComponent))
      .componentInstance as GoalCardComponent;
    card.pick({ id: 'viewDetail', label: 'View' });
    card.pick({ id: 'edit', label: 'Edit' });
    expect(navigate).toHaveBeenCalledTimes(2);
    expect(navigate).toHaveBeenNthCalledWith(1, [
      '/courses',
      'C1',
      'market',
      'goals',
      card.goal().goalId,
    ]);
    expect(navigate).toHaveBeenNthCalledWith(2, [
      '/courses',
      'C1',
      'market',
      'goals',
      card.goal().goalId,
      'edit',
    ]);
  });

  it('publishes a draft goal and reloads list', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    const toast = TestBed.inject(ToastService);
    const successSpy = vi.spyOn(toast, 'success');

    fixture.componentInstance.onPublishDraft(11);
    fixture.detectChanges();

    const publishReq = http.expectOne(`${GOALS_BASE_URL}/11/publish`);
    expect(publishReq.request.method).toBe('POST');
    expect(fixture.componentInstance.celebration.active().has(11)).toBe(false);
    publishReq.flush({});
    expect(fixture.componentInstance.celebration.active().has(11)).toBe(true);
    fixture.detectChanges();

    expect(successSpy).toHaveBeenCalledWith('Meta publicada.');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: [{ ...sampleGoals[1], status: 'OPEN' }],
        page: { size: 12, number: 0, totalElements: 1, totalPages: 1 },
      });
    await settle();

    // BDD-1: the published goal is listed as OPEN.
    const card = element().querySelector('app-goal-card');
    expect(card?.getAttribute('data-celebrate')).toBe('true');
    expect(card?.textContent).toContain('Borrador de meta');
    expect(card?.querySelector('generic-badge')?.textContent?.trim()).toBe('Abierta');
  });

  it('opens cancel modal and cancels an open goal', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    const toast = TestBed.inject(ToastService);
    const successSpy = vi.spyOn(toast, 'success');

    fixture.componentInstance.openCancelModal(10);
    fixture.detectChanges();
    expect(fixture.componentInstance.cancelModalOpen()).toBe(true);

    fixture.componentInstance.confirmCancel();
    fixture.detectChanges();

    const cancelReq = http.expectOne(`${GOALS_BASE_URL}/10/cancel`);
    expect(cancelReq.request.method).toBe('POST');
    cancelReq.flush({});
    fixture.detectChanges();

    expect(successSpy).toHaveBeenCalledWith('Meta cancelada.');
    expect(fixture.componentInstance.cancelModalOpen()).toBe(false);

    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: [{ ...sampleGoals[0], status: 'CANCELLED' }],
        page: { size: 12, number: 0, totalElements: 1, totalPages: 1 },
      });
    await settle();
  });

  it('opens discard modal and deletes a draft goal', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    const toast = TestBed.inject(ToastService);
    const successSpy = vi.spyOn(toast, 'success');

    fixture.componentInstance.openDiscardModal(11);
    fixture.detectChanges();
    expect(fixture.componentInstance.discardModalOpen()).toBe(true);

    fixture.componentInstance.confirmDiscard();
    fixture.detectChanges();

    const discardReq = http.expectOne(`${GOALS_BASE_URL}/11`);
    expect(discardReq.request.method).toBe('DELETE');
    discardReq.flush(null);
    fixture.detectChanges();

    expect(successSpy).toHaveBeenCalledWith('Borrador descartado.');
    expect(fixture.componentInstance.discardModalOpen()).toBe(false);

    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: [sampleGoals[0]],
        page: { size: 12, number: 0, totalElements: 1, totalPages: 1 },
      });
    await settle();
  });

  it('says why the create and row actions are missing when the course lookup failed, and retries it', async () => {
    contextFailed.set(true);
    contextResolved.set(false);
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    expect(text()).toContain('No pudimos cargar el curso');
    expect(text()).toContain('Sin eso no sabemos si podés crear metas acá.');
    buttonNamed('Reintentar', element().querySelector('.course-failed') ?? element())?.click();
    expect(retryCourse).toHaveBeenCalledTimes(1);
  });

  it('shows no lookup failure while the course answers', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    expect(element().querySelector('.course-failed')).toBeNull();
  });

  it('renders read-only view and disables create/mutations', async () => {
    readOnlyProfessor.set(true);
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    expect(fixture.componentInstance.readOnly()).toBe(true);
    expect(linkNamed('Nueva meta')).toBeUndefined();
  });

  it('shows error callout when load fails and allows retry', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({ message: 'Server error' }, { status: 500, statusText: 'Internal Server Error' });
    await settle();

    expect(text()).toContain('No pudimos cargar');
    buttonNamed('Reintentar')?.click();
    fixture.detectChanges();

    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();
    expect(text()).not.toContain('No pudimos cargar');
  });

  it('toggles between cards and list views and persists preference to localStorage', async () => {
    localStorage.removeItem('tpi.view.marketplace');
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    expect(fixture.componentInstance.viewMode()).toBe('cards');

    fixture.componentInstance.onViewModeChange('list');
    fixture.detectChanges();
    // Rows page by 10 and cards by 12: the list asks again for its first page.
    http
      .expectOne(r => isGoalsPageRequest(r) && r.params.get('size') === '10')
      .flush({
        content: sampleGoals,
        page: { size: 10, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    expect(fixture.componentInstance.viewMode()).toBe('list');
    expect(localStorage.getItem('tpi.view.marketplace')).toBe('list');
    expect(element().querySelectorAll('ul.goals-list > li > app-goal-row').length).toBe(2);
    expect(element().querySelector('app-goal-card')).toBeNull();
    expect(
      element().querySelector('a[aria-label="Ver detalle: Meta de parcial"]')?.getAttribute('href'),
    ).toBe('/courses/C1/market/goals/10');
  });

  describe('page size by view', () => {
    const manyGoals: GoalSummary[] = Array.from({ length: 30 }, (_, index) => ({
      ...sampleGoals[0],
      goalId: 100 + index,
      title: `Meta ${index + 1}`,
    }));

    function pagerSize(): number | undefined {
      const pager = fixture.debugElement.query(By.directive(GenericPagination));
      return (pager?.componentInstance as GenericPagination | undefined)?.pageSize();
    }

    /** Answers the pending goals page request, checking the page and size it asks for. */
    async function answerPage(page: number, size: number, total = 20): Promise<void> {
      const request = http.expectOne(isGoalsPageRequest);
      expect(request.request.params.get('page')).toBe(String(page));
      expect(request.request.params.get('size')).toBe(String(size));
      request.flush({
        content: manyGoals.slice(page * size, page * size + size),
        page: { size, number: page, totalElements: total, totalPages: Math.ceil(total / size) },
      });
      await settle();
    }

    it('asks for twelve goals per page and pages by twelve in the cards view', async () => {
      await renderAs('PROFESSOR');
      await answerPage(0, 12);

      expect(element().querySelectorAll('app-goal-card').length).toBe(12);
      expect(pagerSize()).toBe(12);
    });

    it('asks for ten goals per page and pages by ten in the list view', async () => {
      localStorage.setItem(VIEW_KEY, 'list');
      await renderAs('PROFESSOR');
      await answerPage(0, 10);

      expect(element().querySelectorAll('app-goal-row').length).toBe(10);
      expect(pagerSize()).toBe(10);
    });

    it('goes back to the first page with the new size when the view changes', async () => {
      await renderAs('PROFESSOR');
      await answerPage(0, 12, 30);
      fixture.componentInstance.onPageChange(2);
      fixture.detectChanges();
      await answerPage(2, 12, 30);

      fixture.componentInstance.onViewModeChange('list');
      fixture.detectChanges();

      expect(fixture.componentInstance.page()).toBe(0);
      await answerPage(0, 10, 30);
      expect(element().querySelectorAll('app-goal-row').length).toBe(10);
    });

    it('keeps the search and asks once for the first page of ten when the view changes', async () => {
      await renderAs('PROFESSOR');
      await answerPage(0, 12);
      const page = fixture.componentInstance;
      page.searchQuery.set('meta');
      fixture.detectChanges();
      await answerPage(0, 12, 30);
      page.onPageChange(2);
      fixture.detectChanges();
      await answerPage(2, 12, 30);

      page.onViewModeChange('list');
      fixture.detectChanges();

      expect(page.shownPage()).toBe(0);
      const pending = http.match(isGoalsPageRequest).filter(request => !request.cancelled);
      expect(pending.length).toBe(1);
      expect(pending[0].request.params.get('q')).toBe('meta');
      expect(pending[0].request.params.get('page')).toBe('0');
      expect(pending[0].request.params.get('size')).toBe('10');
      pending[0].flush({
        content: manyGoals.slice(0, 10),
        page: { size: 10, number: 0, totalElements: 30, totalPages: 3 },
      });
      await settle();
      expect(page.displayedGoals().map(goal => goal.title)).toEqual(
        manyGoals.slice(0, 10).map(goal => goal.title),
      );
      expect(pagerSize()).toBe(10);
    });

    it('shows one card skeleton per goal of a page while loading the cards', async () => {
      await renderAs('PROFESSOR');

      expect(element().querySelectorAll('[aria-busy="true"] .tpi-skeleton-card').length).toBe(12);
      await answerPage(0, 12);
    });

    it('shows one row skeleton per goal of a page while loading the list', async () => {
      localStorage.setItem(VIEW_KEY, 'list');
      await renderAs('PROFESSOR');

      expect(element().querySelectorAll('[aria-busy="true"] generic-skeleton').length).toBe(10);
      expect(element().querySelector('.tpi-skeleton-card')).toBeNull();
      await answerPage(0, 10);
    });
  });

  it('offers in the list view the same per-status actions and data as the cards', async () => {
    localStorage.setItem('tpi.view.marketplace', 'list');
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    const labels = rowActionNames();
    // OPEN goal: view, edit and cancel.
    expect(labels).toContain('Ver detalle: Meta de parcial');
    expect(labels).toContain('Editar: Meta de parcial');
    expect(labels).toContain('Cancelar meta: Meta de parcial');
    expect(labels).not.toContain('Publicar meta: Meta de parcial');
    // DRAFT goal: view, publish, edit and discard.
    expect(labels).toContain('Publicar meta: Borrador de meta');
    expect(labels).toContain('Editar: Borrador de meta');
    expect(labels).toContain('Descartar borrador: Borrador de meta');
    expect(labels).not.toContain('Cancelar meta: Borrador de meta');
    // Benefit and modality are shown like on the cards.
    expect(text()).toContain('Beneficio externo');
    expect(text()).toContain('Cuota fija');

    element()
      .querySelector<HTMLButtonElement>('button[aria-label="Cancelar meta: Meta de parcial"]')
      ?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.cancelModalOpen()).toBe(true);
    localStorage.removeItem('tpi.view.marketplace');
  });

  describe('closing and over-target states (issue #11155)', () => {
    const closingGoals: GoalSummary[] = [
      { ...sampleGoals[0], closesAt: '2026-11-01T12:00:00' },
      {
        ...sampleGoals[0],
        goalId: 12,
        title: 'Meta superada',
        status: 'FUNDED',
        targetAmount: 2000,
        confirmedAmount: 5000,
        progressPercent: 100,
      },
    ];

    async function renderGoals(view: 'cards' | 'list'): Promise<void> {
      localStorage.setItem('tpi.view.marketplace', view);
      await renderAs('PROFESSOR');
      http
        .expectOne(r => isGoalsPageRequest(r))
        .flush({
          content: closingGoals,
          page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
        });
      // Two hours before an OPEN goal closes, with its deadline read as UTC.
      fixture.componentInstance.now.set(new Date(Date.UTC(2026, 10, 1, 10, 0, 0)));
      await settle();
      localStorage.removeItem('tpi.view.marketplace');
    }

    it('hands the page clock to the cards', async () => {
      await renderGoals('cards');

      expect(text()).toContain('Cierra pronto');
      expect(text()).toContain('Objetivo superado');

      fixture.componentInstance.now.set(new Date(Date.UTC(2026, 10, 1, 12, 0, 0)));
      fixture.detectChanges();
      expect(text()).toContain('Cierre en proceso');
    });

    it('shows the same states, the real percentage and the UTC deadline in the list view', async () => {
      await renderGoals('list');
      const [open, funded] = Array.from(element().querySelectorAll('app-goal-row'));
      const badges = (row: Element): string[] =>
        Array.from(row.querySelectorAll('generic-badge')).map(b => b.textContent?.trim() ?? '');

      expect(badges(open)).toEqual(expect.arrayContaining(['Abierta', 'Cierra pronto']));
      expect(open.querySelector('.closing .date')?.textContent?.trim()).toBe(
        TestBed.inject(RegionalFormatService).dateTime('2026-11-01T12:00:00Z'),
      );
      expect(open.querySelector('.closing .remaining')?.textContent?.trim()).toBe('quedan 2 horas');
      expect(badges(funded)).toEqual(expect.arrayContaining(['Financiada', 'Objetivo superado']));
      expect(funded.querySelector('.amounts')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
        '5.000 / 2.000 (250%)',
      );
    });
  });

  it('hides every mutation in the list view for a read-only professor', async () => {
    localStorage.setItem('tpi.view.marketplace', 'list');
    readOnlyProfessor.set(true);
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    expect(rowActionNames()).toEqual([
      'Ver detalle: Meta de parcial',
      'Ver detalle: Borrador de meta',
    ]);
    localStorage.removeItem('tpi.view.marketplace');
  });

  it('gives the view toggle buttons the translated titles, not the kit defaults', async () => {
    // The Spanish copy matches the kit's own Spanish defaults: English tells them apart.
    await renderAs('PROFESSOR', provideEnglishI18n());
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    const buttons = Array.from(element().querySelectorAll('generic-view-toggle button'));
    expect(buttons.map(button => button.getAttribute('title'))).toEqual([
      'View as cards',
      'View as grid',
    ]);
    expect(buttons.map(button => button.textContent?.trim())).toEqual(['Cards', 'Grid']);
  });

  it('renders the cards as a list for assistive technologies', async () => {
    localStorage.removeItem('tpi.view.marketplace');
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    expect(element().querySelectorAll('ul.goals-grid > li app-goal-card').length).toBe(2);
  });

  it('moves focus to the results on page change and leaves the range to the pager', async () => {
    localStorage.removeItem('tpi.view.marketplace');
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 14, totalPages: 2 },
      });
    await settle();

    // The pager announces the range itself; a second live region would read it twice.
    const rangeRegions = (): Element[] =>
      Array.from(element().querySelectorAll('[role="status"], [aria-live]')).filter(region =>
        region.textContent?.includes('Mostrando'),
      );
    expect(rangeRegions()).toEqual([]);

    fixture.componentInstance.onPageChange(1);
    fixture.detectChanges();

    expect(document.activeElement).toBe(element().querySelector('.goals-results'));
    http
      .expectOne(r => isGoalsPageRequest(r) && r.params.get('page') === '1')
      .flush({
        content: [sampleGoals[0], sampleGoals[1]],
        page: { size: 12, number: 1, totalElements: 14, totalPages: 2 },
      });
    await settle();

    expect(rangeRegions()).toEqual([]);
  });

  it('moves back to the last existing page when cancelling the only goal of a filtered page', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    fixture.componentInstance.onStatusChange('OPEN');
    fixture.componentInstance.page.set(1);
    fixture.detectChanges();
    http
      .expectOne(r => isGoalsPageRequest(r) && r.params.get('page') === '1')
      .flush({
        content: [sampleGoals[0]],
        page: { size: 12, number: 1, totalElements: 7, totalPages: 2 },
      });
    await settle();

    fixture.componentInstance.openCancelModal(10);
    fixture.componentInstance.confirmCancel();
    fixture.detectChanges();
    http.expectOne(`${GOALS_BASE_URL}/10/cancel`).flush({});
    fixture.detectChanges();

    // The cancelled goal leaves the OPEN filter: page 1 is now past the end.
    http
      .expectOne(r => isGoalsPageRequest(r) && r.params.get('page') === '1')
      .flush({ content: [], page: { size: 12, number: 1, totalElements: 6, totalPages: 1 } });
    // The resource settles asynchronously and the page correction then runs in a view
    // effect. whenStable would wait forever on the corrected page's pending request.
    for (let turn = 0; turn < 5; turn++) {
      await Promise.resolve();
      fixture.detectChanges();
    }

    expect(fixture.componentInstance.page()).toBe(0);
    http
      .expectOne(r => isGoalsPageRequest(r) && r.params.get('page') === '0')
      .flush({
        content: [sampleGoals[0]],
        page: { size: 12, number: 0, totalElements: 6, totalPages: 1 },
      });
    await settle();

    expect(text()).toContain('Meta de parcial');
    expect(text()).not.toContain('No hay metas con el estado seleccionado');
  });

  it('starts again from the first page when the course changes', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 25, totalPages: 3 },
      });
    await settle();

    fixture.componentInstance.page.set(2);
    fixture.componentRef.setInput('courseId', 'C2');
    fixture.detectChanges();

    expect(fixture.componentInstance.page()).toBe(0);
    http
      .expectOne(
        r =>
          r.url === '/api/market/courses/C2/goals' &&
          r.params.get('size') !== '1' &&
          r.params.get('page') === '0',
      )
      .flush({ content: [], page: { size: 12, number: 0, totalElements: 0, totalPages: 0 } });
    await settle();
  });

  it('resets page to 0 when status filter changes', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 25, totalPages: 3 },
      });
    await settle();

    fixture.componentInstance.page.set(2);
    expect(fixture.componentInstance.page()).toBe(2);

    fixture.componentInstance.onStatusChange('OPEN');
    expect(fixture.componentInstance.page()).toBe(0);
    expect(fixture.componentInstance.selectedStatus()).toBe('OPEN');
  });

  it('reconciles pagination when last item on page > 0 is discarded', async () => {
    await renderAs('PROFESSOR');
    const req0 = http.expectOne(r => isGoalsPageRequest(r));
    req0.flush({
      content: sampleGoals,
      page: { size: 12, number: 0, totalElements: 13, totalPages: 2 },
    });
    await settle();

    fixture.componentInstance.page.set(1);
    fixture.detectChanges();

    const req1 = http.expectOne(r => isGoalsPageRequest(r));
    expect(req1.request.params.get('page')).toBe('1');
    req1.flush({
      content: [sampleGoals[1]],
      page: { size: 12, number: 1, totalElements: 13, totalPages: 2 },
    });
    await settle();

    expect(fixture.componentInstance.goals().length).toBe(1);
    expect(fixture.componentInstance.page()).toBe(1);

    fixture.componentInstance.openDiscardModal(11);
    fixture.detectChanges();

    fixture.componentInstance.confirmDiscard();
    fixture.detectChanges();

    const discardReq = http.expectOne(`${GOALS_BASE_URL}/11`);
    discardReq.flush(null);
    fixture.detectChanges();

    expect(fixture.componentInstance.page()).toBe(0);

    const reloadReq = http.expectOne(r => isGoalsPageRequest(r));
    expect(reloadReq.request.params.get('page')).toBe('0');
    reloadReq.flush({
      content: [sampleGoals[0]],
      page: { size: 12, number: 0, totalElements: 12, totalPages: 1 },
    });
    await settle();
  });

  it('renders filtered empty state with clear filters button when active status has no goals', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    fixture.componentInstance.onStatusChange('DRAFT');
    fixture.detectChanges();

    const req = http.expectOne(r => isGoalsPageRequest(r) && r.params.get('status') === 'DRAFT');
    req.flush({
      content: [],
      page: { size: 12, number: 0, totalElements: 0, totalPages: 0 },
    });
    await settle();

    expect(text()).toContain('No hay metas con el estado seleccionado');
    const clearBtn = buttonNamed('Limpiar filtros');
    expect(clearBtn).toBeDefined();

    clearBtn?.click();
    fixture.detectChanges();

    const allReq = http.expectOne(r => isGoalsPageRequest(r));
    allReq.flush({
      content: sampleGoals,
      page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
    });
    await settle();

    expect(fixture.componentInstance.selectedStatus()).toBe('ALL');
  });

  describe('confirmation dialogs (US-11555)', () => {
    const DRAFT_ID = 11;

    async function loadList(): Promise<void> {
      await renderAs('PROFESSOR');
      http
        .expectOne(r => isGoalsPageRequest(r))
        .flush({
          content: sampleGoals,
          page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
        });
      await settle();
    }

    function buttonIn(scope: string, label: string): HTMLButtonElement {
      const found = Array.from(
        element().querySelectorAll<HTMLButtonElement>(`${scope} button`),
      ).find(b => b.textContent?.trim() === label);
      expect(found).toBeDefined();
      return found!;
    }

    function dialog(): Element | null {
      return element().querySelector('generic-confirm-modal [role="alertdialog"]');
    }

    function pressEscape(): void {
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
    }

    function openPublishFromCard(): void {
      buttonIn('app-goal-card', 'Publicar meta').click();
      fixture.detectChanges();
    }

    it('asks before publishing a draft from a card and sends nothing yet', async () => {
      await loadList();
      openPublishFromCard();

      expect(dialog()?.textContent).toContain('¿Publicar la meta?');
      expect(dialog()?.textContent).toContain('los estudiantes podrán aportar monedas');
      http.expectNone(`${GOALS_BASE_URL}/${DRAFT_ID}/publish`);
    });

    it('publishes exactly once after the dialog is confirmed', async () => {
      await loadList();
      openPublishFromCard();

      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      fixture.detectChanges();

      http.expectOne(`${GOALS_BASE_URL}/${DRAFT_ID}/publish`).flush({});
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      http
        .expectOne(r => isGoalsPageRequest(r))
        .flush({
          content: [sampleGoals[0]],
          page: { size: 12, number: 0, totalElements: 1, totalPages: 1 },
        });
      await settle();
    });

    it('does not publish when the dialog is cancelled, and it can be reopened', async () => {
      await loadList();
      openPublishFromCard();

      buttonIn('generic-confirm-modal', 'Volver').click();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      http.expectNone(`${GOALS_BASE_URL}/${DRAFT_ID}/publish`);

      openPublishFromCard();
      expect(dialog()).not.toBeNull();
    });

    it('asks before publishing from the table row too', async () => {
      localStorage.setItem('tpi.view.marketplace', 'list');
      try {
        await loadList();
        element()
          .querySelector<HTMLButtonElement>('button[aria-label="Publicar meta: Borrador de meta"]')
          ?.click();
        fixture.detectChanges();

        expect(dialog()?.textContent).toContain('¿Publicar la meta?');
        http.expectNone(`${GOALS_BASE_URL}/${DRAFT_ID}/publish`);
      } finally {
        localStorage.removeItem('tpi.view.marketplace');
      }
    });

    it('closes the cancel dialog with Esc without a request and lets it open again', async () => {
      await loadList();
      fixture.componentInstance.openCancelModal(10);
      fixture.detectChanges();
      expect(dialog()?.textContent).toContain('¿Cancelar la meta?');

      pressEscape();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.cancelModalOpen()).toBe(false);
      expect(fixture.componentInstance.activeGoalId()).toBeNull();
      http.expectNone(`${GOALS_BASE_URL}/10/cancel`);

      fixture.componentInstance.openCancelModal(10);
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();
    });

    it('closes the discard dialog with its cancel button and lets it open again', async () => {
      await loadList();
      fixture.componentInstance.openDiscardModal(DRAFT_ID);
      fixture.detectChanges();
      expect(dialog()?.textContent).toContain('¿Descartar el borrador?');

      buttonIn('generic-confirm-modal', 'Conservar borrador').click();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.activeGoalId()).toBeNull();
      http.expectNone(`${GOALS_BASE_URL}/${DRAFT_ID}`);

      fixture.componentInstance.openDiscardModal(DRAFT_ID);
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();
    });

    it('cancels the goal once, only after the dialog is confirmed', async () => {
      await loadList();
      fixture.componentInstance.openCancelModal(10);
      fixture.detectChanges();

      buttonIn('generic-confirm-modal', 'Cancelar meta').click();
      fixture.detectChanges();

      http.expectOne(`${GOALS_BASE_URL}/10/cancel`).flush({});
      fixture.detectChanges();
      http
        .expectOne(r => isGoalsPageRequest(r))
        .flush({
          content: [sampleGoals[1]],
          page: { size: 12, number: 0, totalElements: 1, totalPages: 1 },
        });
      await settle();
    });
    it('cannot open another dialog while a mutation is pending', async () => {
      await loadList();
      openPublishFromCard();
      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      fixture.detectChanges();
      const pending = http.expectOne(`${GOALS_BASE_URL}/${DRAFT_ID}/publish`);

      fixture.componentInstance.openCancelModal(10);
      fixture.componentInstance.openDiscardModal(DRAFT_ID);
      fixture.componentInstance.openPublishModal(DRAFT_ID);
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.cancelModalOpen()).toBe(false);
      expect(fixture.componentInstance.discardModalOpen()).toBe(false);
      expect(fixture.componentInstance.publishModalOpen()).toBe(false);

      // The command buttons; the "more" menu trigger has no text.
      const cardButtons = Array.from(
        element().querySelectorAll<HTMLButtonElement>('app-goal-card .card-actions button'),
      ).filter(b => !!b.textContent?.trim());
      expect(cardButtons.length).toBeGreaterThan(0);
      expect(cardButtons.every(b => b.disabled)).toBe(true);

      pending.flush({});
      fixture.detectChanges();
      http
        .expectOne(r => isGoalsPageRequest(r))
        .flush({
          content: [sampleGoals[0]],
          page: { size: 12, number: 0, totalElements: 1, totalPages: 1 },
        });
      await settle();
    });

    it('returns focus to the trigger when the request fails', async () => {
      await loadList();
      const trigger = buttonIn('app-goal-card', 'Publicar meta');
      trigger.focus();
      trigger.click();
      fixture.detectChanges();

      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      fixture.detectChanges();
      http
        .expectOne(`${GOALS_BASE_URL}/${DRAFT_ID}/publish`)
        .flush({}, { status: 500, statusText: 'Server Error' });
      await settle();

      expect(trigger.disabled).toBe(false);
      expect(document.activeElement).toBe(trigger);
    });

    it('moves focus to the results region when the trigger is gone after success', async () => {
      await loadList();
      const trigger = buttonIn('app-goal-card', 'Publicar meta');
      trigger.focus();
      trigger.click();
      fixture.detectChanges();

      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      fixture.detectChanges();
      http.expectOne(`${GOALS_BASE_URL}/${DRAFT_ID}/publish`).flush({});
      fixture.detectChanges();
      http
        .expectOne(r => isGoalsPageRequest(r))
        .flush({
          content: [sampleGoals[0]],
          page: { size: 12, number: 0, totalElements: 1, totalPages: 1 },
        });
      await settle();

      expect(document.activeElement).toBe(element().querySelector('.goals-results'));
    });
    it('does not touch focus nor skip the toast when the response arrives after leaving the page', async () => {
      await loadList();
      const successSpy = vi.spyOn(TestBed.inject(ToastService), 'success');
      openPublishFromCard();
      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      fixture.detectChanges();
      const pending = http.expectOne(`${GOALS_BASE_URL}/${DRAFT_ID}/publish`);

      fixture.destroy();
      expect(() => pending.flush({})).not.toThrow();

      expect(successSpy).toHaveBeenCalledWith('Meta publicada.');
    });

    it('records the trigger from the pointer even when the browser never focused it', async () => {
      await loadList();
      const trigger = buttonIn('app-goal-card', 'Publicar meta');
      expect(document.activeElement).not.toBe(trigger);
      trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
      trigger.click();
      fixture.detectChanges();

      buttonIn('generic-confirm-modal', 'Volver').click();
      await settle();

      expect(dialog()).toBeNull();
      expect(document.activeElement).toBe(trigger);
    });

    it('returns focus to the trigger when the dialog is closed with Esc', async () => {
      await loadList();
      const trigger = buttonIn('app-goal-card', 'Publicar meta');
      trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
      trigger.click();
      fixture.detectChanges();

      pressEscape();
      await settle();

      expect(document.activeElement).toBe(trigger);
    });
    it('returns focus to the second card trigger after dismissing the first one', async () => {
      await renderAs('PROFESSOR');
      http
        .expectOne(r => isGoalsPageRequest(r))
        .flush({
          content: [sampleGoals[1], { ...sampleGoals[1], goalId: 12, title: 'Otra meta' }],
          page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
        });
      await settle();
      const [triggerA, triggerB] = Array.from(
        element().querySelectorAll<HTMLButtonElement>('app-goal-card .card-actions button'),
      ).filter(b => b.textContent?.trim() === 'Publicar meta');

      // A: opened and dismissed, so focus sits on A's button.
      triggerA.focus();
      triggerA.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
      triggerA.click();
      fixture.detectChanges();
      buttonIn('generic-confirm-modal', 'Volver').click();
      await settle();
      expect(document.activeElement).toBe(triggerA);

      // B: a pointer click that Safari would not focus; A still holds focus.
      triggerB.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
      triggerB.click();
      fixture.detectChanges();
      buttonIn('generic-confirm-modal', 'Volver').click();
      await settle();

      expect(document.activeElement).toBe(triggerB);
    });
    it('keeps focus on the results region while the confirmed request is pending', async () => {
      await loadList();
      const trigger = buttonIn('app-goal-card', 'Publicar meta');
      trigger.focus();
      trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
      trigger.click();
      fixture.detectChanges();

      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      await settle();
      const results = element().querySelector('.goals-results');
      expect(trigger.disabled).toBe(true);
      expect(document.activeElement).toBe(results);

      http
        .expectOne(`${GOALS_BASE_URL}/${DRAFT_ID}/publish`)
        .flush({}, { status: 500, statusText: 'Server Error' });
      await settle();
      expect(document.activeElement).toBe(trigger);
    });

    it('leaves focus on the results region when the pending request succeeds', async () => {
      await loadList();
      openPublishFromCard();
      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      await settle();
      expect(document.activeElement).toBe(element().querySelector('.goals-results'));

      http.expectOne(`${GOALS_BASE_URL}/${DRAFT_ID}/publish`).flush({});
      fixture.detectChanges();
      http
        .expectOne(r => isGoalsPageRequest(r))
        .flush({
          content: [sampleGoals[0]],
          page: { size: 12, number: 0, totalElements: 1, totalPages: 1 },
        });
      await settle();
      expect(document.activeElement).toBe(element().querySelector('.goals-results'));
    });
  });

  it('renders the editor drawer with a return link to the goals list and reloads on close', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne(r => isGoalsPageRequest(r))
      .flush({
        content: sampleGoals,
        page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
      });
    await settle();

    const drawer = fixture.debugElement.query(By.directive(ManageEditorDrawerComponent));
    expect(drawer).not.toBeNull();
    const drawerComponent = drawer.componentInstance as ManageEditorDrawerComponent;
    expect(drawerComponent.closeLink()).toEqual(['/courses', 'C1', 'market', 'goals']);
    expect(drawerComponent.showKindChips()).toBe(false);

    fixture.componentInstance.onDrawerClosed();
    fixture.detectChanges();

    const reload = http.expectOne(r => isGoalsPageRequest(r));
    reload.flush({
      content: sampleGoals,
      page: { size: 12, number: 0, totalElements: 2, totalPages: 1 },
    });
    await settle();
  });
});

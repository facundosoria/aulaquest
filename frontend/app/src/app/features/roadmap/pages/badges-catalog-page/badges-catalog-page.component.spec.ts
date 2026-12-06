import { Signal, WritableSignal, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { Subject, finalize, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuthService } from '../../../../core/auth/auth.service';
import { BadgesDataPort } from '../../data-access/badges/badges-data.port';
import {
  BadgeCatalog,
  BadgeCriterion,
  BadgeIconTier,
  BadgeType,
  describeBadge,
} from '../../data-access/badges/badges.models';
import { BadgesApiError } from '../../data-access/badges-http/http-badges.adapter';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { RoadmapRoleService } from '../../data-access/session/roadmap-role.service';
import {
  RecoveryEventsService,
  type RecoveryStreamEvent,
} from '../../data-access/recovery/recovery-events.service';
import { BADGE_ICONS } from '../../ui/badge-icons/badge-icons';
import { GENERIC_ICONS } from '../../ui/badge-icons/generic-icons';
import { BadgesCatalogPageComponent } from './badges-catalog-page.component';
import { PermissionsService } from '../../../../core/services/permissions.service';

/** Every capability granted except the badge catalogue when a test turns it off. */
let canManageBadges = true;
const permissionsStub = {
  can: (capability: string): boolean => capability !== 'manageBadges' || canManageBadges,
};

interface BadgesCatalogInternals {
  store: RoadmapStore;
  nodeComboOptions: Signal<
    { value: string; label: string; description?: string; badge?: string }[]
  >;
  retry: () => void;
  badges: Signal<BadgeCatalog[]>;
  loading: Signal<boolean>;
  loadError: Signal<boolean>;
  showForm: WritableSignal<boolean>;
  saving: Signal<boolean>;
  name: WritableSignal<string>;
  iconSel: WritableSignal<string | null>;
  iconTierSel: WritableSignal<BadgeIconTier | null>;
  type: WritableSignal<BadgeType>;
  criterion: WritableSignal<BadgeCriterion | null>;
  valueCriterion: WritableSignal<number | null>;
  ruleLocked: Signal<boolean>;
  repeatedRule: Signal<BadgeCatalog | null>;
  repeatedRuleText: Signal<string>;
  statsOpen: WritableSignal<boolean>;
  showHidden: WritableSignal<boolean>;
  hiddenCount: Signal<number>;
  changeVisibility: (badge: BadgeCatalog, hidden: boolean) => void;
  requestVisibility: (badge: BadgeCatalog) => void;
  confirmHide: () => void;
  hideTarget: WritableSignal<BadgeCatalog | null>;
  changingVisibility: Signal<boolean>;
  visibilityErrorKey: Signal<string | null>;
  valueInvalid: Signal<boolean>;
  valueError: Signal<string>;
  createSuggested: () => void;
  openSuggested: () => void;
  openDetail: (badge: BadgeCatalog) => void;
  detailOpen: WritableSignal<boolean>;
  view: WritableSignal<'cards' | 'list'>;
  closeSuggested: () => void;
  toggleSuggested: (key: string, checked: boolean) => void;
  setSuggestedValue: (key: string, value: string) => void;
  pickAllSuggested: (all: boolean) => void;
  suggestedPanelOpen: Signal<boolean>;
  suggestedPicked: Signal<ReadonlySet<string>>;
  suggestedCount: Signal<number>;
  suggestedAvailable: Signal<number>;
  suggestedItems: Signal<
    {
      key: string;
      exists: boolean;
      name: string;
      rule: string;
      value: number | null;
      error: string;
    }[]
  >;
  suggestedSelectionValid: Signal<boolean>;
  suggestedOutcome: Signal<{ tone: string; title: string; message: string } | null>;
  valueHint: Signal<string>;
  nodeId: WritableSignal<string | null>;
  query: WritableSignal<string>;
  categoryFilter: WritableSignal<'PROGRESS' | 'PERFORMANCE' | 'NODES' | ''>;
  sort: WritableSignal<string>;
  clearFilters: () => void;
  visibleBadges: Signal<BadgeCatalog[]>;
  originFilter: WritableSignal<'TEACHER' | 'SYSTEM' | ''>;
  rewardOptions: Signal<{ value: string; label: string }[]>;
  rewardKind: Signal<string | null>;
  changeReward: (value: string) => void;
  formDirty: Signal<boolean>;
  discardOpen: WritableSignal<boolean>;
  requestClose: () => void;
  confirmDiscard: () => void;
  criteria: BadgeCriterion[];
  ruleSentence: Signal<string>;
  previewBadges: Signal<{ label: string; description?: string }[]>;
  submit: (e: Event) => void;
  editing: Signal<BadgeCatalog | null>;
  description: WritableSignal<string>;
  startEdit: (badge: BadgeCatalog) => void;
  cancelForm: () => void;
  formValid: Signal<boolean>;
  icon: (i: BadgeCatalog) => unknown;
  removing: Signal<BadgeCatalog | null>;
  confirmOpen: WritableSignal<boolean>;
  deleting: Signal<boolean>;
  removeErrorKey: Signal<string | null>;
  askRemove: (badge: BadgeCatalog) => void;
  confirmRemove: () => void;
  cancelRemove: () => void;
}

interface BadgesDataPortMock {
  catalogResource: BadgesDataPort['catalogResource'];
  getCatalog: ReturnType<typeof vi.fn>;
  create: ReturnType<typeof vi.fn>;
  update: ReturnType<typeof vi.fn>;
  remove: ReturnType<typeof vi.fn>;
  getStudentBadges: ReturnType<typeof vi.fn>;
  getLevelCount: ReturnType<typeof vi.fn>;
  getStats: ReturnType<typeof vi.fn>;
  setHidden: ReturnType<typeof vi.fn>;
}

describe('BadgesCatalogPageComponent', () => {
  let harness: RouterTestingHarness;
  let component: BadgesCatalogPageComponent;
  let badgesDataMock: BadgesDataPortMock;
  let storeCourseCohortIdSpy: ReturnType<typeof vi.fn>;
  let emitBadgeEvent: (payload: unknown) => void;

  const COURSE_ID = 'cohort-abc-123';
  const SAMPLE_BADGE: BadgeCatalog = {
    badgeId: 'b-1',
    code: 'GENERIC_STAR',
    name: 'Pionero',
    description: 'Insignia inicial',
    type: 'CROSS_CUTTING',
    origin: 'TEACHER',
    criterion: 'MIN_XP',
    valueCriterion: 100,
  };

  async function setup(
    initialBadges = [SAMPLE_BADGE],
    role: 'TEACHER' | 'STUDENT' = 'TEACHER',
  ): Promise<void> {
    emitBadgeEvent = () => undefined;
    badgesDataMock = {
      catalogResource: BadgesDataPort.prototype.catalogResource,
      getCatalog: vi.fn(() => of(initialBadges)),
      create: vi.fn(() => of(SAMPLE_BADGE)),
      update: vi.fn(() => of(SAMPLE_BADGE)),
      remove: vi.fn(() => of(undefined)),
      getStudentBadges: vi.fn(() => of({ earned: [], pending: [] })),
      getLevelCount: vi.fn(() => of(10)),
      getStats: vi.fn(() => of([{ badgeId: 'b-1', earned: 2, totalStudents: 5 }])),
      setHidden: vi.fn(() => of(SAMPLE_BADGE)),
    };

    const roleServiceMock = {
      role: signal<'TEACHER' | 'STUDENT'>(role),
    };

    storeCourseCohortIdSpy = vi.fn(() => 'fallback-should-not-be-called');
    const storeMock = {
      courseCohortId: storeCourseCohortIdSpy,
      sections: signal([]),
      roadmapStatus: signal<'ready' | 'error' | 'loading'>('ready'),
      open: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [BadgesCatalogPageComponent],
      providers: [
        { provide: PermissionsService, useValue: permissionsStub },
        {
          provide: RecoveryEventsService,
          useValue: {
            subscribe: vi.fn(
              (
                _courseId: string,
                listener: (type: RecoveryStreamEvent, payload: unknown) => void,
              ) => {
                emitBadgeEvent = payload => listener('badges_changed', payload);
                return vi.fn();
              },
            ),
          },
        },
        provideRouter([
          { path: 'roadmap/badges/:id', component: BadgesCatalogPageComponent },
          { path: 'badges/:id', component: BadgesCatalogPageComponent },
          { path: 'badges', component: BadgesCatalogPageComponent },
        ]),
        provideSpanishI18n(),
        { provide: BadgesDataPort, useValue: badgesDataMock },
        { provide: RoadmapRoleService, useValue: roleServiceMock },
        { provide: RoadmapStore, useValue: storeMock },
        {
          provide: AuthService,
          useValue: { currentUser: signal({ id: 'student-1' }) },
        },
      ],
    }).compileComponents();

    harness = await RouterTestingHarness.create();
  }

  describe('as a student («Mis insignias»)', () => {
    it('shows their own badges instead of the catalog, which it never asks for', async () => {
      await setup([SAMPLE_BADGE], 'STUDENT');
      await harness.navigateByUrl(`/roadmap/badges/${COURSE_ID}`);
      harness.detectChanges();
      const page = harness.routeNativeElement!;

      expect(badgesDataMock.getCatalog).not.toHaveBeenCalled();
      expect(page.querySelector('app-student-badges')).not.toBeNull();
      expect(page.textContent).toContain('Mis insignias');
      expect(page.textContent).not.toContain('Pionero');
    });

    it('refreshes own badges from the course event in the page container', async () => {
      await setup([SAMPLE_BADGE], 'STUDENT');
      await harness.navigateByUrl(`/roadmap/badges/${COURSE_ID}`);
      harness.detectChanges();
      const calls = badgesDataMock.getStudentBadges.mock.calls.length;

      emitBadgeEvent({ change: 'awarded', student_id: 'student-2' });
      await harness.fixture.whenStable();
      expect(badgesDataMock.getStudentBadges).toHaveBeenCalledTimes(calls);

      emitBadgeEvent({ change: 'awarded', student_id: 'student-1' });
      await harness.fixture.whenStable();
      expect(badgesDataMock.getStudentBadges).toHaveBeenCalledTimes(calls + 1);
    });

    it('refreshes own badges from a badge event of the student stream, which has no student_id', async () => {
      await setup([SAMPLE_BADGE], 'STUDENT');
      await harness.navigateByUrl(`/roadmap/badges/${COURSE_ID}`);
      harness.detectChanges();
      const calls = badgesDataMock.getStudentBadges.mock.calls.length;

      emitBadgeEvent({ change: 'awarded' });
      await harness.fixture.whenStable();
      expect(badgesDataMock.getStudentBadges).toHaveBeenCalledTimes(calls + 1);

      emitBadgeEvent({ change: 'catalog' });
      await harness.fixture.whenStable();
      expect(badgesDataMock.getStudentBadges).toHaveBeenCalledTimes(calls + 2);
    });

    it('has an info button beside the title that says what the badges are for', async () => {
      await setup([SAMPLE_BADGE], 'STUDENT');
      await harness.navigateByUrl(`/roadmap/badges/${COURSE_ID}`);
      harness.detectChanges();

      const title = harness.routeNativeElement!.querySelector('.title-line');
      const hint = title?.querySelector('app-help-hint');

      expect(hint).not.toBeNull();
      expect(hint?.querySelector('button')?.getAttribute('aria-label')).toContain(
        'Para qué sirven las insignias',
      );
    });

    it('gives the teacher the same info button beside the title of the catalog', async () => {
      await setup([SAMPLE_BADGE], 'TEACHER');
      await harness.navigateByUrl(`/roadmap/badges/${COURSE_ID}`);
      harness.detectChanges();

      const hint = harness.routeNativeElement!.querySelector('.catalog-title app-help-hint');

      expect(hint?.querySelector('button')?.getAttribute('aria-label')).toContain(
        'Para qué sirven las insignias',
      );
    });

    it('explains the suggested badges in their dialog and the statistics in their section', async () => {
      await setup([SAMPLE_BADGE], 'TEACHER');
      await harness.navigateByUrl(`/roadmap/badges/${COURSE_ID}`);
      harness.detectChanges();
      const root = harness.routeNativeElement!;

      const suggestedButton = [
        ...root.querySelectorAll<HTMLButtonElement>('.badge-actions button'),
      ].find(button => button.textContent?.includes('Insignias sugeridas'));
      suggestedButton?.click();
      harness.detectChanges();

      const label = (selector: string): string | null | undefined =>
        root.querySelector(`${selector} app-help-hint button`)?.getAttribute('aria-label');
      expect(label('.suggested-tools')).toBe('Ayuda: Insignias sugeridas');
      expect(label('.catalog-stats')).toBe('Ayuda: Estadísticas de las insignias');
    });

    it('delegates the back link to the shell instead of rendering a duplicate inside the page', async () => {
      await setup([SAMPLE_BADGE], 'STUDENT');
      await harness.navigateByUrl(`/roadmap/badges/${COURSE_ID}`);
      harness.detectChanges();

      expect(harness.routeNativeElement!.querySelector('a.back')).toBeNull();
    });

    it('a teacher without the badge catalogue (the GESTOR pack) sends no request', async () => {
      canManageBadges = false;
      await setup([SAMPLE_BADGE], 'TEACHER');
      await harness.navigateByUrl(`/roadmap/badges/${COURSE_ID}`);
      harness.detectChanges();
      canManageBadges = true;

      expect(badgesDataMock.getCatalog).not.toHaveBeenCalled();
      expect(harness.routeNativeElement!.textContent).not.toContain('Pionero');
    });

    it('the professor still sees the catalog', async () => {
      await setup([SAMPLE_BADGE], 'TEACHER');
      await harness.navigateByUrl(`/roadmap/badges/${COURSE_ID}`);
      harness.detectChanges();
      const page = harness.routeNativeElement!;

      expect(page.querySelector('app-student-badges')).toBeNull();
      expect(page.textContent).toContain('Pionero');
    });
  });

  it('loads catalog reading course from real route badges/:id on init', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    expect(badgesDataMock.getCatalog).toHaveBeenCalledWith(COURSE_ID);
    const comp = component as unknown as BadgesCatalogInternals;
    expect(comp.badges().length).toBe(1);
    expect(comp.badges()[0].name).toBe('Pionero');

    const compiled = harness.routeNativeElement!;
    expect(compiled.textContent).toContain('Pionero');
    expect(compiled.textContent).toContain('1 en total');
  });

  it('shows error state and does NOT call store fallback when route has no id', async () => {
    await setup();
    component = await harness.navigateByUrl('/badges', BadgesCatalogPageComponent);
    harness.detectChanges();

    expect(badgesDataMock.getCatalog).not.toHaveBeenCalled();
    expect(storeCourseCohortIdSpy).not.toHaveBeenCalled();

    const comp = component as unknown as BadgesCatalogInternals;
    expect(comp.loadError()).toBe(true);

    const compiled = harness.routeNativeElement!;
    expect(compiled.textContent).toContain('No se pudo cargar el catálogo');
    expect(compiled.textContent).toContain('Reintentar');
    expect(compiled.textContent).not.toContain('en total');
  });

  it('shows error state with retry on 403 or 500 error instead of empty state', async () => {
    await setup();
    badgesDataMock.getCatalog.mockReturnValue(
      throwError(() => new BadgesApiError('getCatalog', 403, 'course.not-owner', 'Forbidden')),
    );

    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    const comp = component as unknown as BadgesCatalogInternals;
    expect(comp.loadError()).toBe(true);
    expect(comp.badges().length).toBe(0);

    const compiled = harness.routeNativeElement!;
    expect(compiled.textContent).toContain('No se pudo cargar el catálogo');
    expect(compiled.textContent).toContain('Reintentar');
    expect(compiled.textContent).not.toContain('Todavía no hay insignias creadas');
  });

  it('retries the roadmap nodes along with the badge catalog after a failed read', async () => {
    await setup();
    badgesDataMock.getCatalog.mockReturnValue(throwError(() => new Error('offline')));
    const store = TestBed.inject(RoadmapStore);
    (store.roadmapStatus as WritableSignal<string>).set('error');
    const openRoadmap = vi.spyOn(store, 'open');
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect((component as unknown as BadgesCatalogInternals).store).toBe(store);
    expect(openRoadmap).toHaveBeenCalledWith(COURSE_ID);
    openRoadmap.mockClear();
    badgesDataMock.getCatalog.mockReturnValue(of([SAMPLE_BADGE]));
    const retry = Array.from(
      harness.routeNativeElement!.querySelectorAll<HTMLButtonElement>('button'),
    ).find(button => button.textContent?.includes('Reintentar'));
    expect(retry).toBeDefined();
    retry?.click();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(openRoadmap).toHaveBeenCalledWith(COURSE_ID);
    const page = component as unknown as BadgesCatalogInternals;
    expect(page.loadError()).toBe(false);
    expect(page.badges()).toEqual([SAMPLE_BADGE]);
  });

  it('retries only the failed catalog, exposes loading, and ignores repeated retry while pending', async () => {
    await setup();
    badgesDataMock.getCatalog.mockReturnValue(throwError(() => new Error('offline')));
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    await harness.fixture.whenStable();
    const page = component as unknown as BadgesCatalogInternals;
    expect(page.loadError()).toBe(true);
    expect(page.loading()).toBe(false);
    const openRoadmap = vi.spyOn(TestBed.inject(RoadmapStore), 'open');
    openRoadmap.mockClear();
    const pending = new Subject<BadgeCatalog[]>();
    badgesDataMock.getCatalog.mockClear();
    badgesDataMock.getCatalog.mockReturnValue(pending);

    page.retry();
    harness.detectChanges();
    TestBed.tick();
    expect(page.loading()).toBe(true);
    expect(page.loadError()).toBe(false);
    page.retry();
    TestBed.tick();
    expect(badgesDataMock.getCatalog).toHaveBeenCalledTimes(1);
    expect(openRoadmap).not.toHaveBeenCalled();

    pending.next([SAMPLE_BADGE]);
    pending.complete();
    await harness.fixture.whenStable();
    expect(page.loading()).toBe(false);
    expect(page.loadError()).toBe(false);
    expect(page.badges()).toEqual([SAMPLE_BADGE]);
    page.retry();
    TestBed.tick();
    expect(badgesDataMock.getCatalog).toHaveBeenCalledTimes(1);
  });

  it('recovers failed node options through the rendered retry without hiding a healthy catalog', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    await harness.fixture.whenStable();
    const store = TestBed.inject(RoadmapStore);
    const status = store.roadmapStatus as WritableSignal<string>;
    const openRoadmap = vi.spyOn(store, 'open');
    openRoadmap.mockClear();
    badgesDataMock.getCatalog.mockClear();
    status.set('error');
    harness.detectChanges();
    const root = harness.routeNativeElement!;
    const retry = root.querySelector<HTMLButtonElement>('#badge-node-options-error button');
    expect(retry?.textContent).toContain('Reintentar');
    expect(root.textContent).toContain('Pionero');
    expect(root.textContent).not.toContain('No se pudo cargar el catálogo');
    openRoadmap.mockImplementation(() => status.set('loading'));

    retry!.click();
    retry!.click();
    harness.detectChanges();
    expect(openRoadmap).toHaveBeenCalledTimes(1);
    expect(openRoadmap).toHaveBeenCalledWith(COURSE_ID);
    expect(badgesDataMock.getCatalog).not.toHaveBeenCalled();
    expect(root.querySelector('#badge-node-options-error')).toBeNull();
    expect(root.querySelector('#badge-node-options-loading[aria-busy="true"]')).not.toBeNull();
    expect(root.textContent).toContain('Pionero');

    status.set('ready');
    harness.detectChanges();
    expect(root.querySelector('#badge-node-options-error')).toBeNull();
    expect(root.querySelector('#badge-node-options-loading')).toBeNull();
    expect((component as unknown as BadgesCatalogInternals).badges()).toEqual([SAMPLE_BADGE]);
  });

  it('offers the node retry again after another failed graph read', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    await harness.fixture.whenStable();
    const status = TestBed.inject(RoadmapStore).roadmapStatus as WritableSignal<string>;
    status.set('loading');
    harness.detectChanges();
    expect(harness.routeNativeElement!.querySelector('#badge-node-options-error')).toBeNull();
    status.set('error');
    harness.detectChanges();
    expect(
      harness.routeNativeElement!.querySelector('#badge-node-options-error button'),
    ).not.toBeNull();
    expect(harness.routeNativeElement!.textContent).toContain('Pionero');
  });

  it.each(['success', 'error'] as const)(
    'ignores a late %s from a retry after changing course on the reused page',
    async lateResult => {
      await setup();
      badgesDataMock.getCatalog.mockReturnValue(throwError(() => new Error('offline')));
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      await harness.fixture.whenStable();
      const pending = new Subject<BadgeCatalog[]>();
      let cancelled = false;
      badgesDataMock.getCatalog.mockReturnValue(
        pending.pipe(
          finalize(() => {
            cancelled = true;
          }),
        ),
      );
      const page = component as unknown as BadgesCatalogInternals;
      page.retry();
      TestBed.tick();
      expect(page.loading()).toBe(true);

      const newer = { ...SAMPLE_BADGE, badgeId: 'new-course-badge', name: 'New course' };
      badgesDataMock.getCatalog.mockReturnValue(of([newer]));
      const reused = await harness.navigateByUrl('/badges/new-course', BadgesCatalogPageComponent);
      await harness.fixture.whenStable();
      expect(reused).toBe(component);
      expect(cancelled).toBe(true);
      if (lateResult === 'error') pending.error(new Error('stale error'));
      else {
        pending.next([SAMPLE_BADGE]);
        pending.complete();
      }
      TestBed.tick();
      expect(page.badges()).toEqual([newer]);
      expect(page.loading()).toBe(false);
      expect(page.loadError()).toBe(false);
    },
  );

  it('does not open the roadmap on retry for TEACHER at /badges, a route without a course', async () => {
    await setup([], 'TEACHER');
    const openRoadmap = vi.spyOn(TestBed.inject(RoadmapStore), 'open');
    component = await harness.navigateByUrl('/badges', BadgesCatalogPageComponent);
    const page = component as unknown as BadgesCatalogInternals;
    expect(page.store).toBe(TestBed.inject(RoadmapStore));
    page.retry();
    await harness.fixture.whenStable();
    expect(openRoadmap).not.toHaveBeenCalled();
    expect(badgesDataMock.getCatalog).not.toHaveBeenCalled();
  });

  it('opens the roadmap of the course once for a STUDENT, to name the node of a badge, and never asks for the catalog', async () => {
    await setup([], 'STUDENT');
    const openRoadmap = vi.spyOn(TestBed.inject(RoadmapStore), 'open');
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    const page = component as unknown as BadgesCatalogInternals;
    page.retry();
    await harness.fixture.whenStable();
    expect(openRoadmap).toHaveBeenCalledTimes(1);
    expect(openRoadmap).toHaveBeenCalledWith(COURSE_ID);
    expect(badgesDataMock.getCatalog).not.toHaveBeenCalled();
  });

  it('does not reuse the previous course when retrying a route without an id', async () => {
    await setup();
    const store = TestBed.inject(RoadmapStore);
    const openRoadmap = vi.spyOn(store, 'open');
    await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    await harness.fixture.whenStable();
    expect(openRoadmap).toHaveBeenCalledWith(COURSE_ID);
    openRoadmap.mockClear();
    badgesDataMock.getCatalog.mockClear();

    component = await harness.navigateByUrl('/badges', BadgesCatalogPageComponent);
    const page = component as unknown as BadgesCatalogInternals;
    page.retry();
    await harness.fixture.whenStable();

    expect(openRoadmap).not.toHaveBeenCalled();
    expect(badgesDataMock.getCatalog).not.toHaveBeenCalled();
    expect(page.loadError()).toBe(true);
  });

  it('refreshes the catalog without reopening the roadmap on a regular reload', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    await harness.fixture.whenStable();
    const openRoadmap = vi.spyOn(TestBed.inject(RoadmapStore), 'open');
    openRoadmap.mockClear();
    badgesDataMock.getCatalog.mockClear();
    component.load();
    await harness.fixture.whenStable();
    expect(openRoadmap).not.toHaveBeenCalled();
    expect(badgesDataMock.getCatalog).toHaveBeenCalledWith(COURSE_ID);
  });

  it('shows empty state when catalog returns 0 badges without error', async () => {
    await setup([]);
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    const comp = component as unknown as BadgesCatalogInternals;
    expect(comp.loadError()).toBe(false);
    expect(comp.badges().length).toBe(0);

    const compiled = harness.routeNativeElement!;
    expect(compiled.textContent).toContain('Todavía no hay insignias creadas');
    expect(compiled.textContent).not.toContain('No se pudo cargar el catálogo');
  });

  it('resolves icon for uppercase BADGE_LEVEL_UP correctly via normalized lowercase lookup', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    const comp = component as unknown as BadgesCatalogInternals;

    const icon = comp.icon({
      badgeId: 'b-lvl',
      code: 'BADGE_LEVEL_UP',
      name: 'Nivel Up',
      description: 'Desc',
      type: 'CROSS_CUTTING',
      origin: 'SYSTEM',
    });

    expect(icon).toEqual(BADGE_ICONS['badge_level_up']);
  });

  it('draws the streak badge with its own flame icon, not the generic star (HU-73, T-73.6)', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    const comp = component as unknown as BadgesCatalogInternals;

    const icon = comp.icon({
      badgeId: 'b-streak',
      code: 'badge_streak_flame',
      name: 'Constancia',
      description: 'Racha máxima alcanzada',
      type: 'CROSS_CUTTING',
      origin: 'SYSTEM',
      criterion: 'MAX_STREAK',
    });

    // Registered in BADGE_ICONS, so the catalog no longer falls back to generic_star (the evidence
    // the test plan looks for).
    expect(icon).toEqual(BADGE_ICONS['badge_streak_flame']);
    expect(icon).not.toEqual(GENERIC_ICONS['generic_star']);
  });

  it('re-fetches catalog when route :id parameter changes', async () => {
    await setup();
    await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    expect(badgesDataMock.getCatalog).toHaveBeenCalledWith(COURSE_ID);

    await harness.navigateByUrl('/badges/other-course-789', BadgesCatalogPageComponent);
    expect(badgesDataMock.getCatalog).toHaveBeenCalledWith('other-course-789');
  });

  it('creates badge and refreshes catalog upon successful submission', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    const comp = component as unknown as BadgesCatalogInternals;
    comp.showForm.set(true);
    comp.name.set('Nueva Medalla');
    comp.iconSel.set('GENERIC_GEM');
    comp.type.set('CROSS_CUTTING');
    comp.criterion.set('FIRST_ON_NODE');
    harness.detectChanges();

    const fakeEvent = new Event('submit');
    comp.submit(fakeEvent);

    expect(badgesDataMock.create).toHaveBeenCalledWith(COURSE_ID, {
      name: 'Nueva Medalla',
      icon: 'GENERIC_GEM',
      type: 'CROSS_CUTTING',
      criterion: 'FIRST_ON_NODE',
      valueCriterion: undefined,
      nodeId: undefined,
    });
    expect(comp.saving()).toBe(false);
    expect(comp.showForm()).toBe(false);
  });

  const SYSTEM_BADGE: BadgeCatalog = {
    badgeId: 'sys-1',
    code: 'badge_first_try',
    name: 'Primer intento',
    description: 'Insignia del sistema',
    type: 'CROSS_CUTTING',
    origin: 'SYSTEM',
  };

  describe('actions in the detail of a badge', () => {
    const detailButtons = async (badge: BadgeCatalog): Promise<string[]> => {
      await setup([badge], 'TEACHER');
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      const comp = component as unknown as BadgesCatalogInternals;
      comp.openDetail(badge);
      harness.detectChanges();
      return [...harness.routeNativeElement!.querySelectorAll('.detail-actions button')].map(
        button => button.textContent?.trim() ?? '',
      );
    };

    it('lets the teacher edit or delete a badge of the course', async () => {
      expect(await detailButtons(SAMPLE_BADGE)).toEqual(['Editar', 'Eliminar']);
    });

    it('lets the teacher hide a badge of the platform', async () => {
      expect(await detailButtons(SYSTEM_BADGE)).toEqual(['Ocultar']);
    });
  });

  describe('rows of the list', () => {
    const openList = async (): Promise<BadgesCatalogInternals> => {
      await setup([SYSTEM_BADGE], 'TEACHER');
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      const comp = component as unknown as BadgesCatalogInternals;
      comp.view.set('list');
      harness.detectChanges();
      return comp;
    };

    it('opens the detail from a click anywhere on the row', async () => {
      const comp = await openList();

      harness
        .routeNativeElement!.querySelector<HTMLElement>('.catalog-table td:nth-child(3)')!
        .click();
      harness.detectChanges();

      expect(comp.detailOpen()).toBe(true);
    });

    it('does not open the detail when the click is on the action of the row', async () => {
      const comp = await openList();

      harness
        .routeNativeElement!.querySelector<HTMLElement>('.catalog-row-actions button')!
        .click();
      harness.detectChanges();

      expect(comp.detailOpen()).toBe(false);
    });
  });

  it('opens the detail of a badge with how it is earned, and goes from there to its editor', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();
    const comp = component as unknown as BadgesCatalogInternals;

    comp.openDetail(SAMPLE_BADGE);
    harness.detectChanges();

    const detail = harness.routeNativeElement!.querySelector('.detail')?.textContent ?? '';
    expect(comp.detailOpen()).toBe(true);
    expect(detail).toContain('Cómo se consigue');

    const edit = [
      ...harness.routeNativeElement!.querySelectorAll<HTMLElement>('.detail-actions button'),
    ].find(b => b.textContent?.includes('Editar'));
    expect(edit).toBeDefined();
    edit!.click();
    harness.detectChanges();

    expect(comp.detailOpen()).toBe(false);
    expect(comp.editing()).toEqual(SAMPLE_BADGE);
  });

  it('lists each node with its unit on a second line, not as a chip on the same row', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    const page = component as unknown as BadgesCatalogInternals;
    (TestBed.inject(RoadmapStore).sections as unknown as WritableSignal<unknown[]>).set([
      {
        name: 'Unidad de introducción a las bases de datos relacionales',
        activities: [{ id: 'n-1', name: 'Diseño del modelo entidad-relación de una biblioteca' }],
      },
    ]);

    expect(page.nodeComboOptions()).toEqual([
      {
        value: 'n-1',
        label: 'Diseño del modelo entidad-relación de una biblioteca',
        description: 'Unidad de introducción a las bases de datos relacionales',
      },
    ]);
  });

  it('sends the metal the teacher painted a simple icon with', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    const comp = component as unknown as BadgesCatalogInternals;
    comp.showForm.set(true);
    comp.name.set('Oro puro');
    comp.iconSel.set('generic_gem');
    comp.iconTierSel.set('GOLD');
    comp.type.set('CROSS_CUTTING');
    comp.criterion.set('FIRST_ON_NODE');
    harness.detectChanges();

    comp.submit(new Event('submit'));

    expect(badgesDataMock.create).toHaveBeenCalledWith(
      COURSE_ID,
      expect.objectContaining({ icon: 'generic_gem', iconTier: 'GOLD' }),
    );
  });

  it('sends the metal also with the art of the system badges: the color is for every icon', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    const comp = component as unknown as BadgesCatalogInternals;
    comp.showForm.set(true);
    comp.name.set('Trofeo');
    comp.iconSel.set('badge_milestone_xp_gold');
    comp.iconTierSel.set('RUBY');
    comp.type.set('CROSS_CUTTING');
    comp.criterion.set('FIRST_ON_NODE');
    harness.detectChanges();

    comp.submit(new Event('submit'));

    expect(badgesDataMock.create).toHaveBeenCalledWith(
      COURSE_ID,
      expect.objectContaining({ icon: 'badge_milestone_xp_gold', iconTier: 'RUBY' }),
    );
  });

  it('creates a badge from the MAX_STREAK criterion, sending the streak days the teacher typed (T-73.6)', async () => {
    await setup();
    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    const comp = component as unknown as BadgesCatalogInternals;
    comp.showForm.set(true);
    comp.name.set('Constancia');
    comp.iconSel.set('GENERIC_LIGHTNING');
    comp.type.set('CROSS_CUTTING');
    comp.criterion.set('MAX_STREAK');
    comp.valueCriterion.set(7);
    harness.detectChanges();

    // The "value" field states its unit (days): a bare 7 would be ambiguous.
    expect(comp.valueHint()).toContain('Días');

    comp.submit(new Event('submit'));

    expect(badgesDataMock.create).toHaveBeenCalledWith(COURSE_ID, {
      name: 'Constancia',
      icon: 'GENERIC_LIGHTNING',
      type: 'CROSS_CUTTING',
      criterion: 'MAX_STREAK',
      valueCriterion: 7,
      nodeId: undefined,
    });
  });

  it('displays role=alert error and keeps form open when create fails with conflict 409', async () => {
    await setup();
    badgesDataMock.create = vi.fn(() =>
      throwError(() => new BadgesApiError('create', 409, 'badge.duplicate-name', 'Duplicate name')),
    );

    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    const comp = component as unknown as BadgesCatalogInternals;
    comp.showForm.set(true);
    comp.name.set('Repetida');
    comp.iconSel.set('GENERIC_STAR');
    comp.type.set('CROSS_CUTTING');
    comp.criterion.set('FIRST_ON_NODE');
    harness.detectChanges();

    comp.submit(new Event('submit'));
    harness.detectChanges();

    expect(comp.saving()).toBe(false);
    expect(comp.showForm()).toBe(true);

    const el = harness.routeNativeElement!;
    const alertEl = el.querySelector('[role="alert"]');
    expect(alertEl).toBeTruthy();
    expect(alertEl?.textContent).toContain('Ya existe una insignia con este nombre en el curso.');
  });

  it('on 409 marks the name field invalid, links it to the error and moves focus to it', async () => {
    await setup();
    badgesDataMock.create = vi.fn(() =>
      throwError(() => new BadgesApiError('create', 409, 'badge.duplicate-name', 'Duplicate name')),
    );

    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    const comp = component as unknown as BadgesCatalogInternals;
    comp.showForm.set(true);
    comp.name.set('Repetida');
    comp.iconSel.set('GENERIC_STAR');
    comp.criterion.set('FIRST_ON_NODE');
    harness.detectChanges();

    comp.submit(new Event('submit'));
    harness.detectChanges();

    const nameInput =
      harness.routeNativeElement!.querySelector<HTMLInputElement>('input[name="nombre"]');
    expect(nameInput?.getAttribute('aria-invalid')).toBe('true');
    // The kit field links the input to its own error message, which repeats the rejection.
    const describedBy = nameInput?.getAttribute('aria-describedby') ?? '';
    const description = describedBy
      .split(' ')
      .map(id => document.getElementById(id)?.textContent ?? '')
      .join(' ');
    expect(description).toContain('Ya existe una insignia con este nombre en el curso.');
    expect(document.activeElement).toBe(nameInput);
  });

  it('displays error message when create fails with 403 forbidden', async () => {
    await setup();
    badgesDataMock.create = vi.fn(() =>
      throwError(() => new BadgesApiError('create', 403, 'course.not-owner', 'Forbidden')),
    );

    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    const comp = component as unknown as BadgesCatalogInternals;
    comp.showForm.set(true);
    comp.name.set('Ajena');
    comp.iconSel.set('GENERIC_STAR');
    comp.type.set('CROSS_CUTTING');
    comp.criterion.set('FIRST_ON_NODE');
    harness.detectChanges();

    comp.submit(new Event('submit'));
    harness.detectChanges();

    expect(comp.saving()).toBe(false);
    const el = harness.routeNativeElement!;
    expect(el.querySelector('[role="alert"]')?.textContent).toContain(
      'No tenés permisos de edición en este curso.',
    );
    expect(el.querySelector('input[name="nombre"]')?.hasAttribute('aria-invalid')).toBe(false);
  });

  it('shows the generic message instead of the raw error for unexpected failures', async () => {
    await setup();
    badgesDataMock.create = vi.fn(() =>
      throwError(() => new Error('Http failure 500 at /api/...')),
    );

    component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
    harness.detectChanges();

    const comp = component as unknown as BadgesCatalogInternals;
    comp.showForm.set(true);
    comp.name.set('Otra');
    comp.iconSel.set('GENERIC_STAR');
    comp.criterion.set('FIRST_ON_NODE');
    harness.detectChanges();

    comp.submit(new Event('submit'));
    harness.detectChanges();

    const text = harness.routeNativeElement!.querySelector('[role="alert"]')?.textContent;
    expect(text).toContain('No pudimos crear la insignia.');
    expect(text).not.toContain('Http failure');
  });
  describe('the sections, the filters and the way out of the form', () => {
    const PLATFORM_BADGE: BadgeCatalog = {
      badgeId: 'sys-1',
      code: 'badge_first_try',
      name: 'Primer intento',
      description: 'Insignia del sistema',
      type: 'CROSS_CUTTING',
      origin: 'SYSTEM',
    };
    const NODE_BADGE: BadgeCatalog = {
      badgeId: 'b-5',
      code: 'GENERIC_SWORD',
      name: 'Zeta',
      description: 'Completá el nodo.',
      type: 'PER_NODE',
      origin: 'TEACHER',
      criterion: 'SPECIFIC_MANDATORY_NODE',
      nodeId: 'node-1',
    };

    async function open(badges: BadgeCatalog[]): Promise<BadgesCatalogInternals> {
      await setup(badges);
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      harness.detectChanges();
      return component as unknown as BadgesCatalogInternals;
    }

    it('narrows to the badges of the course or to the ones of the platform', async () => {
      const comp = await open([PLATFORM_BADGE, SAMPLE_BADGE]);

      comp.originFilter.set('TEACHER');
      expect(comp.visibleBadges().map(b => b.badgeId)).toEqual(['b-1']);

      comp.originFilter.set('SYSTEM');
      expect(comp.visibleBadges().map(b => b.badgeId)).toEqual(['sys-1']);

      comp.originFilter.set('');
      expect(comp.visibleBadges()).toHaveLength(2);
    });

    it('shows the badges of the course and the platform together, in one list', async () => {
      const comp = await open([PLATFORM_BADGE, SAMPLE_BADGE]);
      const root = harness.routeNativeElement!;

      expect(root.querySelectorAll('.catalog-grid')).toHaveLength(1);
      expect(root.querySelectorAll('.catalog-item')).toHaveLength(2);
      expect(comp.visibleBadges()).toHaveLength(2);
    });

    it('narrows by category and clears the filters together with the search', async () => {
      const comp = await open([PLATFORM_BADGE, SAMPLE_BADGE, NODE_BADGE]);

      comp.categoryFilter.set('PROGRESS');
      expect(comp.visibleBadges().map(b => b.badgeId)).toEqual(['b-1']);
      comp.originFilter.set('SYSTEM');
      comp.query.set('xyz');
      comp.clearFilters();

      expect(comp.categoryFilter()).toBe('');
      expect(comp.originFilter()).toBe('');
      expect(comp.query()).toBe('');
      expect(comp.visibleBadges()).toHaveLength(3);
    });

    it('sorts by name, from A to Z or from Z to A', async () => {
      const comp = await open([NODE_BADGE, SAMPLE_BADGE, PLATFORM_BADGE]);

      expect(comp.visibleBadges().map(b => b.name)).toEqual(['Pionero', 'Primer intento', 'Zeta']);
      comp.sort.set('name-desc');
      expect(comp.visibleBadges().map(b => b.name)).toEqual(['Zeta', 'Primer intento', 'Pionero']);
    });

    it('offers only what a teacher can reward: XP, level, streak, ranking or finishing a node', async () => {
      const comp = await open([SAMPLE_BADGE]);

      expect(comp.rewardOptions().map(o => o.value)).toEqual([
        'MIN_XP',
        'LEVEL_REACHED',
        'MAX_STREAK',
        'ZONE_P90',
        'NODE',
      ]);
    });

    it('keeps a three-digit reward value visible in the editor control', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.showForm.set(true);
      comp.changeReward('MIN_XP');
      comp.valueCriterion.set(150);
      harness.detectChanges();

      const input = harness.routeNativeElement!.querySelector<HTMLInputElement>(
        '.field-input-number input',
      );
      expect(input?.value).toBe('150');
      expect(input?.closest('.field-input-number')?.classList.contains('field-input-number')).toBe(
        true,
      );
    });

    it('asks the ranking reward for a top percentage of 1 to 50', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.changeReward('ZONE_P90');
      comp.name.set('Élite');
      comp.iconSel.set('badge_elite_zone');

      expect(comp.rewardKind()).toBe('ZONE_P90');
      expect(comp.valueHint()).toContain('Porcentaje');
      expect(comp.formValid()).toBe(false);
      comp.valueCriterion.set(51);
      expect(comp.valueInvalid()).toBe(true);
      comp.valueCriterion.set(10);
      expect(comp.valueInvalid()).toBe(false);
      expect(comp.formValid()).toBe(true);
      expect(comp.ruleSentence()).toBe(
        'Se gana al entrar en el 10 % superior del ranking del curso (por XP).',
      );
    });

    it('turns each reward into the type and criterion the backend expects', async () => {
      const comp = await open([SAMPLE_BADGE]);

      comp.changeReward('MAX_STREAK');
      expect(comp.type()).toBe('CROSS_CUTTING');
      expect(comp.criterion()).toBe('MAX_STREAK');
      expect(comp.rewardKind()).toBe('MAX_STREAK');

      comp.changeReward('NODE');
      expect(comp.type()).toBe('PER_NODE');
      expect(comp.criterion()).toBeNull();
      expect(comp.rewardKind()).toBe('NODE');

      comp.changeReward('FIRST_ON_NODE');
      expect(comp.rewardKind()).toBe('NODE');
    });

    it('blocks saving when the rule typed already exists in the catalog', async () => {
      const comp = await open([SAMPLE_BADGE]);

      comp.changeReward('MIN_XP');
      comp.valueCriterion.set(100);

      expect(comp.repeatedRule()?.badgeId).toBe('b-1');
      expect(comp.repeatedRuleText()).toContain('«Pionero»');
      comp.name.set('Otra');
      comp.iconSel.set('generic_star');
      expect(comp.formValid()).toBe(false);

      comp.valueCriterion.set(101);
      expect(comp.repeatedRule()).toBeNull();
      expect(comp.formValid()).toBe(true);
    });

    it('lets an older badge that repeats another be edited while its rule stays', async () => {
      const twin = { ...SAMPLE_BADGE, badgeId: 'b-twin', name: 'Gemelo' };
      const comp = await open([SAMPLE_BADGE, twin]);

      comp.startEdit(twin);
      comp.name.set('Gemelo editado');

      expect(comp.repeatedRule()).toBeNull();
      expect(comp.formValid()).toBe(true);
    });

    it('does not warn for another value, another reward or an unfinished rule', async () => {
      const comp = await open([SAMPLE_BADGE, NODE_BADGE]);

      comp.changeReward('MIN_XP');
      expect(comp.repeatedRule()).toBeNull();
      comp.valueCriterion.set(200);
      expect(comp.repeatedRule()).toBeNull();
      comp.changeReward('MAX_STREAK');
      comp.valueCriterion.set(100);
      expect(comp.repeatedRule()).toBeNull();
    });

    it('does not take «complete node Y» for a repeat of «complete node X»', async () => {
      const nodeX = {
        ...NODE_BADGE,
        badgeId: 'b-x',
        type: 'CROSS_CUTTING' as const,
        nodeId: 'n-x',
      };
      const comp = await open([nodeX]);

      comp.type.set('CROSS_CUTTING');
      comp.criterion.set('SPECIFIC_MANDATORY_NODE');
      comp.nodeId.set('n-y');
      expect(comp.repeatedRule()).toBeNull();

      comp.nodeId.set('n-x');
      expect(comp.repeatedRule()?.badgeId).toBe('b-x');
    });

    it('warns when a «complete node» badge targets a node that already has a badge of a node', async () => {
      const comp = await open([NODE_BADGE]);

      comp.type.set('CROSS_CUTTING');
      comp.criterion.set('SPECIFIC_MANDATORY_NODE');
      comp.nodeId.set(NODE_BADGE.nodeId ?? null);

      expect(comp.repeatedRule()?.badgeId).toBe(NODE_BADGE.badgeId);
    });

    it('warns when the node chosen already has a badge', async () => {
      const comp = await open([NODE_BADGE]);

      comp.changeReward('NODE');
      expect(comp.repeatedRule()).toBeNull();
      comp.nodeId.set(NODE_BADGE.nodeId!);

      expect(comp.repeatedRule()?.badgeId).toBe('b-5');
    });

    it('shows a suggested badges button to the teacher', async () => {
      await open([NODE_BADGE]);
      const actions = harness.routeNativeElement!.querySelector('.badge-actions');

      expect(actions?.textContent).toContain('Insignias sugeridas');
    });

    it('keeps the suggested badges button after one is created and opens the remaining ones', async () => {
      const bronze = {
        ...SAMPLE_BADGE,
        name: 'Hito de XP · Bronce',
        valueCriterion: 800,
      };
      const comp = await open([bronze]);
      const actions = harness.routeNativeElement!.querySelector('.badge-actions');
      const suggestedButton = [...(actions?.querySelectorAll('button') ?? [])].find(button =>
        button.textContent?.includes('Insignias sugeridas'),
      );

      suggestedButton?.click();
      expect(comp.suggestedPanelOpen()).toBe(true);
      expect(comp.suggestedAvailable()).toBe(6);
      expect(comp.suggestedCount()).toBe(6);
      expect(comp.suggestedItems().find(item => item.key === 'xpBronze')?.exists).toBe(true);
      expect(comp.suggestedItems().find(item => item.key === 'xpBronze')?.rule).toContain('800 XP');
      harness.detectChanges();
      const savedValue = harness.routeNativeElement!.querySelector<HTMLInputElement>(
        '.suggested-choice generic-input input',
      );
      expect(savedValue?.value).toBe('800');
    });

    it('lets the teacher review suggested badges when all seven already exist', async () => {
      const rules = [
        ['Hito de XP · Bronce', 'MIN_XP', 600],
        ['Hito de XP · Plata', 'MIN_XP', 1800],
        ['Hito de XP · Oro', 'MIN_XP', 4200],
        ['Subiste de nivel', 'LEVEL_REACHED', 2],
        ['Constancia · 30 días', 'MAX_STREAK', 30],
        ['Constancia · 60 días', 'MAX_STREAK', 60],
        ['Constancia · 90 días', 'MAX_STREAK', 90],
      ] as const;
      const existing = rules.map(([name, criterion, valueCriterion], index) => ({
        ...SAMPLE_BADGE,
        badgeId: `suggested-${index}`,
        name,
        criterion,
        valueCriterion,
      }));
      const comp = await open(existing);
      const actions = harness.routeNativeElement!.querySelector('.badge-actions');
      const suggestedButton = [...(actions?.querySelectorAll('button') ?? [])].find(button =>
        button.textContent?.includes('Insignias sugeridas'),
      );

      suggestedButton?.click();
      harness.detectChanges();

      expect(comp.suggestedPanelOpen()).toBe(true);
      expect(comp.suggestedAvailable()).toBe(0);
      expect(harness.routeNativeElement?.textContent).toContain(
        'Todas las insignias sugeridas ya están en el curso.',
      );
    });

    it('disables the suggested badges button when the catalog failed to load', async () => {
      await setup();
      badgesDataMock.getCatalog.mockReturnValue(throwError(() => new Error('offline')));
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      await harness.fixture.whenStable();
      const page = component as unknown as BadgesCatalogInternals;

      expect(page.loadError()).toBe(true);
      const actions = harness.routeNativeElement!.querySelector('.badge-actions');
      const suggestedButton = [...(actions?.querySelectorAll('button') ?? [])].find(button =>
        button.textContent?.includes('Insignias sugeridas'),
      );
      expect(suggestedButton?.disabled).toBe(true);
    });

    it('creates the seven suggested badges one after another and says how many', async () => {
      const comp = await open([NODE_BADGE]);

      comp.openSuggested();
      comp.createSuggested();

      const calls = badgesDataMock.create.mock.calls as [
        string,
        { criterion: string; valueCriterion: number; icon: string },
      ][];
      const created = calls.map(([, dto]) => `${dto.criterion}:${dto.valueCriterion}:${dto.icon}`);
      expect(created).toEqual([
        'MIN_XP:600:badge_milestone_xp_bronze',
        'MIN_XP:1800:badge_milestone_xp_silver',
        'MIN_XP:4200:badge_milestone_xp_gold',
        'LEVEL_REACHED:2:badge_level_up',
        'MAX_STREAK:30:badge_streak_flame',
        'MAX_STREAK:60:badge_streak_flame',
        'MAX_STREAK:90:badge_streak_flame',
      ]);
      expect(comp.suggestedOutcome()?.tone).toBe('success');
      expect(comp.suggestedOutcome()?.title).toBe('Se crearon 7 insignias');
      expect(comp.suggestedOutcome()?.message).toBe('');
    });

    it('counts a badge whose name already exists as already there and goes on', async () => {
      const comp = await open([NODE_BADGE]);
      badgesDataMock.create.mockImplementation((_id: string, dto: { name: string }) =>
        dto.name === 'Hito de XP · Plata'
          ? throwError(() => new BadgesApiError('create', 409, 'badge.duplicate-name', 'Dup'))
          : of(SAMPLE_BADGE),
      );

      comp.openSuggested();
      comp.createSuggested();

      expect(badgesDataMock.create).toHaveBeenCalledTimes(7);
      expect(comp.suggestedOutcome()?.title).toBe('Se crearon 6 insignias');
      expect(comp.suggestedOutcome()?.message).toBe('Una ya existía.');
    });

    it('shows a compact singular confirmation that can be dismissed', async () => {
      const comp = await open([NODE_BADGE]);

      comp.openSuggested();
      comp.pickAllSuggested(false);
      comp.toggleSuggested('xpBronze', true);
      comp.createSuggested();
      harness.detectChanges();

      const notice = harness.routeNativeElement!.querySelector('generic-callout.suggested-outcome');
      expect(notice?.textContent).toContain('Se creó 1 insignia');
      expect(notice?.textContent).not.toContain('Ya existían: 0');
      notice?.querySelector('button')?.click();
      expect(comp.suggestedOutcome()).toBeNull();
    });

    it('stops at the first real failure and reports it', async () => {
      const comp = await open([NODE_BADGE]);
      badgesDataMock.create.mockImplementationOnce(() => of(SAMPLE_BADGE));
      badgesDataMock.create.mockImplementationOnce(() =>
        throwError(() => new BadgesApiError('create', 403, 'course.not-owner', 'Forbidden')),
      );

      comp.openSuggested();
      comp.createSuggested();

      expect(badgesDataMock.create).toHaveBeenCalledTimes(2);
      expect(comp.suggestedOutcome()?.tone).toBe('danger');
    });

    it('rejects a value beyond what the backend stores instead of sending it', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.changeReward('MIN_XP');
      comp.name.set('Enorme');
      comp.iconSel.set('generic_star');

      comp.valueCriterion.set(1_000_000_000_000_000);
      expect(comp.valueInvalid()).toBe(true);
      expect(comp.valueError()).toBe('Poné un número entero entre 1 y 1000000.');
      expect(comp.formValid()).toBe(false);

      comp.valueCriterion.set(1_000_000);
      expect(comp.valueInvalid()).toBe(false);
      expect(comp.formValid()).toBe(true);
    });

    it('rejects a decimal value', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.changeReward('MIN_XP');

      comp.valueCriterion.set(1.5);

      expect(comp.valueInvalid()).toBe(true);
    });

    it('limits the level to the levels the course really has', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.changeReward('LEVEL_REACHED');

      comp.valueCriterion.set(10);
      expect(comp.valueInvalid()).toBe(false);
      comp.valueCriterion.set(11);
      expect(comp.valueInvalid()).toBe(true);
      expect(comp.valueError()).toBe('Poné un número entero entre 1 y 10.');
      expect(comp.valueHint()).toContain('tu curso tiene 10 niveles');
      comp.changeReward('MAX_STREAK');
      comp.valueCriterion.set(11);
      expect(comp.valueInvalid()).toBe(false);
      comp.valueCriterion.set(365);
      expect(comp.valueInvalid()).toBe(false);
      comp.valueCriterion.set(366);
      expect(comp.valueInvalid()).toBe(true);
      expect(comp.valueError()).toBe('Poné un número entero entre 1 y 365.');
    });

    it('lets the level go up to 200 while the levels of the course are unknown', async () => {
      await setup([SAMPLE_BADGE]);
      badgesDataMock.getLevelCount.mockReturnValue(of(null));
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      harness.detectChanges();
      const comp = component as unknown as BadgesCatalogInternals;
      comp.changeReward('LEVEL_REACHED');

      comp.valueCriterion.set(200);
      expect(comp.valueInvalid()).toBe(false);
      comp.valueCriterion.set(201);
      expect(comp.valueInvalid()).toBe(true);
    });

    it('opens the modal with every suggested badge picked, as cards', async () => {
      const comp = await open([NODE_BADGE]);

      comp.openSuggested();
      harness.detectChanges();

      expect(comp.suggestedPanelOpen()).toBe(true);
      expect(comp.suggestedCount()).toBe(7);
      expect(comp.suggestedAvailable()).toBe(7);
      const root = harness.routeNativeElement!;
      expect(root.querySelectorAll('.suggested-choice generic-checkbox')).toHaveLength(7);
      expect(root.querySelectorAll('.suggested-choice generic-input')).toHaveLength(7);
      expect(root.querySelector('.suggested-count')?.textContent).toContain('7 de 7 elegidas');
    });

    it('creates edited XP and streak values while leaving other defaults in place', async () => {
      const comp = await open([NODE_BADGE]);
      comp.openSuggested();

      comp.setSuggestedValue('xpBronze', '750');
      comp.setSuggestedValue('streak30', '45');
      expect(comp.suggestedSelectionValid()).toBe(true);
      expect(comp.suggestedItems().find(item => item.key === 'xpBronze')?.rule).toContain('750 XP');
      expect(comp.suggestedItems().find(item => item.key === 'streak30')?.name).toBe(
        'Constancia · 45 días',
      );
      comp.createSuggested();

      const calls = badgesDataMock.create.mock.calls as [
        string,
        { valueCriterion: number; name: string },
      ][];
      expect(calls.map(([, badge]) => badge.valueCriterion)).toEqual([
        750, 1800, 4200, 2, 45, 60, 90,
      ]);
      expect(calls[4]?.[1].name).toBe('Constancia · 45 días');
    });

    it('does not create selected badges with invalid or repeated values', async () => {
      const comp = await open([NODE_BADGE]);
      comp.openSuggested();

      comp.setSuggestedValue('xpBronze', '0');
      expect(comp.suggestedSelectionValid()).toBe(false);
      comp.createSuggested();
      expect(badgesDataMock.create).not.toHaveBeenCalled();

      comp.setSuggestedValue('xpBronze', '1000001');
      expect(comp.suggestedSelectionValid()).toBe(false);
      comp.createSuggested();
      expect(badgesDataMock.create).not.toHaveBeenCalled();

      comp.setSuggestedValue('xpBronze', '750');
      comp.setSuggestedValue('xpSilver', '750');
      expect(comp.suggestedSelectionValid()).toBe(false);
      expect(comp.suggestedItems().find(item => item.key === 'xpSilver')?.error).toContain(
        'mismo criterio',
      );
      comp.createSuggested();
      expect(badgesDataMock.create).not.toHaveBeenCalled();

      comp.toggleSuggested('xpSilver', false);
      expect(comp.suggestedSelectionValid()).toBe(true);
    });

    it('rejects an edited threshold already used by another course badge', async () => {
      const existing = { ...SAMPLE_BADGE, valueCriterion: 750 };
      const comp = await open([existing]);
      comp.openSuggested();

      comp.setSuggestedValue('xpBronze', '750');

      expect(comp.suggestedSelectionValid()).toBe(false);
      comp.createSuggested();
      expect(badgesDataMock.create).not.toHaveBeenCalled();
    });

    it('creates only the ones left ticked', async () => {
      const comp = await open([NODE_BADGE]);
      comp.openSuggested();

      comp.toggleSuggested('xpSilver', false);
      comp.toggleSuggested('streak90', false);
      expect(comp.suggestedCount()).toBe(5);
      comp.createSuggested();

      const calls = badgesDataMock.create.mock.calls as [string, { valueCriterion: number }][];
      expect(calls.map(([, dto]) => dto.valueCriterion)).toEqual([600, 4200, 2, 30, 60]);
      expect(comp.suggestedOutcome()?.title).toBe('Se crearon 5 insignias');
      expect(comp.suggestedOutcome()?.message).toBe('');
      expect(comp.suggestedPanelOpen()).toBe(false);
    });

    it('lets the teacher pick all or none, and creates nothing with none ticked', async () => {
      const comp = await open([NODE_BADGE]);
      comp.openSuggested();

      comp.pickAllSuggested(false);
      expect(comp.suggestedCount()).toBe(0);
      comp.createSuggested();
      expect(badgesDataMock.create).not.toHaveBeenCalled();

      comp.pickAllSuggested(true);
      expect(comp.suggestedCount()).toBe(7);
    });

    it('marks a suggested badge the course already has and does not offer to create it', async () => {
      const existing: BadgeCatalog = {
        ...SAMPLE_BADGE,
        badgeId: 'b-xp',
        name: 'Mi bronce',
        criterion: 'MIN_XP',
        valueCriterion: 600,
      };
      const comp = await open([existing]);

      comp.openSuggested();
      harness.detectChanges();

      expect(comp.suggestedItems().find(i => i.key === 'xpBronze')?.exists).toBe(true);
      expect(comp.suggestedAvailable()).toBe(6);
      expect(comp.suggestedCount()).toBe(6);
      const choices = [...harness.routeNativeElement!.querySelectorAll('.suggested-choice')];
      expect(choices.filter(choice => choice.textContent?.includes('Ya existe'))).toHaveLength(1);
      comp.createSuggested();
      expect(badgesDataMock.create).toHaveBeenCalledTimes(6);
    });

    it('closes the modal without creating anything', async () => {
      const comp = await open([NODE_BADGE]);
      comp.openSuggested();

      comp.closeSuggested();

      expect(comp.suggestedPanelOpen()).toBe(false);
      expect(badgesDataMock.create).not.toHaveBeenCalled();
    });

    it('leaves out the system badges the teacher turned off until asked to show them', async () => {
      const off: BadgeCatalog = {
        ...PLATFORM_BADGE,
        badgeId: 'sys-off',
        name: 'Apagada',
        hidden: true,
      };
      const comp = await open([PLATFORM_BADGE, off, SAMPLE_BADGE]);

      expect(comp.hiddenCount()).toBe(1);
      expect(comp.visibleBadges().map(b => b.badgeId)).toEqual(['b-1', 'sys-1']);
      comp.showHidden.set(true);
      expect(comp.visibleBadges().map(b => b.badgeId)).toEqual(['sys-off', 'b-1', 'sys-1']);
    });

    it('turns a system badge off in the course and reloads the catalog', async () => {
      const comp = await open([PLATFORM_BADGE]);

      comp.changeVisibility(PLATFORM_BADGE, true);

      expect(badgesDataMock.setHidden).toHaveBeenCalledWith(COURSE_ID, 'sys-1', true);
      expect(comp.changingVisibility()).toBe(false);
      expect(comp.visibilityErrorKey()).toBeNull();
      await harness.fixture.whenStable();
      expect(badgesDataMock.getCatalog).toHaveBeenCalledTimes(2);
    });

    it('asks before hiding a badge and hides it only once confirmed', async () => {
      const comp = await open([PLATFORM_BADGE]);

      comp.requestVisibility(PLATFORM_BADGE);
      expect(comp.hideTarget()).toBe(PLATFORM_BADGE);
      expect(badgesDataMock.setHidden).not.toHaveBeenCalled();

      comp.confirmHide();
      expect(comp.hideTarget()).toBeNull();
      expect(badgesDataMock.setHidden).toHaveBeenCalledWith(COURSE_ID, 'sys-1', true);
    });

    it('does not hide anything when the question is cancelled', async () => {
      const comp = await open([PLATFORM_BADGE]);

      comp.requestVisibility(PLATFORM_BADGE);
      comp.hideTarget.set(null);
      comp.confirmHide();

      expect(badgesDataMock.setHidden).not.toHaveBeenCalled();
    });

    it('shows a hidden badge again without asking', async () => {
      const off: BadgeCatalog = { ...PLATFORM_BADGE, hidden: true };
      const comp = await open([off]);

      comp.requestVisibility(off);

      expect(comp.hideTarget()).toBeNull();
      expect(badgesDataMock.setHidden).toHaveBeenCalledWith(COURSE_ID, 'sys-1', false);
    });

    it('says why turning a badge off failed', async () => {
      const comp = await open([PLATFORM_BADGE]);
      badgesDataMock.setHidden.mockReturnValueOnce(
        throwError(() => new BadgesApiError('setHidden', 403, 'course.not-owner', 'Forbidden')),
      );
      comp.changeVisibility(PLATFORM_BADGE, true);
      expect(comp.visibilityErrorKey()).toBe('badges.catalog.errors.forbidden');

      badgesDataMock.setHidden.mockReturnValueOnce(
        throwError(() => new BadgesApiError('setHidden', 500, 'unknown', 'Boom')),
      );
      comp.changeVisibility(PLATFORM_BADGE, true);
      expect(comp.visibilityErrorKey()).toBe('badges.catalog.errors.visibilityGeneric');
      expect(comp.changingVisibility()).toBe(false);
    });

    it('offers to see the hidden ones when there are some', async () => {
      const off: BadgeCatalog = {
        ...PLATFORM_BADGE,
        badgeId: 'sys-off',
        name: 'Apagada',
        hidden: true,
      };

      await open([PLATFORM_BADGE, off]);

      expect(harness.routeNativeElement!.textContent).toContain('Ver ocultas (1)');
    });

    it('does not offer to see the hidden ones when there are none', async () => {
      await open([PLATFORM_BADGE]);

      expect(harness.routeNativeElement!.textContent).not.toContain('Ver ocultas');
    });

    it('does not ask for the statistics until the section is opened', async () => {
      const comp = await open([SAMPLE_BADGE]);

      expect(badgesDataMock.getStats).not.toHaveBeenCalled();
      comp.statsOpen.set(true);
      harness.detectChanges();
      await harness.fixture.whenStable();

      expect(badgesDataMock.getStats).toHaveBeenCalledWith(COURSE_ID);
    });

    it('does not reload the catalog when a badge is awarded', async () => {
      const comp = await open([SAMPLE_BADGE]);
      const catalogCalls = badgesDataMock.getCatalog.mock.calls.length;
      emitBadgeEvent({ change: 'awarded', student_id: 'student-1' });
      await harness.fixture.whenStable();

      expect(badgesDataMock.getCatalog).toHaveBeenCalledTimes(catalogCalls);
      expect(badgesDataMock.getStats).not.toHaveBeenCalled();
      expect(comp.statsOpen()).toBe(false);
    });

    it('reloads the catalog when the badge catalog changes', async () => {
      await open([SAMPLE_BADGE]);
      const catalogCalls = badgesDataMock.getCatalog.mock.calls.length;
      emitBadgeEvent({ change: 'catalog' });
      await harness.fixture.whenStable();

      expect(badgesDataMock.getCatalog).toHaveBeenCalledTimes(catalogCalls + 1);
      expect(badgesDataMock.getStats).not.toHaveBeenCalled();
    });

    it('reloads statistics for a badge event only while their section is open', async () => {
      const comp = await open([SAMPLE_BADGE]);
      emitBadgeEvent({ change: 'awarded' });
      await harness.fixture.whenStable();
      expect(badgesDataMock.getStats).not.toHaveBeenCalled();

      comp.statsOpen.set(true);
      harness.detectChanges();
      await harness.fixture.whenStable();
      const statsCalls = badgesDataMock.getStats.mock.calls.length;
      vi.useFakeTimers();
      try {
        emitBadgeEvent({ change: 'awarded' });
        await vi.advanceTimersByTimeAsync(2000);
        harness.detectChanges();

        expect(badgesDataMock.getStats).toHaveBeenCalledTimes(statsCalls + 1);
      } finally {
        vi.useRealTimers();
      }
    });

    it('offers the statistics only to a teacher', async () => {
      await setup([SAMPLE_BADGE], 'STUDENT');
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      harness.detectChanges();

      expect(harness.routeNativeElement!.querySelector('.catalog-stats')).toBeNull();
    });

    it('says the unit of the value of each reward', async () => {
      const comp = await open([SAMPLE_BADGE]);

      comp.changeReward('MIN_XP');
      expect(comp.valueHint()).toContain('XP');
      comp.changeReward('LEVEL_REACHED');
      expect(comp.valueHint()).toContain('Nivel');
      comp.changeReward('MAX_STREAK');
      expect(comp.valueHint()).toContain('racha');
    });

    it('closes an empty form at once, without asking', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.showForm.set(true);

      comp.requestClose();

      expect(comp.discardOpen()).toBe(false);
      expect(comp.showForm()).toBe(false);
    });

    it('asks before throwing away what was typed, and only discards when confirmed', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.showForm.set(true);
      comp.name.set('Medalla a medias');

      comp.requestClose();

      expect(comp.formDirty()).toBe(true);
      expect(comp.discardOpen()).toBe(true);
      expect(comp.showForm()).toBe(true);

      comp.confirmDiscard();

      expect(comp.showForm()).toBe(false);
      expect(comp.name()).toBe('');
    });

    it('asks before closing when the teacher clicks outside the panel, but not when clicking inside it', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.showForm.set(true);
      comp.name.set('Medalla a medias');
      harness.detectChanges();
      const root = harness.routeNativeElement!;

      root.querySelector<HTMLElement>('.panel')!.click();
      expect(comp.discardOpen()).toBe(false);

      root.querySelector<HTMLElement>('.backdrop')!.click();
      harness.detectChanges();

      expect(comp.discardOpen()).toBe(true);
      expect(comp.showForm()).toBe(true);
    });

    it('closes an untouched form at once when the teacher clicks outside the panel', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.showForm.set(true);
      harness.detectChanges();

      harness.routeNativeElement!.querySelector<HTMLElement>('.backdrop')!.click();
      harness.detectChanges();

      expect(comp.discardOpen()).toBe(false);
      expect(comp.showForm()).toBe(false);
    });

    it('asks to discard an edit only when something changed from what was saved', async () => {
      const comp = await open([SAMPLE_BADGE]);

      comp.startEdit(SAMPLE_BADGE);
      expect(comp.formDirty()).toBe(false);
      comp.requestClose();
      expect(comp.showForm()).toBe(false);

      comp.startEdit(SAMPLE_BADGE);
      comp.name.set('Otro nombre');
      comp.requestClose();

      expect(comp.discardOpen()).toBe(true);
      expect(comp.showForm()).toBe(true);
    });

    it('gives the focus back to the button that opens the form once it closes', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.showForm.set(true);
      harness.detectChanges();

      comp.requestClose();
      harness.detectChanges();
      await harness.fixture.whenStable();

      const opener = harness.routeNativeElement!.querySelector('.new-badge button');
      expect(opener).not.toBeNull();
      expect(document.activeElement).toBe(opener);
    });
  });

  describe('the editor of a badge', () => {
    async function openForm(): Promise<BadgesCatalogInternals> {
      await setup([SAMPLE_BADGE]);
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      harness.detectChanges();
      const comp = component as unknown as BadgesCatalogInternals;
      comp.showForm.set(true);
      harness.detectChanges();
      return comp;
    }

    it('says the rule as a sentence that follows the criterion and its value', async () => {
      const comp = await openForm();

      expect(comp.ruleSentence()).toBe('');
      comp.criterion.set('MIN_XP');
      expect(comp.ruleSentence()).toBe('Se gana al acumular … XP en el curso.');
      comp.valueCriterion.set(500);
      expect(comp.ruleSentence()).toBe('Se gana al acumular 500 XP en el curso.');
    });

    it('names the chosen node and its unit in the rule of a badge earned on completing a node', async () => {
      const comp = await openForm();
      (comp.store as unknown as { sections: WritableSignal<unknown[]> }).sections.set([
        { id: 'u-1', name: 'Unidad 1', activities: [{ id: 'node-1', name: 'Variables' }] },
      ]);

      comp.type.set('PER_NODE');
      expect(comp.ruleSentence()).toBe('');
      comp.nodeId.set('node-1');

      expect(comp.ruleSentence()).toBe(
        'Se gana al completar el nodo «Variables» de la unidad «Unidad 1».',
      );
    });

    it('previews the badge with the name being typed, and a placeholder while it is empty', async () => {
      const comp = await openForm();

      expect(comp.previewBadges()[0].label).toBe('Nombre de la insignia');
      expect(comp.previewBadges()[0].description).toBe(
        'Elegí cuándo se gana y acá vas a ver la regla.',
      );
      comp.name.set('Constancia');
      comp.criterion.set('MAX_STREAK');
      comp.valueCriterion.set(7);
      harness.detectChanges();

      expect(comp.previewBadges()[0].label).toBe('Constancia');
      expect(harness.routeNativeElement!.querySelector('.editor-preview')?.textContent).toContain(
        'Se gana al mantener una racha de 7 días seguidos.',
      );
    });

    it('closes the form with Escape', async () => {
      const comp = await openForm();
      const form = harness.routeNativeElement!.querySelector('form.editor-modal')!;

      form.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      harness.detectChanges();

      expect(comp.showForm()).toBe(false);
    });

    it('leaves an Escape already used by a list of the form to that list', async () => {
      const comp = await openForm();
      const form = harness.routeNativeElement!.querySelector('form.editor-modal')!;
      const used = new KeyboardEvent('keydown', {
        key: 'Escape',
        bubbles: true,
        cancelable: true,
      });
      used.preventDefault();

      form.dispatchEvent(used);

      expect(comp.showForm()).toBe(true);
    });

    it('draws the preview of an icon whose code came in upper case', async () => {
      const comp = await openForm();

      comp.iconSel.set('GENERIC_GEM');
      harness.detectChanges();

      expect(
        harness.routeNativeElement!.querySelector('.editor-preview app-pixel-icon'),
      ).not.toBeNull();
    });

    it('opens an existing badge with its rule ready to change, and says who keeps what', async () => {
      const comp = await openForm();

      comp.startEdit(SAMPLE_BADGE);
      harness.detectChanges();
      const root = harness.routeNativeElement!;

      expect(comp.ruleLocked()).toBe(false);
      expect(comp.rewardKind()).toBe('MIN_XP');
      expect(comp.valueCriterion()).toBe(100);
      expect(root.textContent).toContain('Podés cambiar la regla');
      expect(root.textContent).not.toContain('La regla no se puede cambiar');
    });

    it('keeps locked the rule of an old badge the editor can no longer offer', async () => {
      const comp = await openForm();
      const old: BadgeCatalog = {
        ...SAMPLE_BADGE,
        badgeId: 'b-old',
        criterion: 'FIRST_ON_NODE',
        valueCriterion: undefined,
      };

      comp.startEdit(old);
      harness.detectChanges();
      const root = harness.routeNativeElement!;

      expect(comp.ruleLocked()).toBe(true);
      expect(root.textContent).toContain('La regla no se puede cambiar');
      expect(root.textContent).not.toContain('Podés cambiar la regla');
    });

    it('sends the new rule when the teacher changes it, and does not warn about itself', async () => {
      const comp = await openForm();
      comp.startEdit(SAMPLE_BADGE);
      harness.detectChanges();

      expect(comp.repeatedRule()).toBeNull();
      comp.changeReward('MAX_STREAK');
      comp.valueCriterion.set(30);
      expect(comp.formValid()).toBe(true);
      comp.submit(new Event('submit'));

      expect(badgesDataMock.update).toHaveBeenCalledWith(COURSE_ID, 'b-1', {
        name: 'Pionero',
        description: 'Insignia inicial',
        icon: 'generic_star',
        type: 'CROSS_CUTTING',
        criterion: 'MAX_STREAK',
        valueCriterion: 30,
        nodeId: undefined,
      });
    });

    it('does not let an edit leave the rule without its value', async () => {
      const comp = await openForm();
      comp.startEdit(SAMPLE_BADGE);

      comp.valueCriterion.set(null);

      expect(comp.formValid()).toBe(false);
    });

    it('asks before discarding when only the rule was changed', async () => {
      const comp = await openForm();
      comp.startEdit(SAMPLE_BADGE);
      expect(comp.formDirty()).toBe(false);

      comp.valueCriterion.set(250);

      expect(comp.formDirty()).toBe(true);
    });
  });

  describe('editing a badge of the course (HU-20, T-30.1)', () => {
    const SYSTEM_BADGE: BadgeCatalog = {
      badgeId: 'sys-1',
      code: 'badge_first_try',
      name: 'Primer intento',
      description: 'Insignia del sistema',
      type: 'CROSS_CUTTING',
      origin: 'SYSTEM',
    };
    const PER_NODE_BADGE: BadgeCatalog = {
      badgeId: 'b-9',
      code: 'GENERIC_SWORD',
      name: 'Experto en funcines',
      description: 'Completá el desafío de Funciones.',
      type: 'PER_NODE',
      origin: 'TEACHER',
      criterion: 'SPECIFIC_MANDATORY_NODE',
      nodeId: 'node-7',
    };

    async function open(badges: BadgeCatalog[]): Promise<BadgesCatalogInternals> {
      await setup(badges);
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      harness.detectChanges();
      return component as unknown as BadgesCatalogInternals;
    }

    function editButtons(): HTMLElement[] {
      return [...harness.routeNativeElement!.querySelectorAll<HTMLElement>('.catalog-card-edit')];
    }

    /** Names the picker announces for a screen reader, by icon code (the picker's keys are lower case). */
    const ICON_NAMES: Record<string, string> = {
      generic_sword: 'Espada',
      generic_gem: 'Gema',
      badge_milestone_xp_gold: 'Trofeo de oro',
    };

    /** Button of the icon picker for this icon code. */
    function iconOption(code: string): HTMLButtonElement | null {
      return harness.routeNativeElement!.querySelector<HTMLButtonElement>(
        `.icon-option[aria-label="${ICON_NAMES[code] ?? code}"]`,
      );
    }

    it('offers the art of milestone, level and streak in the picker, with a readable name', async () => {
      const comp = await open([SAMPLE_BADGE]);
      comp.showForm.set(true);
      harness.detectChanges();

      expect(harness.routeNativeElement!.querySelectorAll('.icon-option')).toHaveLength(23);
      expect(iconOption('badge_milestone_xp_gold')).not.toBeNull();
    });

    it('offers Edit only on the badges of the course, never on the system ones (DEC-006)', async () => {
      await open([SYSTEM_BADGE, PER_NODE_BADGE]);

      const buttons = editButtons();

      expect(buttons).toHaveLength(1);
      expect(buttons[0].querySelector('button')?.getAttribute('aria-label')).toBe(
        'Editar la insignia Experto en funcines',
      );
    });

    it('opens the form with the name, description and icon of the badge', async () => {
      const comp = await open([PER_NODE_BADGE]);

      comp.startEdit(PER_NODE_BADGE);
      harness.detectChanges();
      const text = harness.routeNativeElement!.textContent ?? '';

      expect(comp.editing()).toEqual(PER_NODE_BADGE);
      expect(comp.name()).toBe('Experto en funcines');
      expect(comp.description()).toBe('Completá el desafío de Funciones.');
      // The backend sends the code in upper case: the picker still shows the badge's icon chosen.
      expect(iconOption('generic_sword')?.getAttribute('aria-pressed')).toBe('true');
      expect(text).toContain('Editar insignia');
      expect(text).toContain('Guardar cambios');
      // The rule is not edited here: no type nor criterion fields in the form (the filter bar
      // above the catalog has its own «Tipo»).
      const formText =
        harness.routeNativeElement!.querySelector('form.editor-modal')?.textContent ?? '';
      expect(formText).not.toContain('Tipo');
      expect(formText).not.toContain('Criterio');
    });

    it('saves the edited name, description and icon with the same rule, then reloads the catalog', async () => {
      const comp = await open([PER_NODE_BADGE]);
      comp.startEdit(PER_NODE_BADGE);
      harness.detectChanges();
      comp.name.set('Experto en funciones');
      comp.description.set('Superá el desafío de Funciones.');
      // With the rule chosen the picker shows the recommended icons; the teacher opens the full list.
      harness.routeNativeElement!.querySelector<HTMLElement>('.picker-toggle')!.click();
      harness.detectChanges();
      iconOption('generic_gem')!.click();
      harness.detectChanges();

      expect(iconOption('generic_gem')?.getAttribute('aria-pressed')).toBe('true');
      expect(iconOption('generic_sword')?.getAttribute('aria-pressed')).toBe('false');

      comp.submit(new Event('submit'));

      expect(badgesDataMock.update).toHaveBeenCalledWith(COURSE_ID, 'b-9', {
        name: 'Experto en funciones',
        description: 'Superá el desafío de Funciones.',
        icon: 'generic_gem',
        type: 'PER_NODE',
        criterion: undefined,
        valueCriterion: undefined,
        nodeId: 'node-7',
      });
      expect(badgesDataMock.create).not.toHaveBeenCalled();
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(badgesDataMock.getCatalog).toHaveBeenCalledTimes(2);
      expect(comp.showForm()).toBe(false);
      expect(comp.editing()).toBeNull();
    });

    it('takes the focus to the name field when the edit form opens', async () => {
      const comp = await open([PER_NODE_BADGE]);

      comp.startEdit(PER_NODE_BADGE);
      harness.detectChanges();
      await harness.fixture.whenStable();

      expect(document.activeElement).toBe(
        harness.routeNativeElement!.querySelector('input[name="nombre"]'),
      );
    });

    it('opens the edit form blank for a built description, so it is built again on save', async () => {
      const built = { ...PER_NODE_BADGE, description: describeBadge(PER_NODE_BADGE) };
      const comp = await open([built]);

      comp.startEdit(built);

      expect(comp.description()).toBe('');
      expect(comp.formDirty()).toBe(false);
    });

    it('keeps the form open and says why when the new name is already taken (409)', async () => {
      const comp = await open([PER_NODE_BADGE]);
      badgesDataMock.update.mockReturnValue(
        throwError(() => new BadgesApiError('update', 409, 'badge.duplicate-name', 'dup')),
      );
      comp.startEdit(PER_NODE_BADGE);

      comp.submit(new Event('submit'));
      harness.detectChanges();
      const text = harness.routeNativeElement!.textContent ?? '';

      expect(comp.showForm()).toBe(true);
      expect(text).toContain('No se pudo guardar la insignia');
      expect(text).toContain('Ya existe una insignia con este nombre');
    });

    it('starts a new badge clean after a cancelled edit, and creates it instead of updating the old one', async () => {
      const comp = await open([PER_NODE_BADGE]);
      badgesDataMock.update.mockReturnValue(
        throwError(() => new BadgesApiError('update', 409, 'badge.duplicate-name', 'dup')),
      );
      comp.startEdit(PER_NODE_BADGE);
      comp.submit(new Event('submit'));
      comp.cancelForm();

      comp.showForm.set(true);
      harness.detectChanges();
      const text = harness.routeNativeElement!.textContent ?? '';

      expect(comp.editing()).toBeNull();
      expect(comp.name()).toBe('');
      expect(comp.description()).toBe('');
      expect(text).toContain('Nueva insignia');
      expect(text).not.toContain('Ya existe una insignia con este nombre');

      comp.name.set('Maratonista');
      comp.iconSel.set('GENERIC_GEM');
      comp.criterion.set('FIRST_ON_NODE');
      comp.submit(new Event('submit'));

      expect(badgesDataMock.create).toHaveBeenCalledTimes(1);
      expect(badgesDataMock.update).toHaveBeenCalledTimes(1);
    });

    it('does not save an edit whose name was erased', async () => {
      const comp = await open([PER_NODE_BADGE]);
      comp.startEdit(PER_NODE_BADGE);

      comp.name.set('   ');
      comp.submit(new Event('submit'));

      expect(comp.formValid()).toBe(false);
      expect(badgesDataMock.update).not.toHaveBeenCalled();
      expect(comp.showForm()).toBe(true);
    });

    it('leaves "saving" when building the request throws before it is sent', async () => {
      const comp = await open([PER_NODE_BADGE]);
      badgesDataMock.update.mockImplementation(() => {
        throw new Error('Criterion is required for CROSS_CUTTING badges');
      });
      comp.startEdit(PER_NODE_BADGE);

      comp.submit(new Event('submit'));
      harness.detectChanges();

      expect(comp.saving()).toBe(false);
      expect(comp.showForm()).toBe(true);
      expect(harness.routeNativeElement!.textContent).toContain('No pudimos guardar la insignia');
    });

    it('does not close or mark the form of another badge when an earlier save answers', async () => {
      const other: BadgeCatalog = { ...PER_NODE_BADGE, badgeId: 'b-10', name: 'Otra insignia' };
      const comp = await open([PER_NODE_BADGE, other]);
      const pending = new Subject<BadgeCatalog>();
      badgesDataMock.update.mockReturnValue(pending);
      comp.startEdit(PER_NODE_BADGE);
      comp.submit(new Event('submit'));

      comp.startEdit(other);
      pending.error(new BadgesApiError('update', 409, 'badge.duplicate-name', 'dup'));
      harness.detectChanges();

      expect(comp.editing()).toEqual(other);
      expect(comp.showForm()).toBe(true);
      expect(harness.routeNativeElement!.textContent).not.toContain(
        'Ya existe una insignia con este nombre',
      );
    });

    it('opens the edit of a badge without icon code and asks to pick one', async () => {
      const noIcon = { ...PER_NODE_BADGE, code: undefined } as unknown as BadgeCatalog;
      const comp = await open([noIcon]);

      comp.startEdit(noIcon);

      expect(comp.showForm()).toBe(true);
      expect(comp.iconSel()).toBeNull();
      expect(comp.formValid()).toBe(false);
    });

    it('does not let edit a cross-cutting badge that came without its criterion', async () => {
      const noCriterion: BadgeCatalog = {
        badgeId: 'b-11',
        code: 'GENERIC_STAR',
        name: 'Sin regla',
        description: '',
        type: 'CROSS_CUTTING',
        origin: 'TEACHER',
      };
      const comp = await open([noCriterion]);
      const note = harness.routeNativeElement!.querySelector('.catalog-card-note');

      // No dead button: the reason is visible text, which a screen reader reads in the card.
      expect(editButtons()).toHaveLength(0);
      expect(note?.textContent).toContain('No se puede editar: a su regla le falta el criterio.');

      // Reaching it another way does not open a form that could never be saved.
      comp.startEdit(noCriterion);
      expect(comp.showForm()).toBe(false);
      expect(comp.editing()).toBeNull();
    });

    it('never offers Edit to a student, not even on the badges of the course', async () => {
      await setup([PER_NODE_BADGE]);
      (TestBed.inject(RoadmapRoleService).role as WritableSignal<'TEACHER' | 'STUDENT'>).set(
        'STUDENT',
      );
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      harness.detectChanges();

      // The student gets «Mis insignias» instead of the catalog (#750), never the edit action.
      expect(harness.routeNativeElement!.textContent).toContain('Mis insignias');
      expect(editButtons()).toHaveLength(0);
    });
  });

  describe('removing a badge of the course (HU-20, T-30.2)', () => {
    const SYSTEM_BADGE: BadgeCatalog = {
      badgeId: 'sys-1',
      code: 'badge_first_try',
      name: 'Primer intento',
      description: 'Insignia del sistema',
      type: 'CROSS_CUTTING',
      origin: 'SYSTEM',
    };
    const TEACHER_BADGE: BadgeCatalog = {
      badgeId: 'b-20',
      code: 'GENERIC_GEM',
      name: 'Coleccionista',
      description: 'Juntá 500 de XP.',
      type: 'CROSS_CUTTING',
      origin: 'TEACHER',
      criterion: 'MIN_XP',
      valueCriterion: 500,
    };

    async function open(badges: BadgeCatalog[]): Promise<BadgesCatalogInternals> {
      await setup(badges);
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      harness.detectChanges();
      return component as unknown as BadgesCatalogInternals;
    }

    function deleteButtons(): HTMLElement[] {
      return [...harness.routeNativeElement!.querySelectorAll<HTMLElement>('.catalog-card-delete')];
    }

    it('offers Remove only on the badges of the course, never on the system ones (DEC-006)', async () => {
      await open([SYSTEM_BADGE, TEACHER_BADGE]);

      const buttons = deleteButtons();

      expect(buttons).toHaveLength(1);
      expect(buttons[0].querySelector('button')?.getAttribute('aria-label')).toBe(
        'Eliminar la insignia Coleccionista',
      );
      const helpButton = harness.routeNativeElement!.querySelector<HTMLButtonElement>(
        '.catalog-item app-help-hint button[aria-haspopup="dialog"]',
      );
      expect(helpButton?.getAttribute('aria-label')).toBe('Ayuda: Insignia editable');
      expect(
        harness.routeNativeElement!.querySelectorAll('.catalog-item app-help-hint'),
      ).toHaveLength(1);
      expect(helpButton?.closest('.catalog-card-title')).not.toBeNull();
      expect(buttons[0].closest('.catalog-tags')).not.toBeNull();
    });

    it('offers Remove on a badge that cannot be edited, because the removal does not need the rule', async () => {
      const withoutCriterion: BadgeCatalog = {
        ...TEACHER_BADGE,
        badgeId: 'b-21',
        name: 'Sin criterio',
        criterion: undefined,
        valueCriterion: undefined,
      };
      await open([withoutCriterion]);

      // The badge cannot be edited (its rule is missing) but it can still be given back.
      expect(harness.routeNativeElement!.querySelectorAll('.catalog-card-edit')).toHaveLength(0);
      expect(harness.routeNativeElement!.textContent).toContain('No se puede editar');
      const buttons = deleteButtons();
      expect(buttons).toHaveLength(1);
      expect(buttons[0].querySelector('button')?.getAttribute('aria-label')).toBe(
        'Eliminar la insignia Sin criterio',
      );
    });

    it('asks for confirmation before removing, and cancelling sends nothing', async () => {
      const comp = await open([TEACHER_BADGE]);

      comp.askRemove(TEACHER_BADGE);
      harness.detectChanges();

      expect(comp.removing()).toEqual(TEACHER_BADGE);
      expect(harness.routeNativeElement!.textContent).toContain('¿Eliminar esta insignia?');
      expect(harness.routeNativeElement!.textContent).toContain('Coleccionista');

      comp.cancelRemove();
      harness.detectChanges();

      expect(comp.removing()).toBeNull();
      expect(badgesDataMock.remove).not.toHaveBeenCalled();
    });

    it('reopens the confirmation for the same badge after the modal was closed without a cancel', async () => {
      const comp = await open([TEACHER_BADGE]);

      comp.askRemove(TEACHER_BADGE);
      harness.detectChanges();
      expect(comp.confirmOpen()).toBe(true);

      // The modal closed with Escape or the X: no `cancelled` came out, so the badge is still set.
      comp.confirmOpen.set(false);
      harness.detectChanges();
      expect(comp.removing()).toEqual(TEACHER_BADGE);

      // Asking again for the same badge has to open the modal again.
      comp.askRemove(TEACHER_BADGE);
      harness.detectChanges();

      expect(comp.confirmOpen()).toBe(true);
      expect(harness.routeNativeElement!.textContent).toContain('¿Eliminar esta insignia?');
    });

    it('removes the badge after confirming and reloads the catalog without it', async () => {
      const comp = await open([TEACHER_BADGE]);
      badgesDataMock.getCatalog.mockReturnValue(of([]));

      comp.askRemove(TEACHER_BADGE);
      comp.confirmRemove();
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(badgesDataMock.remove).toHaveBeenCalledWith(COURSE_ID, 'b-20');
      expect(comp.removing()).toBeNull();
      expect(comp.deleting()).toBe(false);
      expect(comp.badges()).toEqual([]);
    });

    it('shows the forbidden message when a stranger tries to remove (403)', async () => {
      const comp = await open([TEACHER_BADGE]);
      badgesDataMock.remove.mockReturnValue(
        throwError(() => new BadgesApiError('remove', 403, 'course.not-owner', 'forbidden')),
      );

      comp.askRemove(TEACHER_BADGE);
      comp.confirmRemove();
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(comp.removeErrorKey()).toBe('badges.catalog.errors.forbidden');
      expect(harness.routeNativeElement!.textContent).toContain(
        'No tenés permisos de edición en este curso.',
      );
    });

    it.each([
      [401, 'session'],
      [429, 'limited'],
    ])('explains status %s when removing a badge', async (status, key) => {
      const comp = await open([TEACHER_BADGE]);
      badgesDataMock.remove.mockReturnValue(
        throwError(() => new BadgesApiError('remove', Number(status), 'unknown', 'PRIVATE')),
      );
      comp.askRemove(TEACHER_BADGE);
      comp.confirmRemove();
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(comp.removeErrorKey()).toBe('badges.catalog.errors.' + key);
      expect(harness.routeNativeElement!.textContent).not.toContain('PRIVATE');
      expect(comp.deleting()).toBe(false);
    });

    it('shows the generic remove message on an unexpected failure', async () => {
      const comp = await open([TEACHER_BADGE]);
      badgesDataMock.remove.mockReturnValue(throwError(() => new Error('boom')));

      comp.askRemove(TEACHER_BADGE);
      comp.confirmRemove();
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(comp.removeErrorKey()).toBe('badges.catalog.errors.deleteGeneric');
      expect(comp.deleting()).toBe(false);
      expect(comp.removing()).toBeNull();
    });

    it('reloads the catalog on a 404, so a badge removed elsewhere stops showing (T-30.2)', async () => {
      const comp = await open([TEACHER_BADGE]);
      badgesDataMock.remove.mockReturnValue(
        throwError(() => new BadgesApiError('remove', 404, 'badge.not-found', 'not-found')),
      );
      badgesDataMock.getCatalog.mockReturnValue(of([]));

      comp.askRemove(TEACHER_BADGE);
      comp.confirmRemove();
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(comp.removeErrorKey()).toBe('badges.catalog.errors.notFound');
      // The badge is gone for good: the catalog is reloaded without it instead of failing again.
      expect(badgesDataMock.getCatalog).toHaveBeenCalled();
      expect(comp.badges()).toEqual([]);
      expect(comp.deleting()).toBe(false);
      expect(comp.removing()).toBeNull();
    });

    it('never offers Remove to a student', async () => {
      await setup([TEACHER_BADGE], 'STUDENT');
      component = await harness.navigateByUrl(`/badges/${COURSE_ID}`, BadgesCatalogPageComponent);
      harness.detectChanges();

      expect(deleteButtons()).toHaveLength(0);
    });
  });
});

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TestBed } from '@angular/core/testing';
import type { ComponentFixture } from '@angular/core/testing';
import type { WritableSignal } from '@angular/core';
import { ActivatedRoute, provideRouter, Router, RouterLink } from '@angular/router';
import { By } from '@angular/platform-browser';
import { NEVER, type Observable, map, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { WorldsPageComponent } from './worlds-page.component';
import { StageMusicService } from '../../../../core/services/stage-music.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { signal, computed } from '@angular/core';
import { COURSE_SEED_ID } from '../../data-access/mocks/seed';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { InMemoryRoadmapAdapter } from '../../data-access/roadmap/in-memory-roadmap.adapter';
import { Archipelago3dService, type ArchipelagoSection } from '../../engine/archipelago-3d.service';
import { CourseRoadmapsService } from '../../data-access/course-roadmaps/course-roadmaps.service';
import { SyncChannelService } from '../../data-access/roadmap/sync-channel.service';
import { ArchipelagoDockService } from '../../data-access/session/archipelago-dock.service';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { CoursesService } from '../../../courses/data-access/courses.service';
import { SectionsService } from '../../../courses/data-access/sections.service';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import type { CourseCohortDetail } from '../../../courses/data-access/cohort-detail.models';
import type { Roadmap } from '../../data-access/roadmap/roadmap.models';
import { ARCHIPELAGO_RANKING_NAVIGATION } from '../../../ranking/data-access/ranking-view-preference';

/** Members the component keeps `protected`, seen from the test. */
interface WorldsInternals {
  store: WorldsPageComponent['store'];
  hoveredId: WritableSignal<string | null>;
  hoverPos: WritableSignal<{ x: number; y: number }>;
  complete(sectionId: string): boolean;
  visitedOf(sectionId: string): number;
  lockMessage(sectionId: string): string | null;
  chosenId: WritableSignal<string | null>;
  pageIndex: WritableSignal<number>;
  nearbyPassage: WritableSignal<'previous' | 'next' | null>;
  changePage(direction: 'previous' | 'next'): void;
  enter(): void;
  outOfLives: WritableSignal<{ sectionId: string | null } | null>;
  backToRoadmapFromNotice(): void;
  goToRecoveryNode(): void;
  selectRoadmap(roadmapId: string): void;
  unitQuery(): { roadmap?: string; group?: string; from?: string } | undefined;
}

/** Callbacks the page hands to the 3D engine on `init`. */
interface EngineCallbacks {
  onSelect(id: string): void;
  onNearby(id: string | null): void;
  onPassage(direction: 'previous' | 'next' | null): void;
  onDeselect(): void;
}

describe('WorldsComponent (island map)', () => {
  const mock3d = {
    setSelectedSection: vi.fn(),
    setPassages: vi.fn(),
    placeAtPassage: vi.fn(),
    sailToPassage: vi.fn(),
    init: vi.fn(),
    sailToward: vi.fn(),
    getIsNavigating: vi.fn().mockReturnValue(false),
    updateSections: vi.fn(),
    resize: vi.fn(),
    destroy: vi.fn(),
    setAtmosphere: vi.fn(),

    celebrateUnlockUnit: vi.fn().mockReturnValue(false),
    cancelUnlockCelebration: vi.fn(),
    unlockBannerAnchor: vi.fn().mockReturnValue(null),
  };

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    routeRoadmapId = null;
    routeGroupId = null;
    routeFrom = null;
    vi.clearAllMocks();
  });
  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    vi.restoreAllMocks();
  });

  // Course id in the simulated route; a test can change it before the page is created.
  let routeCourseId = COURSE_SEED_ID;
  let routeRoadmapId: string | null = null;
  let routeGroupId: string | null = null;
  let routeFrom: string | null = null;

  interface CreateOptions {
    /** Whether the browser supports WebGL (the test environment has none by itself). */
    webgl?: boolean;
    /** What Courses answers for the cohort. */
    cohort?: () => Observable<Partial<CourseCohortDetail>>;
    cachedCohort?: Partial<CourseCohortDetail> | null;
    /** Roadmap adapter; the in-memory one answers at once with the seed course. */
    port?: new () => InMemoryRoadmapAdapter;
    beforeCreate?: () => void;
    /** Session role as `AuthService.roles()` reports it; a student unless a test says otherwise. */
    role?: string | null;
  }

  async function create({
    webgl = true,
    cohort = (): Observable<Partial<CourseCohortDetail>> =>
      of({ courseBaseName: 'Programación IV', settings: {} }),
    cachedCohort = null,
    port = InMemoryRoadmapAdapter,
    beforeCreate = (): void => undefined,
    role = 'student',
  }: CreateOptions = {}): Promise<ComponentFixture<WorldsPageComponent>> {
    routeCourseId = COURSE_SEED_ID;
    if (webgl) {
      vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(
        {} as unknown as RenderingContext,
      );
    }
    await TestBed.configureTestingModule({
      imports: [WorldsPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: StageMusicService, useValue: { select: vi.fn(), stop: vi.fn() } },
        provideRouter([]),
        { provide: RoadmapDataPort, useClass: port },
        { provide: Archipelago3dService, useValue: mock3d },
        { provide: CoursesService, useValue: { getCohortById: cohort } },
        // The descriptions of the units live in Courses; none of these tests needs them.
        { provide: SectionsService, useValue: { getAllActiveSections: () => of([]) } },
        { provide: CohortContextFacade, useValue: { cohort: signal(cachedCohort) } },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              paramMap: {
                get: (k: string): string | null => (k === 'id' ? routeCourseId : null),
              },
              queryParamMap: {
                get: (k: string): string | null =>
                  k === 'roadmap'
                    ? routeRoadmapId
                    : k === 'group'
                      ? routeGroupId
                      : k === 'from'
                        ? routeFrom
                        : null,
              },
            },
          },
        },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal(role === null ? null : { id: 'student-1', role }),
            roles: computed(() => role ?? undefined),
          },
        },
      ],
    }).compileComponents();
    beforeCreate();
    const fixture = TestBed.createComponent(WorldsPageComponent);
    fixture.detectChanges();
    return fixture;
  }

  /** Islands the page handed to the 3D engine when it started. */
  function islandsDrawn(): ArchipelagoSection[] {
    return mock3d.init.mock.calls[0]?.[1] as ArchipelagoSection[];
  }

  function text(fixture: ComponentFixture<WorldsPageComponent>): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it.each([
    ['student', true],
    ['teacher', false],
    ['gestor', false],
    ['admin', false],
    [null, false],
  ] as const)('only shows the 3D ranking shortcut for a student (%s)', async (role, visible) => {
    const fixture = await create({
      role,
      beforeCreate: (): void => {
        vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue('/o/tup/roadmap/worlds');
      },
    });
    const root = fixture.nativeElement as HTMLElement;

    expect(root.hasAttribute('data-worlds-header')).toBe(true);
    const shortcut = fixture.debugElement.query(By.css('.worlds-hud-right a.worlds-action'));
    expect(shortcut !== null).toBe(visible);
    if (shortcut) {
      expect(shortcut.injector.get(RouterLink).info).toBe(ARCHIPELAGO_RANKING_NAVIGATION);
      expect((shortcut.nativeElement as HTMLAnchorElement).getAttribute('href')).toBe(
        `/o/tup/courses/${encodeURIComponent(COURSE_SEED_ID)}/ranking`,
      );
    }
  });

  it('opens Menú without duplicate inventory with a text button and closes it with Escape', async () => {
    const fixture = await create();
    const root = fixture.nativeElement as HTMLElement;
    const rankingLink = root.querySelector<HTMLAnchorElement>('.worlds-hud-right a.worlds-action');
    expect(rankingLink).not.toBeNull();
    expect(rankingLink?.getAttribute('aria-label')).toBe('Ranking');
    expect(rankingLink?.querySelector('svg')).not.toBeNull();
    const button = root.querySelector<HTMLButtonElement>(
      '.worlds-hud-right button[aria-label="Menú"]',
    );
    expect(button).not.toBeNull();
    expect(button?.querySelector('svg')).toBeNull();
    expect(button?.textContent?.trim()).toBe('Menú');
    expect(root.querySelector('app-inventory-link')).toBeNull();
    button?.click();
    fixture.detectChanges();
    expect(root.querySelector('app-world-settings [role=dialog]')?.textContent).toContain('Menú');
    expect(root.querySelectorAll('app-world-settings input[type=range]')).toHaveLength(2);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(root.querySelector('app-world-settings [role=dialog]')).toBeNull();
  });

  it('inherits the selected theme without forcing conflicting dark tokens', async () => {
    const before = document.documentElement.dataset['theme'];
    const fixture = await create();
    const root = fixture.debugElement.query(By.css('.worlds')).nativeElement as HTMLElement;

    expect(root.dataset['theme']).toBeUndefined();
    expect(root.classList.contains('rm-dark')).toBe(false);
    expect(document.documentElement.dataset['theme']).toBe(before);
  });

  it('leads back to the course that opened the archipelago', async () => {
    const fixture = await create();
    const back = fixture.debugElement.query(By.css('a.worlds-back')).nativeElement as HTMLElement;

    expect(back.getAttribute('href')).toBe(`/courses/${COURSE_SEED_ID}`);
    expect(back.getAttribute('aria-label')).toContain('Mis cursos');
  });

  it('leads back to harbor and binds harbor breadcrumb when from=harbor', async () => {
    routeFrom = 'harbor';
    const bindSpy = vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb');

    const fixture = await create();
    expect(bindSpy).toHaveBeenCalled();
    const back = fixture.debugElement.query(By.css('a.worlds-back')).nativeElement as HTMLElement;

    expect(back.getAttribute('href')).toBe(`/harbor/${COURSE_SEED_ID}`);
    expect(back.getAttribute('aria-label')).toBe('Volver al muelle');
    expect(bindSpy).toHaveBeenCalled();

    const parentFactory = bindSpy.mock.calls[0][0];
    const parentCrumb = parentFactory();
    expect(parentCrumb).toEqual({
      label: 'Muelle',
      path: `/harbor/${COURSE_SEED_ID}`,
    });

    const internals = fixture.componentInstance as unknown as WorldsInternals;
    expect(internals.unitQuery()?.from).toBe('harbor');
  });

  describe('link to the student inventory (HU-35)', () => {
    function inventoryLink(
      fixture: ComponentFixture<WorldsPageComponent>,
    ): HTMLAnchorElement | null {
      return (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
        '.worlds-hud-right app-inventory-link a',
      );
    }

    it('keeps inventory out of the archipelago header', async () => {
      const fixture = await create();

      expect(inventoryLink(fixture)).toBeNull();
    });

    it.each(['teacher', 'admin', 'gestor'])(
      'is not offered to a %s, whom the inventory page would only show a notice',
      async role => {
        const fixture = await create({ role });

        expect(fixture.debugElement.query(By.css('app-inventory-link'))).toBeNull();
      },
    );
  });

  it('changes groups only on confirmation and preserves the five-unit limit', async () => {
    const fixture = await create();
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;
    expect(islandsDrawn().filter(s => !s.parentId).length).toBeLessThanOrEqual(5);
    expect((fixture.nativeElement as HTMLElement).querySelector('.worlds-sections')).toBeNull();
    callbacks.onPassage('next');
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.worlds-passage')?.textContent,
    ).toContain('Ir a la siguiente sección');
    expect(comp.pageIndex()).toBe(0);
    comp.changePage('next');
    expect(comp.pageIndex()).toBe(1);
    expect(comp.chosenId()).toBeNull();
    expect(comp.nearbyPassage()).toBeNull();
    expect(mock3d.placeAtPassage).toHaveBeenCalledWith('previous');
    comp.changePage('previous');
    expect(comp.pageIndex()).toBe(0);
    comp.changePage('previous');
    expect(comp.pageIndex()).toBe(0);
  });

  it('offers section navigation and island entry without WebGL', async () => {
    const fixture = await create({ webgl: false });
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    expect((fixture.nativeElement as HTMLElement).querySelector('.worlds-sections')).not.toBeNull();
    comp.changePage('next');
    fixture.detectChanges();
    expect(comp.pageIndex()).toBe(1);
    const stop = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.route-stop',
    );
    expect(stop?.textContent).toContain('6');
    stop?.click();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    comp.enter();
    expect(comp.chosenId()).toBe('u6');
    // u6 is locked in the seed, including the non-WebGL path.
    expect(navigate).not.toHaveBeenCalled();
    comp.changePage('previous');
    expect(comp.chosenId()).toBeNull();
  });

  it('does not select a distant island or open it before coastal arrival', async () => {
    const fixture = await create();
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;
    callbacks.onNearby(null);
    callbacks.onSelect('u2');
    expect(comp.chosenId()).toBeNull();
    expect(mock3d.sailToward).toHaveBeenCalledWith('u2');
    callbacks.onNearby('u2');
    expect(comp.chosenId()).toBe('u2');
  });

  it('titles the archipelago with the course name from Courses', async () => {
    const fixture = await create();
    const title = fixture.debugElement.query(By.css('.worlds-title')).nativeElement as HTMLElement;

    expect(title.textContent?.trim()).toBe('Archipiélago Programación IV');
  });

  it('uses the matching cached cohort name without requesting it again', async () => {
    const lookup = vi.fn(() => of({ courseBaseName: 'Should not load', settings: {} }));
    const fixture = await create({
      cohort: lookup,
      cachedCohort: {
        id: COURSE_SEED_ID,
        courseBaseName: 'Programación IV',
        settings: { displayName: 'Curso en caché' },
      },
    });
    const title = fixture.debugElement.query(By.css('.worlds-title')).nativeElement as HTMLElement;

    expect(title.textContent?.trim()).toContain('Curso en caché');
    expect(lookup).not.toHaveBeenCalled();
  });

  it('never shows the cohort id as the title when Courses does not answer', async () => {
    const fixture = await create({ cohort: () => throwError(() => new Error('down')) });
    const title = fixture.debugElement.query(By.css('.worlds-title')).nativeElement as HTMLElement;

    expect(title.textContent?.trim()).toBe('Archipiélago de la materia');
  });

  it('floats the navigation and the student status over the map', async () => {
    const fixture = await create();
    const hud = fixture.debugElement.query(By.css('.worlds-hud-layer'))
      .nativeElement as HTMLElement;
    const left = hud.querySelector('.worlds-hud-left');
    const right = hud.querySelector('.worlds-hud-right');

    expect(left?.querySelector('a.worlds-back')).toBeTruthy();
    expect(left?.querySelector('.worlds-title')).toBeTruthy();
    expect(right?.querySelector('app-level-hud')).toBeTruthy();
    // The streak shows here only: the world of a unit keeps its bar to the unit itself.
    expect(right?.querySelector('app-streak')).toBeTruthy();
    expect(right?.querySelector('.worlds-atmosphere')).toBeNull();
    expect(right?.textContent).not.toContain('Día');
    expect(right?.textContent).not.toContain('Ocaso');
    expect(right?.textContent).not.toContain('Noche');
    expect(hud.querySelector('[role="tablist"]')).toBeNull();
    expect(hud.textContent).not.toContain('Mi personaje');
    expect(hud.textContent).not.toContain('Carta Náutica');
    expect(hud.textContent).not.toContain('Zarpa en tu barquito');
  });

  it('starts the 3D engine with at most five main islands', async () => {
    const fixture = await create();
    const comp = fixture.componentInstance as unknown as WorldsInternals;

    expect(fixture.debugElement.query(By.css('canvas'))).toBeTruthy();
    expect(mock3d.init).toHaveBeenCalledTimes(1);
    expect(islandsDrawn()).toHaveLength(Math.min(5, comp.store.sections().length));
    expect(TestBed.inject(StageMusicService).select).toHaveBeenCalledWith('archipelago');
  });

  it('applies progress received while the engine is still waiting for shader readiness', async () => {
    let finishInitialization!: () => void;
    mock3d.init.mockReturnValueOnce(
      new Promise<void>(resolve => {
        finishInitialization = resolve;
      }),
    );
    const fixture = await create();
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    const chestId = comp.store
      .sections()
      .flatMap(section => section.activities)
      .find(activity => activity.type === 'theory')!.id;
    comp.store.markContentRead(chestId);
    TestBed.tick();
    expect(mock3d.updateSections).not.toHaveBeenCalled();

    finishInitialization();
    await Promise.resolve();
    TestBed.tick();
    expect(mock3d.updateSections).toHaveBeenCalledTimes(1);
    const initial = islandsDrawn();
    expect(mock3d.updateSections.mock.calls[0][0]).not.toEqual(initial);
  });

  it('reconciles the latest canvas size after initialization and follows later resizes', async () => {
    let finishInitialization!: () => void;
    mock3d.init.mockReturnValueOnce(
      new Promise<void>(resolve => {
        finishInitialization = resolve;
      }),
    );
    const fixture = await create();
    const canvas = fixture.debugElement.query(By.css('canvas')).nativeElement as HTMLCanvasElement;
    let width = 1200;
    let height = 800;
    vi.spyOn(canvas, 'clientWidth', 'get').mockImplementation(() => width);
    vi.spyOn(canvas, 'clientHeight', 'get').mockImplementation(() => height);
    window.dispatchEvent(new Event('resize'));
    width = 800;
    window.dispatchEvent(new Event('resize'));
    expect(mock3d.resize).not.toHaveBeenCalled();

    width = 900;
    height = 700;
    finishInitialization();
    await Promise.resolve();
    TestBed.tick();
    expect(mock3d.resize).toHaveBeenCalledTimes(1);
    expect(mock3d.resize).toHaveBeenLastCalledWith(900, 700);

    width = 640;
    height = 480;
    window.dispatchEvent(new Event('resize'));
    expect(mock3d.resize).toHaveBeenLastCalledWith(640, 480);
  });

  it('stops music and ignores initialization finishing after the page is destroyed', async () => {
    let finishInitialization!: () => void;
    mock3d.init.mockReturnValueOnce(
      new Promise<void>(resolve => {
        finishInitialization = resolve;
      }),
    );
    const fixture = await create();
    const music = TestBed.inject(StageMusicService);

    fixture.destroy();
    expect(music.stop).toHaveBeenCalled();
    expect(mock3d.destroy).toHaveBeenCalled();
    mock3d.setSelectedSection.mockClear();
    mock3d.updateSections.mockClear();
    mock3d.resize.mockClear();

    finishInitialization();
    await Promise.resolve();

    expect(mock3d.setSelectedSection).not.toHaveBeenCalled();
    expect(mock3d.updateSections).not.toHaveBeenCalled();
    expect(mock3d.resize).not.toHaveBeenCalled();
  });

  it('draws the islands of a course created in the node model (not in the legacy model)', async () => {
    const fixture = await create({
      beforeCreate: () => {
        const port = TestBed.inject(RoadmapDataPort);
        port.createCourse('Álgebra').subscribe(c => (routeCourseId = c.courseCohortId));
        port.addSection(routeCourseId, { name: 'Matrices', xpThreshold: 0 }).subscribe();
        port.addSection(routeCourseId, { name: 'Vectores', xpThreshold: 0 }).subscribe();
      },
    });

    expect(text(fixture)).not.toContain('Archipiélago no encontrado');
    expect(islandsDrawn().map(s => s.title)).toEqual(['Matrices', 'Vectores']);
  });

  it('selecting an island shows its floating arcade card', async () => {
    const fixture = await create();
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;

    // The first unit is the one the seed leaves open; later ones come locked by the backend.
    const open = comp.store.sections()[0];
    // Move the boat to a locked island first, so landing back on the open one is a real change.
    callbacks.onSelect(comp.store.sections()[1].id);
    callbacks.onSelect(open.id);
    callbacks.onNearby(open.id);
    fixture.detectChanges();

    expect(mock3d.sailToward).toHaveBeenCalledWith(open.id);
    expect(mock3d.setSelectedSection).toHaveBeenLastCalledWith(open.id);
    expect(text(fixture)).toContain(open.name);
    expect(text(fixture)).toContain('ENTRAR A LA ISLA');
  });

  describe('closing the unit card', () => {
    async function withCardOpen(): Promise<{
      fixture: ComponentFixture<WorldsPageComponent>;
      comp: WorldsInternals;
      callbacks: EngineCallbacks;
      name: string;
    }> {
      const fixture = await create();
      const comp = fixture.componentInstance as unknown as WorldsInternals;
      const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;
      const open = comp.store.sections()[0];
      callbacks.onSelect(open.id);
      fixture.detectChanges();
      expect(text(fixture)).toContain('ENTRAR A LA ISLA');
      return { fixture, comp, callbacks, name: open.name };
    }

    it('a click anywhere but an island closes it', async () => {
      const { fixture, callbacks } = await withCardOpen();
      callbacks.onDeselect();
      fixture.detectChanges();
      expect(text(fixture)).not.toContain('ENTRAR A LA ISLA');
    });

    it('Escape closes it too', async () => {
      const { fixture } = await withCardOpen();
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
      expect(text(fixture)).not.toContain('ENTRAR A LA ISLA');
    });

    it('clears the card when the boat leaves the coast', async () => {
      const fixture = await create();
      const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;
      callbacks.onNearby(null);
      fixture.detectChanges();
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-island-dock-card'),
      ).toBeNull();
    });
  });

  describe('where the boat waits when coming back from a unit', () => {
    it('starts at the island it was docked at, not at the first one', async () => {
      let farAway = '';
      const fixture = await create({
        beforeCreate: () => {
          farAway = 'u6';
          TestBed.inject(ArchipelagoDockService).remember(COURSE_SEED_ID, farAway);
        },
      });
      const comp = fixture.componentInstance as unknown as WorldsInternals;
      expect(comp.store.sections().map(u => u.id)).toContain(farAway);
      expect(mock3d.init.mock.calls[0][3]).toBe(farAway);
      expect(comp.pageIndex()).toBe(1);
      expect(islandsDrawn().map(s => s.id)).toContain(farAway);
      // Its card opens too, so the student sees where the boat waits
      expect(text(fixture)).toContain(comp.store.sections().find(u => u.id === farAway)!.name);
    });

    it('starts at the first island in a course it never sailed', async () => {
      const fixture = await create();
      const comp = fixture.componentInstance as unknown as WorldsInternals;
      expect(mock3d.init.mock.calls[0][3]).toBe(comp.store.sections()[0].id);
    });

    it('falls back to the first island when the remembered one is gone', async () => {
      const fixture = await create({
        beforeCreate: () =>
          TestBed.inject(ArchipelagoDockService).remember(COURSE_SEED_ID, 'deleted-unit'),
      });
      const comp = fixture.componentInstance as unknown as WorldsInternals;
      expect(mock3d.init.mock.calls[0][3]).toBe(comp.store.sections()[0].id);
    });

    it('remembers the island it docks at and the unit it enters', async () => {
      const fixture = await create();
      const comp = fixture.componentInstance as unknown as WorldsInternals;
      const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;
      const docks = TestBed.inject(ArchipelagoDockService);
      // Entering navigates to the unit: no routes here, so the navigation is only recorded
      vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const [open, other] = comp.store.sections();

      callbacks.onNearby(other.id);
      expect(docks.lastOf(COURSE_SEED_ID)).toBe(other.id);

      callbacks.onNearby(open.id);
      comp.enter();
      expect(docks.lastOf(COURSE_SEED_ID)).toBe(open.id);
    });
  });

  describe('before the archipelago is there', () => {
    /** Roadmap adapter whose read of the course answers with `answer`. */
    function portAnswering(answer: Observable<never>): new () => InMemoryRoadmapAdapter {
      return class extends InMemoryRoadmapAdapter {
        override getRoadmap(): Observable<never> {
          return answer;
        }
      };
    }

    it('says it is loading, with the shared 3D loader, while the course is on its way', async () => {
      const fixture = await create({ port: portAnswering(NEVER) });

      const loader = fixture.debugElement.query(
        By.css('.worlds-loading-page app-avatar-run-loader'),
      );
      expect(loader).toBeTruthy();
      // Same as the world: the loader sits on the page without its own card.
      expect((loader.nativeElement as HTMLElement).classList.contains('is-bare')).toBe(true);
      expect(text(fixture)).toContain('Cargando…');
      expect(text(fixture)).not.toContain('Archipiélago no encontrado');
    });

    it('says the archipelago was not found only when the course has no roadmap (404)', async () => {
      const fixture = await create({ port: portAnswering(throwError(() => ({ status: 404 }))) });

      expect(text(fixture)).toContain('Archipiélago no encontrado');
      expect(fixture.debugElement.query(By.css('generic-spinner'))).toBeNull();
    });

    it('shows the not-found state for a malformed course id (400)', async () => {
      const fixture = await create({ port: portAnswering(throwError(() => ({ status: 400 }))) });

      expect(text(fixture)).toContain('Archipiélago no encontrado');
      expect(text(fixture)).not.toContain('No pudimos cargar el archipiélago');
      expect(fixture.debugElement.query(By.css('generic-spinner'))).toBeNull();
    });

    it('tells a student who is not enrolled (403) to go back, without asking to retry', async () => {
      const fixture = await create({
        port: portAnswering(
          throwError(() => ({ status: 403, code: 'ROADMAP_STUDENT_NOT_ENROLLED' })),
        ),
      });

      expect(text(fixture)).toContain('No estás inscripto en este curso');
      expect(text(fixture)).toContain('Volver a Mis cursos');
      expect(text(fixture)).not.toContain('Revisá tu conexión');
      expect(text(fixture)).not.toContain('Reintentar');
    });

    it('gives the general refusal for any other 403, such as a commission that is not theirs', async () => {
      const fixture = await create({
        port: portAnswering(throwError(() => ({ status: 403, code: 'ROADMAP_GROUP_NOT_MEMBER' }))),
      });

      expect(text(fixture)).toContain('No tenés acceso a este archipiélago');
      expect(text(fixture)).toContain('Volver a Mis cursos');
      expect(text(fixture)).not.toContain('No estás inscripto');
      expect(text(fixture)).not.toContain('Reintentar');
    });

    it('offers to retry when the read fails for another reason, instead of loading forever', async () => {
      const fixture = await create({ port: portAnswering(throwError(() => ({ status: 503 }))) });

      expect(text(fixture)).toContain('No pudimos cargar el archipiélago');
      expect(text(fixture)).toContain('Reintentar');
      expect(text(fixture)).not.toContain('Archipiélago no encontrado');
    });

    it('shows the loading overlay until the 3D engine finishes initialization', async () => {
      let finishInit!: () => void;
      mock3d.init.mockReturnValueOnce(
        new Promise<void>(resolve => {
          finishInit = resolve;
        }),
      );

      const fixture = await create({ webgl: true });
      const overlayLoader = fixture.debugElement.query(
        By.css('.worlds-loading-overlay app-avatar-run-loader'),
      );
      expect(overlayLoader).toBeTruthy();
      // The overlay covers the scene; the loader floats on it without its own card.
      expect((overlayLoader.nativeElement as HTMLElement).classList.contains('is-bare')).toBe(true);

      finishInit();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(fixture.debugElement.query(By.css('.worlds-loading-overlay'))).toBeNull();
    });
  });

  it('without WebGL it renders the accessible DOM route instead of a blank page', async () => {
    const fixture = await create({ webgl: false });

    expect(fixture.debugElement.query(By.css('canvas'))).toBeNull();
    expect(mock3d.init).not.toHaveBeenCalled();
    expect(fixture.debugElement.query(By.css('.worlds-route-fallback'))).not.toBeNull();
    expect(text(fixture)).toContain('El camino une las unidades en orden');
  });

  it('keeps the accessible route available with WebGL and selects a stop by keyboard control', async () => {
    const fixture = await create({ webgl: true });
    const root = fixture.nativeElement as HTMLElement;
    const stops = root.querySelectorAll<HTMLButtonElement>('.worlds-route .route-stop');

    expect(root.querySelector('canvas')).not.toBeNull();
    expect(stops.length).toBeGreaterThan(0);
    expect(stops[0]?.getAttribute('aria-label')).toContain('Salida');

    const target = stops[1];
    if (!target) throw new Error('the course has no second route stop');
    target.click();
    const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;
    expect(mock3d.sailToward).toHaveBeenCalledWith('u2');
    callbacks.onNearby('u2');
    fixture.detectChanges();
    expect(target.getAttribute('aria-current')).toBe('true');
  });

  it('in 3D it shows the floating card when hovering over an island', async () => {
    const fixture = await create();
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    const sectionSeed = comp.store.sections()[0];
    expect(sectionSeed).toBeTruthy();

    comp.hoveredId.set(sectionSeed.id);
    comp.hoverPos.set({ x: 300, y: 300 });
    fixture.detectChanges();

    const tooltip = (fixture.nativeElement as HTMLElement).querySelector('.hover-card');
    expect(tooltip).toBeTruthy();
    expect(tooltip?.textContent).toContain(sectionSeed.name);
  });

  it('updates the sections live when receiving the course_updated event', async () => {
    const fixture = await create();
    const syncChannel = TestBed.inject(SyncChannelService);
    syncChannel.broadcast({ type: 'course_updated', courseId: COURSE_SEED_ID });
    fixture.detectChanges();

    expect(mock3d.updateSections).toHaveBeenCalled();
    const toast = (fixture.nativeElement as HTMLElement).querySelector('.toast');
    expect(toast?.textContent).toContain('Archipiélago actualizado');
  });

  it('an island is complete only with its chests read and its towers passed', async () => {
    const fixture = await create();
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    const section = comp.store.sections()[0];
    const chests = section.activities.filter(a => a.type === 'theory').map(a => a.id);
    const towers = section.activities.filter(a => a.type !== 'theory').map(a => a.id);
    const completed = (ids: string[]): void => {
      Object.defineProperty(comp.store, 'completedNodeIds', { value: () => new Set(ids) });
    };

    completed(chests);
    expect(comp.complete(section.id)).toBe(false);

    completed([...chests, ...towers]);
    expect(comp.complete(section.id)).toBe(true);
  });

  it('counts only the readings the backend has, not marks this browser kept', async () => {
    const fixture = await create();
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    const section = comp.store.sections()[0];
    const chests = section.activities.filter(a => a.type === 'theory').map(a => a.id);
    const towers = section.activities.filter(a => a.type !== 'theory').map(a => a.id);
    expect(chests.length).toBeGreaterThan(0);
    // A chest marked read before its POST answered (older versions) is not a reading.
    localStorage.setItem(`educa.visited.${COURSE_SEED_ID}`, JSON.stringify({ v: chests }));
    Object.defineProperty(comp.store, 'completedNodeIds', { value: () => new Set(towers) });

    expect(comp.visitedOf(section.id)).toBe(0);
    expect(comp.complete(section.id)).toBe(false);
  });

  it('a unit with a pending zone is not complete, though the zone challenge is on its own island (HU-58)', async () => {
    class WithZone extends InMemoryRoadmapAdapter {
      override getRoadmap(courseId: string): Observable<Roadmap> {
        return super.getRoadmap(courseId).pipe(
          map(roadmap => ({
            ...roadmap,
            sections: roadmap.sections.map((section, index) =>
              index === 0
                ? {
                    ...section,
                    subsections: [
                      {
                        id: 'zone-1',
                        name: 'Bosque de práctica',
                        xpThreshold: 0,
                        order: 1,
                        parentSectionId: section.id,
                        activities: [
                          {
                            id: 'zone-challenge',
                            name: 'Desafío del bosque',
                            type: 'theoretical-challenge' as const,
                            isMandatory: true,
                            allowedRetries: 1,
                            positionX: 0,
                            positionY: 0,
                          },
                        ],
                      },
                    ],
                  }
                : section,
            ),
          })),
        );
      }
    }
    const fixture = await create({ port: WithZone });
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    const section = comp.store.sections()[0];
    const chests = section.activities.filter(a => a.type === 'theory').map(a => a.id);
    const towers = section.activities.filter(a => a.type !== 'theory').map(a => a.id);
    Object.defineProperty(comp.store, 'completedNodeIds', {
      value: () => new Set([...chests, ...towers]),
    });
    expect(comp.complete(section.id)).toBe(false);

    Object.defineProperty(comp.store, 'completedNodeIds', {
      value: () => new Set([...chests, ...towers, 'zone-challenge']),
    });
    expect(comp.complete(section.id)).toBe(true);
  });

  it('an island without challenges is complete once its chests are read: it has no tower to pass', async () => {
    class ContentOnly extends InMemoryRoadmapAdapter {
      override getRoadmap(courseId: string): Observable<Roadmap> {
        return super.getRoadmap(courseId).pipe(
          map(roadmap => ({
            ...roadmap,
            sections: roadmap.sections.map(section => ({
              ...section,
              activities: section.activities.filter(a => a.type === 'theory'),
            })),
          })),
        );
      }
    }
    const fixture = await create({ port: ContentOnly });
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    const section = comp.store.sections()[0];
    const chests = section.activities.map(a => a.id);
    expect(chests.length).toBeGreaterThan(0);

    Object.defineProperty(comp.store, 'completedNodeIds', { value: () => new Set<string>() });
    expect(comp.complete(section.id)).toBe(false);

    Object.defineProperty(comp.store, 'completedNodeIds', { value: () => new Set(chests) });
    expect(comp.complete(section.id)).toBe(true);
  });

  it('locks an island whose unit rules are not met, derived on the front (no backend reason)', async () => {
    const fixture = await create({
      beforeCreate: () => {
        // The backend never reports `unit_prerequisite_pending`: the lock is derived from the rules.
        TestBed.inject(RoadmapDataPort)
          .updateSectionRules(COURSE_SEED_ID, 'u2', 'AND', ['u1'])
          .subscribe();
      },
    });
    TestBed.tick();
    const comp = fixture.componentInstance as unknown as WorldsInternals;

    expect(comp.lockMessage('u1')).toBeNull();
    expect(comp.lockMessage('u2')).toContain('Fundamentos');
  });

  it('rebuilds the 3D islands only when the progress changes what they show', async () => {
    const fixture = await create();
    const comp = fixture.componentInstance as unknown as WorldsInternals;
    TestBed.tick();
    // The progress that arrives with the course is already drawn by init(): no rebuild.
    expect(mock3d.updateSections).not.toHaveBeenCalled();

    const chestId = comp.store
      .sections()
      .flatMap(s => s.activities)
      .find(a => a.type === 'theory')!.id;
    comp.store.markContentRead(chestId);
    TestBed.tick();
    expect(mock3d.updateSections).toHaveBeenCalledTimes(1);

    // Reading the same chest again refetches the progress, but no island changes.
    comp.store.markContentRead(chestId);
    TestBed.tick();
    expect(mock3d.updateSections).toHaveBeenCalledTimes(1);
  });

  describe('group of the student (HU-44, T-33.1)', () => {
    const GROUPS = [
      { id: 'g-1', name: '2W1' },
      { id: 'g-2', name: '2W2' },
    ];

    /** Seed course read through the group filter: the backend says which groups the student has. */
    function groupedAdapter(
      groups: typeof GROUPS,
      askFirst = false,
    ): new () => InMemoryRoadmapAdapter {
      return class extends InMemoryRoadmapAdapter {
        override getRoadmap(courseCohortId: string, groupId?: string): Observable<Roadmap> {
          if (askFirst && !groupId) {
            return throwError(() => ({ status: 400, availableGroups: groups }));
          }
          return super.getRoadmap(courseCohortId).pipe(
            map(roadmap => ({
              ...roadmap,
              groupSelection: { availableGroups: groups, selectedGroupId: groupId ?? groups[0].id },
            })),
          );
        }
      };
    }

    function groupSelect(fixture: ComponentFixture<WorldsPageComponent>): HTMLSelectElement | null {
      return (fixture.nativeElement as HTMLElement).querySelector('generic-select select');
    }

    it('lets a student in several groups pick which one to see', async () => {
      const fixture = await create({ port: groupedAdapter(GROUPS) });
      await fixture.whenStable();
      fixture.detectChanges();
      const comp = fixture.componentInstance as unknown as WorldsInternals;
      const select = groupSelect(fixture);
      const options = [...(select?.options ?? [])].map(option => option.textContent?.trim());

      expect(options).toEqual(expect.arrayContaining(['2W1', '2W2']));
      select!.value = 'g-2';
      select!.dispatchEvent(new Event('change'));
      await fixture.whenStable();

      expect(comp.store.selectedGroupId()).toBe('g-2');
    });

    it('shows no selector for a student in a single group', async () => {
      const fixture = await create({ port: groupedAdapter([GROUPS[0]]) });
      await fixture.whenStable();
      fixture.detectChanges();

      expect(groupSelect(fixture)).toBeNull();
    });

    it.each([null, 'g-1'])(
      'enters the selected group after changing it, instead of the initial route group %s',
      async initialGroup => {
        routeGroupId = initialGroup;
        routeRoadmapId = 'r-practice';
        const fixture = await create({ port: groupedAdapter(GROUPS) });
        await fixture.whenStable();
        fixture.detectChanges();
        const select = groupSelect(fixture)!;
        select.value = 'g-2';
        select.dispatchEvent(new Event('change'));
        await fixture.whenStable();
        fixture.detectChanges();
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        const comp = fixture.componentInstance as unknown as WorldsInternals;
        const [open] = comp.store.sections();
        const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;
        callbacks.onSelect(open.id);
        comp.enter();

        expect(navigate).toHaveBeenLastCalledWith(['/roadmap/play', COURSE_SEED_ID, open.id], {
          queryParams: { roadmap: 'r-practice', group: 'g-2' },
        });
      },
    );

    it('asks to pick a group first when the backend needs one, instead of a load error', async () => {
      const fixture = await create({ port: groupedAdapter(GROUPS, true) });
      await fixture.whenStable();
      fixture.detectChanges();

      expect(text(fixture)).toContain('Elegí tu comisión');
      expect(text(fixture)).not.toContain('No pudimos cargar el archipiélago');
      expect(groupSelect(fixture)).not.toBeNull();
    });
  });

  describe('non-primary roadmap selection (T-62.5 / D-2)', () => {
    it('opens store with roadmap id and preserves ?roadmap when navigating to a unit', async () => {
      routeRoadmapId = 'r-practice';
      const fixture = await create();
      await fixture.whenStable();
      fixture.detectChanges();

      const router = TestBed.inject(Router);
      const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      const comp = fixture.componentInstance as unknown as WorldsInternals;
      const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;

      expect(comp.store.roadmapId()).toBe('r-practice');

      const [open] = comp.store.sections();
      callbacks.onSelect(open.id);
      comp.enter();

      expect(navigateSpy).toHaveBeenCalledWith(['/roadmap/play', COURSE_SEED_ID, open.id], {
        queryParams: { roadmap: 'r-practice' },
      });
    });

    it('keeps the roadmap and the commission when leaving the out-of-lives notice', async () => {
      routeRoadmapId = 'r-practice';
      routeGroupId = 'g-2';
      const fixture = await create();
      await fixture.whenStable();
      fixture.detectChanges();

      const router = TestBed.inject(Router);
      const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      const comp = fixture.componentInstance as unknown as WorldsInternals;

      comp.outOfLives.set({ sectionId: 's-9' });
      comp.backToRoadmapFromNotice();

      // Without the query params the destination reopens the primary roadmap and another group.
      expect(navigateSpy).toHaveBeenCalledWith([`/roadmap/play/${COURSE_SEED_ID}/s-9`], {
        queryParams: { roadmap: 'r-practice', group: 'g-2' },
      });
    });

    it('walks to the recovery node of the course from the notice', async () => {
      const fixture = await create();
      await fixture.whenStable();
      fixture.detectChanges();

      const store = TestBed.inject(RoadmapStore);
      const unit = store.sections()[0];
      store.addActivity(unit.id, {
        name: 'Recuperación',
        type: 'theoretical-challenge',
        isMandatory: false,
        challengeId: 'challenge-recovery',
        livesPolicy: 'RECOVERY',
      });
      await fixture.whenStable();
      fixture.detectChanges();
      const recovery = store
        .sections()
        .flatMap(section => section.activities)
        .find(activity => activity.livesPolicy === 'RECOVERY');
      expect(recovery).toBeDefined();

      const router = TestBed.inject(Router);
      const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      const comp = fixture.componentInstance as unknown as WorldsInternals;

      comp.outOfLives.set({ sectionId: 's-9' });
      comp.goToRecoveryNode();

      // The way out walks to the node, so the student lands on the challenge and not on the unit.
      expect(navigateSpy).toHaveBeenCalledWith([`/roadmap/play/${COURSE_SEED_ID}/${unit.id}`], {
        queryParams: { node: recovery!.id },
      });
    });

    /** Student roadmap list with two choices, so the selector can switch between them. */
    function twoRoadmapChoices(): void {
      vi.spyOn(TestBed.inject(CourseRoadmapsService), 'listResource').mockReturnValue({
        value: signal([
          { roadmapId: 'r-a', name: 'A' },
          { roadmapId: 'r-b', name: 'B' },
        ]),
      } as unknown as ReturnType<CourseRoadmapsService['listResource']>);
    }

    it('enters a unit of the roadmap picked in the selector, not of the initial one', async () => {
      routeRoadmapId = 'r-a';
      const fixture = await create({ beforeCreate: twoRoadmapChoices });
      await fixture.whenStable();
      fixture.detectChanges();
      const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const comp = fixture.componentInstance as unknown as WorldsInternals;
      const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;

      comp.selectRoadmap('r-b');
      await fixture.whenStable();
      const [open] = comp.store.sections();
      callbacks.onSelect(open.id);
      comp.enter();

      expect(navigateSpy).toHaveBeenLastCalledWith(['/roadmap/play', COURSE_SEED_ID, open.id], {
        queryParams: { roadmap: 'r-b' },
      });
    });

    it('reloads the roadmap picked in the selector when the course is updated', async () => {
      routeRoadmapId = 'r-a';
      const fixture = await create({ beforeCreate: twoRoadmapChoices });
      await fixture.whenStable();
      vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const comp = fixture.componentInstance as unknown as WorldsInternals;
      comp.selectRoadmap('r-b');
      const openSpy = vi.spyOn(comp.store, 'open');

      TestBed.inject(SyncChannelService).broadcast({
        type: 'course_updated',
        courseId: COURSE_SEED_ID,
      });

      expect(openSpy).toHaveBeenCalledWith(COURSE_SEED_ID, 'r-b');
    });

    it('defaults to primary roadmap (null) when query param is absent', async () => {
      routeRoadmapId = null;
      const fixture = await create();
      await fixture.whenStable();
      fixture.detectChanges();

      const router = TestBed.inject(Router);
      const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      const comp = fixture.componentInstance as unknown as WorldsInternals;
      const callbacks = mock3d.init.mock.calls[0][2] as EngineCallbacks;

      expect(comp.store.roadmapId()).toBeNull();

      const [open] = comp.store.sections();
      callbacks.onSelect(open.id);
      comp.enter();

      expect(navigateSpy).toHaveBeenCalledWith(['/roadmap/play', COURSE_SEED_ID, open.id], {
        queryParams: undefined,
      });
    });
  });
});

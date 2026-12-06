import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router, RouterLink } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CoursesService } from '../../../courses/data-access/courses.service';
import { CourseChestConfigService } from '../../data-access/chest-game/course-chest-config.service';
import type { CourseChestConfig } from '../../domain/chest-game';
import { COURSE_SEED_ID } from '../../data-access/mocks/seed';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';
import type { Roadmap } from '../../data-access/roadmap/roadmap.models';
import { RoadmapSelection } from '../../data-access/roadmap/roadmap-selection';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { provideRoadmapEditorTesting } from '../../embeds/roadmap-editor.testing';
import { CourseEditorPageComponent } from './course-editor-page.component';

@Component({ selector: 'app-map-view-stub', template: 'map view' })
class MapViewStub {}

@Component({ selector: 'app-roadmaps-view-stub', template: 'roadmaps view' })
class RoadmapsViewStub {}
@Component({ selector: 'app-badges-view-stub', template: 'badges view' })
class BadgesViewStub {}

describe('CourseEditorPageComponent (map of the course roadmap)', () => {
  let harness: RouterTestingHarness;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRoadmapEditorTesting(),
        {
          provide: CourseChestConfigService,
          useValue: {
            fetch: (): Observable<CourseChestConfig> =>
              of({
                enabled: true,
                rewardCoins: 2,
                cooldownHours: 6,
                jitterPercent: 25,
                expirationHours: null,
              }),
            save: vi.fn(),
          },
        },
        // The roadmap only carries the course id: its name comes from Courses.
        {
          provide: CoursesService,
          useValue: {
            getCohortById: (): Observable<object> => of({ courseBaseName: 'Programación IV' }),
          },
        },
        provideRouter([
          {
            path: 'teacher/course/:id',
            component: CourseEditorPageComponent,
            children: [
              { path: '', pathMatch: 'full', redirectTo: 'map' },
              { path: 'map', component: MapViewStub },
              { path: 'roadmaps', component: RoadmapsViewStub },
              { path: 'roadmaps/setup', component: RoadmapsViewStub },
              { path: 'graph', pathMatch: 'full', redirectTo: 'map' },
            ],
          },
        ]),
      ],
    });
  });

  afterEach(() => {
    localStorage.clear();
    vi.clearAllMocks();
  });

  async function open(courseId: string, suffix = ''): Promise<HTMLElement> {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(`/teacher/course/${courseId}${suffix}`);
    harness.detectChanges();
    const page = harness.routeNativeElement;
    if (!page) throw new Error('the editor page is not on screen');
    return page;
  }

  it('opens the course of the route on its map, with its header', async () => {
    const page = await open(COURSE_SEED_ID);
    const store = TestBed.inject(RoadmapStore);

    expect(TestBed.inject(Router).url).toBe(`/teacher/course/${COURSE_SEED_ID}/map`);
    expect(store.courseCohortId()).toBe(COURSE_SEED_ID);
    expect(page.querySelector('.editor-title')?.textContent).toContain('Programación IV');
    expect(page.querySelector('.editor-title')?.textContent).not.toContain(COURSE_SEED_ID);
    expect(page.textContent).toContain(`${store.sections().length} unidades`);
    expect(page.textContent).toContain('map view');
  });

  it('says the name is unavailable instead of "new course" when Courses does not answer', async () => {
    TestBed.overrideProvider(CoursesService, {
      useValue: { getCohortById: (): Observable<object> => throwError(() => new Error('down')) },
    });
    const page = await open(COURSE_SEED_ID);

    expect(page.querySelector('.editor-title')?.textContent).toContain(
      'Nombre de la materia no disponible',
    );
    expect(page.querySelector('.editor-title')?.textContent).not.toContain('Curso nuevo');
    expect(page.querySelector('.name-note')?.textContent).toContain('Recargá la página');
  });

  it('opens on the nodes view, with the tabs of the course editor', async () => {
    const page = await open(COURSE_SEED_ID);
    const links = harness.fixture.debugElement
      .queryAll(By.directive(RouterLink))
      .map(el => el.injector.get(RouterLink).urlTree?.toString());
    const tabs = [...page.querySelectorAll<HTMLElement>('[role="tab"]')];

    expect(tabs.map(t => t.textContent?.trim())).toEqual([
      'Mapa de aprendizaje',
      'Mapas del curso',
      'Insignias',
      'Cofre del tesoro',
    ]);
    expect(tabs[0].getAttribute('aria-selected')).toBe('true');
    expect(page.textContent).toContain('map view');
    // The nodes are still edited in the course, where it leads back
    expect(links).not.toContain(`/teacher/course/${COURSE_SEED_ID}/list`);
    expect(page.textContent).toContain('Volver al curso');
    expect(page.textContent).toContain('Editar los nodos en la materia');
    expect(links).toContain(`/courses/${COURSE_SEED_ID}/general`);
  });

  it('puts the way back to the course above the head, and the nodes link in the head only on the nodes view', async () => {
    const page = await open(COURSE_SEED_ID);
    const bar = (): HTMLElement => page.querySelector<HTMLElement>('.editor-tabbar')!;
    const back = (): HTMLElement | null => page.querySelector<HTMLElement>('app-back-link');

    expect(bar().querySelector('[role="tablist"]')).not.toBeNull();
    expect(back()?.textContent).toContain('Volver al curso');
    expect(back()?.nextElementSibling?.classList.contains('editor-head')).toBe(true);
    // The link lives in the head, never on the tab row, so the tabs stay where they are.
    expect(page.querySelector('.editor-head')?.textContent).toContain(
      'Editar los nodos en la materia',
    );
    expect(bar().textContent).not.toContain('Editar los nodos');

    page.querySelectorAll<HTMLElement>('[role="tab"]')[1].click();
    await harness.fixture.whenStable();
    harness.detectChanges();

    expect(back()?.textContent).toContain('Volver al curso');
    expect(page.querySelector('.editor-head')?.textContent).not.toContain(
      'Editar los nodos en la materia',
    );
  });

  it('syncs the units with Courses on entering, like the course content', async () => {
    const page = await open(COURSE_SEED_ID);

    expect(page.querySelector('app-roadmap-course-status')).not.toBeNull();
    expect(page.textContent).not.toContain('Sincronizar');
  });

  it('opens the roadmaps tab on its route, marking it as the current one (T-57.3)', async () => {
    const page = await open(COURSE_SEED_ID, '/roadmaps');
    const tabs = [...page.querySelectorAll<HTMLElement>('[role="tab"]')];

    expect(tabs[1].textContent?.trim()).toBe('Mapas del curso');
    expect(tabs[1].getAttribute('aria-selected')).toBe('true');
    expect(tabs[0].getAttribute('aria-selected')).toBe('false');
    expect(page.querySelector('#course-editor-panel-roadmaps')?.textContent).toContain(
      'roadmaps view',
    );
    // Editing the nodes in the course belongs to the nodes view only
    expect(page.textContent).not.toContain('Editar los nodos en la materia');
  });

  it('moves between the nodes and the roadmaps tabs through their routes (T-57.3)', async () => {
    const page = await open(COURSE_SEED_ID);
    const router = TestBed.inject(Router);
    const tab = (i: number): HTMLElement => page.querySelectorAll<HTMLElement>('[role="tab"]')[i];

    tab(1).click();
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(router.url).toBe(`/teacher/course/${COURSE_SEED_ID}/roadmaps`);
    expect(page.textContent).toContain('roadmaps view');

    tab(0).click();
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(router.url).toBe(`/teacher/course/${COURSE_SEED_ID}/map`);
    expect(page.textContent).toContain('map view');
  });

  // A rule with only a minimum XP draws no connection, and the header said «0 prerrequisitos».
  it('counts an XP-only rule as a prerequisite and words each count of one in singular', async () => {
    const roadmap: Roadmap = {
      courseCohortId: COURSE_SEED_ID,
      name: 'Programación IV',
      connections: [],
      sections: [
        {
          id: 'u1',
          name: 'Unidad 1',
          xpThreshold: 0,
          order: 1,
          activities: [
            {
              id: 'video',
              name: 'Video',
              type: 'theory',
              isMandatory: true,
              allowedRetries: 0,
              positionX: 0,
              positionY: 0,
              rule: { op: 'AND', operands: [], minXp: 1 },
            },
          ],
        },
      ],
    };
    const port = TestBed.inject(RoadmapDataPort);
    vi.spyOn(port, 'getRoadmap').mockReturnValue(of(roadmap));
    vi.spyOn(port, 'syncSections').mockReturnValue(of(roadmap));
    const page = await open(COURSE_SEED_ID);
    await harness.fixture.whenStable();
    harness.detectChanges();
    const badges = page.querySelector('.editor-counts')?.textContent ?? '';

    expect(badges).toContain('1 unidad');
    expect(badges).toContain('1 nodo');
    expect(badges).toContain('1 prerrequisito');
    expect(badges).not.toMatch(/unidades|nodos|prerrequisitos/);
  });

  it('opens the primary roadmap on the map without ?roadmap=', async () => {
    const page = await open(COURSE_SEED_ID, '/map');
    const store = TestBed.inject(RoadmapStore);

    expect(store.roadmapId()).toBeNull();
    expect(TestBed.inject(RoadmapSelection).selected()).toBeNull();
    expect(page.querySelector('.other-roadmap')).toBeNull();
  });

  it('opens the picked roadmap on the map with ?roadmap=, without syncing it with Courses', async () => {
    const port = TestBed.inject(RoadmapDataPort);
    const sync = vi.spyOn(port, 'syncSections');
    const page = await open(COURSE_SEED_ID, '/map?roadmap=r-2');
    await harness.fixture.whenStable();
    const store = TestBed.inject(RoadmapStore);

    expect(store.roadmapId()).toBe('r-2');
    expect(TestBed.inject(RoadmapSelection).selected()).toEqual({
      courseCohortId: COURSE_SEED_ID,
      roadmapId: 'r-2',
    });
    expect(page.querySelector('.other-roadmap')?.textContent).toContain(
      'Estás editando un roadmap que no es el principal',
    );
    expect(sync).not.toHaveBeenCalled();
  });

  it('goes back to the primary roadmap when the map loses ?roadmap=', async () => {
    await open(COURSE_SEED_ID, '/map?roadmap=r-2');
    await harness.navigateByUrl(`/teacher/course/${COURSE_SEED_ID}/map`);
    harness.detectChanges();

    expect(TestBed.inject(RoadmapStore).roadmapId()).toBeNull();
    expect(TestBed.inject(RoadmapSelection).selected()).toBeNull();
  });

  // The map, roadmaps, badges and chest tabs each keep their own route or query state.
  describe('the tabs', () => {
    beforeEach(() => {
      // The shared routes have no badges child; these mirror roadmap.routes.ts with all three.
      TestBed.inject(Router).resetConfig([
        {
          path: 'teacher/course/:id',
          component: CourseEditorPageComponent,
          children: [
            { path: '', pathMatch: 'full', redirectTo: 'map' },
            { path: 'map', component: MapViewStub },
            { path: 'roadmaps', component: RoadmapsViewStub },
            { path: 'roadmaps/setup', component: RoadmapsViewStub },
            { path: 'graph', pathMatch: 'full', redirectTo: 'map' },
            { path: 'badges', component: BadgesViewStub },
          ],
        },
      ]);
    });

    /** The editor page of the current route. */
    const editor = (): CourseEditorPageComponent =>
      harness.fixture.debugElement.query(By.directive(CourseEditorPageComponent))
        .componentInstance as CourseEditorPageComponent;

    /** A tab button by its id, as GenericTabs renders it (`course-editor-tab-<id>`). */
    const tab = (page: HTMLElement, id: string): HTMLElement =>
      page.querySelector<HTMLElement>(`#course-editor-tab-${id}`)!;

    /** Full address of the editor of the seed course. */
    const at = (suffix: string): string => `/teacher/course/${COURSE_SEED_ID}${suffix}`;

    async function choose(page: HTMLElement, id: string): Promise<void> {
      tab(page, id).click();
      await harness.fixture.whenStable();
      harness.detectChanges();
    }

    it('labels the four tabs in order and ties each label to its tab id', async () => {
      const page = await open(COURSE_SEED_ID);
      const tabs = [...page.querySelectorAll<HTMLElement>('[role="tab"]')];

      expect(
        tabs.map(item => [item.getAttribute('data-tab-id'), item.textContent?.trim()]),
      ).toEqual([
        ['nodes', 'Mapa de aprendizaje'],
        ['roadmaps', 'Mapas del curso'],
        ['badges', 'Insignias'],
        ['chest', 'Cofre del tesoro'],
      ]);
    });

    it.each<[string, string, string]>([
      ['', 'nodes', 'map view'],
      ['/map', 'nodes', 'map view'],
      ['/roadmaps', 'roadmaps', 'roadmaps view'],
      ['/roadmaps/setup', 'roadmaps', 'roadmaps view'],
      ['/graph', 'nodes', 'map view'],
      ['/badges', 'badges', 'badges view'],
    ])('the route %j opens the %s tab', async (suffix, id, view) => {
      const page = await open(COURSE_SEED_ID, suffix);

      expect(editor().activeTab()).toBe(id);
      expect(tab(page, id).getAttribute('aria-selected')).toBe('true');
      expect(page.querySelectorAll('[role="tab"][aria-selected="true"]')).toHaveLength(1);
      expect(page.querySelector(`#course-editor-panel-${id}`)?.textContent).toContain(view);
      expect(page.textContent?.includes('Editar los nodos en la materia')).toBe(id === 'nodes');
    });

    it('opens the chest settings from ?tab=cofre on any route, and only for that value', async () => {
      const page = await open(COURSE_SEED_ID, '/graph?tab=cofre');

      expect(editor().activeTab()).toBe('chest');
      expect(tab(page, 'chest').getAttribute('aria-selected')).toBe('true');
      expect(page.querySelector('#course-editor-panel-chest')).not.toBeNull();

      await harness.navigateByUrl(at('/map?tab=otra'));
      harness.detectChanges();

      expect(editor().activeTab()).toBe('nodes');
      expect(page.querySelector('#course-editor-panel-chest')).toBeNull();
    });

    it.each<[string, string]>([
      ['nodes', '/map'],
      ['roadmaps', '/roadmaps'],
      ['badges', '/badges'],
    ])('choosing the %s tab from the chest settings opens %s', async (id, suffix) => {
      const page = await open(COURSE_SEED_ID, '/map?tab=cofre');

      await choose(page, id);

      expect(TestBed.inject(Router).url).toBe(at(suffix));
      expect(editor().activeTab()).toBe(id);
    });

    it.each(['/map', '/badges'])(
      'choosing the chest tab on %s keeps the route and adds ?tab=cofre',
      async suffix => {
        const page = await open(COURSE_SEED_ID, suffix);

        await choose(page, 'chest');

        expect(TestBed.inject(Router).url).toBe(at(`${suffix}?tab=cofre`));
        expect(editor().activeTab()).toBe('chest');
      },
    );

    it('leaves setup when opening the chest and keeps unrelated query context', async () => {
      const page = await open(COURSE_SEED_ID, '/roadmaps/setup?roadmap=r2&group=g1');
      await choose(page, 'chest');
      expect(TestBed.inject(Router).url).toBe(at('/roadmaps?group=g1&tab=cofre'));
      expect(editor().activeTab()).toBe('chest');
      expect(tab(page, 'chest').getAttribute('aria-selected')).toBe('true');
      expect(TestBed.inject(Router).url).not.toContain('setup');
      await choose(page, 'roadmaps');
      expect(TestBed.inject(Router).url).toBe(at('/roadmaps?group=g1'));
    });

    it('drops a stale roadmap selection when leaving setup for the map', async () => {
      const page = await open(COURSE_SEED_ID, '/roadmaps/setup?roadmap=r2');
      await choose(page, 'nodes');
      expect(TestBed.inject(Router).url).toBe(at('/map'));
      expect(editor().activeTab()).toBe('nodes');
    });

    it('drops ?roadmap= on the badges tab and comes back to the primary roadmap', async () => {
      const page = await open(COURSE_SEED_ID, '/map?roadmap=r2');
      const router = TestBed.inject(Router);

      await choose(page, 'badges');
      expect(router.url).toBe(at('/badges'));
      expect(page.querySelector('.other-roadmap')).toBeNull();

      await choose(page, 'nodes');
      expect(router.url).toBe(at('/map'));
      expect(TestBed.inject(RoadmapStore).roadmapId()).toBeNull();
    });

    it.each<[string, boolean]>([
      ['/map?roadmap=r2', true],
      ['/graph?roadmap=r2', true],
      ['/roadmaps?roadmap=r2', false],
      ['/badges?roadmap=r2', false],
      ['/graph', false],
    ])('%s shows the other-roadmap callout: %s', async (suffix, shown) => {
      const page = await open(COURSE_SEED_ID, suffix);

      expect(editor().showOtherRoadmap()).toBe(shown);
      expect(page.querySelector('.other-roadmap') !== null).toBe(shown);
    });

    it.each(['/graph', '/map', '/roadmaps', '/badges'])(
      '%s keeps the same header, so the tab bar never moves',
      async suffix => {
        const page = await open(COURSE_SEED_ID, suffix);

        expect(page.querySelector('.rm-page')?.classList.contains('is-compact')).toBe(false);
        expect(page.querySelector('app-back-link')).not.toBeNull();
      },
    );
  });
});

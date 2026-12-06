import { Provider, WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ExportService } from '../../../../../../core/services/export.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { CsatKpi } from '../../data-access/csat-kpi.models';
import { CsatKpiReadService } from '../../data-access/csat-kpi-read.service';
import { fakeCourseKpiPageBackend, fakeKpiRead } from '../../testing/fake-course-kpi-page.testing';
import { KpiDashboardPageComponent } from './kpi-dashboard-page.component';

/**
 * Cross-testing of Joaquin's S3-25 (the "Cursos" tab of the KPI dashboard, one homogeneous card per
 * course built on GenericCard). The page and card specs check the tabs, the names, the states, the
 * English texts and the export menu of each card one case at a time; this one checks what they do
 * not: that a value reads the same in General and in Cursos for the edge values of a KPI, that the
 * heading levels follow the accessibility skill of the repository (no skipped level) in both tabs,
 * that every card of a long list has the same structure (one heading and one button inside a list
 * item), and that the tab stays on screen while a failed load is retried.
 */

const HIDDEN = '–';

function kpiOf(overrides: Partial<CsatKpi>): CsatKpi {
  return {
    courseId: null,
    distribution: { '1': 1, '2': 2, '3': 3, '4': 4, '5': 5 },
    responses: 15,
    abstentions: 1,
    satisfiedPct: 60,
    detractorPct: 20,
    insufficientSample: false,
    availableAfterCourseClose: false,
    ...overrides,
  };
}

interface MountedPage {
  fixture: ComponentFixture<KpiDashboardPageComponent>;
  component: KpiDashboardPageComponent;
  kpi: WritableSignal<CsatKpi | null>;
  courseKpis: WritableSignal<CsatKpi[]>;
  loadError: WritableSignal<unknown>;
  reload: ReturnType<typeof vi.fn>;
  host: () => HTMLElement;
}

async function mount(i18n: Provider, platform: CsatKpi, courses: CsatKpi[]): Promise<MountedPage> {
  const kpi = signal<CsatKpi | null>(platform);
  const courseKpis = signal<CsatKpi[]>(courses);
  // The failure and the retry of the "Cursos" tab are the ones of its page.
  const backend = fakeCourseKpiPageBackend(() => courseKpis());
  const loadError = backend.error;
  const reload = backend.reload;

  await TestBed.configureTestingModule({
    imports: [KpiDashboardPageComponent],
    providers: [
      i18n,
      provideSystemSettingsTesting(),
      {
        provide: CsatKpiReadService,
        useValue: {
          coursePageResource: backend.coursePageResource,
          consolidatedResource: (): ReturnType<typeof fakeKpiRead> =>
            fakeKpiRead(() => kpi() ?? undefined),
          courseResource: (courseId: () => string | undefined): ReturnType<typeof fakeKpiRead> =>
            fakeKpiRead(() => courseKpis().find(entry => entry.courseId === courseId())),
          downloadKpisExport: vi.fn(),
        },
      },
      { provide: ExportService, useValue: { saveBlob: vi.fn() } },
      { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn() } },
      {
        provide: AdminCourseCatalogService,
        useValue: {
          names: signal(new Map<string, string>()),
          entries: signal([]),
          ensureLoaded: vi.fn(),
        },
      },
    ],
  })
    .overrideComponent(KpiDashboardPageComponent, {
      set: {
        providers: [
          {
            provide: CourseLookupService,
            useValue: {
              names: signal(new Map<string, string>()),
              request: vi.fn(),
              label: vi.fn((id: string) => `Curso ${id}`),
            },
          },
        ],
      },
    })
    .compileComponents();

  const fixture = TestBed.createComponent(KpiDashboardPageComponent);
  const component = fixture.componentInstance;
  fixture.detectChanges();
  return {
    fixture,
    component,
    kpi,
    courseKpis,
    loadError,
    reload,
    host: () => fixture.nativeElement as HTMLElement,
  };
}

/** Levels of every heading on screen, in document order. */
function headingLevels(host: HTMLElement): number[] {
  return Array.from(host.querySelectorAll('[role="heading"]')).map(heading =>
    Number(heading.getAttribute('aria-level')),
  );
}

/** The first level that is more than one deeper than the heading before it, or null when none is. */
function firstSkippedLevel(levels: number[]): { after: number; level: number } | null {
  for (let index = 1; index < levels.length; index++) {
    if (levels[index] > levels[index - 1] + 1) {
      return { after: levels[index - 1], level: levels[index] };
    }
  }
  return null;
}

describe('KpiDashboardPageComponent · S3-25 Cursos tab (cross-testing Joaquin)', () => {
  describe('a value reads the same in General and in Cursos', () => {
    // [satisfaction, detractors, responses, abstentions] as the user must read them.
    const edgeValues: { name: string; kpi: Partial<CsatKpi>; expected: string[] }[] = [
      {
        name: 'zeros',
        kpi: { satisfiedPct: 0, detractorPct: 0, responses: 0, abstentions: 0 },
        expected: ['0.0 %', '0.0 %', '0', '0'],
      },
      {
        name: 'values the backend hides',
        // A hidden sample always raises a flag; without a flag and without answers it would be "no data".
        kpi: {
          satisfiedPct: null,
          detractorPct: null,
          responses: 0,
          abstentions: null,
          insufficientSample: true,
        },
        expected: [HIDDEN, HIDDEN, '0', HIDDEN],
      },
      {
        name: 'percentages with many decimals',
        kpi: { satisfiedPct: 33.333, detractorPct: 66.667, responses: 12, abstentions: 3 },
        expected: ['33.3 %', '66.7 %', '12', '3'],
      },
      {
        name: 'the whole answer',
        kpi: { satisfiedPct: 100, detractorPct: 0, responses: 300, abstentions: 15 },
        expected: ['100.0 %', '0.0 %', '300', '15'],
      },
    ];

    it.each(edgeValues)('$name', async ({ kpi, expected }) => {
      // GIVEN the platform and one course that report the same KPI
      const page = await mount(provideSpanishI18n(), kpiOf({ ...kpi, courseId: null }), [
        kpiOf({ ...kpi, courseId: 'C-101' }),
      ]);

      // WHEN the user reads General, then Cursos
      const general = Array.from(page.host().querySelectorAll('app-kpi-stat-card')).map(
        card => card.textContent ?? '',
      );
      page.component.selectTab('courses');
      page.fixture.detectChanges();
      const card = Array.from(page.host().querySelectorAll('.kpi-value')).map(value =>
        (value.textContent ?? '').trim(),
      );

      // THEN the card shows exactly the values expected, in the order of General
      expect(card).toEqual(expected);
      // THEN each KPI card of General shows the same value
      expect(general).toHaveLength(4);
      expected.forEach((value, index) => expect(general[index]).toContain(value));
    });
  });

  describe('heading levels', () => {
    it('General has no skipped heading level', async () => {
      // GIVEN the page on General
      const page = await mount(provideSpanishI18n(), kpiOf({}), [kpiOf({ courseId: 'C-101' })]);

      // WHEN the headings are read in document order
      const levels = headingLevels(page.host());

      // THEN the page starts at level 1 and never jumps a level
      expect(levels[0]).toBe(1);
      expect(firstSkippedLevel(levels)).toBeNull();
    });

    // The cards are level 3 titles right under the level 1 of the page: the accessibility skill of the
    // repository asks for a logical heading order with no skipped level.
    it(
      'Cursos has no skipped heading level ' +
        '(finding: the course cards are level 3 titles with no level 2 above them, see #1063)',
      async () => {
        // GIVEN the page on Cursos with two courses
        const page = await mount(provideSpanishI18n(), kpiOf({}), [
          kpiOf({ courseId: 'C-101' }),
          kpiOf({ courseId: 'C-102' }),
        ]);
        page.component.selectTab('courses');
        page.fixture.detectChanges();

        // WHEN the headings are read in document order
        const levels = headingLevels(page.host());

        // THEN no heading is more than one level deeper than the one before it
        expect(levels).toContain(3);
        expect(firstSkippedLevel(levels)).toBeNull();
      },
    );
  });

  describe('a long list of courses', () => {
    const COURSES = 60;

    async function mountLongList(): Promise<MountedPage> {
      const courses = Array.from({ length: COURSES }, (_, index) =>
        kpiOf({ courseId: `C-${String(index + 1).padStart(3, '0')}`, responses: index }),
      );
      const page = await mount(provideSpanishI18n(), kpiOf({}), courses);
      page.component.selectTab('courses');
      page.fixture.detectChanges();
      return page;
    }

    it('shows one card per course, each in its own list item across paginated pages', async () => {
      // GIVEN sixty courses with KPIs (12 per page across 5 pages)
      const page = await mountLongList();
      const pageSize = page.component.coursesPageSize();
      const totalPages = Math.ceil(COURSES / pageSize);
      let renderedCards = 0;

      // WHEN every page of the Cursos tab renders
      for (let pageIndex = 0; pageIndex < totalPages; pageIndex++) {
        page.component.coursesPage.set(pageIndex);
        page.fixture.detectChanges();
        const items = page.host().querySelectorAll('ul.course-cards > li');
        const cards = page.host().querySelectorAll('app-course-kpi-card');
        expect(items).toHaveLength(cards.length);
        renderedCards += cards.length;
      }

      // THEN every course has a card and sits inside a list item across the paginated list
      expect(renderedCards).toBe(COURSES);
    });

    it('gives every card the same structure: one heading and one download button', async () => {
      // GIVEN sixty courses with KPIs
      const page = await mountLongList();

      // WHEN each item of the list is inspected
      const items = Array.from(page.host().querySelectorAll('ul.course-cards > li'));

      // THEN each one has exactly one title, four KPIs and one CSV button
      for (const item of items) {
        expect(item.querySelectorAll('[role="heading"]')).toHaveLength(1);
        expect(item.querySelectorAll('.kpi-value')).toHaveLength(4);
        expect(item.querySelectorAll('app-kpi-export-menu')).toHaveLength(1);
      }
    });

    it('titles each card with its own course across all pages, so no two cards repeat a title', async () => {
      // GIVEN sixty courses, each with a name the lookup gives
      const page = await mountLongList();
      const pageSize = page.component.coursesPageSize();
      const totalPages = Math.ceil(COURSES / pageSize);
      const titles: string[] = [];

      // WHEN the titles are read across every page
      for (let pageIndex = 0; pageIndex < totalPages; pageIndex++) {
        page.component.coursesPage.set(pageIndex);
        page.fixture.detectChanges();
        for (const card of Array.from(page.host().querySelectorAll('app-course-kpi-card'))) {
          titles.push((card.querySelector('[role="heading"]')?.textContent ?? '').trim());
        }
      }

      // THEN there is a title per course and none is repeated
      expect(titles).toHaveLength(COURSES);
      expect(new Set(titles).size).toBe(COURSES);
    });
  });

  describe('retrying a failed load', () => {
    it('keeps the Cursos tab selected and brings the cards back when the load works', async () => {
      // GIVEN the Cursos tab open and a load that fails
      const page = await mount(provideSpanishI18n(), kpiOf({}), [kpiOf({ courseId: 'C-101' })]);
      page.component.selectTab('courses');
      page.kpi.set(null);
      page.loadError.set(new Error('boom'));
      page.fixture.detectChanges();
      expect(page.host().textContent).toContain('Error al cargar KPIs');
      expect(page.host().querySelectorAll('app-course-kpi-card')).toHaveLength(0);

      // WHEN the user retries and the data arrives
      const retry = Array.from(page.host().querySelectorAll('button')).find(button =>
        (button.textContent ?? '').includes('Reintentar'),
      );
      retry?.click();
      page.loadError.set(undefined);
      page.kpi.set(kpiOf({}));
      page.fixture.detectChanges();

      // THEN the retry asked the service, the tab did not move and the card is back
      expect(page.reload).toHaveBeenCalledTimes(1);
      expect(page.component.activeTab()).toBe('courses');
      expect(page.host().querySelectorAll('app-course-kpi-card')).toHaveLength(1);
    });

    it('does not offer the course cards while the failure is on screen', async () => {
      // GIVEN the Cursos tab open and a load that fails
      const page = await mount(provideSpanishI18n(), kpiOf({}), [kpiOf({ courseId: 'C-101' })]);
      page.component.selectTab('courses');
      page.kpi.set(null);
      page.loadError.set(new Error('boom'));

      // WHEN the page renders
      page.fixture.detectChanges();

      // THEN there is no card and no CSV button that could ask for a file the page cannot describe
      expect(page.host().querySelectorAll('app-course-kpi-card')).toHaveLength(0);
      expect(page.host().querySelectorAll('app-kpi-export-menu')).toHaveLength(0);
    });
  });
});

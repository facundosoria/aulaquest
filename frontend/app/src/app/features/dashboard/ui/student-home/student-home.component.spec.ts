import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';

import { GenericTitle } from '@2026-p4-fe/ui';
import { EMPTY, Observable } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { OrganizationScopedStorageService } from '../../../../core/organization/organization-scoped-storage.service';
import { StudentTourService } from '../../../student-tour/student-tour.service';
import { RoadmapDataPort } from '../../../roadmap/data-access/roadmap/roadmap-data.port';
import { CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { CourseStudentStatsService } from '../../../courses/data-access/course-student-stats.service';
import { StudentCourseStats } from '../../../courses/data-access/student-courses.models';
import { PendingSurvey } from '../../../courses/data-access/survey.models';
import { SurveysService } from '../../../courses/data-access/surveys.service';
import { HomeBentoComponent } from '../home-bento/home-bento.component';
import { StudentHomeComponent } from './student-home.component';

/**
 * "Mi resumen" without the kit's grid, which loads gridstack, whose ESM build Node cannot
 * resolve. The home is tested here; the grid has its own tests in the kit.
 */
const BENTO_WITHOUT_GRID = {
  imports: [GenericTitle],
  template: `
    <section aria-labelledby="student-summary-title">
      <generic-title id="student-summary-title" [level]="2">Mi resumen</generic-title>
    </section>
  `,
  templateUrl: undefined,
  styleUrl: undefined,
};

const cohort = (id: string, name: string): CourseCohortItem =>
  ({
    id,
    courseBaseName: name,
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-01',
  }) as CourseCohortItem;

const stat = (
  level: number,
  currentXp: number,
  levelXp: number,
  lives = 3,
): StudentCourseStats => ({
  lives,
  maxLives: 3,
  coins: 100,
  xp: currentXp,
  level,
  currentXp,
  levelXp,
});

function resourceOf<T>(value: T): object {
  return {
    hasValue: (): boolean => true,
    value: (): T => value,
    isLoading: (): boolean => false,
    error: (): null => null,
  };
}

describe('StudentHomeComponent', () => {
  let fixture: ComponentFixture<StudentHomeComponent>;
  let stats: Map<string, StudentCourseStats>;
  let pendingSurveys: PendingSurvey[];
  const currentUser = signal<{ firstName: string } | null>({ firstName: 'Gabriel' });
  const statsLoading = signal(false);
  const pendingCourseIds = signal<ReadonlySet<string> | undefined>(new Set());
  /** What the route says about `?tour=`, and the tour the home starts. */
  let tourParam: string | null = null;
  const startIfPending = vi.fn((_hasCourses: boolean): boolean => false);
  const startTour = vi.fn();
  let navigateSpy: ReturnType<typeof vi.spyOn>;

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => element().textContent ?? '';

  function render(cohorts: CourseCohortItem[]): void {
    TestBed.configureTestingModule({
      imports: [StudentHomeComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: AuthService,
          useValue: { currentUser },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: { queryParamMap: convertToParamMap(tourParam ? { tour: tourParam } : {}) },
          },
        },
        { provide: StudentTourService, useValue: { startIfPending, start: startTour } },
        { provide: RoadmapDataPort, useValue: { getRoadmap: (): Observable<never> => EMPTY } },
        {
          provide: CourseStudentStatsService,
          useValue: { statsByCourse: signal(stats), isLoading: statsLoading, pendingCourseIds },
        },
        {
          provide: SurveysService,
          useValue: { pendingSurveysResource: (): object => resourceOf(pendingSurveys) },
        },
        // An empty board: the widgets read real endpoints that never answer here, and the home
        // keeps every skeleton until they do.
        {
          provide: OrganizationScopedStorageService,
          useValue: { scope: signal('test'), getItem: (): string => '[]', setItem: vi.fn() },
        },
      ],
    });
    TestBed.overrideComponent(HomeBentoComponent, { set: BENTO_WITHOUT_GRID });
    // Before the first render: the tour hook runs right after it.
    navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(StudentHomeComponent);
    fixture.componentRef.setInput('cohorts', cohorts);
    fixture.detectChanges();
  }

  beforeEach(() => {
    stats = new Map();
    pendingSurveys = [];
    statsLoading.set(false);
    pendingCourseIds.set(new Set());
    tourParam = null;
    startIfPending.mockReset();
    startIfPending.mockReturnValue(false);
    startTour.mockClear();
  });

  describe('the student tour', () => {
    const courses = [cohort('cohort-1', 'Programación 5')];

    it('starts when the wizard queued it, and not twice', async () => {
      startIfPending.mockReturnValue(true);
      render(courses);
      await fixture.whenStable();

      expect(startIfPending).toHaveBeenCalledWith(true);
      expect(startTour).not.toHaveBeenCalled();
    });

    it('waits for the course cards to finish loading before starting the tour', async () => {
      statsLoading.set(true);
      startIfPending.mockReturnValue(true);
      render(courses);
      await fixture.whenStable();
      expect(startIfPending).not.toHaveBeenCalled();

      statsLoading.set(false);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(startIfPending).toHaveBeenCalledTimes(1);
      expect(startIfPending).toHaveBeenCalledWith(true);
    });

    it('starts with ?tour=1, read from the route, and leaves the URL clean', async () => {
      tourParam = '1';
      render(courses);
      await fixture.whenStable();

      expect(startTour).toHaveBeenCalledWith(true);
      expect(navigateSpy).toHaveBeenCalledWith([], {
        queryParams: { tour: null },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
    });

    it('tells the tour whether the student has courses', async () => {
      tourParam = '1';
      render([]);
      await fixture.whenStable();

      expect(startTour).toHaveBeenCalledWith(false);
    });

    it('stays quiet without the queue and without ?tour=1', async () => {
      render(courses);
      await fixture.whenStable();

      expect(startTour).not.toHaveBeenCalled();
    });
  });

  describe('with an enrollment still pending', () => {
    const cohorts = [cohort('cohort-1', 'Programación 5'), cohort('cohort-2', 'Base de Datos I')];

    it('keeps the card of the pending course and says its enrollment waits for approval', () => {
      pendingCourseIds.set(new Set(['cohort-2']));
      render(cohorts);

      const cards = [...element().querySelectorAll('generic-course-card')];
      expect(cards).toHaveLength(2);
      expect(cards[0].textContent).not.toContain('Inscripción pendiente de aprobación');
      expect(cards[1].textContent).toContain('Base de Datos I');
      expect(cards[1].textContent).toContain('Inscripción pendiente de aprobación');
    });

    it('does not link the pending course nor show a level or progress it has not got (#2708)', () => {
      pendingCourseIds.set(new Set(['cohort-2']));
      render(cohorts);

      const [validated, pending] = [...element().querySelectorAll('generic-course-card')];
      expect(validated.querySelector('a[href="/courses/cohort-1"]')).not.toBeNull();
      expect(validated.querySelector('[role="progressbar"]')).not.toBeNull();
      expect(pending.querySelector('a')).toBeNull();
      expect(pending.querySelector('[role="progressbar"]')).toBeNull();
      expect(pending.textContent).not.toContain('Nivel');
    });
  });

  describe('reminder of a pending survey', () => {
    const survey = (name: string, archivedAt?: string | null): PendingSurvey => ({
      surveyId: `s-${name}`,
      cohortId: `c-${name}`,
      subjectName: name,
      title: 'Encuesta',
      description: '',
      archivedAt,
    });
    const daysAgo = (days: number): string =>
      new Date(Date.now() - days * 24 * 60 * 60 * 1000).toISOString();

    it('names the oldest pending survey, the same one the courses list picks', () => {
      pendingSurveys = [survey('Reciente', daysAgo(1)), survey('Antigua', daysAgo(3))];
      render([]);

      const notice = element().querySelector('app-pending-survey-notice');
      expect(notice?.textContent).toContain('Antigua');
      expect(notice?.textContent).not.toContain('Reciente');
    });

    it('does not break the home when a pending survey has no archive date', () => {
      pendingSurveys = [survey('Sin fecha'), survey('Con fecha', daysAgo(1)), survey('Nula', null)];
      render([]);

      expect(element().querySelector('app-pending-survey-notice')?.textContent).toContain(
        'Con fecha',
      );
    });
  });

  it('shows one course card per cohort with its level, lives and XP left', () => {
    stats.set('cohort-1', stat(5, 450, 1000, 2));
    render([cohort('cohort-1', 'Programación 5'), cohort('cohort-2', 'Base de Datos I')]);

    const cards = element().querySelectorAll('generic-course-card');
    expect(cards).toHaveLength(2);
    expect(cards[0].textContent).toContain('Programación 5');
    expect(cards[0].textContent).toContain('45% · Faltan 550 XP');
    expect(cards[0].textContent).toContain('2/3');
    expect(cards[0].querySelector('a')?.getAttribute('href')).toBe('/courses/cohort-1');
  });

  it('shows every course as a skeleton on the first load, even one with its stats in', () => {
    stats.set('cohort-1', stat(5, 450, 1000, 2));
    statsLoading.set(true);
    render([cohort('cohort-1', 'Programación 5'), cohort('cohort-2', 'Base de Datos I')]);

    expect(element().querySelectorAll('generic-course-card')).toHaveLength(0);
    expect(element().querySelectorAll('generic-skeleton')).toHaveLength(2);
  });

  it('keeps a loaded course card while the stats reload and skeletons only the unloaded ones', () => {
    stats.set('cohort-1', stat(5, 450, 1000, 2));
    render([cohort('cohort-1', 'Programación 5'), cohort('cohort-2', 'Base de Datos I')]);

    statsLoading.set(true);
    fixture.detectChanges();

    expect(element().querySelectorAll('generic-course-card')).toHaveLength(1);
    expect(element().querySelectorAll('generic-skeleton')).toHaveLength(1);
  });

  it('opens the course inside the app on a plain click', () => {
    render([cohort('cohort-1', 'Programación 5')]);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    element().querySelector<HTMLAnchorElement>('generic-course-card a')?.click();

    expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-1']);
  });

  it('tells a student without courses that they will show up here', () => {
    render([]);

    expect(element().querySelector('generic-course-card')).toBeNull();
    expect(text()).toContain('Todavía no tenés cursos');
  });

  it('shows the courses as cards, with no view picker', () => {
    render([cohort('cohort-1', 'Programación 5')]);

    expect(element().querySelector('generic-course-card')).not.toBeNull();
    expect(element().querySelector('.head generic-segmented')).toBeNull();
  });

  it('accumulates target scroll on rapid carousel arrow clicks', () => {
    render([
      cohort('c1', 'Curso 1'),
      cohort('c2', 'Curso 2'),
      cohort('c3', 'Curso 3'),
      cohort('c4', 'Curso 4'),
    ]);
    const track = element().querySelector<HTMLElement>('ul.track');
    const card = track?.querySelector<HTMLElement>('li');
    expect(track).not.toBeNull();
    expect(card).not.toBeNull();
    if (!track || !card) return;

    Object.defineProperty(track, 'scrollWidth', { value: 1400, configurable: true });
    Object.defineProperty(track, 'clientWidth', { value: 600, configurable: true });
    Object.defineProperty(track, 'scrollLeft', { value: 0, writable: true, configurable: true });
    const rectSpy = vi
      .spyOn(card, 'getBoundingClientRect')
      .mockReturnValue({ width: 320 } as DOMRect);
    const computedSpy = vi
      .spyOn(globalThis, 'getComputedStyle')
      .mockReturnValue({ columnGap: '20px' } as CSSStyleDeclaration);
    const scrollToSpy = vi.fn();
    track.scrollTo = scrollToSpy;

    try {
      track.dispatchEvent(new Event('scroll'));
      fixture.detectChanges();
      const nextArrow = element().querySelector<HTMLButtonElement>('button.arrow.next');
      expect(nextArrow).not.toBeNull();

      nextArrow?.click();
      track.scrollLeft = 100;
      nextArrow?.click();

      expect(scrollToSpy).toHaveBeenNthCalledWith(1, { left: 340, behavior: 'smooth' });
      expect(scrollToSpy).toHaveBeenNthCalledWith(2, { left: 680, behavior: 'smooth' });
    } finally {
      rectSpy.mockRestore();
      computedSpy.mockRestore();
    }
  });

  it('shows a welcome greeting as h1, then the courses and "Mi resumen" as h2', () => {
    render([cohort('cohort-1', 'Programación 5')]);

    const h1 = element().querySelector('[role="heading"][aria-level="1"]');
    const h2s = Array.from(element().querySelectorAll('[role="heading"][aria-level="2"]')).map(el =>
      el.textContent?.trim(),
    );

    expect(h1?.textContent?.trim()).toBe('¡Bienvenido, Gabriel!');
    expect(h2s).toEqual(['Mis cursos', 'Mi resumen']);
    expect(element().querySelector('[aria-labelledby="student-summary-title"]')).not.toBeNull();
  });
});

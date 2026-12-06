import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericBadge } from '@2026-p4-fe/ui';
import { provideRouter, RouterLink } from '@angular/router';
import { NEVER, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TeacherHomePageComponent } from './teacher-home-page.component';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';
import { InMemoryRoadmapAdapter } from '../../data-access/roadmap/in-memory-roadmap.adapter';
import { COURSE_SEED_ID } from '../../data-access/mocks/seed';
import { CoursesService } from '../../../courses/data-access/courses.service';
import type {
  CohortStatus,
  MyCohortSummary,
} from '../../../courses/data-access/course-cohort.models';
import { PermissionsService } from '../../../../core/services/permissions.service';

/** Every capability granted except the badge catalogue when a test turns it off. */
let canManageBadges = true;
const permissionsStub = {
  can: (capability: string): boolean => capability !== 'manageBadges' || canManageBadges,
};

const DRAFT_COHORT_ID = 'draft-1';
const ARCHIVED_COHORT_ID = 'archived-1';

/**
 * The real CoursesService fetches cohorts over HTTP; these tests have no backend. This double
 * answers with the cohorts assigned to the teacher, filtered by status like `/course/course-cohorts/me`,
 * which is enough to exercise the merge and the roadmap overview in TeacherHomePageComponent.
 */
function fakeCoursesService(cohorts: MyCohortSummary[]): Pick<CoursesService, 'getMyCohorts'> {
  return {
    getMyCohorts: (status?: CohortStatus) =>
      of(status ? cohorts.filter(cohort => cohort.status === status) : cohorts),
  };
}

const TEACHER_COHORTS: MyCohortSummary[] = [
  {
    id: COURSE_SEED_ID,
    courseBaseName: 'Programación 1',
    status: 'ACTIVE',
    startDate: '',
    endDate: '',
  },
  {
    id: DRAFT_COHORT_ID,
    courseBaseName: 'Borrador de Álgebra',
    status: 'DRAFT',
    startDate: '',
    endDate: '',
  },
  {
    id: ARCHIVED_COHORT_ID,
    courseBaseName: 'Física (archivada)',
    status: 'ARCHIVED',
    startDate: '',
    endDate: '',
  },
];

describe('TeacherHomePageComponent (courses in nodes)', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  async function create(
    cohorts: MyCohortSummary[] = TEACHER_COHORTS,
  ): Promise<ComponentFixture<TeacherHomePageComponent>> {
    await TestBed.configureTestingModule({
      imports: [TeacherHomePageComponent],
      providers: [
        { provide: PermissionsService, useValue: permissionsStub },
        provideSpanishI18n(),
        provideRouter([{ path: '**', children: [] }]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        { provide: CoursesService, useValue: fakeCoursesService(cohorts) },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(TeacherHomePageComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  function text(fixture: ComponentFixture<TeacherHomePageComponent>): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function links(fixture: ComponentFixture<TeacherHomePageComponent>): (string | undefined)[] {
    return fixture.debugElement
      .queryAll(By.directive(RouterLink))
      .map(el => el.injector.get(RouterLink).urlTree?.toString());
  }

  it('lists active, draft and archived cohorts with the real roadmap size', async () => {
    const fixture = await create();
    const courses = fixture.componentInstance.courses();
    const active = courses.find(course => course.courseCohortId === COURSE_SEED_ID);
    const draft = courses.find(course => course.courseCohortId === DRAFT_COHORT_ID);
    const archived = courses.find(course => course.courseCohortId === ARCHIVED_COHORT_ID);

    expect(active?.status).toBe('ACTIVE');
    expect(active?.sections).toBeGreaterThan(0);
    expect(draft?.status).toBe('DRAFT');
    expect(draft?.sections).toBe(0);
    expect(archived?.status).toBe('ARCHIVED');

    expect(text(fixture)).toContain('Programación 1');
    expect(text(fixture)).toContain(`${active?.sections} unidades`);
    expect(text(fixture)).toContain('Borrador');
    expect(text(fixture)).toContain('Archivado');
  });

  it('draws the status of each course with the current badge appearance, not the deprecated solid', async () => {
    const fixture = await create();

    const badges = fixture.debugElement.queryAll(By.directive(GenericBadge));
    expect(badges.length).toBeGreaterThan(0);
    for (const badge of badges) {
      expect((badge.componentInstance as GenericBadge).appearance()).not.toBe('solid');
    }
  });

  it('links the course map and the badges for the editable courses (nodes are edited in Courses)', async () => {
    const fixture = await create();
    const courseLinks = links(fixture);

    expect(courseLinks).toContain(`/roadmap/teacher/course/${COURSE_SEED_ID}`);
    expect(courseLinks).toContain(`/roadmap/badges/${COURSE_SEED_ID}`);
    expect(courseLinks).toContain(`/roadmap/teacher/course/${DRAFT_COHORT_ID}`);
    expect(courseLinks.some(link => link?.includes('/teacher/map/'))).toBe(false);
    expect(courseLinks.some(link => link?.includes('/teacher/build/'))).toBe(false);
  });

  it('hides the badges from a teacher without the badge catalogue (the GESTOR pack)', async () => {
    canManageBadges = false;
    const fixture = await create();
    const courseLinks = links(fixture);
    canManageBadges = true;

    expect(courseLinks).toContain(`/roadmap/teacher/course/${COURSE_SEED_ID}`);
    expect(courseLinks).not.toContain(`/roadmap/badges/${COURSE_SEED_ID}`);
  });

  it('links the progress by group of the editable courses (HU-45)', async () => {
    const fixture = await create();
    const courseLinks = links(fixture);

    expect(courseLinks).toContain(`/roadmap/teacher/progress/${COURSE_SEED_ID}`);
    expect(courseLinks).not.toContain(`/roadmap/teacher/progress/${ARCHIVED_COHORT_ID}`);
    expect(text(fixture)).toContain('Avance por comisión');
  });

  it('lists the archived cohort read-only', async () => {
    const fixture = await create();
    const courseLinks = links(fixture);

    expect(courseLinks).not.toContain(`/roadmap/teacher/course/${ARCHIVED_COHORT_ID}`);
    expect(text(fixture)).toContain('Física (archivada)');
  });

  it('does not fake "0 units" when the roadmap of a course cannot be read: says so and offers a retry', async () => {
    const real = InMemoryRoadmapAdapter.prototype.getRoadmap;
    vi.spyOn(InMemoryRoadmapAdapter.prototype, 'getRoadmap').mockImplementation(function (
      this: InMemoryRoadmapAdapter,
      id: string,
    ) {
      return id === DRAFT_COHORT_ID
        ? throwError(() => Object.assign(new Error('boom'), { status: 500 }))
        : real.call(this, id);
    });
    const fixture = await create();
    const draft = fixture.componentInstance
      .courses()
      .find(course => course.courseCohortId === DRAFT_COHORT_ID);

    expect(draft?.loadFailed).toBe(true);
    expect(text(fixture)).toContain('No pudimos cargar las unidades de este curso.');
    expect(text(fixture)).toContain('Reintentar');
    // Only the course that failed is flagged: the ones really without a roadmap keep their zeros
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.subject-desc-error'),
    ).toHaveLength(1);
    vi.restoreAllMocks();
    const retry = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      button => button.textContent?.includes('Reintentar'),
    );
    expect(retry).toBeDefined();
    retry!.click();
    fixture.detectChanges();
    expect(
      fixture.componentInstance.courses().find(course => course.courseCohortId === DRAFT_COHORT_ID)
        ?.loadFailed,
    ).toBeUndefined();
    expect(text(fixture)).not.toContain('No pudimos cargar las unidades de este curso.');
  });

  it('reads the roadmap of each course quietly: the row shows its own failure', async () => {
    const read = vi.spyOn(InMemoryRoadmapAdapter.prototype, 'getRoadmap');

    await create();

    expect(read).toHaveBeenCalledTimes(TEACHER_COHORTS.length);
    for (const cohort of TEACHER_COHORTS) {
      expect(read).toHaveBeenCalledWith(cohort.id, undefined, { quiet: true });
    }
  });

  it('keeps showing 0 units for a course that has no roadmap yet (404)', async () => {
    const fixture = await create();
    const draft = fixture.componentInstance
      .courses()
      .find(course => course.courseCohortId === DRAFT_COHORT_ID);

    expect(draft?.loadFailed).toBeUndefined();
    expect(text(fixture)).not.toContain('No pudimos cargar las unidades de este curso.');
  });

  it('does not name the backend in the load error of the list', async () => {
    const fixture = await create();
    fixture.componentInstance.loadState.set('error');
    fixture.detectChanges();

    expect(text(fixture)).toContain('Intentá nuevamente más tarde');
    expect(text(fixture)).not.toMatch(/backend/i);
  });

  it('shows the empty state when the teacher has no courses', async () => {
    const fixture = await create([]);

    expect(fixture.componentInstance.courses()).toEqual([]);
    expect(text(fixture)).toContain('Aún no tenés asignaturas');
  });

  it('offers a way out of the empty state: go to the courses', async () => {
    const fixture = await create([]);

    expect(text(fixture)).toContain('Ir a mis cursos');
    expect(links(fixture)).toContain('/courses');
  });

  it('shows a spinner, announced as busy, while the courses load', async () => {
    await TestBed.configureTestingModule({
      imports: [TeacherHomePageComponent],
      providers: [
        { provide: PermissionsService, useValue: permissionsStub },
        provideSpanishI18n(),
        provideRouter([{ path: '**', children: [] }]),
        { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
        { provide: CoursesService, useValue: { getMyCohorts: (): typeof NEVER => NEVER } },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(TeacherHomePageComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('[aria-busy="true"] generic-spinner')).not.toBeNull();
    expect(
      root.querySelector('generic-spinner [role="status"]')?.getAttribute('aria-label'),
    ).toBeTruthy();
    expect(root.querySelector('generic-skeleton')).toBeNull();
  });
});

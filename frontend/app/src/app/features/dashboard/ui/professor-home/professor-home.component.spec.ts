import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { RegionalFormatService } from '../../../../core/format/regional-format.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HomeCourseFilterService } from '../../../../core/layout/home-course-filter.service';
import { OrganizationScopedStorageService } from '../../../../core/organization/organization-scoped-storage.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { fakeHttpResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import type { CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import type { ProfessorCourseOverview } from '../../data-access/professor-overview.models';
import { ProfessorOverviewService } from '../../data-access/professor-overview.service';
import { ProfessorWidgetsService } from '../../data-access/professor-widgets.service';
import { ProfessorHomeComponent } from './professor-home.component';

/** The members the shortcuts use; the template (bento grid and kit widgets) is not rendered. */
interface Shortcuts {
  chooser: WritableSignal<'appeals' | 'enrollments' | null>;
  chooserRows(): readonly { courseId: string; meta: string }[];
  allCorrections: WritableSignal<boolean>;
  correctionGroups(): readonly { courseId: string; items: readonly { challengeId: string }[] }[];
  canOpenSubmissions: boolean;
  openAppeals(): void;
  openEnrollments(courseId: string | null): void;
  openPendingCorrections(): void;
  choose(courseId: string): void;
  correctFromList(contentId: string): void;
}

const cohort = (id: string): CourseCohortItem =>
  ({
    id,
    courseBaseName: id,
    settings: {},
    startDate: '2026-03-01',
    endDate: '2099-12-31',
  }) as unknown as CourseCohortItem;

const course = (
  id: string,
  extra: Partial<ProfessorCourseOverview> = {},
): ProfessorCourseOverview => ({
  id,
  name: `Curso ${id}`,
  active: 1,
  enrolled: 2,
  pendingChallenges: null,
  answersContentId: null,
  nextDueAt: null,
  appeals: null,
  requests: null,
  ...extra,
});

const appeal = (createdAt: string): never =>
  ({
    appealId: createdAt,
    statement: 'Pregunta',
    points: 100,
    previousPoints: 60,
    createdAt,
  }) as never;

const pending = (contentId: string, nextDueAt: string): never =>
  ({ contentId, challengeId: contentId, pending: 1, nextDueAt }) as never;

describe('ProfessorHomeComponent shortcuts', () => {
  let granted: Set<string>;
  let navigate: ReturnType<typeof vi.fn>;
  const overview = fakeHttpResource<ProfessorCourseOverview[] | undefined>(undefined);
  const oldest = fakeHttpResource<ReadonlyMap<string, Date | null> | undefined>(undefined);

  function create(courses: ProfessorCourseOverview[]): Shortcuts {
    overview.value.set(courses);
    TestBed.configureTestingModule({
      imports: [ProfessorHomeComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: PermissionsService, useValue: { can: (code: string) => granted.has(code) } },
        { provide: RegionalFormatService, useValue: { date: () => '25/11/26' } },
        { provide: AuthService, useValue: { currentUser: () => null } },
        {
          provide: OrganizationScopedStorageService,
          useValue: { scope: signal('org'), getItem: () => null, setItem: () => undefined },
        },
        {
          provide: TokenStoreService,
          useValue: { userId: () => 'u1', roles: () => ['PROFESSOR'] },
        },
        { provide: ProfessorOverviewService, useValue: { overview: () => overview } },
      ],
    });
    TestBed.overrideComponent(ProfessorHomeComponent, {
      set: {
        template: '',
        imports: [],
        providers: [
          {
            provide: ProfessorWidgetsService,
            useValue: {
              roadmaps: () => fakeHttpResource(new Map()),
              atRisk: () => fakeHttpResource(undefined),
              oldestRequests: () => oldest,
              names: () => fakeHttpResource(new Map()),
            },
          },
        ],
      },
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(ProfessorHomeComponent);
    fixture.componentRef.setInput(
      'cohorts',
      courses.map(entry => cohort(entry.id)),
    );
    fixture.componentRef.setInput('totalCourses', courses.length);
    fixture.detectChanges();
    return fixture.componentInstance as unknown as Shortcuts;
  }

  beforeEach(() => {
    granted = new Set(['authorChallenges']);
    oldest.value.set(undefined);
  });

  afterEach(() => TestBed.inject(HomeCourseFilterService).selected.set(null));

  it('asks which course when several have appeals, then opens its appeals in Entregas', () => {
    const home = create([
      course('c1', { pendingAppeals: [appeal('2026-11-20T00:00:00Z')] }),
      course('c2', { pendingAppeals: [appeal('2026-11-10T00:00:00Z')] }),
    ]);

    home.openAppeals();
    expect(navigate).not.toHaveBeenCalled();
    expect(home.chooser()).toBe('appeals');
    // The oldest appeal first.
    expect(home.chooserRows().map(row => row.courseId)).toEqual(['c2', 'c1']);

    home.choose('c1');
    expect(home.chooser()).toBeNull();
    expect(navigate.mock.lastCall?.[0]).toEqual(['/courses', 'c1', 'submissions']);
    expect(navigate.mock.lastCall?.[1]).toEqual({ queryParams: { show: 'appeals' } });
  });

  it('ignores a second click once the chooser closed', () => {
    const home = create([
      course('c1', { pendingAppeals: [appeal('2026-11-20T00:00:00Z')] }),
      course('c2', { pendingAppeals: [appeal('2026-11-10T00:00:00Z')] }),
    ]);

    home.openAppeals();
    home.choose('c1');
    home.choose('c1');

    expect(navigate).toHaveBeenCalledTimes(1);
  });

  it('goes straight to the only course with appeals, or to its queue without Entregas', () => {
    const home = create([
      course('c1', { pendingAppeals: [appeal('2026-11-20T00:00:00Z')] }),
      course('c2'),
    ]);

    home.openAppeals();
    expect(home.chooser()).toBeNull();
    expect(navigate.mock.lastCall?.[0]).toEqual(['/courses', 'c1', 'submissions']);

    granted = new Set();
    home.openAppeals();
    expect(navigate.mock.lastCall?.[0]).toEqual(['/courses', 'c1', 'grades', 'appeals']);
  });

  it('asks which course when several have enrollment requests', () => {
    const home = create([course('c1', { requests: 2 }), course('c2', { requests: 1 })]);
    oldest.value.set(
      new Map([
        ['c1', new Date('2026-11-20')],
        ['c2', new Date('2026-11-18')],
      ]),
    );

    home.openEnrollments(null);
    expect(home.chooser()).toBe('enrollments');

    home.choose('c2');
    expect(navigate.mock.lastCall?.[0]).toEqual(['/courses', 'c2', 'pending-requests']);
  });

  it('lists every challenge to grade by course, and each one opens its correction', () => {
    const home = create([
      course('c1', {
        pendingByContent: [
          pending('q1', '2026-11-25T00:00:00Z'),
          pending('q2', '2026-11-26T00:00:00Z'),
          pending('q3', '2026-11-27T00:00:00Z'),
        ],
      }),
      course('c2', { pendingByContent: [pending('q4', '2026-11-24T00:00:00Z')] }),
    ]);

    home.openPendingCorrections();
    expect(navigate).not.toHaveBeenCalled();
    expect(home.allCorrections()).toBe(true);
    // All of them, not the two rows the widget shows; the course due first on top.
    expect(
      home.correctionGroups().map(group => [group.courseId, group.items.map(i => i.challengeId)]),
    ).toEqual([
      ['c2', ['q4']],
      ['c1', ['q1', 'q2', 'q3']],
    ]);

    home.correctFromList('q3');
    expect(home.allCorrections()).toBe(false);
    expect(navigate.mock.lastCall?.[0]).toEqual(['/courses', 'c1', 'grades', 'corrections']);
    expect(navigate.mock.lastCall?.[1]).toEqual({ queryParams: { content: 'q3' } });
  });

  it('offers "Ver Entregas" in the full list only to who may open Entregas', () => {
    expect(create([course('c1')]).canOpenSubmissions).toBe(true);

    TestBed.resetTestingModule();
    granted = new Set();
    expect(create([course('c1')]).canOpenSubmissions).toBe(false);
  });
});

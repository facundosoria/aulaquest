import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { EMPTY, of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { AccountingService } from '../../accounting/data-access/accounting.service';
import { CourseRoadmapProgressService } from './course-roadmap-progress.service';
import { CourseStudentStatsService } from './course-student-stats.service';

describe('CourseStudentStatsService', () => {
  let service: CourseStudentStatsService;
  const userAccountingSignal = signal({
    userId: 'u1',
    courses: [
      {
        courseId: 'cohort-1',
        coins: 100,
        lives: 5,
        maxLives: 5,
        streakDays: 2,
        inventory: [],
      },
    ],
  });

  const balancesFailed = signal(false);
  const balancesLoading = signal(false);
  const earlyPending = signal<ReadonlySet<string> | undefined>(undefined);

  const currentUserSignal = signal<{ id: string; role: string }>({
    id: 'u1',
    role: 'STUDENT',
  });

  const roadmapProgressMock = {
    getCourseXp: vi.fn(),
  };

  beforeEach(() => {
    balancesFailed.set(false);
    balancesLoading.set(false);
    earlyPending.set(undefined);
    roadmapProgressMock.getCourseXp.mockReturnValue(
      of({
        totalXp: 151,
        level: 2,
        currentXp: 151,
        levelXp: 700,
      }),
    );

    TestBed.configureTestingModule({
      providers: [
        CourseStudentStatsService,
        {
          provide: AuthService,
          useValue: { currentUser: currentUserSignal },
        },
        {
          provide: AccountingService,
          useValue: {
            pendingCourseIds: earlyPending,
            userAccounting: {
              hasValue: (): boolean => !balancesFailed(),
              isLoading: (): boolean => balancesLoading(),
              // Like a resource in error, `value()` throws when the balances failed.
              value: (): ReturnType<typeof userAccountingSignal> => {
                if (balancesFailed()) throw new Error('balances failed');
                return userAccountingSignal();
              },
            },
          },
        },
        {
          provide: CourseRoadmapProgressService,
          useValue: roadmapProgressMock,
        },
      ],
    });

    service = TestBed.inject(CourseStudentStatsService);
  });

  it('combines accounting lives/coins with roadmap xp and level', () => {
    const stats = service.statsByCourse().get('cohort-1');
    expect(stats).toBeDefined();
    expect(stats?.coins).toBe(100);
    expect(stats?.lives).toBe(5);
  });

  it('has no stats, and does not throw, while the balances are in error', () => {
    balancesFailed.set(true);

    expect(service.statsByCourse().size).toBe(0);
  });

  it('shows the stats once the balances are read after an error', () => {
    balancesFailed.set(true);
    expect(service.statsByCourse().size).toBe(0);

    balancesFailed.set(false);

    expect(service.statsByCourse().get('cohort-1')?.coins).toBe(100);
  });

  it('keeps the balances, with no xp, when the xp read ends without an answer', async () => {
    roadmapProgressMock.getCourseXp.mockReturnValue(EMPTY);

    TestBed.tick();
    await new Promise(resolve => setTimeout(resolve));

    const stats = service.statsByCourse().get('cohort-1');
    expect(stats?.coins).toBe(100);
    expect(stats?.xp).toBeNull();
  });

  it('lists the courses whose enrollment is pending once the balances are known', () => {
    const previous = userAccountingSignal();
    userAccountingSignal.set({ ...previous, pendingCourseIds: ['cohort-2'] } as typeof previous);

    expect([...(service.pendingCourseIds() ?? [])]).toEqual(['cohort-2']);

    userAccountingSignal.set(previous);
  });

  it('takes the pending courses before the accounts finish loading', () => {
    balancesLoading.set(true);
    earlyPending.set(new Set(['cohort-3']));

    expect([...(service.pendingCourseIds() ?? [])]).toEqual(['cohort-3']);
  });

  it('does not know the pending courses while the balances load, and takes none after a failure', () => {
    balancesFailed.set(true);
    balancesLoading.set(true);
    expect(service.pendingCourseIds()).toBeUndefined();

    balancesLoading.set(false);
    expect(service.pendingCourseIds()?.size).toBe(0);
  });
});

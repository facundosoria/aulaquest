import { Injectable, computed, inject, resource } from '@angular/core';
import { firstValueFrom, forkJoin, map } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { valueOr } from '../../../core/http';
import { AccountingService } from '../../accounting/data-access/accounting.service';
import {
  CourseRoadmapProgressService,
  CourseStudentXpMetrics,
} from './course-roadmap-progress.service';
import { StudentCourseStats } from './student-courses.models';

/**
 * Service that combines gamification stats from Accounting (coins, lives)
 * and Roadmap (canonical student level and XP) for student course cards.
 */
@Injectable({ providedIn: 'root' })
export class CourseStudentStatsService {
  private readonly auth = inject(AuthService);
  private readonly accounting = inject(AccountingService);
  private readonly roadmapProgress = inject(CourseRoadmapProgressService);

  private readonly studentXpResource = resource<
    Map<string, CourseStudentXpMetrics>,
    { cohortIds: readonly string[] } | undefined
  >({
    params: () => {
      const user = this.auth.currentUser();
      if (!user || (user.role ?? '').toUpperCase() !== 'STUDENT') {
        return undefined;
      }
      const accountingData = valueOr(this.accounting.userAccounting, undefined);
      const cohortIds = accountingData?.courses.map(c => c.courseId) ?? [];
      return {
        cohortIds,
      };
    },
    loader: async ({ params }) => {
      if (!params || params.cohortIds.length === 0) {
        return new Map<string, CourseStudentXpMetrics>();
      }
      const entries = await firstValueFrom(
        forkJoin(
          params.cohortIds.map(cohortId =>
            this.roadmapProgress
              .getCourseXp(cohortId)
              .pipe(map(metrics => [cohortId, metrics] as const)),
          ),
        ),
      );
      const result = new Map<string, CourseStudentXpMetrics>();
      entries.forEach(([id, metrics]) => {
        if (metrics) {
          result.set(id, metrics);
        }
      });
      return result;
    },
  });

  /**
   * Reads the lives and coins again: they change while the student plays, and the shared
   * Accounting resource only refetches when the signed-in user changes.
   */
  refresh(): void {
    this.accounting.refresh();
  }

  /** True while the XP or the lives and coins are still on their way. */
  readonly isLoading = computed(
    () => this.studentXpResource.isLoading() || this.accounting.userAccounting.isLoading(),
  );

  /**
   * Courses whose enrollment still waits for approval, which the membership-protected services
   * answer with 403. Known as soon as Course answers the cohorts and the enrollments, without
   * waiting for the accounts. `undefined` until then, so a screen holds its own per-course reads
   * instead of asking for a course that may be pending.
   *
   * When the balances fail before that (Course does not answer the cohorts), nothing is known to
   * be pending and every course is read as usual: a pending one may then answer 403 again, which
   * is better than hiding the validated ones.
   */
  readonly pendingCourseIds = computed<ReadonlySet<string> | undefined>(() => {
    const known = this.accounting.pendingCourseIds();
    if (known) return known;
    const balances = this.accounting.userAccounting;
    if (balances.hasValue()) return new Set(balances.value().pendingCourseIds);
    return balances.isLoading() ? undefined : new Set<string>();
  });

  /** Map of combined stats (lives, coins, XP, level) keyed by cohortId. */
  readonly statsByCourse = computed(() => {
    const accountingData = valueOr(this.accounting.userAccounting, undefined);
    const courses = accountingData?.courses ?? [];
    const roadmapMap = valueOr(this.studentXpResource, undefined);

    const mapResult = new Map<string, StudentCourseStats>();
    for (const course of courses) {
      const xpMetrics = roadmapMap?.get(course.courseId);
      mapResult.set(course.courseId, {
        lives: course.lives,
        maxLives: course.maxLives,
        ...(course.reservedLives === undefined ? {} : { reservedLives: course.reservedLives }),
        coins: course.coins,
        xp: xpMetrics?.totalXp ?? null,
        ...(xpMetrics
          ? {
              level: xpMetrics.level,
              currentXp: xpMetrics.currentXp,
              levelXp: xpMetrics.levelXp,
            }
          : {}),
      });
    }
    return mapResult;
  });
}

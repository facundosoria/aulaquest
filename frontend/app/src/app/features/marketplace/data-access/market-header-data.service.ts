import { Injectable, computed, effect, inject, resource, signal, untracked } from '@angular/core';
import { firstValueFrom, fromEvent, takeUntil } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { onSessionReset } from '../../../core/auth/session-reset';
import { HttpGenericService, skipErrorToast, valueOr } from '../../../core/http';
import { AccountingApiService } from '../../accounting/data-access/accounting-http/accounting-api.service';
import { BackendAccountState } from '../../accounting/data-access/accounting-http/backend-accounting.dto';
import { AccountingService } from '../../accounting/data-access/accounting.service';
import {
  CourseCohortPageResponse,
  MyCohortSummary,
} from '../../courses/data-access/course-cohort.models';
import { cohortDisplayName } from '../../courses/data-access/cohort-settings.models';

/** Coins of one course as the header chip shows them. */
export interface CourseWallet {
  /** Available coins, already net of the reserved ones: never subtract `reserved` again. */
  readonly available: number;
  /** Coins held by purchases still in progress. */
  readonly reserved: number;
}

/**
 * Shared header data: course membership comes from Courses, money from one Accounting `/me`
 * account of the course in view, which the shop reads too, so both show the same balance.
 */
@Injectable({ providedIn: 'root' })
export class MarketHeaderDataService {
  private readonly http = inject(HttpGenericService);
  private readonly auth = inject(AuthService);
  private readonly accounting = inject(AccountingService);
  /** Course whose account is open; only the header sets it, and only for students. */
  private readonly accountCourse = signal<string | undefined>(undefined);
  private readonly account = inject(AccountingApiService).myAccountResource(this.accountCourse);
  readonly assigned = resource<MyCohortSummary[], string | undefined>({
    params: () => this.auth.currentUser()?.id,
    loader: async ({ abortSignal }) => {
      const courses: MyCohortSummary[] = [];
      let page = 0;
      let totalPages: number;
      do {
        const result = await firstValueFrom(
          this.http
            .get<CourseCohortPageResponse>(
              `/course/course-cohorts/me?page=${page}&size=100&status=ACTIVE`,
              {
                // The header sits on every market screen: a failure must not toast on each one.
                context: skipErrorToast(),
              },
            )
            .pipe(takeUntil(fromEvent(abortSignal, 'abort'))),
        );
        courses.push(...result.content);
        totalPages = result.totalPages;
        page++;
      } while (page < totalPages);
      return courses;
    },
  });
  constructor() {
    // Logging out does not reload the app: without this, the next person would see this account
    // until their own read answers.
    onSessionReset(() => this.openAccount(undefined));

    // The course header reads the all-courses balances: each read of this account (the header's
    // silent refresh too) carries lives released by an attempt or coins over to it.
    effect(() => {
      const courseId = this.accountCourse();
      const account = this.account.hasValue() ? this.account.value() : undefined;
      if (courseId && account) untracked(() => this.accounting.applyAccount(courseId, account));
    });
  }

  readonly courses = computed(() =>
    (this.assigned.error() ? [] : (this.assigned.value() ?? [])).map(course => ({
      id: course.id,
      name: cohortDisplayName(course),
    })),
  );

  /** Opens the account of a course (`undefined` closes it): one request however many read it. */
  openAccount(courseId: string | undefined): void {
    this.accountCourse.set(courseId);
  }

  /** Coins of the open course: `undefined` while loading, `null` when the account failed. */
  walletOf(courseId: string | undefined): CourseWallet | null | undefined {
    if (courseId === undefined || courseId !== this.accountCourse()) {
      return undefined;
    }
    if (this.account.error()) {
      return null;
    }
    const account = this.account.value();
    return account && { available: account.availableBalance, reserved: account.reservedBalance };
  }

  /**
   * Full account behind the course header, shared with the dashboard resources bar:
   * `undefined` while it is loading or after it failed (see `accountErrorOf`).
   */
  accountOf(courseId: string | undefined): BackendAccountState | undefined {
    return courseId !== undefined && courseId === this.accountCourse()
      ? valueOr(this.account, undefined)
      : undefined;
  }

  /** Whether the shared account for this course is loading. */
  accountLoadingOf(courseId: string | undefined): boolean {
    return courseId !== undefined && courseId === this.accountCourse() && this.account.isLoading();
  }

  /** Whether the shared account for this course failed. */
  accountErrorOf(courseId: string | undefined): boolean {
    return courseId !== undefined && courseId === this.accountCourse() && !!this.account.error();
  }

  /** Reads the account and user balances again, e.g. after an order reached its final status. */
  reloadAccount(): void {
    this.account.reload();
    this.accounting.userAccounting.reload();
  }

  /** Reads only the open course's account again: cheap enough for the header's silent refresh. */
  refreshOpenAccount(): void {
    this.account.reload();
  }
}

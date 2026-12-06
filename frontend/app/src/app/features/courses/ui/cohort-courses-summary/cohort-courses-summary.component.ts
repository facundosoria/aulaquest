import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericSkeleton, GenericStat } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { BlockState } from '../../../../core/utils/block-state';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { CohortSummary } from '../../data-access/cohort-dashboard.models';
import {
  CohortAttendanceView,
  CohortEnrollmentView,
  formatGeneratedAt,
  formatPercent,
  formatPeriodDays,
  toAttendanceView,
  toEnrollmentView,
} from '../../data-access/cohort-dashboard.view';
import { CohortSummarySectionComponent } from '../cohort-summary-section/cohort-summary-section.component';

/** Prefix of the texts of this block in the dictionaries. */
const KEYS = 'dashboards.course.summary';

/**
 * The enrollment and attendance sections of the cohort summary, with the numbers Courses counts.
 * Each one is a closed section whose summary line carries its headline numbers; opening it shows
 * all of them. Presentational: the page decides when to read and what state the request is in, and
 * this only draws it and asks to try again. A failed read replaces both sections with one error,
 * so it is on screen and not behind a closed section. A count of zero is drawn as 0; whatever
 * Courses could not calculate is explained in words and never drawn as 0. Only the attendance
 * follows the period of the tab, and each section says whether its numbers do.
 */
@Component({
  selector: 'app-cohort-courses-summary',
  imports: [
    CohortSummarySectionComponent,
    ErrorStateComponent,
    GenericSkeleton,
    GenericStat,
    TPipe,
  ],
  templateUrl: './cohort-courses-summary.component.html',
  styleUrl: './cohort-courses-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortCoursesSummaryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** How the request of the counters is doing. */
  readonly state = input.required<BlockState>();
  /** The counters; only read while `state` is `ready`. */
  readonly summary = input<CohortSummary>();
  /** The request was refused (403): there is nothing to retry. */
  readonly forbidden = input(false);
  readonly retry = output<void>();

  protected readonly enrollment = computed<CohortEnrollmentView | null>(() => {
    const summary = this.summary();
    return summary ? toEnrollmentView(summary) : null;
  });

  protected readonly attendance = computed<CohortAttendanceView | null>(() => {
    const summary = this.summary();
    return summary ? toAttendanceView(summary) : null;
  });

  /** The attendance average as text: the percent, or "not available" with the reason below it. */
  protected readonly attendanceAverage = computed<{ value: string; hint: string }>(() => {
    const average = this.attendance()?.average;
    if (average?.kind === 'value') {
      return {
        value: formatPercent(average.percent, this.regionalFormat.numberLocale()),
        hint: '',
      };
    }
    const reason = average?.kind ?? 'unavailable';
    return {
      value: this.i18n.t(`${KEYS}.attendance.notAvailable`),
      hint: this.i18n.t(`${KEYS}.attendance.reason.${reason}`),
    };
  });

  /**
   * Which classes the attendance counts, as Courses said it in its answer: the ones of the period it
   * applied, or every class when it answered the cumulative totals.
   */
  protected readonly attendanceScope = computed<string>(() => {
    const period = this.summary()?.period;
    return period
      ? this.i18n.t(`${KEYS}.attendance.periodNote`, formatPeriodDays(period, this.regionalFormat))
      : this.i18n.t(`${KEYS}.attendance.cumulativeNote`);
  });

  protected readonly generatedAt = computed<string>(() =>
    formatGeneratedAt(this.summary()?.generatedAt, this.regionalFormat),
  );

  protected readonly unfinishedHint = computed<string>(() => {
    // `t()` alone does not follow the language; reading it here makes the hint follow it.
    this.i18n.lang();
    const days = this.enrollment()?.registrationAlertDays;
    return days === null || days === undefined
      ? this.i18n.t(`${KEYS}.enrollment.unfinishedHint`)
      : this.i18n.t(`${KEYS}.enrollment.unfinishedHintDays`, { days });
  });

  protected count(value: number): string {
    return this.regionalFormat.number(value);
  }

  /** Whether each section is open: both start closed and open on their own. */
  protected readonly enrollmentOpen = signal(false);
  protected readonly attendanceOpen = signal(false);

  /** The line under the title while the section is closed: the numbers that matter most. */
  protected readonly enrollmentSummary = computed<string>(() => {
    this.i18n.lang();
    const view = this.enrollment();
    if (!view) {
      return this.i18n.t(`${KEYS}.sectionLoading`);
    }
    return this.i18n.t(`${KEYS}.enrollment.summary`, {
      validated: this.count(view.validated),
      pending: this.count(view.pending),
      withdrawn: this.count(view.withdrawn),
    });
  });

  protected readonly attendanceSummary = computed<string>(() => {
    this.i18n.lang();
    const view = this.attendance();
    if (!view) {
      return this.i18n.t(`${KEYS}.sectionLoading`);
    }
    return this.i18n.t(`${KEYS}.attendance.summary`, {
      average: this.attendanceAverage().value,
      classes: this.count(view.classesGiven),
    });
  });
}

import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericDateField,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { BlockState } from '../../../../core/utils/block-state';
import {
  CohortDashboardFilters,
  CohortDashboardStudentOption,
  PeriodProblem,
  defaultDashboardFilters,
  periodProblem,
  sameDashboardFilters,
} from '../../data-access/cohort-dashboard-filters';
import { XpWeekRange } from '../../data-access/cohort-xp-weeks';
import { StudentProgressLink } from '../../data-access/student-progress-link';

/** Prefix of the texts of this toolbar in the dictionaries. */
const KEYS = 'dashboards.course.summary.filters';

/** How the days of the period are written in the messages. */
/**
 * The filters of the cohort summary: one student or the whole cohort, and the period of the XP,
 * the attendance and the AI usage. Presentational: it shows the filters it is
 * given, says what is wrong with them and emits every change; the page decides what to read. A
 * period that cannot be asked for is explained on its field and in a notice that says which
 * period the numbers on screen still belong to.
 */
@Component({
  selector: 'app-cohort-dashboard-filters',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericDateField,
    GenericSelect,
    RouterLink,
    TPipe,
  ],
  templateUrl: './cohort-dashboard-filters.component.html',
  styleUrl: './cohort-dashboard-filters.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortDashboardFiltersComponent {
  protected readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** The filters as the person is leaving them, valid or not. */
  readonly filters = input.required<CohortDashboardFilters>();
  /** Latest day that may be asked, `YYYY-MM-DD` in the student zone. */
  readonly today = input.required<string>();
  /**
   * The filters "reset" goes back to, from the dates of the cohort; without them, the last twelve
   * ISO weeks before `today`.
   */
  readonly defaults = input<CohortDashboardFilters | null>(null);
  /** The period of the numbers on screen. */
  readonly applied = input.required<XpWeekRange>();
  /** Name of the student the numbers on screen belong to; `null` for the whole cohort. */
  readonly appliedStudentName = input<string | null>(null);
  readonly students = input<readonly CohortDashboardStudentOption[]>([]);
  /** How the read of the students is doing. */
  readonly studentsState = input<BlockState>('ready');
  /** The read of the students was refused (403): there is nothing to retry. */
  readonly studentsForbidden = input(false);
  /** Where the whole progress of the chosen student is; `null` without a student. */
  readonly progressLink = input<StudentProgressLink | null>(null);
  /** The link named a student who is not in the cohort, so the whole cohort is shown. */
  readonly studentNotFound = input(false);
  /**
   * First day of a cohort that has not started yet, `YYYY-MM-DD`; `null` once it started. Until
   * then the period has no classes or XP, and the toolbar says so.
   */
  readonly upcomingStart = input<string | null>(null);

  readonly filtersChange = output<CohortDashboardFilters>();
  readonly retryStudents = output<void>();

  protected readonly studentOptions = computed<GenericSelectOption[]>(() =>
    this.students().map(student => ({ value: student.id, label: student.name })),
  );

  /** A student the list does not have (yet) is not shown as picked. */
  protected readonly selectedStudent = computed<string>(() => {
    const id = this.filters().studentId;
    return this.students().some(student => student.id === id) ? id : '';
  });

  protected readonly studentHint = computed<string>(() =>
    this.studentsState() === 'loading' ? this.i18n.t(`${KEYS}.studentsLoading`) : '',
  );

  protected readonly problem = computed<PeriodProblem | null>(() => {
    const { from, to } = this.filters();
    return periodProblem(from, to, this.today());
  });

  protected readonly problemText = computed<string>(() => {
    const problem = this.problem();
    return problem ? this.i18n.t(`${KEYS}.problem.${problem}`) : '';
  });

  /**
   * Inverted and too long periods are marked on the end, which is the field usually moved last. A
   * half-written or future date is marked by the kit field itself: with `max` set to today it
   * never hands one over, so the toolbar only sees an empty value.
   */
  protected readonly toError = computed<string>(() => {
    const problem = this.problem();
    return problem === 'inverted' || problem === 'tooLong' ? this.problemText() : '';
  });

  /** Whether a date field was left since the problem of the period last changed. */
  private readonly periodLeft = linkedSignal({ source: this.problem, computation: () => false });

  /**
   * The notice of numbers not updated. A date still being typed is `incomplete` at every key, so
   * that case waits until a date field is left, as the field's own message does.
   */
  protected readonly showStale = computed<boolean>(() => {
    const problem = this.problem();
    return problem !== null && (problem !== 'incomplete' || this.periodLeft());
  });

  protected readonly staleText = computed<string>(() => {
    const { from, to } = this.applied();
    return this.i18n.t(`${KEYS}.stale.description`, {
      problem: this.problemText(),
      from: this.regionalFormat.date(from, 'UTC'),
      to: this.regionalFormat.date(to, 'UTC'),
    });
  });

  protected readonly upcomingStartText = computed<string>(() => {
    const day = this.upcomingStart();
    return day
      ? this.i18n.t(`${KEYS}.upcomingStart`, { date: this.regionalFormat.date(day, 'UTC') })
      : '';
  });

  /** What the numbers on screen are, for screen readers when it changes. */
  protected readonly appliedText = computed<string>(() => {
    const { from, to } = this.applied();
    return this.i18n.t(`${KEYS}.applied`, {
      scope: this.appliedStudentName() ?? this.i18n.t(`${KEYS}.appliedCohort`),
      from: this.regionalFormat.date(from, 'UTC'),
      to: this.regionalFormat.date(to, 'UTC'),
    });
  });

  private readonly defaultFilters = computed<CohortDashboardFilters>(
    () => this.defaults() ?? defaultDashboardFilters(this.today()),
  );

  protected readonly isDefault = computed<boolean>(() =>
    sameDashboardFilters(this.filters(), this.defaultFilters()),
  );

  protected setStudent(studentId: string): void {
    this.filtersChange.emit({ ...this.filters(), studentId });
  }

  protected setFrom(from: string): void {
    this.filtersChange.emit({ ...this.filters(), from });
  }

  protected setTo(to: string): void {
    this.filtersChange.emit({ ...this.filters(), to });
  }

  protected leavePeriod(): void {
    this.periodLeft.set(true);
  }

  protected reset(): void {
    this.filtersChange.emit(this.defaultFilters());
  }
}

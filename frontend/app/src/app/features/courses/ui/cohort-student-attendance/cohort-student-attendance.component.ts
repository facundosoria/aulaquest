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
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { BlockState } from '../../../../core/utils/block-state';
import { formatPercent } from '../../data-access/cohort-dashboard.view';
import { StudentPeriodAttendance } from '../../data-access/cohort-student-period';
import { formatDayText } from '../../data-access/cohort-xp-weeks';
import { CohortSummarySectionComponent } from '../cohort-summary-section/cohort-summary-section.component';

/** Prefix of the texts of this block in the dictionaries. */
const KEYS = 'dashboards.course.summary.studentAttendance';

/**
 * The attendance of the chosen student in the chosen period, in a closed section like the other
 * blocks of the summary, whose summary line already carries the percent. Presentational: the page
 * decides when to read; a failed read replaces the section with an error. Without counted classes
 * the percent is explained in words and never drawn as 0.
 */
@Component({
  selector: 'app-cohort-student-attendance',
  imports: [
    CohortSummarySectionComponent,
    ErrorStateComponent,
    GenericSkeleton,
    GenericStat,
    TPipe,
  ],
  templateUrl: './cohort-student-attendance.component.html',
  styleUrl: './cohort-student-attendance.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortStudentAttendanceComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** How the reads behind the block are doing. */
  readonly state = input.required<BlockState>();
  /** Name of the student, for the title. */
  readonly studentName = input.required<string>();
  /**
   * The attendance; only read while `state` is `ready`. `null` when the history of the cohort has
   * no row for the student.
   */
  readonly attendance = input<StudentPeriodAttendance | null>();
  /** A read was refused (403): there is nothing to retry. */
  readonly forbidden = input(false);
  readonly retry = output<void>();

  protected readonly open = signal(false);

  protected readonly title = computed<string>(() =>
    this.i18n.t(`${KEYS}.title`, { name: this.studentName() }),
  );

  protected readonly percent = computed<string>(() => {
    const percent = this.attendance()?.percent;
    return percent === null || percent === undefined
      ? this.i18n.t(`${KEYS}.noClasses`)
      : formatPercent(percent, this.regionalFormat.numberLocale());
  });

  protected readonly presentValue = computed<string>(() => {
    const attendance = this.attendance();
    if (!attendance) {
      return '';
    }
    return this.i18n.t(`${KEYS}.presentValue`, {
      present: this.regionalFormat.number(attendance.present, '1.0-2'),
      total: this.regionalFormat.number(attendance.total, '1.0-2'),
    });
  });

  protected readonly periodText = computed<string>(() => {
    const attendance = this.attendance();
    if (!attendance) {
      return '';
    }
    const locale = this.i18n.locale();
    return this.i18n.t(`${KEYS}.period`, {
      from: formatDayText(attendance.from, locale),
      to: formatDayText(attendance.to, locale),
    });
  });

  /** The line under the title while the section is closed. */
  protected readonly summary = computed<string>(() => {
    const attendance = this.attendance();
    if (this.state() !== 'ready' || attendance === undefined) {
      return this.i18n.t('dashboards.course.summary.sectionLoading');
    }
    if (attendance === null) {
      return this.i18n.t(`${KEYS}.notInRoster`);
    }
    if (attendance.total === 0) {
      return this.i18n.t(`${KEYS}.summaryEmpty`);
    }
    return this.i18n.t(`${KEYS}.summary`, {
      percent: this.percent(),
      present: this.regionalFormat.number(attendance.present, '1.0-2'),
      total: this.regionalFormat.number(attendance.total, '1.0-2'),
    });
  });
}

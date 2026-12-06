import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericEmptyState,
  GenericPagination,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';

import { AttendanceClassMark, ProgressBlockState } from '../../data-access/student-progress.view';
import { AttendanceStatusChipComponent } from '../attendance/attendance-status-chip/attendance-status-chip.component';

/**
 * What one student got in every class of the course, for the professor who reads their progress:
 * the date, how the class was taken, the mark with its tags and the note. It has its own loading,
 * error and empty state because it needs two reads (the history and the statuses of the cohort).
 * The page owns the data; this component only draws it and asks for a retry.
 */
@Component({
  selector: 'app-student-staff-attendance',
  imports: [
    ErrorStateComponent,
    AnnouncePaginationDirective,
    AttendanceStatusChipComponent,
    GenericButton,
    GenericCallout,
    GenericDisclosure,
    GenericEmptyState,
    GenericPagination,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    TPipe,
  ],
  templateUrl: './student-staff-attendance.component.html',
  styleUrl: './student-staff-attendance.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentStaffAttendanceComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** Every class of the course with the mark of the student, newest first. */
  readonly classes = input.required<readonly AttendanceClassMark[] | null>();

  /** State of the reads behind the classes. */
  readonly state = input.required<ProgressBlockState>();

  /** Asks the page to reload the attendance. */
  readonly retry = output<void>();

  /** One line under the title while the section is closed: classes given and classes missed. */
  protected readonly summary = computed<string>(() => {
    this.i18n.lang();
    const classes = this.classes();
    if (this.state() !== 'ready' || !classes || classes.length === 0) {
      return '';
    }
    return this.i18n.t('dashboard.studentProgress.staff.attendanceClasses.summary', {
      classes: classes.length,
      absences: classes.filter(mark => !mark.present).length,
    });
  });

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'date', header: this.i18n.t('courses.attendance.mine.columns.date'), width: '45%' },
      {
        key: 'method',
        header: this.i18n.t('courses.attendance.mine.columns.method'),
        width: '12%',
      },
      {
        key: 'observation',
        header: this.i18n.t('courses.attendance.mine.columns.observation'),
        width: '43%',
      },
    ];
  });

  private readonly markById = computed(
    () => new Map((this.classes() ?? []).map(mark => [mark.classId, mark])),
  );

  /** One row per class, in the order the page gave them. */
  protected readonly rows = computed(() => {
    this.i18n.lang();
    return (this.classes() ?? []).map(mark => ({
      id: mark.classId,
      date: this.classHeader(mark),
      method: this.i18n.t(`courses.attendance.mine.method.${mark.method}`),
      status: '',
      observation: mark.observation,
    }));
  });

  /** Zero-based page shown. A new list goes back to the first page. */
  readonly page = linkedSignal({ source: this.rows, computation: () => 0 });

  protected readonly pageRows = computed(() => {
    const start = this.page() * this.pageSize();
    return this.rows().slice(start, start + this.pageSize());
  });

  protected markOf(id: unknown): AttendanceClassMark | undefined {
    return typeof id === 'string' ? this.markById().get(id) : undefined;
  }

  /** What a screen reader says for the mark cell: the date and every status written out. */
  protected cellLabel(mark: AttendanceClassMark): string {
    const words = [mark.base.name, ...mark.tags.map(tag => tag.name)];
    return this.i18n.t('dashboard.studentProgress.staff.attendanceClasses.cellAria', {
      date: this.classHeader(mark),
      status: words.filter(Boolean).join(', '),
    });
  }

  private classHeader(mark: AttendanceClassMark): string {
    const date = this.regionalFormat.date(mark.classDate, 'UTC');
    // A QR class without a label of the professor is labelled "QR", which the type column already says.
    const label = mark.method === 'QR' && mark.label === 'QR' ? '' : mark.label;
    return label ? `${date} · ${label}` : date;
  }
}

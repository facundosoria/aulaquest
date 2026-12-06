import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
} from '@angular/core';

import {
  GenericEmptyState,
  GenericIcon,
  GenericPagination,
  GenericSkeleton,
  GenericStat,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTitle,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../core/a11y/pagination-announcer.directive';
import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../core/pagination';
import { ErrorStateComponent } from '../../../../../core/ui/error-state/error-state.component';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { COURSES_HELP_TOPICS } from '../../../help-topics';
import {
  AttendanceClass,
  AttendanceStatus,
} from '../../../data-access/attendance/attendance.models';
import { splitAttendanceStatuses } from '../../../data-access/attendance/attendance-marks';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { COURSES_POLL_SLOW_MS } from '../../../data-access/courses-poll';
import { pollEvery } from '../../../../../core/utils/poll-every';
import { AttendanceObservationComponent } from '../../../ui/attendance/attendance-observation/attendance-observation.component';
import { AttendanceStatusChipComponent } from '../../../ui/attendance/attendance-status-chip/attendance-status-chip.component';

/** Attendance of the signed-in student: one row per class with its date, type and mark, read only. */
@Component({
  selector: 'app-attendance-student-page',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    AnnouncePaginationDirective,
    GenericEmptyState,
    ErrorStateComponent,
    GenericIcon,
    GenericPagination,
    GenericSkeleton,
    GenericStat,
    GenericTable,
    GenericTableCell,
    GenericTitle,
    GenericTooltip,
    HelpHintComponent,
    AttendanceObservationComponent,
    AttendanceStatusChipComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @let loadingHistory = history.isLoading() && !history.value();
    <p class="tpi-sr-only" role="status">
      {{ loadingHistory ? ('courses.attendance.loading' | t) : '' }}
    </p>
    <section class="attendance" [attr.aria-busy]="history.isLoading()">
      @if (history.isLoading() && !history.value()) {
        <div class="loading">
          <generic-skeleton variant="card" aria-hidden="true" />
        </div>
      } @else if (history.error()) {
        <app-error-state
          [title]="'courses.attendance.mine.loadError' | t"
          [description]="'courses.attendance.mine.loadErrorHint' | t"
          [retryLabel]="'common.actions.retry' | t"
          (retry)="history.reload()"
        />
      } @else if (history.value(); as data) {
        <ng-template #alertMark>
          <div class="alert-mark">
            <generic-tooltip position="left" [text]="'courses.attendance.mine.alert' | t">
              <span
                class="alert-icon"
                tabindex="0"
                role="img"
                [attr.aria-label]="'courses.attendance.mine.alert' | t"
              >
                <generic-icon name="alert" [size]="20" label="" />
              </span>
            </generic-tooltip>
            @if (generalObservation(); as notes) {
              <app-attendance-observation
                [value]="notes"
                [label]="'courses.attendance.mine.alertObservations' | t"
                [compact]="true"
              />
            }
          </div>
        </ng-template>

        <div class="stats">
          <div class="stat">
            <generic-stat
              [label]="'courses.attendance.mine.stats.absences' | t"
              [value]="absencesText()"
              [of]="'courses.attendance.mine.stats.ofClasses' | t: { count: data.classesGiven }"
            />
          </div>
          <div class="stat">
            <generic-stat
              [label]="'courses.attendance.mine.stats.attendance' | t"
              [value]="percentText()"
            />
            @if (data.flagged) {
              <ng-container *ngTemplateOutlet="alertMark" />
            }
          </div>
          @if (data.classes.length > 0) {
            <ul class="legend" [attr.aria-label]="'courses.attendance.manual.legendAria' | t">
              @for (status of legend(); track status.id) {
                <li>
                  <app-attendance-status-chip
                    [letter]="status.letter"
                    [color]="status.color"
                    [name]="status.name"
                  />
                </li>
              }
            </ul>
          }
        </div>

        <div class="title-row">
          <generic-title [level]="2">
            {{ 'courses.attendance.mine.historyTitle' | t }}
          </generic-title>
          <app-help-hint [topic]="help.studentAttendanceHistory" />
        </div>

        @if (data.classes.length === 0) {
          <generic-empty-state
            [title]="'courses.attendance.mine.emptyTitle' | t"
            [description]="'courses.attendance.mine.emptyBody' | t"
          />
        } @else {
          <generic-table
            [columns]="columns()"
            [rows]="pageRows()"
            [caption]="'courses.attendance.mine.title' | t"
            [searchable]="false"
            [pageSize]="pageSize()"
          >
            <ng-template genericTableCell="date" let-row>
              <span class="date-status">
                <span>{{ row.date }}</span>
                @if (classOf(row.id); as item) {
                  <span class="marks" role="img" [attr.aria-label]="cellLabel(item)">
                    @if (baseOf(item.id); as base) {
                      <app-attendance-status-chip
                        [letter]="base.letter"
                        [color]="base.color"
                        [name]="base.name"
                      />
                    }
                    @for (tag of tagsOf(item.id); track tag.id) {
                      <app-attendance-status-chip
                        [letter]="tag.letter"
                        [color]="tag.color"
                        [name]="tag.name"
                      />
                    }
                  </span>
                }
              </span>
            </ng-template>
          </generic-table>

          <div class="pagination">
            <generic-pagination
              appAnnouncePagination
              [(page)]="page"
              [(pageSize)]="pageSize"
              (pageSizeChange)="page.set(0)"
              [pageSizeOptions]="pageSizeOptions"
              allowCustomPageSize
              [total]="rows().length"
              [noun]="'courses.attendance.mine.noun' | t"
              [showingLabel]="'common.pagination.showing' | t"
              [ofLabel]="'common.pagination.of' | t"
              [pageSizeLabel]="'common.pagination.pageSize' | t"
              [navLabel]="'common.pagination.nav' | t"
              [previousLabel]="'common.pagination.previous' | t"
              [nextLabel]="'common.pagination.next' | t"
              [pageLabel]="'common.pagination.page' | t"
            />
          </div>
        }
      }
    </section>
  `,
  styles: `
    .date-status {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: var(--space-2);
      min-width: 0;
    }

    .loading {
      display: grid;
    }

    .title-row {
      display: flex;
      align-items: center;
      gap: var(--space-1);
      min-width: 0;
    }

    .attendance {
      display: flex;
      flex-direction: column;
      gap: var(--page-gap);
    }

    /* The alert sits in the corner of the number it is about. */
    .stat {
      position: relative;
    }

    /* The alert on top and, under it, the notes of the professors about those absences. */
    .alert-mark {
      position: absolute;
      top: 0.75rem;
      right: 0.75rem;
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 0.25rem;
    }

    .alert-icon {
      display: inline-flex;
      color: var(--tpi-danger);
    }

    .alert-icon:focus-visible {
      outline: 2px solid var(--accent-primary);
      outline-offset: 2px;
      border-radius: var(--radius-control);
    }

    .stats {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      gap: 1rem;
    }

    .stats .stat {
      flex: 0 1 25%;
      align-self: stretch;
    }

    /* Fixed column widths, so the columns do not move from one page to another. A long class label wraps. */
    :host ::ng-deep table.tpi-data {
      table-layout: fixed;
    }

    :host ::ng-deep table.tpi-data td {
      overflow-wrap: anywhere;
    }

    .pagination,
    .pagination > generic-pagination {
      display: block;
      width: 100%;
      min-width: 0;
    }

    .legend {
      display: flex;
      flex-wrap: wrap;
      gap: 0.75rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .marks {
      display: inline-flex;
      align-items: center;
      gap: 0.25rem;
    }

    .cell {
      display: inline-flex;
      align-items: center;
      justify-content: flex-start;
      gap: 0.25rem;
      min-width: 2.5rem;
      min-height: 2.25rem;
    }
  `,
})
export class AttendanceStudentPageComponent {
  protected readonly help = COURSES_HELP_TOPICS;
  private readonly service = inject(AttendanceService);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  readonly cohortId = input<string>();

  private readonly activeCohortId = computed(() => this.cohortId() ?? this.facade.cohort()?.id);
  protected readonly history = this.service.myHistory(() => this.activeCohortId());

  /**
   * A professor marking or correcting the student's attendance shows up without F5: the history is
   * read again in the background, keeping what is on screen.
   */
  private readonly keepFresh = pollEvery(() => this.history.reload(), {
    intervalMs: COURSES_POLL_SLOW_MS,
    isBusy: () => this.history.isLoading(),
  });

  protected readonly classes = computed(() => this.history.value()?.classes ?? []);

  protected readonly statusById = computed(
    () =>
      new Map<string, AttendanceStatus>((this.history.value()?.statuses ?? []).map(s => [s.id, s])),
  );

  private readonly groups = computed(() =>
    splitAttendanceStatuses(this.history.value()?.statuses ?? []),
  );

  /** Present and absent first, then the tags that exist or that were used in some class. */
  protected readonly legend = computed(() => {
    const data = this.history.value();
    const { present, absent } = this.groups();
    const used = new Set(Object.values(data?.tagsByClass ?? {}).flat());
    const tags = (data?.statuses ?? []).filter(
      status => !status.systemDefined && (status.active || used.has(status.id)),
    );
    return [present, absent, ...tags].filter((status): status is AttendanceStatus => !!status);
  });

  /** The general note of the professors about the absences of the student, if they wrote one. */
  protected readonly generalObservation = computed(
    () => this.history.value()?.observation?.trim() ?? '',
  );

  protected readonly percentText = computed(() => {
    const percent = this.history.value()?.attendancePercent;
    return percent === null || percent === undefined ? '–' : `${percent}%`;
  });

  protected readonly absencesText = computed(() =>
    this.formatNumber(this.history.value()?.absences ?? 0),
  );

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  protected readonly columns = computed<GenericTableColumn[]>(() => [
    {
      key: 'date',
      header: this.i18n.t('courses.attendance.mine.columns.date'),
      width: '40%',
    },
    {
      key: 'method',
      header: this.i18n.t('courses.attendance.mine.columns.method'),
      width: '15%',
    },
    {
      key: 'observation',
      header: this.i18n.t('courses.attendance.mine.columns.observation'),
      width: '45%',
    },
  ]);

  private readonly classById = computed(
    () => new Map<string, AttendanceClass>(this.classes().map(item => [item.id, item])),
  );

  /** One row per class, the newest first. */
  protected readonly rows = computed(() =>
    [...this.classes()]
      .sort((a, b) => b.classDate.localeCompare(a.classDate))
      .map(item => ({
        id: item.id,
        date: this.classHeader(item),
        method: this.i18n.t(`courses.attendance.mine.method.${item.method}`),
        status: this.history.value()?.statusByClass[item.id] ?? '',
        observation: this.observationOf(item.id),
      })),
  );

  /** A new history goes back to the first page. */
  protected readonly page = linkedSignal({ source: this.rows, computation: () => 0 });

  protected readonly pageRows = computed(() => {
    const start = this.page() * this.pageSize();
    return this.rows().slice(start, start + this.pageSize());
  });

  protected classOf(id: unknown): AttendanceClass | undefined {
    return typeof id === 'string' ? this.classById().get(id) : undefined;
  }

  /** Present or absent: a class without a saved mark counts as absent. */
  protected baseOf(classId: string): AttendanceStatus | undefined {
    const { present, absent } = this.groups();
    const statusId = this.history.value()?.statusByClass[classId];
    return statusId && statusId === present?.id ? present : absent;
  }

  protected tagsOf(classId: string): AttendanceStatus[] {
    return (this.history.value()?.tagsByClass?.[classId] ?? [])
      .map(id => this.statusById().get(id))
      .filter((tag): tag is AttendanceStatus => !!tag);
  }

  protected observationOf(classId: string): string {
    return this.history.value()?.observationByClass?.[classId] ?? '';
  }

  protected cellLabel(item: AttendanceClass): string {
    const words = [this.baseOf(item.id)?.name ?? '', ...this.tagsOf(item.id).map(tag => tag.name)];
    return this.i18n.t('courses.attendance.mine.cellAria', {
      date: this.classHeader(item),
      status: words.filter(Boolean).join(', '),
    });
  }

  private classHeader(item: AttendanceClass): string {
    const date = this.regionalFormat.date(item.classDate, 'UTC');
    // A QR class without a label of the professor is labelled "QR", which the type column already says.
    const label = item.method === 'QR' && item.label === 'QR' ? '' : item.label;
    return label ? `${date} · ${label}` : date;
  }

  private formatNumber(value: number): string {
    return this.regionalFormat.number(value, '1.0-2');
  }
}

import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  afterRenderEffect,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericIcon,
  GenericSearchField,
  GenericSkeleton,
  GenericStat,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';
import { pollEvery } from '../../../../../core/utils/poll-every';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { attendanceErrorMessage } from '../../../data-access/attendance/attendance-errors';
import { resolveManualKey } from '../../../data-access/attendance/attendance-keyboard';
import {
  AttendanceMark,
  markOfHistoryCell,
  plainText,
  sameAttendanceMark,
  toggleAttendanceTag,
} from '../../../data-access/attendance/attendance-marks';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import {
  AttendanceClass,
  AttendanceHistory,
  AttendanceHistoryStudent,
  AttendanceStatus,
  DEFAULT_NEXT_STUDENT_KEY,
  attendanceStudentName,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { COURSES_POLL_SLOW_MS } from '../../../data-access/courses-poll';
import { COURSES_HELP_TOPICS } from '../../../help-topics';
import { AttendanceHelpComponent } from '../../../ui/attendance/attendance-help/attendance-help.component';
import { AttendanceMarkMenuComponent } from '../../../ui/attendance/attendance-mark-menu/attendance-mark-menu.component';
import { AttendanceInlineNoteComponent } from '../../../ui/attendance/attendance-inline-note/attendance-inline-note.component';
import { AttendanceObservationComponent } from '../../../ui/attendance/attendance-observation/attendance-observation.component';
import { AttendanceStatusChipComponent } from '../../../ui/attendance/attendance-status-chip/attendance-status-chip.component';

/** Prefix of the matrix column that holds one class. */
const CLASS_COLUMN_PREFIX = 'class-';

/** Width of the student number column, the same in the alerts and in the matrix. */
const STUDENT_NUMBER_COLUMN_WIDTH = '8rem';

/**
 * Width, in rem, of the columns that stay in place while the matrix scrolls sideways: the student
 * number and the name on the left, the absences on the right. Kept in step with the styles below.
 */
const MATRIX_FIXED_START_REM = 24;
const MATRIX_FIXED_END_REM = 7;

/** The cell of the matrix the keys change: one student in one class. */
interface SelectedCell {
  studentId: string;
  classId: string;
}

/**
 * History of a cohort: students by classes, with the absence alerts of its threshold. A mark of
 * the matrix is changed the same way as in the manual list: click the cell and press the letter
 * of the status.
 */
@Component({
  selector: 'app-attendance-history-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericSearchField,
    GenericSkeleton,
    GenericStat,
    GenericTable,
    GenericTableCell,
    AttendanceHelpComponent,
    AttendanceInlineNoteComponent,
    AttendanceMarkMenuComponent,
    AttendanceObservationComponent,
    AttendanceStatusChipComponent,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(document:keydown)': 'onKeydown($event)',
    '(document:click)': 'onDocumentClick($event)',
    '(focusout)': 'onFocusOut($event)',
  },
  template: `
    @let loadingHistory = history.isLoading() && !history.value();
    <p class="tpi-sr-only" role="status">
      {{ loadingHistory ? ('courses.attendance.loading' | t) : '' }}
    </p>
    @if (history.isLoading() && !history.value()) {
      <div class="loading">
        <generic-skeleton variant="card" aria-hidden="true" />
      </div>
    } @else if (history.error()) {
      <generic-callout tone="danger" [title]="'courses.attendance.history.loadError' | t">
        <generic-button variant="secondary" size="sm" (click)="history.reload()">
          {{ 'common.actions.retry' | t }}
        </generic-button>
      </generic-callout>
    } @else if (history.value(); as data) {
      <div class="history">
        <div class="stats">
          <generic-stat
            [label]="'courses.attendance.history.stats.classes' | t"
            [value]="data.summary.classesGiven"
          />
          <generic-stat
            [label]="'courses.attendance.history.stats.average' | t"
            [value]="averageText()"
          />
          <div class="flagged-card">
            <generic-stat
              [label]="'courses.attendance.history.stats.flagged' | t"
              [value]="data.summary.flaggedCount"
              [tone]="data.summary.flaggedCount > 0 ? 'danger' : 'success'"
            />
            <generic-button
              class="flagged-toggle"
              variant="secondary"
              size="sm"
              [ariaExpanded]="showFlagged()"
              ariaControls="alerts-section"
              (click)="showFlagged.set(!showFlagged())"
            >
              {{
                (showFlagged()
                  ? 'courses.attendance.history.alerts.hide'
                  : 'courses.attendance.history.alerts.show'
                ) | t
              }}
            </generic-button>
          </div>
        </div>

        @if (showFlagged()) {
          <section id="alerts-section" class="block" aria-labelledby="alerts-title">
            <div class="title-row">
              <h2 id="alerts-title">{{ 'courses.attendance.history.alerts.title' | t }}</h2>
              <app-help-hint [topic]="help.absenceAlert" />
            </div>
            @if (flaggedRows().length === 0) {
              <generic-empty-state
                [title]="'courses.attendance.history.alerts.emptyTitle' | t"
                [description]="'courses.attendance.history.alerts.emptyBody' | t"
              />
            } @else {
              <div class="alerts">
                <generic-table
                  [caption]="'courses.attendance.history.alerts.title' | t"
                  [columns]="alertColumns()"
                  [rows]="flaggedRows()"
                  [searchable]="false"
                  [pageSize]="flaggedRows().length"
                >
                  <ng-template genericTableCell="absences" let-row>
                    {{ formatNumber(+row['absences']) }}
                  </ng-template>
                  <ng-template genericTableCell="percent" let-row>
                    {{ percentText(row['percent']) }}
                  </ng-template>
                  <ng-template genericTableCell="observation" let-row>
                    <app-attendance-inline-note
                      [value]="'' + row['observation']"
                      [label]="
                        'courses.attendance.history.alerts.noteOf' | t: { student: row['name'] }
                      "
                      [editable]="canWrite()"
                      (saved)="saveStudentObservation(row['id'], $event)"
                    />
                  </ng-template>
                </generic-table>
              </div>
            }
          </section>
        }

        <section class="block" aria-labelledby="matrix-title">
          <div class="title-row">
            <h2 id="matrix-title">{{ 'courses.attendance.history.matrix.title' | t }}</h2>
          </div>

          @if (data.classes.length === 0 || data.students.length === 0) {
            <generic-empty-state
              [title]="'courses.attendance.history.matrix.emptyTitle' | t"
              [description]="'courses.attendance.history.matrix.emptyBody' | t"
            />
          } @else {
            <div class="toolbar">
              <generic-search-field
                [label]="'courses.attendance.history.matrix.search.label' | t"
                [placeholder]="'courses.attendance.history.matrix.search.placeholder' | t"
                [clearLabel]="'courses.attendance.history.matrix.search.clear' | t"
                [(value)]="query"
              />
              <div class="legend-group">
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
                <app-attendance-help
                  [text]="
                    (canWrite()
                      ? 'courses.attendance.history.matrix.hint'
                      : 'courses.attendance.history.matrix.hintReadOnly'
                    ) | t
                  "
                  [label]="'courses.attendance.history.matrix.helpLabel' | t"
                />
              </div>
              <!-- The matrix starts on the latest classes; these move it one screen of classes. -->
              <div class="class-scroll">
                <generic-button
                  variant="secondary"
                  size="sm"
                  [disabled]="atFirstClasses()"
                  (click)="scrollClasses(-1)"
                >
                  <generic-icon name="arrow-left" [size]="14" aria-hidden="true" />
                  {{ 'courses.attendance.history.matrix.scroll.previous' | t }}
                </generic-button>
                <generic-button
                  variant="secondary"
                  size="sm"
                  [disabled]="atLatestClasses()"
                  (click)="scrollClasses(1)"
                >
                  {{ 'courses.attendance.history.matrix.scroll.next' | t }}
                  <generic-icon name="arrow-right" [size]="14" aria-hidden="true" />
                </generic-button>
              </div>
            </div>

            @if (visibleStudents().length === 0) {
              <generic-empty-state
                [title]="'courses.attendance.history.matrix.search.emptyTitle' | t"
                [description]="'courses.attendance.history.matrix.search.emptyBody' | t"
              />
            } @else {
              <!-- The table is drawn again when the alerts open or close: its layout breaks otherwise. -->
              @for (opened of [showFlagged()]; track opened) {
                <div class="matrix">
                  <generic-table
                    [caption]="'courses.attendance.history.matrix.title' | t"
                    [columns]="matrixColumns()"
                    [rows]="matrixRows()"
                    [searchable]="false"
                    [pageSize]="matrixRows().length"
                    (sortChange)="onSort($event.direction)"
                  >
                    @for (item of classes(); track item.id) {
                      <ng-template [genericTableCell]="columnKey(item.id)" let-row>
                        <span class="cell-wrap">
                          @let present = groups().present;
                          @let absent = groups().absent;
                          <!-- A click opens the window of the cell: present or absent, and the tags. -->
                          @if (canWrite() && present && absent) {
                            <app-attendance-mark-menu
                              [mark]="markAt(row['id'], item.id)"
                              [present]="present"
                              [absent]="absent"
                              [tags]="groups().tags"
                              [label]="cellLabel(row['name'], item, row['id'])"
                              (markChange)="changeMarkAt(row['id'], item.id, $event)"
                              [active]="isChosen(row['id'], item.id)"
                              (opened)="selectCell(row['id'], item.id)"
                            >
                              <span
                                class="cell-btn"
                                [class.selected]="isSelected(row['id'], item.id)"
                              >
                                @for (chip of chipsOf(row['id'], item.id); track chip.id) {
                                  <app-attendance-status-chip
                                    [letter]="chip.letter"
                                    [color]="chip.color"
                                  />
                                }
                              </span>
                            </app-attendance-mark-menu>
                          } @else {
                            <span
                              class="cell-btn read-only"
                              role="img"
                              [attr.aria-label]="cellLabel(row['name'], item, row['id'])"
                            >
                              @for (chip of chipsOf(row['id'], item.id); track chip.id) {
                                <app-attendance-status-chip
                                  [letter]="chip.letter"
                                  [color]="chip.color"
                                />
                              }
                            </span>
                          }
                          <!-- The note opens in its own window, like the student sees it; a cell without one offers it once it is chosen. -->
                          @if (
                            markAt(row['id'], item.id).observation ||
                            (canWrite() && isChosen(row['id'], item.id))
                          ) {
                            <app-attendance-observation
                              [value]="markAt(row['id'], item.id).observation"
                              [label]="observationLabel(row['name'], item)"
                              [editable]="canWrite()"
                              [compact]="true"
                              (saved)="saveObservation(row['id'], item.id, $event)"
                            />
                          }
                        </span>
                      </ng-template>
                    }
                  </generic-table>
                </div>
              }
            }
          }
        </section>
      </div>
      <p class="tpi-sr-only" role="status" aria-live="polite">{{ announcement() }}</p>
    }
  `,
  styles: `
    .loading {
      display: grid;
    }

    .history {
      display: flex;
      flex-direction: column;
      gap: var(--page-gap);
    }

    .stats {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr));
      gap: 1rem;
    }

    /* The button lives inside the box of the alerts counter. */
    .flagged-card {
      position: relative;
      min-height: 7rem;
    }

    .flagged-card generic-stat {
      height: 100%;
    }

    .flagged-toggle {
      position: absolute;
      right: 0.75rem;
      bottom: 0.75rem;
    }

    /* A long class label wraps inside its column, which grows a little before it does. */
    :host ::ng-deep table.tpi-data th {
      max-width: 11rem;
      white-space: normal;
      overflow-wrap: anywhere;
    }

    /* A class label has at most 20 characters: this width keeps its header to two lines. */
    :host
      ::ng-deep
      .matrix
      table.tpi-data
      th:not(:first-child):not(:nth-child(2)):not(:last-child) {
      min-width: 10rem;
    }

    /* The headers of the alerts are short words: they never break letter by letter. */
    :host ::ng-deep .alerts table.tpi-data th {
      max-width: none;
      white-space: nowrap;
      overflow-wrap: normal;
    }

    /*
     * TODO(ui-kit#165): drop these ::ng-deep rules once GenericTable supports a scrollable body,
     * sticky header and sticky columns natively.
     * The matrix scrolls inside its box, with the header row and the first and last columns left in place.
     */
    :host ::ng-deep .matrix .tpi-table-wrap {
      max-height: 35rem;
      overflow: auto;
      /* A cell reached with the arrow keys is never left under the columns that stay in place. */
      scroll-padding-inline: 24rem 7rem;
    }

    .class-scroll {
      display: flex;
      gap: var(--space-2, 0.5rem);
      margin-inline-start: auto;
    }

    :host ::ng-deep .matrix table.tpi-data thead th,
    :host ::ng-deep .alerts table.tpi-data thead th {
      position: sticky;
      top: 0;
      z-index: 2;
    }

    /* The student number and the name of the alerts are as wide as the ones of the matrix below it and of the attendance lists. */
    :host ::ng-deep .alerts table.tpi-data th:first-child,
    :host ::ng-deep .alerts table.tpi-data td:first-child {
      min-width: 8rem;
      max-width: 8rem;
    }

    :host ::ng-deep .alerts table.tpi-data th:nth-child(2),
    :host ::ng-deep .alerts table.tpi-data td:nth-child(2) {
      min-width: 16rem;
      max-width: 16rem;
      overflow-wrap: anywhere;
    }

    /* The alerts table has the same height as the matrix and scrolls inside its box. */
    :host ::ng-deep .alerts .tpi-table-wrap {
      max-height: 32rem;
      overflow: auto;
    }

    /* The student number and the name stay in place, side by side, when the matrix scrolls. */
    :host ::ng-deep .matrix table.tpi-data th:first-child,
    :host ::ng-deep .matrix table.tpi-data td:first-child,
    :host ::ng-deep .matrix table.tpi-data th:nth-child(2),
    :host ::ng-deep .matrix table.tpi-data td:nth-child(2) {
      position: sticky;
      background: var(--bg-surface);
    }

    :host ::ng-deep .matrix table.tpi-data th:first-child,
    :host ::ng-deep .matrix table.tpi-data td:first-child {
      left: 0;
    }

    :host ::ng-deep .matrix table.tpi-data th:nth-child(2),
    :host ::ng-deep .matrix table.tpi-data td:nth-child(2) {
      left: 8rem;
    }

    :host ::ng-deep .matrix table.tpi-data th:last-child,
    :host ::ng-deep .matrix table.tpi-data td:last-child {
      position: sticky;
      right: 0;
      background: var(--bg-surface);
    }

    :host ::ng-deep .matrix table.tpi-data th:first-child,
    :host ::ng-deep .matrix table.tpi-data td:first-child {
      min-width: 8rem;
      max-width: 8rem;
    }

    :host ::ng-deep .matrix table.tpi-data th:nth-child(2),
    :host ::ng-deep .matrix table.tpi-data td:nth-child(2) {
      min-width: 16rem;
      max-width: 16rem;
    }

    :host ::ng-deep .matrix table.tpi-data th:last-child,
    :host ::ng-deep .matrix table.tpi-data td:last-child {
      min-width: 7rem;
    }

    :host ::ng-deep .matrix table.tpi-data td:first-child,
    :host ::ng-deep .matrix table.tpi-data td:nth-child(2),
    :host ::ng-deep .matrix table.tpi-data td:last-child {
      z-index: 1;
    }

    :host ::ng-deep .matrix table.tpi-data thead th:first-child,
    :host ::ng-deep .matrix table.tpi-data thead th:nth-child(2),
    :host ::ng-deep .matrix table.tpi-data thead th:last-child {
      z-index: 3;
      background: var(--bg-surface-alt);
    }

    .block {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }

    h2 {
      margin: 0;
      font-size: 1.05rem;
      color: var(--tpi-text);
    }

    .legend {
      display: flex;
      flex-wrap: wrap;
      gap: 0.75rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .legend-group {
      display: flex;
      align-items: center;
      gap: 0.75rem;
    }

    .title-row {
      display: flex;
      align-items: center;
      gap: 0.5rem;
    }

    .toolbar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.75rem 1.5rem;
    }

    .cell-wrap {
      display: inline-flex;
      align-items: center;
      gap: 0.125rem;
    }

    .cell-btn {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 0.25rem;
      min-width: 2.5rem;
      min-height: 2.25rem;
      padding: 0.25rem 0.5rem;
      border: 2px solid transparent;
      border-radius: var(--radius-control);
      background: transparent;
      color: inherit;
      font: inherit;
      cursor: pointer;
    }

    .cell-btn:hover {
      border-color: var(--border-subtle);
    }

    /* A professor who can only read sees the marks, with nothing to open. */
    .cell-btn.read-only {
      cursor: default;
    }

    .cell-btn.read-only:hover {
      border-color: transparent;
    }

    /* The mark the keys will change. */
    .cell-btn.selected {
      border-color: var(--accent-primary);
      background: var(--bg-surface-alt);
      box-shadow: 0 0 0 3px var(--focus-glow, transparent);
    }
  `,
})
export class AttendanceHistoryPageComponent {
  protected readonly store = inject(AttendanceSettingsStore);
  /** Help of the absence alert, which also says that its note reaches the student. */
  protected readonly help = COURSES_HELP_TOPICS;
  private readonly service = inject(AttendanceService);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly toast = inject(ToastService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly cohortId = input<string>();

  private readonly activeCohortId = computed(() => this.cohortId() ?? this.facade.cohort()?.id);
  protected readonly history = this.service.history(() => this.activeCohortId());
  protected readonly canWrite = this.facade.canWriteAttendance;
  protected readonly groups = this.store.groups;

  /** The alert list stays closed until the professor asks for it. */
  protected readonly showFlagged = signal(false);
  protected readonly announcement = signal('');

  /** Every class of the cohort: the table scrolls sideways instead of being filtered. */
  protected readonly classes = computed(() => this.history.value()?.classes ?? []);

  /** Whether the matrix shows the oldest classes, or the latest ones: a button stops there. */
  protected readonly atFirstClasses = signal(true);
  protected readonly atLatestClasses = signal(true);

  /** Box of the matrix that scrolls, and where it was left when the table is drawn again. */
  private scrollBox: HTMLElement | null = null;
  private lastScrollLeft: number | null = null;
  private readonly updateScrollEdges = (): void => {
    const box = this.scrollBox;
    if (!box) return;
    this.lastScrollLeft = box.scrollLeft;
    this.atFirstClasses.set(box.scrollLeft <= 1);
    this.atLatestClasses.set(box.scrollLeft + box.clientWidth >= box.scrollWidth - 1);
  };

  /**
   * Finds the box of the matrix each time the table is drawn. A new one starts on the latest
   * classes, the ones the professor looks at; when the table is only drawn again (the alerts open
   * or close), it keeps the place where the professor left it.
   */
  protected readonly trackScrollBox = afterRenderEffect(() => {
    this.matrixColumns();
    this.matrixRows();
    this.showFlagged();
    const box = this.host.nativeElement.querySelector<HTMLElement>('.matrix .tpi-table-wrap');
    if (box !== this.scrollBox) {
      this.scrollBox?.removeEventListener('scroll', this.updateScrollEdges);
      this.scrollBox = box;
      if (box) {
        box.addEventListener('scroll', this.updateScrollEdges, { passive: true });
        box.scrollLeft = this.lastScrollLeft ?? box.scrollWidth;
      }
    }
    this.updateScrollEdges();
  });

  private readonly releaseScrollBox = inject(DestroyRef).onDestroy(() =>
    this.scrollBox?.removeEventListener('scroll', this.updateScrollEdges),
  );

  /** Moves the matrix one screen of classes back (-1) or forward (1). */
  protected scrollClasses(direction: -1 | 1): void {
    const box = this.scrollBox;
    if (!box) return;
    const rem = parseFloat(getComputedStyle(box.ownerDocument.documentElement).fontSize) || 16;
    const fixed = (MATRIX_FIXED_START_REM + MATRIX_FIXED_END_REM) * rem;
    const step = Math.max(box.clientWidth - fixed, 10 * rem);
    const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
    box.scrollBy({ left: direction * step, behavior: reduceMotion ? 'auto' : 'smooth' });
  }

  /** Cell the keys change, and whether the keyboard belongs to the matrix. */
  private readonly selected = signal<SelectedCell | undefined>(undefined);
  private readonly armed = signal(false);

  /** Saves sent and not answered yet: the history is read again only when none is left. */
  private pendingSaves = 0;

  /**
   * Marks taken by other professors show up without F5: the history is read again in the
   * background, keeping the matrix on screen. Skipped while a save is pending or a cell is being
   * changed, so a read never moves the cell under the professor's keys.
   */
  private readonly keepFresh = pollEvery(() => this.history.reload(), {
    intervalMs: COURSES_POLL_SLOW_MS,
    isBusy: () => this.history.isLoading() || this.pendingSaves > 0 || this.armed(),
  });

  /**
   * Marks the professor just set, shown until the history is read again. A read that lands while
   * other saves are pending keeps the marks the server does not reflect yet.
   */
  private readonly overrides = linkedSignal<
    AttendanceHistory | undefined,
    Record<string, AttendanceMark>
  >({
    source: () => this.history.value(),
    computation: (value, previous) => {
      if (!previous || this.pendingSaves === 0) return {};
      const kept: Record<string, AttendanceMark> = {};
      for (const [key, mark] of Object.entries(previous.value)) {
        const [classId, studentId] = key.split('|');
        const student = value?.students.find(s => s.studentId === studentId);
        const saved = markOfHistoryCell(
          {
            statusId: student?.statusByClass[classId],
            tagIds: student?.tagsByClass?.[classId],
            observation: student?.observationByClass?.[classId],
          },
          this.groups().present?.id,
        );
        if (!sameAttendanceMark(saved, mark)) kept[key] = mark;
      }
      return kept;
    },
  });

  protected readonly statusById = computed(
    () => new Map<string, AttendanceStatus>(this.store.statuses().map(s => [s.id, s])),
  );

  private readonly studentById = computed(
    () =>
      new Map((this.history.value()?.students ?? []).map(student => [student.studentId, student])),
  );

  /** Present, absent and the complementary tags, as the legend shows them. */
  protected readonly legend = computed(() => {
    const { present, absent, tags } = this.groups();
    return [present, absent, ...tags].filter((status): status is AttendanceStatus => !!status);
  });

  protected readonly averageText = computed(() => {
    const average = this.history.value()?.summary.averageAttendancePercent;
    return average === null || average === undefined ? '–' : `${average}%`;
  });

  protected readonly alertColumns = computed<GenericTableColumn[]>(() => [
    {
      key: 'studentNumber',
      header: this.i18n.t('courses.attendance.history.columns.studentNumber'),
      width: STUDENT_NUMBER_COLUMN_WIDTH,
    },
    {
      key: 'name',
      header: this.i18n.t('courses.attendance.history.columns.student'),
      sortable: true,
    },
    {
      key: 'absences',
      header: this.i18n.t('courses.attendance.history.columns.absences'),
      sortable: true,
      width: '6rem',
    },
    {
      key: 'percent',
      header: this.i18n.t('courses.attendance.history.columns.attendance'),
      sortable: true,
      width: '6rem',
    },
    {
      key: 'observation',
      header: this.i18n.t('courses.attendance.history.columns.observation'),
      width: '100%',
    },
  ]);

  protected readonly flaggedRows = computed(() =>
    (this.history.value()?.students ?? [])
      .filter(student => student.flagged)
      .sort((first, second) =>
        this.nameOf(first).localeCompare(this.nameOf(second), 'es', { sensitivity: 'base' }),
      )
      .map(student => ({
        id: student.studentId,
        studentNumber: student.studentNumber ?? '',
        name: this.nameOf(student),
        // Numbers, so the table sorts them as numbers; the cells write them as text.
        absences: student.absences,
        percent: student.attendancePercent ?? -1,
        observation: student.observation ?? '',
      })),
  );

  protected readonly matrixColumns = computed<GenericTableColumn[]>(() => [
    {
      key: 'studentNumber',
      header: this.i18n.t('courses.attendance.history.columns.studentNumber'),
      width: STUDENT_NUMBER_COLUMN_WIDTH,
    },
    {
      key: 'name',
      header: this.i18n.t('courses.attendance.history.columns.student'),
      sortable: true,
    },
    ...this.classes().map(item => ({
      key: this.columnKey(item.id),
      header: this.classHeader(item),
    })),
    {
      key: 'absences',
      header: this.i18n.t('courses.attendance.history.columns.absences'),
      align: 'center' as const,
    },
  ]);

  /** What the professor typed to find a student. */
  protected readonly query = signal('');

  /** Direction the professor sorted the names in; unsorted keeps the order of the roster. */
  private readonly sortDirection = signal<'asc' | 'desc' | undefined>('asc');

  /** The students the table shows: the ones that match the search, in the order chosen. */
  protected readonly visibleStudents = computed(() => {
    const needle = plainText(this.query());
    const matching = (this.history.value()?.students ?? []).filter(
      student => !needle || plainText(this.nameOf(student)).includes(needle),
    );
    const direction = this.sortDirection();
    if (!direction) return matching;
    const sign = direction === 'asc' ? 1 : -1;
    return [...matching].sort(
      (first, second) =>
        this.nameOf(first).localeCompare(this.nameOf(second), 'es', { sensitivity: 'base' }) * sign,
    );
  });

  protected readonly matrixRows = computed(() =>
    this.visibleStudents().map(student => {
      const row: Record<string, string | number | boolean | null> = {
        id: student.studentId,
        studentNumber: student.studentNumber ?? '',
        name: this.nameOf(student),
        absences: this.formatNumber(student.absences),
      };
      for (const item of this.classes()) {
        // The cell is drawn from the mark; this text only makes the row change when the mark does.
        const mark = this.markAt(student.studentId, item.id);
        row[this.columnKey(item.id)] =
          `${mark.present ? 1 : 0}|${mark.tagIds.join(',')}|${mark.observation}`;
      }
      return row;
    }),
  );

  /**
   * Saves the general note about the absences of a student and reads the history again. Like a
   * mark of the matrix, a one-off action: a failure is a toast.
   */
  protected saveStudentObservation(studentId: unknown, observation: string): void {
    const cohortId = this.activeCohortId();
    if (!cohortId) return;
    this.service.saveStudentObservation(cohortId, String(studentId), observation).subscribe({
      next: () => {
        this.toast.success(this.i18n.t('courses.attendance.history.alerts.noteSaved'));
        this.history.reload();
      },
      error: (error: unknown) => this.showError(error),
    });
  }

  /** The percentage of a row of the alerts table; a student with no counted classes has none. */
  protected percentText(value: unknown): string {
    return typeof value === 'number' && value >= 0 ? `${value}%` : '–';
  }

  protected onSort(direction: 'asc' | 'desc'): void {
    this.sortDirection.set(direction);
  }

  protected columnKey(classId: string): string {
    return `${CLASS_COLUMN_PREFIX}${classId}`;
  }

  protected isSelected(studentId: unknown, classId: string): boolean {
    const cell = this.selected();
    return this.armed() && cell?.studentId === studentId && cell?.classId === classId;
  }

  /** The mark of a student in a class: what the professor just set, else what the server has. */
  protected markAt(studentId: unknown, classId: string): AttendanceMark {
    const id = String(studentId);
    const override = this.overrides()[this.cellKey(id, classId)];
    if (override) return override;
    const student = this.studentById().get(id);
    return markOfHistoryCell(
      {
        statusId: student?.statusByClass[classId],
        tagIds: student?.tagsByClass?.[classId],
        observation: student?.observationByClass?.[classId],
      },
      this.groups().present?.id,
    );
  }

  /** What a cell shows: present or absent first, then its tags. */
  protected chipsOf(studentId: unknown, classId: string): AttendanceStatus[] {
    const mark = this.markAt(studentId, classId);
    const base = mark.present ? this.groups().present : this.groups().absent;
    const tags = mark.tagIds.map(id => this.statusById().get(id));
    return [base, ...tags].filter((status): status is AttendanceStatus => !!status);
  }

  protected cellLabel(studentName: unknown, item: AttendanceClass, studentId: unknown): string {
    const mark = this.markAt(studentId, item.id);
    const label = this.i18n.t('courses.attendance.history.matrix.cellAria', {
      student: String(studentName),
      date: this.classHeader(item),
      status: this.describe(mark),
    });
    return mark.observation
      ? `${label}. ${this.i18n.t('courses.attendance.history.matrix.hasObservation')}`
      : label;
  }

  /** The clicked cell is the one the keys change while its window is closed. */
  protected selectCell(studentId: unknown, classId: string): void {
    this.armed.set(this.canWrite());
    this.selected.set({ studentId: String(studentId), classId });
    this.afterSelectionChange();
  }

  /** The professor changed the mark of a cell in its window. */
  protected changeMarkAt(studentId: unknown, classId: string, mark: AttendanceMark): void {
    this.changeMark({ studentId: String(studentId), classId }, mark);
  }

  /** The professor saved the note of a cell in its window. */
  protected saveObservation(studentId: unknown, classId: string, observation: string): void {
    const cell = { studentId: String(studentId), classId };
    this.changeMark(cell, { ...this.markAt(cell.studentId, classId), observation });
  }

  /** Name of the window that holds the note of one cell. */
  protected observationLabel(studentName: unknown, item: AttendanceClass): string {
    return this.i18n.t('courses.attendance.history.matrix.observationOf', {
      student: String(studentName),
      date: this.classHeader(item),
    });
  }

  /** Whether the cell is the one the professor picked, even when the keys are not armed. */
  protected isChosen(studentId: unknown, classId: string): boolean {
    const cell = this.selected();
    return cell?.studentId === studentId && cell?.classId === classId;
  }

  protected onDocumentClick(event: MouseEvent): void {
    const target = event.target as Element | null;
    // The window of a cell lives in the overlay of the page, outside this element.
    if (target?.closest?.('.cdk-overlay-container')) return;
    if (!this.host.nativeElement.contains(target)) this.armed.set(false);
  }

  /** Tabbing away from the page content hands the keyboard back to the next control. */
  protected onFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Element | null;
    // The window of a cell takes the focus from the overlay of the page: the keys stay with the cell.
    if (next?.closest?.('.cdk-overlay-container')) return;
    if (next && !this.host.nativeElement.contains(next)) this.armed.set(false);
  }

  protected onKeydown(event: KeyboardEvent): void {
    const cell = this.selected();
    if (!cell || !this.armed() || !this.canWrite() || event.defaultPrevented) return;
    if (event.key === 'Escape') {
      this.armed.set(false);
      return;
    }
    if (this.keepsOwnKeys(event)) return;

    const settings = this.store.settings();
    const nextKey = settings?.nextStudentKey ?? DEFAULT_NEXT_STUDENT_KEY;
    const horizontal = event.key === 'ArrowLeft' ? -1 : event.key === 'ArrowRight' ? 1 : 0;
    if (horizontal !== 0 && !event.ctrlKey && !event.metaKey && !event.altKey) {
      event.preventDefault();
      this.moveClass(cell, horizontal);
      return;
    }

    const { present, absent, tags } = this.groups();
    const keyStatuses = [present, absent, ...tags].filter(
      (status): status is AttendanceStatus => !!status,
    );
    const action = resolveManualKey(event, keyStatuses, nextKey);
    if (action.type === 'ignore' || action.type === 'clear') return;
    event.preventDefault();
    if (action.type === 'mark') this.applyStatusKey(cell, action.statusId);
    else this.moveStudent(cell, action.type === 'next' ? 1 : -1);
  }

  /** The letter of present or absent marks the cell and moves down; a tag letter toggles it. */
  private applyStatusKey(cell: SelectedCell, statusId: string): void {
    const { present, absent } = this.groups();
    const current = this.markAt(cell.studentId, cell.classId);
    if (statusId === present?.id || statusId === absent?.id) {
      this.changeMark(cell, { ...current, present: statusId === present?.id });
      this.moveStudent(cell, 1);
      return;
    }
    this.changeMark(
      cell,
      toggleAttendanceTag(current, statusId, !current.tagIds.includes(statusId)),
    );
  }

  private changeMark(cell: SelectedCell, mark: AttendanceMark): void {
    const { present, absent } = this.groups();
    if (!present || !absent || !this.canWrite()) return;
    if (sameAttendanceMark(this.markAt(cell.studentId, cell.classId), mark)) return;

    const key = this.cellKey(cell.studentId, cell.classId);
    this.overrides.update(all => ({ ...all, [key]: mark }));
    const student = this.studentById().get(cell.studentId);
    this.announcement.set(`${student ? this.nameOf(student) : ''}: ${this.describe(mark)}`);
    this.save(cell, mark, mark.present ? present.id : absent.id);
  }

  private save(cell: SelectedCell, mark: AttendanceMark, statusId: string): void {
    const key = this.cellKey(cell.studentId, cell.classId);
    this.pendingSaves++;
    this.service
      .saveRecords(cell.classId, [
        {
          studentId: cell.studentId,
          statusId,
          tagIds: mark.tagIds,
          observation: mark.observation.trim() || null,
        },
      ])
      .subscribe({
        next: () => {
          this.pendingSaves--;
          this.toast.success(this.i18n.t('courses.attendance.history.matrix.saved'));
          if (this.pendingSaves === 0) this.history.reload();
        },
        error: (error: unknown) => {
          this.pendingSaves--;
          this.overrides.update(all => {
            const { [key]: _undone, ...rest } = all;
            return rest;
          });
          this.showError(error);
        },
      });
  }

  private moveStudent(cell: SelectedCell, step: 1 | -1): void {
    const students = this.visibleStudents();
    const index = students.findIndex(student => student.studentId === cell.studentId);
    const target = students[index + step];
    if (!target) return;
    this.selected.set({ studentId: target.studentId, classId: cell.classId });
    this.afterSelectionChange();
  }

  private moveClass(cell: SelectedCell, step: 1 | -1): void {
    const classes = this.classes();
    const index = classes.findIndex(item => item.id === cell.classId);
    const target = classes[index + step];
    if (!target) return;
    this.selected.set({ studentId: cell.studentId, classId: target.id });
    this.afterSelectionChange();
  }

  /** Keeps the selected cell in view and, if a cell had the focus, moves the focus along. */
  private afterSelectionChange(): void {
    afterNextRender(
      () => {
        const root = this.host.nativeElement;
        const mark = root.querySelector<HTMLElement>('.cell-btn.selected');
        if (!mark) return;
        // The focus lives on the button of the cell window, around the marks.
        const selected = mark.closest<HTMLElement>('button') ?? mark;
        const active = root.ownerDocument.activeElement;
        if (active?.querySelector('.cell-btn') && active !== selected) {
          selected.focus({ preventScroll: true });
        }
        selected.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
      },
      { injector: this.injector },
    );
  }

  private keepsOwnKeys(event: KeyboardEvent): boolean {
    const target = event.target;
    if (!(target instanceof HTMLElement)) return false;
    if (target.isContentEditable || ['INPUT', 'SELECT', 'TEXTAREA'].includes(target.tagName)) {
      return true;
    }
    const activates = event.key === 'Enter' || event.key === ' ';
    return activates && target.tagName === 'BUTTON' && !target.classList.contains('cell-btn');
  }

  /** Words that tell how a mark reads: present or absent, plus its tags. */
  private describe(mark: AttendanceMark): string {
    const { present, absent } = this.groups();
    const base = mark.present
      ? (present?.name ?? this.i18n.t('courses.attendance.manual.present'))
      : (absent?.name ?? this.i18n.t('courses.attendance.manual.absent'));
    const tags = mark.tagIds
      .map(id => this.statusById().get(id)?.name)
      .filter((name): name is string => !!name);
    return tags.length > 0 ? `${base}, ${tags.join(', ')}` : base;
  }

  private cellKey(studentId: string, classId: string): string {
    return `${classId}|${studentId}`;
  }

  private classHeader(item: AttendanceClass): string {
    const date = this.regionalFormat.date(item.classDate, 'UTC');
    return item.label ? `${date} · ${item.label}` : date;
  }

  private nameOf(student: AttendanceHistoryStudent): string {
    return attendanceStudentName(student) || this.i18n.t('courses.attendance.manual.noName');
  }

  protected formatNumber(value: number): string {
    return this.regionalFormat.number(value, '1.0-2');
  }

  /**
   * A one-off action that failed: one toast with the attendance text of its code. The request
   * skips the global toast, which would stay silent on a validation or access error.
   */
  private showError(error: unknown): void {
    this.toast.error(attendanceErrorMessage(error, this.i18n));
  }
}

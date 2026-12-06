import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericCheckbox,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  AttendanceMark,
  EMPTY_ATTENDANCE_MARK,
  toggleAttendanceTag,
} from '../../../data-access/attendance/attendance-marks';
import { resolveManualKey } from '../../../data-access/attendance/attendance-keyboard';
import {
  AttendanceAlert,
  AttendanceAlertLevel,
  AttendanceEntryMode,
  AttendanceRosterStudent,
  AttendanceStatus,
  attendanceStudentName,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceInlineNoteComponent } from '../attendance-inline-note/attendance-inline-note.component';
import { AttendanceStatusChipComponent } from '../attendance-status-chip/attendance-status-chip.component';

/** A mark changed in the draft: the whole mark the student has from now on. */
export interface AttendanceMarkChange {
  studentId: string;
  mark: AttendanceMark;
}

/**
 * Widths in rem of the columns. The note column has none: it takes the space left over, which
 * shrinks as tag columns are added. It never gets less than 30% of the table: once it reaches
 * that, the tag columns are the ones that get narrower (see `tagColumnWidth`), so the table
 * never scrolls sideways. The mark width is the one of the present box and of the one of the
 * letter, so changing mode moves nothing.
 */
const STUDENT_COLUMN_REM = 16;
const STUDENT_NUMBER_COLUMN_REM = 8;
const MARK_COLUMN_REM = 7;
const TAG_COLUMN_REM = 8;
const TAG_COLUMN_MIN_REM = 3;
/** Share of the table that the note column leaves to all the other columns together. */
const OTHER_COLUMNS_SHARE = 70;
const ALERTS_COLUMN_REM = 12;

/** Key of the table column that holds the checkbox of the present mark. */
const PRESENT_COLUMN = 'present';

/** Key of the table column that holds the checkbox of the absent mark. */
const ABSENT_COLUMN = 'absent';

/** Prefix of the table column that holds the checkbox of one complementary tag. */
const TAG_COLUMN_PREFIX = 'tag-';

/**
 * Roster of one class where the professor marks each student as present or absent, with the
 * keyboard (`KEYS`) or with checkboxes (`CHECKS`). The "Presente" and "Ausente" boxes go together:
 * exactly one of them is checked, absent until the professor marks the student, and checking one
 * unchecks the other. The complementary tags (late, left early...) are extra boxes that add to
 * either of the two, and each student has a note column. The table keeps only the selected row; the
 * marks themselves are a draft that the page owns.
 *
 * In keyboard mode the professor clicks the state of a student, which is framed to show it was
 * selected, and from there the keys change it. The present and absent letters mark the student and
 * move down the list; the letter of a tag toggles it and stays on the student. The keys only work
 * while the list is armed (the professor clicked inside it); a click anywhere else, or Escape,
 * releases the keyboard so letters typed elsewhere in the page are never taken.
 */
@Component({
  selector: 'app-attendance-manual-table',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButtonStyle,
    GenericCheckbox,
    GenericTable,
    GenericTableCell,
    AttendanceInlineNoteComponent,
    AttendanceStatusChipComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(document:keydown)': 'onKeydown($event)',
    '(document:click)': 'onDocumentClick($event)',
  },
  template: `
    <div
      class="focus-zone"
      [class.keys]="isKeysMode()"
      [attr.tabindex]="isKeysMode() && !readOnly() ? 0 : null"
      [attr.role]="isKeysMode() ? 'group' : null"
      [attr.aria-label]="isKeysMode() ? ('courses.attendance.manual.tableAria' | t) : null"
      (focusin)="armed.set(true)"
      (focusout)="onFocusOut($event)"
    >
      <generic-table
        [columns]="columns()"
        [rows]="rows()"
        [caption]="'courses.attendance.manual.tableAria' | t"
        [searchable]="false"
        [pageSize]="pageSize()"
        (sortChange)="onSort($event.direction)"
        [emptyMessage]="'courses.attendance.manual.empty' | t"
        (rowClick)="onRowClick($event)"
      >
        <ng-template genericTableCell="name" let-row>
          <span class="student">
            <span
              class="cell name"
              [class.selected]="isSelected(row['id'])"
              [attr.aria-current]="isSelected(row['id']) ? 'true' : null"
            >
              {{ row['name'] }}
            </span>
          </span>
        </ng-template>
        <ng-template genericTableCell="status" let-row>
          <button
            genericButton
            variant="quiet"
            type="button"
            class="status-btn"
            [class.selected]="isSelected(row['id'])"
            [disabled]="readOnly()"
            [attr.aria-pressed]="isSelected(row['id'])"
            [attr.aria-label]="statusLabel(row)"
            (click)="selectStudent(row['id'])"
          >
            @if (baseStatusOf(row['id']); as base) {
              <app-attendance-status-chip [letter]="base.letter" [color]="base.color" />
            }
            @for (tag of tagsOf(row['id']); track tag.id) {
              <app-attendance-status-chip [letter]="tag.letter" [color]="tag.color" />
            }
          </button>
        </ng-template>
        <ng-template genericTableCell="present" let-row>
          <span class="cell" role="group" [attr.aria-label]="row['name']">
            <generic-checkbox
              [label]="presentName()"
              [disabled]="readOnly() || !present()"
              [checked]="markOf(row['id']).present"
              (checkedChange)="onPresent(row['id'], $event)"
            />
          </span>
        </ng-template>
        <ng-template genericTableCell="absent" let-row>
          <span class="cell" role="group" [attr.aria-label]="row['name']">
            <generic-checkbox
              [label]="absentName()"
              [disabled]="readOnly() || !absent()"
              [checked]="!markOf(row['id']).present"
              (checkedChange)="onPresent(row['id'], !$event)"
            />
          </span>
        </ng-template>
        @for (tag of tags(); track tag.id) {
          <ng-template [genericTableCell]="tagColumnKey(tag.id)" let-row>
            <span class="cell" role="group" [attr.aria-label]="row['name']">
              <generic-checkbox
                [label]="tag.name"
                [disabled]="readOnly()"
                [checked]="markOf(row['id']).tagIds.includes(tag.id)"
                (checkedChange)="onTag(row['id'], tag.id, $event)"
              />
            </span>
          </ng-template>
        }
        <ng-template genericTableCell="observation" let-row>
          <app-attendance-inline-note
            [value]="markOf(row['id']).observation"
            [label]="'courses.attendance.manual.observationOf' | t: { student: row['name'] }"
            [editable]="!readOnly()"
            (saved)="onObservation(row['id'], $event)"
          />
        </ng-template>
        <ng-template genericTableCell="alerts" let-row>
          <span class="alerts">
            @for (alert of alertsOf(row['id']); track alert.id) {
              <generic-badge [tone]="levelTone(alert.level)" size="sm">
                {{ 'courses.attendance.qr.alerts.levels.' + alert.level | t }} ·
                {{ 'courses.attendance.qr.alerts.types.' + alert.type | t }}
              </generic-badge>
            } @empty {
              <span class="muted">–</span>
            }
          </span>
        </ng-template>
      </generic-table>
    </div>
    <p class="sr-only" aria-live="polite" role="status">{{ announcement() }}</p>
  `,
  styles: `
    :host {
      display: block;
    }

    .focus-zone {
      border-radius: var(--radius-card);
    }

    .focus-zone.keys:focus-visible {
      outline: 2px solid var(--accent-primary);
      outline-offset: 2px;
    }

    /*
     * TODO(ui-kit#165): drop these ::ng-deep rules once GenericTable supports a scrollable body,
     * sticky header and sticky columns natively.
     * The table scrolls inside its box, with the header row and the student column left in place.
     */
    :host ::ng-deep .tpi-table-wrap {
      max-height: 32rem;
      overflow: auto;
      container-type: inline-size;
    }

    :host ::ng-deep table.tpi-data thead th {
      position: sticky;
      top: 0;
      z-index: 2;
      white-space: normal;
      overflow-wrap: anywhere;
    }

    /* The student number and the name stay in place, side by side, when the table scrolls. */
    :host ::ng-deep table.tpi-data th:first-child,
    :host ::ng-deep table.tpi-data td:first-child,
    :host ::ng-deep table.tpi-data th:nth-child(2),
    :host ::ng-deep table.tpi-data td:nth-child(2) {
      position: sticky;
      overflow-wrap: anywhere;
      background: var(--tpi-surface);
    }

    :host ::ng-deep table.tpi-data th:first-child,
    :host ::ng-deep table.tpi-data td:first-child {
      left: 0;
      min-width: 8rem;
      max-width: 8rem;
    }

    :host ::ng-deep table.tpi-data th:nth-child(2),
    :host ::ng-deep table.tpi-data td:nth-child(2) {
      left: 8rem;
      min-width: 16rem;
      max-width: 16rem;
    }

    :host ::ng-deep table.tpi-data td:first-child,
    :host ::ng-deep table.tpi-data td:nth-child(2) {
      z-index: 1;
    }

    /* The note column is the only one without a width, so it gets what the others leave. */
    :host ::ng-deep table.tpi-data {
      table-layout: fixed;
      width: 100%;
    }

    /* A checkbox cell shows only the box; its label stays for screen readers. */
    :host ::ng-deep .tpi-check-text {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }

    :host ::ng-deep table.tpi-data thead th:first-child,
    :host ::ng-deep table.tpi-data thead th:nth-child(2) {
      z-index: 3;
      background: var(--bg-surface-alt);
    }

    .cell {
      display: inline-flex;
      align-items: center;
      min-height: 1.75rem;
      padding-inline: 0.125rem;
      border-radius: var(--radius-control);
    }

    .cell.selected {
      background: var(--bg-surface-alt);
      box-shadow: inset 0 0 0 2px var(--accent-primary);
      font-weight: 600;
    }

    .student {
      display: inline-flex;
      align-items: center;
      gap: 0.5rem;
    }

    .name {
      min-width: 0;
    }

    .status-btn {
      display: inline-flex;
      align-items: center;
      gap: 0.25rem;
      min-height: 2.25rem;
      padding: 0.25rem 0.5rem;
      border: 2px solid transparent;
      border-radius: var(--radius-control);
      background: transparent;
      color: inherit;
      font: inherit;
      cursor: pointer;
    }

    .status-btn:hover:not(:disabled) {
      border-color: var(--border-subtle);
    }

    .status-btn:disabled {
      cursor: default;
    }

    /* The state the keys will change: a clear frame and a soft background. */
    .status-btn.selected {
      border-color: var(--accent-primary);
      background: var(--bg-surface-alt);
      box-shadow: 0 0 0 3px var(--focus-glow, transparent);
    }

    .status-btn:focus-visible {
      outline: 2px solid var(--accent-primary);
      outline-offset: 2px;
    }

    .alerts {
      display: flex;
      flex-wrap: wrap;
      justify-content: center;
      gap: 0.35rem;
    }

    .muted {
      color: var(--tpi-text-secondary);
    }

    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      margin: -1px;
      padding: 0;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
      border: 0;
    }
  `,
})
export class AttendanceManualTableComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Students of the attendance roster. */
  readonly students = input.required<AttendanceRosterStudent[]>();
  /** The present status. */
  readonly present = input<AttendanceStatus | undefined>(undefined);
  /** The absent status. */
  readonly absent = input<AttendanceStatus | undefined>(undefined);
  /** Complementary statuses offered to add to a mark (the active ones). */
  readonly tags = input<AttendanceStatus[]>([]);
  readonly entryMode = input<AttendanceEntryMode>('CHECKS');
  /** Key that moves to the next student without marking. */
  readonly nextStudentKey = input<string>('ArrowDown');
  /** Draft marks per student id; a student without entry is absent. */
  readonly marks = input<Record<string, AttendanceMark>>({});
  /** Blocks every change (read-only professors, archived cohorts). */
  readonly readOnly = input<boolean>(false);
  /** Unresolved alerts per student id; when set, the table gets an alerts column. */
  readonly alertsByStudent = input<Record<string, AttendanceAlert[]> | undefined>(undefined);

  readonly markChange = output<AttendanceMarkChange>();

  protected readonly isKeysMode = computed(() => this.entryMode() === 'KEYS');
  /** Whether the keyboard belongs to the list: set by clicking or focusing inside it. */
  protected readonly armed = signal(false);
  private readonly selectedIndex = signal(0);
  protected readonly announcement = signal('');

  /** Direction the professor sorted the names in; unsorted keeps the order of the roster. */
  private readonly sortDirection = signal<'asc' | 'desc' | undefined>('asc');

  /** The students in the order the table shows them, so the keys move down the list the eye sees. */
  protected readonly ordered = computed(() => {
    const direction = this.sortDirection();
    if (!direction) return this.students();
    const sign = direction === 'asc' ? 1 : -1;
    return [...this.students()].sort(
      (first, second) =>
        this.nameOf(first).localeCompare(this.nameOf(second), 'es', { sensitivity: 'base' }) * sign,
    );
  });

  protected readonly pageSize = computed(() => Math.max(this.ordered().length, 1));
  protected readonly presentName = computed(
    () => this.present()?.name ?? this.i18n.t('courses.attendance.manual.present'),
  );
  protected readonly absentName = computed(
    () => this.absent()?.name ?? this.i18n.t('courses.attendance.manual.absent'),
  );

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    const student: GenericTableColumn = {
      key: 'name',
      header: this.i18n.t('courses.attendance.manual.columns.student'),
      sortable: true,
      width: `${STUDENT_COLUMN_REM}rem`,
    };
    const studentNumber: GenericTableColumn = {
      key: 'studentNumber',
      header: this.i18n.t('courses.attendance.manual.columns.studentNumber'),
      width: `${STUDENT_NUMBER_COLUMN_REM}rem`,
    };
    const marks: GenericTableColumn[] = this.isKeysMode()
      ? [
          {
            key: 'status',
            header: this.i18n.t('courses.attendance.manual.columns.status'),
            width: `${MARK_COLUMN_REM}rem`,
          },
        ]
      : [
          {
            key: PRESENT_COLUMN,
            header: this.presentName(),
            align: 'center' as const,
            width: `${MARK_COLUMN_REM}rem`,
          },
          {
            key: ABSENT_COLUMN,
            header: this.absentName(),
            align: 'center' as const,
            width: `${MARK_COLUMN_REM}rem`,
          },
          ...this.tags().map(tag => ({
            key: this.tagColumnKey(tag.id),
            header: tag.name,
            align: 'center' as const,
            width: this.tagColumnWidth(),
          })),
        ];
    const observation: GenericTableColumn = {
      key: 'observation',
      header: this.i18n.t('courses.attendance.manual.columns.observation'),
    };
    const alerts: GenericTableColumn[] = this.alertsByStudent()
      ? [
          {
            key: 'alerts',
            header: this.i18n.t('courses.attendance.manual.columns.alerts'),
            align: 'center' as const,
            width: `${ALERTS_COLUMN_REM}rem`,
          },
        ]
      : [];
    return [studentNumber, student, ...marks, observation, ...alerts];
  });

  /**
   * Width of a tag column: 8rem, or the share of the 70% of the table left by the columns of fixed
   * width when the tags no longer fit with that much. `cqw` is relative to the box of the table.
   */
  private readonly tagColumnWidth = computed(() => {
    const alerts = this.alertsByStudent() ? ALERTS_COLUMN_REM : 0;
    // Present and absent: two mark columns.
    const fixed = STUDENT_COLUMN_REM + STUDENT_NUMBER_COLUMN_REM + 2 * MARK_COLUMN_REM + alerts;
    const share = `calc((${OTHER_COLUMNS_SHARE}cqw - ${fixed}rem) / ${Math.max(this.tags().length, 1)})`;
    return `max(${TAG_COLUMN_MIN_REM}rem, min(${TAG_COLUMN_REM}rem, ${share}))`;
  });

  protected readonly rows = computed(() =>
    this.ordered().map(student => ({
      id: student.studentId,
      name: this.nameOf(student),
      studentNumber: student.studentNumber ?? '',
    })),
  );

  private readonly tagById = computed(() => new Map(this.tags().map(tag => [tag.id, tag])));

  /** Statuses whose letter marks or toggles in keyboard mode. */
  private readonly keyStatuses = computed(() =>
    [this.present(), this.absent(), ...this.tags()].filter(
      (status): status is AttendanceStatus => !!status,
    ),
  );

  constructor() {
    // Keep the selection inside the list when the roster shrinks, and in view when it moves.
    effect(() => {
      const last = this.ordered().length - 1;
      if (this.selectedIndex() > last) this.selectedIndex.set(Math.max(last, 0));
    });
    effect(() => {
      this.selectedIndex();
      afterNextRender(() => this.showSelection(), { injector: this.injector });
    });
  }

  protected onSort(direction: 'asc' | 'desc'): void {
    this.sortDirection.set(direction);
  }

  protected tagColumnKey(tagId: string): string {
    return `${TAG_COLUMN_PREFIX}${tagId}`;
  }

  protected markOf(studentId: string | number | boolean | null): AttendanceMark {
    return this.marks()[String(studentId)] ?? EMPTY_ATTENDANCE_MARK;
  }

  protected isSelected(studentId: string | number | boolean | null): boolean {
    return (
      this.isKeysMode() &&
      this.armed() &&
      this.ordered()[this.selectedIndex()]?.studentId === studentId
    );
  }

  /** The present or absent status that tells how the student is marked. */
  protected baseStatusOf(
    studentId: string | number | boolean | null,
  ): AttendanceStatus | undefined {
    return this.markOf(studentId).present ? this.present() : this.absent();
  }

  protected tagsOf(studentId: string | number | boolean | null): AttendanceStatus[] {
    return this.markOf(studentId)
      .tagIds.map(id => this.tagById().get(id))
      .filter((tag): tag is AttendanceStatus => !!tag);
  }

  protected statusLabel(row: Record<string, string | number | boolean | null>): string {
    return `${row['name']}: ${this.describe(this.markOf(row['id']))}`;
  }

  protected alertsOf(studentId: string | number | boolean | null): AttendanceAlert[] {
    return this.alertsByStudent()?.[String(studentId)] ?? [];
  }

  protected levelTone(level: AttendanceAlertLevel): 'danger' | 'gold' | 'neutral' {
    return level === 'HIGH' ? 'danger' : level === 'MEDIUM' ? 'gold' : 'neutral';
  }

  /** The professor saved the note of a student. */
  protected onObservation(studentId: string | number | boolean | null, text: string): void {
    if (this.readOnly()) return;
    const id = String(studentId);
    this.markChange.emit({ studentId: id, mark: { ...this.markOf(id), observation: text } });
  }

  protected onRowClick(row: Record<string, string | number | boolean | null>): void {
    this.selectStudent(row['id']);
  }

  /** Makes a student the one the keys change. */
  protected selectStudent(studentId: string | number | boolean | null): void {
    if (!this.isKeysMode()) return;
    const position = this.ordered().findIndex(student => student.studentId === studentId);
    if (position >= 0) {
      this.armed.set(true);
      this.selectedIndex.set(position);
      this.announceSelected();
    }
  }

  /** Present and absent are one choice: checking either box, or unchecking it, sets the other. */
  protected onPresent(studentId: string | number | boolean | null, checked: boolean): void {
    if (this.readOnly()) return;
    const id = String(studentId);
    this.markChange.emit({ studentId: id, mark: { ...this.markOf(id), present: checked } });
  }

  protected onTag(
    studentId: string | number | boolean | null,
    tagId: string,
    checked: boolean,
  ): void {
    if (this.readOnly()) return;
    const id = String(studentId);
    this.markChange.emit({
      studentId: id,
      mark: toggleAttendanceTag(this.markOf(id), tagId, checked),
    });
  }

  protected onDocumentClick(event: MouseEvent): void {
    if (!this.host.nativeElement.contains(event.target as Node | null)) this.armed.set(false);
  }

  /** Tabbing away to another control hands the keyboard back to it. */
  protected onFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (next && !this.host.nativeElement.contains(next)) this.armed.set(false);
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (!this.isKeysMode() || this.readOnly() || this.ordered().length === 0) return;
    if (!this.armed() || event.defaultPrevented) return;
    if (event.key === 'Escape') {
      this.armed.set(false);
      return;
    }
    // Typing in a field, or pressing a button, keeps its own meaning.
    if (this.keepsOwnKeys(event)) return;

    const action = resolveManualKey(event, this.keyStatuses(), this.nextStudentKey());
    if (action.type === 'ignore') return;
    event.preventDefault();

    switch (action.type) {
      case 'mark':
        this.applyStatusKey(action.statusId);
        break;
      case 'clear':
        this.clear();
        break;
      case 'next':
        this.move(1);
        break;
      case 'previous':
        this.move(-1);
        break;
    }
  }

  /** The letter of present or absent marks the student and moves on; a tag letter toggles it. */
  private applyStatusKey(statusId: string): void {
    const student = this.ordered()[this.selectedIndex()];
    if (!student) return;
    const current = this.markOf(student.studentId);

    if (statusId === this.present()?.id || statusId === this.absent()?.id) {
      const mark = { ...current, present: statusId === this.present()?.id };
      this.markChange.emit({ studentId: student.studentId, mark });
      const text = `${this.nameOf(student)}: ${this.describe(mark)}`;
      if (this.selectedIndex() < this.ordered().length - 1) {
        this.selectedIndex.update(index => index + 1);
        this.announcement.set(text);
      } else {
        this.announcement.set(`${text}. ${this.i18n.t('courses.attendance.manual.endOfList')}`);
      }
      return;
    }

    const on = !current.tagIds.includes(statusId);
    const mark = toggleAttendanceTag(current, statusId, on);
    this.markChange.emit({ studentId: student.studentId, mark });
    this.announcement.set(`${this.nameOf(student)}: ${this.describe(mark)}`);
  }

  /** Back to absent and without tags; the note stays. */
  private clear(): void {
    const student = this.ordered()[this.selectedIndex()];
    if (!student) return;
    const mark = { ...this.markOf(student.studentId), present: false, tagIds: [] };
    this.markChange.emit({ studentId: student.studentId, mark });
    this.announcement.set(`${this.nameOf(student)}: ${this.describe(mark)}`);
  }

  private move(step: 1 | -1): void {
    const target = this.selectedIndex() + step;
    if (target < 0) return;
    if (target >= this.ordered().length) {
      this.announcement.set(this.i18n.t('courses.attendance.manual.endOfList'));
      return;
    }
    this.selectedIndex.set(target);
    this.announceSelected();
  }

  private announceSelected(): void {
    const student = this.ordered()[this.selectedIndex()];
    if (!student) return;
    this.announcement.set(
      `${this.nameOf(student)}: ${this.describe(this.markOf(student.studentId))}`,
    );
  }

  /** Words that tell how a mark reads: present or absent, plus its tags. */
  private describe(mark: AttendanceMark): string {
    const base = mark.present
      ? (this.present()?.name ?? this.i18n.t('courses.attendance.manual.present'))
      : (this.absent()?.name ?? this.i18n.t('courses.attendance.manual.absent'));
    const tags = mark.tagIds
      .map(id => this.tagById().get(id)?.name)
      .filter((name): name is string => !!name);
    return tags.length > 0 ? `${base}, ${tags.join(', ')}` : base;
  }

  private nameOf(student: AttendanceRosterStudent): string {
    return attendanceStudentName(student) || this.i18n.t('courses.attendance.manual.noName');
  }

  private keepsOwnKeys(event: KeyboardEvent): boolean {
    const target = event.target;
    if (!(target instanceof HTMLElement)) return false;
    if (target.isContentEditable || ['INPUT', 'SELECT', 'TEXTAREA'].includes(target.tagName)) {
      return true;
    }
    const activates = event.key === 'Enter' || event.key === ' ';
    return activates && target.tagName === 'BUTTON' && !this.isStatusButton(target);
  }

  private isStatusButton(target: EventTarget | null): boolean {
    return target instanceof HTMLElement && target.classList.contains('status-btn');
  }

  /** Brings the selected state into view and, when a state button had the focus, moves it along. */
  private showSelection(): void {
    const root = this.host.nativeElement;
    const selected = root.querySelector<HTMLElement>('.status-btn.selected');
    const target = selected ?? root.querySelector<HTMLElement>('.cell.name.selected');
    if (!target) return;
    const active = root.ownerDocument.activeElement;
    if (selected && this.isStatusButton(active) && active !== selected) {
      selected.focus({ preventScroll: true });
    }
    target.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
  }
}

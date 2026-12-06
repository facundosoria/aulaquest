import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { LeaveConfirmable } from '../../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';
import { attendanceErrorMessage } from '../../../data-access/attendance/attendance-errors';
import {
  AttendanceMark,
  EMPTY_ATTENDANCE_MARK,
  markOfRosterStudent,
  sameAttendanceMark,
} from '../../../data-access/attendance/attendance-marks';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import {
  AttendanceClassDetail,
  AttendanceEntryMode,
  AttendanceRecordInput,
  AttendanceStatus,
  DEFAULT_NEXT_STUDENT_KEY,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import {
  AttendanceManualTableComponent,
  AttendanceMarkChange,
} from '../../../ui/attendance/attendance-manual-table/attendance-manual-table.component';
import { AttendanceHelpComponent } from '../../../ui/attendance/attendance-help/attendance-help.component';
import { AttendanceStatusChipComponent } from '../../../ui/attendance/attendance-status-chip/attendance-status-chip.component';

/** Marks of a class as the backend has them: a student nobody saved is absent. */
function savedMarks(
  detail: AttendanceClassDetail | undefined,
  presentId: string | undefined,
): Record<string, AttendanceMark> {
  const marks: Record<string, AttendanceMark> = {};
  for (const student of detail?.students ?? []) {
    marks[student.studentId] = markOfRosterStudent(student, presentId);
  }
  return marks;
}

/** Today as `YYYY-MM-DD` in the local calendar of the browser. */
function todayIso(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(
    now.getDate(),
  ).padStart(2, '0')}`;
}

/**
 * Manual attendance of one class. The marks are a local draft until the professor saves them in
 * one request.
 */
@Component({
  selector: 'app-attendance-manual-page',
  standalone: true,
  imports: [
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericSegmented,
    GenericSkeleton,
    AttendanceHelpComponent,
    AttendanceManualTableComponent,
    AttendanceStatusChipComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @let loadingDetail = classId() && detail.isLoading() && !detail.value();
    <p class="tpi-sr-only" role="status">
      {{ loadingDetail ? ('courses.attendance.loading' | t) : '' }}
    </p>
    @if (!classId()) {
      <generic-empty-state
        [title]="'courses.attendance.manual.noClassTitle' | t"
        [description]="'courses.attendance.manual.noClassBody' | t"
      >
        <a action genericButton variant="primary" size="sm" [routerLink]="startLink()">
          {{ 'courses.attendance.manual.backToStart' | t }}
        </a>
      </generic-empty-state>
    } @else if (detail.isLoading() && !detail.value()) {
      <div class="loading">
        <generic-skeleton variant="card" aria-hidden="true" />
      </div>
    } @else if (detail.error()) {
      <generic-callout tone="danger" [title]="'courses.attendance.manual.loadError' | t">
        <generic-button variant="secondary" size="sm" (click)="detail.reload()">
          {{ 'common.actions.retry' | t }}
        </generic-button>
      </generic-callout>
    } @else if (detail.value(); as current) {
      <div class="manual">
        <header class="toolbar">
          <div class="title-row">
            <h2>{{ classTitle() }}</h2>
          </div>
        </header>

        <div class="method-row">
          <div class="legend-group">
            <ul class="legend" [attr.aria-label]="'courses.attendance.manual.legendAria' | t">
              @for (status of legend(); track status.id) {
                <li>
                  <app-attendance-status-chip
                    [letter]="status.letter"
                    [color]="status.color"
                    [name]="status.name"
                  />
                  <span class="count">{{ countOf(status.id) }}</span>
                </li>
              }
            </ul>
            <app-attendance-help
              [text]="
                (entryMode() === 'KEYS'
                  ? 'courses.attendance.manual.hintKeys'
                  : 'courses.attendance.manual.hintChecks'
                ) | t
              "
              [label]="'courses.attendance.manual.helpLabel' | t"
            />
          </div>
          <generic-segmented
            [label]="'courses.attendance.manual.modeLabel' | t"
            [options]="modeOptions()"
            [value]="entryMode()"
            (valueChange)="changeMode($event)"
          />
        </div>

        @if (isPastClass()) {
          <generic-callout tone="info">
            <p>{{ 'courses.attendance.manual.pastClass' | t }}</p>
          </generic-callout>
        }

        <app-attendance-manual-table
          [students]="current.students"
          [present]="groups().present"
          [absent]="groups().absent"
          [tags]="groups().tags"
          [entryMode]="entryMode()"
          [nextStudentKey]="nextStudentKey()"
          [marks]="draft()"
          [readOnly]="!canWrite()"
          (markChange)="onMarkChange($event)"
        />

        <div class="feedback" aria-live="polite">
          @if (feedback(); as message) {
            <generic-callout [tone]="feedbackIsError() ? 'danger' : 'success'">
              <p>{{ message }}</p>
            </generic-callout>
          }
        </div>

        @if (canWrite()) {
          <footer class="actions">
            <generic-button variant="ghost" destructive [disabled]="isSaving()" (click)="discard()">
              {{ 'courses.attendance.manual.discard' | t }}
            </generic-button>
            <generic-button
              variant="primary"
              [disabled]="isSaving() || pendingChanges().length === 0"
              (click)="save()"
            >
              {{
                (isSaving() ? 'courses.attendance.manual.saving' : 'courses.attendance.manual.save')
                  | t
              }}
            </generic-button>
          </footer>
        }
      </div>
    }

    <!-- Leaving drops the unsaved marks: destructive, so the focus starts on staying. -->
    <generic-confirm-modal
      destructive
      [open]="leaving()"
      [title]="'courses.attendance.manual.leave.title' | t"
      [message]="'courses.attendance.manual.leave.body' | t"
      [confirmLabel]="'courses.attendance.manual.leave.confirm' | t"
      [cancelLabel]="'courses.attendance.manual.leave.stay' | t"
      (confirmed)="leavePage()"
      (cancelled)="stayOnPage()"
    />
  `,
  styles: `
    .loading {
      display: grid;
    }

    .manual {
      display: flex;
      flex-direction: column;
      gap: var(--page-gap);
    }

    .toolbar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
    }

    h2 {
      margin: 0;
      font-size: 1.05rem;
      color: var(--tpi-text);
      overflow-wrap: anywhere;
    }

    .title-row {
      display: flex;
      align-items: center;
      gap: 0.5rem;
    }

    .legend-group {
      display: flex;
      align-items: center;
      gap: 0.75rem;
    }

    .legend {
      display: flex;
      flex-wrap: wrap;
      gap: 0.75rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .legend li {
      display: inline-flex;
      align-items: center;
      gap: 0.35rem;
    }

    .count {
      color: var(--text-secondary);
    }

    /* The explanation and the way to take attendance share the line. */
    .method-row {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0.75rem;
    }

    /* The live region takes no room while it has nothing to say. */
    .feedback:empty {
      margin-block: -0.5rem;
    }

    .actions {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: 0.5rem;
    }
  `,
})
export class AttendanceManualPageComponent implements LeaveConfirmable {
  protected readonly store = inject(AttendanceSettingsStore);
  private readonly service = inject(AttendanceService);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);

  /** Class to mark, bound from the `classId` query parameter. */
  readonly classId = input<string | undefined>(undefined);
  readonly cohortId = input<string>();

  protected readonly detail = this.service.classDetail(() => this.classId());
  protected readonly canWrite = this.facade.canWriteAttendance;

  protected readonly groups = this.store.groups;

  /** Marks the professor has set; it starts as a copy of what the backend has. */
  protected readonly draft = linkedSignal<Record<string, AttendanceMark>>(() =>
    savedMarks(this.detail.value(), this.groups().present?.id),
  );

  protected readonly isSaving = signal(false);
  /** Whether the question about losing the unsaved marks is open, because the professor is leaving. */
  protected readonly leaving = signal(false);
  private leaveAnswer?: (canLeave: boolean) => void;
  protected readonly feedback = signal('');
  protected readonly feedbackIsError = signal(false);

  // The list always opens with the checkboxes; the professor can switch to the keyboard for the time
  // the page is open, and the next time it opens with the checkboxes again.
  protected readonly entryMode = signal<AttendanceEntryMode>('CHECKS');
  protected readonly nextStudentKey = linkedSignal(
    () => this.store.settings()?.nextStudentKey ?? DEFAULT_NEXT_STUDENT_KEY,
  );

  protected readonly modeOptions = computed<GenericSegmentedOption[]>(() => {
    // `t()` does not track the language by itself, so read it to rebuild the labels on a change.
    this.i18n.lang();
    return [
      { value: 'KEYS', label: this.i18n.t('courses.attendance.manual.modeKeys') },
      { value: 'CHECKS', label: this.i18n.t('courses.attendance.manual.modeChecks') },
    ];
  });

  protected readonly startLink = computed(() => [
    '/courses',
    this.cohortId() ?? this.facade.cohort()?.id ?? '',
    'attendance',
  ]);

  /** Present, absent and the complementary tags, the way the table marks them. */
  protected readonly legend = computed(() => {
    const { present, absent, tags } = this.groups();
    return [present, absent, ...tags].filter((status): status is AttendanceStatus => !!status);
  });

  protected readonly classTitle = computed(() => {
    const current = this.detail.value();
    if (!current) return '';
    return current.label ? `${current.classDate} · ${current.label}` : current.classDate;
  });

  protected readonly isPastClass = computed(() => {
    const current = this.detail.value();
    return current !== undefined && current.classDate < todayIso();
  });

  /** Marks that differ from what is saved. */
  protected readonly pendingChanges = computed<AttendanceRecordInput[]>(() => {
    const { present, absent } = this.groups();
    if (!present || !absent) return [];
    const saved = savedMarks(this.detail.value(), present.id);
    return Object.entries(this.draft()).flatMap(([studentId, mark]) =>
      sameAttendanceMark(mark, saved[studentId] ?? EMPTY_ATTENDANCE_MARK)
        ? []
        : [
            {
              studentId,
              statusId: mark.present ? present.id : absent.id,
              tagIds: mark.tagIds,
              observation: mark.observation.trim() || null,
            },
          ],
    );
  });

  /** How many students carry a status: present and absent count the mark, a tag counts the tag. */
  protected countOf(statusId: string): number {
    const { present, absent } = this.groups();
    const marks = Object.values(this.draft());
    if (statusId === present?.id) return marks.filter(mark => mark.present).length;
    if (statusId === absent?.id) return marks.filter(mark => !mark.present).length;
    return marks.filter(mark => mark.tagIds.includes(statusId)).length;
  }

  protected onMarkChange(change: AttendanceMarkChange): void {
    this.feedback.set('');
    this.draft.update(marks => ({ ...marks, [change.studentId]: change.mark }));
  }

  protected changeMode(mode: string): void {
    if ((mode !== 'KEYS' && mode !== 'CHECKS') || mode === this.entryMode()) return;
    this.entryMode.set(mode);
  }

  /**
   * Asked by the route guard before any navigation leaves the page. Marks not saved yet ask first:
   * leaving drops them, and staying keeps them.
   */
  canLeave(): boolean | Promise<boolean> {
    if (!this.canWrite() || this.pendingChanges().length === 0) return true;
    return new Promise<boolean>(resolve => {
      this.leaveAnswer?.(false);
      this.leaveAnswer = resolve;
      this.leaving.set(true);
    });
  }

  protected stayOnPage(): void {
    this.leaving.set(false);
    this.leaveAnswer?.(false);
    this.leaveAnswer = undefined;
  }

  protected leavePage(): void {
    this.leaving.set(false);
    this.leaveAnswer?.(true);
    this.leaveAnswer = undefined;
  }

  /** Goes back to the start of the attendance module; the route guard asks first if marks are unsaved. */
  protected discard(): void {
    void this.router.navigate(this.startLink());
  }

  protected save(): void {
    const classId = this.classId();
    const records = this.pendingChanges();
    if (!classId || records.length === 0 || this.isSaving()) return;

    this.isSaving.set(true);
    this.service.saveRecords(classId, records).subscribe({
      next: saved => {
        this.detail.set(saved);
        this.isSaving.set(false);
        this.feedback.set('');
        this.toast.success(this.i18n.t('courses.attendance.manual.saved'));
      },
      error: (error: unknown) => {
        this.isSaving.set(false);
        this.showError(error);
      },
    });
  }

  private showError(error: unknown): void {
    this.feedbackIsError.set(true);
    this.feedback.set(attendanceErrorMessage(error, this.i18n));
  }
}

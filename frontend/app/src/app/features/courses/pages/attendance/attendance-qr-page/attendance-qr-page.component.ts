import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { Subject, Subscription, catchError, concatMap, map, of } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericSelect,
  GenericSelectOption,
  GenericSearchField,
  GenericSkeleton,
  GenericStat,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format/regional-format.service';
import { LeaveConfirmable } from '../../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../../core/ui/error-state/error-state.component';
import { pollEvery } from '../../../../../core/utils/poll-every';
import { attendanceClassDay } from '../../../data-access/attendance/attendance-class-day';
import { attendanceErrorMessage } from '../../../data-access/attendance/attendance-errors';
import { errorStatus } from '../../../data-access/http-error.utils';
import {
  AttendanceMark,
  markOfRosterStudent,
  plainText,
  sameAttendanceMark,
} from '../../../data-access/attendance/attendance-marks';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import {
  ATTENDANCE_LIVE_POLL_SECONDS,
  AttendanceAlert,
  AttendanceAlertLevel,
  AttendanceClassDetail,
  AttendanceClassStatus,
  AttendanceLive,
  AttendanceResolveAction,
  AttendanceStatus,
  DEFAULT_NEXT_STUDENT_KEY,
  DEFAULT_QR_CLASS_LABEL,
  attendanceStudentName,
} from '../../../data-access/attendance/attendance.models';
import {
  AttendanceService,
  STATIC_QR_AVAILABLE,
} from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { AttendanceHelpComponent } from '../../../ui/attendance/attendance-help/attendance-help.component';
import { AttendanceStatusChipComponent } from '../../../ui/attendance/attendance-status-chip/attendance-status-chip.component';
import {
  AttendanceManualTableComponent,
  AttendanceMarkChange,
} from '../../../ui/attendance/attendance-manual-table/attendance-manual-table.component';
import { AttendanceQrProjectorComponent } from './attendance-qr-projector.component';

/** Failed live reads in a row before the page warns that the counters stopped updating. */
const LIVE_FAILURES_BEFORE_WARNING = 3;

/** Request that identifies one poll: the class, the filters and whether it is still open. */
interface PollKey {
  classId: string;
  open: boolean;
}

/**
 * A QR class while it runs: the professor panel with live counters, alerts and the roster, and the
 * projector view with the rotating code.
 */
@Component({
  selector: 'app-attendance-qr-page',
  standalone: true,
  imports: [
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    ErrorStateComponent,
    GenericConfirmModal,
    GenericSelect,
    GenericSearchField,
    GenericSkeleton,
    GenericStat,
    AttendanceManualTableComponent,
    AttendanceQrProjectorComponent,
    AttendanceHelpComponent,
    AttendanceStatusChipComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @let loadingDetail = detail.isLoading() && !detail.value();
    <p class="tpi-sr-only" role="status">
      {{ loadingDetail ? ('courses.attendance.loading' | t) : '' }}
    </p>
    @if (detail.isLoading() && !detail.value()) {
      <div class="loading">
        <generic-skeleton variant="card" aria-hidden="true" />
      </div>
    } @else if (detail.error()) {
      <app-error-state
        [title]="'courses.attendance.qr.loadErrorTitle' | t"
        [description]="loadErrorMessage()"
        [retryLabel]="'common.actions.retry' | t"
        (retry)="detail.reload()"
      >
        <a stateAction genericButton variant="primary" size="sm" [routerLink]="startLink()">
          {{ 'courses.attendance.manual.backToStart' | t }}
        </a>
      </app-error-state>
    } @else if (!detail.value()) {
      <generic-empty-state
        role="status"
        [title]="'courses.attendance.qr.loadErrorTitle' | t"
        [description]="'courses.attendance.qr.loadErrorBody' | t"
      >
        <a action genericButton variant="primary" size="sm" [routerLink]="startLink()">
          {{ 'courses.attendance.manual.backToStart' | t }}
        </a>
      </generic-empty-state>
    } @else {
      <div class="qr">
        <header class="header">
          <div class="title">
            <h2>{{ classTitle() }}</h2>
            <span aria-live="polite">
              <generic-badge size="sm" [tone]="isOpen() ? 'primary' : 'neutral'">
                {{ (isOpen() ? 'courses.attendance.qr.live' : 'courses.attendance.qr.closed') | t }}
              </generic-badge>
            </span>
            @if (staticQr() && isOpen()) {
              <generic-badge size="sm" tone="gold">
                {{ 'courses.attendance.qr.static.title' | t }}
              </generic-badge>
            }
          </div>
          <div class="header-actions">
            @if (canWrite()) {
              <generic-button
                variant="secondary"
                size="sm"
                [disabled]="isChangingStatus()"
                (click)="requestToggleClass()"
              >
                {{
                  (isOpen() ? 'courses.attendance.qr.close' : 'courses.attendance.qr.reopen') | t
                }}
              </generic-button>
            }
            @if (isOpen()) {
              <generic-button variant="primary" size="sm" (click)="startProjecting()">
                {{ 'courses.attendance.qr.fullscreen.open' | t }}
              </generic-button>
            }
          </div>
        </header>

        @if (!isOpen()) {
          <generic-callout tone="info" [title]="'courses.attendance.qr.projectorClosedTitle' | t">
            <p>{{ 'courses.attendance.qr.projectorClosedBody' | t }}</p>
          </generic-callout>
        }

        <section class="panel" [attr.aria-label]="'courses.attendance.qr.tabPanel' | t">
          @if (liveSyncError()) {
            <generic-callout
              tone="warning"
              [title]="'courses.attendance.qr.liveSyncErrorTitle' | t"
            >
              <p>{{ 'courses.attendance.qr.liveSyncErrorBody' | t }}</p>
              <generic-button action variant="secondary" size="sm" (click)="retryLive()">
                {{ 'common.actions.retry' | t }}
              </generic-button>
            </generic-callout>
          } @else if (liveStalled()) {
            <generic-callout tone="warning" [title]="'courses.attendance.qr.liveStalledTitle' | t">
              <p>{{ 'courses.attendance.qr.liveStalledBody' | t }}</p>
              <generic-button action variant="secondary" size="sm" (click)="retryLive()">
                {{ 'common.actions.retry' | t }}
              </generic-button>
            </generic-callout>
          }
          <div class="stats">
            <generic-stat
              [label]="'courses.attendance.qr.stats.present' | t"
              [value]="present()"
              [of]="'/ ' + total()"
            />
            <generic-stat
              [label]="'courses.attendance.qr.stats.alerts' | t"
              [value]="alerts().length"
              [tone]="alerts().length > 0 ? 'danger' : 'success'"
            />
            <div class="filters">
              <generic-select
                [label]="'courses.attendance.qr.alerts.levelFilter' | t"
                [placeholder]="'courses.attendance.qr.alerts.all' | t"
                [options]="levelOptions()"
                [(value)]="levelFilter"
              />
              <generic-select
                [label]="'courses.attendance.qr.alerts.networkFilter' | t"
                [placeholder]="'courses.attendance.qr.alerts.all' | t"
                [options]="networkOptions()"
                [(value)]="networkFilter"
              />
              <generic-button
                class="alerts-toggle"
                variant="secondary"
                size="md"
                [ariaExpanded]="showAlerts()"
                ariaControls="alerts-body"
                (click)="showAlerts.set(!showAlerts())"
              >
                {{
                  (showAlerts()
                    ? 'courses.attendance.qr.alerts.hide'
                    : 'courses.attendance.qr.alerts.show'
                  ) | t
                }}
              </generic-button>
            </div>
          </div>

          @if (showAlerts()) {
            <section class="alerts" [attr.aria-label]="'courses.attendance.qr.alerts.title' | t">
              <div id="alerts-body" class="alerts-body">
                @if (hiddenCount() > 0) {
                  <p class="hidden-note">
                    {{ 'courses.attendance.qr.alerts.hidden' | t: { count: hiddenCount() } }}
                  </p>
                }

                @if (filteredAlerts().length === 0) {
                  @if (isAlertFilterActive()) {
                    <generic-empty-state
                      [title]="'common.states.filtered.title' | t"
                      [description]="'common.states.filtered.description' | t"
                    >
                      <generic-button
                        action
                        variant="secondary"
                        size="sm"
                        (click)="clearAlertFilters()"
                      >
                        {{ 'common.actions.clearFilters' | t }}
                      </generic-button>
                    </generic-empty-state>
                  } @else {
                    <generic-empty-state
                      [title]="'courses.attendance.qr.alerts.emptyTitle' | t"
                      [description]="'courses.attendance.qr.alerts.emptyBody' | t"
                    />
                  }
                } @else {
                  <ul class="alert-list">
                    @for (alert of filteredAlerts(); track alert.id) {
                      <li class="alert">
                        <div class="alert-copy">
                          <generic-badge [tone]="levelTone(alert.level)" size="sm">
                            {{ 'courses.attendance.qr.alerts.levels.' + alert.level | t }}
                          </generic-badge>
                          <strong>
                            {{ 'courses.attendance.qr.alerts.types.' + alert.type | t }}
                          </strong>
                          <span class="dash" aria-hidden="true">–</span>
                          <span>{{ alertStudents(alert) }}</span>
                        </div>
                        @if (canWrite()) {
                          <div class="alert-actions">
                            <generic-button
                              variant="secondary"
                              size="sm"
                              [disabled]="resolving().has(alert.id)"
                              (click)="resolve(alert, 'CONFIRM_PRESENT')"
                            >
                              {{ 'courses.attendance.qr.alerts.confirmPresent' | t }}
                            </generic-button>
                            @for (target of alertTargets(alert); track target.id) {
                              <generic-button
                                variant="ghost"
                                size="sm"
                                [destructive]="true"
                                [disabled]="resolving().has(alert.id)"
                                (click)="resolve(alert, 'SET_ABSENT', target.id)"
                              >
                                @if (alertTargets(alert).length > 1) {
                                  {{
                                    'courses.attendance.qr.alerts.setAbsentNamed'
                                      | t: { name: target.name }
                                  }}
                                } @else {
                                  {{ 'courses.attendance.qr.alerts.setAbsent' | t }}
                                }
                              </generic-button>
                            }
                          </div>
                        }
                      </li>
                    }
                  </ul>
                }
              </div>
            </section>
          }

          <section class="roster" aria-labelledby="roster-title">
            <div class="title-row">
              <h3 id="roster-title">{{ 'courses.attendance.qr.roster.title' | t }}</h3>
            </div>
            <div class="roster-toolbar">
              <generic-search-field
                [label]="'courses.attendance.qr.roster.search.label' | t"
                [placeholder]="'courses.attendance.qr.roster.search.placeholder' | t"
                [clearLabel]="'courses.attendance.qr.roster.search.clear' | t"
                [(value)]="rosterQuery"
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
                  [text]="'courses.attendance.qr.roster.hint' | t"
                  [label]="'courses.attendance.qr.roster.helpLabel' | t"
                />
              </div>
            </div>
            <app-attendance-manual-table
              entryMode="KEYS"
              [students]="rosterStudents()"
              [present]="store.groups().present"
              [absent]="store.groups().absent"
              [tags]="store.groups().tags"
              [nextStudentKey]="nextStudentKey()"
              [marks]="marks()"
              [readOnly]="!canWrite()"
              [alertsByStudent]="alertsByStudent()"
              (markChange)="onMarkChange($event)"
            />
          </section>
        </section>
      </div>

      @if (projecting() && isOpen()) {
        <app-attendance-qr-projector
          [classId]="classId()!"
          [present]="present()"
          [total]="total()"
          [heading]="classTitle()"
          [subtitle]="courseName()"
          [staticCode]="staticQr()"
          [canWrite]="canWrite()"
          [busy]="isChangingStatus() || isChangingQrMode()"
          [trapFocus]="!closeConfirmOpen() && !staticConfirmOpen() && !leaving()"
          (exitRequested)="stopProjecting()"
          (staticToggleRequested)="requestStaticToggle()"
          (closeRequested)="requestToggleClass()"
        />
      }
    }

    <!-- A fixed code can be shared with a photo, so leaving it fixed asks first. It takes nothing
         away and can be undone at once, so it is not destructive. -->
    <generic-confirm-modal
      [(open)]="staticConfirmOpen"
      [title]="'courses.attendance.qr.static.confirmTitle' | t"
      [message]="'courses.attendance.qr.static.confirmBody' | t"
      [confirmLabel]="'courses.attendance.qr.static.confirm' | t"
      [cancelLabel]="'common.actions.cancel' | t"
      (confirmed)="setStaticQr(true)"
    />

    <!-- Leaving closes the class for every student: destructive, so the focus starts on staying.
         It waits for the close: confirming keeps it open until the request answers. -->
    <generic-confirm-modal
      destructive
      [open]="leaving()"
      [closeOnConfirm]="false"
      [confirmDisabled]="isChangingStatus()"
      [cancelDisabled]="isChangingStatus()"
      [title]="'courses.attendance.qr.leave.title' | t"
      [message]="'courses.attendance.qr.leave.body' | t"
      [confirmLabel]="'courses.attendance.qr.leave.confirm' | t"
      [cancelLabel]="'courses.attendance.qr.leave.stay' | t"
      (confirmed)="confirmLeave()"
      (cancelled)="cancelLeave()"
    />

    <generic-confirm-modal
      [(open)]="closeConfirmOpen"
      [title]="'courses.attendance.qr.closeConfirm.title' | t"
      [message]="'courses.attendance.qr.closeConfirm.body' | t"
      [confirmLabel]="'courses.attendance.qr.closeConfirm.confirm' | t"
      [cancelLabel]="'common.actions.cancel' | t"
      [destructive]="true"
      (confirmed)="closeClass()"
    />
  `,
  styles: `
    .loading {
      display: grid;
    }

    .qr {
      display: flex;
      flex-direction: column;
      gap: var(--page-gap);
    }

    .header {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
    }

    h2,
    h3 {
      margin: 0;
      color: var(--tpi-text);
      overflow-wrap: anywhere;
    }

    h2 {
      font-size: 1.05rem;
    }

    .title,
    .header-actions {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.75rem;
    }

    h3 {
      font-size: var(--fs-body);
    }

    .panel {
      display: flex;
      flex-direction: column;
      gap: 1.5rem;
    }

    .stats {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr));
      gap: 1rem;
      align-items: start;
    }

    .hidden-note {
      color: var(--text-secondary);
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

    .alerts,
    .roster {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }

    .alerts-body {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }

    .filters {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-start;
      gap: 1rem;
    }

    /* Lines the button up with the select boxes, below their labels. */
    .alerts-toggle {
      margin-top: 1.65rem;
    }

    .hidden-note {
      margin: 0;
    }

    .title-row {
      display: flex;
      align-items: center;
      gap: 0.5rem;
    }

    .title-row h3 {
      margin: 0;
    }

    .roster-toolbar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.75rem 1.5rem;
    }

    .alert-list {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .alert {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0.75rem;
      padding: 0.75rem;
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-control);
    }

    .alert-copy {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.5rem;
    }

    .dash {
      color: var(--tpi-text-secondary);
    }

    .alert-actions {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem;
    }
  `,
})
export class AttendanceQrPageComponent implements LeaveConfirmable {
  protected readonly store = inject(AttendanceSettingsStore);
  private readonly service = inject(AttendanceService);
  private readonly toast = inject(ToastService);
  private readonly staticQrAvailable = inject(STATIC_QR_AVAILABLE);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly document = inject(DOCUMENT);

  /** Class to run, bound from the route parameter. */
  readonly classId = input<string | undefined>(undefined);
  readonly cohortId = input<string>();

  protected readonly detail = this.service.classDetail(() => this.classId());
  protected readonly canWrite = this.facade.canWriteAttendance;
  /** A refused or missing class is told apart from a load that may work on a retry. */
  protected readonly loadErrorMessage = computed(() => {
    this.i18n.lang();
    const status = errorStatus(this.detail.error());
    return this.i18n.t(
      status === 403 || status === 404
        ? 'courses.attendance.qr.loadErrorBody'
        : 'courses.attendance.qr.loadErrorRetryBody',
    );
  });

  /** The projector view covers the screen; it lives on this route because leaving closes the class. */
  protected readonly projecting = signal(false);
  /** Whether this page asked the browser for full screen, so only then it leaves it. */
  private ownsFullscreen = false;
  /** The page is gone: a late full screen must not be kept. */
  private destroyed = false;
  /**
   * The code stays fixed for the rest of the class. TODO(attendance-static-qr): start from what the
   * backend saved for the class once it exposes it; today every class starts rotating.
   */
  protected readonly staticQr = signal(false);
  protected readonly staticConfirmOpen = signal(false);
  protected readonly isChangingQrMode = signal(false);
  /** Whether the question about closing the class is open, because the professor is leaving. */
  protected readonly leaving = signal(false);
  private leaveAnswer?: (canLeave: boolean) => void;
  protected readonly levelFilter = signal<string>('');
  protected readonly networkFilter = signal<string>('');
  protected readonly isAlertFilterActive = computed(
    () => this.levelFilter() !== '' || this.networkFilter() !== '',
  );
  protected clearAlertFilters(): void {
    this.levelFilter.set('');
    this.networkFilter.set('');
  }
  protected readonly isChangingStatus = signal(false);
  /** The alert list can be folded away to leave the roster in view. */
  protected readonly showAlerts = signal(false);
  /** Live reads failed in a row; the counters stop moving silently, so the page says so. */
  private readonly liveFailures = signal(0);
  protected readonly liveStalled = computed(
    () => this.liveFailures() >= LIVE_FAILURES_BEFORE_WARNING,
  );
  /** Whether the most recent live attendance refresh failed. */
  protected readonly liveSyncError = signal(false);

  private readonly live = signal<AttendanceLive | undefined>(undefined);
  private readonly classStatus = linkedSignal<AttendanceClassStatus>(
    () => this.detail.value()?.status ?? 'OPEN',
  );
  /** Marks the professor set from the roster, shown before the next poll confirms them. */
  private readonly overrides = signal<Record<string, string>>({});
  /** Marks edited and not saved yet: the next edit of the same student starts from them. */
  private readonly pendingMarks = signal<Record<string, AttendanceMark>>({});
  /** The saves of the roster, in the order the professor made them. */
  private readonly saveQueue = new Subject<{
    classId: string;
    change: AttendanceMarkChange;
    statusId: string;
  }>();
  /** Alerts reviewed by the professor, hidden until the next poll agrees. */
  private readonly resolvedAlerts = signal<ReadonlySet<string>>(new Set());
  /** Alerts whose review is in flight: a second click must not send it again. */
  protected readonly resolving = signal<ReadonlySet<string>>(new Set());
  /** Counts the professor's confirmed actions, to tell which live responses are older than them. */
  private actionCount = 0;

  protected readonly isOpen = computed(() => this.classStatus() === 'OPEN');
  /** Closing the class stops the students' check-in, so it waits for a confirmation. */
  protected readonly closeConfirmOpen = signal(false);
  protected readonly present = computed(() => this.live()?.present ?? 0);
  protected readonly total = computed(
    () => this.live()?.total ?? this.detail.value()?.students.length ?? 0,
  );
  protected readonly hiddenCount = computed(() => this.live()?.hiddenAlertsCount ?? 0);
  protected readonly alerts = computed<AttendanceAlert[]>(() =>
    (this.live()?.alerts ?? []).filter(alert => !this.resolvedAlerts().has(alert.id)),
  );

  /** The alerts the filters leave: they narrow this table and nothing else. */
  protected readonly filteredAlerts = computed(() => {
    const level = this.levelFilter();
    const network = this.networkFilter();
    return this.alerts().filter(
      alert => (!level || alert.level === level) && (!network || alert.networkZone === network),
    );
  });

  protected readonly levelOptions = computed<GenericSelectOption[]>(() =>
    (['HIGH', 'MEDIUM', 'LOW'] as const).map(level => ({
      value: level,
      label: this.i18n.t(`courses.attendance.qr.alerts.levels.${level}`),
    })),
  );

  protected readonly networkOptions = computed<GenericSelectOption[]>(() =>
    (['CAMPUS', 'EXTERNAL', 'UNKNOWN'] as const).map(zone => ({
      value: zone,
      label: this.i18n.t(`courses.attendance.qr.alerts.zones.${zone}`),
    })),
  );

  protected readonly nextStudentKey = computed(
    () => this.store.settings()?.nextStudentKey ?? DEFAULT_NEXT_STUDENT_KEY,
  );

  /** What the professor typed to find a student of the roster. */
  protected readonly rosterQuery = signal('');

  /** The students that match the search. */
  protected readonly rosterStudents = computed(() => {
    const needle = plainText(this.rosterQuery());
    const students = this.detail.value()?.students ?? [];
    return needle
      ? students.filter(student => plainText(attendanceStudentName(student)).includes(needle))
      : students;
  });

  /** Present, absent and the complementary tags, as the legend shows them. */
  protected readonly legend = computed(() => {
    const { present, absent, tags } = this.store.groups();
    return [present, absent, ...tags].filter((status): status is AttendanceStatus => !!status);
  });

  /** Mark per student: present or absent as the live view says, tags and note as saved. */
  protected readonly marks = computed<Record<string, AttendanceMark>>(() => {
    const presentId = this.store.groups().present?.id;
    const marks: Record<string, AttendanceMark> = {};
    const pending = this.pendingMarks();
    for (const student of this.detail.value()?.students ?? []) {
      marks[student.studentId] = pending[student.studentId] ?? {
        ...markOfRosterStudent(student, presentId),
        present: !!presentId && this.statusOf(student.studentId) === presentId,
      };
    }
    return marks;
  });

  /** Unresolved alerts of each student involved in them. */
  protected readonly alertsByStudent = computed<Record<string, AttendanceAlert[]>>(() => {
    const byStudent: Record<string, AttendanceAlert[]> = {};
    for (const alert of this.alerts()) {
      for (const id of [alert.studentId, alert.relatedStudentId]) {
        if (id) (byStudent[id] ??= []).push(alert);
      }
    }
    return byStudent;
  });

  /**
   * «Clase de hoy · sábado 21/11», or «Clase del jueves 5/11» for another day. A label the
   * professor typed follows it; the default label of a QR class says nothing new here.
   */
  protected readonly classTitle = computed(() => {
    const current = this.detail.value();
    if (!current) return '';
    const day = attendanceClassDay(current.classDate, this.i18n.locale()) ?? current.classDate;
    const title = this.i18n.t(
      current.classDate === this.regionalFormat.todayKey()
        ? 'courses.attendance.qr.titleToday'
        : 'courses.attendance.qr.titleOtherDay',
      { day },
    );
    const label = current.label?.trim();
    return label && label !== DEFAULT_QR_CLASS_LABEL ? `${title} · ${label}` : title;
  });

  protected readonly courseName = computed(() => this.facade.cohort()?.courseBaseName ?? '');

  protected readonly startLink = computed(() => [
    '/courses',
    this.cohortId() ?? this.facade.cohort()?.id ?? '',
    'attendance',
  ]);

  private readonly names = computed(
    () =>
      new Map(
        (this.detail.value()?.students ?? []).map(student => [
          student.studentId,
          attendanceStudentName(student) || this.i18n.t('courses.attendance.manual.noName'),
        ]),
      ),
  );

  private readonly liveStatuses = computed(
    () => new Map((this.live()?.records ?? []).map(record => [record.studentId, record.statusId])),
  );

  constructor() {
    // While the class is open, leaving the tab (closing it, reloading, typing another address)
    // closes it too, and the browser asks first. Moving inside the app is covered by the leave
    // guard; a class this cannot close is closed by the system after its maximum time.
    effect(onCleanup => {
      const classId = this.classId();
      if (!classId || !this.canWrite() || !this.isOpen() || typeof window === 'undefined') return;
      const ask = (event: BeforeUnloadEvent): void => {
        event.preventDefault();
        event.returnValue = '';
      };
      const close = (): void => this.service.closeClassOnExit(classId);
      window.addEventListener('beforeunload', ask);
      window.addEventListener('pagehide', close);
      onCleanup(() => {
        window.removeEventListener('beforeunload', ask);
        window.removeEventListener('pagehide', close);
      });
    });

    // Esc in the browser's full screen leaves it without passing through the page: the projector
    // view goes with it. A class that closes takes the projector away too.
    effect(onCleanup => {
      if (!this.projecting()) return;
      if (!this.isOpen()) {
        untracked(() => this.stopProjecting());
        return;
      }
      const onChange = (): void => {
        if (this.ownsFullscreen && !this.document.fullscreenElement) {
          this.ownsFullscreen = false;
          this.projecting.set(false);
        }
      };
      this.document.addEventListener('fullscreenchange', onChange);
      onCleanup(() => this.document.removeEventListener('fullscreenchange', onChange));
    });
    inject(DestroyRef).onDestroy(() => {
      this.destroyed = true;
      this.stopProjecting();
    });

    // A fixed code lasts until the class closes, and belongs to one class: another class, or this
    // one closed, starts with the rotating code again.
    effect(() => {
      if (!this.isOpen()) untracked(() => this.staticQr.set(false));
    });
    effect(() => {
      this.classId();
      untracked(() => this.staticQr.set(false));
    });

    // The saves go one at a time: the server processes them in the order they were made and the
    // answers arrive in that order, so an old answer can never draw over a newer edit.
    this.saveQueue
      .pipe(
        concatMap(({ classId, change, statusId }) =>
          this.service
            .saveRecords(classId, [
              {
                studentId: change.studentId,
                statusId,
                tagIds: change.mark.tagIds,
                observation: change.mark.observation.trim() || null,
              },
            ])
            .pipe(
              map(saved => ({ change, statusId, saved, error: undefined })),
              catchError((error: unknown) => of({ change, statusId, saved: undefined, error })),
            ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe(outcome => this.onSaved(outcome));

    const pollKey = computed<PollKey | undefined>(() => {
      const classId = this.classId();
      return classId
        ? {
            classId,
            open: this.isOpen(),
          }
        : undefined;
    });

    // While the class is open the panel asks for the live state every 3 seconds, through pollEvery:
    // no reads while the tab is hidden (one read when it comes back) and a tick is skipped when the
    // previous request is still pending. A new key stops everything, pending request included:
    // when the class closes (one last read replaces the poll), the filters change (a new poll
    // starts at once) or the page is destroyed.
    effect(onCleanup => {
      const key = pollKey();
      if (!key) return;
      untracked(() => {
        let pending: Subscription | undefined;
        const read = (): void => {
          const requestedAt = this.actionCount;
          pending = this.service.live(key.classId).subscribe({
            next: live => this.applyLive(live, requestedAt),
            error: () => this.onLiveFailure(),
          });
        };
        // A closed class has no polling, but its live state is still read once (and again when
        // the filters change) so the counters and the alert list match the saved marks.
        read();
        const stop = key.open
          ? pollEvery(read, {
              intervalMs: ATTENDANCE_LIVE_POLL_SECONDS * 1000,
              isBusy: () => pending !== undefined && !pending.closed,
              injector: this.injector,
            })
          : undefined;
        onCleanup(() => {
          stop?.();
          pending?.unsubscribe();
        });
      });
    });
  }

  protected nameOf(studentId: string): string {
    return this.names().get(studentId) ?? this.i18n.t('courses.attendance.manual.noName');
  }

  /** Status shown for a student: what the professor just set, else what the server has. */
  protected statusOf(studentId: string): string {
    return (
      this.overrides()[studentId] ??
      this.liveStatuses().get(studentId) ??
      this.detail.value()?.students.find(student => student.studentId === studentId)?.statusId ??
      ''
    );
  }

  protected levelTone(level: AttendanceAlertLevel): 'danger' | 'gold' | 'neutral' {
    return level === 'HIGH' ? 'danger' : level === 'MEDIUM' ? 'gold' : 'neutral';
  }

  protected alertStudents(alert: AttendanceAlert): string {
    return this.alertTargets(alert)
      .map(target => target.name)
      .join(' · ');
  }

  protected alertTargets(alert: AttendanceAlert): { id: string; name: string }[] {
    const ids = [alert.studentId, ...(alert.relatedStudentId ? [alert.relatedStudentId] : [])];
    return ids.map(id => ({ id, name: this.nameOf(id) }));
  }

  protected resolve(
    alert: AttendanceAlert,
    action: AttendanceResolveAction,
    studentId?: string,
  ): void {
    const classId = this.classId();
    if (!classId || this.resolving().has(alert.id)) return;
    this.resolving.update(current => new Set([...current, alert.id]));
    const release = (): void =>
      this.resolving.update(current => new Set([...current].filter(id => id !== alert.id)));
    this.service.resolveAlert(classId, alert.id, action, studentId).subscribe({
      next: () => {
        release();
        this.actionCount++;
        this.toast.success(this.i18n.t('courses.attendance.manual.saved'));
        this.resolvedAlerts.update(current => new Set([...current, alert.id]));
        if (action === 'SET_ABSENT') this.refreshLive();
      },
      error: (error: unknown) => {
        release();
        this.showError(error);
      },
    });
  }

  /** Saves at once what the professor changed in the roster: the mark, its tags or its note. */
  protected onMarkChange(change: AttendanceMarkChange): void {
    const { present, absent } = this.store.groups();
    const classId = this.classId();
    if (!classId || !present || !absent) return;
    if (sameAttendanceMark(change.mark, this.marks()[change.studentId] ?? change.mark)) return;
    const statusId = change.mark.present ? present.id : absent.id;
    this.pendingMarks.update(current => ({ ...current, [change.studentId]: change.mark }));
    this.saveQueue.next({ classId, change, statusId });
  }

  private onSaved(outcome: {
    change: AttendanceMarkChange;
    statusId: string;
    saved: AttendanceClassDetail | undefined;
    error: unknown;
  }): void {
    const { change, statusId, saved } = outcome;
    if (saved) {
      this.actionCount++;
      this.toast.success(this.i18n.t('courses.attendance.manual.saved'));
      this.overrides.update(current => ({ ...current, [change.studentId]: statusId }));
      this.detail.set(saved);
    } else {
      this.showError(outcome.error);
    }
    // What this save carried is now the server's (or was refused): a newer edit of the same
    // student stays pending until its own answer.
    this.dropPendingMark(change);
  }

  /** Forgets an edit that failed, unless a newer edit of the same student replaced it. */
  private dropPendingMark(change: AttendanceMarkChange): void {
    this.pendingMarks.update(current => {
      const pending = current[change.studentId];
      if (!pending || !sameAttendanceMark(pending, change.mark)) return current;
      const rest = { ...current };
      delete rest[change.studentId];
      return rest;
    });
  }

  /**
   * Asked by the route guard before any navigation leaves the page. A class still open asks first:
   * leaving closes it, and staying keeps it running.
   */
  canLeave(): boolean | Promise<boolean> {
    if (!this.canWrite() || !this.isOpen() || !this.detail.value()) return true;
    return new Promise<boolean>(resolve => {
      this.leaveAnswer?.(false);
      this.leaveAnswer = resolve;
      this.leaving.set(true);
    });
  }

  protected cancelLeave(): void {
    this.leaving.set(false);
    this.leaveAnswer?.(false);
    this.leaveAnswer = undefined;
  }

  /** Closes the class and lets the navigation go on; if it cannot be closed the page stays. */
  protected confirmLeave(): void {
    const classId = this.classId();
    if (!classId || this.isChangingStatus()) return;
    this.isChangingStatus.set(true);
    this.service.closeClass(classId).subscribe({
      next: updated => {
        this.isChangingStatus.set(false);
        this.classStatus.set(updated.status);
        this.leaving.set(false);
        this.leaveAnswer?.(true);
        this.leaveAnswer = undefined;
      },
      error: (error: unknown) => {
        this.isChangingStatus.set(false);
        this.showError(error);
        this.cancelLeave();
      },
    });
  }

  /**
   * Shows the projector over the whole screen. The browser's full screen also hides its own bars;
   * when the browser refuses it, the view still covers the app.
   */
  protected startProjecting(): void {
    this.projecting.set(true);
    const root = this.document.documentElement;
    if (this.document.fullscreenElement || typeof root.requestFullscreen !== 'function') return;
    root
      .requestFullscreen()
      .then(() => {
        // The professor may have left the projector (or the class closed) while the browser was
        // still entering full screen: then it leaves it at once instead of staying there empty.
        if (this.projecting() && !this.destroyed) {
          this.ownsFullscreen = true;
        } else if (this.document.fullscreenElement) {
          this.document.exitFullscreen().catch(() => undefined);
        }
      })
      .catch(() => undefined);
  }

  protected stopProjecting(): void {
    this.projecting.set(false);
    if (!this.ownsFullscreen) return;
    this.ownsFullscreen = false;
    if (this.document.fullscreenElement) this.document.exitFullscreen().catch(() => undefined);
  }

  /**
   * Leaving the code fixed asks first; making it rotate again only makes it safer. Until the
   * backend can keep a code fixed, the button only says so and changes nothing on screen.
   */
  protected requestStaticToggle(): void {
    if (!this.staticQrAvailable) {
      this.toast.info(
        this.i18n.t('courses.attendance.qr.static.soonTitle'),
        this.i18n.t('courses.attendance.qr.static.soonBody'),
      );
      return;
    }
    if (this.staticQr()) this.setStaticQr(false);
    else this.staticConfirmOpen.set(true);
  }

  protected setStaticQr(enabled: boolean): void {
    const classId = this.classId();
    if (!classId || this.isChangingQrMode()) return;
    this.isChangingQrMode.set(true);
    this.service.setStaticQr(classId, enabled).subscribe({
      next: () => {
        this.isChangingQrMode.set(false);
        this.staticQr.set(enabled);
      },
      error: (error: unknown) => {
        this.isChangingQrMode.set(false);
        this.showError(error);
      },
    });
  }

  /** Closing asks first; reopening a class does not take anything away, so it goes straight. */
  protected requestToggleClass(): void {
    if (this.isOpen()) this.closeConfirmOpen.set(true);
    else this.toggleClass();
  }

  /**
   * The confirmed close only closes. The poll keeps running while the question is open: if the
   * class was closed meanwhile (by another teacher, or on its own), confirming must not reopen it.
   */
  protected closeClass(): void {
    if (!this.isOpen()) return;
    this.toggleClass();
  }

  protected toggleClass(): void {
    const classId = this.classId();
    if (!classId || this.isChangingStatus()) return;
    this.isChangingStatus.set(true);
    const closing = this.isOpen();
    const request = closing ? this.service.closeClass(classId) : this.service.reopenClass(classId);
    request.subscribe({
      next: updated => {
        this.isChangingStatus.set(false);
        this.classStatus.set(updated.status);
        this.refreshLive();
        this.toast.success(
          this.i18n.t(
            closing ? 'courses.attendance.qr.closedToast' : 'courses.attendance.qr.reopenedToast',
          ),
        );
      },
      error: (error: unknown) => {
        this.isChangingStatus.set(false);
        this.showError(error);
      },
    });
  }

  private applyLive(live: AttendanceLive, requestedAt: number): void {
    this.liveFailures.set(0);
    this.liveSyncError.set(false);
    this.live.set(live);
    this.classStatus.set(live.classStatus);
    // A response requested before the professor's last action can still show the old state, so
    // the local overrides stay until a response requested after that action arrives.
    if (requestedAt !== this.actionCount) return;
    this.overrides.set({});
    this.resolvedAlerts.set(new Set());
  }

  /** One extra read, for the moments when polling is off (closed class) or a change just happened. */
  private refreshLive(): void {
    const classId = this.classId();
    if (!classId) return;
    const requestedAt = this.actionCount;
    this.service.live(classId).subscribe({
      next: live => this.applyLive(live, requestedAt),
      error: () => this.onLiveFailure(),
    });
  }

  /** Manual read offered when the live update stopped working. */
  protected retryLive(): void {
    // The warning stays until a read succeeds: a retry that fails again must not hide it.
    this.refreshLive();
  }

  /** Counts a failed live read; the poll keeps going and the next success clears the warning. */
  private onLiveFailure(): void {
    this.liveFailures.update(failures => failures + 1);
    // A closed class is read once and has no poll to recover, so its first failure already warns.
    if (!this.isOpen() || this.liveFailures() >= LIVE_FAILURES_BEFORE_WARNING) {
      this.liveSyncError.set(true);
    }
  }

  /**
   * A one-off action that failed: one toast with the attendance text of its code. The request
   * skips the global toast, which would stay silent on a validation or access error.
   */
  private showError(error: unknown): void {
    this.toast.error(attendanceErrorMessage(error, this.i18n));
  }
}

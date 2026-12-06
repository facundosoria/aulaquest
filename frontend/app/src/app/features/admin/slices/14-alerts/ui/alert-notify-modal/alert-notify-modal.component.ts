import { HttpContext } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  ArcadeTone,
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericModal,
  GenericSpinner,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { HttpGenericService } from '../../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import {
  AffectedStudentItem,
  Alert,
  AlertNotificationRequest,
} from '../../data-access/alerts.models';
import { indicatorName, valueWithUnit } from '../../data-access/alert-labels';
import {
  RiskLevel,
  StudentActivitySummary,
  TeacherPanelResponse,
} from '../../../../data-access/reports.models';

/** Maximum character length for notification reasons (mirrors backend REASON_MAX_LENGTH). */
export const NOTIFY_REASON_MAX_LENGTH = 500;

interface InternalStudentActivity {
  studentId: string;
  riskLevel: RiskLevel | null;
  failed: number;
}

/**
 * Accessible modal allowing teachers and administrators to review affected students
 * and trigger manual alert notifications (HU23 / S3-30).
 * Implements focus trapping and Esc key support via OverlayFocusDirective,
 * and strictly displays complete student names without raw technical IDs (CA2).
 */
@Component({
  selector: 'app-alert-notify-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericModal,
    GenericSpinner,
    GenericTextarea,
    TPipe,
  ],
  providers: [UserLookupService],
  templateUrl: './alert-notify-modal.component.html',
  styleUrl: './alert-notify-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AlertNotifyModalComponent {
  private readonly http = inject(HttpGenericService);
  private readonly userLookup = inject(UserLookupService);
  private readonly i18n = inject(I18nPort);

  /** Whether the modal is currently displayed. */
  readonly open = input<boolean>(false);

  /** The alert being notified. */
  readonly alert = input<Alert | null>(null);

  /** Whether the notification dispatch is currently in flight. */
  readonly sending = input<boolean>(false);

  /** Why the last send failed; the modal stays open and says it, with what was typed kept. */
  readonly error = input<string | null>(null);

  /** Optional explicit list of affected students (e.g. from tests or parent). */
  readonly affectedStudents = input<AffectedStudentItem[] | null>(null);

  /** Names of the courses by id: the course is shown by its name, never by its id. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /**
   * What the modal says about a course: its name, or "unnamed course" when nobody could read it.
   *
   * @param courseId id of the course of the alert.
   */
  courseLabel(courseId: string): string {
    return this.courseNames().get(courseId) ?? this.i18n.t('admin.alerts.list.unnamedCourse');
  }

  /** Emitted with the notification payload when the user confirms. */
  readonly confirmed = output<AlertNotificationRequest>();

  /** Emitted when the modal is closed or cancelled. */
  readonly closed = output<void>();

  /** Notification reason or pedagogical note. */
  readonly reason = signal<string>('');

  /** Students loaded from the course teacher panel when not provided externally. */
  readonly loadedStudents = signal<InternalStudentActivity[]>([]);

  /** Loading state while resolving students for the alert course. */
  readonly isLoadingStudents = signal<boolean>(false);

  /**
   * The students of the alert's course could not be read. Sending then would go without a list,
   * which the backend takes as "every active student of the cohort": nothing is sent until a
   * retry reads them.
   */
  readonly studentsLoadFailed = signal<boolean>(false);

  /** Sending waits for the students: without them the notice would reach the whole cohort. */
  readonly canSend = computed(
    () => !this.sending() && !this.isLoadingStudents() && !this.studentsLoadFailed(),
  );

  /** Maximum reason length exposed to template. */
  readonly maxLength = NOTIFY_REASON_MAX_LENGTH;

  /** Human-readable label for the indicator. */
  readonly indicatorLabel = computed<string>(() => {
    this.i18n.lang();
    const currentAlert = this.alert();
    if (!currentAlert) {
      return '';
    }
    return indicatorName(this.i18n, currentAlert.indicator);
  });

  /** Subtitle for the modal describing the target course. */
  readonly modalSubtitle = computed<string>(() => {
    this.i18n.lang();
    const currentAlert = this.alert();
    if (!currentAlert) {
      return '';
    }
    return currentAlert.courseId
      ? this.i18n.t('admin.alerts.notifyModal.courseSubtitle', {
          course: this.courseLabel(currentAlert.courseId),
        })
      : this.i18n.t('admin.alerts.notifyModal.globalSubtitle');
  });

  /** Formatted indicator metric value with unit. */
  readonly metricValue = computed<string>(() => {
    // t() does not read the language: reading it here re-words the unit on a switch.
    this.i18n.lang();
    const currentAlert = this.alert();
    if (!currentAlert) {
      return '';
    }
    return valueWithUnit(this.i18n, currentAlert.indicator, currentAlert.currentValue);
  });

  /**
   * Final list of affected students shown on screen.
   * Resolves names using UserLookupService and strictly never renders raw UUIDs (CA2).
   */
  readonly affectedStudentsList = computed<AffectedStudentItem[]>(() => {
    const explicit = this.affectedStudents();
    if (explicit) {
      return explicit;
    }

    this.i18n.lang();
    const loaded = this.loadedStudents();
    const resolvedUsers = this.userLookup.users();

    return loaded.map(student => {
      const user = resolvedUsers.get(student.studentId);
      const name = user
        ? `${user.firstNames} ${user.lastNames}`.trim()
        : this.i18n.t('admin.alerts.notifyModal.studentFallback');

      let riskTone: ArcadeTone = 'neutral';
      let riskLabel = this.i18n.t('admin.alerts.notifyModal.risk.active');

      if (student.riskLevel === 'RED') {
        riskTone = 'danger';
        riskLabel = this.i18n.t('admin.alerts.notifyModal.risk.high');
      } else if (student.riskLevel === 'YELLOW') {
        riskTone = 'gold';
        riskLabel = this.i18n.t('admin.alerts.notifyModal.risk.medium');
      } else if (student.failed > 0) {
        riskTone = 'gold';
        riskLabel = this.i18n.t(
          `admin.alerts.notifyModal.risk.${student.failed === 1 ? 'failuresOne' : 'failuresMany'}`,
          { count: student.failed },
        );
      }

      return {
        id: student.studentId,
        name,
        riskTone,
        riskLabel,
      };
    });
  });

  constructor() {
    effect(() => {
      if (this.open()) {
        this.reason.set('');
        const currentAlert = this.alert();
        const explicit = this.affectedStudents();

        if (!explicit && currentAlert?.courseId) {
          this.fetchCohortStudents(currentAlert.courseId, currentAlert);
        } else {
          this.loadedStudents.set([]);
          this.isLoadingStudents.set(false);
          this.studentsLoadFailed.set(false);
        }
      }
    });
  }

  /** "Reintentar" after the students of the course could not be read. */
  retryStudents(): void {
    const currentAlert = this.alert();
    if (currentAlert?.courseId) {
      this.fetchCohortStudents(currentAlert.courseId, currentAlert);
    }
  }

  /**
   * Loads the student activity roster for the alert's course and triggers name lookups.
   */
  private fetchCohortStudents(courseId: string, currentAlert: Alert): void {
    this.isLoadingStudents.set(true);
    this.studentsLoadFailed.set(false);
    const endpoint = `/backoffice/reports/courses/${encodeURIComponent(courseId)}/teacher`;

    this.http
      .get<TeacherPanelResponse>(endpoint, {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .subscribe({
        next: panel => {
          this.isLoadingStudents.set(false);
          const summaries: StudentActivitySummary[] = panel.students ?? [];
          let filtered = summaries;

          if (currentAlert.indicator === 'HIGH_RISK_STUDENTS_RATE') {
            const highRisk = summaries.filter(s => s.riskLevel === 'RED');
            if (highRisk.length > 0) {
              filtered = highRisk;
            }
          } else if (currentAlert.indicator === 'FAILURE_RATE') {
            const withFailures = summaries.filter(s => s.failed > 0);
            if (withFailures.length > 0) {
              filtered = withFailures;
            }
          }

          const items: InternalStudentActivity[] = filtered.map(s => ({
            studentId: s.studentId,
            riskLevel: s.riskLevel,
            failed: s.failed,
          }));

          this.loadedStudents.set(items);
          this.userLookup.request(items.map(i => i.studentId));
        },
        error: () => {
          this.isLoadingStudents.set(false);
          this.loadedStudents.set([]);
          this.studentsLoadFailed.set(true);
        },
      });
  }

  /** Submits the notification confirmation payload. */
  submit(): void {
    const currentAlert = this.alert();
    if (!currentAlert || !this.canSend()) {
      return;
    }

    const students = this.affectedStudentsList();
    const studentIds = students.length > 0 ? students.map(s => s.id) : undefined;
    const trimmedReason = this.reason().trim();

    this.confirmed.emit({
      studentIds,
      reason: trimmedReason || undefined,
    });
  }

  /** Closes the modal unless a submission is in flight. */
  close(): void {
    if (!this.sending()) {
      this.closed.emit();
    }
  }
}

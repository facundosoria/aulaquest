import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericButton, GenericCallout, GenericCalloutTone } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  ENROLLMENT_NOTICE_KEYS,
  EnrollmentStatus,
} from '../../data-access/enrollment-notice.models';

/**
 * Presentational component to notify the student about course enrollment status (US-1036 · Task #1041).
 *
 * Scenarios:
 * - `not-enrolled`: The student is not enrolled in the course. Displays a polite,
 *   clear message explaining that the marketplace is restricted to students taking the course (CA2).
 * - `verification-unavailable`: Course service was unavailable or timed out. Informs the student
 *   that verification failed and allows retrying without deducting funds or making reservations (CA3).
 */
@Component({
  selector: 'app-course-enrollment-notice',
  standalone: true,
  imports: [GenericCallout, GenericButton, TPipe],
  template: `
    <div
      class="notice-wrapper"
      role="alert"
      [attr.aria-live]="status() === 'not-enrolled' ? 'assertive' : 'polite'"
    >
      <generic-callout [tone]="resolvedTone()" [title]="resolvedTitle()">
        <p class="notice-description">{{ resolvedMessage() }}</p>

        @if (detail()) {
          <p class="notice-detail">{{ detail() }}</p>
        }

        @if (isRetryable()) {
          <div class="notice-actions">
            <generic-button variant="ghost" size="sm" (click)="onRetryClick()">
              {{ retryLabel() ?? ('marketplace.errors.enrollment.RETRY' | t) }}
            </generic-button>
          </div>
        }
      </generic-callout>
    </div>
  `,
  styleUrl: './course-enrollment-notice.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseEnrollmentNoticeComponent {
  private readonly i18n = inject(I18nPort);

  /** The enrollment status to communicate. */
  readonly status = input.required<EnrollmentStatus>();

  /** Optional custom title override. */
  readonly title = input<string>();

  /** Optional custom explanation message override. */
  readonly message = input<string>();

  /** Optional detail string (e.g. backend Problem Details detail). */
  readonly detail = input<string>();

  /** Optional name of the course to personalize the copy. */
  readonly courseName = input<string>();

  /** Label for the retry button. */
  readonly retryLabel = input<string>();

  /** Explicit flag to force-enable retry even if status is not-enrolled. */
  readonly retryable = input<boolean | undefined>(undefined);

  /** Emitted when the student clicks the retry button. */
  readonly retry = output<void>();

  /** Determines the alert tone: red for not-enrolled, gold for service unavailable. */
  protected readonly resolvedTone = computed<GenericCalloutTone>(() => {
    return this.status() === 'not-enrolled' ? 'red' : 'gold';
  });

  /** Resolves the headline displayed in the callout. */
  protected readonly resolvedTitle = computed<string>(() => {
    const customTitle = this.title();
    if (customTitle) {
      return customTitle;
    }
    this.i18n.lang();
    return this.i18n.t(
      this.status() === 'not-enrolled'
        ? ENROLLMENT_NOTICE_KEYS.NOT_ENROLLED_TITLE
        : ENROLLMENT_NOTICE_KEYS.UNAVAILABLE_TITLE,
    );
  });

  /** Resolves the user-facing explanation in the active language. */
  protected readonly resolvedMessage = computed<string>(() => {
    const customMessage = this.message();
    if (customMessage) {
      return customMessage;
    }

    this.i18n.lang();
    const course = this.courseName();
    if (this.status() === 'not-enrolled') {
      return course
        ? this.i18n.t('marketplace.errors.enrollment.NOT_ENROLLED_COURSE', { course })
        : this.i18n.t(ENROLLMENT_NOTICE_KEYS.NOT_ENROLLED_DESCRIPTION);
    }

    return this.i18n.t(ENROLLMENT_NOTICE_KEYS.UNAVAILABLE_DESCRIPTION);
  });

  /** Determines whether the retry action should be shown. */
  protected readonly isRetryable = computed<boolean>(() => {
    const explicit = this.retryable();
    if (explicit !== undefined) {
      return explicit;
    }
    return this.status() === 'verification-unavailable';
  });

  protected onRetryClick(): void {
    this.retry.emit();
  }
}

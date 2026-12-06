import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { Router } from '@angular/router';

import { GenericButton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PermissionsService } from '../../../../../../core/services/permissions.service';

/**
 * The teacher entry point to the review of an attempt from the submission tracking (DSH-001, Q4).
 * It opens the teacher review, where the delivery and the telemetry of the attempt are tabs. It is
 * only rendered for a caller with the `viewAttemptEvidence` capability, so a student never sees
 * it. Hiding the control is UX, not authorization: the backend enforces TML-021.
 */
@Component({
  selector: 'app-evidence-entry-link',
  imports: [GenericButton, TPipe],
  template: `
    @if (canReview()) {
      <generic-button variant="ghost" size="sm" [ariaLabel]="ariaLabel()" (click)="openReview()">
        {{ 'submissionTracking.viewDelivery' | t }}
      </generic-button>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceEntryLinkComponent {
  /** The attempt whose delivery is reviewed. */
  readonly intentoId = input.required<string>();

  /** The challenge of the attempt, which the review needs to read it from Motor. */
  readonly challengeId = input.required<string>();

  /** The cohort the tracking was opened for, so the review can go back to it. */
  readonly cohortId = input<string>();

  /** Optional student name that names the reviewed attempt in the accessible name. */
  readonly label = input<string>();

  private readonly router = inject(Router);
  private readonly permissions = inject(PermissionsService);
  private readonly i18n = inject(I18nPort);

  /**
   * Accessible name of the control; `undefined` when no label was given, so the
   * button keeps its plain text as the name.
   */
  readonly ariaLabel = computed<string | undefined>(() => {
    const label = this.label();
    return label ? this.i18n.t('submissionTracking.viewDeliveryFor', { label }) : undefined;
  });

  /** Navigates to the teacher review of the attempt. Names never travel in the URL. */
  openReview(): void {
    void this.router.navigate(['/challenges/practical/attempts', this.intentoId(), 'review'], {
      queryParams: { challengeId: this.challengeId(), cohortId: this.cohortId() },
    });
  }

  /**
   * Whether the caller may review evidence. It reads the capability, never a role
   * directly.
   * @returns true when the link must be shown
   */
  canReview(): boolean {
    return this.permissions.can('viewAttemptEvidence');
  }
}

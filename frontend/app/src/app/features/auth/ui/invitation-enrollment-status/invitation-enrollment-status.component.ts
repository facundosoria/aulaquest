import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericProgress,
  GenericSpinner,
  GenericStatusIcon,
  GenericText,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

type EnrollmentPhase = 'waiting' | 'done' | 'timeout' | 'unreachable';

/** Presentational status and recovery actions for an invitation enrollment wait. */
@Component({
  selector: 'app-invitation-enrollment-status',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericProgress,
    GenericSpinner,
    GenericStatusIcon,
    GenericText,
    GenericTitle,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './invitation-enrollment-status.component.html',
  styleUrl: './invitation-enrollment-status.component.css',
})
export class InvitationEnrollmentStatusComponent {
  readonly phase = input.required<EnrollmentPhase>();
  readonly courseName = input.required<string>();
  readonly elapsedMs = input.required<number>();
  readonly timeoutMs = input.required<number>();
  readonly retry = output<void>();
  readonly goHome = output<void>();

  private readonly i18n = inject(I18nPort);

  protected readonly waitingMessage = computed(() => {
    this.i18n.lang();
    const courseName = this.courseName();
    return courseName
      ? this.i18n.t('invitation.redeem.enrolling.message', { courseName })
      : this.i18n.t('invitation.redeem.enrolling.messageNoCourse');
  });

  protected readonly doneTitle = computed(() => {
    this.i18n.lang();
    const courseName = this.courseName();
    return courseName
      ? this.i18n.t('invitation.redeem.enrolling.doneTitle', { courseName })
      : this.i18n.t('invitation.redeem.enrolling.doneTitleNoCourse');
  });

  protected readonly progressValue = computed(() =>
    Math.min(Math.max(0, this.elapsedMs()), Math.max(0, this.timeoutMs())),
  );
}

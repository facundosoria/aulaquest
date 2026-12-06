import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericModal, GenericTextarea } from '@2026-p4-fe/ui';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';

/**
 * Decision taken from the modal: approve or reject a pending enrollment, or
 * withdraw (dar de baja) a validated one.
 */
export type EnrollmentDecisionMode = 'approve' | 'reject' | 'withdraw';

/**
 * Modal to approve by exception or reject a pending enrollment request, or to
 * withdraw a validated enrollment. The backend requires a mandatory, non-blank
 * reason for every decision.
 */
@Component({
  selector: 'app-enrollment-decision-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericModal,
    GenericTextarea,
    TPipe,
  ],
  template: `
    <generic-modal
      [closeLabel]="'common.actions.close' | t"
      [open]="true"
      [title]="'courses.decisionModal.titles.' + mode() | t"
      [subtitle]="'courses.decisionModal.subtitles.' + mode() | t"
      size="md"
      [dismissable]="!submitting()"
      (closed)="cancelled.emit()"
    >
      <form class="form" (submit)="submit($event)" novalidate>
        @if (requestError()) {
          <generic-callout tone="danger" [title]="'courses.decisionModal.errorTitle' | t">
            <p>{{ requestError() }}</p>
          </generic-callout>
        }

        <generic-textarea
          [label]="'courses.decisionModal.reason' | t"
          [placeholder]="'courses.decisionModal.reasonPlaceholder' | t"
          [rows]="4"
          [showCount]="true"
          [maxLength]="500"
          [error]="reasonError()"
          [disabled]="submitting()"
          [(value)]="reason"
        />

        <div class="actions">
          <generic-button
            type="button"
            variant="ghost"
            [disabled]="submitting()"
            (click)="cancelled.emit()"
          >
            {{ 'courses.common.cancel' | t }}
          </generic-button>
          <generic-button
            type="submit"
            [variant]="mode() === 'approve' ? 'success' : 'danger'"
            [disabled]="submitting()"
          >
            {{
              (submitting() ? 'courses.common.saving' : 'courses.decisionModal.confirm.' + mode())
                | t
            }}
          </generic-button>
        </div>
      </form>
    </generic-modal>
  `,
  styles: `
    .form {
      display: grid;
      gap: 1rem;
    }

    .form p {
      margin: 0;
    }

    .actions {
      display: flex;
      justify-content: flex-end;
      gap: 0.75rem;
      padding-top: 0.5rem;
    }

    @media (max-width: 32rem) {
      .actions {
        flex-direction: column-reverse;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EnrollmentDecisionModalComponent {
  /** Whether this modal approves by exception or rejects the request. */
  readonly mode = input.required<EnrollmentDecisionMode>();
  readonly submitting = input(false);
  readonly requestError = input('');
  readonly confirmed = output<string>();
  readonly cancelled = output<void>();

  private readonly i18n = inject(I18nPort);

  readonly reason = signal('');
  readonly hasSubmitted = signal(false);

  readonly reasonError = computed(() => {
    if (!this.hasSubmitted()) return '';
    this.i18n.lang();
    return this.reason().trim() ? '' : this.i18n.t('courses.decisionModal.reasonRequired');
  });

  submit(event: SubmitEvent): void {
    event.preventDefault();
    this.hasSubmitted.set(true);
    if (this.reasonError()) return;
    this.confirmed.emit(this.reason().trim());
  }
}

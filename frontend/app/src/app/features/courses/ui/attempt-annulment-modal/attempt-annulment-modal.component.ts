import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericModal, GenericTextarea } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';

/** The attempt and challenge a professor is about to cancel. */
export interface AttemptAnnulmentTarget {
  readonly challengeId: string;
  readonly challengeTitle: string;
  readonly attemptId: string;
  readonly attemptTitle: string;
}

/**
 * Staff confirmation for cancelling one open attempt. The Motor requires a reason and closes the
 * attempt as `CANCELLED`: it is a compensating closure, so already-granted rewards are kept.
 */
@Component({
  selector: 'app-attempt-annulment-modal',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericModal,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-modal
      [closeLabel]="'common.actions.close' | t"
      [open]="true"
      [title]="'courses.grades.annul.title' | t"
      [subtitle]="
        'courses.grades.annul.subtitle'
          | t: { challenge: target().challengeTitle, attempt: target().attemptTitle }
      "
      size="md"
      [dismissable]="!submitting()"
      (closed)="cancelled.emit()"
    >
      <form class="form" (submit)="submit($event)" novalidate>
        @if (requestError()) {
          <generic-callout tone="danger" [title]="'courses.grades.annul.errorTitle' | t">
            <p>{{ requestError() }}</p>
          </generic-callout>
        }

        <p class="warning">{{ 'courses.grades.annul.warning' | t }}</p>

        <generic-textarea
          [label]="'courses.grades.annul.reason' | t"
          [placeholder]="'courses.grades.annul.reasonPlaceholder' | t"
          [required]="true"
          [rows]="4"
          [error]="reasonError()"
          [disabled]="submitting()"
          [(value)]="reason"
        />

        <div class="actions">
          <generic-button
            type="button"
            variant="ghost"
            cdkFocusInitial
            [disabled]="submitting()"
            (click)="cancelled.emit()"
          >
            {{ 'courses.common.cancel' | t }}
          </generic-button>
          <generic-button type="submit" variant="danger" [disabled]="submitting()">
            {{
              (submitting() ? 'courses.grades.annul.cancelling' : 'courses.grades.annul.confirm')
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
      gap: var(--space-3);
    }

    .form p {
      margin: 0;
    }

    .warning {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-ui);
    }

    .actions {
      display: flex;
      justify-content: flex-end;
      gap: var(--space-3);
      padding-top: var(--space-2);
    }

    @media (max-width: 32rem) {
      .actions {
        flex-direction: column-reverse;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptAnnulmentModalComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly target = input.required<AttemptAnnulmentTarget>();
  readonly submitting = input(false);
  readonly requestError = input('');
  readonly confirmed = output<string>();
  readonly cancelled = output<void>();

  readonly reason = signal('');
  private readonly submitted = signal(false);

  readonly reasonError = computed(() => {
    if (!this.submitted()) return '';
    this.i18n.lang();
    return this.reason().trim() ? '' : this.i18n.t('courses.grades.annul.reasonRequired');
  });

  submit(event: SubmitEvent): void {
    event.preventDefault();
    if (this.submitting()) return;
    this.submitted.set(true);
    if (this.reasonError()) {
      afterNextRender(
        () => this.host.nativeElement.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus(),
        { injector: this.injector },
      );
      return;
    }
    this.confirmed.emit(this.reason().trim());
  }
}

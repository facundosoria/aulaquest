import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';

import { GenericButton, GenericCallout, GenericIcon, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';

/**
 * Tells the student they ran out of lives, right after an attempt, and offers the two ways out:
 * the recovery node of the course or the roadmap of the unit. It is a dialog, not a toast, because
 * the student has to decide something before continuing.
 */
@Component({
  selector: 'app-out-of-lives-modal',
  imports: [TPipe, GenericButton, GenericCallout, GenericIcon, GenericModal, OverlayFocusDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './out-of-lives-modal.component.css',
  template: `
    <!-- md, not sm: the footer of a 400 px dialog is too narrow for the two actions side by side. -->
    <generic-modal
      size="md"
      [open]="openState()"
      [closeLabel]="'common.actions.close' | t"
      [ariaLabel]="'outOfLives.title' | t"
      (openChange)="onOpenChange($event)"
    >
      <generic-callout tone="danger" [live]="true">
        <h2 class="out-of-lives-title">
          <generic-icon name="heart-empty" [size]="24" />
          {{ 'outOfLives.title' | t }}
        </h2>
        <p class="out-of-lives-body">{{ 'outOfLives.body' | t }}</p>
        <p class="out-of-lives-hint">
          {{ (hasRecovery() ? 'outOfLives.recoveryHint' : 'outOfLives.noRecovery') | t }}
        </p>
      </generic-callout>
      <div footer class="out-of-lives-actions">
        @if (hasRecovery()) {
          <generic-button variant="secondary" (click)="goToRecovery.emit()">
            {{ 'outOfLives.goToRecovery' | t }}
          </generic-button>
        }
        <generic-button variant="primary" (click)="backToRoadmap.emit()">
          {{ 'outOfLives.backToRoadmap' | t }}
        </generic-button>
      </div>
    </generic-modal>
  `,
})
export class OutOfLivesModalComponent {
  /** Whether the roadmap has a recovery node to offer; without one, only the way back is shown. */
  readonly hasRecovery = input(false);
  /** The dialog is dismissed (close button, Esc or the backdrop): the student keeps browsing. */
  readonly dismissed = output<void>();
  /** The student wants the recovery node of the course. */
  readonly goToRecovery = output<void>();
  /** The student wants the roadmap of the unit (the same 3D section they came from). */
  readonly backToRoadmap = output<void>();

  protected readonly openState = signal(true);

  /** The kit closes itself; the host unmounts the dialog so it is not reopened by a re-render. */
  protected onOpenChange(open: boolean): void {
    this.openState.set(open);
    if (!open) this.dismissed.emit();
  }
}

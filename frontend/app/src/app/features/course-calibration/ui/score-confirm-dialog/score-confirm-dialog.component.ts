import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';

/** One reference score the batch would move by more than the threshold, numbered as the cards. */
export interface ScoreChangeToConfirm {
  /** The case's number on its card (from 1), or null when the server does not say which case. */
  number: number | null;
  dimension: string;
  original: number;
  proposed: number;
  difference: number;
}

/**
 * Asks the teacher to confirm the big changes of a batch before it is applied. The edits stay in
 * the page while it is open: cancelling only closes it.
 */
@Component({
  selector: 'app-score-confirm-dialog',
  imports: [GenericButton, GenericModal, OverlayFocusDirective, TPipe],
  templateUrl: './score-confirm-dialog.component.html',
  styleUrl: './score-confirm-dialog.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ScoreConfirmDialogComponent {
  readonly open = input(false);
  readonly differences = input<readonly ScoreChangeToConfirm[]>([]);
  /** The batch is being sent: the confirmation cannot be sent twice. */
  readonly busy = input(false);

  readonly confirm = output<void>();
  readonly cancelled = output<void>();

  /** Closing the dialog (Escape, the close button) is the same as cancelling. */
  onOpenChange(open: boolean): void {
    if (!open && !this.busy()) this.cancelled.emit();
  }
}

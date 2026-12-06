import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/** Where the "retry the AI now" request stands. */
export type AiRetryState = 'idle' | 'done' | 'error';

/**
 * While the AI part of a correction is still pending, a way for the teacher to ask for another
 * attempt right now. A student never sees this block: the page only draws it in teacher mode.
 */
@Component({
  selector: 'app-ai-grading-status',
  imports: [GenericButton, GenericCallout, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './ai-grading-status.component.html',
  styleUrl: './ai-grading-status.component.css',
})
export class AiGradingStatusComponent {
  /** Whether some AI criterion is still pending or waiting for review, so a retry makes sense. */
  readonly canRetry = input(false);
  readonly busy = input(false);
  readonly state = input<AiRetryState>('idle');

  readonly retry = output<void>();
}

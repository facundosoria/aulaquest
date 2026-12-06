import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  EvaluatorChangeNotice,
  EvaluatorNoticeDecision,
} from '../../data-access/evaluator-change-notice-api';

let nextId = 0;

/**
 * Tells the teacher that the admin changed the evaluator model, which one the course keeps, and
 * lets them keep it or switch and calibrate. Without write access it only informs.
 */
@Component({
  selector: 'app-evaluator-change-notice',
  imports: [GenericButton, GenericCallout, TPipe],
  templateUrl: './evaluator-change-notice.component.html',
  styleUrl: './evaluator-change-notice.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvaluatorChangeNoticeComponent {
  readonly notice = input.required<EvaluatorChangeNotice>();
  /** Whether the person can answer; otherwise the notice shows no buttons. */
  readonly canDecide = input(false);
  /** The decision being saved, or null; both buttons wait while one is saved. */
  readonly busy = input<EvaluatorNoticeDecision | null>(null);
  /** i18n key of a refused decision the notice stays up for, or null. */
  readonly error = input<string | null>(null);

  readonly keep = output<void>();
  readonly switchModel = output<void>();

  /** Ties the switch button to the sentence that says what switching means until activation. */
  readonly hintId = `evaluator-change-notice-hint-${nextId++}`;
}

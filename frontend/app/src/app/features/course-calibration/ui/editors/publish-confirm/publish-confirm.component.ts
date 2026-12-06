import { ChangeDetectionStrategy, Component, input, model, output } from '@angular/core';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/**
 * Confirms publishing a rubric or Golden Set version while the course has an active calibration:
 * publishing suspends it, so the teacher must recalibrate and the evaluator waits until then.
 * It is the only confirmation of the editors (a blocking decision with a consequence).
 */
@Component({
  selector: 'app-publish-confirm',
  imports: [GenericConfirmModal, TPipe],
  templateUrl: './publish-confirm.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PublishConfirmComponent {
  readonly open = model(false);
  /** Which version is being published, for the title ("rúbrica" or "Golden Set"). */
  readonly subject = input.required<string>();
  readonly confirmed = output<void>();
}

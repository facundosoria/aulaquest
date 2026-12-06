import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButton, GenericSpinner } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { GradingKeyView } from '../../data-access/grading-key';

/**
 * "Corrige: tu key (modelo)": which key grades the AI criteria of the plan, with the button that
 * opens the drawer to use or change the key of the teacher. A teacher who cannot edit the course
 * sees the line without the button.
 */
@Component({
  selector: 'app-grading-key-chip',
  imports: [GenericButton, GenericSpinner, TPipe],
  templateUrl: './grading-key-chip.component.html',
  styleUrl: './grading-key-chip.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingKeyChipComponent {
  /** The key that grades now; null while it is read or when it could not be. */
  readonly key = input<GradingKeyView | null>(null);
  readonly loading = input(false);
  readonly failed = input(false);
  /** Whether the teacher may use their key in the course (edit permission). */
  readonly editable = input(false);

  /** The teacher asked to use or change their key. */
  readonly manage = output<void>();

  /** `personal` is the only one that offers "Cambiar": the others offer "Usar mi key". */
  protected readonly hasOwnKey = computed(() => this.key()?.kind === 'personal');
}

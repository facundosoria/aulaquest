import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericBadge, GenericButton, GenericIcon, GenericInput } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { AUTHORING_LIMITS } from '../../data-access/rubric-authoring.models';

/**
 * The name of the rubric. A new name is typed and confirmed (with the check or Enter) and then
 * stays fixed with a pencil to edit it; the next version of a rubric keeps its name, with a lock.
 */
@Component({
  selector: 'app-rubric-name-field',
  imports: [GenericBadge, GenericButton, GenericIcon, GenericInput, TPipe],
  templateUrl: './rubric-name-field.component.html',
  styleUrl: './rubric-name-field.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(keydown.enter)': 'onEnter($event)' },
})
export class RubricNameFieldComponent {
  readonly name = input.required<string>();
  readonly locked = input(false);
  /** The version this one will be, when the name is fixed (next version of a rubric). */
  readonly fixedVersion = input<number | null>(null);
  /** Why the name cannot be confirmed, already translated; shown only after trying. */
  readonly error = input('');
  readonly nameChange = output<string>();
  readonly confirm = output<void>();
  readonly editName = output<void>();

  protected readonly max = AUTHORING_LIMITS.rubricNameMax;

  protected onEnter(event: Event): void {
    if (this.locked() || this.fixedVersion() !== null) return;
    event.preventDefault();
    this.confirm.emit();
  }
}

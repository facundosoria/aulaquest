import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { PopoverPlacement } from '@2026-p4-fe/ui';

import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { FieldHelpService, HelpField } from '../../data-access/field-help.service';

/**
 * Small information button next to a field label. It opens the same help pop as a concept hint:
 * it stays inside the page, closes with its cross or Escape, and shows what the field does, when to
 * use it and what it risks as separate steps.
 */
@Component({
  selector: 'app-field-help',
  imports: [HelpHintComponent],
  templateUrl: './field-help.component.html',
  styleUrl: './field-help.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FieldHelpComponent {
  private readonly help = inject(FieldHelpService);

  /** Field the help explains. */
  readonly field = input.required<HelpField>();
  /** Side the help opens on; a field at the left edge of the screen needs `right`. */
  readonly placement = input<PopoverPlacement>('left');

  protected readonly title = computed(() => this.help.name(this.field()));
  /**
   * Already translated text added as a last step while it is not empty (e.g. a condition that only
   * applies at the moment). The marker stays the same; only its steps change.
   */
  readonly extraStep = input('');
  protected readonly steps = computed(() => {
    const steps = this.help.steps(this.field());
    const extra = this.extraStep();
    return extra ? [...steps, extra] : steps;
  });
  protected readonly label = computed(() => this.help.label(this.field()));
}

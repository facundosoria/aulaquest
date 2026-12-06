import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericCallout, GenericConfirmModal } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';

/**
 * "Quitar proveedor": the only destructive confirmation of the screen, so it is a modal. While a
 * function uses the provider it offers "Ir a Funciones" instead of removing.
 */
@Component({
  selector: 'app-llm-remove-provider-modal',
  imports: [GenericCallout, GenericConfirmModal, TPipe],
  templateUrl: './llm-remove-provider-modal.component.html',
  styleUrl: './llm-remove-provider-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmRemoveProviderModalComponent {
  readonly name = input.required<string>();
  readonly protocolName = input.required<string>();
  /** Who uses it ("TUTOR · principal"...); empty when it can be removed. */
  readonly usages = input<readonly string[]>([]);
  readonly busy = input(false);
  /** Replaces the text under the title when the host removes something else; null keeps it. */
  readonly body = input<string | null>(null);

  readonly closed = output<void>();
  readonly confirmed = output<void>();
  readonly goToModels = output<void>();

  /** Text of the confirm button: go to the models while in use, else remove (or removing). */
  protected readonly confirmLabelKey = computed(() => {
    if (this.usages().length) return 'admin.llm.providers.remove.goToModels';
    return this.busy() ? 'admin.llm.providers.remove.removing' : 'admin.llm.providers.card.remove';
  });

  /** The confirm button goes to the models while a function uses the provider, else removes it. */
  protected confirm(): void {
    if (this.usages().length) this.goToModels.emit();
    else this.confirmed.emit();
  }
}

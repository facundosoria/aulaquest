import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../core/i18n';
import { ToastService } from '../../../core/services/toast.service';

/**
 * Copies `text` to the clipboard and confirms with a toast. One button for every
 * place that copies a value (invitation codes, audit traces, ...).
 */
@Component({
  selector: 'app-copy-button',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton],
  template: `
    <generic-button
      variant="ghost"
      size="sm"
      [ariaLabel]="ariaLabel() || label()"
      (click)="copy($event)"
    >
      {{ label() }}
    </generic-button>
  `,
})
export class CopyButtonComponent {
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  /** Value to copy. */
  readonly text = input.required<string>();
  /** Button text. */
  readonly label = input('Copiar');
  /** Accessible name when the label alone is ambiguous, e.g. "Copiar código de invitación". */
  readonly ariaLabel = input('');
  /** Toast shown after copying. */
  readonly copiedMessage = input('Copiado');

  /** Writes to the clipboard; an unavailable or refused clipboard shows an error toast. */
  async copy(event?: Event): Promise<void> {
    event?.stopPropagation();
    try {
      await navigator.clipboard.writeText(this.text());
      this.toast.success(this.copiedMessage());
    } catch {
      this.toast.error(this.i18n.t('common.clipboard.copyFailed'));
    }
  }
}

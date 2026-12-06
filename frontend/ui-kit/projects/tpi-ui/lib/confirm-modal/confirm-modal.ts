import {
  afterRenderEffect,
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  ElementRef,
  booleanAttribute,
  inject,
  input,
  model,
  output,
  viewChild,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericButton } from '../button/button';
import { useDialogFocus } from '../modal/dialog-focus';

/**
 * Small blocking dialog to confirm one important action, such as deleting something or discarding
 * changes. It is an `alertdialog`: the title and the message are read when it opens, the focus
 * lands on the safe button, and it only closes through its two buttons or Esc, never by clicking
 * outside. For anything longer than a question, use `generic-modal`.
 *
 * @example
 * ```html
 * <generic-confirm-modal
 *   [(open)]="confirming"
 *   title="Eliminar entrega"
 *   message="Se borra la entrega y su corrección. No se puede deshacer."
 *   confirmLabel="Eliminar"
 *   destructive
 *   (confirmed)="remove()"
 * />
 * ```
 */
@Component({
  selector: 'generic-confirm-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton],
  templateUrl: './confirm-modal.html',
  styleUrl: './confirm-modal.css',
  host: {
    '(document:keydown.escape)': 'cancel()',
  },
})
export class GenericConfirmModal {
  /** Two-way open state. */
  readonly open = model(false);
  /** Question or statement of the action, e.g. "Eliminar entrega". Also the dialog's name. */
  readonly title = input.required<string>();
  /** What happens if the user confirms. Rich content can be projected instead or as well. */
  readonly message = input('');
  /** Text of the confirm button. */
  readonly confirmLabel = input('Confirmar');
  /** Text of the cancel button. */
  readonly cancelLabel = input('Cancelar');
  /**
   * Marks the action as destructive or irreversible: the confirm button is red and the focus
   * starts on the cancel button, so Enter does not confirm by accident.
   */
  readonly destructive = input(false, { transform: booleanAttribute });
  /** Whether confirming closes the dialog before emitting; disable for async validation or saving. */
  readonly closeOnConfirm = input(true, { transform: booleanAttribute });
  /** Prevents confirming while a required field is invalid or an action is in progress. */
  readonly confirmDisabled = input(false, { transform: booleanAttribute });
  /** Prevents cancellation by button or Esc while an action must finish. */
  readonly cancelDisabled = input(false, { transform: booleanAttribute });

  /** Emits when the user confirms; the dialog closes only when `closeOnConfirm` is true. */
  readonly confirmed = output<void>();
  /** Emits when the user cancels with the button or Esc unless `cancelDisabled` is true. */
  readonly cancelled = output<void>();

  /** Ids that name and describe the dialog for assistive technology. */
  readonly titleId = uniqueId('generic-confirm-modal-title');
  readonly messageId = uniqueId('generic-confirm-modal-message');

  private readonly document = inject(DOCUMENT);
  private readonly panel = viewChild<ElementRef<HTMLElement>>('panel');

  constructor() {
    useDialogFocus(this.panel);
    // A button that gets disabled while it has the focus (a save in progress) drops it to the
    // page behind the dialog. Move it to the first enabled button, else to the dialog itself.
    afterRenderEffect(() => {
      this.confirmDisabled();
      this.cancelDisabled();
      const panel = this.panel()?.nativeElement;
      if (!panel) return;
      const active = this.document.activeElement as HTMLElement | null;
      const lost =
        !active ||
        active === this.document.body ||
        (panel.contains(active) && active.matches(':disabled'));
      if (lost) (panel.querySelector<HTMLElement>('button:not(:disabled)') ?? panel).focus();
    });
  }

  /** Emits `confirmed` (unless disabled) and closes the dialog when `closeOnConfirm` is true. */
  confirm(): void {
    if (!this.open() || this.confirmDisabled()) return;
    if (this.closeOnConfirm()) this.open.set(false);
    this.confirmed.emit();
  }

  /** Closes and emits `cancelled`. */
  cancel(): void {
    if (!this.open() || this.cancelDisabled()) return;
    this.open.set(false);
    this.cancelled.emit();
  }
}

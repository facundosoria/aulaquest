import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { GenericStatusIcon } from '../status-icon/status-icon';
import { ToastService } from './toast.service';
import type { GenericToastData } from './toast.models';

/**
 * Outlet that renders the toasts queued in `ToastService`.
 *
 * Place it once in the app shell.
 *
 * @example
 * ```html
 * <generic-toast />
 * ```
 */
@Component({
  selector: 'generic-toast',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './toast.html',
  styleUrl: './toast.css',
  imports: [GenericStatusIcon],
})
export class GenericToast {
  /** Service providing the toast queue. */
  readonly toast = inject(ToastService);
  /** Accessible label for the toast region. */
  readonly regionLabel = input('Notificaciones');
  /** Accessible label for each toast dismiss button. */
  readonly dismissLabel = input('Cerrar aviso');

  /** Runs the action of a toast and then dismisses it. */
  protected runAction(item: GenericToastData): void {
    item.action?.handler();
    this.toast.dismiss(item.id);
  }

  private hovered = false;
  private focused = false;

  /** Pauses the countdowns while the pointer is over the toasts. */
  protected onHover(hovered: boolean): void {
    this.hovered = hovered;
    this.syncPause();
  }

  /** Pauses the countdowns while the focus is inside the toasts (e.g. on a close button). */
  protected onFocusChange(event: FocusEvent, focused: boolean): void {
    const container = event.currentTarget as HTMLElement;
    this.focused = focused || container.contains(event.relatedTarget as Node | null);
    this.syncPause();
  }

  private syncPause(): void {
    if (this.hovered || this.focused) this.toast.pause();
    else this.toast.resume();
  }
}

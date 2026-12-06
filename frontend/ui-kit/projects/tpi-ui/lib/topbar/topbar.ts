import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { GenericIcon } from '../icon/icon';
import { GenericIconButton } from '../icon-button/icon-button';
import { unreadCountText } from './unread-count';

/**
 * Slim bar above the page content, for use next to a `generic-sidebar`: the page context on the
 * left (usually a `generic-breadcrumb`) and, on the right, the notifications and messages buttons
 * with an unread counter, followed by whatever is projected in `[end]`, usually the
 * `generic-account-menu`. It carries no brand, links or theme toggles, so it only takes one row.
 *
 * @example
 * ```html
 * <generic-topbar [notifications]="3" [messages]="0" (notificationsClick)="openInbox()">
 *   <generic-breadcrumb [items]="trail" />
 *   <generic-account-menu end compact [user]="user">…</generic-account-menu>
 * </generic-topbar>
 * ```
 */
@Component({
  selector: 'generic-topbar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericIconButton],
  templateUrl: './topbar.html',
  styleUrl: './topbar.css',
})
export class GenericTopbar {
  /**
   * Unread notifications. `null` hides the bell, `0` shows it without a counter. Counts above 99
   * show as "99+".
   */
  readonly notifications = input<number | null>(null);
  /** Unread messages. `null` hides the messages button, `0` shows it without a counter. */
  readonly messages = input<number | null>(null);
  /** Accessible name of the notifications button. */
  readonly notificationsLabel = input('Notificaciones');
  /** Accessible name of the messages button. */
  readonly messagesLabel = input('Mensajes');
  /** Text appended to a button's name when it has unread items, e.g. "Mensajes, 3 sin leer". */
  readonly unreadLabel = input('sin leer');

  /** Emits when the notifications button is clicked. */
  readonly notificationsClick = output<void>();
  /** Emits when the messages button is clicked. */
  readonly messagesClick = output<void>();

  /** Accessible name of the notifications button, with the unread count when there is one. */
  readonly notificationsName = computed(() =>
    this.name(this.notificationsLabel(), this.notifications()),
  );
  /** Accessible name of the messages button, with the unread count when there is one. */
  readonly messagesName = computed(() => this.name(this.messagesLabel(), this.messages()));

  /** Text of the counter badge; empty when there is nothing to show. */
  count(value: number | null): string {
    return unreadCountText(value);
  }

  private name(label: string, value: number | null): string {
    const count = this.count(value);
    return count ? `${label}, ${count} ${this.unreadLabel()}` : label;
  }
}

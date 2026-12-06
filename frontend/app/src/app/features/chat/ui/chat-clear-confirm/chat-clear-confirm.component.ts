import { ChangeDetectionStrategy, Component, model, output } from '@angular/core';
import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Asks before clearing a conversation. Clearing hides every message only for the person who
 * clears it, from now on; the others keep seeing them. The kit modal closes itself on either answer.
 */
@Component({
  selector: 'app-chat-clear-confirm',
  standalone: true,
  imports: [GenericConfirmModal, TPipe],
  template: `
    <generic-confirm-modal
      [(open)]="open"
      [title]="'chat.clear.confirmTitle' | t"
      [message]="'chat.clear.confirmBody' | t"
      [confirmLabel]="'chat.clear.confirm' | t"
      [cancelLabel]="'chat.clear.cancel' | t"
      [destructive]="true"
      (confirmed)="confirmed.emit()"
    />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatClearConfirmComponent {
  /** Whether the confirmation is showing. */
  readonly open = model(false);
  /** The person confirmed the clear. */
  readonly confirmed = output<void>();
}

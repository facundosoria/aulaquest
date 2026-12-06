import { ChangeDetectionStrategy, Component, input, model, output } from '@angular/core';
import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Asks before blocking a person (HU-13). A block cuts the 1:1 chat both ways and can be undone
 * from the same conversation. The kit modal closes itself on either answer.
 */
@Component({
  selector: 'app-chat-block-confirm',
  standalone: true,
  imports: [GenericConfirmModal, TPipe],
  template: `
    <generic-confirm-modal
      [(open)]="open"
      [title]="'chat.block.confirmTitle' | t: { name: name() }"
      [message]="'chat.block.confirmBody' | t"
      [confirmLabel]="'chat.block.confirm' | t"
      [cancelLabel]="'chat.block.cancel' | t"
      [destructive]="true"
      (confirmed)="confirmed.emit()"
    />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatBlockConfirmComponent {
  /** Whether the confirmation is showing. */
  readonly open = model(false);
  /** Name of the person who would be blocked. */
  readonly name = input('');
  /** The person confirmed the block. */
  readonly confirmed = output<void>();
}

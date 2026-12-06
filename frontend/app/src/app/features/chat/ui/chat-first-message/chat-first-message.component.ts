import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
import { GenericButton, GenericCallout, GenericTextarea } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { CHAT_MESSAGE_MAX_LENGTH } from '../../data-access/chat.models';

/**
 * First message to someone the caller has never written to. The backend opens the request with
 * this text, so the request never travels empty. It owns no HTTP: the container sends it and
 * reports the failure back.
 */
@Component({
  selector: 'app-chat-first-message',
  standalone: true,
  imports: [GenericButton, GenericCallout, GenericTextarea, TPipe],
  template: `
    <form class="first-message" (submit)="$event.preventDefault(); submit()">
      <h3 class="first-message-title">{{ 'chat.firstMessage.title' | t: { name: name() } }}</h3>
      <p class="first-message-hint">{{ 'chat.firstMessage.hint' | t }}</p>

      <generic-textarea
        [label]="'chat.firstMessage.label' | t"
        [placeholder]="'chat.firstMessage.placeholder' | t"
        [maxLength]="maxLength"
        [showCount]="true"
        [rows]="3"
        [disabled]="busy()"
        [(value)]="text"
      />

      @if (error(); as message) {
        <generic-callout tone="danger" [title]="'chat.firstMessage.errorTitle' | t">
          <p class="first-message-error">{{ message }}</p>
        </generic-callout>
      }

      <div class="first-message-actions">
        <generic-button
          variant="ghost"
          type="button"
          [disabled]="busy()"
          (click)="cancelled.emit()"
        >
          {{ 'chat.firstMessage.cancel' | t }}
        </generic-button>
        <generic-button type="submit" class="first-message-send" [disabled]="!canSend()">
          {{ 'chat.firstMessage.send' | t }}
        </generic-button>
      </div>
    </form>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .first-message {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
      padding: var(--space-2);
    }

    .first-message-title {
      margin: 0;
      font-family: var(--font-ui);
      font-size: var(--fs-ui);
      font-weight: 700;
    }

    .first-message-hint,
    .first-message-error {
      margin: 0;
    }

    .first-message-hint {
      color: var(--text-muted);
      font-size: var(--fs-small);
    }

    .first-message-actions {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: var(--space-2);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatFirstMessageComponent {
  /** Name of the person the request goes to. */
  readonly name = input.required<string>();
  /** True while the request is being sent; the form waits. */
  readonly busy = input(false);
  /** Why the last attempt failed, in the person's language; null when nothing failed. */
  readonly error = input<string | null>(null);

  /** The person asked to send the request with this text, already trimmed. */
  readonly send = output<string>();
  /** The person gave the message up. */
  readonly cancelled = output<void>();

  readonly text = signal('');

  protected readonly maxLength = CHAT_MESSAGE_MAX_LENGTH;

  readonly canSend = computed(() => {
    const trimmed = this.text().trim();
    return !this.busy() && trimmed.length > 0 && trimmed.length <= CHAT_MESSAGE_MAX_LENGTH;
  });

  submit(): void {
    if (!this.canSend()) {
      return;
    }
    this.send.emit(this.text().trim());
  }
}

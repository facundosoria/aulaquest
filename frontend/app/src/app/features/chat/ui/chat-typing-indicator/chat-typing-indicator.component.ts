import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { TPipe } from '../../../../core/i18n';

/**
 * Says that someone else is writing. It stays in the page while nobody is, so it can open and close
 * smoothly and screen readers already know the live region when the text arrives.
 */
@Component({
  selector: 'app-chat-typing-indicator',
  standalone: true,
  imports: [TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { role: 'status', '[class.chat-typing-active]': 'active()' },
  template: `
    @if (active()) {
      <span class="chat-typing-announcement">{{ 'chat.receipt.typing' | t }}</span>
    }
    <span class="chat-typing-content" aria-hidden="true">
      <span>{{ 'chat.receipt.typing' | t }}</span>
      <span class="chat-typing-dots">
        <span class="chat-typing-dot"></span>
        <span class="chat-typing-dot"></span>
        <span class="chat-typing-dot"></span>
      </span>
    </span>
  `,
  styleUrl: './chat-typing-indicator.component.css',
})
export class ChatTypingIndicatorComponent {
  readonly active = input.required<boolean>();
}

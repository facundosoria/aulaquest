import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';

import { AssistantChatComponent } from '../../../../core/ui/assistant-chat/assistant-chat.component';
import { HelpAssistantStore } from './help-assistant.store';

/**
 * The help bot of the platform as a floating bubble of its own: shown wherever the course agent's
 * bubble is not, for every role that holds a help grant. Where the agent is on screen, the help
 * is a destination of the agent's panel instead (same conversation, kept by `HelpAssistantStore`).
 */
@Component({
  selector: 'app-help-assistant',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [AssistantChatComponent],
  template: `
    @if (help.visible()) {
      <app-assistant-chat
        [target]="help.target()"
        [(open)]="open"
        [messages]="help.messages()"
        [pending]="help.pending()"
        [sending]="help.sending()"
        [notice]="help.notice()"
        [draft]="help.draft()"
        (draftChange)="help.setDraft($event)"
        (send)="help.send()"
      />
    }
  `,
})
export class HelpAssistantComponent {
  protected readonly help = inject(HelpAssistantStore);
  protected readonly open = signal(false);
}

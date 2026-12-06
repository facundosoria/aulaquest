import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Talk prompt of the moon alien: floats over the world when a character is in talking range.
 * Only presentation: the page owns who is near and what talking opens.
 */
@Component({
  selector: 'app-hex-npc-prompt',
  imports: [GenericButton, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <aside class="npc-prompt" aria-live="polite">
      <span class="npc-prompt-icon" aria-hidden="true">{{ emoji() }}</span>
      <p class="npc-prompt-text">
        {{ 'hexWorld.promptPress' | t }}
        <kbd class="npc-prompt-key">E</kbd>
        {{ 'hexWorld.promptTalkTo' | t: { name: characterName() } }}
      </p>
      <generic-button variant="primary" size="sm" (click)="talk.emit()">
        {{ 'hexWorld.talk' | t }}
      </generic-button>
    </aside>
  `,
  styleUrl: './hex-npc-prompt.component.css',
})
export class HexNpcPromptComponent {
  /** Emoji of the nearby character. */
  readonly emoji = input.required<string>();

  /** Already translated name of the nearby character. */
  readonly characterName = input.required<string>();

  /** Emits when the student asks to talk. */
  readonly talk = output<void>();
}

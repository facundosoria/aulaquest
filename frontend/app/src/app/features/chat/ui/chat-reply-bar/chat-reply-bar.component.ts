import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericIcon, GenericIconButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/** Who the next message answers, as the bar shows it. */
export interface ChatReplyBarTarget {
  /** Name of the author; null when the roster does not know them. */
  readonly authorName: string | null;
  /** First words of the message that is answered. */
  readonly text: string;
}

/**
 * Bar above the composer while the next message answers another one: whom it answers, what they
 * wrote and a button to give the reply up. It owns no state; the container decides when it shows.
 * It is a polite live region, so a screen reader hears whom the message answers as the bar appears.
 */
@Component({
  selector: 'app-chat-reply-bar',
  standalone: true,
  imports: [GenericIcon, GenericIconButton, TPipe],
  templateUrl: './chat-reply-bar.component.html',
  styleUrl: './chat-reply-bar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatReplyBarComponent {
  readonly authorName = input<string | null>(null);
  readonly text = input('');

  /** The person gave the reply up. */
  readonly dismiss = output<void>();
}

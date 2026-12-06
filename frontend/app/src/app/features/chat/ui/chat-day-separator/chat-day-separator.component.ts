import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Names a day: the one of the messages below it in the feed, or the one being read in the header.
 */
@Component({
  selector: 'app-chat-day-separator',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <p class="chat-day">{{ label() }}</p>
  `,
  styleUrl: './chat-day-separator.component.css',
})
export class ChatDaySeparatorComponent {
  readonly label = input.required<string>();
}

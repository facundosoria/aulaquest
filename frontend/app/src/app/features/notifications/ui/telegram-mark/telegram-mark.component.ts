import { ChangeDetectionStrategy, Component } from '@angular/core';

/** The Telegram paper plane, drawn in the current text color like the social network marks. Decorative: the card title names it. */
@Component({
  selector: 'app-telegram-mark',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <svg
      class="mark"
      viewBox="0 0 24 24"
      aria-hidden="true"
      focusable="false"
      fill="none"
      stroke="currentColor"
      stroke-width="1.75"
      stroke-linecap="round"
      stroke-linejoin="round"
    >
      <path d="M15 10l-4 4l6 6l4 -16l-18 7l4 2l2 6l3 -4" />
    </svg>
  `,
  styles: `
    :host {
      display: inline-flex;
      flex-shrink: 0;
    }

    .mark {
      width: 1.5rem;
      height: 1.5rem;
    }
  `,
})
export class TelegramMarkComponent {}

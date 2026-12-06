import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * A green tick that draws itself: a circle first, then the check. It marks something that was
 * sent (an answer on a machine, the whole delivery). Under `prefers-reduced-motion` it is
 * drawn at once, with no animation. Purely decorative: whoever uses it says the same in text.
 */
@Component({
  selector: 'app-sent-check',
  template: `
    <svg
      class="check"
      viewBox="0 0 52 52"
      aria-hidden="true"
      focusable="false"
      [style.width]="size()"
      [style.height]="size()"
    >
      <circle class="ring" cx="26" cy="26" r="23" />
      <path class="tick" d="M15 27 L23 35 L38 18" />
    </svg>
  `,
  styleUrls: ['./sent-check.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SentCheckComponent {
  /** The width and height of the tick, as a CSS length. */
  readonly size = input('3rem');
}

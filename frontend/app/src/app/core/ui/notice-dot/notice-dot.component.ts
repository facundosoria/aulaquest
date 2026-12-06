import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Small themed dot that flags something new waiting behind a menu item, tab or section.
 *
 * Purely presentational: the host decides when to render it and where to place it (the
 * dot itself is inline, so a host that wants it on a corner positions the element).
 * `label` is what a screen reader announces; an empty label keeps the dot decorative.
 */
@Component({
  selector: 'app-notice-dot',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span
      class="dot"
      [attr.role]="label() ? 'img' : null"
      [attr.aria-label]="label() || null"
      [attr.aria-hidden]="label() ? null : 'true'"
    ></span>
  `,
  styleUrl: './notice-dot.component.css',
})
export class NoticeDotComponent {
  readonly label = input('');
}

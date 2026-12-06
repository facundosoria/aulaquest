import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Highlighted banner at the top of the help center and of a guide: the text on the left (the page
 * projects its pill, `h1` and description, so the page keeps the heading it focuses), and on the
 * right either a projected `[art]` (the scheme of a guide) or the help mark.
 */
@Component({
  selector: 'app-help-hero',
  template: `
    <div class="text"><ng-content /></div>
    <ng-content select="[art]" />
    @if (mark()) {
      <span class="mark" aria-hidden="true">?</span>
    }
  `,
  styleUrl: './help-hero.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpHeroComponent {
  /** Draws the help mark (a question mark in a circle) on the right, when there is no art. */
  readonly mark = input(false);
}

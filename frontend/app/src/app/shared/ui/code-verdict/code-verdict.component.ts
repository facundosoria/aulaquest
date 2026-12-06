import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** Whether the wrapped code is what to avoid (`bad`) or what to write (`good`). */
export type CodeVerdict = 'bad' | 'good';

/**
 * Frames a code block as a "does not comply" or a "complies" example: a left border tinted red or
 * green, the diff-like look every rubric example shares. The tint is only a second cue: the header
 * of the wrapped block (or a caption next to it) must say the verdict in words. The host is a
 * labelled group when `label` is given. The block scrolls inside itself, never the page.
 */
@Component({
  selector: 'app-code-verdict',
  template: `
    <ng-content />
  `,
  host: {
    '[attr.data-verdict]': 'verdict()',
    '[attr.role]': 'label() ? "group" : null',
    '[attr.aria-label]': 'label() || null',
  },
  styles: `
    :host {
      display: block;
      min-width: 0;
      padding-left: 0.5rem;
      border-left: 3px solid var(--tpi-border);
    }

    :host([data-verdict='bad']) {
      border-left-color: var(--tpi-danger);
    }

    :host([data-verdict='good']) {
      border-left-color: var(--tpi-success);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CodeVerdictComponent {
  readonly verdict = input.required<CodeVerdict>();
  /** Accessible name of the group; leave empty when a caption already names it. */
  readonly label = input('');
}

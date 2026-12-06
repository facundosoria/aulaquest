import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

/**
 * Compact overflow summary (`"+ N más"`) used inside bento widgets instead of internal scrolling.
 *
 * Renders muted text that underlines on hover and meets WCAG 2.2 AA target-size (≥ 24px) and
 * visible focus requirements.
 *
 * @example
 * ```html
 * <generic-more-link [count]="4" (clicked)="openAll()" />
 * ```
 */
@Component({
  selector: 'generic-more-link',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (count() > 0 || label()) {
      @if (href(); as url) {
        <a class="ml-link t-meta" [href]="url" (click)="clicked.emit()">{{ text() }}</a>
      } @else {
        <button type="button" class="ml-link t-meta" (click)="clicked.emit()">{{ text() }}</button>
      }
    }
  `,
  styles: `
    :host {
      display: inline-flex;
      align-items: center;
    }

    .ml-link {
      display: inline-flex;
      align-items: center;
      min-height: 28px;
      padding: 0 var(--space-2, 8px);
      margin-inline-start: -8px;
      border: 0;
      border-radius: var(--radius-sm, 8px);
      background: transparent;
      color: var(--muted);
      text-decoration: none;
      cursor: pointer;
      transition:
        color var(--duration-fast, 0.15s) ease,
        background-color var(--duration-fast, 0.15s) ease;
    }

    .ml-link:hover,
    .ml-link:focus-visible {
      color: var(--text);
      background: var(--bg);
    }

    .ml-link:focus-visible {
      outline: 2px solid var(--accent);
      outline-offset: 2px;
    }
  `,
})
export class GenericMoreLink {
  /** Number of hidden items. Hides the link when `<= 0` and no custom `label` is provided. */
  readonly count = input(0);
  /** Optional custom text; defaults to `"+ N más"`. */
  readonly label = input('');
  /** Optional URL; when omitted, renders a `<button type="button">`. */
  readonly href = input<string | null>(null);

  /** Emits when the link or button is activated. */
  readonly clicked = output<void>();

  protected readonly text = computed(() => this.label().trim() || `+ ${this.count()} más`);
}

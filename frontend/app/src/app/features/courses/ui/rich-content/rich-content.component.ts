import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  ViewEncapsulation,
} from '@angular/core';
import { type SafeHtml } from '@angular/platform-browser';

import { RichHtmlSanitizer } from '../../../../core/ui/html-sanitize/html-sanitize';

/**
 * Renders HTML authored in the course rich-text editor (section and subsection descriptions)
 * as real markup, styled with the design tokens. Not encapsulated on purpose: the injected
 * nodes do not carry Angular's scoping attributes.
 */
@Component({
  selector: 'app-rich-content',
  standalone: true,
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="app-rich-content" [innerHTML]="safeHtml()"></div>
  `,
  styles: `
    app-rich-content {
      display: block;
      min-width: 0;
    }

    .app-rich-content {
      color: inherit;
      line-height: 1.6;
      overflow-wrap: anywhere;
    }

    .app-rich-content > :last-child {
      margin-bottom: 0;
    }

    .app-rich-content :where(p, ul, ol, pre, blockquote, table, hr, figure) {
      margin: 0 0 0.75rem;
    }

    .app-rich-content :where(h1, h2, h3, h4, h5, h6) {
      margin: 0 0 0.5rem;
      color: var(--tpi-text);
      line-height: 1.25;
    }

    .app-rich-content :where(ul, ol) {
      padding-inline-start: 1.5rem;
    }

    .app-rich-content :where(a) {
      color: var(--tpi-primary);
      text-decoration: underline;
      text-underline-offset: 0.15em;
    }

    .app-rich-content :where(button, input[type='button'], input[type='submit']) {
      padding: 0.45rem 0.9rem;
      color: var(--tpi-bg);
      background: var(--tpi-primary);
      border: 1px solid var(--tpi-primary);
      border-radius: 0.375rem;
      font: inherit;
      font-weight: 600;
      cursor: pointer;
    }

    .app-rich-content :where(button, input[type='button'], input[type='submit']):focus-visible {
      outline: 2px solid var(--tpi-text);
      outline-offset: 2px;
    }

    .app-rich-content :where(button:disabled) {
      cursor: not-allowed;
      opacity: 0.6;
    }

    .app-rich-content :where(pre) {
      max-width: 100%;
      overflow-x: auto;
      padding: 0.75rem;
      color: var(--tpi-text);
      background: var(--tpi-bg);
      border: 1px solid var(--tpi-border);
      border-radius: 0.375rem;
    }

    .app-rich-content :where(code) {
      padding: 0.1rem 0.3rem;
      color: var(--tpi-text);
      background: var(--tpi-bg);
      border-radius: 0.25rem;
    }

    .app-rich-content :where(pre code) {
      padding: 0;
      background: transparent;
    }

    .app-rich-content :where(blockquote) {
      padding-inline-start: 1rem;
      color: var(--tpi-text-secondary);
      border-inline-start: 3px solid var(--tpi-primary);
    }

    .app-rich-content :where(img, video) {
      max-width: 100%;
      height: auto;
    }

    .app-rich-content :where(table) {
      width: 100%;
      border-collapse: collapse;
    }

    .app-rich-content :where(th, td) {
      padding: 0.5rem;
      text-align: start;
      border: 1px solid var(--tpi-border);
    }

    .app-rich-content :where(th) {
      color: var(--tpi-text);
      background: var(--tpi-bg);
    }

    .app-rich-content :where(hr) {
      border: 0;
      border-top: 1px solid var(--tpi-border);
    }
  `,
})
export class RichContentComponent {
  private readonly richHtml = inject(RichHtmlSanitizer);

  /** Authored HTML to render. */
  readonly html = input<string>('');

  readonly safeHtml = computed<SafeHtml>(() => this.richHtml.trust(this.html()));
}

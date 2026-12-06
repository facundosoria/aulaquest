import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  ViewEncapsulation,
  computed,
  inject,
  input,
} from '@angular/core';

import { GenericCodeBlock } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import {
  renderMarkdown,
  type MarkdownHeadingLevel,
} from '../../../community/data-access/markdown-renderer';

/**
 * Text of a section written in Markdown, rendered sanitized and with the same look wherever a
 * section shows it: the card in the course page and the section's own page.
 */
@Component({
  selector: 'app-section-markdown',
  standalone: true,
  imports: [GenericCodeBlock],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './section-markdown.component.css',
  encapsulation: ViewEncapsulation.None,
  template: `
    <div class="section-markdown">
      @for (segment of segments(); track $index) {
        @if (segment.kind === 'code') {
          <generic-code-block
            [code]="segment.code"
            [language]="segment.language"
            [showCopyButton]="true"
          />
        } @else if (segment.kind === 'text') {
          <p class="markdown-plain">{{ segment.text }}</p>
        } @else {
          <div class="markdown-html" [innerHTML]="segment.html"></div>
        }
      }
    </div>
  `,
})
export class SectionMarkdownComponent {
  /** The Markdown as the professor wrote it. */
  readonly markdown = input.required<string>();

  /**
   * Level a Markdown `#` takes. It must follow the heading that opens the section in the page,
   * so no level is skipped.
   */
  readonly topHeadingLevel = input<MarkdownHeadingLevel>(2);

  private readonly document = inject(DOCUMENT);
  private readonly i18n = inject(I18nPort);
  private readonly newTabLabel = this.i18n.translate('community.markdown.opensInNewTab');

  protected readonly segments = computed(() =>
    renderMarkdown(this.markdown(), {
      topHeadingLevel: this.topHeadingLevel(),
      links: { baseUrl: this.document.baseURI, newTabLabel: this.newTabLabel() },
    }),
  );
}

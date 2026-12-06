import {
  ChangeDetectionStrategy,
  Component,
  ViewEncapsulation,
  computed,
  inject,
  input,
} from '@angular/core';

import {
  GenericMarkupView,
  type GenericMarkupFormat,
  type GenericMarkupHeadingLevel,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';

/**
 * Shows the body of a question, an answer or a comment (and the preview of the editor) with the
 * kit's `generic-markup-view`, the single renderer of the platform. In `markdown` (the default)
 * raw HTML is shown as text; in `html` only the kit's closed list of tags is drawn (no styles, no
 * scripts, images become links); in `text` the source is shown as typed. Scripts and
 * `javascript:` links never run, and each code block is a `generic-code-block` with its copy
 * button.
 *
 * ```html
 * <app-community-markdown [source]="question().body" />
 * <app-community-markdown [source]="answer.body" [format]="format" [topHeadingLevel]="3" />
 * ```
 */
@Component({
  selector: 'app-community-markdown',
  imports: [GenericMarkupView],
  templateUrl: './community-markdown.component.html',
  styleUrl: './community-markdown.component.css',
  // The document heading styles reach into the kit view, whose own template Angular scopes to the
  // kit. Every rule in the stylesheet starts with the host selector instead.
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityMarkdownComponent {
  private readonly i18n = inject(I18nPort);

  protected readonly newTabLabel = this.i18n.translate('community.markdown.opensInNewTab');
  protected readonly tableLabel = this.i18n.translate('community.markdown.table');
  protected readonly footnotesLabel = this.i18n.translate('community.markdown.footnotes');

  /** The body as the backend stores it. Empty or missing shows nothing. */
  readonly source = input<string | null | undefined>('');

  /** How `source` is read: Markdown (default), the safe subset of HTML, or plain text. */
  readonly format = input<GenericMarkupFormat>('markdown');

  /**
   * Level of a Markdown `#`: one below the heading this body sits under, so the page keeps one
   * `h1` and skips no level (2 under the page title, 3 under an "Answers" heading).
   */
  readonly topHeadingLevel = input<GenericMarkupHeadingLevel>(2);

  /**
   * The body is a written document (a challenge statement), not a chat post: a line break inside
   * a paragraph reads as a space, so text wrapped by hand in the editor flows to the width of the
   * page, and the headings keep a visible hierarchy even when they sit deep in the page.
   */
  readonly asDocument = input(false);

  protected readonly lineBreaks = computed(() => (this.asDocument() ? 'soft' : 'hard'));
}

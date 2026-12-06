import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericMarkupView } from '@2026-p4-fe/ui';

import { TPipe } from '../../i18n';

/**
 * Markdown body of a legal document, such as a terms version, rendered by the kit's safe viewer.
 *
 * It only adds what every legal screen shares: the labels in the reader's language, a new-tab
 * notice only screen readers announce, and hard line breaks, because these documents separate a
 * clause's title from its text with a single newline.
 * `topHeadingLevel` must follow the heading above the text: 3 under a drawer title, 4 under an `h3`.
 */
@Component({
  selector: 'app-legal-text',
  imports: [GenericMarkupView, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-markup-view
      [source]="source()"
      [topHeadingLevel]="topHeadingLevel()"
      lineBreaks="hard"
      [newTabLabel]="'legalText.newTab' | t"
      [tableLabel]="'legalText.table' | t"
      [footnotesLabel]="'legalText.footnotes' | t"
    />
  `,
  styles: `
    :host {
      display: block;
    }

    /* A long legal text has dozens of links: the notice is for screen readers, not for the eye. */
    :host ::ng-deep .tpi-markup-new-tab {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
})
export class LegalTextComponent {
  /** The Markdown text; nothing is rendered while it is empty. */
  readonly source = input<string | null | undefined>('');
  /** Level taken by a first-level heading of the text. */
  readonly topHeadingLevel = input<2 | 3 | 4 | 5 | 6>(3);
}

import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { GenericSpinner } from '../spinner/spinner';
import { GenericText } from '../text/text';
import { GenericTitle } from '../title/title';

/** Page-level loading feedback inside the content area, without a card or overlay. */
@Component({
  selector: 'generic-page-loading',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericSpinner, GenericTitle, GenericText],
  templateUrl: './page-loading.html',
  styleUrl: './page-loading.css',
})
export class GenericPageLoading {
  /** Visible loading heading. The consumer supplies text in the active language. */
  readonly title = input.required<string>();
  /** Optional supporting message, translated by the consumer. */
  readonly description = input('');
  /** Toggles the visible content while keeping the live status region mounted. */
  readonly loading = input(true);
  /** Heading level to use when the surrounding page already has its own heading. */
  readonly level = input<1 | 2 | 3>(1);
}

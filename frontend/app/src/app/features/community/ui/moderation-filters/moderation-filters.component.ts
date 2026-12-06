import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { GenericSearchField } from '@2026-p4-fe/ui';

/**
 * Filter bar shared by the two tabs of the moderation screen, so Reportes and Auditoría look
 * the same: the search field first, then the selects the parent projects. The field shows
 * its clear button (×) while it has text; clearing drops the search at once.
 *
 * Presentational: it emits the raw text, and the container debounces it.
 */
@Component({
  selector: 'app-community-moderation-filters',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericSearchField],
  templateUrl: './moderation-filters.component.html',
  styleUrl: './moderation-filters.component.css',
})
export class ModerationFiltersComponent {
  /** Raw text of the search field, as the user typed it. */
  readonly searchValue = input('');

  /** Visible label of the search field. */
  readonly searchLabel = input.required<string>();

  /** Placeholder of the search field: what the search looks into. */
  readonly searchPlaceholder = input('');

  /** Accessible name of the clear button. */
  readonly clearLabel = input.required<string>();

  /** What a screen reader hears about the search (wait or result count). */
  readonly searchFeedback = input('');

  /** Every keystroke of the search field; the container debounces it. */
  readonly searchChange = output<string>();

  /** Enter in the search field, with the term as it stands. */
  readonly searchSubmit = output<string>();

  /** The field was emptied (its × or deleting the text): the search ends without waiting. */
  readonly searchClear = output<void>();

  protected onValueChange(value: string): void {
    if (value === '') {
      this.searchClear.emit();
      return;
    }
    this.searchChange.emit(value);
  }
}

import { ChangeDetectionStrategy, Component, booleanAttribute, input, output } from '@angular/core';

import { GenericButton, GenericDisclosure } from '@2026-p4-fe/ui';

import { TPipe } from '../../../core/i18n';

/**
 * Filter bar above a list, following the UI standard "Filters and search": search first,
 * then the filters, then sort and view, a "Clear filters (n)" button while any filter is
 * active and a visible result count. It only lays the controls out; the page keeps the
 * filter state and reacts to `cleared`.
 *
 * Slots: `[search]`, `[filters]`, `[end]` (sort, view toggle) and `[more]` (secondary
 * filters folded in a `GenericDisclosure`, rendered when `hasMore` is set).
 *
 * TODO(ui-kit#K8): replace with the kit's `GenericFilterBar` once it ships.
 */
@Component({
  selector: 'app-list-filter-bar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton, GenericDisclosure, TPipe],
  template: `
    <div class="filter-bar" [attr.role]="embedded() ? null : 'search'" [attr.aria-label]="label()">
      <div class="controls">
        <div class="search"><ng-content select="[search]" /></div>
        <ng-content select="[filters]" />
        <ng-content select="[end]" />
        @if (activeCount() > 0) {
          <generic-button class="clear" variant="ghost" size="sm" (click)="cleared.emit()">
            {{ 'common.actions.clearFiltersCount' | t: { count: activeCount() } }}
          </generic-button>
        }
      </div>
      @if (hasMore()) {
        <generic-disclosure
          [title]="moreLabel() || ('common.filters.more' | t)"
          [count]="moreCount() || undefined"
          [open]="moreCount() > 0"
        >
          <div class="more"><ng-content select="[more]" /></div>
        </generic-disclosure>
      }
      <p class="results-count" [class.tpi-sr-only]="hideCount()" role="status">
        @let count = total();
        @if (count === 1) {
          {{ 'common.filters.resultsOne' | t }}
        } @else if (count !== null) {
          {{ 'common.filters.results' | t: { count } }}
        }
      </p>
    </div>
  `,
  styles: `
    :host {
      display: block;
    }

    .filter-bar {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
    }

    .controls {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      gap: var(--space-3);
    }

    .search {
      flex: 1 1 16rem;
      min-width: 0;
    }

    .search:empty {
      display: none;
    }

    .more {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      gap: var(--space-3);
    }

    .results-count {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }

    .results-count:empty {
      display: none;
    }
  `,
})
export class ListFilterBarComponent {
  /** Accessible name of the bar, e.g. "Filtros de desafíos". */
  readonly label = input.required<string>();
  /** Number of active filters; shows "Clear filters (n)" when greater than zero. */
  readonly activeCount = input(0);
  /** Total results reported by the server; the count line is hidden while `null`. */
  readonly total = input<number | null>(null);
  /** Renders the `[more]` slot inside a disclosure for the secondary filters. */
  readonly hasMore = input(false, { transform: booleanAttribute });
  /** Active secondary filters; opens the disclosure and shows the count on it. */
  readonly moreCount = input(0);
  /** Disclosure title; defaults to "Más filtros". */
  readonly moreLabel = input('');
  /** Keeps the count for screen readers but does not draw it (the list shows it by itself). */
  readonly hideCount = input(false, { transform: booleanAttribute });
  /** Drops `role="search"` for bars inside a modal or a panel. */
  readonly embedded = input(false, { transform: booleanAttribute });

  /** Emitted when the user clears every filter. */
  readonly cleared = output<void>();
}

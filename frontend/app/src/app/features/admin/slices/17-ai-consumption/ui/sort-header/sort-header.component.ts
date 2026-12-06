import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

export type SortDirection = 'asc' | 'desc';

/**
 * A column title of the balance tables that orders the rows: the label with the kit's sort arrows,
 * which turn into one arrow when the column is the one ordering. A click asks to order by it.
 */
@Component({
  selector: 'app-sort-header',
  imports: [GenericButtonStyle, GenericIcon],
  template: `
    <button
      genericButton
      variant="quiet"
      size="sm"
      type="button"
      class="sort"
      (click)="sorted.emit()"
    >
      {{ label() }}
      <generic-icon [name]="icon()" [size]="14" />
    </button>
  `,
  styleUrl: './sort-header.component.css',
  host: { role: 'columnheader', '[attr.aria-sort]': 'ariaSort()' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SortHeaderComponent {
  readonly label = input.required<string>();
  /** The direction this column orders by, or null when another column does. */
  readonly direction = input<SortDirection | null>(null);

  readonly sorted = output<void>();

  protected readonly icon = computed(() => {
    const direction = this.direction();
    return direction === 'asc' ? 'arrow-up' : direction === 'desc' ? 'arrow-down' : 'sort';
  });

  protected readonly ariaSort = computed(() => {
    const direction = this.direction();
    return direction === 'asc' ? 'ascending' : direction === 'desc' ? 'descending' : 'none';
  });
}

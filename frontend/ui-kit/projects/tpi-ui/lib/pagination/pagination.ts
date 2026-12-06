import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  booleanAttribute,
  computed,
  inject,
  input,
  model,
  signal,
} from '@angular/core';
import { GenericInput } from '../input/input';
import { GenericSelect, GenericSelectOption } from '../select/select';

/** Picker value of the option that opens the typed page-size field. */
const CUSTOM_SIZE = 'custom';

/** A page slot in the pager: a zero-based page index or a collapsed gap. */
/** Accent used for the current page. */
export type GenericPaginationTone = 'neutral' | 'primary';

export type PaginationSlot = number | 'gap';

/**
 * Builds the visible page slots: first, last and the current page ±1 stay visible,
 * every other run of pages collapses into a single gap.
 */
export function paginationSlots(page: number, pages: number): PaginationSlot[] {
  const keep = [0, pages - 1, page - 1, page, page + 1].filter(i => i >= 0 && i < pages);
  const sorted = [...new Set(keep)].sort((a, b) => a - b);
  const slots: PaginationSlot[] = [];
  sorted.forEach((i, k) => {
    if (k > 0 && i - sorted[k - 1] > 1) slots.push('gap');
    slots.push(i);
  });
  return slots;
}

/** Numbered pager with previous/next arrows, a "from–to of total" summary and collapsed gaps. */
@Component({
  selector: 'generic-pagination',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericInput, GenericSelect],
  host: { '[class.tpi-pager-tone-primary]': "tone() === 'primary'" },
  templateUrl: './pagination.html',
  styleUrl: './pagination.css',
})
export class GenericPagination {
  /** Zero-based current page (two-way). */
  readonly page = model(0);
  /** Total number of items across all pages. */
  readonly total = input.required<number>();
  /** Items per page (two-way, updated by the page-size select). */
  readonly pageSize = model(10);
  /**
   * Choices for the rows-per-page select, shown at the right end of the pager.
   * Empty hides the picker.
   */
  readonly pageSizeOptions = input<number[]>([]);
  /** Plural noun used in the summary, e.g. "desafíos". */
  readonly noun = input('registros');
  /**
   * Colour of the current page. `neutral` (default) keeps the secondary accent; `primary` draws it
   * with the primary accent. `aria-current="page"` is kept either way.
   */
  readonly tone = input<GenericPaginationTone>('neutral');
  /**
   * Shows the "from–to of total" summary. Set it to `false` where the text is noise, e.g. in the
   * narrow footer of a drawer: the buttons stay, and so does their navigation label.
   */
  readonly showSummary = input(true, { transform: booleanAttribute });
  /**
   * Never lets the first column get narrower than the summary, so it stays on one line. The buttons
   * stay centred while there is room and move next to the summary when there is not. The stacked
   * layout of a narrow pager does not change.
   */
  readonly keepSummaryOnOneLine = input(false, { transform: booleanAttribute });
  /** Label that opens the summary line, before the item range. */
  readonly showingLabel = input('Mostrando');
  /** Connector between the item range and the total in the summary line. */
  readonly ofLabel = input('de');
  /** Replaces the whole summary line when set. Use it when the default word order does not fit. */
  readonly summaryText = input('');
  /** Accessible name of the page-size picker (not shown on screen). */
  readonly pageSizeLabel = input('Por página:');
  /** Accessible label of the pager navigation. The noun is appended. */
  readonly navLabel = input('Paginación de');
  /** Accessible label of the previous-page arrow. */
  readonly previousLabel = input('Página anterior');
  /** Accessible label of the next-page arrow. */
  readonly nextLabel = input('Página siguiente');
  /** Accessible label prefix of a numbered page button. The page number is appended. */
  readonly pageLabel = input('Página');

  readonly pages = computed(() => Math.max(1, Math.ceil(this.total() / this.pageSize())));
  readonly current = computed(() => Math.min(this.page(), this.pages() - 1));
  readonly slots = computed(() => paginationSlots(this.current(), this.pages()));
  readonly from = computed(() => (this.total() ? this.current() * this.pageSize() + 1 : 0));
  readonly to = computed(() => Math.min(this.total(), (this.current() + 1) * this.pageSize()));

  /**
   * Adds a last picker option that swaps the picker for a number field with − and + buttons, so
   * the user can type an exact size between `minPageSize` and `maxPageSize`. On by default whenever
   * `pageSizeOptions` is set; an empty list still hides the whole picker.
   *
   * @deprecated Setting it to `false` keeps the old fixed-list picker, which will be removed.
   * Leave it unset.
   */
  readonly allowCustomPageSize = input(true, { transform: booleanAttribute });
  /** Lower bound of a typed page size. */
  readonly minPageSize = input(1);
  /** Upper bound of a typed page size; set it to the backend cap. */
  readonly maxPageSize = input(100);
  /** Text of the "Other" entry of the picker. */
  readonly customPageSizeOptionLabel = input('Otro…');
  /** Accessible name of the typed page-size field. */
  readonly customPageSizeLabel = input('Cantidad por página');
  /**
   * Message shown when the typed value is not an integer within the bounds. Empty (default) uses a
   * neutral message that states the bounds.
   */
  readonly customPageSizeInvalidLabel = input('');
  /** Accessible name of the button that lowers the typed size by one. */
  readonly decreaseSizeLabel = input('Menos filas');
  /** Accessible name of the button that raises the typed size by one. */
  readonly increaseSizeLabel = input('Más filas');

  /** Picker options, with the current `pageSize` added when it is not one of them. */
  readonly sizeOptions = computed<GenericSelectOption[]>(() => {
    const options = this.pageSizeOptions();
    const size = this.pageSize();
    const sizes = options.includes(size) ? options : [...options, size].sort((a, b) => a - b);
    const picks = sizes.map(n => ({ value: String(n), label: String(n) }));
    return this.allowCustomPageSize()
      ? [...picks, { value: CUSTOM_SIZE, label: this.customPageSizeOptionLabel() }]
      : picks;
  });

  /** Whether the number field replaces the picker. */
  readonly customOpen = signal(false);
  /** Whether the last commit attempt was rejected. */
  readonly customInvalid = signal(false);

  /** Message announced for an invalid typed value. */
  readonly invalidMessage = computed(
    () =>
      this.customPageSizeInvalidLabel() ||
      `Ingresá un número entero entre ${this.minPageSize()} y ${this.maxPageSize()}`,
  );

  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Handles a picker choice: a size applies at once, the custom option opens the number field. */
  pickPageSize(value: string): void {
    if (value !== CUSTOM_SIZE) {
      this.setPageSize(value);
      return;
    }
    this.customInvalid.set(false);
    this.customOpen.set(true);
    this.afterRender(field => field.querySelector('input')?.select());
  }

  /**
   * Applies the typed size when it is an integer within the bounds and closes the field. Otherwise
   * the field stays open with the invalid message and the size does not change; an empty field
   * just closes. From the keyboard, focus goes back to the picker; on blur it stays wherever the
   * user moved it.
   */
  commitCustom(raw: string, refocus = true): void {
    if (!this.customOpen()) return;
    const typed = raw.trim();
    if (!typed) {
      this.closeCustom(refocus);
      return;
    }
    const size = Number(typed);
    const valid =
      /^\d+$/.test(typed) && size >= Math.max(1, this.minPageSize()) && size <= this.maxPageSize();
    if (!valid) {
      this.customInvalid.set(true);
      return;
    }
    this.closeCustom(refocus);
    if (size !== this.pageSize()) this.setPageSize(typed);
  }

  /** Closes the number field without changes; from the keyboard, focus returns to the picker. */
  closeCustom(refocus = true): void {
    this.customOpen.set(false);
    this.customInvalid.set(false);
    if (refocus)
      this.afterRender(host => host.querySelector<HTMLElement>('.tpi-pager-size button')?.focus());
  }

  private afterRender(run: (host: HTMLElement) => void): void {
    afterNextRender(() => run(this.host.nativeElement), { injector: this.injector });
  }

  /** Applies a size picked in the picker and returns to the first page. */
  setPageSize(value: string): void {
    // Page first: page 0 always exists, so no listener sees the new size with a stale page.
    this.page.set(0);
    this.pageSize.set(Number(value));
  }

  go(page: number): void {
    if (page < 0 || page >= this.pages()) return;
    this.page.set(page);
  }
}

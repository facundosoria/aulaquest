import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { GenericCheckbox, GenericIcon, GenericPopover, GenericSearchField } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

/** One category (or subcategory) of the list, with the name it is shown by. */
export interface CategoryChoice {
  id: number;
  label: string;
}

/** A category checked or unchecked in the list. */
export interface CategoryChoiceToggle {
  id: number;
  checked: boolean;
}

/**
 * Lowercase, without accents and with every dash as a hyphen, so «logica» finds «Lógica» and
 * «java -» finds «Java – básico».
 */
function normalize(text: string): string {
  return text
    .normalize('NFD')
    .replace(/\p{Diacritic}/gu, '')
    .replace(/\p{Dash_Punctuation}|−/gu, '-')
    .replace(/\s+/g, ' ')
    .toLowerCase()
    .trim();
}

/**
 * A dropdown to check several categories: a trigger that says the ones chosen, opening a search
 * field and a list with a checkbox each, which scrolls inside the dropdown. Presentational: the
 * page keeps the choice.
 */
@Component({
  selector: 'app-category-checklist',
  imports: [GenericCheckbox, GenericIcon, GenericPopover, GenericSearchField, TPipe],
  template: `
    <span class="field-label" [class.tpi-sr-only]="!showLabel()">{{ label() }}</span>
    <generic-popover
      placement="bottom"
      alignment="start"
      [width]="320"
      [triggerLabel]="triggerLabel()"
      [panelLabel]="label()"
    >
      <span popoverTrigger class="trigger" [class.empty]="chosenNames() === ''">
        <span class="trigger-text">{{ chosenNames() || placeholder() }}</span>
        <generic-icon name="chevron" [size]="14" />
      </span>
      <div class="panel">
        <generic-search-field
          size="sm"
          [label]="'theoryBankUi.categories.searchLabel' | t"
          [placeholder]="'theoryBankUi.categories.searchPlaceholder' | t: { n: options().length }"
          [clearLabel]="'theoryBankUi.categories.searchClear' | t"
          [(value)]="query"
        />
        @if (visible().length === 0) {
          <p class="hint" aria-live="polite">
            {{ 'theoryBankUi.categories.noMatch' | t: { q: query().trim() } }}
          </p>
        } @else {
          <ul class="options" role="group" [attr.aria-label]="label()">
            @for (choice of visible(); track choice.id) {
              <li>
                <generic-checkbox
                  [label]="choice.label"
                  [checked]="isChosen(choice.id)"
                  [disabled]="full() && !isChosen(choice.id)"
                  (checkedChange)="toggled.emit({ id: choice.id, checked: $event })"
                />
              </li>
            }
          </ul>
        }
      </div>
    </generic-popover>
  `,
  styleUrl: './category-checklist.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CategoryChecklistComponent {
  private readonly i18n = inject(I18nPort);

  /** The categories of the list, in the order they are shown. */
  readonly options = input.required<readonly CategoryChoice[]>();
  /** The ids checked. */
  readonly selected = input.required<readonly number[]>();
  /** What the dropdown is about: shown above it and as its accessible name. */
  readonly label = input.required<string>();
  /** The text of the trigger while nothing is checked. */
  readonly placeholder = input.required<string>();
  /** No more can be checked: the unchecked ones are disabled. */
  readonly full = input(false);
  /** Whether the label is seen above the trigger; hidden when a heading above already names it (it stays for screen readers). */
  readonly showLabel = input(true);

  readonly toggled = output<CategoryChoiceToggle>();

  /** What was typed in the search field. */
  protected readonly query = signal('');

  /** The options matching the search; all of them while it is empty. */
  protected readonly visible = computed((): readonly CategoryChoice[] => {
    const query = normalize(this.query());
    return query === ''
      ? this.options()
      : this.options().filter(choice => normalize(choice.label).includes(query));
  });

  /** The names of the ones checked, in the order of the list. */
  protected readonly chosenNames = computed(() => {
    const chosen = new Set(this.selected());
    return this.options()
      .filter(choice => chosen.has(choice.id))
      .map(choice => choice.label)
      .join(', ');
  });

  /** The button also says what is chosen, as it shows. */
  protected readonly triggerLabel = computed(
    () => `${this.label()}: ${this.chosenNames() || this.placeholder()}`,
  );

  protected isChosen(id: number): boolean {
    return this.selected().includes(id);
  }
}

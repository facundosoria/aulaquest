import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
} from '@angular/core';
import {
  GenericButton,
  GenericCheckbox,
  GenericIcon,
  GenericInput,
  GenericPopover,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  CATEGORY_NAME_MAX_LENGTH,
  CategoryRow,
  ItemCategory,
  MAX_CATEGORIES_PER_ITEM,
  categoryLabels,
  categoryRows,
  hasParent,
} from '../../data-access/item-category.models';

/** A category checked or unchecked in the menu. */
export interface CategoryToggle {
  id: number;
  checked: boolean;
}

/**
 * The categories of a question about to enter the bank, chosen from its row: a button that says
 * them and opens the list to check them, where a new one can be created too. Presentational: the
 * page keeps the choice.
 */
@Component({
  selector: 'app-draft-category-menu',
  imports: [GenericButton, GenericCheckbox, GenericIcon, GenericInput, GenericPopover, TPipe],
  templateUrl: './draft-category-menu.component.html',
  styleUrl: './draft-category-menu.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DraftCategoryMenuComponent {
  private readonly i18n = inject(I18nPort);

  /** The professor's categories. */
  readonly categories = input.required<readonly ItemCategory[]>();
  /** The ids of the categories checked. */
  readonly selected = input.required<readonly number[]>();
  /** What the menu is about, as assistive technology names it. */
  readonly label = input.required<string>();
  /** The text of the button while nothing is chosen. */
  readonly emptyKey = input('theoretical.draftReview.categories.add');
  /** The categories could not be loaded. */
  readonly failed = input(false);
  /** A category is being created. */
  readonly busy = input(false);
  /** Why the last category could not be created. */
  readonly createError = input('');

  /** The name typed for a new category (two-way: the page empties it once created). */
  readonly newName = model('');

  readonly toggled = output<CategoryToggle>();
  readonly create = output<string>();
  readonly retry = output<void>();

  protected readonly nameMax = CATEGORY_NAME_MAX_LENGTH;

  /** The categories in tree order: each one followed by its subcategories, indented. */
  protected readonly rows = computed((): CategoryRow[] =>
    this.categories().some(hasParent)
      ? categoryRows(this.categories())
      : this.categories().map(category => ({ category, depth: 0 as const })),
  );

  /** The names of the categories chosen, in tree order; a subcategory says its parent. */
  protected readonly chosenNames = computed(() => {
    const chosen = new Set(this.selected());
    const labels = categoryLabels(this.categories());
    return this.rows()
      .filter(({ category }) => chosen.has(category.id))
      .map(({ category }) => labels.get(category.id) ?? category.name)
      .join(', ');
  });

  /** The name of the button also says what is chosen, as the button itself shows. */
  protected readonly triggerLabel = computed(
    () =>
      `${this.label()}: ${
        this.chosenNames() || this.i18n.t('theoretical.draftReview.categories.none')
      }`,
  );

  protected readonly full = computed(() => this.selected().length >= MAX_CATEGORIES_PER_ITEM);

  protected readonly canCreate = computed(() => !this.busy() && this.newName().trim() !== '');

  protected isChosen(id: number): boolean {
    return this.selected().includes(id);
  }

  protected submit(): void {
    if (this.canCreate()) {
      this.create.emit(this.newName().trim());
    }
  }
}

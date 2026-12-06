import { ChangeDetectionStrategy, Component, computed, input, model } from '@angular/core';

import { TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import {
  ItemCategory,
  MAX_CATEGORIES_PER_ITEM,
  categoryTree,
  hasParent,
} from '../../data-access/item-category.models';
import { THEORY_HELP_TOPICS } from '../../help-topics';
import {
  CategoryChecklistComponent,
  CategoryChoice,
  CategoryChoiceToggle,
} from '../category-checklist/category-checklist.component';

/**
 * HU110: picks the categories of one question, in two dropdowns. The first lists the categories
 * of the course; once some are chosen, the second lists their subcategories. Each is a checklist
 * with a search and its own scroll, so a question can be in several, and in none: choosing
 * nothing leaves it without a category. A live line says how many are chosen; at the most a
 * question can hold, the rest are disabled. Unchecking a category also unchecks its subcategories.
 */
@Component({
  selector: 'app-item-category-picker',
  imports: [CategoryChecklistComponent, HelpHintComponent, TPipe],
  template: `
    @if (nodes().length === 0) {
      @if (heading()) {
        <!-- The help sits beside the heading, never inside it, so the heading keeps its name. -->
        <div class="picker-title">
          <h2 class="picker-heading">{{ heading() }}</h2>
          <app-help-hint [topic]="help.categories" [iconSize]="20" />
        </div>
      }
      <p class="picker-empty">{{ 'theoryBankUi.categories.pickerEmpty' | t }}</p>
    } @else {
      <div class="picker-head">
        @if (heading()) {
          <div class="picker-title">
            <h2 class="picker-heading">{{ heading() }}</h2>
            <app-help-hint [topic]="help.categories" [iconSize]="20" />
          </div>
        }
        <!-- Green, then yellow and red as the question nears the most categories it can hold. -->
        <p class="picker-count" [class]="'picker-count is-' + fill()" aria-live="polite">
          {{ 'theoryBankUi.categories.chosenCount' | t: { n: chosenCount(), max: max } }}
          <span class="tpi-sr-only">{{ 'theoryBankUi.categories.chosenSuffix' | t }}</span>
        </p>
      </div>
      <div class="picker-fields" role="group" [attr.aria-label]="label()">
        <app-category-checklist
          [label]="'theoryBankUi.categories.filterLabel' | t"
          [showLabel]="!heading()"
          [placeholder]="'theoryBankUi.categories.none' | t"
          [options]="rootChoices()"
          [selected]="selected()"
          [full]="full()"
          (toggled)="onRootToggle($event)"
        />
        <!-- The subcategories of the categories chosen; none to offer, no dropdown. -->
        @if (subChoices().length > 0) {
          <app-category-checklist
            [label]="'theoryBankUi.categories.subPickerLabel' | t"
            [placeholder]="'theoryBankUi.categories.noneSub' | t"
            [options]="subChoices()"
            [selected]="selected()"
            [full]="full()"
            (toggled)="onSubToggle($event)"
          />
        }
      </div>
    }
  `,
  styleUrls: ['./item-category-picker.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ItemCategoryPickerComponent {
  /** The categories of the course to choose from, flat; a subcategory carries its `parentId`. */
  readonly categories = input.required<readonly ItemCategory[]>();

  /** Visible title, on the same row as the count; none when the page already titles it. */
  readonly heading = input('');

  /** Accessible name of the group of dropdowns. */
  readonly label = input.required<string>();

  /** The chosen category ids, of either level (two-way). */
  readonly selected = model<number[]>([]);

  /** Most categories a question can be in. */
  protected readonly max = MAX_CATEGORIES_PER_ITEM;

  /** The help of the categories, beside the heading. */
  protected readonly help = THEORY_HELP_TOPICS;

  /** The first-level categories by name, each with its subcategories. */
  protected readonly nodes = computed(() => categoryTree(this.categories()));

  /** The ids chosen that are categories of the list. */
  private readonly chosen = computed(() => {
    const known = new Set(this.categories().map(category => category.id));
    return [...new Set(this.selected())].filter(id => known.has(id));
  });

  protected readonly chosenCount = computed(() => this.chosen().length);

  /** The question holds the most categories it can: the unchecked ones are disabled. */
  protected readonly full = computed(() => this.chosenCount() >= MAX_CATEGORIES_PER_ITEM);

  /** How full the question is: under half, under 85 % of the most it can hold, or near it. */
  protected readonly fill = computed(() => {
    const ratio = this.chosenCount() / MAX_CATEGORIES_PER_ITEM;
    return ratio < 0.5 ? 'low' : ratio < 0.85 ? 'mid' : 'high';
  });

  /** Every first-level category, for the first dropdown. */
  protected readonly rootChoices = computed((): CategoryChoice[] =>
    this.nodes().map(({ category }) => ({ id: category.id, label: category.name })),
  );

  /**
   * The subcategories of the categories chosen, for the second dropdown; a subcategory already
   * chosen stays in it, even if its category is not, so it can be taken out. With subcategories
   * of several categories, each says its parent («Java › Teoría»).
   */
  protected readonly subChoices = computed((): CategoryChoice[] => {
    const chosen = new Set(this.chosen());
    const groups = this.nodes()
      .map(({ category, children }) => ({
        parent: category,
        shown: chosen.has(category.id) ? children : children.filter(child => chosen.has(child.id)),
      }))
      .filter(group => group.shown.length > 0);
    const withParent = groups.length > 1;
    return groups.flatMap(({ parent, shown }) =>
      shown.map(child => ({
        id: child.id,
        label: withParent ? `${parent.name} › ${child.name}` : child.name,
      })),
    );
  });

  /**
   * Checks or unchecks a first-level category; unchecking it takes its subcategories out too.
   * @param toggle the category and whether it is checked now
   */
  protected onRootToggle({ id, checked }: CategoryChoiceToggle): void {
    if (checked) {
      this.add(id);
      return;
    }
    const children = this.categories()
      .filter(category => hasParent(category) && category.parentId === id)
      .map(category => category.id);
    const out = new Set([id, ...children]);
    this.selected.set(this.selected().filter(chosen => !out.has(chosen)));
  }

  /**
   * Checks or unchecks a subcategory.
   * @param toggle the subcategory and whether it is checked now
   */
  protected onSubToggle({ id, checked }: CategoryChoiceToggle): void {
    if (checked) {
      this.add(id);
    } else {
      this.selected.set(this.selected().filter(chosen => chosen !== id));
    }
  }

  private add(id: number): void {
    if (!this.selected().includes(id)) {
      this.selected.set([...this.selected(), id]);
    }
  }
}

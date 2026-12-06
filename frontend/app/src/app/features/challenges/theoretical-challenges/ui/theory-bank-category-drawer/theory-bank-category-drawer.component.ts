import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  model,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericComboboxOption,
  GenericDrawer,
  GenericEmptyState,
  GenericListItem,
  GenericRadioList,
  GenericSearchField,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { foldText } from '../../../../../core/utils/fold-text';

import { BulkCategoryMode } from '../../data-access/bank-bulk-actions';

/**
 * The drawer of «Agregar a categoría» / «Quitar de categoría» of the bank: a search field over a
 * visible list of categories, one chosen, so it holds up with a hundred of them (a dropdown would
 * be clipped). Presentational: it hands the chosen category to whoever opened it, which runs the
 * action.
 */
@Component({
  selector: 'app-theory-bank-category-drawer',
  imports: [
    GenericButton,
    GenericDrawer,
    GenericEmptyState,
    GenericListItem,
    GenericRadioList,
    GenericSearchField,
    OverlayFocusDirective,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './theory-bank-category-drawer.component.css',
  template: `
    <generic-drawer
      side="right"
      size="md"
      [modal]="true"
      [(open)]="open"
      [title]="title()"
      [subtitle]="subtitle()"
      [closeLabel]="'theoryBankUi.bulk.drawer.close' | t"
    >
      <div class="drawer-body">
        <generic-search-field
          class="search"
          [showLabel]="true"
          [label]="'theoryBankUi.bulk.drawer.label' | t"
          [placeholder]="'theoryBankUi.bulk.drawer.search' | t"
          [clearLabel]="'theoryBankUi.clearSearchLabel' | t"
          [(value)]="query"
        />
        @if (rows().length === 0) {
          <div role="status" aria-live="polite">
            <generic-empty-state [description]="'theoryBankUi.bulk.drawer.empty' | t" />
          </div>
        } @else {
          <div
            genericRadioList
            class="category-list"
            [attr.aria-label]="'theoryBankUi.bulk.drawer.listLabel' | t"
          >
            @for (row of rows(); track row.value) {
              <generic-list-item
                clickable
                [class.is-selected]="chosen() === row.value"
                [selected]="chosen() === row.value"
                [title]="row.label"
                [meta]="row.meta"
                (itemClick)="chosen.set(row.value)"
              />
            }
          </div>
        }
      </div>
      <div footer class="drawer-footer">
        <generic-button variant="ghost" (click)="open.set(false)">
          {{ 'theoryBankUi.bulk.drawer.cancel' | t }}
        </generic-button>
        <generic-button variant="primary" [disabled]="!chosen()" (click)="confirm()">
          {{ confirmLabel() }}
        </generic-button>
      </div>
    </generic-drawer>
  `,
})
export class TheoryBankCategoryDrawerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Whether the drawer is on screen. */
  readonly open = model(false);
  /** What choosing does. */
  readonly mode = input.required<BulkCategoryMode>();
  /** How many questions it is about. */
  readonly count = input.required<number>();
  /** The categories to choose from; a subcategory says its parent, a badge says how many have it. */
  readonly options = input<GenericComboboxOption[]>([]);

  /** The chosen category and what was typed. Both start empty every time the drawer opens. */
  protected readonly chosen = linkedSignal<boolean, string>({
    source: this.open,
    computation: () => '',
  });
  protected readonly query = linkedSignal<boolean, string>({
    source: this.open,
    computation: () => '',
  });

  /** The id of the category the professor confirmed. */
  readonly confirmed = output<number>();

  /** The options the search leaves, each with the line that says how many questions have it. */
  protected readonly rows = computed(() => {
    this.i18n.lang();
    const needle = foldText(this.query());
    return this.options()
      .filter(option => !needle || foldText(option.label).includes(needle))
      .map(option => ({
        value: option.value,
        label: option.label,
        meta: option.badge ? this.i18n.t('theoryBankUi.bulk.drawer.have', { n: option.badge }) : '',
      }));
  });

  protected readonly title = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.mode() === 'add'
        ? 'theoryBankUi.bulk.addToCategory'
        : 'theoryBankUi.bulk.removeFromCategory',
    );
  });
  protected readonly subtitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.count() === 1 ? 'theoryBankUi.bulk.countOne' : 'theoryBankUi.bulk.countMany',
      { n: this.count() },
    );
  });
  protected readonly confirmLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.mode() === 'add' ? 'theoryBankUi.bulk.drawer.add' : 'theoryBankUi.bulk.drawer.remove',
    );
  });

  constructor() {
    // The search field host is not focusable, so `cdkFocusInitial` cannot sit on it: the input
    // inside is marked as the initial focus of the overlay once it renders, and focused right away.
    effect(() => {
      if (!this.open()) return;
      afterNextRender(
        () => {
          const input = this.host.nativeElement.querySelector<HTMLElement>(
            'generic-search-field input',
          );
          input?.setAttribute('cdkFocusInitial', '');
          input?.focus();
        },
        { injector: this.injector },
      );
    });
  }

  protected confirm(): void {
    const id = Number(this.chosen());
    if (!id) return;
    this.confirmed.emit(id);
    this.open.set(false);
  }
}

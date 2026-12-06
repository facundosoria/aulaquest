import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericComboboxOption,
  GenericDropdown,
  GenericMenuItem,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { BulkCategoryMode } from '../../data-access/bank-bulk-actions';
import { TheoryBankCategoryDrawerComponent } from '../theory-bank-category-drawer/theory-bank-category-drawer.component';

/** How far a bulk action got. */
export interface BulkProgress {
  done: number;
  total: number;
}

/** The selection was cut to the most a bulk action takes. */
export interface BulkCap {
  max: number;
  total: number;
}

/** Ids of the entries of the «Acciones» menu. */
const ADD_ENTRY = 'add';
const REMOVE_ENTRY = 'remove';
const DELETE_ENTRY = 'delete';

/**
 * The slim bar over the bank list while some questions are selected: how many, how to take the
 * rest of the filter, and one «Acciones» menu with what can be done with them. Presentational: the
 * page runs the actions.
 */
@Component({
  selector: 'app-theory-bank-bulk-bar',
  imports: [GenericButton, GenericDropdown, TheoryBankCategoryDrawerComponent, TPipe],
  template: `
    <section class="bar" role="region" [attr.aria-label]="'theoryBankUi.bulk.region' | t">
      <p class="count">
        {{
          (count() === 1 ? 'theoryBankUi.bulk.countOne' : 'theoryBankUi.bulk.countMany')
            | t: { n: count() }
        }}
      </p>
      <generic-button variant="ghost" size="sm" [disabled]="busy()" (click)="clear.emit()">
        {{ 'theoryBankUi.bulk.clear' | t }}
      </generic-button>
      @if (matching() > count()) {
        <generic-button
          variant="ghost"
          size="sm"
          [disabled]="busy()"
          (click)="selectMatching.emit()"
        >
          {{
            (filtered() ? 'theoryBankUi.bulk.selectMatching' : 'theoryBankUi.bulk.selectWhole')
              | t: { n: matching() }
          }}
        </generic-button>
      }
      <!-- Always in the page, so the screen reader hears it change: «3 de 12». -->
      <p class="progress" role="status">
        @if (progress(); as step) {
          {{ 'theoryBankUi.bulk.progress' | t: { done: step.done, total: step.total } }}
        }
      </p>
      <generic-dropdown
        class="actions"
        variant="secondary"
        size="sm"
        align="right"
        [label]="'theoryBankUi.bulk.actions' | t"
        [menuLabel]="'theoryBankUi.bulk.region' | t"
        [items]="menu()"
        [disabled]="busy()"
        (itemSelect)="run($event)"
      />
      @if (capped(); as cap) {
        <p class="cap" role="status">
          {{ 'theoryBankUi.bulk.capNotice' | t: { max: cap.max, total: cap.total } }}
        </p>
      }
    </section>
    <app-theory-bank-category-drawer
      [mode]="drawerMode()"
      [count]="count()"
      [options]="drawerOptions()"
      [open]="drawerOpen()"
      (openChange)="onDrawerOpen($event)"
      (confirmed)="onCategoryChosen($event)"
    />
  `,
  styleUrl: './theory-bank-bulk-bar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TheoryBankBulkBarComponent {
  /** How many questions are selected. */
  readonly count = input.required<number>();
  /** How many questions the list finds in all, to offer taking them all. */
  readonly matching = input(0);
  /** The list is narrowed by a search or a filter. */
  readonly filtered = input(false);
  /** An action is running: nothing else can be started. */
  readonly busy = input(false);
  /** How far the running action got. */
  readonly progress = input<BulkProgress | null>(null);
  /** Set when taking the whole filter was cut to the limit. */
  readonly capped = input<BulkCap | null>(null);
  /** The categories of the course to add to; none, no category actions. */
  readonly categories = input<GenericSelectOption[]>([]);
  /** The categories the selected questions have, to remove from; each says how many have it. */
  readonly removable = input<GenericComboboxOption[]>([]);

  /** «Limpiar selección». */
  readonly clear = output<void>();
  /** Take every question the list finds. */
  readonly selectMatching = output<void>();
  /** Add the selection to this category. */
  readonly addToCategory = output<number>();
  /** Take the selection out of this category. */
  readonly removeFromCategory = output<number>();
  /** «Borrar». */
  readonly remove = output<void>();

  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** What the category drawer is for, and whether it is on screen. */
  protected readonly drawerMode = signal<BulkCategoryMode>('add');
  protected readonly drawerOpen = signal(false);

  /**
   * One flat menu: the category is asked for in a drawer with a search, which holds up with a
   * hundred categories where a submenu would not. Without categories only «Borrar» is left;
   * «Quitar» waits for a selected question that has one.
   */
  protected readonly menu = computed((): GenericMenuItem[] => {
    this.i18n.lang();
    return [
      ...(this.categories().length > 0
        ? [
            { id: ADD_ENTRY, label: this.i18n.t('theoryBankUi.bulk.addToCategory') },
            {
              id: REMOVE_ENTRY,
              label: this.i18n.t('theoryBankUi.bulk.removeFromCategory'),
              disabled: this.removable().length === 0,
            },
          ]
        : []),
      { id: DELETE_ENTRY, label: this.i18n.t('theoryBankUi.bulk.delete'), danger: true },
    ];
  });

  /** The categories the drawer offers: all of the course to add, the selection's own to remove. */
  protected readonly drawerOptions = computed((): GenericComboboxOption[] =>
    this.drawerMode() === 'add'
      ? this.categories().map(option => ({ value: option.value, label: option.label }))
      : this.removable(),
  );

  /** Turns the entry picked in the menu into the drawer or the output. */
  protected run(item: GenericMenuItem): void {
    if (item.id === DELETE_ENTRY) {
      this.remove.emit();
    } else if (item.id === ADD_ENTRY || item.id === REMOVE_ENTRY) {
      this.drawerMode.set(item.id);
      this.drawerOpen.set(true);
    }
  }

  protected onCategoryChosen(id: number): void {
    if (this.drawerMode() === 'add') this.addToCategory.emit(id);
    else this.removeFromCategory.emit(id);
  }

  /** The menu entry that opened the drawer is gone: the focus goes back to «Acciones». */
  protected onDrawerOpen(open: boolean): void {
    this.drawerOpen.set(open);
    if (open) return;
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('generic-dropdown button')?.focus(),
      { injector: this.injector },
    );
  }
}

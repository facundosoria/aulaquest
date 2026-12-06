import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { GenericConfirmModal, GenericDrawer } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { errorCodeMessage } from '../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  CATEGORY_READ_ONLY_KEY,
  ItemCategory,
  isCategoryReadOnly,
} from '../../data-access/item-category.models';
import { ItemCategoryService } from '../../data-access/item-category.service';
import { parseBackendError } from '../../data-access/theory-bank.models';
import {
  CategoryRename,
  ItemCategoriesManagerComponent,
  SubcategoryCreate,
} from '../../ui/item-categories-manager/item-categories-manager.component';

/**
 * HU110: the side panel of the categories of the course, where they are created, renamed and
 * deleted, and subcategories are added, without leaving the screen. The bank and the composer of
 * challenges open the same one. It works on the categories the service holds for the course in use.
 */
@Component({
  selector: 'app-item-categories-drawer',
  imports: [
    GenericConfirmModal,
    GenericDrawer,
    ItemCategoriesManagerComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-drawer
      side="right"
      size="md"
      [(open)]="open"
      [title]="'theoryBankUi.categories.title' | t"
      [subtitle]="'theoryBankUi.categories.subtitle' | t"
      [closeLabel]="'theoryBankUi.close' | t"
    >
      <app-item-categories-manager
        [categories]="categories()"
        [loading]="categoryService.categories.isLoading() && !categoryService.categories.hasValue()"
        [failed]="!!categoryService.categories.error()"
        [busy]="busy()"
        [createError]="createError()"
        [renameError]="renameError()"
        [childError]="childError()"
        [status]="status()"
        [(newName)]="newName"
        [(editingId)]="renamingId"
        [(addingToId)]="addingToId"
        [(childName)]="childName"
        (create)="createCategory($event)"
        (createSub)="createSubcategory($event)"
        (rename)="renameCategory($event)"
        (remove)="deleting.set($event)"
        (retry)="categoryService.reload()"
      />
    </generic-drawer>

    <!-- Deleting a category leaves its questions in the bank: the confirmation says so. -->
    <generic-confirm-modal
      destructive
      [open]="deleting() !== null"
      [title]="'theoryBankUi.categories.deleteConfirm.title' | t: { name: deleting()?.name ?? '' }"
      [message]="deleteMessage()"
      [confirmLabel]="'theoryBankUi.categories.deleteConfirm.confirm' | t"
      [cancelLabel]="'theoryBankUi.categories.cancel' | t"
      (confirmed)="deleteCategory()"
      (cancelled)="cancelDelete()"
    />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ItemCategoriesDrawerComponent {
  protected readonly categoryService = inject(ItemCategoryService);
  private readonly i18n = inject(I18nPort);

  /** The panel is open (two-way). */
  readonly open = model(false);

  /** A category was renamed: the questions listed show its new name once reloaded. */
  readonly renamed = output<void>();
  /**
   * A category was deleted, and its subcategories with it: the ids of all of them, so a screen
   * filtering by any of them can stop (the filter would list nothing).
   */
  readonly deleted = output<number[]>();

  private readonly manager = viewChild(ItemCategoriesManagerComponent);

  protected readonly categories = computed((): ItemCategory[] =>
    this.categoryService.categories.hasValue() ? this.categoryService.categories.value() : [],
  );

  /** A create, rename or delete is running. */
  protected readonly busy = signal(false);
  protected readonly newName = signal('');
  protected readonly renamingId = signal<number | null>(null);
  protected readonly createError = signal('');
  protected readonly renameError = signal('');
  /** The category a subcategory is being added to, its typed name and why it could not be created. */
  protected readonly addingToId = signal<number | null>(null);
  protected readonly childName = signal('');
  protected readonly childError = signal('');
  /** Result of the last action, for screen readers. */
  protected readonly status = signal('');
  /** The category waiting for its delete confirmation, or null. */
  protected readonly deleting = signal<ItemCategory | null>(null);

  /** The confirmation of a deletion: it says that the subcategories go too, and how many. */
  protected readonly deleteMessage = computed((): string => {
    this.i18n.lang();
    const id = this.deleting()?.id;
    const n = this.categories().filter(
      category => id !== undefined && category.parentId === id,
    ).length;
    return n > 0
      ? this.i18n.t('theoryBankUi.categories.deleteConfirm.messageWithSubs', { n })
      : this.i18n.t('theoryBankUi.categories.deleteConfirm.message');
  });

  /**
   * Creates a category. A repeated name stays on the form, with the panel open.
   * @param name the trimmed name
   */
  protected createCategory(name: string): void {
    this.createError.set('');
    this.busy.set(true);
    this.categoryService.create(name).subscribe({
      next: created => {
        this.busy.set(false);
        this.newName.set('');
        this.status.set(this.i18n.t('theoryBankUi.categories.created', { name: created.name }));
      },
      error: err => {
        this.busy.set(false);
        this.createError.set(this.nameError(err));
      },
    });
  }

  /**
   * Creates a subcategory. Its errors (a repeated name among its siblings, the limit of 20) stay
   * on its own form.
   * @param create the parent and the trimmed name
   */
  protected createSubcategory({ parentId, name }: SubcategoryCreate): void {
    this.childError.set('');
    this.busy.set(true);
    this.categoryService.create(name, parentId).subscribe({
      next: created => {
        this.busy.set(false);
        this.childName.set('');
        this.addingToId.set(null);
        this.status.set(this.i18n.t('theoryBankUi.categories.created', { name: created.name }));
      },
      error: err => {
        this.busy.set(false);
        this.childError.set(this.nameError(err));
      },
    });
  }

  /**
   * Renames a category.
   * @param rename the category and its new name
   */
  protected renameCategory({ id, name }: CategoryRename): void {
    this.renameError.set('');
    this.busy.set(true);
    this.categoryService.rename(id, name).subscribe({
      next: renamed => {
        this.busy.set(false);
        this.renamingId.set(null);
        this.status.set(this.i18n.t('theoryBankUi.categories.renamed', { name: renamed.name }));
        this.renamed.emit();
      },
      error: err => {
        this.busy.set(false);
        this.renameError.set(this.nameError(err));
      },
    });
  }

  /** The professor confirmed: the category goes with its subcategories, its questions stay. */
  protected deleteCategory(): void {
    const category = this.deleting();
    if (!category) return;
    this.deleting.set(null);
    this.busy.set(true);
    // Read before the delete: the list reloads without them right after.
    const removed = [
      category.id,
      ...this.categories()
        .filter(candidate => candidate.parentId === category.id)
        .map(candidate => candidate.id),
    ];
    this.categoryService.delete(category.id).subscribe({
      next: () => {
        this.busy.set(false);
        this.deleted.emit(removed);
        this.status.set(this.i18n.t('theoryBankUi.categories.deleted', { name: category.name }));
        this.manager()?.focusList();
      },
      error: err => {
        this.busy.set(false);
        this.status.set(
          isCategoryReadOnly(err)
            ? this.i18n.t(CATEGORY_READ_ONLY_KEY)
            : (errorCodeMessage(err, this.i18n) ??
                this.i18n.t('theoryBankUi.categories.deleteFailed')),
        );
        this.manager()?.focusList();
      },
    });
  }

  /** Keeps the category and gives the focus back to the list. */
  protected cancelDelete(): void {
    this.deleting.set(null);
    this.manager()?.focusList();
  }

  /**
   * Why a name was refused: the backend names the field `name` (a repeated name is a 409).
   * @param err the failed create or rename
   * @returns the message to show next to the name
   */
  private nameError(err: unknown): string {
    const parsed = parseBackendError(this.i18n, err);
    if (isCategoryReadOnly(err)) return this.i18n.t(CATEGORY_READ_ONLY_KEY);
    return (
      parsed.fieldErrors['name'] ??
      parsed.fieldErrors['parent_id'] ??
      errorCodeMessage(err, this.i18n) ??
      this.i18n.t('theoryBankUi.categories.saveFailed')
    );
  }
}

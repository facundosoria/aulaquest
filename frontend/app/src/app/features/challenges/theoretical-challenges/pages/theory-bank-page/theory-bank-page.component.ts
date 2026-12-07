import { Location } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  DestroyRef,
  ElementRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Observable, Subscription, finalize } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericComboboxOption,
  GenericConfirmModal,
  GenericDataItem,
  GenericDataList,
  GenericDrawer,
  GenericDropdown,
  GenericEmptyState,
  GenericFitPage,
  GenericMenuItem,
  GenericPageCapacity,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericSpinner,
  GenericTableAction,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../../core/format';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../core/services/toast.service';
import { errorCode, errorCodeMessage, errorStatus } from '../../../../../core/http';

import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { cohortContextAiPermission } from '../../../utils/course-ai-permission';
import {
  BANK_LIST_PAGE_SIZE,
  BANK_SORT_FIELDS,
  BankPage,
  BankSort,
  theoryItemTypeLabel,
  TheoryItem,
  TheoryItemSummary,
  isTheoryItemType,
  parseBackendError,
} from '../../data-access/theory-bank.models';
import {
  ALL_CATEGORIES,
  CATEGORY_READ_ONLY_KEY,
  ItemCategory,
  MAX_CATEGORIES_PER_ITEM,
  UNCATEGORIZED,
  categoryLabels,
  categoryRows,
  hasParent,
  inTreeOrder,
  isCategoryReadOnly,
} from '../../data-access/item-category.models';
import { ItemCategoryService } from '../../data-access/item-category.service';
import {
  BULK_SELECTION_CAP,
  BulkCategoryMode,
  BulkOutcome,
  categoriesAfter,
  groupFailures,
  runBulk,
} from '../../data-access/bank-bulk-actions';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PAGE_SIZE_OPTIONS, parsePageSize } from '../../../../../core/pagination';
import { CourseTabHeaderComponent } from '../../../../../shared/ui/course-tab-header/course-tab-header.component';
import {
  bankUrl,
  editQuestionUrl,
  generatorUrl,
  importQuestionsUrl,
  newQuestionUrl,
  routeCohortId,
} from '../../data-access/course-bank';
import { TheoryBankService, bankSearchText } from '../../data-access/theory-bank.service';
import { GENERATOR_ENABLED } from '../../generator-flag';
import { ItemCategoriesDrawerComponent } from '../item-categories-drawer/item-categories-drawer.component';
import { ItemCategoryPickerComponent } from '../../ui/item-category-picker/item-category-picker.component';
import {
  BankRowAction,
  TheoryBankTableComponent,
  formatBankDate,
  formatCategories,
  formatUsage,
  formatVersion,
} from '../../ui/theory-bank-table/theory-bank-table.component';
import { TheoryBankCardsComponent } from '../../ui/theory-bank-cards/theory-bank-cards.component';
import {
  BulkCap,
  BulkProgress,
  TheoryBankBulkBarComponent,
} from '../../ui/theory-bank-bulk-bar/theory-bank-bulk-bar.component';
import { TheoryQuestionViewComponent } from '../../ui/theory-question-view/theory-question-view.component';
import { EDITABLE_THEORY_ITEM_TYPES } from '../../ui/theory-item-form/theory-item-form.component';
import { arrowPaging } from '../../ui/arrow-paging';
import { foldText } from '../../../../../core/utils/fold-text';

/** Select value that stands for "every type". */
export const ALL_TYPES = 'ALL';

/** Order the backend applies when none is asked for: newest questions first. */
export const DEFAULT_SORT = 'item_id,desc';

/** Wait after the last keystroke before searching, so each letter does not trigger requests. */
export const SEARCH_DELAY_MS = 500;

/** Minimum characters required to trigger automatic live search. */
export const SEARCH_MIN_LENGTH = 2;

/** How long a question just created or saved stays marked in the list if nothing is touched. */
export const HIGHLIGHT_MS = 6000;

/** UI preference: the view of the bank the professor chose last (`list-views` skill). */
export const VIEW_KEY = 'tpi.view.challenges.questionBank';

/** How one question of the list is measured: one row per question, under the header row. */
export const LIST_FIT = {
  itemWidth: 1,
  itemHeight: 59,
  gap: 0,
  // The header row of the table, and the pager below it with its gap and a little slack.
  footerHeight: 50 + 70,
  maxColumns: 1,
} as const;

/** How one question card is measured: up to four columns, the pager below them. */
export const CARDS_FIT = {
  itemWidth: 256,
  itemHeight: 228,
  gap: 16,
  // The pager below the cards, with its gap and a little slack.
  footerHeight: 70,
  maxColumns: 4,
} as const;

/**
 * The view of the bank the professor chose last.
 * @returns `cards` when it was saved, otherwise the list
 */
const savedViewMode = (): ViewMode => {
  try {
    return localStorage.getItem(VIEW_KEY) === 'cards' ? 'cards' : 'list';
  } catch {
    return 'list';
  }
};

/** The actions of the menu of each row. */
export const ROW_ACTIONS = {
  view: 'view',
  edit: 'edit',
  duplicate: 'duplicate',
  categories: 'categories',
  discard: 'discard',
} as const;

/** What a bulk action does, which decides how a refusal is explained. */
type BulkKind = 'categories' | 'delete';

/** What the last bulk action could not do: a title and, per reason, how many questions it hit. */
interface BulkReport {
  title: string;
  groups: { reason: string; count: number }[];
}

/** HU120: the options of the "Nueva pregunta" menu of a course with AI. */
const NEW_QUESTION_BY_HAND = 'by-hand';
const NEW_QUESTION_WITH_AI = 'with-ai';

/**
 * Reads a sort option value.
 * @param value a `field,dir` value
 * @returns the order, or undefined for the default or an unknown value
 */
export const parseSortOption = (value: string): BankSort | undefined => {
  const [field, direction] = value.split(',');
  if (value === DEFAULT_SORT || (direction !== 'asc' && direction !== 'desc')) {
    return undefined;
  }
  const known = BANK_SORT_FIELDS.find(candidate => candidate === field);
  return known ? { field: known, direction } : undefined;
};

/**
 * Professor-facing listing of the theory question bank (Desafíos teóricos), paginated,
 * filtered by question type, searched and ordered on the server (HU58).
 *
 * The search, the filters, the order and the page live in the URL, so Back and a reload keep
 * them. A click on a question opens it in a side panel, where it can be edited, duplicated,
 * categorized or retired without losing the list.
 */
@Component({
  selector: 'app-theory-bank-page',
  imports: [
    CourseTabHeaderComponent,
    TheoryBankBulkBarComponent,
    TheoryBankCardsComponent,
    TheoryBankTableComponent,
    TheoryQuestionViewComponent,
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericDropdown,
    GenericCallout,
    GenericConfirmModal,
    GenericDataList,
    GenericDrawer,
    GenericEmptyState,
    GenericFitPage,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    GenericSkeleton,
    GenericSpinner,
    GenericViewToggle,
    ItemCategoriesDrawerComponent,
    ItemCategoryPickerComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <!-- The breadcrumb places the bank; no tab bar of the theory challenges on top of it. -->
    <section class="bank-page" [attr.aria-busy]="items.isLoading()">
      <app-course-tab-header
        [heading]="'theoryBankUi.title' | t"
        [description]="'theoryBankUi.subtitle' | t"
      >
        <ng-container ngProjectAs="[actions]">
          <!-- HU111: the bank is always that of a course, read from the route. -->
          @if (cohortId() && canWriteBank()) {
            <!-- HU110: the categories are the course's; the bank without a course has none. -->
            <button
              genericButton
              variant="secondary"
              size="sm"
              type="button"
              aria-haspopup="dialog"
              [attr.aria-expanded]="managerOpen()"
              (click)="managerOpen.set(true)"
            >
              {{ 'theoryBankUi.categories.manage' | t }}
            </button>
            <!-- HU108: questions can also be imported from a file, into this course's bank. -->
            <a
              genericButton
              variant="secondary"
              size="sm"
              [routerLink]="importQuestionsLink()"
              queryParamsHandling="preserve"
            >
              {{ 'theoryBankUi.import.open' | t }}
            </a>
            <!-- The main action last, in primary. HU120: with AI, a new question is written by hand or generated. -->
            @if (offersGenerator()) {
              <generic-dropdown
                variant="primary"
                align="right"
                [label]="'theoryBankUi.newQuestion' | t"
                [menuLabel]="'theoryBankUi.newQuestionMenu' | t"
                [items]="newQuestionMenu()"
                (itemSelect)="createQuestion($event)"
              />
            } @else {
              <a genericButton variant="primary" size="sm" [routerLink]="newQuestionLink()">
                {{ 'theoryBankUi.newQuestion' | t }}
              </a>
            }
          }
        </ng-container>
      </app-course-tab-header>

      <div class="bank-filters">
        <!-- Searches as the professor types; Enter searches at once and the X clears it. -->
        <generic-search-field
          class="bank-search"
          [showLabel]="true"
          [label]="'theoryBankUi.searchLabel' | t"
          [placeholder]="'theoryBankUi.searchPlaceholder' | t"
          [clearLabel]="'theoryBankUi.clearSearchLabel' | t"
          [value]="searchInput()"
          (valueChange)="onSearchInput($event)"
          (keydown.enter)="applySearch()"
        />
        <div class="bank-filter">
          <generic-select
            [label]="'theoryBankUi.typeLabel' | t"
            [options]="typeOptions()"
            [value]="selectedTypeValue()"
            (valueChange)="onTypeChange($event)"
          />
        </div>
        <!-- The category filters go last; HU110: the bank without a course has no categories. -->
        @if (cohortId()) {
          <div class="bank-filter">
            <generic-select
              [label]="'theoryBankUi.categories.filterLabel' | t"
              [options]="categoryOptions()"
              [value]="selectedCategoryValue()"
              (valueChange)="onCategoryChange($event)"
            />
          </div>
          <!-- The subcategories of the category chosen; «Todas» keeps all of them. -->
          @if (subcategoryOptions().length > 0) {
            <div class="bank-filter">
              <generic-select
                [label]="'theoryBankUi.categories.subFilterLabel' | t"
                [options]="subcategoryOptions()"
                [value]="selectedSubcategoryValue()"
                (valueChange)="onSubcategoryChange($event)"
              />
            </div>
          }
        }
        @if (activeFilterCount() > 0) {
          <generic-button class="clear-filters" variant="ghost" size="sm" (click)="clearFilters()">
            {{ 'common.actions.clearFiltersCount' | t: { count: activeFilterCount() } }}
          </generic-button>
        }
        <!-- The same count the live status announces, quiet and always in sight. -->
        @if (visibleCount(); as count) {
          <p class="bank-count">{{ count }}</p>
        }
        <generic-view-toggle
          class="view-toggle"
          size="control"
          [mode]="viewMode()"
          (modeChange)="setViewMode($event)"
          [groupLabel]="'theoryBankUi.view.label' | t"
          [cardsLabel]="'theoryBankUi.view.cards' | t"
          [cardsTitle]="'theoryBankUi.view.cardsTitle' | t"
          [listLabel]="'theoryBankUi.view.list' | t"
          [listTitle]="'theoryBankUi.view.listTitle' | t"
        />
      </div>
      @if (searchTooShort()) {
        <!-- One letter does not search: the list still shows the last search applied. -->
        <p class="search-short" role="status">
          {{ 'theoryBankUi.searchTooShort' | t: { n: searchMinLength } }}
        </p>
      }

      <!-- Both views show the questions the professor picks per page and grow with them: the page
           scrolls, never an inner box. The area is measured only for the columns of the cards. -->
      <div
        class="bank-results"
        genericFitPage
        [itemWidth]="fit().itemWidth"
        [itemHeight]="fit().itemHeight"
        [gap]="fit().gap"
        [footerHeight]="fit().footerHeight"
        [maxColumns]="fit().maxColumns"
        (capacityChange)="onCapacity($event)"
      >
        <p class="tpi-sr-only" role="status">{{ statusText() }}</p>
        <!-- A question just created that the active filters hide: say where it went, offer to show it. -->
        @if (createdNotice(); as notice) {
          <generic-callout class="created-notice" tone="info" [live]="true">
            <p>{{ 'theoryBankUi.createdNotice.message' | t: { where: notice.where } }}</p>
            <div action class="created-notice-actions">
              <generic-button variant="secondary" size="sm" (click)="showCreated()">
                {{ 'theoryBankUi.createdNotice.show' | t }}
              </generic-button>
              <generic-button variant="ghost" size="sm" (click)="dismissCreatedNotice()">
                {{ 'theoryBankUi.createdNotice.dismiss' | t }}
              </generic-button>
            </div>
          </generic-callout>
        }
        <!-- The questions ticked in the list, and what can be done with them together. -->
        @if (canWriteBank() && viewMode() === 'list' && selectedCount() > 0) {
          <app-theory-bank-bulk-bar
            class="bulk-bar"
            [count]="selectedCount()"
            [matching]="totalItems()"
            [filtered]="activeFilterCount() > 0"
            [busy]="bulkBusy() || selectingAll()"
            [progress]="bulkProgress()"
            [capped]="bulkCap()"
            [categories]="bulkCategoryOptions()"
            [removable]="bulkRemovableOptions()"
            (clear)="clearSelection()"
            (selectMatching)="selectAllMatching()"
            (addToCategory)="bulkCategory($event, 'add')"
            (removeFromCategory)="bulkCategory($event, 'remove')"
            (remove)="askBulkDelete()"
          />
        }
        <!-- What a bulk action could not do, and why; the ones that failed stay selected. -->
        @if (bulkReport(); as report) {
          <generic-callout class="bulk-report" tone="warning" [live]="true" [title]="report.title">
            <ul class="bulk-report-list">
              @for (group of report.groups; track group.reason) {
                <li>
                  {{
                    'theoryBankUi.bulk.failedReason' | t: { n: group.count, reason: group.reason }
                  }}
                </li>
              }
            </ul>
            <p>{{ 'theoryBankUi.bulk.failedHint' | t }}</p>
            <div action>
              <generic-button variant="ghost" size="sm" (click)="bulkReport.set(null)">
                {{ 'theoryBankUi.bulk.dismiss' | t }}
              </generic-button>
            </div>
          </generic-callout>
        }
        <!-- Loading, or still measuring how many questions fit before asking for them. -->
        @if ((items.isLoading() || !service.pageSizeMeasured()) && !lastPage()) {
          <div class="bank-skeleton" aria-hidden="true">
            @for (row of skeletonRows(); track row) {
              <generic-skeleton variant="text" [lines]="1" />
            }
          </div>
        } @else if (items.error() && !lastPage()) {
          <generic-callout tone="danger" [title]="'theoryBankUi.loadFailedTitle' | t">
            <p>{{ 'theoryBankUi.loadFailedBody' | t }}</p>
            <generic-button variant="ghost" size="sm" (click)="items.reload()">
              {{ 'theoryBankUi.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (totalItems() === 0) {
          <generic-empty-state [title]="emptyTitle()" [description]="emptyDescription()">
            @if (activeFilterCount() > 0) {
              <generic-button action variant="ghost" size="sm" (click)="clearFilters()">
                {{ 'common.actions.clearFilters' | t }}
              </generic-button>
            } @else if (cohortId() && canWriteBank()) {
              @if (offersGenerator()) {
                <generic-dropdown
                  action
                  variant="primary"
                  [label]="'theoryBankUi.newQuestion' | t"
                  [menuLabel]="'theoryBankUi.newQuestionMenu' | t"
                  [items]="newQuestionMenu()"
                  (itemSelect)="createQuestion($event)"
                />
              } @else {
                <a genericButton action variant="primary" [routerLink]="newQuestionLink()">
                  {{ 'theoryBankUi.newQuestion' | t }}
                </a>
              }
            }
          </generic-empty-state>
        } @else {
          <div #results class="bank-table-container" tabindex="-1">
            @if (items.error()) {
              <generic-callout tone="danger" [title]="'theoryBankUi.refreshFailedTitle' | t">
                <p>{{ 'theoryBankUi.refreshFailedBody' | t }}</p>
                <generic-button variant="ghost" size="sm" (click)="items.reload()">
                  {{ 'theoryBankUi.retry' | t }}
                </generic-button>
              </generic-callout>
            }
            @if (viewMode() === 'cards') {
              <app-theory-bank-cards
                [items]="pageItems()"
                [parentNames]="parentNames()"
                [columns]="cardColumns()"
                [actions]="rowActions()"
                [selectedId]="markedId()"
                (open)="openPreview($event)"
                (action)="onRowAction($event)"
              />
            } @else {
              <app-theory-bank-table
                [caption]="'theoryBankUi.title' | t"
                [items]="pageItems()"
                [parentNames]="parentNames()"
                [actions]="rowActions()"
                [selectedId]="markedId()"
                [sort]="service.sort()"
                [selectable]="canWriteBank()"
                [checkedIds]="pageCheckedIds()"
                [selectionLocked]="bulkBusy()"
                (selectionChange)="onSelectionChange($event)"
                (sortChange)="onSortChange($event)"
                (rowClick)="openPreview($event)"
                (action)="onRowAction($event)"
              />
            }
            @if (totalItems() > 0) {
              <div class="pagination">
                <generic-pagination
                  [page]="currentPage()"
                  (pageChange)="goToPage($event)"
                  [total]="totalItems()"
                  [pageSize]="pageSize()"
                  [pageSizeOptions]="listPageSizeOptions()"
                  allowCustomPageSize
                  (pageSizeChange)="onListPageSizeChange($event)"
                  [noun]="'theoryBankUi.questionsNoun' | t"
                  [showingLabel]="'common.pagination.showing' | t"
                  [ofLabel]="'common.pagination.of' | t"
                  [pageSizeLabel]="'common.pagination.pageSize' | t"
                  [navLabel]="'common.pagination.nav' | t"
                  [previousLabel]="'common.pagination.previous' | t"
                  [nextLabel]="'common.pagination.next' | t"
                  [pageLabel]="'common.pagination.page' | t"
                />
              </div>
            }
          </div>
        }
      </div>
    </section>

    <!-- A question at a glance: its data, how the student sees it and what can be done with it. -->
    <generic-drawer
      side="right"
      size="lg"
      [open]="previewing() !== null"
      [title]="previewTypeLabel()"
      [subtitle]="previewVersionLabel()"
      [closeLabel]="'theoryBankUi.close' | t"
      (closed)="closePreview()"
    >
      @if (previewing(); as item) {
        <div class="preview-body">
          <!-- The actions of the question sit at the top right, below the header of the panel. -->
          <div class="preview-menu">
            <generic-dropdown
              variant="secondary"
              align="right"
              iconOnly
              iconOnlyTouchTarget
              [label]="'theoryBankUi.preview.moreActions' | t"
              [items]="previewMenu()"
              (itemSelect)="onPreviewAction($event, item)"
            />
          </div>
          <generic-data-list dense [columns]="2" [items]="previewData()" />
          <section class="preview-question" aria-labelledby="bank-preview-student">
            <h3 id="bank-preview-student" class="preview-heading">
              {{ 'theoryBankUi.preview.studentView' | t }}
            </h3>
            @if (preview.isLoading()) {
              <generic-spinner size="sm" [label]="'theoryBankUi.preview.loading' | t" />
            } @else if (preview.error()) {
              <generic-callout tone="danger" [title]="'theoryBankUi.preview.failed' | t">
                <generic-button variant="ghost" size="sm" (click)="preview.reload()">
                  {{ 'theoryBankUi.retry' | t }}
                </generic-button>
              </generic-callout>
            } @else if (preview.hasValue()) {
              <app-theory-question-view
                [statement]="preview.value().statement"
                [type]="preview.value().type"
                [payload]="preview.value().payload"
              />
            }
          </section>
        </div>
      }
      <div footer class="preview-actions">
        @if (canWriteBank() && previewing(); as item) {
          <a genericButton variant="primary" [routerLink]="editLink(item)">
            {{ 'theoryBankUi.actions.edit' | t }}
          </a>
        }
      </div>
    </generic-drawer>

    <!-- HU110: the categories of the course, created, renamed and deleted without leaving the bank. -->
    @if (canWriteBank()) {
      <app-item-categories-drawer
        [(open)]="managerOpen"
        (renamed)="service.reload()"
        (deleted)="onCategoryDeleted($event)"
      />
    }

    <!-- HU110: the categories of one question, from its row; saving them creates no version. -->
    <generic-drawer
      side="right"
      size="md"
      [open]="canWriteBank() && assigning() !== null"
      [title]="'theoryBankUi.categories.assignTitle' | t"
      [subtitle]="assigning()?.statement ?? ''"
      [closeLabel]="'theoryBankUi.close' | t"
      (closed)="assigning.set(null)"
    >
      @if (canWriteBank() && assigning()) {
        <div class="assign-body">
          @if (assignError()) {
            <generic-callout tone="danger" [title]="'theoryBankUi.categories.assignFailed' | t">
              <p>{{ assignError() }}</p>
            </generic-callout>
          }
          <app-item-category-picker
            [categories]="categories()"
            [label]="'theoryBankUi.categories.pickerLabel' | t"
            [(selected)]="assignedIds"
          />
          <div class="assign-actions">
            <generic-button variant="ghost" (click)="assigning.set(null)">
              {{ 'theoryBankUi.categories.cancel' | t }}
            </generic-button>
            <generic-button
              variant="primary"
              [disabled]="categoryBusy()"
              (click)="saveAssignment()"
            >
              {{ 'theoryBankUi.categories.save' | t }}
            </generic-button>
          </div>
        </div>
      }
    </generic-drawer>

    <!-- Logical deletion (HU59 #3023) from the list, without opening the editor. -->
    <generic-confirm-modal
      destructive
      [open]="canWriteBank() && discarding() !== null"
      [title]="'theoryBankUi.editor.discardConfirm.title' | t"
      [message]="'theoryBankUi.editor.discardConfirm.message' | t"
      [confirmLabel]="'theoryBankUi.editor.discardConfirm.confirm' | t"
      [cancelLabel]="'theoryBankUi.editor.cancel' | t"
      (confirmed)="confirmDiscard()"
      (cancelled)="discarding.set(null)"
    >
      @if (discarding(); as item) {
        <blockquote class="question-quote">{{ item.statement }}</blockquote>
      }
    </generic-confirm-modal>

    <!-- The same, for every selected question at once: it says how many are in use in quizzes. -->
    <generic-confirm-modal
      destructive
      [open]="canWriteBank() && bulkConfirmingDelete()"
      [title]="'theoryBankUi.bulk.deleteTitle' | t"
      [message]="bulkDeleteMessage()"
      [confirmLabel]="'theoryBankUi.bulk.deleteConfirm' | t"
      [cancelLabel]="'theoryBankUi.editor.cancel' | t"
      (confirmed)="confirmBulkDelete()"
      (cancelled)="bulkConfirmingDelete.set(false)"
    >
      @if (bulkUsedCount() > 0) {
        <p>{{ 'theoryBankUi.bulk.deleteUsedNote' | t: { used: bulkUsedCount() } }}</p>
      }
    </generic-confirm-modal>
  `,
  styleUrls: ['./theory-bank-page.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // The first touch of the list ends the "just created" mark, so it is not shown again later.
  host: {
    '(click)': 'onInteraction($event)',
    '(keydown)': 'onInteraction($event)',
  },
})
export class TheoryBankPageComponent implements OnInit {
  protected readonly service = inject(TheoryBankService);
  protected readonly categoryService = inject(ItemCategoryService);
  private readonly router = inject(Router);
  private readonly document = inject(DOCUMENT);
  private readonly location = inject(Location);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly toast = inject(ToastService);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  /** HU85: the generator button shows only when the generator is enabled, like its route. */
  protected readonly generatorEnabled = GENERATOR_ENABLED;

  /** HU111: the course whose bank this is, read from the route (undefined only before it is read). */
  protected readonly cohortId = routeCohortId();

  /** The course the layout loaded: it says whether the course has AI. */
  private readonly course = inject(CohortContextFacade);

  /**
   * HU120: the generator is offered only in a course with AI: without it, a course can only have
   * questions written by hand. Like the course AI pages, only an explicit `true` of this same
   * course shows it; while the course is loading, or when it is another one, it stays hidden.
   */
  protected readonly courseHasAi = computed(
    () => cohortContextAiPermission(this.cohortId(), this.course) === 'allowed',
  );

  private readonly permissions = inject(PermissionsService);
  /** Item writing is separate from the read permission that opens the course bank. */
  protected readonly canWriteBank = computed(() => this.permissions.can('writeTheoreticalBank'));

  /**
   * The generator is offered only where its route would let the session in: enabled, in a course
   * with AI, and with the capability its `permissionGuard` asks for.
   */
  protected readonly offersGenerator = computed(
    () => this.generatorEnabled && this.courseHasAi() && this.permissions.can('generateQuestions'),
  );

  /** HU120: how a new question can be made in a course with AI. */
  protected readonly newQuestionMenu = computed((): GenericMenuItem[] => {
    this.i18n.lang();
    if (!this.canWriteBank()) return [];
    return [
      { id: NEW_QUESTION_BY_HAND, label: this.i18n.t('theoryBankUi.newQuestionByHand') },
      { id: NEW_QUESTION_WITH_AI, label: this.i18n.t('theoryBankUi.generate') },
    ];
  });

  /**
   * Opens the editor for a question written by hand, or the generator of this course (HU120).
   * @param item the option picked in the "Nueva pregunta" menu
   */
  protected createQuestion(item: GenericMenuItem): void {
    if (!this.canWriteBank()) return;
    if (item.id === NEW_QUESTION_WITH_AI) {
      this.openGenerator();
      return;
    }
    void this.router.navigate(this.newQuestionLink());
  }

  /** H-48: opens the generator of this course, the same place the "Nueva pregunta" menu leads to. */
  protected openGenerator(): void {
    void this.router.navigateByUrl(generatorUrl(this.cohortId()));
  }

  /**
   * The listing follows the course of the route. ngOnInit sets it too: this effect first runs after
   * the first render, too late for the reload in ngOnInit, which would list the course seen before;
   * ngOnInit runs once, and this effect covers moving to another course, which reuses this page.
   */
  private readonly followCourse = effect(() => {
    this.service.useCourse(this.cohortId());
    this.categoryService.useCourse(this.cohortId());
  });

  /** Item ID of a question the editor just created: the bank lists it from the start, marked. */
  readonly created = input<string | undefined>();

  /** Item ID of a question the editor just saved: it is marked in the list. */
  readonly highlight = input<string | undefined>();

  /** Query parameters of the URL that carry the state of the listing. */
  readonly q = input<string | undefined>();
  readonly type = input<string | undefined>();
  readonly category = input<string | undefined>();
  readonly sort = input<string | undefined>();
  /** One-based page of the URL. */
  readonly page = input<string | undefined>();

  /** Questions per page, as the professor picks them: the rows of the table or the cards. */
  readonly listPageSize = signal(BANK_LIST_PAGE_SIZE);
  /** The standard sizes, plus a typed one (35) so the selector can show it. */
  readonly listPageSizeOptions = computed(() =>
    [...new Set([...PAGE_SIZE_OPTIONS.list, this.listPageSize()])].sort(
      (left, right) => left - right,
    ),
  );

  /** The question the professor just created or saved, marked in the list. */
  readonly highlightedId = signal<number | null>(null);

  /** Table or cards; the list is the default, since the bank is dense data to compare. */
  readonly viewMode = signal<ViewMode>(savedViewMode());

  /**
   * Shows the table or the cards, and remembers the choice for the next visit.
   * @param mode the chosen view
   */
  setViewMode(mode: ViewMode): void {
    if (mode === this.viewMode()) return;
    this.viewMode.set(mode);
    // The cards have no checkboxes: what was selected would be out of sight.
    if (mode === 'cards') this.clearSelection();
    try {
      localStorage.setItem(VIEW_KEY, mode);
    } catch {
      // The preference is a convenience: without storage the default view is used.
    }
  }

  private searchTimer: ReturnType<typeof setTimeout> | undefined;
  private highlightTimer: ReturnType<typeof setTimeout> | undefined;

  /** The question just created to check against the filters in use; undefined when there is none. */
  private readonly createdToCheck = signal<number | undefined>(undefined);

  /**
   * The question just created, read once to tell whether the filters in use hide it. A failed
   * read says nothing: the toast of the editor already confirmed the save. `getItem` asks for
   * inline errors, so this read raises no toast either.
   */
  private readonly createdItem = rxResource({
    params: () => this.createdToCheck(),
    stream: ({ params }) => this.service.getItem(params),
  });

  /** The professor closed the notice; it stays closed. */
  private readonly createdNoticeDismissed = signal(false);

  /**
   * Where a question just created went, when the filters in use hide it; null otherwise. It
   * goes away by itself once the filters list the question.
   */
  readonly createdNotice = computed((): { id: number; where: string; item: TheoryItem } | null => {
    if (this.createdNoticeDismissed() || !this.createdItem.hasValue()) return null;
    const item = this.createdItem.value();
    if (this.matchesFilters(item)) return null;
    const categories = (item.categories ?? []).map(category => category.name);
    const where = [
      theoryItemTypeLabel(this.i18n, item.type),
      categories.length ? categories.join(', ') : this.i18n.t('theoryBankUi.categories.none'),
    ].join(' · ');
    return { id: item.itemId, where, item };
  });

  /** Closes the notice without touching the filters. */
  dismissCreatedNotice(): void {
    this.createdNoticeDismissed.set(true);
  }

  /**
   * The first touch of the page ends the mark; the notice that offers to show the question is not one.
   * @param event the click or key press
   */
  protected onInteraction(event: Event): void {
    if (event.target instanceof Element && event.target.closest('.created-notice')) return;
    this.clearHighlight();
  }

  /** Ends the mark of the question just created or saved; the open question keeps its own. */
  clearHighlight(): void {
    clearTimeout(this.highlightTimer);
    if (this.highlightedId() !== null) {
      this.highlightedId.set(null);
    }
  }

  /**
   * Best-effort approximation of whether the search, type and category in use would list a
   * question. The search is cut like the one sent and compared ignoring case and accents; the
   * backend has the final word on what it matches, so this only decides whether to show a notice.
   * @param item the question
   * @returns true when the listing probably includes it
   */
  private matchesFilters(item: TheoryItem): boolean {
    const type = this.service.selectedType();
    if (type && item.type !== type) return false;
    const category = this.service.selectedCategory();
    if (category) {
      const ids = (item.categories ?? []).map(candidate => String(candidate.id));
      if (category === UNCATEGORIZED ? ids.length > 0 : !ids.includes(category)) return false;
    }
    const search = foldText(bankSearchText(this.service.search()));
    return !search || foldText(item.statement).includes(search);
  }

  /** "Ver": drops the search and filters and the order, so the new question is in sight, marked. */
  showCreated(): void {
    const notice = this.createdNotice();
    if (!notice) return;
    this.createdNoticeDismissed.set(true);
    this.clearFilters();
    this.service.sortBy(undefined);
    this.highlightedId.set(notice.id);
    clearTimeout(this.highlightTimer);
    this.highlightTimer = setTimeout(() => this.clearHighlight(), HIGHLIGHT_MS);
  }

  ngOnInit(): void {
    // Before the first reload, so it never lists the bank of the course seen before.
    this.service.useCourse(this.cohortId());
    // The listing stays as the professor left it, also after creating a question.
    this.applyUrlState();
    const created = Number(this.created());
    this.searchInput.set(this.service.search());
    this.highlightedId.set(created || Number(this.highlight()) || null);
    if (this.highlightedId()) {
      this.highlightTimer = setTimeout(() => this.clearHighlight(), HIGHLIGHT_MS);
    }
    if (created && this.activeFilterCount() > 0) {
      this.createdToCheck.set(created);
    }
    this.service.items.reload();
    afterNextRender(
      () => {
        // Without a way to measure (an old browser), the default page size is asked for.
        if (typeof ResizeObserver === 'undefined') {
          this.service.setPageSize(BANK_LIST_PAGE_SIZE);
        }
      },
      { injector: this.injector },
    );
  }

  /** Fewer letters than a search needs, typed in the box: the list keeps the last search. */
  readonly searchTooShort = computed(() => {
    const length = this.searchInput().trim().length;
    return length > 0 && length < SEARCH_MIN_LENGTH;
  });

  /** Letters a search needs, for its hint. */
  protected readonly searchMinLength = SEARCH_MIN_LENGTH;

  /** Text typed in the search box, ahead of the search actually applied. */
  readonly searchInput = signal(this.service.search());

  /** Reactive bank listing. */
  readonly items = this.service.items;

  /**
   * Last successfully fetched page of bank items.
   * Angular's `httpResource` clears its `value` (and `hasValue()` drops to false)
   * whenever request parameters change. Preserving the last known good page
   * across refetches prevents the UI from tearing down the table and flashing
   * the spinner on sub-second queries.
   */
  readonly lastPage = linkedSignal<
    { page: BankPage<TheoryItemSummary> | undefined; course: string | undefined },
    BankPage<TheoryItemSummary> | undefined
  >({
    source: () => ({ page: this.items.value(), course: this.service.cohortId() }),
    // The page kept while loading belongs to the same course: another course starts empty.
    computation: (current, prev) =>
      current.page ?? (prev && prev.source.course === current.course ? prev.value : undefined),
  });

  /** Options of the type filter: every type first, then one per type. */
  readonly typeOptions = computed((): GenericSelectOption[] => {
    this.i18n.lang();
    return [
      { value: ALL_TYPES, label: this.i18n.t('theoryBankUi.allTypes') },
      ...EDITABLE_THEORY_ITEM_TYPES.map(type => ({
        value: type,
        label: theoryItemTypeLabel(this.i18n, type),
      })),
    ];
  });

  /** Value shown by the type filter. */
  readonly selectedTypeValue = computed(() => this.service.selectedType() ?? ALL_TYPES);

  /** Zero-based page currently listed. */
  readonly currentPage = this.service.currentPage;

  /** Questions per page: what the professor picked in the selector, in both views. */
  readonly pageSize = this.service.pageSize;

  /** Columns of the cards, as many as the width fits; the list has one. */
  readonly cardColumns = signal(1);

  /** Size of one question in the current view, for measuring how many columns fit. */
  readonly fit = computed(() => (this.viewMode() === 'cards' ? CARDS_FIT : LIST_FIT));

  /**
   * Lays the cards out in as many columns as the width fits. The rows are not measured: the area
   * grows with the questions picked, so its height would only feed itself back.
   * @param capacity columns that fit, measured by the area
   */
  onCapacity(capacity: GenericPageCapacity): void {
    this.cardColumns.set(capacity.columns);
    // The first measure also tells the service the page size is settled, so the list loads.
    this.service.setPageSize(this.listPageSize());
  }

  /** Changes the questions per page and returns to the first page. */
  onListPageSizeChange(size: number): void {
    const valid = parsePageSize(size, this.listPageSize());
    if (valid === this.listPageSize()) return;
    this.listPageSize.set(valid);
    this.service.setPageSize(valid);
    this.service.goToPage(0);
    this.results()?.nativeElement.focus();
  }

  /** Questions of the current page. */
  readonly pageItems = computed(() => this.lastPage()?.content ?? []);

  /** How many of the search and the filters narrow the list; the order is not one of them. */
  readonly activeFilterCount = computed(
    () =>
      [this.service.search(), this.service.selectedType(), this.service.selectedCategory()].filter(
        Boolean,
      ).length,
  );

  /** HU110: the professor's categories, by name. */
  readonly categories = computed((): readonly ItemCategory[] =>
    this.categoryService.categories.hasValue() ? this.categoryService.categories.value() : [],
  );

  /** Options of the category filter: every question, the ones without a category, then each one. */
  readonly categoryOptions = computed((): GenericSelectOption[] => {
    this.i18n.lang();
    return [
      { value: ALL_CATEGORIES, label: this.i18n.t('theoryBankUi.categories.all') },
      { value: UNCATEGORIZED, label: this.i18n.t('theoryBankUi.categories.none') },
      // First level only: a category counts the questions of its subcategories, which have their own filter.
      ...categoryRows(this.categories())
        .filter(({ depth }) => depth === 0)
        .map(({ category }) => ({
          value: String(category.id),
          label: this.i18n.t('theoryBankUi.categories.optionWithCount', {
            name: category.name,
            n: category.itemCount,
          }),
        })),
    ];
  });

  /** The first-level category of the filter: the parent when a subcategory is chosen. */
  private readonly filteredParentId = computed((): string | undefined => {
    const selected = this.service.selectedCategory();
    const category = this.categories().find(candidate => String(candidate.id) === selected);
    return category && hasParent(category) ? String(category.parentId) : selected;
  });

  /** Value shown by the category filter. */
  readonly selectedCategoryValue = computed(() => this.filteredParentId() ?? ALL_CATEGORIES);

  /** Options of the subcategory filter: «Todas» and each subcategory of the category chosen; none if it has none. */
  readonly subcategoryOptions = computed((): GenericSelectOption[] => {
    this.i18n.lang();
    const parent = this.filteredParentId();
    const children = this.categories()
      .filter(category => hasParent(category) && String(category.parentId) === parent)
      .sort((a, b) => a.name.localeCompare(b.name));
    if (children.length === 0) return [];
    return [
      { value: ALL_CATEGORIES, label: this.i18n.t('theoryBankUi.categories.allSubs') },
      ...children.map(category => ({
        value: String(category.id),
        label: this.i18n.t('theoryBankUi.categories.optionWithCount', {
          name: category.name,
          n: category.itemCount,
        }),
      })),
    ];
  });

  /** Value shown by the subcategory filter: the subcategory chosen, or «Todas». */
  readonly selectedSubcategoryValue = computed(() =>
    this.service.selectedCategory() !== this.filteredParentId()
      ? (this.service.selectedCategory() ?? ALL_CATEGORIES)
      : ALL_CATEGORIES,
  );

  /** The drawer of the categories is open. */
  readonly managerOpen = signal(false);
  /** An assignment of categories is running. */
  readonly categoryBusy = signal(false);

  /** The question whose categories are being chosen from its row, or null. */
  readonly assigning = signal<TheoryItemSummary | null>(null);
  readonly assignedIds = signal<number[]>([]);
  readonly assignError = signal('');

  /** The questions ticked for a bulk action, across every page, by id. */
  private readonly selection = signal<ReadonlyMap<number, TheoryItemSummary>>(new Map());

  /** How many questions are selected for a bulk action, across every page. */
  readonly selectedCount = computed(() => this.selection().size);

  /** The selected questions; the ones on this page as the list shows them now. */
  private readonly selectedItems = computed((): TheoryItemSummary[] => {
    const onPage = new Map(this.pageItems().map(item => [item.itemId, item]));
    return [...this.selection()].map(([id, stored]) => onPage.get(id) ?? stored);
  });

  /** The selected questions of the page on screen: the ones its table shows ticked. */
  readonly pageCheckedIds = computed(() =>
    this.pageItems()
      .map(item => item.itemId)
      .filter(id => this.selection().has(id)),
  );

  /** A bulk action is running: no other one is started meanwhile. */
  readonly bulkBusy = signal(false);
  /** Whether the whole list of the filter is being fetched to select it. */
  readonly selectingAll = signal(false);
  private matching: Subscription | undefined;
  /** How far the running bulk action got. */
  readonly bulkProgress = signal<BulkProgress | null>(null);
  /** Set when «select all of the filter» was cut to the limit. */
  readonly bulkCap = signal<BulkCap | null>(null);
  /** What the last bulk action could not do; closed by the professor. */
  readonly bulkReport = signal<BulkReport | null>(null);
  /** The bulk delete waits for its confirmation. */
  readonly bulkConfirmingDelete = signal(false);

  /** The categories of the course a bulk action can add to or take out of; a subcategory says its parent. */
  readonly bulkCategoryOptions = computed((): GenericSelectOption[] => {
    if (!this.cohortId()) return [];
    const labels = categoryLabels(this.categories());
    return inTreeOrder(this.categories()).map(category => ({
      value: String(category.id),
      label: labels.get(category.id) ?? category.name,
    }));
  });

  /** The categories the selected questions have, to take out of, each with how many have it. */
  readonly bulkRemovableOptions = computed((): GenericComboboxOption[] => {
    const held = new Map<number, number>();
    for (const item of this.selectedItems()) {
      for (const category of item.categories ?? []) {
        held.set(category.id, (held.get(category.id) ?? 0) + 1);
      }
    }
    return this.bulkCategoryOptions()
      .filter(option => held.has(Number(option.value)))
      .map(option => ({
        value: option.value,
        label: option.label,
        badge: String(held.get(Number(option.value))),
      }));
  });

  /** How many of the selected questions some quiz holds a copy of. */
  readonly bulkUsedCount = computed(
    () => this.selectedItems().filter(item => item.usedInContents > 0).length,
  );

  /** What the confirmation of the bulk delete says. */
  readonly bulkDeleteMessage = computed(() => {
    this.i18n.lang();
    return this.i18n.t('theoryBankUi.bulk.deleteMessage', { n: this.selectedCount() });
  });

  /** The question open in the side panel, or null. */
  readonly previewing = signal<TheoryItemSummary | null>(null);

  /** The question waiting for its retire confirmation, or null. */
  readonly discarding = signal<TheoryItemSummary | null>(null);

  /** A retire is running: no other one is asked meanwhile. */
  readonly discardBusy = signal(false);

  /** The content of the open question, read when the panel opens. */
  readonly preview = rxResource({
    params: () => this.previewing()?.itemId,
    stream: ({ params }) => this.service.getItem(params),
  });

  /** The name of the parent of each subcategory: the list and the panel show categories only. */
  readonly parentNames = computed((): ReadonlyMap<number, string> => {
    const byId = new Map(this.categories().map(category => [category.id, category.name]));
    return new Map(
      this.categories()
        .filter(hasParent)
        .flatMap(category => {
          const parent = byId.get(category.parentId);
          return parent === undefined ? [] : [[category.id, parent] as const];
        }),
    );
  });

  /** The data of the open question, as the list shows them. */
  readonly previewData = computed((): GenericDataItem[] => {
    this.i18n.lang();
    const item = this.previewing();
    if (!item) return [];
    const label = (key: string): string => this.i18n.t(`theoryBankUi.table.${key}`);
    return [
      { label: label('versionHeader'), value: formatVersion(this.i18n, item) },
      { label: label('usage'), value: formatUsage(this.i18n, item.usedInContents) },
      {
        label: label('categories'),
        value: formatCategories(this.i18n, item, this.parentNames()),
      },
      { label: label('lastEdit'), value: formatBankDate(item.createdAt, this.regionalFormat) },
    ];
  });

  /** Type of the open question, under its title. */
  readonly previewTypeLabel = computed(() => {
    this.i18n.lang();
    const item = this.previewing();
    return item ? theoryItemTypeLabel(this.i18n, item.type) : '';
  });

  /** Version of the open question, under its title. */
  readonly previewVersionLabel = computed(() => {
    this.i18n.lang();
    const item = this.previewing();
    return item ? this.i18n.t('theoryBankUi.preview.version', { number: item.versionNumber }) : '';
  });

  /** The row marked in the list: the open question, or the one just created or saved. */
  readonly markedId = computed(() => this.previewing()?.itemId ?? this.highlightedId());

  /** The list, where the focus goes after moving to another page. */
  private readonly results = viewChild<ElementRef<HTMLElement>>('results');

  /** The menu of each row, the same in the table and in the cards. */
  readonly rowActions = computed((): GenericTableAction[] => {
    this.i18n.lang();
    const label = (key: string): string => this.i18n.t(`theoryBankUi.actions.${key}`);
    const actions: GenericTableAction[] = [{ id: ROW_ACTIONS.view, label: label('view') }];
    if (!this.canWriteBank()) return actions;
    return [
      ...actions,
      { id: ROW_ACTIONS.edit, label: label('edit') },
      { id: ROW_ACTIONS.duplicate, label: label('duplicate') },
      // The categories belong to a course: the bank without one has none to assign.
      ...(this.cohortId()
        ? [{ id: ROW_ACTIONS.categories, label: this.i18n.t('theoryBankUi.categories.rowAction') }]
        : []),
      { id: ROW_ACTIONS.discard, label: label('discard'), danger: true },
    ];
  });

  /** The menu of the panel: the secondary actions of a row, in the order the panel offers them. */
  readonly previewMenu = computed((): GenericMenuItem[] => {
    const byId = new Map(this.rowActions().map(action => [action.id, action]));
    return [ROW_ACTIONS.duplicate, ROW_ACTIONS.categories, ROW_ACTIONS.discard].flatMap(id => {
      const action = byId.get(id);
      return action ? [{ id, label: action.label, danger: action.danger }] : [];
    });
  });

  /** Where a new question is created, inside the course; the list of courses before it is read. */
  readonly newQuestionLink = computed(() => {
    const cohortId = this.cohortId();
    return cohortId ? newQuestionUrl(cohortId) : bankUrl(undefined);
  });

  /** HU108: where questions are imported from a file; like creating one, only inside a course. */
  readonly importQuestionsLink = computed(() => {
    const cohortId = this.cohortId();
    return cohortId ? importQuestionsUrl(cohortId) : bankUrl(undefined);
  });

  /** One placeholder row per question of a page while the first page loads. */
  readonly skeletonRows = computed(() =>
    Array.from({ length: this.pageSize() }, (_, index) => index),
  );

  /** Number of questions of the bank across every page, with the current filter. */
  readonly totalItems = computed(() => this.lastPage()?.totalElements ?? 0);

  /** Number of pages of the bank, with the current filter. */
  readonly totalPages = computed(() => this.lastPage()?.totalPages ?? 0);

  /** How many questions the current filter finds. */
  readonly countText = computed(() => {
    this.i18n.lang();
    const total = this.totalItems();
    return this.i18n.t(total === 1 ? 'theoryBankUi.countOne' : 'theoryBankUi.countMany', {
      n: total,
    });
  });

  /**
   * The count shown next to the filters: every question of the bank, or how many the search and
   * filters find. The backend sends no total without them, so "N of M" is not shown.
   * Empty until a page has arrived.
   */
  readonly visibleCount = computed(() => {
    this.i18n.lang();
    if (!this.lastPage()) return '';
    if (this.activeFilterCount() === 0) return this.countText();
    const total = this.totalItems();
    return this.i18n.t(
      total === 1 ? 'theoryBankUi.countFilteredOne' : 'theoryBankUi.countFilteredMany',
      { n: total },
    );
  });

  /** Announced to screen readers: the search running, then how many questions it found. */
  readonly statusText = computed(() => {
    if (this.items.isLoading()) {
      return this.i18n.t('theoryBankUi.searching');
    }
    if (!this.items.hasValue()) {
      return '';
    }
    const pages = this.totalPages();
    return pages > 1
      ? `${this.countText()}. ${this.i18n.t('theoryBankUi.pageStatus', { page: this.currentPage() + 1, pages })}`
      : this.countText();
  });

  constructor() {
    // ← and → page the bank, as the arrows of its pager do.
    arrowPaging({ step: delta => this.stepPage(delta) });

    // A page past the end (e.g. after deleting the last question of the last
    // page) comes back empty: move to the last page that still has questions.
    effect(() => {
      const pages = this.totalPages();
      if (pages > 0 && this.pageItems().length === 0 && this.currentPage() >= pages) {
        this.service.goToPage(pages - 1);
      }
    });

    // The URL follows the listing, so Back, a reload or a shared link open the same list. It
    // replaces the history entry instead of navigating: a navigation would make the layout move
    // the focus to the page content, out of the search box, on every search.
    effect(() => {
      const sort = this.service.sort();
      const page = this.currentPage();
      const url = this.router.createUrlTree([], {
        queryParams: {
          q: this.service.search() || null,
          type: this.service.selectedType() ?? null,
          category: this.service.selectedCategory() ?? null,
          sort: sort ? `${sort.field},${sort.direction}` : null,
          page: page > 0 ? page + 1 : null,
          created: null,
          highlight: null,
        },
        queryParamsHandling: 'merge',
      });
      this.location.replaceState(this.router.serializeUrl(url));
    });

    // Another search, filter or course lists other questions: what was selected no longer applies.
    effect(() => {
      this.service.search();
      this.service.selectedType();
      this.service.selectedCategory();
      this.cohortId();
      untracked(() => this.clearSelection());
    });

    this.destroyRef.onDestroy(() => {
      clearTimeout(this.searchTimer);
      clearTimeout(this.highlightTimer);
    });
  }

  /**
   * Takes the search, the filters, the order and the page from the URL. Without
   * any of them the listing stays as the professor left it in this session.
   */
  private applyUrlState(): void {
    const [q, type, category, sort, page] = [
      this.q(),
      this.type(),
      this.category(),
      this.sort(),
      this.page(),
    ];
    if ([q, type, category, sort, page].every(value => value === undefined)) {
      return;
    }
    this.service.searchStatements(q ?? '');
    this.service.filterByType(type && isTheoryItemType(type) ? type : undefined);
    // An empty `category=` stands for no filter.
    this.service.filterByCategory(category?.trim() === '' ? undefined : category);
    this.service.sortBy(sort ? parseSortOption(sort) : undefined);
    const pageNumber = Number(page);
    if (Number.isInteger(pageNumber) && pageNumber > 1) {
      this.service.goToPage(pageNumber - 1);
    }
  }

  /** Title of the empty state, which depends on the search and the filter applied. */
  readonly emptyTitle = computed(() => {
    this.i18n.lang();
    const search = this.service.search();
    const type = this.service.selectedType();
    if (search) {
      return this.i18n.t('theoryBankUi.emptySearch', { search });
    }
    if (this.service.selectedCategory()) {
      return this.i18n.t('theoryBankUi.categories.emptyFilter');
    }
    return type
      ? this.i18n.t('theoryBankUi.emptyType', {
          type: theoryItemTypeLabel(this.i18n, type).toLowerCase(),
        })
      : this.i18n.t('theoryBankUi.emptyBank');
  });

  /** Hint of the empty state: how to find something, or how to start the bank. */
  readonly emptyDescription = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.activeFilterCount() > 0 ? 'theoryBankUi.emptyTryOther' : 'theoryBankUi.emptyStart',
    );
  });

  /**
   * Searches as the professor types: once the text stops changing for a moment and is long
   * enough to narrow the bank. Emptying the box lists the whole bank at once.
   * @param text the current text of the search box
   */
  onSearchInput(text: string): void {
    this.searchInput.set(text);
    clearTimeout(this.searchTimer);
    const length = text.trim().length;
    if (length === 0) {
      this.applySearch();
    } else if (length >= SEARCH_MIN_LENGTH) {
      this.searchTimer = setTimeout(() => this.applySearch(), SEARCH_DELAY_MS);
    }
  }

  /** Applies the typed search right away (Enter, or when the typing stops). */
  applySearch(): void {
    clearTimeout(this.searchTimer);
    const text = this.searchInput().trim();
    if (text !== this.service.search()) {
      this.service.searchStatements(text);
    }
  }

  /** Empties the search box and lists the whole bank again. */
  clearSearch(): void {
    clearTimeout(this.searchTimer);
    this.searchInput.set('');
    this.service.searchStatements('');
  }

  /** Drops the search and the filters at once; the order stays. */
  clearFilters(): void {
    this.clearSearch();
    this.service.filterByType(undefined);
    this.service.filterByCategory(undefined);
  }

  /**
   * Applies the order a column header asked for; the server orders the whole bank.
   * @param sort the order, in the server's terms
   */
  onSortChange(sort: BankSort): void {
    this.service.sortBy(sort);
  }

  /**
   * Applies the type chosen in the filter.
   * @param value the selected option value
   */
  onTypeChange(value: string): void {
    this.service.filterByType(isTheoryItemType(value) ? value : undefined);
  }

  /**
   * HU110: applies the category chosen in the filter.
   * @param value a category id, `NONE` for the questions without one, or `ALL`
   */
  onCategoryChange(value: string): void {
    this.service.filterByCategory(value === ALL_CATEGORIES ? undefined : value);
  }

  /**
   * HU110: applies the subcategory chosen in its filter; «Todas» goes back to the whole category.
   * @param value a subcategory id, or `ALL` for every subcategory of the category
   */
  onSubcategoryChange(value: string): void {
    this.service.filterByCategory(value === ALL_CATEGORIES ? this.filteredParentId() : value);
  }

  /**
   * HU110: a category was deleted from the drawer, with its subcategories. A filter by any of
   * them would list nothing: go back to every question.
   * @param removedIds the category deleted and its subcategories
   */
  onCategoryDeleted(removedIds: readonly number[]): void {
    if (!this.canWriteBank()) return;
    const selected = this.service.selectedCategory();
    if (selected !== undefined && removedIds.includes(Number(selected))) {
      this.service.filterByCategory(undefined);
    }
    this.service.reload();
  }

  /**
   * Runs the action chosen in the menu of a row.
   * @param action the action and the question of its row
   */
  onRowAction({ id, item }: BankRowAction): void {
    if (id !== ROW_ACTIONS.view && !this.canWriteBank()) return;
    switch (id) {
      case ROW_ACTIONS.view:
        this.openPreview(item);
        break;
      case ROW_ACTIONS.edit:
        void this.router.navigate(this.editLink(item));
        break;
      case ROW_ACTIONS.duplicate:
        this.duplicate(item);
        break;
      case ROW_ACTIONS.categories:
        this.openCategories(item);
        break;
      case ROW_ACTIONS.discard:
        this.askDiscard(item);
        break;
    }
  }

  /**
   * Opens a question in the side panel, without leaving the list.
   * @param item the question
   */
  openPreview(item: TheoryItemSummary): void {
    this.clearHighlight();
    this.previewing.set(item);
  }

  /**
   * Runs an action of the panel's menu on the open question.
   * @param menuItem the entry picked
   * @param item the open question
   */
  onPreviewAction(menuItem: GenericMenuItem, item: TheoryItemSummary): void {
    this.onRowAction({ id: menuItem.id, item });
  }

  /** Closes the side panel of the question. */
  closePreview(): void {
    this.previewing.set(null);
  }

  /**
   * The table of the page tells which of its questions are ticked: those replace what was ticked
   * on this page, and the questions ticked on other pages stay.
   * @param ticked the ids ticked on the page now
   */
  onSelectionChange(ticked: number[]): void {
    // The run in progress decides what stays selected: a tick now would be dropped when it ends.
    if (this.bulkBusy()) return;
    const onPage = new Map(this.pageItems().map(item => [item.itemId, item]));
    this.selection.update(current => {
      const next = new Map([...current].filter(([id]) => !onPage.has(id)));
      for (const id of ticked) {
        const item = onPage.get(id);
        if (item) next.set(id, item);
      }
      return next;
    });
    this.bulkCap.set(null);
  }

  /** Drops the whole selection, from every page, and any fetch that was going to fill it. */
  clearSelection(): void {
    this.matching?.unsubscribe();
    this.selection.set(new Map());
    this.bulkCap.set(null);
  }

  /** Selects every question the search and the filters find, up to the limit of a bulk action. */
  selectAllMatching(): void {
    if (this.bulkBusy() || this.selectingAll()) return;
    this.selectingAll.set(true);
    this.matching = this.service
      .fetchAll({
        type: this.service.selectedType(),
        q: this.service.search(),
        category: this.service.selectedCategory(),
        cohortId: this.cohortId(),
      })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.selectingAll.set(false)),
      )
      .subscribe({
        next: found => {
          // ponytail: fetchAll reads every page before the cut; a limit in the service when banks outgrow a few hundred.
          const taken = found.slice(0, BULK_SELECTION_CAP);
          this.selection.set(new Map(taken.map(item => [item.itemId, item] as const)));
          this.bulkCap.set(
            found.length > BULK_SELECTION_CAP
              ? { max: BULK_SELECTION_CAP, total: found.length }
              : null,
          );
        },
        error: () => this.toast.error(this.i18n.t('theoryBankUi.bulk.matchingFailed')),
      });
  }

  /**
   * Adds the selected questions to a category, or takes them out of it. Each one gets its whole new
   * set of categories; the ones already in the target state are not called.
   * @param categoryId the category
   * @param mode whether to add the questions to it or take them out
   */
  bulkCategory(categoryId: number, mode: BulkCategoryMode): void {
    if (!this.canWriteBank() || this.bulkBusy()) return;
    const name = this.categories().find(category => category.id === categoryId)?.name ?? '';
    const changes = new Map<number, number[]>();
    for (const item of this.selectedItems()) {
      const next = categoriesAfter(
        (item.categories ?? []).map(category => category.id),
        categoryId,
        mode,
      );
      if (next) changes.set(item.itemId, next);
    }
    this.runBulkAction(
      [...changes.keys()],
      id => this.categoryService.assign(id, changes.get(id) ?? [], false),
      this.selectedCount() - changes.size,
      'categories',
      ok =>
        this.i18n.t(mode === 'add' ? 'theoryBankUi.bulk.doneAdd' : 'theoryBankUi.bulk.doneRemove', {
          category: name,
          ok,
        }),
    );
  }

  /** Asks before deleting the selected questions. */
  askBulkDelete(): void {
    if (this.canWriteBank() && !this.bulkBusy()) this.bulkConfirmingDelete.set(true);
  }

  /** The professor confirmed: every selected question leaves the bank. */
  confirmBulkDelete(): void {
    this.bulkConfirmingDelete.set(false);
    if (!this.canWriteBank() || this.bulkBusy()) return;
    this.runBulkAction(
      [...this.selection().keys()],
      id => this.service.deleteItem(id, false),
      0,
      'delete',
      ok => this.i18n.t('theoryBankUi.bulk.doneDelete', { ok }),
    );
  }

  /**
   * Runs one call per question, a few at a time, and says how it went once all are done.
   * @param ids the questions to call for
   * @param task the call for one question
   * @param skipped the selected questions that needed no call, which count as done
   * @param kind what is being done, for the reason of a refusal
   * @param done the sentence of a run without failures, from how many were done
   */
  private runBulkAction(
    ids: number[],
    task: (id: number) => Observable<unknown>,
    skipped: number,
    kind: BulkKind,
    done: (ok: number) => string,
  ): void {
    this.bulkBusy.set(true);
    this.bulkReport.set(null);
    this.bulkProgress.set(null);
    runBulk(ids, task, (finished, total) => this.bulkProgress.set({ done: finished, total }))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(outcomes => this.finishBulk(outcomes, skipped, kind, done));
  }

  /**
   * What is left after a bulk action: the ones done leave the selection, the failed ones stay for
   * a retry, the list and the categories load once, and the professor is told how it went.
   */
  private finishBulk(
    outcomes: BulkOutcome[],
    skipped: number,
    kind: BulkKind,
    done: (ok: number) => string,
  ): void {
    const failed = new Set(outcomes.flatMap(outcome => (outcome.ok ? [] : [outcome.id])));
    const ok = outcomes.length - failed.size + skipped;
    this.bulkBusy.set(false);
    this.bulkProgress.set(null);
    this.bulkCap.set(null);
    this.selection.update(current => new Map([...current].filter(([id]) => failed.has(id))));
    const open = this.previewing()?.itemId;
    if (kind === 'delete' && open !== undefined && !failed.has(open)) this.closePreview();
    this.service.reload();
    this.categoryService.reload();
    if (failed.size === 0) {
      this.toast.success(done(ok));
      return;
    }
    this.bulkReport.set({
      title: this.i18n.t('theoryBankUi.bulk.failedTitle', { ok, failed: failed.size }),
      groups: groupFailures(outcomes, error => this.failureReason(error, kind)).map(group => ({
        reason: group.reason,
        count: group.ids.length,
      })),
    });
  }

  /**
   * Why one question of a bulk action was refused, in words of the professor.
   * @param error the failed call
   * @param kind what was being done
   * @returns a short reason, to group the failures that share it
   */
  private failureReason(error: unknown, kind: BulkKind): string {
    if (kind === 'categories' && isCategoryReadOnly(error)) {
      return this.i18n.t(CATEGORY_READ_ONLY_KEY);
    }
    if (errorCode(error) === 'THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED') {
      return this.i18n.t('theoryBankUi.bulk.reason.limit', { max: MAX_CATEGORIES_PER_ITEM });
    }
    const status = errorStatus(error);
    if (status === 409 && kind === 'delete') return this.i18n.t('theoryBankUi.bulk.reason.copy');
    if (status === 404) return this.i18n.t('theoryBankUi.bulk.reason.gone');
    return errorCodeMessage(error, this.i18n) ?? this.i18n.t('theoryBankUi.bulk.reason.generic');
  }

  /**
   * Where a question is edited, inside the course when the bank is one.
   * @param item the question
   * @returns the router commands of its editor
   */
  editLink(item: TheoryItemSummary): string[] {
    return editQuestionUrl(item.itemId, this.cohortId());
  }

  /**
   * Starts a new question of the course from a copy of this one.
   * @param item the question to copy
   */
  duplicate(item: TheoryItemSummary): void {
    if (!this.canWriteBank()) return;
    const cohortId = this.cohortId();
    if (!cohortId) {
      // The bank lives in a course (HU111): without one there is nowhere to create the copy.
      this.toast.error(this.i18n.t('theoryBankUi.duplicateNoCourse'));
      return;
    }
    void this.router.navigate(newQuestionUrl(cohortId), {
      queryParams: { from: item.itemId },
    });
  }

  /**
   * HU110: opens the categories of a question, from its row or its panel.
   * @param item the question
   */
  openCategories(item: TheoryItemSummary): void {
    if (!this.canWriteBank()) return;
    this.closePreview();
    this.assignError.set('');
    this.assignedIds.set((item.categories ?? []).map(category => category.id));
    this.assigning.set(item);
  }

  /**
   * Asks before retiring a question; never while another retire is running.
   * @param item the question
   */
  askDiscard(item: TheoryItemSummary): void {
    if (this.canWriteBank() && !this.discardBusy()) {
      this.discarding.set(item);
    }
  }

  /** The professor confirmed: the question leaves the bank (HU59 #3023, a logical deletion). */
  confirmDiscard(): void {
    const item = this.discarding();
    this.discarding.set(null);
    if (!this.canWriteBank() || !item) return;
    this.discardBusy.set(true);
    this.service.deleteItem(item.itemId).subscribe({
      next: () => {
        this.discardBusy.set(false);
        if (this.previewing()?.itemId === item.itemId) {
          this.closePreview();
        }
        this.categoryService.reload();
        this.toast.success(this.i18n.t('theoryBankUi.discarded'));
      },
      error: err => {
        this.discardBusy.set(false);
        this.toast.error(
          parseBackendError(this.i18n, err).generalError ??
            this.i18n.t('theoryBankUi.editor.discardFailed'),
        );
      },
    });
  }

  /** HU110: saves the categories of the question; its version does not change. */
  saveAssignment(): void {
    const item = this.assigning();
    if (!this.canWriteBank() || !item) return;
    this.assignError.set('');
    this.categoryBusy.set(true);
    this.categoryService.assign(item.itemId, this.assignedIds()).subscribe({
      next: () => {
        this.categoryBusy.set(false);
        this.assigning.set(null);
        this.service.reload();
      },
      error: err => {
        this.categoryBusy.set(false);
        const parsed = parseBackendError(this.i18n, err);
        // ERR-060: the server wording never reaches the professor; the drawer explains what to
        // check with the copy of its own dictionary.
        this.assignError.set(
          (isCategoryReadOnly(err) ? this.i18n.t(CATEGORY_READ_ONLY_KEY) : undefined) ??
            parsed.fieldErrors['category_ids'] ??
            errorCodeMessage(err, this.i18n) ??
            this.i18n.t('theoryBankUi.categories.assignFailedDetail'),
        );
      },
    });
  }

  /**
   * Lists another page of the bank and takes the focus to its top, as after turning a page.
   * @param page zero-based page number
   */
  goToPage(page: number): void {
    this.service.goToPage(page);
    this.results()?.nativeElement.focus();
  }

  /**
   * Moves one page back or forward, when there is one.
   * @param delta -1 for the previous page, 1 for the next one
   */
  stepPage(delta: -1 | 1): void {
    const next = this.currentPage() + delta;
    if (next >= 0 && next < this.totalPages()) {
      this.goToPage(next);
    }
  }
}

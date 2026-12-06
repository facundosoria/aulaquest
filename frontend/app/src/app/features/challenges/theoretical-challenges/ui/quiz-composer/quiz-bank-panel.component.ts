import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericEmptyState,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { PAGE_SIZE_OPTIONS } from '../../../../../core/pagination';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { THEORY_HELP_TOPICS } from '../../help-topics';
import { GradeScale } from '../../data-access/grade-scale';
import { QuestionTypeIconComponent } from '../question-type-icon/question-type-icon.component';
import { TheoryItemSummary } from '../../data-access/theory-bank.models';
import { StatementTextPipe } from '../statement-view/statement-view.component';
import { TheoryQuestionViewComponent } from '../theory-question-view/theory-question-view.component';
import { QuizBankRow } from './quiz-composer.models';
import { AnnouncePaginationDirective } from '../../../../../core/a11y/pagination-announcer.directive';

/** Natural height of a row with a one-line statement, in rem, and the gap between rows. */
const ROW_HEIGHT_REM = 6;
const ROW_GAP_REM = 0.4;
/** Vertical padding of the list (top and bottom together), in rem. */
const LIST_PADDING_REM = 1;
/** Fewest rows worth a page, and the most the backend serves per page. */
const MIN_FIT_ROWS = 3;
const MAX_FIT_ROWS = 50;

/**
 * The professor's bank, inside the side drawer of the composer: search as you type, filter by
 * type, look at a question without leaving the list, and add one or several at once.
 * Presentational: the page fetches the bank and owns the selection.
 */
@Component({
  selector: 'app-quiz-bank-panel',
  imports: [
    AnnouncePaginationDirective,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericEmptyState,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    GenericSkeleton,
    GenericSpinner,
    QuestionTypeIconComponent,
    StatementTextPipe,
    TheoryQuestionViewComponent,
    TPipe,
    HelpHintComponent,
  ],
  templateUrl: './quiz-bank-panel.component.html',
  styleUrl: './quiz-bank-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizBankPanelComponent {
  protected readonly helpTopics = THEORY_HELP_TOPICS;
  private readonly resultsRef = viewChild<ElementRef<HTMLElement>>('results');
  private lastFit = 0;
  private readonly destroyRef = inject(DestroyRef);

  readonly rows = input.required<readonly QuizBankRow[]>();
  readonly searchInput = input('');
  readonly typeOptions = input.required<GenericSelectOption[]>();
  readonly typeValue = input.required<string>();
  /** HU110: every question, the ones without a category, and each category of the professor. */
  readonly categoryOptions = input.required<GenericSelectOption[]>();
  readonly categoryValue = input.required<string>();
  /** HU110: the subcategories of the category chosen, «Todas» first; empty when it has none. */
  readonly subcategoryOptions = input<GenericSelectOption[]>([]);
  readonly subcategoryValue = input('');
  /** HU110: a category filter is applied, so its questions can be added all at once. */
  readonly canAddAll = input(false);
  /** True while every question of the filter is being fetched. */
  readonly addingAll = input(false);
  /** The last "add all" could not fetch the questions. */
  readonly addAllFailed = input(false);
  readonly loading = input(false);
  /** True while a refetch replaces a list that is already on screen. */
  readonly refreshing = input(false);
  readonly failed = input(false);
  /** The bank has no question at all. */
  readonly empty = input(false);
  readonly hasFilters = input(false);
  readonly page = input(0);
  readonly pageSize = input.required<number>();
  readonly total = input(0);
  /** Sizes the pager offers, plus the one the list currently fits. */
  protected readonly pageSizeOptions = computed(() =>
    [...new Set([...PAGE_SIZE_OPTIONS.list, this.pageSize()])].sort((left, right) => left - right),
  );
  /** The pager stays while another size could still change what is shown. */
  protected readonly showPager = computed(
    () => this.total() > Math.min(this.pageSize(), PAGE_SIZE_OPTIONS.list[0]),
  );
  readonly checkedCount = input(0);
  readonly gradeScale = input.required<GradeScale>();
  /** Questions being created in the background from the drawer. */
  readonly creating = input(0);
  /** The last question that could not be created, in words; empty when none. */
  readonly createError = input('');
  /**
   * Inside the «Agregar preguntas» panel of the wizard (Figma 2.11c): rows are only ticked, with
   * «Seleccionar todas» on top; the panel adds them, so there is no add button nor foot of its own.
   */
  readonly picker = input(false);

  /** The rows of the page that can still be ticked: the ones already in the quiz cannot. */
  protected readonly checkableRows = computed(() => this.rows().filter(row => !row.added));
  protected readonly allChecked = computed(() => {
    const rows = this.checkableRows();
    return rows.length > 0 && rows.every(row => row.checked);
  });

  /** «Seleccionar todas»: ticks or unticks every row of the page that is not in the quiz. */
  protected checkAll(checked: boolean): void {
    for (const row of this.checkableRows()) {
      if (row.checked !== checked) this.checkChange.emit({ item: row.summary, checked });
    }
  }

  /** «Tipo · Categoría · …» of a row. */
  protected metaOf(row: QuizBankRow): string {
    return [row.typeLabel, ...(row.summary.categories ?? []).map(category => category.name)].join(
      ' · ',
    );
  }

  readonly searchChange = output<string>();
  readonly typeChange = output<string>();
  readonly categoryChange = output<string>();
  readonly subcategoryChange = output<string>();
  /** HU110: adds the questions of the active filter that are not in the quiz yet. */
  readonly addAll = output<void>();
  readonly add = output<TheoryItemSummary>();
  readonly checkChange = output<{ item: TheoryItemSummary; checked: boolean }>();
  readonly addChecked = output<void>();
  /** Unmarks every marked question, so the professor can start the pick again. */
  readonly clearChecked = output<void>();
  readonly previewChange = output<{ item: TheoryItemSummary; open: boolean }>();
  readonly pageChange = output<number>();
  /** The professor picked another page size in the pager. */
  readonly pageSizeChange = output<number>();
  /** How many rows fit the list at their natural height: the page asks the bank for that many. */
  readonly fitChange = output<number>();
  readonly retry = output<void>();
  readonly clearFilters = output<void>();
  readonly create = output<void>();
  /** The professor asked to create or manage the categories: the page opens their panel. */
  readonly manageCategories = output<void>();
  /** Closes the bank and goes back to the quiz. */
  readonly back = output<void>();

  constructor() {
    afterNextRender(() => {
      const results = this.resultsRef()?.nativeElement;
      if (!results || typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(() => this.measure(results));
      observer.observe(results);
      this.destroyRef.onDestroy(() => observer.disconnect());
      this.measure(results);
    });
  }

  /** Rows per page = the ones that fit the list's height at their natural height. */
  protected measure(results: HTMLElement): void {
    const rem = parseFloat(getComputedStyle(document.documentElement).fontSize) || 16;
    const height = results.clientHeight;
    // A closed drawer has no height: nothing to measure yet.
    if (height <= 0) return;
    const available = height / rem - LIST_PADDING_REM;
    const fit = Math.floor((available + ROW_GAP_REM) / (ROW_HEIGHT_REM + ROW_GAP_REM));
    const rows = Math.min(MAX_FIT_ROWS, Math.max(MIN_FIT_ROWS, fit));
    if (rows === this.lastFit) return;
    this.lastFit = rows;
    this.fitChange.emit(rows);
  }
}

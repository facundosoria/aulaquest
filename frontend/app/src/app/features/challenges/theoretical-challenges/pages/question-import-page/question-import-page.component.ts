import { DOCUMENT, NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  Signal,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import { finalize } from 'rxjs';

import {
  GenericDisclosure,
  GenericBadge,
  GenericCheckbox,
  GenericTableCell,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericImportButton,
  GenericIcon,
  GenericInput,
  GenericSearchField,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
  GenericStat,
  GenericTable,
  GenericTableAction,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { userErrorMessage } from '../../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../core/pagination';
import { PageComponent } from '../../../../../core/layout/page/page.component';
import { ExportService } from '../../../../../core/services/export.service';
import {
  QUESTION_EXPORT_FORMATS,
  QuestionFileExportService,
  QuestionExportFormat,
  QuestionExportFilters,
  QuestionExportCheck,
} from '../../data-access/question-file-export.service';
import { bankUrl, editQuestionUrl, routeCohortId } from '../../data-access/course-bank';
import { ALL_CATEGORIES, categoryRows } from '../../data-access/item-category.models';
import { ItemCategoryService } from '../../data-access/item-category.service';
import { theoryItemTypeLabel } from '../../data-access/theory-bank.models';
import { EDITABLE_THEORY_ITEM_TYPES } from '../../ui/theory-item-form/theory-item-form.component';
import {
  ImportFailure,
  ImportFileProblem,
  QUESTION_IMPORT_ACCEPT,
  QUESTION_IMPORT_MAX_BYTES,
  QUESTION_IMPORT_MAX_QUESTIONS,
  QUESTION_IMPORT_TEMPLATE_FORMATS,
  QuestionImportResult,
  QuestionImportPreview,
  QuestionImportSource,
  QuestionImportTemplateFormat,
  UNKNOWN_ROW_REASON,
  WHOLE_ROW_FIELD,
  formatMegabytes,
  importFailureOf,
  importFileProblem,
  parseRowRanges,
  questionImportSource,
  questionImportTemplateName,
  rowReasonKey,
} from '../../data-access/question-file-import.models';
import { QuestionFileImportService } from '../../data-access/question-file-import.service';
import { TheoryBankService } from '../../data-access/theory-bank.service';

/** Action of the "already in your bank" table that opens the existing question. */
export const OPEN_EXISTING_ACTION = 'open';

/** Value of the export filters that keeps every question (every type, every category). */
const ANY_VALUE = 'ALL';

/**
 * Imports questions from a file and exports the bank of the current course.
 *
 * A routed page, not a modal (`overlays-and-disclosure` §1): importing creates questions, and the
 * result can list many rows. The professor downloads the template, picks the file and sends it;
 * the page then shows the four counters, the rows whose question was already in the bank (with a
 * link to it) and the rows that were not imported, with the column and the reason. The import is
 * partial: the rows without problems are already in the bank, so a rejected row only needs to be
 * fixed and sent again.
 *
 * HU109: a Moodle export (Moodle XML or GIFT) goes through the same page. Its file has no rows nor
 * columns, so its tables show the position and the Moodle name of each question (CA7), and their
 * texts talk of questions instead of rows.
 *
 * Accessibility: the picker is the kit's `GenericImportButton` (a native, focusable control), the
 * file is sent with a labelled button instead of on drop. Import messages use the persistent
 * polite live region; export errors use a separate alert to avoid duplicate announcements. When the button
 * that has the focus leaves the page (import, remove, import another), the focus moves to the
 * heading of what comes next instead of falling back to the top of the page.
 */
@Component({
  selector: 'app-question-import-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericDisclosure,
    GenericBadge,
    GenericCheckbox,
    GenericTableCell,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericImportButton,
    GenericIcon,
    GenericInput,
    GenericSearchField,
    GenericSegmented,
    GenericSelect,
    GenericStat,
    GenericTable,
    NgTemplateOutlet,
    PageComponent,
    TPipe,
  ],
  templateUrl: './question-import-page.component.html',
  styleUrl: './question-import-page.component.css',
})
export class QuestionImportPageComponent {
  /** Rows-per-page choices of the tables, shared by the whole app. */
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  /** Rows per page of the duplicates table. */
  protected readonly duplicatesPageSize = persistedPageSize(
    PAGE_SIZE.list,
    'challenges.questionImport.duplicates',
  );
  /** Rows per page of the errors table. */
  protected readonly errorsPageSize = persistedPageSize(
    PAGE_SIZE.list,
    'challenges.questionImport.errors',
  );

  private readonly imports = inject(QuestionFileImportService);
  private readonly exports = inject(QuestionFileExportService);
  private readonly bank = inject(TheoryBankService);
  private readonly categoryService = inject(ItemCategoryService);
  private readonly files = inject(ExportService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly document = inject(DOCUMENT);
  private readonly cohortId = routeCohortId();

  /** Import panel: the focus goes back to it when the staged file leaves the page. */
  private readonly fileHeading = viewChild<ElementRef<HTMLElement>>('fileHeading');

  /** Heading of the result: the focus lands on it when the import finishes. */
  private readonly resultHeading = viewChild<ElementRef<HTMLElement>>('resultHeading');
  private readonly previewHeading = viewChild<ElementRef<HTMLElement>>('previewHeading');
  /** Download button of the export mode: the focus goes back to it when a download ends. */
  private readonly exportDownload = viewChild<GenericButton>('exportDownload');

  protected readonly accept = QUESTION_IMPORT_ACCEPT;
  /** The template format chosen in the select; Excel first, as Excel in Spanish breaks a comma CSV. */
  readonly templateFormat = signal<QuestionImportTemplateFormat>(
    QUESTION_IMPORT_TEMPLATE_FORMATS[0],
  );
  readonly templateFormatOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return QUESTION_IMPORT_TEMPLATE_FORMATS.map(value => ({
      value,
      label: this.i18n.t(`theoryBankUi.import.template.formats.${value}`),
    }));
  });
  protected readonly limits = {
    maxQuestions: String(QUESTION_IMPORT_MAX_QUESTIONS),
    maxSize: formatMegabytes(QUESTION_IMPORT_MAX_BYTES),
  };

  constructor() {
    // The categories of the export filter follow the course of the route.
    effect(() => this.categoryService.useCourse(this.cohortId()));
  }

  /** Any added questions invalidate the previous list context, even across subsequent imports. */
  private readonly hasImportedQuestions = signal(false);

  /** Preserve the previous bank context only while no questions have been added. */
  readonly bankReturnTree = computed(() =>
    this.router.createUrlTree(bankUrl(this.cohortId()), {
      queryParams: this.hasImportedQuestions() ? {} : this.route.snapshot.queryParams,
    }),
  );
  readonly bankReturnLink = computed(() => this.router.serializeUrl(this.bankReturnTree()));

  private readonly _selectedFile = signal<File | undefined>(undefined);
  private readonly _fileProblem = signal<ImportFileProblem | undefined>(undefined);
  private readonly _submitting = signal(false);
  private readonly _result = signal<QuestionImportResult | undefined>(undefined);
  private readonly _failure = signal<ImportFailure | undefined>(undefined);
  private readonly _downloading = signal<QuestionImportTemplateFormat | undefined>(undefined);
  private readonly _templateFailed = signal(false);
  private readonly _source = signal<QuestionImportSource>('sheet');

  readonly preview = signal<QuestionImportPreview | undefined>(undefined);
  readonly selectedRows = signal<string[]>([]);
  readonly formats = this.imports.formatsResource();
  readonly formatColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return ['format', 'extensions', 'types'].map(key => ({
      key,
      header: this.i18n.t(`theoryBankUi.import.formats.${key}`),
    }));
  });
  readonly formatRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return (this.formats.hasValue() ? (this.formats.value() ?? []) : []).map(format => ({
      key: format.format,
      format: this.i18n.has(`theoryBankUi.export.formats.${format.format}`)
        ? this.i18n.t(`theoryBankUi.export.formats.${format.format}`)
        : format.format,
      extensions: format.extensions.map(extension => `.${extension}`).join(', '),
      types: format.types.map(type => theoryItemTypeLabel(this.i18n, type)).join(', '),
    }));
  });
  readonly validRowKeys = computed(() =>
    (this.preview()?.rows ?? [])
      .filter(row => row.status === 'VALID')
      .map(row => String(row.rowNumber)),
  );
  readonly allValidSelected = computed(
    () =>
      this.validRowKeys().length > 0 && this.selectedRows().length === this.validRowKeys().length,
  );
  readonly hasPreviewWarnings = computed(
    () => this.preview()?.rows.some(row => row.warnings.length > 0) ?? false,
  );
  /** Rows per page of the preview table. */
  protected readonly previewPageSize = persistedPageSize(
    PAGE_SIZE.list,
    'challenges.questionImport.preview',
  );
  /** Rows the professor typed to mark at once (`12-16`), and why they could not be marked. */
  readonly rangeText = signal('');
  readonly rangeError = signal<'' | 'invalid' | 'none'>('');
  /** What the professor searches in the preview; the toolbar holds it, not the table. */
  readonly previewQuery = signal('');
  readonly previewColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return ['row', 'type', 'statement', 'categories', 'status'].map(key => ({
      key,
      header: this.i18n.t(`theoryBankUi.import.preview.columns.${key}`),
      // The statement is long free text: sorting by it helps nobody.
      sortable: key !== 'statement',
    }));
  });
  readonly previewRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return (this.preview()?.rows ?? []).map(row => ({
      key: String(row.rowNumber),
      row: row.rowNumber,
      statusCode: row.status,
      type: row.type ? theoryItemTypeLabel(this.i18n, row.type) : '',
      statement: row.statement ?? row.questionName ?? '',
      categories: row.categories
        .map(category =>
          [
            category.category
              ? `${category.category}${category.categoryStatus ? ` (${this.i18n.t(`theoryBankUi.import.preview.categoryStatus.${category.categoryStatus}`)})` : ''}`
              : '',
            category.subcategory
              ? `${category.subcategory}${category.subcategoryStatus ? ` (${this.i18n.t(`theoryBankUi.import.preview.categoryStatus.${category.subcategoryStatus}`)})` : ''}`
              : '',
          ]
            .filter(Boolean)
            .join(' / '),
        )
        .join('; '),
      status: this.i18n.t(`theoryBankUi.import.preview.status.${row.status}`),
      warnings: row.warnings
        .map(warning =>
          this.i18n.t(
            `theoryBankUi.import.preview.warnings.${warning.rule === 'item.category.limit_reached' ? 'categoryLimit' : warning.rule === 'item.category.subcategory_limit_reached' ? 'subcategoryLimit' : 'unknown'}`,
          ),
        )
        .join(' '),
      errors: row.errors
        .map(error => this.i18n.t(rowReasonKey(error.rule, key => this.i18n.has(key))))
        .join(' '),
    }));
  });
  /** Preview rows that contain the search, in any column, ignoring case. */
  readonly visiblePreviewRows = computed<GenericTableRow[]>(() => {
    const query = this.previewQuery().trim().toLowerCase();
    if (!query) return this.previewRows();
    return this.previewRows().filter(row =>
      ['row', 'type', 'statement', 'categories', 'status'].some(key =>
        String(row[key] ?? '')
          .toLowerCase()
          .includes(query),
      ),
    );
  });
  readonly selectionDisabled = (row: GenericTableRow): boolean =>
    this.submitting() || row['statusCode'] !== 'VALID';
  readonly selectRowLabel = (row: GenericTableRow): string =>
    this.i18n.t('theoryBankUi.import.preview.selectRow', { row: String(row['row']) });
  readonly selectionAnnouncement = (count: number): string =>
    this.i18n.t('theoryBankUi.import.preview.selected', {
      count,
      total: this.preview()?.rows.length ?? 0,
    });

  /** Selection is validated against the preview, including events from the table header. */
  selectRows(keys: string[]): void {
    if (this.submitting()) return;
    const requested = new Set(keys);
    this.selectedRows.set(this.validRowKeys().filter(key => requested.has(key)));
  }

  /** Keeps what the professor types in the range field; an old error leaves with the next keystroke. */
  typeRange(text: string): void {
    this.rangeText.set(text);
    this.rangeError.set('');
  }

  /** Adds the valid rows of the typed ranges to the selection; repeated and invalid rows stay out. */
  markRange(): void {
    if (this.submitting()) return;
    const rows = parseRowRanges(this.rangeText());
    if (!rows) {
      this.rangeError.set('invalid');
      return;
    }
    // Keeps the text so the professor can fix a range that falls outside the valid rows.
    if (!rows.some(row => this.validRowKeys().includes(String(row)))) {
      this.rangeError.set('none');
      return;
    }
    this.selectRows([...this.selectedRows(), ...rows.map(String)]);
    this.rangeText.set('');
  }

  /** Applies to the entire file, beyond the table's current page. */
  selectAllValid(checked: boolean): void {
    this.selectRows(checked ? this.validRowKeys() : []);
  }

  /** Keeps the file in memory: preview creates no server draft. */
  previewSelected(reason?: ImportFailure): void {
    const cohortId = this.cohortId();
    const file = this.selectedFile();
    if (!cohortId || !file || this.submitting() || this.exporting()) return;
    this._submitting.set(true);
    // A refresh after a rejected selection keeps saying why the selection was reset.
    this._failure.set(reason);
    this.preview.set(undefined);
    this.selectedRows.set([]);
    this.imports
      .previewFile(cohortId, file)
      .pipe(
        finalize(() => this._submitting.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: preview => {
          this.preview.set(preview);
          this.selectedRows.set(this.validRowKeys());
          this.focusAfterRender(this.previewHeading);
        },
        // Nothing was imported yet, and a network or server error is not the file's fault: a neutral title.
        error: (error: unknown) =>
          this._failure.set({
            ...importFailureOf(error, file.name),
            title: 'theoryBankUi.import.failure.previewTitle',
          }),
      });
  }

  private readonly _exportOpen = signal(false);
  private readonly _exporting = signal(false);
  private readonly _exportFormat = signal<QuestionExportFormat>('json');
  private readonly _exportFailure = signal<unknown>(undefined);
  private readonly _exportType = signal<string>(ANY_VALUE);
  private readonly _exportCategory = signal<string>(ANY_VALUE);
  /** What the chosen download would hold, once asked; it belongs to the format and filters it was asked for. */
  private readonly _exportCheck = signal<QuestionExportCheck | undefined>(undefined);

  readonly exportOpen = this._exportOpen.asReadonly();
  readonly exporting = this._exporting.asReadonly();
  readonly exportFormat = this._exportFormat.asReadonly();
  readonly exportFailure = this._exportFailure.asReadonly();
  readonly exportType = this._exportType.asReadonly();
  readonly exportCategory = this._exportCategory.asReadonly();
  readonly exportCheck = this._exportCheck.asReadonly();

  /**
   * Types the selected export format can write (`GET /items/imports/formats`). Without that answer every type
   * the editor offers stays, and the backend still rejects a lossy one with its 422.
   */
  private readonly exportableTypes = computed<readonly string[]>(() => {
    const format = (this.formats.hasValue() ? (this.formats.value() ?? []) : []).find(
      candidate => candidate.format === this.exportFormat(),
    );
    return format
      ? EDITABLE_THEORY_ITEM_TYPES.filter(type => format.types.includes(type))
      : EDITABLE_THEORY_ITEM_TYPES;
  });

  /** Type filter of the export: every type, then the editor's types the format can write (H-46). */
  readonly exportTypeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: ANY_VALUE, label: this.i18n.t('theoryBankUi.allTypes') },
      ...this.exportableTypes().map(type => ({
        value: type,
        label: theoryItemTypeLabel(this.i18n, type),
      })),
    ];
  });

  /** JSON keeps every category of a question; the other formats write only the first one. */
  readonly exportCategoriesNote = computed(() =>
    this.exportFormat() === 'json'
      ? 'theoryBankUi.export.categoriesNote.all'
      : 'theoryBankUi.export.categoriesNote.first',
  );

  /** Category filter of the export: the course's first-level categories, like the bank's. */
  readonly exportCategoryOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const categories = this.categoryService.categories.hasValue()
      ? this.categoryService.categories.value()
      : [];
    return [
      { value: ALL_CATEGORIES, label: this.i18n.t('theoryBankUi.categories.all') },
      ...categoryRows(categories)
        .filter(({ depth }) => depth === 0)
        .map(({ category }) => ({ value: String(category.id), label: category.name })),
    ];
  });
  readonly exportFailureMessage = computed(() => {
    this.i18n.lang();
    const error = this.exportFailure();
    return error === undefined ? undefined : userErrorMessage(error, this.i18n);
  });
  readonly exportFormats = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return QUESTION_EXPORT_FORMATS.map(value => ({
      value,
      label: this.i18n.t(`theoryBankUi.export.formats.${value}`),
    }));
  });

  /**
   * The two modes of the page, import first. Both lock while a file or a download is in flight, so the
   * switch never shows a mode the page refused to enter.
   */
  readonly modeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const disabled = this.submitting() || this.exporting();
    return [
      { value: 'import', label: this.i18n.t('theoryBankUi.import.file.choose'), disabled },
      { value: 'export', label: this.i18n.t('theoryBankUi.export.open'), disabled },
    ];
  });

  /** Shows the export options without starting a download. */
  toggleExport(): void {
    if (this.exporting() || this.submitting()) return;
    if (this.exportOpen()) this.closeExport();
    else this._exportOpen.set(true);
  }

  /**
   * Enters the mode picked in the switch; the focus stays on the switch itself.
   * @param mode `import` or `export`
   */
  selectMode(mode: string): void {
    if ((mode === 'export') !== this.exportOpen()) this.toggleExport();
  }

  /** Leaves the export mode for the import one; an export failure stays with the export mode. */
  closeExport(): void {
    if (!this.exportOpen() || this.exporting()) return;
    this._exportOpen.set(false);
    this._exportFailure.set(undefined);
  }

  /** Keeps only a format the backend supports. */
  selectExportFormat(value: string): void {
    if (this.exporting()) return;
    const format = QUESTION_EXPORT_FORMATS.find(candidate => candidate === value);
    if (!format) return;
    this._exportFormat.set(format);
    this._exportCheck.set(undefined);
    // A type the new format cannot write would only end in the backend's 422.
    if (!this.exportableTypes().includes(this.exportType())) this._exportType.set(ANY_VALUE);
  }

  /** Keeps the type filter of the export: a type the format can write, or every type. */
  selectExportType(value: string): void {
    if (this.exporting()) return;
    if (value === ANY_VALUE || this.exportableTypes().includes(value)) {
      this._exportType.set(value);
      this._exportCheck.set(undefined);
    }
  }

  /** Keeps the category filter of the export: a category of the course, none, or every one. */
  selectExportCategory(value: string): void {
    if (this.exporting()) return;
    this._exportCategory.set(value);
    this._exportCheck.set(undefined);
  }

  /**
   * Downloads the bank in the selected format, with the type and category chosen (if any). It first asks which
   * questions the format can write: if some cannot, it shows them and the second click downloads the rest.
   */
  downloadBank(): void {
    const cohortId = this.cohortId();
    if (!cohortId || this.exporting() || this.submitting()) return;
    const format = this.exportFormat();
    const checked = this.exportCheck();
    const category = this.exportCategory();
    // The format list may arrive after the type was chosen: never send a type the format cannot write.
    const type = this.exportableTypes().includes(this.exportType()) ? this.exportType() : undefined;
    const filters: QuestionExportFilters = {
      type,
      categoryId: category === ANY_VALUE ? undefined : Number(category),
    };
    this._exporting.set(true);
    this._exportFailure.set(undefined);
    if (!checked) {
      this.exports
        .checkExport(cohortId, format, filters)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: check => {
            if (check.omitted.length === 0) {
              // Everything fits: download at once, still busy, without a second click.
              this.saveExport(cohortId, format, filters);
              return;
            }
            this._exportCheck.set(check);
            this._exporting.set(false);
          },
          error: (error: unknown) => {
            this._exportFailure.set(error);
            this._exporting.set(false);
          },
        });
      return;
    }
    if (checked.exportableCount === 0) {
      this._exporting.set(false);
      return;
    }
    this.saveExport(cohortId, format, filters);
  }

  private saveExport(
    cohortId: string,
    format: QuestionExportFormat,
    filters: QuestionExportFilters,
  ): void {
    this.exports
      .exportFile(cohortId, format, filters)
      .pipe(
        finalize(() => {
          this._exporting.set(false);
          if (!this.destroyRef.destroyed) {
            afterNextRender(
              () => {
                if (this.document.activeElement === this.document.body)
                  this.exportDownload()?.focus();
              },
              { injector: this.injector },
            );
          }
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: blob => {
          const timestamp = new Date().toISOString().replaceAll(/[:.]/g, '');
          this.files.saveBlob(blob, `bank_items_export_${timestamp}.${format}`);
        },
        error: (error: unknown) => this._exportFailure.set(error),
      });
  }

  /** The file ready to be sent, once it passed the checks. */
  readonly selectedFile = this._selectedFile.asReadonly();

  /** Why the last picked file cannot be sent, if it cannot. */
  readonly fileProblem = this._fileProblem.asReadonly();

  /** Whether the file is being sent. */
  readonly submitting = this._submitting.asReadonly();

  /** What happened with every row of the last imported file. */
  readonly result = this._result.asReadonly();

  /** Why the backend rejected the whole file. */
  readonly failure = this._failure.asReadonly();

  /** The template being downloaded, if one is. */
  readonly downloading = this._downloading.asReadonly();

  /** Whether the last template download failed. */
  readonly templateFailed = this._templateFailed.asReadonly();

  /** Where the questions of the result come from. */
  readonly source = this._source.asReadonly();

  /*
   * Every computed that translates reads `i18n.lang()` first: `t()` reads the active dictionary once and is not
   * reactive, so without it the result would stay in the previous language after switching (as compose-quiz-page).
   */

  /** The keys of the table texts, which talk of rows or of questions. */
  readonly resultTexts = computed(() => ({
    duplicatesBody: this.resultKey('duplicatesBody'),
    duplicatesCaption: this.resultKey('duplicatesCaption'),
    errorsBody: this.resultKey('errorsBody'),
    errorsCaption: this.resultKey('errorsCaption'),
  }));

  /** The title of the summary: everything in, or some rows to fix. */
  readonly summaryTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      (this.result()?.rejectedCount ?? 0) > 0
        ? this.resultKey('partialTitle')
        : 'theoryBankUi.import.result.doneTitle',
    );
  });

  /** One sentence with the four counters, the one the live region announces. */
  readonly summaryText = computed(() => {
    this.i18n.lang();
    const result = this.result();
    return result
      ? this.i18n.t('theoryBankUi.import.result.summary', {
          added: result.addedCount,
          processed: result.processedCount,
          duplicates: result.duplicateCount,
          rejected: result.rejectedCount,
        })
      : '';
  });

  /** Columns of the table of rows whose question was already in the bank. */
  readonly duplicateColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'row', header: this.i18n.t(this.resultKey('row')) },
      { key: 'item', header: this.i18n.t('theoryBankUi.import.result.question') },
    ];
  });

  /** Rows of the table of questions that were already in the bank. */
  readonly duplicateRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return (this.result()?.duplicates ?? []).map(row => ({
      key: `${row.rowNumber}-${row.itemId}`,
      row: row.rowNumber,
      item: this.i18n.t('theoryBankUi.import.result.questionNumber', { id: row.itemId }),
      itemId: row.itemId,
    }));
  });

  /** The action that opens an existing question in the editor. */
  readonly duplicateActions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return [{ id: OPEN_EXISTING_ACTION, label: this.i18n.t('theoryBankUi.import.result.open') }];
  });

  /**
   * Columns of the table of rows that were not imported. A Moodle export names the question instead of the
   * column: its `field` is the one of the question (`criterion.correct_index`), which says nothing to the professor.
   */
  readonly errorColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const located: GenericTableColumn =
      this.source() === 'moodle'
        ? { key: 'name', header: this.i18n.t('theoryBankUi.import.result.moodle.name') }
        : { key: 'column', header: this.i18n.t('theoryBankUi.import.result.column') };
    return [
      { key: 'row', header: this.i18n.t(this.resultKey('row')) },
      located,
      { key: 'reason', header: this.i18n.t('theoryBankUi.import.result.reason') },
    ];
  });

  /**
   * One row per problem. The column is the one of the professor's spreadsheet (`correct_option`), or the
   * Moodle name of the question; the reason reuses the texts of the question editor.
   */
  readonly errorRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const moodle = this.source() === 'moodle';
    return (this.result()?.errors ?? []).map((error, index) => {
      const reason = rowReasonKey(error.rule, key => this.i18n.has(key));
      const row = {
        key: `${error.rowNumber}-${index}`,
        row: error.rowNumber,
        reason: this.i18n.t(
          reason === UNKNOWN_ROW_REASON ? this.resultKey('unknownReason') : reason,
        ),
      };
      if (moodle) {
        return { ...row, name: error.questionName ?? '' };
      }
      return {
        ...row,
        column:
          error.field === WHOLE_ROW_FIELD
            ? this.i18n.t('theoryBankUi.import.result.wholeRow')
            : error.field,
      };
    });
  });

  /** Keeps only a format the backend serves the template in. */
  selectTemplateFormat(value: string): void {
    const format = QUESTION_IMPORT_TEMPLATE_FORMATS.find(candidate => candidate === value);
    if (format) this.templateFormat.set(format);
  }

  /**
   * Downloads the template from the backend and saves it with its name.
   * @param format the format the professor chose
   */
  downloadTemplate(format: QuestionImportTemplateFormat): void {
    if (this.downloading()) {
      return;
    }
    this._downloading.set(format);
    this._templateFailed.set(false);
    this.imports
      .downloadTemplate(format)
      .pipe(
        finalize(() => this._downloading.set(undefined)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: blob => this.files.saveBlob(blob, questionImportTemplateName(format)),
        error: () => this._templateFailed.set(true),
      });
  }

  /**
   * Keeps the picked file if it can be sent, or says why not.
   * @param files the files the picker returned; only the first one is used
   */
  onFilesSelected(files: File[]): void {
    if (this.submitting() || this.exporting()) return;
    const file = files[0];
    this._failure.set(undefined);
    if (!file) {
      return;
    }
    this._exportOpen.set(false);
    this._exportFailure.set(undefined);
    const problem = importFileProblem(file);
    this._fileProblem.set(problem);
    this._selectedFile.set(problem ? undefined : file);
    // The result belongs to the previous file: it leaves even when the new one cannot be sent.
    this._result.set(undefined);
    this.preview.set(undefined);
    this.selectedRows.set([]);
    if (!problem) this.previewSelected();
  }

  /** Drops the picked file without sending it; the "remove" button leaves, so the focus moves. */
  clearSelection(): void {
    if (this.submitting()) return;
    this.preview.set(undefined);
    this.selectedRows.set([]);
    this._failure.set(undefined);
    this._selectedFile.set(undefined);
    this._fileProblem.set(undefined);
    this.focusAfterRender(this.fileHeading);
  }

  /** Sends the picked file to the bank of the course. */
  submit(): void {
    const cohortId = this.cohortId();
    const file = this.selectedFile();
    if (
      !cohortId ||
      !file ||
      !this.preview() ||
      this.selectedRows().length === 0 ||
      this.submitting() ||
      this.exporting()
    ) {
      return;
    }
    this._submitting.set(true);
    this._failure.set(undefined);
    // rows.unknown: the selection no longer matches the file, so the preview is rebuilt by itself.
    let stalePreview: ImportFailure | undefined;
    this.imports
      .importFile(cohortId, file, this.selectedRows().map(Number))
      .pipe(
        finalize(() => {
          this._submitting.set(false);
          if (stalePreview) this.previewSelected(stalePreview);
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: result => {
          this._source.set(questionImportSource(file.name));
          this._result.set(result);
          this.preview.set(undefined);
          this.selectedRows.set([]);
          // The "import" button leaves with the staged file: the focus goes to the result
          // instead of falling back to the top of the page (WCAG 2.4.3).
          this._selectedFile.set(undefined);
          this.focusAfterRender(this.resultHeading);
          if (result.addedCount > 0) {
            this.hasImportedQuestions.set(true);
            // The bank lists the new questions when the professor goes back to it.
            this.bank.reload();
          }
        },
        error: (error: unknown) => {
          const failure = importFailureOf(error, file.name);
          this._failure.set(failure);
          if (failure.key === 'theoryBankUi.import.failure.rowsUnknown') stalePreview = failure;
        },
      });
  }

  /** Clears the result to import another file; the focus goes back to the file step. */
  importAnother(): void {
    this._result.set(undefined);
    this._failure.set(undefined);
    this.clearSelection();
  }

  /**
   * Moves the focus once the change is on screen: the target heading may not exist yet.
   * @param target the heading that takes the focus
   */
  private focusAfterRender(target: Signal<ElementRef<HTMLElement> | undefined>): void {
    afterNextRender(() => target()?.nativeElement.focus(), { injector: this.injector });
  }

  /**
   * The key of a result text that changes with the source: a Moodle export has its own under `result.moodle`.
   * @param name the text, such as `errorsBody`
   * @returns its key for the source of the result
   */
  private resultKey(name: string): string {
    return `theoryBankUi.import.result.${this.source() === 'moodle' ? 'moodle.' : ''}${name}`;
  }

  /** Goes back to the bank of the course. */
  backToBank(): void {
    void this.router.navigateByUrl(this.bankReturnLink());
  }

  /**
   * Opens in the editor the question a row matched.
   * @param event the row and the action of the table
   */
  openExisting(event: { row: GenericTableRow; action: GenericTableAction }): void {
    const itemId = event.row['itemId'];
    if (event.action.id === OPEN_EXISTING_ACTION && typeof itemId === 'number') {
      void this.router.navigate(editQuestionUrl(itemId, this.cohortId()));
    }
  }
}

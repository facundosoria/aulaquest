import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  ActivatedRoute,
  convertToParamMap,
  ParamMap,
  provideRouter,
  Router,
} from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { I18nPort } from '../../../../../core/i18n';
import {
  englishI18n,
  portugueseI18n,
  provideSpanishI18n,
  provideSwitchableI18n,
} from '../../../../../core/i18n/i18n-testing';
import {
  ApiError,
  problemSlug,
  ProblemDetails,
} from '../../../../../core/models/problem-details.model';
import { ExportService } from '../../../../../core/services/export.service';
import {
  QuestionImportResult,
  QuestionImportPreview,
  QuestionImportTemplateFormat,
  QUESTION_IMPORT_TEMPLATE_FORMATS,
} from '../../data-access/question-file-import.models';
import { QuestionFileImportService } from '../../data-access/question-file-import.service';
import {
  QuestionFileExportService,
  QuestionExportFormat,
  QuestionExportCheck,
} from '../../data-access/question-file-export.service';
import { ItemCategoryService } from '../../data-access/item-category.service';
import { TheoryBankService } from '../../data-access/theory-bank.service';

import {
  OPEN_EXISTING_ACTION,
  QuestionImportPageComponent,
} from './question-import-page.component';

describe('QuestionImportPageComponent (HU108)', () => {
  let fixture: ComponentFixture<QuestionImportPageComponent>;
  const importFile =
    vi.fn<
      (cohortId: string, file: File, rows?: readonly number[]) => Observable<QuestionImportResult>
    >();
  const previewFile = vi.fn<(cohortId: string, file: File) => Observable<QuestionImportPreview>>();
  const formatsResource = vi.fn();
  const downloadTemplate = vi.fn<(format: QuestionImportTemplateFormat) => Observable<Blob>>();
  const checkExport =
    vi.fn<
      (
        cohortId: string,
        format: QuestionExportFormat,
        filters?: { type?: string; categoryId?: number },
      ) => Observable<QuestionExportCheck>
    >();
  const exportFile =
    vi.fn<
      (
        cohortId: string,
        format: QuestionExportFormat,
        filters?: { type?: string; categoryId?: number },
      ) => Observable<Blob>
    >();
  /** The course's first-level category, offered by the export filter (H-46). */
  const categories = [{ id: 7, name: 'Parciales', itemCount: 2 }];
  const saveBlob = vi.fn<(blob: Blob, name: string) => void>();
  const reload = vi.fn();

  /** The import page is opened from the bank of a course (HU111). */
  const courseRoute = (
    cohortId: string,
  ): {
    pathFromRoot: { paramMap: Observable<ParamMap> }[];
    snapshot: { queryParams: Record<string, string> };
  } => ({
    pathFromRoot: [{ paramMap: of(convertToParamMap({ cohortId })) }],
    snapshot: {
      queryParams: {
        q: 'testing',
        type: 'MULTIPLE_CHOICE',
        category: '7',
        sort: 'updated_at,desc',
        page: '2',
      },
    },
  });

  const csv = (name = 'preguntas.csv'): File => new File(['type,statement\n'], name);

  const exportError = (
    status: number,
    code?: string,
    params: Record<string, unknown> = {},
  ): ApiError => {
    const problem: ProblemDetails = {
      type: 'about:blank',
      title: 'Internal export failure',
      status,
      detail: 'Private backend detail',
      instance: '/internal/export',
      requestId: 'export-test',
      code,
      params,
    };
    return new ApiError(problem, problemSlug(problem));
  };

  /** What the page says about a file of another format. */
  const EXTENSION_TEXT = 'Tiene que ser un archivo .xlsx, .csv, .json, .xml, .gift o .txt.';

  /** HU109: a GIFT where one question has two correct answers, as the backend reports it. */
  const moodleResult = (): QuestionImportResult =>
    result({
      processedCount: 10,
      addedCount: 8,
      duplicateCount: 1,
      rejectedCount: 1,
      added: [],
      duplicates: [{ rowNumber: 3, itemId: 40 }],
      errors: [
        {
          rowNumber: 7,
          field: 'criterion.correct_index',
          code: 'VALIDATION_INVALID_VALUE',
          rule: 'item_import.moodle.multiple_correct',
          questionName: 'Pila LIFO',
        },
        {
          rowNumber: 9,
          field: 'row',
          code: 'VALIDATION_INVALID_VALUE',
          rule: 'item_import.moodle.unheard_of',
          questionName: '¿Qué devuelve pop() en una pila vacía?',
        },
      ],
    });

  /** Imports a file and leaves the result on screen. */
  const importOn = (page: QuestionImportPageComponent, file: File): void => {
    page.onFilesSelected([file]);
    page.submit();
    refresh();
  };

  const result = (overrides: Partial<QuestionImportResult> = {}): QuestionImportResult => ({
    processedCount: 4,
    addedCount: 2,
    duplicateCount: 1,
    rejectedCount: 1,
    added: [
      { rowNumber: 2, itemId: 51 },
      { rowNumber: 3, itemId: 52 },
    ],
    duplicates: [{ rowNumber: 4, itemId: 40 }],
    errors: [
      {
        rowNumber: 5,
        field: 'correct_option',
        code: 'VALIDATION_REQUIRED',
        rule: 'item.criterion.multiple_choice.correct_index_required',
      },
    ],
    ...overrides,
  });

  const previewResult = (): QuestionImportPreview => ({
    processedCount: 4,
    validCount: 2,
    duplicateCount: 1,
    invalidCount: 1,
    rows: [2, 3, 4, 5].map(rowNumber => ({
      rowNumber,
      status: rowNumber < 4 ? 'VALID' : rowNumber === 4 ? 'DUPLICATE' : 'INVALID',
      questionName: null,
      type: 'TRUE_FALSE',
      statement: `Question ${rowNumber}`,
      payload: {},
      criterion: {},
      categories: [
        {
          category: 'Structures',
          subcategory: 'Stacks',
          categoryStatus: 'EXISTING',
          subcategoryStatus: 'NEW',
        },
      ],
      errors:
        rowNumber === 5
          ? [
              {
                rowNumber,
                field: 'statement',
                code: 'VALIDATION_REQUIRED',
                rule: 'item.statement.required',
              },
            ]
          : [],
      warnings: [],
    })),
  });

  it('previews without importing and selects only valid rows across all pages', () => {
    const page = render();
    const file = csv();
    page.onFilesSelected([file]);
    refresh();
    expect(previewFile).toHaveBeenCalledWith('course-1', file);
    expect(importFile).not.toHaveBeenCalled();
    expect(page.selectedRows()).toEqual(['2', '3']);
    page.selectRows(['2', '4', '5', '999']);
    expect(page.selectedRows()).toEqual(['2']);
    page.selectAllValid(false);
    refresh();
    const importButton = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.preview-actions generic-button[variant="primary"] button',
    )!;
    expect(importButton.disabled).toBe(true);
    page.submit();
    expect(importFile).not.toHaveBeenCalled();
    page.selectAllValid(true);
    expect(page.selectedRows()).toEqual(['2', '3']);
    refresh();
    expect(importButton.disabled).toBe(false);
    expect(pageText()).toContain('El enunciado no puede estar vacío');
    expect(pageText()).toContain('Existente');
    expect(pageText()).toContain('Nueva');
    expect(pageText()).toContain('Repetida');
    expect(pageText()).toContain('Inválida');
  });

  it('keeps valid rows with category limit warnings selectable and explains both limits', () => {
    const inspected = previewResult();
    inspected.rows[0].warnings = [
      {
        rowNumber: 2,
        field: 'category',
        code: 'VALIDATION_INVALID_VALUE',
        rule: 'item.category.limit_reached',
      },
    ];
    inspected.rows[1].warnings = [
      {
        rowNumber: 3,
        field: 'subcategory',
        code: 'VALIDATION_INVALID_VALUE',
        rule: 'item.category.subcategory_limit_reached',
      },
    ];
    previewFile.mockReturnValue(of(inspected));
    importFile.mockReturnValue(of(result()));
    const page = render();
    const file = csv();
    page.onFilesSelected([file]);
    refresh();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.preview-warnings')?.textContent).toContain('Elegí menos');
    expect(root.querySelector('generic-table')?.textContent).toContain('100 categorías');
    expect(root.querySelector('generic-table')?.textContent).toContain('20 subcategorías');
    expect(page.selectedRows()).toEqual(['2', '3']);
    page.selectRows(['3']);
    page.submit();
    expect(importFile).toHaveBeenCalledWith('course-1', file, [3]);
  });

  it('shows the format types translated and explains optional category locations', () => {
    formatsResource.mockReturnValue({
      hasValue: (): boolean => true,
      value: () => [
        { format: 'csv', extensions: ['csv'], types: ['MATCHING', 'ORDERING'] },
        { format: 'gift', extensions: ['gift', 'txt'], types: ['MATCHING'] },
      ],
    });
    render();
    const root = fixture.nativeElement as HTMLElement;
    const help = root.querySelector('.format-help')!;
    expect(help.textContent).toContain('Emparejamiento');
    expect(help.textContent).toContain('Ordenamiento');
    expect(help.textContent).not.toContain('MATCHING');
    expect(help.textContent).toContain('.txt');
    expect(pageText()).toContain('category');
    expect(pageText()).toContain('subcategory');
    expect(pageText()).toContain('categories');
    expect(pageText()).toContain('$CATEGORY:');
    expect(pageText()).toContain('se crea al importar');
  });

  it('keeps importing available if the optional format help has failed', () => {
    formatsResource.mockReturnValue({
      hasValue: (): boolean => false,
      error: () => new Error('formats unavailable'),
    });
    importFile.mockReturnValue(of(result()));
    const page = render();
    page.onFilesSelected([csv()]);
    refresh();
    expect((fixture.nativeElement as HTMLElement).querySelector('.format-help')).toBeNull();
    expect(pageText()).not.toContain('formats unavailable');
    expect(page.selectedRows()).toEqual(['2', '3']);
    page.submit();
    expect(page.result()).toBeDefined();
  });

  it.each(['empty', 'unknown'])(
    'shows rows.%s inline and preserves the preview for recovery',
    rule => {
      importFile.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 400,
              error: {
                detail: 'PRIVATE SERVER DETAIL',
                errors: [{ field: 'rows', params: { rule: `item_import.rows.${rule}` } }],
              },
            }),
        ),
      );
      const page = render();
      const file = csv();
      page.onFilesSelected([file]);
      page.submit();
      refresh();
      expect(page.failure()?.key).toBe(
        `theoryBankUi.import.failure.${rule === 'empty' ? 'rowsEmpty' : 'rowsUnknown'}`,
      );
      expect(pageText()).not.toContain('PRIVATE SERVER DETAIL');
      expect(page.selectedFile()).toBe(file);
      expect(page.preview()).toBeDefined();
      expect(page.submitting()).toBe(false);
      // rows.unknown: the selection no longer matches the file, so the preview is rebuilt by itself.
      expect(previewFile).toHaveBeenCalledTimes(rule === 'unknown' ? 2 : 1);
    },
  );

  it('selects every valid question beyond the visible page and resets when replacing the file', () => {
    const inspected = previewResult();
    inspected.rows = Array.from({ length: 15 }, (_, i) => ({
      ...inspected.rows[0],
      rowNumber: i + 2,
    }));
    inspected.validCount = inspected.processedCount = 15;
    previewFile.mockReturnValue(of(inspected));
    const page = render();
    page.onFilesSelected([csv()]);
    refresh();
    const root = fixture.nativeElement as HTMLElement;
    const checkbox = root.querySelector<HTMLInputElement>('generic-checkbox input')!;
    expect(checkbox.labels?.length).toBeGreaterThan(0);
    checkbox.click();
    refresh();
    expect(page.selectedRows()).toEqual([]);
    checkbox.click();
    refresh();
    expect(page.selectedRows()).toHaveLength(15);
    expect(page.selectedRows()).toContain('16');
    expect(root.querySelectorAll('generic-table tbody tr').length).toBe(10);
    const disabled = page.previewRows().filter(row => page.selectionDisabled(row));
    expect(disabled).toHaveLength(0);
    page.clearSelection();
    expect(page.preview()).toBeUndefined();
    expect(page.selectedRows()).toEqual([]);
    previewFile.mockReturnValue(of(previewResult()));
    page.onFilesSelected([csv('other.csv')]);
    expect(page.selectedRows()).toEqual(['2', '3']);
  });

  it('shows preview loading, prevents a second request and preserves the file for retry', () => {
    const pending = new Subject<QuestionImportPreview>();
    previewFile.mockReturnValue(pending);
    const page = render();
    const file = csv();
    page.onFilesSelected([file]);
    page.previewSelected();
    expect(previewFile).toHaveBeenCalledTimes(1);
    expect(page.submitting()).toBe(true);
    pending.error(new HttpErrorResponse({ status: 0 }));
    refresh();
    expect(page.preview()).toBeUndefined();
    expect(page.selectedFile()).toBe(file);
    expect(page.submitting()).toBe(false);
    expect(pageText()).toContain('No hay conexión con el servidor');
  });

  const render = (): QuestionImportPageComponent => {
    fixture = TestBed.createComponent(QuestionImportPageComponent);
    fixture.detectChanges();
    return fixture.componentInstance;
  };

  const refresh = (): void => {
    fixture.detectChanges();
  };

  const pageText = (): string =>
    ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');

  beforeEach(() => {
    importFile.mockReset();
    previewFile.mockReset().mockReturnValue(of(previewResult()));
    formatsResource.mockReturnValue({
      hasValue: (): boolean => false,
      value: (): undefined => undefined,
    });
    downloadTemplate.mockReset();
    exportFile.mockReset();
    checkExport.mockReset();
    // By default every question fits the format, so the download starts at once.
    checkExport.mockImplementation((_cohortId, format) =>
      of({ format, exportableCount: 1, omitted: [] }),
    );
    saveBlob.mockReset();
    reload.mockReset();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: QuestionFileImportService,
          useValue: { importFile, previewFile, formatsResource, downloadTemplate },
        },
        { provide: QuestionFileExportService, useValue: { exportFile, checkExport } },
        { provide: ExportService, useValue: { saveBlob } },
        { provide: TheoryBankService, useValue: { reload } },
        {
          provide: ItemCategoryService,
          useValue: {
            useCourse: vi.fn(),
            categories: {
              hasValue: (): boolean => true,
              value: (): typeof categories => categories,
            },
          },
        },
        { provide: ActivatedRoute, useValue: courseRoute('course-1') },
      ],
    });
  });

  const templateButtons = (): HTMLElement[] =>
    Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
        '.template-actions [data-format]',
      ),
    );

  const modeButton = (label: string): HTMLButtonElement =>
    Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        'generic-segmented button',
      ),
    ).find(button => button.textContent?.trim() === label)!;

  it('opens on import, with export as the other mode and the download arrow on its button (H-45)', () => {
    render();
    const root = fixture.nativeElement as HTMLElement;

    expect(modeButton('Importar').getAttribute('aria-pressed')).toBe('true');
    expect(modeButton('Exportar').getAttribute('aria-pressed')).toBe('false');
    expect(root.querySelector('#question-export-options')).toBeNull();

    modeButton('Exportar').click();
    refresh();

    const download = Array.from(
      root.querySelectorAll<HTMLElement>('#question-export-options generic-button'),
    ).find(button => button.textContent?.trim() === 'Descargar');
    expect(download?.querySelector('generic-icon[name="arrow-down"]')).not.toBeNull();
  });

  it('switches between import and export with the mode switch, without downloading', () => {
    render();
    const root = fixture.nativeElement as HTMLElement;

    modeButton('Exportar').click();
    refresh();
    expect(modeButton('Exportar').getAttribute('aria-pressed')).toBe('true');
    expect(root.querySelector('#question-export-options')).not.toBeNull();
    expect(root.querySelector('generic-import-button')).toBeNull();

    modeButton('Importar').click();
    refresh();
    expect(modeButton('Importar').getAttribute('aria-pressed')).toBe('true');
    expect(root.querySelector('#question-export-options')).toBeNull();
    expect(root.querySelector('generic-import-button')).not.toBeNull();
    expect(exportFile).not.toHaveBeenCalled();
  });

  it('picks the file with the kit import button as the primary action of the import mode', () => {
    render();
    const root = fixture.nativeElement as HTMLElement;
    const importButton = root.querySelector('generic-import-button')!;
    const input = importButton.querySelector<HTMLInputElement>('input[type="file"]')!;

    expect(importButton.textContent?.trim()).toContain('Importar');
    expect(input.getAttribute('accept')).toContain('.csv');

    Object.defineProperty(input, 'files', { value: [csv()], configurable: true });
    input.dispatchEvent(new Event('change'));
    refresh();

    expect(root.querySelector('.staged-name')?.textContent).toContain('preguntas.csv');
  });

  it('opens the export formats and downloads the selected format for the current course', () => {
    const blob = new Blob(['bank']);
    exportFile.mockReturnValue(of(blob));
    render();
    const root = fixture.nativeElement as HTMLElement;
    const exportButton = Array.from(root.querySelectorAll('button')).find(
      button => button.textContent?.trim() === 'Exportar',
    );
    exportButton?.click();
    refresh();
    expect(exportFile).not.toHaveBeenCalled();
    const select = root.querySelector<HTMLSelectElement>('#question-export-options select');
    expect(select).not.toBeNull();
    expect(Array.from(select!.options).map(option => option.value)).toEqual([
      'json',
      'xlsx',
      'csv',
      'gift',
      'xml',
    ]);
    select!.value = 'xlsx';
    select!.dispatchEvent(new Event('change', { bubbles: true }));
    refresh();
    const downloadButton = Array.from(
      root.querySelectorAll<HTMLButtonElement>('#question-export-options button'),
    ).find(button => button.textContent?.trim() === 'Descargar');
    downloadButton?.click();

    expect(exportFile).toHaveBeenCalledWith('course-1', 'xlsx', {
      type: undefined,
      categoryId: undefined,
    });
    expect(saveBlob).toHaveBeenCalledWith(blob, expect.stringMatching(/\.xlsx$/));
    expect(importFile).not.toHaveBeenCalled();
  });

  it('exports only the type and category chosen in the export filters (H-46)', () => {
    exportFile.mockReturnValue(of(new Blob(['bank'])));
    render();
    const root = fixture.nativeElement as HTMLElement;
    Array.from(root.querySelectorAll('button'))
      .find(button => button.textContent?.trim() === 'Exportar')
      ?.click();
    refresh();

    const selects = Array.from(
      root.querySelectorAll<HTMLSelectElement>('#question-export-options select'),
    );
    const [, typeSelect, categorySelect] = selects;
    expect(Array.from(typeSelect.options).map(option => option.value)).toEqual([
      'ALL',
      'MULTIPLE_CHOICE',
      'TRUE_FALSE',
      'MATCHING',
      'ORDERING',
      'SHORT_ANSWER',
      'NUMERIC',
      'MISSING_WORD',
      'OPEN_ANSWER',
      'CLOZE',
      'CALCULATED',
      'CALCULATED_SIMPLE',
      'CALCULATED_MULTIPLE_CHOICE',
    ]);
    expect(Array.from(categorySelect.options).map(option => option.value)).toEqual(['ALL', '7']);
    typeSelect.value = 'OPEN_ANSWER';
    typeSelect.dispatchEvent(new Event('change', { bubbles: true }));
    categorySelect.value = '7';
    categorySelect.dispatchEvent(new Event('change', { bubbles: true }));
    refresh();
    Array.from(root.querySelectorAll<HTMLButtonElement>('#question-export-options button'))
      .find(button => button.textContent?.trim() === 'Descargar')
      ?.click();

    expect(exportFile).toHaveBeenCalledWith('course-1', 'json', {
      type: 'OPEN_ANSWER',
      categoryId: 7,
    });
  });

  it('marks the valid rows of a typed range, says when the text cannot be read, and cancels the import', () => {
    const page = render();
    page.onFilesSelected([csv()]);
    refresh();
    page.selectAllValid(false);

    page.typeRange('3-9');
    page.markRange();
    expect(page.selectedRows()).toEqual(['3']);
    expect(page.rangeText()).toBe('');

    page.previewQuery.set('question 3');
    expect(page.visiblePreviewRows().map(row => row['key'])).toEqual(['3']);
    page.previewQuery.set('');
    expect(page.visiblePreviewRows()).toHaveLength(4);

    page.typeRange('x-2');
    page.markRange();
    expect(page.rangeError()).toBe('invalid');

    page.typeRange('50-60');
    page.markRange();
    expect(page.rangeError()).toBe('none');
    expect(page.rangeText()).toBe('50-60');
    expect(page.selectedRows()).toEqual(['3']);

    refresh();
    expect(pageText()).toContain('Archivo, plantilla y exportación');
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button'))
      .find(button => button.textContent?.trim() === 'Cancelar importación')
      ?.click();
    refresh();
    expect(page.preview()).toBeUndefined();
    expect(page.selectedFile()).toBeUndefined();
    expect(importFile).not.toHaveBeenCalled();
  });

  it('offers only the types the export format can write and says which categories it keeps', () => {
    formatsResource.mockReturnValue({
      hasValue: (): boolean => true,
      value: () => [
        { format: 'json', extensions: ['json'], types: ['MULTIPLE_CHOICE', 'ORDERING', 'CLOZE'] },
        { format: 'gift', extensions: ['gift', 'txt'], types: ['MULTIPLE_CHOICE', 'MATCHING'] },
      ],
    });
    exportFile.mockReturnValue(of(new Blob(['bank'])));
    const page = render();
    const typesOf = (): string[] => page.exportTypeOptions().map(option => option.value);

    expect(typesOf()).toEqual(['ALL', 'MULTIPLE_CHOICE', 'ORDERING', 'CLOZE']);
    expect(page.exportCategoriesNote()).toBe('theoryBankUi.export.categoriesNote.all');
    page.selectExportType('ORDERING');
    expect(page.exportType()).toBe('ORDERING');

    page.selectExportFormat('gift');
    expect(typesOf()).toEqual(['ALL', 'MULTIPLE_CHOICE', 'MATCHING']);
    expect(page.exportType()).toBe('ALL');
    expect(page.exportCategoriesNote()).toBe('theoryBankUi.export.categoriesNote.first');
    page.selectExportType('ORDERING');
    expect(page.exportType()).toBe('ALL');

    page.downloadBank();
    expect(exportFile).toHaveBeenCalledWith('course-1', 'gift', {
      type: undefined,
      categoryId: undefined,
    });
  });

  it('never sends a type the format cannot write when the formats arrive after the choice', () => {
    // A signal, like the real resource, so the page sees the late answer.
    const known = signal(false);
    formatsResource.mockReturnValue({
      hasValue: (): boolean => known(),
      value: () => [{ format: 'gift', extensions: ['gift'], types: ['MULTIPLE_CHOICE'] }],
    });
    exportFile.mockReturnValue(of(new Blob(['bank'])));
    const page = render();
    page.selectExportFormat('gift');
    page.selectExportType('ORDERING');
    expect(page.exportType()).toBe('ORDERING');

    known.set(true);
    page.downloadBank();
    expect(exportFile).toHaveBeenCalledWith('course-1', 'gift', {
      type: undefined,
      categoryId: undefined,
    });
  });

  it('gives the export mode one primary download and leaves it through the mode switch', () => {
    render();
    modeButton('Exportar').click();
    refresh();

    const buttons = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        '#question-export-options button',
      ),
    );

    expect(buttons.map(button => button.textContent?.trim())).toEqual(['Descargar']);
    expect(buttons[0].classList.contains('tpi-btn-primary')).toBe(true);
  });

  it('returns to the course bank with the previous search and page', () => {
    render();

    expect(fixture.componentInstance.bankReturnLink()).toBe(
      '/courses/course-1/question-bank?q=testing&type=MULTIPLE_CHOICE&category=7&sort=updated_at,desc&page=2',
    );
    const backLink = (fixture.nativeElement as HTMLElement).querySelector('app-back-link');
    expect(backLink?.textContent).toContain('Volver al banco');
    expect(backLink?.querySelector('a')?.getAttribute('href')).toBe(
      '/courses/course-1/question-bank?q=testing&type=MULTIPLE_CHOICE&category=7&sort=updated_at,desc&page=2',
    );
  });

  it('clears bank filters and pagination after importing questions through either return link', () => {
    importFile.mockReturnValue(of(result()));
    const page = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

    importOn(page, csv());

    expect(page.bankReturnTree().queryParams).toEqual({});
    const backLink = (fixture.nativeElement as HTMLElement).querySelector('app-back-link a');
    expect(backLink?.getAttribute('href')).toBe('/courses/course-1/question-bank');
    page.backToBank();
    expect(navigate).toHaveBeenCalledWith('/courses/course-1/question-bank');
  });

  it('keeps the original bank context when an import adds no questions or fails', () => {
    importFile.mockReturnValue(of(result({ addedCount: 0, added: [] })));
    const page = render();
    const originalReturn = page.bankReturnLink();

    importOn(page, csv());
    expect(page.bankReturnLink()).toBe(originalReturn);
    page.importAnother();
    importFile.mockReturnValue(throwError(() => new Error('Unavailable')));
    importOn(page, csv());
    expect(page.bankReturnLink()).toBe(originalReturn);
  });

  it('keeps the bank unfiltered after importing again without adding questions', () => {
    importFile.mockReturnValue(of(result()));
    const page = render();
    importOn(page, csv());

    page.importAnother();
    refresh();
    expect(page.bankReturnTree().queryParams).toEqual({});
    importFile.mockReturnValue(of(result({ addedCount: 0, added: [] })));
    importOn(page, csv('second.csv'));
    expect(page.bankReturnTree().queryParams).toEqual({});
    page.onFilesSelected([csv('third.csv')]);
    expect(page.bankReturnTree().queryParams).toEqual({});
    importFile.mockReturnValue(throwError(() => new Error('Unavailable')));
    page.submit();
    refresh();
    expect(page.bankReturnTree().queryParams).toEqual({});
  });

  it('prevents concurrent exports and offers JSON after a format compatibility rejection', () => {
    const pending = new Subject<Blob>();
    exportFile.mockReturnValue(pending);
    const page = render();
    page.selectExportFormat('csv');
    page.downloadBank();
    page.downloadBank();
    expect(exportFile).toHaveBeenCalledTimes(1);
    expect(page.exporting()).toBe(true);

    pending.error(exportError(422, 'THEORY_ITEM_EXPORT_NOT_REPRESENTABLE'));
    refresh();
    expect(page.exporting()).toBe(false);
    expect(pageText()).toContain('Elegí JSON');
    expect(pageText()).not.toContain('Private backend detail');
  });

  it('shows the import size and question limits before choosing a file', () => {
    render();

    expect(pageText()).toContain('.json, .xlsx, .csv, .gift, .xml o .txt');
    expect(pageText()).toContain('hasta 1 MB y 200 preguntas');
    expect(pageText()).not.toContain('{{');
  });

  it('uses the export limit supplied by the error contract, not a fixed number', () => {
    exportFile.mockReturnValue(
      throwError(() => exportError(400, 'THEORY_ITEM_EXPORT_TOO_MANY_ITEMS', { max: 37 })),
    );
    const page = render();

    page.downloadBank();
    refresh();

    expect(pageText()).toContain('máximo de 37 preguntas por exportación');
    expect(pageText()).not.toContain('exportá un conjunto más pequeño');
    expect(pageText()).not.toContain('Private backend detail');
    expect(saveBlob).not.toHaveBeenCalled();
    expect(page.exporting()).toBe(false);
  });

  it.each([400, 403, 500])('uses the shared message for an uncoded %s export failure', status => {
    exportFile.mockReturnValue(throwError(() => exportError(status)));
    const page = render();

    page.downloadBank();
    refresh();

    const key = `errors.byStatus.${status >= 500 ? '5xx' : status}`;
    const text = pageText();
    expect(text).toContain(TestBed.inject(I18nPort).t(key));
    expect(text).not.toContain('máximo de');
    expect(text).not.toContain('Private backend detail');
    expect(text).not.toContain('Internal export failure');
    expect(saveBlob).not.toHaveBeenCalled();
    expect(page.exporting()).toBe(false);
  });

  it('hides unstructured HTTP and unexpected error details', () => {
    exportFile.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 500, error: 'Private server output' })),
    );
    const page = render();
    page.downloadBank();
    refresh();
    expect(pageText()).toContain(TestBed.inject(I18nPort).t('errors.byStatus.5xx'));
    expect(pageText()).not.toContain('Private server output');

    exportFile.mockReturnValueOnce(throwError(() => new Error('Private exception message')));
    page.downloadBank();
    refresh();
    expect(pageText()).toContain(TestBed.inject(I18nPort).t('errors.unexpected'));
    expect(pageText()).not.toContain('Private exception message');
  });

  it.each([
    { language: 'English', i18n: englishI18n, text: 'export limit of 37 questions' },
    { language: 'Portuguese', i18n: portugueseI18n, text: 'limite de 37 perguntas' },
  ])('translates the export limit in $language', ({ i18n, text }) => {
    TestBed.overrideProvider(I18nPort, { useValue: i18n() });
    exportFile.mockReturnValue(
      throwError(() => exportError(400, 'THEORY_ITEM_EXPORT_TOO_MANY_ITEMS', { max: 37 })),
    );
    const page = render();
    page.downloadBank();

    expect(page.exportFailureMessage()).toContain(text);
    expect(page.exportFailureMessage()).not.toContain('{{');
  });

  it.each([false, true])(
    'restores focus after an export only if the user has not moved it (moved: %s)',
    async moved => {
      const pending = new Subject<Blob>();
      exportFile.mockReturnValue(pending);
      const page = render();
      page.toggleExport();
      refresh();
      const root = fixture.nativeElement as HTMLElement;
      const buttons = Array.from(root.querySelectorAll('button'));
      const download = buttons.find(button => button.textContent?.trim() === 'Descargar')!;
      const other = root.querySelector<HTMLButtonElement>('.import-help button')!;
      download.focus();
      download.click();
      refresh();
      // The mode switch stays put while the download runs, so it cannot drift from the page.
      expect(modeButton('Importar').disabled).toBe(true);
      // jsdom keeps disabled buttons focused; move through an enabled control to
      // reproduce the browser's body focus without changing production behavior.
      other.focus();
      if (!moved) other.blur();
      expect(document.activeElement).toBe(moved ? other : document.body);
      pending.error(exportError(500));
      refresh();
      await fixture.whenStable();

      expect(document.activeElement).toBe(moved ? other : download);
    },
  );

  it('cancels the export when leaving the page without restoring focus on a destroyed view', () => {
    const pending = new Subject<Blob>();
    exportFile.mockReturnValue(pending);
    const page = render();
    page.downloadBank();
    expect(pending.observed).toBe(true);

    expect(() => fixture.destroy()).not.toThrow();
    expect(pending.observed).toBe(false);
  });

  it('drops the export failure when the teacher goes back to the import mode', () => {
    exportFile.mockReturnValue(throwError(() => exportError(500)));
    const page = render();
    page.selectMode('export');
    page.downloadBank();
    expect(page.exportFailureMessage()).toBeDefined();

    page.selectMode('import');

    expect(page.exportFailureMessage()).toBeUndefined();
  });

  it('announces export failures through one alert outside the polite import live region', () => {
    exportFile.mockReturnValue(throwError(() => exportError(500)));
    const page = render();
    page.downloadBank();
    refresh();
    const root = fixture.nativeElement as HTMLElement;
    const alert = root.querySelector('[role="alert"]');

    expect(alert?.textContent).toContain('No se descargó el banco');
    expect(alert?.closest('[aria-live]')).toBeNull();
    expect(root.querySelector('.status')?.getAttribute('aria-live')).toBe('polite');
  });

  it('offers the template in every format the import reads in one select, Excel first, with one button', () => {
    downloadTemplate.mockReturnValue(of(new Blob(['plantilla'])));
    const page = render();

    expect(page.templateFormatOptions().map(option => option.value)).toEqual([
      'xlsx',
      'csv',
      'json',
      'xml',
      'gift',
    ]);
    expect(page.templateFormatOptions().map(option => option.label)).toEqual([
      'Excel (.xlsx)',
      'CSV (.csv)',
      'JSON (.json)',
      'Moodle XML (.xml)',
      'GIFT (.gift)',
    ]);
    expect(templateButtons()).toHaveLength(1);
    expect(templateButtons()[0].dataset['format']).toBe('xlsx');
    expect(templateButtons()[0].textContent?.trim()).toBe('Descargar plantilla');
    expect(pageText()).toContain('CSV UTF-8 (delimitado por comas)');

    page.selectTemplateFormat('json');
    page.selectTemplateFormat('pdf');
    refresh();
    templateButtons()[0].click();

    expect(downloadTemplate).toHaveBeenCalledWith('json');
    expect(saveBlob).toHaveBeenCalledWith(expect.any(Blob), 'plantilla-importacion-preguntas.json');
  });

  it('lists the questions the format cannot write and downloads the rest on the second click', () => {
    checkExport.mockReturnValue(
      of({
        format: 'gift',
        exportableCount: 3,
        omitted: [
          { itemId: 9, statement: 'Ordená las fases', reason: 'tipo no admitido por GIFT' },
        ],
      }),
    );
    exportFile.mockReturnValue(of(new Blob(['bank'])));
    const page = render();
    page.toggleExport();
    page.selectExportFormat('gift');

    page.downloadBank();
    refresh();

    expect(exportFile).not.toHaveBeenCalled();
    expect(page.exporting()).toBe(false);
    expect(pageText()).toContain('1 preguntas no entran en este formato');
    expect(pageText()).toContain('Ordená las fases');
    expect(pageText()).toContain('tipo no admitido por GIFT');
    expect(pageText()).toContain('Descargar las 3 que entran');

    page.downloadBank();

    expect(checkExport).toHaveBeenCalledTimes(1);
    expect(exportFile).toHaveBeenCalledWith('course-1', 'gift', {
      type: undefined,
      categoryId: undefined,
    });
    expect(saveBlob).toHaveBeenCalled();

    // Another format is another download: it is checked again.
    page.selectExportFormat('json');
    expect(page.exportCheck()).toBeUndefined();
  });

  it('does not download when no question fits the format', () => {
    checkExport.mockReturnValue(
      of({
        format: 'csv',
        exportableCount: 0,
        omitted: [{ itemId: 4, statement: 'Huecos', reason: 'tipo no admitido por este formato' }],
      }),
    );
    const page = render();
    page.toggleExport();
    page.selectExportFormat('csv');

    page.downloadBank();
    refresh();
    page.downloadBank();

    expect(exportFile).not.toHaveBeenCalled();
    expect(pageText()).toContain('Ninguna pregunta entra en este formato');
  });

  it('says that the types only JSON imports are not in the template (H-47)', () => {
    render();

    expect(pageText()).toContain(
      'Completar, calculadas, arrastrar y soltar y completar huecos requieren JSON',
    );
  });

  it.each(QUESTION_IMPORT_TEMPLATE_FORMATS)(
    'downloads the %s template and saves it with the name of the backend',
    format => {
      const file = new Blob(['plantilla']);
      downloadTemplate.mockReturnValue(of(file));
      const page = render();

      page.downloadTemplate(format);

      expect(downloadTemplate).toHaveBeenCalledWith(format);
      expect(saveBlob).toHaveBeenCalledWith(file, `plantilla-importacion-preguntas.${format}`);
      expect(page.downloading()).toBeUndefined();
    },
  );

  it('does not start a second download while one is running, and says it is downloading', () => {
    const pending = new Subject<Blob>();
    downloadTemplate.mockReturnValue(pending);
    const page = render();

    page.downloadTemplate('xlsx');
    page.downloadTemplate('csv');
    refresh();

    expect(downloadTemplate).toHaveBeenCalledTimes(1);
    expect(page.downloading()).toBe('xlsx');
    expect(pageText()).toContain('Descargando…');
    pending.complete();
    expect(page.downloading()).toBeUndefined();
  });

  it('says so when the template cannot be downloaded, and clears it on the next try', () => {
    downloadTemplate.mockReturnValue(throwError(() => new Error('sin conexion')));
    const page = render();

    page.downloadTemplate('xlsx');
    refresh();

    expect(saveBlob).not.toHaveBeenCalled();
    expect(pageText()).toContain('No pudimos descargar la plantilla.');

    downloadTemplate.mockReturnValue(of(new Blob(['plantilla'])));
    page.downloadTemplate('xlsx');
    refresh();
    expect(page.templateFailed()).toBe(false);
  });

  it('accepts an Excel file like a CSV', () => {
    const page = render();
    const xlsx = csv('preguntas.xlsx');

    page.onFilesSelected([xlsx]);

    expect(page.selectedFile()).toBe(xlsx);
    expect(page.fileProblem()).toBeUndefined();
  });

  it.each(['banco.xml', 'banco.gift', 'banco.txt'])(
    'HU109 - accepts the Moodle export %s',
    name => {
      const page = render();
      const file = csv(name);

      page.onFilesSelected([file]);

      expect(page.selectedFile()).toBe(file);
      expect(page.fileProblem()).toBeUndefined();
    },
  );

  it('HU109 - tells a professor with the questions in Moodle that the template is not needed', () => {
    render();

    expect(pageText()).toContain('¿Tus preguntas están en Moodle? No necesitás la plantilla');
    expect(pageText()).toContain('.json, .xlsx, .csv, .gift, .xml');
  });

  it('HU109 CA7 - shows each error of a Moodle export with its number and its name in the file', () => {
    importFile.mockReturnValue(of(moodleResult()));
    const page = render();

    importOn(page, csv('banco.gift'));

    expect(page.source()).toBe('moodle');
    expect(page.errorColumns().map(column => column.header)).toEqual([
      'N.º en el archivo',
      'Nombre en Moodle',
      'Motivo',
    ]);
    expect(page.errorRows()).toEqual([
      {
        key: '7-0',
        row: 7,
        name: 'Pila LIFO',
        reason:
          'Esta importación admite una sola respuesta correcta por pregunta. Ajustá la pregunta en Moodle y volvé a exportarla.',
      },
      {
        key: '9-1',
        row: 9,
        name: '¿Qué devuelve pop() en una pila vacía?',
        reason: 'La pregunta no se pudo importar.',
      },
    ]);
    const text = pageText();
    expect(text).toContain('Importación terminada, con preguntas para revisar');
    expect(text).toContain('Corregí estas preguntas en Moodle, exportalas de nuevo');
    expect(text).toContain('Estas preguntas del archivo no crearon una nueva');
    // The field of the question says nothing to the professor: the name points to it.
    expect(text).not.toContain('criterion.correct_index');
  });

  it('HU109 - names the tables of a Moodle export by its questions, not by rows', () => {
    importFile.mockReturnValue(of(moodleResult()));
    const page = render();

    importOn(page, csv('banco.xml'));

    const host = fixture.nativeElement as HTMLElement;
    const captions = Array.from(host.querySelectorAll('generic-table caption')).map(caption =>
      caption.textContent?.trim(),
    );
    expect(captions).toEqual([
      'Preguntas del archivo que ya estaban en el banco, con su número en el archivo y un botón para verlas',
      'Preguntas que no se importaron, con su número y su nombre en el archivo y el motivo de cada error',
    ]);
    expect(page.duplicateColumns()[0].header).toBe('N.º en el archivo');
  });

  it('HU109 - goes back to rows and columns when a spreadsheet follows a Moodle export', () => {
    importFile.mockReturnValueOnce(of(moodleResult())).mockReturnValueOnce(of(result()));
    const page = render();
    importOn(page, csv('banco.gift'));

    importOn(page, csv('preguntas.csv'));

    expect(page.source()).toBe('sheet');
    expect(page.errorColumns().map(column => column.header)).toEqual(['Fila', 'Columna', 'Motivo']);
    expect(pageText()).toContain('Importación terminada, con filas para revisar');
  });

  it('rejects a file that is neither Excel nor CSV before sending it, and says why', () => {
    const page = render();

    page.onFilesSelected([csv('preguntas.xls')]);
    refresh();

    expect(page.selectedFile()).toBeUndefined();
    expect(pageText()).toContain(EXTENSION_TEXT);
    expect(importFile).not.toHaveBeenCalled();
  });

  it('drops the previous result when the next picked file cannot be sent', () => {
    importFile.mockReturnValue(of(result()));
    const page = render();
    page.onFilesSelected([csv()]);
    page.submit();
    refresh();
    expect(page.result()).toBeDefined();

    page.onFilesSelected([csv('preguntas.xls')]);
    refresh();

    expect(page.result()).toBeUndefined();
    expect(pageText()).not.toContain('Importación terminada');
    expect(pageText()).toContain(EXTENSION_TEXT);
  });

  it('rejects a file larger than 1 MB before sending it', () => {
    const page = render();
    const big = new File(['x'.repeat(1024 * 1024 + 1)], 'grande.csv');

    page.onFilesSelected([big]);
    refresh();

    expect(page.selectedFile()).toBeUndefined();
    expect(pageText()).toContain('El archivo pasa el máximo de 1 MB.');
  });

  it('sends the picked file to the bank of the course and shows what happened with every row', () => {
    importFile.mockReturnValue(of(result()));
    const page = render();
    const file = csv();

    page.onFilesSelected([file]);
    refresh();
    expect(pageText()).toContain('preguntas.csv');

    page.submit();
    refresh();

    expect(importFile).toHaveBeenCalledWith('course-1', file, [2, 3]);
    expect(page.selectedFile()).toBeUndefined();
    const text = pageText();
    expect(text).toContain('Importación terminada, con filas para revisar');
    expect(text).toContain(
      'Se importaron 2 de 4 preguntas. 1 ya estaban en tu banco y 1 no se importaron.',
    );
    expect(text).toContain('Ya estaban en tu banco');
    expect(text).toContain('Pregunta #40');
    expect(text).toContain('No se importaron');
    expect(text).toContain('correct_option');
  });

  it('explains a rejected row with the same text as the question editor', () => {
    importFile.mockReturnValue(
      of(
        result({
          errors: [
            {
              rowNumber: 7,
              field: 'row',
              code: 'VALIDATION_INVALID_VALUE',
              rule: 'item.statement.required',
            },
            {
              rowNumber: 8,
              field: 'type',
              code: 'VALIDATION_INVALID_VALUE',
              rule: 'item.option_id.reused',
            },
          ],
        }),
      ),
    );
    const page = render();
    page.onFilesSelected([csv()]);
    page.submit();

    expect(page.errorRows()).toEqual([
      { key: '7-0', row: 7, column: 'Toda la fila', reason: 'El enunciado no puede estar vacío' },
      { key: '8-1', row: 8, column: 'type', reason: 'La fila no se pudo importar.' },
    ]);
  });

  it('refreshes the bank only when the file created questions', () => {
    importFile.mockReturnValue(of(result({ addedCount: 0, added: [] })));
    const page = render();
    page.onFilesSelected([csv()]);
    page.submit();
    expect(reload).not.toHaveBeenCalled();

    importFile.mockReturnValue(of(result()));
    page.onFilesSelected([csv()]);
    page.submit();
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('says why the backend rejected the whole file and imports nothing', () => {
    importFile.mockReturnValue(
      throwError(
        () =>
          new ApiError(
            {
              type: 'about:blank',
              title: 'Bad Request',
              status: 400,
              detail: 'file: item_import.file.encoding',
            } as ProblemDetails,
            null,
          ),
      ),
    );
    const page = render();
    page.onFilesSelected([csv()]);
    page.submit();
    refresh();

    expect(page.result()).toBeUndefined();
    expect(pageText()).toContain('No se importó ninguna pregunta');
    expect(pageText()).toContain('El archivo no está en UTF-8.');
    expect(page.submitting()).toBe(false);
  });

  it('names the broken row of an unreadable CSV without saying an import failed', () => {
    previewFile.mockReturnValue(
      throwError(
        () =>
          new ApiError(
            {
              type: 'about:blank',
              title: 'Bad Request',
              status: 400,
              detail: 'file: item_import.file.malformed; row: 3',
            } as ProblemDetails,
            null,
          ),
      ),
    );
    const page = render();
    page.onFilesSelected([csv()]);
    page.previewSelected();
    refresh();

    expect(pageText()).toContain('No pudimos previsualizar el archivo');
    expect(pageText()).not.toContain('No se importó ninguna pregunta');
    expect(pageText()).toContain('No pudimos leer la fila 3 del archivo.');
  });

  it('does not blame the file when the preview fails for lack of connection', () => {
    previewFile.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    const page = render();
    page.onFilesSelected([csv()]);
    page.previewSelected();
    refresh();

    expect(pageText()).toContain('No pudimos previsualizar el archivo');
    expect(pageText()).toContain('No hay conexión con el servidor.');
    expect(pageText()).not.toContain('No pudimos leer');
  });

  it('does not send the file twice while the first upload is running', () => {
    const pending = new Subject<QuestionImportResult>();
    importFile.mockReturnValue(pending.asObservable());
    const page = render();
    page.onFilesSelected([csv()]);

    page.submit();
    page.submit();

    expect(importFile).toHaveBeenCalledTimes(1);
    expect(page.submitting()).toBe(true);
    pending.next(result());
    pending.complete();
    expect(page.submitting()).toBe(false);
  });

  it('opens an existing question in the editor of the course and goes back to the bank', () => {
    const router = TestBed.inject(Router);
    const navigateSpy = vi
      .spyOn(router, 'navigate')
      .mockImplementation(() => Promise.resolve(true));
    const navigateByUrlSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const page = render();

    page.openExisting({
      row: { key: '4-40', row: 4, item: 'Pregunta #40', itemId: 40 },
      action: { id: OPEN_EXISTING_ACTION, label: 'Ver pregunta' },
    });
    expect(navigateSpy).toHaveBeenCalledWith([
      '/courses',
      'course-1',
      'question-bank',
      'questions',
      '40',
      'edit',
    ]);

    page.backToBank();
    expect(navigateByUrlSpy).toHaveBeenCalledWith(
      '/courses/course-1/question-bank?q=testing&type=MULTIPLE_CHOICE&category=7&sort=updated_at,desc&page=2',
    );
  });

  it('switches the summary and the tables to the new language with a result on screen', async () => {
    const switchable = provideSwitchableI18n() as { useValue: I18nPort };
    TestBed.overrideProvider(I18nPort, { useValue: switchable.useValue });
    importFile.mockReturnValue(of(result()));
    const page = render();
    page.onFilesSelected([csv()]);
    page.submit();
    expect(page.summaryTitle()).toBe('Importación terminada, con filas para revisar');

    await TestBed.inject(I18nPort).setLang('en');

    expect(page.summaryTitle()).toBe('Import finished, with rows to review');
    expect(page.summaryText()).toBe(
      '2 of 4 questions were imported. 1 were already in your bank and 1 were not imported.',
    );
    expect(page.errorColumns().map(column => column.header)).toEqual(['Row', 'Column', 'Reason']);
  });

  it('clears the result to import another file', () => {
    importFile.mockReturnValue(of(result()));
    const page = render();
    page.onFilesSelected([csv()]);
    page.submit();

    page.importAnother();

    expect(page.result()).toBeUndefined();
    expect(page.failure()).toBeUndefined();
    expect(page.selectedFile()).toBeUndefined();
  });

  it('names each table with what it holds, not with the heading the screen reader just read', () => {
    importFile.mockReturnValue(of(result()));
    const page = render();
    page.onFilesSelected([csv()]);
    page.submit();
    refresh();

    const host = fixture.nativeElement as HTMLElement;
    const headings = Array.from(host.querySelectorAll('h3.table-title')).map(heading =>
      heading.textContent?.trim(),
    );
    const captions = Array.from(host.querySelectorAll('generic-table caption')).map(caption =>
      caption.textContent?.trim(),
    );
    expect(captions).toEqual([
      'Filas cuya pregunta ya estaba en el banco, con la pregunta y un botón para verla',
      'Filas que no se importaron, con la columna y el motivo de cada error',
    ]);
    expect(captions.some(caption => headings.includes(caption))).toBe(false);
  });

  it('keeps the live region in the page before any message, so screen readers announce what comes', () => {
    render();

    const region = (fixture.nativeElement as HTMLElement).querySelector('.status');
    expect(region).not.toBeNull();
    expect(region?.getAttribute('aria-live')).toBe('polite');
    expect(getComputedStyle(region!).display).not.toBe('none');
  });

  it('moves the focus to the result when the import button leaves the page', async () => {
    importFile.mockReturnValue(of(result()));
    const page = render();
    page.onFilesSelected([csv()]);
    refresh();

    page.submit();
    refresh();
    await fixture.whenStable();

    expect(document.activeElement?.id).toBe('import-result-title');
  });

  it('moves the focus back to the file step after importing another file or removing it', async () => {
    importFile.mockReturnValue(of(result()));
    const page = render();
    page.onFilesSelected([csv()]);
    page.submit();
    refresh();

    page.importAnother();
    refresh();
    await fixture.whenStable();

    expect(document.activeElement?.id).toBe('import-file-panel');
  });
});

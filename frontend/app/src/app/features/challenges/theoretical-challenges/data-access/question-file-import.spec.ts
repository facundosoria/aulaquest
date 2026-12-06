import { ApplicationRef } from '@angular/core';
import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../core/http/http-context-tokens';
import { englishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ApiError } from '../../../../core/models/problem-details.model';

import {
  QUESTION_IMPORT_MAX_BYTES,
  WHOLE_ROW_FIELD,
  formatMegabytes,
  importFailureOf,
  importFileProblem,
  normalizeImportResult,
  questionImportSource,
  rowReasonKey,
  parseRowRanges,
  QUESTION_IMPORT_TEMPLATE_FORMATS,
} from './question-file-import.models';
import {
  QUESTION_IMPORT_FILE_FIELD,
  QuestionFileImportService,
} from './question-file-import.service';

/**
 * The row rules that only the import produces (`ItemRowMapper` and `ItemFileImportServiceImpl` in the backend). The
 * rules shared with the manual creation already have the editor text, covered by the editor specs.
 */
const IMPORT_ROW_RULES = [
  'item_import.type.unknown',
  'item_import.type.not_supported',
  'item_import.correct_option.invalid',
  'item_import.correct_value.invalid',
  'item_import.number.invalid',
  'item_import.number.ambiguous',
  'item_import.cell.error',
  'item_import.row.rejected',
  // HU109: what the bank cannot represent as Moodle has it, and a question the format cannot read.
  'item_import.moodle.multiple_correct',
  'item_import.moodle.multiple_answer_mode',
  'item_import.moodle.partial_credit',
  'item_import.moodle.multiple_numeric',
  'item_import.moodle.embedded_file',
  'item_import.moodle.case_sensitive',
  'item_import.moodle.wildcard',
  'item_import.moodle.malformed',
  'item_import.gift.malformed',
];

/** A file of the given name and size, without reading anything from disk. */
const fileOf = (name: string, size = 10): File => new File(['x'.repeat(size)], name);

/** The problem+json the theoretical-challenge service answers (`ErrorApi`, HU30). */
const problem = (status: number, detail: string): ApiError =>
  new ApiError(
    {
      type: 'about:blank',
      title: 'Bad Request',
      status,
      detail,
      instance: '/api/theoretical-challenge/items/imports',
      requestId: 'r-1',
    },
    null,
  );

describe('HU108 - question file import rules', () => {
  it('fills every list and count of a truncated response', () => {
    expect(normalizeImportResult(null)).toEqual({
      processedCount: 0,
      addedCount: 0,
      duplicateCount: 0,
      rejectedCount: 0,
      added: [],
      duplicates: [],
      errors: [],
    });
  });

  it('keeps the rule of each rejected row, and names the whole row when no column is given', () => {
    const result = normalizeImportResult({
      errors: [
        {
          rowNumber: 3,
          field: 'correct_option',
          code: 'VALIDATION_REQUIRED',
          params: { rule: 'x.y' },
        },
        { rowNumber: 4, code: 'VALIDATION_INVALID_VALUE', params: {} },
      ],
    });

    expect(result.errors).toEqual([
      { rowNumber: 3, field: 'correct_option', code: 'VALIDATION_REQUIRED', rule: 'x.y' },
      { rowNumber: 4, field: WHOLE_ROW_FIELD, code: 'VALIDATION_INVALID_VALUE', rule: '' },
    ]);
  });

  it.each([
    ['preguntas.csv', 10, undefined],
    ['PREGUNTAS.CSV', 10, undefined],
    ['preguntas.xlsx', 10, undefined],
    ['PREGUNTAS.XLSX', 10, undefined],
    ['respaldo.json', 10, undefined],
    ['RESPALDO.JSON', 10, undefined],
    ['banco.xml', 10, undefined],
    ['banco.gift', 10, undefined],
    ['banco.txt', 10, undefined],
    ['BANCO.GIFT', 10, undefined],
    ['preguntas.xls', 10, 'extension'],
    ['preguntas.docx', 10, 'extension'],
    ['preguntas', 10, 'extension'],
    ['vacio.csv', 0, 'empty'],
    ['grande.csv', QUESTION_IMPORT_MAX_BYTES + 1, 'size'],
    ['justo.csv', QUESTION_IMPORT_MAX_BYTES, undefined],
  ])('checks %s (%i bytes) before sending: %s', (name, size, expected) => {
    expect(importFileProblem(fileOf(name, size))).toBe(expected);
  });

  it('HU109 CA7 - keeps the Moodle name of a question, and leaves it out in a spreadsheet', () => {
    const result = normalizeImportResult({
      errors: [
        {
          rowNumber: 2,
          field: 'criterion.correct_index',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'item_import.moodle.multiple_correct' },
          questionName: 'Pila LIFO',
        },
        { rowNumber: 3, field: 'type', code: 'VALIDATION_INVALID_VALUE', questionName: null },
        { rowNumber: 4, field: 'type', code: 'VALIDATION_INVALID_VALUE', questionName: '  ' },
      ],
    });

    expect(result.errors[0].questionName).toBe('Pila LIFO');
    expect('questionName' in result.errors[1]).toBe(false);
    expect('questionName' in result.errors[2]).toBe(false);
  });

  it.each([
    ['banco.xml', 'moodle'],
    ['banco.gift', 'moodle'],
    ['Exportado de Moodle.TXT', 'moodle'],
    ['preguntas.csv', 'sheet'],
    ['preguntas.xlsx', 'sheet'],
  ] as const)('HU109 - reads %s as a %s import', (name, source) => {
    expect(questionImportSource(name)).toBe(source);
  });

  it.each([
    ['rows: item_import.rows.empty', 'rowsEmpty', {}],
    ['rows: item_import.rows.unknown; rows: 9', 'rowsUnknown', {}],
    ['file: item_import.file.empty', 'empty', {}],
    ['file: item_import.format.unsupported; allowed: csv', 'format', { allowed: 'csv' }],
    ['file: item_import.file.too_large; max_bytes: 1048576', 'tooLarge', { max: '1 MB' }],
    ['file: item_import.file.too_large; max_bytes: 3145728', 'tooLarge', { max: '3 MB' }],
    ['file: item_import.file.too_large; max_bytes: mucho', 'tooLargeUnknown', {}],
    ['file: item_import.file.encoding', 'encoding', {}],
    ['file: item_import.file.malformed', 'malformed', {}],
    [
      'file: item_import.header.missing; columns: statement',
      'headerMissing',
      { columns: 'statement' },
    ],
    [
      'file: item_import.header.unknown; columns: enunciado, respuesta',
      'headerUnknown',
      {
        columns: 'enunciado, respuesta',
      },
    ],
    ['file: item_import.too_many_rows; max: 200', 'tooManyRows', { max: '200' }],
    ['cohortId: item.course.not_teacher', 'notTeacher', {}],
  ])('explains the whole-file rejection "%s"', (detail, key, params) => {
    const failure = importFailureOf(problem(400, detail));

    expect(failure.key).toBe(`theoryBankUi.import.failure.${key}`);
    expect(failure.params).toMatchObject(params);
  });

  it.each([
    ['preguntas.csv', 'file: item_import.file.malformed; row: 3', 'malformedCsvRow', { row: '3' }],
    ['preguntas.CSV', 'file: item_import.file.malformed', 'malformedSheet', {}],
    ['preguntas.xlsx', 'file: item_import.file.malformed', 'malformedSheet', {}],
    ['respaldo.json', 'file: item_import.file.malformed', 'malformedJson', {}],
    ['moodle.txt', 'file: item_import.file.malformed', 'malformedMoodle', {}],
    ['sin-extension', 'file: item_import.file.malformed', 'malformed', {}],
    ['preguntas.csv', 'file: item_import.file.empty', 'empty', {}],
  ])('explains an unreadable %s only in its own format (%s)', (name, detail, key, params) => {
    const failure = importFailureOf(problem(400, detail), name);

    expect(failure.key).toBe(`theoryBankUi.import.failure.${key}`);
    expect(failure.params).toMatchObject(params);
  });

  it('reads the row of an unreadable CSV from the structured params', () => {
    const response = new HttpErrorResponse({
      status: 400,
      error: {
        errors: [{ field: 'file', params: { rule: 'item_import.file.malformed', row: 3 } }],
      },
    });

    expect(importFailureOf(response, 'test.csv')).toMatchObject({
      key: 'theoryBankUi.import.failure.malformedCsvRow',
      params: { row: '3' },
    });
  });

  it.each([
    [QUESTION_IMPORT_MAX_BYTES, '1 MB'],
    [3 * 1024 * 1024, '3 MB'],
    [1000, '1 MB'],
  ])('shows %i bytes as %s', (bytes, expected) => {
    expect(formatMegabytes(bytes)).toBe(expected);
  });

  it('explains the 413 of the edge nginx, whose HTML body never becomes an ApiError', () => {
    const nginx = new HttpErrorResponse({ status: 413, error: '<html>413</html>' });

    expect(importFailureOf(nginx)).toEqual({
      key: 'theoryBankUi.import.failure.tooLargeUnknown',
      params: {},
    });
  });

  it('tells a network failure and an unavailable course apart from an unknown error', () => {
    expect(importFailureOf(new HttpErrorResponse({ status: 0 })).key).toBe(
      'theoryBankUi.import.failure.network',
    );
    expect(
      importFailureOf(
        new HttpErrorResponse({ status: 503, error: { params: { dependency: 'courses' } } }),
      ).key,
    ).toBe('theoryBankUi.import.failure.coursesUnavailable');
    expect(importFailureOf(problem(503, 'Cursos no responde')).key).toBe(
      'theoryBankUi.import.failure.unexpected',
    );
    expect(importFailureOf(problem(403, 'sin permiso')).key).toBe(
      'theoryBankUi.import.failure.notTeacher',
    );
    expect(importFailureOf(new Error('boom')).key).toBe('theoryBankUi.import.failure.unexpected');
  });

  it('explains a row with the editor text of its rule, or a generic text for an unknown rule', () => {
    const known = new Set(['theoryBank.errors.item.statement.required']);
    const has = (key: string): boolean => known.has(key);

    expect(rowReasonKey('item.statement.required', has)).toBe(
      'theoryBank.errors.item.statement.required',
    );
    expect(rowReasonKey('item.option_id.reused', has)).toBe(
      'theoryBankUi.import.result.unknownReason',
    );
    expect(rowReasonKey('', has)).toBe('theoryBankUi.import.result.unknownReason');
  });

  it.each(['es', 'en'] as const)(
    'gives every row rule only the import produces its own text in the real %s dictionary',
    lang => {
      const i18n = lang === 'es' ? spanishI18n() : englishI18n();

      for (const rule of IMPORT_ROW_RULES) {
        const key = rowReasonKey(rule, candidate => i18n.has(candidate));

        expect(key, rule).toBe(`theoryBank.errors.${rule}`);
        expect(i18n.t(key), rule).not.toBe(key);
      }
    },
  );
});

/**
 * The theoretical-challenge service speaks snake_case on the wire (`snake-case-wire-angular`).
 * The real interceptor runs: the flushed body is the backend's `ItemFileImportResponse`.
 */
describe('HU108 - question file import wire contract', () => {
  let controller: HttpTestingController;
  let service: QuestionFileImportService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    controller = TestBed.inject(HttpTestingController);
    service = TestBed.inject(QuestionFileImportService);
  });

  afterEach(() => controller.verify());

  it.each(QUESTION_IMPORT_TEMPLATE_FORMATS)(
    'downloads the %s template from the backend as a file, untouched by the interceptor',
    async format => {
      const file = new Blob(['plantilla'], { type: 'application/octet-stream' });
      const pending = firstValueFrom(service.downloadTemplate(format));

      const request = controller.expectOne(
        req => req.url === '/api/theoretical-challenge/items/imports/template',
      );
      expect(request.request.method).toBe('GET');
      expect(request.request.responseType).toBe('blob');
      expect(request.request.params.get('format')).toBe(format);
      request.flush(file);

      expect(await pending).toBe(file);
    },
  );

  it.each(['item_import.rows.empty', 'item_import.rows.unknown'])(
    'explains structured rows failure %s',
    rule => {
      expect(
        importFailureOf(
          new HttpErrorResponse({
            status: 400,
            error: { errors: [{ field: 'rows', params: { rule } }] },
          }),
        ).key,
      ).toBe(`theoryBankUi.import.failure.${rule.endsWith('empty') ? 'rowsEmpty' : 'rowsUnknown'}`);
    },
  );

  it('reads the format catalogue as an array, including GIFT without ordering', async () => {
    const resource = TestBed.runInInjectionContext(() => service.formatsResource());
    TestBed.tick();
    const request = controller.expectOne(req => req.url.endsWith('/imports/formats'));
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    const formats = [{ format: 'gift', extensions: ['gift', 'txt'], types: ['MATCHING'] }];
    request.flush(formats);
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()).toEqual(formats);
  });

  it('loads formats as an optional quiet resource and survives its failure', async () => {
    const resource = TestBed.runInInjectionContext(() => service.formatsResource());
    TestBed.tick();
    const request = controller.expectOne(req => req.url.endsWith('/imports/formats'));
    expect(request.request.method).toBe('GET');
    request.flush({}, { status: 503, statusText: 'Unavailable' });
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.error()).toBeDefined();
    expect(resource.hasValue()).toBe(false);
  });

  it('previews a multipart file and converts row and category names from the wire', async () => {
    const file = fileOf('questions.json');
    const pending = firstValueFrom(service.previewFile('course-1', file));
    const request = controller.expectOne(req => req.url.endsWith('/imports/preview'));
    expect(request.request.method).toBe('POST');
    expect(request.request.params.get('cohortId')).toBe('course-1');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(((request.request.body as FormData).get('file') as File).name).toBe(file.name);
    request.flush({
      processed_count: 1,
      valid_count: 1,
      duplicate_count: 0,
      invalid_count: 0,
      rows: [
        {
          row_number: 2,
          question_name: null,
          status: 'VALID',
          type: 'TRUE_FALSE',
          statement: 'Q',
          payload: {},
          criterion: {},
          categories: [
            { category: 'C', subcategory: null, category_status: 'NEW', subcategory_status: null },
          ],
          errors: [],
          warnings: [
            {
              row_number: 2,
              field: 'category',
              code: 'VALIDATION_INVALID_VALUE',
              params: { rule: 'item.category.limit_reached' },
            },
          ],
        },
      ],
    });
    const preview = await pending;
    expect(preview.validCount).toBe(1);
    expect(preview.rows[0].rowNumber).toBe(2);
    expect(preview.rows[0].categories[0].categoryStatus).toBe('NEW');
    expect(preview.rows[0].warnings[0].rule).toBe('item.category.limit_reached');
  });

  it.each([{ rows: [2, 5, 8] }, { rows: [] }])(
    'sends explicit selected rows: $rows',
    async ({ rows }) => {
      const pending = firstValueFrom(service.importFile('course-1', fileOf('questions.csv'), rows));
      const request = controller.expectOne(req => req.url.endsWith('/imports'));
      expect(request.request.params.get('rows')).toBe(rows.join(','));
      request.flush({});
      await pending;
    },
  );

  it('posts the file as multipart with the course as the cohortId query parameter', async () => {
    const file = fileOf('preguntas.csv');
    const pending = firstValueFrom(service.importFile('course-1', file));

    const request = controller.expectOne(
      req => req.url === '/api/theoretical-challenge/items/imports',
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.params.get('cohortId')).toBe('course-1');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    const body = request.request.body as FormData;
    expect(body).toBeInstanceOf(FormData);
    expect((body.get(QUESTION_IMPORT_FILE_FIELD) as File).name).toBe('preguntas.csv');

    request.flush({
      processed_count: 3,
      added_count: 1,
      duplicate_count: 1,
      rejected_count: 1,
      added: [{ row_number: 2, item_id: 51 }],
      duplicates: [{ row_number: 3, item_id: 40 }],
      errors: [
        {
          row_number: 4,
          field: 'correct_option',
          code: 'VALIDATION_REQUIRED',
          params: { rule: 'item.criterion.multiple_choice.correct_index_required' },
          question_name: null,
        },
        {
          row_number: 5,
          field: 'criterion.correct_index',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'item_import.moodle.multiple_correct' },
          question_name: 'Pila LIFO',
        },
      ],
    });

    expect(await pending).toEqual({
      processedCount: 3,
      addedCount: 1,
      duplicateCount: 1,
      rejectedCount: 1,
      added: [{ rowNumber: 2, itemId: 51 }],
      duplicates: [{ rowNumber: 3, itemId: 40 }],
      errors: [
        {
          rowNumber: 4,
          field: 'correct_option',
          code: 'VALIDATION_REQUIRED',
          rule: 'item.criterion.multiple_choice.correct_index_required',
        },
        {
          rowNumber: 5,
          field: 'criterion.correct_index',
          code: 'VALIDATION_INVALID_VALUE',
          rule: 'item_import.moodle.multiple_correct',
          questionName: 'Pila LIFO',
        },
      ],
    });
  });
});

describe('HU108 - rows typed to mark them at once', () => {
  it('reads single rows and ranges separated by commas', () => {
    expect(parseRowRanges('12-16')).toEqual([12, 13, 14, 15, 16]);
    expect(parseRowRanges(' 2, 5 ,8 - 10, 5')).toEqual([2, 5, 8, 9, 10]);
  });

  it.each(['', 'a', '5-2', '1-', '3,,x', '1-5000', '0-3', '9007199254740992', '9'.repeat(400)])(
    'rejects %j',
    text => {
      expect(parseRowRanges(text)).toBeUndefined();
    },
  );
});

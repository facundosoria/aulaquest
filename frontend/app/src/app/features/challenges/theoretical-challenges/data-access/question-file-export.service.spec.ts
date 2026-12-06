import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ApiError } from '../../../../core/models/problem-details.model';

import { QUESTION_EXPORT_FORMATS, QuestionFileExportService } from './question-file-export.service';

describe('QuestionFileExportService', () => {
  let controller: HttpTestingController;
  let service: QuestionFileExportService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
      ],
    });
    controller = TestBed.inject(HttpTestingController);
    service = TestBed.inject(QuestionFileExportService);
  });

  afterEach(() => controller.verify());

  it.each(QUESTION_EXPORT_FORMATS)(
    'downloads %s for the current course without duplicate toasts',
    async format => {
      const blob = new Blob(['bank']);
      const pending = firstValueFrom(service.exportFile('course-1', format));
      const request = controller.expectOne(
        req => req.url === '/api/theoretical-challenge/items/export',
      );

      expect(request.request.method).toBe('GET');
      expect(request.request.responseType).toBe('blob');
      expect(request.request.params.get('cohortId')).toBe('course-1');
      expect(request.request.params.get('format')).toBe(format);
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush(blob);

      expect(await pending).toBe(blob);
    },
  );

  it('sends the type and the category id chosen when they are set (H-46)', async () => {
    const pending = firstValueFrom(
      service.exportFile('course-1', 'json', { type: 'TRUE_FALSE', categoryId: 7 }),
    );
    const request = controller.expectOne(
      req => req.url === '/api/theoretical-challenge/items/export',
    );

    expect(request.request.params.get('type')).toBe('TRUE_FALSE');
    expect(request.request.params.get('categoryId')).toBe('7');
    expect(request.request.params.has('category')).toBe(false);
    expect(request.request.params.get('format')).toBe('json');
    request.flush(new Blob(['bank']));
    await pending;
  });

  it('leaves out the filters that are not set', async () => {
    const pending = firstValueFrom(service.exportFile('course-1', 'json', {}));
    const request = controller.expectOne(
      req => req.url === '/api/theoretical-challenge/items/export',
    );

    expect(request.request.params.has('type')).toBe(false);
    expect(request.request.params.has('categoryId')).toBe(false);
    request.flush(new Blob(['bank']));
    await pending;
  });

  it.each<{
    status: number;
    code: string;
    params: Record<string, string | number>;
    key: string;
  }>([
    {
      status: 400,
      code: 'THEORY_ITEM_EXPORT_TOO_MANY_ITEMS',
      params: { max: 37 },
      key: 'errors.byCode.THEORY_ITEM_EXPORT_TOO_MANY_ITEMS',
    },
    { status: 400, code: 'VALIDATION_INVALID_VALUE', params: {}, key: 'errors.byStatus.400' },
    { status: 403, code: 'FORBIDDEN', params: {}, key: 'errors.byType.access-denied' },
    {
      status: 422,
      code: 'THEORY_ITEM_EXPORT_NOT_REPRESENTABLE',
      params: { itemId: 17, format: 'csv', alternative: 'json' },
      key: 'errors.byCode.THEORY_ITEM_EXPORT_NOT_REPRESENTABLE',
    },
    { status: 500, code: 'INTERNAL_ERROR', params: {}, key: 'errors.byStatus.5xx' },
  ])(
    'decodes $status/$code blob errors through the central dictionary',
    async ({ status, code, params, key }) => {
      const pending = firstValueFrom(service.exportFile('course-1', 'csv')).catch(
        (error: unknown) => error,
      );
      const request = controller.expectOne(
        req => req.url === '/api/theoretical-challenge/items/export',
      );
      request.flush(
        new Blob(
          [
            JSON.stringify({
              type: 'about:blank',
              status,
              code,
              params,
              title: 'Private export title',
              detail: 'Private export detail',
              request_id: 'request-export',
            }),
          ],
          { type: 'application/problem+json' },
        ),
        { status, statusText: 'Export failed' },
      );

      const error = await pending;
      expect(error).toBeInstanceOf(ApiError);
      const failure = error as ApiError;
      expect(failure.code).toBe(code);
      expect(failure.params).toEqual(params);
      expect(failure.problem.requestId).toBe('request-export');
      expect(failure.message).toBe(TestBed.inject(I18nPort).t(key, params));
      expect(failure.message).not.toContain('Private export');
      expect(failure.message).not.toContain('{{');
    },
  );
});

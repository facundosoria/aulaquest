import {
  HttpContext,
  HttpResourceRequest,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom, of } from 'rxjs';
import { afterEach, describe, expect, it, vi, beforeEach } from 'vitest';

import { HttpGenericService, SKIP_ERROR_TOAST } from '../../../../core/http';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';

import { EditImpactPreview, isTheoryItemType, TheoryItemRequest } from './theory-bank.models';
import {
  ITEMS_PATH,
  THEORETICAL_CHALLENGE_API_PATH,
  TheoryBankService,
  bankPageRequest,
} from './theory-bank.service';

describe('TheoryBankService', () => {
  const resourceCallbacks: (() => HttpResourceRequest)[] = [];

  const httpStub = {
    resource: (urlOrRequestFn: () => HttpResourceRequest): object => {
      resourceCallbacks.push(urlOrRequestFn);
      return {};
    },
    get: vi.fn().mockReturnValue(of({ itemId: 1 })),
    post: vi.fn().mockReturnValue(of({ itemId: 1 })),
    put: vi.fn().mockReturnValue(of({ itemId: 1 })),
    delete: vi.fn().mockReturnValue(of(undefined)),
  };

  beforeEach(() => {
    resourceCallbacks.length = 0;
    vi.clearAllMocks();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpStub }],
    });
  });

  it('routes through the gateway prefix of the service, not an /api/v1 alias', () => {
    expect(THEORETICAL_CHALLENGE_API_PATH).toBe('/theoretical-challenge');
    expect(ITEMS_PATH).toBe('/theoretical-challenge/items');
  });

  it('asks the backend for one page, and only sends the type when there is a filter', () => {
    expect(bankPageRequest({ page: 0, size: 10 })).toMatchObject({
      url: '/theoretical-challenge/items',
      params: { page: 0, size: 10 },
    });
    expect(bankPageRequest({ type: 'NUMERIC', page: 2, size: 50 })).toMatchObject({
      url: '/theoretical-challenge/items',
      params: { page: 2, size: 50, type: 'NUMERIC' },
    });
  });

  it('asks for nothing until the bank page says how many questions fit', () => {
    const service = TestBed.inject(TheoryBankService);
    const listing = resourceCallbacks[0];

    expect(listing()).toBeUndefined();
    service.setPageSize(6);

    expect(service.pageSizeMeasured()).toBe(true);
    expect(listing().params).toEqual({ page: 0, size: 6 });
  });

  it('lists the first page of every type until a filter or another page is chosen', () => {
    const service = TestBed.inject(TheoryBankService);
    service.setPageSize(8);
    const listing = resourceCallbacks[0];

    expect(service.selectedType()).toBeUndefined();
    expect(service.currentPage()).toBe(0);
    // The bank page measured eight rows.
    expect(listing().params).toEqual({ page: 0, size: 8 });

    service.goToPage(2);
    expect(service.currentPage()).toBe(2);
    expect(listing().params).toEqual({ page: 2, size: 8 });
  });

  it('goes back to the first page when the type filter changes', () => {
    const service = TestBed.inject(TheoryBankService);
    service.setPageSize(8);
    const listing = resourceCallbacks[0];
    service.goToPage(3);

    service.filterByType('TRUE_FALSE');
    expect(service.selectedType()).toBe('TRUE_FALSE');
    expect(listing().params).toEqual({ page: 0, size: 8, type: 'TRUE_FALSE' });

    service.goToPage(1);
    service.filterByType(undefined);
    expect(listing().params).toEqual({ page: 0, size: 8 });
  });

  it('sends the search trimmed and cut to what the backend accepts, and the order as field,dir', () => {
    expect(
      bankPageRequest({
        page: 0,
        size: 10,
        q: '  encapsulamiento  ',
        sort: { field: 'statement', direction: 'asc' },
      }).params,
    ).toEqual({ page: 0, size: 10, q: 'encapsulamiento', sort: 'statement,asc' });

    const longSearch = `${'a'.repeat(100)}bbb`;
    expect(bankPageRequest({ page: 0, size: 10, q: longSearch }).params).toEqual({
      page: 0,
      size: 10,
      q: 'a'.repeat(100),
    });
  });

  it('leaves a blank search out of the request', () => {
    expect(bankPageRequest({ page: 0, size: 10, q: '   ' }).params).toEqual({ page: 0, size: 10 });
  });

  it('searches and orders from the first page, keeping the type filter', () => {
    const service = TestBed.inject(TheoryBankService);
    service.setPageSize(8);
    service.setPageSize(8);
    service.setPageSize(8);
    const listing = resourceCallbacks[0];
    service.filterByType('ORDERING');
    service.goToPage(2);

    service.searchStatements('  pila ');
    expect(service.search()).toBe('pila');
    expect(listing().params).toEqual({ page: 0, size: 8, type: 'ORDERING', q: 'pila' });

    service.goToPage(1);
    service.sortBy({ field: 'updated_at', direction: 'desc' });
    expect(service.sort()).toEqual({ field: 'updated_at', direction: 'desc' });
    expect(listing().params).toEqual({
      page: 0,
      size: 8,
      type: 'ORDERING',
      q: 'pila',
      sort: 'updated_at,desc',
    });

    service.sortBy(undefined);
    service.searchStatements('');
    expect(listing().params).toEqual({ page: 0, size: 8, type: 'ORDERING' });
  });

  it('asks for as many questions as fit, keeping in sight the first one listed', () => {
    const service = TestBed.inject(TheoryBankService);
    const listing = resourceCallbacks[0];
    service.goToPage(2);

    service.setPageSize(5);

    // Page 3 of 10 (the shared list size) starts at the 21st question, which is on page 5 of 5.
    expect(service.currentPage()).toBe(4);
    expect(listing().params).toEqual({ page: 4, size: 5 });

    service.setPageSize(500);
    expect(service.pageSize()).toBe(50);
    service.setPageSize(0);
    expect(service.pageSize()).toBe(1);
  });

  it('loads every page of one source course for the clone selector', async () => {
    httpStub.get
      .mockReturnValueOnce(
        of({ content: [{ itemId: 1 }], page: 0, size: 50, totalElements: 2, totalPages: 2 }),
      )
      .mockReturnValueOnce(
        of({ content: [{ itemId: 2 }], page: 1, size: 50, totalElements: 2, totalPages: 2 }),
      );
    const service = TestBed.inject(TheoryBankService);

    const questions = await firstValueFrom(service.fetchAll({ cohortId: 'source-course' }));

    expect(questions.map(question => question.itemId)).toEqual([1, 2]);
    const requests = httpStub.get.mock.calls as unknown as [
      string,
      { params: Record<string, string | number>; context: HttpContext },
    ][];
    expect(requests.map(([, options]) => options.params)).toEqual([
      { page: 0, size: 50, cohortId: 'source-course' },
      { page: 1, size: 50, cohortId: 'source-course' },
    ]);
    expect(requests.every(([, options]) => options.context.get(SKIP_ERROR_TOAST))).toBe(true);
  });

  it('ignores a negative page', () => {
    const service = TestBed.inject(TheoryBankService);
    service.goToPage(1);

    service.goToPage(-1);

    expect(service.currentPage()).toBe(1);
  });

  it('recognizes only the question types the service defines', () => {
    expect(isTheoryItemType('MULTIPLE_CHOICE')).toBe(true);
    expect(isTheoryItemType('RANDOM_MATCHING')).toBe(true);
    expect(isTheoryItemType('ALL')).toBe(false);
    expect(isTheoryItemType('multiple_choice')).toBe(false);
  });

  it('performs CRUD mutations through HttpGenericService', () => {
    const service = TestBed.inject(TheoryBankService);
    const request: TheoryItemRequest = {
      statement: 'Test statement',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['A', 'B'] },
      criterion: { correctIndex: 0 },
    };

    service.getItem(42).subscribe();
    expect(httpStub.get).toHaveBeenCalledWith('/theoretical-challenge/items/42', expect.anything());
    const getOptions = httpStub.get.mock.calls[0][1] as { context: HttpContext };
    expect(getOptions.context.get(SKIP_ERROR_TOAST)).toBe(true);

    service.createItem(request, 'course-1').subscribe();
    expect(httpStub.post).toHaveBeenCalledWith(
      '/theoretical-challenge/items',
      request,
      expect.anything(),
    );
    const createOptions = httpStub.post.mock.calls[0][2] as {
      context: HttpContext;
      params: Record<string, string>;
    };
    expect(createOptions.params).toEqual({ cohortId: 'course-1' });
    expect(createOptions.context.get(SKIP_ERROR_TOAST)).toBe(true);

    service.updateItem(42, request).subscribe();
    expect(httpStub.put).toHaveBeenCalledWith(
      '/theoretical-challenge/items/42',
      request,
      expect.anything(),
    );
    // HU51: the page explains the failure, so the global toast must not repeat it.
    const putOptions = httpStub.put.mock.calls.at(-1)?.[2] as { context: HttpContext };
    expect(putOptions.context.get(SKIP_ERROR_TOAST)).toBe(true);

    service.previewImpact(42, request).subscribe();
    expect(httpStub.post).toHaveBeenCalledWith(
      '/theoretical-challenge/items/42/impact',
      request,
      expect.anything(),
    );
    // Each request carries its own context: a 503 retry mark on one must not reach the next.
    const previewOptions = httpStub.post.mock.calls.at(-1)?.[2] as { context: HttpContext };
    expect(previewOptions.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(previewOptions.context).not.toBe(putOptions.context);

    service.deleteItem(42).subscribe();
    // The editor and the bank say a failed discard themselves: no toast.
    const [url, options] = httpStub.delete.mock.calls.at(-1) as [string, { context: HttpContext }];
    expect(url).toBe('/theoretical-challenge/items/42');
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reloads the list after a delete, unless a bulk action asks to do it once at the end', () => {
    const service = TestBed.inject(TheoryBankService);
    const reload = vi.spyOn(service, 'reload');

    service.deleteItem(42).subscribe();
    expect(reload).toHaveBeenCalledTimes(1);

    service.deleteItem(43, false).subscribe();
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('resets filters and page to default values', () => {
    const service = TestBed.inject(TheoryBankService);
    service.filterByType('TRUE_FALSE');
    service.goToPage(3);
    service.searchStatements('algoritmo');
    service.sortBy({ field: 'statement', direction: 'asc' });

    service.resetFilters();

    expect(service.selectedType()).toBeUndefined();
    expect(service.currentPage()).toBe(0);
    expect(service.search()).toBe('');
    expect(service.sort()).toBeUndefined();
  });
});

describe('TheoryBankService saved AI correction (HTTP wire contract)', () => {
  let controller: HttpTestingController;
  let service: TheoryBankService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    controller = TestBed.inject(HttpTestingController);
    service = TestBed.inject(TheoryBankService);
  });

  afterEach(() => controller.verify());

  for (const savedAiCorrection of [true, false]) {
    it(`reads and saves ai_correction=${savedAiCorrection} independently of the rubric`, async () => {
      const wireItem = {
        item_id: 42,
        version_number: 2,
        total_versions: 2,
        type: 'OPEN_ANSWER',
        statement: 'Explain inheritance',
        author_id: 'prof-1',
        created_at: '2026-09-01T10:00:00Z',
        payload: {},
        criterion: {
          criteria: [{ key: 'concept', name: 'Concept', description: 'Explains it', weight: 100 }],
        },
        ai_correction: savedAiCorrection,
      };
      const loaded = firstValueFrom(service.getItem(42));
      controller.expectOne('/api/theoretical-challenge/items/42').flush(wireItem);
      const item = await loaded;
      expect(item.aiCorrection).toBe(savedAiCorrection);

      service
        .updateItem(42, {
          statement: item.statement,
          type: item.type,
          payload: item.payload,
          criterion: item.criterion,
          aiCorrection: item.aiCorrection,
        })
        .subscribe();
      const updated = controller.expectOne('/api/theoretical-challenge/items/42');
      expect(updated.request.method).toBe('PUT');
      const body = updated.request.body as {
        ai_correction: boolean;
        criterion: typeof wireItem.criterion;
      };
      expect(body.ai_correction).toBe(savedAiCorrection);
      expect(body.criterion).toEqual(wireItem.criterion);
      updated.flush(wireItem);
    });
  }
});

describe('TheoryBankService.previewEditsImpact (HttpTestingController)', () => {
  let controller: HttpTestingController;
  let service: TheoryBankService;

  const request: TheoryItemRequest = {
    statement: 'S',
    type: 'TRUE_FALSE',
    payload: {},
    criterion: { correctValue: true },
  };
  const preview: EditImpactPreview = {
    increased: 1,
    decreased: 0,
    unchanged: 2,
    passedToFailed: null,
    failedToPassed: null,
    incompatibleCount: 0,
    manualTotalCount: 0,
    students: [{ deliveryId: 'delivery-1', previousGrade: 40, newGrade: 65, status: 'INCREASED' }],
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    controller = TestBed.inject(HttpTestingController);
    service = TestBed.inject(TheoryBankService);
  });

  afterEach(() => controller.verify());

  it('posts every edit of the save together to impact-preview and reads the deliveries they would change', () => {
    let result: EditImpactPreview | undefined;
    service
      .previewEditsImpact({
        questionEdits: [
          { itemId: 42, question: request },
          { itemId: 43, question: request },
        ],
      })
      .subscribe(value => (result = value));

    const pending = controller.expectOne('/api/theoretical-challenge/items/impact-preview');
    expect(pending.request.method).toBe('POST');
    expect(pending.request.body).toEqual({
      questionEdits: [
        { itemId: 42, question: request },
        { itemId: 43, question: request },
      ],
    });
    // The page explains a failure itself, so the global toast stays quiet.
    expect(pending.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    pending.flush(preview);

    expect(result).toEqual(preview);
  });

  it('sends the passing grade only when the screen knows it', () => {
    service
      .previewEditsImpact({ questionEdits: [{ itemId: 42, question: request }], passThreshold: 60 })
      .subscribe();

    const pending = controller.expectOne('/api/theoretical-challenge/items/impact-preview');
    expect(pending.request.body).toEqual({
      questionEdits: [{ itemId: 42, question: request }],
      passThreshold: 60,
    });
    pending.flush(preview);
  });
});

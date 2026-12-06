import { HttpContext, HttpParams } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import {
  SavedLibraryService,
  savedCriteriaPath,
  savedRubricsPath,
  searchParams,
} from './saved-library.service';

describe('SavedLibraryService (D24 T-R4)', () => {
  const setup = (): {
    service: SavedLibraryService;
    http: Record<'get' | 'post' | 'put' | 'delete', ReturnType<typeof vi.fn>>;
  } => {
    const http = {
      get: vi.fn().mockReturnValue(of({})),
      post: vi.fn().mockReturnValue(of({})),
      put: vi.fn().mockReturnValue(of({})),
      delete: vi.fn().mockReturnValue(of(undefined)),
    };
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { ...http, resource: vi.fn() } }],
    });
    return { service: TestBed.inject(SavedLibraryService), http };
  };

  const optionsOf = (call: unknown[]): { context: HttpContext; params?: HttpParams } =>
    call.at(-1) as { context: HttpContext; params?: HttpParams };

  it('builds the paths of the course library, with the course encoded', () => {
    expect(savedCriteriaPath('c-1')).toBe('/theoretical-challenge/courses/c-1/saved-criteria');
    expect(savedRubricsPath('a/b')).toBe('/theoretical-challenge/courses/a%2Fb/saved-rubrics');
  });

  describe('searchParams', () => {
    it('sends q trimmed, the page and the size', () => {
      const params = searchParams({ q: '  pila ', page: 2, size: 10 });

      expect(params.get('q')).toBe('pila');
      expect(params.get('page')).toBe('2');
      expect(params.get('size')).toBe('10');
    });

    it('leaves out an empty q and keeps the size between 1 and 50', () => {
      expect(searchParams({ q: '   ', page: 0, size: 80 }).has('q')).toBe(false);
      expect(searchParams({ q: '', page: 0, size: 80 }).get('size')).toBe('50');
      expect(searchParams({ q: '', page: -1, size: 0 }).get('size')).toBe('1');
      expect(searchParams({ q: '', page: -1, size: 0 }).get('page')).toBe('0');
    });
  });

  it('searches criteria and rubrics with the query, without the global toast', () => {
    const { service, http } = setup();

    service.searchCriteria('c-1', { q: 'pila', page: 1, size: 10 }).subscribe();
    service.searchRubrics('c-1', { q: '', page: 0, size: 10 }).subscribe();

    const [criteriaCall, rubricsCall] = http.get.mock.calls;
    expect(criteriaCall[0]).toBe('/theoretical-challenge/courses/c-1/saved-criteria');
    expect(optionsOf(criteriaCall).params?.get('q')).toBe('pila');
    expect(optionsOf(criteriaCall).context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(rubricsCall[0]).toBe('/theoretical-challenge/courses/c-1/saved-rubrics');
    expect(optionsOf(rubricsCall).params?.has('q')).toBe(false);
  });

  it('reads, saves, edits and removes a criterion on its own path', () => {
    const { service, http } = setup();
    const body = { key: 'concepto', name: 'Concepto', description: 'Lo define' };

    service.getCriterion('c-1', 'id-1').subscribe();
    service.createCriterion('c-1', body).subscribe();
    service.updateCriterion('c-1', 'id-1', body).subscribe();
    service.deleteCriterion('c-1', 'id-1').subscribe();

    const one = '/theoretical-challenge/courses/c-1/saved-criteria/id-1';
    expect(http.get.mock.calls[0][0]).toBe(one);
    expect(http.post).toHaveBeenCalledWith(
      '/theoretical-challenge/courses/c-1/saved-criteria',
      body,
      expect.anything(),
    );
    expect(http.put).toHaveBeenCalledWith(one, body, expect.anything());
    expect(http.delete.mock.calls[0][0]).toBe(one);
    for (const call of [
      ...http.post.mock.calls,
      ...http.put.mock.calls,
      ...http.delete.mock.calls,
    ]) {
      expect(optionsOf(call).context.get(SKIP_ERROR_TOAST)).toBe(true);
    }
  });

  it('reads, saves, edits and removes a rubric on its own path', () => {
    const { service, http } = setup();
    const body = {
      name: 'Pilas',
      criteria: [
        {
          savedCriterionId: 'sc-1',
          savedCriterionVersion: 2,
          key: 'concepto',
          name: 'Concepto',
          description: 'Lo define',
          weight: 100,
        },
      ],
    };

    service.getRubric('c-1', 'r-1').subscribe();
    service.createRubric('c-1', body).subscribe();
    service.updateRubric('c-1', 'r-1', body).subscribe();
    service.deleteRubric('c-1', 'r-1').subscribe();

    const one = '/theoretical-challenge/courses/c-1/saved-rubrics/r-1';
    expect(http.get.mock.calls[0][0]).toBe(one);
    expect(http.post).toHaveBeenCalledWith(
      '/theoretical-challenge/courses/c-1/saved-rubrics',
      body,
      expect.anything(),
    );
    expect(http.put).toHaveBeenCalledWith(one, body, expect.anything());
    expect(http.delete.mock.calls[0][0]).toBe(one);
  });
});

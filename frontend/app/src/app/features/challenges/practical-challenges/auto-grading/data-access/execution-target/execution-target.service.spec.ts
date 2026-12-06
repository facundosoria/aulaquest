import { HttpContext } from '@angular/common/http';
import { Injector } from '@angular/core';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { of } from 'rxjs';

import { HttpGenericService } from '../../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';

import { SANDBOX_API_PATH } from '../auto-grading.models';

import { TestsScope } from './execution-target.models';
import { ExecutionTargetService } from './execution-target.service';

const SCOPE: TestsScope = { testsRepo: 'org/repo', testsPath: 'tests' };

describe('ExecutionTargetService', () => {
  const http = { put: vi.fn(), get: vi.fn() };
  let service: ExecutionTargetService;

  beforeEach(() => {
    http.put.mockReset().mockReturnValue(of({}));
    http.get.mockReset().mockReturnValue(of({}));
    service = Injector.create({
      providers: [ExecutionTargetService, { provide: HttpGenericService, useValue: http }],
    }).get(ExecutionTargetService);
  });

  const contextOf = (options: unknown): HttpContext | undefined =>
    (options as { context?: HttpContext } | undefined)?.context;

  it('getAsksForTheAssignmentOfTheScopeWithTheQueryKeysOfTheSandbox', () => {
    service.get(SCOPE).subscribe();

    const [url, options] = http.get.mock.calls[0] as [string, unknown];
    expect(url).toBe(`${SANDBOX_API_PATH}/grading/targets/assignment`);
    expect((options as { params: unknown }).params).toEqual({
      tests_repo: 'org/repo',
      tests_path: 'tests',
    });
    expect(contextOf(options)?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('assignPutsTheScopeAndTheTargetId', () => {
    service.assign(SCOPE, 7).subscribe();

    const [url, body, options] = http.put.mock.calls[0] as [string, unknown, unknown];
    expect(url).toBe(`${SANDBOX_API_PATH}/grading/targets/assignment`);
    expect(body).toEqual({ testsRepo: 'org/repo', testsPath: 'tests', targetId: 7 });
    expect(contextOf(options)?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('assignClearsTheAssignmentWithANullTarget', () => {
    service.assign(SCOPE, null).subscribe();

    expect(http.put.mock.calls[0][1]).toEqual({
      testsRepo: 'org/repo',
      testsPath: 'tests',
      targetId: null,
    });
  });
});

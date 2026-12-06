import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { expect } from 'vitest';

import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import {
  SKIP_ERROR_TOAST,
  authInterceptor,
} from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { AuthService } from '../../../../../core/auth/auth.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { ToastService } from '../../../../../core/services/toast.service';
import { Router } from '@angular/router';
import { BaseGuideVersion } from './evaluator-base-guide.models';
import { EvaluatorBaseGuideService } from './evaluator-base-guide.service';

const WIRE_VERSION = {
  version: 3,
  text: 'Regla uno',
  source: 'REVERT',
  reason: 'Volvemos atrás',
  author_id: 'u-1',
  created_at: '2026-11-19T10:00:00Z',
  reverted_from: 1,
};

describe('EvaluatorBaseGuideService', () => {
  let service: EvaluatorBaseGuideService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        EvaluatorBaseGuideService,
        provideFakeI18n(),
        { provide: AuthService, useValue: { clearLocalSession: (): undefined => undefined } },
        {
          provide: Router,
          useValue: {
            url: '/admin',
            navigate: (): undefined => undefined,
            navigateByUrl: (): undefined => undefined,
          },
        },
        { provide: TokenStoreService, useValue: { patchClaims: (): undefined => undefined } },
        { provide: ToastService, useValue: { error: (): undefined => undefined } },
      ],
    });
    service = TestBed.inject(EvaluatorBaseGuideService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('currentResource_readsTheVersionInForceQuietly', async () => {
    const ref = TestBed.runInInjectionContext(() => service.currentResource());
    TestBed.tick();
    const req = http.expectOne('/api/llm/evaluator-base-guide');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(WIRE_VERSION);
    await TestBed.inject(ApplicationRef).whenStable();
    expect(ref.value()).toEqual<BaseGuideVersion>({
      version: 3,
      text: 'Regla uno',
      source: 'REVERT',
      reason: 'Volvemos atrás',
      authorId: 'u-1',
      createdAt: '2026-11-19T10:00:00Z',
      revertedFrom: 1,
    });
  });

  it('historyResource_readsTheHistoryNewestFirstAsTheServerSendsIt', async () => {
    const ref = TestBed.runInInjectionContext(() => service.historyResource());
    TestBed.tick();
    const req = http.expectOne('/api/llm/evaluator-base-guide/history');
    req.flush({
      versions: [
        {
          version: 2,
          source: 'ORGANIZATION',
          reason: 'x',
          author_id: null,
          created_at: '2026-11-19T10:00:00Z',
          reverted_from: null,
          floor_changed: true,
          current: true,
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(ref.value()?.versions[0].floorChanged).toBe(true);
    expect(ref.value()?.versions[0].current).toBe(true);
  });

  it('diffResource_asksForTheTwoVersionsAndWaitsWhileThereIsNoRange', async () => {
    let range: { from: number; to: number } | null = null;
    const ref = TestBed.runInInjectionContext(() => service.diffResource(() => range));
    TestBed.tick();
    http.expectNone(request => request.url.includes('/diff'));
    expect(ref.value()).toBeUndefined();

    range = { from: 1, to: 2 };
    const again = TestBed.runInInjectionContext(() => service.diffResource(() => range));
    TestBed.tick();
    const req = http.expectOne(request => request.url === '/api/llm/evaluator-base-guide/diff');
    expect(req.request.params.get('from')).toBe('1');
    expect(req.request.params.get('to')).toBe('2');
    req.flush({
      from: 1,
      to: 2,
      floor_changed: false,
      lines: [{ type: 'ADDED', text: 'nuevo' }],
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(again.value()).toEqual({
      from: 1,
      to: 2,
      floorChanged: false,
      lines: [{ type: 'ADDED', text: 'nuevo' }],
    });
    void ref;
  });

  it('save_postsSnakeCaseBodyWithTheBaseVersionAndTheConfirmation', () => {
    let saved: BaseGuideVersion | undefined;
    service
      .save({ text: 'T', reason: 'R', baseVersion: 2, confirmFloorChange: true })
      .subscribe(value => (saved = value));
    const req = http.expectOne('/api/llm/evaluator-base-guide/versions');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      text: 'T',
      reason: 'R',
      base_version: 2,
      confirm_floor_change: true,
    });
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(WIRE_VERSION, { status: 201, statusText: 'Created' });
    expect(saved?.version).toBe(3);
  });

  it('save_leavesTheConfirmationOutWhenItWasNotGiven', () => {
    service.save({ text: 'T', reason: 'R', baseVersion: 2 }).subscribe();
    const req = http.expectOne('/api/llm/evaluator-base-guide/versions');
    expect(req.request.body).toEqual({ text: 'T', reason: 'R', base_version: 2 });
    req.flush(WIRE_VERSION, { status: 201, statusText: 'Created' });
  });

  it('revert_postsTheChosenVersionTheReasonAndTheBaseVersion', () => {
    service.revert({ version: 1, reason: 'R', baseVersion: 4 }).subscribe();
    const req = http.expectOne('/api/llm/evaluator-base-guide/revert');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ version: 1, reason: 'R', base_version: 4 });
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(WIRE_VERSION, { status: 201, statusText: 'Created' });
  });
});

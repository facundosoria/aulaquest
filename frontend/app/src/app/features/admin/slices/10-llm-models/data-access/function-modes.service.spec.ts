import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import {
  authInterceptor,
  SKIP_ERROR_TOAST,
} from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';

import { FunctionModesService } from './function-modes.service';
import { gatedFunctionOf, modesFor } from './function-modes.models';

describe('FunctionModesService', () => {
  let service: FunctionModesService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        provideFakeI18n(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: Router, useValue: { url: '/admin', navigate: vi.fn(), navigateByUrl: vi.fn() } },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
        { provide: ToastService, useValue: { error: vi.fn() } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  beforeEach(() => {
    service = TestBed.inject(FunctionModesService);
  });

  it('resource_readsTheModesQuietly', async () => {
    const modes = TestBed.runInInjectionContext(() => service.resource(() => true));
    TestBed.tick();
    const request = http.expectOne('/api/llm/admin/function-modes');
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush([{ function: 'tutor', mode: 'OFF', updated_at: null, updated_by: null }]);
    await TestBed.inject(ApplicationRef).whenStable();
    expect(modes.value()).toEqual([
      { function: 'tutor', mode: 'OFF', updatedAt: null, updatedBy: null },
    ]);
  });

  it('setMode_putsTheModeOnTheFunction', () => {
    let saved: unknown;
    service.setMode('code_agent', 'TEACHER_KEY_ONLY').subscribe(value => (saved = value));
    const request = http.expectOne('/api/llm/admin/function-modes/code_agent');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ mode: 'TEACHER_KEY_ONLY' });
    request.flush({
      function: 'code_agent',
      mode: 'TEACHER_KEY_ONLY',
      updated_at: '2026-11-13T10:00:00Z',
      updated_by: 'u1',
    });
    expect(saved).toEqual({
      function: 'code_agent',
      mode: 'TEACHER_KEY_ONLY',
      updatedAt: '2026-11-13T10:00:00Z',
      updatedBy: 'u1',
    });
  });

  it('theModeratorDoesNotOfferTeacherKeyOnly', () => {
    expect(modesFor('moderator')).toEqual(['ORGANIZATION', 'OFF']);
    expect(modesFor('tutor')).toContain('TEACHER_KEY_ONLY');
    expect(gatedFunctionOf('CODE_AGENT')).toBe('code_agent');
    expect(gatedFunctionOf('EMBEDDING')).toBeNull();
  });
});

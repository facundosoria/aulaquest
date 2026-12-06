import {
  HttpErrorResponse,
  HttpHeaders,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../core/models/problem-details.model';
import {
  authInterceptor,
  SKIP_ERROR_TOAST,
} from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';

import { GLOBAL_SCOPE, MINE_SCOPE, LlmScope, ProviderCard } from './llm-provider.models';
import { LlmProvidersService } from './llm-providers.service';

const COURSE: LlmScope = { kind: 'course', courseId: 'c 1' };

const CARD_WIRE = {
  id: 'p1',
  provider_key: 'openai-compatible',
  display_name: 'Groq',
  configuration: { baseUrl: 'https://api.groq.com/openai/v1' },
  mask: 'gsk_••••a91F',
  state: 'ACTIVE',
  created_at: '2026-08-11T12:00:00Z',
  rotated_at: null,
  models: [{ id: 'd1', model_id: 'llama-3.3-70b-versatile', kind: 'chat' }],
  usage: [
    {
      function: 'TUTOR',
      role: 'principal',
      deployment_id: 'd1',
      model_id: 'llama',
      course_cohort_id: null,
    },
  ],
};

describe('LlmProvidersService', () => {
  let service: LlmProvidersService;
  let http: HttpTestingController;
  let toast: { error: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    toast = { error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        LlmProvidersService,
        provideFakeI18n(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        {
          provide: Router,
          useValue: {
            url: '/admin/llm/providers',
            navigate: vi.fn().mockResolvedValue(true),
            navigateByUrl: vi.fn().mockResolvedValue(true),
          },
        },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
        { provide: ToastService, useValue: toast },
      ],
    });
    service = TestBed.inject(LlmProvidersService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('basePath_separatesThePlatformFromEachCourse', () => {
    expect(LlmProvidersService.basePath(GLOBAL_SCOPE)).toBe('/llm/admin');
    expect(LlmProvidersService.basePath(COURSE)).toBe('/llm/courses/c%201');
    // "Mis claves": the teacher's own keys, usable in every course they teach.
    expect(LlmProvidersService.basePath(MINE_SCOPE)).toBe('/llm/me');
  });

  it('cardsResource_readsTheItemsOfTheScopeAndCamelCasesThem', async () => {
    const scope = signal<LlmScope | undefined>(GLOBAL_SCOPE);
    const cards = TestBed.runInInjectionContext(() => service.cardsResource(scope));
    TestBed.tick();

    const request = http.expectOne('/api/llm/admin/provider-credentials');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ items: [CARD_WIRE] });
    await TestBed.inject(ApplicationRef).whenStable();

    const card: ProviderCard = cards.value()[0];
    expect(card.displayName).toBe('Groq');
    expect(card.configuration['baseUrl']).toBe('https://api.groq.com/openai/v1');
    expect(card.models[0].modelId).toBe('llama-3.3-70b-versatile');
    expect(card.usage[0].courseCohortId).toBeNull();

    scope.set(COURSE);
    TestBed.tick();
    const courseRequest = http.expectOne('/api/llm/courses/c%201/provider-credentials');
    expect(courseRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    courseRequest.flush({ items: [] });
  });

  it('cardsResource_hidesRemovedProviders', async () => {
    const cards = TestBed.runInInjectionContext(() => service.cardsResource(() => GLOBAL_SCOPE));
    TestBed.tick();

    const request = http.expectOne('/api/llm/admin/provider-credentials');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ items: [CARD_WIRE, { ...CARD_WIRE, id: 'gone', state: 'DISABLED' }] });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(cards.value().map(card => card.id)).toEqual([CARD_WIRE.id]);
  });

  it('cardsResource_waitsWhileThereIsNoScopeYet', () => {
    TestBed.runInInjectionContext(() => service.cardsResource(() => undefined));
    TestBed.tick();

    http.expectNone(() => true);
  });

  it('protocolsAndStatus_followTheScope', async () => {
    const protocols = TestBed.runInInjectionContext(() =>
      service.protocolsResource(() => GLOBAL_SCOPE),
    );
    const status = TestBed.runInInjectionContext(() => service.statusResource(() => GLOBAL_SCOPE));
    const courseProtocols = TestBed.runInInjectionContext(() =>
      service.protocolsResource(() => COURSE),
    );
    const courseStatus = TestBed.runInInjectionContext(() => service.statusResource(() => COURSE));
    TestBed.tick();

    const providersRequest = http.expectOne('/api/llm/admin/providers');
    const statusRequest = http.expectOne('/api/llm/admin/secret-store/status');
    const courseProvidersRequest = http.expectOne('/api/llm/courses/c%201/providers');
    const courseStatusRequest = http.expectOne('/api/llm/courses/c%201/secret-store/status');
    expect(providersRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(statusRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(courseProvidersRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(courseStatusRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    providersRequest.flush({
      items: [
        {
          key: 'anthropic',
          display_name: 'Anthropic',
          credential_fields: [{ key: 'apiKey', secret: true }],
        },
      ],
    });
    statusRequest.flush({ store: 'VAULT', reachable: true });
    courseProvidersRequest.flush({ items: [] });
    courseStatusRequest.flush({ store: 'VAULT', reachable: false });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(protocols.value()[0].credentialFields[0].key).toBe('apiKey');
    expect(status.value()?.reachable).toBe(true);
    expect(courseProtocols.value()).toEqual([]);
    expect(courseStatus.value()?.reachable).toBe(false);
  });

  it('create_keepsTheMapKeysAndReadsTheCardBack', () => {
    let created: ProviderCard | undefined;

    service
      .create(COURSE, {
        providerKey: 'gemini',
        displayName: 'Gemini del curso',
        configuration: {},
        secrets: { apiKey: 'AIza-ejemplo' },
      })
      .subscribe(card => (created = card));

    const req = http.expectOne('/api/llm/courses/c%201/provider-credentials');
    expect(req.request.method).toBe('POST');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.request.body).toEqual({
      provider_key: 'gemini',
      display_name: 'Gemini del curso',
      configuration: {},
      secrets: { apiKey: 'AIza-ejemplo' },
    });
    req.flush(CARD_WIRE);
    expect(created?.providerKey).toBe('openai-compatible');
    expect(created?.rotatedAt).toBeNull();
  });

  it('testNew_sendsTheKeyWithoutTheName', () => {
    let latency = -1;

    service
      .testNew(GLOBAL_SCOPE, {
        providerKey: 'openai-compatible',
        configuration: { baseUrl: 'https://x/v1' },
        secrets: { apiKey: 'k' },
      })
      .subscribe(test => (latency = test.latencyMs));

    const req = http.expectOne('/api/llm/admin/provider-credentials/connection-test');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.request.body).toEqual({
      provider_key: 'openai-compatible',
      configuration: { baseUrl: 'https://x/v1' },
      secrets: { apiKey: 'k' },
    });
    req.flush({ latency_ms: 321, models: [{ model_id: 'm', display_name: 'M', kind: 'chat' }] });
    expect(latency).toBe(321);
  });

  it('connectionTests_bringRecommendedForCamelCased', () => {
    const wire = {
      latency_ms: 320,
      models: [
        {
          model_id: 'openai/gpt-oss-120b',
          display_name: 'GPT-OSS',
          kind: 'chat',
          recommended_for: ['tutor', 'generator'],
        },
        { model_id: 'z-ai/glm-4.5', display_name: 'GLM', kind: 'chat' },
      ],
    };
    const fresh: unknown[] = [];
    const stored: unknown[] = [];

    service
      .testNew(GLOBAL_SCOPE, { providerKey: 'openai-compatible', configuration: {}, secrets: {} })
      .subscribe(test => fresh.push(...test.models.map(model => model.recommendedFor)));
    http.expectOne('/api/llm/admin/provider-credentials/connection-test').flush(wire);
    service
      .testExisting(GLOBAL_SCOPE, 'p1')
      .subscribe(test => stored.push(...test.models.map(model => model.recommendedFor)));
    http.expectOne('/api/llm/admin/provider-credentials/p1/connection-test').flush(wire);

    expect(fresh).toEqual([['tutor', 'generator'], undefined]);
    expect(stored).toEqual([['tutor', 'generator'], undefined]);
  });

  it('maintenanceCallsHitTheScopedRoutes', () => {
    service.testExisting(GLOBAL_SCOPE, 'p1').subscribe();
    http
      .expectOne(
        r =>
          r.method === 'POST' && r.url === '/api/llm/admin/provider-credentials/p1/connection-test',
      )
      .flush({ latency_ms: 1, models: [] });

    service.update(GLOBAL_SCOPE, 'p1', { displayName: 'Otro' }).subscribe();
    const patch = http.expectOne(r => r.method === 'PATCH');
    expect(patch.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(patch.request.body).toEqual({ display_name: 'Otro', configuration: undefined });
    patch.flush(CARD_WIRE);

    service.rotate(COURSE, 'p1', { apiKey: 'nueva' }).subscribe();
    const put = http.expectOne('/api/llm/courses/c%201/provider-credentials/p1/secret');
    expect(put.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(put.request.body).toEqual({ secrets: { apiKey: 'nueva' } });
    put.flush(CARD_WIRE);

    service.remove(GLOBAL_SCOPE, 'p1').subscribe();
    const removed = http.expectOne(
      r => r.method === 'DELETE' && r.url === '/api/llm/admin/provider-credentials/p1',
    );
    expect(removed.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    removed.flush(null);

    service.registerModel(GLOBAL_SCOPE, 'p1', 'gpt-4.1-mini').subscribe();
    const register = http.expectOne('/api/llm/admin/provider-credentials/p1/models');
    expect(register.request.body).toEqual({ model_id: 'gpt-4.1-mini' });
    register.flush({ id: 'd2', model_id: 'gpt-4.1-mini', kind: 'chat' });

    service.removeModel(COURSE, 'd2').subscribe();
    http.expectOne('/api/llm/courses/c%201/model-deployments/d2').flush(null);
  });

  it('cardsResource_doesNotToastUnknownProblemDetailBeforeThePanelCanRenderSafeState', async () => {
    const cards = TestBed.runInInjectionContext(() => service.cardsResource(() => GLOBAL_SCOPE));
    TestBed.tick();

    const request = http.expectOne('/api/llm/admin/provider-credentials');
    request.flush(
      {
        type: 'about:blank',
        status: 503,
        title: 'Service Unavailable',
        detail: 'SECRET: provider catalogue diagnostics',
      },
      { status: 503, statusText: 'Service Unavailable' },
    );
    await TestBed.inject(ApplicationRef).whenStable();

    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(cards.error()).toBeInstanceOf(ApiError);
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('mineCardsResource_exposesQuietFailureAndCanRecoverOnRetry', async () => {
    const cards = TestBed.runInInjectionContext(() => service.cardsResource(() => MINE_SCOPE));
    TestBed.tick();

    const firstRequest = http.expectOne('/api/llm/me/provider-credentials');
    firstRequest.flush(
      {
        type: 'about:blank',
        status: 422,
        title: 'Unprocessable Entity',
        detail: 'SECRET: personal key catalogue diagnostics',
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    await TestBed.inject(ApplicationRef).whenStable();

    expect(firstRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(cards.error()).toBeInstanceOf(ApiError);
    expect(toast.error).not.toHaveBeenCalled();

    cards.reload();
    TestBed.tick();
    http.expectOne('/api/llm/me/provider-credentials').flush({ items: [CARD_WIRE] });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(cards.error()).toBeUndefined();
    expect(cards.value()).toHaveLength(1);
  });

  it('registerModel_doesNotToastUnknownProblemDetailBeforeTheFunctionsPanelCanRenderSafeCopy', () => {
    let failure: unknown;

    service.registerModel(GLOBAL_SCOPE, 'p1', 'model-x').subscribe({
      error: (error: unknown) => (failure = error),
    });

    const request = http.expectOne('/api/llm/admin/provider-credentials/p1/models');
    request.flush(
      {
        type: 'about:blank',
        status: 422,
        title: 'Unprocessable Entity',
        detail: 'SECRET: model registration diagnostics',
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(failure).toBeInstanceOf(ApiError);
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('a503OnAConnectionTest_isNotResent_andTheNextRequestStartsWithAFreshContext', async () => {
    // A 503 resends only safe methods: the connection test is a POST, so it fails to its caller.
    const failures: unknown[] = [];
    const testConnection = (): void => {
      service
        .testNew(GLOBAL_SCOPE, {
          providerKey: 'openai-compatible',
          configuration: {},
          secrets: {},
        })
        .subscribe({ error: (e: unknown) => failures.push(e) });
    };
    const retryAfterZero = {
      status: 503,
      statusText: 'Service Unavailable',
      headers: new HttpHeaders({ 'Retry-After': '0' }),
    };
    const unavailable = {
      type: 'https://api.example/errors/service-unavailable',
      status: 503,
      detail: 'SECRET: temporary provider diagnostics',
    };

    testConnection();
    const first = http.expectOne('/api/llm/admin/provider-credentials/connection-test');
    first.flush(unavailable, retryAfterZero);
    await new Promise<void>(resolve => setTimeout(resolve, 0));
    http.expectNone('/api/llm/admin/provider-credentials/connection-test');
    expect(failures).toHaveLength(1);

    testConnection();
    const second = http.expectOne('/api/llm/admin/provider-credentials/connection-test');
    expect(second.request.context).not.toBe(first.request.context);
    second.flush({ latency_ms: 1, models: [] });
    expect(failures).toHaveLength(1);
  });

  it('errorsKeepTheProblemBodyForTheScreen', () => {
    let failure: unknown;

    service.remove(GLOBAL_SCOPE, 'p1').subscribe({ error: (e: unknown) => (failure = e) });
    http
      .expectOne('/api/llm/admin/provider-credentials/p1')
      .flush(
        { error: 'credential_in_use', usages: ['TUTOR · principal · llama'] },
        { status: 409, statusText: 'Conflict' },
      );

    expect(failure).toBeInstanceOf(HttpErrorResponse);
  });

  it('create_doesNotToastRawProblemDetailBeforeThePanelCanRenderSafeCopy', () => {
    let failure: unknown;

    service
      .create(GLOBAL_SCOPE, {
        providerKey: 'openai-compatible',
        displayName: 'Groq',
        configuration: {},
        secrets: { apiKey: 'secret' },
      })
      .subscribe({ error: (error: unknown) => (failure = error) });

    const req = http.expectOne('/api/llm/admin/provider-credentials');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(
      {
        type: 'about:blank',
        status: 422,
        title: 'Unprocessable Entity',
        detail: 'SECRET: provider authentication diagnostics',
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    expect(failure).toBeInstanceOf(ApiError);
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('setCapabilityLimits_putsTheBodyOnTheDeploymentRoute', () => {
    let answer: unknown;
    service
      .setCapabilityLimits('p 1', 'd1', {
        contextWindowTokens: 1_000_000,
        tokenizerId: 'utf8-codepoint/4',
        reason: 'Documentación oficial del modelo',
      })
      .subscribe(value => (answer = value));

    const request = http.expectOne(
      '/api/llm/admin/provider-credentials/p%201/deployments/d1/capability-limits',
    );
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      context_window_tokens: 1_000_000,
      tokenizer_id: 'utf8-codepoint/4',
      reason: 'Documentación oficial del modelo',
    });
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      context_window_tokens: 1_000_000,
      tokenizer_id: 'utf8-codepoint/4',
      snapshot_version: 3,
      signature: 'sig',
      observed_at: '2026-11-18T10:00:00Z',
      source: 'MANUAL',
      declared_by_user_id: 'u1',
      reason: 'Documentación oficial del modelo',
    });

    expect(answer).toMatchObject({
      contextWindowTokens: 1_000_000,
      snapshotVersion: 3,
      source: 'MANUAL',
      declaredByUserId: 'u1',
    });
  });

  it('clearCapabilityLimits_deletesTheSameRoute', () => {
    service.clearCapabilityLimits('p1', 'd1').subscribe();

    const request = http.expectOne(
      '/api/llm/admin/provider-credentials/p1/deployments/d1/capability-limits',
    );
    expect(request.request.method).toBe('DELETE');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null, { status: 204, statusText: 'No Content' });
  });
});

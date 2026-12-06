import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../core/http';
import type { AssistantKeyOverview } from './assistant-key.models';
import { AssistantKeyService } from './assistant-key.service';

describe('AssistantKeyService', () => {
  let service: AssistantKeyService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(AssistantKeyService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the overview and camelCases it', () => {
    let result: unknown;
    service.load().subscribe(value => (result = value));

    const request = http.expectOne(req => req.url.endsWith('/llm/me/assistant-key'));
    expect(request.request.method).toBe('GET');
    request.flush({
      admitted_providers: [{ provider: 'openai', label: 'OpenAI' }],
      consent_version: 'byok-v1',
      keys: [{ provider: 'openai', masked_key: 'sk-...1234', last_used_at: null }],
    });

    expect(result).toEqual({
      admittedProviders: [{ provider: 'openai', label: 'OpenAI' }],
      consentVersion: 'byok-v1',
      keys: [{ provider: 'openai', maskedKey: 'sk-...1234', lastUsedAt: null }],
    });
  });

  it('puts the key in the body in snake_case, with the consent, and never in the URL', () => {
    service.save('openai', 'sk-secret', 'byok-v1').subscribe();

    const request = http.expectOne(req => req.url.endsWith('/llm/me/assistant-key/openai'));
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      api_key: 'sk-secret',
      consent_version: 'byok-v1',
      consent_accepted: true,
    });
    expect(request.request.urlWithParams).not.toContain('sk-secret');
    request.flush({});
  });

  it('adds course_ids to the overview, save and test only when there are courses', () => {
    service.load(['c1', 'c2']).subscribe();
    const overview = http.expectOne(req => req.url.endsWith('/llm/me/assistant-key'));
    expect(overview.request.params.get('course_ids')).toBe('c1,c2');
    overview.flush({});

    service.save('groq', 'sk-secret', 'byok-v1', ['c1']).subscribe();
    const save = http.expectOne(req => req.url.endsWith('/llm/me/assistant-key/groq'));
    expect(save.request.params.get('course_ids')).toBe('c1');
    expect(save.request.urlWithParams).not.toContain('sk-secret');
    save.flush({});

    service.test('groq', undefined, ['c1', 'c2']).subscribe();
    const test = http.expectOne(req => req.url.endsWith('/groq/connection-test'));
    expect(test.request.params.get('course_ids')).toBe('c1,c2');
    test.flush({ ok: true });

    service.load([]).subscribe();
    service.save('groq', 'sk-secret', 'byok-v1').subscribe();
    service.test('groq', 'sk-typed', []).subscribe();
    for (const request of http.match(() => true)) {
      expect(request.request.params.has('course_ids')).toBe(false);
      request.flush({});
    }
  });

  it('deletes by provider', () => {
    service.remove('gemini').subscribe();

    const request = http.expectOne(req => req.url.endsWith('/llm/me/assistant-key/gemini'));
    expect(request.request.method).toBe('DELETE');
    request.flush(null);
  });

  it('tests the stored key with an empty body and a typed key with api_key', () => {
    service.test('openai').subscribe();
    const stored = http.expectOne(req => req.url.endsWith('/openai/connection-test'));
    expect(stored.request.body).toEqual({});
    stored.flush({ ok: true, latency_ms: 90 });

    service.test('openai', 'sk-typed').subscribe();
    const typed = http.expectOne(req => req.url.endsWith('/openai/connection-test'));
    expect(typed.request.body).toEqual({ api_key: 'sk-typed' });
    typed.flush({ ok: true, latency_ms: 90 });
  });

  it('sends the new order as a list of providers and returns the overview', () => {
    let result: unknown;
    service.reorder(['gemini', 'openai']).subscribe(value => (result = value));

    const request = http.expectOne(req => req.url.endsWith('/llm/me/assistant-key/order'));
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ providers: ['gemini', 'openai'] });
    request.flush({
      admitted_providers: [],
      consent_version: 'byok-v1',
      keys: [{ provider: 'gemini', priority: 1 }],
    });

    expect(result).toEqual({
      admittedProviders: [],
      consentVersion: 'byok-v1',
      keys: [{ provider: 'gemini', priority: 1 }],
    });
  });

  it('asks the course view with the ids joined by commas and camelCases it', () => {
    let result: unknown;
    service.courses(['c1', 'c2']).subscribe(value => (result = value));

    const request = http.expectOne(req => req.url.endsWith('/llm/me/assistant-key/courses'));
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('course_ids')).toBe('c1,c2');
    request.flush({
      offered_providers: ['openai'],
      courses: [
        {
          course_id: 'c1',
          practice_mode: 'STUDENT_THEN_SYSTEM',
          admitted_providers: ['openai'],
          levels: [
            {
              assistance: 'ASSISTED',
              source: 'STUDENT_PRIMARY',
              provider: 'openai',
              skipped_keys: [{ provider: 'gemini', reason: 'provider_not_admitted' }],
              unavailable_reason: null,
            },
          ],
        },
      ],
    });

    expect(result).toEqual({
      offeredProviders: ['openai'],
      courses: [
        {
          courseId: 'c1',
          practiceMode: 'STUDENT_THEN_SYSTEM',
          admittedProviders: ['openai'],
          levels: [
            {
              assistance: 'ASSISTED',
              source: 'STUDENT_PRIMARY',
              provider: 'openai',
              skippedKeys: [{ provider: 'gemini', reason: 'provider_not_admitted' }],
              unavailableReason: null,
            },
          ],
        },
      ],
    });
  });

  it('splits more than 30 course ids in several requests and merges the answers', () => {
    const ids = Array.from({ length: 31 }, (_, index) => `c${index}`);
    let result: { offeredProviders: string[]; courses: unknown[] } | undefined;
    service.courses(ids).subscribe(value => (result = value as typeof result));

    const requests = http.match(req => req.url.endsWith('/llm/me/assistant-key/courses'));
    expect(requests).toHaveLength(2);
    expect(requests[0].request.params.get('course_ids')?.split(',')).toHaveLength(30);
    expect(requests[1].request.params.get('course_ids')).toBe('c30');
    requests[0].flush({ offered_providers: ['openai'], courses: [{ course_id: 'c0' }] });
    requests[1].flush({ offered_providers: ['openai', 'gemini'], courses: [{ course_id: 'c30' }] });

    expect(result?.offeredProviders).toEqual(['openai', 'gemini']);
    expect(result?.courses).toHaveLength(2);
  });

  it('reads the overview in chunks of 30 courses and joins the providers by their chunk', () => {
    const ids = Array.from({ length: 31 }, (_, index) => `c${index}`);
    let result: AssistantKeyOverview | undefined;
    service.load(ids).subscribe(value => (result = value));

    const requests = http.match(req => req.url.endsWith('/llm/me/assistant-key'));
    expect(requests).toHaveLength(2);
    expect(requests[0].request.params.get('course_ids')?.split(',')).toHaveLength(30);
    expect(requests[1].request.params.get('course_ids')).toBe('c30');
    const body = { consent_version: 'v1', keys: [] };
    requests[0].flush({ ...body, admitted_providers: [{ provider: 'openai', label: 'OpenAI' }] });
    requests[1].flush({
      ...body,
      admitted_providers: [
        { provider: 'openai', label: 'OpenAI' },
        { provider: 'groq', label: 'Groq' },
      ],
    });

    expect(result?.admittedProviders.map(item => item.provider)).toEqual(['openai', 'groq']);
    expect(result?.courseScopes?.['groq']).toEqual(['c30']);
    expect(result?.courseScopes?.['openai']).toHaveLength(30);
  });

  it('does not call the server when the student has no courses', () => {
    let result: unknown;
    service.courses([]).subscribe(value => (result = value));

    http.expectNone(req => req.url.includes('/courses'));
    expect(result).toEqual({ offeredProviders: [], courses: [] });
  });

  it('starts the ChatGPT device login with the consent in snake_case and camelCases the answer', () => {
    let result: unknown;
    service.startCodexLogin('byok-v1').subscribe(value => (result = value));

    const request = http.expectOne(req =>
      req.url.endsWith('/llm/me/assistant-key/chatgpt-codex/device-authorization'),
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ consent_version: 'byok-v1', consent_accepted: true });
    request.flush({
      login_handle: 'h-1',
      user_code: 'ABCD-1234',
      verification_uri: 'https://auth.openai.com/codex/device',
      interval_seconds: 5,
      expires_at: '2026-11-16T10:40:53.015840Z',
    });

    expect(result).toEqual({
      loginHandle: 'h-1',
      userCode: 'ABCD-1234',
      verificationUri: 'https://auth.openai.com/codex/device',
      intervalSeconds: 5,
      expiresAt: '2026-11-16T10:40:53.015840Z',
    });
  });

  it('polls the ChatGPT device login with the handle in the body', () => {
    let result: unknown;
    service.pollCodexLogin('h-1').subscribe(value => (result = value));

    const request = http.expectOne(req =>
      req.url.endsWith('/llm/me/assistant-key/chatgpt-codex/device-authorization/poll'),
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ login_handle: 'h-1' });
    expect(request.request.urlWithParams).not.toContain('h-1');
    request.flush({
      status: 'CONNECTED',
      key: { provider: 'chatgpt-codex', masked_key: 'ChatGPT · plus' },
    });

    expect(result).toEqual({
      status: 'CONNECTED',
      key: { provider: 'chatgpt-codex', maskedKey: 'ChatGPT · plus' },
    });
  });

  it('skips the global error toast on both ChatGPT requests', () => {
    service.startCodexLogin('byok-v1').subscribe();
    const start = http.expectOne(req => req.url.endsWith('/chatgpt-codex/device-authorization'));
    expect(start.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    start.flush({});

    service.pollCodexLogin('h-1').subscribe();
    const poll = http.expectOne(req =>
      req.url.endsWith('/chatgpt-codex/device-authorization/poll'),
    );
    expect(poll.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    poll.flush({ status: 'PENDING' });
  });
});

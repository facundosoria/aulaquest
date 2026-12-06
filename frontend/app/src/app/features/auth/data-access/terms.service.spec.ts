import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, computed, inject, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { TermsService } from './terms.service';

const TERMS_URL = (req: { url: string }): boolean => req.url === '/api/users/public/legal/terms';

const enabledFlag = signal(true);

@Component({ selector: 'app-always-consumer', template: '' })
class AlwaysConsumer {
  readonly terms = inject(TermsService).currentTermsResource();
}

@Component({ selector: 'app-gated-consumer', template: '' })
class GatedConsumer {
  readonly terms = inject(TermsService).currentTermsResource(() => enabledFlag());
}

const termsVersion = signal<string | null>(null);

@Component({ selector: 'app-history-consumer', template: '' })
class HistoryConsumer {
  readonly enabled = computed(() => termsVersion() !== null);
  readonly history = inject(TermsService).acceptedTermsHistoryResource(() => this.enabled());
}

describe('TermsService.currentTermsResource', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    enabledFlag.set(true);
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideFakeI18n()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('shares a single GET /legal/terms between every live consumer', () => {
    const first = TestBed.createComponent(AlwaysConsumer);
    const second = TestBed.createComponent(GatedConsumer);
    TestBed.tick();

    expect(first.componentInstance.terms).toBe(second.componentInstance.terms);
    http.expectOne(TERMS_URL).flush({ versionCode: 'v1.0.0' });
  });

  it('stays idle while the only consumer is disabled, and fetches once it is enabled', () => {
    enabledFlag.set(false);
    TestBed.createComponent(GatedConsumer);
    TestBed.tick();
    http.expectNone(TERMS_URL);

    enabledFlag.set(true);
    TestBed.tick();
    http.expectOne(TERMS_URL).flush({ versionCode: 'v1.0.0' });
  });

  it('goes idle again once the consumer that wanted it is destroyed', () => {
    enabledFlag.set(false);
    TestBed.createComponent(GatedConsumer);
    const always = TestBed.createComponent(AlwaysConsumer);
    TestBed.tick();
    http.expectOne(TERMS_URL);
    const terms = always.componentInstance.terms;
    expect(terms.isLoading()).toBe(true);

    always.destroy();
    TestBed.tick();
    expect(terms.isLoading()).toBe(false);
  });

  it('keeps a failed read off the toast channel and readable for its error branch', async () => {
    const consumer = TestBed.createComponent(AlwaysConsumer);
    TestBed.tick();
    const request = http.expectOne(TERMS_URL);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    request.flush({}, { status: 500, statusText: 'Server Error' });
    const terms = consumer.componentInstance.terms;
    for (let i = 0; i < 20 && terms.isLoading(); i++) {
      await Promise.resolve();
      TestBed.tick();
    }
    expect(terms.error()).toBeTruthy();
    expect(() => terms.value()).not.toThrow();
    expect(terms.value()).toBeUndefined();
  });
});

describe('TermsService.acceptedTermsHistoryResource', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideFakeI18n()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  beforeEach(() => termsVersion.set(null));

  it('stays idle until a terms version resolves, then loads the account history', () => {
    const fixture = TestBed.createComponent(HistoryConsumer);
    TestBed.tick();
    http.expectNone('/api/users/me/terms/history');

    termsVersion.set('v1.0.0');
    TestBed.tick();
    const request = http.expectOne(
      req => req.url === '/api/users/me/terms/history' && req.params.get('size') === '100',
    );
    expect(request.request.method).toBe('GET');
    request.flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 1 });
    fixture.destroy();
  });

  it('does not reload history when the resolved version changes but remains enabled', () => {
    const fixture = TestBed.createComponent(HistoryConsumer);
    termsVersion.set('v1.0.0');
    TestBed.tick();
    http
      .expectOne(req => req.url === '/api/users/me/terms/history')
      .flush({
        content: [],
        page: 0,
        size: 100,
        totalElements: 0,
        totalPages: 1,
      });

    termsVersion.set('v1.1.0');
    TestBed.tick();
    const subsequentRequests = http.match(req => req.url === '/api/users/me/terms/history');
    subsequentRequests.forEach(request =>
      request.flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 1 }),
    );
    expect(subsequentRequests).toHaveLength(0);
    fixture.destroy();
  });

  it('suppresses the error toast because this history is optional metadata', () => {
    const fixture = TestBed.createComponent(HistoryConsumer);
    termsVersion.set('v1.0.0');
    TestBed.tick();
    const request = http.expectOne(req => req.url === '/api/users/me/terms/history');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({}, { status: 500, statusText: 'Server Error' });
    fixture.destroy();
  });
});

describe('TermsService commands with their own error message', () => {
  let http: HttpTestingController;
  let service: TermsService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideFakeI18n()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(TermsService);
  });

  afterEach(() => http.verify());

  it('accepts a version without the interceptor toast: the caller explains the failure', () => {
    service.acceptTerms('v2').subscribe({ error: () => undefined });

    const req = http.expectOne('/api/users/me/terms/accept');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null, { status: 500, statusText: 'Server Error' });
  });

  it('counts each own acceptance or withdrawal that succeeded, and none that failed', () => {
    expect(service.ownAcceptanceChanges()).toBe(0);

    service.acceptTerms('v2').subscribe({ error: () => undefined });
    http
      .expectOne('/api/users/me/terms/accept')
      .flush(null, { status: 500, statusText: 'Server Error' });
    expect(service.ownAcceptanceChanges()).toBe(0);

    service.acceptTerms('v2').subscribe();
    http.expectOne('/api/users/me/terms/accept').flush(null);
    expect(service.ownAcceptanceChanges()).toBe(1);

    service.withdrawPreAcceptance().subscribe();
    http.expectOne('/api/users/me/terms/withdraw-pre-acceptance').flush(null);
    expect(service.ownAcceptanceChanges()).toBe(2);
  });

  it('reads the version lists and a past version without the interceptor toast', () => {
    TestBed.runInInjectionContext(() => {
      service.historyResource(() => 0);
      service.versionResource(() => 'v1');
      service.myHistoryResource(() => 0);
    });
    TestBed.tick();

    for (const url of [
      '/api/users/me/terms/history',
      '/api/users/public/legal/terms/history',
      '/api/users/public/legal/terms/v1',
    ]) {
      const req = http.expectOne(request => request.url === url);
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      req.flush(null, { status: 500, statusText: 'Server Error' });
    }
  });

  it('leaves the profile terms actions to the profile, which explains their failure', () => {
    service.dismissCancelledTermsNotice('v2').subscribe({ error: () => undefined });
    service.withdrawPreAcceptance().subscribe({ error: () => undefined });
    service.revokeTerms().subscribe({ error: () => undefined });

    for (const url of [
      '/api/users/me/terms/dismiss-cancelled-notice',
      '/api/users/me/terms/withdraw-pre-acceptance',
      '/api/users/me/terms/revoke',
    ]) {
      const req = http.expectOne(url);
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      req.flush(null, { status: 500, statusText: 'Server Error' });
    }
  });
});

describe('TermsService.rejectTerms', () => {
  let http: HttpTestingController;
  let service: TermsService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideFakeI18n()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(TermsService);
  });

  afterEach(() => http.verify());

  it('leaves the trace with POST /me/terms/reject', () => {
    let done = false;
    service.rejectTerms().subscribe({ complete: () => (done = true) });

    const req = http.expectOne('/api/users/me/terms/reject');
    expect(req.request.method).toBe('POST');
    req.flush(null, { status: 204, statusText: 'No Content' });
    expect(done).toBe(true);
  });
});

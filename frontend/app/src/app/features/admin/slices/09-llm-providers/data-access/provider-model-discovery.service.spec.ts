import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import { GROQ_CARD } from './llm-provider.fixture';
import { ConnectionTest, GLOBAL_SCOPE, LlmScope } from './llm-provider.models';
import { LlmProvidersService } from './llm-providers.service';
import { ProviderModelDiscoveryService } from './provider-model-discovery.service';

const ANSWER: ConnectionTest = {
  latencyMs: 20,
  models: [{ modelId: 'discovered', displayName: 'Discovered', kind: 'chat' }],
};

describe('ProviderModelDiscoveryService', () => {
  let service: ProviderModelDiscoveryService;
  const user = signal({ id: 'admin-1' });
  const testExisting = vi.fn(() => of(ANSWER));

  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-10-24T12:00:00Z'));
    user.set({ id: 'admin-1' });
    testExisting.mockReset().mockReturnValue(of(ANSWER));
    TestBed.configureTestingModule({
      providers: [
        { provide: AuthService, useValue: { currentUser: user } },
        { provide: LlmProvidersService, useValue: { testExisting } },
      ],
    });
    service = TestBed.inject(ProviderModelDiscoveryService);
  });

  afterEach(() => vi.useRealTimers());

  it('sharesInFlightRequestsAndReplaysRecentModelsAcrossConsumers', () => {
    const pending = new Subject<ConnectionTest>();
    testExisting.mockReturnValue(pending);
    const first = vi.fn();
    const second = vi.fn();
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe(first);
    service.discover(GLOBAL_SCOPE, { ...GROQ_CARD }).subscribe(second);
    expect(testExisting).toHaveBeenCalledTimes(1);
    pending.next(ANSWER);
    pending.complete();
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe(second);
    expect(first).toHaveBeenCalledWith(ANSWER.models);
    expect(second).toHaveBeenCalledTimes(2);
    expect(testExisting).toHaveBeenCalledTimes(1);
  });

  it('saysTheProviderRefusedAKeyOnlyForA4xx', () => {
    const outcomes: unknown[] = [];
    testExisting.mockReturnValue(
      throwError(
        () => new HttpErrorResponse({ status: 422, error: { code: 'LLM_PROVIDER_REJECTED' } }),
      ),
    );
    service.discoverOutcome(GLOBAL_SCOPE, GROQ_CARD).subscribe(outcome => outcomes.push(outcome));
    testExisting.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    service
      .discoverOutcome(GLOBAL_SCOPE, { ...GROQ_CARD, id: 'other' })
      .subscribe(outcome => outcomes.push(outcome));

    expect(outcomes).toEqual([
      { models: [], rejected: true },
      { models: [], rejected: false },
    ]);
  });

  it('doesNotCallASessionPermissionOrRateRefusalAKeyRefusal', () => {
    const outcomes: unknown[] = [];
    for (const [index, status] of [401, 403, 404, 429].entries()) {
      testExisting.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));
      service
        .discoverOutcome(GLOBAL_SCOPE, { ...GROQ_CARD, id: `other-${index}` })
        .subscribe(outcome => outcomes.push(outcome));
    }

    expect(outcomes).toEqual(Array(4).fill({ models: [], rejected: false }));
  });

  it('keepsAPendingDiscoveryWhenThePanelIsDestroyedBeforeItAnswers', () => {
    const pending = new Subject<ConnectionTest>();
    testExisting.mockReturnValue(pending);
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe().unsubscribe();
    expect(pending.observed).toBe(true);
    pending.next(ANSWER);
    pending.complete();
    const receive = vi.fn();
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe(receive);
    expect(receive).toHaveBeenCalledWith(ANSWER.models);
    expect(testExisting).toHaveBeenCalledTimes(1);
  });

  it('expiresSuccessfulDiscoveryAfterFiveMinutes', () => {
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe();
    vi.advanceTimersByTime(299_999);
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe();
    expect(testExisting).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(1);
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe();
    expect(testExisting).toHaveBeenCalledTimes(2);
  });

  it('brieflyCachesFailuresWithoutPropagatingAnErrorOrRetryBurst', () => {
    testExisting.mockReturnValue(throwError(() => new Error('provider unavailable')));
    const receive = vi.fn();
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe(receive);
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe(receive);
    expect(receive).toHaveBeenCalledWith([]);
    expect(testExisting).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(30_000);
    testExisting.mockReturnValue(of(ANSWER));
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe(receive);
    expect(testExisting).toHaveBeenCalledTimes(2);
    expect(receive).toHaveBeenLastCalledWith(ANSWER.models);
  });

  it('isolatesGlobalPersonalAndEachCourseScope', () => {
    const scopes: LlmScope[] = [
      GLOBAL_SCOPE,
      { kind: 'mine' },
      { kind: 'course', courseId: 'a' },
      { kind: 'course', courseId: 'b' },
    ];
    for (const scope of scopes) {
      service.discover(scope, GROQ_CARD).subscribe();
      service.discover(scope, GROQ_CARD).subscribe();
    }
    expect(testExisting).toHaveBeenCalledTimes(4);
  });

  it('discardsCachedDiscoveryWhenTheSignedInUserChanges', () => {
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe();
    user.set({ id: 'admin-2' });
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe();
    user.set({ id: 'admin-1' });
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe();
    expect(testExisting).toHaveBeenCalledTimes(3);
  });

  it.each([
    { mask: 'new-mask' },
    { rotatedAt: '2026-10-24T12:00:01Z' },
    { providerKey: 'other-protocol' },
    { configuration: { baseUrl: 'https://other.example/v1' } },
  ])('invalidatesAChangedCredential: %j', change => {
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe();
    service.discover(GLOBAL_SCOPE, { ...GROQ_CARD, ...change }).subscribe();
    expect(testExisting).toHaveBeenCalledTimes(2);
  });

  it('keepsDiscoveryWhenOnlyTheNameModelsOrUsageChange', () => {
    service.discover(GLOBAL_SCOPE, GROQ_CARD).subscribe();
    service
      .discover(GLOBAL_SCOPE, { ...GROQ_CARD, displayName: 'Renamed', models: [], usage: [] })
      .subscribe();
    expect(testExisting).toHaveBeenCalledTimes(1);
  });

  it('doesNotTreatConfigurationMapOrderingAsACredentialChange', () => {
    service
      .discover(GLOBAL_SCOPE, { ...GROQ_CARD, configuration: { region: 'a', baseUrl: 'b' } })
      .subscribe();
    service
      .discover(GLOBAL_SCOPE, { ...GROQ_CARD, configuration: { baseUrl: 'b', region: 'a' } })
      .subscribe();
    expect(testExisting).toHaveBeenCalledTimes(1);
  });
});

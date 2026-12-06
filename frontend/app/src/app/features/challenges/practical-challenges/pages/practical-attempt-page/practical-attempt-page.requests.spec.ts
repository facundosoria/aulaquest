import { HttpResourceRef } from '@angular/common/http';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { provideRouter } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../../core/services/toast.service';
import { elementOf } from '../../../../../testing/dom.testing';
import { AssessmentSessionStatus } from '../../data-access/assessment-pairing.models';
import { AssessmentPairingService } from '../../data-access/assessment-pairing.service';
import { provideFakeLanguageCatalog } from '../../data-access/language-catalog-testing';
import {
  ChallengeType,
  Difficulty,
  ProgrammingLanguage,
} from '../../data-access/practical-challenges.models';
import { ViewportService } from '../../data-access/viewport.service';
import { PracticalAttemptPageComponent } from './practical-attempt-page.component';

const ATTEMPT = 'attempt-1';
const CHALLENGE = 'challenge-1';
const ATTEMPT_URL = `/api/practical-challenge/attempts/${ATTEMPT}`;
const CHALLENGE_URL = `/api/practical-challenge/challenges/${CHALLENGE}`;
const REVIEW_URL = `/api/practical-challenge/assessment/attempts/${ATTEMPT}/grade-review`;

/** Stand-in for the desktop session read, which is not part of this test. */
class FakeSessionStatus {
  readonly reload = vi.fn(() => true);
  readonly hasValue = (): boolean => true;
  readonly value = (): AssessmentSessionStatus => ({ session: 'NONE' });
  readonly isLoading = (): boolean => false;
  readonly error = (): unknown => undefined;
  asRef(): HttpResourceRef<AssessmentSessionStatus | undefined> {
    return this as unknown as HttpResourceRef<AssessmentSessionStatus | undefined>;
  }
}

const attemptWire = {
  id: ATTEMPT,
  practical_challenge_id: CHALLENGE,
  challenge_title: 'Suma de números pares',
  statement: 'Escribí un método sumaPares.',
  challenge_repository_url: null,
  challenge_version_commit_sha: null,
  status: 'IN_PROGRESS',
  resolution_mode: 'WORKSPACE',
  creation_datetime: '2026-10-01T10:00:00Z',
};

const challengeWire = {
  id: CHALLENGE,
  title: 'Suma de números pares',
  statement: 'Escribí un método sumaPares.',
  difficulty: Difficulty.Basic,
  type: ChallengeType.AlgorithmsWithAutomaticTests,
  language: ProgrammingLanguage.Java,
  repository_url: 'https://example.test/repo',
  version_commit_sha: 'abc',
};

/**
 * Opening a workspace attempt must read each resource once: the page reads the attempt, the
 * entry reads the challenge, and every child receives those resources instead of opening its own.
 */
describe('PracticalAttemptPageComponent request fan-out', () => {
  let fixture: ComponentFixture<PracticalAttemptPageComponent>;
  let http: HttpTestingController;
  const toast = { error: vi.fn(), success: vi.fn(), info: vi.fn() };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PracticalAttemptPageComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideRouter([]),
        provideFakeLanguageCatalog(),
        { provide: ToastService, useValue: toast },
        { provide: ViewportService, useValue: { isDesktop: signal(true) } },
        {
          provide: AssessmentPairingService,
          useValue: {
            requestCode: vi.fn(),
            sessionStatusResource: (): HttpResourceRef<AssessmentSessionStatus | undefined> =>
              new FakeSessionStatus().asRef(),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(PracticalAttemptPageComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
  });

  afterEach(() => {
    fixture.destroy();
    http.verify({ ignoreCancelled: true });
  });

  const settle = async (): Promise<void> => {
    for (let round = 0; round < 4; round++) {
      fixture.detectChanges();
      await Promise.resolve();
    }
    fixture.detectChanges();
  };

  it('reads the attempt, the challenge and the grade review once each', async () => {
    fixture.detectChanges();

    // The page owns the attempt read the entry and the launch page receive.
    const attempts = http.match(request => request.url === ATTEMPT_URL);
    expect(attempts).toHaveLength(1);
    attempts[0].flush(attemptWire);
    await settle();
    expect(http.match(request => request.url === ATTEMPT_URL)).toHaveLength(0);

    // The entry owns the challenge read the launch page receives.
    const challenges = http.match(request => request.url === CHALLENGE_URL);
    expect(challenges).toHaveLength(1);
    challenges[0].flush(challengeWire);
    await settle();
    expect(http.match(request => request.url === CHALLENGE_URL)).toHaveLength(0);

    // The macOS installer is only read when the detected system is macOS (zero or one request).
    http
      .match(
        request =>
          request.url === '/api/practical-challenge/public/assessment/launch/install-command',
      )
      .forEach(request => request.flush(''));

    // The launch wizard reads the environment, which carries the setup commands, in the active language.
    http
      .expectOne(
        request =>
          request.url === '/api/practical-challenge/public/assessment/environment' &&
          request.params.get('lang') === 'es',
      )
      .flush({ image_ref: null });

    // The page owns the only grade review notice.
    const reviews = http.match(request => request.url === REVIEW_URL);
    expect(reviews).toHaveLength(1);
    reviews[0].flush({ reviewed: false, reviewed_at: null, reason_kind: null, review_count: 0 });
    await settle();
    expect(http.match(request => request.url === REVIEW_URL)).toHaveLength(0);

    expect(elementOf(fixture).querySelectorAll('tpi-grade-review-notice')).toHaveLength(1);
  });
});

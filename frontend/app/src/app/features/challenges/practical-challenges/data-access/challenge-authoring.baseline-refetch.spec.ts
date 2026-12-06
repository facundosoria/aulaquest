import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { PermissionsService } from '../../../../core/services/permissions.service';

import { ChallengeAuthoringService } from './challenge-authoring.service';
import { ChallengeType } from './practical-challenges.models';

/**
 * The capabilities snapshot is refreshed on a timer and publishes a new permission set every
 * time, even when nothing changed. A read that depends on a permission must not be cancelled and
 * sent again because of it: for a challenge whose template was never saved the baseline answers
 * 404, so the read never settled into a value and was aborted and repeated on every refresh.
 */
describe('ChallengeAuthoringService baseline read across capability refreshes', () => {
  const CHALLENGE_ID = 'challenge-1';
  const challengeUrlEnd = `/challenges/${CHALLENGE_ID}`;
  const baselineUrlEnd = `/challenges/${CHALLENGE_ID}/bug-fix-baseline`;

  const granted = signal<ReadonlySet<string>>(new Set(['readBugFixBaseline']));
  let http: HttpTestingController;
  let service: ChallengeAuthoringService;

  beforeEach(() => {
    granted.set(new Set(['readBugFixBaseline']));
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: PermissionsService,
          useValue: { can: (capability: string): boolean => granted().has(capability) },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(ChallengeAuthoringService);
  });

  /** Lets the resources run their effects and start the requests they scheduled. */
  const settle = async (): Promise<void> => {
    TestBed.tick();
    await new Promise<void>(resolve => setTimeout(resolve, 0));
    TestBed.tick();
  };

  const openBugFixingChallenge = async (): Promise<void> => {
    service.select(CHALLENGE_ID);
    await settle();
    http
      .expectOne(request => request.url.endsWith(challengeUrlEnd))
      .flush({ id: CHALLENGE_ID, type: ChallengeType.BugFixing });
    http.match(request => request.url.includes('/template/files')).forEach(r => r.flush([]));
    http.match(request => request.url.endsWith('/content/status')).forEach(r => r.flush({}));
    await settle();
  };

  it('does not cancel and resend a pending baseline read when permissions are republished', async () => {
    await openBugFixingChallenge();
    const first = http.expectOne(request => request.url.endsWith(baselineUrlEnd));

    granted.set(new Set(['readBugFixBaseline']));
    await settle();

    expect(first.cancelled).toBe(false);
    http.expectNone(request => request.url.endsWith(baselineUrlEnd));
  });

  it('does not resend a baseline that answered 404 when permissions are republished', async () => {
    await openBugFixingChallenge();
    http
      .expectOne(request => request.url.endsWith(baselineUrlEnd))
      .flush(null, { status: 404, statusText: 'Not Found' });
    await settle();

    granted.set(new Set(['readBugFixBaseline']));
    await settle();

    http.expectNone(request => request.url.endsWith(baselineUrlEnd));
  });

  it('stops the read when the permission is revoked', async () => {
    await openBugFixingChallenge();
    http.expectOne(request => request.url.endsWith(baselineUrlEnd));

    granted.set(new Set());
    await settle();

    expect(service.bugFixBaseline.status()).toBe('idle');
    http.expectNone(request => request.url.endsWith(baselineUrlEnd));
  });
});

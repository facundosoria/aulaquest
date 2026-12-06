import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NavigationStart, Router } from '@angular/router';
import { Subject, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../../../core/auth/auth.service';
import { HttpGenericService } from '../../../../core/http';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { authInterceptor } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../core/services/toast.service';
import { PracticalLaunchHandoff } from '../../../challenges/practical-challenges/data-access/practical-launch-handoff';
import { ChallengeAttemptService } from './challenge-attempt.service';
import { ChallengeEntryItemsService } from './challenge-entry-items.service';
import { OpenAttemptCommand } from './challenge-attempt.models';

describe('Practical attempt single-view opening', () => {
  let service: ChallengeAttemptService;
  let handoff: PracticalLaunchHandoff;
  let http: HttpTestingController;
  let navigate: ReturnType<
    typeof vi.fn<(commands: string[], extras?: unknown) => Promise<boolean>>
  >;
  let events: Subject<NavigationStart>;
  const command: OpenAttemptCommand = {
    courseId: 'course',
    nodeId: 'node',
    challengeId: 'challenge',
    nodeType: 'practical-challenge',
    sectionId: 'section',
    livesPolicy: undefined,
  };
  const gate = '/api/roadmap/courses/course/nodes/node/eligibility';
  const create = '/api/engine-challenge/challenges/challenge/intentos';
  const eligible = {
    data: { eligible: true, challenge_id: 'challenge', attempt_type: 'NORMAL' },
    success: true,
  };
  const created = { attempt_id: 'attempt', challenge_id: 'challenge', status: 'PROVISIONING' };
  beforeEach(() => {
    navigate = vi
      .fn<(commands: string[], extras?: unknown) => Promise<boolean>>()
      .mockResolvedValue(true);
    events = new Subject<NavigationStart>();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        ChallengeAttemptService,
        {
          provide: AuthService,
          useValue: { currentUser: signal({ id: 'student' }), clearLocalSession: vi.fn() },
        },
        { provide: ToastService, useValue: { info: vi.fn(), error: vi.fn() } },
        { provide: Router, useValue: { navigate, events } },
        {
          provide: ChallengeEntryItemsService,
          useValue: {
            forChallenge: () => of({ items: [], blocked: [] }),
            hasOpenAttempt: () => of(false),
          },
        },
      ],
    });
    service = TestBed.inject(ChallengeAttemptService);
    handoff = TestBed.inject(PracticalLaunchHandoff);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());
  function open(): void {
    service.open(command);
    // The gate read next to the items, before the question, lets the student in.
    http.expectOne(gate).flush(eligible);
    service.confirmEntry();
  }
  it('opens the pending route immediately and replaces its parameter after navigation is confirmed', async () => {
    navigate.mockImplementation((destination: string[]) => {
      if (destination[1] === 'attempt') {
        expect(handoff.launchedChallengeOf('attempt')).toBe('challenge');
        expect(handoff.launchedChallengeOf('another-attempt')).toBeNull();
      }
      return Promise.resolve(true);
    });
    open();
    expect(navigate).toHaveBeenCalledWith(
      ['/challenges/practical/attempts', 'pending'],
      expect.anything(),
    );
    http.expectOne(gate).flush(eligible);
    http.expectOne(create).flush(created);
    await Promise.resolve();
    await Promise.resolve();
    expect(navigate).toHaveBeenLastCalledWith(
      ['/challenges/practical/attempts', 'attempt'],
      expect.objectContaining({ replaceUrl: true }),
    );
    await Promise.resolve();
    expect(handoff.consumeCodeRequest('attempt')).toBe(true);
  });
  it('keeps a late answer available when the student leaves', async () => {
    open();
    await Promise.resolve();
    http.expectOne(gate).flush(eligible);
    const request = http.expectOne(create);
    events.next(new NavigationStart(2, '/elsewhere'));
    request.flush(created);
    await Promise.resolve();
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(handoff.lateAttempt()?.attemptId).toBe('attempt');
  });
  it('keeps a failure and its retry on the same pending route', async () => {
    open();
    await Promise.resolve();
    http.expectOne(gate).flush(eligible);
    http.expectOne(create).flush({}, { status: 409, statusText: 'Conflict' });
    expect(handoff.progress()?.phase).toBe('failed');
    expect(navigate).toHaveBeenCalledTimes(1);
    handoff.retry();
    expect(handoff.progress()?.phase).toBe('preparing');
    http.expectOne(create).flush(created);
    await Promise.resolve();
    await Promise.resolve();
    expect(navigate).toHaveBeenLastCalledWith(
      ['/challenges/practical/attempts', 'attempt'],
      expect.anything(),
    );
  });
});

import { HttpResourceRef, provideHttpClient, withInterceptors } from '@angular/common/http';
import { Component, input, signal } from '@angular/core';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it, vi, type MockInstance } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import {
  AttemptDetail,
  AttemptStatus,
  ChallengeType,
  ResolutionMode,
} from '../../data-access/practical-challenges.models';
import { LaunchWizardProgressService } from '../../data-access/launch-wizard-progress.service';
import { PracticalLaunchHandoff } from '../../data-access/practical-launch-handoff';
import { AttemptLaunchPageComponent } from '../attempt-launch-page/attempt-launch-page.component';
import { AttemptEntryComponent } from './attempt-entry.component';

const ATTEMPT = 'attempt-1';
const CHALLENGE = 'challenge-1';
const ATTEMPT_URL = `/api/practical-challenge/attempts/${ATTEMPT}`;
const CHALLENGE_URL = `/api/practical-challenge/challenges/${CHALLENGE}`;

/** Attempt detail the parent page already read and hands to the entry. */
class FakeAttemptResource {
  readonly answer = signal<AttemptDetail | undefined>(undefined);
  readonly failure = signal<unknown>(undefined);
  readonly loading = signal(false);
  readonly reload = vi.fn(() => true);
  readonly hasValue = (): boolean => this.answer() !== undefined && this.failure() === undefined;
  readonly value = (): AttemptDetail | undefined =>
    this.failure() === undefined ? this.answer() : undefined;
  readonly isLoading = (): boolean => this.loading();
  readonly error = (): unknown => this.failure();
  asRef(): HttpResourceRef<AttemptDetail | undefined> {
    return this as unknown as HttpResourceRef<AttemptDetail | undefined>;
  }
}

const attemptDetail = (overrides: Partial<AttemptDetail> = {}): AttemptDetail => ({
  id: ATTEMPT,
  practicalChallengeId: CHALLENGE,
  challengeTitle: 'Reto',
  statement: 'Consigna',
  challengeRepositoryUrl: null,
  challengeVersionCommitSha: null,
  status: AttemptStatus.Started,
  resolutionMode: ResolutionMode.Workspace,
  creationDatetime: '2026-10-14T12:00:00Z',
  ...overrides,
});

@Component({ selector: 'app-attempt-launch-page', template: 'launch page' })
class LaunchPageStub {
  readonly starting = input(false);
  readonly automaticStart = input(false);
  readonly attemptId = input<string>();
  readonly attemptResource = input<unknown>();
  readonly challengeResource = input<unknown>();
}

describe('AttemptEntryComponent', () => {
  let fixture: ComponentFixture<AttemptEntryComponent>;
  let http: HttpTestingController;
  let navigate: MockInstance<Router['navigate']>;
  let attempt: FakeAttemptResource;

  const open = (attemptId: string | undefined = ATTEMPT, detail?: AttemptDetail): void => {
    attempt = new FakeAttemptResource();
    attempt.answer.set(detail);
    fixture = TestBed.createComponent(AttemptEntryComponent);
    fixture.componentRef.setInput('attemptId', attemptId);
    fixture.componentRef.setInput('attemptResource', attempt.asRef());
    fixture.detectChanges();
  };
  const settle = async (): Promise<void> => {
    for (let round = 0; round < 3; round++) {
      fixture.detectChanges();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  };
  const answerAttempt = async (): Promise<void> => {
    attempt.answer.set(attemptDetail());
    await settle();
  };
  const answerChallenge = async (type: string): Promise<void> => {
    http.expectOne(CHALLENGE_URL).flush({ id: CHALLENGE, title: 'Reto', type });
    await settle();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AttemptEntryComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideRouter([]),
      ],
    });
    TestBed.overrideComponent(AttemptEntryComponent, {
      remove: { imports: [AttemptLaunchPageComponent] },
      add: { imports: [LaunchPageStub] },
    });
    http = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('opens the launch page at once for an attempt the preparing screen handed over', async () => {
    const handoff = TestBed.inject(PracticalLaunchHandoff);
    handoff.begin(CHALLENGE, { retry: vi.fn(), leave: vi.fn() });
    handoff.finish(ATTEMPT);
    open();

    // Before any read: the Motor can answer before the preparing screen read the type.
    expect(textOf(fixture)).toContain('launch page');
    await answerAttempt();
    await answerChallenge(ChallengeType.AlgorithmsWithAutomaticTests);
    expect(textOf(fixture)).toContain('launch page');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('still sends a handed-over Sokoban attempt to its game once the type is read', async () => {
    const handoff = TestBed.inject(PracticalLaunchHandoff);
    handoff.begin(CHALLENGE, { retry: vi.fn(), leave: vi.fn() });
    handoff.finish(ATTEMPT);
    open();
    await answerAttempt();
    await answerChallenge(ChallengeType.SokobanCodeGates);

    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/sokoban', CHALLENGE], {
      replaceUrl: true,
    });
  });

  it('waits for the reads when the preparing screen read another kind of challenge', async () => {
    const handoff = TestBed.inject(PracticalLaunchHandoff);
    TestBed.inject(LaunchWizardProgressService).markType(CHALLENGE, false);
    handoff.begin(CHALLENGE, { retry: vi.fn(), leave: vi.fn() });
    handoff.finish(ATTEMPT);
    open();

    expect(textOf(fixture)).not.toContain('launch page');
    await answerAttempt();
    await answerChallenge(ChallengeType.SokobanCodeGates);
    expect(navigate).toHaveBeenCalled();
  });

  it('still reads an attempt the preparing screen did not hand over', async () => {
    TestBed.inject(LaunchWizardProgressService).markType(CHALLENGE, true);
    open();
    expect(textOf(fixture)).not.toContain('launch page');
    await answerAttempt();
    await answerChallenge(ChallengeType.AlgorithmsWithAutomaticTests);
    expect(textOf(fixture)).toContain('launch page');
  });
  it('does not read the attempt the parent already read', async () => {
    open(ATTEMPT, attemptDetail());
    await answerChallenge(ChallengeType.AlgorithmsWithAutomaticTests);

    expect(textOf(fixture)).toContain('launch page');
    http.expectNone(ATTEMPT_URL);
  });

  it('keeps the launch component while the real attempt and its type load', async () => {
    attempt = new FakeAttemptResource();
    attempt.loading.set(true);
    fixture = TestBed.createComponent(AttemptEntryComponent);
    fixture.componentRef.setInput('starting', true);
    fixture.componentRef.setInput('keepLaunch', true);
    fixture.componentRef.setInput('attemptResource', attempt.asRef());
    fixture.detectChanges();
    const launch = elementOf(fixture).querySelector('app-attempt-launch-page');
    expect(launch).not.toBeNull();
    fixture.componentRef.setInput('starting', false);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
    attempt.loading.set(false);
    attempt.answer.set(attemptDetail());
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('app-attempt-launch-page')).toBe(launch);
    await answerChallenge(ChallengeType.AlgorithmsWithAutomaticTests);
    expect(elementOf(fixture).querySelector('app-attempt-launch-page')).toBe(launch);
  });

  it('sends a Sokoban attempt to the browser game, replacing the entry in the history', async () => {
    open(ATTEMPT, attemptDetail());
    await answerChallenge(ChallengeType.SokobanCodeGates);

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/sokoban', CHALLENGE], {
      replaceUrl: true,
    });
    expect(textOf(fixture)).not.toContain('launch page');
  });

  it('does not create the launch page for Sokoban while the game opens', async () => {
    open(ATTEMPT, attemptDetail());
    await answerChallenge(ChallengeType.SokobanCodeGates);

    expect(elementOf(fixture).querySelector('app-attempt-launch-page')).toBeNull();
    http.expectNone(req => req.url.includes('/assessment/'));
  });

  for (const type of Object.values(ChallengeType).filter(
    value => value !== ChallengeType.SokobanCodeGates,
  )) {
    it(`keeps the launch page, without redirecting, for ${type}`, async () => {
      open(ATTEMPT, attemptDetail());
      await answerChallenge(type);

      expect(navigate).not.toHaveBeenCalled();
      expect(textOf(fixture)).toContain('launch page');
    });
  }

  it('waits for the type before showing the launch page', () => {
    open(ATTEMPT, attemptDetail());

    expect(textOf(fixture)).not.toContain('launch page');
    expect(navigate).not.toHaveBeenCalled();
    http
      .expectOne(CHALLENGE_URL)
      .flush({ id: CHALLENGE, type: ChallengeType.AlgorithmsWithAutomaticTests });
  });

  it('keeps the launch page when the attempt cannot be read', async () => {
    attempt = new FakeAttemptResource();
    attempt.failure.set(new Error('boom'));
    fixture = TestBed.createComponent(AttemptEntryComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
    fixture.componentRef.setInput('attemptResource', attempt.asRef());
    fixture.detectChanges();
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(textOf(fixture)).toContain('launch page');
  });

  it('keeps the launch page when the challenge cannot be read', async () => {
    open(ATTEMPT, attemptDetail());
    http.expectOne(CHALLENGE_URL).flush({}, { status: 403, statusText: 'No' });
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(textOf(fixture)).toContain('launch page');
  });

  it('keeps the launch page when the attempt names no challenge', async () => {
    open(ATTEMPT, attemptDetail({ practicalChallengeId: '' }));
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(textOf(fixture)).toContain('launch page');
    http.expectNone(req => req.url.includes('/challenges/'));
  });

  it('keeps the launch page, reading nothing, for an invalid attempt id', async () => {
    open('../x', attemptDetail());
    await settle();

    http.expectNone(() => true);
    expect(textOf(fixture)).toContain('launch page');
  });

  it('shows the launch page when the redirect does not happen', async () => {
    navigate.mockResolvedValue(false);
    open(ATTEMPT, attemptDetail());
    await answerChallenge(ChallengeType.SokobanCodeGates);
    await settle();

    expect(textOf(fixture)).toContain('launch page');
  });
});

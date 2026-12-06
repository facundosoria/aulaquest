import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Location } from '@angular/common';
import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NavigationStart, Router } from '@angular/router';
import { Subject, of } from 'rxjs';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { authInterceptor } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { AuthService } from '../../../../core/auth/auth.service';
import { ToastService } from '../../../../core/services/toast.service';
import { HttpGenericService } from '../../../../core/http';
import { PracticalLaunchHandoff } from '../../../challenges/practical-challenges/data-access/practical-launch-handoff';
import { readAttemptItems } from '../../../accounting/data-access/attempt-items';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { OpenAttemptCommand } from './challenge-attempt.models';
import {
  AUTO_RETRY_INTERVAL_MS,
  ChallengeAttemptService,
  GATE_PRECHECK_TIMEOUT_MS,
  MAX_AUTO_RETRY_WINDOW_MS,
} from './challenge-attempt.service';
import {
  ChallengeEntryItemsService,
  type EntryItem,
  type EntryItems,
} from './challenge-entry-items.service';

describe('ChallengeAttemptService · gate pre-check + Motor attempt', () => {
  let service: ChallengeAttemptService;
  let httpTesting: HttpTestingController;
  let navigate: ReturnType<typeof vi.fn>;
  let navigationEvents: Subject<NavigationStart>;
  let locationBack: ReturnType<typeof vi.fn>;
  let toastInfo: ReturnType<typeof vi.fn>;
  let toastError: ReturnType<typeof vi.fn>;
  let clearLocalSession: ReturnType<typeof vi.fn>;
  let currentUserSignal: WritableSignal<{ id: string } | null>;
  let entryItems: ReturnType<typeof vi.fn>;
  let hasOpenAttempt: ReturnType<typeof vi.fn>;
  /** What the balances of the student say; `undefined` while they have not loaded. */
  let balances:
    { courses: { courseId: string; lives: number; reservedLives?: number }[] } | undefined;
  /** Whether the balances resource ended in error. */
  let balancesFailed: boolean;

  const command: OpenAttemptCommand = {
    courseId: 'c-1',
    nodeId: 'n-1',
    challengeId: 'chal-1',
    nodeType: 'practical-challenge',
    sectionId: 's-1',
    livesPolicy: undefined,
  };

  beforeEach(() => {
    navigate = vi.fn().mockResolvedValue(true);
    navigationEvents = new Subject<NavigationStart>();
    locationBack = vi.fn();
    toastInfo = vi.fn();
    toastError = vi.fn();
    clearLocalSession = vi.fn();
    currentUserSignal = signal<{ id: string } | null>({ id: 'stu-1' });
    entryItems = vi.fn().mockReturnValue(of({ items: [], blocked: [] }));
    hasOpenAttempt = vi.fn().mockReturnValue(of(false));
    balances = undefined;
    balancesFailed = false;
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        ChallengeAttemptService,
        {
          provide: AuthService,
          useValue: { currentUser: currentUserSignal, clearLocalSession },
        },
        { provide: ToastService, useValue: { info: toastInfo, error: toastError } },
        {
          provide: AccountingService,
          useValue: {
            userAccounting: {
              hasValue: (): boolean => !balancesFailed && balances !== undefined,
              // Like a resource in error, `value()` throws when the balances failed.
              value: (): typeof balances => {
                if (balancesFailed) throw new Error('balances failed');
                return balances;
              },
            },
          },
        },
        { provide: Router, useValue: { navigate, events: navigationEvents } },
        { provide: Location, useValue: { back: locationBack } },
        {
          provide: ChallengeEntryItemsService,
          useValue: { forChallenge: entryItems, hasOpenAttempt },
        },
      ],
    });

    service = TestBed.inject(ChallengeAttemptService);
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpTesting.verify();
  });

  /**
   * Answers the gate read next to the items, before the entry question, as eligible: the tests
   * that care about the gate answer the one read again when the student confirms.
   */
  function passPrecheck(): void {
    // Only the read before the question: a gate asked once the attempt is opening is the test's.
    if (!service.checkingEntry()) return;
    for (const gate of httpTesting.match(req => req.url.endsWith('/eligibility'))) {
      gate.flush({
        data: { eligible: true, reason: null, challenge_id: null, attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
    }
  }

  /** Opens a node and answers the entry question, as the student does on every challenge. */
  function openConfirmed(target: OpenAttemptCommand): void {
    service.open(target);
    passPrecheck();
    service.confirmEntry();
  }

  // HU-48, T-31.6: the student pre-check, with no student id in the path (it comes from the token).
  const gateUrl = '/api/roadmap/courses/c-1/nodes/n-1/eligibility';
  const theoretical: OpenAttemptCommand = { ...command, nodeType: 'theoretical-challenge' };

  it('asks the gate first and creates the attempt with the gate attempt_type in snake_case', async () => {
    openConfirmed(command);

    const gate = httpTesting.expectOne(gateUrl);
    expect(gate.request.method).toBe('GET');
    gate.flush({
      data: { eligible: true, reason: null, challenge_id: 'chal-9', attempt_type: 'LIVES' },
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });

    const attempt = httpTesting.expectOne('/api/engine-challenge/challenges/chal-9/intentos');
    expect(attempt.request.method).toBe('POST');
    expect(attempt.request.body).toEqual({
      course_id: 'c-1',
      node_id: 'n-1',
      attempt_type: 'LIVES',
    });
    attempt.flush({ attempt_id: 'att-1', challenge_id: 'chal-9', status: 'IN_PROGRESS' });

    await Promise.resolve();
    await Promise.resolve();
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'att-1'], {
      queryParams: { desafioId: 'chal-9', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
      replaceUrl: true,
    });
    expect(service.opening()).toBe(false);
    expect(toastInfo).not.toHaveBeenCalled();
  });

  it('navigates by the persisted pending identity before the repository is ready', async () => {
    openConfirmed(command);

    httpTesting.expectOne(gateUrl).flush({
      data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });
    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush({
      attempt_id: 'att-pending',
      challenge_id: 'chal-1',
      status: 'PROVISIONING',
      provisioning_phase: 'PREPARING_WORKSPACE',
      started_at: null,
      expires_at: null,
      reserved_items: [],
    });

    // The screen opens the real pending attempt; the pairing code is requested there, while the
    // repository keeps being prepared by Practical.
    await Promise.resolve();
    await Promise.resolve();
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'att-pending'], {
      queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
      replaceUrl: true,
    });
    expect(service.opening()).toBe(false);
    expect(toastInfo).not.toHaveBeenCalled();
  });

  describe('entering with equipped items', () => {
    const shield: EntryItem = {
      itemInstanceId: 'inst-1',
      itemName: 'Escudo',
      itemEffect: 'ABSORB_FAILURE',
      art: { kind: 'shield', tier: 1 },
    };

    it('asks the student first and creates nothing while the question is open', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));

      service.open(command);
      passPrecheck();

      expect(entryItems).toHaveBeenCalledWith('c-1', 'chal-1', 'practical-challenge', {
        nodeId: 'n-1',
        exam: false,
        nodeEffects: undefined,
        itemsAllowed: undefined,
      });
      expect(service.entryConfirmation()).toEqual({
        command,
        items: [shield],
        blocked: [],
        otherRow: [],
        row: 'PRACTICAL',
        acceptsItems: true,
        exact: false,
      });
      expect(service.isLocked('n-1')).toBe(true);
      httpTesting.expectNone(gateUrl);
      expect(navigate).not.toHaveBeenCalled();
    });

    it('names the items in another row and the row of a theoretical challenge (issue #2436)', () => {
      entryItems.mockReturnValue(of({ items: [], blocked: [], otherRow: [shield] }));

      service.open(theoretical);
      passPrecheck();

      expect(service.entryConfirmation()?.otherRow).toEqual([shield]);
      expect(service.entryConfirmation()?.row).toBe('THEORETICAL');
    });

    it('opens the attempt once the student confirms', async () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));
      service.open(command);
      passPrecheck();

      service.confirmEntry();

      expect(service.entryConfirmation()).toBeNull();
      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
      httpTesting
        .expectOne('/api/engine-challenge/challenges/chal-1/intentos')
        .flush({ attempt_id: 'att-7', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
      await Promise.resolve();
      await Promise.resolve();
      expect(navigate).toHaveBeenCalledWith(
        ['/challenges/practical/attempts', 'att-7'],
        expect.objectContaining({ replaceUrl: true }),
      );
      // The attempt's screen shows the items the student agreed to.
      expect(readAttemptItems('att-7')).toEqual({
        items: [{ id: 'inst-1', name: 'Escudo', art: { kind: 'shield', tier: 1 } }],
        courseId: 'c-1',
        challengeId: 'chal-1',
      });
      sessionStorage.clear();
    });

    it('keeps the items the Motor reserved, not the ones the student was shown', () => {
      const potion: EntryItem = { ...shield, itemInstanceId: 'inst-2', itemName: 'Poción' };
      entryItems.mockReturnValue(of({ items: [shield, potion], blocked: [] }));
      service.open(command);
      passPrecheck();

      service.confirmEntry();
      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
      httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush({
        attempt_id: 'att-7',
        challenge_id: 'chal-1',
        status: 'STARTED',
        reserved_items: [{ item_instance_id: 'inst-2', item_effect: 'BOOST_XP' }],
      });

      expect(readAttemptItems('att-7')?.items).toEqual([
        { id: 'inst-2', name: 'Poción', art: { kind: 'shield', tier: 1 } },
      ]);
      sessionStorage.clear();
    });

    it('keeps only the Engine challenge id when the Motor reserved no item', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));
      service.open(command);
      passPrecheck();

      service.confirmEntry();
      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
      httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush({
        attempt_id: 'att-7',
        challenge_id: 'chal-1',
        status: 'STARTED',
        reserved_items: [],
      });

      expect(readAttemptItems('att-7')).toEqual({
        items: [],
        courseId: 'c-1',
        challengeId: 'chal-1',
      });
      sessionStorage.clear();
    });

    it('keeps the items the student entered with while the attempt is pending', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));
      service.open(command);
      passPrecheck();

      service.confirmEntry();
      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
      httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush({
        attempt_id: 'att-pending',
        challenge_id: 'chal-1',
        status: 'PROVISIONING',
        provisioning_phase: 'PREPARING_WORKSPACE',
        started_at: null,
        expires_at: null,
        reserved_items: [],
      });

      // Preparation reserved nothing, but the student did enter with these items: the attempt
      // screen reads their live state (still equipped, reserved later) from Accounting.
      expect(readAttemptItems('att-pending')?.items).toEqual([
        { id: 'inst-1', name: 'Escudo', art: { kind: 'shield', tier: 1 } },
      ]);
      sessionStorage.clear();
    });

    it('keeps the Engine challenge id even when the pending attempt has no items', () => {
      entryItems.mockReturnValue(of({ items: [], blocked: [] }));
      service.open(command);
      passPrecheck();

      service.confirmEntry();
      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
      httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush({
        attempt_id: 'att-pending-empty',
        challenge_id: 'chal-1',
        status: 'PROVISIONING',
        provisioning_phase: 'PREPARING_WORKSPACE',
        started_at: null,
        expires_at: null,
        reserved_items: [],
      });

      // The launch page reads the Engine challenge id from this entry after a reload; it must
      // exist even when the student entered with no items.
      expect(readAttemptItems('att-pending-empty')).toEqual({
        items: [],
        courseId: 'c-1',
        challengeId: 'chal-1',
      });
      sessionStorage.clear();
    });

    it('resumes an open attempt without asking, keeping what the Motor reserved then', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));
      hasOpenAttempt.mockReturnValue(of(true));

      service.open(command);

      expect(hasOpenAttempt).toHaveBeenCalledWith('c-1', 'chal-1');
      expect(service.entryConfirmation()).toBeNull();
      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
      httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush({
        attempt_id: 'att-7',
        challenge_id: 'chal-1',
        status: 'STARTED',
        reserved_items: [{ item_instance_id: 'inst-9', item_effect: 'ABSORB_FAILURE' }],
      });

      // Not the equipped shield the student would have been shown: the one reserved before.
      expect(readAttemptItems('att-7')?.items).toEqual([{ id: 'inst-9', name: '' }]);
      sessionStorage.clear();
    });

    it('says a refusal already known instead of opening the attempt to resume', () => {
      const entering = vi.fn();
      hasOpenAttempt.mockReturnValue(of(true));

      service.open({ ...command, entering });
      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: false, reason: 'no_lives', challenge_id: null, attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });

      // No preparing screen opened only to be left at once.
      expect(entering).not.toHaveBeenCalled();
      expect(navigate).not.toHaveBeenCalled();
      expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('vidas'));
      expect(service.opening()).toBe(false);
      httpTesting.expectNone('/api/engine-challenge/challenges/chal-1/intentos');
    });

    it('passes on that the items could not be read, instead of saying there are none', () => {
      entryItems.mockReturnValue(of(null));

      service.open(theoretical);
      passPrecheck();

      expect(service.entryConfirmation()).toEqual({
        command: theoretical,
        items: null,
        blocked: [],
        otherRow: [],
        row: 'THEORETICAL',
        acceptsItems: true,
        exact: false,
      });
      expect(service.entryConfirmationItems()).toBeNull();
    });

    it('names only the items an exam takes', () => {
      service.open({ ...command, isExam: true });
      passPrecheck();

      expect(entryItems).toHaveBeenCalledWith('c-1', 'chal-1', 'practical-challenge', {
        nodeId: 'n-1',
        exam: true,
        nodeEffects: undefined,
        itemsAllowed: undefined,
      });
    });

    it('reads the items with the effects the node allows and keeps the ones it blocks', () => {
      entryItems.mockReturnValue(of({ items: [], blocked: [shield] }));

      service.open({ ...command, allowedItemEffects: ['BOOST_XP'] });
      passPrecheck();

      expect(entryItems).toHaveBeenCalledWith('c-1', 'chal-1', 'practical-challenge', {
        nodeId: 'n-1',
        exam: false,
        nodeEffects: ['BOOST_XP'],
        itemsAllowed: undefined,
      });
      expect(service.entryConfirmationItems()).toEqual([]);
      expect(service.entryConfirmationBlocked()).toEqual([shield]);
    });

    it('runs what the screen records for the attempt only once the student enters', () => {
      const entering = vi.fn();
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));

      service.open({ ...theoretical, entering });
      passPrecheck();
      service.cancelEntry();
      expect(entering).not.toHaveBeenCalled();

      service.open({ ...theoretical, entering });
      passPrecheck();
      service.confirmEntry();
      expect(entering).toHaveBeenCalledTimes(1);
      httpTesting.expectOne(gateUrl);
    });

    it('drops only the question of the screen that leaves', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));
      const asked = { ...theoretical };
      service.open(asked);
      passPrecheck();

      service.cancelEntry({ ...theoretical });
      expect(service.entryConfirmation()?.command).toBe(asked);

      service.cancelEntry(asked);
      expect(service.entryConfirmation()).toBeNull();
    });

    it('asks the attempt without the items when the student enters without them', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));
      service.open(command);
      passPrecheck();

      service.enterWithoutItems(command);

      expect(service.entryConfirmation()).toBeNull();
      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
      const attempt = httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos');
      // The Motor reserves the equipped items unless the opening says not to use them.
      expect(attempt.request.body).toEqual({
        course_id: 'c-1',
        node_id: 'n-1',
        attempt_type: 'NORMAL',
        use_items: false,
      });
      attempt.flush({ attempt_id: 'att-8', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
    });

    it('asks the attempt with the default item use when the student enters with the items', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));
      service.open(command);
      passPrecheck();

      service.confirmEntry();

      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
      const attempt = httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos');
      expect(attempt.request.body).toEqual({
        course_id: 'c-1',
        node_id: 'n-1',
        attempt_type: 'NORMAL',
      });
      attempt.flush({ attempt_id: 'att-9', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
    });

    it('answers only the question of the screen that enters without items', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));
      const asked = { ...theoretical };
      service.open(asked);
      passPrecheck();

      service.enterWithoutItems({ ...theoretical });
      expect(service.entryConfirmation()?.command).toBe(asked);
      httpTesting.expectNone(gateUrl);
    });

    it('asks for nothing when the student cancels, and a new click asks again', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));
      service.open(theoretical);
      passPrecheck();

      service.cancelEntry();

      expect(service.entryConfirmation()).toBeNull();
      expect(service.isLocked('n-1')).toBe(false);
      httpTesting.expectNone(gateUrl);
      service.open(theoretical);
      passPrecheck();
      expect(service.entryConfirmation()?.command).toEqual(theoretical);
    });

    it('ignores a second click while the items are still being read', () => {
      const reading = new Subject<EntryItems>();
      entryItems.mockReturnValue(reading);

      service.open(command);
      service.open(command);
      passPrecheck();
      expect(entryItems).toHaveBeenCalledTimes(1);
      expect(service.isLocked('n-1')).toBe(true);
      expect(service.checkingEntry()).toBe(true);

      reading.next({ items: [], blocked: [], otherRow: [], acceptsItems: true, exact: false });
      reading.complete();
      httpTesting.expectNone(gateUrl);
      expect(service.checkingEntry()).toBe(false);
      expect(service.entryConfirmation()).toEqual({
        command,
        items: [],
        blocked: [],
        otherRow: [],
        row: 'PRACTICAL',
        acceptsItems: true,
        exact: false,
      });
    });

    it('opens nothing when the student leaves while an open attempt is being looked for', () => {
      const looking = new Subject<boolean>();
      hasOpenAttempt.mockReturnValue(looking);
      service.open(command);
      passPrecheck();

      // The screen that asked is left before the answer arrives.
      service.cancelEntry();
      looking.next(true);
      looking.complete();

      httpTesting.expectNone(gateUrl);
      expect(service.opening()).toBe(false);
      expect(service.isLocked('n-1')).toBe(false);
    });

    it('says the gate refusal instead of asking, when the gate already refuses on the click', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [], acceptsItems: true }));
      service.open(command);

      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: false, reason: 'no_lives', challenge_id: null, attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });

      // No question to confirm only to be refused after it: the reason is said right away.
      expect(service.entryConfirmation()).toBeNull();
      expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('vidas'));
      expect(service.isLocked('n-1')).toBe(false);
      httpTesting.expectNone('/api/engine-challenge/challenges/chal-1/intentos');
    });

    it('does not ask about a recovery node whose gate cannot be read on the click', () => {
      service.open({ ...command, livesPolicy: 'RECOVERY' });

      httpTesting
        .expectOne(gateUrl)
        .flush(
          { type: 'about:blank', title: 'Forbidden', status: 403 },
          { status: 403, statusText: 'Forbidden' },
        );

      expect(service.entryConfirmation()).toBeNull();
      expect(toastError).toHaveBeenCalled();
    });

    it('asks as usual when the gate cannot be read on the click, and reads it again to open', () => {
      service.open(command);
      httpTesting
        .expectOne(gateUrl)
        .flush(
          { type: 'about:blank', title: 'Unavailable', status: 503 },
          { status: 503, statusText: 'Unavailable' },
        );

      expect(service.entryConfirmation()).not.toBeNull();
      service.confirmEntry();
      // The student may have spent a while on the question: the gate is asked again.
      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
      httpTesting
        .expectOne('/api/engine-challenge/challenges/chal-1/intentos')
        .flush({ attempt_id: 'att-5', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
    });

    it('asks nothing when the student leaves while the items are being read', () => {
      const reading = new Subject<EntryItems>();
      entryItems.mockReturnValue(reading);
      service.open(command);
      passPrecheck();

      service.cancelEntry();
      reading.next({
        items: [shield],
        blocked: [],
        otherRow: [],
        acceptsItems: true,
        exact: false,
      });
      reading.complete();

      expect(service.entryConfirmation()).toBeNull();
      expect(service.isLocked('n-1')).toBe(false);
      service.open(command);
      expect(entryItems).toHaveBeenCalledTimes(2);
      // The items read of the new click was the finished one: its gate read is left unanswered.
      httpTesting.match(gateUrl);
    });

    it('asks even without items, and creates the attempt only once confirmed', () => {
      service.open(theoretical);
      passPrecheck();

      expect(service.entryConfirmation()).toEqual({
        command: theoretical,
        items: [],
        blocked: [],
        otherRow: [],
        row: 'THEORETICAL',
        acceptsItems: true,
        exact: false,
      });
      httpTesting.expectNone(gateUrl);
      expect(navigate).not.toHaveBeenCalled();

      service.confirmEntry();
      httpTesting.expectOne(gateUrl);
    });

    it('needs a session to confirm', () => {
      entryItems.mockReturnValue(of({ items: [shield], blocked: [] }));
      service.open(theoretical);
      passPrecheck();
      currentUserSignal.set(null);

      service.confirmEntry();

      expect(toastError).toHaveBeenCalled();
      httpTesting.expectNone(gateUrl);
    });
  });

  it('sends no way back to a unit when the command does not name one', async () => {
    openConfirmed({ ...command, sectionId: undefined });

    httpTesting.expectOne(gateUrl).flush({
      data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });
    httpTesting
      .expectOne('/api/engine-challenge/challenges/chal-1/intentos')
      .flush({ attempt_id: 'att-3', challenge_id: 'chal-1', status: 'IN_PROGRESS' });

    await Promise.resolve();
    await Promise.resolve();
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'att-3'], {
      queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1' },
      replaceUrl: true,
    });
  });

  it('shows the gate reason and never creates an attempt when the node is blocked', () => {
    openConfirmed(command);

    httpTesting.expectOne(gateUrl).flush({
      data: { eligible: false, reason: 'no_lives', challenge_id: 'chal-9', attempt_type: 'NORMAL' },
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });

    httpTesting.expectNone('/api/engine-challenge/challenges/chal-9/intentos');
    expect((navigate.mock.calls as [string[]][]).every(([route]) => route[1] === 'pending')).toBe(
      true,
    );
    expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('vidas'));
    expect(service.opening()).toBe(false);
  });

  describe('no lives while some are reserved by attempts waiting for their correction', () => {
    const blockByLives = (): void => {
      openConfirmed(command);
      httpTesting.expectOne(gateUrl).flush({
        data: {
          eligible: false,
          reason: 'no_lives',
          challenge_id: 'chal-9',
          attempt_type: 'NORMAL',
        },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });
    };

    it('says the lives are reserved, in the plural', () => {
      balances = { courses: [{ courseId: 'c-1', lives: 2, reservedLives: 2 }] };

      blockByLives();

      expect(toastInfo).toHaveBeenCalledWith(
        expect.stringContaining(
          'Tenés 2 vidas, pero 2 están reservadas por intentos que esperan corrección',
        ),
      );
    });

    it('says it in the singular when one life is left and one is held', () => {
      balances = { courses: [{ courseId: 'c-1', lives: 1, reservedLives: 1 }] };

      blockByLives();

      expect(toastInfo).toHaveBeenCalledWith(
        expect.stringContaining(
          'Tenés 1 vida, pero 1 está reservada por un intento que espera corrección',
        ),
      );
    });

    it('agrees each part on its own number', () => {
      balances = { courses: [{ courseId: 'c-1', lives: 2, reservedLives: 1 }] };

      blockByLives();

      expect(toastInfo).toHaveBeenCalledWith(
        expect.stringContaining(
          'Tenés 2 vidas, pero 1 está reservada por un intento que espera corrección',
        ),
      );
    });

    it('says the lives are reserved on the click too, before asking', () => {
      balances = { courses: [{ courseId: 'c-1', lives: 2, reservedLives: 2 }] };

      service.open(command);
      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: false, reason: 'no_lives', challenge_id: null, attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });

      expect(service.entryConfirmation()).toBeNull();
      expect(toastInfo).toHaveBeenCalledWith(
        expect.stringContaining(
          'Tenés 2 vidas, pero 2 están reservadas por intentos que esperan corrección',
        ),
      );
    });

    it('keeps the plain sentence when no life is reserved', () => {
      balances = { courses: [{ courseId: 'c-1', lives: 0, reservedLives: 0 }] };

      blockByLives();

      expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('No tenés vidas disponibles'));
    });

    it('keeps the plain sentence while the balances have not loaded', () => {
      balances = undefined;

      blockByLives();

      expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('No tenés vidas disponibles'));
    });

    it('keeps the plain sentence when the balances ended in error, instead of failing', () => {
      balancesFailed = true;

      blockByLives();

      expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('No tenés vidas disponibles'));
    });

    it('keeps the plain sentence when the course has no balance', () => {
      balances = { courses: [{ courseId: 'other', lives: 2, reservedLives: 2 }] };

      blockByLives();

      expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('No tenés vidas disponibles'));
    });
  });

  it('HU-48 CA1: shows «contenido no leído» and never calls the Motor', () => {
    openConfirmed(command);

    httpTesting.expectOne(gateUrl).flush({
      data: {
        eligible: false,
        reason: 'content_not_read',
        challenge_id: 'chal-1',
        attempt_type: 'NORMAL',
      },
      success: true,
      timestamp: '2026-10-16T00:00:00Z',
    });

    httpTesting.expectNone('/api/engine-challenge/challenges/chal-1/intentos');
    expect(toastInfo).toHaveBeenCalledWith(
      expect.stringContaining('Te falta leer el material obligatorio'),
    );
    expect((navigate.mock.calls as [string[]][]).every(([route]) => route[1] === 'pending')).toBe(
      true,
    );
  });

  it('HU-48 CA2: asks with the student session, without the student id in the path', async () => {
    openConfirmed(command);

    const gate = httpTesting.expectOne(gateUrl);
    expect(gate.request.method).toBe('GET');
    expect(gate.request.url).not.toContain('stu-1');
    gate.flush({
      data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
      success: true,
      timestamp: '2026-10-16T00:00:00Z',
    });

    const attempt = httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos');
    expect(attempt.request.body).toEqual({
      course_id: 'c-1',
      node_id: 'n-1',
      attempt_type: 'NORMAL',
    });
    attempt.flush({ attempt_id: 'att-7', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
    await Promise.resolve();
    await Promise.resolve();
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'att-7'], {
      queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
      replaceUrl: true,
    });
  });

  it('HU-48 CA3: a recovery node the gate enables opens with attempt_type LIVES', () => {
    openConfirmed({ ...command, livesPolicy: 'RECOVERY' });

    httpTesting.expectOne(gateUrl).flush({
      data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'LIVES' },
      success: true,
      timestamp: '2026-10-16T00:00:00Z',
    });

    const attempt = httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos');
    expect(attempt.request.body).toEqual({
      course_id: 'c-1',
      node_id: 'n-1',
      attempt_type: 'LIVES',
    });
    attempt.flush({ attempt_id: 'att-8', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
    expect(navigate).toHaveBeenCalled();
  });

  it('a recovery node the gate blocks for having lives never opens the launch screen', () => {
    openConfirmed({ ...command, livesPolicy: 'RECOVERY' });

    httpTesting.expectOne(gateUrl).flush({
      data: {
        eligible: false,
        reason: 'lives_available',
        challenge_id: 'chal-1',
        attempt_type: 'LIVES',
      },
      success: true,
      timestamp: '2026-10-16T00:00:00Z',
    });

    httpTesting.expectNone('/api/engine-challenge/challenges/chal-1/intentos');
    expect(navigate).not.toHaveBeenCalled();
    expect(toastInfo).toHaveBeenCalled();
  });

  it('a recovery node is never asked for when its gate cannot be consulted', () => {
    openConfirmed({ ...command, livesPolicy: 'RECOVERY' });

    httpTesting
      .expectOne(gateUrl)
      .flush(
        { type: 'about:blank', title: 'Forbidden', status: 403 },
        { status: 403, statusText: 'Forbidden' },
      );

    httpTesting.expectNone('/api/engine-challenge/challenges/chal-1/intentos');
    expect(navigate).not.toHaveBeenCalled();
    expect(toastError).toHaveBeenCalled();
  });

  it('a pre-check it cannot consult shows no global error before the Motor decides', () => {
    openConfirmed(command);

    httpTesting
      .expectOne(gateUrl)
      .flush(
        { type: '/errors/route-not-found', title: 'Not Found', status: 404 },
        { status: 404, statusText: 'Not Found' },
      );

    expect(toastError).not.toHaveBeenCalled();
    httpTesting
      .expectOne('/api/engine-challenge/challenges/chal-1/intentos')
      .flush({ attempt_id: 'att-9', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
    expect(navigate).toHaveBeenCalled();
  });

  it('skips a gate it cannot evaluate and lets the Motor decide, keeping the node challenge', async () => {
    openConfirmed(command);

    httpTesting
      .expectOne(gateUrl)
      .flush(
        { type: 'about:blank', title: 'Forbidden', status: 403 },
        { status: 403, statusText: 'Forbidden' },
      );

    const attempt = httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos');
    expect(attempt.request.body).toEqual({
      course_id: 'c-1',
      node_id: 'n-1',
      attempt_type: 'NORMAL',
    });
    attempt.flush({ attempt_id: 'att-2', challenge_id: 'chal-1', status: 'IN_PROGRESS' });

    await Promise.resolve();
    await Promise.resolve();
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'att-2'], {
      queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
      replaceUrl: true,
    });
  });

  it.each([
    ['LLM', 'LLM'],
    ['STANDARD', 'NORMAL'],
  ] as const)(
    'derives the attempt_type from a %s node when the gate cannot be evaluated',
    (livesPolicy, attemptType) => {
      openConfirmed({ ...command, livesPolicy });

      httpTesting
        .expectOne(gateUrl)
        .flush(
          { type: 'about:blank', title: 'Forbidden', status: 403 },
          { status: 403, statusText: 'Forbidden' },
        );

      const attempt = httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos');
      expect(attempt.request.body).toEqual({
        course_id: 'c-1',
        node_id: 'n-1',
        attempt_type: attemptType,
      });
      attempt.flush({ attempt_id: 'att-5', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
    },
  );

  it('keeps the gate attempt_type over the node lives policy when the gate answers', () => {
    openConfirmed({ ...command, livesPolicy: 'RECOVERY' });

    httpTesting.expectOne(gateUrl).flush({
      data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });

    const attempt = httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos');
    expect(attempt.request.body).toEqual({
      course_id: 'c-1',
      node_id: 'n-1',
      attempt_type: 'NORMAL',
    });
    attempt.flush({ attempt_id: 'att-6', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
  });

  it('keeps the session and opens the attempt when the gate returns not-authenticated', async () => {
    openConfirmed(command);

    httpTesting
      .expectOne(gateUrl)
      .flush(
        { type: '/errors/not-authenticated', title: 'Not Authenticated', status: 401 },
        { status: 401, statusText: 'Unauthorized' },
      );

    expect(clearLocalSession).not.toHaveBeenCalled();
    expect((navigate.mock.calls as [string[]][]).every(([route]) => route[1] === 'pending')).toBe(
      true,
    );

    httpTesting
      .expectOne('/api/engine-challenge/challenges/chal-1/intentos')
      .flush({ attempt_id: 'att-401', challenge_id: 'chal-1', status: 'IN_PROGRESS' });

    await Promise.resolve();
    await Promise.resolve();
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'att-401'], {
      queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
      replaceUrl: true,
    });
    expect(service.opening()).toBe(false);
  });

  it('never lets a second click open a second attempt while the round-trip is in flight', () => {
    openConfirmed(command);
    openConfirmed(command);

    httpTesting.expectOne(gateUrl).flush({
      data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });

    httpTesting
      .expectOne('/api/engine-challenge/challenges/chal-1/intentos')
      .flush({ attempt_id: 'att-3', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
  });

  it('maps an unknown gate reason to the generic message instead of breaking', () => {
    openConfirmed(command);

    httpTesting.expectOne(gateUrl).flush({
      data: {
        eligible: false,
        reason: 'brand_new_reason',
        challenge_id: null,
        attempt_type: 'NORMAL',
      },
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });

    httpTesting.expectNone('/api/engine-challenge/challenges/chal-1/intentos');
    expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('No disponible'));
  });

  it('uses the logged-in student id for different students (T-14.1)', async () => {
    currentUserSignal.set({ id: 'stu-alpha' });
    openConfirmed(command);

    const gateAlpha = httpTesting.expectOne(gateUrl);
    gateAlpha.flush({
      data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });
    httpTesting
      .expectOne('/api/engine-challenge/challenges/chal-1/intentos')
      .flush({ attempt_id: 'att-alpha', challenge_id: 'chal-1', status: 'IN_PROGRESS' });

    await Promise.resolve();
    await Promise.resolve();
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'att-alpha'], {
      queryParams: {
        desafioId: 'chal-1',
        alumnoId: 'stu-alpha',
        courseId: 'c-1',
        sectionId: 's-1',
      },
      replaceUrl: true,
    });

    await new Promise<void>(resolve => setTimeout(resolve, 0));
    currentUserSignal.set({ id: 'stu-beta' });
    openConfirmed(command);

    const gateBeta = httpTesting.expectOne(gateUrl);
    gateBeta.flush({
      data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });
    httpTesting
      .expectOne('/api/engine-challenge/challenges/chal-1/intentos')
      .flush({ attempt_id: 'att-beta', challenge_id: 'chal-1', status: 'IN_PROGRESS' });

    await Promise.resolve();
    await Promise.resolve();
    await new Promise<void>(resolve => setTimeout(resolve, 0));
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'att-beta'], {
      queryParams: {
        desafioId: 'chal-1',
        alumnoId: 'stu-beta',
        courseId: 'c-1',
        sectionId: 's-1',
      },
      replaceUrl: true,
    });
  });

  it('refuses to open an attempt without a session and announces error via ToastService (T-14.1)', () => {
    currentUserSignal.set(null);
    openConfirmed(command);

    expect(toastError).toHaveBeenCalledWith(expect.stringContaining('Iniciá sesión'));
    httpTesting.expectNone(gateUrl);
    httpTesting.expectNone('/api/engine-challenge/challenges/chal-1/intentos');
    expect(navigate).not.toHaveBeenCalled();
    expect(service.opening()).toBe(false);
  });

  it.each([
    ['origin_unavailable', 'No pudimos verificar si podés entrar'],
    ['date_restricted', 'no está habilitado por fecha'],
    ['challenge_unavailable', 'ya no está disponible'],
  ])(
    'shows the %s gate reason in words instead of the generic one (HT-31, HT-32)',
    (reason, text) => {
      openConfirmed(command);

      httpTesting.expectOne(gateUrl).flush({
        data: { eligible: false, reason, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
        success: true,
        timestamp: '2026-10-16T00:00:00Z',
      });

      httpTesting.expectNone('/api/engine-challenge/challenges/chal-1/intentos');
      expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining(text));
      expect(toastInfo).not.toHaveBeenCalledWith(
        expect.stringContaining('No disponible por ahora'),
      );
    },
  );

  /** The student cannot read the gate (service only): the Motor's refusal brings the reason. */
  function skipTheGate(): void {
    httpTesting
      .expectOne(gateUrl)
      .flush(
        { type: 'about:blank', title: 'Forbidden', status: 403 },
        { status: 403, statusText: 'Forbidden' },
      );
  }

  const RESTRICTED_TOAST =
    'Este desafío está habilitado solo para algunos alumnos del curso. Si creés que es un error, consultá con tu profesor.';

  /** The Motor refuses the start as outside the audience (403, the code the front reads). */
  function refuseAsOutsideAudience(): void {
    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: '/errors/challenge-not-available-for-student',
        title: 'Challenge not available',
        status: 403,
        code: 'CHALLENGE_NOT_AVAILABLE_FOR_STUDENT',
      },
      { status: 403, statusText: 'Forbidden' },
    );
  }

  it('tells a start refused as outside the audience with the same notice on every screen', () => {
    openConfirmed(theoretical);
    skipTheGate();
    const errorsBeforeMotor = toastError.mock.calls.length;

    refuseAsOutsideAudience();

    expect(service.notAvailableFor()).toEqual({ challengeId: 'chal-1' });
    expect(toastInfo).toHaveBeenCalledWith(RESTRICTED_TOAST);
    expect(toastError.mock.calls.length).toBe(errorsBeforeMotor);
  });

  it('leaves the notice to the introduction when the command says it shows the refusal itself', () => {
    openConfirmed({ ...theoretical, silentRefusal: true });
    skipTheGate();

    refuseAsOutsideAudience();

    expect(service.notAvailableFor()).toEqual({ challengeId: 'chal-1' });
    expect(toastInfo).not.toHaveBeenCalledWith(RESTRICTED_TOAST);
  });

  it('shows the gate reason the Motor forwards on student-not-eligible, without a global toast', () => {
    openConfirmed(theoretical);
    skipTheGate();
    const errorsBeforeMotor = toastError.mock.calls.length;

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: '/errors/student-not-eligible',
        title: 'Student not eligible',
        status: 403,
        detail: 'The student is not eligible to start this challenge.',
        reason: 'origin_unavailable',
      },
      { status: 403, statusText: 'Forbidden' },
    );

    expect(toastInfo).toHaveBeenCalledWith(
      expect.stringContaining('No pudimos verificar si podés entrar'),
    );
    expect(toastError.mock.calls.length).toBe(errorsBeforeMotor);
    expect(navigate).not.toHaveBeenCalled();
    expect(service.opening()).toBe(false);
  });

  it('falls back to the generic reason when the Motor refusal brings none', () => {
    openConfirmed(theoretical);
    skipTheGate();

    httpTesting
      .expectOne('/api/engine-challenge/challenges/chal-1/intentos')
      .flush(
        { type: '/errors/student-not-eligible', title: 'Student not eligible', status: 403 },
        { status: 403, statusText: 'Forbidden' },
      );

    expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('No disponible por ahora'));
  });

  it('explains that no life is free when Accounting refuses the life at stake (#438)', () => {
    openConfirmed(theoretical);
    skipTheGate();

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: 'https://tpi.utn.frc/errors/accounting-reservation-rejected',
        title: 'Conflict',
        status: 409,
        detail: 'Accounting rejected the reservation for this attempt.',
        reason: 'INSUFFICIENT_LIVES',
      },
      { status: 409, statusText: 'Conflict' },
    );

    expect(toastError).toHaveBeenCalledWith(
      'Este intento arriesga una vida y no te queda ninguna libre. Vas a poder intentarlo de nuevo cuando tengas una vida libre.',
    );
    expect(navigate).not.toHaveBeenCalled();
    expect(service.opening()).toBe(false);
  });

  it('shows the insufficient-lives text even when the balances failed to load (#438)', () => {
    balancesFailed = true;
    openConfirmed(theoretical);
    skipTheGate();

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: 'https://tpi.utn.frc/errors/accounting-reservation-rejected',
        title: 'Conflict',
        status: 409,
        reason: 'INSUFFICIENT_LIVES',
      },
      { status: 409, statusText: 'Conflict' },
    );

    expect(toastError).toHaveBeenCalledWith(
      'Este intento arriesga una vida y no te queda ninguna libre. Vas a poder intentarlo de nuevo cuando tengas una vida libre.',
    );
  });

  it('keeps the generic message for any other Accounting refusal', () => {
    openConfirmed(theoretical);
    skipTheGate();

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: 'https://tpi.utn.frc/errors/accounting-reservation-rejected',
        title: 'Conflict',
        status: 409,
        reason: 'ACCOUNT_INACTIVE',
      },
      { status: 409, statusText: 'Conflict' },
    );

    expect(toastError).toHaveBeenCalledWith(
      'Ocurrió un problema al preparar tu intento. Intentá de nuevo en unos instantes.',
    );
  });

  it('tells the student to configure the Git provider named by the business code', () => {
    openConfirmed(theoretical);
    skipTheGate();

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: 'https://tpi.utn.frc/errors/student-git-not-configured',
        title: 'Unprocessable Entity',
        status: 422,
        code: 'PRACTICAL_STUDENT_GIT_NOT_CONFIGURED',
        params: { provider: 'github' },
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    expect(toastError).toHaveBeenLastCalledWith('Debés configurar tu cuenta de GitHub primero.');
    expect(navigate).not.toHaveBeenCalled();
    expect(service.opening()).toBe(false);
  });

  it('never shows a provider value the backend sends without validating it', () => {
    openConfirmed(theoretical);
    skipTheGate();

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: 'https://tpi.utn.frc/errors/student-git-not-configured',
        title: 'Unprocessable Entity',
        status: 422,
        code: 'PRACTICAL_STUDENT_GIT_NOT_CONFIGURED',
        params: { provider: '<script>evil</script>' },
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    expect(toastError).toHaveBeenLastCalledWith('Debés configurar tu cuenta de Git primero.');
    expect(toastError).not.toHaveBeenCalledWith(expect.stringContaining('script'));
  });

  it('falls back to Git when the provider is an inherited object key', () => {
    openConfirmed(theoretical);
    skipTheGate();

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: 'https://tpi.utn.frc/errors/student-git-not-configured',
        title: 'Unprocessable Entity',
        status: 422,
        code: 'PRACTICAL_STUDENT_GIT_NOT_CONFIGURED',
        params: { provider: 'constructor' },
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    expect(toastError).toHaveBeenLastCalledWith('Debés configurar tu cuenta de Git primero.');
  });

  it('shows any other Motor error once, in our own words and not the server text', () => {
    openConfirmed(theoretical);
    skipTheGate();
    const errorsBeforeMotor = toastError.mock.calls.length;

    httpTesting
      .expectOne('/api/engine-challenge/challenges/chal-1/intentos')
      .flush(
        { type: '/errors/attempts-exhausted', title: 'Attempts exhausted', status: 409 },
        { status: 409, statusText: 'Conflict' },
      );

    expect(toastError.mock.calls.length).toBe(errorsBeforeMotor + 1);
    expect(toastError).toHaveBeenLastCalledWith(
      'No te quedan intentos disponibles para este desafío.',
    );
    expect(toastInfo).not.toHaveBeenCalledWith(expect.stringContaining('No se pudo abrir'));
  });

  it('tells the student that a submitted attempt of the challenge is still being corrected', () => {
    openConfirmed(theoretical);
    skipTheGate();
    const errorsBeforeMotor = toastError.mock.calls.length;

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: 'https://tpi.utn.frc/errors/active-attempt-exists',
        title: 'Conflict',
        status: 409,
        code: 'ENGINE_ACTIVE_ATTEMPT_EXISTS',
      },
      { status: 409, statusText: 'Conflict' },
    );

    expect(toastError.mock.calls.length).toBe(errorsBeforeMotor + 1);
    expect(toastError).toHaveBeenLastCalledWith(
      'Ya entregaste un intento de este desafío y todavía está pendiente de corrección. ' +
        'Vas a poder abrir otro cuando termine la corrección.',
    );
  });
  it('tells the student that the teacher has not validated the challenge yet', () => {
    openConfirmed(theoretical);
    skipTheGate();
    const errorsBeforeMotor = toastError.mock.calls.length;

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: '/errors/refactoring-baseline-not-ready',
        title: 'Baseline not ready',
        status: 409,
      },
      { status: 409, statusText: 'Conflict' },
    );

    expect(toastError.mock.calls.length).toBe(errorsBeforeMotor + 1);
    expect(toastError).toHaveBeenLastCalledWith(
      'El docente todavía no terminó de validar este desafío. Volvé a intentarlo más tarde.',
    );
  });

  it.each([
    ['theoretical-content-not-ready', 'ENGINE_THEORETICAL_CONTENT_NOT_READY'],
    ['practical-content-not-ready', 'ENGINE_PRACTICAL_CONTENT_NOT_READY'],
  ])('says the teacher has not confirmed the content when the Motor answers %s', (slug, code) => {
    openConfirmed(theoretical);
    skipTheGate();
    const errorsBeforeMotor = toastError.mock.calls.length;

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: 'https://tpi.utn.frc/errors/' + slug,
        title: 'Conflict',
        status: 409,
        code,
        detail: 'The request conflicts with the current resource state.',
      },
      { status: 409, statusText: 'Conflict' },
    );

    // not the generic "a problem happened, try again": trying again does not help until the
    // teacher confirms the content
    expect(toastError.mock.calls.length).toBe(errorsBeforeMotor + 1);
    expect(toastError).toHaveBeenLastCalledWith(
      'El docente todavía no terminó de validar este desafío. Volvé a intentarlo más tarde.',
    );
  });

  it('tells the student that a challenge just saved is still being prepared', () => {
    openConfirmed(theoretical);
    skipTheGate();
    const errorsBeforeMotor = toastError.mock.calls.length;

    httpTesting.expectOne('/api/engine-challenge/challenges/chal-1/intentos').flush(
      {
        type: 'https://tpi.utn.frc/errors/conflict',
        title: 'Conflict',
        status: 409,
        code: 'ENGINE_CHALLENGE_UNAVAILABLE',
      },
      { status: 409, statusText: 'Conflict' },
    );

    expect(toastError.mock.calls.length).toBe(errorsBeforeMotor + 1);
    expect(toastError).toHaveBeenLastCalledWith(
      'Este desafío todavía no está disponible para empezar un intento. Si sigue igual, pedile a tu docente que lo publique.',
    );
  });

  describe('instant launch screen (practical nodes)', () => {
    const intentos = '/api/engine-challenge/challenges/chal-1/intentos';
    const eligible = {
      data: { eligible: true, reason: null, challenge_id: 'chal-1', attempt_type: 'NORMAL' },
      success: true,
      timestamp: '2026-10-17T00:00:00Z',
    };
    let handoff: PracticalLaunchHandoff;

    beforeEach(() => {
      handoff = TestBed.inject(PracticalLaunchHandoff);
    });

    it('opens the pending route immediately and replaces it with the real attempt', async () => {
      openConfirmed(command);
      expect(navigate).toHaveBeenCalledWith(
        ['/challenges/practical/attempts', 'pending'],
        expect.anything(),
      );
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush({
        attempt_id: 'att-one',
        challenge_id: 'chal-1',
        status: 'PROVISIONING',
      });
      await Promise.resolve();
      await Promise.resolve();
      expect(navigate).toHaveBeenLastCalledWith(['/challenges/practical/attempts', 'att-one'], {
        queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
        replaceUrl: true,
      });
      await Promise.resolve();
      expect(handoff.consumeCodeRequest('att-one')).toBe(true);
    });

    it('does not wait for a gate that never answers: it times out and asks the Motor anyway', async () => {
      vi.useFakeTimers();
      try {
        openConfirmed(command);
        expect(navigate).toHaveBeenCalledWith(
          ['/challenges/practical/attempts', 'pending'],
          expect.anything(),
        );
        await Promise.resolve();
        const gate = httpTesting.expectOne(gateUrl);

        vi.advanceTimersByTime(GATE_PRECHECK_TIMEOUT_MS - 1);
        httpTesting.expectNone(intentos);
        vi.advanceTimersByTime(1);

        expect(gate.cancelled).toBe(true);
        httpTesting.expectOne(intentos).flush({
          attempt_id: 'att-slow',
          challenge_id: 'chal-1',
          status: 'IN_PROGRESS',
        });
        await Promise.resolve();
        await Promise.resolve();
        expect(navigate).toHaveBeenLastCalledWith(
          ['/challenges/practical/attempts', 'att-slow'],
          expect.objectContaining({ replaceUrl: true }),
        );
      } finally {
        vi.useRealTimers();
      }
    });

    it('leaves the preparing screen with the reason when the gate refuses', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush({
        ...eligible,
        data: { ...eligible.data, eligible: false, reason: 'no_lives' },
      });

      expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('vidas'));
      expect(handoff.progress()).toBeNull();
      expect(navigate).toHaveBeenLastCalledWith(['/roadmap/play', 'c-1', 's-1'], {
        replaceUrl: true,
      });
      httpTesting.expectNone(intentos);
      expect(service.opening()).toBe(false);
    });

    it('goes back in history when the gate refuses and the node names no unit', async () => {
      openConfirmed({ ...command, sectionId: undefined });
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush({
        ...eligible,
        data: { ...eligible.data, eligible: false, reason: 'no_lives' },
      });

      expect(locationBack).not.toHaveBeenCalled();
      expect(handoff.progress()).toBeNull();
    });

    it('follows the challenge the gate names when it differs from the node one', () => {
      openConfirmed(command);
      httpTesting.expectOne(gateUrl).flush({
        ...eligible,
        data: { ...eligible.data, challenge_id: 'chal-2' },
      });

      expect(handoff.progress()?.challengeId).toBe('chal-2');
      expect(navigate).toHaveBeenCalledWith(
        ['/challenges/practical/attempts', 'pending'],
        expect.anything(),
      );
      httpTesting.expectOne('/api/engine-challenge/challenges/chal-2/intentos');
    });

    it('replaces the preparing entry with the attempt and hands over one automatic code request', async () => {
      openConfirmed(command);
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting
        .expectOne(intentos)
        .flush({ attempt_id: 'att-1', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
      // Nothing is handed over until the router confirms the navigation.
      expect(handoff.consumeCodeRequest('att-1')).toBe(false);
      await new Promise<void>(resolve => setTimeout(resolve, 0));

      expect(navigate).toHaveBeenLastCalledWith(['/challenges/practical/attempts', 'att-1'], {
        queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
        replaceUrl: true,
      });
      expect(handoff.progress()).toBeNull();
      expect(handoff.consumeCodeRequest('att-1')).toBe(true);
      expect(handoff.consumeCodeRequest('att-1')).toBe(false);
      expect(service.opening()).toBe(false);
    });

    it('never opens a second attempt on a double click during the wait', () => {
      openConfirmed(command);
      httpTesting.expectOne(gateUrl).flush(eligible);
      openConfirmed(command);

      httpTesting.expectNone(gateUrl);
      httpTesting.expectOne(intentos);
      expect(navigate).toHaveBeenCalledTimes(1);
    });

    it('tells a student outside the audience on the preparing screen with the audience text', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          type: '/errors/challenge-not-available-for-student',
          title: 'Challenge not available',
          status: 403,
          code: 'CHALLENGE_NOT_AVAILABLE_FOR_STUDENT',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(handoff.progress()?.phase).toBe('failed');
      expect(handoff.progress()?.failure).toBe(
        'Este desafío está habilitado solo para algunos alumnos del curso. Si creés que es un error, consultá con tu profesor.',
      );
      expect(toastError).not.toHaveBeenCalled();
    });

    it('shows a refusal on the preparing screen, with no toast, and retries only the Motor call', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting
        .expectOne(intentos)
        .flush(
          { type: '/errors/attempts-exhausted', title: 'Attempts exhausted', status: 409 },
          { status: 409, statusText: 'Conflict' },
        );

      expect(handoff.progress()?.phase).toBe('failed');
      expect(handoff.progress()?.failure).toBeTruthy();
      expect(toastError).not.toHaveBeenCalled();
      expect(service.opening()).toBe(false);

      handoff.retry();
      expect(handoff.progress()?.phase).toBe('preparing');
      expect(service.opening()).toBe(true);
      httpTesting.expectNone(gateUrl);
      httpTesting
        .expectOne(intentos)
        .flush({ attempt_id: 'att-2', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
      expect(navigate).toHaveBeenLastCalledWith(
        ['/challenges/practical/attempts', 'att-2'],
        expect.objectContaining({ replaceUrl: true }),
      );
    });

    describe('automatic retry while the Motor answers 503', () => {
      const unavailable = { status: 503, statusText: 'Service Unavailable' };
      const created = { attempt_id: 'att-r', challenge_id: 'chal-1', status: 'IN_PROGRESS' };

      beforeEach(() => vi.useFakeTimers());
      afterEach(() => vi.useRealTimers());

      function reachMotor(): void {
        openConfirmed(command);
        httpTesting.expectOne(gateUrl).flush(eligible);
      }

      it('asks again after 3 s and opens the attempt without showing an error', async () => {
        reachMotor();
        await Promise.resolve();
        httpTesting.expectOne(intentos).flush(null, unavailable);

        expect(handoff.progress()?.phase).toBe('preparing');
        expect(toastError).not.toHaveBeenCalled();
        vi.advanceTimersByTime(AUTO_RETRY_INTERVAL_MS - 1);
        httpTesting.expectNone(intentos);
        vi.advanceTimersByTime(1);

        const again = httpTesting.expectOne(intentos);
        expect(again.request.body).toEqual({
          course_id: 'c-1',
          node_id: 'n-1',
          attempt_type: 'NORMAL',
        });
        again.flush(created);

        expect(navigate).toHaveBeenLastCalledWith(
          ['/challenges/practical/attempts', 'att-r'],
          expect.objectContaining({ replaceUrl: true }),
        );
        expect(handoff.progress()?.failure ?? null).toBeNull();
        expect(toastError).not.toHaveBeenCalled();
        expect(service.opening()).toBe(false);
      });

      it('waits the Retry-After of the 503 when it is sane', async () => {
        reachMotor();
        await Promise.resolve();
        httpTesting
          .expectOne(intentos)
          .flush(null, { ...unavailable, headers: { 'Retry-After': '7' } });

        vi.advanceTimersByTime(6999);
        httpTesting.expectNone(intentos);
        vi.advanceTimersByTime(1);
        httpTesting.expectOne(intentos).flush(created);
        expect(service.opening()).toBe(false);
      });

      it('waits the Retry-After header of a problem-body 503 too', async () => {
        reachMotor();
        await Promise.resolve();
        httpTesting
          .expectOne(intentos)
          .flush(
            { type: '/errors/service-unavailable', title: 'Unavailable', status: 503 },
            { ...unavailable, headers: { 'Retry-After': '5' } },
          );

        vi.advanceTimersByTime(4999);
        httpTesting.expectNone(intentos);
        vi.advanceTimersByTime(1);
        httpTesting.expectOne(intentos).flush(created);
      });

      it('ignores a Retry-After that is not sane and uses the fixed interval', async () => {
        reachMotor();
        await Promise.resolve();
        httpTesting
          .expectOne(intentos)
          .flush(null, { ...unavailable, headers: { 'Retry-After': '3600' } });

        vi.advanceTimersByTime(AUTO_RETRY_INTERVAL_MS);
        httpTesting.expectOne(intentos).flush(created);
      });

      it('shows the unavailable failure, with the manual retry, once the window is spent', async () => {
        reachMotor();
        await Promise.resolve();
        let elapsed = 0;
        for (;;) {
          httpTesting.expectOne(intentos).flush(null, unavailable);
          if (elapsed + AUTO_RETRY_INTERVAL_MS > MAX_AUTO_RETRY_WINDOW_MS) break;
          expect(handoff.progress()?.phase).toBe('preparing');
          vi.advanceTimersByTime(AUTO_RETRY_INTERVAL_MS);
          elapsed += AUTO_RETRY_INTERVAL_MS;
        }

        expect(handoff.progress()?.phase).toBe('failed');
        expect(handoff.progress()?.failure).toBeTruthy();
        expect(toastError).not.toHaveBeenCalled();
        expect(service.opening()).toBe(false);
        vi.advanceTimersByTime(MAX_AUTO_RETRY_WINDOW_MS);
        httpTesting.expectNone(intentos);

        handoff.retry();
        expect(handoff.progress()?.phase).toBe('preparing');
        httpTesting.expectOne(intentos).flush(created);
      });

      it('does not retry a refusal that is not a 503', async () => {
        reachMotor();
        await Promise.resolve();
        httpTesting
          .expectOne(intentos)
          .flush(
            { type: '/errors/attempts-exhausted', title: 'Attempts exhausted', status: 409 },
            { status: 409, statusText: 'Conflict' },
          );

        vi.advanceTimersByTime(MAX_AUTO_RETRY_WINDOW_MS);
        httpTesting.expectNone(intentos);
        expect(handoff.progress()?.phase).toBe('failed');
      });

      it('does not retry another 5xx', async () => {
        reachMotor();
        await Promise.resolve();
        httpTesting.expectOne(intentos).flush(null, { status: 500, statusText: 'Server Error' });

        vi.advanceTimersByTime(MAX_AUTO_RETRY_WINDOW_MS);
        httpTesting.expectNone(intentos);
        expect(handoff.progress()?.phase).toBe('failed');
      });

      it('does not retry a theoretical node on a 503', () => {
        openConfirmed(theoretical);
        httpTesting.expectOne(gateUrl).flush(eligible);
        httpTesting.expectOne(intentos).flush(null, unavailable);

        vi.advanceTimersByTime(MAX_AUTO_RETRY_WINDOW_MS);
        httpTesting.expectNone(intentos);
        expect(toastError).toHaveBeenCalledTimes(1);
      });

      it('does not retry a network error (status 0)', async () => {
        reachMotor();
        await Promise.resolve();
        httpTesting.expectOne(intentos).error(new ProgressEvent('error'), { status: 0 });

        vi.advanceTimersByTime(MAX_AUTO_RETRY_WINDOW_MS);
        httpTesting.expectNone(intentos);
        expect(handoff.progress()?.phase).toBe('failed');
      });

      it('opens exactly one attempt after several 503s', async () => {
        reachMotor();
        await Promise.resolve();
        for (let i = 0; i < 3; i++) {
          httpTesting.expectOne(intentos).flush(null, unavailable);
          vi.advanceTimersByTime(AUTO_RETRY_INTERVAL_MS);
        }
        httpTesting.expectOne(intentos).flush(created);

        const opened = (navigate.mock.calls as [string[]][]).filter(
          ([commands]) =>
            commands[0] === '/challenges/practical/attempts' && commands[1] !== 'pending',
        );
        expect(opened).toHaveLength(1);
        expect(handoff.lateAttempt()).toBeNull();
        expect(toastError).not.toHaveBeenCalled();
      });

      it('stops asking when another student is signed in mid-retry', async () => {
        reachMotor();
        await Promise.resolve();
        httpTesting.expectOne(intentos).flush(null, unavailable);

        currentUserSignal.set({ id: 'stu-2' });
        vi.advanceTimersByTime(MAX_AUTO_RETRY_WINDOW_MS);
        httpTesting.expectNone(intentos);
        expect(service.opening()).toBe(false);
      });

      it('cuts the window off at the right request when each one takes about 15 s', async () => {
        reachMotor();
        await Promise.resolve();
        let requests = 0;
        while (service.opening()) {
          expect(requests).toBeLessThan(10);
          const request = httpTesting.expectOne(intentos);
          requests++;
          vi.advanceTimersByTime(15_000);
          request.flush(null, unavailable);
          vi.advanceTimersByTime(AUTO_RETRY_INTERVAL_MS);
        }

        // Failures land at 15, 33, 51 and 69 s: the 4th is past what the window can still absorb.
        expect(requests).toBe(4);
        expect(handoff.progress()?.phase).toBe('failed');
      });

      it('announces the attempt as late when the student leaves and the pending request succeeds', async () => {
        reachMotor();
        await Promise.resolve();
        httpTesting.expectOne(intentos).flush(null, unavailable);
        vi.advanceTimersByTime(AUTO_RETRY_INTERVAL_MS);
        const pending = httpTesting.expectOne(intentos);

        handoff.leave();
        pending.flush(created);

        expect(handoff.lateAttempt()?.attemptId).toBe('att-r');
        expect(navigate).not.toHaveBeenCalledWith(
          ['/challenges/practical/attempts', 'att-r'],
          expect.anything(),
        );
      });

      it('stops asking once the student left the preparing screen', async () => {
        reachMotor();
        await Promise.resolve();
        httpTesting.expectOne(intentos).flush(null, unavailable);

        // Leaving while the timer runs: nothing is sent when it fires.
        handoff.leave();
        vi.advanceTimersByTime(MAX_AUTO_RETRY_WINDOW_MS);
        httpTesting.expectNone(intentos);
        expect(service.opening()).toBe(false);
      });
    });

    it('keeps the items the student entered with when the Motor call is retried', async () => {
      entryItems.mockReturnValue(
        of({
          items: [
            {
              itemInstanceId: 'inst-1',
              itemName: 'Escudo',
              itemEffect: 'ABSORB_FAILURE',
              art: { kind: 'shield', tier: 1 },
            },
          ],
          blocked: [],
        }),
      );
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(null, { status: 502, statusText: 'Bad Gateway' });

      handoff.retry();
      httpTesting.expectOne(intentos).flush({
        attempt_id: 'att-2',
        challenge_id: 'chal-1',
        status: 'IN_PROGRESS',
        reserved_items: [{ item_instance_id: 'inst-1', item_effect: 'ABSORB_FAILURE' }],
      });

      expect(readAttemptItems('att-2')?.items).toEqual([
        { id: 'inst-1', name: 'Escudo', art: { kind: 'shield', tier: 1 } },
      ]);
      sessionStorage.clear();
    });

    it('explains on the preparing screen that the Git account is missing', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          detail: 'The student has no Git account configured for the course provider',
          instance: '/api/practical-challenge/attempts',
          status: 422,
          title: 'Unprocessable Entity',
          type: 'https://tpi.utn.frc/errors/student-git-not-configured',
          code: 'PRACTICAL_STUDENT_GIT_NOT_CONFIGURED',
          params: { provider: 'github' },
          error: 'Unprocessable Entity',
          message: 'The student has no Git account configured for the course provider',
          errors: [],
          timestamp: '2026-10-21T10:48:31Z',
        },
        { status: 422, statusText: 'Unprocessable Entity' },
      );

      expect(handoff.progress()?.phase).toBe('failed');
      expect(handoff.progress()?.failure).toBe('Debés configurar tu cuenta de GitHub primero.');
      expect(handoff.progress()?.gitLinkRequired).toBe(true);
      expect(toastError).not.toHaveBeenCalled();
    });

    it('does not promise that an unavailable challenge opens by waiting, and demotes the retry', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          type: 'https://tpi.utn.frc/errors/conflict',
          title: 'Conflict',
          status: 409,
          code: 'ENGINE_CHALLENGE_UNAVAILABLE',
        },
        { status: 409, statusText: 'Conflict' },
      );

      const failure = handoff.progress()?.failure ?? '';
      expect(handoff.progress()?.phase).toBe('failed');
      expect(failure).toContain('docente');
      expect(failure).not.toMatch(/minuto/i);
      expect(handoff.progress()?.retryIsSecondary).toBe(true);
    });

    it.each([
      ['DRAFT', 'borrador'],
      ['ARCHIVED', 'archivado'],
    ])(
      'names an unavailable challenge in status %s instead of a generic wait, and demotes the retry',
      async (challengeStatus, word) => {
        openConfirmed(command);
        await Promise.resolve();
        httpTesting.expectOne(gateUrl).flush(eligible);
        httpTesting.expectOne(intentos).flush(
          {
            type: 'https://tpi.utn.frc/errors/challenge-unavailable',
            title: 'Conflict',
            status: 409,
            code: 'ENGINE_CHALLENGE_UNAVAILABLE',
            params: { challengeStatus },
          },
          { status: 409, statusText: 'Conflict' },
        );

        expect(handoff.progress()?.failure).toContain(word);
        expect(handoff.progress()?.retryIsSecondary).toBe(true);
      },
    );

    it('says a challenge has not opened yet, and demotes the retry', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          type: 'https://tpi.utn.frc/errors/challenge-not-open-yet',
          title: 'Conflict',
          status: 409,
          code: 'ENGINE_CHALLENGE_NOT_OPEN_YET',
          params: {},
        },
        { status: 409, statusText: 'Conflict' },
      );

      expect(handoff.progress()?.failure).toBe(
        'Este desafío todavía no abrió. Vas a poder empezarlo a partir de su fecha de apertura.',
      );
      expect(handoff.progress()?.retryIsSecondary).toBe(true);
    });

    it('tells when the cooldown ends with the instant the Motor sends', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          type: '/errors/attempt-cooldown-active',
          title: 'Conflict',
          status: 409,
          code: 'ENGINE_ATTEMPT_COOLDOWN_ACTIVE',
          params: { availableAt: '2026-11-23T18:30:00Z' },
        },
        { status: 409, statusText: 'Conflict' },
      );

      // Default system settings: dd/MM/yyyy HH:mm in Córdoba (UTC-3).
      expect(handoff.progress()?.failure).toBe(
        'Todavía no podés abrir otro intento. Vas a poder volver a probar desde el 23/11/2026 15:30.',
      );
    });

    it('keeps the generic cooldown text when the Motor sends no readable instant', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          type: '/errors/attempt-cooldown-active',
          title: 'Conflict',
          status: 409,
          code: 'ENGINE_ATTEMPT_COOLDOWN_ACTIVE',
          params: { availableAt: 'soon' },
        },
        { status: 409, statusText: 'Conflict' },
      );

      expect(handoff.progress()?.failure).toBe(
        'Todavía no podés abrir otro intento. Esperá unos minutos y volvé a probar.',
      );
    });

    it('keeps the retry as the main action for an unknown 409 code', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          type: 'https://tpi.utn.frc/errors/conflict',
          title: 'Conflict',
          status: 409,
          code: 'SOMETHING_ELSE',
        },
        { status: 409, statusText: 'Conflict' },
      );

      expect(handoff.progress()?.failure).toBe(
        'Ocurrió un problema al preparar tu intento. Intentá de nuevo en unos instantes.',
      );
      expect(handoff.progress()?.retryIsSecondary).toBe(false);
    });

    it('shows missing course Git configuration without asking the student to link an account', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          status: 422,
          type: 'https://tpi.utn.frc/errors/course-git-not-configured',
          code: 'PRACTICAL_COURSE_GIT_NOT_CONFIGURED',
          detail: 'PRIVATE backend detail',
        },
        { status: 422, statusText: 'Unprocessable Entity' },
      );

      expect(handoff.progress()?.phase).toBe('failed');
      expect(handoff.progress()?.failure).toBe(
        'Este curso no tiene una organización de Git vinculada. Pedile a quien administra el curso que la vincule y volvé a intentar.',
      );
      expect(handoff.progress()?.gitLinkRequired).toBe(false);
      expect(toastError).not.toHaveBeenCalled();
    });

    it('uses HTTP validation guidance without inferring a Git refusal from a legacy body with no business code', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          type: 'https://tpi.utn.frc/errors/student-git-not-configured',
          title: 'Unprocessable Entity',
          status: 422,
          params: { provider: 'github' },
        },
        { status: 422, statusText: 'Unprocessable Entity' },
      );

      expect(handoff.progress()?.failure).toBe(
        'No pudimos preparar el intento con estos datos. Volvé al nodo del curso e intentá abrirlo desde ahí.',
      );
      expect(handoff.progress()?.gitLinkRequired).toBe(false);
      expect(handoff.progress()?.failure).not.toContain('GitHub');
      expect(handoff.progress()?.failure).not.toContain('configurar tu cuenta');
    });

    it('explains a student-not-eligible refusal with the gate reason on the screen', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          type: '/errors/student-not-eligible',
          title: 'Student not eligible',
          status: 403,
          reason: 'no_lives',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(handoff.progress()?.failure).toContain('vidas');
    });

    it('explains on the screen that no life is free when Accounting refuses it (#438)', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting.expectOne(intentos).flush(
        {
          type: 'https://tpi.utn.frc/errors/accounting-reservation-rejected',
          title: 'Conflict',
          status: 409,
          reason: 'INSUFFICIENT_LIVES',
        },
        { status: 409, statusText: 'Conflict' },
      );

      expect(handoff.progress()?.failure).toBe(
        'Este intento arriesga una vida y no te queda ninguna libre. Vas a poder intentarlo de nuevo cuando tengas una vida libre.',
      );
    });

    it('keeps the request alive when the preparing screen is left and announces the attempt', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      const request = httpTesting.expectOne(intentos);

      handoff.leave();

      expect(request.cancelled).toBe(false);
      expect(service.opening()).toBe(true);
      expect(handoff.progress()).toBeNull();

      request.flush({ attempt_id: 'att-late', challenge_id: 'chal-1', status: 'IN_PROGRESS' });

      // It is never opened behind the student's back: a notice offers it.
      expect(navigate).not.toHaveBeenCalledWith(
        ['/challenges/practical/attempts', 'att-late'],
        expect.anything(),
      );
      expect(handoff.lateAttempt()).toEqual({
        attemptId: 'att-late',
        queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
      });
      expect(service.opening()).toBe(false);
      expect(handoff.consumeCodeRequest('att-late')).toBe(false);
    });

    it('leaving before the gate answers still creates the attempt and announces it', async () => {
      openConfirmed(command);
      await Promise.resolve();
      handoff.leave();
      httpTesting.expectOne(gateUrl).flush(eligible);

      httpTesting
        .expectOne(intentos)
        .flush({ attempt_id: 'att-early-exit', challenge_id: 'chal-1', status: 'IN_PROGRESS' });

      expect(handoff.lateAttempt()?.attemptId).toBe('att-early-exit');
    });

    it('shows the refusal of a request that outlived the screen as a toast', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      const request = httpTesting.expectOne(intentos);
      handoff.leave();

      request.flush(
        { type: '/errors/attempts-exhausted', title: 'Attempts exhausted', status: 409 },
        { status: 409, statusText: 'Conflict' },
      );

      expect(toastError).toHaveBeenCalledWith(
        'No te quedan intentos disponibles para este desafío.',
      );
      expect(handoff.lateAttempt()).toBeNull();
    });

    it.each([
      [403, 'permiso'],
      [429, 'demasiadas solicitudes'],
      [422, 'estos datos'],
      [404, 'ya no está disponible'],
      [500, 'no responde'],
    ])(
      'explains status %s when preparing an attempt without exposing server details',
      async (status, message) => {
        openConfirmed(command);
        await Promise.resolve();
        await Promise.resolve();
        httpTesting.expectOne(gateUrl).flush(eligible);
        httpTesting.expectOne(intentos).flush(
          {
            type: 'about:blank',
            status: Number(status),
            title: 'PRIVATE',
            detail: 'PRIVATE DETAIL',
          },
          { status: Number(status), statusText: 'Error' },
        );
        expect(handoff.progress()?.failure).toContain(String(message));
        expect(handoff.progress()?.failure).not.toContain('PRIVATE');
      },
    );

    it('tells apart an exhausted attempt count (409) from an unavailable service (503)', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting
        .expectOne(intentos)
        .flush(
          { type: '/errors/attempts-exhausted', title: 'Attempts exhausted', status: 409 },
          { status: 409, statusText: 'Conflict' },
        );
      const exhausted = handoff.progress()?.failure;
      expect(exhausted).toBe('No te quedan intentos disponibles para este desafío.');

      handoff.retry();
      // A 503 is asked again on its own; the failure shows once the window is spent.
      vi.useFakeTimers();
      const identityDown = {
        detail: 'The student identity could not be resolved',
        instance: '/api/practical-challenge/attempts',
        status: 503,
        title: 'Service Unavailable',
        type: 'https://tpi.utn.frc/errors/identity-unavailable',
        code: 'SERVICE_UNAVAILABLE',
        params: { dependency: 'identity' },
        error: 'Service Unavailable',
        message: 'The student identity could not be resolved',
        errors: [],
        timestamp: '2026-10-21T10:48:30Z',
      };
      try {
        for (let i = 0; handoff.progress()?.phase === 'preparing'; i++) {
          expect(i).toBeLessThan(30);
          httpTesting
            .expectOne(intentos)
            .flush(identityDown, { status: 503, statusText: 'Service Unavailable' });
          vi.advanceTimersByTime(AUTO_RETRY_INTERVAL_MS);
        }
      } finally {
        vi.useRealTimers();
      }

      const unavailable = handoff.progress()?.failure;
      expect(unavailable).toContain('no responde');
      expect(unavailable).not.toContain('The student identity could not be resolved');
      expect(unavailable).not.toBe(exhausted);
    });

    it('shows a theoretical node without the preparing screen', () => {
      openConfirmed(theoretical);
      expect(navigate).not.toHaveBeenCalled();
      expect(handoff.progress()).toBeNull();

      httpTesting.expectOne(gateUrl).flush(eligible);
      expect(handoff.progress()).toBeNull();
      httpTesting
        .expectOne(intentos)
        .flush({ attempt_id: 'att-t', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
      expect(navigate).toHaveBeenCalledWith(['/challenges/theoretical/attempts', 'att-t'], {
        queryParams: { courseId: 'c-1', sectionId: 's-1' },
      });
    });

    it('shows a generic student-facing message for an unmapped theoretical Motor 409', () => {
      openConfirmed(theoretical);
      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting
        .expectOne(intentos)
        .flush(
          { type: '/errors/attempt-conflict', title: 'Conflict', status: 409 },
          { status: 409, statusText: 'Conflict' },
        );

      expect(toastError).toHaveBeenCalledWith(
        'Ocurrió un problema al preparar tu intento. Intentá de nuevo en unos instantes.',
      );
    });

    it('re-attaches to the attempt in flight when the student clicks the node again', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      const request = httpTesting.expectOne(intentos);

      // The student left the preparing screen while the Motor was still creating the attempt.
      handoff.leave();
      expect(handoff.progress()).toBeNull();
      expect(service.opening()).toBe(true);
      navigate.mockClear();

      openConfirmed(command);
      await Promise.resolve();

      // The click returns to the provisional route without making another request.
      expect(navigate).toHaveBeenCalledWith(
        ['/challenges/practical/attempts', 'pending'],
        expect.anything(),
      );
      expect(handoff.progress()).toEqual({
        challengeId: 'chal-1',
        phase: 'preparing',
        failure: null,
      });
      // A second Motor creation is never requested: only the original one exists.
      httpTesting.expectNone(gateUrl);
      httpTesting.expectNone(intentos);

      request.flush({ attempt_id: 'att-late', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
      await new Promise<void>(resolve => setTimeout(resolve, 0));

      // The original request now takes the student to its attempt instead of a late notice.
      expect(navigate).toHaveBeenLastCalledWith(['/challenges/practical/attempts', 'att-late'], {
        queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
        replaceUrl: true,
      });
      expect(handoff.lateAttempt()).toBeNull();
      expect(handoff.progress()).toBeNull();
      expect(service.opening()).toBe(false);
      httpTesting.expectNone(intentos);
    });

    it('shows the refusal of the original request on the screen after the student comes back', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      const request = httpTesting.expectOne(intentos);

      handoff.leave();
      openConfirmed(command);
      await Promise.resolve();
      expect(handoff.progress()?.phase).toBe('preparing');

      request.flush(
        { type: '/errors/attempts-exhausted', title: 'Attempts exhausted', status: 409 },
        { status: 409, statusText: 'Conflict' },
      );
      await new Promise<void>(resolve => setTimeout(resolve, 0));

      // The refusal belongs to the screen the student just returned to, not to a toast.
      expect(handoff.progress()?.phase).toBe('failed');
      expect(handoff.progress()?.failure).toBe(
        'No te quedan intentos disponibles para este desafío.',
      );
      expect(toastError).not.toHaveBeenCalled();
      expect(service.opening()).toBe(false);
      httpTesting.expectNone(intentos);

      // The retry is a real affordance again: one new Motor creation, still without the gate.
      handoff.retry();
      expect(handoff.progress()?.phase).toBe('preparing');
      expect(service.opening()).toBe(true);
      httpTesting.expectNone(gateUrl);
      httpTesting
        .expectOne(intentos)
        .flush({ attempt_id: 'att-retry', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
      expect(navigate).toHaveBeenLastCalledWith(
        ['/challenges/practical/attempts', 'att-retry'],
        expect.objectContaining({ replaceUrl: true }),
      );
    });

    it('re-attaches even while the gate is still being asked and opens the attempt it creates', async () => {
      openConfirmed(command);
      await Promise.resolve();
      handoff.leave();
      expect(handoff.progress()).toBeNull();

      openConfirmed(command);
      await Promise.resolve();
      expect(navigate).toHaveBeenCalledWith(
        ['/challenges/practical/attempts', 'pending'],
        expect.anything(),
      );
      expect(handoff.progress()?.phase).toBe('preparing');

      httpTesting.expectOne(gateUrl).flush(eligible);
      httpTesting
        .expectOne(intentos)
        .flush({ attempt_id: 'att-back', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
      await new Promise<void>(resolve => setTimeout(resolve, 0));

      expect(navigate).toHaveBeenLastCalledWith(['/challenges/practical/attempts', 'att-back'], {
        queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
        replaceUrl: true,
      });
      expect(handoff.lateAttempt()).toBeNull();
      expect(handoff.progress()).toBeNull();
      expect(service.opening()).toBe(false);
    });

    it('does not take a click on another challenge into the attempt already in flight', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      const request = httpTesting.expectOne(intentos);

      handoff.leave();
      navigate.mockClear();

      openConfirmed({ ...command, nodeId: 'n-2', challengeId: 'chal-2' });

      // The click is acknowledged but it does not hijack the pending attempt or start another one.
      expect(toastInfo).toHaveBeenCalledWith('Abriendo el desafío…');
      expect(navigate).not.toHaveBeenCalled();
      expect(handoff.progress()).toBeNull();
      httpTesting.expectNone('/api/roadmap/courses/c-1/nodes/n-2/eligibility');
      httpTesting.expectNone('/api/engine-challenge/challenges/chal-2/intentos');

      request.flush({ attempt_id: 'att-original', challenge_id: 'chal-1', status: 'IN_PROGRESS' });

      // The original attempt finishes as a late notice, never opening over the other click.
      expect(navigate).not.toHaveBeenCalled();
      expect(handoff.lateAttempt()?.attemptId).toBe('att-original');
      expect(service.opening()).toBe(false);
    });

    it('never takes another account into the attempt of the previous student', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      const request = httpTesting.expectOne(intentos);

      handoff.leave();
      currentUserSignal.set({ id: 'stu-2' });
      navigate.mockClear();

      openConfirmed(command);
      await Promise.resolve();

      // The new session is told something is opening, but it is not moved into the old attempt.
      expect(toastInfo).toHaveBeenCalledWith('Abriendo el desafío…');
      expect(navigate).not.toHaveBeenCalled();
      expect(handoff.progress()).toBeNull();
      httpTesting.expectNone(gateUrl);
      // Only the original student's request is still in flight: no new one for the new session.
      expect(httpTesting.match(intentos)).toEqual([]);

      request.flush({ attempt_id: 'att-first', challenge_id: 'chal-1', status: 'IN_PROGRESS' });

      expect(navigate).not.toHaveBeenCalled();
      expect(service.opening()).toBe(false);
    });

    interface DeferredNavigation {
      settle: (opened: boolean) => void;
      reject: () => void;
    }

    function deferNavigation(): DeferredNavigation {
      let settle!: (opened: boolean) => void;
      let reject!: (error: unknown) => void;
      navigate.mockReturnValueOnce(
        new Promise<boolean>((resolve, fail) => {
          settle = resolve;
          reject = fail;
        }),
      );
      return { settle, reject: () => reject(new Error('guard')) };
    }

    async function flushMicrotasks(): Promise<void> {
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }

    it('keeps a late attempt recoverable when the student navigates away', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      const request = httpTesting.expectOne(intentos);
      navigationEvents.next(new NavigationStart(1, '/another-page'));
      request.flush({ attempt_id: 'att-late', challenge_id: 'chal-1', status: 'PROVISIONING' });
      expect(navigate).toHaveBeenCalledTimes(1);
      expect(handoff.lateAttempt()?.attemptId).toBe('att-late');
      expect(handoff.consumeCodeRequest('att-late')).toBe(false);
    });

    it('reattaches without a second request or intermediate navigation', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      const request = httpTesting.expectOne(intentos);
      navigationEvents.next(new NavigationStart(1, '/another-page'));
      openConfirmed(command);
      openConfirmed(command);
      expect(navigate).toHaveBeenCalledTimes(2);
      httpTesting.expectNone(intentos);
      request.flush({ attempt_id: 'att-back', challenge_id: 'chal-1', status: 'PROVISIONING' });
      await flushMicrotasks();
      expect(navigate).toHaveBeenCalledTimes(3);
      expect(navigate).toHaveBeenCalledWith(
        ['/challenges/practical/attempts', 'att-back'],
        expect.anything(),
      );
    });

    it.each([
      ['resolves false', (navigation: DeferredNavigation): void => navigation.settle(false)],
      ['rejects', (navigation: DeferredNavigation): void => navigation.reject()],
    ] as const)(
      'keeps the attempt as a late notice when the way back %s after the Motor answered',
      async (_outcome, refuse: (navigation: DeferredNavigation) => void) => {
        openConfirmed(command);
        await Promise.resolve();
        await Promise.resolve();
        httpTesting.expectOne(gateUrl).flush(eligible);
        const request = httpTesting.expectOne(intentos);

        handoff.leave();
        navigate.mockClear();

        const navigation = deferNavigation();
        openConfirmed(command);
        await Promise.resolve();
        await Promise.resolve();
        expect(navigate).toHaveBeenCalledTimes(1);

        // The Motor answers while the way back to the preparing screen is still unresolved.
        request.flush({ attempt_id: 'att-late', challenge_id: 'chal-1', status: 'IN_PROGRESS' });

        expect(navigate).not.toHaveBeenCalledWith(
          ['/challenges/practical/attempts', 'att-late'],
          expect.anything(),
        );
        expect(handoff.lateAttempt()).toBeNull();

        refuse(navigation);
        await flushMicrotasks();

        // The student never returned: the attempt stays a late notice, never opened behind them.
        expect(navigate).not.toHaveBeenCalledWith(
          ['/challenges/practical/attempts', 'att-late'],
          expect.anything(),
        );
        expect(handoff.lateAttempt()?.attemptId).toBe('att-late');
        expect(handoff.progress()).toBeNull();
        expect(service.opening()).toBe(false);
        expect(handoff.consumeCodeRequest('att-late')).toBe(false);
      },
    );

    it('opens the attempt it created when the way back resolves after the Motor answered', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      const request = httpTesting.expectOne(intentos);

      handoff.leave();
      navigate.mockClear();

      const navigation = deferNavigation();
      openConfirmed(command);
      await Promise.resolve();
      expect(navigate).toHaveBeenCalledTimes(1);

      request.flush({ attempt_id: 'att-back', challenge_id: 'chal-1', status: 'IN_PROGRESS' });
      expect(handoff.lateAttempt()).toBeNull();

      navigation.settle(true);
      await flushMicrotasks();

      expect(navigate).toHaveBeenLastCalledWith(['/challenges/practical/attempts', 'att-back'], {
        queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
        replaceUrl: true,
      });
      expect(handoff.lateAttempt()).toBeNull();
      expect(handoff.progress()).toBeNull();
      expect(service.opening()).toBe(false);
      httpTesting.expectNone(intentos);
    });

    it('returns once and creates no second attempt when the student clicks again during the way back', async () => {
      openConfirmed(command);
      await Promise.resolve();
      httpTesting.expectOne(gateUrl).flush(eligible);
      const request = httpTesting.expectOne(intentos);

      handoff.leave();
      navigate.mockClear();

      const navigation = deferNavigation();
      openConfirmed(command);
      await Promise.resolve();
      openConfirmed(command);
      await Promise.resolve();

      // Concurrent clicks share the return already in flight and never send another Motor POST.
      expect(navigate).toHaveBeenCalledTimes(1);
      httpTesting.expectNone(gateUrl);
      httpTesting.expectNone(intentos);

      navigation.settle(true);
      await flushMicrotasks();

      request.flush({
        attempt_id: 'att-concurrent',
        challenge_id: 'chal-1',
        status: 'IN_PROGRESS',
      });

      expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'att-concurrent'], {
        queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1', courseId: 'c-1', sectionId: 's-1' },
        replaceUrl: true,
      });
      await flushMicrotasks();
      expect(navigate).toHaveBeenCalledTimes(2);
      expect(handoff.lateAttempt()).toBeNull();
      expect(handoff.progress()).toBeNull();
      expect(service.opening()).toBe(false);
      httpTesting.expectNone(intentos);
    });

    it('leaves the preparing screen when the gate refuses while the way back is unresolved', async () => {
      openConfirmed(command);
      await Promise.resolve();
      handoff.leave();
      navigate.mockClear();

      const navigation = deferNavigation();
      openConfirmed(command);
      await Promise.resolve();
      expect(navigate).toHaveBeenCalledTimes(1);

      httpTesting.expectOne(gateUrl).flush({
        ...eligible,
        data: { ...eligible.data, eligible: false, reason: 'no_lives' },
      });

      // Still unresolved: the student is not on the screen yet, so the attempt is not abandoned.
      expect(handoff.progress()?.phase).toBe('preparing');

      navigation.settle(true);
      await flushMicrotasks();

      expect(toastInfo).toHaveBeenCalledWith(expect.stringContaining('vidas'));
      expect(handoff.progress()).toBeNull();
      expect(navigate).toHaveBeenLastCalledWith(['/roadmap/play', 'c-1', 's-1'], {
        replaceUrl: true,
      });
      httpTesting.expectNone(intentos);
      expect(service.opening()).toBe(false);
    });

    it.each([
      [
        'resolves false',
        (): void => {
          navigate.mockResolvedValueOnce(false);
        },
      ],
      [
        'rejects',
        (): void => {
          navigate.mockRejectedValueOnce(new Error('guard'));
        },
      ],
    ] as const)(
      'keeps the attempt late when going back to the preparing screen %s',
      async (_outcome, refuseNavigation) => {
        openConfirmed(command);
        await Promise.resolve();
        await Promise.resolve();
        httpTesting.expectOne(gateUrl).flush(eligible);
        const request = httpTesting.expectOne(intentos);

        handoff.leave();
        navigate.mockClear();
        refuseNavigation();

        openConfirmed(command);
        await Promise.resolve();
        await Promise.resolve();
        await Promise.resolve();

        // The navigation was refused: the student never returned to the preparing screen.
        expect(handoff.progress()).toBeNull();
        expect(service.opening()).toBe(true);

        request.flush({
          attempt_id: 'att-cancelled',
          challenge_id: 'chal-1',
          status: 'IN_PROGRESS',
        });

        expect(navigate).not.toHaveBeenCalledWith(
          ['/challenges/practical/attempts', 'att-cancelled'],
          expect.anything(),
        );
        expect(handoff.lateAttempt()?.attemptId).toBe('att-cancelled');
        expect(service.opening()).toBe(false);
      },
    );

    describe('the navigation to the created attempt', () => {
      const created = { attempt_id: 'att-nav', challenge_id: 'chal-1', status: 'IN_PROGRESS' };
      const attemptRoute = ['/challenges/practical/attempts', 'att-nav'];

      /** Opens the node and answers the Motor while the next navigation is held by the test. */
      async function createAttempt(): Promise<void> {
        openConfirmed(command);
        await Promise.resolve();
        httpTesting.expectOne(gateUrl).flush(eligible);
        navigate.mockClear();
        const navigation = deferNavigation();
        navigateGate = navigation;
        httpTesting.expectOne(intentos).flush(created);
      }
      let navigateGate: DeferredNavigation;

      it('hands the attempt over and arms one code request only once the navigation resolves true', async () => {
        await createAttempt();

        expect(navigate).toHaveBeenCalledWith(attemptRoute, expect.anything());
        // The router has not answered: nothing is consumed yet.
        expect(handoff.progress()?.phase).toBe('preparing');
        expect(handoff.consumeCodeRequest('att-nav')).toBe(false);

        navigateGate.settle(true);
        await flushMicrotasks();

        expect(handoff.progress()).toBeNull();
        expect(handoff.lateAttempt()).toBeNull();
        expect(handoff.consumeCodeRequest('att-nav')).toBe(true);
        expect(handoff.consumeCodeRequest('att-nav')).toBe(false);
      });

      it.each([
        ['resolves false', (): void => navigateGate.settle(false)],
        ['rejects', (): void => navigateGate.reject()],
      ] as const)(
        'keeps the attempt recoverable through the late notice when the navigation %s',
        async (_outcome, refuse) => {
          await createAttempt();

          refuse();
          await flushMicrotasks();

          // Retained and offered, with the params the attempt page needs; no code request armed.
          expect(handoff.lateAttempt()).toEqual({
            attemptId: 'att-nav',
            queryParams: {
              desafioId: 'chal-1',
              alumnoId: 'stu-1',
              courseId: 'c-1',
              sectionId: 's-1',
            },
          });
          expect(handoff.progress()).toBeNull();
          expect(handoff.consumeCodeRequest('att-nav')).toBe(false);
          // The notice can still open it later, which is what arms the request.
          const taken = handoff.takeLate('att-nav');
          expect(taken?.attemptId).toBe('att-nav');
          expect(handoff.consumeCodeRequest('att-nav')).toBe(true);
          // No second attempt was created.
          httpTesting.expectNone(intentos);
          expect(service.opening()).toBe(false);
        },
      );
    });

    describe('re-entering the node whose attempt is still being created', () => {
      it('lets only the same node of the same student click again once the screen was left', () => {
        expect(service.isLocked('n-1')).toBe(false);

        openConfirmed(command);
        httpTesting.expectOne(gateUrl).flush(eligible);
        httpTesting.expectOne(intentos);

        // The preparing screen is still showing it: nothing to re-enter, every control waits.
        expect(service.canReattach('n-1')).toBe(false);
        expect(service.isLocked('n-1')).toBe(true);

        handoff.leave();

        expect(service.canReattach('n-1')).toBe(true);
        expect(service.isLocked('n-1')).toBe(false);
        // A different node would create a second attempt: it stays disabled.
        expect(service.canReattach('n-2')).toBe(false);
        expect(service.isLocked('n-2')).toBe(true);

        // Another account never re-enters the previous one's request.
        currentUserSignal.set({ id: 'stu-2' });
        expect(service.canReattach('n-1')).toBe(false);
        expect(service.isLocked('n-1')).toBe(true);
      });
    });
  });

  describe('recovery node: the gate names the challenge it opens', () => {
    const recovery: OpenAttemptCommand = {
      ...command,
      challengeId: 'chal-recovery',
      livesPolicy: 'RECOVERY',
    };

    const gateSays = (challengeId: string): Record<string, unknown> => ({
      data: {
        eligible: true,
        reason: null,
        challenge_id: challengeId,
        attempt_type: 'LIVES',
      },
      success: true,
      timestamp: '2026-10-11T00:00:00Z',
    });

    it('names the challenge the gate reports for a node, so the introduction shows it', () => {
      let named: string | null | undefined;
      service.challengeOfNode('c-1', 'n-1').subscribe(value => (named = value));
      httpTesting.expectOne(gateUrl).flush(gateSays('chal-pool'));

      expect(named).toBe('chal-pool');
    });

    it('maps customParameters.allowedRetries from the gate eligibility response (preserving 0)', () => {
      let decision: { allowedRetries?: number | null } | null | undefined;
      service.eligibilityOf('c-1', 'n-1').subscribe(value => (decision = value));
      httpTesting.expectOne(gateUrl).flush({
        data: {
          eligible: true,
          reason: null,
          challengeId: 'chal-exam',
          attemptType: 'EXAM',
          aiAllowed: false,
          customParameters: { allowedRetries: 0 },
        },
        success: true,
        timestamp: '2026-10-11T00:00:00Z',
      });

      expect(decision?.allowedRetries).toBe(0);
    });

    it('answers null when the gate cannot be consulted, so the caller still opens', () => {
      let named: string | null | undefined;
      service.challengeOfNode('c-1', 'n-1').subscribe(value => (named = value));
      httpTesting
        .expectOne(gateUrl)
        .flush({ code: 'CONTENT_UNAVAILABLE' }, { status: 503, statusText: 'Service Unavailable' });

      // The gate is a pre-check: without its answer the caller keeps the node's own challenge.
      expect(named).toBeNull();
    });

    it('opens the rotated challenge, not the one the node links', async () => {
      openConfirmed(recovery);

      httpTesting.expectOne(gateUrl).flush(gateSays('chal-pool'));
      const attempt = httpTesting.expectOne('/api/engine-challenge/challenges/chal-pool/intentos');
      expect(attempt.request.body).toEqual({
        course_id: 'c-1',
        node_id: 'n-1',
        attempt_type: 'LIVES',
      });
      attempt.flush({ attempt_id: 'att-r', challenge_id: 'chal-pool', status: 'IN_PROGRESS' });

      await Promise.resolve();
      await Promise.resolve();
      expect(navigate).toHaveBeenLastCalledWith(
        ['/challenges/practical/attempts', 'att-r'],
        expect.anything(),
      );
    });

    it('falls back to the challenge of the node when the Motor refuses the rotated one', async () => {
      openConfirmed(recovery);

      httpTesting.expectOne(gateUrl).flush(gateSays('chal-pool'));
      httpTesting
        .expectOne('/api/engine-challenge/challenges/chal-pool/intentos')
        .flush(
          { code: 'ENGINE_CHALLENGE_UNAVAILABLE', detail: 'The challenge is not open' },
          { status: 409, statusText: 'Conflict' },
        );
      const retry = httpTesting.expectOne(
        '/api/engine-challenge/challenges/chal-recovery/intentos',
      );
      retry.flush({ attempt_id: 'att-f', challenge_id: 'chal-recovery', status: 'IN_PROGRESS' });

      await Promise.resolve();
      await Promise.resolve();
      expect(navigate).toHaveBeenLastCalledWith(
        ['/challenges/practical/attempts', 'att-f'],
        expect.anything(),
      );
      expect(toastError).not.toHaveBeenCalled();
    });

    it.each([
      [
        'an attempt still being corrected',
        {
          status: 409,
          code: 'ENGINE_ACTIVE_ATTEMPT_EXISTS',
          type: '/errors/active-attempt-exists',
        },
      ],
      ['a running cooldown', { status: 409, type: '/errors/attempt-cooldown-active' }],
      [
        'no free life',
        {
          status: 409,
          type: '/errors/accounting-reservation-rejected',
          reason: 'INSUFFICIENT_LIVES',
        },
      ],
      ['a missing permission', { status: 403, type: '/errors/access-denied' }],
    ])(
      'does not retry with the node challenge after a refusal about the student: %s',
      (_, body) => {
        openConfirmed(recovery);

        httpTesting.expectOne(gateUrl).flush(gateSays('chal-pool'));
        httpTesting
          .expectOne('/api/engine-challenge/challenges/chal-pool/intentos')
          .flush(body, { status: body.status, statusText: 'Refused' });
        httpTesting.expectNone('/api/engine-challenge/challenges/chal-recovery/intentos');

        expect(service.opening()).toBe(false);
      },
    );

    it('does not retry on a 5xx: the attempt may exist already', () => {
      openConfirmed(recovery);

      httpTesting.expectOne(gateUrl).flush(gateSays('chal-pool'));
      httpTesting
        .expectOne('/api/engine-challenge/challenges/chal-pool/intentos')
        .flush('boom', { status: 500, statusText: 'Server Error' });
      httpTesting.expectNone('/api/engine-challenge/challenges/chal-recovery/intentos');

      expect(service.opening()).toBe(false);
    });
  });
});

import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AttemptLifeOutcomeService } from '../../../data-access/attempt-life-outcome.service';
import { AttemptLifeOutcomeState } from '../../../data-access/attempt-life-outcome.models';
import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { By } from '@angular/platform-browser';
import {
  ActivatedRoute,
  ParamMap,
  Router,
  UrlTree,
  convertToParamMap,
  provideRouter,
} from '@angular/router';
import {
  BehaviorSubject,
  EMPTY,
  Observable,
  map,
  of,
  ReplaySubject,
  Subject,
  throwError,
  timer,
} from 'rxjs';
import { vi } from 'vitest';

import { provideFakeI18n, spanishSubset } from '../../../../../core/i18n/i18n-testing';
import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../../../core/models/problem-details.model';
import { DEV_GATE } from '../../data-access/dev-attempts';
import {
  ENGINE_CLOSE_POLL_LIMIT,
  ENGINE_CLOSE_POLL_MS,
  pollEngineClosure,
} from '../../data-access/engine-closure';
import { ARCADE_ENABLED } from '../../data-access/presentation-features';
import { ChallengeWorldService } from '../../data-access/roadmap-world';
import { StudentPetService } from '../../data-access/student-pet';
import { ArcadeWalkwayComponent } from '../../ui/arcade-walkway/arcade-walkway.component';
import { AttemptResult } from '../../data-access/student-attempt.models';
import { AttemptReviewPageComponent } from '../attempt-review-page/attempt-review-page.component';
import { StudentAttemptService } from '../../data-access/student-attempt.service';
import {
  BreadcrumbService,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { AttemptSettlementService } from '../../data-access/attempt-settlement.service';
import { IntegrityTelemetryService } from '../../data-access/integrity-telemetry.service';
import { SyncChannelService } from '../../../../roadmap/data-access/roadmap/sync-channel.service';
import { NodeFeedbackService } from '../../../data-access/node-feedback.service';
import { AccountingApiService } from '../../../../accounting/data-access/accounting-http/accounting-api.service';
import { AccountingService } from '../../../../accounting/data-access/accounting.service';
import { itemArt } from '../../../../accounting/data-access/item-art';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { StudentTourState } from '../../../../student-tour/student-tour.state';
import {
  AUTOSAVE_DELAY_MS,
  AttemptPageComponent,
  MIN_SENDING_MS,
  SAVE_RETRY_DELAYS_MS,
  SENT_MS,
} from './attempt-page.component';

/** Lets the delivery animation run its course: the plane, the tick, and the result in the page. */
const ANIMATION_MS = MIN_SENDING_MS + SENT_MS + 50;

/** Waits for the test attempts to load on demand (they come with an `import()`). */
const settleDevAttempts = async (): Promise<void> => {
  await vi.dynamicImportSettled();
  for (let i = 0; i < 5; i++) {
    await Promise.resolve();
  }
};

/**
 * A route with these query parameters, as the page reads them: the snapshot, and the stream it
 * follows when the query changes.
 */
const routeWith = (
  query: Record<string, string>,
): { snapshot: { queryParamMap: ParamMap }; queryParamMap: Observable<ParamMap> } => {
  const queryParamMap = convertToParamMap(query);
  return { snapshot: { queryParamMap }, queryParamMap: of(queryParamMap) };
};

/** The images the arcade asked to decode, in order. */
let requestedImages: string[] = [];
/** When every requested image is decoded: resolved at once, or held by a spec until it opens. */
let imageGate: Promise<void> = Promise.resolve();

/** An `Image` whose decoding waits for `imageGate`, so the specs see the arcade's art download. */
class DecodingImage {
  src = '';

  decode(): Promise<void> {
    requestedImages.push(this.src);
    return imageGate;
  }
}

/** Lets the art's downloads settle, through their chain of promises. */
const settleArt = async (): Promise<void> => {
  for (let i = 0; i < 10; i++) {
    await Promise.resolve();
  }
};

describe('AttemptPageComponent', () => {
  const ATTEMPT = '3fa85f64-5717-4562-b3fc-2c963f66afa6';
  const open: AttemptResult = {
    attemptId: ATTEMPT,
    status: 'OPEN',
    submitted: false,
    correction: null,
    grade: null,
    submittedAt: null,
    items: [],
    manuallyAdjusted: false,
  };
  const view = {
    challengeId: 'challenge-1',
    contentId: 'c-1',
    questions: [
      {
        itemVersionId: 7,
        statement: 'Java compila a bytecode',
        type: 'TRUE_FALSE',
        points: 100,
        payload: {},
      },
    ],
    draft: null,
  };

  const service = {
    view: vi.fn(),
    result: vi.fn(),
    saveDraft: vi.fn(),
    submit: vi.fn(),
    challengeAttempts: vi.fn(),
    challengeProgress: vi.fn(),
    awaitEngineClosure: vi.fn(),
    review: vi.fn(),
  };

  let fixture: ComponentFixture<AttemptPageComponent>;
  let arcadeEnabled = true;

  const pageText = (): string =>
    (fixture.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';

  /**
   * Opens the attempt. By default the student already picked the view the mocked content
   * declares (the arcade for `ARCADE`, else the classic one), so the specs of each view start on
   * it; `pick: false` stops on the picker that the student sees first.
   */
  const render = (pick = true): AttemptPageComponent => {
    if (pick) {
      (service.view(ATTEMPT) as Observable<{ presentationMode?: string }>).subscribe(content => {
        sessionStorage.setItem(
          `tc.attempt-mode.${ATTEMPT}`,
          content.presentationMode === 'ARCADE' ? 'ARCADE' : 'CLASSIC',
        );
      });
    }
    fixture = TestBed.createComponent(AttemptPageComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
    fixture.detectChanges();
    TestBed.tick();
    return fixture.componentInstance;
  };

  beforeEach(() => {
    sessionStorage.clear();
    localStorage.clear();
    vi.useFakeTimers();
    // The arcade downloads the scene's art before the walkway: it is ready at once unless a spec holds it.
    requestedImages = [];
    imageGate = Promise.resolve();
    vi.stubGlobal('Image', DecodingImage);
    Object.values(service).forEach(mock => mock.mockReset());
    service.view.mockReturnValue(of(view));
    service.challengeAttempts.mockReturnValue(of(null));
    service.challengeProgress.mockReturnValue(of(null));
    service.result.mockReturnValue(of(open));
    // The keys of the arcade review: not revealed unless a spec says so.
    service.review.mockReturnValue(of({ answersRevealed: false, questions: [] }));
    // The real polling, over the mocked result, so the specs count the requests it makes.
    service.awaitEngineClosure.mockImplementation((attemptId: string) =>
      pollEngineClosure(() => service.result(attemptId) as Observable<AttemptResult>),
    );
    service.saveDraft.mockReturnValue(of({ savedAt: '2026-09-26T15:00:00Z' }));
    TestBed.configureTestingModule({
      providers: [
        {
          provide: AttemptLifeOutcomeService,
          useValue: {
            resolve: (attemptId: string): Observable<AttemptLifeOutcomeState> =>
              of({
                kind: 'confirmed',
                attemptId,
                status: 'CONFIRMED_NO_LOSS',
                outcome: 'no-loss',
                lifeDelta: 0,
                reason: null,
                resultRevision: 1,
                confirmedAt: null,
              }),
          },
        },
        // These specs cover the arcade (HU74), which the app ships turned off.
        { provide: ARCADE_ENABLED, useFactory: (): boolean => arcadeEnabled },
        { provide: StudentAttemptService, useValue: service },
        // The settlement reads Motor and Accounting: by default it delegates to the legacy life-outcome fallback.
        {
          provide: AttemptSettlementService,
          useValue: { settle: vi.fn(() => of({ kind: 'timeout', legacyFallback: true })) },
        },
        // The attempts entered with no items: the item summary answers at once, with none.
        {
          provide: NodeFeedbackService,
          useValue: {
            settledSummary: vi.fn(() =>
              of({
                feedbackState: 'NOT_PRACTICAL',
                summaryItems: [],
                result: { reservedItems: [] },
              }),
            ),
            // An attempt delivered before this visit reads its items once, for the summary.
            summary: vi.fn(() =>
              of({
                feedbackState: 'NOT_PRACTICAL',
                summaryItems: [],
                result: { reservedItems: [] },
              }),
            ),
          },
        },
        {
          provide: IntegrityTelemetryService,
          useValue: {
            start: vi.fn(),
            stop: vi.fn(),
            flushOnExit: vi.fn(),
            drain: vi.fn(() => of(undefined)),
            record: vi.fn(),
            markCopied: vi.fn(),
            wasCopied: vi.fn(),
          },
        },
        // Roadmap answers at once, so the arcade draws as soon as the attempt loads: the specs
        // that are about the wait replace these answers.
        {
          provide: ChallengeWorldService,
          useFactory: (): ChallengeWorldService => {
            const worlds = new ChallengeWorldService();
            vi.spyOn(worlds, 'resolve').mockReturnValue(of(null));
            return worlds;
          },
        },
        {
          provide: StudentPetService,
          useFactory: (): StudentPetService => {
            const pets = new StudentPetService();
            vi.spyOn(pets, 'load').mockReturnValue(of(undefined));
            return pets;
          },
        },
        provideFakeI18n(
          spanishSubset('attemptResult', 'myAttempts', 'practicalReview.metrics.attempt'),
        ),
        provideRouter([]),
      ],
    });
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  for (const status of ['CONFIRMED_NO_LOSS', 'CONFIRMED_LOSS'] as const) {
    it(`keeps the entire result hidden while waiting and reveals it for ${status}`, async () => {
      const reply = new ReplaySubject<
        import('../../../data-access/attempt-life-outcome.models').AttemptLifeOutcomeState
      >();
      vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve').mockReturnValue(reply);
      service.result.mockReturnValue(of({ ...open, status: 'GRADED', submitted: true, grade: 73 }));
      const page = render();
      expect(page.feedbackConfirmed()).toBe(false);
      expect(page.gradeLabel()).toBeNull();
      expect(pageText()).not.toContain('73');
      reply.next({
        kind: 'confirmed',
        attemptId: ATTEMPT,
        status,
        outcome: status === 'CONFIRMED_LOSS' ? 'loss' : 'no-loss',
        lifeDelta: status === 'CONFIRMED_LOSS' ? -1 : 0,
        reason: null,
        resultRevision: 1,
        confirmedAt: null,
      });
      await Promise.resolve();
      TestBed.tick();
      fixture.detectChanges();
      expect(page.feedbackConfirmed()).toBe(true);
      expect(page.gradeLabel()).toContain('73');
    });
  }

  it('marks the reward of an attempt from before lives tracking as final, with no lives data', async () => {
    vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve').mockReturnValue(
      of({
        kind: 'confirmed',
        attemptId: ATTEMPT,
        status: 'UNVERIFIED',
        outcome: 'unknown',
        lifeDelta: null,
        reason: null,
        resultRevision: 1,
        confirmedAt: null,
      }),
    );
    service.result.mockReturnValue(of({ ...open, status: 'GRADED', submitted: true, grade: 73 }));
    const page = render();
    page.reward.set({
      kind: 'settled',
      legacyFallback: true,
      coins: 40,
      lives: -1,
      xp: 10,
      adjusted: false,
      passed: false,
      verdict: 'failed',
      facts: { attemptNumber: 1, submittedAt: null, durationSeconds: 10, courseId: null },
      lifeOutcome: 'lost',
      livesNow: 2,
      maxLives: 3,
    });
    await Promise.resolve();
    TestBed.tick();
    fixture.detectChanges();

    expect(page.feedbackConfirmed()).toBe(true);
    // The result is final but carries no lives data: a timeout step that says so, keeping the
    // coins and XP the ledgers confirmed instead of calling them unconfirmed.
    expect(page.confirmedReward()).toEqual({
      kind: 'timeout',
      reason: 'unverified',
      facts: { attemptNumber: 1, submittedAt: null, durationSeconds: 10, courseId: null },
      verdict: 'failed',
      lifeOutcome: 'unknown',
      livesNow: 2,
      maxLives: 3,
      coins: 40,
      xp: 10,
    });
  });

  describe('the student picks the view when the attempt opens (HU97)', () => {
    const picker = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('app-presentation-mode-picker');

    it('asks first, whatever the content declares, and shows no question yet', () => {
      service.view.mockReturnValue(of({ ...view, presentationMode: 'ARCADE' as const }));
      const page = render(false);

      expect(page.needsModeChoice()).toBe(true);
      expect(picker()).not.toBeNull();
      expect((fixture.nativeElement as HTMLElement).querySelector('.mode-switch')).toBeNull();
      expect(page.arcade()).toBe(false);
    });

    const modal = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('generic-modal.mode-modal');
    /** The page that stays behind the picker. */
    const behind = (): HTMLElement =>
      (fixture.nativeElement as HTMLElement).querySelector('.attempt-page')!;
    /** Marks one of the picker's two options, as a click on its card does. */
    const mark = (mode: 'CLASSIC' | 'ARCADE'): void => {
      const radios = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        '.mode-modal input[type="radio"]',
      );
      radios[mode === 'CLASSIC' ? 0 : 1].click();
      fixture.detectChanges();
    };

    it('asks in a translucent modal over the page, with the page itself inert behind it (HU97)', () => {
      render(false);
      const host = fixture.nativeElement as HTMLElement;

      expect(modal()?.querySelector('[role="dialog"][aria-modal="true"]')).not.toBeNull();
      expect(modal()?.querySelector('app-presentation-mode-picker')).not.toBeNull();
      expect(modal()?.textContent).toContain('theoretical.attempt.modeChoice.title');
      // The kit's blurred backdrop, with the veil at 45% set by the page.
      expect(modal()?.querySelector('.backdrop')).not.toBeNull();
      const styles = Array.from(document.querySelectorAll('style'))
        .map(style => style.textContent ?? '')
        .join('');
      expect(styles).toMatch(/\.mode-modal[^{]*\{[^}]*--tpi-overlay:[^;]*45%/);
      // The previews of the picker do not inherit the size of the arcade scene behind it.
      expect(styles).toMatch(/\.mode-modal[^{]*\{[^}]*--walk-height:\s*initial/);
      // Behind it, the page as it will be, but nothing in it can be reached.
      expect(behind().hasAttribute('inert')).toBe(true);
      expect(behind().getAttribute('aria-hidden')).toBe('true');
      expect(behind().querySelector('.attempt-header')).not.toBeNull();
      expect(behind().querySelector('.stage app-attempt-stepper')).not.toBeNull();
      expect(modal()?.closest('.attempt-page')).toBeNull();
      expect(host.querySelector('section.mode-choice')).toBeNull();
    });

    it('does not close with Escape, nor with a click on the backdrop, nor has a close button', () => {
      const page = render(false);

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
      modal()?.querySelector<HTMLElement>('.backdrop')?.click();
      fixture.detectChanges();

      expect(page.needsModeChoice()).toBe(true);
      expect(page.chosenMode()).toBeNull();
      expect(modal()?.querySelector('[role="dialog"]')).not.toBeNull();
      expect(modal()?.querySelector('.tpi-modal-head button')).toBeNull();
      expect(behind().hasAttribute('inert')).toBe(true);
    });

    it('changes the page behind as the marked option changes, before anything is chosen', () => {
      const page = render(false);
      const host = fixture.nativeElement as HTMLElement;
      expect(page.shownArcade()).toBe(false);

      mark('ARCADE');
      expect(page.pendingMode()).toBe('ARCADE');
      expect(page.chosenMode()).toBeNull();
      expect(page.shownArcade()).toBe(true);
      expect(host.classList.contains('arcade')).toBe(true);
      expect(behind().querySelector('app-arcade-walkway')).not.toBeNull();
      expect(behind().querySelector('.attempt-header')).toBeNull();
      expect(behind().querySelector('app-attempt-stepper')).toBeNull();

      mark('CLASSIC');
      expect(page.shownArcade()).toBe(false);
      expect(host.classList.contains('arcade')).toBe(false);
      expect(behind().querySelector('app-arcade-walkway')).toBeNull();
      expect(behind().querySelector('.stage app-attempt-stepper')).not.toBeNull();
    });

    it('the arcade behind the picker is a still picture: it takes no key and answers nothing', () => {
      render(false);
      mark('ARCADE');

      const walkway = fixture.debugElement.query(By.css('.attempt-page app-arcade-walkway'))
        .componentInstance as ArcadeWalkwayComponent;
      expect(walkway.interactive()).toBe(false);
      expect(walkway.disabled()).toBe(true);

      mark('CLASSIC');
      const stepper = fixture.debugElement.query(By.css('.attempt-page app-attempt-stepper'))
        .componentInstance as { disabled: () => boolean };
      expect(stepper.disabled()).toBe(true);
    });

    it('asks nothing of the server while the picker is up, and starts the capture when it is picked', () => {
      const integrity = TestBed.inject(IntegrityTelemetryService);
      const page = render(false);
      mark('ARCADE');
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS * 3);

      expect(integrity.start).not.toHaveBeenCalled();
      expect(service.saveDraft).not.toHaveBeenCalled();
      expect(service.submit).not.toHaveBeenCalled();

      page.chooseMode(page.pendingMode());
      fixture.detectChanges();

      expect(integrity.start).toHaveBeenCalledTimes(1);
    });

    it('puts the focus on the marked option when it opens', async () => {
      localStorage.setItem('tc.preferred-mode', 'ARCADE');
      render(false);
      fixture.detectChanges();
      await vi.advanceTimersByTimeAsync(0);

      const marked = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        '.mode-modal input[type="radio"]:checked',
      );
      expect(marked?.value).toBe('ARCADE');
      expect(document.activeElement).toBe(marked);
    });

    it('starts with the focused option when Enter is pressed on it', async () => {
      localStorage.setItem('tc.preferred-mode', 'ARCADE');
      const page = render(false);
      fixture.detectChanges();
      await vi.advanceTimersByTimeAsync(0);

      const marked = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        '.mode-modal input[type="radio"]:checked',
      )!;
      marked.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();

      expect(page.needsModeChoice()).toBe(false);
      expect(page.arcade()).toBe(true);
    });

    it('leaves Enter to the buttons of the picker, which do what they say', () => {
      const page = render(false);

      const button = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        '.mode-modal button',
      )!;
      button.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();

      expect(page.needsModeChoice()).toBe(true);
    });

    it('leaves the picker for the page once "Empezar" is pressed', () => {
      const page = render(false);

      page.chooseMode('CLASSIC');
      fixture.detectChanges();

      expect(modal()).toBeNull();
      expect(behind().hasAttribute('inert')).toBe(false);
      expect(behind().hasAttribute('aria-hidden')).toBe(false);
    });

    it('starts with "Empezar" on the card the student picked', () => {
      const page = render(false);
      page.pendingMode.set('ARCADE');
      fixture.detectChanges();

      const start = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          '.mode-modal button',
        ),
      ).find(button => button.textContent?.includes('theoretical.attempt.modeChoice.start'));
      start?.click();
      fixture.detectChanges();

      expect(page.needsModeChoice()).toBe(false);
      expect(page.arcade()).toBe(true);
    });

    it('starts in the classic view by default', () => {
      const page = render(false);

      page.chooseMode(page.pendingMode());
      fixture.detectChanges();

      expect(page.needsModeChoice()).toBe(false);
      expect(page.arcade()).toBe(false);
      expect(picker()).toBeNull();
      expect(sessionStorage.getItem(`tc.attempt-mode.${ATTEMPT}`)).toBe('CLASSIC');
    });

    it('starts in the arcade when the student picks it, and can switch while answering', async () => {
      const page = render(false);

      page.pendingMode.set('ARCADE');
      page.chooseMode(page.pendingMode());
      await settleArt();
      fixture.detectChanges();

      expect(page.arcade()).toBe(true);
      expect(sessionStorage.getItem(`tc.attempt-mode.${ATTEMPT}`)).toBe('ARCADE');
      expect((fixture.nativeElement as HTMLElement).querySelector('.mode-switch')).not.toBeNull();
    });

    it('does not ask again after a reload: the pick is remembered', () => {
      sessionStorage.setItem(`tc.attempt-mode.${ATTEMPT}`, 'ARCADE');
      const page = render(false);

      expect(page.needsModeChoice()).toBe(false);
      expect(page.arcade()).toBe(true);
    });

    it('remembers the last pick: the next attempt starts from it (HU97)', () => {
      const first = render(false);
      first.pendingMode.set('ARCADE');
      first.chooseMode(first.pendingMode());
      fixture.destroy();

      expect(localStorage.getItem('tc.preferred-mode')).toBe('ARCADE');

      // A different attempt: nothing is kept for it, so the picker asks again, on the last view used.
      sessionStorage.clear();
      const next = render(false);

      expect(next.needsModeChoice()).toBe(true);
      expect(next.pendingMode()).toBe('ARCADE');
      expect(next.arcade()).toBe(false);
    });

    it('remembers a switch of views made while answering as the last pick (HU97)', () => {
      const page = render(false);
      page.chooseMode('CLASSIC');
      fixture.detectChanges();

      page.switchMode('ARCADE');

      expect(localStorage.getItem('tc.preferred-mode')).toBe('ARCADE');
    });

    it('does not start the timer over when the view changes (HU102)', async () => {
      const serverTime = new Date(Date.now());
      service.view.mockReturnValue(
        of({
          ...view,
          serverTime: serverTime.toISOString(),
          closesAt: new Date(serverTime.getTime() + 10 * 60_000).toISOString(),
        }),
      );
      const page = render(false);
      page.chooseMode('CLASSIC');
      fixture.detectChanges();
      vi.advanceTimersByTime(3 * 60_000);

      page.switchMode('ARCADE');
      await settleArt();
      fixture.detectChanges();

      const timer = (fixture.nativeElement as HTMLElement).querySelector('app-attempt-timer');
      expect(page.arcade()).toBe(true);
      expect(timer?.textContent).toContain('7:00');
    });

    it('starts on the classic view when the browser keeps nothing (HU97)', () => {
      vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
        throw new DOMException('blocked', 'SecurityError');
      });
      const page = render(false);

      expect(page.needsModeChoice()).toBe(true);
      expect(page.pendingMode()).toBe('CLASSIC');
    });

    describe('the way out of the picker (HU97)', () => {
      const leaveButton = (): HTMLButtonElement | undefined =>
        Array.from(
          (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
            '.mode-modal generic-button button',
          ),
        ).find(button => button.textContent?.includes('theoretical.attempt.header.backToRoadmap'));

      it('goes back to the unit the attempt came from, without choosing', () => {
        TestBed.overrideProvider(ActivatedRoute, {
          useValue: routeWith({ courseId: 'c1', sectionId: 's1' }),
        });
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        const page = render(false);

        leaveButton()?.click();

        expect(navigate).toHaveBeenCalledWith(['/roadmap/play', 'c1', 's1']);
        expect(page.needsModeChoice()).toBe(true);
      });

      it('leaves a delivered attempt to its course, or to the home when the course is unknown', () => {
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        const page = render(false);

        page.leaveDelivered();
        expect(navigate).toHaveBeenCalledWith(['/dashboard']);
      });

      it('goes back to the world and keeps the selected roadmap from the attempts list', () => {
        const world = '/roadmap/play/c1/s1?roadmap=map-2';
        TestBed.overrideProvider(ActivatedRoute, {
          useValue: routeWith({ returnUrl: world }),
        });
        const router = TestBed.inject(Router);
        const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
        render(false);

        leaveButton()?.click();

        const [tree] = navigateByUrl.mock.calls[0] as [UrlTree];
        expect(router.serializeUrl(tree)).toBe(world);
      });

      it('goes back to the course worlds when the unit is unknown', () => {
        TestBed.overrideProvider(ActivatedRoute, {
          useValue: routeWith({ courseId: 'c1' }),
        });
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        render(false);

        leaveButton()?.click();

        expect(navigate).toHaveBeenCalledWith(['/roadmap/play', 'c1']);
      });

      it('leaves a delivered attempt to its course, not to the unit it came from', () => {
        TestBed.overrideProvider(ActivatedRoute, {
          useValue: routeWith({ courseId: 'c1', sectionId: 's1' }),
        });
        const navigateByUrl = vi
          .spyOn(TestBed.inject(Router), 'navigateByUrl')
          .mockResolvedValue(true);
        const page = render(false);

        page.leaveDelivered();

        expect(navigateByUrl).toHaveBeenCalledWith('/courses/c1/general');
      });

      it('follows the course of the route when the query changes on the same page', () => {
        const query = new BehaviorSubject(convertToParamMap({ courseId: 'c1' }));
        TestBed.overrideProvider(ActivatedRoute, {
          useValue: { snapshot: { queryParamMap: query.value }, queryParamMap: query },
        });
        const navigateByUrl = vi
          .spyOn(TestBed.inject(Router), 'navigateByUrl')
          .mockResolvedValue(true);
        const page = render(false);

        query.next(convertToParamMap({ courseId: 'c2' }));
        page.leaveDelivered();

        expect(navigateByUrl).toHaveBeenCalledWith('/courses/c2/general');
      });

      it('has none when the attempt does not know its unit', () => {
        render(false);

        expect(leaveButton()).toBeUndefined();
      });
    });

    it('does not ask once the attempt was submitted', () => {
      service.result.mockReturnValue(
        of({ ...open, status: 'UNDER_REVIEW', submitted: true, correction: 'DEFERRED', items: [] }),
      );
      const page = render(false);

      expect(page.needsModeChoice()).toBe(false);
    });

    describe('the back link of a closed attempt', () => {
      beforeAll(() => (arcadeEnabled = false));
      afterAll(() => (arcadeEnabled = true));

      /** The arrow of the header, named by where it leads. */
      const backArrow = (): HTMLElement =>
        (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
          '[data-testid="review-back"]',
        )!;

      it('returns to the roadmap that opened it, keeping the selected roadmap', () => {
        const returnUrl = '/roadmap/play/c1/s1?roadmap=map-2';
        TestBed.overrideProvider(ActivatedRoute, {
          useValue: routeWith({ returnUrl }),
        });
        service.result.mockReturnValue(
          of({ ...open, status: 'GRADED', submitted: true, grade: 80 }),
        );

        render(false);

        const back = backArrow();
        expect(back.getAttribute('href')).toBe(returnUrl);
        expect(back.getAttribute('aria-label')).toBe('theoretical.attempt.header.backToRoadmap');
      });

      it('keeps the attempts list as the fallback when the origin is unknown', () => {
        service.result.mockReturnValue(
          of({ ...open, status: 'GRADED', submitted: true, grade: 80 }),
        );

        render(false);

        const back = backArrow();
        expect(back.getAttribute('href')).toBe('/attempts');
        expect(back.getAttribute('aria-label')).toBe('theoretical.attempt.review.backToAttempts');
      });
    });
  });

  describe('the header of a closed attempt', () => {
    beforeAll(() => (arcadeEnabled = false));
    afterAll(() => (arcadeEnabled = true));

    const closed = (): void => {
      service.result.mockReturnValue(of({ ...open, status: 'GRADED', submitted: true, grade: 80 }));
    };

    const challenge = (
      attempts: { attemptId: string; attemptNumber: number | null }[],
    ): object => ({
      title: 'Herencia en Java',
      challengeId: 'ch-1',
      courseId: 'co-1',
      attempts,
    });

    it('names the page like the practical review: the title with its help and the challenge beside it', () => {
      closed();
      service.challengeAttempts.mockReturnValue(of(challenge([])));

      render(false);

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.head .title-row generic-title')?.textContent).toContain(
        'practicalReview.title',
      );
      expect(host.querySelector('.head .title-row app-help-hint')).not.toBeNull();
      expect(host.querySelector('.head .head-subtitle')?.textContent).toContain('Herencia en Java');
      expect(host.querySelector('.head-meta generic-badge')).toBeNull();
    });

    it('numbers the attempt and links to the one before and the one after', () => {
      closed();
      service.challengeAttempts.mockReturnValue(
        of(
          challenge([
            { attemptId: 'prev', attemptNumber: 1 },
            { attemptId: ATTEMPT, attemptNumber: 2 },
            { attemptId: 'next', attemptNumber: 3 },
          ]),
        ),
      );

      render(false);

      const host = fixture.nativeElement as HTMLElement;
      const arrows = host.querySelectorAll('.attempt-navigation a');
      expect(host.querySelector('.attempt-pill')?.textContent).toContain(
        'practicalReview.header.attempt',
      );
      expect(arrows.length).toBe(2);
      expect(arrows[0].getAttribute('aria-disabled')).toBeNull();
      expect(arrows[1].getAttribute('aria-disabled')).toBeNull();
    });

    it('leaves the arrow of the first attempt inert on the way back', () => {
      closed();
      service.challengeAttempts.mockReturnValue(
        of(
          challenge([
            { attemptId: ATTEMPT, attemptNumber: 1 },
            { attemptId: 'next', attemptNumber: 2 },
          ]),
        ),
      );

      render(false);

      const arrows = (fixture.nativeElement as HTMLElement).querySelectorAll(
        '.attempt-navigation a',
      );
      expect(arrows[0].getAttribute('aria-disabled')).toBe('true');
      expect(arrows[1].getAttribute('aria-disabled')).toBeNull();
    });

    it('shows only the pill when Motor numbers the attempt and the engine lists no others', () => {
      closed();
      TestBed.inject(AttemptSettlementService).settle = vi.fn(() =>
        of({
          kind: 'nothing',
          verdict: 'failed',
          facts: { attemptNumber: 2, submittedAt: null, durationSeconds: 10, courseId: null },
          lifeOutcome: 'unknown',
          livesNow: 3,
          maxLives: 3,
          legacyFallback: true,
        }),
      ) as never;

      render(false);

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.attempt-pill')).not.toBeNull();
      expect(host.querySelectorAll('.attempt-navigation a').length).toBe(0);
    });

    it('shows no pill at all when the attempt number is unknown', () => {
      closed();

      render(false);

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.attempt-navigation'),
      ).toBeNull();
    });

    it('asks the progress of the course for the attempts that are left', () => {
      closed();
      service.challengeAttempts.mockReturnValue(of(challenge([])));
      service.challengeProgress.mockReturnValue(of({ attemptsUsed: 1, attemptsLeft: 2 }));

      const page = render(false);

      expect(service.challengeProgress).toHaveBeenCalledWith('co-1', 'ch-1');
      expect(page.challengeProgress()).toEqual({ attemptsUsed: 1, attemptsLeft: 2 });
    });
  });

  describe('with the arcade turned off', () => {
    beforeAll(() => (arcadeEnabled = false));
    afterAll(() => (arcadeEnabled = true));

    it('offers no choice: the classic view, without the picker nor the switch', () => {
      service.view.mockReturnValue(of({ ...view, presentationMode: 'ARCADE' as const }));
      const page = render(false);

      expect(page.needsModeChoice()).toBe(false);
      expect(page.arcade()).toBe(false);
      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('app-presentation-mode-picker')).toBeNull();
      expect(host.querySelector('app-arcade-walkway')).toBeNull();
      expect(host.querySelector('.mode-switch')).toBeNull();
    });
  });

  it('PR475: accepts only one submission while delivery is in flight', () => {
    const submitted = new Subject<AttemptResult>();
    service.submit.mockReturnValue(submitted);
    const page = render();
    page.answer(7, { value: true });
    page.submit();
    page.submit();
    expect(service.submit).toHaveBeenCalledTimes(1);
    submitted.next({ ...open, status: 'GRADED', submitted: true, grade: 100 });
    submitted.complete();
    page.submit();
    expect(service.submit).toHaveBeenCalledTimes(1);
    expect(page.submitError()).toBeNull();
  });

  it('PR475: cancels pending autosave and resets answers when the attempt changes', () => {
    const page = render();
    page.answer(7, { value: true });
    const slow = new Subject<typeof view>();
    service.view.mockReturnValue(slow);
    fixture.componentRef.setInput('attemptId', 'attempt-b');
    fixture.detectChanges();
    TestBed.tick();
    expect(page.view()).toBeNull();
    expect(page.result()).toBeNull();
    expect(page.answers()).toEqual({});
    expect(page.saveState()).toBe('idle');
    expect(page.savedAt()).toBeNull();
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    expect(service.saveDraft).not.toHaveBeenCalled();
  });

  it('PR475: cancels a slow load before opening another attempt', () => {
    const slow = new Subject<typeof view>();
    service.view.mockReturnValueOnce(slow);
    const page = render();
    service.view.mockReturnValue(of({ ...view, contentId: 'b' }));
    fixture.componentRef.setInput('attemptId', 'attempt-b');
    fixture.detectChanges();
    TestBed.tick();
    slow.next(view);
    slow.complete();
    expect(page.view()?.contentId).toBe('b');
  });

  it('HU113: captures integrity events while the attempt is open and stops when it is delivered', () => {
    service.submit.mockReturnValue(of({ ...open, status: 'GRADED', submitted: true }));
    const integrity = TestBed.inject(IntegrityTelemetryService);
    const page = render();
    expect(integrity.start).toHaveBeenCalledTimes(1);
    expect(integrity.stop).not.toHaveBeenCalled();

    page.submit();

    expect(integrity.drain).toHaveBeenCalled();
    expect(integrity.stop).toHaveBeenCalled();
  });

  it('HU113: does not start the capture for an attempt that was already delivered', () => {
    service.result.mockReturnValue(
      of({ ...open, status: 'GRADED', submitted: true, correction: 'IMMEDIATE', grade: 100 }),
    );
    const integrity = TestBed.inject(IntegrityTelemetryService);
    render();

    expect(integrity.start).not.toHaveBeenCalled();
  });

  it('PR475: waits for an in-flight draft and saves newer answers before submitting', () => {
    const saving = new Subject<{ savedAt: string }>();
    service.saveDraft.mockReturnValueOnce(saving);
    service.submit.mockReturnValue(of({ ...open, status: 'GRADED', submitted: true }));
    const page = render();
    page.answer(7, { value: true });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    page.answer(7, { value: false });
    page.submit();
    expect(service.submit).not.toHaveBeenCalled();
    saving.next({ savedAt: '2026-10-12T01:00:00Z' });
    saving.complete();
    expect(service.saveDraft).toHaveBeenCalledTimes(2);
    expect(service.saveDraft.mock.lastCall).toEqual([
      ATTEMPT,
      [{ itemVersionId: 7, response: { value: false } }],
    ]);
    expect(service.submit).toHaveBeenCalledTimes(1);
  });

  it('PR475: a late autosave cannot update the next attempt', () => {
    const saving = new Subject<{ savedAt: string }>();
    service.saveDraft.mockReturnValue(saving);
    const page = render();
    page.answer(7, { value: true });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    fixture.componentRef.setInput('attemptId', 'attempt-b');
    fixture.detectChanges();
    TestBed.tick();
    saving.next({ savedAt: 'old-attempt' });
    saving.complete();
    expect(page.savedAt()).toBeNull();
    expect(page.answers()).toEqual({});
    expect(page.saveState()).toBe('idle');
  });

  it('PR475: opens the inline detail at once after a delivery, with the answers one click away', () => {
    service.submit.mockReturnValue(
      of({
        ...open,
        status: 'GRADED',
        submitted: true,
        items: [{ itemVersionId: 7, pointsPossible: 100, pointsObtained: 100 }],
      }),
    );
    render().submit();
    vi.advanceTimersByTime(ANIMATION_MS);
    fixture.detectChanges();
    expect(fixture.componentInstance.showDetail()).toBe(true);
    const root = fixture.nativeElement as HTMLElement;
    // The grade card is the summary's: the result only keeps the notice of the attempt's state.
    expect(root.querySelector('app-attempt-summary generic-card')).not.toBeNull();
    expect(root.textContent).toContain('practicalReview.tabs.openTechnical');
  });

  describe('reopening a delivered attempt: the rewards are read again', () => {
    const DELIVERED_AT = '2026-10-30T11:59:55Z';

    const delivered = (status: AttemptResult['status']): AttemptResult => ({
      ...open,
      status,
      submitted: true,
      submittedAt: DELIVERED_AT,
      correction: 'IMMEDIATE',
      grade: 100,
      items: [{ itemVersionId: 7, pointsObtained: 100, pointsPossible: 100 }],
    });

    const settle = (): ReturnType<typeof vi.fn> =>
      TestBed.inject(AttemptSettlementService).settle as unknown as ReturnType<typeof vi.fn>;

    const resolveCourse = (courseId: string | null): void => {
      vi.mocked(TestBed.inject(ChallengeWorldService).resolve).mockReturnValue(of(courseId));
    };

    /**
     * Points the route the page injects at these query parameters. The module is already built
     * here (`settle()` injects), so the provider cannot be overridden: the route itself is changed.
     */
    const useQuery = (query: Record<string, string>): void => {
      const route = TestBed.inject(ActivatedRoute);
      const { snapshot, queryParamMap } = routeWith(query);
      Object.defineProperty(route, 'queryParamMap', { value: queryParamMap, configurable: true });
      Object.defineProperty(route.snapshot, 'queryParamMap', {
        value: snapshot.queryParamMap,
        configurable: true,
      });
    };

    beforeEach(() => {
      service.view.mockReturnValue(of({ ...view, challengeId: 'challenge-1' }));
      settle().mockReturnValue(of({ kind: 'settling' }));
    });

    it('starts the settlement when the attempt loads, never with the course of roadmap', () => {
      service.result.mockReturnValue(
        of({
          attemptId: ATTEMPT,
          status: 'GRADED',
          submitted: true,
          submittedAt: '2026-10-30T11:59:55Z',
          correction: 'IMMEDIATE',
          grade: 80,
          verdict: 'PASSED',
          items: [],
        } as unknown as AttemptResult),
      );
      resolveCourse('course-1');

      render();

      // Reopened: an old delivery is read once. Without ?courseId= the service takes Motor's cohort.
      // It also hands over when this service says it was delivered: that tells a recent delivery.
      expect(settle()).toHaveBeenCalledWith(null, 'challenge-1', ATTEMPT, {
        reopened: true,
        deliveredAt: DELIVERED_AT,
      });
      expect(fixture.componentInstance.reward()).toEqual({ kind: 'settling' });
    });

    it('starts the settlement at once, without waiting for roadmap or the scene', () => {
      service.result.mockReturnValue(
        of({
          attemptId: ATTEMPT,
          status: 'GRADED',
          submitted: true,
          submittedAt: '2026-10-30T11:59:55Z',
          correction: 'IMMEDIATE',
          grade: 80,
          verdict: 'PASSED',
          items: [],
        } as unknown as AttemptResult),
      );
      vi.mocked(TestBed.inject(ChallengeWorldService).resolve).mockReturnValue(
        new Subject<string | null>(),
      );

      render();

      // Roadmap has not answered and the scene wait is not over: the rewards need neither.
      expect(settle()).toHaveBeenCalledTimes(1);
      expect(settle()).toHaveBeenCalledWith(null, 'challenge-1', ATTEMPT, {
        reopened: true,
        deliveredAt: DELIVERED_AT,
      });

      vi.advanceTimersByTime(3000);
      expect(settle()).toHaveBeenCalledTimes(1);
    });

    it('reads the account of the cohort in the route, not the course of roadmap', () => {
      service.result.mockReturnValue(
        of({
          attemptId: ATTEMPT,
          status: 'GRADED',
          submitted: true,
          submittedAt: '2026-10-30T11:59:55Z',
          correction: 'IMMEDIATE',
          grade: 80,
          verdict: 'PASSED',
          items: [],
        } as unknown as AttemptResult),
      );
      // Roadmap's world names its own course, which Accounting does not know (404).
      resolveCourse('roadmap-course');
      useQuery({ courseId: 'cohort-1' });

      fixture = TestBed.createComponent(AttemptPageComponent);
      fixture.componentRef.setInput('attemptId', ATTEMPT);
      fixture.detectChanges();
      TestBed.tick();

      expect(settle()).toHaveBeenCalledWith('cohort-1', 'challenge-1', ATTEMPT, {
        reopened: true,
        deliveredAt: DELIVERED_AT,
      });
    });

    it('falls back to the course in the route when roadmap gives none', () => {
      service.result.mockReturnValue(
        of({
          attemptId: ATTEMPT,
          status: 'GRADED',
          submitted: true,
          submittedAt: '2026-10-30T11:59:55Z',
          correction: 'IMMEDIATE',
          grade: 80,
          verdict: 'PASSED',
          items: [],
        } as unknown as AttemptResult),
      );
      resolveCourse(null);
      useQuery({ courseId: 'course-from-route' });

      fixture = TestBed.createComponent(AttemptPageComponent);
      fixture.componentRef.setInput('attemptId', ATTEMPT);
      fixture.detectChanges();
      TestBed.tick();

      expect(settle()).toHaveBeenCalledTimes(1);
    });

    it('reads the rewards of an attempt that is still under a professor review', () => {
      service.result.mockReturnValue(of(delivered('UNDER_REVIEW')));
      resolveCourse('course-1');

      render();

      expect(settle()).toHaveBeenCalledTimes(1);
    });

    it('does not read anything for an attempt that is still open', () => {
      service.result.mockReturnValue(of(open));
      resolveCourse('course-1');

      render();

      expect(settle()).not.toHaveBeenCalled();
    });

    it('does not read anything for an attempt closed without a grade', () => {
      service.result.mockReturnValue(of(delivered('NO_ANSWERS')));
      resolveCourse('course-1');

      render();

      expect(settle()).not.toHaveBeenCalled();
    });

    it('does not read it twice when the page itself delivered the attempt', () => {
      service.submit.mockReturnValue(of(delivered('GRADED')));
      resolveCourse('course-1');

      render().submit();
      vi.advanceTimersByTime(ANIMATION_MS);

      expect(settle()).toHaveBeenCalledTimes(1);
      // Right after a delivery the settlement waits for the movements.
      expect(settle()).toHaveBeenCalledWith(null, 'challenge-1', ATTEMPT, {
        reopened: false,
      });
    });

    describe('the items column of the summary', () => {
      type Stub = ReturnType<typeof vi.fn>;
      const feedback = (): { settledSummary: Stub; summary: Stub } =>
        TestBed.inject(NodeFeedbackService) as unknown as { settledSummary: Stub; summary: Stub };

      /** A failed attempt whose shield Motor lists as consumed. */
      const WITH_SHIELD = {
        feedbackState: 'NOT_PRACTICAL',
        summaryItems: [],
        result: {
          verdict: 'FAILED',
          reservedItems: [{ itemInstanceId: 'shield-1', itemEffect: 'ABSORB_FAILURE' }],
          consumedItemIds: ['shield-1'],
        },
      };

      const LEGACY_WITH_SHIELD = {
        consumed: [
          {
            id: 'shield-1',
            effect: 'ABSORB_FAILURE',
            name: null,
            art: itemArt('SHIELD', undefined),
            remainingUses: null,
            maxCharges: null,
          },
        ],
        pending: false,
      };

      /** The settlement of that attempt: no change, the life not told by the ledgers. */
      const nothing = (courseId: string | null = null): object => ({
        kind: 'nothing',
        verdict: 'failed',
        facts: { attemptNumber: 1, submittedAt: null, durationSeconds: 10, courseId },
        lifeOutcome: 'unknown',
        livesNow: 3,
        maxLives: 3,
      });

      const pageHost = (): HTMLElement => fixture.nativeElement as HTMLElement;

      beforeEach(() => {
        vi.setSystemTime(new Date('2026-10-30T12:00:00Z'));
        vi.spyOn(TestBed.inject(AccountingApiService), 'myItemsMovementsResource').mockReturnValue({
          hasValue: () => true,
          value: () => ({
            content: [
              {
                itemInstanceId: 'shield-1',
                challengeId: ATTEMPT,
                movementType: 'RESOLVED',
                chargeSpent: true,
              },
            ],
            totalElements: 1,
          }),
        } as unknown as ReturnType<AccountingApiService['myItemsMovementsResource']>);
        settle().mockReturnValue(of({ ...nothing(), legacyFallback: true }));
        feedback().summary.mockReturnValue(of(WITH_SHIELD));
        feedback().settledSummary.mockReturnValue(of(WITH_SHIELD));
        resolveCourse('course-1');
      });

      it('lists legacy items on an old delivery without calling NodeFeedback summary or rendering a recap', () => {
        settle().mockReturnValue(
          of({ ...nothing(), legacyFallback: true, legacyItems: LEGACY_WITH_SHIELD }),
        );
        service.result.mockReturnValue(
          of({ ...delivered('GRADED'), submittedAt: '2026-10-01T10:00:00Z' }),
        );

        render();
        fixture.detectChanges();

        expect(feedback().summary).not.toHaveBeenCalled();
        expect(feedback().settledSummary).not.toHaveBeenCalled();
        expect(pageHost().querySelector('app-attempt-item-recap')).toBeNull();
        expect(pageHost().querySelectorAll('app-attempt-summary li.earned-chip').length).toBe(1);
      });

      it('says the student entered without items when Motor reports an empty list', () => {
        settle().mockReturnValue(
          of({ ...nothing(), legacyFallback: true, legacyItems: { consumed: [], pending: false } }),
        );
        service.result.mockReturnValue(
          of({ ...delivered('GRADED'), submittedAt: '2026-10-01T10:00:00Z' }),
        );

        render();
        fixture.detectChanges();

        const column =
          pageHost().querySelector('app-attempt-summary .earned-items')?.textContent ?? '';
        expect(column).toContain('Entraste sin ítems en este intento.');
        expect(column).not.toContain('No pudimos leer los ítems usados.');
        expect(pageHost().querySelector('app-attempt-summary .earned-chip')).toBeNull();
      });

      it('says the items are not verifiable, not entered, when the settlement cannot tell them', () => {
        settle().mockReturnValue(
          of({
            ...nothing(),
            legacyFallback: true,
            itemsStatus: 'UNKNOWN',
            legacyItems: { consumed: [], pending: false },
          }),
        );
        service.result.mockReturnValue(
          of({ ...delivered('GRADED'), submittedAt: '2026-10-01T10:00:00Z' }),
        );

        render();
        fixture.detectChanges();

        const column =
          pageHost().querySelector('app-attempt-summary .earned-items')?.textContent ?? '';
        expect(column).toContain('No verificable.');
        expect(column).not.toContain('Entraste sin ítems en este intento.');
        expect(column).not.toContain('No pudimos leer los ítems usados.');
      });

      it('is loading the items while the correction runs', () => {
        settle().mockReturnValue(of({ kind: 'correcting' }));
        service.result.mockReturnValue(
          of({ ...delivered('GRADED'), submittedAt: '2026-10-01T10:00:00Z' }),
        );

        render();

        expect(fixture.componentInstance.itemsLoading()).toBe(true);
        expect(pageHost().textContent).not.toContain('No pudimos leer los ítems usados.');
      });

      it('is not loading the items once the settlement answered', () => {
        service.result.mockReturnValue(
          of({ ...delivered('GRADED'), submittedAt: '2026-10-01T10:00:00Z' }),
        );

        render();

        expect(fixture.componentInstance.itemsLoading()).toBe(false);
      });

      it('does not leave the items column loading when the student moves to another attempt', () => {
        service.result.mockReturnValue(
          of({
            attemptId: ATTEMPT,
            status: 'GRADED',
            submitted: true,
            submittedAt: '2026-10-30T11:59:55Z',
            correction: 'IMMEDIATE',
            grade: 80,
            verdict: 'PASSED',
            items: [],
          } as unknown as AttemptResult),
        );

        render();
        expect(pageHost().textContent).not.toContain('attemptResult.reward.items.loading');

        // The next attempt is still open: nothing reads its items, and loading stays false.
        service.result.mockReturnValue(of(open));
        fixture.componentRef.setInput('attemptId', 'another-attempt');
        fixture.detectChanges();
        TestBed.tick();

        expect(pageHost().textContent).not.toContain('attemptResult.reward.items.loading');
      });

      it('does not call NodeFeedback settledSummary or summary when reloading a recent delivery', () => {
        settle().mockReturnValue(
          of({ ...nothing(), legacyFallback: true, legacyItems: LEGACY_WITH_SHIELD }),
        );
        service.result.mockReturnValue(
          of({
            attemptId: ATTEMPT,
            status: 'GRADED',
            submitted: true,
            submittedAt: '2026-10-30T11:59:55Z',
            correction: 'IMMEDIATE',
            grade: 80,
            verdict: 'PASSED',
            items: [],
          } as unknown as AttemptResult),
        );

        render();
        fixture.detectChanges();

        expect(feedback().settledSummary).not.toHaveBeenCalled();
        expect(feedback().summary).not.toHaveBeenCalled();
        expect(pageHost().querySelector('app-attempt-item-recap')).toBeNull();
      });

      it('does not attribute confirmed no loss to the shield without an explicit reason', () => {
        settle().mockReturnValue(
          of({ ...nothing(), legacyFallback: true, legacyItems: LEGACY_WITH_SHIELD }),
        );
        service.result.mockReturnValue(
          of({
            attemptId: ATTEMPT,
            status: 'GRADED',
            submitted: true,
            submittedAt: '2026-10-30T11:59:55Z',
            correction: 'IMMEDIATE',
            grade: 80,
            verdict: 'PASSED',
            items: [],
          } as unknown as AttemptResult),
        );

        render();
        fixture.detectChanges();

        // The item is listed, but the shield is not credited with a life that was never at stake:
        // the lives line says only that none were lost.
        expect(pageHost().querySelectorAll('app-attempt-summary li.earned-chip').length).toBe(1);
        const lives = pageHost().querySelector('app-attempt-summary .earned-lives')?.textContent;
        expect(lives).toContain('attemptRewards.lifeKept');
        expect(lives).not.toContain('shielded');
      });

      it('credits the shield when Motor confirms the life with SHIELD_APPLIED', () => {
        vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve').mockImplementation(
          (attemptId: string) =>
            of({
              kind: 'confirmed',
              attemptId,
              status: 'CONFIRMED_NO_LOSS',
              outcome: 'no-loss',
              lifeDelta: 0,
              reason: 'SHIELD_APPLIED',
              resultRevision: 1,
              confirmedAt: null,
            }),
        );
        settle().mockReturnValue(
          of({ ...nothing(), legacyFallback: true, legacyItems: LEGACY_WITH_SHIELD }),
        );
        service.result.mockReturnValue(
          of({
            attemptId: ATTEMPT,
            status: 'GRADED',
            submitted: true,
            submittedAt: '2026-10-30T11:59:55Z',
            correction: 'IMMEDIATE',
            grade: 0,
            verdict: 'FAILED',
            items: [],
          } as unknown as AttemptResult),
        );

        render();
        fixture.detectChanges();

        const lives = pageHost().querySelector('app-attempt-summary .earned-lives')?.textContent;
        expect(lives).toContain('el escudo la protegió');
      });

      it('derives the fresh-submission recap from the shared breakdown without calling NodeFeedback', () => {
        settle().mockReturnValue(
          of({
            kind: 'settled',
            legacyFallback: false,
            verdict: 'passed',
            facts: { attemptNumber: 1, submittedAt: null, durationSeconds: 10, courseId: null },
            lifeOutcome: 'unchanged',
            lifeOutcomeState: {
              kind: 'confirmed',
              outcome: {
                status: 'CONFIRMED_NO_LOSS',
                pendingReason: null,
                lifeDelta: 0,
                reason: 'PASSED',
                resultRevision: 1,
                confirmedAt: null,
              },
            },
            livesNow: 3,
            maxLives: 3,
            itemsStatus: 'CONFIRMED',
            breakdownItems: [
              {
                itemInstanceId: 'shield-1',
                itemName: 'Escudo',
                itemType: 'SHIELD',
                itemEffect: 'ABSORB_FAILURE',
                iconShape: null,
                iconVariant: null,
                netChargesSpent: 1,
                remainingUsesAfter: 0,
                maxCharges: 1,
              },
            ],
          }),
        );
        service.submit.mockReturnValue(of(delivered('GRADED')));

        render().submit();
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        expect(feedback().settledSummary).not.toHaveBeenCalled();
        expect(feedback().summary).not.toHaveBeenCalled();
        // The recap comes first, and "Ver resumen" leads to the same items in the summary.
        expect(pageHost().querySelector('app-attempt-item-recap')).not.toBeNull();
        fixture.componentInstance.openSummary();
        fixture.detectChanges();
        expect(pageHost().querySelectorAll('app-attempt-summary li.earned-chip').length).toBe(1);
      });

      it('says the items are unknown, not "none", when their summary fails', () => {
        service.result.mockReturnValue(
          of({ ...delivered('GRADED'), submittedAt: '2026-10-01T10:00:00Z' }),
        );
        feedback().summary.mockReturnValue(
          throwError(() => new HttpErrorResponse({ status: 500 })),
        );

        render();
        fixture.detectChanges();

        const column =
          pageHost().querySelector('app-attempt-summary .earned-items')?.textContent ?? '';
        expect(column).toContain('No pudimos leer los ítems usados.');
        expect(column).not.toContain('No se consumieron ítems en este intento.');
      });

      it('does not trigger Accounting inventory reads when Motor names a cohort', () => {
        const inventory = vi.spyOn(TestBed.inject(AccountingApiService), 'myItemsResource');
        settle().mockReturnValue(of({ ...nothing('cohort-motor'), legacyFallback: true }));
        service.result.mockReturnValue(
          of({
            attemptId: ATTEMPT,
            status: 'GRADED',
            submitted: true,
            submittedAt: '2026-10-30T11:59:55Z',
            correction: 'IMMEDIATE',
            grade: 80,
            verdict: 'PASSED',
            items: [],
          } as unknown as AttemptResult),
        );

        render();

        const asked = inventory.mock.calls.map(([course]) => course());
        expect(asked.every(course => course === undefined)).toBe(true);
      });
    });
  });

  it('PR475: ignores the previous attempt delivery and its animation after navigation', () => {
    const submitted = new Subject<AttemptResult>();
    service.submit.mockReturnValue(submitted);
    const page = render();
    page.submit();
    fixture.componentRef.setInput('attemptId', 'attempt-b');
    fixture.detectChanges();
    TestBed.tick();
    submitted.next({ ...open, status: 'GRADED', submitted: true, grade: 100 });
    submitted.complete();
    vi.advanceTimersByTime(ANIMATION_MS);
    expect(page.result()?.submitted).toBe(false);
    expect(page.delivery()).toBe('idle');
    expect(page.submitting()).toBe(false);
  });

  it('PR475: leaves the final forward-only answer editable after a failed draft save', () => {
    service.view.mockReturnValue(of({ ...view, navigation: 'FORWARD_ONLY' }));
    service.saveDraft.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    service.submit.mockReturnValue(of(open));
    const page = render();
    page.answer(7, { value: true });
    page.submit();
    expect(page.isFixed(7)).toBe(false);
    page.answer(7, { value: false });
    expect(page.answers()[7]).toEqual({ value: false });
    expect(service.submit).not.toHaveBeenCalled();
  });

  it('PR475: keeps only successfully saved forward-only answers fixed when submission fails', () => {
    service.view.mockReturnValue(
      of({
        ...view,
        navigation: 'FORWARD_ONLY',
        questions: [...view.questions, { ...view.questions[0], itemVersionId: 8 }],
      }),
    );
    service.submit.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    const page = render();
    page.answer(7, { value: true });
    page.submit();
    expect(page.isFixed(7)).toBe(true);
    expect(page.isFixed(8)).toBe(false);
    page.answer(8, { value: false });
    expect(page.answers()[8]).toEqual({ value: false });
    expect(page.delivery()).toBe('idle');
  });

  it('PR475: shares the penalized outcome with the review mapper', () => {
    service.result.mockReturnValue(
      of({
        ...open,
        status: 'GRADED',
        submitted: true,
        items: [{ itemVersionId: 7, pointsPossible: 100, pointsObtained: -0.5 }],
      }),
    );
    expect(String(render().outcomes()?.[7])).toBe('penalized');
  });

  it('loads the questions and restores the saved draft', () => {
    service.view.mockReturnValue(
      of({
        ...view,
        draft: { answers: [{ itemVersionId: 7, response: { value: true } }], savedAt: 'x' },
      }),
    );
    const page = render();

    expect(service.view).toHaveBeenCalledWith(ATTEMPT);
    expect(page.answers()).toEqual({ 7: { value: true } });
    expect(page.saveState()).toBe('saved');
  });

  it('autosaves once, shortly after the last change (HU61)', () => {
    const page = render();

    page.answer(7, { value: false });
    page.answer(7, { value: true });
    expect(service.saveDraft).not.toHaveBeenCalled();

    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    expect(service.saveDraft).toHaveBeenCalledTimes(1);
    expect(service.saveDraft).toHaveBeenCalledWith(ATTEMPT, [
      { itemVersionId: 7, response: { value: true } },
    ]);
    expect(page.saveState()).toBe('saved');
  });

  it('shows the save error instead of staying in "saving"', () => {
    service.saveDraft.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    const page = render();

    page.answer(7, { value: true });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

    expect(page.saveState()).toBe('error');
  });

  it('keeps the typed answer after an unconfirmed save without submitting it automatically', () => {
    service.saveDraft.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    const page = render();

    page.answer(7, { value: true });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

    expect(page.saveError()).toBe('theoretical.attempt.errors.save');
    expect(page.answers()).toEqual({ 7: { value: true } });
    expect(service.saveDraft).toHaveBeenCalledTimes(1);
    expect(service.submit).not.toHaveBeenCalled();
  });

  describe('a failed autosave', () => {
    it('is sent again by itself after a transient failure, and clears the error once saved', () => {
      service.saveDraft
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })))
        .mockReturnValue(of({ savedAt: '2026-09-26T15:01:00Z' }));
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      expect(page.saveState()).toBe('error');
      expect(page.saveRetryable()).toBe(true);

      vi.advanceTimersByTime(SAVE_RETRY_DELAYS_MS[0]);
      expect(service.saveDraft).toHaveBeenCalledTimes(2);
      expect(page.saveState()).toBe('error');

      vi.advanceTimersByTime(SAVE_RETRY_DELAYS_MS[1]);
      expect(service.saveDraft).toHaveBeenCalledTimes(3);
      expect(page.saveState()).toBe('saved');
      expect(page.saveError()).toBeNull();
    });

    it('stops trying by itself after the last wait, and «Reintentar» sends it again', () => {
      service.saveDraft.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      for (const wait of SAVE_RETRY_DELAYS_MS) vi.advanceTimersByTime(wait);
      const tries = 1 + SAVE_RETRY_DELAYS_MS.length;
      expect(service.saveDraft).toHaveBeenCalledTimes(tries);

      vi.advanceTimersByTime(60_000);
      expect(service.saveDraft).toHaveBeenCalledTimes(tries);

      service.saveDraft.mockReturnValue(of({ savedAt: '2026-09-26T15:02:00Z' }));
      page.retrySave();

      expect(service.saveDraft).toHaveBeenCalledTimes(tries + 1);
      expect(page.saveState()).toBe('saved');
    });

    it('is not retried when the backend refuses it, and offers no «Reintentar»', () => {
      service.saveDraft.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      vi.advanceTimersByTime(60_000);

      expect(service.saveDraft).toHaveBeenCalledTimes(1);
      expect(page.saveRetryable()).toBe(false);
    });
  });

  it('does not report an unconfirmed submission as accepted or resubmit it automatically', () => {
    service.submit.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    const page = render();

    page.submit();

    expect(page.submitError()).toBe('theoretical.attempt.errors.submit');
    expect(service.submit).toHaveBeenCalledTimes(1);
    expect(page.submitted()).toBe(false);
    expect(page.submitting()).toBe(false);
  });

  it('translates the 409 of a forward only draft by its key (HU74)', () => {
    service.saveDraft.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { message: 'answers: attempt.navigation.forward_only' },
          }),
      ),
    );
    const page = render();

    page.answer(7, { value: true });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

    expect(page.saveState()).toBe('error');
    // The fake i18n answers with the key: the raw text of the backend is not shown.
    expect(page.saveError()).toBe('theoretical.attempt.errors.forwardOnly');
  });

  it('answers a save failure with the localized fallback, never the backend message (UUID-011)', () => {
    service.saveDraft.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({ status: 409, error: { message: 'El intento ya se entregó' } }),
      ),
    );
    const page = render();

    page.answer(7, { value: true });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

    // The fake i18n answers with the key: the raw text of the backend is not shown.
    expect(page.saveError()).toBe('theoretical.attempt.errors.writeConflict');
  });

  describe('problem responses wrapped by the HTTP interceptor', () => {
    /** The interceptor replaces an HttpErrorResponse with an ApiError carrying the problem. */
    const problem = (status: number, detail: string): ApiError =>
      new ApiError(
        {
          type: 'https://tpi.utn.frc/errors/conflict',
          title: 'Conflict',
          status,
          detail,
          instance: '/api/theoretical-challenge/attempts/a1',
          requestId: 'r1',
        },
        null,
      );

    it('translates the forward only draft by its key', () => {
      service.saveDraft.mockReturnValue(
        throwError(() => problem(409, 'answers: attempt.navigation.forward_only')),
      );
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

      expect(page.saveError()).toBe('theoretical.attempt.errors.forwardOnly');
    });

    it('shows its own text, not the backend detail, for any other save error', () => {
      service.saveDraft.mockReturnValue(throwError(() => problem(409, 'El intento ya se entregó')));
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

      expect(page.saveState()).toBe('error');
      expect(page.saveError()).toBe('theoretical.attempt.errors.writeConflict');
    });

    it('never shows the generic engine placeholder as the save error', () => {
      service.saveDraft.mockReturnValue(throwError(() => problem(400, 'The request is invalid.')));
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

      expect(page.saveError()).not.toBe('The request is invalid.');
      expect(page.saveError()).toBe('theoretical.attempt.errors.saveFailed');
    });

    /** A problem with a `code` the shared dictionary has no text for, as the interceptor throws it. */
    const uncataloged = (status: number): ApiError => {
      const body: ProblemDetails = {
        type: 'about:blank',
        title: 'Internal Server Error',
        status,
        detail: 'NullPointerException at AttemptService.save',
        instance: '/attempts/a1/draft',
        requestId: 'r1',
        code: 'THEORY_ATTEMPT_UNCATALOGED',
      };
      return new ApiError(body, problemTypeSlug(body));
    };

    /** The 403 of the agreed `access-denied` type, as the interceptor throws it. */
    const accessDenied = (): ApiError => {
      const body: ProblemDetails = {
        type: 'https://tpi.utn.frc/errors/access-denied',
        title: 'Forbidden',
        status: 403,
        detail: 'Access denied for user 42',
        instance: '/attempts/a1/draft',
        requestId: 'r1',
      };
      return new ApiError(body, problemTypeSlug(body));
    };

    it('shows the screen text when the save fails with a code the dictionary does not know', () => {
      service.saveDraft.mockReturnValue(throwError(() => uncataloged(500)));
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

      expect(page.saveError()).toBe('theoretical.attempt.errors.saveFailed');
      expect(page.saveError()).not.toContain('NullPointerException');
    });

    it('shows the screen text when the submit fails with a code the dictionary does not know', () => {
      service.submit.mockReturnValue(throwError(() => uncataloged(500)));
      const page = render();

      page.submit();

      expect(page.submitError()).toBe('theoretical.attempt.errors.submitFailed');
    });

    it('shows the screen text when the load fails with a code the dictionary does not know', () => {
      service.view.mockReturnValue(throwError(() => uncataloged(500)));

      expect(render().loadError()).toBe('theoretical.attempt.errors.generic');
    });

    it('shows the contextual permission text of an access-denied save, never its detail', () => {
      service.saveDraft.mockReturnValue(throwError(() => accessDenied()));
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

      expect(page.saveError()).toBe('theoretical.attempt.errors.writeForbidden');
      expect(page.saveError()).not.toContain('user 42');
    });

    it('explains a 404 and a 403 on load, not the raw problem', () => {
      service.view.mockReturnValue(throwError(() => problem(404, 'Attempt not found')));
      expect(render().loadError()).toBe('theoretical.attempt.errors.notFound');
    });

    it('explains a 403 as missing permission without asserting ownership', () => {
      service.view.mockReturnValue(throwError(() => problem(403, 'Forbidden')));
      expect(render().loadError()).toBe('theoretical.attempt.errors.forbidden');
    });

    /** The backend's deadline 409 as the interceptor throws it (HU102). */
    const deadlinePassed = (): ApiError => {
      const body: ProblemDetails = {
        type: 'about:blank',
        title: 'Conflict',
        status: 409,
        detail: 'el plazo del intento ya paso',
        instance: '/attempts/a1/draft',
        requestId: 'r1',
        code: 'THEORY_ATTEMPT_DEADLINE_PASSED',
      };
      return new ApiError(body, problemTypeSlug(body));
    };

    it('submits when the time is up even if the last save arrives after the deadline (HU102 CA2)', () => {
      service.saveDraft.mockReturnValue(throwError(() => deadlinePassed()));
      service.submit.mockReturnValue(
        of({ ...open, status: 'NO_ANSWERS', submitted: true, correction: 'IMMEDIATE' }),
      );
      const page = render();

      page.answer(7, { value: true });
      page.timeUp();

      expect(service.submit).toHaveBeenCalledWith(ATTEMPT);
      expect(page.submitted()).toBe(true);
      expect(page.submitError()).toBeNull();
    });

    it("says the deadline passed in the student's words, not the backend's (HU102)", () => {
      service.submit.mockReturnValue(throwError(() => deadlinePassed()));
      const page = render();

      page.submit();

      expect(page.submitError()).toBe('theoretical.attempt.errors.deadlinePassed');
    });
  });

  it('flushes the pending answer before submitting, then shows the grade and its detail (HU62)', () => {
    service.submit.mockReturnValue(
      of({
        ...open,
        status: 'GRADED',
        submitted: true,
        correction: 'IMMEDIATE',
        grade: 100,
        items: [{ itemVersionId: 7, pointsObtained: 100, pointsPossible: 100 }],
      }),
    );
    const page = render();

    page.answer(7, { value: true });
    page.submit();
    vi.advanceTimersByTime(ANIMATION_MS);
    page.openDetail();
    fixture.detectChanges();

    expect(service.saveDraft).toHaveBeenCalledTimes(1);
    expect(service.submit).toHaveBeenCalledWith(ATTEMPT);
    expect(page.submitted()).toBe(true);
    expect(pageText()).toContain('Nota del intento 100 / 100');
    // The question by question detail is in the review page, not in the summary.
    expect((fixture.nativeElement as HTMLElement).querySelector('.result-row')).toBeNull();

    // Entregado: ya no se guarda nada.
    page.answer(7, { value: false });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    expect(service.saveDraft).toHaveBeenCalledTimes(1);
  });

  it('tells the roadmap to refresh progress after a successful submission', () => {
    service.submit.mockReturnValue(
      of({ ...open, status: 'GRADED', submitted: true, correction: 'IMMEDIATE', grade: 100 }),
    );
    const page = render();
    const broadcast = vi.spyOn(TestBed.inject(SyncChannelService), 'broadcast');

    page.submit();

    expect(broadcast).toHaveBeenCalledWith({ type: 'roadmap_updated' });
  });

  it('submits when the time is up even if the last save arrives after the deadline (HU102 CA2)', () => {
    service.saveDraft.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              code: 'THEORY_ATTEMPT_DEADLINE_PASSED',
              detail: 'el plazo del intento ya paso',
            },
          }),
      ),
    );
    service.submit.mockReturnValue(
      of({ ...open, status: 'NO_ANSWERS', submitted: true, correction: 'IMMEDIATE' }),
    );
    const page = render();

    page.answer(7, { value: true });
    page.timeUp();

    expect(service.saveDraft).toHaveBeenCalledTimes(1);
    expect(service.submit).toHaveBeenCalledWith(ATTEMPT);
    expect(page.submitted()).toBe(true);
    expect(page.submitError()).toBeNull();
  });

  describe('when the engine closes the attempt itself (HU102 pt2)', () => {
    it('does not submit at zero with SUBMIT: it waits for the engine and then shows the result', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      const page = render();
      service.result.mockReset();
      service.result
        .mockReturnValueOnce(of({ ...open, status: 'DEADLINE_PASSED' as const }))
        .mockReturnValue(
          of({
            ...open,
            status: 'GRADED' as const,
            submitted: true,
            grade: 100,
            correction: 'IMMEDIATE',
          }),
        );

      page.timeUp();
      vi.advanceTimersByTime(0);

      expect(service.submit).not.toHaveBeenCalled();
      expect(page.waitingForEngine()).toBe(true);
      expect(page.result()?.status).toBe('DEADLINE_PASSED');

      vi.advanceTimersByTime(ENGINE_CLOSE_POLL_MS);

      expect(service.submit).not.toHaveBeenCalled();
      expect(page.submitted()).toBe(true);
      expect(page.delivery()).toBe('idle');
      expect(page.waitingForEngine()).toBe(false);

      vi.advanceTimersByTime(ENGINE_CLOSE_POLL_MS * 3);
      expect(service.result).toHaveBeenCalledTimes(2);
    });

    it('does not submit at zero with CLOSE: it waits until the engine closes it', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'CLOSE' as const }));
      const page = render();
      service.result.mockReset();
      service.result
        .mockReturnValueOnce(of({ ...open, status: 'DEADLINE_PASSED' as const }))
        .mockReturnValue(of({ ...open, status: 'CLOSED_BY_ENGINE' as const }));

      page.timeUp();
      vi.advanceTimersByTime(0);
      fixture.detectChanges();

      expect(service.submit).not.toHaveBeenCalled();
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.closingTitle');

      vi.advanceTimersByTime(ENGINE_CLOSE_POLL_MS);
      fixture.detectChanges();

      expect(page.result()?.status).toBe('CLOSED_BY_ENGINE');
      expect(page.submitted()).toBe(false);
      expect(page.waitingForEngine()).toBe(false);
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.closedTitle');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-attempt-stepper'),
      ).toBeNull();
    });

    it('says the result has not arrived when the wait runs out, and asks again on retry', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      const page = render();
      service.result.mockReset();
      service.result.mockReturnValue(of({ ...open, status: 'DEADLINE_PASSED' as const }));

      page.timeUp();
      vi.advanceTimersByTime(ENGINE_CLOSE_POLL_MS * ENGINE_CLOSE_POLL_LIMIT);
      fixture.detectChanges();

      expect(service.result).toHaveBeenCalledTimes(ENGINE_CLOSE_POLL_LIMIT);
      expect(page.engineWaitTimedOut()).toBe(true);
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.confirmingTitle');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-attempt-stepper'),
      ).toBeNull();

      service.result.mockReturnValue(
        of({
          ...open,
          status: 'GRADED' as const,
          submitted: true,
          grade: 100,
          correction: 'IMMEDIATE',
        }),
      );
      page.retryEngineWait();
      vi.advanceTimersByTime(0);
      fixture.detectChanges();

      expect(page.engineWaitTimedOut()).toBe(false);
      expect(page.submitted()).toBe(true);
      expect(page.delivery()).toBe('idle');
      expect(service.submit).not.toHaveBeenCalled();
    });

    it('keeps waiting when it opens between the deadline and the engine closure', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      service.result.mockReturnValue(of({ ...open, status: 'DEADLINE_PASSED' as const }));
      const page = render();

      expect(page.waitingForEngine()).toBe(true);
      service.result.mockReturnValue(
        of({
          ...open,
          status: 'GRADED' as const,
          submitted: true,
          grade: 100,
          correction: 'IMMEDIATE',
        }),
      );
      vi.advanceTimersByTime(ENGINE_CLOSE_POLL_MS);

      expect(page.submitted()).toBe(true);
      expect(service.submit).not.toHaveBeenCalled();
    });

    const graded: AttemptResult = {
      ...open,
      status: 'GRADED',
      submitted: true,
      grade: 100,
      correction: 'IMMEDIATE',
    };

    it('shows the questions of the next attempt when the student moves to it during the wait', () => {
      const OTHER = '9b2f1c3e-0000-4000-8000-000000000001';
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      const page = render();
      service.result.mockReturnValue(of({ ...open, status: 'DEADLINE_PASSED' as const }));
      page.timeUp();
      vi.advanceTimersByTime(0);
      expect(page.waitingForEngine()).toBe(true);

      service.result.mockReturnValue(of({ ...open, attemptId: OTHER }));
      sessionStorage.setItem(`tc.attempt-mode.${OTHER}`, 'CLASSIC');
      fixture.componentRef.setInput('attemptId', OTHER);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(page.waitingForEngine()).toBe(false);
      expect(page.engineWaitTimedOut()).toBe(false);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-attempt-stepper'),
      ).not.toBeNull();
    });

    it('still says what happens and offers to retry when every request fails', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      const page = render();
      service.result.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));

      page.timeUp();
      vi.advanceTimersByTime(0);
      fixture.detectChanges();

      expect(page.result()?.status).toBe('OPEN');
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.closingSubmit');

      vi.advanceTimersByTime(ENGINE_CLOSE_POLL_MS * ENGINE_CLOSE_POLL_LIMIT);
      fixture.detectChanges();

      expect(page.engineWaitTimedOut()).toBe(true);
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.confirmingTitle');
      expect(pageText()).toContain('theoretical.attempt.engineWait.retry');
    });

    it('does not drop a request slower than the polling interval', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      const page = render();
      service.result.mockClear();
      service.result.mockReturnValue(timer(ENGINE_CLOSE_POLL_MS + 2000).pipe(map(() => graded)));

      page.timeUp();
      vi.advanceTimersByTime(ENGINE_CLOSE_POLL_MS + 2000);

      expect(page.submitted()).toBe(true);
      expect(service.result).toHaveBeenCalledTimes(1);
    });

    it('a restart in the middle of the wait does not end as a timeout', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      const page = render();
      service.result.mockReturnValue(of({ ...open, status: 'DEADLINE_PASSED' as const }));
      page.timeUp();
      vi.advanceTimersByTime(0);

      service.result.mockReturnValue(of(open));
      page.restart();
      vi.advanceTimersByTime(0);

      expect(page.engineWaitTimedOut()).toBe(false);
      expect(page.waitingForEngine()).toBe(false);
    });

    it('lets the roadmap refresh and fixes every answer when the engine hands the attempt in', () => {
      service.view.mockReturnValue(
        of({ ...view, onTimeLimit: 'SUBMIT' as const, navigation: 'FORWARD_ONLY' as const }),
      );
      const page = render();
      const broadcast = vi.spyOn(TestBed.inject(SyncChannelService), 'broadcast');
      service.result.mockReturnValue(of(graded));

      page.timeUp();
      vi.advanceTimersByTime(0);

      expect(broadcast).toHaveBeenCalledWith({ type: 'roadmap_updated' });
      expect([...page.committed()]).toEqual([7]);
      expect(page.delivery()).toBe('idle');
    });

    it('in the arcade, the closing screen replaces the scene: no walkway, and it never submits', () => {
      service.view.mockReturnValue(
        of({ ...view, onTimeLimit: 'SUBMIT' as const, presentationMode: 'ARCADE' as const }),
      );
      const page = render();
      service.result.mockReturnValue(of({ ...open, status: 'DEADLINE_PASSED' as const }));

      page.timeUp();
      vi.advanceTimersByTime(0);
      fixture.detectChanges();

      const element = fixture.nativeElement as HTMLElement;
      expect(page.arcade()).toBe(true);
      expect(element.querySelector('app-arcade-walkway')).toBeNull();
      expect(element.querySelector('app-attempt-deadline-closure')).not.toBeNull();
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.closingSubmit');
      page.submit();
      expect(service.submit).not.toHaveBeenCalled();

      service.result.mockReturnValue(of(graded));
      vi.advanceTimersByTime(ENGINE_CLOSE_POLL_MS);
      fixture.detectChanges();

      expect(page.submitted()).toBe(true);
      expect(page.delivery()).toBe('idle');
      expect(element.querySelector('app-arcade-walkway')).toBeNull();
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.deliveredTitle');
    });

    it('in the arcade, an attempt the engine closed with CLOSE says so, without the scene', () => {
      service.view.mockReturnValue(
        of({ ...view, onTimeLimit: 'CLOSE' as const, presentationMode: 'ARCADE' as const }),
      );
      service.result.mockReturnValue(of({ ...open, status: 'CLOSED_BY_ENGINE' as const }));
      render();
      fixture.detectChanges();

      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.closedTitle');
      expect((fixture.nativeElement as HTMLElement).querySelector('app-arcade-walkway')).toBeNull();
    });

    it('autosaves at once close to the deadline, so an answer within the time is not lost', () => {
      const serverTime = '2026-10-17T20:00:00.000Z';
      service.view.mockReturnValue(
        of({
          ...view,
          onTimeLimit: 'SUBMIT' as const,
          serverTime,
          closesAt: new Date(Date.parse(serverTime) + 200).toISOString(),
        }),
      );
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(0);

      expect(service.saveDraft).toHaveBeenCalledTimes(1);
    });

    it('at zero with the confirmation open, locks the page: no game, no clock, no delivery', () => {
      service.view.mockReturnValue(
        of({ ...view, onTimeLimit: 'SUBMIT' as const, presentationMode: 'ARCADE' as const }),
      );
      const page = render();
      page.askToSubmit();
      service.result.mockReturnValue(of({ ...open, status: 'DEADLINE_PASSED' as const }));

      page.timeUp();
      vi.advanceTimersByTime(0);
      fixture.detectChanges();

      const element = fixture.nativeElement as HTMLElement;
      expect(page.deadlineLocked()).toBe(true);
      expect(page.delivery()).toBe('idle');
      expect(element.querySelector('app-arcade-walkway')).toBeNull();
      expect(element.querySelector('app-attempt-timer')).toBeNull();
      expect(element.querySelector('generic-confirm-modal')).toBeNull();
      expect(element.querySelector('app-attempt-deadline-closure')).not.toBeNull();

      page.submit();
      expect(service.submit).not.toHaveBeenCalled();
    });

    it('in the classic view, the closing screen replaces the questions and the clock', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      const page = render();
      service.result.mockReturnValue(of({ ...open, status: 'DEADLINE_PASSED' as const }));

      page.timeUp();
      vi.advanceTimersByTime(0);
      fixture.detectChanges();

      const element = fixture.nativeElement as HTMLElement;
      expect(element.querySelector('app-attempt-stepper')).toBeNull();
      expect(element.querySelector('app-attempt-timer')).toBeNull();
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.closingTitle');
      expect(pageText()).not.toContain('theoretical.attempt.engineWait');
    });

    it('when the result stays open, the same screen says it is still confirming and asks again on retry', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'CLOSE' as const }));
      const page = render();
      service.result.mockReset();
      service.result.mockReturnValue(of({ ...open, status: 'DEADLINE_PASSED' as const }));

      page.timeUp();
      vi.advanceTimersByTime(ENGINE_CLOSE_POLL_MS * ENGINE_CLOSE_POLL_LIMIT);
      fixture.detectChanges();

      expect(page.deadlineClosure()).toBe('confirming');
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.confirmingTitle');
      const asked = service.result.mock.calls.length;

      service.result.mockReturnValue(of({ ...open, status: 'CLOSED_BY_ENGINE' as const }));
      page.retryEngineWait();
      vi.advanceTimersByTime(0);
      fixture.detectChanges();

      expect(service.result.mock.calls.length).toBeGreaterThan(asked);
      expect(page.deadlineClosure()).toBe('closed');
    });

    it('reloaded after the deadline, shows the closure the engine already made, without waiting', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'CLOSE' as const }));
      service.result.mockReturnValue(of({ ...open, status: 'CLOSED_BY_ENGINE' as const }));
      const page = render();
      fixture.detectChanges();

      expect(page.deadlineClosure()).toBe('closed');
      expect(page.engineWaitTimedOut()).toBe(false);
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.closedTitle');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-attempt-stepper'),
      ).toBeNull();
    });

    it('reloaded after a SUBMIT delivered past the deadline, shows its review as always', () => {
      service.view.mockReturnValue(
        of({
          ...view,
          onTimeLimit: 'SUBMIT' as const,
          closesAt: '2026-10-15T12:00:00Z',
          serverTime: '2026-10-15T12:00:30Z',
        }),
      );
      service.result.mockReturnValue(of({ ...graded, submittedAt: '2026-10-15T12:00:05Z' }));
      const page = render();
      fixture.detectChanges();

      expect(page.deadlineClosure()).toBeNull();
      expect(page.deadlineLocked()).toBe(false);
      expect(page.showDetail()).toBe(true);
      expect(service.awaitEngineClosure).not.toHaveBeenCalled();
    });

    it('a delivery already on its way when the time is up finishes, and the closure reads it', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      const delivered = new Subject<AttemptResult>();
      service.submit.mockReturnValue(delivered);
      const page = render();
      service.result.mockReturnValue(of(open));

      page.submit();
      page.timeUp();
      vi.advanceTimersByTime(0);
      expect(page.deadlineLocked()).toBe(true);

      delivered.next(graded);
      vi.advanceTimersByTime(0);
      fixture.detectChanges();

      expect(service.submit).toHaveBeenCalledTimes(1);
      expect(page.submitted()).toBe(true);
      expect(page.deadlineClosure()).toBe('graded');
    });

    it('a delivery the deadline refuses (409) is not sent again: the closure is read instead', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      service.submit.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: {
                code: 'THEORY_ATTEMPT_DEADLINE_PASSED',
                detail: 'el plazo del intento ya paso',
              },
            }),
        ),
      );
      const page = render();
      // The engine closes the attempt only after the student asked to deliver.
      service.result.mockReturnValue(of({ ...open, status: 'CLOSED_BY_ENGINE' as const }));

      page.submit();
      vi.advanceTimersByTime(0);
      fixture.detectChanges();

      expect(service.submit).toHaveBeenCalledTimes(1);
      expect(page.submitError()).toBeNull();
      expect(page.deadlineClosure()).toBe('closed');
    });

    it('a delivery under review says it is still being graded, and nothing keeps polling', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      const page = render();
      service.result.mockReset();
      service.result.mockReturnValue(
        of({
          ...open,
          status: 'UNDER_REVIEW' as const,
          submitted: true,
          correction: 'DEFERRED' as const,
        }),
      );

      page.timeUp();
      vi.advanceTimersByTime(ENGINE_CLOSE_POLL_MS * 3);
      fixture.detectChanges();

      expect(page.deadlineClosure()).toBe('underReview');
      expect(pageText()).toContain('theoretical.attempt.deadlineClosure.underReview');
      expect(service.result).toHaveBeenCalledTimes(1);
    });

    it('a graded delivery after the deadline offers its result, which opens the summary', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'SUBMIT' as const }));
      const page = render();
      service.result.mockReset();
      service.result.mockReturnValue(of(graded));

      page.timeUp();
      vi.advanceTimersByTime(0);
      fixture.detectChanges();

      expect(page.deadlineClosure()).toBe('graded');
      const element = fixture.nativeElement as HTMLElement;
      const viewResult = [...element.querySelectorAll('generic-button')].find(button =>
        button.textContent?.includes('theoretical.attempt.deadlineClosure.viewResult'),
      );
      expect(viewResult).toBeDefined();
      (viewResult as HTMLElement).click();
      fixture.detectChanges();

      expect(page.deadlineSummaryOpen()).toBe(true);
      expect(element.querySelector('app-attempt-summary')).not.toBeNull();
    });

    it('still submits at zero with MARK_LATE, as before', () => {
      service.view.mockReturnValue(of({ ...view, onTimeLimit: 'MARK_LATE' as const }));
      service.submit.mockReturnValue(
        of({ ...open, status: 'NO_ANSWERS', submitted: true, correction: 'IMMEDIATE' }),
      );
      const page = render();

      page.timeUp();

      expect(service.submit).toHaveBeenCalledWith(ATTEMPT);
    });
  });

  it('does not submit when the save fails for another reason', () => {
    service.saveDraft.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    const page = render();

    page.answer(7, { value: true });
    page.timeUp();

    expect(service.submit).not.toHaveBeenCalled();
    expect(page.saveState()).toBe('error');
  });

  it('does not submit when the save gets a 409 that is not the deadline', () => {
    service.saveDraft.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { code: 'THEORY_ATTEMPT_FORWARD_ONLY', detail: 'la respuesta ya estaba fijada' },
          }),
      ),
    );
    const page = render();

    page.answer(7, { value: true });
    page.timeUp();

    expect(service.submit).not.toHaveBeenCalled();
    expect(page.saveState()).toBe('error');
  });

  it("says the deadline passed in the student's words, not the backend's (HU102)", () => {
    service.submit.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              code: 'THEORY_ATTEMPT_DEADLINE_PASSED',
              detail: 'el plazo del intento ya paso',
            },
          }),
      ),
    );
    const page = render();

    page.submit();

    expect(page.submitError()).toBe('theoretical.attempt.errors.deadlinePassed');
  });

  describe('once the deadline passed (DEADLINE_PASSED)', () => {
    beforeEach(() => {
      service.result.mockReturnValue(of({ ...open, status: 'DEADLINE_PASSED' }));
    });

    it('shows it is pending and no longer lets the student answer', () => {
      const page = render();

      expect(page.canAnswer()).toBe(false);
      expect(pageText()).toContain('Pendiente de corrección');
      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      expect(service.saveDraft).not.toHaveBeenCalled();
    });

    it('still offers to submit, without saving, so the attempt gets closed', () => {
      service.submit.mockReturnValue(
        of({ ...open, status: 'NO_ANSWERS', submitted: true, correction: 'IMMEDIATE' }),
      );
      const page = render();
      expect(pageText()).toContain('theoretical.attempt.stepper.submit');

      page.askToSubmit();
      expect(page.lateNote()).toBe('theoretical.attempt.confirm.noteLate');
      page.submit();
      vi.advanceTimersByTime(ANIMATION_MS);
      fixture.detectChanges();

      expect(service.saveDraft).not.toHaveBeenCalled();
      expect(service.submit).toHaveBeenCalledWith(ATTEMPT);
      expect(pageText()).toContain('Entregado sin respuestas');
      expect(pageText()).not.toContain('theoretical.attempt.stepper.submit');
    });
  });

  it('can ask to submit again when a confirmed delivery could not run', () => {
    const page = render();
    page.askToSubmit();
    expect(page.delivery()).toBe('confirm');

    // Something else is already handing the attempt in when the student confirms.
    page.submitting.set(true);
    page.submit();

    expect(page.delivery()).toBe('idle');
    expect(service.submit).not.toHaveBeenCalled();
    page.submitting.set(false);
    page.askToSubmit();
    expect(page.delivery()).toBe('confirm');
  });

  // #2433: Motor answers the life outcome PENDING on purpose while a professor still has to grade,
  // which can take days. The page shows the state of the attempt, not a lives wait with a retry.
  describe('an attempt a professor still has to grade (#2433)', () => {
    const motorPending = {
      kind: 'pending' as const,
      attemptId: ATTEMPT,
      status: 'PENDING' as const,
      pendingReason: null,
      lifeDelta: null,
      reason: null,
      resultRevision: null,
      confirmedAt: null,
    };

    it('shows the correction notice and does not ask Motor for the life outcome', () => {
      const resolve = vi
        .spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve')
        .mockReturnValue(of(motorPending));
      service.result.mockReturnValue(
        of({ ...open, status: 'UNDER_REVIEW', submitted: true, correction: 'DEFERRED' }),
      );
      const page = render();

      expect(resolve).not.toHaveBeenCalled();
      expect(page.feedbackConfirmed()).toBe(true);
      expect(pageText()).toContain('En corrección por el profesor');
      expect(pageText()).toContain('queda reservada hasta entonces');
      expect(pageText()).not.toContain('Confirmando el resultado de tus vidas');
      expect(pageText()).not.toContain('Todavía no pudimos confirmar el resultado de tus vidas');
    });

    it('shows no reward, since the lives are not settled yet', () => {
      service.result.mockReturnValue(
        of({ ...open, status: 'UNDER_REVIEW', submitted: true, correction: 'DEFERRED' }),
      );
      const page = render();

      expect(page.confirmedReward()).toBeNull();
    });

    it('waits for the life outcome again once the attempt is graded', () => {
      const resolve = vi
        .spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve')
        .mockReturnValue(of({ ...motorPending, resultRevision: 1 }));
      service.result.mockReturnValue(of({ ...open, status: 'GRADED', submitted: true, grade: 73 }));
      const page = render();

      expect(resolve).toHaveBeenCalledWith(ATTEMPT);
      expect(page.feedbackConfirmed()).toBe(false);
      // The lives wait, with its retry, takes the place of the result: no grade, no summary.
      expect(page.lifeOutcome.value()?.kind).toBe('pending');
      expect(page.canRetryLife()).toBe(true);
      const shown = fixture.nativeElement as HTMLElement;
      expect(shown.querySelector('app-attempt-result')).toBeNull();
      expect(shown.querySelector('app-attempt-summary')).toBeNull();
    });
  });

  it('shows the professor is grading and keeps the answers read-only (UNDER_REVIEW)', () => {
    service.result.mockReturnValue(
      of({ ...open, status: 'UNDER_REVIEW', submitted: true, correction: 'DEFERRED' }),
    );
    const page = render();

    expect(page.canAnswer()).toBe(false);
    // The notice of the state stays: the summary card only comes with a grade.
    expect(pageText()).toContain('En corrección por el profesor');
    expect(pageText()).not.toContain('Nota del intento');
  });

  describe('the items of an attempt graded by hand', () => {
    const settleMock = (): ReturnType<typeof vi.fn> =>
      (TestBed.inject(AttemptSettlementService) as unknown as { settle: ReturnType<typeof vi.fn> })
        .settle;
    const shield = {
      id: 'shield-1',
      effect: 'ABSORB_FAILURE',
      name: 'Escudo',
      art: { kind: 'shield' as const, tier: 1 },
      remainingUses: 2,
      maxCharges: 2,
    };
    const coinBoost = {
      id: 'coins-1',
      effect: 'BOOST_COINS',
      name: 'Moneditas',
      art: { kind: 'coins-boost' as const, tier: 1 },
      remainingUses: 1,
      maxCharges: 3,
    };
    const nothing = {
      kind: 'nothing' as const,
      verdict: 'failed' as const,
      xp: 0,
      facts: { attemptNumber: 1, submittedAt: null, durationSeconds: 10, courseId: null },
      lifeOutcome: 'shielded' as const,
      livesNow: 2,
      maxLives: 3,
      legacyFallback: true,
      legacyItems: { consumed: [coinBoost], kept: [shield], pending: false },
    };

    beforeEach(() => {
      localStorage.removeItem(`theory-item-recap-seen:${ATTEMPT}`);
    });

    it('says the items stay reserved while the professor grades, not that they could not be read', () => {
      service.result.mockReturnValue(
        of({ ...open, status: 'UNDER_REVIEW', submitted: true, correction: 'DEFERRED' }),
      );
      const page = render();

      expect(page.attemptItems()).toEqual({ consumed: [], pending: true, awaitingReview: true });
    });

    it('says no item was spent when the correction ran out, not that they could not be read', () => {
      service.result.mockReturnValue(
        of({ ...open, status: 'CORRECTION_EXPIRED', submitted: true, correction: 'DEFERRED' }),
      );
      const page = render();

      expect(page.attemptItems()).toEqual({ consumed: [], pending: false });
    });

    it('recaps the kept shield and a boost that had nothing to multiply', () => {
      settleMock().mockReturnValue(of(nothing));
      service.result.mockReturnValue(
        of({ ...open, status: 'GRADED', submitted: true, grade: 0, correction: 'IMMEDIATE' }),
      );
      const page = render();

      expect(page.itemRecapItems().map(({ id, used, noGain }) => ({ id, used, noGain }))).toEqual([
        { id: 'coins-1', used: true, noGain: true },
        { id: 'shield-1', used: false, noGain: false },
      ]);
    });

    it('settles again and owes the recap when the grade arrives while the page is open', () => {
      service.result.mockReturnValue(
        of({ ...open, status: 'UNDER_REVIEW', submitted: true, correction: 'DEFERRED' }),
      );
      const page = render();
      const settle = settleMock();
      const before = settle.mock.calls.length;
      expect(page.showItemRecap()).toBe(false);

      settle.mockReturnValue(of(nothing));
      service.result.mockReturnValue(
        of({ ...open, status: 'GRADED', submitted: true, grade: 0, correction: 'DEFERRED' }),
      );
      vi.advanceTimersByTime(15_000);
      fixture.detectChanges();

      expect(page.result()?.status).toBe('GRADED');
      // A fresh settlement (not a reopened read): it waits for the movements the grade brings.
      expect(settle.mock.calls.length).toBe(before + 1);
      expect(settle.mock.calls.at(-1)?.[3]).toEqual({ reopened: false });
      expect(page.showItemRecap()).toBe(true);
    });

    it('shows the recap once when the student opens an attempt graded by hand since', () => {
      settleMock().mockReturnValue(of(nothing));
      service.result.mockReturnValue(
        of({ ...open, status: 'GRADED', submitted: true, grade: 0, correction: 'DEFERRED' }),
      );
      const page = render();

      expect(page.showItemRecap()).toBe(true);
      page.openSummary();
      expect(page.showItemRecap()).toBe(false);
      expect(localStorage.getItem(`theory-item-recap-seen:${ATTEMPT}`)).not.toBeNull();
    });

    it('does not owe the recap of an attempt graded at once', () => {
      settleMock().mockReturnValue(of(nothing));
      service.result.mockReturnValue(
        of({ ...open, status: 'GRADED', submitted: true, grade: 0, correction: 'IMMEDIATE' }),
      );
      const page = render();

      expect(page.showItemRecap()).toBe(false);
    });
  });

  it('explains a 403 as missing permission without asserting ownership', () => {
    service.view.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
    const page = render();

    expect(page.loadError()).toBe('theoretical.attempt.errors.forbidden');
  });

  it('shows partial scores without a final grade after a deferred submission (HU33)', () => {
    service.submit.mockReturnValue(
      of({
        ...open,
        status: 'UNDER_REVIEW',
        submitted: true,
        correction: 'DEFERRED',
        items: [
          { itemVersionId: 7, pointsObtained: 25, pointsPossible: 25 },
          { itemVersionId: 8, pointsObtained: null, pointsPossible: 75 },
        ],
      }),
    );
    const page = render();
    page.submit();
    vi.advanceTimersByTime(ANIMATION_MS);
    page.openDetail();
    fixture.detectChanges();

    expect(pageText()).toContain('En corrección');
    // Only the notice: the question by question detail stays in "Ver mis respuestas".
    expect(pageText()).not.toContain('Corrección parcial');
    expect(pageText()).not.toContain('25,00 / 25,00');
    expect(pageText()).not.toContain('Nota del intento');
    expect(pageText()).not.toContain('theoretical.attempt.stepper.submit');
    expect(page.canAnswer()).toBe(false);
    // The walkway still gets its marks, to end with its sign, but all waiting: the corrected one
    // does not tell how it went while the results may be hidden until the close (#2547).
    expect(page.outcomes()).toEqual({ 7: 'pending', 8: 'pending' });
  });

  it('autosaves multipleAnswers question answers with selectedIndexes in the draft (HU70 #3473)', () => {
    const multipleChoiceView = {
      contentId: 'c-2',
      questions: [
        {
          itemVersionId: 42,
          statement: 'Select all functional programming languages',
          type: 'MULTIPLE_CHOICE',
          points: 100,
          payload: {
            options: ['Haskell', 'C', 'Scala'],
            multipleAnswers: true,
          },
        },
      ],
      draft: null,
    };
    service.view.mockReturnValue(of(multipleChoiceView));
    const page = render();

    page.answer(42, { selectedIndexes: [0, 2] });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

    expect(service.saveDraft).toHaveBeenCalledTimes(1);
    expect(service.saveDraft).toHaveBeenCalledWith(ATTEMPT, [
      { itemVersionId: 42, response: { selectedIndexes: [0, 2] } },
    ]);
    expect(page.saveState()).toBe('saved');
  });

  it('loads mock questions with multipleAnswers and submits in dev mode (HU70 #3473)', async () => {
    const fixture = TestBed.createComponent(AttemptPageComponent);
    fixture.componentRef.setInput('attemptId', 'dev');
    fixture.detectChanges();
    TestBed.tick();
    await settleDevAttempts();
    fixture.detectChanges();
    const page = fixture.componentInstance;

    expect(page.view()?.contentId).toBe('dev-content');
    expect(page.view()?.questions[0].payload).toEqual({
      options: ['Java', 'TypeScript', 'Python', 'Go'],
      multipleAnswers: true,
    });
    expect(service.view).not.toHaveBeenCalled();

    page.answer(101, { selectedIndexes: [0, 1] });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    expect(page.saveState()).toBe('saved');

    page.submit();
    expect(page.submitted()).toBe(true);
    expect(page.result()?.status).toBe('GRADED');
    // Two of the three statically typed languages: 2/3 of 50 points; the second question, unanswered.
    expect(page.result()?.grade).toBe(33.33);
    expect(page.result()?.items).toEqual([
      { itemVersionId: 101, pointsObtained: 33.33, pointsPossible: 50 },
      { itemVersionId: 102, pointsObtained: 0, pointsPossible: 50 },
    ]);
  }, 15_000);

  it('removes the open arcade question when time expires and the result is submitted', async () => {
    const id = 'dev-arcade-pirate-island';
    sessionStorage.setItem(`tc.attempt-mode.${id}`, 'ARCADE');
    const fixture = TestBed.createComponent(AttemptPageComponent);
    fixture.componentRef.setInput('attemptId', id);
    fixture.detectChanges();
    TestBed.tick();
    await settleDevAttempts();
    fixture.detectChanges();
    const page = fixture.componentInstance;
    const walkway = fixture.debugElement.query(By.directive(ArcadeWalkwayComponent))
      .componentInstance as ArcadeWalkwayComponent;
    walkway.openIndex.set(0);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.question-dialog')).not.toBeNull();

    page.timeUp();
    fixture.detectChanges();
    expect(page.submitted()).toBe(true);
    expect(host.querySelector('.question-dialog')).toBeNull();
    expect(walkway.openIndex()).toBeNull();
  }, 15_000);

  it('keeps the stress attempt editable and submits selections made through the rendered controls', async () => {
    const id = 'dev-arcade-pirate-stress';
    sessionStorage.setItem(`tc.attempt-mode.${id}`, 'ARCADE');
    const fixture = TestBed.createComponent(AttemptPageComponent);
    fixture.componentRef.setInput('attemptId', id);
    fixture.detectChanges();
    TestBed.tick();
    await settleDevAttempts();
    fixture.detectChanges();
    const page = fixture.componentInstance;
    expect(page.view()?.closesAt).toBeNull();
    vi.advanceTimersByTime(16 * 60_000);
    fixture.detectChanges();
    expect(page.canAnswer()).toBe(true);
    const walkway = fixture.debugElement.query(By.directive(ArcadeWalkwayComponent))
      .componentInstance as ArcadeWalkwayComponent;
    walkway.openIndex.set(2);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const options = host.querySelectorAll<HTMLInputElement>(
      '.question-dialog input[type="checkbox"]',
    );
    expect(options.length).toBe(6);
    options[0].click();
    fixture.detectChanges();
    options[5].click();
    fixture.detectChanges();
    expect(page.answers()[9600]).toEqual({ selectedIndexes: [0, 5] });
    walkway.openIndex.set(null);
    walkway.confirmingExit.set(true);
    fixture.detectChanges();
    const submit = host.querySelector<HTMLButtonElement>(
      'section[arcadeDeliverySign] .sign-button:not(.secondary)',
    );
    expect(submit).not.toBeNull();
    submit!.click();
    fixture.detectChanges();
    expect(page.submitted()).toBe(true);
    expect(page.result()?.items.find(item => item.itemVersionId === 9600)?.pointsObtained).toBe(6);
    expect(service.submit).not.toHaveBeenCalled();
  }, 15_000);

  it('treats a test attempt id as a real attempt outside of development mode (PR #408)', async () => {
    vi.spyOn(DEV_GATE, 'isOpen').mockReturnValue(false);
    const fixture2 = TestBed.createComponent(AttemptPageComponent);
    fixture2.componentRef.setInput('attemptId', 'dev');
    fixture2.detectChanges();
    TestBed.tick();
    await settleDevAttempts();
    const page = fixture2.componentInstance;

    expect(page.dev()).toBe(false);
    expect(service.view).toHaveBeenCalledWith('dev');
    expect(page.view()?.contentId).toBe('c-1');
  }, 15_000);

  describe('the practice quiz: local, in production, counts for nothing', () => {
    const PRACTICE = 'practica';
    /** The five right answers, in the Spanish texts the page loads with the default language. */
    const RIGHT_ANSWERS: [number, unknown][] = [
      [9001, { selectedIndex: 1 }],
      [9002, { value: false }],
      [9003, { selectedIndexes: [0] }],
      [
        9004,
        {
          order: [
            'Elegir la vista (clásica o arcade)',
            'Responder las preguntas',
            'Entregar',
            'Ver la nota',
          ],
        },
      ],
      [
        9005,
        {
          pairs: [
            { left: 'Tienda', right: 'Comprar ítems' },
            { left: 'Mochila', right: 'Ver los ítems que tenés' },
            { left: 'Mi progreso', right: 'Ver tus notas' },
          ],
        },
      ],
    ];

    /** Opens the practice quiz as the route does; `mode` is the view the student picked before, if any. */
    const openPractice = async (
      mode: 'CLASSIC' | 'ARCADE' | null,
    ): Promise<AttemptPageComponent> => {
      if (mode) sessionStorage.setItem(`tc.attempt-mode.${PRACTICE}`, mode);
      fixture = TestBed.createComponent(AttemptPageComponent);
      fixture.componentRef.setInput('attemptId', PRACTICE);
      fixture.detectChanges();
      TestBed.tick();
      await settleDevAttempts();
      fixture.detectChanges();
      return fixture.componentInstance;
    };

    beforeEach(() => {
      vi.spyOn(DEV_GATE, 'isOpen').mockReturnValue(false);
    });

    it('is local and never calls the backend, from the opening to the grade (a)', async () => {
      const lifeOutcome = TestBed.inject(AttemptLifeOutcomeService);
      const lifeOutcomeSpy = vi.spyOn(lifeOutcome, 'resolve');
      const settlement = TestBed.inject(AttemptSettlementService);
      const nodeFeedback = TestBed.inject(NodeFeedbackService);
      const page = await openPractice('CLASSIC');

      expect(page.practice()).toBe(true);
      expect(page.dev()).toBe(false);
      expect(page.local()).toBe(true);
      expect(page.view()?.questions.length).toBe(5);

      for (const [id, response] of RIGHT_ANSWERS) page.answer(id, response);
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS * 2);
      page.submit();
      fixture.detectChanges();

      expect(page.submitted()).toBe(true);
      Object.values(service).forEach(mock => expect(mock).not.toHaveBeenCalled());
      expect(lifeOutcomeSpy).not.toHaveBeenCalled();
      expect(settlement.settle).not.toHaveBeenCalled();
      expect(nodeFeedback.settledSummary).not.toHaveBeenCalled();
      expect(nodeFeedback.summary).not.toHaveBeenCalled();
    });

    it('never starts the integrity capture, neither picking a view nor answering (b)', async () => {
      const integrity = TestBed.inject(IntegrityTelemetryService);
      const page = await openPractice(null);
      expect(page.needsModeChoice()).toBe(true);

      page.chooseMode('CLASSIC');
      fixture.detectChanges();
      page.chooseMode('ARCADE');
      fixture.detectChanges();
      page.answer(9001, { selectedIndex: 1 });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS * 2);

      expect(page.chosenMode()).toBe('ARCADE');
      expect(integrity.start).not.toHaveBeenCalled();
    });

    it('a test attempt does not start the integrity capture either (b)', async () => {
      // The test attempts exist in development mode only: this one is opened as such.
      vi.spyOn(DEV_GATE, 'isOpen').mockReturnValue(true);
      const integrity = TestBed.inject(IntegrityTelemetryService);
      fixture = TestBed.createComponent(AttemptPageComponent);
      fixture.componentRef.setInput('attemptId', 'dev-arcade-castle');
      fixture.detectChanges();
      TestBed.tick();
      await settleDevAttempts();
      fixture.detectChanges();
      const page = fixture.componentInstance;
      expect(page.dev()).toBe(true);

      page.chooseMode('ARCADE');
      fixture.detectChanges();

      expect(page.arcade()).toBe(true);
      expect(integrity.start).not.toHaveBeenCalled();
    });

    it('says it is practice in its title, with no banner over the questions (c)', async () => {
      const classic = await openPractice('CLASSIC');
      expect(classic.title()).toBe('theoretical.attempt.practice.title');
      expect((fixture.nativeElement as HTMLElement).querySelector('.practice-notice')).toBeNull();
    });

    it('names itself on the left and shows no time, which a real attempt does (c)', async () => {
      await openPractice('CLASSIC');
      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.attempt-header.practice')).not.toBeNull();
      expect(host.querySelector('.slot-time')).toBeNull();

      render();
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.attempt-header.practice'),
      ).toBeNull();
    });

    it('delivers with the primary colour, in the button and in the confirmation (c)', async () => {
      const page = await openPractice('CLASSIC');
      for (const [itemId, answer] of RIGHT_ANSWERS) page.answer(itemId, answer);
      for (let step = 1; step < RIGHT_ANSWERS.length; step++) page.next();
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelector('.slot-submit button')?.classList).toContain('tpi-btn-primary');

      page.askToSubmit();
      fixture.detectChanges();
      const modal = host.querySelector('generic-confirm-modal');
      expect(modal?.querySelector('.tpi-btn-danger')).toBeNull();
      expect(modal?.querySelector('.tpi-btn-primary')).not.toBeNull();
    });

    it('grades every right answer as 100 without sending it (d)', async () => {
      const page = await openPractice('CLASSIC');
      for (const [id, response] of RIGHT_ANSWERS) page.answer(id, response);
      page.submit();
      fixture.detectChanges();

      expect(page.result()?.status).toBe('GRADED');
      expect(page.result()?.grade).toBe(100);
      expect(service.submit).not.toHaveBeenCalled();
      expect(service.saveDraft).not.toHaveBeenCalled();
    });

    it('offers no review, says the result counts for nothing, and restarts as practice (f)', async () => {
      const page = await openPractice('CLASSIC');
      for (const [id, response] of RIGHT_ANSWERS) page.answer(id, response);
      page.submit();
      vi.advanceTimersByTime(ANIMATION_MS);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('generic-tabs')).toBeNull();
      expect(host.textContent).not.toContain('practicalReview.tabs.openTechnical');
      expect(host.querySelector('.practice-result-note')?.textContent).toContain(
        'theoretical.attempt.practice.resultNote',
      );
      expect(host.querySelector('.practice-notice')).toBeNull();
      expect(host.textContent).toContain('theoretical.attempt.practice.restart');
      expect(host.textContent).not.toContain('theoretical.attempt.dev.restart');
    });

    it('is titled as practice, never claims a save and leads back home, not to the attempts', async () => {
      const page = await openPractice('CLASSIC');
      const [id, response] = RIGHT_ANSWERS[0];
      page.answer(id, response);
      vi.advanceTimersByTime(ANIMATION_MS);
      fixture.detectChanges();

      expect(page.title()).toBe('theoretical.attempt.practice.title');
      expect(page.showSaveBadge()).toBe(false);

      for (const [itemId, answer] of RIGHT_ANSWERS) page.answer(itemId, answer);
      page.submit();
      vi.advanceTimersByTime(ANIMATION_MS);
      fixture.detectChanges();

      const back = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="review-back"]',
      );
      expect(back?.getAttribute('aria-label')).toBe('theoretical.attempt.practice.backHome');
    });

    describe('Enter', () => {
      const pressEnter = (on: EventTarget = document): void => {
        on.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        fixture.detectChanges();
      };

      it('goes to the next question, as «Siguiente» does', async () => {
        const page = await openPractice('CLASSIC');
        expect(page.currentIndex()).toBe(0);

        pressEnter();

        expect(page.currentIndex()).toBe(1);
      });

      it('asks to deliver on the last question, as «Entregar» does', async () => {
        const page = await openPractice('CLASSIC');
        for (const [itemId, answer] of RIGHT_ANSWERS) page.answer(itemId, answer);
        for (let step = 1; step < RIGHT_ANSWERS.length; step++) page.next();
        fixture.detectChanges();
        expect(page.canDeliver()).toBe(true);

        pressEnter();

        expect(page.delivery()).toBe('confirm');
      });

      it('does not move on over the arcade scene, which has no stepper', async () => {
        const page = await openPractice('ARCADE');
        expect(page.arcade()).toBe(true);

        pressEnter();

        expect(page.currentIndex()).toBe(0);
        expect(page.delivery()).toBe('idle');
      });

      it('leaves Enter to an option outside the question', async () => {
        const page = await openPractice('CLASSIC');
        const radio = document.body.appendChild(document.createElement('input'));
        radio.type = 'radio';

        pressEnter(radio);
        radio.remove();

        expect(page.currentIndex()).toBe(0);
      });

      it('leaves Enter to a button, which does what it says', async () => {
        const page = await openPractice('CLASSIC');
        const button = document.body.appendChild(document.createElement('button'));

        pressEnter(button);
        button.remove();

        expect(page.currentIndex()).toBe(0);
      });

      it('does not move on while the view picker is open', async () => {
        const page = await openPractice(null);
        expect(page.needsModeChoice()).toBe(true);

        pressEnter();

        expect(page.currentIndex()).toBe(0);
      });
    });

    describe('opened by the onboarding tour', () => {
      const announce = vi.fn();

      /** Opens the practice quiz with these query params, answers it all and delivers it. */
      const finish = async (query: Record<string, string>): Promise<void> => {
        announce.mockClear();
        vi.spyOn(TestBed.inject(StudentTourState), 'announce').mockImplementation(announce);
        const route = TestBed.inject(ActivatedRoute);
        const { snapshot, queryParamMap } = routeWith(query);
        Object.defineProperty(route, 'queryParamMap', { value: queryParamMap, configurable: true });
        Object.defineProperty(route.snapshot, 'queryParamMap', {
          value: snapshot.queryParamMap,
          configurable: true,
        });
        const page = await openPractice('CLASSIC');
        for (const [itemId, answer] of RIGHT_ANSWERS) page.answer(itemId, answer);
        page.submit();
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(ANIMATION_MS);
      };

      it('announces its end to the tour, with the course it came from', async () => {
        await finish({ courseId: 'c1', tour: '1' });

        await vi.waitFor(() => expect(announce).toHaveBeenCalledTimes(1));
        expect(announce).toHaveBeenCalledWith('theoryDone', 'c1');
      });

      it('says nothing to the tour when the tour did not open it', async () => {
        await finish({ courseId: 'c1' });
        await vi.advanceTimersByTimeAsync(ANIMATION_MS);

        expect(announce).not.toHaveBeenCalled();
      });
    });

    it('leads back to the course it was opened from, as the onboarding tour does', async () => {
      const route = TestBed.inject(ActivatedRoute);
      const { snapshot, queryParamMap } = routeWith({ courseId: 'c1' });
      Object.defineProperty(route, 'queryParamMap', { value: queryParamMap, configurable: true });
      Object.defineProperty(route.snapshot, 'queryParamMap', {
        value: snapshot.queryParamMap,
        configurable: true,
      });
      const page = await openPractice('CLASSIC');

      for (const [itemId, answer] of RIGHT_ANSWERS) page.answer(itemId, answer);
      page.submit();
      vi.advanceTimersByTime(ANIMATION_MS);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const back = host.querySelector('[data-testid="review-back"]');
      expect(back?.getAttribute('aria-label')).toBe('theoretical.attempt.practice.backCourse');
      // `?courseId=` would offer the roadmap's world on a real attempt; the practice has none.
      expect(host.textContent).not.toContain('theoretical.attempt.header.backToRoadmap');
    });
  });

  for (const attemptId of ['dev-arcade-bridge', 'dev-arcade-order', 'dev-arcade-cyberpunk']) {
    it(`loads the ${attemptId} demo without engine requests or repeated loading`, async () => {
      fixture = TestBed.createComponent(AttemptPageComponent);
      sessionStorage.setItem(`tc.attempt-mode.${attemptId}`, 'ARCADE');
      fixture.componentRef.setInput('attemptId', attemptId);
      fixture.detectChanges();
      TestBed.tick();
      await settleDevAttempts();
      fixture.detectChanges();
      const page = fixture.componentInstance;
      const content = page.view();
      expect(content?.questions.length).toBeGreaterThan(0);
      expect(page.arcade()).toBe(true);
      for (let pass = 0; pass < 5; pass++) {
        TestBed.tick();
        fixture.detectChanges();
        expect(page.loading()).toBe(false);
        expect(page.view()).toBe(content);
      }
      expect(service.view).not.toHaveBeenCalled();
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-arcade-walkway'),
      ).not.toBeNull();
    });
  }

  /** Opens the castle test attempt in the arcade and answers one question. */
  const playCastle = async (): Promise<{
    fixture: ComponentFixture<AttemptPageComponent>;
    page: AttemptPageComponent;
    walkway: ArcadeWalkwayComponent;
  }> => {
    const fixture = TestBed.createComponent(AttemptPageComponent);
    sessionStorage.setItem('tc.attempt-mode.dev-arcade-castle', 'ARCADE');
    fixture.componentRef.setInput('attemptId', 'dev-arcade-castle');
    fixture.detectChanges();
    TestBed.tick();
    await settleDevAttempts();
    fixture.detectChanges();
    fixture.detectChanges();
    const page = fixture.componentInstance;
    const walkway = fixture.debugElement.query(By.css('app-arcade-walkway'))
      .componentInstance as ArcadeWalkwayComponent;
    page.answer(204, { selectedIndex: 1 });
    return { fixture, page, walkway };
  };

  it('gives the walkway the outcome of each question once the delivery status goes away (HU74)', async () => {
    const { fixture, page, walkway } = await playCastle();

    expect(walkway.outcomes()).toBeNull();

    page.submit();
    fixture.detectChanges();

    // The outcomes start the tour back: not while "¡Entrega exitosa!" is on screen.
    expect(page.outcomes()).not.toBeNull();
    expect(walkway.outcomes()).toBeNull();

    // The tick goes by itself, with nothing to press, and the tour back comes next.
    vi.advanceTimersByTime(ANIMATION_MS);
    fixture.detectChanges();

    expect(page.delivery()).toBe('idle');
    expect(walkway.outcomes()).toEqual(page.outcomes());
  });

  it('starts the tour back as soon as the student presses "Ver resultado" (HU74)', async () => {
    const { fixture, page, walkway } = await playCastle();
    page.submit();
    vi.advanceTimersByTime(MIN_SENDING_MS + 50);
    fixture.detectChanges();
    expect(page.delivery()).toBe('sent');
    expect(walkway.outcomes()).toBeNull();

    page.showResultNow();
    fixture.detectChanges();

    expect(walkway.outcomes()).toEqual(page.outcomes());
  });

  it('plays the castle test attempt in the arcade mode and starts it over (HU74)', async () => {
    const fixture = TestBed.createComponent(AttemptPageComponent);
    sessionStorage.setItem('tc.attempt-mode.dev-arcade-castle', 'ARCADE');
    fixture.componentRef.setInput('attemptId', 'dev-arcade-castle');
    fixture.detectChanges();
    TestBed.tick();
    await settleDevAttempts();
    fixture.detectChanges();
    const page = fixture.componentInstance;

    expect(page.arcade()).toBe(true);
    expect(TestBed.inject(ChallengeWorldService).world()).toBe('MEADOW');
    expect(service.view).not.toHaveBeenCalled();

    page.answer(204, { selectedIndex: 1 });
    page.submit();
    expect(page.result()?.grade).toBe(20);

    page.restart();
    expect(page.submitted()).toBe(false);
    expect(page.answers()).toEqual({});
  });

  describe('in the arcade mode (HU74)', () => {
    const arcadeView = {
      ...view,
      presentationMode: 'ARCADE' as const,
      questions: [
        ...view.questions,
        {
          itemVersionId: 8,
          statement: 'TCP es orientado a conexión',
          type: 'TRUE_FALSE',
          points: 0,
          payload: {},
        },
      ],
    };

    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

    beforeEach(() => service.view.mockReturnValue(of(arcadeView)));

    it('shows the walkway instead of the list, without the "Entregar" button (CA3)', async () => {
      const page = render();
      await settleArt();
      fixture.detectChanges();

      expect(page.arcade()).toBe(true);
      expect(host().querySelector('app-arcade-walkway')).not.toBeNull();
      expect(host().querySelectorAll('.npc').length).toBe(2);
      expect(pageText()).not.toContain('theoretical.attempt.stepper.submit');
    });

    it('does not show the student the monitoring notice', () => {
      render();

      expect(pageText()).not.toContain('theoretical.attempt.monitoring');
      expect(host().querySelector('[role="status"] generic-callout')).toBeNull();
    });

    it("waits for roadmap's world and pet before drawing the walkway, but never longer than the wait", async () => {
      const pending = new Subject<string | null>();
      vi.spyOn(TestBed.inject(ChallengeWorldService), 'resolve').mockReturnValue(pending);
      const page = render();

      expect(page.sceneReady()).toBe(false);
      expect(host().querySelector('app-arcade-walkway')).toBeNull();

      vi.advanceTimersByTime(3000);
      await settleArt();
      fixture.detectChanges();

      expect(page.sceneReady()).toBe(true);
      expect(host().querySelector('app-arcade-walkway')).not.toBeNull();
    });

    it('draws the walkway only once the scene art is downloaded (HU74)', async () => {
      let artDecoded!: () => void;
      imageGate = new Promise<void>(resolve => {
        artDecoded = resolve;
      });
      const page = render();

      expect(requestedImages.some(url => url.endsWith('meadow-frame.png'))).toBe(true);
      expect(page.sceneReady()).toBe(false);
      expect(host().querySelector('app-arcade-walkway')).toBeNull();

      artDecoded();
      await settleArt();
      fixture.detectChanges();

      expect(page.sceneReady()).toBe(true);
      expect(host().querySelector('app-arcade-walkway')).not.toBeNull();
    });

    it('starts the art download behind the classic view, without showing the walkway', () => {
      service.view.mockReturnValue(of(view));
      const page = render();

      expect(page.arcade()).toBe(false);
      expect(page.sceneReady()).toBe(true);
      expect(host().querySelector('app-arcade-walkway')).toBeNull();
      expect(requestedImages.some(url => url.endsWith('meadow-frame.png'))).toBe(true);
    });

    it('starts the art download when the picker opens, with the classic view in front', () => {
      const page = render(false);

      expect(page.needsModeChoice()).toBe(true);
      expect(requestedImages.some(url => url.endsWith('meadow-frame.png'))).toBe(true);
    });

    it('saves what the student answers in a dialog', async () => {
      render();
      await settleArt();
      fixture.detectChanges();
      const walkway = fixture.debugElement.query(By.css('app-arcade-walkway'));

      walkway.triggerEventHandler('answer', { itemVersionId: 8, response: { value: true } });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

      expect(service.saveDraft).toHaveBeenCalledWith(ATTEMPT, [
        { itemVersionId: 8, response: { value: true } },
      ]);
    });

    it('submits as soon as the student confirms at the door', async () => {
      service.submit.mockReturnValue(
        of({ ...open, status: 'GRADED', submitted: true, correction: 'INMEDIATA', grade: 100 }),
      );
      const page = render();
      await settleArt();
      fixture.detectChanges();
      const walkway = fixture.debugElement.query(By.css('app-arcade-walkway'));

      walkway.triggerEventHandler('exit');
      fixture.detectChanges();

      expect(service.submit).toHaveBeenCalledWith(ATTEMPT);
      expect(page.submitted()).toBe(true);
      expect(pageText()).not.toContain('Confirmar entrega');
    });

    it('saves exactly the same answers as the classic mode (CA4)', () => {
      const saved = (mode: 'ARCADE' | 'CLASSIC'): unknown => {
        service.saveDraft.mockClear();
        service.view.mockReturnValue(of({ ...arcadeView, presentationMode: mode }));
        const page = render();
        page.answer(7, { value: true });
        page.answer(8, { value: false });
        vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
        return service.saveDraft.mock.calls[0];
      };

      expect(saved('ARCADE')).toEqual(saved('CLASSIC'));
    });

    /** The result of a graded attempt with the given grade. */
    const graded = (grade: number): AttemptResult => ({
      ...open,
      status: 'GRADED',
      submitted: true,
      correction: 'IMMEDIATE',
      grade,
    });

    /** The walkway's component, the way the page's tests read it. */
    const walkwayOf = (): ArcadeWalkwayComponent =>
      fixture.debugElement.query(By.css('app-arcade-walkway'))
        .componentInstance as ArcadeWalkwayComponent;

    const originalScrollIntoView = Element.prototype.scrollIntoView;

    afterEach(() => {
      Element.prototype.scrollIntoView = originalScrollIntoView;
    });

    it('keeps the result and the stage banner out of the way until the detail is asked (HU74)', async () => {
      service.submit.mockReturnValue(of(graded(100)));
      const page = render();
      await settleArt();
      fixture.detectChanges();

      expect(host().querySelector('.attempt-detail')).toBeNull();

      page.submit();
      vi.advanceTimersByTime(ANIMATION_MS);
      fixture.detectChanges();

      expect(pageText()).not.toContain('¡NIVEL COMPLETADO!');
      expect(host().querySelector('app-attempt-result')).toBeNull();
      expect(host().querySelector('app-arcade-walkway')).not.toBeNull();
      expect(host().querySelector('.attempt-detail')).toBeNull();
    });

    it('keeps the classic result out of the arcade until "Ver resumen", then scrolls to it', () => {
      const scrollIntoView = vi.fn();
      Element.prototype.scrollIntoView = scrollIntoView;
      service.submit.mockReturnValue(of(graded(100)));
      const page = render();
      page.submit();
      vi.advanceTimersByTime(ANIMATION_MS);
      fixture.detectChanges();
      expect(host().querySelector('.attempt-detail')).toBeNull();

      page.openDetail();
      fixture.detectChanges();
      TestBed.tick();

      expect(host().querySelector('.attempt-detail')).not.toBeNull();
      expect(scrollIntoView).toHaveBeenCalled();
    });

    it('keeps pending teacher review on the arcade scene', async () => {
      service.result.mockReturnValue(of({ ...open, status: 'UNDER_REVIEW', submitted: true }));
      render();
      await settleArt();
      fixture.detectChanges();

      expect(host().querySelector('.attempt-detail')).toBeNull();
      expect(host().querySelector('app-arcade-walkway')).not.toBeNull();
    });

    it('hides the detail again when the attempt starts over (HU74)', () => {
      service.submit.mockReturnValue(of(graded(100)));
      const page = render();
      page.submit();
      vi.advanceTimersByTime(ANIMATION_MS);
      page.openDetail();
      fixture.detectChanges();
      expect(host().querySelector('.attempt-detail')).not.toBeNull();

      page.restart();
      fixture.detectChanges();

      expect(page.showDetail()).toBe(false);
      expect(host().querySelector('.attempt-detail')).toBeNull();
    });

    it('gives the walkway the grade to show on its sign, once graded (HU74)', async () => {
      service.submit.mockReturnValue(of(graded(60)));
      const page = render();
      await settleArt();
      fixture.detectChanges();

      expect(walkwayOf().gradeLabel()).toBeNull();

      page.submit();
      fixture.detectChanges();

      expect(walkwayOf().gradeLabel()).toBe('60,00 / 100');
    });

    it('stays classic when the backend does not send the mode', () => {
      service.view.mockReturnValue(of(view));
      const page = render();

      expect(page.arcade()).toBe(false);
      expect(host().querySelector('app-arcade-walkway')).toBeNull();
    });
  });

  it('shows the points and the grade in the scale of the content (HU71, CA5)', () => {
    service.view.mockReturnValue(of({ ...view, gradeScale: 10 }));
    service.result.mockReturnValue(
      of({
        ...open,
        status: 'GRADED',
        submitted: true,
        correction: 'IMMEDIATE',
        grade: 87.55,
        items: [{ itemVersionId: 7, pointsObtained: 87.55, pointsPossible: 100 }],
        gradeScale: 10,
      }),
    );
    render();
    fixture.detectChanges();

    expect(pageText()).toContain('Nota del intento 8,76 / 10');
  });

  describe('the classic view: one question at a time (HU74)', () => {
    const three = [7, 8, 9].map(itemVersionId => ({
      itemVersionId,
      statement: `Pregunta ${itemVersionId}`,
      type: 'TRUE_FALSE',
      points: 0,
      payload: {},
    }));
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const NEXT = 'theoretical.attempt.stepper.next';
    const BACK = 'theoretical.attempt.stepper.back';
    const SUBMIT = 'theoretical.attempt.stepper.submit';
    const button = (label: string): HTMLElement | undefined =>
      Array.from(host().querySelectorAll<HTMLElement>('generic-button')).find(element =>
        element.textContent?.includes(label),
      );
    /** Whether a button of the bar is disabled (it stays in its place instead of going away). */
    const disabledButton = (label: string): boolean =>
      button(label)?.querySelector('button')?.disabled ?? false;
    const press = (label: string): void => {
      button(label)?.click();
      fixture.detectChanges();
    };
    const shown = (): string[] =>
      Array.from(host().querySelectorAll('app-theory-question-answer .question-header')).map(
        header => header.textContent?.replace(/\s+/g, ' ').trim() ?? '',
      );
    const dialogs = (): { confirm: HTMLElement | null; sent: HTMLElement | null } => ({
      confirm: host().querySelector('[role="alertdialog"]'),
      // The status block stays mounted; only an active delivery shows it in the page.
      sent: host().querySelector('.delivery-status:not(.delivery-status-idle)'),
    });

    const freeView = { ...view, navigation: 'FREE' as const, questions: three };

    beforeEach(() => service.view.mockReturnValue(of(freeView)));

    it('shows only one question, centered in a stage, whatever the navigation is', () => {
      for (const navigation of ['FREE', 'FORWARD_ONLY'] as const) {
        service.view.mockReturnValue(of({ ...freeView, navigation }));
        render();

        expect(host().querySelectorAll('app-theory-question-answer').length).toBe(1);
        expect(host().querySelector('.stage app-attempt-stepper')).not.toBeNull();
      }
    });

    it('moves one question at a time with "Continuar" and shows the progress', () => {
      const page = render();
      expect(page.currentIndex()).toBe(0);
      expect(pageText()).toContain('theoretical.attempt.stepper.progress');
      expect(shown()[0]).toContain('Pregunta 7');

      press(NEXT);
      expect(page.currentIndex()).toBe(1);
      expect(shown().length).toBe(1);
      expect(shown()[0]).toContain('Pregunta 8');

      press(NEXT);
      expect(page.currentIndex()).toBe(2);
      expect(shown()[0]).toContain('Pregunta 9');
    });

    it('keeps "Anterior" in its place, disabled on the first question', () => {
      const page = render();
      expect(button(BACK)).toBeDefined();
      expect(disabledButton(BACK)).toBe(true);

      press(NEXT);
      expect(page.canGoBack()).toBe(true);
      expect(disabledButton(BACK)).toBe(false);

      press(BACK);
      expect(page.currentIndex()).toBe(0);
      expect(button(BACK)).toBeDefined();
      expect(disabledButton(BACK)).toBe(true);
    });

    it('does not go back on the first question even if the click reaches the button', () => {
      const page = render();

      press(BACK);

      expect(page.currentIndex()).toBe(0);
    });

    it('keeps "Anterior" disabled in FORWARD_ONLY, however far the student goes', () => {
      service.view.mockReturnValue(of({ ...freeView, navigation: 'FORWARD_ONLY' as const }));
      const page = render();

      // Moving on needs an answer first: an unanswered question asks for the skip (S2).
      page.answer(7, { value: true });
      press(NEXT);
      page.answer(8, { value: true });
      press(NEXT);

      expect(page.currentIndex()).toBe(2);
      expect(page.canGoBack()).toBe(false);
      expect(button(BACK)).toBeDefined();
      expect(disabledButton(BACK)).toBe(true);
    });

    it('keeps the answers when the student goes back and forth', () => {
      const page = render();

      page.answer(7, { value: true });
      press(NEXT);
      press(BACK);

      expect(page.answers()[7]).toEqual({ value: true });
    });

    it('shows "Siguiente" until the last question, where "Entregar" takes its place', () => {
      render();
      expect(button(SUBMIT)).toBeUndefined();
      expect(disabledButton(NEXT)).toBe(false);

      press(NEXT);
      press(NEXT);

      expect(button(NEXT)).toBeUndefined();
      expect(disabledButton(SUBMIT)).toBe(false);
    });

    it('in FORWARD_ONLY only offers "Entregar" once the student reaches the last question', () => {
      service.view.mockReturnValue(of({ ...freeView, navigation: 'FORWARD_ONLY' as const }));
      const page = render();

      expect(button(SUBMIT)).toBeUndefined();

      page.answer(7, { value: true });
      press(NEXT);
      expect(button(SUBMIT)).toBeUndefined();

      page.answer(8, { value: true });
      press(NEXT);
      expect(page.currentIndex()).toBe(2);
      expect(disabledButton(SUBMIT)).toBe(false);
      press(SUBMIT);
      expect(page.delivery()).toBe('confirm');
    });

    it('in FORWARD_ONLY with a single question lets the student deliver right away', () => {
      service.view.mockReturnValue(
        of({
          ...freeView,
          navigation: 'FORWARD_ONLY' as const,
          questions: [freeView.questions[0]],
        }),
      );
      render();

      expect(disabledButton(SUBMIT)).toBe(false);
    });

    describe('moving on past an unanswered question in FORWARD_ONLY (S2)', () => {
      const SKIP_CONFIRM = 'theoretical.attempt.forwardSkip.confirm';
      const SKIP_KEEP = 'theoretical.attempt.forwardSkip.keep';
      const skipButton = (label: string): HTMLElement | undefined =>
        Array.from(host().querySelectorAll<HTMLElement>('generic-button')).find(element =>
          element.textContent?.includes(label),
        );

      beforeEach(() =>
        service.view.mockReturnValue(of({ ...freeView, navigation: 'FORWARD_ONLY' as const })),
      );

      it('asks before moving on from an unanswered question, and does not move', () => {
        const page = render();

        press(NEXT);

        expect(page.forwardSkipPending()).toBe(true);
        expect(page.currentIndex()).toBe(0);
        expect(page.isFixed(7)).toBe(false);
        expect(host().textContent).toContain('theoretical.attempt.forwardSkip.title');
      });

      it('moves on and fixes the question when the student confirms the skip', () => {
        const page = render();
        press(NEXT);

        skipButton(SKIP_CONFIRM)?.click();
        fixture.detectChanges();

        expect(page.forwardSkipPending()).toBe(false);
        expect(page.isFixed(7)).toBe(true);
        expect(page.currentIndex()).toBe(1);
      });

      it('stays on the question when the student keeps answering', () => {
        const page = render();
        press(NEXT);

        skipButton(SKIP_KEEP)?.click();
        fixture.detectChanges();

        expect(page.forwardSkipPending()).toBe(false);
        expect(page.isFixed(7)).toBe(false);
        expect(page.currentIndex()).toBe(0);
      });

      it('moves on without asking when the question is already answered', () => {
        const page = render();
        page.answer(7, { value: true });

        press(NEXT);

        expect(page.forwardSkipPending()).toBe(false);
        expect(page.isFixed(7)).toBe(true);
        expect(page.currentIndex()).toBe(1);
      });
    });

    it('only asks to deliver from the last question', () => {
      const page = render();
      expect(button(SUBMIT)).toBeUndefined();

      press(NEXT);
      press(NEXT);
      press(SUBMIT);

      expect(page.delivery()).toBe('confirm');
    });

    it('keeps the bar in the same two places on every question and in both navigations', () => {
      for (const navigation of ['FREE', 'FORWARD_ONLY'] as const) {
        service.view.mockReturnValue(of({ ...freeView, navigation }));
        const page = render();
        for (let step = 0; step < 3; step++) {
          const labels = Array.from(host().querySelectorAll('.bar generic-button'), element =>
            Array.from(element.classList).find(name => name.startsWith('slot-')),
          );
          expect(labels).toEqual(['slot-back', 'slot-next']);
          if (step < 2) {
            page.answer(freeView.questions[step].itemVersionId, { value: true });
            press(NEXT);
          }
        }
        expect(page.currentIndex()).toBe(2);
        fixture.destroy();
      }
    });

    it('warns that an attempt with no answer would go out empty, and still delivers when confirmed (H-59)', () => {
      service.submit.mockReturnValue(of({ ...open, status: 'NO_ANSWERS', submitted: true }));
      const page = render();
      press(NEXT);
      press(NEXT);

      press(SUBMIT);

      const text = dialogs().confirm?.textContent ?? '';
      expect(text).toContain('theoretical.attempt.confirm.noneAnswered');
      expect(text).not.toContain('theoretical.attempt.confirm.unansweredMany');
      const labels = Array.from(dialogs().confirm!.querySelectorAll('button')).map(
        candidate => candidate.textContent?.trim() ?? '',
      );
      expect(labels).toEqual([
        'theoretical.attempt.confirm.keep',
        'theoretical.attempt.confirm.confirmAnyway',
      ]);
      expect(service.submit).not.toHaveBeenCalled();

      Array.from(dialogs().confirm!.querySelectorAll<HTMLButtonElement>('button'))
        .find(candidate => candidate.textContent?.includes('confirmAnyway'))!
        .click();
      fixture.detectChanges();

      expect(service.submit).toHaveBeenCalledWith(ATTEMPT);
      expect(page.delivery()).toBe('sending');
    });

    it('asks before delivering and counts the questions left unanswered', () => {
      const page = render();
      page.answer(7, { value: true });
      press(NEXT);
      press(NEXT);

      press(SUBMIT);

      expect(page.delivery()).toBe('confirm');
      const text = dialogs().confirm?.textContent ?? '';
      expect(text).toContain('theoretical.attempt.confirm.title');
      expect(text).toContain('theoretical.attempt.confirm.unansweredMany');
      expect(service.submit).not.toHaveBeenCalled();
    });

    it('asks with the kit confirmation, destructive, with verb labels', () => {
      const page = render();
      page.answer(7, { value: true });
      press(NEXT);
      press(NEXT);

      press(SUBMIT);

      const confirm = dialogs().confirm!;
      const labels = Array.from(confirm.querySelectorAll('button')).map(
        candidate => candidate.textContent?.trim() ?? '',
      );
      expect(labels).toEqual([
        'theoretical.attempt.confirm.keep',
        'theoretical.attempt.confirm.confirm',
      ]);
      const danger = fixture.debugElement
        .queryAll(By.css('[role="alertdialog"] generic-button'))
        .map(element => element.componentInstance as { variant: () => string })
        .map(button => button.variant());
      expect(danger).toContain('danger');
      expect(host().querySelector('generic-modal')).toBeNull();
    });

    it('closes the confirmation before the delivery runs, and delivers once confirmed', () => {
      service.submit.mockReturnValue(of({ ...open, status: 'NO_ANSWERS', submitted: true }));
      const page = render();
      press(NEXT);
      press(NEXT);
      press(SUBMIT);

      Array.from(dialogs().confirm!.querySelectorAll<HTMLButtonElement>('button'))
        .find(candidate => candidate.textContent?.includes('theoretical.attempt.confirm.confirm'))!
        .click();
      fixture.detectChanges();

      expect(service.submit).toHaveBeenCalledWith(ATTEMPT);
      expect(page.delivery()).toBe('sending');
      expect(dialogs().confirm).toBeNull();
    });

    it('says "1 pregunta" in the singular when only one was left', () => {
      const page = render();
      page.answer(7, { value: true });
      page.answer(8, { value: false });
      press(NEXT);
      press(NEXT);

      press(SUBMIT);

      const text = dialogs().confirm?.textContent ?? '';
      expect(text).toContain('theoretical.attempt.confirm.unansweredOne');
      expect(text).not.toContain('theoretical.attempt.confirm.unansweredMany');
    });

    it('says nothing about unanswered questions when all of them have an answer', () => {
      const page = render();
      page.answer(7, { value: true });
      page.answer(8, { value: false });
      page.answer(9, { value: true });
      press(NEXT);
      press(NEXT);

      press(SUBMIT);

      expect(page.unanswered()).toBe(0);
      const text = dialogs().confirm?.textContent ?? '';
      expect(text).toContain('theoretical.attempt.confirm.note');
      expect(text).not.toContain('unanswered');
    });

    it('does not count a half-answered cloze as answered', () => {
      service.view.mockReturnValue(
        of({
          ...freeView,
          questions: [
            {
              itemVersionId: 31,
              statement: 'Completar',
              type: 'CLOZE',
              points: 0,
              payload: {
                text: 'a ___ b ___',
                blanks: [{ type: 'SHORT_ANSWER' }, { type: 'SHORT_ANSWER' }],
              },
            },
          ],
        }),
      );
      const page = render();

      page.answer(31, { blanks: [{ index: 0, response: { answer: 'x' } }] });

      expect(page.unanswered()).toBe(1);
    });

    it('goes back to answering when the student does not confirm', () => {
      const page = render();
      press(NEXT);
      press(NEXT);
      press(SUBMIT);

      page.cancelSubmit();
      fixture.detectChanges();

      expect(page.delivery()).toBe('idle');
      expect(service.submit).not.toHaveBeenCalled();
      expect(dialogs().confirm).toBeNull();
    });

    describe('the delivery: plane, tick and result', () => {
      const graded = (grade: number): AttemptResult => ({
        ...open,
        status: 'GRADED',
        submitted: true,
        correction: 'IMMEDIATE',
        grade,
        items: [{ itemVersionId: 7, pointsObtained: grade, pointsPossible: 100 }],
      });

      it('turns a spinner, then shows the green tick, then the result with the grade', () => {
        service.submit.mockReturnValue(of(graded(80)));
        const page = render();

        page.submit();
        fixture.detectChanges();
        expect(page.delivery()).toBe('sending');
        expect(dialogs().sent?.querySelector('generic-spinner')).not.toBeNull();
        // The status takes the place of the questions, in the page.
        expect(host().querySelector('.stage')).toBeNull();

        vi.advanceTimersByTime(MIN_SENDING_MS);
        fixture.detectChanges();
        expect(page.delivery()).toBe('sent');
        expect(dialogs().sent?.querySelector('app-sent-check')).not.toBeNull();

        vi.advanceTimersByTime(SENT_MS);
        fixture.detectChanges();
        expect(page.delivery()).toBe('idle');
        expect(dialogs().sent).toBeNull();
        expect(host().querySelector('.attempt-detail')?.textContent).toContain('80 / 100');
        expect(host().querySelector('generic-modal, [role="dialog"]')).toBeNull();
      });

      it('after the tick shows the items recap from breakdown, whose button leads to the summary, not to the answers', () => {
        const settle = TestBed.inject(AttemptSettlementService) as unknown as {
          settle: ReturnType<typeof vi.fn>;
        };
        settle.settle.mockReturnValue(
          of({
            kind: 'settled',
            legacyFallback: false,
            verdict: 'passed',
            facts: { attemptNumber: 1, submittedAt: null, durationSeconds: 10, courseId: null },
            lifeOutcome: 'unchanged',
            lifeOutcomeState: {
              kind: 'confirmed',
              outcome: {
                status: 'CONFIRMED_NO_LOSS',
                pendingReason: null,
                lifeDelta: 0,
                reason: 'PASSED',
                resultRevision: 1,
                confirmedAt: null,
              },
            },
            livesNow: 3,
            maxLives: 3,
            itemsStatus: 'CONFIRMED',
            breakdownItems: [
              {
                itemInstanceId: 'shield-1',
                itemName: 'Escudo',
                itemType: 'SHIELD',
                itemEffect: 'ABSORB_FAILURE',
                iconShape: null,
                iconVariant: null,
                netChargesSpent: 0,
                remainingUsesAfter: 1,
                maxCharges: 1,
              },
            ],
          }),
        );
        service.submit.mockReturnValue(of(graded(80)));
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        const page = render();

        page.submit();
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();
        expect(host().querySelector('app-attempt-item-recap')).not.toBeNull();

        button('theoretical.attempt.result.viewSummary')?.querySelector('button')?.click();
        fixture.detectChanges();

        expect(host().querySelector('app-attempt-item-recap')).toBeNull();
        expect(host().querySelector('.attempt-detail')?.textContent).toContain('80 / 100');
        expect(navigate).not.toHaveBeenCalled();
      });

      it('does not block the delivery tick on NodeFeedback settledSummary when settlement has items', () => {
        const feedback = TestBed.inject(NodeFeedbackService) as unknown as {
          settledSummary: ReturnType<typeof vi.fn>;
        };
        service.submit.mockReturnValue(of(graded(80)));
        const page = render();

        page.submit();
        fixture.detectChanges();
        vi.advanceTimersByTime(MIN_SENDING_MS);
        fixture.detectChanges();

        expect(feedback.settledSummary).not.toHaveBeenCalled();
        expect(page.delivery()).toBe('sent');

        vi.advanceTimersByTime(SENT_MS);
        fixture.detectChanges();
        expect(host().querySelector('.attempt-detail')?.textContent).toContain('80 / 100');
      });

      it('announces the delivery status in a live region, not in a modal', () => {
        service.submit.mockReturnValue(of(graded(80)));
        const page = render();
        // Mounted before the delivery, so the status that fills in is announced.
        expect(host().querySelector('.delivery-status-idle generic-page-loading')).not.toBeNull();

        page.submit();
        fixture.detectChanges();

        const status = dialogs().sent!;
        expect(status.querySelector('[role="status"]')).not.toBeNull();
        expect(status.textContent).toContain('theoretical.attempt.sent.sending');
        expect(host().querySelector('generic-modal, [role="dialog"]')).toBeNull();

        vi.advanceTimersByTime(MIN_SENDING_MS);
        fixture.detectChanges();
        expect(page.delivery()).toBe('sent');
        expect(status.textContent).toContain('theoretical.attempt.sent.title');
        // Nothing to press: the tick goes by itself.
        expect(status.querySelector('button')).toBeNull();
      });

      it('shows the tick at once, with no wait for the plane, under reduced motion', () => {
        Object.defineProperty(window, 'matchMedia', {
          configurable: true,
          writable: true,
          value: (query: string) => ({ matches: query.includes('reduce') }) as MediaQueryList,
        });
        service.submit.mockReturnValue(of(graded(80)));
        const page = render();

        page.submit();
        vi.advanceTimersByTime(0);
        fixture.detectChanges();

        expect(page.delivery()).toBe('sent');
      });

      afterEach(() => Reflect.deleteProperty(window, 'matchMedia'));

      it('lets the student skip the tick and see the result', () => {
        service.submit.mockReturnValue(of(graded(80)));
        const page = render();
        page.submit();
        vi.advanceTimersByTime(MIN_SENDING_MS);

        page.showResultNow();
        fixture.detectChanges();

        expect(page.delivery()).toBe('idle');
        expect(host().querySelector('.attempt-detail')).not.toBeNull();
      });

      it('does not show a grade when a professor still has to correct (manual correction)', () => {
        service.submit.mockReturnValue(
          of({
            ...open,
            status: 'UNDER_REVIEW',
            submitted: true,
            correction: 'DEFERRED',
            grade: null,
            items: [{ itemVersionId: 7, pointsObtained: null, pointsPossible: 100 }],
          }),
        );
        const page = render();

        page.submit();
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        const detail = host().querySelector('.attempt-detail')?.textContent ?? '';
        expect(page.delivery()).toBe('idle');
        // Only the notice of the state (and the rewards' pending state): no card, no grade.
        expect(detail).toContain('En corrección por el profesor');
        expect(host().querySelector('.attempt-detail generic-card')).toBeNull();
        expect(host().querySelector('.attempt-detail .grade')).toBeNull();
      });

      it('"Ver mis respuestas" goes to the review route of the attempt', () => {
        service.submit.mockReturnValue(of(graded(100)));
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        const page = render();
        page.submit();
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        page.openReview();
        expect(navigate.mock.calls[0][0]).toEqual(['review']);
        expect(navigate.mock.calls[0][1]?.relativeTo).toBeDefined();
        expect(page.delivery()).toBe('idle');
      });

      it('the delivery shows the summary of the challenge at once, in the page', () => {
        service.submit.mockReturnValue(of(graded(100)));
        const page = render();
        page.submit();
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        // The summary comes with the grade, with no click in between.
        expect(page.delivery()).toBe('idle');
        expect(host().querySelector('.attempt-detail generic-card .summary-kpis')).not.toBeNull();
        expect(host().querySelector('.result-row')).toBeNull();
      });

      it('once delivered, shows the grade summary with no "Ver detalle" and no "Ver mis respuestas"', () => {
        service.submit.mockReturnValue(of(graded(100)));
        render().submit();
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        expect(host().querySelector('.attempt-detail generic-card')).not.toBeNull();
        expect(pageText()).not.toContain('theoretical.attempt.result.showDetail');
        expect(pageText()).toContain('Nota del intento');
        expect(button('practicalReview.tabs.openTechnical')).toBeDefined();
      });

      describe('the tabs of a graded result', () => {
        const delivered = (result: AttemptResult): HTMLElement => {
          service.submit.mockReturnValue(of(result));
          render().submit();
          vi.advanceTimersByTime(ANIMATION_MS);
          fixture.detectChanges();
          return host();
        };

        it('splits a graded attempt in reward and review, with the reward first', () => {
          const root = delivered(graded(100));

          const tabs = root.querySelector('generic-tabs');
          expect(tabs?.textContent).toContain('practicalReview.tabs.summary.title');
          expect(tabs?.textContent).toContain('theoretical.attempt.resultTabs.review');
          expect(
            root.querySelector('#theory-result-panel-reward app-attempt-summary'),
          ).not.toBeNull();
          expect(root.querySelector('#theory-result-panel-review')).toBeNull();
        });

        it('the review tab shows the answers in the page, with no "Ver mis respuestas" on the reward', () => {
          TestBed.overrideComponent(AttemptReviewPageComponent, {
            set: { template: '<p class="review-stub">review</p>', imports: [] },
          });
          const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
          const root = delivered(graded(100));

          button('practicalReview.tabs.openTechnical')?.querySelector('button')?.click();
          fixture.detectChanges();

          expect(navigate).not.toHaveBeenCalled();
          expect(root.querySelector<HTMLElement>('#theory-result-panel-reward')?.hidden).toBe(true);
          expect(
            root.querySelector('#theory-result-panel-review app-attempt-review-page'),
          ).not.toBeNull();
        });

        it('keeps the review mounted, hidden, when the student goes back to the reward', () => {
          TestBed.overrideComponent(AttemptReviewPageComponent, {
            set: { template: '<p class="review-stub">review</p>', imports: [] },
          });
          const root = delivered(graded(100));
          button('practicalReview.tabs.openTechnical')?.querySelector('button')?.click();
          fixture.detectChanges();
          const review = root.querySelector('app-attempt-review-page');

          fixture.componentInstance.selectOutcomeTab('reward');
          fixture.detectChanges();

          // The same element, not a new one that asks the review of the back again.
          expect(root.querySelector('app-attempt-review-page')).toBe(review);
          expect(root.querySelector<HTMLElement>('#theory-result-panel-review')?.hidden).toBe(true);
          expect(root.querySelector<HTMLElement>('#theory-result-panel-reward')?.hidden).toBe(
            false,
          );
        });

        it('reads the result again in the classic view once the withheld correction is released', () => {
          const full = graded(100);
          service.review.mockReturnValue(
            of({
              answersRevealed: true,
              correctionVisible: true,
              questions: [],
            }),
          );
          service.result.mockReturnValue(of(full));

          delivered({ ...full, items: [] });

          expect(fixture.componentInstance.result()?.items).toEqual(full.items);
        });

        it('offers no "Ver mis respuestas" in the classic view of a challenge that shows the grade alone', () => {
          service.review.mockReturnValue(
            of({
              answersRevealed: false,
              correctionVisible: false,
              submittedAnswersVisible: false,
              correctionRelease: 'NEVER',
              questions: [],
            }),
          );

          delivered({ ...graded(100), items: [] });

          expect(button('practicalReview.tabs.openTechnical')).toBeUndefined();
        });

        it('keeps the summary of before, with no tabs, while the attempt waits for its correction', () => {
          const root = delivered({ ...graded(0), status: 'UNDER_REVIEW', grade: null });

          expect(root.querySelector('generic-tabs')).toBeNull();
          expect(root.querySelector('#theory-result-panel-review')).toBeNull();
        });
      });

      it('shows the error and lets the student try again when the delivery fails', () => {
        service.submit.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        const page = render();

        page.submit();
        fixture.detectChanges();

        expect(page.delivery()).toBe('idle');
        expect(page.submitError()).not.toBeNull();
        expect(page.submitted()).toBe(false);
      });

      it('shares the same delivery with the arcade: a review waits for the walkway, which takes the student to the detail', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(
          of({ ...open, status: 'UNDER_REVIEW', submitted: true, correction: 'DEFERRED' }),
        );
        const page = render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        expect(page.delivery()).toBe('idle');
        expect(page.arcadeDetail()).toBeNull();
        expect(host().querySelector('.attempt-detail')).toBeNull();
      });

      it('starts the arcade ending of a review although Motor keeps the lives pending', async () => {
        // Motor decides the lives only once the professor grades: all along the review it answers
        // PENDING, and the reads end in a timeout.
        vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve').mockReturnValue(
          of({ kind: 'timeout', retryable: true }),
        );
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(
          of({
            ...open,
            status: 'UNDER_REVIEW',
            submitted: true,
            correction: 'DEFERRED',
            grade: null,
            items: [{ itemVersionId: 7, pointsObtained: null, pointsPossible: 100 }],
          }),
        );
        const page = render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        expect(page.delivery()).toBe('idle');
        expect(page.feedbackConfirmed()).toBe(true);
        // The outcomes start the walkway's tour back, which ends in its sign.
        expect(page.walkwayOutcomes()).toEqual({ 7: 'pending' });
        expect(page.arcadeLifeWait()).toBe(false);
      });

      for (const { review, shown } of [
        { review: { correctionVisible: false }, shown: false },
        { review: { correctionVisible: true }, shown: true },
      ]) {
        it(`tells the walkway whether the professor shows the correction (shown=${shown})`, async () => {
          service.view.mockReturnValue(
            of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
          );
          service.submit.mockReturnValue(
            of({
              ...open,
              status: 'GRADED',
              submitted: true,
              grade: 66.67,
              items: [{ itemVersionId: 7, pointsObtained: 66.67, pointsPossible: 100 }],
            }),
          );
          service.review.mockReturnValue(of({ answersRevealed: true, questions: [], ...review }));
          const page = render();
          await settleArt();
          fixture.detectChanges();

          fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
          vi.advanceTimersByTime(ANIMATION_MS);
          fixture.detectChanges();

          expect(page.correctionVisible()).toBe(shown);
          // The sign of the walkway: the grade and the score only with the correction shown; the
          // items (the reward's part) always. The spec's i18n stub prints keys, so presence is checked.
          vi.advanceTimersByTime(ANIMATION_MS * 10);
          fixture.detectChanges();
          const sign = host().querySelector('.finish-sign');
          expect(sign).not.toBeNull();
          expect(sign?.querySelector('.finish-grade') !== null).toBe(shown);
          expect(sign?.querySelector('.finish-score') !== null).toBe(shown);
          expect(sign?.querySelector('.finish-items')).not.toBeNull();
        });
      }

      it('keeps every mark waiting while the attempt is under review, the corrected ones too (#2547)', async () => {
        vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve').mockReturnValue(
          of({ kind: 'timeout', retryable: true }),
        );
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        // The automatic question is already corrected (full points); the open one waits for the
        // professor. Motor may hide the results until the challenge closes, so neither shows.
        service.submit.mockReturnValue(
          of({
            ...open,
            status: 'UNDER_REVIEW',
            submitted: true,
            correction: 'DEFERRED',
            grade: null,
            items: [
              { itemVersionId: 7, pointsObtained: 100, pointsPossible: 100 },
              { itemVersionId: 8, pointsObtained: null, pointsPossible: 100 },
            ],
          }),
        );
        const page = render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        // The ending still starts (#2519), with no mark that tells how a question went.
        expect(page.walkwayOutcomes()).toEqual({ 7: 'pending', 8: 'pending' });
      });

      it('lets the walkway show the answers of a failed attempt without its correction', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(
          of({ ...open, status: 'GRADED', submitted: true, grade: 20, items: [] }),
        );
        service.review.mockReturnValue(
          of({
            answersRevealed: false,
            correctionVisible: false,
            submittedAnswersVisible: true,
            questions: [],
          }),
        );
        const page = render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        expect(page.correctionVisible()).toBe(false);
        expect(page.submittedAnswersVisible()).toBe(true);
        expect(page.answerKeys()).toBeNull();
        const walkway = fixture.debugElement.query(By.css('app-arcade-walkway'))
          .componentInstance as { submittedAnswersVisible: () => boolean };
        expect(walkway.submittedAnswersVisible()).toBe(true);
      });

      it('reads the result again when the review sends the correction after a withheld first read', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(
          of({ ...open, status: 'GRADED', submitted: true, grade: 100, items: [] }),
        );
        const full = {
          ...open,
          status: 'GRADED' as const,
          submitted: true,
          grade: 100,
          items: [{ itemVersionId: 7, pointsObtained: 100, pointsPossible: 100 }],
        };
        service.review.mockReturnValue(
          of({
            answersRevealed: true,
            correctionVisible: true,
            questions: [{ itemVersionId: 7, correctAnswer: { correctValue: true } }],
          }),
        );
        const page = render();
        await settleArt();
        fixture.detectChanges();
        service.result.mockReturnValue(of(full));

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        expect(page.answerKeys()).toEqual({ 7: { correctValue: true } });
        expect(page.result()?.items).toEqual(full.items);
      });

      it('reads whether the professor shows the correction while the attempt is under review', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(
          of({
            ...open,
            status: 'UNDER_REVIEW',
            submitted: true,
            correction: 'DEFERRED',
            grade: null,
            items: [{ itemVersionId: 7, pointsObtained: 100, pointsPossible: 100 }],
          }),
        );
        service.review.mockReturnValue(
          of({ answersRevealed: true, questions: [], correctionVisible: true }),
        );
        const page = render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        expect(page.correctionVisible()).toBe(true);
      });

      it('marks the questions as they went once the attempt is graded', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(
          of({
            ...graded(50),
            items: [
              { itemVersionId: 7, pointsObtained: 100, pointsPossible: 100 },
              { itemVersionId: 8, pointsObtained: 0, pointsPossible: 100 },
            ],
          }),
        );
        const page = render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        expect(page.walkwayOutcomes()).toEqual({ 7: 'correct', 8: 'incorrect' });
      });

      it('says over the scene that a grade waits for its lives, with the retry, when Motor does not confirm them', async () => {
        vi.spyOn(TestBed.inject(AttemptLifeOutcomeService), 'resolve').mockReturnValue(
          of({ kind: 'timeout', retryable: true }),
        );
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(of(graded(100)));
        const page = render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        expect(page.delivery()).toBe('idle');
        // The grade stays hidden until the lives are confirmed, as in the classic view.
        expect(page.walkwayOutcomes()).toBeNull();
        expect(page.arcadeLifeWait()).toBe(true);
        const wait = host().querySelector('generic-callout')?.textContent ?? '';
        // This spec loads no practicalReview dictionary: the callout shows its keys.
        expect(wait).toContain('practicalReview.states.lifeUnconfirmed.body');
        expect(wait).toContain('common.actions.retry');
      });

      it('shows the arcade delivery on the sign of the scene, not in a callout', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(of(graded(80)));
        render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        fixture.detectChanges();

        expect(
          host().querySelector('app-arcade-walkway section[arcadeDeliverySign]'),
        ).not.toBeNull();
        expect(host().querySelector('generic-callout.delivery-status')).toBeNull();
      });

      it('lets the arcade keep its result inside the scene', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(of(graded(80)));
        const page = render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        expect(page.delivery()).toBe('idle');

        const walkway = fixture.debugElement.query(By.css('app-arcade-walkway'))
          .componentInstance as ArcadeWalkwayComponent;
        walkway.tourDone.set(true);
        walkway.seeDetail();
        fixture.detectChanges();
        expect(page.delivery()).toBe('idle');
        expect(host().querySelector('.attempt-detail')).toBeNull();
        expect(walkway.reviewIndex()).toBe(0);
        expect(host().querySelector('app-arcade-walkway generic-modal')).not.toBeNull();
      });

      it('shows the item recap and then the summary under the arcade from the final sign', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(of(graded(80)));
        const settle = TestBed.inject(AttemptSettlementService) as unknown as {
          settle: ReturnType<typeof vi.fn>;
        };
        settle.settle.mockReturnValue(
          of({
            kind: 'settled',
            legacyFallback: false,
            verdict: 'passed',
            facts: { attemptNumber: 1, submittedAt: null, durationSeconds: 10, courseId: null },
            lifeOutcome: 'unchanged',
            lifeOutcomeState: {
              kind: 'confirmed',
              outcome: {
                status: 'CONFIRMED_NO_LOSS',
                pendingReason: null,
                lifeDelta: 0,
                reason: 'PASSED',
                resultRevision: 1,
                confirmedAt: null,
              },
            },
            livesNow: 3,
            maxLives: 3,
            itemsStatus: 'CONFIRMED',
            breakdownItems: [
              {
                itemInstanceId: 'shield-1',
                itemName: 'Escudo',
                itemType: 'SHIELD',
                itemEffect: 'ABSORB_FAILURE',
                iconShape: null,
                iconVariant: null,
                netChargesSpent: 0,
                remainingUsesAfter: 1,
                maxCharges: 1,
              },
            ],
          }),
        );
        const page = render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();
        expect(page.arcadeDetail()).toBeNull();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('summary');
        fixture.detectChanges();

        expect(page.arcadeDetail()).not.toBeNull();
        expect(host().querySelector('.attempt-detail app-attempt-item-recap')).not.toBeNull();

        page.openSummary();
        fixture.detectChanges();

        expect(host().querySelector('.attempt-detail app-attempt-item-recap')).toBeNull();
        expect(host().querySelector('.attempt-detail app-attempt-summary')).not.toBeNull();
      });

      it('opens the detail at once of an arcade attempt reopened after its correction ran out', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.result.mockReturnValue(
          of({
            ...open,
            status: 'CORRECTION_EXPIRED' as const,
            submitted: true,
            correction: 'DEFERRED' as const,
          }),
        );
        const page = render();
        await settleArt();
        fixture.detectChanges();

        expect(page.arcade()).toBe(true);
        expect(page.arcadeDetail()).not.toBeNull();
      });

      it('keeps an attempt with no answers under its own sign until "Ver resumen"', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(
          of({ ...open, status: 'NO_ANSWERS' as const, submitted: true, items: [] }),
        );
        const page = render();
        await settleArt();
        fixture.detectChanges();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        // The green tick is gone, but the detail does not open under the scene by itself.
        expect(page.delivery()).toBe('idle');
        expect(page.arcadeDetail()).toBeNull();

        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('summary');
        fixture.detectChanges();

        expect(page.arcadeDetail()).not.toBeNull();
      });

      it('moves a delivered arcade attempt to the classic view from the scene control', async () => {
        service.view.mockReturnValue(
          of({ ...freeView, presentationMode: 'ARCADE' as const, questions: three }),
        );
        service.submit.mockReturnValue(of(graded(80)));
        const page = render();
        await settleArt();
        fixture.detectChanges();
        fixture.debugElement.query(By.css('app-arcade-walkway')).triggerEventHandler('exit');
        vi.advanceTimersByTime(ANIMATION_MS);
        fixture.detectChanges();

        const control = fixture.debugElement.query(
          By.css('app-arcade-walkway .scene-controls generic-segmented'),
        );
        expect(control).not.toBeNull();
        control.triggerEventHandler('valueChange', 'CLASSIC');
        fixture.detectChanges();

        expect(page.arcade()).toBe(false);
        expect(host().querySelector('app-arcade-walkway')).toBeNull();
      });
    });
  });

  describe('the classic view has one layout: a rail, the question and a bar that do not move', () => {
    const three = [7, 8, 9].map(itemVersionId => ({
      itemVersionId,
      statement: `Pregunta ${itemVersionId}`,
      type: 'TRUE_FALSE',
      points: 0,
      payload: {},
    }));
    const freeView = { ...view, navigation: 'FREE' as const, questions: three };
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

    beforeEach(() => service.view.mockReturnValue(of(freeView)));

    it('offers no choice of layout: no toggle, no lines, nothing kept in the browser', () => {
      localStorage.setItem('tc.preferred-layout', 'list');
      sessionStorage.setItem(`tc.attempt-layout.${ATTEMPT}`, 'list');
      const page = render();

      expect(host().querySelector('generic-view-toggle')).toBeNull();
      expect(host().querySelector('app-attempt-lines')).toBeNull();
      expect(host().querySelectorAll('app-theory-question-answer').length).toBe(1);
      expect(host().querySelector('.stage app-attempt-stepper')).not.toBeNull();
      const members = page as unknown as Record<string, unknown>;
      expect(members['layout']).toBeUndefined();
      expect(members['lines']).toBeUndefined();
      expect(members['setLayout']).toBeUndefined();
      expect(members['canChooseLayout']).toBeUndefined();
    });

    it('has the rail always open: no button to fold it, no folded state', () => {
      const page = render();

      expect(host().querySelector('.stage app-attempt-question-nav.stage-nav')).not.toBeNull();
      expect(host().querySelector('.stage-nav button[aria-expanded]')).toBeNull();
      expect(host().querySelector('.side-toggle')).toBeNull();
      expect(host().classList.contains('side-folded')).toBe(false);
      expect(host().classList.contains('with-side')).toBe(false);
      const members = page as unknown as Record<string, unknown>;
      expect(members['sideOpen']).toBeUndefined();
      expect(members['toggleSide']).toBeUndefined();
    });

    it('lists every question in the rail with the same box, and counts the answered ones', () => {
      const page = render();
      page.answer(7, { value: true });
      fixture.detectChanges();

      const cells = host().querySelectorAll('.stage-nav .cell');
      expect(cells.length).toBe(3);
      expect(host().querySelector('.stage-nav .nav-count')?.textContent).toContain(
        'theoretical.attempt.nav.progress',
      );
      expect(cells[0].classList.contains('is-answered')).toBe(true);
      expect(cells[1].classList.contains('is-answered')).toBe(false);
    });

    it('takes the student to the question of the rail, and not in a sequential navigation', () => {
      const page = render();
      host().querySelectorAll<HTMLElement>('.stage-nav button.cell')[2].click();
      fixture.detectChanges();
      expect(page.currentIndex()).toBe(2);

      fixture.destroy();
      service.view.mockReturnValue(of({ ...freeView, navigation: 'FORWARD_ONLY' as const }));
      const sequential = render();
      expect(host().querySelectorAll('.stage-nav button.cell').length).toBe(0);
      sequential.goTo(2);
      expect(sequential.currentIndex()).toBe(0);
      expect(host().querySelector('.stage-nav .nav-hint')).not.toBeNull();
    });

    it('puts the mode control and the time slots in the header, each in a fixed slot', () => {
      render();

      const side = host().querySelector('.attempt-header .header-side');
      expect(side?.querySelector('.header-status .slot-time app-attempt-timer')).not.toBeNull();
      expect(side?.querySelector('.header-status .slot-save')).not.toBeNull();
      expect(side?.querySelector('generic-segmented.mode-switch')).not.toBeNull();
      expect(host().querySelector('.attempt-header .header-back')).not.toBeNull();
    });

    it('shows a failed save or delivery in the bar of the question, not in a block that pushes it', () => {
      service.saveDraft.mockReturnValue(throwError(() => new Error('boom')));
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      fixture.detectChanges();

      const notice = host().querySelector('.bar .notice-text');
      expect(notice?.getAttribute('role')).toBe('alert');
      expect(notice?.textContent).toContain('theoretical.attempt.errors.saveFailed');
      expect(host().querySelector('.attempt-footer')).toBeNull();
    });

    it('offers «Reintentar» in the bar of the question when the save failed for a passing reason', () => {
      service.saveDraft.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      fixture.detectChanges();
      const calls = service.saveDraft.mock.calls.length;

      const retry = host().querySelector<HTMLElement>('.bar .notice generic-button button');
      expect(retry?.textContent?.trim()).toBe('common.actions.retry');
      service.saveDraft.mockReturnValue(of(undefined));
      retry?.click();

      expect(service.saveDraft.mock.calls.length).toBe(calls + 1);
    });
  });

  describe('header and layout of the attempt (HU74)', () => {
    const arcadeView = {
      ...view,
      presentationMode: 'ARCADE' as const,
      questions: [
        ...view.questions,
        { itemVersionId: 8, statement: 'TCP', type: 'TRUE_FALSE', points: 0, payload: {} },
      ],
    };
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

    it('has a single level 1 heading in the classic view and in the arcade, and no title bar in the arcade', () => {
      const h1s = (): NodeListOf<Element> =>
        host().querySelectorAll('h1, [role="heading"][aria-level="1"]');
      render();
      expect(h1s().length).toBe(1);
      expect(host().querySelector('.titles')).not.toBeNull();

      service.view.mockReturnValue(of(arcadeView));
      render();
      expect(h1s().length).toBe(1);
      expect(host().querySelector('h1')?.classList.contains('visually-hidden')).toBe(true);
      expect(host().querySelector('.titles')).toBeNull();
      expect(host().querySelector('generic-subtitle')).toBeNull();
    });

    it('wraps the header instead of cutting it at 200% zoom', () => {
      render();

      const styles = Array.from(document.querySelectorAll('style'))
        .map(style => style.textContent ?? '')
        .join('');
      // The row is a grid that drops to one column when it no longer fits, and its side wraps.
      expect(styles).toMatch(
        /@media[^{]*900px[^{]*\{\s*\.attempt-header[^{]*\{[^}]*grid-template-columns:\s*minmax\(0,\s*1fr\);/,
      );
      expect(styles).toMatch(/\.header-side[^{]*\{[^}]*flex-wrap:\s*wrap/);
    });

    it('keeps the compact header while answering and widens it only over the result', () => {
      render();

      const styles = Array.from(document.querySelectorAll('style'))
        .map(style => style.textContent ?? '')
        .join('');
      // While answering: the layout of develop, the title in --fs-h3.
      expect(styles).toMatch(
        /\.attempt-header[^{,]*\{[^}]*grid-template-columns:\s*minmax\(0,\s*auto\)\s+minmax\(0,\s*1fr\)\s+auto;/,
      );
      expect(styles).toMatch(/\.challenge-title[^{,]*\{[^}]*font-size:\s*var\(--fs-h3\)/);
      // Over the summary only: the scoped rules hang from the detail the result view renders. The
      // title there is one point under the h1 size.
      expect(styles).toMatch(
        /:has\([^)]*attempt-detail[^)]*\)[^{]*\.challenge-title[^{]*\{[^}]*font-size:\s*calc\(var\(--fs-h1\)\s*-\s*1px\)/,
      );
      expect(styles).toMatch(
        /:has\([^)]*attempt-detail[^)]*\)[^{]*\.attempt-header[^{]*\{[^}]*minmax\(auto,\s*1fr\)\s+minmax\(0,\s*2fr\)/,
      );
      expect(host().querySelector('.attempt-page > .attempt-detail')).toBeNull();
    });

    it('lets the classic summary grow with its content without a second scrollbar', () => {
      render();

      const styles = Array.from(document.querySelectorAll('style'))
        .map(style => style.textContent ?? '')
        .join('');
      // One formula for the room the shell leaves: the fixed height while answering uses it.
      expect(styles).toMatch(/--attempt-page-height:\s*calc\(\s*100dvh/);
      expect(styles).toMatch(
        /\.attempt-page\[[^\]]*\]\s*\{[^}]*height:\s*var\(--attempt-page-height\)/,
      );
      // The summary grows with its content, so the window keeps the only scrollbar.
      const summary =
        /\.attempt-page[^{]*:not\(\.wide\)[^{]*:has\([^)]*attempt-detail[^)]*\)\s*\{([^}]*)\}/.exec(
          styles,
        )?.[1];
      expect(summary).toMatch(/grid-template-rows:\s*auto auto/);
      expect(summary).toMatch(/min-height:\s*0/);
      expect(summary).toMatch(/height:\s*auto/);
      expect(summary).toMatch(/overflow:\s*visible/);
      // The arcade keeps its own layout: no least height.
      const wide = /\.attempt-page\.wide[^{:]*\{([^}]*)\}/.exec(styles)?.[1];
      expect(wide).toBeDefined();
      expect(wide).not.toMatch(/min-height/);
    });

    it('does not show the "Sin cambios" status in production, but shows a real one', () => {
      vi.spyOn(DEV_GATE, 'isOpen').mockReturnValue(false);
      const page = render();
      expect(host().querySelector('.header-status .slot-save generic-badge')).toBeNull();

      page.answer(7, { value: true });
      fixture.detectChanges();

      expect(host().querySelector('.header-status .slot-save generic-badge')).not.toBeNull();
    });

    it('never shows the "Sin cambios" status, not even while developing', () => {
      vi.spyOn(DEV_GATE, 'isOpen').mockReturnValue(true);
      render();

      expect(host().querySelector('.header-status .slot-save generic-badge')).toBeNull();
      expect(pageText()).not.toContain('Sin cambios');
    });

    it('puts the time over the arcade scene, with no bar above it and no save status', async () => {
      service.view.mockReturnValue(of(arcadeView));
      const page = render();
      await settleArt();
      fixture.detectChanges();
      page.answer(7, { value: true });
      fixture.detectChanges();

      expect(host().querySelector('.attempt-header')).toBeNull();
      expect(host().querySelector('.scene-corner:not(.end) app-attempt-timer')).not.toBeNull();
      expect(host().querySelector('.scene-corner .slot-save')).toBeNull();
    });

    it('has no way to change the player or the scene in production (4.4)', () => {
      vi.spyOn(DEV_GATE, 'isOpen').mockReturnValue(false);
      service.view.mockReturnValue(of(arcadeView));
      const page = render();
      const text = pageText();

      expect(page.arcade()).toBe(true);
      expect(text).not.toContain('Jugador:');
      expect(text).not.toContain('Escenario:');
      expect(text).not.toContain('Sin cambios');
    });

    it('shows the time left next to the save status, and submits by itself when it runs out', () => {
      vi.setSystemTime(new Date('2026-10-15T12:00:00Z'));
      service.view.mockReturnValue(
        of({ ...view, closesAt: '2026-10-15T12:00:02Z', serverTime: '2026-10-15T12:00:00Z' }),
      );
      service.submit.mockReturnValue(of({ ...open, status: 'NO_ANSWERS', submitted: true }));
      render();

      expect(host().querySelector('.header-status app-attempt-timer')).not.toBeNull();
      expect(service.submit).not.toHaveBeenCalled();

      vi.advanceTimersByTime(3_000);
      fixture.detectChanges();

      expect(service.submit).toHaveBeenCalledWith(ATTEMPT);
    });

    it('lays the rail and the question side by side in one stage', () => {
      render();

      expect(host().querySelector('.stage app-attempt-question-nav.stage-nav')).not.toBeNull();
      expect(host().querySelector('.stage app-attempt-stepper.stage-question')).not.toBeNull();
    });

    it("titles the page with the challenge's real title, and keeps the generic one without it", () => {
      service.challengeAttempts.mockReturnValue(
        of({ title: 'Herencia en Java', challengeId: 'ch-1', courseId: 'co-1', attempts: [] }),
      );
      const page = render();
      expect(service.challengeAttempts).toHaveBeenCalledWith(ATTEMPT);
      expect(page.title()).toBe('Herencia en Java');
      expect(host().querySelector('.titles')?.textContent).toContain('Herencia en Java');

      service.challengeAttempts.mockReturnValue(of(null));
      expect(render().title()).not.toBe('Herencia en Java');
    });

    it('hides the time behind the eye, while it keeps counting, and shows it again', () => {
      vi.setSystemTime(new Date('2026-10-15T12:00:00Z'));
      service.view.mockReturnValue(
        of({ ...view, closesAt: '2026-10-15T13:00:00Z', serverTime: '2026-10-15T12:00:00Z' }),
      );
      render();
      const eye = (): HTMLButtonElement => host().querySelector('.eye-toggle')!;
      const timer = (): Element | null => host().querySelector('app-attempt-timer');
      expect(eye().getAttribute('aria-pressed')).toBe('true');

      eye().click();
      fixture.detectChanges();
      expect(eye().getAttribute('aria-pressed')).toBe('false');
      // In the classic header it only fades: it keeps its place and its text for readers.
      expect(timer()?.classList.contains('timer-off')).toBe(true);
      expect(timer()?.classList.contains('visually-hidden')).toBe(false);

      eye().click();
      fixture.detectChanges();
      expect(timer()?.classList.contains('timer-off')).toBe(false);
    });

    it('over the arcade scene the hidden time fades and keeps its place, as in the classic header', async () => {
      vi.setSystemTime(new Date('2026-10-15T12:00:00Z'));
      service.view.mockReturnValue(
        of({ ...arcadeView, closesAt: '2026-10-15T13:00:00Z', serverTime: '2026-10-15T12:00:00Z' }),
      );
      render();
      await settleArt();
      fixture.detectChanges();

      host().querySelector<HTMLButtonElement>('.eye-toggle')!.click();
      fixture.detectChanges();

      expect(host().querySelector('app-attempt-timer')?.classList.contains('timer-off')).toBe(true);
    });

    it('puts the clock with its eye on the left and only the view on the right, with no save status', async () => {
      service.view.mockReturnValue(of(arcadeView));
      render();
      await settleArt();
      fixture.detectChanges();

      const start = host().querySelector('[sceneCorner]');
      const end = host().querySelector('[sceneCornerEnd]');

      expect(start?.querySelector('app-attempt-timer')).not.toBeNull();
      expect(start?.querySelector('.eye-toggle')?.textContent?.trim()).toBe('');
      expect(end?.querySelector('.mode-switch')).not.toBeNull();
      expect(end?.querySelector('app-attempt-timer')).toBeNull();
      expect(host().querySelector('.slot-save')).toBeNull();
    });

    it('frees the scene from the page padding and gives it the whole width (4.1)', () => {
      service.view.mockReturnValue(of(arcadeView));
      render();

      expect((fixture.nativeElement as HTMLElement).classList.contains('arcade')).toBe(true);
      expect(host().querySelector('.attempt-page')?.classList.contains('wide')).toBe(true);
    });
  });

  describe('switching the mode and fixing the answers (HU74)', () => {
    const second = {
      itemVersionId: 8,
      statement: 'TCP es orientado a conexión',
      type: 'TRUE_FALSE',
      points: 0,
      payload: {},
    };
    const twoQuestions = [view.questions[0], second];
    const arcadeView = { ...view, presentationMode: 'ARCADE' as const, questions: twoQuestions };
    const forwardView = { ...view, navigation: 'FORWARD_ONLY' as const, questions: twoQuestions };
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const button = (label: string): HTMLElement | undefined =>
      Array.from(host().querySelectorAll<HTMLElement>('generic-button')).find(element =>
        element.textContent?.includes(label),
      );
    const disabledButton = (label: string): boolean =>
      button(label)?.querySelector('button')?.disabled ?? false;
    const press = (label: string): void => {
      button(label)?.click();
      fixture.detectChanges();
    };
    /** Presses the view that is not shown in the Classic / Arcade control, as a click does. */
    const toggleMode = (): void => {
      host().querySelector<HTMLButtonElement>('.mode-switch button[aria-pressed="false"]')?.click();
      fixture.detectChanges();
    };
    const modeSwitch = (): HTMLElement | null => host().querySelector('.mode-switch');
    /** The view the control shows as pressed. */
    const pressedMode = (): string | undefined =>
      host().querySelector('.mode-switch button[aria-pressed="true"]')?.textContent?.trim();
    const NEXT = 'theoretical.attempt.stepper.next';
    const BACK = 'theoretical.attempt.stepper.back';
    const SUBMIT = 'theoretical.attempt.stepper.submit';
    const savedMode = (): string | null => sessionStorage.getItem(`tc.attempt-mode.${ATTEMPT}`);
    const countQuestions = (): number =>
      host().querySelectorAll('app-theory-question-answer').length;

    beforeEach(() => sessionStorage.clear());
    afterEach(() => {
      sessionStorage.clear();
      vi.restoreAllMocks();
    });

    it('leaves the arcade for the list and back, and remembers it when the page reloads', async () => {
      service.view.mockReturnValue(of(arcadeView));
      let page = render();
      await settleArt();
      fixture.detectChanges();
      expect(page.arcade()).toBe(true);

      toggleMode();
      expect(page.arcade()).toBe(false);
      expect(host().querySelector('app-arcade-walkway')).toBeNull();
      expect(savedMode()).toBe('CLASSIC');

      page = render(false);
      expect(page.arcade()).toBe(false);
      expect(pressedMode()).toBe('theoretical.attempt.modeSwitch.classic');

      toggleMode();
      expect(page.arcade()).toBe(true);
      expect(savedMode()).toBe('ARCADE');
    });

    it('saves the pending answers before switching, and keeps them in both modes', async () => {
      service.view.mockReturnValue(of(arcadeView));
      const page = render();
      await settleArt();
      fixture.detectChanges();

      page.answer(7, { value: true });
      toggleMode();

      expect(service.saveDraft).toHaveBeenCalledWith(ATTEMPT, [
        { itemVersionId: 7, response: { value: true } },
      ]);
      expect(page.answers()).toEqual({ 7: { value: true } });
    });

    it('still switches when the storage is blocked', () => {
      vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
        throw new DOMException('denied');
      });
      vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
        throw new DOMException('denied');
      });
      service.view.mockReturnValue(of(arcadeView));
      const page = render();

      toggleMode();

      expect(page.arcade()).toBe(false);
    });

    it('offers the mode as a named group with the current view pressed, for an arcade content (4.3)', async () => {
      service.view.mockReturnValue(of(arcadeView));
      const page = render();
      await settleArt();
      fixture.detectChanges();

      const group = modeSwitch()?.querySelector('[role="group"]');
      expect(group?.getAttribute('aria-label')).toBe('theoretical.attempt.modeSwitch.label');
      expect(pressedMode()).toBe('theoretical.attempt.modeSwitch.arcade');

      toggleMode();
      expect(page.arcade()).toBe(false);
      expect(pressedMode()).toBe('theoretical.attempt.modeSwitch.classic');
    });

    it('does nothing when the student presses the view already shown (HU97)', () => {
      const page = render();

      host().querySelector<HTMLButtonElement>('.mode-switch button[aria-pressed="true"]')?.click();
      fixture.detectChanges();

      expect(page.arcade()).toBe(false);
      expect(service.saveDraft).not.toHaveBeenCalled();
    });

    it('offers the switch whatever the content declares: the view is the student picks (HU97)', () => {
      service.view.mockReturnValue(of(view));
      const page = render();

      expect(modeSwitch()).not.toBeNull();
      expect(page.arcade()).toBe(false);

      toggleMode();
      expect(page.arcade()).toBe(true);
    });

    it('offers no switch before the student picks, but does once it was submitted', async () => {
      service.view.mockReturnValue(of(view));
      render(false);
      await settleArt();
      fixture.detectChanges();
      expect(modeSwitch()).toBeNull();

      service.view.mockReturnValue(of(arcadeView));
      service.result.mockReturnValue(
        of({ ...open, status: 'UNDER_REVIEW', submitted: true, correction: 'DEFERRED', items: [] }),
      );
      render();
      await settleArt();
      fixture.detectChanges();
      expect(modeSwitch()).not.toBeNull();
    });

    [false, true].forEach(blocked => {
      it(`hides the mode switch on a submitted classic result (storage blocked: ${blocked})`, () => {
        if (blocked) {
          vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
            throw new DOMException('denied');
          });
          vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
            throw new DOMException('denied');
          });
        }
        service.view.mockReturnValue(of(view));
        service.result.mockReturnValue(
          of({
            ...open,
            status: 'UNDER_REVIEW',
            submitted: true,
            correction: 'DEFERRED',
            items: [],
          }),
        );
        const page = render(false);
        expect(modeSwitch()).toBeNull();
        expect(page.arcade()).toBe(false);
      });
    });

    it('hides the switch while the delivery plays and brings it back when it ends', async () => {
      service.view.mockReturnValue(of(arcadeView));
      service.submit.mockReturnValue(
        of({
          ...open,
          status: 'GRADED',
          submitted: true,
          correction: 'IMMEDIATE',
          grade: 100,
          items: [{ itemVersionId: 7, pointsObtained: 100, pointsPossible: 100 }],
        }),
      );
      const page = render();
      await settleArt();
      fixture.detectChanges();
      expect(modeSwitch()).not.toBeNull();

      page.submit();
      fixture.detectChanges();
      expect(page.delivery()).toBe('sending');
      expect(modeSwitch()).toBeNull();

      vi.advanceTimersByTime(ANIMATION_MS);
      fixture.detectChanges();
      expect(page.delivery()).toBe('idle');
      expect(modeSwitch()).not.toBeNull();
    });

    it('in FREE sends every answer at once, with no fixed questions', () => {
      service.view.mockReturnValue(
        of({ ...view, navigation: 'FREE' as const, questions: twoQuestions }),
      );
      const page = render();

      page.answer(7, { value: true });
      page.answer(8, { value: false });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

      expect(service.saveDraft.mock.lastCall).toEqual([
        ATTEMPT,
        [
          { itemVersionId: 7, response: { value: true } },
          { itemVersionId: 8, response: { value: false } },
        ],
      ]);
    });

    it('in FORWARD_ONLY sends an answer only once the student moves on, and then fixes it', () => {
      service.view.mockReturnValue(of(forwardView));
      const page = render();

      page.answer(7, { value: true });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      expect(service.saveDraft.mock.lastCall).toEqual([ATTEMPT, []]);

      press(NEXT);
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      expect(service.saveDraft.mock.lastCall).toEqual([
        ATTEMPT,
        [{ itemVersionId: 7, response: { value: true } }],
      ]);
      expect(page.isFixed(7)).toBe(true);

      page.answer(7, { value: false });
      expect(page.answers()[7]).toEqual({ value: true });
    });

    it('in FORWARD_ONLY shows one question at a time, with no way back', () => {
      service.view.mockReturnValue(of(forwardView));
      const page = render();
      expect(countQuestions()).toBe(1);
      expect(disabledButton(BACK)).toBe(true);
      expect(page.canGoBack()).toBe(false);

      page.answer(7, { value: true });
      press(NEXT);

      expect(countQuestions()).toBe(1);
      expect(page.currentIndex()).toBe(1);
      expect(page.canGoBack()).toBe(false);
      expect(disabledButton(BACK)).toBe(true);
      expect(button(NEXT)).toBeUndefined();
      expect(disabledButton(SUBMIT)).toBe(false);
      expect(pageText()).toContain('theoretical.attempt.nav.sequentialHint');
    });

    it('in FORWARD_ONLY starts on the first question not fixed, from the saved draft', () => {
      service.view.mockReturnValue(
        of({
          ...forwardView,
          draft: {
            answers: [{ itemVersionId: 7, response: { value: true } }],
            savedAt: '2026-09-26T15:00:00Z',
          },
        }),
      );
      const page = render();

      expect(page.isFixed(7)).toBe(true);
      expect(countQuestions()).toBe(1);
      expect(page.currentIndex()).toBe(1);
      expect(button(NEXT)).toBeUndefined();
    });

    it('in FORWARD_ONLY submits every answer, fixing them before the last save', () => {
      service.view.mockReturnValue(of(forwardView));
      service.submit.mockReturnValue(
        of({ ...open, status: 'UNDER_REVIEW', submitted: true, correction: 'DEFERRED', items: [] }),
      );
      const page = render();

      page.answer(7, { value: true });
      page.answer(8, { value: false });
      page.submit();

      expect(service.saveDraft.mock.lastCall).toEqual([
        ATTEMPT,
        [
          { itemVersionId: 7, response: { value: true } },
          { itemVersionId: 8, response: { value: false } },
        ],
      ]);
      expect(service.submit).toHaveBeenCalledWith(ATTEMPT);
    });

    it('in FORWARD_ONLY answers with the localized fallback, not the message the back gives (UUID-011)', () => {
      service.view.mockReturnValue(of(forwardView));
      service.saveDraft.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { message: 'La respuesta ya estaba fijada.' },
            }),
        ),
      );
      const page = render();

      page.answer(7, { value: true });
      press(NEXT);
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      fixture.detectChanges();

      expect(page.saveError()).toBe('theoretical.attempt.errors.writeConflict');
      expect(pageText()).toContain('theoretical.attempt.errors.writeConflict');
    });

    it('gives the walkway the fixed questions when the student comes back to it (HU74)', async () => {
      service.view.mockReturnValue(of({ ...arcadeView, navigation: 'FORWARD_ONLY' as const }));
      const page = render();
      await settleArt();
      fixture.detectChanges();
      const walkway = (): ArcadeWalkwayComponent =>
        fixture.debugElement.query(By.directive(ArcadeWalkwayComponent))
          .componentInstance as ArcadeWalkwayComponent;

      walkway().committed.emit(0);
      fixture.detectChanges();
      expect(walkway().lockedQuestions()).toEqual(new Set([0]));

      toggleMode();
      toggleMode();

      expect(page.arcade()).toBe(true);
      expect(walkway().lockedQuestions()).toEqual(new Set([0]));
    });

    it('waits for the art when the student picks the arcade from the classic view (HU74)', async () => {
      service.view.mockReturnValue(of({ ...view, questions: twoQuestions }));
      let artDecoded!: () => void;
      imageGate = new Promise<void>(resolve => {
        artDecoded = resolve;
      });
      const page = render();
      await settleArt();
      fixture.detectChanges();
      expect(page.arcade()).toBe(false);
      expect(host().querySelector('app-arcade-walkway')).toBeNull();

      toggleMode();

      expect(page.arcade()).toBe(true);
      expect(page.sceneReady()).toBe(false);
      expect(host().querySelector('app-arcade-walkway')).toBeNull();

      artDecoded();
      await settleArt();
      fixture.detectChanges();

      expect(page.sceneReady()).toBe(true);
      expect(host().querySelector('app-arcade-walkway')).not.toBeNull();
    });

    it('does not wait again for the art it already drew when the student goes back to the arcade (HU74)', async () => {
      service.view.mockReturnValue(of({ ...view, questions: twoQuestions }));
      const page = render();
      await settleArt();
      fixture.detectChanges();
      toggleMode();
      await settleArt();
      fixture.detectChanges();
      toggleMode();
      expect(page.arcade()).toBe(false);

      toggleMode();

      expect(page.arcade()).toBe(true);
      expect(page.sceneReady()).toBe(true);
      expect(host().querySelector('app-arcade-walkway')).not.toBeNull();
    });

    it('keeps the question when the student switches views, both ways (HU97)', async () => {
      service.view.mockReturnValue(of({ ...arcadeView, navigation: 'FREE' as const }));
      const page = render();
      await settleArt();
      fixture.detectChanges();
      const walkway = (): ArcadeWalkwayComponent =>
        fixture.debugElement.query(By.directive(ArcadeWalkwayComponent))
          .componentInstance as ArcadeWalkwayComponent;

      walkway().current.emit(1);
      toggleMode();

      expect(page.arcade()).toBe(false);
      expect(page.currentIndex()).toBe(1);

      toggleMode();

      expect(page.arcade()).toBe(true);
      expect(walkway().startIndex()).toBe(1);
    });

    it('in FORWARD_ONLY the classic view opens on the first question not fixed, and the arcade comes back to it', async () => {
      service.view.mockReturnValue(of({ ...arcadeView, navigation: 'FORWARD_ONLY' as const }));
      const page = render();
      await settleArt();
      fixture.detectChanges();
      const walkway = (): ArcadeWalkwayComponent =>
        fixture.debugElement.query(By.directive(ArcadeWalkwayComponent))
          .componentInstance as ArcadeWalkwayComponent;

      page.answer(7, { value: true });
      walkway().committed.emit(0);
      toggleMode();

      // The list cannot go back: goTo does nothing, and the question is the first one not fixed.
      expect(page.arcade()).toBe(false);
      expect(page.currentIndex()).toBe(1);

      toggleMode();

      expect(page.arcade()).toBe(true);
      expect(walkway().startIndex()).toBe(1);
      expect(page.isFixed(7)).toBe(true);
    });

    it('in FORWARD_ONLY fixes what the walkway locks, and ignores changes to it', async () => {
      service.view.mockReturnValue(of({ ...arcadeView, navigation: 'FORWARD_ONLY' as const }));
      const page = render();
      await settleArt();
      fixture.detectChanges();
      const walkway = fixture.debugElement.query(By.directive(ArcadeWalkwayComponent))
        .componentInstance as ArcadeWalkwayComponent;

      page.answer(7, { value: true });
      walkway.committed.emit(0);
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      page.answer(7, { value: false });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

      expect(page.isFixed(7)).toBe(true);
      expect(service.saveDraft.mock.lastCall).toEqual([
        ATTEMPT,
        [{ itemVersionId: 7, response: { value: true } }],
      ]);
    });
  });

  describe('breadcrumb hierarchy', () => {
    it('binds attempts breadcrumb without challenge catalog reference', () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });

      const fixture = TestBed.createComponent(AttemptPageComponent);
      fixture.componentRef.setInput('attemptId', ATTEMPT);
      fixture.detectChanges();

      expect(bound).toBeDefined();
      const crumbs = bound?.();
      expect(crumbs).toEqual([{ label: 'Mis intentos', path: '/attempts' }]);
      expect(JSON.stringify(crumbs)).not.toContain('/challenges');
    });

    it('preserves course breadcrumbs when opened with ?courseId= even with inventory reads suppressed', () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });
      vi.spyOn(TestBed.inject(CoursesService), 'getCohortById').mockReturnValue(
        of({
          id: 'course-1',
          name: 'Algoritmos 2026',
          courseName: 'Algoritmos',
        } as unknown as ReturnType<CoursesService['getCohortById']> extends Observable<infer T>
          ? T
          : never),
      );
      service.result.mockReturnValue(
        of({
          attemptId: ATTEMPT,
          status: 'GRADED',
          submitted: true,
          submittedAt: '2026-10-30T11:59:55Z',
          correction: 'IMMEDIATE',
          grade: 80,
          verdict: 'PASSED',
          items: [],
        } as unknown as AttemptResult),
      );
      const inventory = vi.spyOn(TestBed.inject(AccountingApiService), 'myItemsResource');
      const route = TestBed.inject(ActivatedRoute);
      const queryMap = convertToParamMap({ courseId: 'course-1' });
      Object.defineProperty(route, 'queryParamMap', { value: of(queryMap), configurable: true });
      Object.defineProperty(route.snapshot, 'queryParamMap', {
        value: queryMap,
        configurable: true,
      });

      const fixture = TestBed.createComponent(AttemptPageComponent);
      fixture.componentRef.setInput('attemptId', ATTEMPT);
      fixture.detectChanges();

      expect(fixture.componentInstance.courseCohortId()).toBe('course-1');
      expect(inventory).not.toHaveBeenCalled();
      expect(bound?.()).toEqual([
        { label: 'navbar.items.courses', path: '/courses' },
        { label: 'Mis intentos', path: '/courses/course-1/progress/attempts' },
      ]);
    });
  });
});

describe('AttemptPageComponent economic-breakdown HttpTestingController integration', () => {
  const CHALLENGE_ID = 'challenge-1';
  const ATTEMPT_ID = 'attempt-1';
  const VIEW_URL = `/api/theoretical-challenge/attempts/${ATTEMPT_ID}/student-view`;
  const RESULT_URL = `/api/theoretical-challenge/attempts/${ATTEMPT_ID}/result`;
  const INTENTOS_URL = `/api/engine-challenge/challenges/${CHALLENGE_ID}/intentos/${ATTEMPT_ID}`;
  const BREAKDOWN_URL = `/api/engine-challenge/attempts/${ATTEMPT_ID}/economic-breakdown`;
  const LIFE_OUTCOME_URL = `/api/engine-challenge/attempts/${ATTEMPT_ID}/life-outcome`;

  let httpMock: HttpTestingController;
  let reloadMock: ReturnType<typeof vi.fn>;

  const flushInitialAttempt = (
    submittedAt = '2026-10-01T10:00:00Z',
    challengeId: string | null = CHALLENGE_ID,
  ): void => {
    httpMock
      .match(req => req.url.includes('/attempts/me'))
      .forEach(req => req.flush({ content: [] }));
    httpMock.expectOne(VIEW_URL).flush({
      attemptId: ATTEMPT_ID,
      challengeId,
      title: 'Teórico',
      durationMinutes: 15,
      startedAt: '2026-10-01T09:50:00Z',
      deadlineAt: null,
      questions: [],
      draft: null,
      navigationMode: 'FREE',
      presentationMode: 'CLASSIC',
      onTimeLimit: 'AUTO_SUBMIT',
    });
    httpMock.expectOne(RESULT_URL).flush({
      attemptId: ATTEMPT_ID,
      status: 'GRADED',
      submitted: true,
      submittedAt,
      correction: 'IMMEDIATE',
      grade: 80,
      verdict: 'PASSED',
      items: [],
    });
  };

  const setupPage = (): ComponentFixture<AttemptPageComponent> => {
    TestBed.resetTestingModule();
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-10-30T12:00:00Z'));
    sessionStorage.setItem(`tc.attempt-mode.${ATTEMPT_ID}`, 'CLASSIC');
    reloadMock = vi.fn();

    TestBed.configureTestingModule({
      imports: [AttemptPageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideFakeI18n(),
        { provide: ARCADE_ENABLED, useValue: false },
        {
          provide: ChallengeWorldService,
          useValue: { resolve: vi.fn(() => of('course-1')) },
        },
        {
          provide: AccountingService,
          useValue: { userAccounting: { reload: reloadMock } },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: { queryParamMap: convertToParamMap({}) },
            queryParamMap: of(convertToParamMap({})),
          },
        },
        {
          provide: StudentPetService,
          useValue: { load: vi.fn(() => of(null)) },
        },
        {
          provide: Router,
          useValue: {
            url: `/attempts/${ATTEMPT_ID}`,
            events: EMPTY,
            routerState: { snapshot: { root: { firstChild: null, data: {}, url: [] } } },
            navigate: vi.fn(),
            createUrlTree: vi.fn(),
            serializeUrl: vi.fn(() => ''),
          },
        },
      ],
    });

    httpMock = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(AttemptPageComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT_ID);
    fixture.detectChanges();
    TestBed.tick();
    return fixture;
  };

  afterEach(() => {
    // The review read only decides what the summary may show; it is not part of the economic flow.
    httpMock.match(
      req =>
        req.url.startsWith('/api/course/') ||
        req.url.includes('/attempts/me') ||
        req.url.endsWith(`/attempts/${ATTEMPT_ID}/review`),
    );
    httpMock.verify();
    vi.useRealTimers();
    sessionStorage.clear();
  });

  it('ACCOUNTING issues only intentos plus economic-breakdown and no life-outcome, NodeFeedback, or Accounting reads', async () => {
    const fixture = setupPage();
    flushInitialAttempt();

    httpMock.expectOne(INTENTOS_URL).flush({
      attemptId: ATTEMPT_ID,
      challengeId: CHALLENGE_ID,
      courseId: 'course-1',
      status: 'COMPLETED',
      verdict: 'PASSED',
      experience: 20,
    });
    httpMock.expectOne(BREAKDOWN_URL).flush({
      attempt_id: ATTEMPT_ID,
      source: 'ACCOUNTING',
      result_revision: 1,
      settlement_status: 'SETTLED',
      reversed: false,
      lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: 'PASSED' },
      coins: { status: 'CONFIRMED', net_amount: 15 },
      items: { status: 'CONFIRMED', summary: [], entries: [] },
      account_now: {
        observed_at: '2026-10-01T10:01:00Z',
        current_lives: 3,
        reserved_lives: 0,
        max_lives: 3,
        total_balance: 100,
      },
    });
    await Promise.resolve();
    TestBed.tick();
    fixture.detectChanges();

    httpMock.expectNone(LIFE_OUTCOME_URL);
    httpMock.expectNone(req => req.url.includes('/summary'));
    httpMock.expectNone(req => req.url.startsWith('/api/accounting/'));
    expect(fixture.componentInstance.feedbackConfirmed()).toBe(true);
    expect(
      (fixture.componentInstance.resolvedLifeOutcome() as { status?: string } | null)?.status,
    ).toBe('CONFIRMED_NO_LOSS');
  });

  it('DISABLED reads life-outcome, the 3 Accounting ledger/account reads and the inventory for the reserved items, with zero NodeFeedback reads', async () => {
    const fixture = setupPage();
    flushInitialAttempt();

    httpMock.expectOne(INTENTOS_URL).flush({
      attemptId: ATTEMPT_ID,
      challengeId: CHALLENGE_ID,
      courseId: 'course-1',
      status: 'COMPLETED',
      verdict: 'PASSED',
      experience: 10,
      reservedItems: [
        { itemInstanceId: 'shield-1', itemType: 'SHIELD', itemEffect: 'ABSORB_FAILURE' },
      ],
      consumedItemIds: ['shield-1'],
    });
    httpMock.expectOne(BREAKDOWN_URL).flush({
      attempt_id: ATTEMPT_ID,
      source: 'DISABLED',
      result_revision: null,
      settlement_status: null,
      reversed: null,
      lives: null,
      coins: null,
      items: null,
      account_now: null,
    });
    httpMock
      .expectOne('/api/accounting/courses/course-1/accounts/me/coins-movements?page=0&size=100')
      .flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 1 });
    httpMock
      .expectOne('/api/accounting/courses/course-1/accounts/me/lives-movements?page=0&size=100')
      .flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 1 });
    httpMock
      .expectOne('/api/accounting/courses/course-1/accounts/me')
      .flush({ currentLives: 3, maxLives: 3 });
    // The legacy path draws the reserved items with the inventory, as it did before Motor's breakdown.
    httpMock.expectOne('/api/accounting/courses/course-1/accounts/me/items').flush({
      items: [
        {
          itemInstanceId: 'shield-1',
          itemName: 'Escudo',
          itemType: 'SHIELD',
          remainingUses: 1,
          maxCharges: 1,
        },
      ],
    });

    await Promise.resolve();
    TestBed.tick();
    fixture.detectChanges();

    httpMock.expectOne(LIFE_OUTCOME_URL).flush({
      attempt_id: ATTEMPT_ID,
      status: 'CONFIRMED_NO_LOSS',
      pending_reason: null,
      life_delta: 0,
      reason: 'PASSED',
      result_revision: 1,
      confirmed_at: '2026-10-01T10:01:00Z',
    });
    await Promise.resolve();
    TestBed.tick();
    fixture.detectChanges();

    httpMock.expectNone(req => req.url.includes('/summary'));
    httpMock.expectNone(req => req.url.includes('/items-movements'));
    // A passed attempt keeps the shield's charge, so it is not listed as consumed (as before).
    expect(fixture.componentInstance.attemptItems()?.consumed).toEqual([]);
    expect(fixture.componentInstance.feedbackConfirmed()).toBe(true);
    expect(
      (fixture.componentInstance.resolvedLifeOutcome() as { status?: string } | null)?.status,
    ).toBe('CONFIRMED_NO_LOSS');
  });

  it('404 from economic-breakdown calls only life-outcome and the 3 Accounting ledger/account reads, with zero NodeFeedback or inventory reads', async () => {
    const fixture = setupPage();
    flushInitialAttempt();

    httpMock.expectOne(INTENTOS_URL).flush({
      attemptId: ATTEMPT_ID,
      challengeId: CHALLENGE_ID,
      courseId: 'course-1',
      status: 'COMPLETED',
      verdict: 'PASSED',
      experience: 10,
    });
    httpMock.expectOne(BREAKDOWN_URL).flush('Not found', { status: 404, statusText: 'Not Found' });
    httpMock
      .expectOne('/api/accounting/courses/course-1/accounts/me/coins-movements?page=0&size=100')
      .flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 1 });
    httpMock
      .expectOne('/api/accounting/courses/course-1/accounts/me/lives-movements?page=0&size=100')
      .flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 1 });
    httpMock
      .expectOne('/api/accounting/courses/course-1/accounts/me')
      .flush({ currentLives: 3, maxLives: 3 });

    await Promise.resolve();
    TestBed.tick();
    fixture.detectChanges();

    httpMock.expectOne(LIFE_OUTCOME_URL).flush({
      attempt_id: ATTEMPT_ID,
      status: 'CONFIRMED_LOSS',
      pending_reason: null,
      life_delta: -1,
      reason: 'FAILED',
      result_revision: 1,
      confirmed_at: '2026-10-01T10:01:00Z',
    });
    await Promise.resolve();
    TestBed.tick();
    fixture.detectChanges();

    httpMock.expectNone(req => req.url.includes('/summary'));
    httpMock.expectNone(
      req => req.url.includes('/inventory') || req.url.includes('/items-movements'),
    );
    expect(fixture.componentInstance.feedbackConfirmed()).toBe(true);
    expect(
      (fixture.componentInstance.resolvedLifeOutcome() as { status?: string } | null)?.status,
    ).toBe('CONFIRMED_LOSS');
  });

  it('UNKNOWN lives maps to UNVERIFIED without calling life-outcome', async () => {
    const fixture = setupPage();
    flushInitialAttempt();

    httpMock.expectOne(INTENTOS_URL).flush({
      attemptId: ATTEMPT_ID,
      challengeId: CHALLENGE_ID,
      courseId: 'course-1',
      status: 'COMPLETED',
      verdict: 'PASSED',
    });
    httpMock.expectOne(BREAKDOWN_URL).flush({
      attempt_id: ATTEMPT_ID,
      source: 'ACCOUNTING',
      result_revision: null,
      settlement_status: 'SETTLED',
      reversed: false,
      lives: { status: 'UNKNOWN', net_life_delta: null, life_reason: null },
      coins: { status: 'UNKNOWN', net_amount: null },
      items: { status: 'UNKNOWN', summary: null, entries: null },
      account_now: null,
    });
    await Promise.resolve();
    TestBed.tick();
    fixture.detectChanges();

    httpMock.expectNone(LIFE_OUTCOME_URL);
    expect(fixture.componentInstance.feedbackConfirmed()).toBe(true);
    expect(
      (fixture.componentInstance.resolvedLifeOutcome() as { status?: string } | null)?.status,
    ).toBe('UNVERIFIED');
  });

  it('PENDING then CONFIRMED uses 1 intentos + polling economic-breakdown, refreshes HUD after animation, and never calls life-outcome', async () => {
    // Recent delivery triggers polling on economic-breakdown without re-polling intentos.
    const fixture = setupPage();
    flushInitialAttempt('2026-10-30T11:59:58Z');

    httpMock.expectOne(INTENTOS_URL).flush({
      attemptId: ATTEMPT_ID,
      challengeId: CHALLENGE_ID,
      courseId: 'course-1',
      status: 'COMPLETED',
      verdict: 'PASSED',
      experience: 15,
    });
    httpMock.expectOne(BREAKDOWN_URL).flush({
      attempt_id: ATTEMPT_ID,
      source: 'PENDING_CLOSURE',
      result_revision: null,
      settlement_status: null,
      reversed: null,
      lives: { status: 'PENDING', net_life_delta: null, life_reason: null },
      coins: { status: 'PENDING', net_amount: null },
      items: { status: 'PENDING', summary: null, entries: null },
      account_now: null,
    });
    expect(fixture.componentInstance.feedbackConfirmed()).toBe(false);

    await vi.advanceTimersByTimeAsync(500);

    httpMock.expectOne(BREAKDOWN_URL).flush({
      attempt_id: ATTEMPT_ID,
      source: 'ACCOUNTING',
      result_revision: 1,
      settlement_status: 'SETTLED',
      reversed: false,
      lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: 'PASSED' },
      coins: { status: 'CONFIRMED', net_amount: 10 },
      items: { status: 'CONFIRMED', summary: [], entries: [] },
      account_now: null,
    });
    await vi.advanceTimersByTimeAsync(2001);
    TestBed.tick();
    fixture.detectChanges();

    httpMock.expectNone(LIFE_OUTCOME_URL);
    httpMock.expectNone(req => req.url.startsWith('/api/accounting/'));
    expect(reloadMock).toHaveBeenCalledTimes(1);
    expect(fixture.componentInstance.feedbackConfirmed()).toBe(true);
    expect(
      (fixture.componentInstance.resolvedLifeOutcome() as { status?: string } | null)?.status,
    ).toBe('CONFIRMED_NO_LOSS');
  });

  it('missing challengeId sets a non-retryable failure instead of invoking legacy life-outcome', async () => {
    const fixture = setupPage();
    flushInitialAttempt('2026-10-01T10:00:00Z', null);

    await Promise.resolve();
    TestBed.tick();
    fixture.detectChanges();

    httpMock.expectNone(LIFE_OUTCOME_URL);
    expect(fixture.componentInstance.feedbackConfirmed()).toBe(false);
    expect(fixture.componentInstance.canRetryLife()).toBe(false);
    expect(fixture.componentInstance.resolvedLifeOutcome()).toEqual({
      kind: 'error',
      statusCode: null,
      retryable: false,
    });
  });

  it('fresh submission through result with ACCOUNTING calls only submit, intentos, and economic-breakdown with zero NodeFeedback or Accounting reads', async () => {
    const fixture = setupPage();
    httpMock.expectOne(VIEW_URL).flush({
      attemptId: ATTEMPT_ID,
      challengeId: CHALLENGE_ID,
      title: 'Test',
      mode: 'CLASSIC',
      navigation: 'FREE',
      questions: [],
      remainingSeconds: 600,
      onTimeLimit: 'AUTO_SUBMIT',
    });
    httpMock.expectOne(RESULT_URL).flush({
      attemptId: ATTEMPT_ID,
      status: 'OPEN',
      submitted: false,
      submittedAt: null,
      correction: 'IMMEDIATE',
      grade: null,
      verdict: null,
      items: [],
    });

    fixture.detectChanges();
    fixture.componentInstance.submit();

    httpMock.expectOne(`/api/theoretical-challenge/attempts/${ATTEMPT_ID}/submit`).flush({
      attemptId: ATTEMPT_ID,
      status: 'GRADED',
      submitted: true,
      submittedAt: '2026-10-30T12:00:05Z',
      correction: 'IMMEDIATE',
      grade: 100,
      verdict: 'PASSED',
      items: [],
    });

    await vi.advanceTimersByTimeAsync(0);

    httpMock.expectOne(INTENTOS_URL).flush({
      attemptId: ATTEMPT_ID,
      challengeId: CHALLENGE_ID,
      courseId: 'course-1',
      status: 'COMPLETED',
      verdict: 'PASSED',
      experience: 25,
    });
    httpMock.expectOne(BREAKDOWN_URL).flush({
      attempt_id: ATTEMPT_ID,
      source: 'ACCOUNTING',
      result_revision: 1,
      settlement_status: 'SETTLED',
      reversed: false,
      lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: 'PASSED' },
      coins: { status: 'CONFIRMED', net_amount: 10 },
      items: {
        status: 'CONFIRMED',
        summary: [
          {
            item_instance_id: 'shield-1',
            item_name: 'Escudo',
            item_type: 'SHIELD',
            item_effect: 'ABSORB_FAILURE',
            icon_shape: null,
            icon_variant: null,
            net_charges_spent: 1,
            remaining_uses_after: 0,
            max_charges: 1,
          },
        ],
        entries: [],
      },
      account_now: {
        observed_at: '2026-10-30T12:00:05Z',
        current_lives: 3,
        reserved_lives: 0,
        max_lives: 3,
        total_balance: 110,
      },
    });

    await vi.advanceTimersByTimeAsync(MIN_SENDING_MS + SENT_MS + 2001);
    TestBed.tick();
    fixture.detectChanges();

    httpMock.expectNone(LIFE_OUTCOME_URL);
    httpMock.expectNone(
      req => req.url.includes('/summary') || req.url.includes('/settled-summary'),
    );
    httpMock.expectNone(req => req.url.startsWith('/api/accounting/'));
    expect(reloadMock).toHaveBeenCalledTimes(1);
    expect(fixture.componentInstance.courseCohortId()).toBe('course-1');
    expect(fixture.componentInstance.itemRecapItems().map(i => i.id)).toEqual(['shield-1']);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-attempt-item-recap'),
    ).not.toBeNull();
  });
});

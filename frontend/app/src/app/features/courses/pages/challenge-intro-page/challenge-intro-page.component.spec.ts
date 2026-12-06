import { HttpErrorResponse } from '@angular/common/http';
import { computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, UrlTree, provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it, vi } from 'vitest';
import { BehaviorSubject, NEVER, Observable, of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { ApiError } from '../../../../core/models/problem-details.model';
import {
  ChallengeEligibility,
  OpenAttemptCommand,
} from '../../../roadmap/data-access/challenge-attempt/challenge-attempt.models';
import {
  ChallengeAttemptService,
  type EntryConfirmation,
} from '../../../roadmap/data-access/challenge-attempt/challenge-attempt.service';
import type { EntryItem } from '../../../roadmap/data-access/challenge-attempt/challenge-entry-items.service';
import { ChallengeEntryConfirmComponent } from '../../../roadmap/ui/challenge-entry-confirm/challenge-entry-confirm.component';
import { LivesNoticeService } from '../../../roadmap/data-access/lives/lives-notice.service';
import { ChallengeAudienceService } from '../../../challenges/theoretical-challenges/data-access/challenge-audience.service';
import { RoadmapDataPort } from '../../../roadmap/data-access/roadmap/roadmap-data.port';
import type {
  Activity,
  Roadmap,
  Section,
} from '../../../roadmap/data-access/roadmap/roadmap.models';
import { ChallengeType } from '../../../challenges/practical-challenges/data-access/practical-challenges.models';
import { PracticalChallengesService } from '../../../challenges/practical-challenges/data-access/practical-challenges.service';
import { ChallengeIntro, ChallengeIntroService } from '../../data-access/challenge-intro.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import {
  CourseGradeBreakdown,
  CourseGradeChallenge,
  GradeAttemptStatus,
} from '../../data-access/cohort-grades.models';
import { CohortGradesService } from '../../data-access/cohort-grades.service';
import { ChallengeIntroBackpackComponent } from '../../ui/challenge-intro-backpack/challenge-intro-backpack.component';
import { ChallengeIntroPageComponent } from './challenge-intro-page.component';

const INTRO: ChallengeIntro = {
  challengeId: 'challenge-1',
  title: 'Búsqueda binaria',
  description: '<p>Buscá un valor en un <strong>arreglo ordenado</strong>.</p>',
  type: 'PRACTICAL',
  difficulty: 'MEDIUM',
  retries: 3,
  timeLimitMinutes: 45,
  dueDate: null,
  approvalThreshold: 60,
  thresholdInclusive: false,
  xp: 120,
  coins: 15,
  itemsAllowed: true,
  llmAllowed: false,
};

const practicalKind = signal<{ type: ChallengeType } | undefined>(undefined);
const practicalKindLoading = signal(false);

const own = (
  changes: Partial<CourseGradeChallenge> = {},
  statuses: GradeAttemptStatus[] = [],
): CourseGradeChallenge => ({
  challengeId: 'challenge-1',
  title: 'Búsqueda binaria',
  contentType: 'PRACTICAL',
  mandatory: true,
  weight: null,
  approvalThreshold: null,
  bestScore: null,
  countedScore: null,
  countedAttemptId: null,
  verdict: null,
  status: 'IN_PROGRESS',
  attemptsUsed: statuses.length,
  attemptsLeft: null,
  pendingCorrection: false,
  attempts: statuses.map((status, index) => ({
    attemptId: `attempt-${index}`,
    attemptNumber: index + 1,
    category: 'NORMAL',
    status,
    score: null,
    verdict: null,
    late: false,
    closureReason: null,
    startedAt: null,
    submittedAt: null,
    completedAt: null,
    evaluatedAt: null,
    durationMinutes: null,
    resolutionDurationSeconds: null,
  })),
  ...changes,
});

describe('ChallengeIntroPageComponent', () => {
  let fixture: ComponentFixture<ChallengeIntroPageComponent>;
  const accounting = signal<{
    courses: { courseId: string; lives: number; maxLives: number; coins: number }[];
  }>({ courses: [] });
  const intro = signal<ChallengeIntro | undefined>(INTRO);
  const introError = signal<unknown>(undefined);
  const reload = vi.fn();
  /** Statement Practical keeps for the challenge (the template README); null when it is unread. */
  const practicalStatement = signal<string | null>(null);
  const practicalLoading = signal(false);
  const practicalError = signal<unknown>(undefined);
  const practicalType = signal('ALGORITHMS_WITH_AUTOMATIC_TESTS');
  const practicalReload = vi.fn();
  const practicalChallengeId = vi.fn<(id: string | undefined) => void>();
  const history = signal<CourseGradeBreakdown | undefined>(undefined);
  const opening = signal(false);
  /** Mirrors the service: open() starts the entry read, the answer or a cancel ends it. */
  const checkingEntry = signal(false);
  const open = vi.fn<(command: OpenAttemptCommand) => void>(() => checkingEntry.set(true));
  const markAttemptOpened = vi.fn();
  const replaceMyEquipment = vi.fn();
  /** The question «enter with these items?» the shared attempt service keeps. */
  const entryConfirmation = signal<EntryConfirmation | null>(null);
  const confirmEntry = vi.fn(() => entryConfirmation.set(null));
  const enterWithoutItems = vi.fn(() => entryConfirmation.set(null));
  const cancelEntry = vi.fn((_command?: OpenAttemptCommand) => {
    entryConfirmation.set(null);
    checkingEntry.set(false);
  });
  /** Gate answer the page reads when it opens; a test pushes a refusal through the same stream. */
  let gateAnswer: BehaviorSubject<ChallengeEligibility | null>;
  const eligibilityOf = vi.fn(() => gateAnswer.asObservable());
  /** The audience read of a theoretical challenge; undefined while it is not read or failed. */
  const audienceEligibility = signal<{ eligible: boolean; reason: string | null } | undefined>(
    undefined,
  );
  /** The challenge the Motor refused to start as outside its audience, if any. */
  const refusedStart = signal<{ challengeId: string } | null>(null);
  const clearNotAvailable = vi.fn(() => refusedStart.set(null));
  const gateRefusalText = vi.fn((reason: string | null) =>
    reason === 'no_lives' ? 'No te quedan vidas libres.' : 'No podés entrar a este desafío.',
  );
  /** The service asks the question for the command the page sent. */
  const askFor = (command: OpenAttemptCommand, items: EntryItem[] | null): void => {
    checkingEntry.set(false);
    entryConfirmation.set({ command, items, blocked: [] });
    fixture.detectChanges();
  };
  /** The course map the page reads on its own when its address names no node. */
  let mapRead: Observable<Roadmap>;
  const getRoadmap = vi.fn(() => mapRead);
  const mapWith = (sections: Section[]): void => {
    mapRead = of({ sections } as unknown as Roadmap);
  };
  /** A unit of the course map holding the given nodes. */
  const unit = (id: string, activities: Partial<Activity>[]): Section =>
    ({ id, title: id, order: 0, activities, subsections: [] }) as unknown as Section;
  /** The predicate the service answers `isLocked` with, minus the reattach it cannot model here. */
  const isLocked = (): boolean => checkingEntry() || entryConfirmation() !== null || opening();

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const page = (): ChallengeIntroPageComponent => fixture.componentInstance;
  const startButton = (): HTMLButtonElement => root().querySelector<HTMLButtonElement>('.start')!;
  const fact = (key: string): string =>
    root().querySelector(`[data-fact="${key}"] dd`)?.textContent?.trim() ?? '';

  const setHistory = (challenges: CourseGradeChallenge[]): void => {
    history.set({
      studentId: 'student',
      finalScore: null,
      status: 'IN_PROGRESS',
      rule: 'AVERAGE_ALL',
      approvalThreshold: 60,
      calculatedAt: null,
      challenges,
    });
    fixture.detectChanges();
  };

  const setKind = (type: ChallengeType | undefined, loading = false): void => {
    practicalKind.set(type ? { type } : undefined);
    practicalKindLoading.set(loading);
    fixture.detectChanges();
  };

  const setIntro = (changes: Partial<ChallengeIntro>): void => {
    intro.set({ ...INTRO, ...changes });
    fixture.detectChanges();
  };

  beforeEach(async () => {
    replaceMyEquipment.mockReset();
    accounting.set({
      courses: [{ courseId: 'course-1', lives: 2, maxLives: 3, coins: 1250 }],
    });
    practicalKind.set(undefined);
    practicalKindLoading.set(false);
    intro.set(INTRO);
    introError.set(undefined);
    history.set(undefined);
    opening.set(false);
    open.mockClear();
    reload.mockClear();
    practicalStatement.set(null);
    practicalLoading.set(false);
    practicalError.set(undefined);
    practicalType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
    practicalReload.mockClear();
    practicalChallengeId.mockClear();
    markAttemptOpened.mockClear();
    entryConfirmation.set(null);
    checkingEntry.set(false);
    confirmEntry.mockClear();
    enterWithoutItems.mockClear();
    cancelEntry.mockClear();
    gateAnswer = new BehaviorSubject<ChallengeEligibility | null>(null);
    eligibilityOf.mockClear();
    gateRefusalText.mockClear();
    mapWith([]);
    getRoadmap.mockClear();
    await TestBed.configureTestingModule({
      imports: [ChallengeIntroPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: CohortContextFacade, useValue: { cohort: signal({ id: 'course-1' }) } },
        {
          provide: ChallengeIntroService,
          useValue: {
            intro: () => ({
              hasValue: () => !introError() && intro() !== undefined,
              value: intro,
              error: introError,
              isLoading: signal(false),
              reload,
            }),
          },
        },
        {
          provide: PracticalChallengesService,
          // The intro opens two reads of the practical detail, in declaration order: the challenge
          // kind for the AI line, then the statement (only when the Motor has no description).
          useFactory: () => {
            let reads = 0;
            return {
              challengeContextResource: (challengeId: () => string | undefined) =>
                reads++ === 0
                  ? {
                      hasValue: () => practicalKind() !== undefined,
                      value: practicalKind,
                      isLoading: practicalKindLoading,
                      error: signal(undefined),
                    }
                  : {
                      hasValue: () => {
                        practicalChallengeId(challengeId());
                        return (
                          challengeId() !== undefined &&
                          !practicalError() &&
                          practicalStatement() !== null
                        );
                      },
                      value: () => ({ statement: practicalStatement(), type: practicalType() }),
                      isLoading: () => challengeId() !== undefined && practicalLoading(),
                      error: () => (challengeId() !== undefined ? practicalError() : undefined),
                      reload: practicalReload,
                    },
            };
          },
        },
        {
          provide: CohortGradesService,
          useValue: {
            ownBreakdown: () => ({
              hasValue: () => history() !== undefined,
              value: history,
              error: signal(undefined),
              isLoading: signal(false),
              reload: vi.fn(),
            }),
          },
        },
        {
          provide: ChallengeAttemptService,
          useValue: {
            opening,
            checkingEntry,
            isLocked,
            open,
            entryConfirmation,
            entryConfirmationItems: computed(() => entryConfirmation()?.items ?? []),
            entryConfirmationBlocked: computed(() => entryConfirmation()?.blocked ?? []),
            confirmEntry,
            enterWithoutItems,
            cancelEntry,
            eligibilityOf,
            gateRefusalText,
            notAvailableFor: refusedStart,
            clearNotAvailable,
          },
        },
        {
          provide: ChallengeAudienceService,
          useValue: {
            getEligibility: () => ({
              hasValue: () => audienceEligibility() !== undefined,
              value: () => {
                const value = audienceEligibility();
                if (value === undefined) throw new Error('Resource is in an error state');
                return value;
              },
            }),
          },
        },
        { provide: LivesNoticeService, useValue: { markAttemptOpened } },
        { provide: AccountingService, useValue: { userAccounting: { value: accounting } } },
        { provide: RoadmapDataPort, useValue: { getRoadmap } },
      ],
    }).compileComponents();
    vi.spyOn(TestBed.inject(AccountingApiService), 'replaceMyEquipment').mockImplementation(
      replaceMyEquipment,
    );
    fixture = TestBed.createComponent(ChallengeIntroPageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('nodeId', 'node-1');
    fixture.componentRef.setInput('nodeType', 'practical-challenge');
    fixture.componentRef.setInput('sectionId', 'unit-1');
    fixture.componentRef.setInput('livesPolicy', 'STANDARD');
    fixture.detectChanges();
  });

  describe('focused task and student status', () => {
    it('asks the course layout to step the banner and the tabs aside', () => {
      expect((fixture.nativeElement as HTMLElement).hasAttribute('data-focus-task')).toBe(true);
    });

    it('shows the student lives beside the statement', () => {
      const status = root().querySelector('[data-testid="intro-status"]')!;
      expect(status.querySelector('[data-fact="status-lives"]')?.textContent).toContain('2/3');
      expect(status.querySelector('[data-fact="status-lives"] generic-progress')).not.toBeNull();
    });

    it('keeps the heart display at the ten-life limit and omits it for larger pools', () => {
      accounting.set({ courses: [{ courseId: 'course-1', lives: 7, maxLives: 10, coins: 1250 }] });
      fixture.detectChanges();
      expect(root().querySelector('[data-fact="status-lives"] generic-progress')).not.toBeNull();
      expect(fact('status-lives')).toContain('7/10');

      accounting.set({ courses: [{ courseId: 'course-1', lives: 3, maxLives: 50, coins: 1250 }] });
      fixture.detectChanges();
      expect(root().querySelector('[data-fact="status-lives"] generic-progress')).toBeNull();
      expect(fact('status-lives')).toContain('3/50');
    });

    it('leaves the student status out until the economy answers', () => {
      accounting.set({ courses: [] });
      fixture.detectChanges();
      const status = root().querySelector('[data-testid="intro-status"]')!;
      expect(status.querySelector('[data-fact]')).toBeNull();
    });

    it('opens the backpack and links the adventure mode of the course', () => {
      const backpack = root().querySelector<HTMLButtonElement>('[data-testid="intro-backpack"]')!;
      const roadmap = root().querySelector<HTMLAnchorElement>('[data-testid="intro-roadmap"]')!;
      expect(backpack.getAttribute('aria-expanded')).toBe('false');
      const backpackView = root().querySelector('#intro-backpack-view')!;
      expect(backpackView.getAttribute('aria-hidden')).toBe('true');
      backpack.click();
      fixture.detectChanges();
      expect(backpack.getAttribute('aria-expanded')).toBe('true');
      expect(backpackView.getAttribute('aria-hidden')).toBeNull();
      expect(roadmap.getAttribute('href')).toBe('/roadmap/play/course-1');
    });

    describe('saving the backpack equipment', () => {
      const request = {
        id: 7,
        courseId: 'course-1',
        items: [{ itemInstanceId: 'u1', row: 'PRACTICAL' as const }],
      };
      const backpack = () =>
        fixture.debugElement.query(By.directive(ChallengeIntroBackpackComponent))
          .componentInstance as ChallengeIntroBackpackComponent;

      it('stores the equipment, refreshes the inventory and answers accepted', () => {
        const applyEquipped = vi.spyOn(fixture.componentInstance.courseAccounting, 'applyEquipped');
        replaceMyEquipment.mockReturnValue(
          of({
            equipped: ['u1'],
            items: [{ itemInstanceId: 'u1', row: 'PRACTICAL' }],
            unequipped: [],
            rejected: [],
          }),
        );
        backpack().equipmentSave.emit(request);

        expect(replaceMyEquipment).toHaveBeenCalledWith('course-1', request.items);
        expect(applyEquipped).toHaveBeenCalledWith([{ itemInstanceId: 'u1', row: 'PRACTICAL' }]);
        expect(fixture.componentInstance.backpackSaveResult()).toEqual({
          id: 7,
          courseId: 'course-1',
          accepted: true,
          errorKey: null,
        });
      });

      it('answers with the refusal key when the Motor rejects an item', () => {
        replaceMyEquipment.mockReturnValue(
          of({
            equipped: [],
            items: [],
            unequipped: [],
            rejected: [{ itemInstanceId: 'u1', reason: 'ITEM_NOT_AVAILABLE' }],
          }),
        );
        backpack().equipmentSave.emit(request);

        const result = fixture.componentInstance.backpackSaveResult();
        expect(result?.accepted).toBe(false);
        expect(result?.errorKey).toEqual(expect.any(String));
      });

      it('reloads the inventory and answers with an error key when the request fails', () => {
        const reloadItems = vi.spyOn(fixture.componentInstance.courseAccounting, 'reloadItems');
        replaceMyEquipment.mockReturnValue(throwError(() => new Error('boom')));
        backpack().equipmentSave.emit(request);

        expect(reloadItems).toHaveBeenCalled();
        const result = fixture.componentInstance.backpackSaveResult();
        expect(result).toMatchObject({ id: 7, courseId: 'course-1', accepted: false });
        expect(result?.errorKey).toEqual(expect.any(String));
      });
    });

    it('shows equipped items in the backpack badge independently of pending items', () => {
      const backpack = fixture.debugElement.query(By.directive(ChallengeIntroBackpackComponent))
        .componentInstance as ChallengeIntroBackpackComponent;
      const trigger = root().querySelector<HTMLElement>('[data-testid="intro-backpack"]')!;

      backpack.pendingCountChange.emit(4);
      backpack.equippedCountChange.emit(0);
      fixture.detectChanges();
      expect(trigger.classList.contains('trigger-ready')).toBe(true);
      expect(trigger.querySelector('.trigger-count')).toBeNull();

      backpack.pendingCountChange.emit(0);
      backpack.equippedCountChange.emit(2);
      fixture.detectChanges();
      expect(trigger.classList.contains('trigger-ready')).toBe(false);
      expect(trigger.querySelector('.trigger-count')?.textContent?.trim()).toBe('2');
    });

    it('does not offer the badges here', () => {
      expect(root().textContent).not.toContain('Mis insignias');
    });
  });

  describe('statement', () => {
    it('shows the challenge title as the page heading', () => {
      expect(root().querySelector('generic-title')?.textContent).toContain('Búsqueda binaria');
    });

    it('renders the HTML statement the professor wrote', () => {
      const statement = root().querySelector('app-challenge-description')!;
      expect(statement.querySelector('strong')?.textContent).toBe('arreglo ordenado');
    });

    it('never runs a script hidden in the statement', () => {
      setIntro({
        description: '<p>Hola</p><img src="x" onerror="alert(1)"><script>alert(2)</script>',
      });
      const statement = root().querySelector('app-challenge-description')!;
      expect(statement.innerHTML).not.toContain('onerror');
      expect(statement.innerHTML).not.toContain('<script');
      expect(statement.textContent).toContain('Hola');
    });

    it('turns a plain text statement into readable paragraphs', () => {
      setIntro({ description: 'Primera línea\n\nSegunda línea' });
      expect(root().querySelector('app-challenge-description')?.textContent).toContain(
        'Segunda línea',
      );
    });

    it('says so when the professor wrote no statement', () => {
      setIntro({ description: '   ' });
      expect(root().querySelector('app-challenge-description')).toBeNull();
      expect(root().textContent).toContain('no escribió una consigna');
    });

    it('falls back on the practical statement when the Motor has no description', () => {
      practicalStatement.set('# Calculator\n\nImplement **sum**.');
      setIntro({ description: null });
      const statement = root().querySelector('[data-testid="practical-statement"]')!;
      expect(statement.textContent).toContain('Implement');
      expect(root().textContent).not.toContain('no escribió una consigna');
    });

    it('does not read the practical statement when the Motor description exists', () => {
      practicalStatement.set('README');
      expect(root().querySelector('app-challenge-description')?.textContent).not.toContain(
        'README',
      );
      expect(practicalChallengeId).not.toHaveBeenCalledWith('challenge-1');
    });

    it('renders the practical statement as Markdown for a Markdown type, without internal sections', () => {
      practicalStatement.set(
        [
          '# Calculator',
          '',
          'Implement **sum**.',
          '',
          '## Generator notes',
          '',
          'Secret generator hint.',
          '',
          '## Examples',
          '',
          'sum(1, 2) = 3',
          '',
          '<!-- internal:start -->',
          'Maintainer only text.',
          '<!-- internal:end -->',
        ].join('\n'),
      );
      setIntro({ description: null });
      const statement = root().querySelector('[data-testid="practical-statement"]')!;
      expect(statement.textContent).toContain('Implement');
      expect(statement.textContent).toContain('Examples');
      expect(statement.textContent).not.toContain('Secret generator hint');
      expect(statement.textContent).not.toContain('Maintainer only text');
      expect(statement.textContent).not.toContain('internal:start');
    });

    it('shows the practical statement as typed, still without internal sections, for a text type', () => {
      practicalType.set('OTHER');
      practicalStatement.set('Solve it.\n\n## Internal\n\nHidden.\n\n## Output\n\nA number.');
      setIntro({ description: null });
      const statement = root().querySelector('p[data-testid="practical-statement"]')!;
      expect(statement.textContent).toContain('Solve it.');
      expect(statement.textContent).toContain('A number.');
      expect(statement.textContent).not.toContain('Hidden');
    });

    it('does not request Practical for a theoretical challenge with an empty description', () => {
      setIntro({ type: 'THEORETICAL', description: '' });
      expect(practicalChallengeId).not.toHaveBeenCalledWith('challenge-1');
      expect(root().textContent).toContain('no escribió una consigna');
    });

    it('treats an empty paragraph as no Motor description and falls back on Practical', () => {
      practicalStatement.set('Implement sum.');
      setIntro({ description: '<p></p>' });
      expect(practicalChallengeId).toHaveBeenCalledWith('challenge-1');
      expect(root().querySelector('[data-testid="practical-statement"]')?.textContent).toContain(
        'Implement sum.',
      );
    });

    it('says there is no statement when Practical has only internal sections or nothing', () => {
      practicalStatement.set('## Generator\n\nOnly internal notes.');
      setIntro({ description: null });
      expect(root().querySelector('[data-testid="practical-statement"]')).toBeNull();
      expect(root().textContent).toContain('no escribió una consigna');
    });

    it('says the statement could not be read, not that there is none, when Practical fails', () => {
      practicalError.set(new Error('boom'));
      setIntro({ description: null });
      expect(root().querySelector('[data-testid="statement-error"]')).not.toBeNull();
      expect(root().textContent).not.toContain('no escribió una consigna');
    });

    it('reads the practical statement again from the retry of that error', () => {
      practicalError.set(new Error('boom'));
      setIntro({ description: null });
      root().querySelector<HTMLButtonElement>('[data-testid="statement-error"] button')!.click();
      expect(practicalReload).toHaveBeenCalledTimes(1);
      expect(reload).not.toHaveBeenCalled();
    });

    it('announces the loading statement as a busy status with a text skeleton', () => {
      practicalLoading.set(true);
      setIntro({ description: null });
      const loading = root().querySelector('[data-testid="statement-loading"]')!;
      expect(loading.getAttribute('aria-busy')).toBe('true');
      expect(loading.querySelector('[role="status"]')?.textContent).toContain(
        'Cargando la consigna',
      );
    });

    it('does not trim the Motor description before rendering it', () => {
      setIntro({ description: '    indented code\n\nafter' });
      expect(root().querySelector('app-challenge-description pre')).not.toBeNull();
    });

    it('does not claim there is no statement while the practical one is loading', () => {
      practicalLoading.set(true);
      setIntro({ description: null });
      expect(root().textContent).not.toContain('no escribió una consigna');
    });

    it('labels the type and the difficulty', () => {
      const badges = root().querySelector('.badges')!.textContent;
      expect(badges).toContain('Práctico');
      expect(badges).toContain('Medio');
    });

    it('labels a theoretical challenge as theoretical', () => {
      setIntro({ type: 'THEORETICAL' });
      expect(root().querySelector('.badges')!.textContent).toContain('Teórico');
    });

    it('never claims whether the challenge is mandatory: that belongs to the roadmap node', () => {
      const badges = root().querySelector('.badges')!.textContent;
      expect(badges).not.toContain('Obligatorio');
      expect(badges).not.toContain('Optativo');
      expect(root().querySelectorAll('.badges generic-badge')).toHaveLength(2);
    });

    it('offers a way back to the course', () => {
      expect(page().backLink()).toBe('/courses/course-1/general');
    });

    it('returns to the list it came from, with its unit and fragment unescaped', () => {
      const origin = '/courses/course-1/general?sectionId=unit-1#section-unit-1';
      fixture.componentRef.setInput('returnUrl', origin);
      fixture.detectChanges();

      const back = page().backLink();

      // A tree, not a string: as a command, `routerLink` would escape `?` and `#` into the path.
      expect(back).toBeInstanceOf(UrlTree);
      expect(TestBed.inject(Router).serializeUrl(back as UrlTree)).toBe(origin);
    });
  });

  describe('rules', () => {
    it('lists the attempts, time, threshold and rewards', () => {
      expect(fact('attempts')).toBe('3');
      expect(fact('time')).toBe('45 min');
      expect(fact('threshold')).toBe('Más de 60 puntos');
      expect(fact('xp')).toBe('+120 XP');
      expect(fact('coins')).toBe('+15 monedas');
    });

    it('shows only the total while the history is not read, never a made-up zero', () => {
      expect(page().historyReady()).toBe(false);
      expect(fact('attempts')).toBe('3');
      expect(fact('attempts')).not.toContain('usados');
    });

    it('says zero used once the history confirms the challenge was never attempted', () => {
      setHistory([]);
      expect(page().historyReady()).toBe(true);
      expect(fact('attempts')).toBe('0 de 3');
    });

    it('counts the used attempts of this challenge only, not of the others', () => {
      setHistory([
        own({ challengeId: 'other-challenge' }, ['FAILED', 'FAILED']),
        own({}, ['COMPLETED']),
      ]);
      expect(fact('attempts')).toBe('1 de 3');
    });

    it('never blocks the start while the history is not read', () => {
      setIntro({ retries: 0 });
      expect(page().exhausted()).toBe(false);
      expect(startButton().disabled).toBe(false);
    });

    it('allows a challenge with no free attempts: every attempt spends a life', () => {
      setIntro({ retries: 0 });
      setHistory([]);
      expect(page().exhausted()).toBe(false);
      expect(startButton().disabled).toBe(false);
      expect(fact('attempts')).toBe('0');
    });

    it('updates the count when the history arrives after the challenge', () => {
      expect(fact('attempts')).toBe('3');
      setHistory([own({}, ['FAILED'])]);
      expect(fact('attempts')).toBe('1 de 3');
    });

    it('counts the used attempts in this course', () => {
      setHistory([own({}, ['COMPLETED', 'FAILED'])]);
      expect(fact('attempts')).toBe('2 de 3');
    });

    it('reads unlimited attempts and no time limit in words', () => {
      setIntro({ retries: null, timeLimitMinutes: null });
      expect(fact('attempts')).toBe('Sin límite');
      expect(fact('time')).toBe('Sin límite de tiempo');
    });

    it('uses the node free attempts instead of the challenge value', () => {
      fixture.componentRef.setInput('nodeAllowedRetries', '0');
      fixture.detectChanges();
      setHistory([]);

      expect(page().effectiveRetries()).toBe(0);
      expect(fact('attempts')).toBe('0');
      expect(startButton().disabled).toBe(false);
    });

    it('prefers the gate allowedRetries budget over the route override and challenge value', () => {
      fixture.componentRef.setInput('nodeAllowedRetries', '2');
      gateAnswer.next({
        eligible: true,
        reason: null,
        challengeId: 'challenge-1',
        attemptType: 'EXAM',
        aiAllowed: false,
        allowedRetries: 0,
      });
      fixture.detectChanges();
      setHistory([]);

      expect(page().effectiveRetries()).toBe(0);
      expect(fact('attempts')).toBe('0');
    });

    it('uses the node time limit and items instead of the challenge value', () => {
      fixture.componentRef.setInput('nodeTimeLimitMinutes', '20');
      fixture.componentRef.setInput('itemEffects', '');
      fixture.componentRef.setInput('nodeUsesAi', 'true');
      fixture.detectChanges();

      expect(fact('time')).toBe('20 min');
      expect(root().querySelector('[data-helper="items"]')).toBeNull();
      expect(root().querySelector('[data-helper="llm"]')).not.toBeNull();
    });

    describe('AI line', () => {
      const helper = (): string | null =>
        root().querySelector('[data-helper="llm"]')?.textContent?.trim() ?? null;

      it('keeps the generic line when the challenge allows AI and the node sets no level', () => {
        setIntro({ llmAllowed: true });
        expect(helper()).toBe('Podés usar el asistente de IA.');
      });

      it.each([
        ['TUTOR', undefined, 'tutor de IA'],
        [undefined, undefined, 'tutor de IA'],
        ['AGENT', 'ASSISTED', 'asistente de IA, que responde consultas'],
        ['AGENT', 'AGENTIC', 'agente de IA'],
      ])('names the node level (%s / %s)', (mode, level, text) => {
        fixture.componentRef.setInput('nodeUsesAi', 'true');
        if (mode) fixture.componentRef.setInput('nodeAiMode', mode);
        if (level) fixture.componentRef.setInput('nodeAgentLevel', level);
        fixture.detectChanges();
        expect(helper()).toContain(text);
      });

      it('shows no AI line when the node turns the AI off', () => {
        setIntro({ llmAllowed: true });
        fixture.componentRef.setInput('nodeUsesAi', 'false');
        fixture.detectChanges();
        expect(helper()).toBeNull();
      });

      it.each([ChallengeType.SqlQuery, ChallengeType.CodeCompletion, ChallengeType.BugHunting])(
        'does not promise AI on a %s challenge, whose attempt has no tutor or assistant',
        type => {
          fixture.componentRef.setInput('nodeUsesAi', 'true');
          fixture.componentRef.setInput('nodeAiMode', 'AGENT');
          fixture.componentRef.setInput('nodeAgentLevel', 'ASSISTED');
          fixture.detectChanges();
          setKind(type);
          expect(helper()).toBeNull();
        },
      );

      it('keeps the AI line for another practical challenge kind', () => {
        fixture.componentRef.setInput('nodeUsesAi', 'true');
        fixture.detectChanges();
        setKind(ChallengeType.AlgorithmsWithAutomaticTests);
        expect(helper()).toContain('tutor de IA');
      });

      it('waits for the challenge kind before showing the line', () => {
        fixture.componentRef.setInput('nodeUsesAi', 'true');
        fixture.detectChanges();
        setKind(undefined, true);
        expect(helper()).toBeNull();
      });
    });

    it('reads a node time limit of zero as no limit, not as the challenge value', () => {
      fixture.componentRef.setInput('nodeTimeLimitMinutes', '0');
      fixture.detectChanges();

      expect(fact('time')).toBe('Sin límite de tiempo');
    });

    it('explains a recovery node without the normal free-attempt copy', () => {
      fixture.componentRef.setInput('livesPolicy', 'RECOVERY');
      fixture.detectChanges();
      setHistory([]);

      expect(fact('attempts')).toBe('Se abre sin vidas; al aprobar recupera una vida');
      expect(startButton().disabled).toBe(false);
    });

    it('uses the node difficulty key for the badge', () => {
      fixture.componentRef.setInput('nodeDifficulty', 'easy');
      fixture.detectChanges();

      expect(root().querySelector('.badges')!.textContent).toContain('Fácil');
    });

    it('keeps the challenge values when the node sets no overrides', () => {
      expect(page().effectiveRetries()).toBe(3);
      expect(fact('time')).toBe('45 min');
      expect(root().querySelector('[data-helper="items"]')).not.toBeNull();
      expect(root().querySelector('[data-helper="llm"]')).toBeNull();
    });

    it('says when the threshold itself passes', () => {
      setIntro({ thresholdInclusive: true });
      expect(fact('threshold')).toBe('60 puntos o más');
    });

    it('leaves out the rules the challenge does not define', () => {
      setIntro({ approvalThreshold: null, xp: null, coins: null });
      expect(
        page()
          .facts()
          .map(item => item.key),
      ).toEqual(['attempts', 'time']);
    });

    it('shows the deadline when there is one', () => {
      setIntro({ dueDate: '2026-11-30T23:59:00' });
      expect(fact('due')).not.toBe('');
      expect(fact('due')).toContain('2026');
    });

    it('says which helpers the attempt allows', () => {
      expect(root().querySelector('[data-helper="items"]')).not.toBeNull();
      expect(root().querySelector('[data-helper="llm"]')).toBeNull();
      setIntro({ llmAllowed: true, itemsAllowed: false });
      expect(root().querySelector('[data-helper="llm"]')).not.toBeNull();
      expect(root().querySelector('[data-helper="items"]')).toBeNull();
    });
  });

  describe('audience', () => {
    const notice = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="not-enabled"]');
    const startButton = (): HTMLButtonElement =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button.start')!;

    it('says the challenge is not enabled and blocks the start when the student is out of the audience', () => {
      setIntro({ type: 'THEORETICAL' });
      audienceEligibility.set({ eligible: false, reason: 'NOT_IN_AUDIENCE' });
      fixture.detectChanges();

      expect(notice()).not.toBeNull();
      expect(startButton().disabled).toBe(true);
    });

    it('lets the student start when the audience admits them', () => {
      setIntro({ type: 'THEORETICAL' });
      audienceEligibility.set({ eligible: true, reason: null });
      fixture.detectChanges();

      expect(notice()).toBeNull();
    });

    it('blocks nothing when the eligibility read failed', () => {
      setIntro({ type: 'THEORETICAL' });
      audienceEligibility.set(undefined);
      fixture.detectChanges();

      expect(notice()).toBeNull();
      expect(startButton().disabled).toBe(false);
      startButton().click();
      expect(open).toHaveBeenCalledOnce();
    });

    it('says the same when the Motor refuses the start as outside the audience', () => {
      setIntro({ type: 'THEORETICAL' });
      refusedStart.set({ challengeId: 'challenge-1' });
      fixture.detectChanges();

      expect(notice()).not.toBeNull();
    });

    it('forgets a refusal told in an earlier visit when the page opens', () => {
      expect(clearNotAvailable).toHaveBeenCalled();
    });

    it('ignores a refused start of another challenge', () => {
      setIntro({ type: 'THEORETICAL' });
      refusedStart.set({ challengeId: 'challenge-other' });
      fixture.detectChanges();

      expect(notice()).toBeNull();
    });
  });

  describe('start', () => {
    it('opens the attempt exactly as the roadmap node did', () => {
      startButton().click();

      const { entering, introRules, introStatement, ...command } = open.mock.calls[0][0];
      expect(command).toEqual({
        courseId: 'course-1',
        nodeId: 'node-1',
        challengeId: 'challenge-1',
        nodeType: 'practical-challenge',
        sectionId: 'unit-1',
        livesPolicy: 'STANDARD',
        itemsAllowed: true,
        silentRefusal: true,
      });
      expect(entering).toBeTypeOf('function');
      expect(introStatement).toBe(INTRO.description);
      expect(introRules).toEqual({
        retries: 3,
        timeLimitMinutes: 45,
        used: null,
        isExam: false,
        livesPolicy: 'STANDARD',
        itemsAllowed: true,
        llmAllowed: false,
      });
    });

    it('passes on the item effects the node allows, and none when it allows none', () => {
      fixture.componentRef.setInput('itemEffects', 'ABSORB_FAILURE,BOOST_XP');
      fixture.detectChanges();
      startButton().click();
      expect(open.mock.calls[0][0].allowedItemEffects).toEqual(['ABSORB_FAILURE', 'BOOST_XP']);
    });

    it('passes whether the challenge takes items, so the entry question does not read the intro again', () => {
      setIntro({ itemsAllowed: false });
      startButton().click();
      expect(open.mock.calls[0][0].itemsAllowed).toBe(false);
    });

    it('reads an empty item effects value as a node that allows no item', () => {
      fixture.componentRef.setInput('itemEffects', '');
      fixture.detectChanges();
      startButton().click();
      expect(open.mock.calls[0][0].allowedItemEffects).toEqual([]);
    });

    it('drops a lives policy it does not know', () => {
      fixture.componentRef.setInput('livesPolicy', 'HACKED');
      fixture.detectChanges();
      startButton().click();

      expect(open.mock.calls[0][0].livesPolicy).toBeUndefined();
    });

    it('says "Empezar desafío" for a new attempt', () => {
      expect(startButton().textContent).toContain('Empezar desafío');
    });

    it('offers to resume an attempt that is still running', () => {
      setHistory([own({}, ['STARTED'])]);
      expect(page().running()).toBe(true);
      expect(startButton().textContent).toContain('Continuar intento');
      expect(startButton().disabled).toBe(false);
    });

    it('keeps a normal challenge open when the free attempts are spent, warning the next one risks a life', () => {
      setHistory([own({}, ['FAILED', 'FAILED', 'FAILED'])]);

      expect(page().attemptsLeft()).toBe(1);
      expect(page().exhausted()).toBe(false);
      expect(page().risksLife()).toBe(true);
      expect(startButton().disabled).toBe(false);
      expect(root().textContent).toContain('Intentos que no consumen vidas');
      expect(root().textContent).toContain('Tu próximo intento arriesga una vida');
      expect(fact('attempts')).toBe('Ya los usaste');
      startButton().click();
      expect(open).toHaveBeenCalledTimes(1);
    });

    it('derives the life warning from the retry series, not from the reported attempts_left', () => {
      setHistory([own({ attemptsLeft: 0 }, ['FAILED'])]);
      expect(page().attemptsUsed()).toBe(1);
      expect(page().attemptsLeft()).toBe(3);
      expect(page().risksLife()).toBe(false);

      setHistory([own({ attemptsLeft: 5 }, ['FAILED', 'FAILED', 'FAILED'])]);
      expect(page().attemptsUsed()).toBe(3);
      expect(page().attemptsLeft()).toBe(1);
      expect(page().risksLife()).toBe(true);
    });

    it('never exhausts a normal challenge, even after the budget is spent', () => {
      setIntro({ retries: 2 });
      setHistory([own({ attemptsLeft: 0 }, ['FAILED', 'FAILED', 'FAILED'])]);

      expect(page().attemptsLeft()).toBe(0);
      expect(page().exhausted()).toBe(false);
      expect(startButton().disabled).toBe(false);
      expect(root().textContent).not.toContain('Ya usaste todos los intentos');
    });

    it('uses the node attempt override to decide the life risk', () => {
      fixture.componentRef.setInput('nodeAllowedRetries', '1');
      fixture.detectChanges();
      setHistory([own({ attemptsLeft: 5 }, ['FAILED'])]);

      expect(page().attemptsLeft()).toBe(1);
      expect(page().risksLife()).toBe(true);
      expect(startButton().disabled).toBe(false);
    });

    it('does not warn about a life while the history is still unknown', () => {
      setIntro({ retries: 0 });

      expect(page().historyReady()).toBe(false);
      expect(page().risksLife()).toBe(false);
      expect(root().textContent).not.toContain('Tu próximo intento arriesga una vida');
    });

    it('uses the attempt kind the gate reports over the node policy copy', async () => {
      gateAnswer.next({
        eligible: true,
        reason: null,
        challengeId: 'challenge-1',
        attemptType: 'LIVES',
        aiAllowed: true,
      });
      await fixture.whenStable();
      fixture.detectChanges();
      setHistory([own({ attemptsLeft: 0 }, ['FAILED', 'FAILED', 'FAILED'])]);

      expect(page().risksLife()).toBe(false);
      expect(startButton().disabled).toBe(false);
      expect(root().textContent).not.toContain('Tu próximo intento arriesga una vida');
    });

    it('does not warn about a life on an approved challenge, whose repeat costs nothing', () => {
      setHistory([
        own({ attemptsLeft: 0, verdict: 'PASSED', status: 'COMPLETED' }, [
          'FAILED',
          'FAILED',
          'COMPLETED',
        ]),
      ]);

      expect(page().alreadyPassed()).toBe(true);
      expect(page().risksLife()).toBe(false);
      expect(startButton().disabled).toBe(false);
    });

    it.each(['SUBMITTED', 'EVALUATING', 'PENDING_MANUAL'] as const)(
      'waits for the correction (%s) instead of offering a new attempt',
      status => {
        setHistory([
          own({ attemptsLeft: 0, pendingCorrection: null }, ['FAILED', 'FAILED', status]),
        ]);

        expect(page().awaitingCorrection()).toBe(true);
        expect(page().risksLife()).toBe(false);
        expect(startButton().disabled).toBe(true);
        expect(root().textContent).toContain('Tu entrega está pendiente de corrección');
        startButton().click();
        expect(open).not.toHaveBeenCalled();
      },
    );

    it('trusts the gradebook pendingCorrection flag over the attempt list', () => {
      setHistory([own({ attemptsLeft: 0, pendingCorrection: true })]);

      expect(page().awaitingCorrection()).toBe(true);
      expect(startButton().disabled).toBe(true);
    });

    it('does not let a false gradebook flag hide an attempt waiting for correction', () => {
      setHistory([own({ pendingCorrection: false }, ['FAILED', 'SUBMITTED'])]);

      expect(page().awaitingCorrection()).toBe(true);
      expect(page().correctionBlocksStart()).toBe(true);
      expect(startButton().disabled).toBe(true);
      expect(root().textContent).toContain('Tu entrega está pendiente de corrección');
    });

    it('resumes the running attempt even when an older delivery waits for correction', () => {
      setHistory([own({ pendingCorrection: true }, ['SUBMITTED', 'STARTED'])]);

      expect(page().awaitingCorrection()).toBe(true);
      expect(page().running()).toBe(true);
      expect(page().correctionBlocksStart()).toBe(false);
      expect(startButton().disabled).toBe(false);
      startButton().click();
      expect(open).toHaveBeenCalledTimes(1);
    });

    it('treats a completed challenge as approved even without a verdict', () => {
      setHistory([
        own({ attemptsLeft: 0, status: 'COMPLETED', verdict: null }, [
          'FAILED',
          'FAILED',
          'COMPLETED',
        ]),
      ]);

      expect(page().alreadyPassed()).toBe(true);
      expect(page().risksLife()).toBe(false);
    });

    it('blocks a normal challenge only when the gate reports no free lives', async () => {
      gateAnswer.next({
        eligible: false,
        reason: 'no_lives',
        challengeId: 'challenge-1',
        attemptType: 'NORMAL',
        aiAllowed: false,
      });
      await fixture.whenStable();
      fixture.detectChanges();
      setHistory([own({ attemptsLeft: 0 }, ['FAILED', 'FAILED', 'FAILED'])]);

      expect(page().gateRefusal()).toBe('No te quedan vidas libres.');
      expect(startButton().disabled).toBe(true);
      startButton().click();
      expect(open).not.toHaveBeenCalled();
    });

    it('never exhausts a recovery node, which is not numbered', () => {
      fixture.componentRef.setInput('livesPolicy', 'RECOVERY');
      fixture.detectChanges();
      setHistory([own({ attemptsLeft: 0 }, ['FAILED', 'FAILED', 'FAILED'])]);

      expect(page().exhausted()).toBe(false);
      expect(page().risksLife()).toBe(false);
      expect(startButton().disabled).toBe(false);
    });

    it('blocks an exam when every attempt is used: it never pays with a life', () => {
      fixture.componentRef.setInput('nodeType', 'boss');
      fixture.detectChanges();
      setHistory([own({ attemptsLeft: 0 }, ['FAILED', 'FAILED', 'FAILED', 'FAILED'])]);
      expect(page().exhausted()).toBe(true);
      expect(page().risksLife()).toBe(false);
      expect(startButton().disabled).toBe(true);
      expect(root().textContent).toContain('Ya usaste todos los intentos');
      startButton().click();
      expect(open).not.toHaveBeenCalled();
    });

    it('counts exam attempts when the Motor does not report the ones left', () => {
      fixture.componentRef.setInput('nodeType', 'boss');
      fixture.detectChanges();
      setIntro({ retries: 2 });
      setHistory([own({ attemptsLeft: null }, ['FAILED', 'FAILED', 'FAILED'])]);
      expect(page().exhausted()).toBe(true);
    });

    it('uses the gate exam kind over the node type in the route', async () => {
      gateAnswer.next({
        eligible: true,
        reason: null,
        challengeId: 'challenge-1',
        attemptType: 'EXAM',
        aiAllowed: false,
      });
      await fixture.whenStable();
      fixture.detectChanges();
      setHistory([own({ attemptsLeft: 0 }, ['FAILED', 'FAILED', 'FAILED', 'FAILED'])]);

      expect(page().exhausted()).toBe(true);
      expect(startButton().disabled).toBe(true);
    });

    it('uses the node exam allowance over the challenge attempt count', () => {
      fixture.componentRef.setInput('nodeType', 'boss');
      fixture.componentRef.setInput('nodeAllowedRetries', '0');
      fixture.detectChanges();
      // The challenge gradebook still reports attempts left: the node's 0 override is the truth.
      setHistory([own({ attemptsLeft: 5 }, ['FAILED'])]);

      expect(page().exhausted()).toBe(true);
      expect(startButton().disabled).toBe(true);
    });

    it('never blocks a challenge with unlimited attempts', () => {
      setIntro({ retries: null });
      setHistory([own({}, ['FAILED', 'FAILED', 'FAILED', 'FAILED'])]);
      expect(page().exhausted()).toBe(false);
      expect(page().risksLife()).toBe(false);
    });

    it('lets a running attempt resume even with no attempts left', () => {
      setHistory([own({ attemptsLeft: 0 }, ['FAILED', 'FAILED', 'STARTED'])]);
      expect(page().exhausted()).toBe(false);
      expect(page().risksLife()).toBe(false);
      expect(startButton().disabled).toBe(false);
    });

    it('cannot start without the node it was opened from', () => {
      fixture.componentRef.setInput('nodeId', undefined);
      fixture.detectChanges();
      expect(page().canStart()).toBe(false);
      expect(startButton().disabled).toBe(true);
      expect(root().textContent).toContain('Abrí el desafío desde el mapa');
    });

    it('offers a visible way to the course map when the route misses the node', () => {
      fixture.componentRef.setInput('nodeId', undefined);
      fixture.detectChanges();

      const map = root().querySelector<HTMLAnchorElement>('[data-intro-map]');
      expect(map).not.toBeNull();
      expect(map?.closest('.actions')).not.toBeNull();
      expect(map?.textContent).toContain('Ir al mapa del curso');
      expect(map?.getAttribute('href')).toBe('/courses/course-1/general');
    });

    it('does not offer the map link when the route carries the node context', () => {
      expect(root().querySelector('[data-intro-map]')).toBeNull();
    });

    it('says to open from the map instead of warning about a life when the route misses the node', () => {
      setIntro({ retries: 0 });
      setHistory([own({ attemptsLeft: 1 }, ['FAILED'])]);
      fixture.componentRef.setInput('nodeId', undefined);
      fixture.detectChanges();

      expect(page().risksLife()).toBe(true);
      expect(root().textContent).toContain('Abrí el desafío desde el mapa');
      expect(root().textContent).not.toContain('Tu próximo intento arriesga una vida');
    });

    it('cannot start with a node type it does not know', () => {
      fixture.componentRef.setInput('nodeType', 'reading');
      fixture.detectChanges();
      expect(page().canStart()).toBe(false);
    });

    it('never adds the exam flag to a regular challenge node', () => {
      startButton().click();
      expect(open.mock.calls[0][0]).not.toHaveProperty('isExam');
    });

    it.each([
      ['PRACTICAL', 'practical-challenge'],
      ['THEORETICAL', 'theoretical-challenge'],
    ] as const)(
      'opens an exam node of a %s challenge as an exam of that modality',
      (type, nodeType) => {
        setIntro({ type });
        fixture.componentRef.setInput('nodeType', 'boss');
        fixture.detectChanges();

        expect(page().isExam()).toBe(true);
        expect(page().canStart()).toBe(true);
        startButton().click();

        expect(open).toHaveBeenCalledWith(
          expect.objectContaining({ nodeType, isExam: true, nodeId: 'node-1' }),
        );
      },
    );

    it('never guesses the modality of an exam whose type the Motor did not send', () => {
      setIntro({ type: undefined });
      fixture.componentRef.setInput('nodeType', 'boss');
      fixture.detectChanges();

      expect(page().attemptNodeType()).toBeNull();
      expect(page().canStart()).toBe(false);
      expect(startButton().disabled).toBe(true);
    });

    it('keeps an exam node closed while its introduction is still loading', () => {
      intro.set(undefined);
      fixture.componentRef.setInput('nodeType', 'boss');
      fixture.detectChanges();
      expect(page().canStart()).toBe(false);
      page().start();
      expect(open).not.toHaveBeenCalled();
    });

    it.each(['practical-challenge', 'theoretical-challenge'])(
      'keeps the type a %s node carries, whatever the introduction says',
      nodeType => {
        setIntro({ type: 'PRACTICAL' });
        fixture.componentRef.setInput('nodeType', nodeType);
        fixture.detectChanges();
        expect(page().attemptNodeType()).toBe(nodeType);
      },
    );

    it.each(['reading', 'video', '', 'BOSS'])('refuses a %s node', nodeType => {
      fixture.componentRef.setInput('nodeType', nodeType);
      fixture.detectChanges();
      expect(page().canStart()).toBe(false);
    });

    /** The student entered: the service runs what the page asked to record on entering. */
    const enterAttempt = (): void => {
      open.mock.calls[0][0].entering?.();
    };

    it('marks the lives only once the student really enters, never on the click alone', () => {
      startButton().click();
      expect(markAttemptOpened).not.toHaveBeenCalled();

      enterAttempt();
      expect(markAttemptOpened).toHaveBeenCalledTimes(1);
    });

    it('leaves the lives unknown: outside the roadmap the notice uses the ones it saw last', () => {
      startButton().click();
      enterAttempt();

      expect(markAttemptOpened).toHaveBeenCalledWith('course-1', 'unit-1', null);
    });

    it('marks the unit the node belongs to, so the notice returns the student there', () => {
      fixture.componentRef.setInput('sectionId', 'unit-7');
      fixture.detectChanges();
      startButton().click();
      enterAttempt();

      expect(markAttemptOpened.mock.calls[0][1]).toBe('unit-7');
    });

    it('marks an exam attempt too', () => {
      fixture.componentRef.setInput('nodeType', 'boss');
      fixture.detectChanges();
      startButton().click();
      enterAttempt();
      expect(markAttemptOpened).toHaveBeenCalledTimes(1);
    });

    it('marks nothing when the attempt cannot be opened', () => {
      fixture.componentRef.setInput('nodeId', undefined);
      fixture.detectChanges();
      page().start();
      setHistory([own({ attemptsLeft: 0 }, ['FAILED', 'FAILED', 'FAILED'])]);
      page().start();

      expect(markAttemptOpened).not.toHaveBeenCalled();
      expect(open).not.toHaveBeenCalled();
    });

    it('disables the button while the attempt is opening', () => {
      opening.set(true);
      fixture.detectChanges();
      expect(startButton().disabled).toBe(true);
      expect(startButton().getAttribute('aria-busy')).toBe('true');
      expect(startButton().textContent).toContain('Abriendo el desafío');
    });

    it('says it is opening while the entry is read, and goes back to its label after', () => {
      checkingEntry.set(true);
      fixture.detectChanges();
      expect(startButton().textContent).toContain('Abriendo el desafío');

      checkingEntry.set(false);
      fixture.detectChanges();
      expect(startButton().textContent).not.toContain('Abriendo el desafío');
    });
  });

  describe('entry with items', () => {
    const SHIELD: EntryItem = {
      itemInstanceId: 'item-1',
      itemName: 'Escudo',
      itemEffect: 'ABSORB_FAILURE',
      art: { kind: 'shield', tier: 2, variant: 'amber' },
    };
    const modal = (): ChallengeEntryConfirmComponent =>
      fixture.debugElement.query(By.directive(ChallengeEntryConfirmComponent))
        .componentInstance as ChallengeEntryConfirmComponent;
    const sent = (): OpenAttemptCommand => open.mock.calls[0][0];

    it('keeps the items question closed until the student starts', () => {
      expect(page().entryConfirmation()).toBeNull();
      expect(modal().open()).toBe(false);
    });

    it('asks with the items the challenge would reserve, for the attempt it started', () => {
      startButton().click();
      askFor(sent(), [SHIELD]);

      expect(page().entryConfirmation()?.command).toBe(sent());
      expect(modal().open()).toBe(true);
      expect(modal().items()).toEqual([SHIELD]);
      expect(modal().courseId()).toBe('course-1');
    });

    it('asks with no items when the inventory could not be read', () => {
      startButton().click();
      askFor(sent(), null);

      expect(modal().open()).toBe(true);
      expect(page().entryItems()).toEqual([]);
    });

    it('never shows a question another screen asked', () => {
      startButton().click();
      askFor({ ...sent(), nodeId: 'other-node' }, [SHIELD]);

      expect(page().entryConfirmation()).toBeNull();
      expect(modal().open()).toBe(false);
    });

    it('enters with the items when the student confirms', () => {
      startButton().click();
      askFor(sent(), [SHIELD]);

      modal().confirmed.emit();

      expect(confirmEntry).toHaveBeenCalledTimes(1);
      expect(cancelEntry).not.toHaveBeenCalled();
    });

    it('enters without the items when the student declines them, and reserves nothing', () => {
      startButton().click();
      askFor(sent(), [SHIELD]);

      modal().enteredWithoutItems.emit();

      expect(enterWithoutItems).toHaveBeenCalledTimes(1);
      expect(confirmEntry).not.toHaveBeenCalled();
      expect(cancelEntry).not.toHaveBeenCalled();
    });

    it('drops its own question when the student leaves for the inventory', () => {
      startButton().click();
      askFor(sent(), [SHIELD]);

      modal().cancelled.emit();

      expect(cancelEntry).toHaveBeenCalledWith(sent());
      expect(enterWithoutItems).not.toHaveBeenCalled();
    });

    it('does not confirm a question that is no longer open', () => {
      startButton().click();
      page().confirmEntry();
      expect(confirmEntry).not.toHaveBeenCalled();
    });

    it('has nothing to drop before the student starts', () => {
      page().cancelEntry();
      expect(cancelEntry).not.toHaveBeenCalled();
    });

    it('drops its question when the student leaves the page, so no challenge stays locked', () => {
      startButton().click();
      askFor(sent(), [SHIELD]);

      fixture.destroy();

      expect(cancelEntry).toHaveBeenCalledWith(sent());
    });

    it('asks again for the second start, with a fresh command', () => {
      startButton().click();
      page().cancelEntry();
      startButton().click();

      expect(open).toHaveBeenCalledTimes(2);
      expect(open.mock.calls[1][0]).not.toBe(open.mock.calls[0][0]);
    });

    it('refuses a second start while the entry is still being read', () => {
      startButton().click();
      // Before change detection runs (the real race: a double click lands here), the
      // DOM button is not disabled yet — only the guard in start() can stop it.
      startButton().click();

      // One read, one command: the second click must not overwrite askedEntry, or the
      // question the answer names would belong to no screen (no modal, uncancellable).
      expect(open).toHaveBeenCalledTimes(1);

      fixture.detectChanges();
      expect(startButton().disabled).toBe(true);
      expect(startButton().getAttribute('aria-busy')).toBe('true');

      askFor(open.mock.calls[0][0], [SHIELD]);
      expect(page().entryConfirmation()).not.toBeNull();
      expect(modal().open()).toBe(true);
    });
  });

  describe('states', () => {
    it('shows a loading state while the challenge is read', () => {
      intro.set(undefined);
      fixture.detectChanges();
      expect(page().state()).toBe('loading');
      expect(root().querySelector('[aria-busy="true"]')).not.toBeNull();
      expect(root().querySelector('.start')).toBeNull();
    });

    /** The error the auth interceptor rethrows for a problem+json answer: status in `problem`. */
    const apiError = (status: number): ApiError =>
      new ApiError(
        {
          type: 'about:blank',
          title: 'Error',
          status,
          detail: 'detail',
          instance: '/api/engine-challenge/courses/course-1/challenges/challenge-1/intro',
          requestId: 'request-1',
        },
        null,
      );
    /** The raw Angular error, for an answer without a problem+json body. */
    const httpError = (status: number): HttpErrorResponse =>
      new HttpErrorResponse({ status, url: '/api/engine-challenge/intro' });
    /** A resource error that carries the HTTP failure as its cause. */
    const wrapped = (cause: unknown): Error =>
      Object.assign(new Error('resource failed'), { cause });

    const showError = (error: unknown): void => {
      introError.set(error);
      fixture.detectChanges();
    };
    const retryButton = (): HTMLButtonElement | null =>
      root().querySelector<HTMLButtonElement>('app-error-state button');

    it('offers a retry when the read fails', () => {
      showError(apiError(503));
      expect(page().state()).toBe('error');
      expect(root().textContent).toContain('No pudimos cargar el desafío');
      retryButton()?.click();
      expect(reload).toHaveBeenCalled();
    });

    describe.each([
      ['an ApiError (problem+json, what the back sends)', apiError],
      ['an HttpErrorResponse (no problem body)', httpError],
      [
        'a resource error with the ApiError as cause',
        (status: number) => wrapped(apiError(status)),
      ],
      [
        'a resource error with the HttpErrorResponse as cause',
        (status: number) => wrapped(httpError(status)),
      ],
    ] as const)('read failed with %s', (_shape, make) => {
      it('says the challenge is not available on a 404, without a useless retry', () => {
        showError(make(404));
        expect(page().missing()).toBe(true);
        expect(root().textContent).toContain('Este desafío no está disponible');
        expect(retryButton()).toBeNull();
      });

      it('says the challenge is not available on a 403, without a useless retry', () => {
        showError(make(403));
        expect(page().missing()).toBe(true);
        expect(root().textContent).toContain('no esté disponible para vos');
        expect(retryButton()).toBeNull();
      });

      it.each([0, 400, 401, 409, 429, 500, 502, 503, 504])(
        'offers a retry on a %s, which may pass later',
        status => {
          showError(make(status));
          expect(page().missing()).toBe(false);
          expect(root().textContent).toContain('No pudimos cargar el desafío');
          expect(retryButton()).not.toBeNull();
        },
      );
    });

    it('reads the 404 of an ApiError from the problem, never from a top-level status', () => {
      const error = apiError(404);
      expect((error as unknown as { status?: number }).status).toBeUndefined();
      showError(error);
      expect(page().missing()).toBe(true);
    });

    it('offers a retry on an error without status', () => {
      showError(new Error('network'));
      expect(page().missing()).toBe(false);
      expect(retryButton()).not.toBeNull();
    });

    it('offers a retry on a plain object that only looks like an HTTP error', () => {
      showError({ status: 404 });
      expect(page().missing()).toBe(false);
      expect(retryButton()).not.toBeNull();
    });

    it('goes back to the retry when a 404 is followed by a failure that may pass', () => {
      showError(apiError(404));
      expect(retryButton()).toBeNull();
      showError(apiError(503));
      expect(page().missing()).toBe(false);
      expect(retryButton()).not.toBeNull();
    });

    it('titles the page with the generic name until the challenge is read', () => {
      intro.set(undefined);
      fixture.detectChanges();
      expect(root().querySelector('generic-title')?.textContent).toContain('Antes de empezar');
    });
  });

  describe('opened by address without its node (issue #2435)', () => {
    const NODE: Partial<Activity> = {
      id: 'node-7',
      type: 'theoretical-challenge',
      challengeId: 'challenge-1',
      livesPolicy: 'STANDARD',
      allowedRetries: 0,
    };

    /** The address names the challenge but not its node; the map read is let to answer. */
    const openByAddress = async (): Promise<void> => {
      fixture.componentRef.setInput('nodeId', undefined);
      fixture.componentRef.setInput('nodeType', undefined);
      fixture.componentRef.setInput('sectionId', undefined);
      fixture.componentRef.setInput('livesPolicy', undefined);
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };

    it('does not read the course map when the address names the node', () => {
      expect(getRoadmap).not.toHaveBeenCalled();
    });

    it('reads the course map on its own and says it is looking for the node', () => {
      mapRead = NEVER;
      fixture.componentRef.setInput('nodeId', undefined);
      fixture.detectChanges();

      // Read without a toast: the page explains the outcome itself.
      expect(getRoadmap).toHaveBeenCalledWith('course-1', undefined, { quiet: true });
      expect(page().locatingNode()).toBe(true);
      expect(root().textContent).toContain('Buscando este desafío en el mapa del curso');
      expect(root().textContent).not.toContain('Abrí el desafío desde el mapa');
      expect(startButton().disabled).toBe(true);
      expect(startButton().getAttribute('aria-busy')).toBe('true');
    });

    it('takes the parameters of the only node into the address, keeping the rest of it', async () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      fixture.componentRef.setInput('returnUrl', '/courses/course-1/general');
      mapWith([unit('unit-3', [NODE])]);
      await openByAddress();

      expect(navigate).toHaveBeenCalledTimes(1);
      const [commands, extras] = navigate.mock.calls[0];
      expect(commands).toEqual([]);
      expect(extras?.replaceUrl).toBe(true);
      // Merged: the way back and any other parameter stay, and the node's settings it does not
      // override go as null, so a partial copy left in the address is cleared.
      expect(extras?.queryParamsHandling).toBe('merge');
      expect(extras?.queryParams).toMatchObject({
        nodeId: 'node-7',
        nodeType: 'theoretical-challenge',
        sectionId: 'unit-3',
        livesPolicy: 'STANDARD',
        nodeAllowedRetries: 0,
        nodeTimeLimitMinutes: null,
        itemEffects: null,
      });
      expect(extras?.queryParams).not.toHaveProperty('returnUrl');
    });

    it('asks the gate for the found node, so a refusal says why it cannot start', async () => {
      vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      mapWith([unit('unit-3', [NODE])]);
      await openByAddress();
      // The router binds the node's parameters back into the page.
      fixture.componentRef.setInput('nodeId', 'node-7');
      fixture.componentRef.setInput('nodeType', 'theoretical-challenge');
      gateAnswer.next({ eligible: false, reason: 'no_lives' } as ChallengeEligibility);
      fixture.detectChanges();

      expect(eligibilityOf).toHaveBeenLastCalledWith('course-1', 'node-7');
      expect(root().textContent).toContain('No te quedan vidas libres.');
      expect(startButton().disabled).toBe(true);
    });

    it.each([
      ['no node opens it', [unit('unit-3', [{ ...NODE, challengeId: 'challenge-2' }])]],
      ['two nodes open it', [unit('unit-3', [NODE]), unit('unit-4', [{ ...NODE, id: 'node-8' }])]],
      ['its only node is hidden from students', [unit('unit-3', [{ ...NODE, available: false }])]],
    ])('sends to the map when %s', async (_case, sections) => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      mapWith(sections);
      await openByAddress();

      expect(navigate).not.toHaveBeenCalled();
      expect(page().locatingNode()).toBe(false);
      expect(root().textContent).toContain('Abrí el desafío desde el mapa');
    });

    it('sends to the map when the course map cannot be read, instead of waiting for it', async () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      mapRead = throwError(() => new HttpErrorResponse({ status: 409, statusText: 'Conflict' }));
      await openByAddress();

      expect(navigate).not.toHaveBeenCalled();
      expect(page().locatingNode()).toBe(false);
      expect(startButton().getAttribute('aria-busy')).not.toBe('true');
      expect(root().textContent).toContain('Abrí el desafío desde el mapa');
    });
  });
});

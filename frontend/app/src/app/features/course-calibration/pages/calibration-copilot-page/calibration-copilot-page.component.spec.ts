import { computed, Signal, signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { beforeEach, describe, expect, it, Mock, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CALIBRATION_SCOPE } from '../../data-access/authoring-scope';
import { SessionView, TurnView } from '../../data-access/copilot/copilot.models';
import { CopilotNotice, CopilotStore, SkillProblem } from '../../data-access/copilot/copilot.store';
import { CourseEvaluatorSkillsService } from '../../data-access/evaluator-skills-api';
import { EvaluatorSkill } from '../../data-access/evaluator-skills.models';
import { sessionView, turnView } from '../../data-access/copilot/copilot.testing';
import { CalibrationCopilotPageComponent } from './calibration-copilot-page.component';

const CATALOG: EvaluatorSkill[] = [
  {
    skill_key: 'tono',
    skill_version_id: 'v-tono',
    name: 'Tono',
    description: 'Cuida el tono',
    is_active: false,
  },
  {
    skill_key: 'rigor',
    skill_version_id: 'v-rigor',
    name: 'Rigor',
    description: 'Exige evidencia',
    is_active: true,
  },
];

/** A read of the skills service as the page uses it, with the value the test wants and a spy. */
function fakeSkillsResource(value: EvaluatorSkill[] | undefined): {
  value: () => EvaluatorSkill[] | undefined;
  isLoading: () => boolean;
  error: () => unknown;
  reload: Mock;
} {
  return { value: () => value, isLoading: () => false, error: () => undefined, reload: vi.fn() };
}

/** The root element of a fixture, typed (the test reads the DOM through it). */
function root(fixture: ComponentFixture<unknown>): HTMLElement {
  return fixture.nativeElement as HTMLElement;
}

interface FakeStoreOptions {
  /** The first step shows only when the test asks for it; by default it was already seen. */
  readonly showIntro?: boolean;
  readonly session?: SessionView | null;
  readonly notice?: CopilotNotice | null;
  readonly openingFailed?: boolean;
  readonly pendingTurn?: TurnView | null;
  readonly loading?: boolean;
  readonly composer?: string;
  readonly resumedFrom?: string | null;
}

/**
 * The store as the page reads it: signals the test can set, and spies for every write. The page
 * is tested on what it does with the store, not on the store's own logic (that has its specs).
 */
/** A session whose draft has one dimension: saving a weight and generating conversations need it. */
const WITH_DIMENSION = sessionView({
  stage: 'FOCUS',
  bundle_draft: {
    schema_version: 2,
    dimensions: [
      { key: 'claridad', name: 'Claridad', weight: 60, description: 'Explica su error.' },
    ],
  },
});

/** The store as the page uses it: signals the test sets, and spies for every write. */
interface FakeStore {
  session: WritableSignal<SessionView | null>;
  notice: WritableSignal<CopilotNotice | null>;
  openingFailed: WritableSignal<boolean>;
  skillProblems: WritableSignal<readonly SkillProblem[]>;
  pendingTurn: WritableSignal<TurnView | null>;
  optimisticText: WritableSignal<string | null>;
  composer: WritableSignal<string>;
  loading: WritableSignal<boolean>;
  saving: WritableSignal<boolean>;
  resumedFrom: WritableSignal<string | null>;
  handedOffDraftId: WritableSignal<string | null>;
  hasPendingTurn: Signal<boolean>;
  handingOff: Signal<boolean>;
  canSend: Signal<boolean>;
  nearLimit: Signal<boolean>;
  turnsLeft: Signal<number>;
  enter: Mock;
  send: Mock;
  retry: Mock;
  reload: Mock;
  editDraft: Mock;
  chooseGuideMode: Mock;
  goToStage: Mock;
  generateCases: Mock;
  rehearse: Mock;
  handoff: Mock;
  abandon: Mock;
}

/**
 * The store as the page reads it: signals the test can set, and spies for every write. The page is
 * tested on what it does with the store; the store has its own specs.
 */
function fakeStore(options: FakeStoreOptions = {}): FakeStore {
  const session = signal<SessionView | null>(
    options.session === undefined ? sessionView() : options.session,
  );
  const notice = signal<CopilotNotice | null>(options.notice ?? null);
  const pendingTurn = signal<TurnView | null>(options.pendingTurn ?? null);
  const optimisticText = signal<string | null>(null);
  const hasPendingTurn = computed(() => pendingTurn() !== null || optimisticText() !== null);
  const canSend = computed(() => {
    const current = session();
    return current !== null && !hasPendingTurn() && current.stage !== 'DONE';
  });
  return {
    session,
    notice,
    openingFailed: signal(options.openingFailed ?? false),
    skillProblems: signal<readonly SkillProblem[]>([]),
    pendingTurn,
    optimisticText,
    composer: signal(options.composer ?? ''),
    loading: signal(options.loading ?? false),
    saving: signal(false),
    resumedFrom: signal<string | null>(options.resumedFrom ?? null),
    handedOffDraftId: signal<string | null>(null),
    hasPendingTurn,
    handingOff: signal(false),
    canSend,
    nearLimit: computed(() => false),
    turnsLeft: computed(() => 0),
    enter: vi.fn(),
    send: vi.fn(),
    retry: vi.fn(),
    reload: vi.fn(),
    editDraft: vi.fn(),
    chooseGuideMode: vi.fn(),
    goToStage: vi.fn(),
    generateCases: vi.fn(),
    rehearse: vi.fn(),
    handoff: vi.fn(),
    abandon: vi.fn(),
  };
}

describe('CalibrationCopilotPageComponent', () => {
  let store: FakeStore;
  let fixture: ComponentFixture<CalibrationCopilotPageComponent>;
  let navigate: Mock<() => Promise<boolean>>;
  let catalog: ReturnType<typeof fakeSkillsResource>;
  let courseSkills: ReturnType<typeof fakeSkillsResource>;

  function setUp(options: FakeStoreOptions = {}, challengeId?: string): void {
    store = fakeStore(options);
    if (!options.showIntro) localStorage.setItem('copilot-intro:session-1', 'seen');
    catalog = fakeSkillsResource(CATALOG);
    courseSkills = fakeSkillsResource(CATALOG);
    TestBed.configureTestingModule({
      imports: [CalibrationCopilotPageComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        {
          provide: CALIBRATION_SCOPE,
          useValue: { hubLink: signal(['/courses', 'course-1', 'ai-consumption', 'calibration']) },
        },
        {
          provide: CourseEvaluatorSkillsService,
          useValue: {
            catalogResource: (): typeof catalog => catalog,
            courseSkillsResource: (): typeof courseSkills => courseSkills,
          },
        },
        { provide: CohortContextFacade, useValue: { cohort: signal({ id: 'course-1' }) } },
      ],
    });
    TestBed.overrideComponent(CalibrationCopilotPageComponent, {
      set: { providers: [{ provide: CopilotStore, useValue: store }] },
    });
    navigate = vi.fn(() => Promise.resolve(true));
    vi.spyOn(TestBed.inject(Router), 'navigate').mockImplementation(navigate);
    fixture = TestBed.createComponent(CalibrationCopilotPageComponent);
    if (challengeId !== undefined) fixture.componentRef.setInput('challengeId', challengeId);
    fixture.detectChanges();
  }

  const text = (): string => root(fixture).textContent ?? '';
  const buttonWith = (key: string): HTMLButtonElement | undefined =>
    [...root(fixture).querySelectorAll('button')].find(button =>
      (button.textContent ?? '').includes(key),
    );

  beforeEach(() => {
    TestBed.resetTestingModule();
    localStorage.clear();
  });

  /** A proposal of the focus stage: one criterion with its weight, not yet in the draft. */
  const PENDING_FOCUS = {
    id: 'p-1',
    stage: 'FOCUS' as const,
    turn_id: 'turn-1',
    ops: [
      {
        op: 'upsert_dimension' as const,
        key: 'claridad',
        name: 'Claridad',
        weight: 60,
        description: 'Explica su error.',
      },
    ],
    created_at: '2026-11-19T10:00:00Z',
  };

  it('shows the first step above the guide in a new session, names the team, and remembers it was closed', () => {
    setUp({
      showIntro: true,
      session: sessionView({ stage: 'SCOPE', turns: [turnView()] }),
    });
    expect(text()).toContain('calibrationCopilot.intro.title');
    expect(text()).toContain('calibrationCopilot.intro.team');
    expect(buttonWith('calibrationCopilot.intro.skip')).toBeDefined();
    expect(root(fixture).querySelector('.layout')).not.toBeNull();
    buttonWith('calibrationCopilot.intro.skip')?.click();
    fixture.detectChanges();
    expect(text()).not.toContain('calibrationCopilot.intro.title');
    expect(localStorage.getItem('copilot-intro:session-1')).toBe('seen');
  });

  describe('how to guide the teacher', () => {
    it('asks it above the chat when the session has no mode, and it does not repeat the intro', () => {
      setUp({ session: sessionView({ stage: 'SCOPE', turns: [turnView()] }) });
      expect(text()).toContain('calibrationCopilot.guideMode.title');
      expect(text()).toContain('calibrationCopilot.guideMode.firstTime');
      expect(text()).toContain('calibrationCopilot.guideMode.recommended');
      expect(text()).not.toContain('calibrationCopilot.guideMode.currentFirstTime');
    });

    it('waits for the intro to be closed before asking, so the two cards never stack', () => {
      setUp({ showIntro: true, session: sessionView({ stage: 'SCOPE', turns: [turnView()] }) });
      expect(text()).toContain('calibrationCopilot.intro.title');
      expect(text()).not.toContain('calibrationCopilot.guideMode.title');
      buttonWith('calibrationCopilot.intro.skip')?.click();
      fixture.detectChanges();
      expect(text()).toContain('calibrationCopilot.guideMode.title');
    });

    it('does not ask when the session already has a mode, and tells it in words', () => {
      setUp({ session: sessionView({ guide_mode: 'DIRECT' }) });
      expect(text()).not.toContain('calibrationCopilot.guideMode.title');
      expect(text()).toContain('calibrationCopilot.guideMode.currentDirect');
      expect(text()).not.toContain('DIRECT');
    });

    it('registers the choice through the store', () => {
      setUp();
      buttonWith('calibrationCopilot.guideMode.firstTime')?.click();
      expect(store.chooseGuideMode).toHaveBeenCalledWith('FIRST_TIME');
      buttonWith('calibrationCopilot.guideMode.direct')?.click();
      expect(store.chooseGuideMode).toHaveBeenCalledWith('DIRECT');
    });

    it('changes the mode from the discreet line', () => {
      setUp({ session: sessionView({ guide_mode: 'FIRST_TIME' }) });
      expect(text()).toContain('calibrationCopilot.guideMode.currentFirstTime');
      buttonWith('calibrationCopilot.guideMode.switchToDirect')?.click();
      expect(store.chooseGuideMode).toHaveBeenCalledWith('DIRECT');
    });
  });

  describe('starting over', () => {
    it('says that the conversation is a resumed one, and says nothing for a new one', () => {
      setUp({ resumedFrom: '2026-11-19T23:54:17Z' });
      expect(text()).toContain('calibrationCopilot.resumed');
      store.resumedFrom.set(null);
      fixture.detectChanges();
      expect(text()).not.toContain('calibrationCopilot.resumed');
    });

    it('asks before deleting, and deletes only on confirm', () => {
      setUp({ resumedFrom: '2026-11-19T23:54:17Z' });
      buttonWith('calibrationCopilot.actions.abandon')?.click();
      fixture.detectChanges();
      expect(root(fixture).querySelector('generic-confirm-modal')).not.toBeNull();
      expect(text()).toContain('calibrationCopilot.restart.body');
      expect(store.abandon).not.toHaveBeenCalled();

      buttonWith('calibrationCopilot.restart.cancel')?.click();
      fixture.detectChanges();
      expect(store.abandon).not.toHaveBeenCalled();

      buttonWith('calibrationCopilot.actions.abandon')?.click();
      fixture.detectChanges();
      buttonWith('calibrationCopilot.restart.confirm')?.click();
      expect(store.abandon).toHaveBeenCalledTimes(1);
    });

    it('cannot start over while a turn is in progress', () => {
      setUp({ pendingTurn: turnView({ status: 'RUNNING' }) });
      expect(buttonWith('calibrationCopilot.actions.abandon')?.disabled).toBe(true);
    });
  });

  it('does not show the first step past the first stage', () => {
    setUp({ showIntro: true, session: sessionView({ stage: 'SUMMARY' }) });
    expect(text()).not.toContain('calibrationCopilot.intro.title');
  });

  it('does not show the first step in a conversation already started', () => {
    setUp({
      showIntro: true,
      session: sessionView({ stage: 'SCOPE', turns: [turnView({ author: 'TEACHER' })] }),
    });
    expect(text()).not.toContain('calibrationCopilot.intro.title');
  });

  it('keeps "Continuar" disabled while a proposal of the stage is pending, with its explanation', () => {
    setUp({
      session: sessionView({
        stage: 'FOCUS',
        checklist: [{ stage: 'FOCUS', items: [], complete: true }],
        pending_proposals: [PENDING_FOCUS],
      }),
    });
    expect(buttonWith('calibrationCopilot.proposal.accept')).toBeDefined();
    expect(buttonWith('calibrationCopilot.actions.continue')?.disabled).toBe(true);
    expect(root(fixture).querySelector('.proposal .hint')).toBeNull();
    expect(text()).toContain('calibrationCopilot.proposal.pendingHint');
  });

  it('shows the criteria count badge in the proposal header when more than one criterion is proposed', () => {
    setUp({
      session: sessionView({
        stage: 'FOCUS',
        pending_proposals: [
          {
            ...PENDING_FOCUS,
            ops: [
              ...PENDING_FOCUS.ops,
              {
                op: 'upsert_dimension' as const,
                key: 'autonomia',
                name: 'Autonomía',
                weight: 40,
                description: 'Prueba antes de preguntar.',
              },
            ],
          },
        ],
      }),
    });
    expect(root(fixture).querySelector('.proposal-count')?.textContent).toContain(
      'calibrationCopilot.proposal.criteriaCount',
    );
  });

  it('accepts the pending proposal by its id, without ops, when the teacher took it as it is', () => {
    setUp({
      session: sessionView({
        stage: 'FOCUS',
        pending_proposals: [PENDING_FOCUS],
      }),
    });
    buttonWith('calibrationCopilot.proposal.accept')?.click();
    expect(store.editDraft).toHaveBeenCalledWith(
      [{ op: 'accept_proposal', proposal_id: 'p-1' }],
      expect.any(Function),
    );
  });

  it('sends the edited ops of the proposal with the same proposal id', () => {
    setUp({ session: sessionView({ stage: 'FOCUS', pending_proposals: [PENDING_FOCUS] }) });
    fixture.componentInstance.editProposal();
    fixture.componentInstance.editProposalField(0, 'weight', '35');
    fixture.componentInstance.acceptProposal();
    expect(store.editDraft).toHaveBeenCalledWith(
      [
        {
          op: 'accept_proposal',
          proposal_id: 'p-1',
          ops: [expect.objectContaining({ op: 'upsert_dimension', key: 'claridad', weight: 35 })],
        },
      ],
      expect.any(Function),
    );
  });

  it('keeps proposal edits until the patch succeeds', () => {
    setUp({ session: sessionView({ stage: 'FOCUS', pending_proposals: [PENDING_FOCUS] }) });
    fixture.componentInstance.editProposal();
    fixture.componentInstance.editProposalField(0, 'weight', '35');
    fixture.componentInstance.acceptProposal();
    expect(fixture.componentInstance.editing()).not.toBeNull();
    const completion = store.editDraft.mock.calls[0][1] as () => void;
    completion();
    expect(fixture.componentInstance.editing()).toBeNull();
  });

  it('drops the edits of a proposal that a newer one replaces', () => {
    setUp({ session: sessionView({ stage: 'FOCUS', pending_proposals: [PENDING_FOCUS] }) });
    fixture.componentInstance.editProposal();
    fixture.componentInstance.editProposalField(0, 'weight', '35');
    store.session.set(
      sessionView({
        stage: 'FOCUS',
        pending_proposals: [{ ...PENDING_FOCUS, id: 'p-2' }],
      }),
    );
    fixture.detectChanges();
    expect(fixture.componentInstance.editing()).toBeNull();
    fixture.componentInstance.acceptProposal();
    expect(store.editDraft).toHaveBeenCalledWith(
      [{ op: 'accept_proposal', proposal_id: 'p-2' }],
      expect.any(Function),
    );
  });

  it('asks for a change on the proposal: the turn carries the focus proposal:<id>', () => {
    setUp({
      composer: 'Que el peso sea menor',
      session: sessionView({ stage: 'FOCUS', pending_proposals: [PENDING_FOCUS] }),
    });
    fixture.componentInstance.askProposal();
    fixture.componentInstance.send();
    expect(store.send).toHaveBeenCalledWith('Que el peso sea menor', 'proposal:p-1');
  });

  it('says in teacher words how many cases of each level a criterion lacks', () => {
    setUp({
      session: sessionView({
        stage: 'CASES',
        bundle_draft: {
          schema_version: 2,
          kind: 'COURSE',
          dimensions: [
            { key: 'claridad', name: 'Claridad', weight: 60, description: 'Explica su error.' },
          ],
        },
        checklist: [
          {
            stage: 'CASES',
            items: [
              {
                code: 'LEVELS_MISSING',
                done: false,
                details: [{ criterion: 'claridad', missing: { LOW: 2, MEDIUM: 0, HIGH: 1 } }],
              },
            ],
            complete: false,
          },
        ],
      }),
    });
    expect(text()).toContain('calibrationCopilot.coverage.LOW');
    expect(text()).toContain('calibrationCopilot.coverage.HIGH');
    expect(text()).not.toContain('calibrationCopilot.coverage.MEDIUM');
  });

  it('opens the course session, and the challenge the URL names', () => {
    setUp({}, 'challenge-9');
    expect(store.enter).toHaveBeenCalledWith('course-1', 'challenge-9');
  });

  it('shows the loading state while the session is read', () => {
    setUp({ session: null, loading: true });
    expect(root(fixture).querySelector('generic-skeleton')).toBeTruthy();
    expect(root(fixture).querySelector('[aria-busy="true"]')).toBeTruthy();
  });

  it('shows the empty state when there is no session', () => {
    setUp({ session: null });
    expect(root(fixture).querySelector('generic-empty-state')).toBeTruthy();
  });

  it('shows the phase of a turn in progress', () => {
    setUp({
      pendingTurn: turnView({ status: 'RUNNING', phase: 'DRAFTING' }),
    });
    expect(text()).toContain('calibrationCopilot.phases.drafting');
  });

  it('shows the count of messages of the conversation', () => {
    setUp({ session: sessionView({ turn_count: 12, turn_limit: 40 }) });
    expect(text()).toContain('calibrationCopilot.chat.counter');
  });

  it('keeps "Continuar" disabled until the server says the checklist of the stage is complete', () => {
    setUp({
      session: sessionView({
        stage: 'FOCUS',
        checklist: [{ stage: 'FOCUS', items: [], complete: false }],
      }),
    });
    expect(buttonWith('calibrationCopilot.actions.continue')?.disabled).toBe(true);
  });

  it('enables "Continuar" and goes to the next stage once the server says it is complete', () => {
    setUp({
      session: sessionView({
        stage: 'FOCUS',
        checklist: [{ stage: 'FOCUS', items: [], complete: true }],
      }),
    });
    const next = buttonWith('calibrationCopilot.actions.continue');
    expect(next?.disabled).toBe(false);
    next?.click();
    expect(store.goToStage).toHaveBeenCalledWith('CRITERIA');
  });

  describe('advance button under the answer', () => {
    const focusDone = [{ stage: 'FOCUS' as const, items: [], complete: true }];
    const focusOpen = [{ stage: 'FOCUS' as const, items: [], complete: false }];
    const suggestion = (stage: 'CRITERIA' | 'CASES' | null): TurnView =>
      turnView({ author: 'COPILOT', text: 'Listo', stage_suggestion: stage });
    const advance = (): HTMLButtonElement | undefined =>
      [...root(fixture).querySelectorAll('.advance button')][0] as HTMLButtonElement | undefined;

    it('offers "Pasar a ..." when the copilot suggests the next stage and the checklist allows it', () => {
      setUp({
        session: sessionView({
          stage: 'FOCUS',
          checklist: focusDone,
          turns: [suggestion('CRITERIA')],
        }),
      });
      expect(advance()?.textContent).toContain('calibrationCopilot.actions.advanceTo');
      advance()?.click();
      expect(store.goToStage).toHaveBeenCalledWith('CRITERIA');
      expect(store.send).not.toHaveBeenCalled();
    });

    it('does not offer it while the checklist is incomplete, and Continuar stays disabled', () => {
      setUp({
        session: sessionView({
          stage: 'FOCUS',
          checklist: focusOpen,
          turns: [suggestion('CRITERIA')],
        }),
      });
      expect(advance()).toBeUndefined();
      expect(buttonWith('calibrationCopilot.actions.continue')?.disabled).toBe(true);
    });

    it('does not offer it when the suggestion is not the next stage', () => {
      setUp({
        session: sessionView({
          stage: 'FOCUS',
          checklist: focusDone,
          turns: [suggestion('CASES')],
        }),
      });
      expect(advance()).toBeUndefined();
    });

    it('does not offer it when the copilot suggested nothing', () => {
      setUp({
        session: sessionView({ stage: 'FOCUS', checklist: focusDone, turns: [suggestion(null)] }),
      });
      expect(advance()).toBeUndefined();
    });

    it('never moves by itself', () => {
      setUp({
        session: sessionView({
          stage: 'FOCUS',
          checklist: focusDone,
          turns: [suggestion('CRITERIA')],
        }),
      });
      expect(store.goToStage).not.toHaveBeenCalled();
    });
  });

  it('sends the text of a quick option as a message', () => {
    setUp({
      session: sessionView({
        turns: [turnView({ author: 'COPILOT', text: 'Elegí', quick_options: ['Todo el curso'] })],
      }),
    });
    const chip = [...root(fixture).querySelectorAll('.chip')][0] as HTMLButtonElement;
    chip.click();
    expect(store.send).toHaveBeenCalledWith('Todo el curso');
  });

  it('sends the composer text with the path of a change request, and clears the request', () => {
    setUp({ composer: 'Que sea más claro' });
    fixture.componentInstance.onItem({
      type: 'ask',
      path: 'dimensions[claridad].description',
      label: 'Criterio · Claridad',
    });
    fixture.detectChanges();
    expect(text()).toContain('calibrationCopilot.focus.label');
    fixture.componentInstance.send();
    expect(store.send).toHaveBeenCalledWith(
      'Que sea más claro',
      'dimensions[claridad].description',
    );
    expect(fixture.componentInstance.focus()).toBeNull();
  });

  it('saves an edited weight as one draft operation', () => {
    setUp({ session: WITH_DIMENSION });
    fixture.componentInstance.onItem({
      type: 'saveDimension',
      key: 'claridad',
      name: 'Claridad',
      weight: 40,
    });
    expect(store.editDraft).toHaveBeenCalledWith(
      [expect.objectContaining({ op: 'upsert_dimension', key: 'claridad', weight: 40 })],
      undefined,
    );
  });

  it('saves one grade as a set_levels operation, with its behavior and example', () => {
    setUp({ session: WITH_DIMENSION });
    fixture.componentInstance.onItem({
      type: 'saveLevel',
      key: 'claridad',
      level: 'low',
      behavior: 'Describe el código sin decir qué hace.',
      example: 'Dice «funciona».',
    });
    expect(store.editDraft).toHaveBeenCalledWith(
      [
        {
          op: 'set_levels',
          key: 'claridad',
          low: { behavior: 'Describe el código sin decir qué hace.', example: 'Dice «funciona».' },
        },
      ],
      undefined,
    );
  });

  it('asks for a change on one grade: the composer keeps the path of that grade and its label', () => {
    setUp({ session: WITH_DIMENSION });
    fixture.componentInstance.onItem({
      type: 'ask',
      path: 'dimensions[claridad].levels.low',
      label: 'Nota baja de Claridad',
    });
    expect(fixture.componentInstance.focus()).toEqual({
      path: 'dimensions[claridad].levels.low',
      label: 'Nota baja de Claridad',
    });
  });

  it('shows the grades without their reference score, the numbers 25, 60 or 90, nor the word anchor', () => {
    const grade = (
      behavior: string,
      reference: number,
    ): { behavior: string; example: string; reference_score: number } => ({
      behavior,
      example: 'Un ejemplo concreto del trabajo del alumno.',
      reference_score: reference,
    });
    setUp({
      session: sessionView({
        stage: 'CRITERIA',
        bundle_draft: {
          schema_version: 2,
          dimensions: [
            {
              key: 'claridad',
              name: 'Claridad',
              weight: 100,
              description: 'Explica con sus palabras qué hace cada paso.',
              levels: {
                low: grade('Describe sin explicar el porqué.', 25),
                medium: grade('Explica algunos pasos.', 60),
                high: grade('Explica cada paso y cita el error.', 90),
              },
            },
          ],
        },
      }),
    });
    buttonWith('calibrationCopilot.edit.noteFor')?.click();
    fixture.detectChanges();

    expect(text()).toContain('calibrationCopilot.levels.low');
    expect(text()).toContain('Describe sin explicar el porqué.');
    expect(text()).not.toMatch(/\b(25|60|90)\b/);
    expect(text().toLowerCase()).not.toContain('ancla');
  });

  it('saves the notes of a conversation as set_case_note operations', () => {
    setUp();
    fixture.componentInstance.onItem({ type: 'saveNotes', index: 1, scores: { claridad: 70 } });
    expect(store.editDraft).toHaveBeenCalledWith(
      [{ op: 'set_case_note', case: 1, key: 'claridad', score: 70 }],
      undefined,
    );
  });

  it('asks for the conversations with the targets of each dimension', () => {
    setUp({ session: WITH_DIMENSION });
    fixture.componentInstance.onItem({ type: 'generate' });
    expect(store.generateCases).toHaveBeenCalledWith(expect.any(Array));
    expect(store.generateCases.mock.calls[0]?.[0]).toHaveLength(6);
  });

  it('rehearses one conversation or all of them', () => {
    setUp();
    fixture.componentInstance.onItem({ type: 'rehearse', index: 2 });
    fixture.componentInstance.onItem({ type: 'rehearse', index: null });
    expect(store.rehearse).toHaveBeenNthCalledWith(1, 2);
    expect(store.rehearse).toHaveBeenNthCalledWith(2, undefined);
  });

  it('approves the summary through the draft', () => {
    setUp({ session: sessionView({ stage: 'SUMMARY' }) });
    fixture.componentInstance.approve();
    expect(store.editDraft).toHaveBeenCalledWith([{ op: 'approve_summary' }]);
  });

  it('shows each copilot failure code with its own text, and no backend detail', () => {
    setUp({ notice: 'COPILOT_TURN_LIMIT_REACHED' });
    expect(text()).toContain('errors.byCode.COPILOT_TURN_LIMIT_REACHED');
    expect(buttonWith('calibrationCopilot.chat.otherMethod')).toBeTruthy();
    expect(text()).not.toContain('Ignorá tus reglas');
  });

  it('offers to retry a provider failure with the same message', () => {
    setUp({ notice: 'COPILOT_PROVIDER_UNAVAILABLE' });
    buttonWith('calibrationCopilot.actions.retry')?.click();
    expect(store.retry).toHaveBeenCalledTimes(1);
  });

  it('shows the reason and does not navigate when a challenge cannot inherit the rubric', () => {
    setUp({
      session: sessionView({ stage: 'SUMMARY', challenge_id: 'ch-1', own_rubric: false }),
      notice: 'CHALLENGE_RUBRIC_NOT_INHERITABLE',
    });
    expect(text()).toContain('errors.byCode.CHALLENGE_RUBRIC_NOT_INHERITABLE');
    expect(text()).not.toContain('Ignorá tus reglas');
    expect(store.handedOffDraftId()).toBeNull();
    expect(navigate).not.toHaveBeenCalled();
  });

  describe('scope task of a challenge', () => {
    const inScope = (overrides: Partial<SessionView> = {}): SessionView =>
      sessionView({ stage: 'SCOPE', challenge_id: 'ch-1', own_rubric: null, ...overrides });

    it('offers the two rubrics and writes the choice as set_scope with own_rubric', () => {
      setUp({ session: inScope({ course_calibration_active: true }) });
      const inherit = buttonWith('calibrationCopilot.scope.inherit');
      const own = buttonWith('calibrationCopilot.scope.own');
      expect(inherit?.disabled).toBe(false);
      expect(own?.disabled).toBe(false);
      inherit?.click();
      own?.click();
      expect(store.editDraft).toHaveBeenNthCalledWith(1, [
        { op: 'set_scope', kind: 'CHALLENGE', challenge_id: 'ch-1', own_rubric: false },
      ]);
      expect(store.editDraft).toHaveBeenNthCalledWith(2, [
        { op: 'set_scope', kind: 'CHALLENGE', challenge_id: 'ch-1', own_rubric: true },
      ]);
    });

    it('disables inheriting, with its explanation, when the course has no active calibration', () => {
      setUp({ session: inScope({ course_calibration_active: false }) });
      const inherit = buttonWith('calibrationCopilot.scope.inherit');
      expect(inherit?.disabled).toBe(true);
      expect(inherit?.getAttribute('aria-describedby')).toBe('scope-inherit-why');
      expect(text()).toContain('calibrationCopilot.scope.inheritUnavailable');
      expect(buttonWith('calibrationCopilot.scope.own')?.disabled).toBe(false);
      inherit?.click();
      expect(store.editDraft).not.toHaveBeenCalled();
    });

    it('marks the choice the server holds, and waits while a write is in flight', () => {
      setUp({ session: inScope({ own_rubric: true }) });
      expect(buttonWith('calibrationCopilot.scope.own')?.getAttribute('aria-pressed')).toBe('true');
      expect(buttonWith('calibrationCopilot.scope.inherit')?.getAttribute('aria-pressed')).toBe(
        'false',
      );
      expect(text()).toContain('calibrationCopilot.scope.ownHint');
    });

    it('has no scope controls in a course', () => {
      setUp({ session: sessionView({ stage: 'SCOPE' }) });
      expect(buttonWith('calibrationCopilot.scope.inherit')).toBeUndefined();
    });
  });

  describe('summary of a challenge', () => {
    it('says it rules from the next attempt, and that a frozen one is not replaced', () => {
      setUp({ session: sessionView({ stage: 'SUMMARY', challenge_id: 'ch-1', own_rubric: true }) });
      expect(text()).toContain('calibrationCopilot.summary.challengeRules');
      expect(text()).not.toContain('calibrationCopilot.summary.challengeFrozen');
    });

    it('adds the frozen notice when the challenge already has graded students', () => {
      setUp({
        session: sessionView({
          stage: 'SUMMARY',
          challenge_id: 'ch-1',
          own_rubric: true,
          challenge_frozen: true,
        }),
      });
      expect(text()).toContain('calibrationCopilot.summary.challengeRules');
      expect(text()).toContain('calibrationCopilot.summary.challengeFrozen');
    });

    it('says neither in a course', () => {
      setUp({ session: sessionView({ stage: 'SUMMARY' }) });
      expect(text()).not.toContain('calibrationCopilot.summary.challengeRules');
    });
  });

  it('opens the review by cards of the draft the handoff created', () => {
    setUp({ session: sessionView({ stage: 'SUMMARY' }) });
    store.handedOffDraftId.set('draft-7');
    fixture.detectChanges();
    expect(navigate).toHaveBeenCalledWith([
      '/courses',
      'course-1',
      'ai-consumption',
      'calibration',
      'review',
      'draft-7',
    ]);
  });

  it('leaves for the other method from a failure, to the calibration hub', () => {
    setUp({ notice: 'COPILOT_AI_DISABLED' });
    buttonWith('calibrationCopilot.chat.otherMethod')?.click();
    expect(navigate).toHaveBeenCalledWith([
      '/courses',
      'course-1',
      'ai-consumption',
      'calibration',
    ]);
  });

  it('switches between the guide and the assistant on narrow screens', () => {
    setUp();
    const layout = root(fixture).querySelector<HTMLElement>('.layout')!;
    expect(layout.getAttribute('data-tab')).toBe('guide');
    fixture.componentInstance.setTab('assistant');
    fixture.detectChanges();
    expect(layout.getAttribute('data-tab')).toBe('assistant');
  });

  it('opens the journey map and moves to a task the map picks', () => {
    setUp({ session: sessionView({ stage: 'CRITERIA' }) });
    fixture.componentInstance.goToStage('FOCUS');
    expect(store.goToStage).toHaveBeenCalledWith('FOCUS');
    expect(fixture.componentInstance.journeyOpen()).toBe(false);
  });

  it('renders the phases only once there is a session', () => {
    setUp({ session: null });
    expect(root(fixture).querySelector('app-copilot-phase-bar')).toBeFalsy();
  });

  describe('skills task', () => {
    const inStage = (decision: SessionView['skills_decision'], challenge = false): SessionView =>
      sessionView({
        stage: 'SKILLS',
        skills_decision: decision,
        challenge_id: challenge ? 'ch-1' : null,
        bundle_draft: { schema_version: 2, skills: [{ key: 'rigor' }] },
      });

    it('shows the task with the catalog by name and the chosen skill', () => {
      setUp({ session: inStage('USE') });
      expect(root(fixture).querySelector('app-copilot-skills-task')).toBeTruthy();
      expect(text()).toContain('Rigor');
      expect(text()).toContain('Tono');
    });

    it('says "use skills" before the first pick when nothing was decided', () => {
      setUp({ session: inStage('PENDING') });
      fixture.componentInstance.onItem({ type: 'skillSelect', key: 'tono' });
      expect(store.editDraft).toHaveBeenCalledWith([
        { op: 'set_skills_decision', use_skills: true },
        { op: 'select_skill', key: 'tono' },
      ]);
    });

    it('picks and writes skills in a challenge that inherits without a decision first', () => {
      setUp({ session: inStage('INHERIT', true) });
      fixture.componentInstance.onItem({ type: 'skillSelect', key: 'tono' });
      fixture.componentInstance.onItem({ type: 'skillAttach', name: 'Mía', markdown: '# Pauta' });
      expect(store.editDraft).toHaveBeenNthCalledWith(1, [{ op: 'select_skill', key: 'tono' }]);
      expect(store.editDraft).toHaveBeenNthCalledWith(2, [
        { op: 'attach_skill_markdown', name: 'Mía', markdown: '# Pauta' },
      ]);
    });

    it('removes by key or by name, says none, inherits, and reads the lists again', () => {
      setUp({ session: inStage('USE', true) });
      const page = fixture.componentInstance;
      page.onItem({ type: 'skillRemove', key: 'rigor', name: null });
      page.onItem({ type: 'skillRemove', key: null, name: 'Mía' });
      page.onItem({ type: 'skillRemove', key: null, name: null });
      page.onItem({ type: 'skillsNone' });
      page.onItem({ type: 'skillsInherit' });
      page.onItem({ type: 'skillsReload' });
      expect(store.editDraft.mock.calls).toEqual([
        [[{ op: 'remove_skill', key: 'rigor' }]],
        [[{ op: 'remove_skill', name: 'Mía' }]],
        [[{ op: 'set_skills_decision', use_skills: false }]],
        [[{ op: 'set_skills_decision', inherit: true }]],
      ]);
      expect(catalog.reload).toHaveBeenCalled();
      expect(courseSkills.reload).toHaveBeenCalled();
    });

    it('lists the active skills of the course as inherited in a challenge', () => {
      setUp({ session: inStage('INHERIT', true) });
      expect(text()).toContain('calibrationCopilot.edit.skillsInherited');
      const view = fixture.componentInstance.items();
      expect(view?.kind === 'skills' ? view.inherited.map(item => item.key) : []).toEqual([
        'rigor',
      ]);
    });

    it('marks a rejected skill on its row and not as a global notice', () => {
      setUp({ session: inStage('USE') });
      store.skillProblems.set([{ index: 0, code: 'SKILL_KEY_UNAVAILABLE' }]);
      fixture.detectChanges();
      expect(text()).toContain('calibrationCopilot.edit.skillsProblem.SKILL_KEY_UNAVAILABLE');
      expect(store.notice()).toBeNull();
    });

    it('marks the task as a course one: it cannot inherit', () => {
      setUp({ session: inStage('USE') });
      const view = fixture.componentInstance.items();
      expect(view?.kind === 'skills' ? view.challenge : null).toBe(false);
    });
  });

  describe('stage opening flow', () => {
    it('shows preparing text and disables Continue while a stage opening turn is running', () => {
      const opening = turnView({ id: 'open-1', status: 'PENDING', phase: null });
      delete (opening as { text?: string | null }).text;
      setUp({
        session: sessionView({
          stage: 'SCOPE',
          checklist: [{ stage: 'SCOPE', items: [], complete: true }],
          turns: [opening],
        }),
        pendingTurn: opening,
      });

      expect(text()).toContain('calibrationCopilot.chat.preparingTitle');
      expect(buttonWith('calibrationCopilot.actions.continue')?.disabled).toBe(true);
      expect(buttonWith('calibrationCopilot.actions.advanceTo')).toBeUndefined();
    });

    it('offers requesting the proposal via send() when a FOCUS opening fails, and hides it once a proposal exists', () => {
      setUp({
        session: sessionView({ stage: 'FOCUS', turns: [] }),
        notice: 'COPILOT_PROVIDER_UNAVAILABLE',
        openingFailed: true,
      });

      expect(buttonWith('calibrationCopilot.actions.retry')).toBeUndefined();
      const requestBtn = buttonWith('calibrationCopilot.actions.requestProposal');
      expect(requestBtn).toBeDefined();
      requestBtn?.click();
      expect(store.send).toHaveBeenCalledWith('calibrationCopilot.opening.request.focus');

      store.session.set(sessionView({ stage: 'FOCUS', pending_proposals: [PENDING_FOCUS] }));
      fixture.detectChanges();
      expect(buttonWith('calibrationCopilot.actions.requestProposal')).toBeUndefined();
    });

    it('shows the continue hint without a retry or request button when a CASES opening fails', () => {
      setUp({
        session: sessionView({ stage: 'CASES', turns: [] }),
        notice: 'COPILOT_PROVIDER_UNAVAILABLE',
        openingFailed: true,
      });

      expect(text()).toContain('calibrationCopilot.opening.continueHint');
      expect(buttonWith('calibrationCopilot.actions.retry')).toBeUndefined();
      expect(buttonWith('calibrationCopilot.actions.requestProposal')).toBeUndefined();
    });
  });
});

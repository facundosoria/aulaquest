import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  Injector,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Router } from '@angular/router';

import {
  GenericButtonStyle,
  GenericEmptyState,
  GenericInput,
  GenericTextarea,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSkeleton,
  GenericConfirmModal,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CALIBRATION_SCOPE } from '../../data-access/authoring-scope';
import {
  CopilotPatchOp,
  CopilotLevelName,
  CopilotStage,
  setLevelOp,
  SkillsDecision,
} from '../../data-access/copilot/copilot.models';
import { CopilotStore } from '../../data-access/copilot/copilot.store';
import { CourseEvaluatorSkillsService } from '../../data-access/evaluator-skills-api';
import { CopilotAssistantPanelComponent } from '../../ui/copilot/copilot-assistant-panel.component';
import { CopilotItemEvent, CopilotLoadState } from '../../ui/copilot/copilot-items.models';
import { CopilotJourneyMapComponent } from '../../ui/copilot/copilot-journey-map.component';
import { CopilotPhaseBarComponent } from '../../ui/copilot/copilot-phase-bar.component';
import {
  buildPhases,
  buildTasks,
  checklistOf,
  CopilotPhaseKey,
  CopilotTaskView,
  currentPhaseOf,
  isOpenStage,
  nextStageOf,
  previousStageOf,
  STAGE_KEY,
  stageComplete,
} from '../../ui/copilot/copilot-journey';
import { CopilotSummaryComponent } from '../../ui/copilot/copilot-summary.component';
import { CopilotTaskListComponent } from '../../ui/copilot/copilot-task-list.component';
import {
  caseRows,
  caseTargets,
  chatMessages,
  chooseSkillOps,
  chatTarget,
  dimensionRows,
  failureOf,
  itemsFor,
  lastReply,
  missingKeyOf,
  progressText,
  quickOptionsOf,
  SkillsSource,
  stageSuggestionOf,
  summariesOf,
  summaryDimensions,
  upsertDimension,
} from './copilot-page.view';

/** A read of the skills as the task shows it: loading (nothing yet), failed (nothing yet) or ready. */
function loadStateOf(resource: {
  value(): unknown;
  isLoading(): boolean;
  error(): unknown;
}): CopilotLoadState {
  if (resource.value() !== undefined) return 'ready';
  if (resource.error()) return 'error';
  return resource.isLoading() ? 'loading' : 'ready';
}

/** Longest message the server takes (contract v1). */
const MAX_MESSAGE_LENGTH = 2000;

/** The change request in progress: the path the next message points at, and its label. */
interface FocusRequest {
  readonly path: string;
  readonly label: string;
}

/**
 * Calibration with the copilot (`/courses/:cohortId/ai-consumption/calibration/assistant`). The page is
 * the only one that talks to the store; the guide and the chat are presentational. The progress lives
 * on the server, so leaving the page loses nothing. `?challengeId=` picks a challenge.
 */
/** Once closed, the intro stays closed for that copilot session (storage may be blocked). */
function introSeen(id: string): boolean {
  try {
    return localStorage.getItem(`copilot-intro:${id}`) === 'seen';
  } catch {
    return false;
  }
}

function markIntroSeen(id: string): void {
  try {
    localStorage.setItem(`copilot-intro:${id}`, 'seen');
  } catch {
    // Without storage the intro shows again only after a reload; the page keeps working.
  }
}

@Component({
  selector: 'app-calibration-copilot-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [CopilotStore],
  imports: [
    CopilotAssistantPanelComponent,
    CopilotJourneyMapComponent,
    CopilotPhaseBarComponent,
    CopilotSummaryComponent,
    CopilotTaskListComponent,
    GenericButtonStyle,
    GenericEmptyState,
    GenericInput,
    GenericConfirmModal,
    GenericTextarea,
    GenericSegmented,
    GenericSkeleton,
    TPipe,
  ],
  templateUrl: './calibration-copilot-page.component.html',
  styleUrl: './calibration-copilot-page.component.scss',
})
export class CalibrationCopilotPageComponent {
  readonly store = inject(CopilotStore);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly scope = inject(CALIBRATION_SCOPE);
  private readonly injector = inject(Injector);
  private readonly skillsApi = inject(CourseEvaluatorSkillsService);

  /** Query param `challengeId`: the copilot works on that challenge; absent means the whole course. */
  readonly challengeId = input<string | undefined>(undefined);

  private readonly panel = viewChild(CopilotAssistantPanelComponent);
  private readonly translate = (key: string, params?: Record<string, string | number>): string =>
    this.i18n.t(key, params);

  /** The change request in progress; the next message carries its path. */
  readonly focus = signal<FocusRequest | null>(null);
  readonly journeyOpen = signal(false);
  /** The confirmation before starting the conversation again is open. */
  readonly restartOpen = signal(false);
  /** When the resumed conversation started, in the screen's language; null for a new one. */
  readonly resumedFromText = computed(() => {
    const from = this.store.resumedFrom();
    if (!from) return null;
    return new Intl.DateTimeFormat(this.i18n.locale(), {
      day: 'numeric',
      month: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    }).format(new Date(from));
  });
  readonly introDismissed = signal(false);
  /** Narrow screens: which of the two columns is shown. */
  readonly tab = signal<'guide' | 'assistant'>('guide');

  readonly courseId = computed(() => this.facade.cohort()?.id ?? null);
  readonly session = this.store.session;
  readonly loading = this.store.loading;
  readonly stage = computed<CopilotStage | null>(() => this.session()?.stage ?? null);
  readonly pendingProposal = computed(
    () =>
      this.session()?.pending_proposals?.find(proposal => proposal.stage === this.stage()) ?? null,
  );
  readonly proposalCriteriaCount = computed(() => {
    const proposal = this.pendingProposal();
    if (!proposal) return 0;
    const keys = new Set<string>();
    for (const op of proposal.ops) {
      if (op.op === 'upsert_dimension' || op.op === 'set_levels') keys.add(op.key);
    }
    return keys.size;
  });
  /** The ops the teacher is editing, and the proposal they belong to. */
  readonly proposalEdits = signal<readonly CopilotPatchOp[] | null>(null);
  readonly proposalEditId = signal<string | null>(null);
  /** Edits of a replaced proposal are dropped: a newer one starts from its own ops. */
  readonly editing = computed(() =>
    this.proposalEditId() === this.pendingProposal()?.id ? this.proposalEdits() : null,
  );
  readonly proposalLevels: readonly CopilotLevelName[] = ['low', 'medium', 'high'];
  readonly showIntro = computed(() => {
    const session = this.session();
    // Only a new session gets the intro: first stage and nothing said by the teacher yet (the
    // copilot opens the conversation with its own question).
    if (session?.stage !== 'SCOPE') return false;
    if (session.turns.some(turn => turn.author !== 'COPILOT')) return false;
    return !this.introDismissed() && !introSeen(session.id);
  });
  readonly tasks = computed<readonly CopilotTaskView[]>(() => buildTasks(this.session()));
  readonly currentPhase = computed<CopilotPhaseKey | null>(() => currentPhaseOf(this.tasks()));
  readonly phases = computed(() => buildPhases(this.tasks(), this.currentPhase()));
  readonly guideTasks = computed(() =>
    this.tasks().filter(task => task.phase === this.currentPhase()),
  );
  readonly inSummary = computed(() => this.stage() === 'SUMMARY');

  readonly dimensions = computed(() => dimensionRows(this.session()));
  readonly cases = computed(() =>
    caseRows(this.session(), this.session()?.bundle_draft.dimensions ?? [], this.translate),
  );
  readonly canSend = this.store.canSend;
  /** Starting again waits for the turn in progress and for a save to finish. */
  readonly canRestart = computed(() => !this.store.saving() && !this.store.hasPendingTurn());
  /** Only the skills task needs the catalog and the course skills, so they are read on that task. */
  private readonly inSkills = computed(() => this.stage() === 'SKILLS');
  private readonly catalog = this.skillsApi.catalogResource(() => this.inSkills());
  private readonly courseSkills = this.skillsApi.courseSkillsResource(() =>
    this.inSkills() && this.session()?.challenge_id ? (this.courseId() ?? undefined) : undefined,
  );
  readonly skillsSource = computed<SkillsSource>(() => ({
    catalog: [...(this.catalog.value() ?? [])].sort((a, b) => a.name.localeCompare(b.name)),
    catalogState: loadStateOf(this.catalog),
    courseSkills: this.courseSkills.value() ?? [],
    courseState: loadStateOf(this.courseSkills),
    problems: this.store.skillProblems(),
    busy: this.store.saving() || this.store.hasPendingTurn(),
  }));
  skillName(key: string): string {
    return (
      this.skillsSource().catalog.find(skill => skill.skill_key === key)?.name ??
      this.translate('calibrationCopilot.proposal.catalogSkill')
    );
  }

  dimensionName(key: string): string {
    return (
      this.dimensions().find(dimension => dimension.key === key)?.name ??
      this.translate('calibrationCopilot.proposal.criterion')
    );
  }

  removedSkillName(op: Extract<CopilotPatchOp, { op: 'remove_skill' }>): string {
    return 'key' in op ? this.skillName(op.key) : op.name;
  }

  skillsDecisionKey(op: Extract<CopilotPatchOp, { op: 'set_skills_decision' }>): string {
    if ('inherit' in op) return 'calibrationCopilot.proposal.inherit';
    return op.use_skills
      ? 'calibrationCopilot.proposal.useSkills'
      : 'calibrationCopilot.proposal.noSkills';
  }
  readonly items = computed(() =>
    itemsFor(this.session(), this.dimensions(), this.cases(), this.canSend(), this.skillsSource()),
  );
  readonly summaries = computed(() =>
    summariesOf(this.session(), this.dimensions(), this.cases(), this.translate),
  );
  readonly checklist = computed(() => checklistOf(this.session(), this.stage() ?? 'SCOPE'));
  readonly coverageMessages = computed(() => {
    const stage = this.session()?.checklist.find(item => item.stage === this.stage());
    return (stage?.items ?? [])
      .filter(item => item.code === 'LEVELS_MISSING' || item.code === 'LEVELS_INCOMPLETE')
      .flatMap(item =>
        (item.details ?? []).flatMap(detail =>
          (['LOW', 'MEDIUM', 'HIGH'] as const).flatMap(level => {
            const count = detail.missing[level] ?? 0;
            return count > 0
              ? [
                  this.translate(`calibrationCopilot.coverage.${level}`, {
                    count,
                    criterion: this.dimensionName(detail.criterion),
                  }),
                ]
              : [];
          }),
        ),
      );
  });
  readonly complete = computed(() => {
    const stage = this.stage();
    return stage !== null && stageComplete(this.session(), stage) && !this.store.hasPendingTurn();
  });
  readonly missingKey = computed(() =>
    missingKeyOf(this.session(), this.stage(), this.dimensions(), this.store.hasPendingTurn()),
  );
  readonly canBack = computed(() => {
    const stage = this.stage();
    return stage !== null && previousStageOf(stage) !== null && !this.store.hasPendingTurn();
  });
  readonly nextStage = computed(() => {
    const stage = this.stage();
    return stage !== null && isOpenStage(stage) ? nextStageOf(stage) : null;
  });

  /**
   * The button under the copilot's answer: "Pasar a <etapa>". It shows only when the copilot suggested
   * exactly the next stage and the checklist lets Continue go (the same rule), and never moves alone.
   */
  readonly advanceLabel = computed(() => {
    const next = this.nextStage();
    const suggested = stageSuggestionOf(this.session());
    if (next === null || suggested !== next || !this.complete() || !this.canSend()) return null;
    return this.translate('calibrationCopilot.actions.advanceTo', {
      stage: this.translate(`calibrationCopilot.stages.${STAGE_KEY[next]}`),
    });
  });

  /** The chat: the messages, the turn in progress and its phase, the composer. */
  readonly messages = computed(() => chatMessages(this.session()));
  readonly progress = computed(() => progressText(this.store.pendingTurn(), this.translate));
  readonly quickOptions = computed(() => (this.canSend() ? quickOptionsOf(this.session()) : []));
  readonly failure = computed(() =>
    failureOf(this.store.notice(), this.translate, {
      openingFailed: this.store.openingFailed(),
      stage: this.stage(),
      hasPendingProposal: this.pendingProposal() !== null,
      hasPendingTurn: this.store.hasPendingTurn(),
    }),
  );
  readonly target = computed(() =>
    chatTarget(
      this.translate,
      this.canSend(),
      MAX_MESSAGE_LENGTH,
      this.store.pendingTurn() !== null,
    ),
  );
  readonly counter = computed(() => {
    const session = this.session();
    if (!session) return '';
    return this.translate('calibrationCopilot.chat.counter', {
      n: session.turn_count,
      max: session.turn_limit,
    });
  });
  readonly nearLimit = computed(() =>
    this.store.nearLimit()
      ? this.translate('calibrationCopilot.nearLimit', { left: this.store.turnsLeft() })
      : null,
  );
  /** The copilot's last answer, announced by the polite live region. */
  readonly lastAnswer = computed(() => lastReply(this.session()));

  readonly saveBusy = this.store.saving;
  readonly saveLabel = computed(() =>
    this.translate(this.store.saving() ? 'calibrationCopilot.saving' : 'calibrationCopilot.saved'),
  );
  readonly tabOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'guide', label: this.translate('calibrationCopilot.tabs.guide') },
    { value: 'assistant', label: this.translate('calibrationCopilot.tabs.assistant') },
  ]);
  readonly tabLabel = computed(() => this.translate('calibrationCopilot.tabs.label'));
  readonly pageTitle = computed(() => this.translate('calibrationCopilot.title'));
  readonly pageDescription = computed(() => this.translate('calibrationCopilot.description'));

  /** Summary of a challenge: it rules from the next attempt, and whether it is already frozen. */
  readonly summaryChallenge = computed(() => this.session()?.challenge_id != null);
  readonly summaryFrozen = computed(() => this.session()?.challenge_frozen === true);
  readonly summaryDimensions = computed(() => summaryDimensions(this.dimensions()));
  /** Conversations whose rehearsal is far from the target: reviewed before the handoff. */
  readonly doubtfulCases = computed(() =>
    this.cases()
      .filter(row => row.doubtful.length > 0)
      .map(row => row.name),
  );
  readonly reviewedNotes = computed(() => this.cases().filter(row => row.confirmed).length);

  constructor() {
    // Opens the course session (and the challenge, when the URL names one) and keeps it open.
    effect(() => {
      const course = this.courseId();
      const challenge = this.challengeId() ?? null;
      if (course) untracked(() => this.store.enter(course, challenge));
    });

    // A handoff that succeeds leaves for the review by cards of the draft it created. A 409 only
    // leaves the notice, so nothing moves.
    effect(() => {
      const draftId = this.store.handedOffDraftId();
      if (draftId) {
        untracked(() => {
          void this.router.navigate([...this.scope.hubLink(), 'review', draftId]);
        });
      }
    });
  }

  /** Phase bar: opens the latest reached task of that phase (the server checks the jump). */
  selectPhase(phase: CopilotPhaseKey): void {
    const target = this.tasks()
      .filter(task => task.phase === phase && task.reached && task.state !== 'current')
      .at(-1);
    if (target) this.store.goToStage(target.stage);
  }

  /** Journey map: a reached task is opened. */
  goToStage(stage: CopilotStage): void {
    this.journeyOpen.set(false);
    this.store.goToStage(stage);
  }

  back(): void {
    const stage = this.stage();
    const previous = stage ? previousStageOf(stage) : null;
    if (previous) this.store.goToStage(previous);
  }

  next(): void {
    const next = this.nextStage();
    if (next) this.store.goToStage(next);
  }

  /** Deletes the conversation and its draft, and opens a new one. */
  restart(): void {
    this.restartOpen.set(false);
    this.store.abandon();
  }

  dismissIntro(): void {
    const id = this.session()?.id;
    if (id) markIntroSeen(id);
    this.introDismissed.set(true);
  }

  acceptProposal(): void {
    const proposal = this.pendingProposal();
    const edits = this.editing();
    if (proposal && !this.store.saving()) {
      this.store.editDraft(
        [{ op: 'accept_proposal', proposal_id: proposal.id, ...(edits ? { ops: edits } : {}) }],
        () => {
          if (this.editing() === edits) {
            this.proposalEdits.set(null);
            this.proposalEditId.set(null);
          }
        },
      );
    }
  }

  editProposal(): void {
    const proposal = this.pendingProposal();
    if (proposal) {
      this.proposalEditId.set(proposal.id);
      this.proposalEdits.set(structuredClone(proposal.ops));
    }
  }

  editProposalField(
    index: number,
    field: 'name' | 'weight' | 'description' | 'markdown',
    value: string,
  ): void {
    this.proposalEdits.update(
      ops =>
        ops?.map((op, at) => {
          if (at !== index) return op;
          if (op.op === 'upsert_dimension' && field !== 'markdown') {
            return { ...op, [field]: field === 'weight' ? Number(value) : value };
          }
          if (op.op === 'attach_skill_markdown' && (field === 'name' || field === 'markdown')) {
            return { ...op, [field]: value };
          }
          return op;
        }) ?? null,
    );
  }

  proposalLevel(
    op: CopilotPatchOp,
    level: CopilotLevelName,
  ): { behavior: string; example: string } | undefined {
    return op.op === 'set_levels' ? op[level] : undefined;
  }

  editProposalLevel(
    index: number,
    level: CopilotLevelName,
    field: 'behavior' | 'example',
    value: string,
  ): void {
    this.proposalEdits.update(
      ops =>
        ops?.map((op, at) => {
          if (at !== index || op.op !== 'set_levels' || !op[level]) return op;
          return { ...op, [level]: { ...op[level], [field]: value } };
        }) ?? null,
    );
  }

  askProposal(): void {
    const proposal = this.pendingProposal();
    if (proposal)
      this.askChange(
        `proposal:${proposal.id}`,
        this.translate('calibrationCopilot.proposal.title'),
      );
  }

  /** The sublist's events, turned into store calls (`editDraft`, `generateCases`, `rehearse`...). */
  onItem(event: CopilotItemEvent): void {
    const draft = this.session()?.bundle_draft;
    switch (event.type) {
      case 'saveDimension': {
        const op = draft
          ? upsertDimension(draft, event.key, { name: event.name, weight: event.weight })
          : null;
        if (op) this.store.editDraft([op], event.onSuccess);
        return;
      }
      case 'saveCriterion': {
        const op = draft
          ? upsertDimension(draft, event.key, { description: event.description })
          : null;
        if (op) this.store.editDraft([op], event.onSuccess);
        return;
      }
      case 'saveLevel':
        this.store.editDraft(
          [
            setLevelOp(event.key, event.level, {
              behavior: event.behavior,
              example: event.example,
            }),
          ],
          event.onSuccess,
        );
        return;
      case 'saveNotes': {
        const patch: CopilotPatchOp[] = Object.entries(event.scores).map(([key, score]) => ({
          op: 'set_case_note',
          case: event.index,
          key,
          score,
        }));
        this.store.editDraft(patch, event.onSuccess);
        return;
      }
      case 'confirmNotes':
        this.store.editDraft([{ op: 'confirm_case_notes', case: event.index }]);
        return;
      case 'generate':
        this.store.generateCases(caseTargets(draft?.dimensions ?? [], event.count ?? 6));
        return;
      case 'rehearse':
        this.store.rehearse(event.index ?? undefined);
        return;
      case 'skipRehearsal':
        this.store.editDraft([{ op: 'skip_rehearsal', case: event.index }]);
        return;
      case 'skillSelect':
        this.store.editDraft(
          chooseSkillOps(this.decision(), { op: 'select_skill', key: event.key }),
        );
        return;
      case 'skillAttach':
        this.store.editDraft(
          chooseSkillOps(this.decision(), {
            op: 'attach_skill_markdown',
            name: event.name,
            markdown: event.markdown,
          }),
        );
        return;
      case 'skillRemove':
        if (event.key !== null) this.store.editDraft([{ op: 'remove_skill', key: event.key }]);
        else if (event.name !== null) {
          this.store.editDraft([{ op: 'remove_skill', name: event.name }]);
        }
        return;
      case 'scopeRubric': {
        const session = this.session();
        if (session?.challenge_id) {
          this.store.editDraft([
            {
              op: 'set_scope',
              kind: 'CHALLENGE',
              challenge_id: session.challenge_id,
              own_rubric: event.own,
            },
          ]);
        }
        return;
      }
      case 'skillsNone':
        this.store.editDraft([{ op: 'set_skills_decision', use_skills: false }]);
        return;
      case 'skillsInherit':
        this.store.editDraft([{ op: 'set_skills_decision', inherit: true }]);
        return;
      case 'skillsReload':
        this.catalog.reload();
        this.courseSkills.reload();
        return;
      case 'ask':
        this.askChange(event.path, event.label);
        return;
    }
  }

  private decision(): SkillsDecision {
    return this.session()?.skills_decision ?? 'PENDING';
  }

  /** "Pedir cambio": the composer gets the focus and the next message carries the path. */
  askChange(path: string, label: string): void {
    this.focus.set({ path, label });
    afterNextRender(() => this.panel()?.focusComposer(), { injector: this.injector });
  }

  unfocus(): void {
    this.focus.set(null);
  }

  /** Sends the composer's text, with the change request when there is one. */
  send(): void {
    const focus = this.focus();
    this.store.send(this.store.composer(), focus?.path ?? null);
    this.focus.set(null);
  }

  /** A quick option is sent as it is, as a message. */
  chip(text: string): void {
    this.store.send(text);
  }

  retry(): void {
    this.store.retry();
  }

  /** Requests the stage proposal via a normal turn after a failed opening turn. */
  requestProposal(): void {
    const stage = this.stage();
    if (!stage || this.pendingProposal() !== null || this.store.hasPendingTurn()) return;
    if (stage !== 'SCOPE' && stage !== 'FOCUS' && stage !== 'CRITERIA' && stage !== 'SKILLS') {
      return;
    }
    this.store.send(this.translate(`calibrationCopilot.opening.request.${STAGE_KEY[stage]}`));
  }

  reload(): void {
    this.store.reload();
  }

  /** "Seguir con el otro método": the calibration hub. The work stays on the server. */
  otherMethod(): void {
    const course = this.courseId();
    if (course) void this.router.navigate(['/courses', course, 'ai-consumption', 'calibration']);
  }

  approve(): void {
    this.store.editDraft([{ op: 'approve_summary' }]);
  }

  handoff(): void {
    this.store.handoff();
  }

  /** Narrow screens: the tab the segmented control picked. */
  setTab(value: string): void {
    if (value === 'guide' || value === 'assistant') this.tab.set(value);
  }
}

import { CdkDrag, CdkDragDrop, CdkDropList, moveItemInArray } from '@angular/cdk/drag-drop';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { HttpResourceRef } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import {
  concatMap,
  from,
  map,
  Observable,
  of,
  Subscription,
  switchMap,
  throwError,
  toArray,
} from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericChatMessage,
  GenericEmptyState,
  GenericPopover,
  GenericSkeleton,
  GenericStatusIcon,
  GenericTitle,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../../../core/auth/auth.service';
import { RegionalFormatService } from '../../../../../../core/format';
import { valueOr } from '../../../../../../core/http';
import { errorCode } from '../../../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { LoggerService } from '../../../../../../core/logger/logger.service';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import { ToastService } from '../../../../../../core/services/toast.service';
import {
  DiscoveredModel,
  GLOBAL_SCOPE,
  LlmScope,
  ProviderProblem,
  ProviderCard,
  toProviderProblem,
} from '../../../09-llm-providers/data-access/llm-provider.models';
import { LlmProvidersService } from '../../../09-llm-providers/data-access/llm-providers.service';
import { ProviderModelDiscoveryService } from '../../../09-llm-providers/data-access/provider-model-discovery.service';
import { ProviderTestState } from '../../../09-llm-providers/ui/llm-provider-card/llm-provider-card.component';
import {
  ChatStreamEvent,
  ChatTokens,
  EmptyChatMessageError,
  LongChatMessageError,
  MAX_CHAT_MESSAGE_LENGTH,
} from '../../data-access/chat-stream';
import {
  choicesOf,
  courseChoicesOf,
  CourseAssignment,
  COURSE_FUNCTIONS,
  DISABLED_EVALUATOR_STATE,
  EMPTY_DRAFT,
  EvaluatorDeployment,
  freeEvaluatorSlot,
  FunctionDraft,
  isGraderUnassigned,
  isCodeAgentUnassigned,
  isModerationUnassigned,
  holds,
  isUnassigned,
  FUNCTIONS,
  FunctionPolicy,
  FunctionSpec,
  hasSameFamilyWarning,
  LlmFunction,
  ModelChoice,
  NoFreeEvaluatorSlotError,
  SingleAssignment,
} from '../../data-access/function-models.models';
import {
  ASSIGNABLE_TEAM_FUNCTIONS,
  AssignableEvaluationTeamFunction,
  EvaluationTeamMember,
  SAME_FAMILY_WARNING,
  evaluationTeamCardId,
  memberOf,
} from '../../data-access/evaluation-team.models';
import { EvaluationTeamService } from '../../data-access/evaluation-team.service';
import { FunctionModelsService } from '../../data-access/function-models.service';
import { EvaluatorSlot, evaluatorSlotsOf, placesFull } from '../../data-access/evaluator-slots';
import { ChatModerationCardComponent } from '../../ui/chat-moderation-card/chat-moderation-card.component';
import {
  EvaluationTeamCardComponent,
  EvaluationTeamSelection,
} from '../../ui/evaluation-team-card/evaluation-team-card.component';
import { FunctionChatState } from '../../ui/llm-chat-probe/llm-chat-probe.component';
import {
  CourseFunctionState,
  EvaluatorState,
  LlmFunctionCardComponent,
} from '../../ui/llm-function-card/llm-function-card.component';

const VIEW_KEY = 'tpi.view.admin.llmModels';
const CHAT_MODERATION_ID = 'CHAT_MODERATION';
/** The code of the 409 for an evaluator another organization held (llm-service before 4.66.0). */
const HELD_ELSEWHERE_CODE = 'CONFLICT';
/** What "Probar" asks a model: short, so the answer costs a few tokens. */
const MODEL_PROBE_PROMPT = 'Reply with the single word: OK';

/** A card of the screen: a function, an evaluation-team role, or the chat moderator. */
type PanelItem =
  | { readonly id: string; readonly kind: 'function'; readonly spec: FunctionSpec }
  | { readonly id: typeof CHAT_MODERATION_ID; readonly kind: 'chatModeration' }
  | {
      readonly id: string;
      readonly kind: 'evaluationTeam';
      readonly teamFn: AssignableEvaluationTeamFunction;
    };

const orderKey = (scope: string): string => `tpi.order.admin.llmModels.${scope}`;

function savedView(): ViewMode {
  return readPersistedViewMode(VIEW_KEY);
}

function savedOrder(scope: string): readonly string[] {
  try {
    const raw: unknown = JSON.parse(localStorage.getItem(orderKey(scope)) ?? '[]');
    return Array.isArray(raw) ? raw.filter((id): id is string => typeof id === 'string') : [];
  } catch {
    return [];
  }
}

/**
 * Whether an optional function's card can show: hidden until the first answer and when the read
 * fails for a reason other than "no model" (409); a reload keeps it while the last value stays.
 *
 * @param resource the function's assignment read
 * @param unassigned which read failures mean "no model"
 * @returns whether to show its card
 */
function readable(
  resource: Pick<HttpResourceRef<SingleAssignment | undefined>, 'value' | 'error' | 'isLoading'>,
  unassigned: (error: unknown) => boolean = isUnassigned,
): boolean {
  const error = resource.error();
  if (error) {
    return unassigned(error);
  }
  return !resource.isLoading() || resource.value() !== undefined;
}

/** The function whose test chat is open, and the model it is probing. */
interface OpenFunctionChat {
  readonly fn: LlmFunction;
  readonly ref: string;
  readonly modelLabel: string;
  /** Null until a discovered model is registered on the first message; then it is reused. */
  readonly deploymentId: string | null;
}

/**
 * Which model each AI function uses, for the platform or a course (ADMIN only since 2026-10-21; a
 * teacher sees the course functions read only), as the approved mockup shows it. The selectors offer the registered and the discovered
 * models of every provider; picking one that is not registered registers it on save (ADR-027).
 */
@Component({
  selector: 'app-llm-functions-panel',
  imports: [
    GenericConfirmModal,
    CdkDrag,
    CdkDropList,
    ChatModerationCardComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericSkeleton,
    GenericPopover,
    GenericStatusIcon,
    GenericTitle,
    GenericViewToggle,
    EvaluationTeamCardComponent,
    LlmFunctionCardComponent,
    RouterLink,
    TPipe,
  ],
  templateUrl: './llm-functions-panel.component.html',
  styleUrl: './llm-functions-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmFunctionsPanelComponent {
  private readonly format = inject(RegionalFormatService);
  readonly introHelpOpen = signal(false);

  private readonly providers = inject(LlmProvidersService);
  private readonly discovery = inject(ProviderModelDiscoveryService);
  private readonly models = inject(FunctionModelsService);
  private readonly evaluationTeamApi = inject(EvaluationTeamService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly logger = inject(LoggerService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly auth = inject(AuthService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly permissions = inject(PermissionsService);

  /** Its keys are the ones whose models can be picked: never a personal key (2026-10-21). */
  readonly scope = input.required<LlmScope>();
  readonly functionFilter = input<LlmFunction | null>(null);
  readonly inlineModelEditor = input(false);
  /** Forwarded to chain cards on the function page to render the summary + drawer flow. */
  readonly modelSummary = input(false);
  /**
   * The mode policies when the host screen already read them (the function screen does): the panel
   * then reads none. `undefined` means nobody hands them over and the panel reads its own.
   */
  readonly hostPolicies = input<readonly FunctionPolicy[] | null | undefined>(undefined);
  /** "Ir a Calibración" from the platform evaluator candidate. */
  readonly goToCalibration = output<void>();
  /** The end of a model save asked through `saveModel()`: `true` once it is stored. */
  readonly modelSaved = output<boolean>();

  /** The card of the function screen, whose model editor the page saves with its own bar. */
  private readonly inlineCard = viewChild(LlmFunctionCardComponent);
  /** Reads its own catalog: a model registered here must show up in its list too. */
  /** The saved principal model, as the card names it. */
  readonly principalLabel = computed(() => this.inlineCard()?.activeModelLabel() ?? '');
  readonly modelDirty = computed(() => this.inlineCard()?.dirty() ?? false);
  readonly modelChanges = computed(() => this.inlineCard()?.modelChanges() ?? []);
  /** The model cannot be saved as it is (no principal, repeated provider): the page says why. */
  readonly modelInvalid = computed(() => {
    const card = this.inlineCard();
    return !!card && card.dirty() && card.problem() !== null;
  });
  discardModel(): void {
    this.inlineCard()?.discard();
  }
  /**
   * Saves the model; the end comes through `modelSaved`. Returns `false` when the save did not
   * start (nothing to save, busy or blocked): then `modelSaved` never comes.
   */
  saveModel(): boolean {
    return this.inlineCard()?.save() ?? false;
  }

  private readonly courseId = computed(() => {
    const scope = this.scope();
    return scope.kind === 'course' ? scope.courseId : undefined;
  });
  readonly isCourse = computed(() => this.scope().kind === 'course');
  /** The page title on the Backoffice screen; a section under the host page title in a course. */
  readonly headingLevel = computed(() =>
    this.scope().kind === 'global' && !this.functionFilter() ? 1 : 2,
  );
  /**
   * A course only shows the functions it may override; the theory generator is platform only. The
   * practical grader and authoring show only while llm-service knows them: globally they are read,
   * in a course they must come in the course assignments (a teacher cannot read the global ones).
   */
  readonly functions = computed<readonly FunctionSpec[]>(() =>
    (this.isCourse() ? COURSE_FUNCTIONS : FUNCTIONS).filter(
      fn => this.visible(fn.key) && (!this.functionFilter() || this.functionFilter() === fn.key),
    ),
  );
  /** The chat moderator shares a row with the practical grader, or goes before Embeddings. */
  readonly chatModerationBefore = computed<LlmFunction>(() =>
    this.functions().some(fn => fn.key === 'PRACTICAL_GRADER') ? 'PRACTICAL_GRADER' : 'EMBEDDING',
  );
  /** Cards or list, kept in this browser like the other Backoffice lists. */
  readonly view = signal<ViewMode>(savedView());
  /** The ids of the cards in the order the person left them, kept per scope in this browser. */
  private readonly order = linkedSignal<readonly string[]>(() => savedOrder(this.scope().kind));
  /**
   * The cards of the screen in the order the person chose: the chat moderator is one more card.
   * What has no saved place yet keeps its default one, after the ones that have.
   */
  readonly items = computed<readonly PanelItem[]>(() => {
    const before = this.chatModerationBefore();
    const includeTeam = this.showsEvaluationTeam();
    const defaults: PanelItem[] = [];
    for (const spec of this.functions()) {
      if (!this.isCourse() && !this.functionFilter() && spec.key === before) {
        defaults.push({ id: CHAT_MODERATION_ID, kind: 'chatModeration' });
      }
      defaults.push({ id: spec.key, kind: 'function', spec });
      if (includeTeam && spec.key === 'EVALUATOR') {
        for (const teamFn of ASSIGNABLE_TEAM_FUNCTIONS) {
          defaults.push({ id: evaluationTeamCardId(teamFn), kind: 'evaluationTeam', teamFn });
        }
      }
    }
    const order = this.order();
    const rank = (item: PanelItem): number => {
      const index = order.indexOf(item.id);
      return index < 0 ? Number.MAX_SAFE_INTEGER : index;
    };
    return [...defaults].sort((a, b) => rank(a) - rank(b));
  });
  private readonly isGlobal = (): boolean => this.scope().kind === 'global';
  /**
   * Whether a platform read is needed: the overview shows every function, a function screen only
   * its own, so it must not ask for the model of the other nine.
   *
   * @param fns the functions whose card uses the read
   * @returns the condition of the read
   */
  private readonly reads =
    (...fns: readonly LlmFunction[]) =>
    (): boolean => {
      const only = this.functionFilter();
      return this.isGlobal() && (!only || fns.includes(only));
    };
  /** The overview only: a function screen shows neither the chat moderator nor the override counts. */
  private readonly isOverview = (): boolean => this.isGlobal() && !this.functionFilter();
  /** The team of the organization is only edited from the platform overview. */
  readonly showsEvaluationTeam = computed(() => this.isOverview());
  /** Evaluation and calibration team (main evaluator, Model B, arbiter, copilot). */
  readonly evaluationTeam = this.evaluationTeamApi.resource(this.isOverview);
  readonly evaluationTeamBusy = signal<Partial<Record<AssignableEvaluationTeamFunction, boolean>>>(
    {},
  );
  readonly canWriteEvaluationTeam = computed(() => this.permissions.can('manageAiModels'));
  readonly evaluationTeamFailed = computed(
    () => !!this.evaluationTeam.error() || !!this.cards.error(),
  );
  readonly evaluationTeamLoading = computed(
    () =>
      !this.evaluationTeamFailed() &&
      ((this.evaluationTeam.isLoading() && this.evaluationTeam.value() === undefined) ||
        (this.cards.isLoading() && this.cardList().length === 0)),
  );
  readonly principalEvaluatorModel = computed(
    () =>
      memberOf(valueOr(this.evaluationTeam, undefined), 'evaluator')?.modelId ??
      this.evaluatorState().activeModel ??
      null,
  );
  readonly evaluationTeamSameFamilyWarning = computed(
    () => valueOr(this.evaluationTeam, undefined)?.warning?.code === SAME_FAMILY_WARNING,
  );
  private readonly keys = computed<LlmScope>(() => this.scope());
  readonly cards = this.providers.cardsResource(() => this.keys());
  readonly platformCards = computed(() => this.cardList());

  // Platform
  readonly tutor = this.models.tutorResource(this.reads('TUTOR'));
  /** Optional: without a model (404) the code agent is disabled, so it never fails the screen. */
  readonly codeAgent = this.models.chainResource('CODE_AGENT', this.reads('CODE_AGENT'));
  readonly moderator = this.models.singleResource('MODERATOR', this.reads('MODERATOR'));
  /**
   * The practical grader and authoring are read only globally; an llm-service that cannot read
   * them hides their card instead of failing the screen, so they stay out of `singles`. The
   * grader's 503 means "no model" (see `isGraderUnassigned`). In a course both come from the
   * course assignments.
   */
  readonly practicalGrader = this.models.singleResource(
    'PRACTICAL_GRADER',
    this.reads('PRACTICAL_GRADER'),
  );
  readonly generator = this.models.singleResource('GENERATOR', this.reads('GENERATOR'));
  readonly authoring = this.models.singleResource('AUTHORING', this.reads('AUTHORING'));
  /** Like the practical grader: shown only while llm-service knows the function. */
  readonly openAnswerGrader = this.models.singleResource(
    'OPEN_ANSWER_GRADER',
    this.reads('OPEN_ANSWER_GRADER'),
  );
  /** The course agent has its own model assignment. */
  readonly agent = this.models.singleResource('AGENT', this.reads('AGENT'));
  readonly embedding = this.models.singleResource('EMBEDDING', this.reads('EMBEDDING'));
  private readonly singles = (): readonly HttpResourceRef<SingleAssignment | undefined>[] => [
    this.moderator,
    this.generator,
    this.embedding,
  ];
  readonly agentHasOwnModel = computed(
    () => !this.agent.error() && !!this.agent.value()?.modelDeploymentId,
  );
  readonly confirmingAgentRemoval = signal(false);
  readonly activeEvaluator = this.models.activeEvaluatorResource(this.reads('EVALUATOR'));
  /** The calibration target asks `llm.calibrations.read`; without it the card shows no candidate. */
  readonly evaluatorCandidate = this.models.evaluatorCandidateResource(
    () => this.reads('EVALUATOR')() && this.permissions.can('viewAiCalibration'),
  );
  /** The evaluator places (principal and candidates), read before saving so a full set is seen. */
  readonly evaluatorPlaces = this.models.evaluatorPlacesResource(this.reads('EVALUATOR'));
  readonly overrides = this.models.overridesResource(this.isOverview);
  /**
   * Mode policy of every function: only the platform scope and an admin with `manageAiModels`, and
   * only when the host screen did not read them already (one request, not two).
   */
  readonly policies = this.models.policiesResource(
    () =>
      this.isGlobal() &&
      this.hostPolicies() === undefined &&
      this.permissions.can('manageAiModels'),
  );
  /** The classifiers assigned to the chat moderation; none until an admin picks them. */
  readonly chatModerationChain = this.models.chatModerationChainResource(this.isOverview);
  readonly chatModerationBusy = signal(false);
  /**
   * The read failed for a reason other than "no assignment": the card says so instead of showing
   * empty selectors that would replace the assignment on save.
   */
  readonly chatModerationFailed = computed(() => {
    const error = this.chatModerationChain.error();
    return !!error && !isModerationUnassigned(error);
  });

  /** The Code agent read failed for a reason other than "no model" (404): it fails the screen. */
  readonly codeAgentFailed = computed(() => {
    const error = this.codeAgent.error();
    return !!error && !isCodeAgentUnassigned(error);
  });

  // Course
  readonly courseAssignments = this.models.courseAssignmentsResource(() => this.courseId());
  readonly courseDeployments = this.models.courseDeploymentsResource(() => this.courseId());

  /**
   * What the list reads hold, empty while a read failed: value() throws then. A failure of any of
   * them fails the screen (see `failed`), so the cards never show these empty lists as real.
   */
  private readonly cardList = computed(() => valueOr(this.cards, []));
  private readonly assignmentList = computed(() => valueOr(this.courseAssignments, []));
  private readonly deploymentList = computed(() => valueOr(this.courseDeployments, []));

  /** Models each provider offers, from one model listing of every active key. */
  readonly discovered = signal<Readonly<Record<string, readonly DiscoveredModel[]>>>({});
  /** Active keys the provider refused when listing their models: their models are missing. */
  private readonly rejected = signal<ReadonlySet<string>>(new Set());
  /** Names of those keys, for the notice above the functions. */
  readonly rejectedKeys = computed(() =>
    this.cardList()
      .filter(card => card.state === 'ACTIVE' && this.rejected().has(card.id))
      .map(card => card.displayName),
  );
  readonly tests = signal<Readonly<Record<string, ProviderTestState>>>({});
  readonly busy = signal<Partial<Record<LlmFunction, boolean>>>({});
  /**
   * The candidates the last evaluator proposal found holding the three slots, the one in use left
   * out. It only happens when another administrator takes the last place first: the drawer says so.
   */
  readonly slotHolders = signal<readonly EvaluatorDeployment[]>([]);
  /** The last evaluator proposal found the three candidate slots taken. */
  readonly slotRace = computed(() => this.slotHolders().length > 0);
  /** The rows of "Candidatos (N de 3)"; null until the places are read, or when they cannot be. */
  readonly evaluatorSlots = computed<readonly EvaluatorSlot[] | null>(() => {
    if (this.isCourse() || this.evaluatorPlaces.error() || this.activeEvaluator.error()) {
      return null;
    }
    // First read still running: an empty list would flash "0 de 3" and leave "Guardar" enabled.
    // A reload (after a discard) keeps the last rows, since an httpResource holds its last value.
    const places = this.evaluatorPlaces.value();
    if (places === undefined || this.activeEvaluator.value() === undefined) {
      return null;
    }
    const chosen = this.evaluatorCandidate.error() ? null : this.evaluatorCandidate.value();
    return evaluatorSlotsOf(places, this.activeEvaluator.value() ?? null, chosen?.id ?? null);
  });
  /** The three places are taken: no model can be proposed until a candidate is discarded. */
  readonly evaluatorPlacesFull = computed(() => placesFull(this.evaluatorSlots() ?? []));

  /** The administrator chat: one function at a time, opened from "Probar en chat". */
  private readonly chatTarget = signal<OpenFunctionChat | null>(null);
  private readonly chatMessages = signal<GenericChatMessage[]>([]);
  private readonly chatSending = signal(false);
  private readonly chatError = signal<string | null>(null);
  private readonly chatTokens = signal<ChatTokens | null>(null);
  private chatSubscription: Subscription | null = null;
  /** Turn counter: every question and reply gets its own id, and late events from an old one are ignored. */
  private chatTurn = 0;
  /** `done` and `error` end the turn: nothing that arrives afterwards may change the answer. */
  private chatFinished = true;
  readonly chatStates = computed<Partial<Record<LlmFunction, FunctionChatState>>>(() => {
    const target = this.chatTarget();
    if (!target) {
      return {};
    }
    return {
      [target.fn]: {
        ref: target.ref,
        modelLabel: target.modelLabel,
        // The state travels as signals: streaming an answer changes them without changing this
        // object, so the card that holds the chat is not re-rendered on every delta.
        messages: this.chatMessages.asReadonly(),
        sending: this.chatSending.asReadonly(),
        error: this.chatError.asReadonly(),
        tokens: this.chatTokens.asReadonly(),
      },
    };
  });
  private discoveryContext = '';
  private readonly discoveryRequests = new Map<string, symbol>();

  readonly choices = computed<ModelChoice[]>(() =>
    this.isCourse()
      ? courseChoicesOf(this.cardList(), this.discovered(), this.deploymentList())
      : choicesOf(this.cardList(), this.discovered(), 'platform'),
  );

  readonly loading = computed(() =>
    this.isCourse()
      ? this.courseAssignments.isLoading() && this.assignmentList().length === 0
      : this.cards.isLoading() && this.cardList().length === 0,
  );

  /**
   * A read the cards are built from that failed fails the screen: the keys, the course lists, and a
   * Tutor, evaluator (in use or candidate) or single-model read that failed for a reason other than
   * "no model" (409), or the Code agent read (no model = 404). Shown empty instead, the cards
   * would offer to replace what is saved.
   */
  readonly failed = computed(() =>
    this.isCourse()
      ? !!this.cards.error() || !!this.courseAssignments.error() || !!this.courseDeployments.error()
      : !!this.cards.error() ||
        [
          this.tutor.error(),
          this.activeEvaluator.error(),
          this.evaluatorCandidate.error(),
          ...this.singles().map(single => single.error()),
        ].some(error => !!error && !isUnassigned(error)) ||
        this.codeAgentFailed(),
  );

  /**
   * The organization has no provider key: llm-service never lends it the key of another one, so
   * none of its functions has AI until an admin adds one. Only once the keys were read, never
   * while they load or when the read failed (that is the load error), and never for a course,
   * which uses the keys of its organization when it has none of its own.
   */
  readonly organizationWithoutAi = computed(
    () =>
      this.isGlobal() &&
      !this.cards.isLoading() &&
      this.cards.hasValue() &&
      this.cardList().length === 0,
  );

  readonly evaluatorState = computed<EvaluatorState>(() => {
    // value() of a failed resource throws: a failed read shows no evaluator instead.
    const active = this.activeEvaluator.error() ? undefined : this.activeEvaluator.value();
    const candidate = this.evaluatorCandidate.error() ? undefined : this.evaluatorCandidate.value();
    const isCandidate = !!candidate && candidate.id !== active?.id;
    const activeRef = active
      ? (this.refOf(active.id) ??
        this.choices().find(
          c => c.credentialId === active.credentialId && c.modelId === active.modelId,
        )?.ref ??
        null)
      : null;
    return {
      activeModel: active?.modelId ?? null,
      activeProvider: active?.credentialName ?? null,
      activeRef,
      activeLabel: active ? `${active.modelId} · ${active.credentialName}` : null,
      candidateId: isCandidate ? candidate.id : null,
      candidateLabel: isCandidate ? `${candidate.modelId} · ${candidate.credentialName}` : null,
    };
  });

  constructor() {
    effect(() => {
      const scope = this.keys();
      const context = JSON.stringify([
        this.auth.currentUser()?.id,
        LlmProvidersService.basePath(scope),
      ]);
      if (context !== this.discoveryContext) {
        this.discoveryContext = context;
        untracked(() => {
          this.discovered.set({});
          this.rejected.set(new Set());
          this.tests.set({});
        });
      }
      if (this.cards.isLoading()) {
        return;
      }
      // Listing the models of a key is a free GET /models on every provider (the one-token chat
      // probe exists only for student keys) and the discovery service caches the answer: the
      // selectors offer the models of every active key without a step of their own. A disabled key
      // cannot be tested (404): it only offers what it already registered.
      for (const card of this.cardList().filter(item => item.state === 'ACTIVE')) {
        untracked(() => this.discover(scope, card, context));
      }
    });

    // The open chat belongs to the scope it was opened in: switching between the platform and a
    // course must not send the next message to the model of the previous one.
    effect(() => {
      this.scope();
      untracked(() => {
        this.cancelChat();
        this.slotHolders.set([]);
      });
    });
  }

  /**
   * What is saved today for every function, as selector values. A computed, so each card gets the
   * same object between change detection passes and its draft is not reset under the user.
   */
  private readonly localSavedDrafts = signal<Partial<Record<LlmFunction, FunctionDraft>>>({});

  /**
   * What is saved today for every function, as selector values. A computed, so each card gets the
   * same object between change detection passes and its draft is not reset under the user.
   */
  readonly savedDrafts = computed<Record<LlmFunction, FunctionDraft>>(() => {
    const drafts = {} as Record<LlmFunction, FunctionDraft>;
    const local = this.localSavedDrafts();
    for (const fn of FUNCTIONS) {
      drafts[fn.key] = local[fn.key] ?? this.savedOf(fn.key);
    }
    return drafts;
  });

  /**
   * Whether the card may save. The platform evaluator is proposed and dropped on
   * `/admin/evaluator-models`, which asks `llm.catalog.write`: a code only the platform pack holds,
   * so an organization ADMIN reads it only. The other functions keep their assignment rules.
   *
   * @param fn the function of the card
   */
  editable(fn: LlmFunction): boolean {
    return fn !== 'EVALUATOR' || this.isCourse() || this.permissions.can('manageAiModels');
  }

  /** Whether the function's card shows in this scope (see `functions`). */
  private visible(fn: LlmFunction): boolean {
    if (
      fn !== 'PRACTICAL_GRADER' &&
      fn !== 'AUTHORING' &&
      fn !== 'OPEN_ANSWER_GRADER' &&
      fn !== 'AGENT' &&
      fn !== 'CODE_AGENT'
    ) {
      return true;
    }
    if (this.isCourse()) {
      return !!this.assignmentOf(fn);
    }
    if (!this.isGlobal()) {
      return false;
    }
    switch (fn) {
      case 'CODE_AGENT':
        return true;
      case 'AUTHORING':
        return readable(this.authoring);
      case 'OPEN_ANSWER_GRADER':
        return readable(this.openAnswerGrader);
      case 'AGENT':
        return readable(this.agent);
      default:
        return readable(this.practicalGrader, isGraderUnassigned);
    }
  }

  private savedOf(fn: LlmFunction): FunctionDraft {
    if (this.isCourse()) {
      const assignment = this.assignmentOf(fn);
      if (assignment?.source !== 'COURSE') {
        return EMPTY_DRAFT;
      }
      return {
        principal: this.refOf(assignment.principalModelDeploymentId),
        backups: (assignment.backups ?? []).map(backup => this.refOf(backup.modelDeploymentId)),
      };
    }
    switch (fn) {
      case 'TUTOR': {
        // Without a model the Tutor answers 409, and value() of a failed resource throws: that
        // would break change detection (a stale card and the global "unexpected error" toast).
        const chain = this.tutor.error() ? undefined : this.tutor.value();
        return chain
          ? {
              principal: this.refOf(chain.principalModelDeploymentId),
              backups: chain.backups.map(backup => this.refOf(backup.modelDeploymentId)),
            }
          : EMPTY_DRAFT;
      }
      case 'CODE_AGENT': {
        // Same as the Tutor: an unassigned chain answers an error and value() would throw.
        const chain = this.codeAgent.error() ? undefined : this.codeAgent.value();
        return chain
          ? {
              principal: this.refOf(chain.principalModelDeploymentId),
              backups: chain.backups.map(backup => this.refOf(backup.modelDeploymentId)),
            }
          : EMPTY_DRAFT;
      }
      case 'MODERATOR':
        return this.singleDraft(this.moderator);
      case 'PRACTICAL_GRADER':
        return this.singleDraft(this.practicalGrader);
      case 'GENERATOR':
        return this.singleDraft(this.generator);
      case 'AUTHORING':
        return this.singleDraft(this.authoring);
      case 'OPEN_ANSWER_GRADER':
        return this.singleDraft(this.openAnswerGrader);
      case 'AGENT':
        return this.singleDraft(this.agent);
      case 'EMBEDDING':
        return this.singleDraft(this.embedding);
      case 'EVALUATOR': {
        // "Guardar como candidato" saves the candidate, so the card is clean once it is proposed.
        const candidate = this.evaluatorState().candidateId;
        return candidate ? { principal: this.refOf(candidate), backups: [] } : EMPTY_DRAFT;
      }
    }
  }

  // A function without a model answers 409 (any other failure fails the whole screen, see `failed`);
  // reading value() of a failed resource throws, so the card shows it empty instead.
  private singleDraft(
    assignment: Pick<HttpResourceRef<SingleAssignment | undefined>, 'value' | 'error'>,
  ): FunctionDraft {
    if (assignment.error()) {
      return EMPTY_DRAFT;
    }
    return { principal: this.refOf(assignment.value()?.modelDeploymentId ?? null), backups: [] };
  }

  /**
   * @param fn a function
   * @returns the course variant state, or null on the platform
   */
  courseState(fn: LlmFunction): CourseFunctionState | null {
    if (!this.isCourse()) {
      return null;
    }
    const assignment = this.assignmentOf(fn);
    const principal = assignment?.principalModelDeploymentId ?? null;
    // Without a principal there is nothing in use; a discovered model has no deployment id either.
    const choice = principal ? this.choices().find(item => holds(item, principal)) : undefined;
    return {
      source: assignment?.source ?? 'GLOBAL',
      pending: assignment?.activationState === 'PENDING_CALIBRATION',
      currentModel: choice?.modelId ?? null,
      currentProvider: choice?.providerName ?? null,
      currentRef: choice?.ref ?? null,
      currentLabel: choice ? `${choice.providerName} · ${choice.modelId}` : '',
      assignedLabel: assignment?.source === 'COURSE' ? this.assignedLabelOf(assignment) : '',
    };
  }

  /**
   * @param fn a function
   * @returns how many courses override it
   */
  /**
   * @param fn a function
   * @returns its policy for the card, or null in a course, without `manageAiModels` or while loading
   */
  policyOf(fn: LlmFunction): FunctionPolicy | null {
    if (this.isCourse()) {
      return null;
    }
    const fromHost = this.hostPolicies();
    if (fromHost !== undefined) {
      return fromHost?.find(policy => policy.function === fn) ?? null;
    }
    if (this.policies.error()) {
      return null;
    }
    return this.policies.value().find(policy => policy.function === fn) ?? null;
  }

  /** A card saved or cancelled a policy: read them again so every card shows the stored one. */
  onPolicyChanged(): void {
    this.policies.reload();
  }

  overridesOf(fn: LlmFunction): number {
    if (this.isCourse() || this.overrides.error()) return 0;
    return this.overrides.value().filter(item => item.function === fn).length;
  }

  /**
   * "Probar": asks the model itself for a short answer through the administrator test chat, so a
   * model that fails says so even when its key is fine (a key test said OK for a Tutor model that
   * failed every request). Only a chat model registered on the platform can be asked: a course
   * deployment, an embedding or moderation model, and a model that is only discovered (asking it
   * would register it) keep the connection test of their provider.
   *
   * @param ref selector value
   */
  test(ref: string): void {
    const choice = this.choices().find(item => item.ref === ref);
    if (!choice) {
      return;
    }
    if (this.isGlobal() && choice.deploymentId && choice.kind === 'chat') {
      this.probeModel(ref, choice.deploymentId);
      return;
    }
    if (choice.credentialId.startsWith('platform:')) {
      this.tests.update(current => ({
        ...current,
        [ref]: { status: 'error', message: this.i18n.t('admin.llm.functions.platformTest') },
      }));
      return;
    }
    this.tests.update(current => ({ ...current, [ref]: { status: 'running' } }));
    this.providers
      .testExisting(this.keys(), choice.credentialId, { quiet: true })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: result => {
          const offered = result.models.some(model => model.modelId === choice.modelId);
          this.tests.update(current => ({
            ...current,
            [ref]: offered
              ? { status: 'ok', latencyMs: result.latencyMs }
              : { status: 'error', message: this.i18n.t('admin.llm.functions.notOffered') },
          }));
        },
        error: () =>
          this.tests.update(current => ({
            ...current,
            [ref]: {
              status: 'error',
              message: this.i18n.t('admin.llm.providers.errors.unreachableShort'),
            },
          })),
      });
  }

  /**
   * Sends the probe prompt to a registered model and tells whether the model answered, with the
   * time it took to finish.
   *
   * @param ref selector value, the key of the result
   * @param deploymentId the registered model
   */
  private probeModel(ref: string, deploymentId: string): void {
    const fail = (): void =>
      this.tests.update(current => ({
        ...current,
        [ref]: { status: 'error', message: this.i18n.t('admin.llm.functions.modelTestFailed') },
      }));
    this.tests.update(current => ({ ...current, [ref]: { status: 'running' } }));
    const started = performance.now();
    let outcome: 'done' | 'error' | null = null;
    this.models
      .chatStream(deploymentId, MODEL_PROBE_PROMPT)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: event => {
          if (event.type === 'error') {
            // The provider text is never shown to a person: it is logged for diagnosis.
            this.logger.warn('The model probe ended with an error', { message: event.message });
            outcome = 'error';
          } else if (event.type === 'done' && outcome === null) {
            outcome = 'done';
          }
        },
        error: () => fail(),
        complete: () => {
          // A stream that closes without `done` (a proxy timeout) is not an answer.
          if (outcome !== 'done') {
            fail();
            return;
          }
          this.tests.update(current => ({
            ...current,
            [ref]: { status: 'ok', latencyMs: Math.round(performance.now() - started) },
          }));
        },
      });
  }

  /**
   * "Probar en chat": opens the test chat of a function and model. The model is registered on the
   * first message if it only came from discovery.
   *
   * @param fn the function whose card is open
   * @param ref selector value
   */
  openChat(fn: LlmFunction, ref: string): void {
    // The test chat talks to the administration route with a model registered on the platform.
    // A course deployment is not documented there, so a course never offers it.
    if (this.isCourse()) {
      return;
    }
    const choice = this.choices().find(item => item.ref === ref);
    if (!choice) {
      return;
    }
    this.cancelChat();
    this.chatTarget.set({
      fn,
      ref,
      modelLabel: `${choice.providerName} · ${choice.modelId}`,
      deploymentId: choice.deploymentId ?? null,
    });
    this.chatError.set(null);
  }

  /** Closes the test chat of a function and drops its conversation. */
  closeChat(fn: LlmFunction): void {
    // Another function's chat may be the open one: a stale close must not cancel it.
    if (this.chatTarget()?.fn !== fn) {
      return;
    }
    this.cancelChat();
  }

  /**
   * Sends one test message: registers the model if needed, then streams the provider answer.
   * Failures stay in the chat as a banner; the rest of the screen keeps working.
   *
   * @param message what to ask the model
   */
  sendChat(message: string): void {
    const target = this.chatTarget();
    const text = message.trim();
    if (!target || !text || this.chatSending()) {
      return;
    }
    this.chatSending.set(true);
    this.chatError.set(null);
    this.chatTokens.set(null);
    // Every turn owns its ids: GenericChat tracks by id, and a repeated one would break the log.
    this.chatTurn += 1;
    const turn = this.chatTurn;
    this.chatFinished = false;
    this.chatMessages.update(current => [
      ...current,
      { id: `chat-question-${turn}`, text, from: 'me' },
      { id: `chat-reply-${turn}`, text: '', from: 'them' },
    ]);
    this.chatSubscription?.unsubscribe();
    this.chatSubscription = this.deploymentFor(target)
      .pipe(
        switchMap(deploymentId => this.models.chatStream(deploymentId, text)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: event => this.applyChatEvent(event, turn),
        error: (failure: unknown) => {
          if (turn !== this.chatTurn || this.chatFinished) {
            return;
          }
          this.chatFinished = true;
          this.chatSending.set(false);
          this.chatError.set(this.chatErrorMessage(failure));
          this.removeEmptyReply();
        },
        complete: () => {
          if (turn !== this.chatTurn || this.chatFinished) {
            return;
          }
          // A stream can close without `done` (a proxy timeout, llm-service ending early): the
          // reply must say so instead of leaving an empty bubble forever.
          this.fillEmptyReply();
          this.chatFinished = true;
          this.chatSending.set(false);
        },
      });
  }

  /**
   * @param target the open chat
   * @returns the deployment to talk to, registering the model the first time when it only came
   *          from discovery so later turns reuse it instead of registering it again
   */
  private deploymentFor(target: OpenFunctionChat): Observable<string> {
    if (target.deploymentId) {
      return of(target.deploymentId);
    }
    return this.registered([target.ref]).pipe(
      map(([deploymentId]) => {
        this.chatTarget.update(current =>
          current?.fn === target.fn && current.ref === target.ref
            ? { ...current, deploymentId }
            : current,
        );
        // The pickers still show the model as discovered: refresh them so saving after a test
        // chat reuses this deployment instead of registering the model again.
        this.cards.reload();
        return deploymentId;
      }),
    );
  }

  private applyChatEvent(event: ChatStreamEvent, turn: number): void {
    if (turn !== this.chatTurn || this.chatFinished) {
      return;
    }
    switch (event.type) {
      case 'delta':
        this.chatMessages.update(current => {
          const last = current[current.length - 1];
          if (last?.from !== 'them') {
            return current;
          }
          return [...current.slice(0, -1), { ...last, text: last.text + event.text }];
        });
        return;
      case 'done':
        if (event.tokens) {
          this.chatTokens.set(event.tokens);
        }
        this.fillEmptyReply();
        this.chatFinished = true;
        this.chatSending.set(false);
        return;
      case 'error':
        // The provider message is generic and the backend's text is never shown to a person: it is
        // logged for diagnosis and the screen keeps the agreed text of the failure.
        this.logger.warn('The provider ended the test chat with an error', {
          message: event.message,
        });
        this.chatFinished = true;
        this.chatSending.set(false);
        this.chatError.set(this.i18n.t('admin.llm.functions.chat.error'));
        this.removeEmptyReply();
        return;
    }
  }

  /** A failed reply with no text left must not keep an empty bubble. */
  private removeEmptyReply(): void {
    this.chatMessages.update(current => {
      const last = current[current.length - 1];
      return last?.from === 'them' && !last.text ? current.slice(0, -1) : current;
    });
  }

  /** A stream that ended without text says so, instead of leaving an empty reply. */
  private fillEmptyReply(): void {
    const empty = this.i18n.t('admin.llm.functions.chat.empty');
    this.chatMessages.update(current => {
      const last = current[current.length - 1];
      return last?.from === 'them' && !last.text
        ? [...current.slice(0, -1), { ...last, text: empty }]
        : current;
    });
  }

  private chatErrorMessage(failure: unknown): string {
    // The empty message never reaches the network (the composer checks it), but if another caller
    // sends one the banner must not blame the provider for it.
    if (failure instanceof EmptyChatMessageError) {
      return this.i18n.t('admin.llm.functions.chat.emptyMessage');
    }
    if (failure instanceof LongChatMessageError) {
      return this.i18n.t('admin.llm.functions.chat.tooLong', { max: MAX_CHAT_MESSAGE_LENGTH });
    }
    return this.problemText(toProviderProblem(failure));
  }

  private cancelChat(): void {
    // A new turn invalidates anything still in flight: a late delta must not reach the next chat.
    this.chatTurn += 1;
    this.chatFinished = true;
    this.chatSubscription?.unsubscribe();
    this.chatSubscription = null;
    this.chatSending.set(false);
    this.chatTarget.set(null);
    this.chatMessages.set([]);
    this.chatError.set(null);
    this.chatTokens.set(null);
  }

  /**
   * Registers the models that are only discovered, then saves the function.
   *
   * @param fn the function
   * @param draft what the card is saving
   */
  save(fn: LlmFunction, draft: FunctionDraft): void {
    const refs = [draft.principal, ...draft.backups].filter((ref): ref is string => !!ref);
    const proposesEvaluator = fn === 'EVALUATOR' && !this.isCourse() && !!draft.principal;
    this.setBusy(fn, true);
    if (proposesEvaluator) {
      this.slotHolders.set([]);
    }
    const saved = proposesEvaluator
      ? this.proposedEvaluator(refs[0])
      : this.registered(refs).pipe(
          switchMap(([principal, ...backups]) => this.persist(fn, principal, backups)),
        );
    saved.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: result => {
        this.localSavedDrafts.update(current => ({ ...current, [fn]: draft }));
        this.setBusy(fn, false);
        this.toast.success(this.savedTitle(fn), this.savedBody(fn));
        if (hasSameFamilyWarning(result)) {
          this.toast.warning(
            this.i18n.t('admin.llm.functions.toast.sameFamilyTitle'),
            this.i18n.t('admin.llm.functions.toast.sameFamilyBody'),
          );
        }
        this.reload(fn);
      },
      error: (failure: unknown) => {
        this.setBusy(fn, false);
        if (failure instanceof NoFreeEvaluatorSlotError) {
          // Nothing was registered: the banner asks to drop a candidate instead of a toast.
          this.slotHolders.set(failure.droppable);
          this.evaluatorPlaces.reload();
          return;
        }
        if (proposesEvaluator && this.evaluatorMoved(failure)) {
          return;
        }
        this.toastProblem(
          toProviderProblem(failure),
          this.isCourse()
            ? 'admin.llm.functions.toast.courseConfigurationFailed'
            : 'admin.llm.functions.toast.assignmentFailed',
        );
        this.cards.reload();
      },
    });
  }

  /** @param fn function to give back to the platform configuration */
  reset(fn: LlmFunction): void {
    const courseId = this.courseId();
    if (!courseId) {
      if (fn === 'AGENT') {
        this.confirmingAgentRemoval.set(true);
      }
      return;
    }
    this.setBusy(fn, true);
    this.models
      .resetForCourse(courseId, fn)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.setBusy(fn, false);
          this.toast.success(
            this.i18n.t('admin.llm.functions.toast.reset', { name: this.nameOf(fn) }),
          );
          this.courseAssignments.reload();
        },
        error: (failure: unknown) => {
          this.setBusy(fn, false);
          this.toastProblem(toProviderProblem(failure));
        },
      });
  }

  /** Remove the global course agent model. */
  removeAgentModel(): void {
    this.setBusy('AGENT', true);
    this.models
      .removeAgentModel()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.forgetLocalDraft('AGENT');
          this.setBusy('AGENT', false);
          this.toast.success(this.i18n.t('admin.llm.functions.toast.agentRemoved'));
          this.agent.reload();
        },
        error: (failure: unknown) => {
          this.setBusy('AGENT', false);
          this.toastProblem(toProviderProblem(failure));
        },
      });
  }

  /** @param candidateId evaluator candidate to drop */
  dropCandidate(candidateId: string): void {
    this.setBusy('EVALUATOR', true);
    this.models
      .dropEvaluatorCandidate(candidateId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.setBusy('EVALUATOR', false);
          this.slotHolders.set([]);
          // A candidate saved in this visit is gone: the card reads the candidate again.
          this.forgetLocalDraft('EVALUATOR');
          this.toast.success(this.i18n.t('admin.llm.functions.toast.candidateDropped'));
          this.evaluatorCandidate.reload();
          this.evaluatorPlaces.reload();
        },
        error: (failure: unknown) => {
          this.setBusy('EVALUATOR', false);
          if (this.evaluatorMoved(failure)) {
            this.slotHolders.set([]);
            return;
          }
          this.toastProblem(toProviderProblem(failure));
        },
      });
  }

  /**
   * The evaluator, its candidate or a slot changed under the screen: a 404 is a model that is gone
   * or belongs to another organization (llm-service answers both alike), and a 409 `CONFLICT` is
   * the evaluator held by another organization while the admin chose (only before llm-service
   * 4.66.0, where each organization got its own). Both read the evaluator again instead of a
   * generic failure; any other 409 (an inactive key, the model limit) is not about the evaluator.
   *
   * @param failure what an evaluator action failed with
   * @returns whether it was told here
   */
  private evaluatorMoved(failure: unknown): boolean {
    const status = toProviderProblem(failure).status;
    const gone = status === 404;
    if (!gone && (status !== 409 || errorCode(failure) !== HELD_ELSEWHERE_CODE)) {
      return false;
    }
    this.toast.error(
      this.i18n.t('admin.llm.common.failedTitle'),
      this.i18n.t(
        gone
          ? 'admin.llm.functions.errors.evaluatorGone'
          : 'admin.llm.functions.errors.evaluatorChanged',
      ),
    );
    this.forgetLocalDraft('EVALUATOR');
    this.activeEvaluator.reload();
    this.evaluatorCandidate.reload();
    this.cards.reload();
    return true;
  }

  /** @param fn function whose card shows again what the server says is saved */
  private forgetLocalDraft(fn: LlmFunction): void {
    this.localSavedDrafts.update(current =>
      Object.fromEntries(Object.entries(current).filter(([key]) => key !== fn)),
    );
  }

  /** @param mode cards or list */
  setView(mode: ViewMode): void {
    this.view.set(mode);
    persistViewMode(VIEW_KEY, mode);
  }

  /** @param event a card dropped in its new place */
  drop(event: CdkDragDrop<unknown>): void {
    this.reorder(event.previousIndex, event.currentIndex);
  }

  /**
   * Keyboard alternative to dragging: the handle of a card moves it one place and keeps the focus.
   *
   * @param index the place of the card now
   * @param offset -1 to move it earlier, 1 later
   */
  moveCard(index: number, offset: -1 | 1): void {
    const id = this.items()[index]?.id;
    if (!id) {
      return;
    }
    this.reorder(index, index + offset);
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>(`[data-item="${id}"] .card-handle`)
          ?.focus(),
      { injector: this.injector },
    );
  }

  private reorder(from: number, to: number): void {
    const ids = this.items().map(item => item.id);
    if (from === to || to < 0 || to >= ids.length) {
      return;
    }
    moveItemInArray(ids, from, to);
    // Cards that are hidden right now keep the place they had, after the visible ones.
    const hidden = this.order().filter(id => !ids.includes(id));
    const next = [...ids, ...hidden];
    this.order.set(next);
    try {
      localStorage.setItem(orderKey(this.scope().kind), JSON.stringify(next));
    } catch {
      // The order is only a convenience: without storage it lasts until the page is reloaded.
    }
  }

  /** Retry after the screen failed to load. */
  retry(): void {
    this.cards.reload();
    if (this.isCourse()) {
      this.courseAssignments.reload();
      this.courseDeployments.reload();
      return;
    }
    for (const read of [
      this.tutor,
      this.codeAgent,
      this.activeEvaluator,
      this.evaluatorCandidate,
      this.evaluatorPlaces,
      ...this.singles(),
    ]) {
      if (read.error()) {
        read.reload();
      }
    }
  }

  private discover(scope: LlmScope, card: ProviderCard, context: string): void {
    const request = Symbol();
    this.discoveryRequests.set(card.id, request);
    this.discovery
      .discoverOutcome(scope, card)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(({ models, rejected }) => {
        // An earlier course's response must not populate the current course's selectors.
        if (context === this.discoveryContext && this.discoveryRequests.get(card.id) === request) {
          this.discovered.update(current => ({ ...current, [card.id]: models }));
          this.rejected.update(current => {
            const next = new Set(current);
            if (rejected) {
              next.add(card.id);
            } else {
              next.delete(card.id);
            }
            return next;
          });
        }
      });
  }

  // Gana la última asignación: se muestra quién la hizo y cuándo (decisión del 16/10).
  private assignedLabelOf(assignment: CourseAssignment): string {
    if (!assignment.assignedAt) {
      return '';
    }
    const when = this.format.date(assignment.assignedAt);
    const mine = assignment.assignedByUserId === this.auth.currentUser()?.id;
    return this.i18n.t(
      mine ? 'admin.llm.functions.assignedByMe' : 'admin.llm.functions.assignedByOther',
      { date: when },
    );
  }

  private assignmentOf(fn: LlmFunction): CourseAssignment | undefined {
    return this.assignmentList().find(item => item.function === fn);
  }

  /** What is assigned to the chat moderation as selector values; empty before any assignment. */
  private readonly localChatModerationSaved = signal<FunctionDraft | null>(null);

  /** What is assigned to the chat moderation as selector values; empty before any assignment. */
  readonly chatModerationSaved = computed<FunctionDraft>(() => {
    const local = this.localChatModerationSaved();
    if (local) {
      return local;
    }
    const chain = this.chatModerationChain.error() ? undefined : this.chatModerationChain.value();
    return chain
      ? {
          principal: this.refOf(chain.principalModelDeploymentId),
          backups: chain.backups.map(backup => this.refOf(backup.modelDeploymentId)),
        }
      : EMPTY_DRAFT;
  });

  /**
   * Registers the classifiers that are only discovered, then assigns them to the chat moderation.
   *
   * @param draft the principal and, at most, one backup
   */
  saveChatModeration(draft: FunctionDraft): void {
    const refs = [draft.principal, ...draft.backups].filter((ref): ref is string => !!ref);
    this.chatModerationBusy.set(true);
    this.registered(refs)
      .pipe(
        switchMap(([principal, backup]) =>
          this.models.saveChatModeration(principal, backup ?? null, crypto.randomUUID()),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.localChatModerationSaved.set(draft);
          this.chatModerationBusy.set(false);
          this.toast.success(
            this.i18n.t('admin.llm.chatModeration.toast.saved'),
            this.i18n.t('admin.llm.chatModeration.toast.savedBody'),
          );
          this.cards.reload();
          this.chatModerationChain.reload();
        },
        error: (failure: unknown) => {
          this.chatModerationBusy.set(false);
          this.toastProblem(toProviderProblem(failure));
          this.cards.reload();
        },
      });
  }

  private refOf(deploymentId: string | null): string | null {
    if (!deploymentId) {
      return null;
    }
    return this.choices().find(choice => holds(choice, deploymentId))?.ref ?? null;
  }

  /** Deployment ids of the picked models, registering the ones that are only discovered. */
  private registered(refs: readonly string[]): Observable<string[]> {
    return from(refs).pipe(
      concatMap(ref => {
        const choice = this.choices().find(item => item.ref === ref);
        if (!choice) {
          throw new Error(`Unknown model ${ref}`);
        }
        if (choice.deploymentId) {
          return of(choice.deploymentId);
        }
        return this.providers
          .registerModel(this.keys(), choice.credentialId, choice.modelId, choice.kind ?? undefined)
          .pipe(map(model => model.id));
      }),
      toArray(),
    );
  }

  /**
   * Proposes a platform evaluator. llm-service only calibrates a deployment that holds a candidate
   * slot, which a model registered through `/models` never does: a model already in a slot is
   * reused, any other one is registered in a free slot, never in a held one (that would archive
   * its candidate, maybe the evaluator in use).
   *
   * @param ref selector value of the model
   * @returns the proposed candidate; `NoFreeEvaluatorSlotError` when the three slots are taken
   */
  private proposedEvaluator(ref: string): Observable<EvaluatorDeployment> {
    const choice = this.choices().find(item => item.ref === ref);
    if (!choice) {
      return throwError(() => new Error(`Unknown model ${ref}`));
    }
    const active = this.activeEvaluator.error() ? null : (this.activeEvaluator.value() ?? null);
    return this.models.listEvaluatorCandidates().pipe(
      switchMap(candidates => {
        const held = candidates.find(
          candidate =>
            candidate.candidateSlot !== null &&
            candidate.candidateSlot !== undefined &&
            candidate.state !== DISABLED_EVALUATOR_STATE &&
            (choice.deploymentIds.includes(candidate.id) ||
              (candidate.credentialId === choice.credentialId &&
                candidate.modelId === choice.modelId)),
        );
        if (held) {
          return of(held.id);
        }
        const slot = freeEvaluatorSlot(candidates, active);
        if (slot === null) {
          const droppable = candidates.filter(
            candidate => candidate.id !== active?.id && candidate.state !== 'ACTIVE',
          );
          return throwError(() => new NoFreeEvaluatorSlotError(droppable));
        }
        return this.models
          .createEvaluatorCandidate(choice.credentialId, choice.modelId, slot)
          .pipe(map(candidate => candidate.id));
      }),
      switchMap(deploymentId => this.models.proposeEvaluator(deploymentId)),
    );
  }

  private persist(
    fn: LlmFunction,
    principal: string,
    backups: readonly string[],
  ): Observable<unknown> {
    const courseId = this.courseId();
    if (courseId) {
      return this.models.saveForCourse(courseId, fn, principal, backups);
    }
    const key = crypto.randomUUID();
    switch (fn) {
      case 'TUTOR':
        return this.models.saveTutor(principal, backups, key);
      case 'CODE_AGENT':
        return this.models.saveChain('CODE_AGENT', principal, backups, key);
      case 'EVALUATOR':
        return this.models.proposeEvaluator(principal);
      default:
        return this.models.saveSingle(fn, principal, key);
    }
  }

  private reload(fn: LlmFunction): void {
    this.cards.reload();
    if (this.isCourse()) {
      this.courseAssignments.reload();
      this.courseDeployments.reload();
      return;
    }
    switch (fn) {
      case 'TUTOR':
        this.tutor.reload();
        return;
      case 'CODE_AGENT':
        this.codeAgent.reload();
        return;
      case 'MODERATOR':
        this.moderator.reload();
        return;
      case 'PRACTICAL_GRADER':
        this.practicalGrader.reload();
        return;
      case 'GENERATOR':
        this.generator.reload();
        return;
      case 'AUTHORING':
        this.authoring.reload();
        return;
      case 'OPEN_ANSWER_GRADER':
        this.openAnswerGrader.reload();
        return;
      case 'AGENT':
        this.agent.reload();
        return;
      case 'EMBEDDING':
        this.embedding.reload();
        return;
      default:
        this.evaluatorCandidate.reload();
        // A candidate on a model with no place yet takes one: "N de 3" counts it.
        this.evaluatorPlaces.reload();
    }
  }

  /**
   * @param fn a team role
   * @returns the saved team member, if loaded
   */
  evaluationTeamMember(fn: AssignableEvaluationTeamFunction): EvaluationTeamMember | undefined {
    return memberOf(valueOr(this.evaluationTeam, undefined), fn);
  }

  retryEvaluationTeam(): void {
    this.evaluationTeam.reload();
    this.cards.reload();
  }

  saveEvaluationTeamMember(
    fn: AssignableEvaluationTeamFunction,
    selection: EvaluationTeamSelection,
  ): void {
    if (this.evaluationTeamBusy()[fn] || !this.canWriteEvaluationTeam()) {
      return;
    }
    const name = this.i18n.t(`admin.llm.team.members.${fn}.name`);
    this.evaluationTeamBusy.update(current => ({ ...current, [fn]: true }));
    const choice = this.choices().find(
      item =>
        item.credentialId === selection.credentialId &&
        (item.ref === selection.deploymentId ||
          item.deploymentIds.includes(selection.deploymentId)),
    );
    const registered =
      choice && !choice.deploymentId
        ? this.providers
            .registerModel(GLOBAL_SCOPE, choice.credentialId, choice.modelId, 'chat')
            .pipe(map(model => model.id))
        : of(
            choice?.ref === selection.deploymentId
              ? (choice.deploymentId ?? selection.deploymentId)
              : selection.deploymentId,
          );
    registered
      .pipe(switchMap(id => this.evaluationTeamApi.assign(fn, id, crypto.randomUUID())))
      .subscribe({
        next: () => {
          this.evaluationTeamBusy.update(current => ({ ...current, [fn]: false }));
          this.evaluationTeam.reload();
          this.cards.reload();
          this.toast.success(this.i18n.t('admin.llm.team.saved', { name }));
        },
        error: (failure: unknown) => {
          this.evaluationTeamBusy.update(current => ({ ...current, [fn]: false }));
          const problem = toProviderProblem(failure);
          this.toast.error(
            this.i18n.t('admin.llm.team.saveFailed', { name }),
            problem.error === 'model_limit'
              ? this.i18n.t('admin.llm.functions.limitBody')
              : problem.status === 429
                ? this.i18n.t('admin.llm.common.rateLimited')
                : this.i18n.t('admin.llm.common.unavailable'),
          );
          this.cards.reload();
        },
      });
  }

  private setBusy(fn: LlmFunction, value: boolean): void {
    this.busy.update(current => ({ ...current, [fn]: value }));
  }

  private nameOf(fn: LlmFunction): string {
    return this.i18n.t(`admin.llm.functions.${fn}.name`);
  }

  private savedTitle(fn: LlmFunction): string {
    if (fn === 'EVALUATOR' && !this.isCourse()) {
      return this.i18n.t('admin.llm.functions.toast.candidateSaved');
    }
    return fn === 'EMBEDDING'
      ? this.i18n.t('admin.llm.functions.toast.embeddingSaved')
      : this.i18n.t('admin.llm.functions.toast.saved', { name: this.nameOf(fn) });
  }

  private savedBody(fn: LlmFunction): string {
    if (fn === 'EVALUATOR') {
      return this.i18n.t(
        this.isCourse()
          ? 'admin.llm.functions.toast.coursePendingBody'
          : 'admin.llm.functions.toast.candidateBody',
      );
    }
    return this.i18n.t('admin.llm.functions.toast.savedBody');
  }

  private toastProblem(problem: ProviderProblem, fallbackKey?: string): void {
    this.toast.error(
      this.i18n.t('admin.llm.common.failedTitle'),
      this.problemText(problem, fallbackKey),
    );
  }

  /**
   * The text of a failed call, shared by the toast and the chat banner so both explain the same
   * failure the same way (the provider limit and the rate limit have their own copy).
   *
   * @param problem what failed
   * @param fallbackKey key to use when nothing more specific applies
   * @returns the translated message
   */
  private problemText(problem: ProviderProblem, fallbackKey?: string): string {
    if (problem.error === 'model_limit') {
      return this.i18n.t('admin.llm.functions.limitBody');
    }
    if (problem.status === 429) {
      return this.i18n.t('admin.llm.common.rateLimited');
    }
    const fallback =
      fallbackKey ??
      (problem.status === 0 || problem.status >= 500
        ? 'admin.llm.common.unavailable'
        : 'admin.llm.common.unexpected');
    return this.i18n.t(fallback);
  }
}

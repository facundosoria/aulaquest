import {
  CdkDrag,
  CdkDragDrop,
  CdkDragHandle,
  CdkDropList,
  moveItemInArray,
} from '@angular/cdk/drag-drop';
import { Location, NgTemplateOutlet } from '@angular/common';
import {
  afterNextRender,
  booleanAttribute,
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
  viewChildren,
} from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { Title } from '@angular/platform-browser';
import {
  ActivatedRoute,
  convertToParamMap,
  NavigationEnd,
  Router,
  RouterLink,
} from '@angular/router';
import {
  BreadcrumbService,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { LoggerService } from '../../../../../core/logger/logger.service';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import {
  catchError,
  concatMap,
  EMPTY,
  filter,
  forkJoin,
  from,
  map,
  Observable,
  of,
  Subscription,
  switchMap,
  tap,
  throwError,
  toArray,
} from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericDisclosure,
  GenericDrawer,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericConfirmModal,
  GenericInput,
  GenericPageLoading,
  GenericSelect,
  GenericSelectOption,
  GenericSpinner,
  GenericStep,
  GenericStepper,
  GenericTitle,
  GenericTextarea,
  GenericViewToggle,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { AuthService } from '../../../../../core/auth/auth.service';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import {
  errorBody,
  errorCode,
  errorCodeMessage,
  HttpGenericService,
  withSkipErrorToast,
  skipErrorToast,
} from '../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';

import { CourseCohortDetail } from '../../../../courses/data-access/cohort-detail.models';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { ChallengesService } from '../../../data-access/challenges.service';
import { ChallengeAudienceService } from '../../data-access/challenge-audience.service';
import {
  ChallengeAudienceSelection,
  EVERYONE_AUDIENCE,
  audienceToSelection,
  hasPicks,
  isRestricted,
  sameAudience,
} from '../../data-access/challenge-audience.models';
import { ChallengeAudiencePickerComponent } from '../../ui/challenge-audience-picker/challenge-audience-picker.component';
import { courseAiPermission, courseAiUnreadable } from '../../../utils/course-ai-permission';
import { descriptionToPlain, htmlToPlain } from '../../../utils/challenge-html.util';
import { readChallengeFromState } from '../../../utils/challenge-navigation.util';
import {
  ComposeContentRequest,
  ComposeQuestionRequest,
  LevelKind,
  NavigationMode,
  PresentationMode,
} from '../../data-access/content-catalog.models';
import { ContentCatalogService } from '../../data-access/content-catalog.service';
import { RecalculationConflict } from '../../data-access/content-catalog.models';
import { ManualCorrectionService } from '../../data-access/manual-correction.service';
import { typedCents } from '../../data-access/grade-input';
import {
  DEFAULT_GRADE_SCALE,
  GradeScale,
  formatCents,
  formatInScale,
  fullScoreCents,
  gradeScaleOf,
  toScaleCents,
  toStoredCents,
} from '../../data-access/grade-scale';
import {
  FULL_SCORE_CENTS,
  isWithinSumTolerance,
  pointsFormatProblem,
  rebalancePoints,
  sumToleranceCents,
  toCents,
} from '../../data-access/quiz-points';
import { canApproveQuestion } from '../../data-access/draft-review.rules';
import { statementText } from '../../data-access/statement-code';
import { formatWeight } from '../../data-access/weight-choices';
import {
  BANK_PAGE_SIZE,
  BankPage,
  FieldErrors,
  ImpactSummary,
  MultipleChoiceScoringMode,
  PENALTY_FLOOR,
  TheoryItem,
  TheoryItemBase,
  TheoryItemRequest,
  TheoryItemSummary,
  TheoryItemType,
  TheoryItemImpact,
  WIZARD_ARCADE_KEY,
  QuizSaveFailureReason,
  backendProblemValue,
  hasBackendProblem,
  EditImpactPreview,
  hasAffectedDeliveries,
  isTheoryServiceUnavailable,
  needsConfirmation,
  parseBackendError,
  summarizeImpacts,
  theoryServiceRetryAfterSeconds,
} from '../../data-access/theory-bank.models';
import { TheoryBankService, bankPageRequest } from '../../data-access/theory-bank.service';
import {
  ALL_CATEGORIES,
  UNCATEGORIZED,
  hasParent,
  categoryRows,
} from '../../data-access/item-category.models';
import { ItemCategoryService } from '../../data-access/item-category.service';
import { ItemCategoriesDrawerComponent } from '../item-categories-drawer/item-categories-drawer.component';
import { ItemCategoryPickerComponent } from '../../ui/item-category-picker/item-category-picker.component';
import { AiQuizContext, AiQuizDraft, AiQuizResult } from '../../data-access/ai-quiz.rules';
import { AiDraftReviewComponent } from '../../ui/ai-draft-review/ai-draft-review.component';
import { GENERATOR_ENABLED } from '../../generator-flag';
import { AiQuizDialogComponent } from '../../ui/ai-quiz-dialog/ai-quiz-dialog.component';
import { THEORY_HELP_TOPICS } from '../../help-topics';
import {
  AddPanelTab,
  PickedLine,
  QuizAddPanelComponent,
} from '../../ui/quiz-composer/quiz-add-panel.component';
import { QuizBankPanelComponent } from '../../ui/quiz-composer/quiz-bank-panel.component';
import {
  DraftSelection,
  McGrading,
  NOT_AUTHORED_TYPES,
  QUIZ_QUESTION_TYPES,
  QuizBankRow,
  QuizQuestionRow,
  QuizSelection,
  ReviewDetail,
} from '../../ui/quiz-composer/quiz-composer.models';
import { QuizEditSeed, quizEditSeed } from '../../ui/quiz-composer/quiz-edit-seed';
import {
  DEFAULT_DRAW_COUNT,
  POOL_RULE,
  adjacentFittingCount,
  clampDrawCount,
  nearestFittingCount,
  poolPointsFit,
  poolRules,
  poolShareCents,
} from '../../ui/quiz-composer/quiz-pool-rules';
import { QuizQuestionRowComponent } from '../../ui/quiz-composer/quiz-question-row.component';
import { QuizReviewStepComponent } from '../../ui/quiz-composer/quiz-review-step.component';
import { QuizScoreFooterComponent } from '../../ui/quiz-composer/quiz-score-footer.component';
import {
  FormSteps,
  TheoryItemFormComponent,
} from '../../ui/theory-item-form/theory-item-form.component';
import { QuestionWorkspaceComponent } from '../../ui/question-workspace/question-workspace.component';
import { QuestionTypeChoice } from '../../ui/question-type-picker/question-type-picker.component';
import { questionTypeChoicesOf } from '../../ui/question-type-picker/question-type-choices';
import { RecalculationConfirmComponent } from '../../ui/recalculation-confirm/recalculation-confirm.component';
import {
  authoringParentCrumbs,
  ChallengeAuthoringContext,
  nodeHandBackState,
  readChallengeAuthoringContext,
} from '../../../utils/challenge-authoring-context.util';
import { challengeErrorStatus } from '../../../data-access/challenge-error-message';

export type { QuizSelection } from '../../ui/quiz-composer/quiz-composer.models';

/**
 * A bank question the composition writes before composing: a new draft, created in the course of the
 * authoring link (HU111), or an edited bank question.
 */
type BankWrite =
  | { kind: 'create'; key: string; request: TheoryItemRequest; cohortId: string }
  | { kind: 'update'; key: string; itemId: number; request: TheoryItemRequest };

/** An edit of a bank question: the only writes that ask for their impact first (HU51). */
type BankUpdate = Extract<BankWrite, { kind: 'update' }>;

/**
 * The edits of the questions the quiz being edited already had: they belong to its copies, not to the bank.
 * @param writes every bank write of the save
 * @param edit the quiz as it was loaded
 * @returns the edits that go with the replace of the quiz
 */
function savedCopyEdits(writes: readonly BankWrite[], edit: QuizEditSeed): BankUpdate[] {
  const copies = new Set(edit.selections.map(selection => selection.item.itemId));
  return writes.filter(
    (write): write is BankUpdate => write.kind === 'update' && copies.has(write.itemId),
  );
}

/** HU51: the impact of one bank edit, with the edit it was asked for (its item and its body, fase 5.3.6). */
interface EditPreview {
  key: string;
  itemId: number;
  request: TheoryItemRequest;
  impact: TheoryItemImpact;
}

/** HU51: a composition save held until the professor confirms the recalculation of its bank edits. */
interface PendingSave {
  id: string;
  /**
   * HU51: the authoring link at the time of saving, not of the first visit: the page is reused across
   * challenges. Its course goes with the composition and its return URL takes the professor back, so one
   * save never mixes two links.
   */
  context: ChallengeAuthoringContext;
  selections: QuizSelection[];
  gradeScale: GradeScale;
  /** How the student goes through it (HU74, HU100), as chosen when saving. */
  navigation: NavigationMode;
  levelKind: LevelKind;
  randomOrder: boolean;
  /** Question pool: how many questions each student gets, or null when every student gets them all. */
  drawCount: number | null;
  writes: BankWrite[];
  /** The edits that recalculate: they are sent with `recalculationConfirmed`. */
  confirmedKeys: ReadonlySet<string>;
}

interface DraftSaveError {
  draftKey: string;
  error: unknown;
}

interface DraftBatchSaveError {
  failures: readonly DraftSaveError[];
}

type BankWriteOutcome =
  { ok: true; key: string; item: TheoryItemBase } | { ok: false; draftKey: string; error: unknown };

/**
 * Where the professor asked to go while the composition is unsaved. `route` is a navigation
 * started outside the page (sidebar, navbar, browser Back) that the route guard held back.
 */
type PendingNavigation = { kind: 'route'; url: string } | null;

/** The question open in the editor drawer. */
interface EditorState {
  /** Grows on every opening, so the form starts again from its seed. */
  session: number;
  /** The question being edited, or null for a new one. */
  key: string | null;
  /** Null while a new question still has no type. */
  type: TheoryItemType | null;
  /** HU122: the types a new question went through, each with its own form and what it holds. */
  visited: TheoryItemType[];
  fieldErrors: FieldErrors;
  /**
   * A new question written from the bank drawer: it is created in the bank at once, in the background,
   * and added to the quiz, instead of waiting for the quiz to be saved as a unique question.
   */
  intoBank?: boolean;
  /** A question that could not be created, put back so the professor can fix it and send it again. */
  seed?: TheoryItemRequest;
  /**
   * Written in the «Escribir» tab of the wizard's «Agregar preguntas» panel (Figma 2.11a): the form
   * is drawn in the panel, and the question waits in «Elegidas» instead of joining the quiz.
   */
  staged?: boolean;
}

/** The steps of the composition, in order. */
type ComposeStep = 'compose' | 'review';
const COMPOSE_STEPS: readonly ComposeStep[] = ['compose', 'review'];

/**
 * What every composition saves as its presentation. The professor no longer picks the view: the
 * student chooses classic or arcade when the attempt opens (HU97).
 */
const CLASSIC_PRESENTATION: PresentationMode = 'CLASSIC';

/**
 * A quiz opened to be edited: loading its questions, ready to edit, or failed to load. `idle` is the
 * composer creating a quiz. Attempts do not close it: saving creates a new version.
 */
type EditLoad = 'idle' | 'loading' | 'ready' | 'forbidden' | 'failed';

/** The attempts of the quiz being edited, which keep their version when it is saved. */
interface EditAttempts {
  open: number;
  submitted: number;
}

type PreviewErrorMap = Readonly<Record<number, boolean>>;

const ALL_TYPES = 'ALL';
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const TOTAL_MISMATCH_KEY = 'content.points.total_mismatch';
/** The reasons the backend gives for a refused draw rule (`errors.byCode.content.draw_rule.<reason>`). */
const DRAW_RULE_REASONS: readonly string[] = [
  'not_enough_questions',
  'points_mismatch',
  'teacher_review_not_allowed',
  'wizard_not_allowed',
  'duplicated',
  'unknown',
];
/** Pause after the last keystroke before the bank is searched. */
export const BANK_SEARCH_DEBOUNCE_MS = 300;

const isDraftSaveError = (value: unknown): value is DraftSaveError =>
  typeof value === 'object' && value !== null && 'draftKey' in value;

const isDraftBatchSaveError = (value: unknown): value is DraftBatchSaveError =>
  typeof value === 'object' && value !== null && 'failures' in value;

const rawStatusOf = (error: unknown): number | null => {
  const status = httpStatusOf(error);
  if (status !== null) return status;
  return typeof error === 'object' &&
    error !== null &&
    typeof (error as { status?: unknown }).status === 'number'
    ? (error as { status: number }).status
    : null;
};

const shouldAbortBankWrites = (error: unknown): boolean => {
  if (isTheoryServiceUnavailable(error)) return true;
  const status = rawStatusOf(error);
  return status !== null && (status === 0 || status === 401 || status === 403 || status >= 500);
};

/**
 * What the editor opens with when a question already has an edit of the professor: the edit
 * itself, shaped as the item the form reads.
 */
const itemFromRequest = (request: TheoryItemRequest, base?: TheoryItemBase): TheoryItem => ({
  itemId: base?.itemId ?? 0,
  itemVersionId: base?.itemVersionId ?? 0,
  versionNumber: base?.versionNumber ?? 1,
  authorId: base?.authorId ?? '',
  totalVersions: base?.totalVersions ?? 1,
  createdAt: base?.createdAt ?? '',
  statement: request.statement,
  type: request.type,
  payload: request.payload,
  criterion: request.criterion ?? null,
});

/**
 * Composition of a theoretical quiz in one workspace: the bank next to the quiz, points that
 * are shared out evenly by the composer, the editor and the student
 * view in side drawers, and a single save. No steps: every decision is visible at once.
 */
@Component({
  selector: 'app-compose-quiz-page',
  imports: [
    AiDraftReviewComponent,
    AiQuizDialogComponent,
    OverlayFocusDirective,
    CdkDrag,
    CdkDragHandle,
    CdkDropList,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericDisclosure,
    GenericDrawer,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    GenericConfirmModal,
    GenericInput,
    GenericPageLoading,
    ItemCategoriesDrawerComponent,
    ItemCategoryPickerComponent,
    GenericSelect,
    GenericSpinner,
    GenericStepper,
    GenericTitle,
    GenericTextarea,
    GenericViewToggle,
    NgTemplateOutlet,
    RouterLink,
    TPipe,
    HelpHintComponent,
    QuizAddPanelComponent,
    QuizBankPanelComponent,
    QuizQuestionRowComponent,
    QuizReviewStepComponent,
    ChallengeAudiencePickerComponent,
    QuizScoreFooterComponent,
    TheoryItemFormComponent,
    QuestionWorkspaceComponent,
    RecalculationConfirmComponent,
  ],
  templateUrl: './compose-quiz-page.component.html',
  styleUrl: './compose-quiz-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.is-embedded]': 'embedded()' },
})
export class ComposeQuizPageComponent {
  protected readonly helpTopics = THEORY_HELP_TOPICS;
  private readonly httpService = inject(HttpGenericService);
  private readonly contentCatalog = inject(ContentCatalogService);
  private readonly corrections = inject(ManualCorrectionService);
  private readonly challenges = inject(ChallengesService);
  private readonly audienceService = inject(ChallengeAudienceService);
  private readonly auth = inject(AuthService);
  private readonly permissions = inject(PermissionsService);
  private readonly cohortContext = inject(CohortContextFacade);
  private readonly bankService = inject(TheoryBankService);
  private readonly categoryService = inject(ItemCategoryService);
  private readonly router = inject(Router);
  private readonly location = inject(Location, { optional: true });
  private readonly route = inject(ActivatedRoute, { optional: true });
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly title = inject(Title);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly breadcrumbs = inject(BreadcrumbService);
  private readonly courses = inject(CoursesService);
  private readonly logger = inject(LoggerService);

  private readonly queryParamSignal = this.route?.queryParamMap
    ? toSignal(this.route.queryParamMap, { initialValue: this.route.snapshot.queryParamMap })
    : null;

  /** The authoring context of the URL, with the course an embedding page gives when it has none. */
  readonly authoringContext = computed<ChallengeAuthoringContext>(() => {
    this.challengeId();
    const map = this.queryParamSignal?.() ?? this.route?.snapshot.queryParamMap ?? null;
    return this.withHostCourse(readChallengeAuthoringContext(map));
  });

  /**
   * Embedded in the challenge steps, the address of that page asking it to reopen «Contenido»
   * (its `resume=content`); null on the quiz's own page.
   */
  private hostResumeUrl(): string | null {
    if (!this.embedded()) return null;
    const tree = this.router.parseUrl(this.router.url);
    tree.queryParams = { ...tree.queryParams, resume: 'content' };
    return this.router.serializeUrl(tree);
  }

  /** The history link's query: embedded, its way back is the step the professor left, not the quiz page. */
  protected readonly historyQuery = computed<ChallengeAuthoringContext>(() => {
    const context = this.authoringContext();
    const returnUrl = this.hostResumeUrl();
    return returnUrl ? { ...context, returnUrl, returnTo: 'content' } : context;
  });

  /** Embedded, the browser back from the history lands on «Contenido» too, not on the first step. */
  protected leaveForHistory(): void {
    const returnUrl = this.hostResumeUrl();
    if (returnUrl) this.location?.replaceState(returnUrl, '', this.location.getState());
  }

  readonly courseCohortId = computed(() => this.authoringContext().courseCohortId ?? null);

  /** HU110: the categories are those of the course of the context; none outside a course. */
  private readonly followCategoryCourse = effect(() =>
    this.categoryService.useCourse(this.courseCohortId() ?? undefined),
  );

  private readonly crumbCourse = rxResource({
    params: () => this.courseCohortId() ?? undefined,
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  readonly parentCrumb = computed<ParentCrumb>(() => {
    const courseId = this.courseCohortId();
    if (courseId) {
      const course = this.crumbCourse.hasValue() ? this.crumbCourse.value() : undefined;
      const courseLabel = course ? cohortDisplayName(course) : null;
      return authoringParentCrumbs(
        courseId,
        courseLabel,
        this.authoringContext().returnUrl,
        this.i18n,
      );
    }
    return { label: this.i18n.t('navbar.items.courses'), path: '/courses' };
  });
  private previousChallengeId: string | undefined;
  private draftSequence = 0;
  private editorSession = 0;
  private searchTimer: ReturnType<typeof setTimeout> | null = null;
  /** The save in flight, kept so it can be cancelled when the composition is abandoned. */
  private saveSubscription: Subscription | undefined;
  /**
   * HU51: the impact preview in flight. Apart from the save: with no bank edit the preview emits at once
   * and starts the save inside its own subscribe, so one field for both would lose the save.
   */
  private previewSubscription: Subscription | undefined;
  /** The bulk bank fetch in flight, cancelled when the composition is reset or left. */
  private addAllSubscription: Subscription | undefined;
  /** Set while a navigation the professor already confirmed (or a finished save) leaves the page. */
  private leaveConfirmed = false;

  /** Engine challenge UUID bound by `/authoring/:challengeId`. */
  readonly challengeId = input<string>();
  /**
   * The query parameter edit=1 opens the quiz the challenge already has instead of an empty one. The
   * router binds it here; anything else composes a new quiz as always.
   */
  readonly edit = input<string | undefined>();
  /**
   * Inside another page (the «Contenido» step of adding a challenge to a course): no heading, no
   * steps and no review of its own, and saving reports `saved` instead of leaving. The page that
   * holds it calls `save(id)` once the challenge exists.
   */
  readonly embedded = input(false);
  /**
   * Embedded in the new challenge wizard (Figma 2.8a–f): one «Agregar preguntas» menu, the rows with
   * a ⋮ menu, the score on its own line and «Cómo se responde» as selects. What is saved is the same.
   */
  readonly wizard = input(false);
  /** Read-only inspection: shows the loaded quiz while disabling every write action. */
  readonly readOnly = input(false, { transform: booleanAttribute });
  /** The wizard tried to go on without the questions a published challenge needs (Figma 2.8d). */
  readonly contentMissing = input(false);
  /** The course new questions belong to, when the URL has none (an embedding page passes it). */
  readonly hostCourseCohortId = input<string | null>(null);
  /** Embedded: the challenge the page that holds the composer is writing, for "Crear con IA". */
  readonly hostChallenge = input<AiQuizContext | null>(null);
  /** Documents the generator should start with, e.g. the contents of the section being recovered. */
  readonly suggestedDocumentIds = input<readonly string[]>([]);
  /** Titles of those documents, to match when the generator catalog uses other ids. */
  readonly suggestedDocumentNames = input<readonly string[]>([]);
  /** Opens «Crear con IA» once the course allows it, for the guided recovery flow. */
  readonly autoOpenAi = input(false);
  /** Whether the AI dialog builds its request by itself, for the guided recovery flow. */
  readonly autoGenerateAi = input(false);
  /** Whether the section contents behind the suggested material are already loaded. */
  readonly suggestedDocumentsReady = input(true);
  /** Backoff for automatic retries of the AI request; empty keeps the manual retry only. */
  readonly aiRetryDelaysMs = input<readonly number[]>([]);
  /** Every automatic retry of the AI request failed. */
  readonly aiRetryExhausted = output<void>();
  /** Embedded: the quiz of this challenge was saved. */
  readonly saved = output<string>();
  /** Embedded: the save stopped (failed or cancelled); its reason is shown here as always. */
  readonly saveFailed = output<QuizSaveFailureReason>();
  /**
   * Embedded: the save is waiting for the professor's answer in a dialog of this page (questions still
   * to review, or a draw that changes nothing). The host brings this step into view, where the dialog is.
   */
  readonly saveHeld = output<void>();
  readonly isEditing = computed(() => this.edit() === '1');
  /**
   * Bumped on every finished navigation: a hand-over that reuses the same challenge id carries a
   * fresh state, and the title below must read it again instead of keeping the previous one.
   */
  private readonly handOverTick = signal(0);
  /** Challenge handed over by the screen that navigated here; none on a direct visit or refresh. */
  private readonly authoredTitle = computed(() => {
    this.handOverTick();
    return (
      readChallengeFromState(this.location?.getState() ?? null, this.challengeId())?.title ?? ''
    );
  });
  /** Heading and tab name: the title the professor wrote when known, the screen name otherwise. */
  readonly headingTitle = computed(() => {
    this.i18n.lang();
    return (
      this.authoredTitle() || this.i18n.t(this.isEditing() ? 'myQuiz.edit.title' : 'myQuiz.title')
    );
  });
  /** The query of the link to the preview of this version: it comes back to this editor. */
  readonly previewQuery = computed(() => ({
    from: 'editor',
    challengeId: this.challengeId(),
    ...this.authoringContext(),
  }));
  readonly challenge = this.challenges.getChallengeResource(() => this.challengeId()?.trim());
  private readonly authoredChallenges = this.challenges.getCatalogResource(
    () => ({ type: 'THEORETICAL', includeArchived: true, size: 50 }),
    () => !!this.challengeId(),
  );
  /** The challenge, undefined while it loads or when its read failed: `value()` throws on an error. */
  private readonly loadedChallenge = computed(() =>
    this.challenge.hasValue() ? this.challenge.value() : undefined,
  );
  /**
   * Whether the course of the link has answered, so "read only" is a fact and not the instant before the
   * course loads (the context is empty until then). Without a course there is nothing to wait for.
   */
  readonly courseContextReady = computed(() => {
    const courseId = this.courseCohortId();
    if (!courseId) return true;
    return (
      !this.cohortContext.isLoading() &&
      (this.cohortContext.cohort()?.id === courseId || !!this.cohortContext.error())
    );
  });
  readonly canWriteQuiz = computed(() => {
    const challenge = this.loadedChallenge();
    if (this.isEditing() && (!challenge || challenge.status === 'ARCHIVED')) {
      return false;
    }
    const role = this.auth.currentUser()?.role;
    if (!this.permissions.can('writeTheoreticalQuizzes')) return false;
    const membership = this.cohortContext.membership();
    const courseId = this.courseCohortId();
    if (courseId && membership && membership.courseCohortId !== courseId) {
      return false;
    }
    return courseId
      ? this.cohortContext.cohort()?.id === courseId && this.cohortContext.canWrite()
      : role === 'PROFESSOR';
  });
  readonly canDeactivate = computed(() => {
    if (!this.isEditing() || this.loadedChallenge()?.status !== 'PUBLISHED') return false;
    const user = this.auth.currentUser();
    return (
      user?.role === 'ADMIN' ||
      !!(
        this.authoredChallenges.hasValue() ? this.authoredChallenges.value() : undefined
      )?.content.some(
        challenge => challenge.id === this.challengeId() && challenge.authorId === user?.id,
      )
    );
  });
  readonly checkingDeactivation = signal(false);
  readonly deactivationError = signal<string | null>(null);
  readonly confirmDeactivationOpen = signal(false);
  readonly deactivating = signal(false);
  // Embedded in a node there is no recalculation to settle: the page that holds it owns that.
  readonly conflictsResource = this.contentCatalog.conflictsResource(() =>
    this.embedded() ? undefined : (this.courseCohortId() ?? undefined),
  );
  readonly conflicts = computed(() =>
    (this.conflictsResource.hasValue() ? (this.conflictsResource.value() ?? []) : []).filter(
      item => item.contentId === this.currentContentId(),
    ),
  );
  readonly correctingConflict = signal<string | null>(null);
  readonly selectedConflict = signal<string | null>(null);
  readonly conflictPoints = signal('');
  readonly conflictReason = signal('');
  readonly conflictError = signal<string | null>(null);
  readonly canCorrect = computed(
    () => this.canWriteQuiz() && this.permissions.can('correctTheoreticalAnswers'),
  );
  readonly pointsImpactCount = signal<number | null>(null);
  /** The weighting change told like any other recalculation: totals only, in the same side panel. */
  readonly pointsImpactSummary = computed<ImpactSummary | null>(() => {
    const submissions = this.pointsImpactCount();
    return submissions
      ? { submissions, requeuedAnswers: 0, contents: [], questions: [{ label: '', submissions }] }
      : null;
  });
  private pendingPoints: ComposeQuestionRequest[] | null = null;
  /** Where the quiz being edited is: asked for, ready, refused by the Motor, or failed to load. */
  readonly editLoad = signal<EditLoad>('idle');
  /**
   * The attempts of the quiz being edited, shown above the composer: they keep the version they
   * answered, and the attempts opened after saving get the new one. Null when it has none.
   */
  readonly editAttempts = signal<EditAttempts | null>(null);
  /** Whether the composer shows its workspace: always when creating, once loaded when editing. */
  readonly showComposer = computed(
    () =>
      (this.canWriteQuiz() || this.readOnly()) &&
      (!this.isEditing() || this.editLoad() === 'ready'),
  );
  /** The quiz as it was loaded to edit; null when composing a new one. */
  private editSeed: QuizEditSeed | null = null;
  /**
   * The course the loaded quiz belongs to. The backend fixes it at creation and refuses an edit that sends
   * another one, so the course of the page (a node of another course) never travels in its place. Undefined
   * when the read does not say (an older backend): the course of the page goes, as before.
   */
  private editCohortId: string | null | undefined = undefined;
  readonly currentContentId = computed(() => {
    this.editLoad();
    return this.editSeed?.contentId;
  });
  private editSubscription: Subscription | undefined;
  readonly selected = signal<QuizSelection[]>([]);

  /** Whether the "Crear con IA" dialog is open. */
  readonly aiQuizOpen = signal(false);
  private autoOpenAiHandled = false;
  private readonly autoOpenAiWhenReady = effect(() => {
    if (this.autoOpenAiHandled || !this.autoOpenAi() || this.aiQuizOpen()) return;
    if (!this.canCreateAiQuiz()) return;
    this.autoOpenAiHandled = true;
    untracked(() => this.aiQuizOpen.set(true));
  });
  private readonly queryParamMap = toSignal(this.route?.queryParamMap ?? EMPTY, {
    initialValue: this.route?.snapshot.queryParamMap ?? convertToParamMap({}),
  });

  /**
   * The questions "Crear con IA" generated, waiting for the professor's review; null when there are
   * none. The page keeps it, not the review, so it survives moving between the steps.
   */
  readonly aiDraft = signal<AiQuizDraft | null>(null);

  /** Generated questions neither added nor discarded: saving asks about them first. */
  readonly aiPendingCount = computed(
    () =>
      this.aiDraft()?.draft.questions.filter(question => question.reviewStatus !== 'DISCARDED')
        .length ?? 0,
  );

  /** A save held until the professor says what to do with the AI questions still to review. */
  readonly aiSaveHeld = signal<{ challengeId?: string } | null>(null);
  /** A save whose draw gives every student all the questions, waiting for the professor's choice. */
  readonly drawAllHeld = signal<{ challengeId?: string } | null>(null);

  /**
   * The course the AI questions land in, taken from the authoring link like the one the quiz is
   * published in (HU51), or from the page that embeds the composer. Without a course there is
   * nowhere to put them, so the button is not offered.
   */
  readonly aiQuizCohortId = computed(() => {
    this.challengeId();
    return GENERATOR_ENABLED && !this.isEditing()
      ? (readChallengeAuthoringContext(this.queryParamMap()).courseCohortId ??
          this.courseCohortId() ??
          undefined)
      : undefined;
  });
  // Writing the questions is a write to the course: the course's AI switch alone would open it to read-only roles.
  /**
   * What "Crear con IA" starts its request from, as plain text: what the page that holds the
   * composer is writing, or else the challenge handed over or found among the professor's, or at
   * least the title of the link.
   */
  readonly aiQuizContext = computed((): AiQuizContext => {
    const host = this.hostChallenge();
    if (host) return host;
    this.handOverTick();
    const id = this.challengeId();
    const challenge =
      readChallengeFromState(this.location?.getState() ?? null, id) ??
      (this.authoredChallenges.hasValue()
        ? this.authoredChallenges.value()?.content.find(candidate => candidate.id === id)
        : undefined);
    return {
      title: htmlToPlain(challenge?.title ?? '').trim() || this.authoringContext().title,
      description: descriptionToPlain(challenge?.description ?? '').trim(),
      difficulty: challenge?.difficulty,
    };
  });
  readonly canCreateAiQuiz = computed(
    () =>
      this.canWriteQuiz() &&
      this.aiQuizCohortId() !== undefined &&
      this.authoringCourseAi() === 'allowed',
  );
  /** The wizard's «Agregar preguntas» panel (Figma 2.11) and its open tab. */
  readonly addOpen = signal(false);
  readonly addTab = signal<AddPanelTab>('write');
  /**
   * The IA tab was opened since the panel was: its form (and the read of the material) starts then,
   * and stays while the professor moves to another tab, so a running request is not dropped.
   */
  readonly aiTabVisited = signal(false);
  /** Closing the panel with questions picked asks first; the panel hides meanwhile. */
  readonly addDiscardPending = signal(false);
  /** The AI drafts ticked in the panel, by id. */
  readonly aiPicked = signal<ReadonlySet<string>>(new Set());
  private readonly aiPicker = viewChild(AiDraftReviewComponent);
  /** The AI drafts of the panel are being approved and brought into the bank. */
  readonly addingPicked = computed(() => this.aiPicker()?.adding() ?? false);

  /**
   * «Elegidas»: what «Añadir al desafío» adds, with the tab it came from. A question written in
   * «Escribir» is not here: it joins the quiz as soon as it is added.
   */
  readonly pickedLines = computed((): PickedLine[] => [
    ...[...this.bankChecked().values()].map(item => ({
      key: `bank-${item.itemVersionId}`,
      statement: statementText(item.statement).trim(),
      origin: 'bank' as const,
    })),
    ...(this.aiDraft()?.draft.questions ?? [])
      .filter(question => this.aiPicked().has(question.id) && question.reviewStatus !== 'DISCARDED')
      .map(question => ({
        key: `ai-${question.id}`,
        statement: question.statement,
        origin: 'ai' as const,
      })),
  ]);

  /** The questions written in «Escribir» and added to the quiz during this opening of the panel. */
  readonly writtenAdded = signal(0);

  /**
   * 1 while the form of «Escribir» holds a complete question that «Añadir al desafío» would take. A
   * question written in steps counts before its last step too; the button then waits for it
   * ({@link writtenBeforeLastStep}) and says why.
   */
  readonly pendingWritten = computed(() => {
    const form = this.editor()?.staged ? this.editorForm() : undefined;
    return form?.dirty() && form.isComplete() && !this.editorCourseLoading() ? 1 : 0;
  });

  /** «Tipo de pregunta» of the «Escribir» tab: the same types as the editor's panel. */
  readonly typeSelectOptions = computed<GenericSelectOption[]>(() =>
    this.questionTypeChoices().map(choice => ({ value: choice.type, label: choice.title })),
  );

  /** «N tipos: verdadero o falso, respuesta corta, … y más.», from the real catalog. */
  readonly typesHint = computed(() => {
    const choices = this.questionTypeChoices();
    return this.i18n.t('myQuiz.wizard.panel.typesHint', {
      count: choices.length,
      some: choices
        .slice(0, 4)
        .map(choice => choice.title.toLocaleLowerCase(this.i18n.locale()))
        .join(', '),
    });
  });

  /** Opens the panel on «Escribir», with a blank question of the type Figma starts with. */
  openAddPanel(): void {
    if (this.readOnly()) return;
    this.addTab.set('write');
    this.addOpen.set(true);
    this.openStagedEditor();
  }

  private openStagedEditor(type?: TheoryItemType | null): void {
    const types = this.questionTypeChoices().map(choice => choice.type);
    const first =
      type ?? (types.includes('MULTIPLE_CHOICE') ? 'MULTIPLE_CHOICE' : (types[0] ?? null));
    this.openEditor({
      key: null,
      type: first,
      visited: first ? [first] : [],
      fieldErrors: {},
      staged: true,
    });
  }

  onAddTab(tab: AddPanelTab): void {
    this.addTab.set(tab);
    if (tab === 'ai') this.aiTabVisited.set(true);
  }

  /** The ✕ of «Elegidas»: it leaves the pick (a question created in the bank stays in the bank). */
  removePicked(key: string): void {
    if (key.startsWith('bank-')) {
      const id = Number(key.slice('bank-'.length));
      this.bankChecked.update(values => {
        const next = new Map(values);
        next.delete(id);
        return next;
      });
    } else if (key.startsWith('ai-')) {
      const id = key.slice('ai-'.length);
      this.aiPicked.update(values => new Set([...values].filter(value => value !== id)));
    }
  }

  /** The panel's X, Esc or «Cancelar»: with something picked or written, it asks first. */
  requestCloseAdd(): void {
    if (!this.addOpen() || this.addingPicked()) return;
    const written = this.editor()?.staged && this.editorForm()?.dirty();
    if (this.pickedLines().length > 0 || written) {
      this.addDiscardPending.set(true);
      return;
    }
    this.closeAdd();
  }

  /** Closes the panel and drops what was picked; the AI request stays in the generator. */
  closeAdd(): void {
    this.addOpen.set(false);
    this.writtenAdded.set(0);
    this.addDiscardPending.set(false);
    this.aiTabVisited.set(false);
    this.bankChecked.set(new Map());
    this.aiPicked.set(new Set());
    this.aiDraft.set(null);
    if (this.editor()?.staged) this.closeEditor();
  }

  /**
   * «Añadir al desafío»: the question being written (if it is half written, the panel stays and
   * says what is missing) and the ticked bank questions join the quiz at once; the ticked AI drafts
   * are approved and brought into the bank first, and the panel closes once they are in.
   */
  confirmPicked(): void {
    const state = this.editor();
    const form = this.editorForm();
    // A question written in steps is added only from its last one, as «Agregar esta pregunta». From
    // «Banco» or «IA» the picks still go in, and that question stays in «Escribir» to be finished.
    const keepWriting = this.writtenBeforeLastStep();
    if (keepWriting && this.addTab() === 'write') return;
    if (state?.staged && state.type && form?.dirty() && !keepWriting) {
      if (!form.isComplete()) {
        this.externalEditorProblems.set([]);
        this.showEditorProblems.set(true);
        // The problems are told under the form, in «Escribir».
        this.addTab.set('write');
        return;
      }
      this.addWritten(state.type, form.buildRequest());
    }
    const bankItems = [...this.bankChecked().values()];
    if (bankItems.length) this.addItems(bankItems);
    this.bankChecked.set(new Map());
    const picker = this.aiPicker();
    if (picker && this.pickedLines().length > 0) {
      picker.addPicked();
      return;
    }
    this.closeAddOrKeepWriting();
  }

  /**
   * After adding the picks: the panel closes, unless «Escribir» holds a question still in its steps.
   * Closing would throw it away, so the panel stays there for the professor to finish it.
   */
  private closeAddOrKeepWriting(): void {
    if (this.writtenBeforeLastStep()) {
      this.aiPicked.set(new Set());
      this.addTab.set('write');
      return;
    }
    this.closeAdd();
  }

  /** «Cambiar y generar otras»: back to the AI form; the drafts stay in the generator. */
  regenerateAi(): void {
    this.aiDraft.set(null);
    this.aiPicked.set(new Set());
  }

  readonly draftErrors = signal<Readonly<Record<string, FieldErrors>>>({});
  readonly pendingNavigation = signal<PendingNavigation>(null);
  /** The bank drawer; the bank is fetched only while it is open. */
  readonly bankOpen = signal(false);
  /** Questions being created in the bank from the drawer: the professor keeps writing meanwhile. */
  readonly bankCreating = signal(0);
  /** The last question of the drawer that could not be created, in words; empty when none. */
  readonly bankCreateError = signal('');
  /** The last question the drawer added to the quiz, so the editor that stays open can say so. */
  readonly bankAdded = signal('');
  /** The last question the bank refused, with what the backend said of its fields, to write it again. */
  readonly bankFailed = signal<{ request: TheoryItemRequest; fieldErrors: FieldErrors } | null>(
    null,
  );
  /** The side panel of the categories of the course is open. */
  readonly categoriesOpen = signal(false);

  /** The select of the panel: one category, or none (an empty value). */
  setStagedCategory(value: string): void {
    this.bankCategoryIds.set(value ? [Number(value)] : []);
  }
  /** The categories of the course, for the question being written into the bank. */
  readonly courseCategories = computed(() =>
    this.categoryService.categories.hasValue() ? this.categoryService.categories.value() : [],
  );
  /** The categories chosen for the question being written into the bank; none is fine. */
  readonly bankCategoryIds = signal<number[]>([]);
  /** The category the panel's question went into: a subcategory chosen shows its parent above. */
  private readonly stagedPick = computed(() =>
    this.courseCategories().find(category => category.id === this.bankCategoryIds()[0]),
  );
  /** The category of the question written in the «Agregar preguntas» panel: one, or none. */
  readonly stagedCategory = computed(() => {
    const pick = this.stagedPick();
    if (pick && hasParent(pick)) return String(pick.parentId);
    return String(this.bankCategoryIds()[0] ?? '');
  });
  /** The subcategory chosen under that category, or none. */
  readonly stagedSubcategory = computed(() => {
    const pick = this.stagedPick();
    return pick && hasParent(pick) ? String(pick.id) : '';
  });
  /** «Sin subcategoría» and the subcategories of the category chosen; none if it has none. */
  readonly stagedSubcategoryOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const parent = this.stagedCategory();
    const children = this.courseCategories()
      .filter(category => hasParent(category) && String(category.parentId) === parent)
      .sort((a, b) => a.name.localeCompare(b.name));
    if (children.length === 0) return [];
    return [
      { value: '', label: this.i18n.t('myQuiz.wizard.panel.noSubcategory') },
      ...children.map(category => ({ value: String(category.id), label: category.name })),
    ];
  });
  /** A subcategory of the panel's select, or back to its category alone (an empty value). */
  setStagedSubcategory(value: string): void {
    this.setStagedCategory(value || this.stagedCategory());
  }
  readonly stagedCategoryOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('myQuiz.wizard.panel.noCategory') },
      ...categoryRows(this.courseCategories())
        .filter(({ depth }) => depth === 0)
        .map(({ category }) => ({ value: String(category.id), label: category.name })),
    ];
  });
  readonly bankType = signal<TheoryItemType | undefined>(undefined);
  readonly bankPage = signal(0);
  readonly bankSearch = signal('');
  readonly bankSearchInput = signal('');
  /** HU110: a category id, `NONE` for the questions without one, or undefined for every question. */
  readonly bankCategory = signal<string | undefined>(undefined);
  /** True while every question of the filter is being fetched to add them all. */
  readonly addingAll = signal(false);
  readonly addAllFailed = signal(false);
  /** Bank questions ticked to be added together, kept across pages. */
  readonly bankChecked = signal<ReadonlyMap<number, TheoryItemSummary>>(new Map());
  readonly submitting = signal(false);
  readonly submitError = signal<string | null>(null);
  /** HU51: the added-up impact of the bank edits waiting for the professor's confirmation. */
  readonly impact = signal<ImpactSummary | null>(null);
  /**
   * HU51 (fase 5.3.6): the deliveries the pending recalculation changes, from the impact preview of each
   * recalculating edit. Shown by the confirmation next to the estimate; null when no save is waiting.
   */
  readonly studentImpact = signal<EditImpactPreview | null>(null);
  readonly isConfirmOpen = signal(false);
  /** HU48/HU51: optional reason typed in the confirmation, sent with every recalculating edit. */
  readonly reason = signal('');
  /** The save waiting for the confirmation; resumed as is once confirmed. */
  private pendingSave: PendingSave | null = null;
  /**
   * The scale the professor reads the points in. A new quiz is composed on 100: the composer neither
   * lets the professor pick a scale nor sends one, so the backend keeps 100 (HU71). A saved quiz is
   * edited in its own scale, so its points read and save as the professor loaded them.
   */
  readonly gradeScale = signal<GradeScale>(DEFAULT_GRADE_SCALE);
  readonly previewItems = signal<ReadonlyMap<number, TheoryItem>>(new Map());
  readonly previewLoading = signal<ReadonlySet<number>>(new Set());
  readonly previewErrors = signal<PreviewErrorMap>({});
  readonly openPreviews = signal<ReadonlySet<number>>(new Set());
  readonly editor = signal<EditorState | null>(null);
  /** Whether the editor gave way to the question asking to drop its unsaved edits. */
  readonly editorDiscardPending = signal(false);
  /** The editor of the drawer; a question written in the wizard's panel is drawn there instead. */
  readonly workspaceEditor = computed(() => {
    const state = this.editor();
    return state && !state.staged ? state : null;
  });
  /** Whether the editor drawer is on screen: it hides while its discard question is asked. */
  readonly editorOpen = computed(
    () =>
      this.editor() !== null && !this.editorDiscardPending() && this.pendingNavigation() === null,
  );
  /**
   * HU123: the course the editor writes for, read again each time it opens (the page is outside the
   * course layout, and its AI may change meanwhile). One plain GET, like the challenge creation: a
   * failure only hides the switch, so it raises no toast.
   */
  private readonly editorCourseId = signal<string | undefined>(undefined);
  private readonly authoringCourseId = computed(() => this.aiQuizCohortId());
  private readonly authoringCourse = this.httpService.resource<CourseCohortDetail>(() => {
    const id = this.authoringCourseId();
    return id
      ? {
          url: `/course/course-cohorts/${encodeURIComponent(id)}`,
          context: skipErrorToast(),
        }
      : undefined;
  });
  private readonly authoringCourseAi = computed(() =>
    courseAiPermission(this.authoringCourseId(), {
      loading: this.authoringCourse.isLoading(),
      error: this.authoringCourse.error(),
      value: this.authoringCourse.hasValue() ? this.authoringCourse.value() : undefined,
    }),
  );
  private readonly editorCourse = this.httpService.resource<CourseCohortDetail>(() => {
    const id = this.editorCourseId();
    if (!id) return undefined;
    return {
      url: `/course/course-cohorts/${encodeURIComponent(id)}`,
      context: skipErrorToast(),
    };
  });
  private readonly editorCourseAi = computed(() =>
    courseAiPermission(this.editorCourseId(), {
      loading: this.editorCourse.isLoading(),
      error: this.editorCourse.error(),
      value: this.editorCourse.hasValue() ? this.editorCourse.value() : undefined,
    }),
  );
  /** HU123: whether an open question may ask the AI correction: only in a course with AI. */
  readonly courseHasAi = computed(() => this.editorCourseAi() === 'allowed');
  /**
   * HU123: whether an open question waits for its course: it is not added without the switch the
   * professor would have seen. The other types do not depend on it.
   */
  readonly editorCourseLoading = computed(
    () => this.editor()?.type === 'OPEN_ANSWER' && this.editorCourseAi() === 'checking',
  );
  /**
   * Whether the course was read but it is not known if it has AI (the read failed, or came back
   * without saying it). The form says so where the AI switch goes: added now, an open question is
   * corrected by key terms only. It is never blocked; a question already in the bank keeps its
   * saved value.
   */
  readonly editorCourseAiUnconfirmed = computed(() =>
    courseAiUnreadable(this.editorCourseId(), {
      loading: this.editorCourse.isLoading(),
      error: this.editorCourse.error(),
      value: this.editorCourse.hasValue() ? this.editorCourse.value() : undefined,
    }),
  );

  /** Reads the course of the editor again, to know whether it has AI. */
  retryEditorCourseAi(): void {
    this.editorCourse.reload();
  }

  private readonly showEditorProblems = signal(false);
  private readonly externalEditorProblems = signal<string[]>([]);
  /**
   * What still blocks the question in the editor: recalculated live from the active form once the
   * professor tried to confirm it (R2-M3), or showing an external precondition.
   */
  readonly editorProblems = computed<string[]>(() => {
    const external = this.externalEditorProblems();
    if (external.length) return external;
    return this.showEditorProblems() ? (this.editorForm()?.problems() ?? []) : [];
  });

  /** Hides the editor problem callout until the professor confirms the question again. */
  dismissEditorProblems(): void {
    this.showEditorProblems.set(false);
    this.externalEditorProblems.set([]);
  }
  /** How the quiz list shows: one line per question, or compact cards in a grid. */
  readonly listView = signal<'list' | 'cards'>('list');

  /** Step 1 builds the questions, step 2 reviews and saves. */
  readonly step = signal<ComposeStep>('compose');
  readonly stepIndex = computed(() => COMPOSE_STEPS.indexOf(this.step()));

  /** The steps of the stepper; the review opens once the quiz can be saved. */
  readonly stepperSteps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return COMPOSE_STEPS.map(id => ({
      id,
      label: this.i18n.t(`myQuiz.composer.steps.${id}`),
      locked: id === 'review' && !this.canSave(),
    }));
  });

  /** What the navigation picked is called, for the review. */
  readonly navigationLabel = computed(
    () => this.navigationOptions().find(option => option.value === this.navigation())?.label ?? '',
  );

  /** The questions of the review whose detail is open. */
  readonly openDetails = signal<ReadonlySet<string>>(new Set());

  /**
   * The detail of each open question of the review: how the student sees it and, for a
   * multiple choice one, how it is graded.
   */
  readonly reviewDetails = computed<ReadonlyMap<string, ReviewDetail>>(() => {
    this.i18n.lang();
    const details = new Map<string, ReviewDetail>();
    for (const selection of this.selected()) {
      if (!this.openDetails().has(selection.key)) continue;
      const item =
        selection.request ??
        (selection.kind === 'bank' ? this.previewOf(selection.item.itemVersionId) : undefined);
      const failed =
        item === undefined &&
        selection.kind === 'bank' &&
        (this.previewErrors()[selection.item.itemVersionId] ?? false);
      details.set(selection.key, {
        loading: item === undefined && !failed,
        error: failed,
        statement: item?.statement ?? '',
        type: this.typeOf(selection),
        payload: item?.payload,
        grading: item?.type === 'MULTIPLE_CHOICE' ? this.mcGrading(item) : null,
      });
    }
    return details;
  });

  /** Opens or closes the detail of a question in the review, loading it when needed. */
  toggleDetail(key: string): void {
    const open = !this.openDetails().has(key);
    this.openDetails.update(keys => {
      const next = new Set(keys);
      if (open) next.add(key);
      else next.delete(key);
      return next;
    });
    const selection = this.selected().find(candidate => candidate.key === key);
    if (open && selection?.kind === 'bank' && !selection.request) this.loadPreview(selection.item);
  }

  /** Tries again to load a bank question whose detail failed, from the review or the editor. */
  retryPreview(key: string | null | undefined): void {
    const selection = this.selected().find(candidate => candidate.key === key);
    if (selection?.kind === 'bank' && !selection.request) this.loadPreview(selection.item);
  }

  /** The name of the step before the current one, for the back button; null on the first. */
  readonly previousStepLabel = computed(
    () => this.stepperSteps()[this.stepIndex() - 1]?.label ?? null,
  );

  /**
   * Who may start a new challenge, picked on the review and written once the quiz is saved. The
   * picker is offered only for a new challenge of a cohort: an edit changes it from the detail page.
   */
  readonly audienceSelection = signal<ChallengeAudienceSelection>(EVERYONE_AUDIENCE);
  /** The audience write failed after the quiz was saved: the page stays and says so. */
  readonly audienceSaveFailed = signal(false);
  /** The audience the backend stores for the quiz being edited; everyone for a new one. */
  readonly persistedAudience = signal<ChallengeAudienceSelection>(EVERYONE_AUDIENCE);
  /** False while the stored audience of the quiz being edited is read: the picker starts from it. */
  readonly audienceReady = signal(true);
  /** Whether the professor changed the audience: only then it is written again (the PUT replaces it). */
  readonly audienceChanged = computed(
    () => !sameAudience(this.audienceSelection(), this.persistedAudience()),
  );
  readonly audienceCohortId = computed(() =>
    !this.embedded() && this.challengeId() ? this.courseCohortId() : null,
  );
  /** Where the professor goes on once the audience is settled (kept while it is written). */
  private pendingLeave: { id: string; context: ChallengeAuthoringContext } | null = null;

  /** Moves to a step of the stepper; the review only when the quiz can be saved. */
  goToStep(index: number): void {
    const target = COMPOSE_STEPS[index];
    if (!target || (target === 'review' && !this.canSave())) return;
    this.step.set(target);
  }

  /** Whether the student can go back to answered questions, in every mode (HU74). */
  readonly navigation = signal<NavigationMode>('FREE');
  /** Whether each attempt draws its own question order (HU100); off keeps the professor's order. */
  readonly randomOrder = signal(false);
  /**
   * Question pool: whether each student gets only some of the questions, drawn for them. While it is on
   * the points are not typed (every question is worth the same) and the order is random by itself.
   */
  readonly randomDraw = signal(false);
  /** How many questions each student gets, as asked; `drawAmount` is the one that applies. */
  readonly drawCount = signal(DEFAULT_DRAW_COUNT);
  /** Why the draw cannot be turned on for the quiz being edited, or null when it can. */
  readonly drawBlocked = signal<'wizard' | 'unsupported' | null>(null);
  /** The amount of questions each student gets, between 1 and the questions of the quiz. */
  readonly drawAmount = computed(() => clampDrawCount(this.drawCount(), this.selected().length));
  /** The draw asks for every question: each student gets them all and only the order differs. */
  readonly drawsAll = computed(
    () =>
      this.randomDraw() &&
      this.selected().length > 0 &&
      this.drawAmount() === this.selected().length,
  );
  /** The amount the stepper goes to with "fewer", or null when there is none that closes. */
  readonly drawLess = computed(() =>
    adjacentFittingCount(
      this.drawAmount(),
      -1,
      this.selected().length,
      this.fullScore(),
      this.gradeScale(),
    ),
  );
  /** The amount the stepper goes to with "more", or null when there is none that closes. */
  readonly drawMore = computed(() =>
    adjacentFittingCount(
      this.drawAmount(),
      1,
      this.selected().length,
      this.fullScore(),
      this.gradeScale(),
    ),
  );
  /** What each question is worth while the draw is on. */
  readonly drawShareLabel = computed(() =>
    formatCents(poolShareCents(this.fullScore(), this.drawAmount()), this.i18n.locale()),
  );
  /**
   * The shape of the arcade level the composition sends (HU74). The selector is hidden for now
   * and the walkway, the only level the game builds, always goes.
   */
  readonly levelKind = signal<LevelKind>('WALKWAY').asReadonly();

  private readonly dragHandles = viewChildren('dragHandle', { read: ElementRef });
  private readonly editorForms = viewChildren(TheoryItemFormComponent);

  /** The form of the type being written, among the ones kept for the other types. */
  private readonly editorForm = computed(() =>
    this.editorForms().find(form => form.type() === this.editor()?.type),
  );

  /** Where the steps of each type's form stand, as each form tells it. */
  private readonly stepsByType = signal<Partial<Record<TheoryItemType, FormSteps>>>({});

  /** The steps of the form being written; null until it tells them. */
  protected readonly editorSteps = computed(() => {
    const type = this.editor()?.type;
    return type ? (this.stepsByType()[type] ?? null) : null;
  });

  /**
   * Whether «Escribir» holds a question written in steps (an open question the AI corrects) that is
   * not on its last step yet: «Añadir al desafío» waits until the professor has gone through them all.
   */
  readonly writtenBeforeLastStep = computed(() => {
    // The form's own step, not the one it announces through an effect: that one lags behind when
    // turning the AI on adds the steps.
    const form = this.editor()?.staged ? this.editorForm() : undefined;
    return !!form?.dirty() && !form.onLastStep();
  });

  /**
   * «Añadir al desafío» waits for the steps only in «Escribir»: from «Banco» or «IA» it adds the
   * picks and leaves the question being written where it is.
   */
  readonly addConfirmBlocked = computed(
    () => this.addTab() === 'write' && this.writtenBeforeLastStep(),
  );

  /**
   * What «Añadir al desafío» counts from «Escribir»: a question still in its steps counts only in
   * «Escribir», where the button waits for it; from «Banco» or «IA» it is not added.
   */
  readonly writtenCount = computed(
    () =>
      this.writtenAdded() +
      (this.writtenBeforeLastStep() && this.addTab() !== 'write' ? 0 : this.pendingWritten()),
  );

  protected recordEditorSteps(type: TheoryItemType, steps: FormSteps): void {
    this.stepsByType.update(all => ({ ...all, [type]: steps }));
  }

  protected nextEditorStep(): void {
    this.editorForm()?.nextStep();
  }

  protected previousEditorStep(): void {
    this.editorForm()?.previousStep();
  }

  /** Options of the navigation selector, "free" first (HU74). */
  readonly navigationOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'FREE', label: this.i18n.t('myQuiz.mode.navigationFree') },
      { value: 'FORWARD_ONLY', label: this.i18n.t('myQuiz.mode.navigationForward') },
    ];
  });

  /** What the random order does, under its switch (HU100). */
  readonly randomOrderHint = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.randomOrder() ? 'myQuiz.mode.randomOrderOnHint' : 'myQuiz.mode.randomOrderOffHint',
    );
  });

  /** The question order the student gets, for the review (HU100). */
  readonly randomOrderLabel = computed(() => {
    this.i18n.lang();
    if (this.randomDraw()) {
      return this.i18n.t('myQuiz.draw.reviewValue', {
        count: this.drawAmount(),
        total: this.selected().length,
      });
    }
    return this.i18n.t(
      this.randomOrder() ? 'myQuiz.mode.randomOrderOn' : 'myQuiz.mode.randomOrderOff',
    );
  });

  /** The kinds of question a new one can be, as rows of the editor's panel (HU122). */
  readonly questionTypeChoices = computed<QuestionTypeChoice[]>(() => {
    this.i18n.lang();
    // The types not written by hand yet are left out, not disabled: they return with the sprint.
    return questionTypeChoicesOf(
      this.i18n,
      QUIZ_QUESTION_TYPES.filter(type => !NOT_AUTHORED_TYPES.has(type)),
    );
  });

  // The bank panel shows a failed read in its own error state.
  readonly bank = this.httpService.resource<BankPage<TheoryItemSummary>>(() =>
    // The panel asks for the bank only on its «Banco» tab, not while the teacher is writing.
    this.bankOpen() || (this.addOpen() && this.addTab() === 'bank')
      ? withSkipErrorToast(
          bankPageRequest({
            type: this.bankType(),
            page: this.bankPage(),
            size: this.bankPageSize(),
            q: this.bankSearch(),
            category: this.bankCategory(),
            // The categories are the course's: the backend answers 404 to one of them without it.
            cohortId: this.courseCohortId() ?? undefined,
          }),
        )
      : undefined,
  );

  /**
   * Last successfully fetched page of bank items. `httpResource` clears its value whenever the
   * request changes; keeping the last good page avoids flashing the skeleton on every keystroke.
   */
  readonly lastBankPage = linkedSignal<
    BankPage<TheoryItemSummary> | undefined,
    BankPage<TheoryItemSummary> | undefined
  >({
    source: () => (this.bank.hasValue() ? this.bank.value() : undefined),
    computation: (current, prev) => current ?? prev?.value,
  });

  readonly pageItems = computed(() => this.lastBankPage()?.content ?? []);
  readonly bankRows = computed<readonly QuizBankRow[]>(() =>
    this.pageItems().map(summary => ({
      summary,
      typeLabel: this.typeLabel(summary.type),
      added: this.isSelected(summary.itemVersionId),
      checked: this.bankChecked().has(summary.itemVersionId),
      previewOpen: this.openPreviews().has(summary.itemVersionId),
      previewLoading: this.previewLoading().has(summary.itemVersionId),
      previewError: this.previewErrors()[summary.itemVersionId] ?? false,
      preview: this.previewOf(summary.itemVersionId) ?? null,
    })),
  );
  readonly bankTotal = computed(() => this.lastBankPage()?.totalElements ?? 0);
  readonly bankIsEmpty = computed(
    () =>
      !this.bankType() &&
      !this.bankSearch().trim() &&
      !this.bankCategory() &&
      this.lastBankPage()?.totalElements === 0,
  );
  readonly bankHasFilters = computed(
    () => !!this.bankSearch() || !!this.bankType() || !!this.bankCategory(),
  );
  /**
   * Questions per page of the bank: starts at the default and then follows what the panel's list
   * fits at its natural row height, so the first page is full and the pager has no empty room.
   */
  readonly bankPageSize = signal(BANK_PAGE_SIZE);
  /** Once the professor picks a size, the measure of the list no longer overrides it. */
  private readonly bankPageSizeChosen = signal(false);

  /** A picked size overrides the fit and always restarts from the first page. */
  onBankPageSizeChange(size: number): void {
    this.bankPageSizeChosen.set(true);
    this.bankPageSize.set(size);
    this.bankPage.set(0);
  }

  /**
   * The panel measured its list: ask the backend for as many questions as fit. The page moves so the
   * first question on screen stays on screen, clamped to the last page the bank has at the new size.
   */
  onBankFit(rows: number): void {
    if (this.bankPageSizeChosen() || rows === this.bankPageSize()) return;
    const firstItem = this.bankPage() * this.bankPageSize();
    const lastPage = Math.max(0, Math.ceil(this.bankTotal() / rows) - 1);
    this.bankPageSize.set(rows);
    this.bankPage.set(Math.min(Math.floor(firstItem / rows), lastPage));
  }

  readonly typeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: ALL_TYPES, label: this.i18n.t('myQuiz.bank.allTypes') },
      ...QUIZ_QUESTION_TYPES.map(type => ({ value: type, label: this.typeLabel(type) })),
    ];
  });
  readonly selectedTypeValue = computed(() => this.bankType() ?? ALL_TYPES);

  /** HU110: options of the category filter of the bank. */
  readonly categoryOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const categories = this.categoryService.categories.hasValue()
      ? this.categoryService.categories.value()
      : [];
    return [
      { value: ALL_CATEGORIES, label: this.i18n.t('myQuiz.bank.allCategories') },
      { value: UNCATEGORIZED, label: this.i18n.t('theoryBankUi.categories.none') },
      // First level only: the subcategories of the one chosen have their own filter, as in the bank.
      ...categoryRows(categories)
        .filter(({ depth }) => depth === 0)
        .map(({ category }) => ({ value: String(category.id), label: category.name })),
    ];
  });

  /** The first-level category of the filter: the parent when a subcategory is chosen. */
  private readonly filteredParentId = computed((): string | undefined => {
    const selected = this.bankCategory();
    const categories = this.categoryService.categories.hasValue()
      ? this.categoryService.categories.value()
      : [];
    const category = categories.find(candidate => String(candidate.id) === selected);
    return category && hasParent(category) ? String(category.parentId) : selected;
  });

  readonly selectedCategoryValue = computed(() => this.filteredParentId() ?? ALL_CATEGORIES);

  /** Options of the subcategory filter: «Todas» and each subcategory of the category chosen; none if it has none. */
  readonly subcategoryOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const parent = this.filteredParentId();
    const categories = this.categoryService.categories.hasValue()
      ? this.categoryService.categories.value()
      : [];
    const children = categories
      .filter(category => hasParent(category) && String(category.parentId) === parent)
      .sort((a, b) => a.name.localeCompare(b.name));
    if (children.length === 0) return [];
    return [
      { value: ALL_CATEGORIES, label: this.i18n.t('theoryBankUi.categories.allSubs') },
      ...children.map(category => ({ value: String(category.id), label: category.name })),
    ];
  });

  /** The subcategory chosen, or «Todas». */
  readonly selectedSubcategoryValue = computed(() =>
    this.bankCategory() !== this.filteredParentId()
      ? (this.bankCategory() ?? ALL_CATEGORIES)
      : ALL_CATEGORIES,
  );

  readonly fullScore = computed(() => fullScoreCents(this.gradeScale()));
  readonly fullScoreLabel = computed(() => formatCents(this.fullScore(), this.i18n.locale()));
  /** What one student can score: every question, or K of the same value with the draw on. */
  readonly totalCents = computed(() =>
    this.randomDraw()
      ? poolShareCents(this.fullScore(), this.drawAmount()) * this.drawAmount()
      : this.selected().reduce((sum, selection) => sum + toCents(selection.pointsInput), 0),
  );
  /**
   * What the footer shows as the sum. A small rounding shortfall reads as the full score ("100,00");
   * the save request assigns the residual cent to the final question.
   */
  readonly totalLabel = computed(() =>
    this.sumWithinTolerance()
      ? this.fullScoreLabel()
      : formatCents(this.totalCents(), this.i18n.locale()),
  );
  /** Whether the points reach the full score, allowing only a small rounding shortfall. */
  readonly sumWithinTolerance = computed(() =>
    isWithinSumTolerance(
      this.totalCents(),
      this.fullScore(),
      this.selected().length,
      this.gradeScale(),
    ),
  );

  /** The quiz as the list shows it. */
  readonly questionRows = computed<QuizQuestionRow[]>(() => {
    this.i18n.lang();
    const selections = this.selected();
    return selections.map((selection, index) => ({
      key: selection.key,
      position: index + 1,
      statement: this.selectionStatement(selection),
      typeLabel: this.typeLabel(this.typeOf(selection)),
      pointsInput: selection.pointsInput,
      pointsError: this.pointsFieldError(selection.pointsInput),
      pointsHidden: this.randomDraw(),
      pendingBankWrite: selection.kind === 'bank' && !!selection.request,
      categories:
        selection.kind === 'bank' ? (selection.item.categories ?? []).map(({ name }) => name) : [],
    }));
  });

  /** Why the quiz cannot be saved yet, with the question to look at; null when it can. */
  readonly problem = computed<{ text: string; position: number | null } | null>(() => {
    this.i18n.lang();
    const id = this.challengeId()?.trim();
    if (!id || !UUID_PATTERN.test(id)) {
      return { text: this.i18n.t('myQuiz.validation.missingChallenge'), position: null };
    }
    if (this.audienceNobody()) {
      return { text: this.i18n.t('challengeAudience.nobodyPicked'), position: null };
    }
    return this.contentProblem();
  });

  /**
   * «Solo algunos» with no group and no student picked, in the picker this page shows: the audience
   * service refuses it, so it is said here before the quiz is saved, not as a failed save after it.
   */
  readonly audienceNobody = computed(() => {
    const selection = this.audienceSelection();
    return !!this.audienceCohortId() && isRestricted(selection) && !hasPicks(selection);
  });

  /**
   * What is wrong with the quiz itself (questions and points), whatever the challenge: an embedding
   * page checks it before the challenge exists.
   */
  readonly contentProblem = computed<{ text: string; position: number | null } | null>(() => {
    this.i18n.lang();
    const list = this.selected();
    if (list.length === 0) {
      return { text: this.i18n.t('myQuiz.validation.noQuestions'), position: null };
    }
    if (this.randomDraw()) return this.drawProblem();
    for (const kind of ['empty', 'invalid', 'notPositive'] as const) {
      // A total over the full score is the cause; the points at zero are only its effect, so the
      // overshoot is said first; small rounding shortfalls are normalized on save.
      if (
        kind === 'notPositive' &&
        this.totalCents() > this.fullScore() &&
        !this.sumWithinTolerance()
      ) {
        return this.pointsOverProblem(1);
      }
      const positions = list.flatMap((selection, index) =>
        pointsFormatProblem(selection.pointsInput) === kind ? [index + 1] : [],
      );
      if (positions.length) {
        const key = {
          empty: 'myQuiz.validation.missingPoints',
          invalid: 'myQuiz.validation.invalidPoints',
          notPositive: 'myQuiz.validation.positivePoints',
        }[kind];
        return {
          text: this.i18n.t(key, { positions: positions.join(', ') }),
          position: positions[0],
        };
      }
    }
    if (this.sumWithinTolerance()) return null;
    if (this.totalCents() < this.fullScore()) {
      return {
        text: this.i18n.t(
          this.wizard() ? 'myQuiz.wizard.pointsMissing' : 'myQuiz.validation.pointsMissing',
          {
            amount: formatCents(this.fullScore() - this.totalCents(), this.i18n.locale()),
            total: this.fullScoreLabel(),
          },
        ),
        position: 1,
      };
    }
    return this.pointsOverProblem(1);
  });

  /**
   * What is wrong with a quiz where each student gets some of the questions: an amount whose equal
   * split does not add up to the full score.
   */
  private drawProblem(): { text: string; position: number | null } | null {
    if (!poolPointsFit(this.drawAmount(), this.fullScore(), this.gradeScale())) {
      return {
        text: this.i18n.t('myQuiz.draw.splitDoesNotFit', { count: this.drawAmount() }),
        position: null,
      };
    }
    return null;
  }

  /** The problem of the points passing the full score, pointing at the first question. */
  private pointsOverProblem(position: number): { text: string; position: number } {
    return {
      text: this.i18n.t('myQuiz.validation.pointsOver', {
        amount: formatCents(this.totalCents() - this.fullScore(), this.i18n.locale()),
        total: this.fullScoreLabel(),
      }),
      position,
    };
  }

  readonly canSave = computed(() => this.canWriteQuiz() && this.problem() === null);

  readonly editorTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.editor()?.key ? 'myQuiz.composer.editTitle' : 'myQuiz.composer.newTitle',
    );
  });

  readonly editorSubtitle = computed(() => {
    this.i18n.lang();
    const key = this.editor()?.key;
    const selection = key ? this.selected().find(candidate => candidate.key === key) : undefined;
    if (selection?.kind !== 'bank') return this.i18n.t('myQuiz.composer.newSubtitle');
    // A saved question of the quiz being edited is the quiz's own copy, not a bank question.
    const saved = this.editSeed?.selections.some(
      seed => seed.item.itemId === selection.item.itemId,
    );
    return this.i18n.t(
      saved ? 'myQuiz.composer.editSavedSubtitle' : 'myQuiz.composer.editBankSubtitle',
    );
  });

  /**
   * What the form in the editor starts from: the professor's edit or the bank question; a new
   * question starts blank. Null while a bank question loads.
   */
  readonly editorItem = computed<TheoryItem | null>(() => {
    const state = this.editor();
    if (!state?.type || state.key === null) return null;
    const selection = this.selected().find(candidate => candidate.key === state.key);
    if (!selection) return null;
    if (selection.request) {
      return itemFromRequest(
        selection.request,
        selection.kind === 'bank' ? selection.item : undefined,
      );
    }
    return selection.kind === 'bank'
      ? (this.previewOf(selection.item.itemVersionId) ?? null)
      : null;
  });

  /** The question put back after the bank refused it: the form of its type starts from it. */
  readonly editorSeed = computed<TheoryItem | null>(() => {
    const seed = this.editor()?.seed;
    return seed ? itemFromRequest(seed) : null;
  });

  /** Whether the bank question the editor opened failed to load, so it can be retried. */
  readonly editorLoadFailed = computed(() => {
    const state = this.editor();
    if (!state?.type || state.key === null || this.editorItem() !== null) return false;
    const selection = this.selected().find(candidate => candidate.key === state.key);
    return (
      selection?.kind === 'bank' && (this.previewErrors()[selection.item.itemVersionId] ?? false)
    );
  });

  /** Whether the editor can show the form: a new question has a type, an existing one is loaded. */
  readonly editorReady = computed(() => {
    const state = this.editor();
    return !!state?.type && (state.key === null || this.editorItem() !== null);
  });

  /**
   * The types with a form in the editor (HU122): every type a new question went through, so
   * coming back to one finds what was written in it; an existing question has only its own.
   */
  readonly editorTypes = computed((): TheoryItemType[] => {
    const state = this.editor();
    if (!state?.type || !this.editorReady()) return [];
    return state.key === null ? state.visited : [state.type];
  });

  constructor() {
    // A new hand-over to the same challenge replaces the router state: notice it so the real title
    // is read again rather than the one of the previous visit.
    this.router.events
      .pipe(
        filter((event): event is NavigationEnd => event instanceof NavigationEnd),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => this.handOverTick.update(tick => tick + 1));
    // The course may come from the URL or, embedded, from the page that holds the composer once its
    // input is set: its context decides whether the quiz can be written.
    effect(() => {
      const courseId = this.courseCohortId();
      if (courseId) untracked(() => this.cohortContext.loadCohort(courseId));
    });
    this.breadcrumbs.bindParentCrumb(() => (this.embedded() ? null : this.parentCrumb()));
    effect(() => {
      this.i18n.lang();
      // Embedded, the page that holds it names the tab; otherwise the real title when the
      // hand-over carried one, the screen name otherwise.
      if (!this.embedded()) this.title.setTitle(this.headingTitle());
    });
    effect(() => {
      const id = this.challengeId();
      if (this.previousChallengeId === undefined) {
        this.previousChallengeId = id;
        return;
      }
      if (id === this.previousChallengeId) return;
      this.previousChallengeId = id;
      this.resetComposition();
    });
    effect(() => {
      const id = this.challengeId()?.trim();
      const editing = this.isEditing();
      untracked(() => this.openForEdit(editing ? id : undefined));
    });
    this.destroyRef.onDestroy(() => {
      this.editSubscription?.unsubscribe();
      this.cancelSave();
      this.cancelAddAll();
      if (this.searchTimer) clearTimeout(this.searchTimer);
    });
  }

  // ── Edit an existing quiz ───────────────────────────────────────────

  /**
   * Loads the quiz the challenge already has into the composer, or does nothing when composing a new
   * one. A challenge without a quiz yet answers 404 and is composed as new. A quiz that already has an
   * attempt closes the composer, with the reason, instead of letting the professor work on it in vain.
   * @param challengeId the challenge to edit, or undefined when the page is not editing
   */
  openForEdit(challengeId: string | undefined): void {
    this.editSubscription?.unsubscribe();
    this.persistedAudience.set(EVERYONE_AUDIENCE);
    this.audienceReady.set(true);
    this.editSeed = null;
    this.editCohortId = undefined;
    this.editAttempts.set(null);
    this.gradeScale.set(DEFAULT_GRADE_SCALE);
    if (!challengeId || !UUID_PATTERN.test(challengeId)) {
      this.editLoad.set('idle');
      return;
    }
    if (!this.embedded()) this.loadPersistedAudience(challengeId);
    this.editLoad.set('loading');
    this.editSubscription = this.contentCatalog.loadForEdit(challengeId).subscribe({
      next: quiz => {
        let seed: QuizEditSeed;
        try {
          seed = quizEditSeed(quiz.content);
        } catch {
          // A saved question the read did not name could not be edited: better not to open the quiz at all.
          this.editLoad.set('failed');
          return;
        }
        this.editSeed = seed;
        this.editCohortId = quiz.courseCohortId;
        this.gradeScale.set(gradeScaleOf(seed.preserved.gradeScale));
        const { openAttempts: open, submittedAttempts: submitted } = quiz;
        this.editAttempts.set(open + submitted > 0 ? { open, submitted } : null);
        this.selected.set(seed.selections);
        this.navigation.set(seed.navigation);
        this.randomOrder.set(seed.randomOrder);
        this.randomDraw.set(seed.drawCount !== null);
        this.drawCount.set(seed.drawCount ?? DEFAULT_DRAW_COUNT);
        this.drawBlocked.set(this.drawBlockOf(seed));
        this.editLoad.set('ready');
      },
      error: (error: unknown) => {
        const status = challengeErrorStatus(error);
        // 404 is a challenge without a quiz yet: the composer opens empty and ready to compose.
        // 403 refuses the read (the quiz belongs to someone else): the generic load error sent the
        // teacher to retry a call that can never succeed, so it earns its own state and copy.
        this.editLoad.set(status === 404 ? 'ready' : status === 403 ? 'forbidden' : 'failed');
      },
    });
  }

  /**
   * Reads the audience stored for the challenge, so the picker starts from it and a save writes it
   * only when it changed. A failed read keeps everyone, and nothing is written unless it changes.
   * @param challengeId the challenge being edited
   */
  private loadPersistedAudience(challengeId: string): void {
    this.audienceReady.set(false);
    // error-toast-exempt: a failed read leaves the picker on everyone and writes nothing unless the teacher changes it.
    this.audienceService
      .getAudience(challengeId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: audience => {
          const selection = audienceToSelection(audience);
          this.persistedAudience.set(selection);
          this.audienceSelection.set(selection);
          this.audienceReady.set(true);
        },
        error: () => this.audienceReady.set(true),
      });
  }

  /** Tries again to load the quiz being edited. */
  retryEdit(): void {
    this.openForEdit(this.challengeId()?.trim());
  }

  /**
   * Leaves the composer for the page that opened it: the safe return URL, else the course, else the
   * course list. The challenge is edited from its course node, so there is no basic-data page to go to.
   */
  leaveEdit(): void {
    void this.router.navigateByUrl(this.exitUrl(this.savingContext()));
  }

  /**
   * Where the composer goes when nothing hands the quiz back to a node: the safe return URL, else
   * the course of the challenge (the authoring context or the quiz's own cohort), else the courses.
   */
  private exitUrl(context: ChallengeAuthoringContext): string {
    if (context.returnUrl) return context.returnUrl;
    const cohortId = context.courseCohortId ?? this.editCohortId;
    return cohortId ? `/courses/${encodeURIComponent(cohortId)}/general` : '/courses';
  }

  /** Opens the read-only page of the challenge whose quiz the composer was refused. */
  viewChallenge(): void {
    const challengeId = this.challengeId()?.trim();
    if (challengeId) void this.router.navigate(['/challenges', challengeId, 'view']);
  }

  // ── Bank ────────────────────────────────────────────────────────────

  /** A new question from the bank drawer: the editor opens over it, and the drawer stays. */
  createFromBank(): void {
    this.openEditor({ key: null, type: null, visited: [], fieldErrors: {}, intoBank: true });
  }

  /**
   * HU110: a category was deleted from the panel, with its subcategories. A filter by any of them
   * would ask the backend for a category that is gone: go back to every question, on the first page.
   * @param removedIds the category deleted and its subcategories
   */
  onCategoryDeleted(removedIds: readonly number[]): void {
    const filter = this.bankCategory();
    if (filter !== undefined && removedIds.includes(Number(filter))) {
      this.bankCategory.set(undefined);
      this.bankPage.set(0);
    }
    this.bank.reload();
  }

  /** Searches the bank shortly after the professor stops typing; no Search button needed. */
  onBankSearchInput(value: string): void {
    this.bankSearchInput.set(value);
    if (this.searchTimer) clearTimeout(this.searchTimer);
    this.searchTimer = setTimeout(() => this.applyBankSearch(value), BANK_SEARCH_DEBOUNCE_MS);
  }

  applyBankSearch(query: string = this.bankSearchInput()): void {
    const trimmed = query.trim();
    if (trimmed === this.bankSearch()) return;
    this.bankSearch.set(trimmed);
    this.bankPage.set(0);
  }

  clearBankFilters(): void {
    if (this.searchTimer) clearTimeout(this.searchTimer);
    this.bankSearchInput.set('');
    this.bankSearch.set('');
    this.bankType.set(undefined);
    this.bankCategory.set(undefined);
    this.bankPage.set(0);
  }

  /**
   * HU110: filters the bank of the composer by category.
   * @param value a category id, `NONE` or `ALL`
   */
  onCategoryChange(value: string): void {
    this.bankCategory.set(value === ALL_CATEGORIES ? undefined : value);
    this.bankPage.set(0);
  }

  /**
   * HU110: filters the bank of the composer by one subcategory of the category chosen.
   * @param value a subcategory id, or `ALL` to go back to the whole category
   */
  onSubcategoryChange(value: string): void {
    this.bankCategory.set(value === ALL_CATEGORIES ? this.filteredParentId() : value);
    this.bankPage.set(0);
  }

  /**
   * HU110 (extra): adds every question of the active filter that is not in the quiz yet, across
   * all its pages, not only the five on screen.
   */
  addAllOfFilter(): void {
    if (this.addingAll()) return;
    const requestedChallengeId = this.challengeId();
    this.addingAll.set(true);
    this.addAllFailed.set(false);
    this.cancelAddAll();
    this.addAllSubscription = this.bankService
      .fetchAll({
        type: this.bankType(),
        q: this.bankSearch(),
        category: this.bankCategory(),
        cohortId: this.courseCohortId() ?? undefined,
      })
      .subscribe({
        next: items => {
          this.addingAll.set(false);
          if (this.challengeId() !== requestedChallengeId) return;
          this.addItems(items);
        },
        error: () => {
          this.addingAll.set(false);
          if (this.challengeId() !== requestedChallengeId) return;
          this.addAllFailed.set(true);
        },
      });
  }

  onTypeChange(value: string): void {
    this.bankType.set(QUIZ_QUESTION_TYPES.find(type => type === value));
    this.bankPage.set(0);
  }

  goToBankPage(page: number): void {
    this.bankPage.set(page);
  }

  isSelected(itemVersionId: number): boolean {
    return this.selected().some(
      selection => selection.kind === 'bank' && selection.item.itemVersionId === itemVersionId,
    );
  }

  /**
   * Adds one bank question and closes the bank, unless other questions are still ticked: those
   * wait for the teacher to confirm them.
   */
  addItem(item: TheoryItemSummary): void {
    this.addItems([item]);
    if (!this.bankChecked().size) this.bankOpen.set(false);
  }

  /** Adds the ticked bank questions, in the order they were ticked, and closes the bank. */
  addChecked(): void {
    this.addItems([...this.bankChecked().values()]);
    this.bankChecked.set(new Map());
    this.bankOpen.set(false);
  }

  /** Unmarks every bank question, on every page; nothing is added. */
  clearBankChecked(): void {
    this.bankChecked.set(new Map());
  }

  onBankCheck(item: TheoryItemSummary, checked: boolean): void {
    this.bankChecked.update(values => {
      const next = new Map(values);
      if (checked) next.set(item.itemVersionId, item);
      else next.delete(item.itemVersionId);
      return next;
    });
  }

  onPreviewChange(item: TheoryItemBase, open: boolean): void {
    this.openPreviews.update(values => {
      const next = new Set(values);
      if (open) next.add(item.itemVersionId);
      else next.delete(item.itemVersionId);
      return next;
    });
    if (open) this.loadPreview(item);
  }

  previewOf(itemVersionId: number): TheoryItem | undefined {
    return this.previewItems().get(itemVersionId);
  }

  // ── AI quiz ─────────────────────────────────────────────────────────

  /** The generated questions arrive to be reviewed here; nothing joins the quiz yet. */
  onAiDraftGenerated(draft: AiQuizDraft): void {
    this.aiDraft.set(draft);
    // Figma 2.11f: in the panel every draft that can be approved starts ticked.
    this.aiPicked.set(
      new Set(draft.draft.questions.filter(canApproveQuestion).map(question => question.id)),
    );
  }

  /**
   * The approved questions are in the bank: they join the quiz with the points shared out evenly
   * (the cents left over go to the last one), and the professor keeps composing.
   */
  onAiDraftAdded(result: AiQuizResult): void {
    this.addItems(result.items.map(item => ({ ...item, usedInContents: 0 })));
    // The ones the professor left out are a choice, not a failure: only the rejected ones are told.
    const rejected = result.imports.filter(
      line => line.outcome !== 'created' && line.outcome !== 'existing',
    );
    // A toast that goes away on its own: the quiz below already shows the new questions.
    const params = { count: result.items.length, missing: rejected.length };
    if (rejected.length > 0) {
      this.toast.warning(this.i18n.t('theoretical.aiQuiz.done.partial', params));
    } else {
      this.toast.success(this.i18n.t('theoretical.aiQuiz.done.added', params));
    }
    this.aiDraft.set(null);
    if (this.addOpen()) this.closeAddOrKeepWriting();
  }

  /** The professor closed the review: the request stays in the generator, under "Tus pedidos". */
  onAiDraftDismissed(): void {
    this.aiDraft.set(null);
  }

  /** Saves without the AI questions still to review: they stay in the generator. */
  saveWithoutAiQuestions(): void {
    const held = this.aiSaveHeld();
    this.aiSaveHeld.set(null);
    this.aiDraft.set(null);
    this.save(held?.challengeId);
  }

  /** Saves with the draw off: every student sees all the questions, so no draw rule is sent. */
  saveWithoutDraw(): void {
    const held = this.drawAllHeld();
    this.drawAllHeld.set(null);
    this.save(held?.challengeId, true);
  }

  /** Back to the composition, instead of saving with the draw off. */
  cancelDrawAll(): void {
    this.drawAllHeld.set(null);
  }

  /** Back to the review of the AI questions, instead of saving. */
  reviewAiQuestions(): void {
    this.aiSaveHeld.set(null);
    this.step.set('compose');
    afterNextRender(() => document.getElementById('ai-review-title')?.focus(), {
      injector: this.injector,
    });
  }

  /** The AI draft was left to review by hand: the professor goes to its review page. */
  onAiQuizReviewDraft(requestId: string): void {
    const cohortId = this.aiQuizCohortId();
    this.aiQuizOpen.set(false);
    if (cohortId) {
      void this.router.navigate([
        '/challenges/theoretical/generator',
        cohortId,
        'requests',
        requestId,
      ]);
    }
  }

  // ── Quiz list and points ────────────────────────────────────────────

  removeSelection(key: string): void {
    if (this.readOnly()) return;
    this.updateSelections(list => list.filter(selection => selection.key !== key));
  }

  /**
   * Puts the questions in a random order; each keeps its points. HU100 took its button off the
   * composer, since the "Orden aleatorio" switch already gives each attempt its own order; the
   * logic stays for a later use.
   */
  shuffleQuestions(): void {
    if (this.readOnly()) return;
    const next = [...this.selected()];
    for (let index = next.length - 1; index > 0; index--) {
      const other = Math.floor(Math.random() * (index + 1));
      [next[index], next[other]] = [next[other], next[index]];
    }
    this.selected.set(next);
  }

  pointsFieldError(raw: string): string {
    this.i18n.lang();
    const problem = pointsFormatProblem(raw);
    return problem ? this.i18n.t(`myQuiz.pointsErrors.${problem}`) : '';
  }

  dropQuestion(event: CdkDragDrop<QuizSelection[]>): void {
    if (this.readOnly()) return;
    if (event.previousIndex === event.currentIndex) return;
    const next = [...this.selected()];
    moveItemInArray(next, event.previousIndex, event.currentIndex);
    this.selected.set(next);
  }

  moveWithKeyboard(event: Event, index: number, offset: -1 | 1): void {
    event.preventDefault();
    if (!this.moveQuestion(index, offset)) return;
    const target = index + offset;
    afterNextRender(
      () => (this.dragHandles()[target]?.nativeElement as HTMLElement | undefined)?.focus(),
      { injector: this.injector },
    );
  }

  /** Swaps a question with its neighbour; false when there is none that way. */
  moveQuestion(index: number, offset: -1 | 1): boolean {
    if (this.readOnly()) return false;
    const target = index + offset;
    if (target < 0 || target >= this.selected().length) return false;
    const next = [...this.selected()];
    [next[index], next[target]] = [next[target], next[index]];
    this.selected.set(next);
    return true;
  }

  /** Takes the professor to the question the footer talks about and focuses its points. */
  jumpToQuestion(position: number): void {
    const row = this.host.nativeElement.querySelector<HTMLElement>(
      `[data-question-position="${position}"]`,
    );
    row?.scrollIntoView({ block: 'center' });
    row?.querySelector<HTMLElement>('input')?.focus({ preventScroll: true });
  }

  // ── Quiz settings ───────────────────────────────────────────────────

  /** Chooses how the student can move between questions (HU74). */
  onNavigationChange(value: string): void {
    if (this.readOnly()) return;
    this.navigation.set(value === 'FORWARD_ONLY' ? 'FORWARD_ONLY' : 'FREE');
  }

  /** Turns the random question order on or off (HU100). */
  onRandomOrderChange(value: boolean): void {
    if (this.readOnly()) return;
    this.randomOrder.set(value);
  }

  /**
   * Turns on or off the draw of questions for each student. On, every question takes the same points;
   * off, the full score is shared out evenly again.
   */
  onRandomDrawChange(value: boolean): void {
    if (this.readOnly()) return;
    // The switch saying what it already is changes nothing: re-setting the draw would reset its amount.
    if (this.drawBlocked() !== null || value === this.randomDraw()) return;
    this.randomDraw.set(value);
    if (value) {
      // Not clamped to the questions loaded so far: `drawAmount` does it, so questions added after
      // turning the draw on do not find the amount stuck at 1.
      this.drawCount.set(
        nearestFittingCount(DEFAULT_DRAW_COUNT, this.fullScore(), this.gradeScale()),
      );
      this.selected.update(list => this.withDrawPoints(list));
      return;
    }
    this.updateSelections(list => [...list]);
  }

  /**
   * Changes how many questions each student gets.
   * @param count the new amount; it stays between 1 and the questions of the quiz
   */
  onDrawCountChange(count: number): void {
    if (this.readOnly()) return;
    this.drawCount.set(clampDrawCount(count, this.selected().length));
    this.selected.update(list => this.withDrawPoints(list));
  }

  /**
   * Moves the amount of questions each student gets to the next one whose split closes.
   * @param direction -1 for fewer, 1 for more
   */
  onDrawStep(direction: -1 | 1): void {
    if (this.readOnly()) return;
    const next = direction < 0 ? this.drawLess() : this.drawMore();
    if (next !== null) this.onDrawCountChange(next);
  }

  // ── Editor drawer ───────────────────────────────────────────────────

  /** Opens the editor for a new question; the professor picks its type first. */
  openNewQuestion(): void {
    if (this.readOnly()) return;
    this.openEditor({ key: null, type: null, visited: [], fieldErrors: {} });
  }

  /**
   * Picks the type of a new question (HU122). The form of each type stays while the editor is
   * open, so going to another type and back keeps what the professor wrote in it.
   */
  chooseNewType(value: string | undefined): void {
    if (this.readOnly()) return;
    const state = this.editor();
    const type = QUIZ_QUESTION_TYPES.find(candidate => candidate === value);
    if (state?.key !== null || !type || NOT_AUTHORED_TYPES.has(type)) return;
    this.dismissEditorProblems();
    this.editor.set({
      ...state,
      type,
      visited: state.visited.includes(type) ? state.visited : [...state.visited, type],
    });
  }

  /** Opens the editor on a question of the quiz, without leaving the page. */
  editQuestion(key: string): void {
    if (this.readOnly()) return;
    const selection = this.selected().find(candidate => candidate.key === key);
    if (!selection) return;
    if (selection.kind === 'bank' && !selection.request) this.loadPreview(selection.item);
    this.openEditor({
      key,
      type: this.typeOf(selection),
      visited: [],
      fieldErrors: this.draftErrors()[key] ?? {},
    });
  }

  /**
   * How many questions the quiz holds right after "Agregar y crear otra", shown in the blank editor
   * so the professor sees the last one went in. Null otherwise; every opening clears it.
   */
  readonly addedAndNext = signal<number | null>(null);

  /** The live region says the last question went in only until the professor edits the next one. */
  readonly addedAndNextCount = computed(() =>
    this.editorForm()?.dirty() ? null : this.addedAndNext(),
  );

  private readonly workspace = viewChild(QuestionWorkspaceComponent);

  /**
   * Ctrl+Enter (or Cmd+Enter) adds a new question and leaves the editor ready for the next one.
   * Only a new question that goes to the quiz: an edit keeps its own button.
   * @param event the key pressed inside the editor
   */
  addAndNextShortcut(event: Event): void {
    const state = this.editor();
    if (state?.key !== null || state.intoBank) return;
    if (!this.editorReady() || this.editorCourseLoading()) return;
    // Only inside the form itself: not on the X, the card's buttons, the types or the sidebar toggle.
    if (!(event.target instanceof Element) || !event.target.closest('.editor-body')) return;
    const key = event as KeyboardEvent;
    if (key.repeat || key.isComposing || key.defaultPrevented) return;
    // Enter inside a menu, listbox or dialog opened in the editor belongs to it. The editor is
    // itself a dialog (the drawer), so only a popup nested in it counts.
    const popup = '[role="menu"], [role="listbox"], [role="dialog"], [role="alertdialog"]';
    const drawer = (event.currentTarget as Element | null)?.querySelector('[role="dialog"]');
    const inside = event.target instanceof Element ? event.target.closest(popup) : null;
    if (inside && inside !== drawer) return;
    event.preventDefault();
    // Before the last step of a question in steps, the shortcut goes on as "Next" does.
    const form = this.editorForm();
    if (form && !form.onLastStep()) {
      form.nextStep();
      return;
    }
    this.confirmEditor(true);
  }

  /**
   * A question written in the panel joins the quiz at once, with the category picked there, and
   * the form is left blank on the same type so nothing written stays to be added twice.
   * @param type the type of the form it was written in
   * @param request what the form built
   */
  private addWritten(type: TheoryItemType, request: TheoryItemRequest): void {
    const categoryIds = this.bankCategoryIds();
    this.bankCategoryIds.set([]);
    const draft: DraftSelection = {
      kind: 'draft',
      key: `draft-${++this.draftSequence}`,
      type,
      request: categoryIds.length > 0 ? { ...request, categoryIds } : request,
      pointsInput: '',
    };
    this.updateSelections(list => [...list, draft]);
    this.writtenAdded.update(count => count + 1);
    this.openStagedEditor(type);
  }

  /**
   * Keeps the question in the quiz; it reaches the bank when the quiz is saved.
   * @param next with a new question, open the editor again blank, on the same type, for the next
   *   one ("Agregar y crear otra"), as the bank drawer already does
   */
  confirmEditor(next = false): void {
    if (this.editorCourseLoading()) return;
    const state = this.editor();
    const form = this.editorForm();
    if (!state?.type || !form) return;
    // A question in steps is added from its last step only, as its buttons are.
    if (!form.onLastStep()) return;
    if (!form.isComplete()) {
      this.externalEditorProblems.set([]);
      this.showEditorProblems.set(true);
      return;
    }
    const current = state.key
      ? this.selected().find(candidate => candidate.key === state.key)
      : undefined;
    if (current?.kind === 'bank' && !current.request && !form.dirty()) {
      this.closeEditor();
      return;
    }
    const request = form.buildRequest();
    if (state.key === null && state.intoBank) {
      const cohortId = this.savingContext().courseCohortId;
      if (!cohortId) {
        this.externalEditorProblems.set([this.i18n.t('myQuiz.save.needsCourse')]);
        return;
      }
      const categoryIds = this.bankCategoryIds();
      const bankRequest = categoryIds.length > 0 ? { ...request, categoryIds } : request;
      this.bankCategoryIds.set([]);
      if (!next) {
        // "Agregar al cuestionario": the editor closes first, so a refused write can bring it back.
        this.closeEditor();
        this.createInBank(bankRequest, cohortId, true);
        return;
      }
      this.createInBank(bankRequest, cohortId, false);
      // "Agregar y crear otra": the editor stays on screen, blank, for the next question.
      this.openEditor({
        key: null,
        type: state.type,
        visited: [state.type],
        fieldErrors: {},
        intoBank: true,
      });
      return;
    }
    if (state.staged) {
      // «Agregar esta pregunta»: it joins the quiz at once, and the form is blank for the next one.
      this.addWritten(state.type, request);
      this.addedAndNext.set(this.selected().length);
      return;
    }
    if (state.key === null) {
      const draft: DraftSelection = {
        kind: 'draft',
        key: `draft-${++this.draftSequence}`,
        type: state.type,
        request,
        pointsInput: '',
      };
      this.updateSelections(list => [...list, draft]);
      if (next) {
        this.openEditor({ key: null, type: state.type, visited: [state.type], fieldErrors: {} });
        this.addedAndNext.set(this.selected().length);
        // The new session draws new forms and the focused field goes with the old one: put the
        // focus on the first field of the blank form, as the bank editor does after saving.
        afterNextRender(() => this.workspace()?.focusEditor(), { injector: this.injector });
        return;
      }
      this.toast.success(this.i18n.t('myQuiz.composer.addedToast'));
    } else {
      this.selected.update(list =>
        list.map(selection =>
          selection.key === state.key ? { ...selection, request } : selection,
        ),
      );
      this.draftErrors.update(errors => {
        const next = { ...errors };
        delete next[state.key!];
        return next;
      });
    }
    this.closeEditor();
  }

  /** Opens the editor again with the question the bank refused, so it is not written from scratch. */
  recoverFailedQuestion(): void {
    const failed = this.bankFailed();
    if (!failed) return;
    this.bankFailed.set(null);
    this.bankCreateError.set('');
    this.bankCategoryIds.set(failed.request.categoryIds ?? []);
    this.openEditor({
      key: null,
      type: failed.request.type,
      visited: [failed.request.type],
      fieldErrors: failed.fieldErrors,
      intoBank: true,
      seed: failed.request,
    });
  }

  /**
   * Creates a question of the bank in the background and adds it to the quiz once it is saved, so
   * the professor can write the next one without waiting.
   * @param request the question as written
   * @param cohortId the course whose bank it goes to
   * @param closed whether the editor was closed when it was added: the success then toasts instead
   */
  private createInBank(request: TheoryItemRequest, cohortId: string, closed: boolean): void {
    const requestedChallengeId = this.challengeId();
    // Where the question goes is decided when it is asked for, not when the answer comes back.
    const intoPanel = this.addOpen();
    this.bankCreateError.set('');
    this.bankFailed.set(null);
    this.bankCreating.update(count => count + 1);
    this.bankService
      .createItem(request, cohortId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: item => {
          this.bankCreating.update(count => count - 1);
          if (this.challengeId() !== requestedChallengeId) return;
          this.bank.reload();
          if (intoPanel) {
            // From the panel's bank: the question waits in «Elegidas», ticked, as the bank's own.
            this.bankChecked.update(values =>
              new Map(values).set(item.itemVersionId, { ...item, usedInContents: 0 }),
            );
            return;
          }
          this.addItems([item]);
          if (closed) {
            this.toast.success(this.i18n.t('myQuiz.composer.addedToast'));
          } else {
            this.bankAdded.set(statementText(request.statement).trim());
          }
        },
        error: (error: unknown) => {
          this.bankCreating.update(count => count - 1);
          const fieldErrors = parseBackendError(this.i18n, error).fieldErrors;
          this.bankFailed.set({ request, fieldErrors });
          const message = this.i18n.t('myQuiz.bank.createFailed', {
            statement: statementText(request.statement).trim(),
          });
          this.bankCreateError.set(message);
          // The question was not added to the quiz. Closed, the editor comes back with it, its error and
          // the recover button, unless the professor has opened another editor since.
          if (!closed) return;
          this.toast.error(message);
          if (this.editor() !== null) return;
          this.bankCategoryIds.set(request.categoryIds ?? []);
          this.openEditor({
            key: null,
            type: request.type,
            visited: [request.type],
            fieldErrors,
            intoBank: true,
            seed: request,
          });
        },
      });
  }

  closeEditor(): void {
    // The bank's «Crear pregunta» opened over the panel: «Escribir» starts again blank behind it.
    const backToPanel = this.addOpen() && this.editor() !== null && !this.editor()?.staged;
    this.bankCategoryIds.set([]);
    this.editor.set(null);
    this.dismissEditorProblems();
    this.editorDiscardPending.set(false);
    this.bankAdded.set('');
    if (backToPanel) this.openStagedEditor();
  }

  /**
   * The drawer's close button, Esc, its backdrop or "Cancelar": with unsaved edits in the form it
   * asks before dropping them, otherwise it closes at once.
   */
  requestCloseEditor(): void {
    if (this.editorHasEdits()) {
      this.editorDiscardPending.set(true);
      return;
    }
    this.closeEditor();
  }

  /** Whether the open editor holds edits of the question that were not added to the quiz yet. */
  private editorHasEdits(): boolean {
    return this.editor() !== null && this.editorForms().some(form => form.dirty());
  }

  /** Drops the edits of the question and closes the editor. */
  discardEditor(): void {
    this.closeEditor();
  }

  /** Back to the editor, with the edits as they were. */
  keepEditing(): void {
    this.editorDiscardPending.set(false);
  }

  // ── Leaving ─────────────────────────────────────────────────────────

  confirmNavigation(): void {
    const pending = this.pendingNavigation();
    this.pendingNavigation.set(null);
    if (!pending) return;
    this.closeEditor();
    this.leaveWith(this.router.navigateByUrl(pending.url));
  }

  /**
   * Asked by the route guard before any navigation leaves the page. An unsaved composition holds
   * the navigation back and opens the page's own confirmation; confirming resumes it.
   * @param targetUrl the URL the router was heading to
   * @returns true when the page can be left right away
   */
  canLeave(targetUrl: string): boolean {
    if (this.leaveConfirmed) return true;
    // A question being written counts as unsaved work too, even before it is added to the quiz.
    if (!this.editorHasEdits()) {
      if (this.selected().length === 0) return true;
      // The quiz just as it was loaded to edit has nothing to lose.
      if (this.editSeed && !this.compositionChanged(this.editSeed)) return true;
    }
    // HU51: only one dialog at a time. The editor is hidden, not closed, while the leave dialog is open
    // (`editorOpen`), so "Seguir editando" gives the question back as it was; leaving closes it.
    this.abandonImpactConfirmation();
    this.pendingNavigation.set({ kind: 'route', url: targetUrl });
    return false;
  }

  /**
   * HU51: only one dialog at a time. Leaving while the impact is loading or its confirmation is open drops
   * that confirmation (nothing was written yet); if the professor stays, saving again asks for it again.
   */
  private abandonImpactConfirmation(): void {
    const previewing = this.previewSubscription !== undefined && !this.previewSubscription.closed;
    if (!previewing && !this.pendingSave && !this.pendingPoints) return;
    this.previewSubscription?.unsubscribe();
    this.previewSubscription = undefined;
    this.pendingSave = null;
    this.pendingPoints = null;
    this.pointsImpactCount.set(null);
    this.studentImpact.set(null);
    this.isConfirmOpen.set(false);
    this.submitting.set(false);
  }

  cancelNavigation(): void {
    this.pendingNavigation.set(null);
  }

  // ── Labels ──────────────────────────────────────────────────────────

  typeLabel(type: TheoryItemType): string {
    this.i18n.lang();
    return this.i18n.t(`myQuiz.types.${type}`);
  }

  // ── Save ────────────────────────────────────────────────────────────

  /** Whether the loaded composition differs from the one being edited. */
  hasUnsavedComposition(): boolean {
    if (this.readOnly()) return false;
    const seed = this.editSeed;
    if (!seed) return this.editorHasEdits() || this.selected().length > 0;
    return this.editorHasEdits() || this.compositionChanged(seed);
  }

  /**
   * Whether the composition differs from the quiz as it was loaded, compared by value: a list rebuilt
   * with the same questions, points and settings is no change. The lock of each point is left out, since
   * the draw locks them all while it is on.
   * @param seed the quiz as it was loaded to edit
   */
  private compositionChanged(seed: QuizEditSeed): boolean {
    const sameQuestions =
      this.selected().length === seed.selections.length &&
      this.selected().every((selection, index) => {
        const saved = seed.selections[index];
        return (
          saved !== undefined &&
          selection.kind === 'bank' &&
          // A question edited in place keeps its version until saved: its pending write is the change.
          !selection.request &&
          selection.key === saved.key &&
          selection.item.itemVersionId === saved.item.itemVersionId &&
          selection.pointsInput === saved.pointsInput
        );
      });
    return (
      !sameQuestions ||
      this.navigation() !== seed.navigation ||
      this.randomOrder() !== seed.randomOrder ||
      this.randomDraw() !== (seed.drawCount !== null) ||
      (this.randomDraw() && this.drawAmount() !== seed.drawCount)
    );
  }

  /**
   * Saves the quiz of the challenge: the bound one, or `challengeId` when an embedding page saves
   * it for the challenge it has just created.
   */
  save(challengeId?: string, withoutDraw = false): void {
    if (this.readOnly()) return;
    const id = (challengeId ?? this.challengeId())?.trim();
    if (!id || !UUID_PATTERN.test(id)) {
      this.stopSave(this.i18n.t('myQuiz.validation.missingChallenge'));
      return;
    }
    const contentProblem = this.contentProblem();
    if (contentProblem !== null) {
      this.stopSave(contentProblem.text);
      return;
    }
    // Generated questions still to review would be lost without a word: ask first.
    if (this.aiPendingCount() > 0) {
      this.aiSaveHeld.set({ challengeId });
      if (this.embedded()) this.saveHeld.emit();
      return;
    }
    // A draw that gives every student all the questions only changes the order: the professor is asked
    // first, and the save goes on without the draw (see `saveWithoutDraw`).
    if (!withoutDraw && this.drawsAll()) {
      this.drawAllHeld.set({ challengeId });
      if (this.embedded()) this.saveHeld.emit();
      return;
    }
    // HU51: the composition this save is about (every change to it makes a new list) and the screen it was
    // asked from, to tell whether a late impact still answers what the professor is looking at.
    const selectedAtSave = this.selected();
    const stepAtSave = this.step();
    const bankOpenAtSave = this.bankOpen();
    // The impact answers for the composition and the screen as they were when saving. If the professor
    // changed the composition (even with the editor already closed), moved to another step, or opened a
    // panel or dialog (editor, bank, leave) while it was loading, its answer — success or failure — is
    // dropped: nothing was written, only one overlay is ever open, and saving again asks with the new state.
    const moved = (): boolean =>
      this.selected() !== selectedAtSave ||
      this.step() !== stepAtSave ||
      this.bankOpen() !== bankOpenAtSave ||
      this.editor() !== null ||
      this.pendingNavigation() !== null;
    const selections = selectedAtSave.map(selection => ({ ...selection }));
    const gradeScale = this.gradeScale();
    // The options go with the composition they were chosen for, also after a confirmation or a slow write.
    const navigation = this.navigation();
    const levelKind = this.levelKind();
    const randomOrder = this.randomOrder();
    // Question pool: read with the rest, so the request matches what the professor saw.
    const drawCount = this.randomDraw() && !withoutDraw ? this.drawAmount() : null;

    // HU51: one authoring link for the whole save, read now: the page is reused across challenges, so the
    // first visit's snapshot may be stale. Its course goes to the new questions (HU111) and the composition
    // (HU51), and its return URL takes the professor back.
    const context = this.savingContext();
    // HU111: a new question of the bank belongs to a course, the one the challenge was opened from.
    const cohortId = context.courseCohortId;
    if (!cohortId && selections.some(selection => selection.kind === 'draft')) {
      this.submitError.set(this.i18n.t('myQuiz.save.needsCourse'));
      this.reportStopped();
      return;
    }

    const writes: BankWrite[] = selections.flatMap((selection): BankWrite[] => {
      if (selection.kind === 'draft') {
        // Checked above: there is no draft without a course.
        return cohortId
          ? [{ kind: 'create', key: selection.key, request: selection.request, cohortId }]
          : [];
      }
      return selection.request
        ? [
            {
              kind: 'update',
              key: selection.key,
              itemId: selection.item.itemId,
              request: selection.request,
            },
          ]
        : [];
    });

    const edit = this.editSeed;
    const pointsOnly =
      !!edit &&
      writes.length === 0 &&
      selections.length === edit.selections.length &&
      selections.every(
        (selection, index) =>
          selection.kind === 'bank' &&
          selection.item.itemVersionId === edit.selections[index]?.item.itemVersionId &&
          !selection.request,
      ) &&
      selections.some(
        (selection, index) => selection.pointsInput !== edit.selections[index]?.pointsInput,
      ) &&
      navigation === edit.navigation &&
      randomOrder === edit.randomOrder &&
      // The backend refuses loose points on a quiz with a pool: it is composed again instead.
      drawCount === null &&
      edit.drawCount === null &&
      !edit.preserved.drawRules;
    if (pointsOnly && edit) {
      const items = this.composeRequest(selections, gradeScale, new Map(), false);
      this.submitting.set(true);
      this.submitError.set(null);
      this.cancelSave();
      this.previewSubscription = this.contentCatalog.pointsImpact(edit.contentId, items).subscribe({
        next: impact => {
          if (moved()) {
            this.submitting.set(false);
            return;
          }
          // The backend counts the deliveries of every earlier version of the quiz the new weighting reaches
          // (QA H-01). Its count is the only one: the deliveries the quiz shows may be out of that reach.
          const affected = impact.affectedCount;
          if (affected === 0) {
            this.persistPoints(edit.contentId, items, id, context);
            return;
          }
          this.pendingPoints = items;
          this.pointsImpactCount.set(affected);
        },
        error: (error: unknown) => this.showSaveError(error),
      });
      return;
    }

    this.submitting.set(true);
    this.submitError.set(null);
    this.draftErrors.set({});
    this.cancelSave();
    // HU51 (CI-66): before writing anything, see what each bank edit would recalculate. With no edit
    // there is nothing to preview: of([]) emits once, forkJoin([]) would complete without emitting.
    const updates = writes.filter((write): write is BankUpdate => write.kind === 'update');
    const previews$: Observable<EditPreview[]> = updates.length
      ? forkJoin(
          updates.map(write =>
            this.bankService.previewImpact(write.itemId, write.request).pipe(
              map(impact => ({
                key: write.key,
                itemId: write.itemId,
                request: write.request,
                impact,
              })),
              catchError((error: unknown) =>
                throwError((): DraftSaveError => ({ draftKey: write.key, error })),
              ),
            ),
          ),
        )
      : of([]);
    this.previewSubscription = previews$
      .pipe(
        // HU51 (fase 5.3.6): a recalculating edit also says which deliveries it changes, before the
        // confirmation shows them. A failure stops the save here, as a failed impact does.
        switchMap(previews => {
          const recalculating = previews.filter(preview => needsConfirmation(preview.impact));
          if (recalculating.length === 0) return of({ previews, students: null });
          // One simulation for all the edits of the save: asking one by one would count a delivery twice.
          return this.bankService
            .previewEditsImpact({
              questionEdits: recalculating.map(preview => ({
                itemId: preview.itemId,
                question: preview.request,
              })),
            })
            .pipe(map(students => ({ previews, students })));
        }),
      )
      .subscribe({
        next: ({ previews, students }) => {
          if (moved()) {
            this.submitting.set(false);
            this.reportStopped();
            return;
          }
          const recalculating = previews.filter(preview => needsConfirmation(preview.impact));
          const save: PendingSave = {
            id,
            context,
            selections,
            gradeScale,
            navigation,
            levelKind,
            randomOrder,
            drawCount,
            writes,
            confirmedKeys: new Set(recalculating.map(preview => preview.key)),
          };
          if (recalculating.length === 0) {
            this.persist(save, '');
            return;
          }
          const summary = summarizeImpacts(
            previews.map(preview => preview.impact),
            previews.map(preview => this.impactLabel(selections, preview.key)),
          );
          // No delivery, answer or content is affected: nothing to confirm, the composition is saved with
          // the confirmation the panel would have asked for, with no reason.
          if (!hasAffectedDeliveries(summary, students)) {
            this.persist(save, '');
            return;
          }
          this.pendingSave = save;
          this.impact.set(summary);
          this.studentImpact.set(students);
          this.reason.set('');
          this.isConfirmOpen.set(true);
        },
        error: (error: unknown) => {
          if (moved()) {
            this.submitting.set(false);
            this.reportStopped();
            return;
          }
          this.showSaveError(error);
        },
      });
  }

  /**
   * The authoring context read from the URL right now: the page is reused across challenges, so a
   * save never trusts a value computed on an earlier visit.
   */
  private savingContext(): ChallengeAuthoringContext {
    return this.withHostCourse(
      readChallengeAuthoringContext(this.route?.snapshot.queryParamMap ?? null),
    );
  }

  /** The course an embedding page gives, when the URL carries none. */
  private withHostCourse(context: ChallengeAuthoringContext): ChallengeAuthoringContext {
    const course = this.hostCourseCohortId();
    return context.courseCohortId || !course ? context : { ...context, courseCohortId: course };
  }

  /** Embedded: tells the page that holds the composer that its save stopped. */
  private reportStopped(reason: QuizSaveFailureReason = 'other'): void {
    if (this.embedded()) this.saveFailed.emit(reason);
  }

  /** A precondition can stop a save before any request; never leave the embedding page waiting. */
  private stopSave(message: string): void {
    this.submitting.set(false);
    this.submitError.set(message);
    this.reportStopped();
  }

  confirmPoints(): void {
    const items = this.pendingPoints;
    const contentId = this.editSeed?.contentId;
    const challengeId = this.challengeId()?.trim();
    this.pendingPoints = null;
    this.pointsImpactCount.set(null);
    if (items && contentId && challengeId && this.canWriteQuiz()) {
      this.persistPoints(contentId, items, challengeId, this.savingContext());
      return;
    }
    // Nothing is written (the permission went away meanwhile): the form must not stay "saving".
    this.submitting.set(false);
  }

  cancelPoints(): void {
    this.pendingPoints = null;
    this.pointsImpactCount.set(null);
    this.submitting.set(false);
  }

  private persistPoints(
    contentId: string,
    items: ComposeQuestionRequest[],
    challengeId: string,
    context: ChallengeAuthoringContext,
  ): void {
    this.saveSubscription = this.contentCatalog.updatePoints(contentId, items).subscribe({
      next: () => {
        this.submitting.set(false);
        if (this.challengeId()?.trim() !== challengeId) return;
        this.leaveWith(this.router.navigateByUrl(this.exitUrl(context)));
      },
      error: (error: unknown) => this.showSaveError(error),
    });
  }

  checkDeactivation(): void {
    if (this.readOnly()) return;
    const id = this.challengeId()?.trim();
    if (!id || !this.canDeactivate() || this.checkingDeactivation()) return;
    this.checkingDeactivation.set(true);
    this.deactivationError.set(null);
    this.contentCatalog.deactivationCheck(id).subscribe({
      next: check => {
        this.checkingDeactivation.set(false);
        if (check.allowed) {
          this.confirmDeactivationOpen.set(true);
        } else {
          const counts: Record<string, number> = {
            OPEN_ATTEMPTS: check.openAttempts,
            PENDING_CORRECTIONS: check.pendingCorrections,
            PENDING_APPEALS: check.pendingAppeals,
          };
          this.deactivationError.set(
            check.reasons
              .map(reason =>
                this.i18n.t(
                  `myQuiz.deactivation.reasons.${reason in counts || reason === 'DEACTIVATED' ? reason : 'UNKNOWN'}`,
                  { count: counts[reason] ?? 0 },
                ),
              )
              .join(' '),
          );
        }
      },
      error: () => {
        this.checkingDeactivation.set(false);
        this.deactivationError.set(this.i18n.t('myQuiz.deactivation.checkFailed'));
      },
    });
  }

  deactivate(): void {
    if (this.readOnly()) return;
    const id = this.challengeId()?.trim();
    this.confirmDeactivationOpen.set(false);
    if (!id || !this.canDeactivate() || this.deactivating()) return;
    this.deactivating.set(true);
    this.challenges.updateChallengeStatus(id, 'ARCHIVED').subscribe({
      next: () => {
        this.deactivating.set(false);
        this.challenge.reload();
      },
      error: () => {
        this.deactivating.set(false);
        this.deactivationError.set(this.i18n.t('myQuiz.deactivation.failed'));
      },
    });
  }

  /** Opens the form of one conflict with nothing carried over from the one that was open before. */
  selectConflict(correctionId: string): void {
    this.conflictPoints.set('');
    this.conflictReason.set('');
    this.conflictError.set(null);
    this.selectedConflict.set(correctionId);
  }

  cancelConflict(): void {
    this.selectedConflict.set(null);
    this.conflictError.set(null);
  }

  rectifyConflict(item: RecalculationConflict): void {
    if (this.readOnly() || !this.canCorrect() || this.correctingConflict() !== null) return;
    const points = /^\d+(?:[.,]\d{1,2})?$/.test(this.conflictPoints())
      ? toStoredCents(typedCents(this.conflictPoints()), gradeScaleOf(item.gradeScale)) / 100
      : NaN;
    const reason = this.conflictReason().trim();
    if (!Number.isFinite(points) || points > item.pendingPoints || !reason) {
      this.conflictError.set(this.i18n.t('myQuiz.conflicts.invalid'));
      return;
    }
    this.correctingConflict.set(item.correctionId);
    this.conflictError.set(null);
    this.corrections.settle(item.correctionId, points, reason).subscribe({
      next: () => {
        this.correctingConflict.set(null);
        this.conflictPoints.set('');
        this.conflictReason.set('');
        this.selectedConflict.set(null);
        this.conflictsResource.reload();
      },
      error: () => {
        this.correctingConflict.set(null);
        this.conflictError.set(this.i18n.t('myQuiz.conflicts.failed'));
      },
    });
  }

  conflictScore(value: number, scale: number): string {
    return formatInScale(value, gradeScaleOf(scale), this.i18n.locale());
  }

  /** HU51: the professor confirmed the recalculation; the composition is saved with it. */
  confirmRecalculation(): void {
    const save = this.pendingSave;
    this.pendingSave = null;
    this.studentImpact.set(null);
    if (!save) return;
    this.persist(save, this.reason().trim());
  }

  /** HU51: the professor cancelled (button or Esc): nothing is written, neither the edits nor the composition. */
  cancelRecalculation(): void {
    this.pendingSave = null;
    this.studentImpact.set(null);
    this.submitting.set(false);
    this.reportStopped();
  }

  /**
   * The category named after the course, where the written questions with no category of their own
   * go: found, or created, once per save. It never fails the save: without it (no name, a read-only
   * role, the category limit, a network error) the questions are saved with no category.
   * @param writes every bank write of the save
   * @returns its id, or null when there is no question to put in it or it could not be had
   */
  private resolveDefaultCategory(writes: readonly BankWrite[]): Observable<number | null> {
    const bare = writes.find(
      (write): write is Extract<BankWrite, { kind: 'create' }> =>
        write.kind === 'create' && !write.request.categoryIds?.length,
    );
    if (!bare) return of(null);
    return this.courses.getCohortById(bare.cohortId).pipe(
      switchMap(course =>
        this.categoryService.findOrCreateByName(bare.cohortId, cohortDisplayName(course)),
      ),
      catchError((error: unknown) => {
        this.logger.warn('The category of the course could not be had; saving without it', error);
        return of(null);
      }),
    );
  }

  /**
   * Writes the bank questions one after the other and composes the content with what they returned.
   * @param save what to write, and which edits the professor confirmed (HU51)
   * @param reason the optional reason of the confirmation
   */
  private persist(save: PendingSave, reason: string): void {
    const {
      id,
      context,
      selections,
      gradeScale,
      navigation,
      levelKind,
      randomOrder,
      drawCount,
      writes,
      confirmedKeys,
    } = save;
    const withConfirmation = (write: BankWrite): TheoryItemRequest =>
      confirmedKeys.has(write.key)
        ? { ...write.request, recalculationConfirmed: true, ...(reason ? { reason } : {}) }
        : write.request;
    // Editing a saved quiz replaces the version that was loaded, never whichever is current now: if
    // another save replaced it in the meantime, the backend answers 409 and nothing is overwritten.
    const edit = this.editSeed;
    let defaultCategoryId: number | null = null;
    this.saveSubscription = this.resolveDefaultCategory(writes)
      .pipe(
        tap(id => (defaultCategoryId = id)),
        switchMap(() => of(edit?.contentId ?? null)),
        switchMap(targetContentId => {
          // The saved questions of a quiz being replaced are its own copies, and a copy follows its latest
          // version: editing one through the bank would change the current quiz before the replace is
          // saved. Their edits go with the replace instead, which applies everything or nothing.
          const copyEdits = edit && targetContentId ? savedCopyEdits(writes, edit) : [];
          const withReplace = new Set<BankWrite>(copyEdits);
          const bankWrites = writes.filter(write => !withReplace.has(write));
          const collectedFailures: DraftSaveError[] = [];
          return from(bankWrites).pipe(
            concatMap(write => {
              const request = withConfirmation(write);
              // A written question goes to the bank (no `inBank: false`) and, without a category of its
              // own, into the one named after the course.
              const api$ =
                write.kind === 'create'
                  ? this.bankService.createItem(
                      defaultCategoryId !== null && !request.categoryIds?.length
                        ? { ...request, categoryIds: [defaultCategoryId] }
                        : request,
                      write.cohortId,
                    )
                  : this.bankService.updateItem(write.itemId, request);
              return api$.pipe(
                tap(item => this.replaceWithSaved(write.key, item)),
                map((item): BankWriteOutcome => ({ ok: true, key: write.key, item })),
                catchError((error: unknown) => {
                  if (shouldAbortBankWrites(error)) {
                    if (collectedFailures.length > 0) {
                      this.applyDraftFieldErrors(collectedFailures);
                    }
                    return throwError(() => error);
                  }
                  collectedFailures.push({ draftKey: write.key, error });
                  return of<BankWriteOutcome>({ ok: false, draftKey: write.key, error });
                }),
              );
            }),
            toArray(),
            switchMap(outcomes => {
              const failures = outcomes.filter(
                (outcome): outcome is Extract<BankWriteOutcome, { ok: false }> => !outcome.ok,
              );
              if (failures.length > 0) {
                return throwError((): DraftBatchSaveError => ({ failures }));
              }
              const savedByKey = new Map(
                outcomes
                  .filter(
                    (outcome): outcome is Extract<BankWriteOutcome, { ok: true }> => outcome.ok,
                  )
                  .map(outcome => [outcome.key, outcome.item]),
              );
              const items = this.composeRequest(
                selections,
                gradeScale,
                savedByKey,
                drawCount !== null,
                edit,
              );
              if (edit && targetContentId) {
                return this.contentCatalog.update(targetContentId, {
                  content: this.editRequest(id, items, edit, {
                    navigation,
                    // With the draw on every student gets their own order: it is not a choice any more.
                    randomOrder: randomOrder || drawCount !== null,
                    drawCount,
                    courseCohortId:
                      this.editCohortId === undefined
                        ? context.courseCohortId
                        : (this.editCohortId ?? undefined),
                  }),
                  questionEdits: copyEdits.map(write => ({
                    itemId: write.itemId,
                    question: withConfirmation(write),
                  })),
                });
              }
              // Question pool: the rules are sent only when the draw is on.
              return this.contentCatalog.compose(
                id,
                items,
                CLASSIC_PRESENTATION,
                navigation,
                levelKind,
                randomOrder || drawCount !== null,
                // HU51: the course of the authoring context, only when the page was opened from one.
                context.courseCohortId,
                drawCount === null ? undefined : poolRules(drawCount),
              );
            }),
          );
        }),
      )
      .subscribe({
        next: () => {
          this.submitting.set(false);
          // Embedded: the page that holds the composer decides where to go next.
          if (this.embedded()) {
            this.saved.emit(id);
            return;
          }
          // Only the composition that was saved may take the professor to the list.
          if (this.challengeId()?.trim() !== id) return;
          // A new challenge with a restricted audience: the audience is written before leaving.
          if (this.audienceCohortId() && this.audienceChanged()) {
            this.saveAudienceThenLeave(id, context);
            return;
          }
          // Opened from a roadmap node editor: back to the course, which links it to the node.
          const handBack = nodeHandBackState(context, id);
          if (edit && context.returnUrl && !handBack) {
            // An edited quiz goes back to where the professor asked to edit it from.
            this.leaveWith(this.router.navigateByUrl(context.returnUrl));
            return;
          }
          this.leaveWith(
            handBack && context.returnUrl
              ? this.router.navigateByUrl(context.returnUrl, { state: handBack })
              : this.router.navigateByUrl(this.exitUrl(context)),
          );
        },
        error: (error: unknown) => this.showSaveError(error),
      });
  }

  /**
   * Shows why a save failed: next to the question for a bank write, otherwise as the general message.
   * @param error the failed impact, bank write or composition
   */
  private showSaveError(error: unknown): void {
    this.submitting.set(false);
    // The text is set here and not in a helper: check:error-toasts reads the handler's method to see
    // that the failure is told, and it does not follow a second call (error-toasts baseline).
    const raw = isDraftSaveError(error) ? error.error : error;
    if (isTheoryServiceUnavailable(raw)) {
      const seconds = theoryServiceRetryAfterSeconds(raw);
      this.submitError.set(
        seconds !== undefined
          ? this.i18n.t('myQuiz.save.serviceUnavailableRetryAfter', { seconds })
          : this.i18n.t('myQuiz.save.serviceUnavailable'),
      );
      this.reportStopped('unavailable');
      return;
    }
    if (isDraftBatchSaveError(error)) {
      const impactMessage =
        error.failures
          .map(failure => this.impactRejection(failure.error))
          .find((message): message is string => message !== null) ?? null;
      if (impactMessage) {
        if (error.failures.length > 1) {
          this.applyDraftFieldErrors(error.failures);
        }
        this.submitError.set(impactMessage);
        this.reportStopped('other');
        return;
      }
      this.showDraftErrors(error.failures);
      return;
    }
    // HU51: these rejections name a field the composer has no place for; their text must be seen.
    const impactMessage = this.impactRejection(raw);
    if (impactMessage) {
      this.submitError.set(impactMessage);
      this.reportStopped('other');
      return;
    }
    if (isDraftSaveError(error)) {
      this.showDraftErrors([error]);
      return;
    }
    const parsed = parseBackendError(this.i18n, error);
    this.submitError.set(
      this.totalMismatchMessage(error) ??
        this.wizardArcadeMessage(error) ??
        this.drawRuleMessage(error) ??
        errorCodeMessage(error, this.i18n) ??
        this.editStateConflict(error) ??
        (Object.keys(parsed.fieldErrors).length
          ? Object.values(parsed.fieldErrors).join('; ')
          : null) ??
        this.i18n.t('myQuiz.save.genericError'),
    );
    // Last: an embedding page reads `submitError` as soon as it hears the stop.
    this.reportStopped('other');
  }

  // ── Internals ───────────────────────────────────────────────────────

  private addItems(items: readonly TheoryItemBase[]): void {
    const fresh = items.filter(
      (item, index) =>
        !this.isSelected(item.itemVersionId) &&
        items.findIndex(other => other.itemVersionId === item.itemVersionId) === index,
    );
    if (!fresh.length) return;
    this.updateSelections(list => [
      ...list,
      ...fresh.map((item): QuizSelection => ({
        kind: 'bank',
        key: `bank-${item.itemVersionId}`,
        item,
        pointsInput: '',
      })),
    ]);
  }

  /**
   * Changes the quiz and shares the points out evenly again, so they keep adding up to the full
   * score. The points of a saved quiz are only shared out again by this change.
   */
  private updateSelections(change: (list: QuizSelection[]) => QuizSelection[]): void {
    this.selected.update(list => {
      const next = change(list);
      if (this.randomDraw()) return this.withDrawPoints(next);
      return rebalancePoints(next, this.fullScore(), this.i18n.locale());
    });
  }

  /**
   * Gives every question the same points, the full score split between the K a student gets. They
   * are not typed while the draw is on, and the backend asks the questions of a rule to be worth the
   * same, so no leftover cent is handed to one of them.
   */
  private withDrawPoints(list: QuizSelection[]): QuizSelection[] {
    const amount = clampDrawCount(this.drawCount(), list.length);
    const share = formatCents(poolShareCents(this.fullScore(), amount), this.i18n.locale());
    return list.map(selection => ({ ...selection, pointsInput: share }));
  }

  /** Why the draw switch is not available for a quiz that was saved, or null when it is. */
  private drawBlockOf(seed: QuizEditSeed): 'wizard' | 'unsupported' | null {
    if (seed.preserved.quizMode === 'WIZARD') return 'wizard';
    return seed.preserved.drawRules && seed.drawCount === null ? 'unsupported' : null;
  }

  private openEditor(state: Omit<EditorState, 'session'>): void {
    this.dismissEditorProblems();
    this.addedAndNext.set(null);
    const courseId = this.savingContext().courseCohortId ?? undefined;
    if (courseId && courseId === this.editorCourseId()) {
      // Same course as the last opening: read it again, its AI may have changed meanwhile.
      this.editorCourse.reload();
    } else {
      this.editorCourseId.set(courseId);
    }
    this.editor.set({ ...state, session: ++this.editorSession });
  }

  /** How a multiple choice question is graded: its mode, its penalty and each option's mark. */
  private mcGrading(item: { payload: unknown; criterion?: unknown }): McGrading {
    const options = (item.payload as { options?: string[] } | null)?.options ?? [];
    const criterion = (item.criterion ?? {}) as {
      correctIndex?: number;
      correctIndexes?: number[];
      weights?: number[];
      scoring?: { mode?: MultipleChoiceScoringMode; floor?: number };
    };
    const weights = criterion.weights ?? [];
    const mode: MultipleChoiceScoringMode =
      criterion.scoring?.mode ?? (weights.length ? 'WEIGHTED' : 'SINGLE');
    const correct = (index: number): boolean => {
      if (mode === 'WEIGHTED') return (weights[index] ?? 0) > 0;
      if (mode === 'SINGLE') return (criterion.correctIndex ?? 0) === index;
      return (criterion.correctIndexes ?? []).includes(index);
    };
    return {
      mode: this.i18n.t(`theoryForm.mode.${mode}.label`),
      penalty: criterion.scoring?.floor === PENALTY_FLOOR,
      options: options.map((text, index) => ({
        text,
        correct: correct(index),
        mark:
          mode === 'WEIGHTED'
            ? `${formatWeight(weights[index] ?? 0)} %`
            : correct(index)
              ? '✓'
              : '',
      })),
    };
  }

  private typeOf(selection: QuizSelection): TheoryItemType {
    return selection.kind === 'draft' ? selection.type : selection.item.type;
  }

  private selectionStatement(selection: QuizSelection): string {
    const raw =
      selection.request?.statement ?? (selection.kind === 'bank' ? selection.item.statement : '');
    return statementText(raw).trim();
  }

  private previewPoints(selection: QuizSelection): number | undefined {
    return pointsFormatProblem(selection.pointsInput)
      ? undefined
      : toStoredCents(toCents(selection.pointsInput), this.gradeScale()) / 100;
  }

  private loadPreview(item: TheoryItemBase): void {
    const id = item.itemVersionId;
    if (this.previewItems().has(id) || this.previewLoading().has(id)) return;
    this.previewLoading.update(values => new Set([...values, id]));
    this.previewErrors.update(values => ({ ...values, [id]: false }));
    this.bankService
      .getItem(item.itemId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: detail => {
          this.previewItems.update(values => new Map(values).set(id, detail));
          this.previewLoading.update(values => {
            const next = new Set(values);
            next.delete(id);
            return next;
          });
        },
        error: () => {
          this.previewLoading.update(values => {
            const next = new Set(values);
            next.delete(id);
            return next;
          });
          this.previewErrors.update(values => ({ ...values, [id]: true }));
        },
      });
  }

  private composeRequest(
    selections: QuizSelection[],
    gradeScale: GradeScale,
    savedByKey: ReadonlyMap<string, TheoryItemBase>,
    pool: boolean,
    edit?: QuizEditSeed | null,
  ): ComposeQuestionRequest[] {
    // A quiz saved as a pool the composer shows as a switch: turning it off makes every question one of the quiz.
    const keepsSavedRules = !pool && !!edit && edit.drawCount === null;
    const request = selections.flatMap((selection, index) => {
      const item =
        savedByKey.get(selection.key) ?? (selection.kind === 'bank' ? selection.item : undefined);
      return item
        ? [
            {
              itemVersionId: item.itemVersionId,
              order: index + 1,
              points: toStoredCents(toCents(selection.pointsInput), gradeScale) / 100,
              ...(pool ? { drawRule: POOL_RULE } : {}),
              ...(keepsSavedRules && selection.kind === 'bank' && selection.drawRule !== undefined
                ? { drawRule: selection.drawRule }
                : {}),
            },
          ]
        : [];
    });
    // The UI accepts a small shortfall caused by hundredth rounding (33,33 x 3). Carry that
    // residual into the final item so the request has an exact total without relying on service
    // rounding. Overages remain invalid in `contentProblem` and are never normalized silently.
    if (!pool && request.length > 0) {
      const totalCents = request.reduce((sum, item) => sum + Math.round(item.points * 100), 0);
      const residual = FULL_SCORE_CENTS - totalCents;
      if (residual > 0 && residual <= sumToleranceCents(request.length)) {
        const last = request.length - 1;
        const finalItem = request[last];
        if (finalItem) {
          request[last] = {
            ...finalItem,
            points: (Math.round(finalItem.points * 100) + residual) / 100,
          };
        }
      }
    }
    return request;
  }

  /**
   * The body that replaces the quiz: the questions on screen plus what the composer cannot change,
   * sent back as it was read so the quiz keeps its mode, its scale and its view.
   */
  private editRequest(
    challengeId: string,
    items: ComposeQuestionRequest[],
    edit: QuizEditSeed,
    options: {
      navigation: NavigationMode;
      randomOrder: boolean;
      drawCount: number | null;
      courseCohortId?: string;
    },
  ): ComposeContentRequest {
    const { presentationMode, levelKind, gradeScale, quizMode, drawRules } = edit.preserved;
    // A rule none of the questions on screen names any more would be refused by the backend. A pool the
    // composer shows as the draw switch is rewritten from the switch, not sent back as it was read.
    // A wizard quiz never draws: the backend refuses any draw rule on it, so none is sent.
    const keptRules =
      quizMode === 'WIZARD'
        ? undefined
        : options.drawCount === null
          ? edit.drawCount === null
            ? drawRules?.filter(rule => items.some(item => item.drawRule === rule.rule))
            : undefined
          : poolRules(options.drawCount);
    return {
      challengeId,
      items,
      presentationMode,
      navigation: options.navigation,
      levelKind,
      shuffleQuestions: options.randomOrder,
      ...(gradeScale === undefined ? {} : { gradeScale }),
      ...(quizMode === undefined ? {} : { quizMode }),
      ...(keptRules?.length ? { drawRules: keptRules } : {}),
      ...(options.courseCohortId ? { courseCohortId: options.courseCohortId } : {}),
    };
  }

  /** Drops the save in flight, so its result no longer touches the page nor navigates. */
  private cancelSave(): void {
    this.previewSubscription?.unsubscribe();
    this.previewSubscription = undefined;
    this.saveSubscription?.unsubscribe();
    this.saveSubscription = undefined;
  }

  /** Drops the bulk bank fetch in flight, so its result never lands on another challenge. */
  private cancelAddAll(): void {
    this.addAllSubscription?.unsubscribe();
    this.addAllSubscription = undefined;
  }

  /** Lets one navigation through the leave guard, whatever its outcome. */
  /**
   * Keeps the picker's value until the quiz is saved.
   * @param selection the groups and students the professor picked
   */
  onAudienceChange(selection: ChallengeAudienceSelection): void {
    this.audienceSelection.set(selection);
  }

  /**
   * Writes the audience of the quiz just saved, then leaves. The quiz is not sent again: a failed
   * audience keeps the page with a way on (see continueAfterAudienceFailure).
   * @param id the challenge whose quiz was saved
   * @param context the authoring context of the save
   */
  private saveAudienceThenLeave(id: string, context: ChallengeAuthoringContext): void {
    this.pendingLeave = { id, context };
    this.submitting.set(true);
    this.audienceService
      .saveAudience(id, this.audienceSelection(), true)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.submitting.set(false);
          this.pendingLeave = null;
          this.leaveAfterSave(id, context);
        },
        error: () => {
          this.submitting.set(false);
          this.audienceSaveFailed.set(true);
        },
      });
  }

  /** Goes on after a failed audience write, without saving the quiz again. */
  continueAfterAudienceFailure(): void {
    const pending = this.pendingLeave;
    this.pendingLeave = null;
    if (pending) this.leaveAfterSave(pending.id, pending.context);
  }

  /**
   * Where a saved new quiz takes the professor: back to the node it came from, or to the quiz list.
   * @param id the challenge saved
   * @param context the authoring context of the save
   */
  private leaveAfterSave(id: string, context: ChallengeAuthoringContext): void {
    const handBack = nodeHandBackState(context, id);
    if (this.isEditing() && context.returnUrl && !handBack) {
      // An edited quiz goes back to where the professor asked to edit it from.
      this.leaveWith(this.router.navigateByUrl(context.returnUrl));
      return;
    }
    this.leaveWith(
      handBack && context.returnUrl
        ? this.router.navigateByUrl(context.returnUrl, { state: handBack })
        : this.router.navigateByUrl(this.exitUrl(context)),
    );
  }

  private leaveWith(navigation: Promise<boolean>): void {
    this.leaveConfirmed = true;
    void navigation.finally(() => (this.leaveConfirmed = false));
  }

  private resetComposition(): void {
    this.cancelSave();
    this.pendingSave = null;
    this.pendingPoints = null;
    this.pointsImpactCount.set(null);
    this.isConfirmOpen.set(false);
    this.cancelAddAll();
    this.addingAll.set(false);
    this.addAllFailed.set(false);
    this.step.set('compose');
    this.selected.set([]);
    this.editSeed = null;
    this.editCohortId = undefined;
    this.editAttempts.set(null);
    this.gradeScale.set(DEFAULT_GRADE_SCALE);
    this.submitting.set(false);
    this.submitError.set(null);
    this.navigation.set('FREE');
    this.randomOrder.set(false);
    this.randomDraw.set(false);
    this.drawCount.set(DEFAULT_DRAW_COUNT);
    this.drawBlocked.set(null);
    this.openDetails.set(new Set());
    this.bankOpen.set(false);
    this.previewItems.set(new Map());
    this.previewLoading.set(new Set());
    this.previewErrors.set({});
    this.openPreviews.set(new Set());
    this.bankChecked.set(new Map());
    this.addOpen.set(false);
    this.writtenAdded.set(0);
    this.aiPicked.set(new Set());
    this.draftErrors.set({});
    this.pendingNavigation.set(null);
    this.closeEditor();
  }

  /**
   * The 422 of a wizard quiz composed in the arcade mode (HU74), translated.
   * @param error the error of the composition
   * @returns the message, or null when the error is another one
   */
  /** A conflict identifies the current state, without proving which other operation changed it. */
  private editStateConflict(error: unknown): string | null {
    return this.editSeed && challengeErrorStatus(error) === 409
      ? this.i18n.t('myQuiz.save.conflict')
      : null;
  }

  /**
   * The draw rule the backend refused. Its message is `<field>: content.draw_rule.<reason>`: the
   * reason has its own text (`errors.byCode.content.draw_rule.<reason>`), so the teacher sees what to
   * change. Any other reason keeps the generic text of the code.
   */
  private drawRuleMessage(error: unknown): string | null {
    const reason = this.drawRuleReason(error);
    if (!reason) return null;
    const key = `errors.byCode.content.draw_rule.${reason}`;
    return this.i18n.has(key) ? this.i18n.t(key) : null;
  }

  /**
   * The reason of the draw rule the backend refused, whichever channel it travels on: the field errors
   * (`draw_rules` or `items`, read as `hasBackendProblem` does), or any text of the body that names
   * `content.draw_rule.<reason>` (the message, the detail or a `rule` param of the same problem).
   * @param error the failed save
   * @returns the reason, or null when the body names none
   */
  private drawRuleReason(error: unknown): string | null {
    for (const field of ['draw_rules', 'items']) {
      const known = DRAW_RULE_REASONS.find(reason =>
        hasBackendProblem(error, field, `content.draw_rule.${reason}`),
      );
      if (known) return known;
    }
    const raw =
      errorBody(error) ??
      (error && typeof error === 'object' && 'error' in error ? error.error : error);
    const text = typeof raw === 'string' ? raw : (JSON.stringify(raw) ?? '');
    const named = /content\.draw_rule\.(\w+)/.exec(text);
    if (named) return named[1];
    if (errorCode(error) !== 'THEORY_CONTENT_DRAW_RULE_INVALID') return null;
    const rule = /"rule"\s*:\s*"(\w+)"/.exec(text);
    return rule ? rule[1] : null;
  }

  private wizardArcadeMessage(error: unknown): string | null {
    return hasBackendProblem(error, 'presentation_mode', WIZARD_ARCADE_KEY)
      ? this.i18n.t('myQuiz.save.wizardArcade')
      : null;
  }

  /**
   * The backend total mismatch (UUID-013): the key and the `sum` are read through the raw
   * channel, because `total_mismatch` is not a translated error code and `sum` is data the
   * message computes with — the translated view would replace both with generic copy.
   */
  private totalMismatchMessage(error: unknown): string | null {
    if (!hasBackendProblem(error, 'points', TOTAL_MISMATCH_KEY)) return null;
    const sum = backendProblemValue(error, 'sum');
    if (sum === undefined)
      return this.i18n.t('myQuiz.save.totalMismatch', { total: this.fullScoreLabel() });
    const cents = toScaleCents(toCents(sum) / 100, this.gradeScale());
    const amount = formatCents(Math.abs(this.fullScore() - cents), this.i18n.locale());
    return this.i18n.t(
      cents < this.fullScore() ? 'myQuiz.save.backendMissing' : 'myQuiz.save.backendOver',
      { sum: formatCents(cents, this.i18n.locale()), total: this.fullScoreLabel(), amount },
    );
  }

  /** After a bank write, the question is the saved bank version: same points, no pending edit. */
  private replaceWithSaved(key: string, item: TheoryItemBase): void {
    this.selected.update(list =>
      list.map((selection): QuizSelection =>
        selection.key === key
          ? {
              kind: 'bank',
              key: `bank-${item.itemVersionId}`,
              item,
              pointsInput: selection.pointsInput,
            }
          : selection,
      ),
    );
  }

  /**
   * HU51: the translated text of an archived course, a lost confirmation or a course the professor does not
   * teach, which the backend sends on `course_cohort_id` or `recalculation_confirmed`.
   * @param error the failed request
   * @returns the text to show, or null when the error is another one
   */
  private impactRejection(error: unknown): string | null {
    const fields = parseBackendError(this.i18n, error).fieldErrors;
    return fields['course_cohort_id'] ?? fields['recalculation_confirmed'] ?? null;
  }

  /**
   * HU51: how a recalculating question is named in the confirmation: its position and its statement.
   * @param selections the questions of the composition
   * @param key the edited question
   * @returns the label
   */
  private impactLabel(selections: readonly QuizSelection[], key: string): string {
    const position = selections.findIndex(selection => selection.key === key) + 1;
    const selection = selections[position - 1];
    const statement = selection?.request?.statement ?? '';
    return this.i18n.t('theoryBankUi.impact.question', {
      number: position,
      statement: statementText(statement).trim(),
    });
  }

  /** Records parsed backend field errors for failed drafts without opening the editor or setting `submitError`. */
  private applyDraftFieldErrors(failures: readonly DraftSaveError[]): void {
    const errorMap: Record<string, FieldErrors> = {};
    for (const { draftKey, error } of failures) {
      errorMap[draftKey] = parseBackendError(this.i18n, error).fieldErrors;
    }
    this.draftErrors.set(errorMap);
  }

  /** Questions the bank refused: marks all failed entries and opens the editor on the first one. */
  private showDraftErrors(failures: readonly DraftSaveError[]): void {
    if (failures.length === 0) {
      this.reportStopped('validation');
      return;
    }
    const selections = this.selected();
    const errorMap: Record<string, FieldErrors> = {};
    const failedPositions: number[] = [];
    let firstParsed: ReturnType<typeof parseBackendError> | null = null;
    let firstPosition = 0;

    for (const { draftKey, error } of failures) {
      const parsed = parseBackendError(this.i18n, error);
      errorMap[draftKey] = parsed.fieldErrors;
      const position = selections.findIndex(selection => selection.key === draftKey) + 1;
      if (position > 0) failedPositions.push(position);
      if (firstParsed === null) {
        firstParsed = parsed;
        firstPosition = position;
      }
    }
    this.draftErrors.set(errorMap);

    if (failures.length === 1 && firstParsed) {
      // The form cannot present every server field. Summarize all distinct reasons as well as
      // marking the known inputs, including when a top-level code accompanies field problems.
      const reasons = [
        ...new Set(
          [firstParsed.generalError, ...Object.values(firstParsed.fieldErrors)].filter(Boolean),
        ),
      ];
      this.submitError.set(
        this.i18n.t('myQuiz.inline.saveError', {
          position: firstPosition,
          reason: (reasons.join('; ') || null) ?? this.i18n.t('myQuiz.inline.reviewFields'),
        }),
      );
    } else {
      const positions = [...failedPositions].sort((a, b) => a - b).join(', ');
      this.submitError.set(
        this.i18n.t('myQuiz.inline.saveErrorsSummary', {
          count: failures.length,
          positions,
        }),
      );
    }
    this.editQuestion(failures[0].draftKey);
    // Last: an embedding page reads `submitError` as soon as it hears the stop.
    this.reportStopped('validation');
  }
}

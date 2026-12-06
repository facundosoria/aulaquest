import { Location, NgTemplateOutlet } from '@angular/common';
import { HttpContext } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  ViewEncapsulation,
  afterNextRender,
  booleanAttribute,
  computed,
  effect,
  inject,
  input,
  type OnInit,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, type UrlTree } from '@angular/router';
import {
  defaultIfEmpty,
  filter,
  forkJoin,
  map,
  of,
  switchMap,
  take,
  takeWhile,
  throwError,
  timer,
  type Observable,
} from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericCheckbox,
  GenericCoinCounter,
  GenericConfirmModal,
  GenericDataList,
  type GenericDataItem,
  GenericDateTimeField,
  GenericDisclosure,
  GenericEmptyState,
  type GenericIconName,
  type GenericIconPickerOption,
  GenericModal,
  GenericSectionCard,
  GenericSegmented,
  GenericTooltip,
  type GenericSegmentedOption,
  GenericSelect,
  type GenericSelectOption,
  GenericRadioGroup,
  type GenericRadioOption,
  GenericSpinner,
  GenericStatusIcon,
  type GenericStatusTone,
  type GenericStep,
  GenericSwitch,
  GenericBadge,
  GenericButtonStyle,
  GenericDataValue,
  GenericItemIcon,
  GenericStat,
  type ItemKind,
} from '@2026-p4-fe/ui';

import { FormSkeletonComponent } from '../../../../core/ui/form-skeleton/form-skeleton.component';
import { FormStepsSkeletonComponent } from '../../../../core/ui/form-skeleton/form-steps-skeleton.component';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../core/format';
import { HttpGenericService } from '../../../../core/http';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { I18nPort, type I18nParams, TPipe } from '../../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ToastService } from '../../../../core/services/toast.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';
import type { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import {
  CREATE_SETTINGS,
  createChallengeDraftForm,
} from '../../../challenges/data-access/challenge-draft-form';
import {
  challengeGitAuthoringErrorKey,
  challengeMutationErrorKey,
  challengePublicationErrorKey,
  isGradingPlanModeConflict,
} from '../../../challenges/data-access/challenge-page-errors';
import { PublicationBaselineUnusableError } from '../../../challenges/data-access/publication-baseline-wait';
import { PublicationFreezeRejectedError } from '../../../challenges/data-access/publication-freeze-rejected.error';
import {
  challengeRefusal,
  refusalMessageKeys,
  refusedValues,
} from '../../../challenges/data-access/challenge-refusal';
import { ChallengesService } from '../../../challenges/data-access/challenges.service';
import { TeachingOptionsService } from '../../../challenges/data-access/teaching-options.service';
import type { TeachingDestination } from '../../../challenges/data-access/teaching-options.models';
import { ChallengeAuthoringService } from '../../../challenges/practical-challenges/data-access/challenge-authoring.service';
import {
  isPracticalContentSaved,
  isPracticalRevisionFrozen,
  markPracticalRevisionFrozen,
} from '../../../challenges/practical-challenges/data-access/practical-content-saved.store';
import { RevisionPublicationComponent } from '../../../challenges/practical-challenges/retest/ui/revision-publication/revision-publication.component';
import { GRADING_PLAN_ENABLED } from '../../../challenges/practical-challenges/data-access/grading-plan.flag';
import { GradingPlanService } from '../../../challenges/practical-challenges/data-access/grading-plan.service';
import { ChallengeType as PracticalChallengeType } from '../../../challenges/practical-challenges/data-access/practical-challenges.models';
import {
  TechnologyPickRow,
  technologyPickRows,
} from '../../../challenges/practical-challenges/data-access/technology-pick';
import { TechnologySelectionStore } from '../../../challenges/practical-challenges/data-access/technology-selection.store';
import {
  WriteHttpError,
  compositionFailureKey,
  languageFailureKey,
} from '../../../challenges/practical-challenges/data-access/write-http-error';
import { AuthoringParametersService } from '../../../challenges/data-access/authoring-parameters.service';
import type {
  Challenge,
  ChallengeDifficulty,
  ChallengeType,
  ChallengeVersion,
  CreateChallengeRequest,
} from '../../../challenges/types/challenge-response';
import {
  CHALLENGE_ITEM_EFFECTS,
  DEFAULT_TUTOR_MODE,
  isAiTutorMode,
  type AiTutorMode,
  type ChallengeSettings,
} from '../../../challenges/types/challenge-settings';
import {
  EXECUTION_FUNCTION_QUESTION,
  disabledReasonOf,
  type ExecutionFunction,
  type TechnologyKind,
  type WebStackOption,
} from '../../../challenges/practical-challenges/data-access/technology-selection.models';
import {
  stackCarriedDatabase,
  type StackDatabase,
  type TechnologyBlockCode,
} from '../../../challenges/practical-challenges/data-access/selection-compatibility';
import { LanguageCatalogNoticeComponent } from '../../../challenges/practical-challenges/ui/language-catalog-notice/language-catalog-notice.component';
import { TechnologyIconComponent } from '../../../challenges/practical-challenges/ui/technology-icon/technology-icon.component';
import { WebStackCatalogNoticeComponent } from '../../../challenges/practical-challenges/ui/web-stack-catalog-notice/web-stack-catalog-notice.component';
import { WebStackSelectorComponent } from '../../../challenges/practical-challenges/ui/web-stack-selector/web-stack-selector.component';
import { WebStackChipsComponent } from '../../../challenges/practical-challenges/ui/web-stack-chips/web-stack-chips.component';
import {
  stackCompatibilityReasonOf,
  stackFullNameOf,
  stackUnavailableReasonOf,
} from '../../../challenges/practical-challenges/ui/web-stack-shared/web-stack-shared';
import { FieldHelpComponent } from '../../../challenges/ui/field-help/field-help.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { elementFitHeight } from '../../../../core/ui/window-fit/window-fit';
import { generateUuidV4 } from '../../../../core/utils/secure-random-uuid';
import { ChallengeRulesCardComponent } from '../../../challenges/ui/challenge-rules-card/challenge-rules-card.component';
import { ComposeQuizPageComponent } from '../../../challenges/theoretical-challenges/pages/compose-quiz-page/compose-quiz-page.component';
import { ChallengeAudiencePickerComponent } from '../../../challenges/theoretical-challenges/ui/challenge-audience-picker/challenge-audience-picker.component';
import { ChallengeAudienceService } from '../../../challenges/theoretical-challenges/data-access/challenge-audience.service';
import {
  ChallengeAudienceSelection,
  EVERYONE_AUDIENCE,
  audienceToSelection,
  hasPicks,
  isRestricted,
  sameAudience,
} from '../../../challenges/theoretical-challenges/data-access/challenge-audience.models';
import {
  type QuizSaveFailureReason,
  theoryItemTypeLabel,
} from '../../../challenges/theoretical-challenges/data-access/theory-bank.models';
import {
  CREATED_CHALLENGE_STATE_KEY,
  type ChallengeAuthoringContext,
  handsBackSavedContent,
  nodeHandBackState,
} from '../../../challenges/utils/challenge-authoring-context.util';
import { challengeAuthoringDestination } from '../../../challenges/utils/challenge-authoring-destination.util';
import { descriptionToPlain, htmlToPlain } from '../../../challenges/utils/challenge-html.util';
import type { AiQuizContext } from '../../../challenges/theoretical-challenges/data-access/ai-quiz.rules';
import { baseXpFor } from '../../../challenges/utils/challenge-authoring.util';
import { courseAiPermission } from '../../../challenges/utils/course-ai-permission';
import type { CourseCohortDetail } from '../../../courses/data-access/cohort-detail.models';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CoursesService } from '../../../courses/data-access/courses.service';
import {
  CatalogManageService,
  mapOffer,
} from '../../../marketplace/data-access/catalog-manage.service';
import type {
  BaseTemplate,
  CourseCatalogManageOffer,
} from '../../../marketplace/data-access/catalog-manage.models';
import { toNodeDifficulty } from '../../data-access/challenge-pool/challenge-pool-mapper';
import { ChallengePoolStore } from '../../data-access/challenge-pool/challenge-pool.store';
import { ChallengeCopyService } from '../../data-access/challenge-copy/challenge-copy.service';
import type { ChallengeCopyOperation } from '../../data-access/challenge-copy/challenge-copy.models';
import { CourseParametersStore } from '../../data-access/course-parameters/course-parameters.store';
import type {
  ChallengePoolChoices,
  ChallengePoolItem,
} from '../../data-access/challenge-pool/challenge-pool.models';
import {
  ICON_KEYS,
  AI_ROLES,
  ITEM_EFFECTS,
  type AgentLevel,
  type AiMode,
  type AiRole,
  type RuleNode,
  isEditableActivity,
  withSubsections,
  FALLBACK_XP_BY_DIFFICULTY,
  type Activity,
  type IconKey,
  type ItemEffect,
  type LivesPolicy,
  type NewActivity,
  type PrerequisiteMode,
} from '../../data-access/roadmap/roadmap.models';
import { nodeAiForTutorMode, tutorModeForNodeAi } from '../../data-access/roadmap/node-ai-tutor';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { RecoveryService } from '../../data-access/recovery/recovery.service';
import { RecoveryStore } from '../../data-access/recovery/recovery.store';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import type { CourseContent } from '../../../courses/data-access/course-content.models';
import { NodeDraftStorage } from '../../data-access/node-draft/node-draft.storage';
import { PrerequisiteFinderComponent } from '../../ui/prerequisite-finder/prerequisite-finder.component';
import { nodeAiOverrideState, type NodeAiEligibility } from '../../domain/node-ai-eligibility';
import {
  onlySelectedPrerequisites,
  prerequisiteOptionsForNewNode,
  prerequisiteOptionsOf,
} from '../../domain/prerequisite-options';
import {
  addDraftLeaf,
  removeDraftLeaf,
  draftFromRule,
  draftToRule,
  draftLeafIds,
  groupMarkedOperands,
  lastGroupId,
  dissolveDraftGroup,
  setDraftOp,
  type RequirementDraft,
  type RequirementRef,
} from '../../domain/requirement-picker';
import {
  RequirementsRulePanelComponent,
  requirementOperandRows,
  ruleOperandRowId,
} from '../../ui/requirements-rule-panel/requirements-rule-panel.component';
import { savedNodeRuleOf } from '../../domain/graph-editor-projection';
import { isRuleGroup, ruleGroup, ruleLeaf, ruleLeavesTyped } from '../../domain/rule-tree';
import { NODE_DESCRIPTION_MAX_LENGTH, NODE_NAME_MAX_LENGTH } from '../../domain/node-limits';
import {
  AllowedItemsPickerComponent,
  KIND_OF_TYPE,
  TYPE_OF_EFFECT,
} from '../../ui/allowed-items-picker/allowed-items-picker.component';
import {
  editedNodeFromEditor,
  dateTimeFieldValue,
  localDateTimeToIso,
  windowClosesBeforeItOpens,
} from '../../ui/entity-editor-dialog/editor-mappers';
import type { EditorResult } from '../../ui/entity-editor-dialog/entity-editor-dialog.component';
import {
  ChallengeBasicsCardComponent,
  type ChallengeBasicsType,
} from '../../ui/challenge-basics-card/challenge-basics-card.component';
import { ChallengeRulesStepComponent } from '../../ui/challenge-rules-step/challenge-rules-step.component';
import { ChallengeIconDrawerComponent } from '../../ui/challenge-icon-drawer/challenge-icon-drawer.component';
import { ExistingChallengeDrawerComponent } from '../../ui/existing-challenge-drawer/existing-challenge-drawer.component';
import { Icon3dComponent } from '../../ui/icon-3d/icon-3d.component';
import { ICON_KEY_LABEL } from '../../ui/labels';
import { StickyActionsDirective } from '../../../../core/ui/sticky-actions/sticky-actions.directive';
import {
  countQuestionTypes,
  formatReviewPoints,
  questionTypeTone,
  reviewContentStatus,
  reviewInheritedRuleRows,
  reviewRuleRows,
  reviewTimeLimit,
} from './challenge-review-summary';

/**
 * Steps of the page, in order: the challenge, its rules, its place in the course, its content and
 * a review. An existing challenge skips its content; its rules step keeps the node overrides.
 */
export type ChallengeNodeStep = 'challenge' | 'rules' | 'course' | 'content' | 'review';

/** A modality the agentic tutor warning is about: bug fixing or refactoring. */
export type AgenticTutorModality =
  `${PracticalChallengeType.BugFixing | PracticalChallengeType.Refactoring}`;

/** The practical modalities whose exercise the agentic tutor solves when a student asks it to. */
const AGENTIC_TUTOR_MODALITIES: readonly AgenticTutorModality[] = [
  PracticalChallengeType.BugFixing,
  PracticalChallengeType.Refactoring,
];

/** The texts of the agentic tutor warning that depend on the modality. */
const AGENTIC_TUTOR_TEXTS: Readonly<Record<AgenticTutorModality, string>> = {
  BUG_FIXING: 'bugFixing',
  REFACTORING: 'refactoring',
};
const STEPS: readonly ChallengeNodeStep[] = ['challenge', 'rules', 'course', 'content', 'review'];
/** The guided recovery only asks for the type, the generated content and the final review. */
const RECOVERY_STEPS: readonly ChallengeNodeStep[] = ['challenge', 'content', 'review'];
/** Steps a challenge the teacher already has does not go through: it is linked, never authored here. */
const EXISTING_SKIPS: readonly ChallengeNodeStep[] = ['content'];

/**
 * How often the page asks for a copy operation that is still `PENDING`, and how many times before
 * it stops and offers a retry: a copy that takes longer than this keeps running in the Motor.
 */
const COPY_POLL_MS = 1_000;
const COPY_POLL_LIMIT = 120;

/**
 * Where the content stands, for the review: a quiz written and valid, started but with something to
 * fix, or left empty; a practical challenge generated and saved in its editor, generated but never
 * saved there, or not generated yet.
 */
type ContentState = 'configured' | 'invalid' | 'empty' | 'generated' | 'unsaved' | 'notGenerated';

/**
 * The practical challenge of «Contenido»: not generated yet, its repository being checked after
 * the editor handed it back, ready, still being created, or failed.
 */
type PracticalGeneration = 'idle' | 'checking' | 'ready' | 'provisioning' | 'failed';

/**
 * Everything the page holds, kept in the browser session while the teacher generates the practical
 * challenge in its editor, so «Contenido» opens again as it was left when the editor hands it back.
 */
interface PageDraft {
  readonly title: string;
  readonly description: string;
  readonly type: ChallengeType;
  readonly difficulty: ChallengeDifficulty;
  readonly retries: string;
  readonly approvalThreshold: string;
  readonly settings: ChallengeSettings;
  readonly practicalType: string;
  readonly aiEvaluator: boolean;
  /** The IDE tutorial mark the draft challenge was created with, so a reload keeps Motor and Practical in step. */
  readonly ideTutorial?: boolean;
  readonly technologies: readonly string[];
  readonly executionFunction: ExecutionFunction | null;
  /** Web stack chosen for the backend, so «Contenido» comes back as the teacher left it. */
  readonly stackId?: string | null;
  readonly iconKey: IconKey;
  readonly hasWindow: boolean;
  readonly availableFrom: string;
  readonly availableUntil: string;
  readonly isMandatory: boolean;
  readonly publishVisible: boolean;
  readonly livesMode: LivesMode;
  readonly prerequisiteIds: readonly string[];
  readonly prerequisiteMode: PrerequisiteMode;
  /** Absent in a draft kept before the exam mode existed. */
  readonly examMode?: boolean;
  readonly lastItemEffects: readonly string[];
  readonly reached: number;
  readonly progress: Progress;
  /**
   * When the page first opened: the opening is validated against it, so one accepted before
   * leaving for the practical editor is still valid on return.
   */
  readonly openedAt?: string;
  /** Active wizard step at the moment the draft was saved. */
  readonly step?: ChallengeNodeStep;
  /** Whether the teacher opted into prerequisites even before ticking a node or unit. */
  readonly prerequisitesWanted?: boolean;
  /** Challenge source selected in step 1 (absent in drafts created before reload recovery). */
  readonly source?: ChallengeSource;
  /** Existing challenge id when `source === 'existing'`. */
  readonly existingId?: string;
}

/** New-challenge draft values preserved while the teacher inspects an existing challenge. */
interface NewDraftSnapshot {
  readonly title: string;
  readonly description: string;
  readonly type: ChallengeType;
  readonly difficulty: ChallengeDifficulty;
  readonly retries: string;
  readonly approvalThreshold: string;
  readonly settings: ChallengeSettings;
}

/** Query value the editor hands back with, so the page reopens «Contenido» from its draft. */
const RESUME_CONTENT = 'content';
/** Deduplication key for the restored-draft toast so reloads/re-inits never stack duplicates. */
const RESTORED_DRAFT_TOAST_KEY = 'challenge-node-create-draft-restored';
/** Auto-dismiss delay in ms for the restored-draft notice toast. */
const RESTORED_DRAFT_TOAST_DURATION_MS = 10_000;
/** Deduplication key for the rules-reset undo toast so repeated resets refresh in place. */
const RULES_RESET_TOAST_KEY = 'challenge-rules-reset';
/** Debounce delay in ms for auto-saving wizard draft changes to sessionStorage. */
const DRAFT_AUTOSAVE_DEBOUNCE_MS = 250;

/** Order of the technologies in «Contenido»: what runs on the server first, then the browser. */
const TECHNOLOGY_KIND_ORDER: readonly TechnologyKind[] = [
  'backend',
  'frontend',
  'dual',
  'persistence',
  'neutral',
];

/** One technology as «Contenido» lists it: the pick, what it runs as and what it is for. */
interface TechnologyRow {
  readonly value: string;
  /** Catalog id a click toggles: next to Java, the SQL row toggles the H2 persistence. */
  readonly toggleId: string;
  /** Catalog id whose icon the row shows. */
  readonly iconId: string;
  readonly label: string;
  readonly kind: TechnologyKind;
  /** Backend, frontend…; JavaScript shows its backend or frontend choice instead. */
  readonly kindLabel: string;
  /**
   * A language of a single-language challenge: it is solved in the browser and never run, so it
   * says so instead of what it would run as, and never offers the backend or frontend choice.
   */
  readonly inline: boolean;
  /** What the row is for, in a line; empty when there is no text for it. */
  readonly description: string;
  /** Why the row cannot be picked right now; empty when it can. */
  readonly reason: string;
  readonly picked: boolean;
  readonly disabled: boolean;
  /** The option alone, as the kit radio group takes it (a mutable list). */
  readonly radio: GenericRadioOption[];
}

/** One technology of the summary beside the generation: its catalog id, icon and role. */
interface TechnologySummaryRow {
  readonly id: string;
  readonly iconId: string;
  readonly name: string;
  readonly role: string;
}

/** Where the challenge comes from: written here, or one the teacher already has. */
type ChallengeSource = 'new' | 'existing' | 'replacement';

/** Node names the roadmap accepts (`GraphValidation`). */
const NODE_NAME_MIN_LENGTH = 2;
/** Retries a course challenge offers at most; the engine's PAR-13 can lower it. */
const MAX_RETRY_CHOICE = 3;
/** Most time per attempt a challenge allows: 7 days, the engine maximum (`SettingsValidation`). */
const TIME_LIMIT_MAX = 7 * 24 * 60;
/**
 * What a failed attempt does to the student's lives. «None» saves the LLM policy (the historic name
 * of the profile that takes no life) and «recovery» saves RECOVERY. How many lives a node takes or
 * gives back has no field in the roadmap yet, so the page does not offer the amount (see
 * docs/roadmap/e02-challenge-source.md).
 */
type LivesMode = 'NONE' | 'STANDARD' | 'RECOVERY';

type ResettableRuleSettings = Pick<
  ChallengeSettings,
  | 'scoreRounding'
  | 'gradingMode'
  | 'itemsAllowed'
  | 'allowedItemEffects'
  | 'maxItemsPerAttempt'
  | 'timeLimitMinutes'
  | 'onTimeLimit'
  | 'cooldownMinutes'
  | 'retryPenaltyPercent'
  | 'countedAttempt'
  | 'llmAllowed'
  | 'tutorMode'
>;

/** Rules state captured before resetting to defaults so the undo toast can restore it. */
interface RulesSnapshot {
  readonly difficulty: ChallengeDifficulty;
  readonly approvalThreshold: string;
  readonly retries: string;
  readonly aiEvaluator: boolean;
  readonly livesMode: LivesMode;
  readonly lastItemEffects: readonly string[];
  readonly settings: ResettableRuleSettings;
}

/** A large figure of the review: a value with its label. */
interface ReviewStat {
  readonly label: string;
  readonly value: string | number;
  readonly of?: string;
  /**
   * A line icon of the kit: what passing, a retry and XP look like. It keeps the kit's colour: the
   * stat's `tone` paints the value, and a red «0» retries would read as an error.
   */
  readonly icon: GenericIconName;
}

/** A kind of store item the challenge allows, drawn with its sprite. */
interface ReviewItem {
  readonly kind: ItemKind;
  readonly label: string;
}

/** What is already saved, so a retry continues from the step that failed instead of repeating it. */
/**
 * What the page keeps of the challenge it saved or opened: a challenge created here, or the
 * proposal of a recovery review, read from its catalog entry and its latest version.
 */
type SavedChallenge = Pick<
  Challenge,
  'id' | 'type' | 'status' | 'title' | 'description' | 'difficulty'
>;

interface Progress {
  readonly challenge: SavedChallenge | null;
  readonly practicalReady: boolean;
  readonly nodeId: string | null;
  /** Last confirmed `available` state of the created node, so retries can reconcile changes. */
  readonly nodeAvailable?: boolean;
  /**
   * The content of the «Contenido» step is saved for the challenge: the quiz, or the practical
   * editor handing the challenge back with its content saved.
   */
  readonly contentSaved: boolean;
  /** The challenge created here is already published: a retry never publishes it twice. */
  readonly published: boolean;
}

/** What a challenge added to a course starts with: one attempt, retries are a choice. */
const NEW_CHALLENGE_DEFAULTS = {
  difficulty: 'MEDIUM',
  approvalThreshold: '60',
  retries: '0',
} as const satisfies {
  difficulty: ChallengeDifficulty;
  approvalThreshold: string;
  retries: string;
};

/** Maps pool difficulty aliases (both Motor enums and PAR-01 keys) to `ChallengeDifficulty`. */
const CHALLENGE_DIFFICULTY_BY_ALIAS: Readonly<Record<string, ChallengeDifficulty>> = {
  BASIC: 'BASIC',
  MEDIUM: 'MEDIUM',
  ADVANCED: 'ADVANCED',
  easy: 'BASIC',
  medium: 'MEDIUM',
  hard: 'ADVANCED',
};

let nextChosenIconLabelId = 0;

const NOTHING_SAVED: Progress = {
  challenge: null,
  practicalReady: false,
  nodeId: null,
  contentSaved: false,
  published: false,
};

/**
 * «Añadir a la sección → Desafío»: one page where the teacher sets everything once, the challenge
 * the Motor keeps (definition and rules) and the node the roadmap keeps (dates, lives,
 * prerequisites), and only then writes its content. Saving creates the challenge as a draft and
 * its node already linked and born not startable, in that same create, and opens the content
 * editor; the way back is the course.
 * Nothing the Motor owns is asked again for the node: the node inherits it.
 */
@Component({
  selector: 'app-challenge-node-create-page',
  standalone: true,
  imports: [
    FormSkeletonComponent,
    FormStepsSkeletonComponent,
    StickyActionsDirective,
    AllowedItemsPickerComponent,
    ErrorStateComponent,
    ChallengeBasicsCardComponent,

    ChallengeIconDrawerComponent,
    ChallengeRulesCardComponent,
    ChallengeRulesStepComponent,
    ComposeQuizPageComponent,
    ChallengeAudiencePickerComponent,
    ExistingChallengeDrawerComponent,
    RevisionPublicationComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericCheckbox,
    GenericCoinCounter,
    GenericConfirmModal,
    GenericDataList,
    GenericDateTimeField,
    GenericDisclosure,
    GenericEmptyState,

    GenericModal,
    OverlayFocusDirective,
    GenericSectionCard,
    GenericSegmented,
    GenericSelect,
    GenericSpinner,
    GenericStatusIcon,
    GenericSwitch,
    GenericTooltip,
    GenericBadge,
    GenericButtonStyle,
    GenericDataValue,
    GenericItemIcon,
    GenericStat,
    FieldHelpComponent,
    GenericRadioGroup,
    HelpHintComponent,
    Icon3dComponent,
    LanguageCatalogNoticeComponent,
    PageComponent,
    PrerequisiteFinderComponent,
    RequirementsRulePanelComponent,
    NgTemplateOutlet,
    TPipe,
    TechnologyIconComponent,
    WebStackCatalogNoticeComponent,
    WebStackChipsComponent,
    WebStackSelectorComponent,
  ],
  // The shared form and «Contenido» read the technologies picked for a practical challenge.
  providers: [TechnologySelectionStore],
  templateUrl: './challenge-node-create-page.component.html',
  // The challenge cards are styled by the challenge editor's sheets (unencapsulated, under
  // `.create-page`): the same look on both screens without a copy. This page's own sheet goes last.
  // Order matters: the node wizard sheets are consecutive source slices and must stay in sequence.
  styleUrls: [
    '../../../challenges/pages/challenge-create-page/challenge-create-page.component.css',
    '../../../challenges/pages/challenge-create-page/challenge-create-page.layout.css',
    '../../../challenges/pages/challenge-create-page/challenge-create-page.cards.css',
    '../../../challenges/pages/challenge-create-page/challenge-create-page.overrides.css',
    './challenge-node-create-page.component.css',
    './challenge-node-create-page.component.practical.css',
    './challenge-node-create-page.component.review.css',
    './challenge-node-create-page.component.review-detail.css',
  ],
  encapsulation: ViewEncapsulation.None,
  // One task in the whole window: the course header and tabs step aside and the page fits the
  // window instead of the course's full-height layout.
  host: {
    '(window:beforeunload)': 'onBeforeUnload($event)',
    'data-hide-course-header': '',
    'data-hide-course-nav': '',
    'data-fit-viewport': '',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeNodeCreatePageComponent implements LeaveConfirmable, OnInit {
  private readonly router = inject(Router);
  private readonly location = inject(Location);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly regional = inject(RegionalFormatService);
  private readonly authoring = inject(AuthoringParametersService);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly challenges = inject(ChallengesService);
  private readonly practicalAuthoring = inject(ChallengeAuthoringService);
  private readonly facade = inject(CohortContextFacade);
  readonly permissions = inject(PermissionsService);
  readonly teaching = inject(TeachingOptionsService);
  readonly store = inject(RoadmapStore);
  private readonly recoveryService = inject(RecoveryService);
  private readonly recoveryStore = inject(RecoveryStore);
  private readonly contentService = inject(CourseContentService);
  private readonly nodeDrafts = inject(NodeDraftStorage);
  readonly pool = inject(ChallengePoolStore);
  private readonly roadmapParameters = inject(CourseParametersStore);
  private readonly copies = inject(ChallengeCopyService);

  /** Route `:cohortId`; empty when opened read-only without course context. */
  readonly cohortId = input<string>('');
  /** Route `:sectionId`: the Courses section; absent for a unit that exists only in its roadmap. */
  readonly sectionId = input<string>();
  readonly nodeId = input<string>();
  /** Route `:challengeId` when opened read-only via `/challenges/:challengeId/view`. */
  readonly challengeId = input<string>();
  /** Read-only detail mode: exact five-step wizard presentation with zero write permissions. */
  readonly readOnly = input(false, { transform: booleanAttribute });
  /** Explicit node AI flag carried by a read-only entry link when no roadmap node is loaded. */
  readonly readOnlyUsesAi = input<boolean | undefined>(undefined);
  /** Optional footer back label key for read-only detail (e.g. «Volver al curso» / «Volver al nodo»). */
  readonly backLabelKey = input<string>('');
  readonly recoveryOnly = input<string>();
  readonly recoveryRemaining = input<string>();
  /** Query `recoveryJobId`: the page reviews an automatic recovery instead of creating a node. */
  readonly recoveryJobId = input<string>();
  /** Resto de recuperaciones de una importación: `jobId:sectionId:MODALITY,...`. */
  readonly recoveryQueue = input<string>();
  /** Query `recoveryChallengeId`: the draft chosen in the drawer, reviewed instead of a new one. */
  readonly recoveryChallengeId = input<string>();
  /** Query `recoveryGenerate`: the guided recovery flow, which prefills the challenge from the unit. */
  readonly recoveryGenerate = input<string>();
  /** Query `recoveryType`: the modality the recovery batch chose for this unit. */
  readonly recoveryType = input<string>();
  readonly resumeNodeDraft = input<string>();
  readonly stepStart = input<string>();
  /** Query `nodeUnitId`: the roadmap unit the node goes into. */
  readonly nodeUnitId = input<string>();
  readonly roadmapId = input<string>();
  readonly group = input<string>();
  readonly prerequisiteId = input<string>();
  readonly prerequisiteKind = input<'node' | 'section'>();
  readonly type = input<'PRACTICAL' | 'THEORETICAL'>();
  /** Query `returnUrl`: the course page the teacher came from. */
  readonly returnUrl = input<string>();
  /** Query `resume`: the practical editor handed the challenge back; «Contenido» opens from the draft. */
  readonly resume = input<string>();

  /** The challenge's definition and rules: the same values and validation as the challenge editor. */
  readonly form = createChallengeDraftForm();
  private readonly basicsCard = viewChild(ChallengeBasicsCardComponent);
  private readonly existingChangeButton = viewChild<GenericButton>('existingChangeButton');
  readonly chosenIconLabelId = `cn-chosen-icon-label-${++nextChosenIconLabelId}`;

  /** Challenge kind shown on the step-1 basics card (`''` until the teacher picks one). */
  readonly basicsType = computed<ChallengeBasicsType>(() => {
    const value = this.form.type() as ChallengeBasicsType;
    return value === 'THEORETICAL' || value === 'PRACTICAL' ? value : '';
  });

  /** Updates the challenge kind from the step-1 basics card. */
  setBasicsType(value: ChallengeBasicsType): void {
    if (this.isReadOnly()) return;
    this.form.type.set(value as ChallengeType);
  }

  /** Distinct read-only authorization flag; independent of professor authoring permissions. */
  readonly isReadOnly = computed(() => this.readOnly());

  // ---- Context.
  readonly unit = computed(() => {
    const nodeId = this.nodeId();
    const sections = withSubsections(this.store.sections());
    if (nodeId) {
      return sections.find(unit => unit.activities.some(node => node.id === nodeId));
    }
    const id = this.nodeUnitId();
    if (id) {
      const byUnit = this.store.sectionById(id);
      if (byUnit) return byUnit;
    }
    if (this.isReadOnly() && this.challengeId()) {
      const targetChallengeId = this.challengeId();
      return sections.find(unit =>
        unit.activities.some(node => node.challengeId === targetChallengeId),
      );
    }
    return undefined;
  });
  /** Contents of the Courses section behind the section card, read only for the guided recovery flow. */
  private readonly sectionContents = this.contentService.listContentsBySection(
    () => this.cohortId(),
    () => {
      if (!this.cohortId() || this.isReadOnly()) return [];
      const sectionId = this.unit()?.courseSectionId;
      return sectionId ? [sectionId] : [];
    },
  );
  readonly recoveryContents = computed<readonly CourseContent[]>(() => {
    const sectionId = this.unit()?.courseSectionId;
    if (!sectionId || this.sectionContents.error()) return [];
    return this.sectionContents.value()?.[sectionId] ?? [];
  });
  /** The section contents are read before the automatic preset picks the material to use. */
  readonly recoveryContentsReady = computed(() => {
    if (!this.unit()?.courseSectionId) return true;
    return !this.sectionContents.isLoading();
  });
  readonly recoveryIsGuided = computed(
    () => this.recoveryOnly() === '1' && this.recoveryGenerate() === '1',
  );
  /** Retries of the AI request while the teacher keeps the recovery review open. */
  readonly recoveryRetryDelays = computed<readonly number[]>(() =>
    this.recoveryJobId() ? [30_000, 120_000, 300_000] : [],
  );
  private recoveryGenerationReported = false;
  /**
   * How the review of a recovery job starts: waiting for the job, generating a new proposal, or
   * reviewing one that already exists (the job's pending proposal or the draft chosen in the
   * drawer). Nothing is generated while it waits, so opening a review never discards a proposal.
   */
  readonly recoveryStart = signal<'pending' | 'generate' | 'review'>('pending');
  /** Challenge the review opens instead of generating one. */
  readonly recoveryProposalId = signal<string | null>(null);
  /** The guided review generates its proposal: the AI opens and runs only then. */
  readonly recoveryGenerates = computed(
    () => this.recoveryIsGuided() && this.recoveryStart() === 'generate',
  );
  private readonly decideRecoveryStart = effect(() => {
    if (this.recoveryStart() !== 'pending') return;
    const jobId = this.recoveryJobId();
    const chosen = this.recoveryChallengeId();
    if (!jobId) {
      this.recoveryStart.set('generate');
      return;
    }
    if (chosen) {
      untracked(() => this.openRecoveryProposal(chosen));
      return;
    }
    if (!this.recoveryStore.jobsSettled()) return;
    const job = this.recoveryStore.jobs().find(candidate => candidate.id === jobId);
    untracked(() => {
      if (job?.status === 'READY_FOR_REVIEW' && job.currentChallengeId) {
        this.openRecoveryProposal(job.currentChallengeId);
        return;
      }
      this.recoveryStart.set('generate');
      this.recoveryStore.beginGeneration(jobId);
    });
  });
  /**
   * Contents of the section the automatic recovery may use: its ready files, videos and links.
   * Repositories stay out of the automatic generation; the manual generator still lists them.
   */
  private readonly recoveryMaterials = computed(() =>
    this.recoveryContents().filter(
      content => content.status === 'READY' && content.type !== 'GITHUB_REPO',
    ),
  );
  readonly recoverySuggestedDocumentIds = computed(() =>
    this.recoveryMaterials().map(content => content.id),
  );
  readonly recoverySuggestedDocumentNames = computed(() =>
    this.recoveryMaterials().flatMap(content => [
      content.title,
      ...(content.fileName ? [content.fileName] : []),
      // The generator names a video "Video <url>"; a link may keep its address as the name.
      ...(content.externalUrl ? [content.externalUrl] : []),
      ...(content.type === 'VIDEO_EXTERNAL' && content.externalUrl
        ? [`Video ${content.externalUrl}`]
        : []),
    ]),
  );
  private readonly recoverySectionName = computed(() => this.unit()?.name ?? '');
  private readonly recoveryTopics = computed(() =>
    this.recoveryMaterials()
      .map(content => content.title)
      .join(', '),
  );
  readonly recoveryGeneratedTitle = computed(() => {
    const section = this.recoverySectionName();
    if (!section) return '';
    return this.i18n
      .t('recoveryRequired.generatedTitle', { unit: section })
      .slice(0, NODE_NAME_MAX_LENGTH)
      .trim();
  });
  readonly recoveryGeneratedDescription = computed(() => {
    const section = this.recoverySectionName();
    if (!section) return '';
    const topics = this.recoveryTopics() || this.i18n.t('recoveryRequired.noTopics');
    return this.i18n
      .t('recoveryRequired.generatedDescription', { unit: section, topics })
      .slice(0, NODE_DESCRIPTION_MAX_LENGTH)
      .trim();
  });
  readonly recoveryPracticalInstruction = computed(() => {
    const section = this.recoverySectionName();
    if (!section) return '';
    const topics = this.recoveryTopics() || this.i18n.t('recoveryRequired.noTopics');
    return this.i18n
      .t('recoveryRequired.practicalInstruction', { unit: section, topics })
      .slice(0, 1_000)
      .trim();
  });
  private recoveryPrefilled = false;
  private readonly prefillGuidedRecovery = effect(() => {
    if (this.recoveryPrefilled || !this.recoveryIsGuided()) return;
    const unit = this.unit();
    if (!unit) return;
    this.recoveryPrefilled = true;
    untracked(() => {
      if (!this.form.title().trim()) this.form.title.set(this.recoveryGeneratedTitle());
      if (!this.form.description().trim())
        this.form.description.set(this.recoveryGeneratedDescription());
    });
  });

  /**
   * Types the recovery offers. The practical one is shown but disabled while its automatic flow
   * does not exist yet; the type still travels in the job so the control is ready when it returns.
   */
  readonly recoveryTypeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'THEORETICAL', label: this.i18n.t('recovery.modality.theoretical') },
      {
        value: 'PRACTICAL',
        label: this.i18n.t('recovery.modality.practical'),
        disabled: true,
      },
    ];
  });

  /**
   * Changes the recovery type from the first step. The practical type is disabled while its
   * automatic flow is hidden; an existing practical job can still move to the theoretical one.
   * @param value the type chosen
   */
  setRecoveryType(value: string): void {
    if (this.isReadOnly()) return;
    const type = value === 'PRACTICAL' ? 'PRACTICAL' : 'THEORETICAL';
    if (this.saving() || type === this.form.type() || type === 'PRACTICAL') return;
    if (!this.recoveryJobId()) {
      this.form.type.set(type);
      return;
    }
    // A ready proposal is saved before the modality changes; an empty one is just discarded.
    if (this.contentQuizValid()) {
      this.openRecoveryChange();
      return;
    }
    this.regenerateRecovery('OTHER', false);
  }

  readonly node = computed(() => {
    const explicitNodeId = this.nodeId();
    if (explicitNodeId) {
      return this.unit()?.activities.find(
        node =>
          node.id === explicitNodeId &&
          (!this.isReadOnly() || node.challengeId === this.challengeId()),
      );
    }
    if (this.isReadOnly() && this.challengeId()) {
      const targetChallengeId = this.challengeId();
      return this.unit()?.activities.find(node => node.challengeId === targetChallengeId);
    }
    return undefined;
  });
  /** True when editing a node or viewing a challenge that resolved to an actual roadmap node. */
  readonly hasNodeContext = computed(() => !!this.node());
  /** Effective node id (explicit `:nodeId`, or resolved from the course roadmap in read-only detail). */
  readonly effectiveNodeId = computed(() => this.nodeId() ?? this.node()?.id);
  /** Challenge id currently loaded for edit or read-only detail. */
  readonly resolvedChallengeId = computed(() =>
    this.isReadOnly() ? (this.challengeId() ?? '') : this.existingId(),
  );
  readonly archivedView = computed(
    () => this.isReadOnly() && this.editCatalog.value()?.status === 'ARCHIVED',
  );
  readonly readOnlyLoadFailed = computed(() => this.isReadOnly() && this.editChallengeFailed());
  readonly loading = computed(() => {
    if (this.isReadOnly()) {
      const waitingRoadmap =
        Boolean(this.cohortId()) &&
        this.store.roadmapStatus() !== 'ready' &&
        this.store.roadmapStatus() !== 'error';
      const id = this.resolvedChallengeId();
      const waitingChallenge =
        Boolean(id) &&
        !this.editChallengeFailed() &&
        !this.archivedView() &&
        (this.editChallengeLoading() || this.loadedChallengeId() !== id);
      return waitingRoadmap || waitingChallenge;
    }
    return this.store.roadmapStatus() !== 'ready' && this.store.roadmapStatus() !== 'error';
  });
  readonly nodeMissing = computed(
    () =>
      !this.isReadOnly() &&
      !!this.nodeId() &&
      !this.loading() &&
      (!this.node() || !isEditableActivity(this.node()!)),
  );
  readonly roadmapStatus = this.store.roadmapStatus;
  /** The wizard is on screen, so the strip of steps beside the title is too. */
  readonly showSteps = computed(
    () =>
      !this.loading() &&
      !this.archivedView() &&
      !this.readOnlyLoadFailed() &&
      !(!this.isReadOnly() && !this.canWrite()) &&
      !(!this.isReadOnly() && this.roadmapStatus() === 'error') &&
      !this.nodeMissing() &&
      !this.unitMissing(),
  );
  readonly unitMissing = computed(
    () =>
      !this.isReadOnly() &&
      !this.loading() &&
      this.roadmapStatus() === 'ready' &&
      !this.unit() &&
      !this.nodeId(),
  );
  /**
   * A GESTOR (or a read-only teacher) without an active teaching assignment in this cohort: the
   * page says it in the person's words instead of letting the Motor answer a 403. An unknown
   * membership (still loading, or an ADMIN outside the roster) never shows it.
   */
  readonly teachingAssignmentMissing = computed(() => {
    const membership = this.facade.membership();
    // A read-only teacher is assigned: their own callout explains the role, not a missing assignment.
    const readOnlyTeacher = membership?.role === 'PROFESSOR_READ_ONLY';
    return (
      !this.facade.isLoading() &&
      this.permissions.can('authorChallenges') &&
      !!this.facade.cohort() &&
      membership !== null &&
      !membership.canWrite &&
      !readOnlyTeacher
    );
  });
  readonly canWrite = computed(
    () =>
      !this.teachingAssignmentMissing() &&
      !this.isReadOnly() &&
      (this.facade.canWrite() ||
        (this.permissions.can('editRoadmap') &&
          !!this.facade.cohort() &&
          !this.facade.isLoading() &&
          !this.facade.error() &&
          !this.facade.isArchived())),
  );
  readonly exitUrl = computed(
    () =>
      safeReturnUrl(this.returnUrl() ?? null) ??
      (this.cohortId() ? `/courses/${this.cohortId()}/general` : '/courses'),
  );
  /**
   * The way back as an address with its query (`?roadmap=`) and its fragment, so it lands on the same
   * unit and the course opens on the section the teacher was working in.
   */
  /**
   * The page says which challenge it is about: the name the teacher gave it (or the one picked from
   * the pool) once there is one, the generic heading before that.
   */
  readonly pageTitle = computed(() => {
    this.i18n.lang();
    if (this.isReadOnly()) return this.i18n.t('challengeForm.viewTitle');
    if (this.nodeId()) return this.i18n.t('challengeNodeCreate.editTitle');
    return this.nodeName() || this.i18n.t('challengeNodeCreate.title');
  });
  readonly backLink = computed(() => {
    const tree = this.router.parseUrl(this.exitUrl());
    if (this.nodeId() && !this.isReadOnly()) {
      tree.queryParams = { ...tree.queryParams, select: this.nodeId() };
    }
    return tree;
  });

  // ---- Steps.
  readonly step = signal<ChallengeNodeStep>('challenge');
  /** The steps this flow shows: the guided recovery hides the Motor rules and the node course. */
  private readonly wizardSteps = computed<readonly ChallengeNodeStep[]>(() =>
    this.recoveryIsGuided() ? RECOVERY_STEPS : STEPS,
  );
  readonly stepIndex = computed(() => this.wizardSteps().indexOf(this.step()));
  /** Steps reached so far: a later one opens only once the ones before it are valid. */
  private readonly reached = signal(0);
  readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return this.wizardSteps().map((id, index) => ({
      id,
      label: this.stepLabel(id),
      locked:
        !this.isReadOnly() && (this.skipped(id) || (!this.nodeId() && index > this.reached())),
    }));
  });
  /** The step the page asks for a value it still lacks; null when every step is valid. */
  private readonly firstInvalidStep = computed<ChallengeNodeStep | null>(() => {
    for (const step of this.wizardSteps()) {
      if (step === 'review' || this.skipped(step)) continue;
      // An existing challenge keeps the rules it already has; the page never edits them.
      if (step === 'rules' && !this.ownsChallenge()) continue;
      if (!this.stepValid(step)) return step;
    }
    return null;
  });

  // ---- 1. The challenge.
  readonly source = signal<ChallengeSource>('new');
  readonly ruleScope = signal<'challenge' | 'node'>('node');
  /** The general rules were opened: their edits are saved even if the switch went back to the node. */
  private readonly generalEdited = signal(false);
  setRuleScope(value: string): void {
    if (
      value === 'node' ||
      (value === 'challenge' && (this.isReadOnly() || this.permissions.can('authorChallenges')))
    ) {
      this.ruleScope.set(value);
      if (value === 'challenge' && !this.isReadOnly()) this.generalEdited.set(true);
    }
  }
  readonly ruleScopeOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'node', label: this.i18n.t('challengeNodeCreate.scope.node') },
    {
      value: 'challenge',
      label: this.i18n.t('challengeNodeCreate.scope.challenge'),
      disabled: !this.isReadOnly() && !this.permissions.can('authorChallenges'),
    },
  ]);
  readonly nodeOverrideInherited = computed(
    () =>
      this.nodeRetries() === '' &&
      this.nodeTimeLimit() === '' &&
      this.nodeAi() === 'inherit' &&
      (this.nodeAiRoles() === undefined || this.nodeAiRolesReset()) &&
      (this.nodeEffectsInherited() || this.nodeEffectsReset()),
  );
  readonly sourceOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const locked = this.identityLocked();
    const choices: readonly ChallengeSource[] = this.nodeId()
      ? this.permissions.can('authorChallenges')
        ? ['new', 'existing', 'replacement']
        : ['new', 'existing']
      : this.permissions.can('authorChallenges')
        ? ['new', 'existing']
        : ['existing'];
    return choices.map(value => ({
      value,
      label: this.i18n.t(
        'challengeNodeCreate.source.' +
          (this.nodeId() && value === 'new' ? 'linked' : value === 'replacement' ? 'new' : value),
      ),
      // Once something is saved, the other source would describe a different challenge.
      disabled: locked && value !== this.source(),
    }));
  });
  readonly existingId = signal('');
  /**
   * A challenge the teacher already has: the page only links it (copying it into this course) and
   * configures the node. Its definition, its rules and its quiz belong to its own editor.
   */
  readonly linkOnly = computed(() => this.source() === 'existing');
  /** The published practical challenge whose new revision is being published after its edit; empty when none. */
  protected readonly publishingRevisionOf = signal('');
  private readonly needsLoadedChallenge = computed(
    () =>
      !!this.nodeId() ||
      this.source() === 'existing' ||
      (this.isReadOnly() && !!this.resolvedChallengeId()),
  );
  /**
   * The catalog, the versions and the opening are read only for a challenge authored here: a linked
   * one is read from its preview, so `/versiones` and `/opening` are never called for it.
   */
  private readonly loadsEditableChallenge = computed(
    () => this.needsLoadedChallenge() && !this.linkOnly(),
  );
  private readonly editCatalog = this.challenges.getChallengeResource(
    () => (this.loadsEditableChallenge() ? this.resolvedChallengeId() || undefined : undefined),
    new HttpContext().set(SKIP_ERROR_TOAST, true),
  );
  private readonly editVersions = this.challenges.getChallengeVersionsResource(
    () => (this.loadsEditableChallenge() ? this.resolvedChallengeId() || undefined : undefined),
    new HttpContext().set(SKIP_ERROR_TOAST, true),
  );
  /** Read-only data of a linked challenge: title, modality, level and rules, never its content. */
  private readonly existingPreview = this.challenges.getChallengePreviewResource(() =>
    this.linkOnly() && this.existingId() ? this.existingId() : undefined,
  );
  private readonly gradingPlanEnabled = inject(GRADING_PLAN_ENABLED);
  private readonly savedPlan = inject(GradingPlanService).state(() =>
    (this.nodeId() || this.isReadOnly()) &&
    !this.linkOnly() &&
    this.form.type() === 'PRACTICAL' &&
    this.gradingPlanEnabled
      ? this.resolvedChallengeId() || undefined
      : undefined,
  );
  private readonly evaluatorSeededFor = signal('');
  private evaluatorInitial = false;
  readonly evaluatorAvailable = computed(
    () =>
      this.form.evaluatorAvailable() &&
      ((!this.nodeId() && !this.isReadOnly()) ||
        !this.gradingPlanEnabled ||
        this.evaluatorSeededFor() === this.resolvedChallengeId()),
  );
  readonly evaluatorReason = computed(
    () =>
      this.form.evaluatorReason() ||
      ((this.nodeId() || this.isReadOnly()) &&
      this.gradingPlanEnabled &&
      this.evaluatorSeededFor() !== this.resolvedChallengeId()
        ? this.savedPlan.error()
          ? 'challengeCreate.rules.aiEvaluatorReason.planUnavailable'
          : 'challengeCreate.rules.aiEvaluatorReason.planLoading'
        : ''),
  );
  private readonly editOpening = this.challenges.getChallengeOpeningResource(() =>
    !this.isReadOnly() && this.loadsEditableChallenge()
      ? this.resolvedChallengeId() || undefined
      : undefined,
  );
  readonly editChallengeLoading = computed(() =>
    this.linkOnly()
      ? this.needsLoadedChallenge() && !!this.existingPreview.isLoading()
      : this.needsLoadedChallenge() &&
        (!!this.editCatalog.isLoading() ||
          !!this.editVersions.isLoading() ||
          (!this.isReadOnly() && !!this.editOpening.isLoading())),
  );
  readonly editChallengeFailed = computed(() =>
    this.linkOnly()
      ? this.needsLoadedChallenge() && !!this.existingPreview.error()
      : this.needsLoadedChallenge() &&
        (!!this.editCatalog.error() ||
          !!this.editVersions.error() ||
          (!this.isReadOnly() && !!this.editOpening.error())),
  );
  reloadReadOnly(): void {
    this.editCatalog.reload();
    this.editVersions.reload();
    if (!this.isReadOnly()) this.editOpening.reload();
    if (this.cohortId()) this.store.reload();
  }
  private readonly loadedChallengeId = signal('');
  private readonly loadedVersion = computed(() => {
    const catalog = this.editCatalog.value();
    const versions = this.editVersions.value() ?? [];
    return (
      versions.find(version => version.versionNumber === catalog?.currentVersion) ??
      [...versions].sort((left, right) => right.versionNumber - left.versionNumber)[0]
    );
  });
  private editSnapshot = '';
  private newDraftSnapshot: NewDraftSnapshot | null = null;
  private challengeSnapshot(): string {
    return JSON.stringify({
      title: this.form.title(),
      description: this.form.description(),
      difficulty: this.form.difficulty(),
      retries: this.form.retries(),
      approval: this.form.approvalThreshold(),
      settings: this.form.settings(),
    });
  }
  /** The wizard fills what the window leaves, so its bar sits at the same height on every step. */
  private readonly wizard = viewChild<ElementRef<HTMLElement>>('wizard');
  readonly wizardHeight = elementFitHeight(() => this.wizard());
  readonly poolItems = computed<ChallengePoolItem[]>(() => {
    const catalog = this.pool.catalog();
    return [...catalog.THEORETICAL.challenges, ...catalog.PRACTICAL.challenges];
  });
  readonly poolStatus = computed<ChallengePoolChoices['status']>(() => {
    const { THEORETICAL, PRACTICAL } = this.pool.catalog();
    if (THEORETICAL.status === 'loading' || PRACTICAL.status === 'loading') return 'loading';
    if (THEORETICAL.status === 'error' || PRACTICAL.status === 'error') return 'error';
    if (
      (THEORETICAL.status === 'empty' && PRACTICAL.status === 'empty') ||
      (THEORETICAL.challenges.length === 0 && PRACTICAL.challenges.length === 0)
    ) {
      return 'empty';
    }
    return 'ready';
  });
  readonly poolFilter = signal<'ALL' | 'THEORETICAL' | 'PRACTICAL'>('ALL');
  readonly nodeEditableFields = new Set<'retries' | 'timeLimit' | 'ai'>([
    'retries',
    'timeLimit',
    'ai',
  ]);
  readonly poolFilterOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'ALL', label: this.i18n.t('challengeNodeCreate.existing.filters.all') },
      { value: 'THEORETICAL', label: this.i18n.t('teacherCatalog.types.THEORETICAL') },
      { value: 'PRACTICAL', label: this.i18n.t('teacherCatalog.types.PRACTICAL') },
    ];
  });
  setPoolFilter(value: string): void {
    if (value === 'ALL' || value === 'THEORETICAL' || value === 'PRACTICAL') {
      this.poolFilter.set(value);
    }
  }
  readonly nodeRuleSettings = computed<ChallengeSettings>(() => {
    const base = this.form.settings();
    const usesAi = this.nodeAi() === 'inherit' ? base.llmAllowed : this.nodeAi() === 'on';
    return {
      ...base,
      timeLimitMinutes:
        this.nodeTimeLimit() === '' ? base.timeLimitMinutes : Number(this.nodeTimeLimit()),
      llmAllowed: this.nodeAi() === 'inherit' ? base.llmAllowed : usesAi,
      // The tutor type the pill shows: the node's own, or the challenge's while it inherits.
      tutorMode: this.nodeAiInherited() ? base.tutorMode : (this.nodeAiTutor() ?? base.tutorMode),
    };
  });
  readonly effectiveNodeRetries = computed(() =>
    this.nodeRetries() === '' ? this.form.retries() : this.nodeRetries(),
  );
  readonly effectiveNodeEvaluator = computed(() => {
    if (this.nodeAi() === 'off') return false;
    const roles = this.nodeAiRoles();
    return roles === undefined ? this.form.aiEvaluator() : roles.includes('CORRECTOR');
  });
  readonly poolLoading = computed(() => {
    const catalog = this.pool.catalog();
    const filter = this.poolFilter();
    return filter === 'ALL'
      ? catalog.THEORETICAL.status === 'loading' || catalog.PRACTICAL.status === 'loading'
      : catalog[filter].status === 'loading';
  });
  readonly poolFailed = computed(() => {
    const catalog = this.pool.catalog();
    const filter = this.poolFilter();
    return filter === 'ALL'
      ? catalog.THEORETICAL.status === 'error' || catalog.PRACTICAL.status === 'error'
      : catalog[filter].status === 'error';
  });
  readonly poolOptions = computed(() => {
    this.i18n.lang();
    return this.poolItems()
      .filter(item => this.poolFilter() === 'ALL' || item.type === this.poolFilter())
      .map(item => ({
        value: item.challengeId,
        label: item.title,
        description: this.i18n.t('teacherCatalog.types.' + item.type),
      }));
  });
  /**
   * The chosen existing challenge, only while that is the source: a pick left behind after going
   * back to «Nuevo» never links the node nor shows in the review.
   */
  readonly existing = computed(() =>
    this.source() === 'existing'
      ? this.poolItems().find(item => item.challengeId === this.existingId())
      : undefined,
  );

  // ---- 1b. The copy of a linked challenge into this course (F-06).
  /** Where the copy of the linked challenge stands; `idle` while nothing was asked yet. */
  readonly copyStatus = signal<'idle' | 'pending' | 'completed' | 'failed'>('idle');
  /** Challenge the copy became, once the Motor completed it. */
  private readonly copyDestinationId = signal<string | null>(null);
  /** Source the completed copy belongs to: another pick starts a new copy. */
  private readonly copiedFromId = signal<string | null>(null);
  /** A copy is in flight: the footer waits and the review says it. */
  readonly copyPending = computed(() => this.copyStatus() === 'pending');
  /** The linked challenge already exists in this course as the copy of this same page. */
  readonly copyApplied = computed(
    () => this.copyStatus() === 'completed' && this.copiedFromId() === this.existingId(),
  );
  /**
   * The challenge the node links: the copy once it exists, the node's own while it already has one,
   * and otherwise the challenge picked. The source of a copy is never linked: the copy is.
   */
  readonly linkedChallengeId = computed<string | undefined>(() => {
    if (this.copyApplied()) return this.copyDestinationId() ?? undefined;
    if (this.source() === 'replacement') return this.progress().challenge?.id;
    if (this.linkOnly()) return this.node()?.challengeId;
    return this.existingId() || undefined;
  });
  /**
   * Whether saving has to copy the picked challenge into this course first: a new node always, and
   * an edited node only when the challenge picked is not the one it already links.
   */
  private readonly needsCopy = computed(
    () =>
      this.linkOnly() &&
      !!this.existingId() &&
      !this.copyApplied() &&
      this.existingId() !== this.node()?.challengeId,
  );
  /** Saving copies the picked challenge first: what the notice beside it says. */
  readonly copyOnSave = computed(() => this.needsCopy());
  /** Idempotency-Key of each copy: a retry of the same copy reuses it, a new one gets a fresh key. */
  private readonly copyKeys = new Map<string, string>();

  readonly iconDrawerOpen = signal(false);
  readonly existingDrawerOpen = signal(false);
  readonly iconKey = signal<IconKey>(ICON_KEYS[0]);
  readonly iconOptions = computed<GenericIconPickerOption[]>(() => {
    this.i18n.lang();
    return ICON_KEYS.map(key => ({ value: key, label: this.i18n.t(ICON_KEY_LABEL[key]) }));
  });
  readonly iconLabel = computed(
    () =>
      this.iconOptions().find(option => option.value === this.iconKey())?.label ?? this.iconKey(),
  );
  readonly isDefaultIcon = computed(() => this.iconKey() === ICON_KEYS[0]);
  /** Name the node takes: the challenge title as plain text. */
  readonly nodeName = computed(() => {
    const existing = this.existing();
    // The roadmap keeps node names to 80 characters; a Motor title may have up to 100.
    if (this.source() === 'existing') {
      return existing?.title.trim().slice(0, NODE_NAME_MAX_LENGTH).trim() ?? '';
    }
    return htmlToPlain(this.form.title()).trim();
  });
  readonly nodeNameError = computed(() => {
    this.i18n.lang();
    const length = this.nodeName().length;
    if (!this.ownsChallenge() || length === 0) return '';
    if (length < NODE_NAME_MIN_LENGTH || length > NODE_NAME_MAX_LENGTH) {
      return this.i18n.t('entityEditor.titleLength', {
        min: NODE_NAME_MIN_LENGTH,
        max: NODE_NAME_MAX_LENGTH,
      });
    }
    return this.nodeNameTaken() ? this.i18n.t('challengeNodeCreate.errors.nodeNameTaken') : '';
  });
  /**
   * Another active node of the unit already has this name. The roadmap refuses it (case-insensitive,
   * per unit) only after the challenge exists, so it is checked before anything is created. Once
   * something is saved the name is the page's own and no longer a conflict; when editing, the
   * node's own name is never a conflict either.
   */
  private readonly nodeNameTaken = computed(() => {
    if (this.identityLocked()) return false;
    const name = this.nodeName().toLowerCase();
    const ownId = this.nodeId();
    // Editing: the node keeps its saved name, and the challenge it edits is never a clash of its own.
    // The reload may give the node another id, so both are compared, not only the id.
    if (ownId && name === (this.node()?.name ?? '').trim().toLowerCase()) return false;
    const editedChallengeId = this.existingId();
    return (this.unit()?.activities ?? []).some(
      node =>
        node.id !== ownId &&
        !(editedChallengeId && node.challengeId === editedChallengeId) &&
        node.name.trim().toLowerCase() === name,
    );
  });
  /** The challenge being written, as plain text: "Crear con IA" of the quiz starts from it. */
  readonly quizChallenge = computed((): AiQuizContext => ({
    title: this.nodeName(),
    description: descriptionToPlain(this.form.description()).trim(),
    // The recovery preset draws each question's difficulty; the challenge level must not force them.
    difficulty: this.recoveryIsGuided() ? null : this.form.difficulty(),
  }));
  /** «Teórico · Medio» under the node preview: what students will open. */
  readonly previewMeta = computed(() => {
    this.i18n.lang();
    const existing = this.existing();
    if (this.source() === 'existing' && !existing) return '';
    const type = existing?.type ?? this.form.type();
    if (!type) return '';
    const difficulty = existing?.difficulty ?? this.form.difficulty();
    return `${this.i18n.t('teacherCatalog.types.' + type)} · ${this.i18n.t(
      'teacherCatalog.difficulties.' + difficulty,
    )}`;
  });
  /**
   * When creating a node from an existing challenge, checks whether the target unit already has an
   * active node for the same challenge or with the same normalized name.
   */
  private readonly existingConflictInUnit = computed(() => {
    if (this.source() !== 'existing' || !!this.nodeId() || this.identityLocked()) return false;
    const challengeId = this.existingId();
    const name = this.nodeName().trim().toLowerCase();
    if (!challengeId && !name) return false;
    return (this.unit()?.activities ?? []).some(
      node =>
        (!!challengeId && node.challengeId === challengeId) ||
        (!!name && node.name.trim().toLowerCase() === name),
    );
  });
  /** The title error the definition card shows: the engine's rule first, then the node's length. */
  readonly titleError = computed(() => this.form.titleError() || this.nodeNameError());
  readonly existingError = computed(() => {
    this.i18n.lang();
    if (this.source() !== 'existing') return '';
    if (this.existingConflictInUnit()) {
      return this.i18n.t('challengeNodeCreate.errors.nodeNameTaken');
    }
    return this.triedStep() === 'challenge' && !this.existing()
      ? this.i18n.t('challengeNodeCreate.existing.required')
      : '';
  });
  /** The practical modality and technologies are asked in «Contenido», where the challenge is generated. */
  readonly challengeStepValid = computed(() =>
    this.source() === 'existing'
      ? (!!this.existing() && !this.existingConflictInUnit()) ||
        (!!this.nodeId() && !!this.existingId() && this.existingId() === this.node()?.challengeId)
      : this.form.definitionValid() && (this.recoveryIsGuided() || !this.nodeNameError()),
  );
  /**
   * The challenge already exists in the Motor (it was created to generate its practical content):
   * its definition and rules are kept as created, out of reach on their steps.
   */
  readonly challengeLocked = computed(() => !!this.progress().challenge);
  /** The IDE tutorial switch: only while creating a practical workspace challenge, never once it exists. */
  readonly offersIdeTutorial = computed(
    () => this.form.offersIdeTutorial() && !this.challengeLocked() && !this.nodeId(),
  );
  /**
   * Something is already saved for this page (the new challenge, or the node): its source and the
   * chosen challenge stay as they are, so the node, the saved challenge and the hand-back to the
   * course always name the same challenge. Another challenge starts from the course content.
   */
  readonly identityLocked = computed(() => !!this.progress().challenge || !!this.progress().nodeId);

  // ---- AI of the course: read fresh, the teaching list is not trusted for it.
  private readonly aiCohortResource = inject(HttpGenericService).resource<CourseCohortDetail>(
    () => {
      const cohortId = this.cohortId();
      if (!cohortId) return undefined;
      return {
        url: `/course/course-cohorts/${encodeURIComponent(cohortId)}`,
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      };
    },
  );
  readonly aiPermission = computed(() =>
    courseAiPermission(this.cohortId() || null, {
      loading: this.aiCohortResource.isLoading(),
      error: this.aiCohortResource.error(),
      value:
        this.aiCohortResource.error() != null || !this.aiCohortResource.hasValue()
          ? undefined
          : this.aiCohortResource.value(),
    }),
  );
  readonly aiHidden = computed(
    () =>
      (this.isReadOnly() && this.readOnlyUsesAi() === false) ||
      ['none', 'denied'].includes(this.aiPermission()),
  );

  /**
   * Whether the node may set its own AI, and why not: a course that asked for the AI but is not
   * calibrated, a course without it, or a node a student already started. Only read once the course is known.
   */
  readonly nodeAiEligibility = computed<NodeAiEligibility>(() => {
    const cohort = this.aiCohortResource.hasValue() ? this.aiCohortResource.value() : undefined;
    return nodeAiOverrideState({
      calibrationStatus: cohort?.calibrationStatus,
      aiEnabled: cohort?.aiEnabled,
      aiLocked: this.nodeAiLocked(),
    });
  });
  /**
   * The course cannot give this node its own AI. A frozen node is not this case (its pill says so
   * itself), and nothing is blocked until the course has been read.
   */
  readonly nodeAiUnavailable = computed(() => {
    const permission = this.aiPermission();
    if (permission !== 'allowed' && permission !== 'denied') return false;
    const state = this.nodeAiEligibility();
    return !state.allowed && state.reason !== 'locked';
  });
  /** Text that tells the teacher why the node cannot set its own AI, or '' when it can. */
  readonly nodeAiBlockedText = computed(() => {
    this.i18n.lang();
    // A course that never asked for AI hides its controls with nothing to explain.
    return this.nodeAiUnavailable() && this.nodeAiEligibility().reason === 'not-calibrated'
      ? this.i18n.t('challengeNodeCreate.ai.blocked.not-calibrated')
      : '';
  });

  // ---- 2. Rules (the Motor's).
  /** Retries the teacher picks from: none to three, never above the engine's ceiling (PAR-13). */
  readonly retryChoices = computed(() => {
    const ceiling = Math.min(MAX_RETRY_CHOICE, this.authoring.maxRetries() ?? MAX_RETRY_CHOICE);
    return Array.from({ length: ceiling + 1 }, (_, retries) => retries);
  });
  readonly timeLimitMax = TIME_LIMIT_MAX;
  /**
   * The course's own parameters (Courses `configuration`), read only: the XP for each difficulty
   * (PAR-01) is what a challenge of this course gives by default. Nothing here writes them.
   */
  private readonly courseParameters = inject(CoursesService).getCohortParametersResource(
    () => this.cohortId() || undefined,
  );
  /** XP per difficulty the course configured, or null while it is unknown or unreadable. */
  private readonly courseXp = computed(() => {
    const value = this.courseParameters.hasValue()
      ? this.courseParameters.value()?.parameters['PAR-01']?.value
      : undefined;
    return value && typeof value === 'object' && !Array.isArray(value)
      ? (value as Readonly<Record<string, number>>)
      : null;
  });
  /**
   * XP the challenge gives for the chosen difficulty when the field is left empty: the course's
   * PAR-01, else the platform's default. A value the teacher types is this challenge's only.
   */
  readonly defaultXp = computed(
    () =>
      baseXpFor(this.courseXp(), this.form.difficulty()) ??
      FALLBACK_XP_BY_DIFFICULTY[toNodeDifficulty(this.form.difficulty())],
  );

  /** XP of each difficulty in this course, for the difficulty buttons of the «Reglas» step. */
  readonly xpByDifficulty = computed<Readonly<Record<ChallengeDifficulty, number | null>>>(() => {
    const xpOf = (difficulty: ChallengeDifficulty): number | null =>
      baseXpFor(this.courseXp(), difficulty) ??
      FALLBACK_XP_BY_DIFFICULTY[toNodeDifficulty(difficulty)];
    return { BASIC: xpOf('BASIC'), MEDIUM: xpOf('MEDIUM'), ADVANCED: xpOf('ADVANCED') };
  });

  /**
   * Whether «Reglas» is the new challenge wizard's step (Figma 2.4a–c), which controls creation-only
   * behavior (generation, draft creation, publishing copy and defaults reset).
   */
  readonly rulesInWizard = computed(
    () =>
      !this.isReadOnly() &&
      !this.nodeId() &&
      this.ownsChallenge() &&
      this.wizardSteps().includes('rules'),
  );
  /**
   * Whether this page renders the five-step wizard presentation (Figma 2.4–2.10): shared by
   * creating a new challenge, editing an existing challenge node, and read-only challenge detail.
   */
  readonly wizardLayout = computed(
    () =>
      this.wizardSteps().includes('rules') &&
      (this.ownsChallenge() || !!this.nodeId() || this.isReadOnly()),
  );
  /** Whether step 2 is displaying node-only overrides rather than general challenge settings. */
  readonly isNodeRuleScope = computed(() => {
    if (this.isReadOnly()) return this.hasNodeContext() && this.ruleScope() === 'node';
    return (this.source() !== 'new' || !!this.nodeId()) && this.ruleScope() === 'node';
  });
  /**
   * Whether store items are enabled for this node: the challenge's own switch while the node
   * inherits, and the node's own list otherwise (it may enable what the challenge locks).
   */
  readonly nodeItemsAllowed = computed(() =>
    this.nodeEffectsInherited() || this.nodeEffectsReset()
      ? this.form.settings().itemsAllowed
      : this.nodeEffects().length > 0,
  );
  /** Summary of the node's allowed items disclosure, showing both count and inheritance state. */
  readonly nodeItemsSummary = computed(() => {
    this.i18n.lang();
    const base = this.i18n.t('entityEditor.itemList.allowedCount', {
      count: this.nodeEffectsAvailable().length,
      total: CHALLENGE_ITEM_EFFECTS.length,
    });
    const scope = this.i18n.t(
      this.nodeEffectsInherited() || this.nodeEffectsReset()
        ? 'challengeNodeCreate.scope.inherited'
        : 'challengeNodeCreate.scope.own',
    );
    return `${base} · ${scope}`;
  });

  /** Puts back the values a new challenge starts with, for the fields of the «Reglas» step only. */
  resetRules(): void {
    if (this.isReadOnly()) return;
    const settings = this.form.settings();
    const previous: RulesSnapshot = {
      difficulty: this.form.difficulty(),
      approvalThreshold: this.form.approvalThreshold(),
      retries: this.form.retries(),
      aiEvaluator: this.form.aiEvaluator(),
      livesMode: this.livesMode(),
      lastItemEffects: [...this.lastItemEffects],
      settings: {
        scoreRounding: settings.scoreRounding,
        gradingMode: settings.gradingMode,
        itemsAllowed: settings.itemsAllowed,
        allowedItemEffects: [...settings.allowedItemEffects],
        maxItemsPerAttempt: settings.maxItemsPerAttempt,
        timeLimitMinutes: settings.timeLimitMinutes,
        onTimeLimit: settings.onTimeLimit,
        cooldownMinutes: settings.cooldownMinutes,
        retryPenaltyPercent: settings.retryPenaltyPercent,
        countedAttempt: settings.countedAttempt,
        llmAllowed: settings.llmAllowed,
        tutorMode: settings.tutorMode,
      },
    };
    this.form.difficulty.set(NEW_CHALLENGE_DEFAULTS.difficulty);
    this.form.approvalThreshold.set(NEW_CHALLENGE_DEFAULTS.approvalThreshold);
    this.form.retries.set(NEW_CHALLENGE_DEFAULTS.retries);
    this.form.aiEvaluator.set(false);
    if (this.rulesInWizard()) this.livesMode.set('STANDARD');
    this.lastItemEffects = [];
    this.form.settings.update(current => ({
      ...current,
      scoreRounding: CREATE_SETTINGS.scoreRounding,
      gradingMode: CREATE_SETTINGS.gradingMode,
      correctionRelease: CREATE_SETTINGS.correctionRelease,
      itemsAllowed: CREATE_SETTINGS.itemsAllowed,
      allowedItemEffects: [...CREATE_SETTINGS.allowedItemEffects],
      maxItemsPerAttempt: CREATE_SETTINGS.maxItemsPerAttempt,
      timeLimitMinutes: CREATE_SETTINGS.timeLimitMinutes,
      onTimeLimit: CREATE_SETTINGS.onTimeLimit,
      cooldownMinutes: CREATE_SETTINGS.cooldownMinutes,
      retryPenaltyPercent: CREATE_SETTINGS.retryPenaltyPercent,
      countedAttempt: CREATE_SETTINGS.countedAttempt,
      llmAllowed: CREATE_SETTINGS.llmAllowed,
      tutorMode: CREATE_SETTINGS.tutorMode,
    }));
    this.rulesResetToastId = this.toast.show(
      'neutral',
      this.i18n.t('challengeNodeCreate.rulesStep.resetToast'),
      undefined,
      {
        dedupeKey: RULES_RESET_TOAST_KEY,
        action: {
          label: this.i18n.t('challengeNodeCreate.rulesStep.undoReset'),
          handler: (): void => this.restoreRulesSnapshot(previous),
        },
      },
    );
  }

  private restoreRulesSnapshot(snapshot: RulesSnapshot): void {
    this.dismissRulesResetToast();
    this.form.difficulty.set(snapshot.difficulty);
    this.form.approvalThreshold.set(snapshot.approvalThreshold);
    this.form.retries.set(snapshot.retries);
    this.form.aiEvaluator.set(snapshot.aiEvaluator);
    this.livesMode.set(snapshot.livesMode);
    this.lastItemEffects = [...snapshot.lastItemEffects];
    this.form.settings.update(current => ({
      ...current,
      scoreRounding: snapshot.settings.scoreRounding,
      gradingMode: snapshot.settings.gradingMode,
      itemsAllowed: snapshot.settings.itemsAllowed,
      allowedItemEffects: [...snapshot.settings.allowedItemEffects],
      maxItemsPerAttempt: snapshot.settings.maxItemsPerAttempt,
      timeLimitMinutes: snapshot.settings.timeLimitMinutes,
      onTimeLimit: snapshot.settings.onTimeLimit,
      cooldownMinutes: snapshot.settings.cooldownMinutes,
      retryPenaltyPercent: snapshot.settings.retryPenaltyPercent,
      countedAttempt: snapshot.settings.countedAttempt,
      llmAllowed: snapshot.settings.llmAllowed,
      tutorMode: snapshot.settings.tutorMode,
    }));
  }

  private dismissRulesResetToast(): void {
    if (!this.rulesResetToastId) return;
    this.toast.dismiss(this.rulesResetToastId);
    this.rulesResetToastId = null;
  }

  /** Resolves the course base XP for a pool challenge difficulty, or null when unknown. */
  readonly xpFor = (difficulty: string): number | null => {
    const trimmed = difficulty.trim();
    const mapped =
      CHALLENGE_DIFFICULTY_BY_ALIAS[trimmed] ??
      CHALLENGE_DIFFICULTY_BY_ALIAS[trimmed.toLowerCase()] ??
      CHALLENGE_DIFFICULTY_BY_ALIAS[trimmed.toUpperCase()];
    // The same fallback as the difficulty buttons, so both show a value when the course has none.
    return mapped
      ? (baseXpFor(this.courseXp(), mapped) ?? FALLBACK_XP_BY_DIFFICULTY[toNodeDifficulty(mapped)])
      : null;
  };
  /** The rules card validates its own fields; the page only needs to know whether it may go on. */
  private readonly rulesCard = viewChild(ChallengeRulesCardComponent);
  /** The rules step holds the typed time: one it cannot save must not be left behind. */
  private readonly rulesStep = viewChild(ChallengeRulesStepComponent);
  readonly rulesStepValid = computed(
    () =>
      this.form.rulesValid() &&
      !this.rulesCard()?.hasErrors() &&
      !this.rulesStep()?.timeError() &&
      (!this.ownsChallenge() || !this.itemsMissing()) &&
      !this.examTimeMissing(),
  );
  /** The Motor refuses items allowed without any effect: at least one has to be chosen. */
  readonly itemsMissing = computed(() => {
    const settings = this.form.settings();
    return settings.itemsAllowed && settings.allowedItemEffects.length === 0;
  });
  private ownsChallenge(): boolean {
    return this.source() === 'new' || this.source() === 'replacement';
  }
  private readonly market = inject(CatalogManageService);
  private readonly marketOffers = this.market.catalogResource(() => this.cohortId() || undefined);
  readonly itemOffers = computed<CourseCatalogManageOffer[]>(() => {
    if (this.marketOffers.error()) return [];
    return (this.marketOffers.value() ?? []).map(mapOffer);
  });
  /** Every item the market sells: the challenge allows kinds of items, not this course's stock. */
  private readonly marketTemplates = this.market.templatesResource();
  readonly itemTemplates = computed<BaseTemplate[]>(() =>
    this.marketTemplates.error() ? [] : (this.marketTemplates.value() ?? []),
  );
  /** Whether students may use store items, as two halves on top of the item list. */
  readonly itemsOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'on', label: this.i18n.t('challengeNodeCreate.items.on') },
      { value: 'off', label: this.i18n.t('challengeNodeCreate.items.off') },
    ];
  });
  /** The items chosen before turning them off, given back when they are turned on again. */
  private lastItemEffects: readonly string[] = [];
  /** Effects the challenge allows, with the wire codes the picker uses (the Motor keeps aliases). */
  readonly itemEffects = computed<ItemEffect[]>(() => {
    if (!this.form.settings().itemsAllowed) return [];
    return CHALLENGE_ITEM_EFFECTS.filter(
      effect =>
        this.form.settings().allowedItemEffects.includes(effect.alias) ||
        this.form.settings().allowedItemEffects.includes(effect.wireCode),
    ).map(effect => effect.wireCode);
  });

  // ---- 3. The node in the course (the roadmap's).
  /** When the page opened: the node cannot open before it, to the minute. */
  readonly openedAt = signal(dateTimeFieldValue());
  /**
   * New nodes open when they are created and have no closing date by default (empty «Cierra»
   * field, sent as no bound). Teachers can set one, or turn the window off. Dates stay visible
   * while off.
   */
  readonly hasWindow = signal(true);
  readonly availableFrom = signal(this.openedAt());
  readonly availableUntil = signal('');
  // TODO(ui-kit#605): drop these field refs once GenericDateTimeField.setDate('') clears its time.
  private readonly opensField = viewChild('opensField', { read: GenericDateTimeField });
  private readonly closesField = viewChild('closesField', { read: GenericDateTimeField });
  private readonly editOpensField = viewChild('editOpensField', { read: GenericDateTimeField });
  private readonly editClosesField = viewChild('editClosesField', { read: GenericDateTimeField });
  readonly nodeRetries = signal('');
  readonly nodeTimeLimit = signal('');
  readonly nodeDifficulty = signal('');
  readonly nodeDifficultyOptions = computed(() => {
    this.i18n.lang();
    const keys = new Set(
      this.roadmapParameters.difficultyOptions().map(option => toNodeDifficulty(option.key)),
    );
    if (this.nodeDifficulty()) keys.add(this.nodeDifficulty());
    return [
      { value: '', label: this.i18n.t('entityEditor.overrides.inheritChip') },
      ...[...keys].map(value => ({
        value,
        label: ['easy', 'medium', 'hard'].includes(value)
          ? this.i18n.t('roadmapLabels.difficulty.' + value)
          : value.replace(/[_-]+/g, ' '),
      })),
    ];
  });
  readonly nodeAi = signal('inherit');
  readonly nodeAiRoles = signal<AiRole[] | undefined>(undefined);
  readonly nodeAiRolesReset = signal(false);
  readonly nodeEffects = signal<ItemEffect[]>([...ITEM_EFFECTS]);
  readonly nodeEffectsInherited = signal(true);
  /**
   * Effects the picker shows as chosen: the challenge's own while the node inherits, the node's own
   * list otherwise. The node's list is not cut to what the challenge allows: it may enable items
   * the challenge locks, for this node only.
   */
  readonly nodeEffectsAvailable = computed(() => {
    if (this.nodeEffectsInherited() || this.nodeEffectsReset()) return [...this.itemEffects()];
    return [...this.nodeEffects()];
  });
  /** The node enables items its challenge does not allow: the teacher is told before saving. */
  readonly nodeWidensItems = computed(() => {
    if (this.nodeEffectsInherited() || this.nodeEffectsReset()) return false;
    const allowed = new Set(this.itemEffects());
    return this.nodeEffects().some(effect => !allowed.has(effect));
  });
  readonly nodeEffectsTouched = signal(false);
  readonly nodeEffectsReset = signal(false);
  readonly aiRoleChoices = computed(() => {
    this.i18n.lang();
    return AI_ROLES.map(value => ({
      value,
      label: this.i18n.t(`entityEditor.ai.roles.${value}.label`),
      description: this.i18n.t(`entityEditor.ai.roles.${value}.description`),
    }));
  });
  readonly nodeAiOptions = computed(() => {
    this.i18n.lang();
    return [
      { value: 'inherit', label: this.i18n.t('entityEditor.overrides.inheritedValue') },
      { value: 'on', label: this.i18n.t('challengeNodeCreate.items.on') },
      { value: 'off', label: this.i18n.t('challengeNodeCreate.items.off') },
    ];
  });
  // ---- How the AI helps on the node: the tutor type of the rules card is the only choice.
  /** Whether the node takes the tutor type of its challenge (the pill's «inherit» option). */
  readonly nodeAiInherited = signal(true);
  /** The tutor type the node sets itself; only read while it does not inherit. */
  readonly nodeAiTutor = signal<AiTutorMode | null>(null);
  /** A student already started an attempt on this node: its AI options can no longer change. */
  readonly nodeAiLocked = computed(() => !!this.nodeId() && this.node()?.aiLocked === true);

  /** The tutor type the challenge itself uses, as its own pill shows it. */
  private readonly challengeTutor = computed<AiTutorMode>(() => {
    const chosen = this.form.settings().tutorMode;
    return isAiTutorMode(chosen) ? chosen : DEFAULT_TUTOR_MODE;
  });

  /** The tutor type «inherit» resolves to, so the pill can name it; null while the challenge has no tutor. */
  readonly challengeTutorMode = computed<AiTutorMode | null>(() =>
    this.form.settings().llmAllowed ? this.challengeTutor() : null,
  );

  /**
   * Whether the node being saved is a theoretical one. An edited node has its own type; a new one
   * is the type the teacher picked. A theoretical node has no tutor, so no AI mode is ever sent.
   */
  protected nodeIsTheoretical(): boolean {
    const node = this.node();
    return this.nodeId() && node
      ? node.type === 'theoretical-challenge'
      : this.form.type() === 'THEORETICAL';
  }

  /**
   * The tutor type the node's AI works as, or `null` when there is none to send: the course hides the
   * AI, the node is theoretical, the node has no tutor, or it inherits the decision. A new node
   * that uses the AI takes the level of the challenge written next to it.
   */
  readonly nodeAiTutorMode = computed<AiTutorMode | null>(() => {
    if (this.aiHidden() || this.nodeIsTheoretical()) return null;
    if (this.nodeId()) {
      if (!this.nodeRuleSettings().llmAllowed || this.nodeAiInherited()) return null;
      return this.nodeAiTutor() ?? this.challengeTutor();
    }
    // A challenge written here brings its own pill. Otherwise (an existing challenge) the node
    // keeps the level restored from its draft or configured on the node, or the challenge's default
    // when it inherited.
    if (this.usesAiToSend().usesAi) return this.challengeTutor();
    return this.newNodeUsesAi()
      ? this.nodeAiInherited()
        ? this.challengeTutor()
        : (this.nodeAiTutor() ?? this.challengeTutor())
      : null;
  });

  /**
   * The `uses_ai` override configured on a new node linked to an existing challenge. Returns
   * `undefined` when the node inherits the challenge's AI settings untouched.
   */
  private existingNodeUsesAi(): boolean | undefined {
    if (this.nodeAi() !== 'inherit') return this.contractSafeUsesAi(this.nodeAi() === 'on');
    if (
      !this.aiHidden() &&
      !this.nodeIsTheoretical() &&
      this.nodeRuleSettings().llmAllowed &&
      !this.nodeAiInherited()
    ) {
      return true;
    }
    return undefined;
  }

  /**
   * Whether a new node is saved using the AI: the challenge written here turns it on, the teacher
   * configured AI on an existing-challenge node, or the draft the node comes back from did. An
   * explicit `false` or an unset flag sends no mode.
   */
  private newNodeUsesAi(): boolean {
    if (this.usesAiToSend().usesAi) return true;
    if (this.source() === 'existing') return this.existingNodeUsesAi() === true;
    return this.resumeNodeDraft() === '1' && this.nodeAi() === 'on';
  }

  /**
   * The `ai_mode` and `agent_level` of a node that uses the AI. The backend asks for a mode with
   * `uses_ai: true`, so a node that sets the flag but inherits the level takes the challenge's.
   * Nothing for a theoretical node or a course without AI: the node keeps the mode it has.
   */
  private aiFieldsFor(usesAi: boolean | null | undefined): {
    aiMode?: AiMode;
    agentLevel?: AgentLevel | null;
  } {
    if (usesAi !== true || this.aiHidden() || this.nodeAiUnavailable() || this.nodeIsTheoretical())
      return {};
    return nodeAiForTutorMode(this.nodeAiTutorMode() ?? this.challengeTutor());
  }

  /** The pill left «inherit»; the level is seeded with the challenge's until the card writes it. */
  setNodeAiInherited(inherited: boolean): void {
    if (this.isReadOnly() || this.nodeAiLocked()) return;
    this.nodeAiInherited.set(inherited);
    if (inherited) {
      // Back to the challenge's level: when the tutor already matches the challenge's, the node
      // sets nothing of its own any more (`uses_ai: null`, no mode). A tutor the node turned on
      // against the challenge stays its own flag and takes the challenge's level on save.
      if (this.nodeRuleSettings().llmAllowed === this.form.settings().llmAllowed) {
        this.nodeAi.set('inherit');
      }
      return;
    }
    if (this.nodeAiTutor() === null) this.nodeAiTutor.set(this.challengeTutor());
  }

  /** Reads the level a saved node or node draft carries; anything unreadable is «inherit». */
  private loadNodeAiTutor(usesAi: boolean | null | undefined, mode: unknown, level: unknown): void {
    const own = usesAi === true ? tutorModeForNodeAi(mode, level) : null;
    this.nodeAiTutor.set(own);
    this.nodeAiInherited.set(own === null);
  }

  readonly countError = computed(() =>
    [this.nodeRetries(), this.nodeTimeLimit()].some(
      value => value !== '' && (!/^\d+$/.test(value) || !Number.isSafeInteger(Number(value))),
    )
      ? this.i18n.t('entityEditor.countInvalid')
      : '',
  );
  readonly isMandatory = signal(true);
  /** An exam is always mandatory: whatever the box held, the node goes (and shows) as mandatory. */
  readonly mandatoryEffective = computed(() => this.isMandatory() || this.examOn());
  readonly publishVisible = signal(true);
  readonly livesMode = signal<LivesMode>('STANDARD');
  /**
   * The roadmap creates life recovery nodes itself and refuses to create one or turn a node into
   * one (ROADMAP_NODE_RECOVERY_SYSTEM_MANAGED, tpi-roadmap#479). The option stays only for the
   * guided recovery flow and for a node that already is a recovery one, so it is shown as it is.
   */
  readonly recoveryAllowed = computed(
    () => this.recoveryOnly() === '1' || this.node()?.livesPolicy === 'RECOVERY',
  );
  readonly livesModeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'NONE', label: this.i18n.t('challengeNodeCreate.course.livesNone') },
      { value: 'STANDARD', label: this.i18n.t('challengeNodeCreate.course.livesConsume') },
      ...(this.recoveryAllowed()
        ? [{ value: 'RECOVERY', label: this.i18n.t('challengeNodeCreate.course.livesRecover') }]
        : []),
    ];
  });
  /**
   * The policy the roadmap keeps (see {@link LivesMode}). An exam takes no life by itself and the
   * roadmap accepts only the standard policy on it (node.lives-policy-requires-challenge).
   */
  readonly livesPolicy = computed<LivesPolicy>(() => {
    if (this.recoveryOnly() === '1') return 'RECOVERY';
    if (this.examOn()) return 'STANDARD';
    const mode = this.livesMode();
    return mode === 'NONE' ? 'LLM' : mode === 'RECOVERY' ? 'RECOVERY' : 'STANDARD';
  });
  /**
   * What the lives field shows: an exam is taken without lives, so it reads «none» while the choice
   * made before is kept for when exam mode is switched off.
   */
  readonly livesShown = computed<LivesMode>(() => (this.examOn() ? 'NONE' : this.livesMode()));
  /**
   * Whether the node may require anything: a life-recovery node opens as soon as the student runs
   * out of lives, so the prerequisites picker is not even offered (the roadmap rejects it too).
   */
  readonly prerequisitesAllowed = computed(() => this.livesPolicy() !== 'RECOVERY');
  /**
   * A saved node that is (or is turning into) a recovery one but still has prerequisites: the
   * picker stays to take them out, and only them. The roadmap refuses the node until it has none.
   */
  readonly prerequisitesRemovable = computed(
    () => !this.prerequisitesAllowed() && !!this.nodeId() && this.prerequisiteIds().length > 0,
  );
  /** Whether the prerequisites editor shows at all: to pick them, or only to take them out. */
  readonly prerequisitesShown = computed(
    () => this.prerequisitesAllowed() || this.prerequisitesRemovable(),
  );
  /** Minimum XP the saved rule of the node asks for; the wizard has no field for it. */
  readonly savedMinXp = signal<number | undefined>(undefined);
  /**
   * A saved node turning into (or already) a recovery one loses the minimum XP its rule asked for:
   * the wizard shows no field for it, so it says so instead of dropping it silently.
   */
  readonly recoveryDropsMinXp = computed(
    () => !this.prerequisitesAllowed() && !!this.nodeId() && this.savedMinXp() !== undefined,
  );
  /** The same lives choices, worded as the wizard's «Reglas» step (Figma 2.4b). */
  readonly rulesLivesOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const values: readonly LivesMode[] = this.recoveryAllowed()
      ? ['NONE', 'STANDARD', 'RECOVERY']
      : ['NONE', 'STANDARD'];
    return values.map(value => ({
      value,
      label: this.i18n.t(`challengeNodeCreate.rulesStep.lives.${value}`),
    }));
  });
  /** The lives option shown, as words, for the attempts summary of the «Reglas» step. */
  readonly livesLabel = computed(
    () => this.rulesLivesOptions().find(option => option.value === this.livesShown())?.label ?? '',
  );
  readonly prerequisiteIds = signal<readonly string[]>([]);
  readonly ruleDraft = signal<RequirementDraft>({ op: 'AND', minXpText: '', operands: [] });
  readonly hasGroupedRule = computed(() =>
    this.ruleDraft().operands.some(operand => operand.kind === 'group'),
  );
  private lastRuleDraft: RequirementDraft | null = null;
  readonly ruleMarked = signal<string[]>([]);
  readonly ruleRows = computed(() =>
    requirementOperandRows(
      this.ruleDraft(),
      id => this.prerequisiteById().get(id)?.name ?? id,
      n => this.i18n.t('requirementsPicker.groupLabel', { n }),
      id => (this.prerequisiteById().get(id)?.kind === 'section' ? 'unit' : 'node'),
    ),
  );
  readonly ruleTree = computed(() => {
    const sections = new Set(
      this.prerequisiteOptions()
        .elements.filter(item => item.kind === 'section')
        .map(item => item.id),
    );
    const typed = (node: RuleNode): RuleNode =>
      isRuleGroup(node)
        ? { ...node, operands: node.operands.map(typed) }
        : sections.has(node.elementId)
          ? { ...node, elementType: 'SECTION' }
          : node;
    return typed(
      draftToRule(this.ruleDraft()),
    ) as import('../../data-access/roadmap/roadmap.models').RuleGroup;
  });
  readonly prerequisiteMode = signal<PrerequisiteMode>('AND');
  /**
   * The node is an exam (roadmap `EXAM`): it takes no lives and the roadmap asks it for a time per
   * attempt, which a new challenge sets in «Reglas». Its prerequisites are free, like any challenge's:
   * whole units, single nodes, both, or none (then it goes after the previous node).
   */
  readonly examMode = signal(false);
  /** An existing challenge skips «Reglas», so there is no time to give an exam. */
  readonly examAvailable = computed(() => this.ownsChallenge() && !this.form.ideTutorial());
  /** The node goes as an exam: switched on, for a challenge that can have one. */
  readonly examOn = computed(() => this.examMode() && this.examAvailable());
  /** An exam without time per attempt: the roadmap refuses it. */
  readonly examTimeMissing = computed(() => {
    if (!this.examOn()) return false;
    const minutes = this.nodeId()
      ? this.nodeRuleSettings().timeLimitMinutes
      : this.form.settings().timeLimitMinutes;
    return !minutes || minutes <= 0;
  });
  /** Always shown, so the card keeps its height; «any» only means something with two or more. */
  readonly modeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const single = this.prerequisiteIds().length < 2;
    return [
      { value: 'AND', label: this.i18n.t('challengeNodeCreate.course.modeAll'), disabled: single },
      { value: 'OR', label: this.i18n.t('challengeNodeCreate.course.modeAny'), disabled: single },
    ];
  });
  readonly prerequisiteOptions = computed(() => {
    const id = this.effectiveNodeId();
    return id
      ? prerequisiteOptionsOf(
          this.store.sections(),
          this.store.connections(),
          id,
          // The edited lives policy decides, not the saved one: switching back from recovery offers
          // everything again.
          this.prerequisitesAllowed(),
        )
      : prerequisiteOptionsForNewNode(
          this.store.sections(),
          this.store.connections(),
          this.nodeUnitId() ?? '',
        );
  });
  private readonly prerequisiteById = computed(
    () => new Map(this.prerequisiteOptions().elements.map(element => [element.id, element])),
  );
  /** The chosen challenges (nodes) and units, told apart for the review; one rule holds both. */
  readonly prerequisiteNodeIds = computed(() =>
    this.prerequisiteIds().filter(id => this.prerequisiteById().get(id)?.kind === 'node'),
  );
  readonly prerequisiteUnitIds = computed(() =>
    this.prerequisiteIds().filter(id => this.prerequisiteById().get(id)?.kind === 'section'),
  );
  /**
   * The tree the finder offers: units and their nodes, the same for a challenge and an exam. A
   * recovery node is offered only what it still requires, to take it out.
   */
  readonly prerequisiteTree = computed(() =>
    this.prerequisitesAllowed()
      ? this.prerequisiteOptions().sections
      : onlySelectedPrerequisites(
          this.prerequisiteOptions().sections,
          new Set(this.prerequisiteIds()),
        ),
  );
  /** What the student has to finish first, in the order it was chosen. */
  /** Existing links are disclosed without changing duplicate or retry behavior. */
  readonly existingLinkedNode = computed(() => {
    if (this.source() !== 'existing' || !this.existingId()) return undefined;
    return withSubsections(this.store.sections())
      .flatMap(section => section.activities)
      .find(node => node.id !== this.nodeId() && node.challengeId === this.existingId());
  });

  readonly reviewInheritedRules = computed(() => {
    this.i18n.lang();
    return reviewInheritedRuleRows(
      this.form.settings(),
      this.form.approvalThreshold(),
      (key, params) => this.i18n.t(key, params),
    );
  });

  readonly prerequisiteSummary = computed(() => {
    this.i18n.lang();
    const activities = new Map(
      withSubsections(this.store.sections()).flatMap(section =>
        section.activities.map(node => [node.id, node] as const),
      ),
    );
    return this.prerequisiteIds().map(id => {
      const element = this.prerequisiteById().get(id);
      return {
        id,
        name: element?.name ?? id,
        kind: this.i18n.t(
          element?.kind === 'section'
            ? element.path
              ? 'challengeNodeCreate.course.kindSubsection'
              : 'challengeNodeCreate.course.kindUnit'
            : activities.get(id)?.type === 'theory'
              ? 'challengeNodeCreate.course.kindContent'
              : activities.get(id)?.type === 'milestone'
                ? 'challengeNodeCreate.course.kindMilestone'
                : 'challengeNodeCreate.course.kindChallenge',
        ),
      };
    });
  });
  /**
   * Figma 2.7a–b: the «Prerrequisito» select of the wizard. «Con» with nothing marked yet still
   * counts as «Con», so the list opens to be filled.
   */
  readonly prerequisitesWanted = signal(false);
  readonly prerequisitesOn = computed(
    () => this.prerequisitesWanted() || this.prerequisiteIds().length > 0,
  );
  /** Whether the «Prerrequisitos» disclosure is unfolded; it only unfolds while it is «Con». */
  readonly prerequisitesOpen = signal(true);
  /** What «Sin» took out, so «Con» gives it back, as the items of the rules do. */
  private lastPrerequisiteIds: readonly string[] = [];
  readonly prerequisiteChoiceOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'none', label: this.i18n.t('challengeNodeCreate.courseStep.prerequisiteNone') },
      { value: 'some', label: this.i18n.t('challengeNodeCreate.courseStep.prerequisiteSome') },
    ];
  });
  /** The line under «Prerrequisitos»: what the student finishes first, or when it opens. */
  readonly prerequisiteLine = computed(() => {
    this.i18n.lang();
    const names = this.prerequisiteSummary().map(item => item.name);
    if (names.length === 0) {
      return this.i18n.t(
        this.publishVisible()
          ? 'challengeNodeCreate.course.ruleAfterPrevious'
          : 'challengeNodeCreate.course.ruleAfterPreviousDraft',
      );
    }
    const key =
      names.length === 1
        ? 'challengeNodeCreate.courseStep.summaryOne'
        : this.prerequisiteMode() === 'OR'
          ? 'challengeNodeCreate.courseStep.summaryAny'
          : 'challengeNodeCreate.courseStep.summaryAll';
    return this.i18n.t(key, { count: names.length, names: names.join(', ') });
  });
  readonly windowError = computed(() => {
    this.i18n.lang();
    if (!this.hasWindow()) return '';
    return windowClosesBeforeItOpens(
      localDateTimeToIso(this.availableFrom()),
      localDateTimeToIso(this.availableUntil()),
    )
      ? this.i18n.t('entityEditor.windowOrder')
      : '';
  });
  /** The opening cannot be in the past: the calendar stops at today, this checks the hour too. */
  readonly fromError = computed(() => {
    this.i18n.lang();
    if (!this.hasWindow()) return '';
    const from = localDateTimeToIso(this.availableFrom());
    const opened = localDateTimeToIso(this.openedAt());
    const previous = this.node()?.availableFrom;
    if (previous && from === localDateTimeToIso(dateTimeFieldValue(new Date(previous)))) return '';
    return from && opened && from < opened
      ? this.i18n.t('challengeNodeCreate.course.fromPast')
      : '';
  });
  readonly courseStepValid = computed(
    () => !this.countError() && !this.windowError() && !this.fromError() && !this.examTimeMissing(),
  );

  // ---- 4. The content: the quiz of a theoretical challenge, here; a practical one, in its editor.
  /**
   * An authored challenge is published regardless of its node's visibility in the course.
   * The Motor requires its content before publication.
   */
  readonly mustPublish = computed(() => this.ownsChallenge());
  /**
   * The quiz composer of a new theoretical challenge. It stays on the page from the first step on
   * (hidden outside «Contenido»), so its questions survive going back and forth.
   */
  readonly composesQuiz = computed(
    () =>
      (this.isReadOnly() || !!this.nodeId() || this.source() === 'new') &&
      this.form.type() === 'THEORETICAL',
  );
  private readonly composer = viewChild(ComposeQuizPageComponent);
  private readonly audienceService = inject(ChallengeAudienceService);
  /** Who may start the quiz, picked above the composer; written once the content is saved. */
  readonly audienceSelection = signal<ChallengeAudienceSelection>(EVERYONE_AUDIENCE);
  /** The audience the backend stores for the challenge being edited; everyone for a new one. */
  private readonly audiencePersisted = signal<ChallengeAudienceSelection>(EVERYONE_AUDIENCE);
  /** The challenge whose content is saved but whose audience could not be written yet. */
  readonly audienceFailedFor = signal<string | null>(null);
  /** The editing page reads the stored audience once per challenge, before the picker starts. */
  private audienceLoadedFor = '';
  /** The picker starts from the stored audience of a node being edited, so it waits for it. */
  readonly audienceReady = signal(false);
  /** The stored audience could not be read: the picker shows «Todos» without it being true. */
  readonly audienceReadFailed = signal(false);
  /** Editing a node: its challenge's stored audience is read once the challenge id is known. */
  private readonly audienceOnEdit = effect(() => {
    const challengeId = this.existingId();
    if (!this.nodeId() || !challengeId || challengeId === this.audienceLoadedFor) return;
    untracked(() => this.loadPersistedAudience(challengeId));
  });
  /** Questions of the quiz, and its points out of the full score, for the review. */
  readonly quizQuestionCount = computed(() => this.composer()?.selected().length ?? 0);
  readonly contentState = computed<ContentState>(() => {
    if (!this.composesQuiz()) {
      if (this.practicalGeneration() !== 'ready') return 'notGenerated';
      // A repository that is ready only holds the starting template: the content exists once the
      // editor saved it, which writes the statement and commits the files.
      return this.progress().contentSaved ? 'generated' : 'unsaved';
    }
    const composer = this.composer();
    if (!composer || composer.selected().length === 0) return 'empty';
    return composer.contentProblem() ? 'invalid' : 'configured';
  });
  /** The content is done: a quiz that adds up, or a practical challenge generated in its editor. */
  readonly contentReady = computed(
    () => this.contentState() === 'configured' || this.contentState() === 'generated',
  );
  /**
   * An authored quiz must be complete before going on, including when hidden in the course.
   * A practical challenge has to be generated and saved in its editor first.
   */
  readonly contentQuizValid = computed(() => {
    if (this.source() === 'existing') return true;
    // The recovery review never saves an empty proposal: the last step stays locked until the
    // generated content is added and valid.
    if (this.recoveryIsGuided()) return this.contentReady();
    if (this.nodeId() && this.form.type() === 'PRACTICAL') return true;
    if (this.nodeId()) {
      const composer = this.composer();
      return !composer?.hasUnsavedComposition() || composer.contentProblem() === null;
    }
    return this.contentReady();
  });
  /**
   * «Solo algunos» with no group and no student picked: nobody in the course could start the
   * challenge, and the audience service refuses it. It is said when the teacher tries to go on,
   * not as a fixed notice beside the picker.
   */
  readonly audienceNobody = computed(() => {
    const selection = this.audienceSelection();
    return !this.isReadOnly() && isRestricted(selection) && !hasPicks(selection);
  });
  /** «Contenido» can go on: the content is done and the audience has somebody in it. */
  readonly contentStepValid = computed(() => this.contentQuizValid() && !this.audienceNobody());
  /**
   * What the review says about the content: its state and the figures of a configured quiz. A quiz
   * that draws says how many each student gets, so the review does not read as a fixed quiz.
   */
  readonly reviewContent = computed(() => {
    this.i18n.lang();
    const composer = this.composer();
    // Within the rounding tolerance the quiz is worth the full score, as the composer shows it.
    const cents = composer
      ? composer.sumWithinTolerance()
        ? composer.fullScore()
        : composer.totalCents()
      : 0;
    return reviewContentStatus((key, params) => this.i18n.t(key, params), {
      state: this.contentState(),
      count: this.quizQuestionCount(),
      draw: composer?.randomDraw() ? composer.drawAmount() : null,
      total: formatReviewPoints(cents, this.i18n.locale()),
    });
  });
  /** The kinds of question of the quiz, with how many of each, the most used first, each in its colour. */
  readonly reviewQuestionTypes = computed(() => {
    this.i18n.lang();
    const selection = this.composer()?.selected() ?? [];
    return countQuestionTypes(selection).map(({ type, count }) => ({
      label: this.i18n.t('challengeNodeCreate.review.quiz.questionType', {
        type: theoryItemTypeLabel(this.i18n, type),
        count,
      }),
      tone: questionTypeTone(type),
    }));
  });
  /** How the student moves through the quiz and when the correction is shown. */
  readonly reviewQuizMode = computed(() => {
    this.i18n.lang();
    const composer = this.composer();
    if (!composer) return [];
    const key = 'challengeNodeCreate.review.quiz.';
    const release = this.form.settings().correctionRelease ?? 'ON_PASS';
    return [
      this.i18n.t(
        key + (composer.navigation() === 'FREE' ? 'navigationFree' : 'navigationForward'),
      ),
      this.i18n.t(`challengeCreate.rules.correctionRelease.${release}`),
    ];
  });

  // ---- 4b. A practical challenge: its modality and technologies, then generated in its editor.
  /** Where the practical challenge stands; «ready» once its editor handed it back generated. */
  readonly practicalGeneration = signal<PracticalGeneration>('idle');
  /** The modality the challenge is solved in, as the practical editor offers it. */
  readonly practicalTypeOptions = computed<GenericSelectOption[]>(() =>
    this.form.practicalTypeOptions(),
  );
  /**
   * The backend's reason for every catalog entry, so a row can say why it cannot be picked now.
   * `null` means the technology can be picked.
   */
  private readonly technologyReasons = computed<Readonly<Record<string, string | null>>>(() =>
    Object.fromEntries(
      this.form.selection
        .options()
        .map(option => [option.id, this.form.selection.disabledReason(option)]),
    ),
  );
  /**
   * The pick as rows, always derived from the current selection: SQL is one row that is a query
   * exercise on its own and the H2 database of the project once Java is picked.
   */
  private readonly technologyPick = computed(() =>
    technologyPickRows({
      options: this.form.selection.offeredOptions(),
      selection: this.form.selection.selection(),
      single: this.form.selection.singleTechnology(),
      reasons: this.technologyReasons(),
    }),
  );
  /**
   * The technologies, one row each: the pick, what it runs as and what it is for. One the modality
   * cannot take (a framework when it takes a single language) stays, disabled, and one the catalog
   * cannot offer today is left out (unless already picked, so it can be removed).
   */
  readonly technologyRows = computed<TechnologyRow[]>(() =>
    this.technologyPick()
      .filter(row => row.group === 'application')
      .filter(row => row.checked || this.technologyReasons()[row.id] == null)
      .sort((a, b) => TECHNOLOGY_KIND_ORDER.indexOf(a.kind) - TECHNOLOGY_KIND_ORDER.indexOf(b.kind))
      .map(row => this.technologyRowView(row)),
  );
  /**
   * The web stacks a technology row offers as chips: the platform's own, minus what the pick rules block
   * for the current selection and what the platform does not offer, so nothing invalid can be ticked.
   * The chips only show while the row's technology is picked. The stack already chosen stays drawn even
   * when the platform stops offering it or the pick rules block it, so the author sees what the pick
   * carries and can change it ({@link chosenStackNotice} says why); the store already forgets a chosen
   * stack the modality does not admit.
   */
  readonly stackChoices = computed<Readonly<Record<string, readonly WebStackOption[]>>>(() => {
    const blocks = this.form.selection.stackBlocks();
    const chosen = this.form.selection.chosenStackId();
    const byTechnology: Record<string, WebStackOption[]> = {};
    for (const stack of this.form.selection.offeredStacks()) {
      if (stack.id !== chosen && (!stack.available || blocks[stack.id] != null)) continue;
      (byTechnology[stack.technologyId] ??= []).push(stack);
    }
    return byTechnology;
  });
  /**
   * The chosen stack while it no longer fits: the platform stopped offering it, or the pick rules block
   * it. It names the row it belongs to and says, in words, which stack it is and why, so its chip is
   * never the only sign that it must be changed. Null while the chosen stack still fits, or with none.
   */
  readonly chosenStackNotice = computed<{
    readonly technologyId: string;
    readonly text: string;
  } | null>(() => {
    this.i18n.lang();
    const id = this.form.selection.chosenStackId();
    const stack = this.form.selection.offeredStacks().find(option => option.id === id);
    if (!stack) return null;
    const name = stackFullNameOf(this.i18n, stack);
    if (!stack.available) {
      return {
        technologyId: stack.technologyId,
        text: this.i18n.t('webStackChips.chosenUnavailable', {
          name,
          reason: stackUnavailableReasonOf(this.i18n, stack),
        }),
      };
    }
    const block = this.form.selection.stackBlocks()[stack.id];
    if (block == null) return null;
    return {
      technologyId: stack.technologyId,
      text: this.i18n.t('webStackChips.chosenBlocked', {
        name,
        reason: stackCompatibilityReasonOf(this.i18n, stack, block),
      }),
    };
  });
  /**
   * The database the chosen stack carries and the stack's name: the row that stands for that database is
   * drawn ticked and cannot be unticked while the stack is chosen.
   */
  private readonly pinnedDatabase = computed<{
    readonly kind: StackDatabase;
    readonly stack: string;
  } | null>(() => {
    this.i18n.lang();
    const id = this.form.selection.chosenStackId();
    const stack =
      id == null ? undefined : this.form.selection.stackOptions().find(s => s.id === id);
    const kind = stackCarriedDatabase(stack);
    return stack && kind ? { kind, stack: stackFullNameOf(this.i18n, stack) } : null;
  });
  /** Value of the row whose reason the live line reads out: the last one the user reached. */
  private readonly reasonRow = signal<string | null>(null);
  /** The reason of the last row the user reached, in a polite live region under the rows. */
  readonly technologyFeedback = computed(() => {
    const value = this.reasonRow();
    if (value == null) return '';
    const rows = [...this.technologyRows(), ...this.queryRows()];
    return rows.find(row => row.value === value)?.reason ?? '';
  });
  /** SQL alone asked from a modality that does not take it: the question waits for an answer. */
  readonly sqlConfirmOpen = signal(false);
  /** The database of the pick: SQL, which next to Java is the H2 persistence of the project. */
  readonly queryRows = computed<TechnologyRow[]>(() =>
    this.technologyPick()
      .filter(row => row.group === 'database')
      .map(row => this.technologyRowView(row)),
  );
  /**
   * How one row reads: the name, what it runs as and what it is for. The SQL row next to Java is
   * named and described as the H2 database, so the change is never silent.
   */
  private technologyRowView(row: TechnologyPickRow): TechnologyRow {
    this.i18n.lang();
    const option = this.form.selection.options().find(entry => entry.id === row.id);
    const label = row.persistence
      ? this.i18n.t('technologySelector.h2Name')
      : row.kind === 'neutral'
        ? this.i18n.t('technologySelector.sqlName')
        : (option?.name ?? row.id);
    const inline =
      this.form.selection.singleTechnology() &&
      !this.form.selection.notStandaloneIds().includes(row.id);
    const blockedByModality =
      this.form.selection.notStandaloneIds().includes(row.id) && !row.checked;
    const blocked = this.form.selection.technologyBlocks()[row.toggleId] ?? null;
    // The database the chosen stack carries stays ticked and cannot be unticked: the stack brings it.
    // The H2 row is the persistence of the project; the SQLite one is the SQL row, which stays a
    // presentation of what the stack already carries and never enters the selection.
    const pinned = this.pinnedDatabase();
    const pinnedHere =
      pinned != null &&
      !inline &&
      ((pinned.kind === 'h2' && row.persistence) ||
        (pinned.kind === 'sqlite' && row.kind === 'neutral'))
        ? pinned
        : null;
    const pins = pinnedHere != null;
    const disabled = pins || blockedByModality || blocked != null || row.state !== 'available';
    const shownLabel =
      pinnedHere?.kind === 'sqlite' ? this.i18n.t('technologySelector.sqliteName') : label;
    const shownKind: TechnologyKind = pins ? 'persistence' : row.kind;
    const inlineTexts = 'challengeNodeCreate.content.practical.inlineTechnologies.';
    const inlineKey = this.i18n.has(inlineTexts + row.id)
      ? inlineTexts + row.id
      : inlineTexts + 'default';
    const descriptionKey = row.persistence
      ? 'technologySelector.h2Description'
      : inline
        ? inlineKey
        : 'challengeNodeCreate.content.practical.technologies.' + row.id;
    return {
      value: row.id,
      toggleId: row.toggleId,
      iconId: row.iconId,
      label: shownLabel,
      kind: shownKind,
      kindLabel: this.i18n.t(
        inline ? 'technologySelector.role.INLINE' : 'technologySelector.kind.' + shownKind,
      ),
      inline,
      description: this.i18n.has(descriptionKey) ? this.i18n.t(descriptionKey) : '',
      reason: pinnedHere
        ? this.i18n.t('technologySelector.pinnedByStack', { stack: pinnedHere.stack })
        : blockedByModality
          ? ''
          : row.state !== 'available'
            ? this.technologyRowReason(row)
            : blocked != null
              ? this.blockReason(blocked)
              : '',
      picked: row.checked || pins,
      disabled,
      radio: [{ value: row.id, label: shownLabel, disabled }],
    };
  }
  /** Why the current pick leaves no room for the row, in words; empty when it does not. */
  private blockReason(code: TechnologyBlockCode): string {
    const key = `technologySelector.blocks.${code}`;
    return this.i18n.has(key) ? this.i18n.t(key) : '';
  }
  /** Why a row cannot be picked, in words; empty when it can or when the modality already said it. */
  private technologyRowReason(row: TechnologyPickRow): string {
    switch (row.state) {
      case 'exclusive':
        return this.i18n.t('technologySelector.sqlExclusive');
      case 'needs-java':
        return this.i18n.t(
          row.kind === 'persistence'
            ? 'technologySelector.h2NeedsJava'
            : 'technologySelector.sqlNeedsJava',
        );
      case 'not-offered':
        return this.i18n.t('technologySelector.notOffered');
      case 'unavailable':
        return row.reason
          ? this.i18n.t('technologySelector.unavailableWithReason', { reason: row.reason })
          : this.i18n.t('technologySelector.unavailable');
      default:
        return '';
    }
  }
  /**
   * The teacher kept the agentic tutor for this modality from the warning, so it is not shown again
   * until the modality changes.
   */
  private readonly agenticTutorKept = signal(false);

  /**
   * The modality whose exercise the agentic tutor would solve when a student asks it to, so the
   * content step warns about it and recommends the Socratic or assisted tutor: bug fixing (it fixes
   * the bug) and refactoring (it rewrites the code). Null when there is nothing to warn about: the
   * teacher kept the agentic tutor, the course hides the AI, the challenge can no longer change its
   * rules, it does not use the AI, or its tutor is not the agentic one.
   */
  readonly agenticTutorWarning = computed<AgenticTutorModality | null>(() => {
    if (this.agenticTutorKept() || this.aiHidden() || this.challengeLocked()) return null;
    if (this.form.type() !== 'PRACTICAL' || !this.form.settings().llmAllowed) return null;
    if (this.challengeTutor() !== 'AGENT') return null;
    const modality = this.form.practicalType();
    return AGENTIC_TUTOR_MODALITIES.find(candidate => candidate === modality) ?? null;
  });

  /** The title and text of the agentic tutor warning, worded for its modality; null while hidden. */
  readonly agenticTutorTexts = computed<{ title: string; body: string } | null>(() => {
    this.i18n.lang();
    const modality = this.agenticTutorWarning();
    if (modality === null) return null;
    const prefix = `challengeNodeCreate.content.agenticTutor.${AGENTIC_TUTOR_TEXTS[modality]}`;
    return { title: this.i18n.t(`${prefix}.title`), body: this.i18n.t(`${prefix}.body`) };
  });

  /**
   * «Armar en el editor» waits for the teacher to answer the agentic tutor warning, by switching the
   * tutor or keeping the agentic one, so the challenge is never built without that decision. The
   * footer says why the button is off.
   */
  readonly agenticTutorPending = computed(
    () => this.step() === 'content' && this.nextGenerates() && this.agenticTutorWarning() !== null,
  );

  /**
   * The modality select: picks the modality and lets the agentic tutor warning show again for the
   * new one.
   *
   * @param value the modality the teacher chose
   */
  chooseModality(value: string): void {
    if (value !== this.form.practicalType()) this.agenticTutorKept.set(false);
    this.form.chooseModality(value);
  }

  /**
   * Switches the challenge's tutor from the agentic tutor warning, without leaving the step: the
   * «Reglas» step shows the new tutor when the teacher goes back to it. A toast says what changed,
   * and the focus goes back to the modality select, since the warning that held it disappears.
   *
   * @param tutorMode the tutor the teacher picked instead of the agentic one
   */
  useRecommendedTutor(tutorMode: Exclude<AiTutorMode, 'AGENT'>): void {
    this.form.settings.update(settings => ({ ...settings, tutorMode }));
    this.toast.success(
      this.i18n.t('challengeNodeCreate.content.agenticTutor.changed', {
        tutor: this.i18n.t(`challengeCreate.rules.tutorMode.${tutorMode}`),
      }),
    );
    this.focusModality();
  }

  /** Keeps the agentic tutor from the warning, which stays hidden for this modality. */
  keepAgenticTutor(): void {
    this.agenticTutorKept.set(true);
    this.focusModality();
  }

  private focusModality(): void {
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>(
            '#cnModality button, #cnModality [role="combobox"], #cnModality select',
          )
          ?.focus(),
      { injector: this.injector },
    );
  }

  /** What the chosen modality asks of the teacher, under its select; empty when nothing to add. */
  readonly modalityHint = computed(() => {
    this.i18n.lang();
    const key = 'challengeNodeCreate.content.practical.modalities.' + this.form.practicalType();
    return this.i18n.has(key) ? this.i18n.t(key) : '';
  });
  /**
   * The technologies the challenge is made of, one row each: the name the catalog gives it, the
   * icon of its row and what it runs as. Same data the joined line carried, laid out to read.
   */
  readonly technologySummary = computed<readonly TechnologySummaryRow[]>(() => {
    this.i18n.lang();
    const result = this.form.selection.resolved() ? this.form.selection.result() : undefined;
    // A single-language challenge is never run: its file is solved in the browser, whatever role
    // the resolver names for the language.
    const inline = this.form.selection.singleTechnology();
    return (result?.components ?? []).map(component => {
      const role = `technologySelector.role.${inline ? 'INLINE' : component.role}`;
      const picked = this.technologyPick().find(row => row.id === component.technology);
      return {
        id: component.technology,
        iconId: picked?.iconId ?? component.technology,
        name: this.technologyName(component.technology),
        role: this.i18n.has(role) ? this.i18n.t(role) : component.role,
      };
    });
  });
  /** Whether the summary lists technologies, waits for the resolver or has none to show. */
  readonly technologySummaryState = computed<'ready' | 'pending' | 'empty'>(() => {
    if (this.technologySummary().length) return 'ready';
    return this.form.selection.selection().length ? 'pending' : 'empty';
  });
  /** How the challenge is left once generated: the one line that is not about a technology. */
  readonly generateOutcome = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    return [
      {
        label: this.i18n.t('challengeNodeCreate.content.practical.starts'),
        value: this.i18n.t('challengeNodeCreate.content.practical.startsDraft'),
      },
    ];
  });
  /** What the technologies mean, in the help beside their label instead of on the card. */
  readonly technologyHelp = computed(() => {
    this.i18n.lang();
    return [
      this.i18n.t(
        this.form.selection.singleTechnology()
          ? 'technologySelector.singleHint'
          : 'technologySelector.hint',
      ),
      this.i18n.t('technologySelector.group.queryHint'),
    ];
  });
  /** The state of the pick in a few words, at the end of the technologies' label. */
  readonly technologyStatus = computed<{ tone: GenericStatusTone; text: string }>(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(key);
    const selection = this.form.selection;
    if (selection.selection().length === 0) {
      return { tone: 'warning', text: t('challengeNodeCreate.content.practical.missing') };
    }
    if (selection.resolved()) {
      return { tone: 'success', text: t('challengeNodeCreate.content.practical.resolved') };
    }
    const state = selection.state();
    if (state === 'loading') return { tone: 'info', text: t('technologySelector.summary.loading') };
    if (state === 'error') return { tone: 'danger', text: t('technologySelector.summary.failed') };
    if (selection.questions().length > 0) {
      return { tone: 'warning', text: t('technologySelector.summary.needsTitle') };
    }
    const answer = selection.result();
    const key = `technologySelector.unsupported.${answer?.unsupportedReason ?? 'generic'}`;
    return {
      tone: 'danger',
      text: this.i18n.has(key) ? t(key) : t('technologySelector.unsupported.generic'),
    };
  });
  /** The functions a standalone JavaScript pick can run as, as the backend offers them. */
  readonly functionOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const offered = this.form.selection
      .questions()
      .find(question => question.id === EXECUTION_FUNCTION_QUESTION)?.options;
    // Always on screen; it only answers once a standalone language is picked, and a half already
    // taken by another technology cannot be chosen.
    const javascript = this.technologyRows().some(row => row.kind === 'dual' && row.picked);
    const blocked = this.form.selection.functionBlocks();
    return (offered?.length ? offered : ['BACKEND', 'FRONTEND'])
      .filter(isExecutionFunction)
      .map(value => ({
        value,
        label: this.i18n.t(`technologySelector.kind.${value.toLowerCase()}`),
        disabled: !javascript || blocked.includes(value) || this.saving() || this.challengeLocked(),
      }));
  });
  /** The function chosen, or the backend's own answer while there is none. */
  readonly shownFunction = computed(
    () =>
      this.form.selection.chosenFunction() ?? this.form.selection.result()?.executionFunction ?? '',
  );
  /**
   * Whether the function control can be offered at all. Both halves taken means the language fits
   * nowhere in this composition, so the control would be dead: the row keeps its badge instead.
   * A language picked alone gets it only while the backend asks the question or resolved with a function
   * (standalone JavaScript): TypeScript alone resolves as it is, and the backend refuses a function sent
   * with it, so its row keeps the badge.
   * Once the author has answered, the control stays while the backend judges that answer. A new request drops
   * the previous resolution, so asking alone would unmount the control, and the focus with it, until the reply
   * arrives, and for good if the request fails.
   * The store reads a function as chosen only for a standalone JavaScript pick, so a function kept from
   * an old draft of a TypeScript pick never counts here and never brings the control back.
   */
  readonly offersFunctionChoice = computed(() => {
    const selection = this.form.selection;
    if (selection.functionBlocks().length >= 2) return false;
    return (
      selection.selection().length !== 1 ||
      selection.asksFunction() ||
      selection.chosenFunction() !== null
    );
  });
  /**
   * Technologies that answer what the backend asked (the backend a frontend needs), each offered
   * as one short action. Any other question is only explained by the state.
   */
  readonly technologyAnswers = computed(() => {
    const selection = this.form.selection;
    if (selection.state() !== 'answered') return [];
    const known = new Set(selection.options().map(option => option.id));
    return selection
      .questions()
      .filter(
        question =>
          question.id !== EXECUTION_FUNCTION_QUESTION &&
          question.options.length > 0 &&
          question.options.every(id => known.has(id)),
      )
      .flatMap(question => question.options);
  });
  /** Technologies offered by the catalog, for its notice. */
  readonly availableTechnologyCount = computed(
    () => this.form.selection.options().filter(option => option.available).length,
  );
  /**
   * Whether «Contenido» offers the web stacks the platform publishes: only the step that prepares
   * a practical challenge written now shows the selector. A challenge solved in a single file runs
   * without a backend, so it has no stack to host, and its content is built in its editor instead.
   */
  readonly offersStacks = computed(
    () =>
      this.step() === 'content' && !this.composesQuiz() && !this.form.selection.singleTechnology(),
  );
  /**
   * «Contenido» of a practical challenge in the wizard, before it is generated: the Figma card
   * (2.10a–c). Once generated, and outside the wizard, the step stays as it was.
   */
  readonly practicalInWizard = computed(
    () => this.rulesInWizard() && !this.composesQuiz() && this.practicalGeneration() === 'idle',
  );
  /** «Elegí al menos una tecnología.», once the teacher tried to build it with none picked. */
  readonly technologyMissing = computed(
    () => this.triedStep() === 'content' && this.form.selection.selection().length === 0,
  );
  /** The state beside the label, only when it says more than the cards (loading, failure, a question). */
  readonly technologyStatusShown = computed(() => {
    const selection = this.form.selection;
    return selection.selection().length > 0 && !selection.resolved();
  });
  /** What each picked technology is for, under the cards (Figma: «Java: el alumno programa…»). */
  readonly pickedTechnologyHints = computed(() =>
    [...this.technologyRows(), ...this.queryRows()]
      .filter(row => row.picked && row.description)
      .map(row => `${row.label}: ${row.description}`),
  );
  /** The backend stack is offered once a technology that has one (Java, C#) is picked. */
  readonly wizardStackShown = computed(
    () =>
      this.offersStacks() &&
      this.form.selection.selection().length > 0 &&
      this.form.selection.offeredStacks().length > 0,
  );
  /** The modality and technologies resolved and a course to prepare the repository in. */
  readonly canGenerate = computed(
    () => this.form.practicalChoiceValid() && !!this.practicalDestination(),
  );
  /** The challenge is being created and its repository prepared, from the footer's action. */
  readonly generating = computed(() => this.saving() && this.target === 'generate');
  /**
   * Whether the footer's action generates the practical challenge instead of advancing: on
   * «Contenido», for a practical challenge, until its editor saved the content. Once
   * the content is saved, the same action advances to the review.
   */
  readonly nextGenerates = computed(
    () =>
      !this.isReadOnly() &&
      this.step() === 'content' &&
      !this.nodeId() &&
      !this.composesQuiz() &&
      !this.contentReady(),
  );
  /** The footer's action: it names the generation while it runs, and goes on otherwise. */
  readonly nextLabelKey = computed(() => {
    if (this.generating()) return 'challengeNodeCreate.content.practical.generating';
    if (this.recoveryIsGuided() && this.step() === 'content') return 'recovery.actions.review';
    if (this.nextGenerates() && this.rulesInWizard()) {
      return 'challengeNodeCreate.content.practicalWizard.buildInEditor';
    }
    return 'common.actions.next';
  });
  /**
   * What to fix on the wizard's theoretical «Contenido», beside «Siguiente», once the teacher tried
   * (Figma 2.8d and 2.8f): an empty quiz always stops a newly authored challenge, even when hidden.
   */
  readonly quizMissingHint = computed(() => {
    this.i18n.lang();
    if (this.step() !== 'content' || this.triedStep() !== 'content') return '';
    if (!this.wizardLayout() || !this.composesQuiz() || this.contentStepValid()) return '';
    // The quiz is fine: what stops the teacher is an audience with nobody in it.
    if (this.contentQuizValid()) return this.i18n.t('challengeAudience.nobodyPicked');
    if (this.contentState() === 'empty') {
      return this.i18n.t('challengeNodeCreate.content.missing.questions');
    }
    // The quiz says what is wrong (a score, but also a random draw), instead of always naming scores.
    return (
      this.composer()?.contentProblem()?.text ??
      this.i18n.t('challengeNodeCreate.content.missing.points')
    );
  });
  /** Why «Contenido» cannot go on yet, once the teacher tried: a practical challenge still to generate or save. */
  readonly contentError = computed(() => {
    this.i18n.lang();
    if (this.triedStep() !== 'content') return '';
    if (this.contentState() === 'unsaved') {
      return this.i18n.t('challengeNodeCreate.content.practical.notSaved');
    }
    return this.contentState() === 'notGenerated'
      ? this.i18n.t('challengeNodeCreate.content.practical.required')
      : '';
  });
  /** The modality and technologies chosen, in words, for the review. */
  readonly reviewPractical = computed(() => {
    this.i18n.lang();
    const picked = this.form.selection.selection();
    const names = this.form.selection
      .options()
      .filter(option => picked.includes(option.id))
      .map(option => option.name);
    return {
      modality: this.form.typeLabel(this.form.practicalType()),
      technologies: names.join(', ') || this.i18n.t('challengeNodeCreate.review.none'),
    };
  });
  /** Whether saving or generating aims at the editor (generate) or at the course (save). */
  private target: 'save' | 'generate' = 'save';
  /** Whether saving writes the quiz too: a theoretical challenge with questions that add up. */
  private readonly savesQuiz = computed(() => this.contentState() === 'configured');
  /** Waiting for the composer to report the save of the quiz it was asked for. */
  private awaitingContent = false;

  // ---- 5. Review: the node as students will meet it, then what the challenge and the node keep.
  /**
   * Whether the review banner names the node: only when the page title does not, as on an edited
   * node, whose title is «Editar nodo». A new one is named once, by the page title.
   */
  readonly reviewShowsName = computed(
    () => this.nodeName() !== '' && this.pageTitle() !== this.nodeName(),
  );
  readonly reviewTypeLabel = computed(() => {
    this.i18n.lang();
    const type = this.existing()?.type ?? this.form.type();
    return type ? this.i18n.t('teacherCatalog.types.' + type) : '';
  });
  readonly reviewDifficultyLabel = computed(() => {
    this.i18n.lang();
    const difficulty = this.existing()?.difficulty ?? this.form.difficulty();
    return this.i18n.t('teacherCatalog.difficulties.' + difficulty);
  });
  /**
   * The figures of the challenge, large: what it takes to pass and the XP it gives. Short labels
   * on one line, each with a line icon, so the three values line up.
   */
  readonly reviewStats = computed<ReviewStat[]>(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(key);
    const settings = this.form.settings();
    const rawRetries = this.form.retries().trim();
    const retries = Number(rawRetries);
    const retriesValue =
      rawRetries !== '' && retries === 0 ? t('challengeNodeCreate.rulesStep.retriesNone') : retries;
    return [
      {
        label: t('challengeNodeCreate.review.statThreshold'),
        value: Number(this.form.approvalThreshold()),
        of: `/ ${settings.maxScore}`,
        icon: 'check',
      },
      ...(this.livesShown() !== 'NONE'
        ? [
            {
              label: t('challengeNodeCreate.review.retries'),
              value: retriesValue,
              icon: 'heart' as const,
            },
          ]
        : []),
      {
        label: t('challengeNodeCreate.review.statXp'),
        value: settings.xp ?? this.defaultXp(),
        icon: 'star',
      },
    ];
  });
  /**
   * The coins it pays, apart from the figures: the kit draws them with their own sprite. Null
   * while the challenge keeps the platform amount, which this page cannot know.
   */
  readonly reviewCoins = computed(() => this.form.settings().coins);
  /** The generated description, as plain text, so the recovery review shows what the AI wrote. */
  readonly reviewDescription = computed(() => descriptionToPlain(this.form.description()).trim());
  /** The rest of the challenge's rules; items and AI show as icons and badges. */
  readonly reviewChallenge = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const t = (key: string, params?: I18nParams): string => this.i18n.t(key, params);
    const settings = this.form.settings();
    // A practical challenge says how it is solved and what it is written in.
    const practical: GenericDataItem[] =
      this.form.type() === 'PRACTICAL'
        ? [
            {
              label: t('challengeNodeCreate.review.modality'),
              value: this.reviewPractical().modality,
            },
            {
              label: t('challengeNodeCreate.review.technologies'),
              value: this.reviewPractical().technologies,
            },
          ]
        : [];
    // A new challenge tells its grading rules here; an existing one lists them in its own scope list.
    const retries = Number.parseInt(this.form.retries(), 10);
    const rules =
      this.source() === 'new' && !this.nodeId()
        ? reviewRuleRows(settings, Number.isNaN(retries) ? null : retries, t)
        : [];
    return [
      ...practical,
      ...(this.recoveryIsGuided() && this.reviewDescription()
        ? [
            {
              label: t('challengeNodeCreate.review.description'),
              value: this.reviewDescription(),
              wide: true,
            },
          ]
        : []),
      { label: t('challengeNodeCreate.review.timeLimit'), value: reviewTimeLimit(settings, t) },
      { key: 'ai', label: t('challengeNodeCreate.review.ai'), value: '-' },
      ...rules,
      // A row of its own, so its items sit side by side and every column keeps its alignment.
      { key: 'items', label: t('challengeNodeCreate.review.items'), value: '-', wide: true },
    ];
  });
  /** Kinds of store items the challenge allows, each with its icon and name. */
  readonly reviewItems = computed<ReviewItem[]>(() => {
    this.i18n.lang();
    const settings = this.form.settings();
    if (!settings.itemsAllowed) return [];
    return this.itemEffects().map(effect => {
      const type = TYPE_OF_EFFECT[effect];
      return {
        kind: KIND_OF_TYPE[type],
        label: this.i18n.t('entityEditor.itemList.types.' + type),
      };
    });
  });
  /** The AI uses the challenge has on: the tutor and the evaluator, each on its own. */
  readonly reviewAi = computed(() => {
    this.i18n.lang();
    const allowed = this.aiPermission() === 'allowed';
    return [
      ...(allowed && this.form.settings().llmAllowed
        ? [this.i18n.t('challengeCreate.rules.aiTutor')]
        : []),
      ...(allowed && this.form.aiEvaluator()
        ? [this.i18n.t('challengeCreate.rules.aiEvaluator')]
        : []),
    ];
  });
  /** Effective AI uses for the wizard review (includes node-level overrides when editing). */
  readonly reviewEffectiveAi = computed(() => {
    if (!this.hasNodeContext()) return this.reviewAi();
    this.i18n.lang();
    const allowed = this.aiPermission() === 'allowed';
    const settings = this.nodeRuleSettings();
    return [
      ...(allowed && settings.llmAllowed ? [this.i18n.t('challengeCreate.rules.aiTutor')] : []),
      ...(allowed && this.effectiveNodeEvaluator()
        ? [this.i18n.t('challengeCreate.rules.aiEvaluator')]
        : []),
    ];
  });
  /** What only this course decides: when and how its students meet the challenge. */
  readonly reviewNode = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const t = (key: string, params?: I18nParams): string => this.i18n.t(key, params);
    const unlock = this.reviewUnlock();
    const lives = this.livesShown();
    const rawNodeTimeLimit = this.nodeTimeLimit().trim();
    const nodeTimeLimitMinutes = rawNodeTimeLimit ? Number(rawNodeTimeLimit) : null;
    const nodeTimeLimitValue = !rawNodeTimeLimit
      ? t('challengeNodeCreate.scope.inherited')
      : Number.isFinite(nodeTimeLimitMinutes) && (nodeTimeLimitMinutes ?? 0) > 0
        ? t('challengeNodeCreate.review.minutes', { count: nodeTimeLimitMinutes! })
        : t('challengeNodeCreate.review.noLimit');
    const nodeAiValue =
      this.nodeAi() === 'inherit'
        ? t('challengeNodeCreate.scope.inherited')
        : this.nodeAi() === 'off'
          ? t('challengeNodeCreate.review.aiOff')
          : this.nodeAiRoles()?.length
            ? this.nodeAiRoles()!
                .map(role => t(`entityEditor.ai.roles.${role}.label`))
                .join(' · ')
            : t('challengeNodeCreate.items.on');
    const nodeEffectsValue =
      this.nodeEffectsInherited() || this.nodeEffectsReset()
        ? t('challengeNodeCreate.scope.inherited')
        : this.nodeEffects().length
          ? this.nodeEffects()
              .map(effect => t('entityEditor.itemList.types.' + TYPE_OF_EFFECT[effect]))
              .join(', ')
          : t('challengeNodeCreate.review.none');
    return [
      ...(this.hasWindow()
        ? [
            {
              label: t('challengeNodeCreate.review.from'),
              value: this.formatDate(this.availableFrom()),
            },
            {
              label: t('challengeNodeCreate.review.to'),
              value: this.formatDate(this.availableUntil()),
            },
          ]
        : [
            {
              label: t('challengeNodeCreate.review.window'),
              value: t('challengeNodeCreate.review.alwaysOpen'),
              wide: true,
            },
          ]),
      {
        key: 'mandatory',
        label: t('challengeNodeCreate.review.mandatory'),
        value: t(
          this.mandatoryEffective()
            ? 'challengeNodeCreate.review.yes'
            : 'challengeNodeCreate.review.no',
        ),
      },
      ...(this.source() !== 'new' || this.nodeId()
        ? [
            {
              label: t('challengeNodeCreate.scope.retries'),
              value: this.nodeRetries() || t('challengeNodeCreate.scope.inherited'),
            },
            {
              label: t('challengeNodeCreate.scope.timeLimit'),
              value: nodeTimeLimitValue,
            },
            {
              label: t('challengeNodeCreate.scope.ai'),
              value: nodeAiValue,
            },
            {
              label: t('entityEditor.allowedItems'),
              value: nodeEffectsValue,
            },
          ]
        : []),
      ...(this.examOn()
        ? [
            {
              key: 'exam',
              label: t('challengeNodeCreate.course.examMode'),
              value: t('challengeNodeCreate.review.yes'),
            },
          ]
        : []),
      {
        label: t('entityEditor.sections.lives'),
        value: t(
          lives === 'NONE'
            ? 'challengeNodeCreate.course.livesNone'
            : lives === 'RECOVERY'
              ? 'challengeNodeCreate.course.livesRecover'
              : 'challengeNodeCreate.course.livesConsume',
        ),
      },
      // Only the groups the rule has: the challenges, the units, or the default unlock.
      ...(unlock.nodes.length
        ? [{ key: 'nodes', label: unlock.nodesLabel, value: '-', wide: true }]
        : []),
      ...(unlock.units.length
        ? [{ key: 'units', label: unlock.unitsLabel, value: '-', wide: true }]
        : []),
      ...(unlock.nodes.length || unlock.units.length
        ? []
        : [
            {
              label: t('challengeNodeCreate.review.prerequisites'),
              value: t('challengeNodeCreate.review.afterPrevious'),
              wide: true,
            },
          ]),
    ];
  });

  /**
   * The unlock rule in words, a group per kind: «when completing the node(s)» and «and the
   * unit(s)», in singular or plural, and «any of» when the student needs only one of them.
   */
  readonly reviewUnlock = computed(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t('challengeNodeCreate.review.' + key);
    const names = (ids: readonly string[]): string[] =>
      ids.map(id => this.prerequisiteById().get(id)?.name ?? id);
    const nodes = names(this.prerequisiteNodeIds());
    const units = names(this.prerequisiteUnitIds());
    const any = this.prerequisiteMode() === 'OR' && nodes.length + units.length > 1;
    const one = (list: readonly string[], single: string, many: string, anyOf: string): string =>
      t(list.length === 1 ? single : any ? anyOf : many);
    return {
      nodes,
      units,
      nodesLabel: one(nodes, 'unlockNode', 'unlockNodes', 'unlockAnyNode'),
      unitsLabel: nodes.length
        ? any
          ? one(units, 'orUnit', 'orAnyUnit', 'orAnyUnit')
          : one(units, 'andUnit', 'andUnits', 'andUnits')
        : one(units, 'unlockUnit', 'unlockUnits', 'unlockAnyUnit'),
    };
  });

  // ---- 5b. The review of the new challenge wizard (Figma 2.9a–d): four blocks, one per step.
  /** «Aprueba 60 · 250 XP» under the node's name in the map preview. */
  readonly reviewMapLine = computed(() =>
    this.i18n.t('challengeNodeCreate.reviewStep.mapLine', {
      threshold: this.form.approvalThreshold(),
      xp: this.form.settings().xp ?? this.defaultXp(),
    }),
  );
  /** The rows of each block of the wizard's review, worded as each step asked for them. */
  readonly reviewBlocks = computed(() => {
    this.i18n.lang();
    const t = (key: string, params?: I18nParams): string => this.i18n.t(key, params);
    const r = (key: string, params?: I18nParams): string =>
      t('challengeNodeCreate.review.' + key, params);
    const s = (key: string, params?: I18nParams): string =>
      t('challengeNodeCreate.reviewStep.' + key, params);
    const yesNo = (value: boolean): string => r(value ? 'yes' : 'no');
    const settings = this.form.settings();
    const practical = this.form.type() === 'PRACTICAL';
    const statement = this.reviewDescription();
    const composer = this.composer();
    const answer = (key: string): string => t('myQuiz.wizard.answer.' + key);
    const from = this.hasWindow() ? localDateTimeToIso(this.availableFrom()) : null;
    const until = this.hasWindow() ? localDateTimeToIso(this.availableUntil()) : null;
    const editing = !!this.nodeId();
    const readOnly = this.isReadOnly();
    const withNode = editing || (readOnly && this.hasNodeContext());
    const challenge: GenericDataItem[] = [
      { label: r('name'), value: this.nodeName() },
      { label: r('type'), value: this.reviewTypeLabel() },
      ...(readOnly && !this.hasNodeContext()
        ? []
        : [{ label: s('icon'), value: this.iconLabel() }]),
      { label: s('statement'), value: statement || s('noStatement') },
    ];
    const effectiveSettings = withNode ? this.nodeRuleSettings() : settings;
    const rawRetries = withNode ? this.effectiveNodeRetries() : this.form.retries();
    const trimmedRetries = rawRetries.trim();
    const effectiveRetries =
      !withNode && trimmedRetries !== '' && Number(trimmedRetries) === 0
        ? t('challengeNodeCreate.rulesStep.retriesNone')
        : rawRetries;
    const effectiveItemsAllowed = withNode ? this.nodeItemsAllowed() : settings.itemsAllowed;
    const effectiveItemsCount = withNode
      ? this.nodeEffectsAvailable().length
      : this.itemEffects().length;
    const rules: GenericDataItem[] = [
      {
        label: r('difficulty'),
        value: s('difficultyXp', {
          difficulty: this.reviewDifficultyLabel(),
          xp: settings.xp ?? this.defaultXp(),
        }),
      },
      {
        label: r('threshold'),
        value: s('thresholdOf', { value: this.form.approvalThreshold(), max: settings.maxScore }),
      },
      ...(readOnly && !this.hasNodeContext()
        ? []
        : [{ label: s('lives'), value: this.livesLabel() }]),
      ...(withNode || this.livesShown() !== 'NONE'
        ? [{ label: r('retries'), value: effectiveRetries }]
        : []),
      { label: r('timeLimit'), value: reviewTimeLimit(effectiveSettings, t) },
      // A course without AI has no AI rule to review (as «Reglas» does not show it).
      ...(this.aiHidden()
        ? []
        : [{ label: r('ai'), value: this.reviewEffectiveAi().join(' · ') || r('aiOff') }]),
      {
        label: r('items'),
        value: effectiveItemsAllowed
          ? r('itemsCount', { count: effectiveItemsCount })
          : s('itemsOff'),
      },
      ...(practical
        ? [
            {
              label: r('rules.grading'),
              value: t(`challengeSettings.options.gradingMode.${settings.gradingMode}`),
            },
          ]
        : [
            {
              label: t('challengeCreate.rules.correctionReleaseLabel'),
              value: t(
                `challengeCreate.rules.correctionRelease.${settings.correctionRelease ?? 'ON_PASS'}`,
              ),
            },
          ]),
    ];
    const course: GenericDataItem[] =
      readOnly && !this.hasNodeContext()
        ? [
            {
              label: t('challengeNodeCreate.courseStep.noNodeContextTitle'),
              value: s('noNodeContext'),
            },
          ]
        : [
            { label: s('opens'), value: from ? this.regional.dateTime(from) : s('opensOnPublish') },
            { label: s('closes'), value: until ? this.regional.dateTime(until) : s('noClose') },
            { label: r('mandatory'), value: yesNo(this.mandatoryEffective()) },
            { label: t('challengeNodeCreate.course.visible'), value: yesNo(this.publishVisible()) },
            {
              label: s('prerequisites'),
              value: this.prerequisiteIds().length ? this.prerequisiteLine() : r('afterPrevious'),
            },
            ...(this.examOn()
              ? [{ label: t('challengeNodeCreate.course.examMode'), value: r('yes') }]
              : []),
          ];
    const content: GenericDataItem[] = practical
      ? (editing && this.source() !== 'replacement') || readOnly
        ? [{ label: r('contentLabel'), value: r('content.generated.detail') }]
        : [
            { label: r('modality'), value: this.reviewPractical().modality },
            { label: r('technologies'), value: this.reviewPractical().technologies },
          ]
      : [
          { label: s('questions'), value: this.reviewContent().detail },
          {
            label: answer('navigation.label'),
            value: answer(
              (composer?.navigation() ?? 'FREE') === 'FREE'
                ? 'navigation.free'
                : 'navigation.forward',
            ),
          },
          {
            label: answer('order.label'),
            value: answer(
              composer?.randomOrder() || composer?.randomDraw() ? 'order.random' : 'order.same',
            ),
          },
        ];
    const blocks: { step: ChallengeNodeStep; rows: GenericDataItem[] }[] = [
      { step: 'challenge', rows: challenge },
      { step: 'rules', rows: rules },
      { step: 'course', rows: course },
      { step: 'content', rows: content },
    ];
    return blocks.filter(block => !this.skipped(block.step));
  });
  /** «Cambiar» on a block of the review: back to its step, which is already reached. */
  change(step: ChallengeNodeStep): void {
    this.goTo(this.wizardSteps().indexOf(step));
  }

  // ---- Saving.
  readonly saving = signal(false);
  /** Navigations the route guard held while a save was running; they settle when it ends. */
  private readonly saveWaiters: (() => void)[] = [];
  private readonly releaseSaveWaiters = effect(() => {
    if (this.saving()) return;
    for (const resolve of this.saveWaiters.splice(0)) resolve();
  });
  readonly pendingTurnOff = signal(false);
  private openingPractical = false;
  /**
   * The practical editor handed the challenge back with its content saved: the page moves on to
   * «Revisión» once its preconditions settle and waits for the teacher to confirm there (see the
   * constructor).
   */
  private readonly finishOnReturn = signal(false);
  readonly errorMessage = signal('');
  /**
   * The failure on screen is the engine refusing the publication because an active grading plan
   * needs `AUTOMATIC` grading. The review then offers the action that resolves it: the rules step
   * is locked for a challenge that already exists, so the mode cannot be changed there.
   */
  readonly gradingPlanModeConflict = signal(false);
  /**
   * Challenge whose publication the engine refused with that code. It is read back by the action
   * that fixes it: `finish()` can publish a challenge that `progress` does not hold (it falls back
   * to the one linked to the node), and there the id would be missing.
   */
  private gradingPlanConflictId = '';
  private readonly progress = signal<Progress>(NOTHING_SAVED);
  /**
   * The publication of this challenge is waiting for its bug-fixing or refactoring baseline (#2951): the
   * review says it is being validated, so the pause does not read as a hang or as a failure.
   */
  readonly validatingBaseline = computed(() => {
    const id = this.progress().challenge?.id;
    return !!id && this.challenges.baselinesWaiting().has(id);
  });
  /** Which step an attempt to continue marked, so its errors show only after the teacher tried. */
  readonly triedStep = signal<ChallengeNodeStep | null>(null);
  readonly submitLabelKey = computed(() => {
    if (this.saving()) return 'common.actions.saving';
    // A challenge generated in «Contenido» is already saved: only a failed save asks to retry.
    if (this.errorMessage() && (this.progress().challenge || this.progress().nodeId)) {
      return 'common.actions.retry';
    }
    if (this.nodeId()) return 'entityEditor.save';
    if (this.source() === 'existing') return 'challengeNodeCreate.actions.addToCourse';
    // Visibility only changes the course node; both choices create a published challenge.
    if (this.rulesInWizard()) {
      return 'challengeNodeCreate.reviewStep.create';
    }
    return 'challengeNodeCreate.actions.save';
  });

  /** Cohort the practical challenge is prepared in: this course, resolved from the teaching list. */
  readonly practicalDestination = computed<TeachingDestination | undefined>(() => {
    if (this.teaching.loading() || this.teaching.error() || !this.teaching.enabled())
      return undefined;
    const cohort = this.teaching.options().cohorts.find(option => option.value === this.cohortId());
    return cohort ? { courseId: cohort.courseId, cohortId: cohort.value } : undefined;
  });

  // ---- Leaving.
  readonly pendingNavigation = signal<{ url: string } | null>(null);
  private leaveConfirmed = false;
  /** What the recovery footer asked for: keep the proposal, change its type or publish it. */
  private recoveryAction: 'draft' | 'draft-change' | 'publish' = 'draft';
  /** La recuperación práctica ya abrió el editor/copiloto una vez en esta visita. */
  private recoveryPracticalOpened = false;
  /**
   * Anything typed, chosen or composed that differs from what the page opened with: a pristine page leaves
   * without asking, and walking through the steps alone is not an edit. An existing node opens with its own
   * challenge, so keeping it is no change.
   */
  private readonly initialNodeEdit = signal<string | null>(null);
  private readonly initialChallengeEdit = signal<string | null>(null);

  private nodeEditState(): string {
    return JSON.stringify({
      icon: this.iconKey(),
      mandatory: this.mandatoryEffective(),
      visible: this.publishVisible(),
      lives: this.livesMode(),
      window: this.hasWindow(),
      from: this.availableFrom(),
      until: this.availableUntil(),
      retries: this.nodeRetries(),
      timeLimit: this.nodeTimeLimit(),
      difficulty: this.nodeDifficulty(),
      ai: this.nodeAi(),
      aiRoles: this.nodeAiRoles(),
      aiRolesReset: this.nodeAiRolesReset(),
      aiInherited: this.nodeAiInherited(),
      aiTutor: this.nodeAiTutor(),
      effects: this.nodeEffects(),
      effectsInherited: this.nodeEffectsInherited(),
      effectsReset: this.nodeEffectsReset(),
      rule: this.ruleDraft(),
      exam: this.examMode(),
    });
  }

  /**
   * Leaving now leaves behind a challenge already created as a draft, without its node (#2736): the
   * confirmation says it stays in the challenge catalog, where it can be edited or archived.
   */
  readonly leaveMessageKey = computed(() =>
    this.progress().challenge && !this.progress().nodeId
      ? 'challengeNodeCreate.leaveDraft'
      : 'challengeForm.unsavedLeave.description',
  );

  /** Challenge type pre-selected by the `?type=` query parameter, if valid. */
  private readonly initialType = computed<ChallengeType>(() => {
    const type = this.type();
    return type === 'PRACTICAL' || type === 'THEORETICAL' ? type : ('' as ChallengeType);
  });

  readonly hasUnsavedChanges = computed(() => {
    if (this.isReadOnly()) return false;
    if (this.progress() !== NOTHING_SAVED || this.composer()?.hasUnsavedComposition() === true) {
      return true;
    }
    if (this.nodeId()) {
      const nodeBaseline = this.initialNodeEdit();
      const challengeBaseline = this.initialChallengeEdit();
      return (
        (nodeBaseline !== null && this.nodeEditState() !== nodeBaseline) ||
        (challengeBaseline !== null && this.challengeSnapshot() !== challengeBaseline) ||
        this.existingId() !== (this.node()?.challengeId ?? '')
      );
    }
    return (
      !!this.form.title().trim() ||
      !!this.form.description().trim() ||
      this.form.type() !== this.initialType() ||
      !this.isDefaultIcon() ||
      this.examMode() ||
      this.existingId() !== ''
    );
  });
  private hydratedNodeId: string | null = null;
  /** Guards auto-save until `ngOnInit` finishes restoring any stored draft. */
  private readonly draftHydrated = signal(false);
  /** Toast id of the restored-draft notice, dismissed on discard, clear or page destroy. */
  private restoredToastId: string | null = null;
  /** Toast id of the rules-reset undo notice, dismissed on undo, clear or page destroy. */
  private rulesResetToastId: string | null = null;
  /** Pending debounce timer for auto-saving the wizard draft to sessionStorage. */
  private draftSaveTimer: ReturnType<typeof setTimeout> | null = null;
  /** Latest draft snapshot queued for debounced persistence to sessionStorage. */
  private pendingDraft: PageDraft | null = null;

  constructor() {
    // A challenge added to a course starts with one attempt: retries are a choice, not a default.
    this.form.retries.set(NEW_CHALLENGE_DEFAULTS.retries);
    // Step 1 starts without a preselected challenge type when creating; edit, recovery and `?type=` set it.
    this.form.type.set('' as ChallengeType);
    effect(() => {
      const cohortId = this.cohortId();
      const roadmapId = this.roadmapId();
      const group = this.group();
      if (!cohortId) return;
      untracked(() => {
        // This route must resolve its `nodeId` against the selected roadmap now. `ensureOpen`
        // only checks the cohort, so a reused route injector can keep an old roadmap snapshot and
        // incorrectly report that a node visible in the map is missing.
        this.store.open(cohortId, roadmapId ?? null);
        if (group) this.store.selectGroup(group);
      });
    });
    effect(() => {
      const node = this.node();
      const hasEditOrViewNode = !!this.nodeId() || this.isReadOnly();
      if (!node || !hasEditOrViewNode || this.hydratedNodeId === node.id) return;
      untracked(() => {
        this.hydratedNodeId = node.id;
        // A node that links a challenge is link-only on every entry (edit, change, resume): the
        // challenge is read from its preview, never mounted in the composer. Only the read-only
        // detail view loads the challenge itself. An exam node keeps its rules step when it is edited
        // as a whole (its time per attempt is configured there); «Cambiar desafío» stays link-only.
        const keepsExamRules = node.type === 'boss' && this.stepStart() !== 'challenge';
        this.source.set(
          node.challengeId && !this.isReadOnly() && !keepsExamRules ? 'existing' : 'new',
        );
        this.existingId.set(node.challengeId ?? this.challengeId() ?? '');
        this.form.type.set(node.type === 'practical-challenge' ? 'PRACTICAL' : 'THEORETICAL');
        this.examMode.set(node.type === 'boss');
        this.iconKey.set(node.iconKey ?? ICON_KEYS[0]);
        this.isMandatory.set(node.isMandatory);
        this.nodeRetries.set(node.allowedRetries === undefined ? '' : String(node.allowedRetries));
        this.nodeTimeLimit.set(node.timeLimitMinutes == null ? '' : String(node.timeLimitMinutes));
        this.nodeDifficulty.set(node.difficulty ?? '');
        this.nodeAi.set(node.usesAi == null ? 'inherit' : node.usesAi ? 'on' : 'off');
        this.nodeAiRoles.set(
          node.aiRoles
            ? this.rolesOf(node.aiRoles, node.type === 'theoretical-challenge')
            : undefined,
        );
        this.nodeAiRolesReset.set(false);
        // A node that uses the AI and has no mode was saved before the modes existed: the tutor.
        this.loadNodeAiTutor(node.usesAi, node.aiMode ?? 'TUTOR', node.agentLevel);
        this.nodeEffects.set([...(node.allowedItemEffects ?? ITEM_EFFECTS)]);
        this.nodeEffectsTouched.set(false);
        this.nodeEffectsReset.set(false);
        this.nodeEffectsInherited.set(node.allowedItemEffects == null);
        this.publishVisible.set(node.available ?? true);
        this.livesMode.set(
          node.livesPolicy === 'RECOVERY'
            ? 'RECOVERY'
            : node.livesPolicy === 'LLM'
              ? 'NONE'
              : 'STANDARD',
        );
        this.hasWindow.set(!!node.availableFrom || !!node.availableUntil);
        this.availableFrom.set(
          node.availableFrom ? dateTimeFieldValue(new Date(node.availableFrom)) : '',
        );
        this.availableUntil.set(
          node.availableUntil ? dateTimeFieldValue(new Date(node.availableUntil)) : '',
        );
        const rule = savedNodeRuleOf(node, this.store.connections());
        this.ruleDraft.set(
          draftFromRule(rule, new Set(this.prerequisiteOptions().elements.map(item => item.id)))
            .draft,
        );
        this.prerequisiteMode.set(rule.op);
        this.prerequisiteIds.set(ruleLeavesTyped(rule, 'node').map(leaf => leaf.id));
        this.savedMinXp.set(rule.minXp);
        this.initialNodeEdit.set(this.nodeEditState());
        this.initialChallengeEdit.set(null);
      });
    });
    effect(() => {
      const id = this.resolvedChallengeId();
      const catalog = this.editCatalog.value();
      const version = this.loadedVersion();
      if (
        !this.needsLoadedChallenge() ||
        !id ||
        this.loadedChallengeId() === id ||
        catalog?.id !== id ||
        !version ||
        (!this.isReadOnly() && this.editOpening.isLoading()) ||
        this.editChallengeFailed()
      )
        return;
      untracked(() => {
        if (this.isReadOnly()) this.existingId.set(id);
        this.form.title.set(version.title);
        this.form.description.set(version.description ?? '');
        this.form.type.set(catalog.type);
        this.form.difficulty.set(version.difficulty);
        this.form.retries.set(String(version.retries));
        this.form.approvalThreshold.set(String(version.approvalThreshold));
        this.form.loadSettings(version.settings);
        this.editSnapshot = this.challengeSnapshot();
        this.initialChallengeEdit.set(this.challengeSnapshot());
        this.loadedChallengeId.set(id);
      });
    });
    // A linked challenge is read from its preview: its definition is shown, never edited here.
    effect(() => {
      const preview = this.existingPreview.value();
      const id = this.existingId();
      if (!this.linkOnly() || !id || preview?.challengeId !== id || this.loadedChallengeId() === id)
        return;
      untracked(() => {
        this.form.title.set(preview.title);
        this.form.description.set(preview.description ?? '');
        this.form.type.set(preview.type);
        this.form.difficulty.set(preview.difficulty);
        this.form.retries.set(String(preview.retries));
        this.form.approvalThreshold.set(String(preview.approvalThreshold));
        this.form.loadSettings(preview.settings ?? CREATE_SETTINGS);
        this.editSnapshot = this.challengeSnapshot();
        this.initialChallengeEdit.set(this.challengeSnapshot());
        this.loadedChallengeId.set(id);
      });
    });
    effect(() => {
      const unit = this.unit();
      if (!unit || this.resumeNodeDraft() !== '1' || this.nodeId() || this.isReadOnly()) return;
      const draft = this.nodeDrafts.take(unit.id);
      if (!draft) return;
      untracked(() => {
        const form = draft.form;
        this.form.title.set(form.title);
        this.form.description.set(form.description);
        this.form.type.set(form.nodeType === 'theoretical-challenge' ? 'THEORETICAL' : 'PRACTICAL');
        if (form.challengeId) {
          this.source.set('existing');
          this.existingId.set(form.challengeId);
        }
        this.isMandatory.set(form.isMandatory);
        this.nodeRetries.set(form.allowedRetries == null ? '' : String(form.allowedRetries));
        this.nodeTimeLimit.set(form.timeLimitMinutes == null ? '' : String(form.timeLimitMinutes));
        this.nodeAi.set(form.usesAi == null ? 'inherit' : form.usesAi ? 'on' : 'off');
        this.nodeAiRoles.set(
          form.aiRoles
            ? this.rolesOf(form.aiRoles, form.nodeType === 'theoretical-challenge')
            : undefined,
        );
        this.loadNodeAiTutor(form.usesAi, form.aiMode, form.agentLevel);
        this.nodeEffects.set([...(form.allowedItemEffects ?? ITEM_EFFECTS)]);
        this.nodeEffectsTouched.set(form.allowedItemEffects != null);
        this.nodeDifficulty.set(form.difficulty ?? '');
        this.publishVisible.set(form.available ?? true);
        this.livesMode.set(
          form.livesPolicy === 'RECOVERY'
            ? 'RECOVERY'
            : form.livesPolicy === 'LLM'
              ? 'NONE'
              : 'STANDARD',
        );
        this.prerequisiteIds.set(form.ruleIds ?? []);
        this.prerequisiteMode.set(form.ruleMode ?? 'AND');
        if (form.iconKey) this.iconKey.set(form.iconKey);
        this.hasWindow.set(!!form.availableFrom || !!form.availableUntil);
        if (form.availableFrom)
          this.availableFrom.set(dateTimeFieldValue(new Date(form.availableFrom)));
        if (form.availableUntil)
          this.availableUntil.set(dateTimeFieldValue(new Date(form.availableUntil)));
      });
    });
    effect(() => {
      const id = this.resolvedChallengeId();
      if (
        (!this.nodeId() && !this.isReadOnly()) ||
        !id ||
        this.form.type() !== 'PRACTICAL' ||
        this.evaluatorSeededFor() === id ||
        !this.savedPlan.hasValue()
      )
        return;
      const plan = this.savedPlan.value();
      const enabled = !!(plan?.candidate ?? plan?.active)?.document.items.some(
        item => item.source === 'NON_DETERMINISTIC',
      );
      untracked(() => {
        this.form.aiEvaluator.set(enabled);
        this.evaluatorInitial = enabled;
        this.evaluatorSeededFor.set(id);
      });
    });
    // The pool of existing challenges is read only by screens that ask for it (never read-only detail).
    effect(() => {
      if (!this.isReadOnly()) untracked(() => this.pool.enable(true));
    });
    effect(() => {
      if (!this.isReadOnly() && this.ownsChallenge() && this.form.type() === 'PRACTICAL') {
        this.teaching.load();
      }
    });
    // The stacks the platform offers are read only by the step that shows them: every other step,
    // a theoretical challenge and a single-file one never pay for that catalog.
    effect(() => {
      if (!this.isReadOnly() && this.offersStacks()) this.form.selection.openStacks();
    });
    // Without the course's AI, nothing about it is offered or saved. Only a terminal answer resets
    // the chips: while the cohort is still loading ('checking') the teacher's choice must survive,
    // and after a failed read ('unknown') nothing is saved anyway (usesAi and llm_allowed both
    // need 'allowed') so keeping the choice lets a retry restore it instead of silently wiping it.
    effect(() => {
      if (!this.nodeId() && !this.isReadOnly() && this.aiHidden()) {
        untracked(() => {
          if (this.form.settings().llmAllowed) {
            this.form.settings.update(s => ({ ...s, llmAllowed: false }));
          }
          if (this.form.aiEvaluator()) this.form.aiEvaluator.set(false);
        });
      }
    });
    effect(() => {
      if (!this.nodeId() && !this.isReadOnly() && !this.form.evaluatorAvailable()) {
        untracked(() => {
          if (this.form.aiEvaluator()) this.form.aiEvaluator.set(false);
        });
      }
    });
    // Handed back with its content saved, the page advances to «Revisión» once it has read the
    // map, the course's AI and the repository, and waits for the teacher to confirm (it never
    // publishes or submits on its own). A repository not ready leaves the page on «Contenido».
    effect(() => {
      if (!this.finishOnReturn() || this.loading() || this.aiPermission() === 'checking') return;
      const generation = this.practicalGeneration();
      if (generation === 'idle' || generation === 'checking') return;
      untracked(() => {
        this.finishOnReturn.set(false);
        if (generation !== 'ready' || !this.unit()) return;
        this.next();
      });
    });
    this.destroyRef.onDestroy(() => {
      this.cancelScheduledDraftSave();
      this.dismissRestoredToast();
      this.dismissRulesResetToast();
    });
    // Persist the new-challenge wizard automatically so reloading steps 1–3 never loses work.
    effect(() => {
      if (
        !this.draftHydrated() ||
        this.nodeId() ||
        this.recoveryIsGuided() ||
        this.leaveConfirmed
      ) {
        return;
      }
      if (!this.hasUnsavedChanges()) {
        untracked(() => {
          this.cancelScheduledDraftSave();
          try {
            sessionStorage.removeItem(this.draftKey());
            sessionStorage.removeItem(this.reloadMarkerKey());
          } catch {
            // Nothing kept: nothing to clear.
          }
        });
        return;
      }
      const draft = this.buildDraft();
      untracked(() => this.scheduleDraftSave(draft));
    });
  }

  /**
   * The `uses_ai` this page may write on the node (and on the authoring context). It is `true` only
   * when the course allows the AI and the teacher turned the tutor or the evaluator on for the
   * challenge created here. In every other case the key is left out so the node inherits: it never
   * sends `false`, because an explicit `false` makes the node win over the challenge and the cohort
   * (an existing challenge never hydrates these chips, so they would always read as off).
   */
  private usesAiToSend(): { usesAi?: true } {
    const chosen =
      this.ownsChallenge() && (this.form.settings().llmAllowed || this.form.aiEvaluator());
    return chosen && this.aiPermission() === 'allowed' ? { usesAi: true } : {};
  }

  /**
   * Handed back by the practical editor: the page opens «Contenido» as the teacher left it or, when
   * the editor saved the content, moves on to «Revisión» so the teacher can review and confirm.
   */
  ngOnInit(): void {
    this.draftHydrated.set(false);
    if (this.isReadOnly()) {
      const challengeId = this.challengeId();
      if (challengeId) this.existingId.set(challengeId);
      return;
    }
    if (!this.permissions.can('authorChallenges')) this.source.set('existing');
    if (this.recoveryOnly() === '1') this.livesMode.set('RECOVERY');
    // The generation starts in `decideRecoveryStart`, once the job's state is known.
    if (this.recoveryJobId()) this.recoveryGenerationReported = false;
    if (this.recoveryIsGuided()) {
      this.form.type.set(this.recoveryType() === 'PRACTICAL' ? 'PRACTICAL' : 'THEORETICAL');
      // The review is where the AI runs: the page opens on «Contenido» and the last step stays
      // locked until the generated questions are added.
      const contentIndex = this.wizardSteps().indexOf('content');
      if (contentIndex > 0) {
        this.reached.update(reached => Math.max(reached, contentIndex));
        this.step.set('content');
      }
    }
    const initialType = this.initialType();
    if (initialType) this.form.type.set(initialType);
    const prerequisiteId = this.prerequisiteId();
    if (prerequisiteId) this.prerequisiteIds.set([prerequisiteId]);
    if (this.nodeId() && this.resume() === RESUME_CONTENT) {
      this.step.set('content');
      this.draftHydrated.set(true);
      return;
    }
    if (this.nodeId() && this.stepStart() === 'challenge') this.step.set('challenge');
    if (this.nodeId()) {
      this.draftHydrated.set(true);
      return;
    }
    const resumesContent = this.resume() === RESUME_CONTENT;
    if (!resumesContent && this.recoveryIsGuided()) {
      this.draftHydrated.set(true);
      return;
    }
    const draft = this.readDraft();
    if (!draft) {
      this.draftHydrated.set(true);
      return;
    }
    if (resumesContent) {
      this.clearReloadMarker();
      this.restoreDraft(draft, 'content');
      const challenge = this.progress().challenge;
      if (challenge) {
        const handBackSaved = this.takeSavedHandBack(challenge.id);
        // The editor also leaves a tab marker: a browser back or a reload has no history state.
        const saved = handBackSaved || isPracticalContentSaved(challenge.id);
        if (saved) {
          // Kept in the draft: a reload of «Contenido» must not lose that the editor saved it.
          this.progress.update(progress => ({ ...progress, contentSaved: true }));
          this.writeDraft();
        }
        this.finishOnReturn.set(handBackSaved);
      }
      this.checkPracticalGeneration();
      this.draftHydrated.set(true);
      return;
    }
    if (!this.consumeReloadMarker()) {
      this.clearDraft();
      this.draftHydrated.set(true);
      return;
    }
    this.restoreDraft(draft, draft.step ?? 'challenge');
    const challenge = this.progress().challenge;
    if (challenge) {
      if (!this.progress().contentSaved && isPracticalContentSaved(challenge.id)) {
        this.progress.update(progress => ({ ...progress, contentSaved: true }));
        this.writeDraft();
      }
      if (challenge.type === 'PRACTICAL') this.checkPracticalGeneration();
    }
    this.showRestoredDraftNotice();
    this.draftHydrated.set(true);
  }

  /**
   * Whether the editor handed the challenge back with its content saved. The hand-back leaves the
   * history state, so a reload or a later visit reopens «Contenido» as usual.
   * @param challengeId the challenge this page generated
   * @returns true when the editor saved it
   */
  private takeSavedHandBack(challengeId: string): boolean {
    const state = this.location.getState();
    if (typeof state !== 'object' || state === null || !(CREATED_CHALLENGE_STATE_KEY in state)) {
      return false;
    }
    const { [CREATED_CHALLENGE_STATE_KEY]: _handBack, ...rest } = state as Record<string, unknown>;
    this.location.replaceState(this.location.path(true), '', rest);
    return handsBackSavedContent(state, challengeId);
  }

  // ---- 4b. Generating the practical challenge in its editor, and coming back.
  /**
   * Generates the practical challenge: saves it as a draft and prepares its repository (each only
   * once), then opens its editor. The editor hands it back to «Contenido» on this same page.
   */
  generatePractical(): void {
    if (this.isReadOnly() || this.saving() || this.agenticTutorPending()) return;
    const invalid = this.wizardSteps().find(
      step =>
        step !== 'content' && step !== 'review' && !this.skipped(step) && !this.stepValid(step),
    );
    if (invalid) {
      this.show(invalid);
      this.next();
      return;
    }
    // Marks the try, so the wizard says what is missing (Figma 2.10a) instead of a dead button.
    if (this.practicalInWizard()) this.triedStep.set('content');
    if (!this.canGenerate()) return;
    this.errorMessage.set('');
    this.saving.set(true);
    this.target = 'generate';
    this.saveChallenge();
  }

  /** Reads again whether the repository of the generated challenge is ready. */
  checkPracticalGeneration(): void {
    const challenge = this.progress().challenge;
    if (!challenge) return;
    this.practicalGeneration.set('checking');
    this.practicalAuthoring
      .provisioningStatus(challenge.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: answer =>
          this.practicalGeneration.set(
            answer.status === 'READY'
              ? 'ready'
              : answer.status === 'FAILED'
                ? 'failed'
                : 'provisioning',
          ),
        error: () => this.practicalGeneration.set('failed'),
      });
  }

  /** Saves the page and opens the editor of the practical challenge, which comes back here. */
  private openPracticalEditor(): void {
    const challenge = this.progress().challenge;
    if (!challenge) {
      this.fail(this.i18n.t('challengeForm.openFailed'));
      return;
    }
    if (!this.writeDraft()) {
      this.fail(this.i18n.t('challengeNodeCreate.errors.draftFailed'));
      return;
    }
    this.clearReloadMarker();
    const resumeUrl = this.markCurrentEntryForResume();
    const context: ChallengeAuthoringContext = {
      origin: 'course',
      courseCohortId: this.cohortId(),
      ...(this.sectionId() ? { sectionId: this.sectionId() } : {}),
      returnUrl: resumeUrl,
      returnTo: 'content',
      nodeUnitId: this.unit()?.id,
      ...(this.recoveryIsGuided() && this.recoveryPracticalInstruction()
        ? { copilotInstruction: this.recoveryPracticalInstruction() }
        : {}),
      ...this.usesAiToSend(),
    };
    const { commands, queryParams } = challengeAuthoringDestination({
      challenge,
      context,
      practicalType: this.form.practicalType(),
      programmingLanguage: this.form.programmingLanguage(),
      destinationCohortId: this.practicalDestination()?.cohortId,
      aiEvaluator:
        this.aiPermission() === 'allowed' && !this.aiHidden() ? this.form.aiEvaluator() : undefined,
    });
    this.leaveConfirmed = true;
    void this.router
      .navigate(commands, { queryParams })
      .then(navigated => {
        if (!navigated) this.fail(this.i18n.t('challengeForm.openFailed'));
      })
      .catch(() => this.fail(this.i18n.t('challengeForm.openFailed')))
      .finally(() => this.saving.set(false));
  }

  /** This page's own address, asking it to reopen «Contenido» from its draft. */
  private resumeUrl(): string {
    const tree = this.router.parseUrl(this.router.url);
    const { editedChallenge: _edited, ...queryParams } = tree.queryParams;
    const returnUrl = safeReturnUrl(this.returnUrl() ?? null);
    tree.queryParams = {
      ...queryParams,
      ...(returnUrl ? { returnUrl } : {}),
      resume: RESUME_CONTENT,
    };
    return this.router.serializeUrl(tree);
  }

  /**
   * Leaves this page's current history entry asking it to reopen «Contenido», so the browser back
   * from the editor lands on the draft and its saved-content marker instead of the URL that opened
   * the editor.
   * @returns the URL the editor also uses as its return destination
   */
  private markCurrentEntryForResume(): string {
    const resumeUrl = this.resumeUrl();
    this.location.replaceState(resumeUrl, '', this.location.getState());
    return resumeUrl;
  }

  /** Session key of this page's draft: one per course, unit and flow (a recovery has its own). */
  private draftKey(): string {
    const flow = this.recoveryIsGuided()
      ? `recovery-${this.recoveryJobId() ?? this.recoveryType() ?? 'guided'}`
      : 'node';
    return `challenge-node-create:${this.cohortId()}:${this.nodeUnitId() ?? ''}:${flow}`;
  }

  /** Session key flagging that this specific wizard route unloaded via browser reload. */
  private reloadMarkerKey(): string {
    return `${this.draftKey()}:reload`;
  }

  /** Removes any route-scoped reload marker left by a cancelled `beforeunload`. */
  private clearReloadMarker(): void {
    try {
      sessionStorage.removeItem(this.reloadMarkerKey());
    } catch {
      // Ignore storage errors when clearing the reload marker.
    }
  }

  /**
   * Consumes the route-scoped reload marker written during `beforeunload`.
   * Returns `true` only when this wizard route itself was reloaded, preventing
   * an unrelated F5 elsewhere in the SPA from reviving a stale draft.
   */
  protected consumeReloadMarker(): boolean {
    try {
      const key = this.reloadMarkerKey();
      const raw = sessionStorage.getItem(key);
      sessionStorage.removeItem(key);
      return raw === '1';
    } catch {
      return false;
    }
  }

  /** Captures the current wizard state into a serializable draft snapshot. */
  private buildDraft(): PageDraft {
    return {
      title: this.form.title(),
      description: this.form.description(),
      type: this.form.type(),
      difficulty: this.form.difficulty(),
      retries: this.form.retries(),
      approvalThreshold: this.form.approvalThreshold(),
      settings: this.form.settings(),
      practicalType: this.form.practicalType(),
      aiEvaluator: this.form.aiEvaluator(),
      ...(this.form.ideTutorial() ? { ideTutorial: true } : {}),
      technologies: this.form.selection.selection(),
      executionFunction: this.form.selection.chosenFunction(),
      stackId: this.form.selection.chosenStackId(),
      iconKey: this.iconKey(),
      hasWindow: this.hasWindow(),
      availableFrom: this.availableFrom(),
      availableUntil: this.availableUntil(),
      isMandatory: this.isMandatory(),
      publishVisible: this.publishVisible(),
      livesMode: this.livesMode(),
      prerequisiteIds: this.prerequisiteIds(),
      prerequisiteMode: this.prerequisiteMode(),
      examMode: this.examMode(),
      lastItemEffects: this.lastItemEffects,
      reached: this.reached(),
      progress: this.progress(),
      openedAt: this.openedAt(),
      step: this.step(),
      prerequisitesWanted: this.prerequisitesWanted(),
      source: this.source(),
      existingId: this.existingId(),
    };
  }

  private persistDraft(draft: PageDraft): boolean {
    try {
      sessionStorage.setItem(this.draftKey(), JSON.stringify(draft));
      return true;
    } catch {
      return false;
    }
  }

  private scheduleDraftSave(draft: PageDraft): void {
    this.pendingDraft = draft;
    if (this.draftSaveTimer !== null) {
      clearTimeout(this.draftSaveTimer);
    }
    this.draftSaveTimer = setTimeout(() => {
      this.draftSaveTimer = null;
      const toSave = this.pendingDraft;
      this.pendingDraft = null;
      if (!toSave || this.leaveConfirmed) return;
      this.persistDraft(toSave);
    }, DRAFT_AUTOSAVE_DEBOUNCE_MS);
  }

  private cancelScheduledDraftSave(): void {
    if (this.draftSaveTimer !== null) {
      clearTimeout(this.draftSaveTimer);
      this.draftSaveTimer = null;
    }
    this.pendingDraft = null;
  }

  /** Keeps the whole page in the browser session; false when the browser refuses to. */
  private writeDraft(): boolean {
    this.cancelScheduledDraftSave();
    return this.persistDraft(this.buildDraft());
  }

  private readDraft(): PageDraft | null {
    try {
      const raw = sessionStorage.getItem(this.draftKey());
      if (!raw) return null;
      const parsed: unknown = JSON.parse(raw);
      return typeof parsed === 'object' && parsed !== null && !Array.isArray(parsed)
        ? (parsed as PageDraft)
        : null;
    } catch {
      return null;
    }
  }

  private clearDraft(): void {
    this.cancelScheduledDraftSave();
    this.dismissRestoredToast();
    this.dismissRulesResetToast();
    try {
      sessionStorage.removeItem(this.draftKey());
      sessionStorage.removeItem(this.reloadMarkerKey());
    } catch {
      // Nothing kept: nothing to clear.
    }
  }

  private restoreDraft(draft: PageDraft, targetStep?: ChallengeNodeStep): void {
    const createsNode = !this.nodeId() && this.recoveryOnly() !== '1';
    if (createsNode) {
      if (draft.source === 'existing' || !this.permissions.can('authorChallenges')) {
        this.source.set('existing');
        this.existingId.set(draft.existingId ?? '');
      } else if (draft.source === 'new') {
        this.source.set('new');
        this.existingId.set('');
      }
    }
    this.form.title.set(draft.title ?? '');
    this.form.description.set(draft.description ?? '');
    this.form.type.set(draft.type ?? ('' as ChallengeType));
    this.form.difficulty.set(draft.difficulty ?? NEW_CHALLENGE_DEFAULTS.difficulty);
    this.form.retries.set(draft.retries ?? NEW_CHALLENGE_DEFAULTS.retries);
    this.form.approvalThreshold.set(
      draft.approvalThreshold ?? NEW_CHALLENGE_DEFAULTS.approvalThreshold,
    );
    this.form.loadSettings(draft.settings);
    this.form.practicalType.set(
      draft.practicalType ?? PracticalChallengeType.AlgorithmsWithAutomaticTests,
    );
    this.form.aiEvaluator.set(draft.aiEvaluator ?? false);
    this.form.ideTutorialChosen.set(draft.ideTutorial === true);
    this.form.selection.replace(draft.technologies ?? []);
    if (draft.executionFunction) this.form.selection.chooseFunction(draft.executionFunction);
    this.form.selection.chooseStack(draft.stackId ?? null);
    this.iconKey.set(ICON_KEYS.includes(draft.iconKey) ? draft.iconKey : ICON_KEYS[0]);
    if (draft.openedAt) this.openedAt.set(draft.openedAt);
    this.hasWindow.set(draft.hasWindow ?? true);
    if (draft.availableFrom !== undefined) this.availableFrom.set(draft.availableFrom);
    if (draft.availableUntil !== undefined) this.availableUntil.set(draft.availableUntil);
    this.isMandatory.set(draft.isMandatory ?? true);
    this.publishVisible.set(draft.publishVisible ?? true);
    // A draft of a new node saved before recovery nodes became system-managed may still ask for
    // one. A draft of an existing node keeps its policy: the node may not be loaded yet here.
    this.livesMode.set(
      draft.livesMode === 'RECOVERY' && createsNode ? 'STANDARD' : (draft.livesMode ?? 'STANDARD'),
    );
    const prerequisiteIds = draft.prerequisiteIds ?? [];
    this.prerequisiteIds.set(prerequisiteIds);
    this.prerequisiteMode.set(draft.prerequisiteMode === 'OR' ? 'OR' : 'AND');
    this.prerequisitesWanted.set(draft.prerequisitesWanted ?? prerequisiteIds.length > 0);
    this.examMode.set(false);
    this.lastItemEffects = draft.lastItemEffects ?? [];
    // Through the same path as the switch, so a restored exam also empties the node's own items.
    if (draft.examMode) this.setExamMode(true);
    this.progress.set(hasAnyProgress(draft.progress) ? draft.progress : NOTHING_SAVED);
    const steps = this.wizardSteps();
    const requestedStep = targetStep ?? draft.step;
    const nextStep =
      requestedStep && steps.includes(requestedStep) && !this.skipped(requestedStep)
        ? requestedStep
        : 'challenge';
    const nextIndex = Math.max(0, steps.indexOf(nextStep));
    const draftReached = Number.isFinite(draft.reached)
      ? Math.max(0, Math.min(draft.reached, steps.length - 1))
      : 0;
    this.reached.set(Math.max(draftReached, nextIndex));
    this.step.set(nextStep);
  }

  /** Shows a neutral toast letting the teacher keep the restored draft or start over. */
  private showRestoredDraftNotice(): void {
    this.dismissRestoredToast();
    const canDiscardSilently = !hasAnyProgress(this.progress());
    this.restoredToastId = this.toast.show(
      'neutral',
      this.i18n.t('challengeNodeCreate.draftRestored.message'),
      undefined,
      {
        duration: RESTORED_DRAFT_TOAST_DURATION_MS,
        ...(canDiscardSilently
          ? {
              action: {
                label: this.i18n.t('challengeNodeCreate.draftRestored.discard'),
                handler: (): void => this.discardRestoredDraft(),
              },
            }
          : {}),
        dedupeKey: RESTORED_DRAFT_TOAST_KEY,
      },
    );
  }

  private dismissRestoredToast(): void {
    if (!this.restoredToastId) return;
    this.toast.dismiss(this.restoredToastId);
    this.restoredToastId = null;
  }

  /** Discards the restored draft from session storage and resets the wizard to an empty step 1. */
  discardRestoredDraft(): void {
    if (this.saving()) return;
    this.clearDraft();
    this.leaveConfirmed = false;
    this.openingPractical = false;
    this.awaitingContent = false;
    this.pendingNavigation.set(null);
    this.finishOnReturn.set(false);
    this.practicalGeneration.set('idle');
    this.progress.set(NOTHING_SAVED);
    this.errorMessage.set('');
    this.triedStep.set(null);
    this.source.set(this.permissions.can('authorChallenges') ? 'new' : 'existing');
    this.existingId.set('');
    this.loadedChallengeId.set('');
    this.newDraftSnapshot = null;
    this.ruleScope.set('node');
    this.generalEdited.set(false);
    this.form.title.set('');
    this.form.description.set('');
    this.form.type.set(this.initialType());
    this.form.difficulty.set(NEW_CHALLENGE_DEFAULTS.difficulty);
    this.form.retries.set(NEW_CHALLENGE_DEFAULTS.retries);
    this.form.approvalThreshold.set(NEW_CHALLENGE_DEFAULTS.approvalThreshold);
    this.form.loadSettings(CREATE_SETTINGS);
    this.form.practicalType.set(PracticalChallengeType.AlgorithmsWithAutomaticTests);
    this.form.aiEvaluator.set(false);
    this.form.ideTutorialChosen.set(false);
    this.form.hasSubmitted.set(false);
    this.form.refused.set({});
    this.form.pendingType.set(null);
    this.form.selection.replace([]);
    this.form.selection.chooseStack(null);
    this.iconKey.set(ICON_KEYS[0]);
    const now = dateTimeFieldValue();
    this.openedAt.set(now);
    this.hasWindow.set(true);
    this.availableFrom.set(now);
    this.availableUntil.set(dateTimeFieldValue(new Date(), 7));
    this.isMandatory.set(true);
    this.publishVisible.set(true);
    this.livesMode.set('STANDARD');
    this.prerequisiteIds.set([]);
    this.prerequisiteMode.set('AND');
    this.prerequisitesWanted.set(false);
    this.prerequisitesOpen.set(true);
    this.lastPrerequisiteIds = [];
    this.examMode.set(false);
    this.lastItemEffects = [];
    this.reached.set(0);
    this.step.set('challenge');
  }

  /**
   * Turning items off clears them, as the rules card does; turning them on gives them back, or
   * every item when none was chosen (the Motor refuses items without an effect).
   */
  setItemsAllowed(value: string): void {
    if (this.isReadOnly()) return;
    const allowed = value === 'on';
    // An exam allows no items: nothing turns them back on while it is an exam.
    if (allowed && this.examOn()) return;
    this.form.settings.update(settings => {
      if (allowed) {
        const effects = this.lastItemEffects.length
          ? [...this.lastItemEffects]
          : CHALLENGE_ITEM_EFFECTS.map(effect => effect.alias);
        return { ...settings, itemsAllowed: true, allowedItemEffects: effects };
      }
      this.lastItemEffects = settings.allowedItemEffects;
      return { ...settings, itemsAllowed: false, allowedItemEffects: [], maxItemsPerAttempt: null };
    });
  }

  setItemEffects(effects: ItemEffect[]): void {
    if (this.isReadOnly() || this.examOn()) return;
    const aliases = CHALLENGE_ITEM_EFFECTS.filter(effect => effects.includes(effect.wireCode)).map(
      effect => effect.alias,
    );
    this.form.settings.update(settings => ({ ...settings, allowedItemEffects: aliases }));
  }

  setNodeItemEffects(effects: ItemEffect[]): void {
    // An exam allows no items on the node either.
    if (this.isReadOnly() || this.examOn()) return;
    this.nodeEffects.set([...effects]);
    this.nodeEffectsTouched.set(true);
    this.nodeEffectsReset.set(false);
    this.nodeEffectsInherited.set(false);
  }

  setNodeItemsAllowed(value: string): void {
    if (this.isReadOnly()) return;
    if (value === 'off') this.setNodeItemEffects([]);
    else if (this.itemEffects().length > 0)
      this.setNodeItemEffects(
        this.nodeEffectsAvailable().length ? this.nodeEffectsAvailable() : [...ITEM_EFFECTS],
      );
  }

  setNodeRuleSettings(settings: ChallengeSettings): void {
    if (this.isReadOnly()) return;
    const inherited = this.form.settings();
    const inheritedTime = inherited.timeLimitMinutes;
    this.nodeTimeLimit.set(
      settings.timeLimitMinutes === inheritedTime ? '' : String(settings.timeLimitMinutes ?? ''),
    );
    // A locked node keeps its AI options: the backend refuses any change once an attempt started.
    if (this.nodeAiLocked()) return;
    this.nodeAi.set(
      settings.llmAllowed === inherited.llmAllowed ? 'inherit' : settings.llmAllowed ? 'on' : 'off',
    );
    // The card writes the level it was given back: it is the node's own unless it inherits.
    if (!this.nodeAiInherited() && isAiTutorMode(settings.tutorMode)) {
      this.nodeAiTutor.set(settings.tutorMode);
    }
  }

  setNodeRetries(value: string): void {
    if (this.isReadOnly()) return;
    this.nodeRetries.set(value === this.form.retries() ? '' : value);
  }

  setNodeEvaluator(value: boolean): void {
    if (this.isReadOnly() || this.nodeAiLocked()) return;
    // A theoretical challenge has no tutor role to inherit: only the corrector can be turned on.
    const theoretical = this.nodeIsTheoretical();
    const tutor: AiRole[] = theoretical ? [] : ['TUTOR'];
    const current = this.nodeAiRoles();
    const roles = new Set(
      current
        ? this.rolesOf(current, theoretical)
        : this.form.aiEvaluator()
          ? [...tutor, 'CORRECTOR']
          : tutor,
    );
    if (value) roles.add('CORRECTOR');
    else roles.delete('CORRECTOR');
    this.nodeAiRoles.set([...roles] as AiRole[]);
    this.nodeAiRolesReset.set(false);
  }

  /** The roles of a node; a theoretical one never keeps the tutor, which it does not have. */
  private rolesOf(roles: readonly AiRole[], theoretical: boolean): AiRole[] {
    return theoretical ? roles.filter(role => role !== 'TUTOR') : [...roles];
  }

  /**
   * Gives every rule of the node back to its challenge. The AI options are left alone while the
   * node is locked (a student started an attempt): the backend refuses to change them, and the
   * other rules are saved first, so trying would leave the node half changed.
   */
  inheritNodeRules(): void {
    if (this.isReadOnly()) return;
    // Same criterion as `clearRetries`: a saved node without lives needs an explicit 0.
    this.nodeRetries.set(this.livesShown() === 'NONE' && this.nodeId() ? '0' : '');
    this.nodeTimeLimit.set('');
    if (!this.nodeAiLocked()) {
      this.nodeAi.set('inherit');
      this.nodeAiInherited.set(true);
      this.nodeAiTutor.set(null);
      this.nodeAiRoles.set(undefined);
      this.nodeAiRolesReset.set(true);
    }
    if (this.examOn()) {
      this.nodeEffects.set([]);
      this.nodeEffectsTouched.set(true);
      this.nodeEffectsReset.set(false);
      this.nodeEffectsInherited.set(false);
    } else {
      this.nodeEffectsTouched.set(false);
      this.nodeEffectsReset.set(true);
      this.nodeEffectsInherited.set(true);
    }
  }

  toggleAiRole(role: AiRole): void {
    if (this.isReadOnly() || this.nodeAiLocked()) return;
    this.nodeAiRolesReset.set(false);
    this.nodeAiRoles.update(roles =>
      (roles ?? []).includes(role)
        ? (roles ?? []).filter(item => item !== role)
        : [...(roles ?? []), role],
    );
  }

  markRuleOperand(id: string): void {
    if (this.isReadOnly()) return;
    // A recovery node's rule is only emptied: nothing is marked to be grouped.
    if (!this.prerequisitesAllowed()) return;
    this.ruleMarked.update(marked =>
      marked.includes(id) ? marked.filter(item => item !== id) : [...marked, id],
    );
  }
  groupRuleOperands(op: PrerequisiteMode): void {
    if (this.isReadOnly()) return;
    if (!this.prerequisitesAllowed()) return;
    const refs = this.ruleDraft().operands.flatMap<RequirementRef>(operand =>
      !this.ruleMarked().includes(ruleOperandRowId(operand))
        ? []
        : operand.kind === 'leaf'
          ? [{ kind: 'leaf', itemId: operand.itemId }]
          : [{ kind: 'group', groupId: operand.id }],
    );
    this.ruleDraft.update(draft => groupMarkedOperands(draft, refs, op, lastGroupId(draft) + 1));
    this.ruleMarked.set([]);
  }
  removeRuleOperand(id: string): void {
    if (this.isReadOnly()) return;
    const operand = this.ruleDraft().operands.find(item => ruleOperandRowId(item) === id);
    this.ruleDraft.update(draft =>
      operand?.kind === 'group'
        ? dissolveDraftGroup(draft, operand.id)
        : removeDraftLeaf(draft, id),
    );
    this.prerequisiteIds.set(draftLeafIds(this.ruleDraft()));
    this.ruleMarked.set([]);
  }
  togglePrerequisite(id: string): void {
    if (this.isReadOnly()) return;
    // A recovery node may only take out what it still requires, never pick something new.
    if (!this.prerequisitesAllowed() && !this.prerequisiteIds().includes(id)) return;
    if (this.nodeId()) {
      this.ruleDraft.update(draft =>
        draftLeafIds(draft).includes(id) ? removeDraftLeaf(draft, id) : addDraftLeaf(draft, id),
      );
      this.prerequisiteIds.set(draftLeafIds(this.ruleDraft()));
      return;
    }
    this.prerequisiteIds.update(ids =>
      ids.includes(id) ? ids.filter(existing => existing !== id) : [...ids, id],
    );
  }

  setSource(value: string): void {
    if (
      this.saving() ||
      this.isReadOnly() ||
      this.identityLocked() ||
      ((value === 'replacement' || !this.nodeId()) &&
        value !== 'existing' &&
        !this.permissions.can('authorChallenges'))
    )
      return;
    const source: ChallengeSource =
      value === 'existing' ? 'existing' : value === 'replacement' ? 'replacement' : 'new';
    if (source === 'new' && this.nodeId()) this.existingId.set(this.node()?.challengeId ?? '');
    if (source === 'replacement') this.existingId.set('');
    if (source !== 'existing') {
      this.copyStatus.set('idle');
      this.copyDestinationId.set(null);
      this.copiedFromId.set(null);
    }
    this.source.set(source);
    this.nodeCreateAttempted = false;
    this.ruleScope.set('node');
    this.generalEdited.set(false);
    this.triedStep.set(null);
    this.form.hasSubmitted.set(false);
  }

  /** Switches to an existing challenge chosen from the drawer and applies its type. */
  useExisting(id: string): void {
    if (this.isReadOnly() || this.identityLocked()) return;
    if (this.source() === 'new') {
      const settings = this.form.settings();
      this.newDraftSnapshot = {
        title: this.form.title(),
        description: this.form.description(),
        type: this.form.type(),
        difficulty: this.form.difficulty(),
        retries: this.form.retries(),
        approvalThreshold: this.form.approvalThreshold(),
        settings: { ...settings, allowedItemEffects: [...settings.allowedItemEffects] },
      };
    }
    this.setSource('existing');
    this.chooseExisting(id);
    if (!this.nodeId() && this.loadedChallengeId() !== id) {
      const challenge = this.poolItems().find(item => item.challengeId === id);
      this.form.title.set(challenge?.title ?? '');
      this.form.description.set('');
    }
  }

  /**
   * Returns to creating a new challenge, restoring the saved draft snapshot or resetting to the
   * page's empty defaults when no snapshot was recorded.
   */
  createNew(): void {
    if (this.isReadOnly() || this.identityLocked() || !this.permissions.can('authorChallenges'))
      return;
    this.setSource('new');
    const draft = this.newDraftSnapshot;
    this.form.title.set(draft?.title ?? '');
    this.form.description.set(draft?.description ?? '');
    this.form.type.set(draft?.type ?? ('' as ChallengeType));
    this.form.difficulty.set(draft?.difficulty ?? NEW_CHALLENGE_DEFAULTS.difficulty);
    this.form.retries.set(draft?.retries ?? NEW_CHALLENGE_DEFAULTS.retries);
    this.form.approvalThreshold.set(
      draft?.approvalThreshold ?? NEW_CHALLENGE_DEFAULTS.approvalThreshold,
    );
    this.form.loadSettings(draft?.settings ?? CREATE_SETTINGS);
    this.newDraftSnapshot = null;
    this.existingId.set('');
    this.loadedChallengeId.set('');
    this.triedStep.set(null);
  }

  /** Starts a replacement without changing the challenge already linked to this node. */
  createReplacement(): void {
    if (this.isReadOnly() || this.identityLocked() || !this.permissions.can('authorChallenges'))
      return;
    this.createNew();
    this.setSource('replacement');
  }

  /** Chooses the existing challenge; once the node is saved with one, it stays. */
  chooseExisting(id: string): void {
    if (this.isReadOnly() || this.saving() || this.identityLocked()) return;
    this.nodeCreateAttempted = false;
    // Another challenge is another copy: the copy of the previous pick is not reused.
    if (id !== this.copiedFromId()) {
      this.copyStatus.set('idle');
      this.copyDestinationId.set(null);
      this.copiedFromId.set(null);
    }
    this.existingId.set(id);
    const challenge = this.poolItems().find(item => item.challengeId === id);
    if (challenge) this.form.type.set(challenge.type);
  }

  setLivesMode(value: string): void {
    if (this.isReadOnly()) return;
    if (value === 'RECOVERY' && !this.recoveryAllowed()) return;
    this.livesMode.set(value === 'NONE' || value === 'RECOVERY' ? value : 'STANDARD');
    if (value === 'NONE') this.clearRetries();
  }

  /** The step before, on the bar's left; the step numbers above jump anywhere already reached. */
  back(): void {
    const steps = this.wizardSteps();
    let index = this.stepIndex() - 1;
    while (index > 0 && this.skipped(steps[index])) index -= 1;
    if (index >= 0) this.show(steps[index]);
  }

  /** A step this challenge does not go through: an existing one skips its rules and content. */
  private skipped(step: ChallengeNodeStep): boolean {
    return this.source() === 'existing' && EXISTING_SKIPS.includes(step);
  }

  /** A radio picked for a single-language modality: the selection replaces the pick with it. */
  pickTechnology(id: string | undefined): void {
    if (id) this.form.selection.toggle(id, true);
  }

  /**
   * Ticks or unticks a row. SQL alone, asked from a modality that does not take it (a project one), is a
   * change of modality, so it asks first instead of ticking something the backend would then refuse.
   */
  toggleTechnologyRow(row: TechnologyRow, checked: boolean): void {
    if (checked && this.movesToSqlQuery(row)) {
      this.sqlConfirmOpen.set(true);
      return;
    }
    this.form.selection.toggle(row.toggleId, checked);
  }

  /** Answer «Cambiar a solo SQL»: the modality becomes the SQL query, SQL is picked and the move is said. */
  confirmSqlAlone(): void {
    this.sqlConfirmOpen.set(false);
    const sql = this.form.selection.options().find(option => option.kind === 'neutral');
    if (!sql) return;
    const from = this.form.practicalType();
    const to = String(PracticalChallengeType.SqlQuery);
    this.form.chooseModality(to);
    this.form.selection.toggle(sql.id, true);
    this.form.selection.typeMoved.set({ from, to });
  }

  /** Answer «Cancelar»: nothing changes. */
  cancelSqlAlone(): void {
    this.sqlConfirmOpen.set(false);
  }

  /** Remembers the row the user reached, so its reason is read out by the live line. */
  noteReason(row: TechnologyRow): void {
    if (row.reason) this.reasonRow.set(row.value);
  }

  /** Whether ticking this row means SQL alone under a modality that does not take SQL. */
  private movesToSqlQuery(row: TechnologyRow): boolean {
    if (row.kind !== 'neutral' || row.picked || this.form.selection.singleTechnology())
      return false;
    const sql = this.form.selection.options().find(option => option.id === row.toggleId);
    return sql != null && disabledReasonOf(sql, this.form.practicalType()) !== null;
  }

  /** Hands the function picked to the selection, which asks the backend again. */
  chooseFunction(value: string): void {
    if (isExecutionFunction(value)) this.form.selection.chooseFunction(value);
  }

  /** Tone of what a technology runs as: the colours the practical editor gives them. */
  kindTone(kind: TechnologyKind): 'danger' | 'primary' | 'secondary' | 'neutral' {
    if (kind === 'backend') return 'danger';
    if (kind === 'frontend') return 'primary';
    return kind === 'dual' ? 'secondary' : 'neutral';
  }

  /** Name of a catalog technology, as its cell shows it. */
  technologyName(id: string): string {
    return this.form.selection.options().find(option => option.id === id)?.name ?? id;
  }

  /** Controls whether the course node is visible to students; new challenges always publish. */
  setPublishVisible(value: boolean): void {
    if (this.isReadOnly()) return;
    this.publishVisible.set(value);
  }

  setPrerequisiteMode(value: string): void {
    if (this.isReadOnly()) return;
    // In remove-only mode the rule is not reshaped, only emptied.
    if (!this.prerequisitesAllowed()) return;
    this.prerequisiteMode.set(value === 'OR' ? 'OR' : 'AND');
    if (this.nodeId())
      this.ruleDraft.update(draft => setDraftOp(draft, 0, this.prerequisiteMode()));
  }

  /** Turning the exam on keeps the prerequisites already chosen, units and nodes alike. */
  setExamMode(on: boolean): void {
    if (this.isReadOnly() || (on && !this.examAvailable())) return;
    const wasOn = this.examOn();
    this.examMode.set(on);
    // An exam takes no life and allows no items; with no life there are no free attempts either.
    if (on && !wasOn) {
      const before = this.form.settings();
      const retriesBefore = { form: this.form.retries(), node: this.nodeRetries() };
      const settingsBefore = {
        itemsAllowed: before.itemsAllowed,
        allowedItemEffects: before.allowedItemEffects,
        maxItemsPerAttempt: before.maxItemsPerAttempt,
        cooldownMinutes: before.cooldownMinutes,
        retryPenaltyPercent: before.retryPenaltyPercent,
        countedAttempt: before.countedAttempt,
      };
      this.setItemsAllowed('off');
      this.clearRetries();
      this.examNodeEffects = {
        retries: retriesBefore,
        settings: settingsBefore,
        effects: this.nodeEffects(),
        inherited: this.nodeEffectsInherited(),
        reset: this.nodeEffectsReset(),
        touched: this.nodeEffectsTouched(),
      };
      this.nodeEffects.set([]);
      this.nodeEffectsTouched.set(true);
      this.nodeEffectsReset.set(false);
      this.nodeEffectsInherited.set(false);
    } else if (!on && wasOn && this.examNodeEffects) {
      const back = this.examNodeEffects;
      this.examNodeEffects = null;
      this.nodeEffects.set(back.effects);
      this.nodeEffectsInherited.set(back.inherited);
      this.nodeEffectsReset.set(back.reset);
      this.nodeEffectsTouched.set(back.touched);
      this.form.retries.set(back.retries.form);
      this.nodeRetries.set(back.retries.node);
      // The challenge's own item switch and attempt rules go back as they were too.
      this.form.settings.update(current => ({ ...current, ...back.settings }));
    }
  }

  /** What the node's own items and attempts were before an exam emptied them, for when the exam is turned off. */
  private examNodeEffects: {
    retries: { form: string; node: string };
    settings: Pick<
      ChallengeSettings,
      | 'itemsAllowed'
      | 'allowedItemEffects'
      | 'maxItemsPerAttempt'
      | 'cooldownMinutes'
      | 'retryPenaltyPercent'
      | 'countedAttempt'
    >;
    effects: ItemEffect[];
    inherited: boolean;
    reset: boolean;
    touched: boolean;
  } | null = null;

  /** «No consume vida» has no attempts without losing one: the value goes back to none. */
  private clearRetries(): void {
    this.form.retries.set('0');
    this.nodeRetries.set(this.nodeId() ? '0' : '');
    this.form.settings.update(s => ({
      ...s,
      cooldownMinutes: 0,
      retryPenaltyPercent: 0,
      countedAttempt: 'BEST',
    }));
  }

  /** «Sin» sends no prerequisite but keeps what was marked; «Con» gives it back and unfolds. */
  setPrerequisitesOn(value: string): void {
    if (this.isReadOnly()) return;
    if (value === 'some') {
      this.prerequisitesWanted.set(true);
      this.prerequisitesOpen.set(true);
      if (this.nodeId()) {
        if (this.ruleDraft().operands.length === 0 && this.lastRuleDraft) {
          this.ruleDraft.set(this.lastRuleDraft);
          this.prerequisiteIds.set(draftLeafIds(this.lastRuleDraft));
        }
        return;
      }
      if (this.prerequisiteIds().length === 0) this.prerequisiteIds.set(this.lastPrerequisiteIds);
      return;
    }
    if (this.nodeId() && this.ruleDraft().operands.length > 0) {
      this.lastRuleDraft = this.ruleDraft();
      this.ruleDraft.update(draft => ({ ...draft, operands: [] }));
      this.ruleMarked.set([]);
    }
    if (this.prerequisiteIds().length > 0) this.lastPrerequisiteIds = this.prerequisiteIds();
    this.prerequisitesWanted.set(false);
    this.prerequisiteIds.set([]);
  }

  /**
   * The wizard has no dates switch (Figma 2.7a): a date typed while the window was off (a draft
   * saved without one) turns it on with only that end set; clearing both ends turns it back off.
   */
  setWindowDate(end: 'from' | 'until', value: string): void {
    if (this.isReadOnly()) return;
    if (!this.hasWindow() && value) {
      this.availableFrom.set('');
      this.availableUntil.set('');
      this.hasWindow.set(true);
    }
    this.setWindowBound(end, value, end === 'from' ? this.opensField() : this.closesField());
    if (!this.availableFrom() && !this.availableUntil()) this.hasWindow.set(false);
  }

  /** Updates one availability bound in the non-wizard course view (edit mode or reused challenge). */
  setEditWindowDate(end: 'from' | 'until', value: string): void {
    this.setWindowBound(
      end,
      value,
      end === 'from' ? this.editOpensField() : this.editClosesField(),
    );
  }

  private setWindowBound(
    end: 'from' | 'until',
    value: string,
    field: GenericDateTimeField | undefined,
  ): void {
    (end === 'from' ? this.availableFrom : this.availableUntil).set(value);
    // TODO(ui-kit#605): GenericDateTimeField.setDate('') clears value without clearing time.
    if (value === '' && field?.date() === '' && field.time() !== '') {
      field.clear();
    }
  }

  setIconKey(value: string): void {
    if (this.isReadOnly()) return;
    const key = ICON_KEYS.find(candidate => candidate === value);
    if (key) this.iconKey.set(key);
  }

  /**
   * Specific summary of what is missing on step 1 after a failed click on «Siguiente»
   * while creating a challenge node.
   */
  readonly step1MissingHint = computed(() => {
    this.i18n.lang();
    if (
      this.nodeId() ||
      this.recoveryIsGuided() ||
      this.step() !== 'challenge' ||
      this.triedStep() !== 'challenge' ||
      this.challengeStepValid()
    ) {
      return '';
    }
    if (this.source() === 'existing' || !this.permissions.can('authorChallenges')) {
      return this.existingConflictInUnit()
        ? this.i18n.t('challengeNodeCreate.errors.nodeNameTaken')
        : this.i18n.t('challengeNodeCreate.missing.existing');
    }
    const missingTitle = !this.form.title().trim();
    const missingType = this.basicsType() === '';
    if (missingTitle && missingType) {
      return this.i18n.t('challengeNodeCreate.missing.titleAndType');
    }
    if (missingTitle) {
      return this.i18n.t('challengeNodeCreate.missing.title');
    }
    if (missingType) {
      return this.i18n.t('challengeNodeCreate.missing.type');
    }
    return this.titleError();
  });

  /**
   * The current step holds values the engine would refuse, so "Next" stays off. Step 1 (when
   * creating) and the content step are left out: their own warning explains what is missing and
   * needs the click to appear.
   */
  readonly nextBlocked = computed(() => {
    if (this.isReadOnly()) return false;
    const current = this.step();
    if (current === 'content' || current === 'review') return false;
    if (current === 'challenge' && !this.nodeId() && !this.recoveryIsGuided()) return false;
    // The wizard's «Reglas» keeps «Siguiente» on and says what to fix beside it (Figma 2.4b).
    if (current === 'rules' && this.rulesInWizard()) return false;
    return !this.stepValid(current);
  });

  /** The pass mark error of the wizard's «Reglas», worded as Figma 2.4b for an out-of-range mark. */
  readonly rulesThresholdError = computed(() => {
    this.i18n.lang();
    const error = this.form.approvalThresholdError();
    const raw = this.form.approvalThreshold().trim();
    if (!error || raw === '') return error;
    const value = Number(raw);
    const max = this.form.settings().maxScore;
    return Number.isInteger(value) && (value < 0 || value > max)
      ? this.i18n.t('challengeNodeCreate.rulesStep.thresholdRange', { max })
      : error;
  });

  /** Field error on the time limit select when an exam lacks a time per attempt. */
  readonly rulesTimeLimitError = computed(() => {
    this.i18n.lang();
    if (this.editChallengeLoading() || !this.examTimeMissing()) return '';
    if (this.rulesInWizard() && this.triedStep() !== 'rules') return '';
    return this.i18n.t('challengeNodeCreate.course.examTimeMissing');
  });

  /** What to fix on the wizard's «Reglas» before going on, beside «Siguiente» (Figma 2.4b). */
  readonly rulesMissingHint = computed(() => {
    this.i18n.lang();
    if (this.step() !== 'rules' || this.triedStep() !== 'rules') return '';
    if (!this.rulesInWizard() || this.rulesStepValid()) return '';
    if (this.form.approvalThresholdError()) {
      return this.i18n.t('challengeNodeCreate.rulesStep.missing.threshold');
    }
    if (this.itemsMissing()) return this.i18n.t('challengeNodeCreate.rulesStep.missing.items');
    if (this.rulesStep()?.timeError()) {
      return this.i18n.t('challengeNodeCreate.rulesStep.missing.time');
    }
    if (this.examTimeMissing())
      return this.i18n.t('challengeNodeCreate.rulesStep.missing.examTime');
    return this.i18n.t('challengeNodeCreate.rulesStep.missing.other');
  });

  /** Jumps to a step the stepper offers (reached and not locked). */
  goTo(index: number): void {
    const target = this.wizardSteps()[index];
    if (!target || (!this.nodeId() && !this.isReadOnly() && index > this.reached())) return;
    this.dismissRestoredToast();
    this.show(target);
  }

  /** Goes on when the current step is valid; otherwise marks its fields and focuses the first. */
  next(): void {
    const current = this.step();
    if (this.isReadOnly()) {
      const steps = this.wizardSteps();
      const index = this.stepIndex() + 1;
      if (index < steps.length) this.show(steps[index]);
      return;
    }
    this.triedStep.set(current);
    if (current === 'challenge') this.form.hasSubmitted.set(true);
    if (!this.stepValid(current)) {
      if (current === 'content') this.warnContentMissing();
      this.focusFirstInvalidField();
      return;
    }
    const steps = this.wizardSteps();
    let index = this.stepIndex() + 1;
    if (index >= steps.length) return;
    while (index < steps.length - 1 && this.skipped(steps[index])) index += 1;
    this.dismissRestoredToast();
    this.reached.update(reached => Math.max(reached, index));
    this.show(steps[index]);
  }

  /**
   * The footer's action. On «Contenido» for a practical challenge written now, the way forward is
   * generating it and opening its editor, which is exactly what the card used to offer beside the
   * summary; any other step or content advances as before.
   */
  advance(): void {
    if (!this.isReadOnly() && this.nextGenerates()) {
      this.generatePractical();
      return;
    }
    this.next();
  }

  /**
   * Saves what is missing, in order, and opens the content editor: the challenge (a draft), its
   * practical workspace, then the node, linked and born not startable. A retry starts from what failed.
   */
  submit(): void {
    if (this.isReadOnly() || this.saving()) return;
    // The content is saved already: only its audience is left to write.
    if (this.audienceFailedFor()) {
      this.retryAudience();
      return;
    }
    const invalid = this.firstInvalidStep();
    if (invalid) {
      this.show(invalid);
      this.next();
      return;
    }
    if (!this.unit()) {
      // Written straight into the message: the pending publication refusal no longer applies, so
      // its action must not travel with this other reason.
      this.gradingPlanModeConflict.set(false);
      this.gradingPlanConflictId = '';
      this.errorMessage.set(this.i18n.t('challengeNodeCreate.errors.unitMissing'));
      return;
    }
    if (this.nodeId()) {
      if (this.blockedEdit()) return;
      this.saveEditedNode();
      return;
    }
    this.errorMessage.set('');
    this.saving.set(true);
    this.target = 'save';
    this.saveChallenge();
  }

  /**
   * Whether the linked challenge has unsaved edits to persist in the Motor. Covers both step 1
   * (title, description, difficulty) and step 2 («General del desafío»), without requiring the
   * teacher to visit the general tab first.
   */
  private shouldUpdateEditedChallenge(): boolean {
    if (!this.permissions.can('authorChallenges') || this.source() === 'replacement') return false;
    if (this.source() === 'existing') {
      return this.generalEdited() && this.challengeSnapshot() !== this.editSnapshot;
    }
    return (
      (this.editSnapshot !== '' || this.generalEdited()) &&
      this.challengeSnapshot() !== this.editSnapshot
    );
  }

  /**
   * Checks, before anything is written, what would stop the edit: a name that clashes, a quiz or
   * a challenge that did not load, or a quiz that does not add up. Shows ONE message and reports
   * true; nothing is saved then. A name clash is told by the title field only, not twice.
   */
  private blockedEdit(): boolean {
    if (this.nodeNameError()) {
      this.show('challenge');
      return true;
    }
    const composer = this.composer();
    // A linked challenge is not read for editing and nothing of its own is saved here: only the
    // node is, so neither its definition nor its quiz has to be loaded.
    const linked = this.linkOnly();
    const general =
      !linked &&
      this.shouldUpdateEditedChallenge() &&
      (this.editChallengeLoading() ||
        this.editChallengeFailed() ||
        this.loadedChallengeId() !== this.existingId() ||
        !this.loadedVersion());
    if (general) {
      this.blockEdit('challenge', this.i18n.t('challengeNodeCreate.errors.editNotLoaded'));
      return true;
    }
    if (!linked && this.form.type() === 'THEORETICAL' && composer?.hasUnsavedComposition()) {
      if (composer.editLoad() !== 'ready') {
        this.blockEdit('content', this.i18n.t('challengeNodeCreate.errors.editNotLoaded'));
        return true;
      }
      const problem = composer.contentProblem();
      if (problem) {
        this.blockEdit('content', problem.text);
        return true;
      }
    }
    return false;
  }

  private blockEdit(step: ChallengeNodeStep, message: string): void {
    this.show(step);
    this.errorMessage.set(message);
  }

  private saveEditedNode(confirmed = false, generalSaved = false): void {
    if (this.isReadOnly()) return;
    const current = this.node();
    const unit = this.unit();
    if (!current || !isEditableActivity(current) || !unit) return;
    if (this.source() === 'replacement' && !this.progress().challenge) {
      this.saving.set(true);
      this.errorMessage.set('');
      this.target = 'save';
      this.saveChallenge();
      return;
    }
    // Asked before the copy: coming back from it saves as confirmed, so the dialog would be skipped.
    if (
      !confirmed &&
      !this.publishVisible() &&
      (current.available ?? true) &&
      this.store.requirersOf(current.id).length
    ) {
      this.pendingTurnOff.set(true);
      return;
    }
    // A linked challenge reaches this course as its copy: the node points at the copy, never the source.
    if (this.needsCopy()) {
      this.copyLinkedChallenge();
      return;
    }
    if (
      !generalSaved &&
      !this.linkOnly() &&
      !!this.nodeId() &&
      this.shouldUpdateEditedChallenge()
    ) {
      const version = this.loadedVersion();
      if (
        !version ||
        this.editChallengeLoading() ||
        this.editChallengeFailed() ||
        this.loadedChallengeId() !== this.existingId()
      ) {
        this.fail(this.i18n.t('challengeNodeCreate.errors.contentFailed'));
        return;
      }
      this.saving.set(true);
      this.errorMessage.set('');
      this.challenges
        .updateChallenge(
          this.existingId(),
          {
            title: this.form.title(),
            description: this.form.description(),
            difficulty: this.form.difficulty(),
            retries: Number(this.form.retries()),
            approvalThreshold: Number(this.form.approvalThreshold()),
            dueDate: version.dueDate ?? null,
            opensAt: this.editOpening.value()?.opensAt ?? null,
            settings: this.form.settings(),
            baseVersion: version.versionNumber,
          },
          { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
        )
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: () => {
            this.editSnapshot = this.challengeSnapshot();
            this.saveEditedNode(confirmed, true);
          },
          error: error =>
            this.fail(this.i18n.t(challengeMutationErrorKey(error, 'challengeForm.errors.create'))),
        });
      return;
    }
    const linkedChallengeId = this.linkedChallengeId();
    const changedChallenge = linkedChallengeId !== current.challengeId;
    const updatedChallenge = generalSaved && this.source() !== 'replacement';
    // A locked node sends no AI field, so saving its other rules never reaches the AI endpoint.
    const aiLocked = this.nodeAiLocked();
    const usesAi = aiLocked ? undefined : this.editedUsesAi();
    const result: EditorResult = {
      title: changedChallenge || updatedChallenge ? this.nodeName() || current.name : current.name,
      description: updatedChallenge
        ? descriptionToPlain(this.form.description()).trim().slice(0, NODE_DESCRIPTION_MAX_LENGTH)
        : (current.description ?? ''),
      nodeType: this.examOn()
        ? 'boss'
        : changedChallenge || (current.type === 'boss' && this.examAvailable())
          ? this.form.type() === 'PRACTICAL'
            ? 'practical-challenge'
            : 'theoretical-challenge'
          : current.type,
      challengeId:
        this.source() === 'replacement'
          ? this.progress().challenge?.id
          : (linkedChallengeId ?? this.existingId()),
      iconKey: this.iconKey(),
      isMandatory: this.mandatoryEffective(),
      livesPolicy: this.livesPolicy(),
      available: this.publishVisible(),
      difficulty:
        updatedChallenge && this.form.difficulty()
          ? toNodeDifficulty(this.form.difficulty())
          : this.nodeDifficulty() || null,
      availableFrom: this.hasWindow() ? localDateTimeToIso(this.availableFrom()) : undefined,
      availableUntil: this.hasWindow() ? localDateTimeToIso(this.availableUntil()) : undefined,
      allowedRetries: this.nodeRetries() === '' ? null : Number(this.nodeRetries()),
      timeLimitMinutes:
        this.nodeTimeLimit() === ''
          ? this.examOn()
            ? this.form.settings().timeLimitMinutes
            : null
          : Number(this.nodeTimeLimit()),
      usesAi,
      // How the AI helps travels with the flag; only a node that uses it carries a mode. Left out
      // when nothing was asked (the course hides the AI), so the node keeps the mode it has.
      ...this.aiFieldsFor(usesAi),
      aiRoles: aiLocked ? undefined : this.nodeAiRolesReset() ? null : this.nodeAiRoles(),
      allowedItemEffects: this.nodeEffectsReset()
        ? null
        : this.nodeEffectsTouched()
          ? this.nodeEffects()
          : undefined,
      ruleIds: [...this.prerequisiteIds()],
      ruleMode: this.ruleDraft().op,
      rule: this.ruleTree(),
    };
    this.saving.set(true);
    this.errorMessage.set('');
    this.store.saveNodeEdit(
      unit.id,
      current,
      { ...editedNodeFromEditor(result, current), replaceBoundaries: true },
      result,
      () => {
        if (this.source() === 'replacement' || changedChallenge || this.linkOnly()) {
          this.finishEditedNode();
        } else if (this.shouldUpdateEditedChallenge() && !generalSaved) {
          this.saveEditedChallenge();
        } else {
          // The quiz is saved on its own: editing only questions never opens the general rules.
          this.saveEditedQuiz();
        }
      },
      error =>
        this.fail(
          this.store.failureMessage(error, this.i18n.t('challengeNodeCreate.errors.nodeFailed')),
        ),
      // The success is said once the whole flow is saved (finishEditedNode), not after this write.
      { inlineError: true, silent: true },
    );
  }

  /**
   * The `uses_ai` of the edited node. A node that inherits the AI stays inheriting; a level of its
   * own only exists on a node that sets the AI itself, so picking one makes the node own the flag.
   */
  private editedUsesAi(): boolean | null | undefined {
    if (this.nodeAi() !== 'inherit') return this.contractSafeUsesAi(this.nodeAi() === 'on');
    return this.nodeAiTutorMode() !== null ? true : null;
  }

  /**
   * A theoretical node has no tutor, so no mode is ever sent for it, and the backend rejects
   * `uses_ai: true` without a valid `ai_mode`. The roadmap store would otherwise fill the gap
   * with the tutor. The contract-safe choice is to never ship `true` for a theoretical node: the
   * flag is left out (unchanged), and `false` or inherit still travel.
   */
  private contractSafeUsesAi<T extends boolean | null | undefined>(usesAi: T): T | undefined {
    return usesAi === true && (this.nodeIsTheoretical() || this.nodeAiUnavailable())
      ? undefined
      : usesAi;
  }

  private contractSafeUsesAiToSend(): { usesAi?: true } {
    return this.contractSafeUsesAi(this.usesAiToSend().usesAi) === undefined
      ? {}
      : this.usesAiToSend();
  }

  /** The mode of a new node: the level of its challenge, for a node that is sent using the AI. */
  private aiModeToSend(): { aiMode?: AiMode; agentLevel?: AgentLevel | null } {
    return this.aiFieldsFor(this.newNodeUsesAi());
  }

  confirmTurnOff(): void {
    if (this.isReadOnly()) return;
    this.pendingTurnOff.set(false);
    this.saveEditedNode(true);
  }

  private saveEditedChallenge(): void {
    if (this.isReadOnly()) return;
    // A linked challenge is not edited here: its definition belongs to its own editor.
    if (this.linkOnly()) {
      this.finishEditedNode();
      return;
    }
    const version = this.loadedVersion();
    const id = this.existingId();
    if (
      this.editChallengeLoading() ||
      this.editChallengeFailed() ||
      this.loadedChallengeId() !== id ||
      !version
    ) {
      this.fail(this.i18n.t('challengeNodeCreate.errors.contentFailed'));
      return;
    }
    if (this.challengeSnapshot() === this.editSnapshot) {
      this.saveEditedQuiz();
      return;
    }
    this.challenges
      .updateChallenge(
        id,
        {
          title: this.form.title(),
          description: this.form.description(),
          difficulty: this.form.difficulty(),
          retries: Number(this.form.retries()),
          approvalThreshold: Number(this.form.approvalThreshold()),
          dueDate: version.dueDate ?? null,
          opensAt: this.editOpening.value()?.opensAt ?? null,
          settings: this.form.settings(),
          baseVersion: version.versionNumber,
        },
        { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.editSnapshot = this.challengeSnapshot();
          this.saveEditedQuiz();
        },
        // The node is saved already: say what stayed and why, once.
        error: error =>
          this.fail(
            this.i18n.t('challengeNodeCreate.errors.editGeneralPartial', {
              reason: this.i18n.t(challengeMutationErrorKey(error, 'challengeForm.errors.create')),
            }),
          ),
      });
  }

  private saveEditedQuiz(): void {
    // A linked challenge keeps its quiz: this page only copies it and configures the node.
    if (this.linkOnly()) {
      this.finishEditedNode();
      return;
    }
    if (
      this.openingPractical ||
      (this.form.type() === 'PRACTICAL' &&
        this.evaluatorSeededFor() === this.existingId() &&
        this.form.aiEvaluator() !== this.evaluatorInitial)
    ) {
      this.openExistingPractical();
      return;
    }
    const composer = this.composer();
    // Nothing of the quiz to write leaves at once, also when the quiz could not load (a node of someone else's challenge).
    if (this.form.type() !== 'THEORETICAL' || !composer?.hasUnsavedComposition()) {
      // The audience is saved on its own: adding a student without touching a question still has
      // to be written, or the picker would say one thing and the backend keep another.
      const challengeId = this.existingId();
      if (
        this.form.type() === 'THEORETICAL' &&
        challengeId &&
        !sameAudience(this.audienceSelection(), this.audiencePersisted())
      ) {
        this.writeAudience(challengeId);
        return;
      }
      this.finishEditedNode();
      return;
    }
    if (composer.editLoad() !== 'ready') {
      this.fail(this.i18n.t('challengeNodeCreate.errors.contentFailed'));
      this.show('content');
      return;
    }
    this.awaitingContent = true;
    composer.save(this.existingId());
  }

  editPracticalContent(): void {
    if (this.isReadOnly() || this.saving()) return;
    // The practical editor of a linked challenge is not opened: the copy and its node already exist.
    if (this.linkOnly()) {
      this.saveEditedNode();
      return;
    }
    this.openingPractical = true;
    const invalid = this.firstInvalidStep();
    if (invalid) {
      this.openingPractical = false;
      this.show(invalid);
      this.next();
      return;
    }
    if (this.blockedEdit()) {
      this.openingPractical = false;
      return;
    }
    this.saveEditedNode();
  }

  private openExistingPractical(): void {
    this.openingPractical = false;
    this.leaveConfirmed = true;
    const resumeUrl = this.markCurrentEntryForResume();
    // The node is saved: the practical editor opens next, so the success is said here.
    this.toast.success(this.i18n.t('roadmapStore.nodeSaved'));
    void this.router
      .navigate(['/challenges/practical/setup', this.existingId()], {
        queryParams: {
          origin: 'course',
          courseCohortId: this.cohortId(),
          returnUrl: resumeUrl,
          returnTo: 'content',
          nodeUnitId: this.unit()?.id,
          ...(this.evaluatorSeededFor() === this.existingId()
            ? { aiEvaluator: this.form.aiEvaluator() ? 'LLM' : 'INTERNAL' }
            : {}),
        },
      })
      .then(ok => {
        if (!ok) this.fail(this.i18n.t('challengeForm.openFailed'));
      })
      .finally(() => this.saving.set(false));
  }

  /**
   * Whether the edit that just ended changed a practical challenge that was already published: its new revision
   * is frozen then, so new attempts and the retest of the submitted ones use it. There is no publish step for the
   * professor: the challenge is published since it was created.
   */
  private editedPublishedPractical(): boolean {
    const catalog = this.editCatalog.value();
    const id = this.existingId();
    return (
      !!id &&
      this.source() !== 'replacement' &&
      this.node()?.challengeId === id &&
      catalog?.id === id &&
      catalog.type === 'PRACTICAL' &&
      catalog.status === 'PUBLISHED'
    );
  }

  /** Ends the edit once everything is saved; a published practical challenge publishes its new revision first. */
  private finishEditedNode(): void {
    this.leaveConfirmed = true;
    // The editor freezes by itself when it is left without the hand-back (browser back): never twice.
    if (this.editedPublishedPractical() && !isPracticalRevisionFrozen(this.existingId())) {
      this.publishingRevisionOf.set(this.existingId());
      return;
    }
    this.leaveEditedNode();
  }

  /** The revision was frozen here: the editor must not freeze it again on a later exit. */
  protected markRevisionFrozen(challengeId: string): void {
    markPracticalRevisionFrozen(challengeId);
  }

  /**
   * Leaves the editor once the new revision is published, or when there is none to publish: the one success
   * message of the flow goes here.
   */
  protected leaveEditedNode(): void {
    this.publishingRevisionOf.set('');
    this.toast.success(this.i18n.t('roadmapStore.nodeSaved'));
    const tree = this.router.parseUrl(this.exitUrl());
    tree.queryParams = { ...tree.queryParams, select: this.nodeId() };
    void this.router.navigateByUrl(tree).finally(() => this.saving.set(false));
  }

  // ---- 1c. The copy of a linked challenge into this course (F-06).
  /**
   * Copies the picked challenge into this cohort and, once the Motor completes it, creates or
   * updates the node with the copy. The source challenge is never linked: the copy is.
   */
  private copyLinkedChallenge(): void {
    // A copy completed for this pick already: the node uses it instead of copying again.
    if (this.copyApplied()) {
      this.continueAfterCopy();
      return;
    }
    const sourceId = this.existingId();
    const cohortId = this.cohortId();
    if (!sourceId || !cohortId) {
      this.fail(this.i18n.t('challengeNodeCreate.errors.copyFailed'));
      return;
    }
    const intent = `${sourceId}|${cohortId}`;
    const key = this.copyKeys.get(intent) ?? generateUuidV4();
    this.copyKeys.set(intent, key);
    this.saving.set(true);
    this.errorMessage.set('');
    this.copyStatus.set('pending');
    this.copies
      .copyToCohort(sourceId, cohortId, key)
      .pipe(
        switchMap(operation => this.settledCopy(operation)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: operation => this.onCopyOperation(operation),
        error: (error: unknown) => this.onCopyFailure(error),
      });
  }

  /** Waits for a `PENDING` copy, asking the Motor for its state; a finished one passes through. */
  private settledCopy(
    operation: ChallengeCopyOperation,
  ): Observable<ChallengeCopyOperation | null> {
    if (operation.status !== 'PENDING') return of(operation);
    return timer(COPY_POLL_MS, COPY_POLL_MS).pipe(
      switchMap(() => this.copies.copyOperation(operation.operationId)),
      take(COPY_POLL_LIMIT),
      takeWhile(polled => polled.status === 'PENDING', true),
      filter(polled => polled.status !== 'PENDING'),
      take(1),
      defaultIfEmpty(null),
    );
  }

  /** A completed copy becomes the challenge of the node; a failed one leaves the page open. */
  private onCopyOperation(operation: ChallengeCopyOperation | null): void {
    if (!operation) {
      this.copyStatus.set('failed');
      this.fail(this.i18n.t('challengeNodeCreate.errors.copyStillPending'));
      return;
    }
    if (operation.status === 'FAILED') {
      // A failed operation is final: the next try is a new copy with a fresh key.
      this.copyKeys.delete(`${operation.sourceChallengeId}|${operation.destinationCourseCohortId}`);
      this.copyStatus.set('failed');
      this.fail(this.copyFailureOf(operation.error));
      return;
    }
    if (operation.status !== 'COMPLETED' || !operation.destinationId) {
      this.copyStatus.set('failed');
      this.fail(this.i18n.t('challengeNodeCreate.errors.copyFailed'));
      return;
    }
    // A replay (`200`) answers the same copy: it is a success, and the key is no longer needed.
    this.copyKeys.delete(`${operation.sourceChallengeId}|${operation.destinationCourseCohortId}`);
    this.copyStatus.set('completed');
    this.copyDestinationId.set(operation.destinationId);
    this.copiedFromId.set(operation.sourceChallengeId);
    this.continueAfterCopy();
  }

  /** With the copy ready, the node is created or updated to link it. */
  private continueAfterCopy(): void {
    if (this.nodeId()) this.saveEditedNode(true);
    else this.saveNode();
  }

  private onCopyFailure(error: unknown): void {
    this.copyStatus.set('failed');
    this.fail(this.copyFailureOf(error));
  }

  /**
   * Why the copy failed, in the person's words. A `403` and a `503` are the two answers the
   * contract names: the first is an assignment the cohort is missing, the second a service to
   * retry. Any other failure keeps its own generic sentence, without the backend detail.
   */
  private copyFailureOf(cause: unknown): string {
    const status = httpStatusOf(cause);
    if (status === 403) return this.i18n.t('challengeNodeCreate.errors.copyForbidden');
    if (status === 503) return this.i18n.t('challengeNodeCreate.errors.copyUnavailable');
    return this.i18n.t('challengeNodeCreate.errors.copyFailed');
  }

  private saveChallenge(): void {
    if (this.isReadOnly()) return;
    // A linked challenge is never edited here: it is copied into this course and linked.
    if (this.source() === 'existing') {
      this.copyLinkedChallenge();
      return;
    }
    const saved = this.progress().challenge;
    if (saved) {
      this.preparePractical();
      return;
    }
    this.form.refused.set({});
    const sent = this.form.sentValues();
    const llmAllowed =
      Boolean(this.form.settings().llmAllowed) && this.aiPermission() === 'allowed';
    this.challenges
      .createChallenge(this.withTheoreticalCohort(this.form.createRequest(llmAllowed)), {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: challenge => {
          this.progress.update(progress => ({ ...progress, challenge }));
          // A reload before the node exists must not lose the id of this draft challenge.
          if (!this.writeDraft()) {
            this.fail(this.i18n.t('challengeNodeCreate.errors.draftFailed'));
            return;
          }
          this.preparePractical();
        },
        error: (err: unknown) => {
          const refusal = challengeRefusal(err);
          const keys = refusalMessageKeys(refusal);
          this.form.refused.set(refusedValues(refusal, sent));
          this.fail(
            keys.length
              ? keys.map(key => this.i18n.t(key)).join(' ')
              : this.i18n.t(
                  challengeGitAuthoringErrorKey(err) ??
                    challengeMutationErrorKey(err, 'challengeForm.errors.create'),
                ),
          );
        },
      });
  }

  /** A theoretical challenge belongs to this node's course in Motor; practical ones keep their own flow. */
  private withTheoreticalCohort(request: CreateChallengeRequest): CreateChallengeRequest {
    return request.type === 'THEORETICAL'
      ? { ...request, courseCohortId: this.cohortId() }
      : request;
  }

  private preparePractical(): void {
    const challenge = this.progress().challenge;
    if (challenge?.type !== 'PRACTICAL' || this.progress().practicalReady) {
      this.afterPractical();
      return;
    }
    const destination = this.practicalDestination();
    if (!destination) {
      this.fail(this.i18n.t('challengeForm.practical.destinationRequired'));
      return;
    }
    // Before Practical, the page has to be reopenable from the draft: if preparing the repository
    // fails, a reload at this point must recover this challenge instead of creating a second one.
    if (!this.writeDraft()) {
      this.fail(this.i18n.t('challengeNodeCreate.errors.draftFailed'));
      return;
    }
    this.clearReloadMarker();
    this.markCurrentEntryForResume();
    const modality = this.form.practicalType() as PracticalChallengeType;
    this.practicalAuthoring
      .ensureFromMotor(
        challenge.id,
        destination.courseId,
        modality,
        destination.cohortId,
        ...this.form.creationArguments(modality),
        this.form.composition(),
        // Only when marked, so a normal creation calls the service exactly as it always did.
        ...(this.form.ideTutorial() ? ([true] as const) : ([] as const)),
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: prepared => {
          if (prepared.courseCohortId !== destination.cohortId) {
            this.fail(this.i18n.t('teachingDestination.conflict'));
            return;
          }
          this.progress.update(progress => ({ ...progress, practicalReady: true }));
          this.afterPractical();
        },
        error: (error: unknown) =>
          this.fail(
            this.i18n.t(
              error instanceof WriteHttpError
                ? (compositionFailureKey(error.code ?? error.type) ??
                    languageFailureKey(error.code ?? error.type) ??
                    'challengeForm.practical.prepareFailed')
                : 'challengeForm.practical.prepareFailed',
            ),
          ),
      });
  }

  /** With the challenge and its workspace saved: generating opens its editor, saving goes on. */
  private afterPractical(): void {
    if (this.target === 'generate') {
      this.openPracticalEditor();
      return;
    }
    if (this.recoveryJobId()) {
      // La recuperación práctica se revisa en el editor/copiloto antes de guardar la propuesta.
      if (this.progress().challenge?.type === 'PRACTICAL' && !this.recoveryPracticalOpened) {
        this.recoveryPracticalOpened = true;
        this.openPracticalEditor();
        return;
      }
      this.saveContent();
      return;
    }
    if (this.nodeId() && this.source() === 'replacement') {
      this.saveEditedNode(true);
      return;
    }
    this.saveNode();
  }

  /** Tracks whether this session already attempted creating the node (for retry recovery). */
  private nodeCreateAttempted = false;

  /**
   * Reusing an existing node in the unit is only safe during retry recovery (after a prior create
   * attempt in this session, after creating a new challenge in this flow, or when resuming a
   * draft), never on a first clean submit in «existing» mode.
   */
  private canReuseExistingNode(): boolean {
    return (
      this.nodeCreateAttempted || !!this.progress().challenge || this.resume() === RESUME_CONTENT
    );
  }

  private saveNode(): void {
    if (this.recoveryJobId()) {
      this.saveContent();
      return;
    }
    // The node links the copy, never the linked challenge: without it there is nothing to link yet.
    if (this.needsCopy()) {
      this.copyLinkedChallenge();
      return;
    }
    const unitId = this.unit()?.id;
    if (this.progress().nodeId || !unitId) {
      this.saveContent();
      return;
    }
    let dto = this.nodeDto();
    // A retry after a reload, or a second click, may find the node a previous attempt created:
    // reusing it keeps the flow going instead of failing with a duplicate name.
    const existing = this.canReuseExistingNode() ? this.existingNodeOf(unitId, dto) : undefined;
    if (existing) {
      this.progress.update(progress => ({
        ...progress,
        nodeId: existing.id,
        nodeAvailable: existing.available,
      }));
      this.writeDraft();
      this.saveContent();
      return;
    }
    const created = (node?: Activity): void => {
      if (!node) {
        this.fail(this.i18n.t('challengeNodeCreate.errors.nodeFailed'));
        return;
      }
      this.progress.update(progress => ({
        ...progress,
        nodeId: node.id,
        nodeAvailable: node.available ?? dto.available,
      }));
      this.writeDraft();
      this.saveContent();
    };
    // Assigned below: a refusal of an enabled node for a draft challenge posts it once more, off.
    let add: (body: NewActivity) => void = () => undefined;
    const failed = (error?: unknown): void => {
      // A Roadmap without tpi-roadmap#491 still refuses an enabled node for a draft challenge
      // (#2864). The node is then created off once: `finish` publishes the challenge and enables
      // the node, as the teacher asked. A Roadmap that keeps the node waiting never gets here.
      if (dto.available === true && this.isChallengeNotPublished(error)) {
        dto = { ...dto, available: false };
        add(dto);
        return;
      }
      if (!this.isDuplicateNodeName(error)) {
        this.fail(this.i18n.t('challengeNodeCreate.errors.nodeFailed'));
        return;
      }
      // The create that seemed to fail actually stored the node: reload and continue with it.
      this.store.reload(
        () => {
          const stored = this.existingNodeOf(unitId, dto);
          if (!stored) {
            this.fail(this.i18n.t('challengeNodeCreate.errors.nodeFailed'));
            return;
          }
          this.progress.update(progress => ({
            ...progress,
            nodeId: stored.id,
            nodeAvailable: stored.available,
          }));
          this.writeDraft();
          this.saveContent();
        },
        () => this.fail(this.i18n.t('challengeNodeCreate.errors.nodeFailed')),
      );
    };
    // Recovery nodes never carry prerequisites.
    const ids = this.recoveryOnly() === '1' ? [] : this.prerequisiteIds();
    // The page says «added» itself when everything is saved: the store stays silent.
    const silent = { silent: true };
    add = (body): void => {
      if (this.recoveryOnly() === '1') {
        this.store.addActivityAt(unitId, body, '__end', created, failed, undefined, silent);
      } else if (ids.length === 0) {
        this.store.addActivityAfterPrevious(unitId, body, created, failed, silent);
      } else {
        this.store.addActivityAt(
          unitId,
          body,
          '__end',
          created,
          failed,
          // A unit travels as a SECTION leaf: a flat rule would read every id as a node.
          ruleGroup(
            this.prerequisiteMode(),
            ids.map(id =>
              this.prerequisiteById().get(id)?.kind === 'section'
                ? { elementId: id, elementType: 'SECTION' as const }
                : ruleLeaf(id),
            ),
          ),
          silent,
        );
      }
    };
    this.nodeCreateAttempted = true;
    add(dto);
  }

  /** A Roadmap without tpi-roadmap#491 refused an enabled node because its challenge is a draft. */
  private isChallengeNotPublished(error: unknown): boolean {
    if (typeof error !== 'object' || error === null) return false;
    const failure = error as { backendCode?: unknown; code?: unknown };
    return (
      failure.backendCode === 'ROADMAP_NODE_CHALLENGE_NOT_PUBLISHED' ||
      failure.code === 'ROADMAP_NODE_CHALLENGE_NOT_PUBLISHED'
    );
  }

  /**
   * The node of this unit that the create would duplicate: the same name and the same challenge or
   * material. A retry after a reload takes it instead of posting a second node.
   */
  private existingNodeOf(unitId: string, dto: NewActivity): Activity | undefined {
    const name = dto.name.trim().toLowerCase();
    return (this.store.sectionById(unitId)?.activities ?? []).find(node => {
      if (node.name.trim().toLowerCase() !== name) return false;
      if (dto.challengeId) return node.challengeId === dto.challengeId;
      if (dto.contentId) return node.contentId === dto.contentId;
      return true;
    });
  }

  /** The backend refused a name already used in the unit: the create that seemed to fail worked. */
  private isDuplicateNodeName(error: unknown): boolean {
    if (typeof error !== 'object' || error === null) return false;
    const failure = error as { backendCode?: unknown; code?: unknown };
    return (
      failure.backendCode === 'ROADMAP_NODE_DUPLICATE_NAME' ||
      failure.code === 'ROADMAP_NODE_DUPLICATE_NAME'
    );
  }

  /**
   * The quiz written in «Contenido», for the challenge just created: the composer writes its
   * questions and composes the content, then reports back (`onContentSaved` / `onContentFailed`).
   */
  private saveContent(): void {
    const challenge = this.progress().challenge;
    const composer = this.composer();
    if (!challenge || !composer || !this.savesQuiz() || this.progress().contentSaved) {
      this.finish();
      return;
    }
    this.awaitingContent = true;
    composer.save(challenge.id);
  }

  onContentSaved(challengeId: string): void {
    if (!this.awaitingContent) return;
    this.awaitingContent = false;
    this.continueAfterContent(challengeId);
  }

  /** Writes the audience when the professor changed it, then goes on; a failed write stays here. */
  private continueAfterContent(challengeId: string): void {
    if (challengeId && !sameAudience(this.audienceSelection(), this.audiencePersisted())) {
      this.writeAudience(challengeId);
      return;
    }
    this.afterContentSaved();
  }

  /**
   * Writes the audience of the challenge whose content is saved. A failure keeps the content as
   * saved and offers a retry (see retryAudience), instead of saying the content did not save.
   * @param challengeId the challenge
   */
  private writeAudience(challengeId: string): void {
    const selection = this.audienceSelection();
    // Stays busy while the write runs, so a second click cannot save the content again; the
    // success path is closed by afterContentSaved, only a failure frees the button.
    this.saving.set(true);
    this.audienceService
      .saveAudience(challengeId, selection, true)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.audiencePersisted.set(selection);
          this.audienceFailedFor.set(null);
          this.afterContentSaved();
        },
        error: () => {
          this.audienceFailedFor.set(challengeId);
          this.saving.set(false);
          // The notice lives in «Contenido»; a save launched from «Revisión» would show nothing.
          this.show('content');
        },
      });
  }

  /** Tries again to write the audience of the content already saved. */
  retryAudience(): void {
    const challengeId = this.audienceFailedFor();
    if (challengeId) this.writeAudience(challengeId);
  }

  /** Reads the audience stored for the challenge being edited, so only a real change is written. */
  private loadPersistedAudience(challengeId: string): void {
    this.audienceLoadedFor = challengeId;
    this.audienceService
      .getAudience(challengeId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: audience => {
          const selection = audienceToSelection(audience);
          this.audiencePersisted.set(selection);
          this.audienceSelection.set(selection);
          this.audienceReady.set(true);
        },
        error: () => {
          this.audienceLoadedFor = '';
          this.audienceReadFailed.set(true);
          this.audienceReady.set(true);
        },
      });
  }

  private afterContentSaved(): void {
    if (this.nodeId() && !this.recoveryJobId()) {
      this.finishEditedNode();
      return;
    }
    this.progress.update(progress => ({ ...progress, contentSaved: true }));
    this.finish();
  }

  /**
   * The composer asks something before saving (a draw that changes nothing, questions still to
   * review). Its dialog lives in «Contenido»: a save launched from «Revisión» would wait on a dialog
   * nobody sees, with the button stuck on «Guardando…». The save goes on when the professor answers.
   */
  onContentHeld(): void {
    if (!this.awaitingContent) return;
    this.saving.set(false);
    this.show('content');
  }

  /**
   * The quiz did not save. When its questions were refused, their reasons are in the composer, so
   * «Contenido» opens to show them. When the question service was down, there is nothing to fix in
   * the questions: the page stays where it is and its own error offers «Reintentar» (the composer's
   * message with the wait lives on «Contenido», so it is not shown twice).
   * @param reason why the composer stopped; older callers that send nothing are treated as `other`
   */
  onContentFailed(reason: QuizSaveFailureReason = 'other'): void {
    if (!this.awaitingContent) return;
    this.awaitingContent = false;
    if (reason === 'unavailable' && !this.nodeId()) {
      this.fail(this.i18n.t('challengeNodeCreate.errors.theoryServiceUnavailable'));
      return;
    }
    // The composer keeps the real reason (its 422, its conflict); the generic text is only the fallback.
    const composerError = this.composer()?.submitError() ?? null;
    const detail = composerError ?? this.i18n.t('myQuiz.save.genericError');
    // Editing: the node was written already, so the message says what stayed saved and what did not.
    this.fail(
      this.nodeId()
        ? this.i18n.t('challengeNodeCreate.errors.editContentPartial', { reason: detail })
        : (composerError ?? this.i18n.t('challengeNodeCreate.errors.contentFailed')),
    );
    this.show('content');
  }

  /** The node of the course: not startable until the challenge is ready, inheriting the Motor's rules. */
  private nodeDto(): NewActivity {
    const existing = this.existing();
    const challenge = this.progress().challenge;
    const type = existing?.type ?? challenge?.type ?? this.form.type();
    // The tutorial challenge already went to Motor with its rules off. Its node must not put
    // the values of a resumed draft back: Motor gives the node precedence over the challenge.
    // Only a challenge this page creates can be a tutorial; an existing one keeps its node rules.
    const tutorial = this.form.ideTutorial() && this.ownsChallenge();
    // Without dates the node is open from the moment it is created.
    const availableFrom = this.hasWindow() ? localDateTimeToIso(this.availableFrom()) : undefined;
    const availableUntil = this.hasWindow() ? localDateTimeToIso(this.availableUntil()) : undefined;
    // An exam is its own node type; the roadmap refuses one without its time per attempt.
    const exam = this.examOn();
    const existingUsesAi =
      this.source() === 'existing' && !tutorial ? this.existingNodeUsesAi() : undefined;
    return {
      name: this.nodeName(),
      type: exam ? 'boss' : type === 'PRACTICAL' ? 'practical-challenge' : 'theoretical-challenge',
      ...(exam ? { timeLimitMinutes: this.form.settings().timeLimitMinutes } : {}),
      isMandatory: this.mandatoryEffective(),
      description:
        this.source() === 'new'
          ? descriptionToPlain(this.form.description())
              .trim()
              .slice(0, NODE_DESCRIPTION_MAX_LENGTH) || undefined
          : undefined,
      // The node keeps the PAR-01 key of the challenge's difficulty, as the course map reads it.
      difficulty:
        this.resumeNodeDraft() === '1' && this.nodeDifficulty()
          ? this.nodeDifficulty()
          : toNodeDifficulty(
              existing?.difficulty ?? challenge?.difficulty ?? this.form.difficulty(),
            ),
      ...(this.resumeNodeDraft() === '1' && !tutorial
        ? {
            allowedRetries: this.nodeRetries() ? Number(this.nodeRetries()) : undefined,
            timeLimitMinutes: this.nodeTimeLimit() ? Number(this.nodeTimeLimit()) : undefined,
            allowedItemEffects: this.nodeEffects(),
            aiRoles: this.nodeAiRoles(),
            usesAi: this.contractSafeUsesAi(
              this.nodeAi() === 'inherit' ? undefined : this.nodeAi() === 'on',
            ),
          }
        : {}),
      ...(this.source() === 'existing' && !tutorial
        ? {
            ...(this.nodeRetries() ? { allowedRetries: Number(this.nodeRetries()) } : {}),
            ...(!exam && this.nodeTimeLimit()
              ? { timeLimitMinutes: Number(this.nodeTimeLimit()) }
              : {}),
            allowedItemEffects: this.nodeEffectsTouched() ? this.nodeEffects() : null,
            ...(!this.nodeAiRolesReset() && this.nodeAiRoles() !== undefined
              ? { aiRoles: this.nodeAiRoles() }
              : {}),
            ...(existingUsesAi !== undefined ? { usesAi: existingUsesAi } : {}),
          }
        : {}),
      challengeId: this.linkOnly()
        ? this.linkedChallengeId()
        : (existing?.challengeId ?? challenge?.id),
      livesPolicy: this.livesPolicy(),
      // The node is created with the teacher's intent: a new challenge is a draft, and the roadmap
      // keeps the node waiting until the challenge is published.
      available: this.publishVisible(),
      iconKey: this.iconKey(),
      ...(availableFrom ? { availableFrom } : {}),
      ...(availableUntil ? { availableUntil } : {}),
      ...(tutorial ? {} : this.contractSafeUsesAiToSend()),
      ...(tutorial ? {} : this.aiModeToSend()),
    };
  }

  /**
   * Everything is saved: the page goes back to the course. A new challenge travels with it, as the
   * content editors hand it back; a practical one was already generated in «Contenido». The
   * challenge is published first, even when hidden. The course node's availability alone
   * determines whether students can see it.
   */
  private finish(): void {
    const nodeId = this.progress().nodeId;
    const challengeId = this.progress().challenge?.id ?? this.nodeChallengeId(nodeId);
    if (this.recoveryJobId()) {
      if (!challengeId) {
        this.fail(this.i18n.t('recovery.saveFailed'));
        return;
      }
      if (this.recoveryAction === 'publish') {
        this.publishRecoveryAndLeave(challengeId);
      } else {
        this.saveRecoveryDraftAndContinue(challengeId, this.recoveryAction === 'draft-change');
      }
      return;
    }
    if (!nodeId || !challengeId) {
      this.leaveToCourse();
      return;
    }
    if (this.mustPublish() && !this.progress().published) {
      this.publishAndLeave(challengeId);
      return;
    }
    // Reconcile the node's course visibility with the teacher's latest choice before leaving.
    if (this.source() === 'new') {
      this.syncNodeVisibilityAndLeave(challengeId);
      return;
    }
    this.leaveWithChallenge(challengeId);
  }

  /** El front agotó los reintentos automáticos de generación. */
  onRecoveryGenerationExhausted(): void {
    const jobId = this.recoveryJobId();
    if (!jobId || this.recoveryGenerationReported) return;
    this.recoveryGenerationReported = true;
    this.recoveryStore.generationFailed(jobId, 'recovery.generation-failed');
    this.toast.error(this.i18n.t('recovery.generationExhausted'));
  }

  /** Modal de «Regenerar» (mismo tipo). */
  readonly recoveryRegenerateOpen = signal(false);
  /** Modal de «Cambiar» (otro tipo). */
  readonly recoveryChangeOpen = signal(false);

  /** Abre el modal de regeneración. */
  openRecoveryRegenerate(): void {
    if (this.isReadOnly()) return;
    this.recoveryRegenerateOpen.set(true);
  }

  /** Abre el modal de cambio de tipo. */
  openRecoveryChange(): void {
    if (this.isReadOnly()) return;
    this.recoveryChangeOpen.set(true);
  }

  /**
   * Regenerar: guarda el borrador y sigue en revisión, o descarta y genera otra propuesta.
   * @param keepCurrent true para guardar la propuesta actual antes de regenerar
   */
  confirmRecoveryRegenerate(keepCurrent: boolean): void {
    if (this.isReadOnly()) return;
    this.recoveryRegenerateOpen.set(false);
    this.recoveryAction = 'draft';
    if (!keepCurrent) {
      this.regenerateRecovery('SAME', false);
      return;
    }
    this.submit();
  }

  /**
   * Cambiar: guarda el borrador y cambia de tipo, o descarta y cambia.
   * @param keepCurrent true para guardar la propuesta actual antes de cambiar
   */
  confirmRecoveryChange(keepCurrent: boolean): void {
    if (this.isReadOnly()) return;
    this.recoveryChangeOpen.set(false);
    if (!keepCurrent) {
      this.regenerateRecovery('OTHER', false);
      return;
    }
    this.recoveryAction = 'draft-change';
    this.submit();
  }

  /** Guarda la propuesta y sigue en la pantalla de revisión con una propuesta nueva. */
  saveRecoveryDraft(): void {
    if (this.isReadOnly() || this.saving()) return;
    this.recoveryAction = 'draft';
    this.submit();
  }

  /** Publica el desafío y crea o amplía la recuperación de la sección. */
  publishRecovery(): void {
    if (this.isReadOnly() || this.saving()) return;
    this.recoveryAction = 'publish';
    this.submit();
  }

  private saveRecoveryDraftAndContinue(challengeId: string, changeType: boolean): void {
    const jobId = this.recoveryJobId();
    if (!jobId) return;
    this.saving.set(true);
    this.errorMessage.set('');
    this.recoveryService.saveDraft(jobId, challengeId, this.form.title()).subscribe({
      next: job => {
        this.recoveryStore.reload();
        this.leaveConfirmed = true;
        this.clearDraft();
        this.toast.success(this.i18n.t('recovery.savedForReview'));
        if (changeType) {
          this.regenerateRecovery('OTHER', true, false);
          return;
        }
        this.restartRecoveryReview(job.modality);
      },
      error: () => this.fail(this.i18n.t('recovery.saveFailed')),
    });
  }

  private regenerateRecovery(
    mode: 'SAME' | 'OTHER',
    keepCurrent: boolean,
    finishSaving = true,
  ): void {
    const jobId = this.recoveryJobId();
    if (!jobId) return;
    this.saving.set(true);
    this.errorMessage.set('');
    this.recoveryService.regenerate(jobId, mode, keepCurrent).subscribe({
      next: job => {
        this.recoveryStore.reload();
        if (finishSaving) this.leaveConfirmed = true;
        this.clearDraft();
        this.restartRecoveryReview(job.modality);
      },
      error: () => this.fail(this.i18n.t('recovery.regenerateFailed')),
    });
  }

  /**
   * Vuelve a abrir la revisión con un estado limpio para la nueva propuesta. Pasa por la página
   * del curso sin cambiar la URL visible para forzar una instancia nueva del componente (no F5).
   * @param modality modalidad con la que se genera la próxima propuesta
   */
  private restartRecoveryReview(modality: string): void {
    const target = this.router.parseUrl(this.router.url);
    // The next review generates a new proposal: the draft chosen for this one stays behind.
    const { recoveryChallengeId: _reviewed, ...queryParams } = target.queryParams;
    target.queryParams = {
      ...queryParams,
      recoveryType: modality,
      recoveryAttempt: String(Date.now()),
    };
    this.reopenRecoveryReview(target);
  }

  /**
   * Reviews a proposal that already exists: the composer opens it for editing, and saving or
   * publishing works on that challenge instead of creating another one.
   * @param challengeId proposal to review
   */
  private openRecoveryProposal(challengeId: string): void {
    this.recoveryProposalId.set(challengeId);
    this.recoveryStart.set('review');
    const quiet = { context: new HttpContext().set(SKIP_ERROR_TOAST, true) };
    // The catalog entry carries the identity; the title and description live in the versions.
    forkJoin({
      catalog: this.challenges.getChallenge(challengeId, quiet),
      versions: this.challenges.getChallengeVersions(challengeId, quiet),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ catalog, versions }) => {
          const latest = versions.reduce<ChallengeVersion | undefined>(
            (newest, version) =>
              !newest || version.versionNumber > newest.versionNumber ? version : newest,
            undefined,
          );
          const challenge: SavedChallenge = {
            id: catalog.id,
            type: catalog.type,
            status: catalog.status,
            title: latest?.title ?? '',
            description: latest?.description ?? null,
            difficulty: latest?.difficulty ?? this.form.difficulty(),
          };
          this.progress.update(progress => ({ ...progress, challenge }));
          // The proposal names itself: the section's generated title is not written over it.
          this.recoveryPrefilled = true;
          if (challenge.title) this.form.title.set(challenge.title);
          if (challenge.description) this.form.description.set(challenge.description);
        },
        error: () => this.fail(this.i18n.t('recovery.genericError')),
      });
  }

  /**
   * Opens `target` (another recovery review on the same route) with a fresh instance of the page.
   * Angular reuses the component when only the query params change, which would keep `saving`,
   * the generation flags and the prefill of the previous job. So it goes through the course page
   * first, without changing the visible URL.
   * @param target review to open
   */
  private reopenRecoveryReview(target: UrlTree): void {
    const exit = this.router.parseUrl(this.exitUrl());
    void this.router
      .navigateByUrl(exit, { skipLocationChange: true })
      .then(() => this.router.navigateByUrl(target))
      .finally(() => this.saving.set(false));
  }

  private publishRecoveryAndLeave(challengeId: string): void {
    this.saving.set(true);
    this.errorMessage.set('');
    this.challenges
      .getChallenge(challengeId, { context: new HttpContext().set(SKIP_ERROR_TOAST, true) })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: current =>
          current.status === 'PUBLISHED'
            ? this.publishRecoveryJob(challengeId)
            : this.requestRecoveryPublication(challengeId, current.type),
        error: () => this.requestRecoveryPublication(challengeId),
      });
  }

  private requestRecoveryPublication(challengeId: string, type?: ChallengeType): void {
    this.challenges
      .updateChallengeStatus(
        challengeId,
        'PUBLISHED',
        undefined,
        undefined,
        type ?? this.progress().challenge?.type,
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.publishRecoveryJob(challengeId),
        // A refused freeze or a baseline that cannot be published names its own reason; anything else keeps the
        // recovery text.
        error: (error: unknown) =>
          this.fail(
            this.i18n.t(
              error instanceof PublicationFreezeRejectedError ||
                error instanceof PublicationBaselineUnusableError
                ? challengePublicationErrorKey(error)
                : 'recovery.publishFailed',
            ),
          ),
      });
  }

  private publishRecoveryJob(challengeId: string): void {
    const jobId = this.recoveryJobId();
    if (!jobId) return;
    this.recoveryService.publish(jobId, challengeId, this.form.title()).subscribe({
      next: () => {
        this.leaveConfirmed = true;
        this.clearDraft();
        this.recoveryStore.reload();
        this.store.reload();
        this.toast.success(this.i18n.t('recovery.published'));
        this.leaveToNextRecovery();
      },
      error: () => this.fail(this.i18n.t('recovery.publishFailed')),
    });
  }

  private leaveRecovery(): void {
    this.saving.set(false);
    void this.router.navigateByUrl(this.exitUrl());
  }

  /** Después de publicar: abre la siguiente recuperación de la importación, o vuelve al curso. */
  private leaveToNextRecovery(): void {
    const queue = this.recoveryQueue();
    if (!queue) {
      this.leaveRecovery();
      return;
    }
    const [next, ...remaining] = queue.split(',');
    const [jobId, sectionId, modality] = (next ?? '').split(':');
    const cohortId = this.cohortId();
    if (!jobId || !sectionId || !modality || !cohortId) {
      this.leaveRecovery();
      return;
    }
    this.leaveConfirmed = true;
    this.clearDraft();
    const target = this.router.parseUrl(
      `/courses/${encodeURIComponent(cohortId)}/general/challenge/new`,
    );
    const roadmapId = this.roadmapId();
    const group = this.group();
    target.queryParams = {
      nodeUnitId: sectionId,
      ...(roadmapId ? { roadmapId } : {}),
      ...(group ? { group } : {}),
      recoveryOnly: '1',
      recoveryGenerate: '1',
      recoveryJobId: jobId,
      recoveryType: modality,
      recoveryAttempt: String(Date.now()),
      ...(remaining.length > 0 ? { recoveryQueue: remaining.join(',') } : {}),
      returnUrl: this.exitUrl(),
    };
    this.reopenRecoveryReview(target);
  }

  /** Challenge of a node already stored, for a page reopened without its draft. */
  private nodeChallengeId(nodeId: string | null): string | undefined {
    if (!nodeId) return undefined;
    const unitId = this.unit()?.id;
    return (this.store.sectionById(unitId ?? '')?.activities ?? []).find(node => node.id === nodeId)
      ?.challengeId;
  }

  /** A node without a challenge to hand back (an existing one): the course only reports it. */
  private leaveToCourse(): void {
    this.leaveConfirmed = true;
    this.clearDraft();
    this.toast.success(this.i18n.t('challengeNodeCreate.toast.added', { name: this.nodeName() }));
    const tree = this.router.parseUrl(this.exitUrl());
    const nodeId = this.progress().nodeId;
    if (nodeId) tree.queryParams = { ...tree.queryParams, select: nodeId };
    if (this.recoveryOnly() === '1' && this.recoveryRemaining())
      tree.queryParams = { ...tree.queryParams, recoveryRemaining: this.recoveryRemaining() };
    void this.router.navigateByUrl(tree).finally(() => this.saving.set(false));
  }

  /**
   * Publishes the challenge just created; its node is only enabled afterwards when visibility was
   * requested. The engine may have published it already when its content was confirmed, so the
   * state is read first and the request is only sent when it is still needed.
   */
  private publishAndLeave(challengeId: string): void {
    this.leaveConfirmed = false;
    this.saving.set(true);
    this.errorMessage.set('');
    this.challenges
      .getChallenge(challengeId, { context: new HttpContext().set(SKIP_ERROR_TOAST, true) })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: current => {
          if (current.status === 'PUBLISHED') {
            this.markPublishedAndLeave(challengeId);
            return;
          }
          this.requestPublication(challengeId, current.type);
        },
        // The read only avoids a redundant request: without it the publication is attempted anyway.
        error: () => this.requestPublication(challengeId),
      });
  }

  /**
   * Asks the engine to publish the challenge. Its type, read with its state or kept from its
   * creation, spares a theoretical challenge the publication freeze the engine refuses for it
   * (#2431); without a type the freeze is asked and its «nothing to freeze» answer is tolerated.
   */
  private requestPublication(challengeId: string, type?: ChallengeType): void {
    this.challenges
      .updateChallengeStatus(
        challengeId,
        'PUBLISHED',
        undefined,
        undefined,
        type ?? this.progress().challenge?.type,
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: published => {
          this.progress.update(progress => ({
            ...progress,
            challenge: progress.challenge ?? published,
          }));
          this.markPublishedAndLeave(challengeId);
        },
        error: (err: unknown) => this.publishFailure(challengeId, err),
      });
  }

  private markPublishedAndLeave(challengeId: string): void {
    this.progress.update(progress => ({ ...progress, published: true }));
    this.writeDraft();
    this.syncNodeVisibilityAndLeave(challengeId);
  }

  /**
   * A retry can reach a challenge published by the attempt that seemed to fail, or by the catalog:
   * the refusal is then the state, not a failure of this page, so the flow goes on.
   */
  private publishFailure(challengeId: string, error: unknown): void {
    const conflict = isGradingPlanModeConflict(error);
    this.gradingPlanConflictId = conflict ? challengeId : '';
    this.challenges
      .getChallenge(challengeId, {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: current => {
          if (current.status === 'PUBLISHED') {
            this.markPublishedAndLeave(challengeId);
            return;
          }
          this.fail(this.i18n.t(challengePublicationErrorKey(error)), conflict);
        },
        // The publication error is the one to tell; the read that tried to explain it is quiet.
        error: () => this.fail(this.i18n.t(challengePublicationErrorKey(error)), conflict),
      });
  }

  /**
   * Writes the `AUTOMATIC` grading mode an active grading plan requires and publishes again.
   *
   * The engine holds the contradiction and will not publish until one of the two settings moves;
   * the «Reglas» step is locked for a challenge that already exists, so the page edits it here.
   * The definition sent is the one the wizard created the challenge with, which carries no
   * deadline and no opening date (only the node owns a window), so both travel empty, as they
   * were stored.
   */
  automaticGradingAndPublish(): void {
    // The refusal names its own challenge: `progress` may not carry it when the node did.
    const challengeId = this.gradingPlanConflictId || (this.progress().challenge?.id ?? '');
    const type = this.progress().challenge?.type;
    if (!challengeId || this.saving()) return;
    this.saving.set(true);
    this.errorMessage.set('');
    this.gradingPlanModeConflict.set(false);
    // The AI decision travels as the creation sent it: the form holds the raw settings, and only
    // `settingsToSend` normalises the tutor type and the retry options the engine would reject.
    const llmAllowed =
      Boolean(this.form.settings().llmAllowed) && this.aiPermission() === 'allowed';
    this.challenges
      .getChallenge(challengeId, {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        switchMap(current =>
          current.currentVersion === null
            ? throwError(() => new Error('The challenge has no version to edit'))
            : this.challenges
                .updateChallenge(
                  challengeId,
                  {
                    title: this.form.title(),
                    description: this.form.description(),
                    difficulty: this.form.difficulty(),
                    retries: Number(this.form.retries()),
                    approvalThreshold: Number(this.form.approvalThreshold()),
                    dueDate: null,
                    opensAt: null,
                    settings: { ...this.form.settingsToSend(llmAllowed), gradingMode: 'AUTOMATIC' },
                    baseVersion: current.currentVersion,
                  },
                  { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
                )
                .pipe(map(() => current)),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: current => {
          this.gradingPlanConflictId = '';
          this.form.settings.update(settings => ({ ...settings, gradingMode: 'AUTOMATIC' }));
          // The publication needs the type of the challenge, and `progress` does not carry it when
          // the node did: the read above always answers it.
          this.requestPublication(challengeId, type ?? current.type);
        },
        // The mode did not move: the reason still holds, so the message and the action stay up.
        error: (err: unknown) =>
          this.fail(
            this.i18n.t(challengeMutationErrorKey(err, 'challengeNodeCreate.errors.contentFailed')),
            true,
          ),
      });
  }

  /**
   * Aligns the node's course visibility before leaving. When visible was requested, enables the
   * node explicitly instead of relying on the course hand-back. When hidden was requested after
   * a previous attempt already created the node as available, hides it before leaving.
   */
  private syncNodeVisibilityAndLeave(challengeId: string): void {
    const { nodeId, nodeAvailable } = this.progress();
    const visible = this.publishVisible();
    if (!nodeId || (!visible && nodeAvailable !== true)) {
      this.leaveWithChallenge(challengeId);
      return;
    }
    this.store.updateAvailability(
      nodeId,
      visible,
      () => {
        this.progress.update(progress => ({ ...progress, nodeAvailable: visible }));
        this.writeDraft();
        this.leaveWithChallenge(challengeId);
      },
      () =>
        this.fail(
          this.i18n.t(
            visible
              ? 'challengeNodeCreate.errors.enableFailed'
              : 'challengeNodeCreate.errors.hideFailed',
          ),
        ),
      { silent: true },
    );
  }

  private leaveWithChallenge(challengeId: string): void {
    if (this.destroyRef.destroyed) return;
    const nodeId = this.progress().nodeId;
    if (!nodeId) return;
    this.leaveConfirmed = true;
    this.clearDraft();
    const context: ChallengeAuthoringContext = {
      origin: 'course',
      courseCohortId: this.cohortId(),
      ...(this.sectionId() ? { sectionId: this.sectionId() } : {}),
      returnUrl: this.exitUrl(),
      nodeUnitId: this.unit()?.id,
      nodeId,
      publishVisible: this.publishVisible(),
      ...this.usesAiToSend(),
    };
    // Back to the course with the challenge, as the content editors hand it back: the course
    // reports it and enables its node when the challenge is published and the teacher asked for it.
    void this.router
      .navigateByUrl(this.successUrl(nodeId), { state: nodeHandBackState(context, challengeId) })
      .then(navigated => {
        if (!navigated) this.fail(this.i18n.t('challengeForm.openFailed'));
      })
      .catch(() => this.fail(this.i18n.t('challengeForm.openFailed')))
      .finally(() => this.saving.set(false));
  }

  private successUrl(nodeId: string): string {
    const tree = this.router.parseUrl(this.exitUrl());
    if (this.recoveryOnly() === '1' && this.recoveryRemaining())
      tree.queryParams = { ...tree.queryParams, recoveryRemaining: this.recoveryRemaining() };
    tree.queryParams = { ...tree.queryParams, select: nodeId };
    return this.router.serializeUrl(tree);
  }

  private fail(message: string, gradingPlanModeConflict = false): void {
    if (this.destroyRef.destroyed) return;
    this.openingPractical = false;
    this.leaveConfirmed = false;
    this.saving.set(false);
    this.gradingPlanModeConflict.set(gradingPlanModeConflict);
    // The id exists exactly while the refusal that names it is the one on screen.
    if (!gradingPlanModeConflict) this.gradingPlanConflictId = '';
    this.errorMessage.set(message);
  }

  /**
   * Why «Contenido» cannot go on, in a passing notice: the step keeps its height for the quiz instead
   * of a fixed warning. A practical challenge already says it beside its own fields (contentError).
   */
  private warnContentMissing(): void {
    // The wizard says it beside «Siguiente» and on the quiz itself (quizMissingHint).
    if (!this.composesQuiz() || this.wizardLayout()) return;
    const problem = this.composer()?.contentProblem();
    if (problem && this.contentState() === 'invalid') {
      this.toast.warning(problem.text);
      return;
    }
    if (this.mustPublish()) {
      this.toast.warning(
        this.i18n.t('challengeNodeCreate.content.publishRequiredTitle'),
        this.i18n.t('challengeNodeCreate.content.publishRequiredBody'),
      );
    }
  }

  private stepValid(step: ChallengeNodeStep): boolean {
    if (step === 'challenge') return this.challengeStepValid();
    if (step === 'rules') return this.rulesStepValid();
    if (step === 'course') return this.courseStepValid();
    if (step === 'content') return this.contentStepValid();
    return true;
  }

  /** Label of a step: the recovery flow names the first one «Tipo» and hides the Motor's rules. */
  private stepLabel(step: ChallengeNodeStep): string {
    if (this.recoveryIsGuided()) return this.i18n.t('recovery.steps.' + step);
    return this.i18n.t('challengeNodeCreate.steps.' + step);
  }

  private show(step: ChallengeNodeStep): void {
    this.step.set(step);
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('.step-title')?.focus(),
      { injector: this.injector },
    );
  }

  private focusFirstInvalidField(): void {
    if (this.step() === 'challenge' && !this.recoveryIsGuided()) {
      afterNextRender(
        () => {
          const card = this.basicsCard();
          if (card) {
            card.focusFirstInvalid();
            return;
          }
          if (this.existingError()) {
            this.existingChangeButton()?.focus();
          }
        },
        { injector: this.injector },
      );
      return;
    }
    if (this.step() === 'rules' && (this.examTimeMissing() || this.rulesStep()?.timeError())) {
      this.rulesStep()?.openAttempts();
    }
    afterNextRender(
      // The description keeps a hidden twin for the other writing mode: only a shown field takes it.
      () =>
        Array.from(this.host.nativeElement.querySelectorAll<HTMLElement>('[aria-invalid="true"]'))
          .find(field => !field.closest('[hidden]'))
          ?.focus(),
      { injector: this.injector },
    );
  }

  private formatDate(value: string): string {
    const iso = localDateTimeToIso(value);
    return iso ? this.regional.dateTime(iso) : this.i18n.t('challengeNodeCreate.review.noLimit');
  }

  // ---- Leaving.
  cancel(): void {
    if (this.saving()) return;
    void this.router.navigateByUrl(this.backLink());
  }

  /**
   * Asked by the route guard: a draft holds the navigation and opens the confirmation. While a save
   * is running the navigation is held until it settles, without asking: leaving would cancel the
   * publish and the node enabling that follow the save, and the node would stay hidden for the
   * students. The save flow navigates on success; a held navigation is released when it ends.
   */
  canLeave(targetUrl: string): boolean | Promise<boolean> {
    if (this.isReadOnly() || this.leaveConfirmed) return true;
    if (this.saving()) {
      return new Promise<boolean>(resolve => this.saveWaiters.push(() => resolve(false)));
    }
    if (!this.hasUnsavedChanges()) return true;
    if (!this.pendingNavigation()) this.pendingNavigation.set({ url: targetUrl });
    return false;
  }

  confirmLeave(): void {
    const pending = this.pendingNavigation();
    this.pendingNavigation.set(null);
    if (!pending) return;
    this.leaveConfirmed = true;
    void this.router.navigateByUrl(pending.url).then(departed => {
      if (departed) this.clearDraft();
      else this.leaveConfirmed = false;
    });
  }

  cancelLeave(): void {
    this.pendingNavigation.set(null);
  }

  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (
      !this.nodeId() &&
      !this.recoveryIsGuided() &&
      !this.leaveConfirmed &&
      this.hasUnsavedChanges()
    ) {
      this.writeDraft();
      try {
        sessionStorage.setItem(this.reloadMarkerKey(), '1');
      } catch {
        // Ignore storage errors on unload.
      }
    }
    if (!this.hasUnsavedChanges() && !this.saving()) return;
    event.preventDefault();
    event.returnValue = '';
  }
}

function isExecutionFunction(value: unknown): value is ExecutionFunction {
  return value === 'BACKEND' || value === 'FRONTEND';
}

function hasAnyProgress(progress: Progress | undefined): boolean {
  if (!progress) return false;
  return (
    progress.challenge !== null ||
    progress.practicalReady ||
    progress.nodeId !== null ||
    progress.contentSaved ||
    progress.published
  );
}

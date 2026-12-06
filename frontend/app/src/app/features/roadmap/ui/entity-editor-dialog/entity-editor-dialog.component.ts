import { DOCUMENT, NgTemplateOutlet } from '@angular/common';
import {
  Component,
  type OnInit,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  type Observable,
  catchError,
  finalize,
  firstValueFrom,
  map,
  of,
  tap,
  throwError,
} from 'rxjs';
import { Marked } from 'marked';

import {
  GenericBadge,
  GenericBreadcrumb,
  type GenericBreadcrumbItem,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericCheckbox,
  GenericConfirmModal,
  GenericDateTimeField,
  GenericDisclosure,
  GenericIcon,
  type GenericIconName,
  GenericInput,
  GenericImportButton,
  GenericModal,
  GenericOptionCards,
  type GenericOptionCard,
  GenericPopover,
  GenericSearchField,
  GenericSegmented,
  type GenericSegmentedOption,
  type GenericMenuItem,
  GenericSelect,
  type GenericSelectOption,
  GenericSpinner,
  GenericStatusIcon,
  GenericSwitch,
  type GenericTabItem,
  GenericTabs,
  GenericTextarea,
  GenericToast,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { AppDateTimePipe } from '../../../../core/format';
import { skipErrorToast } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { injectCurrentUrl } from '../../../../core/layout/navigation/navigation';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { ToastService } from '../../../../core/services/toast.service';
import { ChallengesService } from '../../../challenges/data-access/challenges.service';
import type { ChallengePreview } from '../../../challenges/types/challenge-preview';
import type { ChallengeVersion } from '../../../challenges/types/challenge-response';
import {
  CONTENT_FILE_ACCEPT,
  type CourseContentType,
  type CourseContent,
  MAX_CONTENT_FILE_BYTES,
  validateContentFile,
} from '../../../courses/data-access/course-content.models';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import { CoursesService } from '../../../courses/data-access/courses.service';
import { RepositorySelectionPageComponent } from '../../../courses/pages/repository-selection-page/repository-selection-page.component';
import { CourseHtmlPageService } from '../../../courses/data-access/course-html-page.service';
import {
  HTML_PAGE_MAX_BYTES,
  htmlPageBytes,
  htmlPageFragment,
  isHtmlPage,
  renderHtmlPage,
  sanitizeHtmlPage,
} from '../../../courses/data-access/html-page';
import {
  contentPreviewKindOf,
  type ContentPreview,
} from '../../../courses/data-access/content-preview';
import {
  canonicalYouTubeWatchUrl,
  parseYouTubeUrl,
  syncYouTubeLink,
  youTubeNoticeBodyKey,
  youTubeNoticeTitleKey,
  resolveExternalContent,
  type YouTubeLinkNotice,
} from '../../../courses/data-access/youtube-url';
import { ContentPreviewComponent } from '../../../courses/ui/content-preview/content-preview.component';
import { HtmlPageFrameComponent } from '../../../courses/ui/html-page-frame/html-page-frame.component';
import type { CourseCatalogManageOffer } from '../../../marketplace/data-access/catalog-manage.models';
import {
  AI_TUTOR_MODES,
  DEFAULT_TUTOR_MODE,
  INHERIT_TUTOR,
  isAiTutorMode,
  type AiTutorMode,
} from '../../../challenges/types/challenge-settings';
import type { Biome, AttachmentType } from '../../domain/world-gen/world-types';
import { toNodeDifficulty } from '../../data-access/challenge-pool/challenge-pool-mapper';
import { ROADMAP_HELP_TOPICS } from '../../help-topics';
import {
  challengePoolTypeOf,
  emptyChallengePoolCatalog,
  type ChallengePoolCatalog,
  type ChallengePoolChoices,
  type ChallengePoolItem,
  type ChallengePoolType,
  type MotorChallengeDefaults,
} from '../../data-access/challenge-pool/challenge-pool.models';
import { availableItemEffects } from '../../data-access/challenge-pool/challenge-defaults';
import type { DifficultyOption } from '../../data-access/course-parameters/course-parameters.models';
import {
  ICON_KEYS,
  BASE_DIFFICULTIES,
  FALLBACK_XP_BY_DIFFICULTY,
  defaultIconKeyOf,
  type Difficulty,
  type IconKey,
  type ItemEffect,
  AI_ROLES,
  ITEM_EFFECTS,
  type AiRole,
  type AgentLevel,
  type AiMode,
  type LivesPolicy,
  type MaterialChoices,
  type NodeEditLogEntry,
  type NodeType,
  type PrerequisiteMode,
  type RuleGroup,
  type RuleNode,
} from '../../data-access/roadmap/roadmap.models';
import { nodeAiForTutorMode, tutorModeForNodeAi } from '../../data-access/roadmap/node-ai-tutor';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';
import {
  addDraftLeaf,
  draftFromRule,
  draftLeafIds,
  draftToRule,
  dissolveDraftGroup,
  groupMarkedOperands,
  lastGroupId,
  removeDraftLeaf,
  requirementLeaf,
  requirementSummary,
  setDraftOp,
  type RequirementDraft,
  type RequirementGroupDraft,
  type RequirementRef,
} from '../../domain/requirement-picker';
import { isRuleGroup, needsRuleTree, ruleLeavesTyped } from '../../domain/rule-tree';
import { NODE_DESCRIPTION_MAX_LENGTH, NODE_NAME_MAX_LENGTH } from '../../domain/node-limits';
import {
  NO_PREREQUISITE_OPTIONS,
  optionIdsOf,
  ruleNamesSection,
  type PrerequisiteOption,
  type PrerequisiteOptions,
  type PrerequisiteSection,
} from '../../domain/prerequisite-options';
import {
  countPrerequisiteElements,
  filterPrerequisiteSections,
  type PrerequisiteKindFilter,
} from '../../domain/prerequisite-filter';
import { AllowedItemsPickerComponent } from '../allowed-items-picker/allowed-items-picker.component';
import { PrerequisitePickerComponent } from '../prerequisite-picker/prerequisite-picker.component';
import {
  RequirementsRulePanelComponent,
  requirementOperandRows,
  ruleOperandRowId,
  type RequirementsRuleOperand,
} from '../requirements-rule-panel/requirements-rule-panel.component';
import type { RuleCandidate } from '../../domain/unlock-rules';
import { Icon3dComponent } from '../icon-3d/icon-3d.component';
import type { RoadmapIconKey } from '../icon-3d/icon-3d-geometries';
import { MonacoEditorComponent } from '../../../challenges/practical-challenges/ui/monaco/monaco-editor.component';
import { ATTACHMENT_TYPE_LABEL, ICON_KEY_LABEL, NODE_TYPE_LABEL } from '../labels';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import {
  AiCorrectorRubricService,
  type CorrectorRubricStatus,
} from '../../data-access/ai-corrector/ai-corrector-rubric.service';
import {
  QuizEditAvailability,
  offersQuizEdit,
  quizEditAvailability,
} from '../../../challenges/utils/quiz-edit-availability.util';
import {
  countIsInvalid,
  countOf,
  dateTimeFieldValue,
  hasMandatoryChoice,
  isChallengeType,
  isoToLocalDateTime,
  localDateTimeToIso,
  windowClosesBeforeItOpens,
} from './editor-mappers';
import { StickyActionsDirective } from '../../../../core/ui/sticky-actions/sticky-actions.directive';

/** Value of the "no material" option of the selector (HU-04). */
const NO_MATERIAL = '';

/** Length a unit or node name must have, as the backend validates it (`GraphValidation`). */
const NAME_MIN_LENGTH = 3;
const NAME_MAX_LENGTH = 80;
/** A node name can be shorter than a unit's (`GraphValidation.NODE_NAME_MIN_LENGTH`). */
const NODE_NAME_MIN_LENGTH = 2;

/** Biomes a section can be set to, in the editor's order (T-41.2). */
const BIOME_VALUES: readonly Biome[] = [
  'meadow',
  'desert',
  'snow',
  'lava',
  'space',
  'japan',
  'zombie',
  'cyberpunk',
  'cemetery',
  'pirate',
];

/** Unknown biome value -> meadow, so an unrecognized option never leaks into the model. */
function normalizeBiome(value: string): Biome {
  return (BIOME_VALUES as readonly string[]).includes(value) ? (value as Biome) : 'meadow';
}

/** Course-level publications must omit an empty Courses section id. */
function normalizeCourseSectionId(value: string | undefined): string | undefined {
  return value === '' ? undefined : value;
}

export type EditorKind = 'section' | 'module' | 'attachment' | 'node';

/** How the header names a record that is not a node. */
const RECORD_KIND_LABEL: Record<Exclude<EditorKind, 'node'>, string> = {
  section: 'entityEditor.header.kind.section',
  module: 'entityEditor.header.kind.module',
  attachment: 'entityEditor.header.kind.attachment',
};

/** Tabs the node editor shows: identity, availability, rules (when it has any) and appearance. */
export type NodeEditorTab = 'identity' | 'availability' | 'rules' | 'history';

/**
 * Where a node setting comes from. A node inherits the challenge's own configuration until the
 * teacher sets the value for this node only; the wire carries «no override» as an absent field
 * (or `null` where the backend distinguishes it from an empty list), never as a made-up default.
 */
export type SettingOrigin = 'inherit' | 'own';

/**
 * Groups of configuration the node may override, in the order the panel shows them. `lives` is
 * there too although it never inherits: the backend keeps it as a node-only policy with no
 * challenge or course default behind it, so it is always the node's own.
 */
export type OverrideGroup = 'timeLimit' | 'retries' | 'difficulty' | 'lives' | 'ai' | 'items';

/**
 * Prefix of the tab and panel ids the dialog renders. It must match what `GenericTabs`
 * generates from `idPrefix` (`<prefix>-tab-<id>` and `<prefix>-panel-<id>`).
 */
/** The profile a challenge node takes: consuming a life, recovering one, or an exam. */
export type ChallengeProfile = 'consume' | 'free' | 'recovery' | 'exam';

/** Minutes and hours the exam profile preloads; the teacher can change both. */
const EXAM_PROFILE_MINUTES = 90;
const EXAM_PROFILE_WINDOW_HOURS = 3;

const TAB_PREFIX = 'node-editor';

/** One glyph per icon of the catalogue, for the compact picker of the editor. */
const ICON_EMOJI: Readonly<Record<string, string>> = {
  generic_star: '⭐',
  generic_gem: '💎',
  generic_sword: '🗡️',
  generic_book: '📖',
  generic_lightning: '⚡',
  generic_medal: '🏅',
  generic_key: '🔑',
  generic_skull: '💀',
};

type ChallengeTypeFilter = 'ALL' | ChallengePoolType;

export interface EditorResult {
  /** Roadmap node name; challenge nodes use the Motor challenge title. */
  title: string;
  description: string;
  color?: string;
  biome?: Biome;
  type?: AttachmentType;
  url?: string;
  nodeType?: NodeType;
  challengeId?: string;
  isMandatory?: boolean;
  // Lives policy for challenge nodes (T-41.3). Absent means keep the current one.
  livesPolicy?: LivesPolicy;
  // Visible but not startable when false (T-41.3). Absent means keep the current one.
  available?: boolean;
  // Icon chosen for a challenge node (HU-43, T-43.3). Absent means keep the current one.
  iconKey?: IconKey;
  // Courses material chosen for a reading node (HU-04, T-04.3): null unlinks it. Absent means
  // keep the current one — the materials could not be listed, so nothing was chosen.
  contentId?: string | null;
  // Rule of the node, edited inside this dialog: what has to be completed before it. Absent means
  // keep the current rule.
  ruleIds?: string[];
  ruleMode?: PrerequisiteMode;
  /** Full rule when it says more than the flat fields (groups or a minimum XP). */
  rule?: RuleGroup;
  /**
   * Difficulty of a challenge node, saved by the backend (XP by difficulty). Absent leaves the
   * node as it is (a new node inherits the challenge's own); `null` gives back a saved override.
   */
  difficulty?: Difficulty | null;
  /** Effects of the items the node allows; absent means no override, [] means none. */
  allowedItemEffects?: ItemEffect[] | null;
  /**
   * Availability window of the node, as ISO-8601 instants. Absent means no bound: the node is
   * always open on that side.
   */
  availableFrom?: string;
  availableUntil?: string;
  /**
   * «Siempre disponible» was on: the node has no window. Only a draft reads it, so a new node
   * comes back with the switch on instead of the default week.
   */
  alwaysAvailable?: boolean;
  /**
   * Attempts a challenge node allows, overriding the Motor's own (P-23). Absent is not zero: it
   * leaves the Motor deciding.
   */
  allowedRetries?: number | null;
  /** Time limit of a challenge node in minutes. Absent means the challenge has no time limit. */
  timeLimitMinutes?: number | null;
  /**
   * Whether the node uses the platform AI. Saved by its own endpoint, not by the node body, so the
   * host writes it once the rest of the node is stored. `null` gives the decision back to the
   * challenge and the cohort; absent leaves the node as it is.
   */
  usesAi?: boolean | null;
  /**
   * How the AI helps, saved with `usesAi` by the same endpoint: required when `usesAi` is true,
   * `null` otherwise. `agentLevel` is only set with the `AGENT` mode.
   */
  aiMode?: AiMode | null;
  agentLevel?: AgentLevel | null;
  /**
   * Assistants of the node, saved with the node body. `null` gives the challenge's own back and an
   * empty list allows none; absent leaves the node as it is.
   */
  aiRoles?: AiRole[] | null;
}

/**
 * A new reading coming back from uploading its resource: the dialog links it on its own once the
 * unit's files show one that was not there when the teacher left (`knownIds`).
 */
export interface PendingLink {
  readonly knownIds: readonly string[];
}

/**
 * Where the content of a new reading comes from: the unit's files, a file uploaded now, or an HTML
 * page written now.
 */
type MaterialSource = 'new' | 'link' | 'video' | 'html';
type ExternalResourceType = 'LINK' | 'VIDEO_EXTERNAL';
type RichContentFormat = 'html' | 'markdown';
type RichContentEditorTab = 'edit' | 'preview';
type RichContentExit = 'editor' | 'dialog';

interface PublishedResource {
  readonly id: string;
  readonly title: string;
  readonly contentType?: CourseContentType;
  readonly richContentFormat?: RichContentFormat;
  readonly externalType?: ExternalResourceType;
  readonly externalUrl?: string;
}

/** Id of the card of a resource that is not published yet: it is created when the node is saved. */
const PENDING_RESOURCE_ID = '__pending-resource__';

/** What a resource still to be published holds: an address, a file, or a written page. */
type PendingResourceSource =
  | { readonly kind: 'external'; readonly type: ExternalResourceType; readonly url: string }
  | { readonly kind: 'file'; readonly file: File }
  | { readonly kind: 'rich'; readonly format: RichContentFormat; readonly source: string };

/**
 * A new resource the teacher added and that is not in Courses yet. Publishing it on the spot left it
 * loose whenever the node was not saved after (the teacher left, a reload, the node failed), so it
 * is kept here and published only when the node is saved.
 */
interface PendingResource {
  readonly title: string;
  readonly source: PendingResourceSource;
  /** The published content this one takes the place of, removed once the new one exists. */
  readonly replacesId?: string;
}

/** One clearly explained source from which a new reading can get its content. */

/** How often the open dialog asks whether another professor changed the node or its challenge. */
const CHANGE_WATCH_INTERVAL_MS = 30_000;

/** Longest a change notice stays on the screen: enough to read who changed what. */
const CHANGE_NOTICE_TIMEOUT_MS = 8_000;

/** Challenge version fields the notice names, as the labels the editor already uses. */
const CHALLENGE_CHANGE_LABELS: Readonly<Record<string, string>> = {
  TITLE: 'entityEditor.changes.fields.title',
  DESCRIPTION: 'entityEditor.changes.fields.description',
  DIFFICULTY: 'entityEditor.changes.fields.difficulty',
  RETRIES: 'entityEditor.changes.fields.retries',
  APPROVAL_THRESHOLD: 'entityEditor.changes.fields.threshold',
  DUE_DATE: 'entityEditor.changes.fields.dueDate',
  TIME_LIMIT_MINUTES: 'entityEditor.changes.fields.timeLimit',
};

@Component({
  selector: 'app-entity-editor-dialog',
  standalone: true,
  imports: [
    StickyActionsDirective,
    NgTemplateOutlet,
    AppDateTimePipe,
    AllowedItemsPickerComponent,
    OverlayFocusDirective,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericCheckbox,
    GenericConfirmModal,
    GenericDateTimeField,
    GenericDisclosure,
    GenericBreadcrumb,
    GenericIcon,
    GenericInput,
    GenericImportButton,
    GenericModal,
    GenericOptionCards,
    GenericPopover,
    GenericSearchField,
    GenericSegmented,
    GenericSelect,
    GenericSpinner,
    GenericStatusIcon,
    GenericSwitch,
    GenericTabs,
    GenericTextarea,
    GenericToast,
    GenericTooltip,
    HelpHintComponent,
    MonacoEditorComponent,
    ContentPreviewComponent,
    HtmlPageFrameComponent,
    RepositorySelectionPageComponent,
    Icon3dComponent,
    PrerequisitePickerComponent,
    RequirementsRulePanelComponent,
    TPipe,
  ],
  templateUrl: './entity-editor-dialog.component.html',
  styleUrls: [
    './entity-editor-dialog.component.css',
    './entity-editor-dialog.node-body.css',
    './entity-editor-dialog.fields.css',
    './entity-editor-dialog-content.component.css',
  ],
})
export class EntityEditorDialogComponent implements OnInit {
  protected readonly help = ROADMAP_HELP_TOPICS;
  readonly saving = input(false);
  readonly kind = input<EditorKind>('section');
  readonly heading = input('');
  readonly initialTitle = input('');
  readonly initialDescription = input('');
  readonly initialColor = input('#6366f1');
  readonly initialBiome = input<Biome>('meadow');
  readonly initialType = input<AttachmentType>('document');
  readonly initialUrl = input('');
  readonly initialNodeType = input<NodeType>('theory');
  readonly initialChallengeId = input('');
  /** Title the Motor answered for a challenge that may not be in the pool yet (hand-back). */
  readonly initialChallengeTitle = input('');
  /** Whether the challenge was just created and returned to this drawer (announcement). */
  readonly initialChallengeCreatedNotice = input(false);
  readonly initialIsMandatory = input(true);
  readonly initialLivesPolicy = input<LivesPolicy>('STANDARD');
  /**
   * The node being created is the recovery one: its profile is fixed to recovery, because the
   * point of creating it is to give a student their lives back.
   */
  readonly recoveryOnly = input(false);
  readonly initialAvailable = input(true);
  /** The Motor archived the saved challenge (T-32.1): the dialog explains how to fix the node. */
  readonly challengeUnavailable = input(false);
  /** Who is editing the node: the quiz questions of a challenge are offered only to its author. */
  readonly currentUserId = input<string | null>(null);
  /** How the saved node uses the AI (backend `ai_mode`); absent on a node saved before the modes. */
  readonly initialAiMode = input<AiMode | null>(null);
  /** How far the saved node's agent goes (backend `agent_level`). */
  readonly initialAgentLevel = input<AgentLevel | null>(null);
  /** A student already started an attempt on the node: its AI options are read only. */
  readonly initialAiLocked = input(false);
  /** An administrator manages every challenge, as in the catalog. */
  readonly isAdmin = input(false);
  readonly initialIconKey = input<IconKey | undefined>(undefined);
  /** Courses material the reading node is linked to (HU-04); undefined when none. */
  readonly initialContentId = input<string | undefined>(undefined);
  /** Published GitHub repository attached to this reading, when its selection can be edited. */
  readonly repositoryContentId = input<string | undefined>(undefined);
  /** Type and address of the material attached to an existing node, when Courses exposes it. */
  readonly initialResourceType = input<'FILE' | 'LINK' | 'VIDEO_EXTERNAL' | 'GITHUB_REPO' | null>(
    null,
  );
  readonly initialResourceUrl = input<string | null>(null);
  readonly initialResourceFormat = input<RichContentFormat | null>(null);
  /** A saved HTML or Markdown resource opens directly in its source workspace. */
  readonly openRichContentFormat = input<RichContentFormat | null>(null);
  /** Files of the unit the reading node can be linked to, as read from Courses (T-04.3). */
  readonly materials = input<MaterialChoices>({ status: 'unmatched', materials: [] });
  /** Motor challenges of both modalities a challenge node can link to (HU-47). */
  readonly challengePool = input<ChallengePoolCatalog>(emptyChallengePoolCatalog());
  /** Retries reported by the Motor (P-23): shown read-only, never edited here. */
  readonly retriesFromMotor = input<number | null>(null);
  /**
   * Everything the linked challenge already carries in the Motor. A node that sets no override
   * shows these values as the ones it inherits; `null` means the Motor decides.
   */
  readonly challengeDefaults = input<MotorChallengeDefaults | null>(null);
  /** Whether the course has the platform AI on. A course with it off turns the node's AI off. */
  readonly aiEnabled = input(true);
  /** Whether the saved node already uses the AI (backend `uses_ai`); null means it inherits. */
  readonly initialUsesAi = input<boolean | null>(null);
  /** Assistants the saved node already asks for (backend `ai_roles`); absent means inherit. */
  readonly initialAiRoles = input<readonly AiRole[] | null | undefined>(undefined);
  /** Availability window of the node, as ISO-8601 instants; absent means no bound. */
  readonly initialAvailableFrom = input<string | undefined>(undefined);
  readonly initialAvailableUntil = input<string | undefined>(undefined);
  /** A new node restored from a draft that was «Siempre disponible» starts with the switch on. */
  readonly initialAlwaysAvailable = input(false);
  /** Attempts override and time limit of a challenge node; absent leaves them unset. */
  readonly initialAllowedRetries = input<number | undefined>(undefined);
  readonly initialTimeLimitMinutes = input<number | undefined>(undefined);
  readonly initialItemEffects = input<readonly ItemEffect[] | undefined>(undefined);
  /** New nodes are always created available (backend default); the flag is edited afterwards. */
  readonly isNew = input(false);
  /** Whether the current role can complete the authoring flow this button starts. */
  readonly canCreateChallenge = input(false);
  readonly challengeAuthoring = input(false);
  /**
   * The editor sits inside a page that draws its own title and steps (the node creation pages):
   * the editor's header and tab strip are left out, and the page drives `activeTab` instead.
   */
  readonly hostedOnPage = input(false);
  /** Hides the node type: a challenge node takes it from the challenge chosen in the list. */
  readonly hideNodeType = input(false);
  /** The graph picker fixes the modality before opening this editor. */
  readonly lockChallengeType = input(false);

  /**
   * Saved difficulty of a challenge node. Only the difficulty is offered: the backend does not
   * store other per-course parameters yet, and the retries belong to the Motor (P-23).
   */
  readonly initialDifficulty = input<Difficulty | undefined>(undefined);
  /** Effective PAR-01 options of the cohort. */
  readonly difficultyOptionsInput = input<readonly DifficultyOption[]>([
    { key: 'easy', xp: 100 },
    { key: 'medium', xp: 250 },
    { key: 'hard', xp: 500 },
  ]);
  /** PAR-13 retry ceiling of the cohort, or null when unknown. */
  readonly maxRetries = input<number | null>(null);
  /** PAR-20 default for an exam, already in minutes, or null when unknown. */
  readonly defaultExamTimeLimitMinutes = input<number | null>(null);

  /** What the rule of the node can require: the nodes above it in its unit (HU-06). */
  readonly ruleCandidates = input<readonly RuleCandidate[]>([]);
  /** Saved prerequisites of the node, the starting point of the rule section. */
  readonly initialRuleIds = input<readonly string[]>([]);
  /** Saved mode of the rule, the starting point of the rule section. */
  readonly initialRuleMode = input<PrerequisiteMode>('AND');
  /**
   * The node has a rule with groups (HU-59): the checkboxes here cannot say it, so the rule is
   * left alone and the teacher is sent to the rules editor.
   */
  readonly rulesCombined = input(false);
  /** Full tree the host offers to the picker; the map builds it from every mandatory node. */
  readonly ruleOptions = input<PrerequisiteOptions>(NO_PREREQUISITE_OPTIONS);
  /** Saved rule when it has groups (HU-59); absent leaves the flat fields as the whole rule. */
  readonly initialRule = input<RuleGroup | undefined>(undefined);

  /** A new reading can send the teacher to upload its resource (the host handles it). */
  readonly canAddResource = input(false);
  /** The Courses section for publications; absent for course-level OWN-unit content. */
  readonly allowHtmlPage = input(true);
  /** Destination for an inline upload started from this drawer. */
  readonly courseCohortId = input<string | null>(null);
  /** Saved node being edited; its edit history is read from here. Absent on a new node. */
  readonly nodeId = input<string>();
  readonly courseSectionId = input<string>();
  /** The reading comes back from uploading its resource: link it once it is listed. */
  readonly pendingLink = input<PendingLink | null>(null);

  /**
   * Batch mode: the page owns the steps, so a step change is asked for through `stepRequested`
   * instead of changing `activeTab` here.
   */
  readonly batchMode = input(false);
  readonly stepRequested = output<NodeEditorTab>();
  /** Replaces the label of the save button when set. */
  readonly saveLabelOverride = input<string | null>(null);

  readonly saveResult = output<EditorResult>();
  /** The teacher leaves to upload the resource: carries what was typed, to come back to it. */
  readonly addResource = output<EditorResult>();
  /** The teacher leaves to write an HTML page for the reading, carrying what was typed. */
  readonly addHtmlPage = output<EditorResult>();
  /** The resource uploaded meanwhile got linked on its own: the host confirms it (a toast). */
  readonly materialLinked = output<string>();
  /** Emitted after an inline upload so the host refreshes its material cache. */
  readonly resourceUploaded = output<string>();
  readonly cancelled = output<void>();
  /** The teacher asks to read the materials again after Courses failed. */
  readonly retryMaterials = output<void>();
  /** The teacher asks to read the Motor challenge pool again after it failed (HU-47). */
  readonly retryChallengePool = output<void>();
  /** Another challenge was picked (or the type cleared it): the host reads its Motor retries. */
  readonly challengeSelected = output<string>();

  /**
   * Another professor saved the challenge while this dialog is open: the inherited values the
   * screen shows are stale, so the host reads them again. Emitted before the notices.
   */
  readonly challengeChanged = output<void>();

  /** Challenge version this dialog already knows: a newer one is another professor's save. */
  private seenChallengeVersion: number | null = null;
  /** Node and challenge the watch is primed for, so a switch rebaselines instead of warning. */
  private watchKey = '';
  private changeTimer: ReturnType<typeof setInterval> | null = null;
  private professorsByName: Map<string, string> | null = null;

  /**
   * Asks whether another professor changed the node or its challenge while this dialog is open,
   * and tells the teacher who changed what. The Motor keeps a version per save of the challenge
   * and the roadmap an edit log per node, so both answers name the fields and the author.
   */
  private startChangeWatch(): void {
    this.stopChangeWatch();
    if (typeof document === 'undefined') return;
    this.changeTimer = setInterval(() => {
      if (this.document.visibilityState === 'visible') void this.pollChanges();
    }, CHANGE_WATCH_INTERVAL_MS);
  }

  private stopChangeWatch(): void {
    if (this.changeTimer === null) return;
    clearInterval(this.changeTimer);
    this.changeTimer = null;
  }

  private async pollChanges(): Promise<void> {
    await this.pollChallengeChange();
  }

  /** A newer challenge version is another save: first read primes, a later one is announced. */
  private async pollChallengeChange(): Promise<void> {
    const challengeId = this.challengeId().trim();
    if (!challengeId) return;
    try {
      const versions = await firstValueFrom(
        this.challenges.getChallengeVersions(challengeId, { context: skipErrorToast() }),
      );
      const latest = [...versions].sort((a, b) => b.versionNumber - a.versionNumber)[0];
      if (!latest) return;
      if (this.seenChallengeVersion === null) {
        this.seenChallengeVersion = latest.versionNumber;
        return;
      }
      if (latest.versionNumber <= this.seenChallengeVersion) return;
      this.seenChallengeVersion = latest.versionNumber;
      await this.announceChallengeChange(latest);
    } catch {
      // The watch is optional: a failed read says nothing and the next tick asks again.
    }
  }

  private async announceChallengeChange(version: ChallengeVersion): Promise<void> {
    const fields = version.changedFields.filter(field => CHALLENGE_CHANGE_LABELS[field]);
    this.challengeChanged.emit();
    const teacher = await this.teacherName(version.createdBy);
    if (!fields.length) {
      this.notifyChange(this.i18n.t('entityEditor.changes.challengeSettings', { teacher }));
      return;
    }
    this.notifyChange(
      this.changeNotice(
        teacher,
        CHALLENGE_CHANGE_LABELS[fields[0]],
        this.challengeValueOf(fields[0], version),
      ),
    );
    if (fields.length > 1) {
      this.notifyChange(
        this.i18n.t('entityEditor.changes.more', { teacher, count: fields.length - 1 }),
      );
    }
  }

  private changeNotice(teacher: string, labelKey: string, value: string | null): string {
    const field = this.i18n.t(labelKey);
    return value === null
      ? this.i18n.t('entityEditor.changes.fieldOnly', { teacher, field })
      : this.i18n.t('entityEditor.changes.field', { teacher, field, value });
  }

  /** New value of a changed challenge field, as the editor shows it; null for long texts. */
  private challengeValueOf(field: string, version: ChallengeVersion): string | null {
    switch (field) {
      case 'DIFFICULTY':
        return this.difficultyLabel(version.difficulty);
      case 'RETRIES':
        return String(version.retries);
      case 'APPROVAL_THRESHOLD':
        return String(version.approvalThreshold);
      case 'DUE_DATE':
        return version.dueDate
          ? new Date(version.dueDate).toLocaleDateString(this.i18n.lang())
          : this.i18n.t('entityEditor.changes.noDate');
      case 'TIME_LIMIT_MINUTES': {
        const minutes = version.settings?.timeLimitMinutes ?? null;
        return minutes === null
          ? this.i18n.t('entityEditor.changes.noLimit')
          : this.i18n.t('entityEditor.changes.minutes', { minutes });
      }
      default:
        // Title and description are long: naming the field is the notice.
        return null;
    }
  }

  private notifyChange(message: string): void {
    this.toast.show('warning', message, undefined, CHANGE_NOTICE_TIMEOUT_MS);
  }

  /** Name of the professor who saved, from the course staff; «Otro profesor» when unknown. */
  private async teacherName(userId: string | null): Promise<string> {
    const unknown = this.i18n.t('entityEditor.changes.unknownTeacher');
    if (!userId) return unknown;
    if (!this.professorsByName) {
      try {
        const professors = await firstValueFrom(this.courses.getProfessors({ quiet: true }));
        this.professorsByName = new Map(
          professors.map(professor => [professor.id.toLowerCase(), professor.name]),
        );
      } catch {
        this.professorsByName = new Map();
      }
    }
    return this.professorsByName.get(userId.toLowerCase()) ?? unknown;
  }

  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly correctorRubricService = inject(AiCorrectorRubricService);
  private readonly document = inject(DOCUMENT);
  private readonly challenges = inject(ChallengesService);
  private readonly courses = inject(CoursesService);
  private readonly toast = inject(ToastService);
  private readonly port = inject(RoadmapDataPort, { optional: true });
  private readonly courseContentService = inject(CourseContentService, { optional: true });
  private readonly courseHtmlPageService = inject(CourseHtmlPageService, { optional: true });

  /** Name students see on the roadmap node. */
  readonly title = signal('');
  private lastInitialTitle = '';
  private lastHandledChallengeId = '';
  private userEditedTitle = false;
  readonly description = signal('');
  readonly color = signal('#6366f1');
  readonly biome = signal<Biome>('meadow');
  readonly type = signal<AttachmentType>('document');
  readonly url = signal('');
  readonly nodeType = signal<NodeType>('theory');
  readonly challengeId = signal('');
  private readonly currentUrl = injectCurrentUrl();
  /** Read-only page of the chosen challenge, scoped to the active organization. */
  readonly challengeViewHref = computed(() =>
    scopeOrganizationPath(
      organizationPathPrefix(this.currentUrl()),
      `/challenges/${encodeURIComponent(this.challengeId())}/view`,
    ),
  );
  /**
   * Motor preview of the linked challenge: statement, retries, level and time limit (T-37).
   * Teaching staff may read the preview of any challenge (issue #302). The resource cancels the
   * previous read when the id changes; while it loads or after a failure the hints read nothing.
   * error-toast-exempt: the hints are optional detail; without them the field stays empty and the Motor decides.
   */
  private readonly previewResource = rxResource({
    params: () => this.challengeId().trim() || undefined,
    stream: ({ params }) =>
      this.challenges.getChallengePreview(params, { context: skipErrorToast() }),
  });
  /** What the Motor answers for the linked challenge (T-37): retries, level and time limit. */
  readonly previewedChallenge = computed<ChallengePreview | null>(() => {
    const resource = this.previewResource;
    if (resource.isLoading() || resource.error() || !resource.hasValue()) return null;
    return resource.value();
  });
  /**
   * Title the Motor answered for the linked challenge (T-51): the selector labelled such a
   * challenge "not in the catalog" only because nobody had its title at hand.
   */
  readonly resolvedChallengeTitle = computed(() => this.previewedChallenge()?.title ?? '');
  /** Name help under the title field: which name the field shows for each kind of node. */
  readonly titleHint = computed(() => {
    this.i18n.lang();
    if (this.kind() !== 'node') return '';
    if (this.isChallengeType() && !!this.challengeId().trim()) {
      return this.i18n.t('entityEditor.linkedChallengeNameHint');
    }
    return this.i18n.t('entityEditor.nodeNameHint');
  });
  readonly isMandatory = signal(true);
  readonly livesPolicy = signal<LivesPolicy>('STANDARD');
  /** Whether the node uses the platform AI; forced off while the course has the AI disabled. */
  readonly usesAi = signal(false);
  /** Chosen exam AI level: the one pill of the rules card, which also decides the node's mode. */
  readonly aiTutorChoice = signal<AiTutorMode>(DEFAULT_TUTOR_MODE);
  readonly available = signal(true);
  readonly iconKey = signal<IconKey | undefined>(undefined);
  readonly contentId = signal(NO_MATERIAL);
  /** Whether the material field was left once: only then does a missing material show as an error. */
  readonly materialTouched = signal(false);
  /** What the teacher last tried without material: «Siguiente» or «Guardar», for its message. */
  private readonly materialAttempt = signal<'advance' | 'save'>('save');
  /** Rule of the node: what has to be completed before it (edited in this same dialog). */
  readonly ruleIds = signal<string[]>([]);
  readonly ruleMode = signal<PrerequisiteMode>('AND');
  readonly selecting = signal(false);
  private readonly ruleDraft = signal<RequirementDraft | null>(null);
  readonly ruleMarked = signal<readonly string[]>([]);
  readonly ruleAnnouncement = signal('');

  readonly difficulty = signal<Difficulty>('MEDIUM');

  // Window and challenge limits: the fields keep the `datetime-local` text the teacher types, and
  // the counters their raw text, so an empty field stays empty instead of turning into a zero.
  readonly availableFromField = signal('');
  /** «Now» as the field writes it, read once when the dialog opens. */
  private readonly nowField = signal(dateTimeFieldValue(new Date()));
  readonly availableUntilField = signal('');
  /**
   * «Siempre disponible»: the node is saved with no window. The dates stay in their fields,
   * disabled, so turning it off again brings back what the teacher had.
   */
  readonly alwaysAvailable = signal(false);
  readonly allowedRetriesField = signal('');
  readonly timeLimitField = signal('');
  /** Effects of the items the node allows, as the editor keeps them. */
  readonly itemEffects = signal<ItemEffect[]>([]);
  readonly itemOffers = input<readonly CourseCatalogManageOffer[]>([]);

  /** Open tab of the node editor; the other kinds show their whole form at once. */
  readonly activeTab = signal<NodeEditorTab>('identity');
  private readonly nodeTabs = viewChild<GenericTabs>('nodeTabs');
  private readonly repositoryEditor = viewChild(RepositorySelectionPageComponent);
  private pendingRepositoryTab: NodeEditorTab | null = null;
  private pendingRepositoryNodeSave = false;
  /** Edit log of the node, read the first time the history tab opens. */
  readonly editLog = signal<readonly NodeEditLogEntry[] | null>(null);
  readonly editLogFailed = signal(false);
  /** Prefix `GenericTabs` derives the tab and panel ids from; the panels below repeat them. */
  protected readonly tabPrefix = TAB_PREFIX;

  // Filters of the challenge list: name, modality and difficulty.
  readonly challengeSearch = signal('');
  readonly challengeTypeFilter = signal<ChallengeTypeFilter>('ALL');
  readonly challengeDifficultyFilter = signal<Difficulty>('ALL');
  readonly challengeCreatedNotice = signal(false);
  /** The handed-back challenge whose "created" notice was already raised. */
  private noticedChallengeId: string | null = null;

  /** New readings wait for the teacher to explicitly choose their content source. */
  readonly materialSource = signal<MaterialSource | undefined>(undefined);
  readonly uploadModalOpen = signal(false);
  readonly isUploadDragging = signal(false);
  readonly selectedUploadFiles = signal<File[]>([]);
  readonly uploadingResource = signal(false);
  readonly uploadError = signal('');
  readonly resourceLimitError = signal('');
  readonly publishedResources = signal<readonly PublishedResource[]>([]);
  /** The resource added and not published yet: it is created together with the node. */
  readonly pendingResource = signal<PendingResource | null>(null);
  /** Why publishing the pending resource failed when the node was saved. */
  readonly commitError = signal('');
  readonly pendingResourceId = PENDING_RESOURCE_ID;
  /** The card the resource list shows for the pending resource. */
  private readonly pendingCard = computed<PublishedResource | null>(() => {
    const pending = this.pendingResource();
    if (!pending) return null;
    const { source } = pending;
    return {
      id: PENDING_RESOURCE_ID,
      title: pending.title,
      contentType: source.kind === 'external' ? source.type : 'FILE',
      ...(source.kind === 'rich' ? { richContentFormat: source.format } : {}),
      ...(source.kind === 'external' ? { externalType: source.type, externalUrl: source.url } : {}),
    };
  });
  readonly resourcePublishedNotice = signal(false);
  readonly resourceRemovalOpen = signal(false);
  readonly resourceToRemove = signal<PublishedResource | null>(null);
  readonly removingResourceId = signal<string | null>(null);
  readonly resourceRemovalError = signal('');
  private resourcePublishedNoticeTimer: ReturnType<typeof setTimeout> | null = null;
  readonly fileAccept = CONTENT_FILE_ACCEPT;
  readonly externalModalOpen = signal(false);
  /** Resource being edited in place: its URL is rewritten on the node, nothing is published. */
  private readonly editingResource = signal<PublishedResource | null>(null);
  /** File being replaced: the new upload takes its place and the old content is removed. */
  private readonly replacingResource = signal<PublishedResource | null>(null);
  readonly externalResourceType = signal<ExternalResourceType>('LINK');
  readonly externalUrl = signal('');
  readonly externalUrlNotice = signal<YouTubeLinkNotice | null>(null);
  readonly youtubeNoticeTitle = youTubeNoticeTitleKey;
  readonly youtubeNoticeBody = youTubeNoticeBodyKey;
  private autoSwitched = false;
  readonly externalError = signal('');
  readonly htmlEditorOpen = signal(false);
  readonly richContentFormat = signal<RichContentFormat>('html');
  readonly richContentEditorTab = signal<RichContentEditorTab>('edit');
  /** Each format owns a distinct draft; switching syntax never converts or overwrites it. */
  readonly richContentSources = signal<Record<RichContentFormat, string>>({
    html: '',
    markdown: '',
  });
  private readonly richContentBaseline = signal<Record<RichContentFormat, string>>({
    html: '',
    markdown: '',
  });
  readonly richContentSource = computed(() => this.richContentSources()[this.richContentFormat()]);
  /** Format the teacher asked for while the current one has text and the target is empty. */
  readonly pendingFormatSwitch = signal<RichContentFormat | null>(null);
  /** A file the teacher picked that would replace text the format already has: waits for the OK. */
  readonly pendingFileImport = signal<{
    format: RichContentFormat;
    source: string;
    file: File;
  } | null>(null);
  /** Values for the replace-file question: the format as the teacher reads it and the file name. */
  readonly fileImportParams = computed(() => {
    const pending = this.pendingFileImport();
    return {
      format: pending?.format === 'markdown' ? 'Markdown' : 'HTML',
      name: pending?.file.name ?? '',
    };
  });
  /** What the format selector shows: the real format, or the target while the switch is asked. */
  readonly formatSelection = linkedSignal<string>(() => this.richContentFormat());
  /** HTML the last Markdown conversion wrote: while the teacher leaves it untouched it counts as empty. */
  private lastGeneratedHtml: string | null = null;
  /** Names the other format when it still holds a draft, so the teacher knows it is kept. */
  readonly otherFormatKeptName = computed(() => {
    const other: RichContentFormat = this.richContentFormat() === 'html' ? 'markdown' : 'html';
    if (!this.richContentSources()[other].trim()) return null;
    return other === 'html' ? 'HTML' : 'Markdown';
  });
  readonly hasUnsavedRichContent = computed(() => {
    const sources = this.richContentSources();
    const baseline = this.richContentBaseline();
    return sources.html !== baseline.html || sources.markdown !== baseline.markdown;
  });
  readonly richContentLeaveConfirmationOpen = signal(false);
  private pendingRichContentExit: RichContentExit | null = null;
  readonly htmlLoading = signal(false);
  readonly htmlSaving = signal(false);
  readonly htmlSaveError = signal('');
  readonly htmlFileError = signal('');
  readonly htmlFileAccept = '.html,.htm,.md,.markdown,text/html,text/markdown';
  /** Size of what would be published: the Markdown as written, or the sanitized HTML. */
  private readonly htmlBytes = computed(() =>
    htmlPageBytes(
      this.richContentFormat() === 'markdown'
        ? this.richContentSource()
        : sanitizeHtmlPage(this.richContentSource()).html,
    ),
  );
  readonly htmlTooLarge = computed(() => this.htmlBytes() > HTML_PAGE_MAX_BYTES);
  /** The counter under the code, in KB like the course HTML page editor's. */
  readonly htmlSizeKb = computed(() => Math.max(1, Math.ceil(this.htmlBytes() / 1024)));
  readonly htmlMaxKb = Math.round(HTML_PAGE_MAX_BYTES / 1024);
  readonly htmlIsEmpty = computed(() =>
    this.richContentFormat() === 'markdown'
      ? !this.richContentSource().trim()
      : !sanitizeHtmlPage(this.richContentSource()).html.replace(/<[^>]*>|&nbsp;|\s/g, ''),
  );
  readonly htmlCanSave = computed(
    () =>
      !!this.courseCohortId() &&
      !!this.title().trim() &&
      !this.htmlLoading() &&
      !this.htmlSaving() &&
      !this.htmlIsEmpty() &&
      !this.htmlTooLarge(),
  );
  /** The author can switch between writing source and checking the student-facing result. */
  readonly richContentEditorTabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'edit', label: this.i18n.t('entityEditor.richContentEditTab') },
      { id: 'preview', label: this.i18n.t('entityEditor.richContentPreviewTab') },
    ];
  });
  /** The same sanitized and sandboxed HTML document that students receive. */
  readonly htmlPreviewDocument = computed(() =>
    renderHtmlPage(
      this.richContentSource(),
      this.title().trim() || this.i18n.t('entityEditor.richContentPreviewFallbackTitle'),
      this.i18n.lang(),
    ),
  );
  /** The exact Markdown viewer students use, with the editor source as its input. */
  readonly markdownPreview = computed<ContentPreview>(() => ({
    kind: 'markdown',
    text: this.richContentSource(),
    truncated: false,
  }));
  /** Resource currently linked to an existing reading; fall back to its node name while loading. */
  readonly currentLinkedResource = computed<PublishedResource | null>(() => {
    if (this.contentId() === NO_MATERIAL) return null;
    // A new node that arrives with a preloaded resource shows it; without one there is nothing to show.
    if (this.isNew() && !this.initialContentId()) return null;
    const material = this.materials().materials.find(entry => entry.contentId === this.contentId());
    const externalType = this.initialResourceType();
    const richContentFormat = this.initialResourceFormat();
    const externalUrl = this.initialResourceUrl();
    return {
      id: this.contentId(),
      title: material?.title ?? this.title().trim(),
      ...(externalType ? { contentType: externalType } : {}),
      ...(richContentFormat ? { richContentFormat } : {}),
      ...(externalType === 'LINK' || externalType === 'VIDEO_EXTERNAL' ? { externalType } : {}),
      ...(externalUrl ? { externalUrl } : {}),
    };
  });

  readonly visibleResources = computed<readonly PublishedResource[]>(() => {
    this.i18n.lang();
    const pending = this.pendingCard();
    // A node has one resource: the one waiting to be published is the one it will have.
    if (pending) return [pending];
    const resources = this.publishedResources();
    const current = this.currentLinkedResource();
    return current && !resources.some(resource => resource.id === current.id)
      ? [current, ...resources]
      : resources;
  });

  /** A theoretical node can be associated with exactly one file or external resource. */
  readonly hasAssociatedResource = computed(
    () =>
      this.contentId() !== NO_MATERIAL ||
      this.publishedResources().length > 0 ||
      this.pendingResource() !== null,
  );
  /** Title of the resource linked on the way back, for the notice. */
  readonly linkedName = signal('');
  /** File linked on its own on the way back: marked as linked while it stays the chosen one. */
  readonly linkedContentId = signal('');
  readonly showLinkedMark = computed(
    () => !!this.linkedContentId() && this.contentId() === this.linkedContentId(),
  );
  /** Set once the initial values are applied, so linking on the way back is not overwritten. */
  private readonly initialized = signal(false);
  /** What the form held when it opened; closing asks before discarding anything changed since. */
  private readonly formBaseline = signal<string | null>(null);
  /** Something was changed and not saved: closing the drawer asks first. */
  readonly formDirty = computed(() => {
    const baseline = this.formBaseline();
    return baseline !== null && baseline !== this.formFingerprint();
  });
  /** Opens the «discard the node changes?» confirmation. */
  readonly discardConfirmationOpen = signal(false);

  /** Offers every resource source when the hosting Courses section can publish it. */
  readonly offerResourceChoice = computed(() => this.kind() === 'node' && this.canAddResource());
  /** Opens the confirmation before the node's one resource is replaced. */
  readonly replaceConfirmOpen = signal(false);
  /** The teacher confirmed the replacement: the source cards show again to pick the new one. */
  readonly replaceChoiceOpen = signal(false);
  /** A node shows one resource: the cards pick it, or appear to replace the one it has. */
  readonly showSourceCards = computed(
    () => this.offerResourceChoice() && (!this.hasAssociatedResource() || this.replaceChoiceOpen()),
  );

  /** Existing readings keep their chosen file visible; new ones reveal it after the source choice. */
  readonly materialSourceOptions = computed<GenericOptionCard[]>(() => {
    this.i18n.lang();
    const options: GenericOptionCard[] = [
      {
        value: 'new',
        icon: 'upload',
        title: this.i18n.t('entityEditor.materialSourceNew'),
        description: this.i18n.t('entityEditor.materialSourceNewHint'),
      },
      {
        value: 'link',
        icon: 'link',
        title: this.i18n.t('entityEditor.materialSourceLink'),
        description: this.i18n.t('entityEditor.materialSourceLinkHint'),
      },
      {
        value: 'video',
        icon: 'video',
        title: this.i18n.t('entityEditor.materialSourceVideo'),
        description: this.i18n.t('entityEditor.materialSourceVideoHint'),
      },
      ...(this.allowHtmlPage()
        ? [
            {
              value: 'html' as const,
              icon: 'edit' as const,
              title: this.i18n.t('entityEditor.materialSourceRichContentMarkdown'),
              description: this.i18n.t('entityEditor.materialSourceRichContentMarkdownHint'),
            },
          ]
        : []),
    ];

    const titleMissing = !this.title().trim();
    if (!titleMissing) return options;

    return options.map(option => ({
      ...option,
      disabled: true,
    }));
  });

  /**
   * Options of the material selector: the files of the unit and, when the linked material is no
   * longer listed by Courses, an entry for it so opening the dialog does not unlink it. There is
   * no "no material" option: a reading node always has its content.
   */
  readonly materialOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const options: GenericSelectOption[] = this.materials().materials.map(m => ({
      value: m.contentId,
      label: m.title,
    }));
    const current = this.contentId();
    if (current !== NO_MATERIAL && !options.some(option => option.value === current)) {
      options.push({ value: current, label: this.i18n.t('entityEditor.materialMissing') });
    }
    return options;
  });

  /** The archived challenge is still the chosen one: the teacher has to pick another (T-32.2). */
  readonly archivedChallengeChosen = computed(
    () =>
      this.challengeUnavailable() &&
      !!this.initialChallengeId() &&
      this.challengeId() === this.initialChallengeId(),
  );

  /**
   * Another challenge was picked for an archived one but the node is still off: the backend does
   * not turn it on by itself, so the dialog reminds it (T-32.2).
   */
  readonly reenableHint = computed(
    () => this.challengeUnavailable() && !this.archivedChallengeChosen() && !this.available(),
  );

  /** Explains where the options come from, or why there are none. */
  readonly materialHint = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.materials().materials.length > 0
        ? 'entityEditor.materialHintFiles'
        : 'entityEditor.materialHintNone',
    );
  });

  /** Modality of the Motor catalog the current node type reads (HU-47). */
  readonly challengePoolType = computed<ChallengePoolType | undefined>(() =>
    challengePoolTypeOf(this.nodeType()),
  );

  /** Loading/empty/error/ready state of the pool for the current node type (HU-47). */
  readonly challengePoolChoices = computed<ChallengePoolChoices>(() => {
    const type = this.challengePoolType();
    return type ? this.challengePool()[type] : { status: 'empty', challenges: [] };
  });

  /**
   * Both modalities of the catalog together: the list filters by type itself, and choosing a
   * challenge sets the node type. It waits while either modality loads, and a failed modality is
   * reported unless the other one still has challenges to offer.
   */
  readonly challengeCatalog = computed<ChallengePoolChoices>(() => {
    const { PRACTICAL, THEORETICAL } = this.challengePool();
    if (PRACTICAL.status === 'loading' || THEORETICAL.status === 'loading') {
      return { status: 'loading', challenges: [] };
    }
    const pooled = [...THEORETICAL.challenges, ...PRACTICAL.challenges];
    const linked = this.linkedOutOfPool();
    const challenges =
      linked && !pooled.some(c => c.challengeId === linked.challengeId)
        ? [linked, ...pooled]
        : pooled;
    if (challenges.length) return { status: 'ready', challenges };
    const failed = PRACTICAL.status === 'error' || THEORETICAL.status === 'error';
    return { status: failed ? 'error' : 'empty', challenges };
  });

  /**
   * The challenge the node arrives linked to when the pool cannot list it: the pool only holds
   * published challenges, so one just authored from this node (still a draft) is listed from what
   * the node knows, and shows selected instead of an empty catalog. Null without a known title,
   * type and difficulty, or when the challenge is archived (its own notice covers it).
   */
  private readonly linkedOutOfPool = computed<ChallengePoolItem | null>(() => {
    const challengeId = this.initialChallengeId();
    const title = this.initialChallengeTitle().trim();
    const type = challengePoolTypeOf(this.initialNodeType());
    const difficulty = this.initialDifficulty();
    if (!challengeId || !title || !type || !difficulty || this.challengeUnavailable()) return null;
    return { challengeId, type, title, difficulty, authorId: '' };
  });

  /**
   * What the hidden live line reads when a notice appears (missing material, catalog failed or
   * empty). The line is always in the dialog, so the change is announced; the callouts are not
   * live regions themselves (RM-07), since they are created already filled.
   */
  readonly liveNotice = computed(() => {
    this.i18n.lang();
    const read = (title: string, body: string): string =>
      `${this.i18n.t(title)} ${this.i18n.t(body)}`;
    if (this.kind() !== 'node') return '';
    if (!this.supportsChallengeConfig()) return '';
    if (this.challengeCreatedNotice()) {
      return read('entityEditor.challengeCreatedTitle', 'entityEditor.challengeCreatedBody');
    }
    switch (this.challengeCatalog().status) {
      case 'error':
        return read('challengePool.errorTitle', 'challengePool.errorKeep');
      case 'empty':
        return read('challengePool.emptyTitle', 'entityEditor.challengeList.emptyBody');
      default:
        return '';
    }
  });

  /** Whether the list can be searched and filtered: not while loading, failed or empty. */
  readonly challengeListShown = computed(() => {
    const status = this.challengeCatalog().status;
    return status !== 'loading' && status !== 'error' && status !== 'empty';
  });

  /** Challenges that pass the filters, ordered by type and then by name. */
  readonly filteredChallenges = computed(() => {
    const query = this.challengeSearch().trim().toLowerCase();
    const type = this.challengeTypeFilter();
    const difficulty = this.challengeDifficultyFilter();
    // The one the node lost is not offered again: the pool does not say which are dados de baja,
    // but this one is known to be (the node arrives flagged), and picking it would change nothing.
    const lost = this.challengeUnavailable() ? this.initialChallengeId() : '';
    return this.challengeCatalog()
      .challenges.filter(
        c =>
          c.challengeId !== lost &&
          (!this.lockChallengeType() || c.type === this.challengePoolType()) &&
          (this.lockChallengeType() || type === 'ALL' || c.type === type) &&
          (difficulty === 'ALL' || c.difficulty.toUpperCase() === difficulty) &&
          (!query || c.title.toLowerCase().includes(query)),
      )
      .sort((a, b) => a.type.localeCompare(b.type) || a.title.localeCompare(b.title));
  });

  readonly challengeTypeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return (['ALL', 'THEORETICAL', 'PRACTICAL'] as const).map(value => ({
      value,
      label: this.i18n.t(`entityEditor.challengeList.types.${value}`),
    }));
  });

  /**
   * Difficulty filter of the picker: the keys of the cohort's PAR-01 catalogue plus the three base
   * ones, so a custom key is listed too and no option appears twice.
   */
  readonly challengeDifficultyOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const keys = new Set<string>(['BASIC', 'MEDIUM', 'ADVANCED', ...this.difficultyKeys()]);
    return [
      { value: 'ALL', label: this.i18n.t('entityEditor.challengeList.allDifficulties') },
      ...[...keys].map(value => ({ value, label: this.difficultyLabel(value) })),
    ];
  });

  /** Keys the cohort's PAR-01 catalogue offers, normalized like the rest of the editor reads them. */
  private readonly difficultyKeys = computed<readonly string[]>(() =>
    // Uppercased so a cohort key never duplicates a base one; the filter compares that way too.
    this.difficultyOptionsInput().map(option => option.key.toUpperCase()),
  );

  /** Entries of the menu of a column title: the options of its filter, the first one clears it. */
  private filterItems(options: readonly GenericSelectOption[]): GenericMenuItem[] {
    return options.map(option => ({ id: option.value, label: option.label }));
  }

  /** Title of a column that filters: its name, or just the option chosen once the filter is on. */
  private columnLabel(
    column: string,
    options: readonly GenericSelectOption[],
    current: string,
  ): string {
    this.i18n.lang();
    if (current === 'ALL') return column;
    return options.find(option => option.value === current)?.label ?? current;
  }

  readonly challengeTypeItems = computed(() => this.filterItems(this.challengeTypeOptions()));
  readonly challengeDifficultyItems = computed(() =>
    this.filterItems(this.challengeDifficultyOptions()),
  );
  readonly typeColumnLabel = computed(() =>
    this.columnLabel(
      this.i18n.t('entityEditor.challengeList.columns.type'),
      this.challengeTypeOptions(),
      this.challengeTypeFilter(),
    ),
  );
  readonly difficultyColumnLabel = computed(() =>
    this.columnLabel(
      this.i18n.t('entityEditor.challengeList.columns.difficulty'),
      this.challengeDifficultyOptions(),
      this.challengeDifficultyFilter(),
    ),
  );

  setChallengeDifficultyFilter(value: string): void {
    // The list offers the base keys and the custom PAR-01 ones: any of the current options is
    // accepted, or picking a custom key would filter nothing.
    if (this.challengeDifficultyOptions().some(option => option.value === value)) {
      this.challengeDifficultyFilter.set(value);
    }
  }

  setChallengeTypeFilter(value: string): void {
    if (value === 'ALL' || value === 'THEORETICAL' || value === 'PRACTICAL') {
      this.challengeTypeFilter.set(value);
    }
  }

  /** Motor title remains authoritative while a newly authored challenge is absent from the pool. */
  readonly selectedChallengeTitle = computed(() => {
    const id = this.challengeId();
    const match = this.challengeCatalog().challenges.find(c => c.challengeId === id);
    if (match?.title?.trim()) return match.title;
    if (id && id === this.initialChallengeId() && this.initialChallengeTitle().trim()) {
      return this.initialChallengeTitle().trim();
    }
    // T-51: the Motor answered the title of a challenge the pool does not list yet.
    return this.resolvedChallengeTitle().trim();
  });

  /** The teacher asked to pick another challenge instead of the one chosen. */
  private readonly choosingAnotherChallenge = signal(false);

  /**
   * The chosen challenge as a summary instead of the whole list, whichever it is: just created in
   * the Motor, picked from the list, or already on a saved node. "Cambiar" brings the list back.
   * An archived one keeps the list on screen, so another can be picked.
   */
  readonly showChallengeSummary = computed(
    () =>
      !!this.challengeId() &&
      !this.archivedChallengeChosen() &&
      !this.choosingAnotherChallenge() &&
      !this.challengeSelectionOpen(),
  );

  readonly createdChallengeType = computed(() =>
    this.nodeType() === 'practical-challenge' ? 'PRACTICAL' : 'THEORETICAL',
  );

  /**
   * The "Editar preguntas" action of the chosen theoretical challenge, with the same rule as the
   * catalog panel: only its author or an administrator gets it, and an archived one shows it closed
   * while it is still the chosen one; a replacement picked for it is judged on its own.
   * Null when the action is not offered, so the generic "Editar" stays for practical challenges.
   */
  readonly chosenQuizEdit = computed<QuizEditAvailability | null>(() => {
    if (!this.canAuthorChallenge() || this.createdChallengeType() !== 'THEORETICAL') return null;
    const id = this.challengeId();
    const item = this.challengeCatalog().challenges.find(c => c.challengeId === id);
    const canManage = this.isAdmin() || (!!item && item.authorId === this.currentUserId());
    if (!offersQuizEdit({ type: 'THEORETICAL' }, canManage)) return null;
    return quizEditAvailability({
      status: this.archivedChallengeChosen() ? 'ARCHIVED' : 'PUBLISHED',
    });
  });

  /** A theoretical challenge someone else authored: neither its data nor its questions are ours. */
  readonly chosenChallengeLocked = computed(
    () =>
      this.canAuthorChallenge() &&
      this.createdChallengeType() === 'THEORETICAL' &&
      this.chosenQuizEdit() === null,
  );

  chooseAnotherChallenge(): void {
    this.choosingAnotherChallenge.set(true);
  }

  /** Name of the chosen challenge, or what is known of it when it is not in the catalog. */
  readonly selectedChallengeLabel = computed(() => {
    const selectedTitle = this.selectedChallengeTitle();
    this.i18n.lang();
    const id = this.challengeId();
    if (selectedTitle) return selectedTitle;
    const label = this.challengeOptions().find(o => o.value === id)?.label;
    return label !== undefined && label !== ''
      ? label
      : this.i18n.t('entityEditor.challengeList.untitled');
  });

  /**
   * Options of the challenge selector: the challenges of the current modality and, when the linked
   * challenge is no longer in the catalog, an entry for it so opening the dialog does not unlink it.
   */
  readonly challengeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const catalog = this.isExam() ? this.challengeCatalog() : this.challengePoolChoices();
    const options: GenericSelectOption[] = catalog.challenges.map(challenge => ({
      value: challenge.challengeId,
      label: challenge.title || this.i18n.t('entityEditor.challengeList.untitled'),
    }));
    // Only the challenge the node was saved with: a choice of the other modality is cleared by
    // changeNodeType, so it can never come back here.
    const current = this.challengeId();
    if (
      current &&
      current === this.initialChallengeId() &&
      !options.some(option => option.value === current)
    ) {
      options.unshift({
        value: current,
        label: this.challengeUnavailable()
          ? this.i18n.t('challengePool.currentArchived')
          : this.initialChallengeTitle().trim() ||
            this.resolvedChallengeTitle().trim() ||
            this.i18n.t('challengePool.currentMissing'),
      });
    }
    return options;
  });

  typeLabel = ATTACHMENT_TYPE_LABEL;
  types: AttachmentType[] = ['document', 'video', 'link', 'image', 'exercise'];
  nodeTypeLabel = NODE_TYPE_LABEL;
  nodeTypes: NodeType[] = ['theory', 'theoretical-challenge', 'practical-challenge', 'boss'];
  iconKeys = ICON_KEYS;
  iconKeyLabel = ICON_KEY_LABEL;

  /** The node editor is split in tabs; the other kinds keep their short form in one column. */
  readonly showTabs = computed(() => this.kind() === 'node');

  /**
   * TODO: remove the node history (tab, panel, log load) for good. It is hidden on every screen
   * for now (PR #2058 review); a node never saved has no history either way.
   */
  readonly showHistory = computed(() => false);

  /**
   * Tabs of the node editor. Rules only exist once the node has something it can require; the
   * icon, the lives policy and the difficulty live with the rest of the node configuration.
   */
  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    const tabs: GenericTabItem[] = [
      {
        id: 'identity',
        label: this.i18n.t('entityEditor.tabs.identity'),
        icon: 'scroll',
      },
      {
        id: 'availability',
        // A resource node only configures when it opens: the rest is the challenge's business.
        label: this.i18n.t(
          this.supportsChallengeConfig()
            ? 'entityEditor.tabs.availability'
            : 'entityEditor.tabs.availabilityResource',
        ),
        icon: 'sliders',
      },
    ];
    if (this.showRules()) {
      tabs.push({
        id: 'rules',
        label: this.i18n.t('entityEditor.tabs.rules'),
        icon: 'key',
        count: this.ruleLeafIds().length,
      });
    }
    if (this.showHistory()) {
      tabs.push({ id: 'history', label: this.i18n.t('entityEditor.tabs.history') });
    }
    return tabs;
  });

  /** Position of the current step among the tabs, or -1 for the panels without tabs. */
  private readonly stepIndex = computed(() =>
    this.tabs().findIndex(tab => tab.id === this.activeTab()),
  );

  /** First step of the wizard: nothing to go back to. */
  readonly isFirstStep = computed(() => this.stepIndex() <= 0);

  /** Last step: the only one that saves. A node without prerequisites ends on configuration. */
  readonly isLastStep = computed(() => {
    if (!this.showTabs()) return true;
    const tabs = this.tabs();
    return this.stepIndex() === tabs.length - 1;
  });

  /**
   * Whether the current step can be left. Only the information tab gates the way forward: a node
   * without a name, or a reading without its material, cannot be saved, and saying it here saves
   * the trip to the last step. The rest of
   * the form is checked when it is saved, where the blocking error already covers every tab.
   */
  readonly canAdvance = computed(
    () =>
      !this.titleError() &&
      !!this.title().trim() &&
      // A reading picks its material on the first step: without it the later steps lead to a
      // save that cannot happen.
      (this.kind() !== 'node' || this.nodeType() !== 'theory' || this.hasMaterial()),
  );

  /** Moves to the next step, or says what the current one is missing. */
  nextStep(): void {
    if (this.isLastStep()) return;
    if (!this.canAdvance()) {
      this.submitted.set(true);
      this.materialTouched.set(true);
      this.materialAttempt.set('advance');
      return;
    }
    const tabs = this.tabs();
    const next = tabs[this.stepIndex() + 1];
    if (next) this.onTabChange(next.id);
  }

  /** Saves a changed repository selection before leaving the information tab. */
  onTabChange(id: string): void {
    const tab = this.tabs().find(candidate => candidate.id === id);
    if (!tab || tab.id === this.activeTab()) return;
    const editor = this.repositoryEditor();
    if (this.activeTab() === 'identity' && editor?.hasUnsavedChanges()) {
      if (!editor.canSave()) {
        this.pendingRepositoryTab = null;
        this.pendingRepositoryNodeSave = false;
        queueMicrotask(() => {
          if (this.activeTab() === 'identity') this.nodeTabs()?.activeId.set('identity');
        });
        editor.save();
        return;
      }
      this.pendingRepositoryTab = tab.id as NodeEditorTab;
      // GenericTabs updates its model before emitting; keep its tab and panel together while saving.
      queueMicrotask(() => {
        if (this.activeTab() === 'identity') this.nodeTabs()?.activeId.set('identity');
      });
      editor.save();
      return;
    }
    this.goToTab(tab.id as NodeEditorTab);
  }

  /** Changes the step here, or asks the page to do it in batch mode. */
  private goToTab(id: NodeEditorTab): void {
    if (this.batchMode()) {
      this.stepRequested.emit(id);
      return;
    }
    this.activeTab.set(id);
  }

  /** The inline repository editor has saved its selection at the pinned commit. */
  onRepositorySaved(): void {
    const next = this.pendingRepositoryTab;
    this.pendingRepositoryTab = null;
    if (next) this.goToTab(next);
    if (this.pendingRepositoryNodeSave) {
      this.pendingRepositoryNodeSave = false;
      queueMicrotask(() => this.save());
    }
  }

  /** Drops a deferred tab or node save when the inline repository save fails or cannot start. */
  onRepositorySaveFailed(): void {
    this.pendingRepositoryTab = null;
    this.pendingRepositoryNodeSave = false;
    this.activeTab.set('identity');
    this.nodeTabs()?.activeId.set('identity');
  }

  /** Moves to the previous step; the first one has nowhere to go. */
  previousStep(): void {
    if (this.isFirstStep()) return;
    const previous = this.tabs()[this.stepIndex() - 1];
    if (previous) this.goToTab(previous.id as NodeEditorTab);
  }

  /** Label of a tab by id, so a panel heading reads exactly like the tab that opened it. */
  tabLabel(id: NodeEditorTab): string {
    return this.tabs().find(tab => tab.id === id)?.label ?? '';
  }

  /** `id` of the panel a tab controls; `GenericTabs` derives the tab's own id the same way. */
  tabPanelId(tab: NodeEditorTab): string {
    return `${TAB_PREFIX}-panel-${tab}`;
  }

  /** `id` of the tab controlling a panel, for the panel's `aria-labelledby`. */
  tabTabId(tab: NodeEditorTab): string {
    return `${TAB_PREFIX}-tab-${tab}`;
  }

  /** Portal creation may precede input binding; initialize only once Angular bound the inputs. */
  ngOnInit(): void {
    this.title.set(this.initialTitle());
    this.lastInitialTitle = this.initialTitle();
    this.description.set(this.initialDescription());
    this.color.set(this.initialColor());
    this.biome.set(this.initialBiome());
    this.type.set(this.initialType());
    this.url.set(this.initialUrl());
    this.nodeType.set(this.initialNodeType());
    this.challengeId.set(this.initialChallengeId());
    this.lastHandledChallengeId = this.initialChallengeId();
    this.userEditedTitle = !this.isNew();
    this.isMandatory.set(this.initialIsMandatory());
    // LLM is the policy of a node that takes no life (an optional challenge): it stays as it was
    // saved, so opening and saving the node never turns it into one that consumes a life.
    const savedPolicy = this.initialLivesPolicy();
    this.livesPolicy.set(
      savedPolicy === 'RECOVERY' || savedPolicy === 'LLM' ? savedPolicy : 'STANDARD',
    );
    this.usesAi.set(this.aiEnabled() && this.initialUsesAi() === true);
    this.setAiChoicesFrom(
      this.initialUsesAi() === true,
      this.initialAiMode(),
      this.initialAgentLevel(),
    );
    this.aiRoles.set([...(this.initialAiRoles() ?? [])]);
    // The assistants have their own origin: a node can inherit the flag from its challenge and
    // still override which assistants it asks for. `null`/`undefined` means no override.
    this.aiRolesOrigin.set(this.initialAiRoles() == null ? 'inherit' : 'own');
    this.available.set(this.initialAvailable());
    this.iconKey.set(this.initialIconKey());
    this.contentId.set(this.initialContentId() ?? NO_MATERIAL);
    this.materialTouched.set(false);
    this.materialAttempt.set('save');
    this.ruleIds.set([...this.initialRuleIds()]);
    this.ruleMode.set(this.initialRuleMode());

    this.difficulty.set(
      this.initialDifficulty()
        ? toNodeDifficulty(this.initialDifficulty())
        : (this.difficultyOptionsInput()[0]?.key ?? 'medium'),
    );
    if (this.isNew()) {
      // Every new node opens now and closes a week later; each bound is editable and a value
      // already provided by the host wins.
      const now = new Date();
      this.availableFromField.set(
        this.initialAvailableFrom()
          ? isoToLocalDateTime(this.initialAvailableFrom())
          : dateTimeFieldValue(now),
      );
      this.availableUntilField.set(
        this.initialAvailableUntil()
          ? isoToLocalDateTime(this.initialAvailableUntil())
          : dateTimeFieldValue(now, 7),
      );
      this.alwaysAvailable.set(this.initialAlwaysAvailable());
    } else {
      this.availableFromField.set(isoToLocalDateTime(this.initialAvailableFrom()));
      this.availableUntilField.set(isoToLocalDateTime(this.initialAvailableUntil()));
      // A saved node with no bound at all is the one that is always available.
      this.alwaysAvailable.set(!this.initialAvailableFrom() && !this.initialAvailableUntil());
    }
    this.allowedRetriesField.set(this.textOfCount(this.initialAllowedRetries()));
    this.timeLimitField.set(this.textOfCount(this.initialTimeLimitMinutes()));
    // A node that never set a value of its own inherits the challenge's; one that did keeps it.
    this.retriesOrigin.set(this.initialAllowedRetries() === undefined ? 'inherit' : 'own');
    this.timeLimitOrigin.set(this.initialTimeLimitMinutes() === undefined ? 'inherit' : 'own');
    this.difficultyOrigin.set(this.initialDifficulty() === undefined ? 'inherit' : 'own');
    // `null` is the node inheriting the challenge's AI; `false` is a node that turned it off.
    this.aiOrigin.set(this.initialUsesAi() === null ? 'inherit' : 'own');
    // No list means no override, which the Motor reads as every item allowed: a new challenge
    // and a node saved without one open with everything ticked. A saved or restored list (even an
    // empty one) is kept as it is.
    const initialEffects = this.initialItemEffects();
    this.itemEffects.set([...(initialEffects ?? ITEM_EFFECTS)]);
    this.itemEffectsBeforeExam = null;
    // A node that opens as an exam never keeps items, whatever it was saved with.
    this.syncExamItems(false, this.isExam());
    if (this.isExam() && !this.timeLimitField().trim() && this.defaultExamTimeLimitMinutes()) {
      this.timeLimitField.set(String(this.defaultExamTimeLimitMinutes()));
    }
    this.initialized.set(true);
    // A saved node that already asks for the corrector shows whether it can run, without opening
    // the popover on its own: the teacher opened the node, not the problem.
    if (this.supportsAiConfig() && this.aiRoles().includes('CORRECTOR')) {
      this.checkCorrectorRubric(false);
    }
    this.formBaseline.set(this.formFingerprint());
    const richContentFormat = this.openRichContentFormat();
    if (richContentFormat) {
      if (this.contentId() && this.contentId() !== NO_MATERIAL) {
        this.editingResource.set(
          this.visibleResources()[0] ?? { id: this.contentId(), title: this.title() },
        );
      }
      this.openHtmlEditor(richContentFormat, 'edit');
    }
  }

  constructor() {
    this.destroyRef.onDestroy(() => {
      if (this.resourcePublishedNoticeTimer) clearTimeout(this.resourcePublishedNoticeTimer);
    });
    this.destroyRef.onDestroy(() => this.stopChangeWatch());
    // A profile that does not number attempts has no retry budget: drop the override so it is not
    // saved, and the hidden field cannot leave a value behind.
    effect(() => {
      if (this.retriesEditable()) return;
      if (this.retriesOrigin() === 'inherit' && !this.allowedRetriesField()) return;
      untracked(() => this.resetGroup('retries'));
    });
    // Another professor can save the node or its challenge while this dialog stays open: the
    // watch re-reads both while the tab is visible and starts again whenever the node changes.
    effect(() => {
      const initialized = this.initialized();
      const nodeId = this.nodeId();
      const challengeId = this.challengeId().trim();
      if (!initialized || (!nodeId && !challengeId)) {
        this.stopChangeWatch();
        return;
      }
      const key = `${nodeId}|${challengeId}`;
      if (key === this.watchKey) return;
      this.watchKey = key;
      this.seenChallengeVersion = null;
      untracked(() => {
        void this.pollChanges();
        this.startChangeWatch();
      });
    });
    const onVisible = (): void => {
      if (this.document.visibilityState === 'visible') void this.pollChanges();
    };
    this.document.addEventListener('visibilitychange', onVisible);
    this.destroyRef.onDestroy(() =>
      this.document.removeEventListener('visibilitychange', onVisible),
    );
    // A tab can disappear while the dialog stays open (a recovery node has no prerequisites):
    // fall back to the first step so the body is never left empty.
    effect(() => {
      const tabs = this.tabs();
      if (tabs.length === 0 || tabs.some(tab => tab.id === this.activeTab())) return;
      untracked(() => this.activeTab.set(tabs[0].id as NodeEditorTab));
    });
    effect(() => {
      const nodeId = this.nodeId();
      if (this.activeTab() !== 'history' || !this.showHistory() || !nodeId) return;
      untracked(() => {
        if (this.editLog() !== null) return;
        this.editLogFailed.set(false);
        this.port?.getNodeEditLog(nodeId).subscribe({
          next: entries => this.editLog.set(entries),
          error: () => this.editLogFailed.set(true),
        });
      });
    });
    effect(() => {
      if (!this.initialized() || this.kind() !== 'node' || !this.isChallengeType()) return;
      const id = this.challengeId().trim();
      if (!id) {
        this.lastHandledChallengeId = '';
        this.userEditedTitle = false;
        return;
      }
      const selectedTitle = this.selectedChallengeTitle();
      const normalizedTitle = selectedTitle
        ? selectedTitle.trim().slice(0, NODE_NAME_MAX_LENGTH)
        : '';

      if (id !== this.lastHandledChallengeId) {
        this.lastHandledChallengeId = id;
        this.userEditedTitle = false;
        if (normalizedTitle) {
          untracked(() => this.title.set(normalizedTitle));
        }
      } else if (!this.userEditedTitle && !this.title().trim() && normalizedTitle) {
        untracked(() => this.title.set(normalizedTitle));
      }
    });
    // The parent can change the title while the dialog stays open after challenge authoring.
    effect(() => {
      const title = this.initialTitle();
      if (!this.initialized() || title === this.lastInitialTitle) return;
      this.lastInitialTitle = title;
      untracked(() => {
        if (this.title() !== title) this.title.set(title);
      });
    });
    // The parent can select a challenge authored elsewhere on a dialog that is already open
    // (hand-back from the authoring flow). The initial inputs are copied only once above, so
    // mirror the fields that may change while the dialog stays open.
    effect(() => {
      const challengeId = this.initialChallengeId();
      const nodeType = this.initialNodeType();
      const available = this.initialAvailable();
      const difficulty = this.initialDifficulty();
      const aiEnabled = this.aiEnabled();
      const initialUsesAi = this.initialUsesAi();
      const challengeCreatedNotice = this.initialChallengeCreatedNotice();
      const initialChallengeTitle = this.initialChallengeTitle().trim();
      if (!this.initialized()) return;
      untracked(() => {
        // Once per challenge handed back: a later change of any other input must not bring the
        // notice back after the user picked another challenge or dismissed it.
        if (challengeCreatedNotice && challengeId !== this.noticedChallengeId) {
          this.noticedChallengeId = challengeId;
          this.challengeCreatedNotice.set(true);
        }
        if (this.challengeId() !== challengeId) this.challengeId.set(challengeId);
        if (this.nodeType() !== nodeType) this.nodeType.set(nodeType);
        if (this.available() !== available) this.available.set(available);
        if (difficulty !== undefined) {
          const normalized = toNodeDifficulty(difficulty);
          if (this.difficulty() !== normalized) this.difficulty.set(normalized);
        }
        if (initialChallengeTitle && this.isNew() && !this.userEditedTitle) {
          this.title.set(initialChallengeTitle.slice(0, NODE_NAME_MAX_LENGTH));
        }
        // A course that turns the AI off turns it off on the node too: it can never be saved on.
        const allowed = aiEnabled && initialUsesAi === true;
        if (this.usesAi() !== allowed) {
          this.usesAi.set(allowed);
          this.setAiChoicesFrom(allowed, this.initialAiMode(), this.initialAgentLevel());
        }
      });
    });
    // Coming back from uploading the resource: link it as soon as the unit's files show it. Only
    // when exactly one is new (two would be a guess) and the teacher chose nothing yet.
    effect(() => {
      const pending = this.pendingLink();
      if (!pending || !this.initialized()) return;
      const materials = this.materials();
      if (materials.status !== 'ready' || this.contentId() !== NO_MATERIAL) return;
      const known = new Set(pending.knownIds);
      const fresh = materials.materials.filter(m => !known.has(m.contentId));
      if (fresh.length !== 1) return;
      untracked(() => {
        this.pickMaterial(fresh[0].contentId);
        this.linkedName.set(fresh[0].title);
        this.linkedContentId.set(fresh[0].contentId);
        this.materialLinked.emit(fresh[0].title);
      });
    });
  }

  /** Starts the selected inline resource flow without leaving the node drawer. */
  setMaterialSource(value: string | undefined): void {
    if (value !== 'new' && value !== 'link' && value !== 'video' && value !== 'html') return;
    if (!this.title().trim()) return;
    this.resourceLimitError.set('');
    // If a resource is already associated, selecting another material source prepares replacement.
    if (this.hasAssociatedResource()) {
      const current =
        this.visibleResources()[0] ??
        (this.contentId() !== NO_MATERIAL ? { id: this.contentId(), title: this.title() } : null);
      if (current) {
        this.replacingResource.set(current);
      }
    }
    // Keep the card selection in sync with the kit while its flow is open.
    // The close/cancel handlers clear it, which lets the same card emit again.
    this.autoSwitched = false;
    this.materialSource.set(value);
    if (value === 'new') {
      this.openUploadModal();
      return;
    }
    if (value === 'html') {
      this.editingResource.set(null);
      this.openHtmlEditor('html', 'create');
      return;
    }
    if (value === 'link' || value === 'video') {
      this.externalResourceType.set(value === 'link' ? 'LINK' : 'VIDEO_EXTERNAL');
      this.externalUrl.set('');
      this.externalUrlNotice.set(null);
      this.externalError.set('');
      this.externalModalOpen.set(true);
    }
  }

  /**
   * A resource the teacher can open again to change: files reopen the replacement upload modal,
   * written pages reopen their source editor, and links/videos reopen the URL form.
   */
  canEditResource(resource: PublishedResource): boolean {
    if (resource.id === PENDING_RESOURCE_ID) return true;
    if (resource.id !== this.contentId()) return false;
    return (
      this.canReplaceResource(resource) ||
      !!resource.externalType ||
      !!resource.richContentFormat ||
      !!this.url().trim() ||
      this.initialResourceFormat() !== null ||
      this.openRichContentFormat() !== null
    );
  }

  /**
   * A file the node already has. The pencil opens the upload modal; the replacement is linked
   * before the previous content is removed.
   */
  canReplaceResource(resource: PublishedResource): boolean {
    if (resource.id !== this.contentId()) return false;
    const contentType = resource.contentType ?? this.initialResourceType();
    return (
      contentType !== 'GITHUB_REPO' &&
      contentType !== 'LINK' &&
      contentType !== 'VIDEO_EXTERNAL' &&
      !resource.externalType &&
      !resource.richContentFormat &&
      !this.url().trim() &&
      this.initialResourceFormat() === null &&
      this.openRichContentFormat() === null
    );
  }

  /** Opens the upload flow to swap the file of the node. */
  replaceResource(resource: PublishedResource): void {
    if (!this.canReplaceResource(resource)) return;
    this.replacingResource.set(resource);
    this.selectedUploadFiles.set([]);
    this.uploadError.set('');
    this.uploadModalOpen.set(true);
  }

  /** Reopens the flow of the chosen resource: the URL form, or the page editor. */
  editResource(resource: PublishedResource): void {
    if (!this.canEditResource(resource)) return;
    if (resource.id === PENDING_RESOURCE_ID) {
      this.editPendingResource();
      return;
    }
    if (this.canReplaceResource(resource)) {
      this.replaceResource(resource);
      return;
    }
    const externalUrl = resource.externalUrl ?? this.initialResourceUrl() ?? this.url();
    const externalType = resource.externalType ?? this.externalTypeOfInitialResource();
    if (externalType || externalUrl.trim()) {
      this.autoSwitched = false;
      this.editingResource.set(resource);
      this.externalResourceType.set(externalType ?? 'LINK');
      this.externalUrl.set(externalUrl);
      this.externalError.set('');
      this.externalUrlNotice.set(null);
      this.externalModalOpen.set(true);
      this.onExternalUrlChange(externalUrl.trim());
      return;
    }
    const format =
      resource.richContentFormat ?? this.initialResourceFormat() ?? this.openRichContentFormat();
    if (!format) return;
    this.editingResource.set(resource);
    this.openHtmlEditor(format, 'edit');
  }

  /** Reopens the flow of the resource waiting to be published: nothing is in Courses to change yet. */
  private editPendingResource(): void {
    const pending = this.pendingResource();
    const card = this.pendingCard();
    if (!pending || !card) return;
    const { source } = pending;
    this.editingResource.set(null);
    this.replacingResource.set(null);
    if (source.kind === 'file') {
      this.replacingResource.set(card);
      this.selectedUploadFiles.set([source.file]);
      this.uploadError.set('');
      this.uploadModalOpen.set(true);
      return;
    }
    this.editingResource.set(card);
    if (source.kind === 'external') {
      this.autoSwitched = false;
      this.externalResourceType.set(source.type);
      this.externalUrl.set(source.url);
      this.externalError.set('');
      this.externalUrlNotice.set(null);
      this.externalModalOpen.set(true);
      this.onExternalUrlChange(source.url.trim());
      return;
    }
    this.openHtmlEditor(source.format, 'edit');
  }

  /** Whether a resource is a link or an external video, and which, when the dialog knows it. */
  private externalTypeOf(resource: PublishedResource): ExternalResourceType | null {
    if (resource.externalType) return resource.externalType;
    if (resource.contentType === 'LINK' || resource.contentType === 'VIDEO_EXTERNAL') {
      return resource.contentType;
    }
    return resource.id === this.contentId() ? this.externalTypeOfInitialResource() : null;
  }

  private externalTypeOfInitialResource(): ExternalResourceType | null {
    const type = this.initialResourceType();
    return type === 'LINK' || type === 'VIDEO_EXTERNAL' ? type : null;
  }

  /** Replaces the drawer body with the HTML authoring workspace, preserving the node draft. */
  openHtmlEditor(
    format: RichContentFormat,
    mode: 'edit' | 'create' = this.richContentMode(),
  ): void {
    this.htmlSaveError.set('');
    this.htmlFileError.set('');
    this.richContentFormat.set(format);
    this.richContentEditorTab.set('edit');
    this.htmlEditorOpen.set(true);
    this.pendingFormatSwitch.set(null);
    this.pendingFileImport.set(null);
    this.formatSelection.set(format);
    this.lastGeneratedHtml = null;

    if (mode === 'create') {
      this.editingResource.set(null);
      this.richContentSources.set({ html: '', markdown: '' });
      this.richContentBaseline.set({ html: '', markdown: '' });
      return;
    }

    const pending = this.pendingResource();
    if (this.editingResource()?.id === PENDING_RESOURCE_ID && pending?.source.kind === 'rich') {
      // Not in Courses yet: the source is what the teacher wrote, there is nothing to load.
      this.setRichContentSource(pending.source.source, format);
      this.richContentBaseline.set({ ...this.richContentSources() });
      return;
    }
    this.richContentBaseline.set({ ...this.richContentSources() });
    const contentId = this.editingResource()?.id ?? this.contentId();
    const service = this.courseHtmlPageService;
    if (!contentId || contentId === NO_MATERIAL || !service) return;
    this.htmlLoading.set(true);
    service
      .source(contentId)
      .pipe(finalize(() => this.htmlLoading.set(false)))
      .subscribe({
        next: source => this.loadRichContentSource(source, format),
        error: () => this.htmlSaveError.set(this.i18n.t('courses.htmlPage.loadPageErrorBody')),
      });
  }

  private richContentMode(): 'edit' | 'create' {
    if (this.replacingResource()) return 'create';
    if (
      (this.editingResource() !== null || this.openRichContentFormat() !== null) &&
      this.contentId() &&
      this.contentId() !== NO_MATERIAL
    ) {
      return 'edit';
    }
    return 'create';
  }

  /**
   * Sets the syntax and publication format chosen explicitly by the teacher. Moving onto an empty
   * format while the current one has text asks first, so the switch never looks like lost work.
   */
  setRichContentFormat(format: string): void {
    if (this.htmlSaving()) {
      this.formatSelection.set(this.richContentFormat());
      return;
    }
    if (format !== 'html' && format !== 'markdown') {
      this.formatSelection.set(this.richContentFormat());
      return;
    }
    if (format === this.richContentFormat()) {
      this.formatSelection.set(this.richContentFormat());
      return;
    }
    const hasCurrentText = !!this.richContentSources()[this.richContentFormat()].trim();
    if (hasCurrentText && this.formatBufferIsEmpty(format)) {
      this.formatSelection.set(format);
      this.pendingFormatSwitch.set(format);
      return;
    }
    this.richContentFormat.set(format);
  }

  /** The selector already shows what the teacher clicked: the format is then set or asked for. */
  onFormatSelected(format: string): void {
    this.formatSelection.set(format);
    this.setRichContentFormat(format);
  }

  /** An empty format, or the untouched HTML the last conversion wrote, takes a switch without losing work. */
  private formatBufferIsEmpty(format: RichContentFormat): boolean {
    const text = this.richContentSources()[format];
    if (!text.trim()) return true;
    return format === 'html' && text === this.lastGeneratedHtml;
  }

  /** Applies the format the teacher confirmed: Markdown becomes HTML, HTML only changes syntax. */
  confirmFormatSwitch(): void {
    const target = this.pendingFormatSwitch();
    this.pendingFormatSwitch.set(null);
    if (!target) return;
    if (target === 'html') {
      const html = new Marked().parse(this.richContentSources().markdown, { async: false });
      this.lastGeneratedHtml = html;
      this.setRichContentSource(html, 'html');
    }
    this.richContentFormat.set(target);
    this.formatSelection.set(target);
  }

  /** Closing the modal in any way (button or Esc) leaves the real format and the selector on it. */
  cancelFormatSwitch(): void {
    this.pendingFormatSwitch.set(null);
    this.formatSelection.set(this.richContentFormat());
  }

  /** Writes only the draft of the selected format, preserving the other syntax untouched. */
  setRichContentSource(source: string, format = this.richContentFormat()): void {
    this.richContentSources.update(sources => ({ ...sources, [format]: source }));
  }

  /** Keeps the editor open until the teacher confirms discarding written code. */
  requestCloseHtmlEditor(): void {
    if (this.htmlSaving()) return;
    if (this.requestRichContentExit('editor')) return;
    this.closeHtmlEditor();
  }

  /**
   * Handles the drawer close button, backdrop, Escape and the regular cancel action. With changes
   * not saved yet it asks before discarding them, as the HTML editor already did for its code. The
   * drawer hands it the close decision (`confirmClose`), so it is still open while this asks.
   */
  requestCancel(): void {
    if (this.htmlSaving() || this.saving()) return;
    if (this.htmlEditorOpen() && this.requestRichContentExit('dialog')) return;
    if (this.formDirty() || this.repositoryEditor()?.hasUnsavedChanges()) {
      this.discardConfirmationOpen.set(true);
      return;
    }
    this.cancelled.emit();
  }

  /** The teacher discards the node changes: the drawer closes without saving. */
  confirmDiscardForm(): void {
    this.discardConfirmationOpen.set(false);
    this.cancelled.emit();
  }

  /** The teacher keeps editing: the drawer stays as it was. */
  keepEditingForm(): void {
    this.discardConfirmationOpen.set(false);
  }

  confirmDiscardRichContent(): void {
    const exit = this.pendingRichContentExit;
    this.pendingRichContentExit = null;
    this.richContentLeaveConfirmationOpen.set(false);
    this.richContentSources.set({ ...this.richContentBaseline() });
    this.lastGeneratedHtml = null;
    if (exit === 'dialog') {
      this.cancelled.emit();
      return;
    }
    if (exit === 'editor') this.closeHtmlEditor();
  }

  keepEditingRichContent(): void {
    this.pendingRichContentExit = null;
    this.richContentLeaveConfirmationOpen.set(false);
  }

  private requestRichContentExit(exit: RichContentExit): boolean {
    if (!this.hasUnsavedRichContent()) return false;
    this.pendingRichContentExit = exit;
    this.richContentLeaveConfirmationOpen.set(true);
    return true;
  }

  private loadRichContentSource(source: string, format: RichContentFormat): void {
    this.setRichContentSource(source, format);
    this.richContentBaseline.update(baseline => ({ ...baseline, [format]: source }));
  }

  private closeHtmlEditor(): void {
    this.htmlEditorOpen.set(false);
    this.replacingResource.set(null);
    this.replaceChoiceOpen.set(false);
    this.editingResource.set(null);
    this.clearMaterialSourceSelection();
  }

  /** Loads a local HTML file into the inline editor without leaving the node drawer. */
  async selectHtmlFile(files: File[]): Promise<void> {
    if (this.htmlSaving()) return;
    const file = files[0];
    this.htmlFileError.set('');
    if (!file) return;
    const markdown = /\.(md|markdown)$/i.test(file.name) || file.type === 'text/markdown';
    const html = /\.html?$/i.test(file.name) || file.type === 'text/html';
    if (!markdown && !html) {
      this.htmlFileError.set(this.i18n.t('courses.htmlPage.fileType'));
      return;
    }
    if (file.size > HTML_PAGE_MAX_BYTES * 2) {
      this.htmlFileError.set(
        this.i18n.t('courses.htmlPage.tooLarge', {
          max: Math.round(HTML_PAGE_MAX_BYTES / 1024),
        }),
      );
      return;
    }
    const source = await file.text();
    const format: RichContentFormat = markdown ? 'markdown' : 'html';
    const pending = { format, source: markdown ? source : htmlPageFragment(source), file };
    if (!this.formatBufferIsEmpty(format)) {
      this.pendingFileImport.set(pending);
      return;
    }
    this.applyFileImport(pending);
  }

  /** The teacher confirmed replacing the text of the format with the picked file. */
  confirmFileImport(): void {
    if (this.htmlSaving()) return;
    const pending = this.pendingFileImport();
    this.pendingFileImport.set(null);
    if (pending) this.applyFileImport(pending);
  }

  /** Closing the question in any way leaves the text, the format and the selector as they were. */
  cancelFileImport(): void {
    this.pendingFileImport.set(null);
  }

  private applyFileImport(pending: {
    format: RichContentFormat;
    source: string;
    file: File;
  }): void {
    this.richContentFormat.set(pending.format);
    this.setRichContentSource(pending.source, pending.format);
    this.adoptTitleFromFile(pending.file);
  }

  saveHtmlEditor(): void {
    const cohortId = this.courseCohortId();
    const sectionId = normalizeCourseSectionId(this.courseSectionId());
    const htmlService = this.courseHtmlPageService;
    const contentService = this.courseContentService;
    if (
      !cohortId ||
      !this.htmlCanSave() ||
      (this.richContentFormat() === 'html' && !htmlService) ||
      (this.richContentFormat() === 'markdown' && !contentService)
    )
      return;
    this.htmlSaving.set(true);
    this.htmlSaveError.set('');
    const title = this.title().trim();
    const source = this.richContentSource();
    const replaced = this.replacingResource();
    const editingPending = this.editingResource()?.id === PENDING_RESOURCE_ID;
    const isEdit =
      !replaced &&
      !editingPending &&
      (this.editingResource() !== null || this.openRichContentFormat() !== null);
    const targetContentId = isEdit
      ? (this.editingResource()?.id ??
        (this.contentId() !== NO_MATERIAL ? this.contentId() : undefined))
      : undefined;
    if (!targetContentId) {
      // A new page is published with the node, not now: a page whose node is never saved would
      // stay in the course with nothing reading it.
      this.setPendingResource({
        title,
        source: { kind: 'rich', format: this.richContentFormat(), source },
        replacesId: editingPending ? this.pendingResource()?.replacesId : replaced?.id,
      });
      this.richContentBaseline.set({ ...this.richContentSources() });
      this.htmlSaving.set(false);
      this.closeHtmlEditor();
      return;
    }
    const publication =
      this.richContentFormat() === 'markdown'
        ? targetContentId
          ? // A new version of the same content: the id, and every node that reads it, stay.
            contentService!.replaceFile(
              targetContentId,
              new File([source], `${title}.md`, { type: 'text/markdown' }),
              title,
            )
          : contentService!.publish(
              cohortId,
              {
                type: 'FILE',
                title,
                file: new File([source], `${title}.md`, { type: 'text/markdown' }),
              },
              sectionId,
            )
        : targetContentId
          ? htmlService!
              .replace(cohortId, sectionId, targetContentId, title, source)
              .pipe(map(replacement => replacement.content))
          : htmlService!.publish(cohortId, sectionId, title, source);
    publication.pipe(finalize(() => this.htmlSaving.set(false))).subscribe({
      next: content => {
        this.contentId.set(content.id);
        this.url.set('');
        this.recordPublishedResource(content, targetContentId, this.richContentFormat());
        this.richContentBaseline.set({ ...this.richContentSources() });
        if (replaced && replaced.id !== content.id) {
          const deleteService = this.courseContentService;
          if (deleteService) {
            deleteService.deleteContent(replaced.id).subscribe({
              next: () => {
                this.publishedResources.update(list =>
                  list.filter(item => item.id !== replaced.id),
                );
                this.resourceUploaded.emit(content.title);
              },
              error: () => undefined,
            });
          }
        }
        this.closeHtmlEditor();
      },
      error: () => this.htmlSaveError.set(this.i18n.t('courses.htmlPage.errors.generic')),
    });
  }

  openUploadModal(): void {
    this.uploadError.set('');
    this.selectedUploadFiles.set([]);
    this.uploadModalOpen.set(true);
  }

  closeUploadModal(): void {
    if (this.uploadingResource()) return;
    this.uploadModalOpen.set(false);
    this.isUploadDragging.set(false);
    this.selectedUploadFiles.set([]);
    this.replacingResource.set(null);
    this.replaceChoiceOpen.set(false);
    this.uploadError.set('');
    this.clearMaterialSourceSelection();
  }

  onUploadModalOpenChange(open: boolean): void {
    if (open) this.uploadModalOpen.set(true);
    else this.closeUploadModal();
  }

  onUploadDragOver(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    if (!this.uploadingResource()) {
      this.isUploadDragging.set(true);
    }
  }

  onUploadDragLeave(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    const currentTarget = event.currentTarget as HTMLElement | null;
    const relatedTarget = event.relatedTarget as Node | null;
    if (currentTarget && relatedTarget && currentTarget.contains(relatedTarget)) {
      return;
    }
    this.isUploadDragging.set(false);
  }

  onUploadDrop(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    this.isUploadDragging.set(false);
    if (this.uploadingResource()) return;

    const files = event.dataTransfer?.files;
    if (files && files.length > 0) {
      this.selectUploadFiles(Array.from(files));
    }
  }

  closeExternalModal(): void {
    if (this.uploadingResource()) return;
    this.externalModalOpen.set(false);
    this.autoSwitched = false;
    this.editingResource.set(null);
    this.replacingResource.set(null);
    this.replaceChoiceOpen.set(false);
    this.externalUrlNotice.set(null);
    this.clearMaterialSourceSelection();
  }

  onExternalModalOpenChange(open: boolean): void {
    if (open) {
      this.autoSwitched = false;
      this.externalModalOpen.set(true);
    } else this.closeExternalModal();
  }

  /** Reads a pasted address: a YouTube video switches the type. */
  onExternalUrlChange(value: string): void {
    this.externalUrl.set(value);
    this.externalError.set('');
    this.syncExternalUrlNotice('change');
  }

  onExternalUrlFocusout(): void {
    this.syncExternalUrlNotice('focusout');
  }

  submitExternalResource(): void {
    const editingResource = this.editingResource();
    if (editingResource) {
      const edited = this.externalUrl().trim();
      if (!this.isValidExternalUrl(edited)) {
        this.externalError.set(this.i18n.t('entityEditor.externalResourceError'));
        return;
      }
      const resolution = resolveExternalContent(this.externalResourceType(), edited);
      if (resolution.kind === 'blocked') {
        this.externalUrlNotice.set({ kind: 'not-a-video' });
        this.externalError.set(this.i18n.t('courses.content.youtube.notAVideoBody'));
        return;
      }
      if (editingResource.id === PENDING_RESOURCE_ID) {
        if (
          this.externalResourceType() === 'VIDEO_EXTERNAL' &&
          parseYouTubeUrl(edited).kind !== 'video'
        ) {
          this.externalError.set(this.i18n.t('entityEditor.externalVideoYouTubeError'));
          return;
        }
        this.setPendingResource({
          title: this.title().trim() || editingResource.title,
          source: { kind: 'external', type: resolution.type, url: resolution.url },
          replacesId: this.pendingResource()?.replacesId,
        });
        this.externalError.set('');
        this.closeExternalModal();
        return;
      }
      if (editingResource.externalType) {
        const cohortId = this.courseCohortId();
        const sectionId = normalizeCourseSectionId(this.courseSectionId());
        const service = this.courseContentService;
        // Same type: a new version under the same id. A link that became a video (or the other
        // way round) is another content, published in its place, which needs the cohort.
        const inPlace = this.externalTypeOf(editingResource) === resolution.type;
        if ((!inPlace && !cohortId) || !service || this.uploadingResource()) return;
        this.uploadingResource.set(true);
        this.externalError.set('');
        const title = this.title().trim() || editingResource.title;
        const replacement =
          !inPlace && cohortId
            ? service.republishAs(cohortId, sectionId, editingResource.id, {
                type: resolution.type,
                title,
                url: resolution.url,
              })
            : service.replaceExternal(editingResource.id, resolution.url, title);
        replacement
          .pipe(
            takeUntilDestroyed(this.destroyRef),
            finalize(() => this.uploadingResource.set(false)),
          )
          .subscribe({
            next: content => {
              this.contentId.set(content.id);
              this.url.set('');
              this.recordPublishedResource(content, editingResource.id);
              this.replacingResource.set(null);
              this.replaceChoiceOpen.set(false);
              this.editingResource.set(null);
              this.externalModalOpen.set(false);
              this.autoSwitched = false;
              this.clearMaterialSourceSelection();
            },
            error: () => this.externalError.set(this.i18n.t('entityEditor.uploadError')),
          });
        return;
      }
      // Legacy URL-only nodes do not refer to a Courses content record to replace.
      const parsed = parseYouTubeUrl(edited);
      this.url.set(
        parsed.kind === 'video' && parsed.needsCanonicalUrl
          ? canonicalYouTubeWatchUrl(parsed)
          : edited,
      );
      this.externalError.set('');
      this.closeExternalModal();
      return;
    }
    const cohortId = this.courseCohortId();
    const title = this.title().trim();
    const url = this.externalUrl().trim();
    const service = this.courseContentService;
    if (!cohortId || !service || this.uploadingResource()) return;
    if (!this.isValidExternalUrl(url)) {
      this.externalError.set(this.i18n.t('entityEditor.externalResourceError'));
      return;
    }
    const resolution = resolveExternalContent(this.externalResourceType(), url);
    if (resolution.kind === 'blocked') {
      this.externalUrlNotice.set({ kind: 'not-a-video' });
      this.externalError.set(this.i18n.t('courses.content.youtube.notAVideoBody'));
      return;
    }
    if (this.externalResourceType() === 'VIDEO_EXTERNAL' && parseYouTubeUrl(url).kind !== 'video') {
      this.externalError.set(this.i18n.t('entityEditor.externalVideoYouTubeError'));
      return;
    }
    this.externalResourceType.set(resolution.type);
    this.externalUrl.set(resolution.url);

    this.externalError.set('');
    const replacing = this.replacingResource();
    if (
      !replacing ||
      replacing.id === PENDING_RESOURCE_ID ||
      this.externalTypeOf(replacing) !== resolution.type
    ) {
      // A new content is published with the node, not now.
      this.setPendingResource({
        title,
        source: { kind: 'external', type: resolution.type, url: resolution.url },
        replacesId: this.replacedIdOf(replacing),
      });
      this.replacingResource.set(null);
      this.replaceChoiceOpen.set(false);
      this.externalModalOpen.set(false);
      this.autoSwitched = false;
      return;
    }
    this.uploadingResource.set(true);
    // Replacing with the same type keeps the content id.
    const publication = service.replaceExternal(replacing.id, resolution.url, title || undefined);
    publication.pipe(finalize(() => this.uploadingResource.set(false))).subscribe({
      next: content => {
        const replaced = this.replacingResource();
        this.contentId.set(content.id);
        // The published Courses resource is the node's single source of truth. Keeping the raw
        // URL here as well would make the roadmap save two representations of the same resource.
        this.url.set('');
        this.recordPublishedResource(content, replaced?.id);
        if (replaced && replaced.id !== content.id) {
          service.deleteContent(replaced.id).subscribe({
            next: () => {
              this.publishedResources.update(list => list.filter(item => item.id !== replaced.id));
              this.resourceUploaded.emit(content.title);
            },
            error: () => undefined,
          });
        }
        this.replacingResource.set(null);
        this.replaceChoiceOpen.set(false);
        this.externalModalOpen.set(false);
        this.autoSwitched = false;
        this.clearMaterialSourceSelection();
      },
      error: () => this.externalError.set(this.i18n.t('entityEditor.uploadError')),
    });
  }

  /** Keeps the notice, the modal title and the visible source card in sync with the address. */
  private syncExternalUrlNotice(trigger: 'change' | 'focusout'): void {
    if (this.editingResource()) {
      this.externalUrlNotice.set(
        trigger === 'focusout' && parseYouTubeUrl(this.externalUrl()).kind === 'youtube-not-a-video'
          ? { kind: 'not-a-video' }
          : null,
      );
      return;
    }
    const type = this.externalResourceType();
    const result = syncYouTubeLink({
      type,
      url: this.externalUrl(),
      autoSwitched: this.autoSwitched,
      trigger,
    });
    this.externalResourceType.set(result.type);
    if (type !== result.type && this.materialSource() !== undefined) {
      this.materialSource.set(result.type === 'LINK' ? 'link' : 'video');
    }
    this.autoSwitched = result.autoSwitched;
    this.externalUrlNotice.set(result.notice);
  }

  private isValidExternalUrl(value: string): boolean {
    try {
      const parsed = new URL(value);
      return parsed.protocol === 'http:' || parsed.protocol === 'https:';
    } catch {
      return false;
    }
  }

  selectUploadFiles(files: File[]): void {
    const selected = files.slice(0, 1);
    const [file] = selected;
    if (file) {
      const fileErrorKey = validateContentFile(file);
      if (fileErrorKey) {
        this.uploadError.set(
          this.i18n.t(fileErrorKey, { maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024) }),
        );
        this.selectedUploadFiles.set([]);
        return;
      }
    }
    this.selectedUploadFiles.set(selected);
    if (selected[0]) this.adoptTitleFromFile(selected[0]);
    this.uploadError.set('');
  }

  submitUpload(): void {
    const [file] = this.selectedUploadFiles();
    const cohortId = this.courseCohortId();
    const service = this.courseContentService;
    if (!file || !cohortId || !service || this.uploadingResource()) return;

    const fileErrorKey = validateContentFile(file);
    if (fileErrorKey) {
      this.uploadError.set(
        this.i18n.t(fileErrorKey, { maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024) }),
      );
      return;
    }

    this.uploadError.set('');
    const replacing = this.replacingResource();
    const title = this.title().trim() || file.name;
    if (!replacing || !this.canReplaceResource(replacing)) {
      // Anything but a file over a file is a new content: it is published with the node.
      this.setPendingResource({
        title,
        source: { kind: 'file', file },
        replacesId: this.replacedIdOf(replacing),
      });
      this.replacingResource.set(null);
      this.replaceChoiceOpen.set(false);
      this.uploadModalOpen.set(false);
      this.selectedUploadFiles.set([]);
      return;
    }
    this.uploadingResource.set(true);
    // A file over a file is a new version under the same id; the previous one stays readable
    // until the new one is confirmed.
    const publication = service.replaceFile(replacing.id, file, title);
    publication.pipe(finalize(() => this.uploadingResource.set(false))).subscribe({
      next: content => {
        const replaced = this.replacingResource();
        this.contentId.set(content.id);
        this.recordPublishedResource(content, replaced?.id);
        // Replacing: the node already points at the new file, so the old one is dropped quietly.
        if (replaced && replaced.id !== content.id) {
          service.deleteContent(replaced.id).subscribe({
            next: () => {
              this.publishedResources.update(list => list.filter(item => item.id !== replaced.id));
              this.resourceUploaded.emit(content.title);
            },
            error: () => undefined,
          });
        }
        this.replacingResource.set(null);
        this.replaceChoiceOpen.set(false);
        // The success callback runs before `finalize` clears the busy flag, so close directly.
        this.uploadModalOpen.set(false);
        this.selectedUploadFiles.set([]);
        this.clearMaterialSourceSelection();
      },
      error: () => this.uploadError.set(this.i18n.t('entityEditor.uploadError')),
    });
  }

  /** A typed node title wins; otherwise the chosen file gives the reading a useful default name. */
  private adoptTitleFromFile(file: File): void {
    if (!this.title().trim()) this.title.set(file.name.slice(0, NODE_NAME_MAX_LENGTH));
  }

  /** A source card is a launcher, not a persistent selection: clear it when its flow ends. */
  private clearMaterialSourceSelection(): void {
    this.materialSource.set(undefined);
  }

  askReplaceResource(): void {
    this.replaceConfirmOpen.set(true);
  }

  confirmReplaceResource(): void {
    this.replaceConfirmOpen.set(false);
    this.replaceChoiceOpen.set(true);
  }

  cancelReplaceResource(): void {
    this.replaceConfirmOpen.set(false);
  }

  cancelReplaceChoice(): void {
    this.replaceChoiceOpen.set(false);
    this.replacingResource.set(null);
    this.clearMaterialSourceSelection();
  }

  /** Keeps newly published resources visible and manageable until the drawer is saved or closed. */
  private recordPublishedResource(
    content: CourseContent,
    previousContentId?: string,
    richContentFormat?: RichContentFormat,
    announce = true,
  ): void {
    const resourceFormat =
      richContentFormat ??
      (isHtmlPage(content)
        ? 'html'
        : contentPreviewKindOf(content) === 'markdown'
          ? 'markdown'
          : undefined);
    const externalType =
      content.type === 'LINK' || content.type === 'VIDEO_EXTERNAL' ? content.type : undefined;
    this.publishedResources.update(resources => [
      ...resources.filter(
        resource => resource.id !== content.id && resource.id !== previousContentId,
      ),
      {
        id: content.id,
        title: content.title,
        contentType: content.type,
        ...(resourceFormat ? { richContentFormat: resourceFormat } : {}),
        ...(externalType ? { externalType } : {}),
        ...(content.externalUrl ? { externalUrl: content.externalUrl } : {}),
      },
    ]);
    if (announce) {
      this.resourcePublishedNotice.set(true);
      if (this.resourcePublishedNoticeTimer) clearTimeout(this.resourcePublishedNoticeTimer);
      this.resourcePublishedNoticeTimer = setTimeout(() => {
        this.resourcePublishedNotice.set(false);
        this.resourcePublishedNoticeTimer = null;
      }, 3000);
    }
    this.resourceUploaded.emit(content.title);
  }

  /** Keeps a new resource to publish with the node. */
  private setPendingResource(pending: PendingResource): void {
    this.pendingResource.set(pending);
    this.commitError.set('');
    this.clearMaterialSourceSelection();
  }

  /** The published content a new one takes the place of: what the card being replaced stands for. */
  private replacedIdOf(replacing: PublishedResource | null): string | undefined {
    if (!replacing) return undefined;
    return replacing.id === PENDING_RESOURCE_ID ? this.pendingResource()?.replacesId : replacing.id;
  }

  /**
   * Publishes the resource waiting for the node, when there is one, and links it. The node is
   * saved only after this ends, so a resource never exists without the node that reads it. A failure
   * leaves the resource pending and says so, so saving again tries once more.
   * @returns an observable that ends when the resource is published, or errors when it was not
   */
  commitPendingResource(): Observable<void> {
    const pending = this.pendingResource();
    if (!pending) return of(undefined);
    const cohortId = this.courseCohortId();
    const sectionId = normalizeCourseSectionId(this.courseSectionId());
    const contents = this.courseContentService;
    const pages = this.courseHtmlPageService;
    const { source, title } = pending;
    let publication: Observable<CourseContent> | null = null;
    if (cohortId && contents) {
      if (source.kind === 'external') {
        publication = contents.publish(
          cohortId,
          { type: source.type, title, url: source.url },
          sectionId,
        );
      } else if (source.kind === 'file') {
        publication = contents.publish(
          cohortId,
          { type: 'FILE', title, file: source.file },
          sectionId,
        );
      } else if (source.format === 'markdown') {
        publication = contents.publish(
          cohortId,
          {
            type: 'FILE',
            title,
            file: new File([source.source], `${title}.md`, { type: 'text/markdown' }),
          },
          sectionId,
        );
      } else if (pages) {
        publication = pages.publish(cohortId, sectionId, title, source.source);
      }
    }
    const failure = (): Observable<never> => {
      this.commitError.set(this.i18n.t('entityEditor.publishOnSaveError'));
      this.submitted.set(true);
      return throwError(() => new Error('The pending resource could not be published'));
    };
    if (!publication) return failure();
    this.uploadingResource.set(true);
    this.commitError.set('');
    return publication.pipe(
      tap(content => {
        this.contentId.set(content.id);
        this.url.set('');
        this.recordPublishedResource(
          content,
          undefined,
          source.kind === 'rich' ? source.format : undefined,
          false,
        );
        this.pendingResource.set(null);
        if (pending.replacesId && pending.replacesId !== content.id) {
          const replacedId = pending.replacesId;
          // Best effort: the node already reads the new one.
          contents?.deleteContent(replacedId, { quiet: true }).subscribe({
            next: () =>
              this.publishedResources.update(list => list.filter(item => item.id !== replacedId)),
            error: () => undefined,
          });
        }
      }),
      map(() => undefined),
      catchError(() => failure()),
      finalize(() => this.uploadingResource.set(false)),
    );
  }

  askRemovePublishedResource(resource: PublishedResource): void {
    this.resourceRemovalError.set('');
    this.resourceToRemove.set(resource);
    this.resourceRemovalOpen.set(true);
  }

  cancelRemovePublishedResource(): void {
    if (this.removingResourceId()) return;
    this.resourceRemovalOpen.set(false);
    this.resourceToRemove.set(null);
  }

  confirmRemovePublishedResource(): void {
    const resource = this.resourceToRemove();
    if (resource?.id === PENDING_RESOURCE_ID) {
      // Not in Courses: dropping it leaves nothing behind.
      this.pendingResource.set(null);
      this.commitError.set('');
      this.resourceRemovalOpen.set(false);
      this.resourceToRemove.set(null);
      return;
    }
    const service = this.courseContentService;
    if (!resource || !service || this.removingResourceId()) return;
    this.removingResourceId.set(resource.id);
    this.resourceRemovalError.set('');
    service
      .deleteContent(resource.id, { quiet: true })
      .pipe(finalize(() => this.removingResourceId.set(null)))
      .subscribe({
        next: () => {
          const remaining = this.visibleResources().filter(item => item.id !== resource.id);
          this.publishedResources.update(resources =>
            resources.filter(item => item.id !== resource.id),
          );
          if (this.contentId() === resource.id) {
            this.contentId.set(remaining[0]?.id ?? NO_MATERIAL);
            if (remaining.length === 0) this.url.set('');
          }
          this.resourceRemovalOpen.set(false);
          this.resourceToRemove.set(null);
          this.resourceUploaded.emit('');
        },
        error: () =>
          this.resourceRemovalError.set(this.i18n.t('entityEditor.resourceRemovalError')),
      });
  }

  /** Leaves to upload the resource, handing over what was typed so it comes back. */
  goAddResource(): void {
    this.addResource.emit(this.snapshot());
  }

  /**
   * A file of the unit was picked. A reading still without a name takes the file's, so the
   * teacher does not type it twice; a name already typed is kept.
   */
  pickMaterial(contentId: string): void {
    this.pendingResource.set(null);
    this.contentId.set(contentId);
    if (this.title().trim()) return;
    const material = this.materials().materials.find(m => m.contentId === contentId);
    if (material) this.title.set(material.title.slice(0, NODE_NAME_MAX_LENGTH));
  }

  /** Theoretical/practical challenges need a challengeId; the backend validates it (Motor). */
  isChallengeType(): boolean {
    return isChallengeType(this.nodeType());
  }

  /** Challenge or exam: both carry the node-level challenge configuration. */
  supportsChallengeConfig(): boolean {
    return this.isChallengeType() || this.nodeType() === 'boss';
  }

  /**
   * Whether this node can configure the AI assistants. A theoretical challenge receives its AI
   * correction per open-answer question in its own editor, so the node neither shows nor changes
   * that configuration. Only a practical challenge (or its exam) asks for the tutor or corrector.
   */
  supportsAiConfig(): boolean {
    return this.supportsChallengeConfig() && this.challengeModality() === 'practical-challenge';
  }

  /** An exam is the Motor exam flag over the linked challenge. */
  isExam(): boolean {
    return this.nodeType() === 'boss';
  }

  /** Picks a challenge of the list; its modality becomes the node type. */
  selectChallenge(challenge: { challengeId: string; type: ChallengePoolType }): void {
    if (this.challengeId() !== challenge.challengeId) {
      this.challengeCreatedNotice.set(false);
    }
    // Picking another challenge of the list does not turn an exam back into a plain challenge:
    // the exam is the same challenge with the exam flag on.
    if (!this.isExam()) {
      this.nodeType.set(
        challenge.type === 'PRACTICAL' ? 'practical-challenge' : 'theoretical-challenge',
      );
    }
    this.challengeId.set(challenge.challengeId);
    // A pick from the list closes it: the choice shows as the summary row.
    this.choosingAnotherChallenge.set(false);
    // The chosen challenge proposes its difficulty, but only while the node inherits it: a node
    // that set one of its own keeps it.
    const match = this.challengeCatalog().challenges.find(
      entry => entry.challengeId === challenge.challengeId,
    );
    if (match) {
      if (this.difficultyOrigin() === 'inherit') {
        this.difficulty.set(toNodeDifficulty(match.difficulty));
      }
      const slicedTitle = match.title ? match.title.trim().slice(0, NODE_NAME_MAX_LENGTH) : '';
      if (slicedTitle) this.title.set(slicedTitle);
      this.lastHandledChallengeId = challenge.challengeId;
      this.userEditedTitle = false;
    }
    // Its own attempts are what an empty field inherits: the host reads them from the Motor.
    this.challengeSelected.emit(challenge.challengeId);
  }

  onTitleInput(value: string): void {
    this.userEditedTitle = true;
    this.title.set(value);
  }

  /**
   * Whether the form can be saved: it needs a title and, for a challenge node, a challenge of the
   * Motor. Without one the backend rejects the node (400), so saving is not offered; the pool
   * callout already says why (no challenges of that type, or the catalog did not load). A reading
   * node needs its material too: there are no nodes without content.
   */
  readonly canSave = computed(() => {
    if (this.challengeAuthoring() || this.uploadingResource()) return false;
    if (!this.title().trim() || this.titleError()) return false;
    if (this.descriptionError()) return false;
    if (this.windowError() || this.retriesError() || this.timeLimitError()) return false;
    if (this.kind() !== 'node') return true;
    if (this.supportsChallengeConfig()) return !!this.challengeId();
    return this.nodeType() !== 'theory' || this.hasMaterial();
  });

  /**
   * Whether the reading node has its content: a link of the course (its URL) or a file of the
   * unit. A file has to be picked once the files are listed. While they cannot be (Courses down,
   * or the unit has no section there) a new node cannot get one, and an existing node keeps what
   * it had, since nothing was chosen.
   */
  readonly hasMaterial = computed(() => {
    if (this.pendingResource()) return true;
    if (this.url().trim()) return true;
    if (this.contentId() !== NO_MATERIAL) return true;
    // The unit files are listed and none is linked: the reading has no content yet.
    if (this.materials().status === 'ready') return false;
    return !this.isNew();
  });

  /**
   * Says the material is missing once the unit's files are listed, the teacher left the field and
   * the node still has none. A dialog just opened is not red: saving is just not offered yet.
   */
  readonly materialError = computed(() => {
    this.i18n.lang();
    if (!this.materialTouched()) return '';
    // Also with no files in the unit yet: otherwise the save is blocked without saying why.
    if (this.hasMaterial()) return '';
    // Said for what was tried: «Siguiente» is held until the content is complete; a save says why.
    return this.i18n.t(
      this.materialAttempt() === 'advance'
        ? 'entityEditor.materialRequiredToAdvance'
        : 'entityEditor.materialRequired',
    );
  });

  /**
   * The kit input caps unit names at the backend limit. Node names stay editable past the limit so
   * the inline validation can explain why saving is blocked.
   */
  readonly nameMaxLength = computed(() =>
    this.kind() === 'section' ? NAME_MAX_LENGTH : undefined,
  );

  /** Shows the description count for nodes and keeps the backend limit visible while editing. */
  readonly descriptionMaxLength = NODE_DESCRIPTION_MAX_LENGTH;

  /** Keeps legacy node descriptions above the limit from being saved without correction. */
  readonly descriptionError = computed(() => {
    if (this.kind() !== 'node' || this.description().length <= NODE_DESCRIPTION_MAX_LENGTH)
      return '';
    this.i18n.lang();
    return this.i18n.t('entityEditor.descriptionTooLong', { max: NODE_DESCRIPTION_MAX_LENGTH });
  });

  /**
   * Unit names allow 3 to 80 characters and node names 2 to 80. The field shows an inline error
   * before saving instead of letting the request fail. The kit input has no `minlength` (ui-kit#161),
   * so both bounds are checked here. Empty is not flagged: saving is just not offered yet.
   */
  readonly titleError = computed(() => {
    const kind = this.kind();
    const length = this.title().trim().length;
    if ((kind !== 'section' && kind !== 'node') || length === 0) return '';
    const min = kind === 'node' ? NODE_NAME_MIN_LENGTH : NAME_MIN_LENGTH;
    const max = kind === 'node' ? NODE_NAME_MAX_LENGTH : NAME_MAX_LENGTH;
    return length < min || length > max
      ? this.i18n.t('entityEditor.titleLength', { min, max })
      : '';
  });

  /** Availability window as ISO-8601 instants, ready to save; absent when the field is empty. */
  readonly availableFromIso = computed(() =>
    this.alwaysAvailable() ? undefined : localDateTimeToIso(this.availableFromField()),
  );
  readonly availableUntilIso = computed(() =>
    this.alwaysAvailable() ? undefined : localDateTimeToIso(this.availableUntilField()),
  );

  /**
   * Turns «Siempre disponible» on or off. Turning it off with both dates empty (a node saved with
   * no window) starts from the default of a new node: open now, closed a week later.
   */
  setAlwaysAvailable(on: boolean): void {
    this.alwaysAvailable.set(on);
    if (on || this.availableFromField().trim() || this.availableUntilField().trim()) return;
    const now = new Date();
    this.availableFromField.set(dateTimeFieldValue(now));
    this.availableUntilField.set(dateTimeFieldValue(now, 7));
  }

  /** The node cannot open after it closes: said next to the field, never saved (T-01.1). */
  readonly windowError = computed(() => {
    if (!windowClosesBeforeItOpens(this.availableFromIso(), this.availableUntilIso())) return '';
    this.i18n.lang();
    return this.i18n.t('entityEditor.windowOrder');
  });

  /** Attempts override typed by the teacher: a whole number within PAR-13, or nothing. */
  readonly retriesError = computed(() => {
    const invalid = this.countError(this.allowedRetriesField());
    if (invalid) return invalid;
    const max = this.maxRetries();
    const typed = countOf(this.allowedRetriesField());
    if (max !== null && typed != null && typed > max) {
      this.i18n.lang();
      return this.i18n.t('entityEditor.retriesMax', { max });
    }
    return '';
  });

  /** Time limit typed by the teacher; an exam always needs one greater than zero. */
  readonly timeLimitError = computed(() => {
    const invalid = this.countError(this.timeLimitField());
    if (invalid) return invalid;
    if (this.isExam()) {
      const minutes = countOf(this.timeLimitField());
      if (minutes === null || minutes <= 0) {
        this.i18n.lang();
        return this.i18n.t('entityEditor.examTimeRequired');
      }
    }
    return '';
  });

  /**
   * Why the form still cannot be saved, for the footer: a field of any tab says it right next to
   * itself, but the teacher may be looking at another tab when saving.
   */
  readonly blockingError = computed(() => {
    this.i18n.lang();
    if (this.commitError()) return this.commitError();
    if (!this.title().trim()) return this.i18n.t('entityEditor.titleRequired');
    if (this.titleError()) return this.titleError();
    if (this.descriptionError()) return this.descriptionError();
    if (this.kind() !== 'node') return '';
    if (this.materialError()) return this.materialError();
    if (this.windowError()) return this.windowError();
    if (this.retriesError()) return this.retriesError();
    if (this.timeLimitError()) return this.timeLimitError();
    if (this.supportsChallengeConfig() && !this.challengeId()) {
      return this.i18n.t('challengePool.required');
    }
    return '';
  });

  /**
   * The footer's copy of {@link blockingError}: left out while the title field is on screen and
   * already says the same under itself, so the error is not read twice.
   */
  readonly footerError = computed(() => {
    const error = this.blockingError();
    const titleOnScreen =
      !this.challengeSelectionOpen() && (!this.showTabs() || this.activeTab() === 'identity');
    return titleOnScreen && error === this.titleFieldError() ? '' : error;
  });

  /**
   * Switches the node type. A challenge belongs to one modality, so changing it drops the chosen
   * challenge; going back to the saved type restores the saved one.
   */
  changeNodeType(type: NodeType): void {
    const wasExam = this.nodeType() === 'boss';
    this.nodeType.set(type);
    this.syncExamItems(wasExam, type === 'boss');
    const restoredId = type === this.initialNodeType() ? this.initialChallengeId() : '';
    this.challengeId.set(restoredId);
    if (type === 'boss') {
      this.livesPolicy.set('STANDARD');
      if (!this.timeLimitField().trim() && this.defaultExamTimeLimitMinutes()) {
        this.timeLimitField.set(String(this.defaultExamTimeLimitMinutes()));
      }
    }
    // Another challenge (or none) now decides the retries the node can inherit.
    this.challengeSelected.emit(restoredId);
  }

  /** Only theoretical/practical challenges accept a non-STANDARD lives policy (backend rule). */
  isPolicyType(): boolean {
    return this.isChallengeType();
  }

  /** Biomes a section can choose, in the editor's order (T-41.2). */
  readonly biomeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return BIOME_VALUES.map(biome => ({
      value: biome,
      label: this.i18n.t(`entityEditor.biomes.${biome}`),
    }));
  });

  /** Attachment types of a document/module/attachment. */
  readonly typeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return this.types.map(type => ({
      value: type,
      label: this.i18n.t(this.typeLabel[type]),
    }));
  });

  /** Whether the node options card offers the exam switch: only a node that carries a challenge. */
  readonly showsExamOption = computed(
    () => this.kind() === 'node' && this.supportsChallengeConfig(),
  );

  /** Whether the node is an exam right now (backend `EXAM`, the `boss` type in the front). */
  readonly isExamChosen = computed(() => this.isExam());

  /**
   * Whether the icon is decided by the node itself. A recovery node always wears the heart: it
   * gives a life back, so the teacher cannot dress the one node with a fixed meaning.
   */
  readonly iconLocked = computed(
    () => this.kind() === 'node' && (this.recoveryOnly() || this.livesPolicy() === 'RECOVERY'),
  );

  /** Icon the header tile and the picker show: the chosen one, the type's own, or the heart. */
  readonly effectiveIconKey = computed<RoadmapIconKey>(() =>
    this.iconLocked() ? 'recovery-heart' : (this.iconKey() ?? defaultIconKeyOf(this.nodeType())),
  );

  /** Whether the node options section is open; closed by default, its summary says the state. */
  readonly nodeOptionsOpen = signal(false);

  /** State of the node options while the section is closed: available, mandatory, exam. */
  nodeOptionsSummary(): string {
    this.i18n.lang();
    const parts = [
      this.i18n.t(
        this.available()
          ? 'entityEditor.nodeOptions.summaryAvailable'
          : 'entityEditor.nodeOptions.summaryUnavailable',
      ),
    ];
    if (hasMandatoryChoice(this.nodeType())) {
      parts.push(
        this.i18n.t(
          this.isMandatory() || this.isExam()
            ? 'entityEditor.nodeOptions.summaryMandatory'
            : 'entityEditor.nodeOptions.summaryOptional',
        ),
      );
    }
    if (this.isExam()) parts.push(this.i18n.t('entityEditor.nodeOptions.summaryExam'));
    return parts.join(' · ');
  }

  /** The two origins a group can have, as the segmented control names them. */
  readonly originOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'own', label: this.i18n.t('entityEditor.overrides.own') },
      { value: 'inherit', label: this.i18n.t('entityEditor.overrides.inherit') },
    ];
  });

  /** Assistants of the node as the option cards bind them (a plain list of values). */
  readonly aiRoleValues = computed<string[]>(() => [...this.aiRoles()]);

  /** Stores the assistants the cards report, ignoring anything outside the catalogue. */
  setAiRoles(values: readonly string[]): void {
    this.aiRoles.set(AI_ROLES.filter(role => values.includes(role)));
  }

  /**
   * Icon options of the compact select. The label is the dictionary name; the marker carries the
   * glyph, which the kit only paints inside the open listbox.
   */
  readonly iconOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return ICON_KEYS.map(code => ({
      value: code,
      label: this.i18n.t(this.iconKeyLabel[code]),
      marker: this.iconEmoji(code),
    }));
  });

  /** Value of the icon select: the chosen icon, or the type's own while none was picked. */
  get iconValue(): string {
    return this.effectiveIconKey();
  }

  set iconValue(value: string) {
    this.setIconKey(value);
  }

  /**
   * Glyph the icon catalogue shows for a key. The tiles are a small, dense grid, so a plain emoji
   * reads better there than the 3D render the map uses.
   */
  iconEmoji(key: string | undefined): string {
    return ICON_EMOJI[key ?? ''] ?? ICON_EMOJI['generic_star'];
  }

  /** Stores the icon the picker reports, ignoring a value the catalogue does not know. */
  setIconKey(value: string): void {
    // A recovery node keeps the heart whatever the control says.
    if (this.iconLocked()) return;
    if ((ICON_KEYS as readonly string[]).includes(value)) this.iconKey.set(value as IconKey);
  }

  /** Glyph of the challenge card: what kind of challenge the node carries. */
  readonly challengeGlyph = computed<GenericIconName>(() =>
    this.isExam() ? 'medal' : this.createdChallengeType() === 'PRACTICAL' ? 'swords' : 'quiz',
  );

  /** Type of the node as the header badge names it. */
  readonly nodeTypeLabelOf = computed(() => {
    this.i18n.lang();
    return this.i18n.t(this.nodeTypeLabel[this.nodeType()] ?? 'roadmapLabels.nodeType.theory');
  });

  /**
   * What the header calls the record being edited: a node is named by its type (a reading is not a
   * «challenge node»), any other record by its own kind.
   */
  readonly recordLabel = computed(() => {
    this.i18n.lang();
    const kind = this.kind();
    return kind === 'node' ? this.nodeTypeLabelOf() : this.i18n.t(RECORD_KIND_LABEL[kind]);
  });

  /** Trail of the header: where the editor sits, then the kind of record it edits. */
  readonly breadcrumbItems = computed<GenericBreadcrumbItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'editor', label: this.i18n.t('entityEditor.header.breadcrumbRoot') },
      { id: 'node', label: this.recordLabel() },
    ];
  });

  /** Configuration groups the teacher opened; more than one can stay open at a time. */
  readonly openConfigGroups = signal<readonly OverrideGroup[]>([]);

  isGroupOpen(group: OverrideGroup): boolean {
    return this.openConfigGroups().includes(group);
  }

  setGroupOpen(group: OverrideGroup, open: boolean): void {
    this.openConfigGroups.update(groups =>
      open ? [...new Set([...groups, group])] : groups.filter(item => item !== group),
    );
  }

  /** One line the closed group shows, so its state is read without opening it. */
  summaryOf(group: OverrideGroup): string {
    this.i18n.lang();
    // A closed group still has to say why it blocks saving: its field error lives inside.
    const error = this.groupError(group);
    if (error) return error;
    const inherited = this.inherited();
    switch (group) {
      case 'timeLimit':
        return this.timeLimitOrigin() === 'inherit'
          ? inherited.timeLimitMinutes === null
            ? this.i18n.t('entityEditor.overrides.noTimeLimit')
            : this.i18n.t('entityEditor.overrides.inheritedMinutes', {
                minutes: inherited.timeLimitMinutes,
              })
          : this.i18n.t('entityEditor.overrides.ownMinutes', { minutes: this.timeLimitField() });
      case 'retries':
        return this.retriesOrigin() === 'inherit'
          ? inherited.retries === null
            ? this.i18n.t('entityEditor.overrides.unlimitedRetries')
            : this.i18n.t('entityEditor.overrides.inheritedRetries', {
                retries: inherited.retries,
              })
          : this.i18n.t('entityEditor.overrides.ownRetries', {
              retries: this.allowedRetriesField(),
            });
      case 'difficulty':
        // A custom PAR-01 key has no entry in the dictionary: `difficultyLabel` humanises it.
        return this.difficultyOrigin() === 'inherit'
          ? this.i18n.t('entityEditor.overrides.inheritedDifficulty', {
              value: this.difficultyLabel(this.difficulty()),
              xp: this.difficultyXp(),
            })
          : this.i18n.t('entityEditor.overrides.ownDifficulty', {
              value: this.difficultyLabel(this.difficulty()),
              xp: this.difficultyXp(),
            });
      case 'lives':
        return this.i18n.t('entityEditor.overrides.livesSummary', {
          consume: this.i18n.t(
            this.livesPolicy() === 'STANDARD' ? 'entityEditor.lives.yes' : 'entityEditor.lives.no',
          ),
          recovery: this.i18n.t(
            this.livesPolicy() === 'RECOVERY' ? 'entityEditor.lives.yes' : 'entityEditor.lives.no',
          ),
        });
      case 'ai':
        if (this.correctorRubricMissing()) {
          return this.i18n.t('entityEditor.overrides.aiCorrectorNoRubric');
        }
        return this.aiOrigin() === 'inherit' && this.aiRolesOrigin() === 'inherit'
          ? this.i18n.t('entityEditor.overrides.aiInherited')
          : this.aiRoles().length === 0
            ? this.i18n.t('entityEditor.overrides.aiOwnEmpty')
            : this.i18n.t('entityEditor.overrides.aiOwn', {
                roles: this.aiRoles()
                  .map(role => this.i18n.t(`entityEditor.ai.roles.${role}.label`))
                  .join(' · '),
              });
      case 'items':
        return this.itemEffectsInherited()
          ? this.i18n.t('entityEditor.overrides.itemsInherited')
          : this.i18n.t('entityEditor.overrides.itemsOwn', {
              count: this.itemEffects().length,
              total: ITEM_EFFECTS.length,
            });
    }
  }

  /**
   * Validation error of a closed configuration group, so its summary says why saving is blocked
   * instead of leaving a disabled save with the message hidden inside the disclosure.
   */
  private groupError(group: OverrideGroup): string {
    switch (group) {
      case 'timeLimit':
        return this.timeLimitError();
      case 'retries':
        return this.retriesError();
      default:
        return '';
    }
  }

  /** Whether the group sets a value of its own, for its chip. */
  isGroupOwn(group: OverrideGroup): boolean {
    if (group === 'items') return !this.itemEffectsInherited();
    if (group === 'lives') return true;
    switch (group) {
      case 'timeLimit':
        return this.timeLimitOrigin() === 'own';
      case 'retries':
        return this.retriesOrigin() === 'own';
      case 'difficulty':
        return this.difficultyOrigin() === 'own';
      case 'ai':
        return this.aiOrigin() === 'own' || this.aiRolesOrigin() === 'own';
    }
  }

  /**
   * Turns the node into an exam or back into the challenge it points at. Unlike a type change it
   * keeps the linked challenge: an exam is the same challenge with the Motor exam flag on, so
   * losing it would force the teacher to pick it again. The lives policy and the exam time limit
   * are the two settings the backend ties to that flag.
   */
  setExam(isExam: boolean): void {
    const target: NodeType = isExam ? 'boss' : this.challengeModality();
    if (this.nodeType() === target) return;
    const wasExam = this.nodeType() === 'boss';
    this.nodeType.set(target);
    this.syncExamItems(wasExam, isExam);
    if (isExam) {
      this.livesPolicy.set('STANDARD');
      if (!this.timeLimitField().trim() && this.defaultExamTimeLimitMinutes()) {
        this.timeLimitField.set(String(this.defaultExamTimeLimitMinutes()));
      }
    }
  }

  /** The items the node allowed before it became an exam, for when it stops being one. */
  private itemEffectsBeforeExam: ItemEffect[] | null = null;

  /**
   * An exam allows no items. Emptying the list (not just hiding the picker) is what keeps a node
   * that inherited the whole catalogue from saving «no restriction». It runs wherever the type
   * becomes or stops being an exam (the switch, the type selector, a node loaded as an exam), so
   * no path leaves the items on; the earlier choice comes back when the type leaves the exam.
   */
  private syncExamItems(wasExam: boolean, isExam: boolean): void {
    if (isExam && !wasExam) {
      this.itemEffectsBeforeExam = this.itemEffects();
      this.itemEffects.set([]);
    } else if (!isExam && wasExam) {
      if (this.itemEffectsBeforeExam) this.itemEffects.set(this.itemEffectsBeforeExam);
      this.itemEffectsBeforeExam = null;
    }
  }

  /** Modality of the linked challenge, or of the current type when nothing is linked yet. */
  private challengeModality(): NodeType {
    const id = this.challengeId();
    const match = this.challengeCatalog().challenges.find(entry => entry.challengeId === id);
    if (match) return match.type === 'PRACTICAL' ? 'practical-challenge' : 'theoretical-challenge';
    return this.nodeType() === 'theory' ? 'practical-challenge' : this.nodeType();
  }

  // ------------------------------------------------------------------ inherited settings

  /**
   * What the linked challenge already carries in the Motor. `null` everywhere while no challenge
   * is linked: then there is nothing to inherit and the fields stay empty.
   */
  /**
   * Value the node inherits for its attempts, shown inside the empty field: a blank box reads as
   * "no configuration" even when the challenge sets one, which is what the teacher came to check.
   */
  readonly retriesPlaceholder = computed(() => {
    const retries = this.inherited().retries;
    return this.retriesOrigin() === 'own' || retries === null ? '' : String(retries);
  });

  /** Value the node inherits for its time limit, shown inside the empty field. */
  readonly timeLimitPlaceholder = computed(() => {
    const minutes = this.inherited().timeLimitMinutes;
    return this.timeLimitOrigin() === 'own' || minutes === null ? '' : String(minutes);
  });

  readonly inherited = computed<MotorChallengeDefaults>(() => {
    const provided = this.challengeDefaults();
    if (provided) return provided;
    // Hosts (and specs) that only know the retries of the Motor keep reporting those.
    const retries = this.retriesFromMotor();
    return {
      retries,
      timeLimitMinutes: null,
      allowedItemEffects: null,
      usesAi: null,
      difficulty: null,
    };
  });

  /** Where the time limit of the node comes from: the challenge, or this node only. */
  readonly timeLimitOrigin = signal<SettingOrigin>('inherit');
  /** Where the attempts of the node come from: the challenge, or this node only. */
  readonly retriesOrigin = signal<SettingOrigin>('inherit');
  /** Where the difficulty of the node comes from: the challenge, or this node only. */
  readonly difficultyOrigin = signal<SettingOrigin>('inherit');
  /** Whether the node uses the AI of its challenge, or turns it on for itself. */
  readonly aiOrigin = signal<SettingOrigin>('inherit');
  /** Where the assistants come from: `null` inherits the challenge's own, a list overrides them. */
  readonly aiRolesOrigin = signal<SettingOrigin>('inherit');
  /** Assistants an AI-enabled node asks for; empty while it inherits the challenge's AI. */
  readonly aiRoles = signal<readonly AiRole[]>([]);
  /** Rubric the AI corrector needs, as it was read for the linked challenge. */
  readonly correctorRubric = signal<CorrectorRubricStatus | 'idle' | 'checking'>('idle');
  /** Whether the popover that explains the missing rubric is open. */
  readonly correctorPopoverOpen = signal(false);
  /**
   * Whether the node asks for the corrector and the challenge cannot grade with it: no rubric yet,
   * or the read that would have told could not answer.
   */
  readonly correctorRubricMissing = computed(
    () =>
      this.supportsAiConfig() &&
      this.aiAllowed() &&
      this.aiRoles().includes('CORRECTOR') &&
      (this.correctorRubric() === 'missing' || this.correctorRubric() === 'failed'),
  );

  /** Every assistant the node can turn on, as the cards of the AI section list them. */
  readonly aiRoleChoices = computed<
    readonly { value: AiRole; label: string; description: string }[]
  >(() => {
    this.i18n.lang();
    return AI_ROLES.map(role => ({
      value: role,
      label: this.i18n.t(`entityEditor.ai.roles.${role}.label`),
      description: this.i18n.t(`entityEditor.ai.roles.${role}.description`),
    }));
  });

  /**
   * The item effects the node allows. «No override» is the whole catalogue, which is exactly what
   * the backend reads as no restriction, so an untouched node saves nothing and the chip can say
   * it inherits the challenge.
   */
  readonly itemEffectsInherited = computed(() => this.itemEffects().length === ITEM_EFFECTS.length);

  /**
   * Effects the linked challenge lets a node allow (issue #1954): the node only narrows them, so
   * the picker offers these and marks the rest as not available. `null` offers every effect.
   */
  readonly availableItemEffects = computed(() => availableItemEffects(this.challengeDefaults()));

  /**
   * What a node without an override really lets in: the effects of its challenge. The picker
   * shows these ticked, so an untouched node never looks like it allows an effect the challenge
   * leaves out (the attempt would not get it).
   */
  readonly inheritedItemEffects = computed<ItemEffect[]>(() => {
    const available = this.availableItemEffects();
    return available === null
      ? [...ITEM_EFFECTS]
      : ITEM_EFFECTS.filter(effect => available.includes(effect));
  });

  /** The effects the picker shows ticked: the challenge's own while the node inherits them. */
  readonly shownItemEffects = computed<ItemEffect[]>(() =>
    this.itemEffectsInherited() ? this.inheritedItemEffects() : this.itemEffects(),
  );

  /**
   * Takes the picker's selection. Ticking exactly what the challenge allows is the same as not
   * overriding it, so the node goes back to inheriting and saves no override.
   * @param effects effects ticked in the picker
   */
  setItemEffects(effects: ItemEffect[]): void {
    // An exam allows no items: it only takes the empty list.
    if (this.isExam() && effects.length > 0) return;
    const inherited = this.inheritedItemEffects();
    const same =
      effects.length === inherited.length && inherited.every(effect => effects.includes(effect));
    this.itemEffects.set(same ? [...ITEM_EFFECTS] : effects);
  }

  /** Which groups set a value of their own, for the counter of the configuration panel. */
  readonly ownGroups = computed<readonly OverrideGroup[]>(() => {
    if (!this.supportsChallengeConfig()) return [];
    const groups: OverrideGroup[] = [];
    if (this.timeLimitOrigin() === 'own') groups.push('timeLimit');
    if (this.retriesOrigin() === 'own') groups.push('retries');
    if (this.difficultyOrigin() === 'own') groups.push('difficulty');
    if (this.supportsAiConfig() && this.aiOrigin() === 'own') groups.push('ai');
    if (!this.isExam() && !this.itemEffectsInherited()) groups.push('items');
    return groups;
  });

  /** The groups whose value comes from the challenge, in the panel's order. */
  readonly inheritedGroups = computed<readonly OverrideGroup[]>(() => {
    if (!this.supportsChallengeConfig()) return [];
    const own = new Set(this.ownGroups());
    return (['timeLimit', 'retries', 'difficulty', 'ai', 'items'] as const)
      .filter(group => group !== 'ai' || this.supportsAiConfig())
      .filter(group => !own.has(group));
  });

  /**
   * Title of the group that holds the window. A challenge reads it together with the attempts it
   * allows; a resource node has nothing else to configure there.
   */
  readonly windowGroupTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.retriesEditable()
        ? 'entityEditor.overrides.groups.retries'
        : 'entityEditor.overrides.groups.window',
    );
  });

  /** One line of the window group while it is closed: the window for a resource, attempts for a challenge. */
  readonly windowGroupSummary = computed(() =>
    this.retriesEditable() ? this.summaryOf('retries') : this.windowSummary(),
  );

  /** Help of the window group, in the terms of the node that shows it. */
  readonly windowGroupHelp = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.retriesEditable() ? 'entityEditor.groupHelp.retries' : 'entityEditor.groupHelp.window',
    );
  });

  /**
   * The window of a node that does not carry a challenge, said in one line: it is the only thing
   * the configuration of a resource has.
   */
  private windowSummary(): string {
    const from = this.alwaysAvailable() ? '' : this.availableFromField().trim();
    const until = this.alwaysAvailable() ? '' : this.availableUntilField().trim();
    if (!from && !until) return this.i18n.t('entityEditor.overrides.windowAlways');
    if (from && until) return this.i18n.t('entityEditor.overrides.windowBetween', { from, until });
    return from
      ? this.i18n.t('entityEditor.overrides.windowFrom', { from })
      : this.i18n.t('entityEditor.overrides.windowUntil', { until });
  }

  /** Human label of a group, for its chip and its summary line. */
  groupLabel(group: OverrideGroup): string {
    this.i18n.lang();
    return this.i18n.t(`entityEditor.overrides.groups.${group}`);
  }

  /** Sets the time limit from the challenge or for this node only. */
  setTimeLimitOrigin(origin: SettingOrigin): void {
    this.timeLimitOrigin.set(origin);
    if (origin === 'inherit') this.timeLimitField.set('');
  }

  /** Sets the attempts from the challenge or for this node only. */
  setRetriesOrigin(origin: SettingOrigin): void {
    this.retriesOrigin.set(origin);
    if (origin === 'inherit') this.allowedRetriesField.set('');
  }

  /** Sets the difficulty from the challenge or for this node only. */
  setDifficultyOrigin(origin: SettingOrigin): void {
    this.difficultyOrigin.set(origin);
    if (origin === 'inherit') {
      const inherited = this.inherited().difficulty;
      if (inherited) this.difficulty.set(toNodeDifficulty(inherited));
    }
  }

  /** Turns the AI of the node on for itself, or back to whatever the challenge says. */
  setAiOrigin(origin: SettingOrigin): void {
    // A student already started an attempt: the backend refuses any change of the AI options.
    if (this.initialAiLocked()) return;
    this.aiOrigin.set(origin);
    // Choosing an origin for the group covers the assistants too: the switch and the checkboxes
    // the teacher sees are saved as they are, never half inherited.
    this.aiRolesOrigin.set(origin);
    if (origin === 'inherit') this.aiRoles.set([]);
  }

  /** Turns one assistant on or off for an AI-enabled node. */
  toggleAiRole(role: AiRole): void {
    if (this.initialAiLocked()) return;
    const turningOn = !this.aiRoles().includes(role);
    this.aiRolesOrigin.set('own');
    this.aiRoles.update(roles =>
      roles.includes(role) ? roles.filter(item => item !== role) : [...roles, role],
    );
    if (role === 'CORRECTOR') {
      if (turningOn) this.checkCorrectorRubric();
      else this.correctorRubric.set('idle');
    }
  }

  /**
   * Asks whether the linked challenge already has a rubric the AI corrector can use. A challenge
   * without one opens the popover that offers to set it up; a read that fails keeps the warning and
   * lets the teacher retry.
   * @param openWhenMissing whether to open the popover when the corrector cannot run
   */
  private checkCorrectorRubric(openWhenMissing = true): void {
    const challengeId = this.challengeId();
    if (this.nodeType() !== 'practical-challenge' || !challengeId) {
      this.correctorRubric.set('idle');
      return;
    }
    this.correctorRubric.set('checking');
    this.correctorRubricService
      .hasRubric(challengeId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(status => {
        this.correctorRubric.set(status);
        if (openWhenMissing && status !== 'ready') this.correctorPopoverOpen.set(true);
      });
  }

  /** Reads the rubric again after the teacher set it up in the other tab. */
  recheckCorrectorRubric(): void {
    this.checkCorrectorRubric();
  }

  /** Keeps editing the node after reading why the corrector cannot run yet. */
  keepEditingCorrector(): void {
    this.correctorPopoverOpen.set(false);
  }

  /**
   * Sends the teacher to the rubric tab of the linked challenge's editor, in a new tab so the node being edited
   * is not lost. The rubric belongs to the practical challenge, not to the node.
   */
  openCorrectorRubric(): void {
    const challengeId = this.challengeId();
    if (!challengeId) return;
    const view = this.document.defaultView;
    const query = new URLSearchParams();
    query.set('tab', 'rubric');
    if (this.courseCohortId()) {
      query.set('origin', 'course');
      query.set('courseCohortId', this.courseCohortId() ?? '');
    }
    if (view?.location) query.set('returnUrl', `${view.location.pathname}${view.location.search}`);
    const url = `/challenges/practical/edit/${encodeURIComponent(challengeId)}?${query.toString()}`;
    view?.open(url, '_blank', 'noopener');
    this.correctorPopoverOpen.set(false);
  }

  /** Whether the node asks that assistant for this node only. */
  hasAiRole(role: AiRole): boolean {
    return this.aiRoles().includes(role);
  }

  /**
   * Editing a field is what makes a group the node's own: there is no toggle to flip first, so
   * typing or picking a value moves it out of «inherited» on its own.
   */
  markOwn(group: OverrideGroup): void {
    switch (group) {
      case 'timeLimit':
        this.timeLimitOrigin.set('own');
        break;
      case 'retries':
        this.retriesOrigin.set('own');
        break;
      case 'difficulty':
        this.difficultyOrigin.set('own');
        break;
      case 'ai':
        if (this.initialAiLocked()) break;
        this.aiOrigin.set('own');
        // Turning the switch on makes the visible assistants the node's own, so an empty set is
        // saved as «none» instead of inheriting a list the teacher never saw.
        this.aiRolesOrigin.set('own');
        break;
      case 'items':
      case 'lives':
        break;
    }
  }

  /** Gives one group back to the challenge; the group keeps working for the rest. */
  resetGroup(group: OverrideGroup): void {
    switch (group) {
      case 'timeLimit':
        this.setTimeLimitOrigin('inherit');
        break;
      case 'retries':
        this.setRetriesOrigin('inherit');
        break;
      case 'difficulty':
        this.setDifficultyOrigin('inherit');
        break;
      case 'ai':
        this.setAiOrigin('inherit');
        break;
      case 'items':
        if (!this.isExam()) this.itemEffects.set([...ITEM_EFFECTS]);
        break;
      case 'lives':
        break;
    }
  }

  /** Gives every overridable group back to the challenge, in one action. */
  inheritEverything(): void {
    this.setTimeLimitOrigin('inherit');
    this.setRetriesOrigin('inherit');
    this.setDifficultyOrigin('inherit');
    this.setAiOrigin('inherit');
    if (!this.isExam()) this.itemEffects.set([...ITEM_EFFECTS]);
  }

  // ------------------------------------------------------------------ challenge selection

  /**
   * Whether the challenge picker took over the panel. The pick is staged, not applied: leaving
   * without confirming keeps the node's challenge as it was.
   */
  readonly challengeSelectionOpen = signal(false);
  /** Challenge the teacher picked and did not confirm yet; empty while none is staged. */
  readonly pendingChallengeId = signal('');
  readonly pendingChallengeType = signal<ChallengePoolType | null>(null);

  /** Whether the staged pick differs from the challenge the node has, so confirming changes it. */
  readonly canConfirmChallenge = computed(
    () => !!this.pendingChallengeId() && this.pendingChallengeId() !== this.challengeId(),
  );

  /** Challenge that owns the list's single tab stop, so the list is one Tab away. */
  private readonly focusedChallengeId = signal<string | null>(null);

  /**
   * Whether this option is the list's tab stop (the focused one, else the first). The focused
   * option may be filtered out by the search or a filter: the list still needs one tab stop, or
   * Tab would skip every result.
   */
  protected isChallengeTabStop(challengeId: string): boolean {
    const challenges = this.filteredChallenges();
    const focused = this.focusedChallengeId();
    if (focused && challenges.some(option => option.challengeId === focused)) {
      return focused === challengeId;
    }
    return challenges[0]?.challengeId === challengeId;
  }

  /** Keeps the tab stop on the option the person is on. */
  protected focusChallenge(challengeId: string): void {
    this.focusedChallengeId.set(challengeId);
  }

  /**
   * Keyboard walk of the listbox (APG): arrows move, Home/End jump, and the option under the
   * focus is the only tab stop. Enter and Space are the button's own click.
   * @param event key event of the option
   * @param index position of the option in the filtered list
   */
  protected onChallengeKeydown(event: KeyboardEvent, index: number): void {
    const challenges = this.filteredChallenges();
    if (challenges.length === 0) return;
    const last = challenges.length - 1;
    const next = ((): number | null => {
      switch (event.key) {
        case 'ArrowDown':
          return index === last ? 0 : index + 1;
        case 'ArrowUp':
          return index === 0 ? last : index - 1;
        case 'Home':
          return 0;
        case 'End':
          return last;
        default:
          return null;
      }
    })();
    if (next === null) return;
    event.preventDefault();
    const target = challenges[next];
    if (!target) return;
    this.focusedChallengeId.set(target.challengeId);
    const options = (event.currentTarget as HTMLElement)
      .closest('[role="listbox"]')
      ?.querySelectorAll<HTMLElement>('[role="option"]');
    options?.[next]?.focus();
  }

  /** Opens the picker with the current challenge as the staged one. */
  openChallengeSelection(): void {
    // A picker opened again starts from its first result, whatever was focused last time.
    this.focusedChallengeId.set(null);
    this.pendingChallengeId.set(this.challengeId());
    this.pendingChallengeType.set(this.challengeTypeOf(this.challengeId()));
    this.challengeSelectionOpen.set(true);
  }

  /** Stages a pick from the list; nothing is applied until the teacher confirms. */
  stageChallenge(challenge: { challengeId: string; type: ChallengePoolType }): void {
    this.pendingChallengeId.set(challenge.challengeId);
    this.pendingChallengeType.set(challenge.type);
  }

  /** Leaves the picker without touching the node. */
  cancelChallengeSelection(): void {
    this.challengeSelectionOpen.set(false);
    this.pendingChallengeId.set('');
    this.pendingChallengeType.set(null);
  }

  /** Applies the staged pick: the node takes the challenge and its modality. */
  confirmChallengeSelection(): void {
    const id = this.pendingChallengeId();
    const type = this.pendingChallengeType();
    if (!id || !type) return;
    this.selectChallenge({ challengeId: id, type });
    this.challengeSelectionOpen.set(false);
    this.pendingChallengeId.set('');
    this.pendingChallengeType.set(null);
  }

  /** Modality of a challenge of the catalog, `null` when the catalog does not list it. */
  private challengeTypeOf(challengeId: string): ChallengePoolType | null {
    if (!challengeId) return null;
    return (
      this.challengeCatalog().challenges.find(entry => entry.challengeId === challengeId)?.type ??
      null
    );
  }

  /** Whether the staged challenge is the one the node already has. */
  isPendingChallenge(challengeId: string): boolean {
    return this.pendingChallengeId() === challengeId;
  }

  // ------------------------------------------------------------------ prerequisites filters

  /** What the prerequisites tree searches for, by name. */
  readonly prerequisiteSearch = signal('');
  /** Unit the tree is filtered to; `all` lists every unit. */
  readonly prerequisiteUnit = signal('all');
  /** Kind of element the tree lists; `all` lists units, subsections and nodes. */
  readonly prerequisiteKind = signal<PrerequisiteKindFilter>('all');

  /** Units the tree can be filtered to, with the ones that hold something to require. */
  readonly prerequisiteUnitOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const options: GenericSelectOption[] = [
      { value: 'all', label: this.i18n.t('entityEditor.prerequisites.allUnits') },
    ];
    for (const section of this.rulePickerOptions().sections) {
      options.push({ value: section.element.id, label: section.element.name });
    }
    return options;
  });

  /** Kinds of element of the tree, as the filter names them. */
  readonly prerequisiteKindOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'all', label: this.i18n.t('entityEditor.prerequisites.allKinds') },
      { value: 'unit', label: this.i18n.t('entityEditor.prerequisites.kinds.unit') },
      { value: 'subsection', label: this.i18n.t('entityEditor.prerequisites.kinds.subsection') },
      { value: 'node', label: this.i18n.t('entityEditor.prerequisites.kinds.node') },
    ];
  });

  /** Groups of the tree the picker draws, narrowed by the search and the two filters. */
  readonly filteredPrerequisiteSections = computed<readonly PrerequisiteSection[]>(() =>
    filterPrerequisiteSections(
      this.rulePickerOptions().sections,
      this.prerequisiteSearch(),
      this.prerequisiteUnit(),
      this.prerequisiteKind(),
    ),
  );

  /** How many elements the current filters leave to pick, for the counter of the section. */
  readonly visiblePrerequisiteCount = computed(() =>
    countPrerequisiteElements(this.filteredPrerequisiteSections()),
  );

  /** Clears both filters and the search, back to the whole tree. */
  clearPrerequisiteFilters(): void {
    this.prerequisiteSearch.set('');
    this.prerequisiteUnit.set('all');
    this.prerequisiteKind.set('all');
  }

  setPrerequisiteUnit(value: string): void {
    this.prerequisiteUnit.set(value || 'all');
  }

  setPrerequisiteKind(value: string): void {
    if (value === 'all' || value === 'unit' || value === 'subsection' || value === 'node') {
      this.prerequisiteKind.set(value);
    }
  }

  // ------------------------------------------------------------------ unsaved changes

  /**
   * Whether the form differs from what the node had when it opened. Drives the header badge and
   * nothing else: the dialog still saves with or without changes, as it always did.
   */
  readonly dirty = computed(() => {
    if (this.repositoryEditor()?.hasUnsavedChanges()) return true;
    // A new node has nothing to compare against: everything it holds is the form it starts with.
    if (this.isNew()) return false;
    const before = this.initialValues();
    const after = this.currentValues();
    return after.some((value, index) => value !== before[index]);
  });

  /** What the node had when it opened, in a fixed order that `currentValues` repeats. */
  private readonly initialValues = computed<readonly unknown[]>(() => [
    this.initialTitle().trim(),
    this.initialDescription().trim(),
    this.initialNodeType(),
    this.initialChallengeId(),
    this.initialIsMandatory(),
    this.initialAvailable(),
    this.initialIconKey() ?? '',
    this.initialContentId() ?? NO_MATERIAL,
    this.initialLivesPolicy(),
    // The backend sends «MEDIUM»; the form holds «medium». Both sides are read the same way.
    this.initialDifficulty() ? toNodeDifficulty(this.initialDifficulty()) : '',
    this.initialAllowedRetries() ?? null,
    this.initialTimeLimitMinutes() ?? null,
    localDateTimeToIso(isoToLocalDateTime(this.initialAvailableFrom())) ?? '',
    localDateTimeToIso(isoToLocalDateTime(this.initialAvailableUntil())) ?? '',
    this.initialUsesAi(),
    this.savedAiChoice(),
    this.initialAiRoles()?.slice().sort().join(',') ?? null,
    this.initialItemEffects()?.slice().sort().join(',') ?? null,
  ]);

  /** What the form holds right now, in the same order as `initialValues`. */
  private readonly currentValues = computed<readonly unknown[]>(() => [
    this.title().trim(),
    this.description().trim(),
    this.nodeType(),
    this.challengeId(),
    this.isMandatory(),
    this.available(),
    this.iconKey() ?? '',
    this.contentId(),
    this.livesPolicy(),
    this.difficultyOrigin() === 'own' ? this.difficulty() : '',
    this.allowedRetriesField().trim() === '' ? null : (countOf(this.allowedRetriesField()) ?? null),
    this.timeLimitField().trim() === '' ? null : (countOf(this.timeLimitField()) ?? null),
    this.availableFromIso() ?? '',
    this.availableUntilIso() ?? '',
    this.aiOrigin() === 'own' ? this.usesAi() : null,
    this.aiOrigin() === 'own' && this.usesAi() ? this.currentAiChoice() : null,
    this.aiRolesOrigin() === 'own' ? this.aiRoles().slice().sort().join(',') : null,
    this.itemEffectsInherited() ? null : this.itemEffects().slice().sort().join(','),
  ]);

  /**
   * The profile of the node, chosen in one place: consuming a life, recovering one, or an exam.
   * The exam is a profile and not a separate switch, so picking it also leaves the node ready to be
   * taken (its preset below).
   */
  /**
   * Whether the node numbers its attempts. A free node (no life at stake) and a recovery node are
   * not numbered — the Motor caps only a normal challenge and an exam — so the retry budget neither
   * applies nor is asked: the field is hidden and any override is cleared on the way.
   */
  readonly retriesEditable = computed(
    () =>
      this.supportsChallengeConfig() &&
      this.challengeProfile() !== 'free' &&
      this.challengeProfile() !== 'recovery',
  );

  readonly challengeProfile = computed<ChallengeProfile>(() =>
    this.isExam()
      ? 'exam'
      : this.livesPolicy() === 'RECOVERY'
        ? 'recovery'
        : this.livesPolicy() === 'LLM'
          ? 'free'
          : 'consume',
  );

  readonly challengeProfileOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'consume',
        label: this.i18n.t('entityEditor.profiles.consume'),
        disabled: this.recoveryOnly(),
      },
      {
        value: 'free',
        label: this.i18n.t('entityEditor.profiles.free'),
        disabled: this.recoveryOnly(),
      },
      { value: 'recovery', label: this.i18n.t('entityEditor.profiles.recovery') },
      {
        value: 'exam',
        label: this.i18n.t('entityEditor.profiles.exam'),
        disabled: this.recoveryOnly(),
      },
    ];
  });

  /** Switches the profile. The exam one also applies its preset; the other two change only the lives. */
  setChallengeProfile(value: string): void {
    if (this.recoveryOnly() && value !== 'recovery') return;
    if (value === 'exam') {
      this.applyExamProfile();
      return;
    }
    this.setExam(false);
    this.livesPolicy.set(value === 'recovery' ? 'RECOVERY' : value === 'free' ? 'LLM' : 'STANDARD');
  }

  /**
   * Preset of the exam profile: 90 minutes, a window from now to three hours later, no attempts,
   * the highest difficulty, no AI and no items. Every value stays editable afterwards, and going
   * back to another profile never undoes what the teacher changed.
   */
  private applyExamProfile(): void {
    this.setExam(true);
    const now = new Date();
    this.timeLimitField.set(String(EXAM_PROFILE_MINUTES));
    this.timeLimitOrigin.set('own');
    this.availableFromField.set(dateTimeFieldValue(now));
    this.availableUntilField.set(dateTimeFieldValue(now, EXAM_PROFILE_WINDOW_HOURS));
    // An exam lives in its window: the preset turns «Siempre disponible» off.
    this.alwaysAvailable.set(false);
    this.allowedRetriesField.set('0');
    this.retriesOrigin.set('own');
    this.difficultyOrigin.set('own');
    this.difficulty.set(this.highestDifficulty());
    this.aiOrigin.set('own');
    this.aiRolesOrigin.set('own');
    this.usesAi.set(false);
    this.aiTutorChoice.set(DEFAULT_TUTOR_MODE);
    this.aiRoles.set([]);
    this.itemEffects.set([]);
  }

  /** The hardest difficulty of the cohort: `hard` when PAR-01 has it, otherwise its last key. */
  private highestDifficulty(): Difficulty {
    const keys = this.difficultyOptionsInput().map(option => toNodeDifficulty(option.key));
    if (keys.includes('hard')) return 'hard';
    return keys[keys.length - 1] ?? 'hard';
  }

  /** Lives of a challenge node: consuming one per attempt, or recovering one. */
  readonly livesOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    // La recuperación la provisiona el backend; solo un nodo que ya la tenía la conserva.
    return [
      { value: 'STANDARD', label: this.i18n.t('entityEditor.lives.consume') },
      {
        value: 'RECOVERY',
        label: this.i18n.t('entityEditor.lives.recovery'),
        disabled: this.livesPolicy() !== 'RECOVERY',
      },
    ];
  });

  /** HTML and Markdown are deliberately explicit: pasted source has no reliable file extension. */
  readonly richContentFormatOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'html', label: this.i18n.t('courses.sectionEditor.formatOptions.HTML') },
      { value: 'markdown', label: this.i18n.t('courses.sectionEditor.formatOptions.MARKDOWN') },
    ];
  });

  /** The node fields of the chosen tutor: the backend still stores `ai_mode` and `agent_level`. */
  private readonly aiFields = computed(() => nodeAiForTutorMode(this.aiTutorChoice()));

  /**
   * Whether the AI section offers the tutor type: the course allows the AI and the node either
   * inherits the challenge's tutor (shown as chosen) or uses its own. Off is the switch.
   */
  readonly asksAiTutor = computed(
    () =>
      this.supportsAiConfig() &&
      this.aiAllowed() &&
      (this.usesAi() || this.aiOrigin() === 'inherit'),
  );

  /**
   * «Inherit» (this dialog may not know the challenge's tutor, so it does not name it) and the
   * three tutor types, as on the rules card; locked with the rest of the AI.
   */
  readonly aiTutorOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const disabled = this.initialAiLocked();
    return [
      {
        value: INHERIT_TUTOR,
        label: this.i18n.t('challengeCreate.rules.tutorInherit'),
        disabled,
      },
      ...AI_TUTOR_MODES.map(mode => ({
        value: mode,
        label: this.i18n.t(`challengeCreate.rules.tutorMode.${mode}`),
        disabled,
      })),
    ];
  });

  /** The tutor pill's value: «inherit» while the node takes the challenge's, else its own type. */
  readonly aiTutorValue = computed(() =>
    this.aiOrigin() === 'inherit' ? INHERIT_TUTOR : this.aiTutorChoice(),
  );

  /** Whether the result carries the mode: a practical challenge in a course that allows the AI. */
  private aiResultActive(): boolean {
    return (
      this.supportsAiConfig() &&
      this.aiAllowed() &&
      this.aiOrigin() === 'own' &&
      !this.initialAiLocked()
    );
  }

  /** The level as the dirty check reads it. */
  private currentAiChoice(): string {
    return this.aiTutorChoice();
  }

  /** The saved level, read the same way as {@link currentAiChoice}. */
  private savedAiChoice(): string | null {
    if (this.initialUsesAi() !== true) return null;
    // A node that uses the AI and has no mode was saved before the modes existed: the tutor.
    return (
      tutorModeForNodeAi(this.initialAiMode() ?? 'TUTOR', this.initialAgentLevel()) ??
      DEFAULT_TUTOR_MODE
    );
  }

  /**
   * Fills the tutor type from a saved node. Anything that does not read as a level (an agent saved
   * without one, a new node) starts at the engine's default, which is also what the pill shows.
   */
  private setAiChoicesFrom(usesAi: boolean, mode: AiMode | null, level: AgentLevel | null): void {
    const saved = usesAi ? tutorModeForNodeAi(mode ?? 'TUTOR', level) : null;
    this.aiTutorChoice.set(saved ?? DEFAULT_TUTOR_MODE);
  }

  /**
   * Picks the tutor type of the node, or hands the choice back to the challenge. Picking a type
   * turns the node's own tutor on; turning it off is the switch.
   */
  pickAiTutor(value: string | undefined): void {
    if (this.initialAiLocked()) return;
    if (value === INHERIT_TUTOR) {
      this.setAiOrigin('inherit');
      return;
    }
    if (!isAiTutorMode(value)) return;
    this.aiTutorChoice.set(value);
    this.usesAi.set(true);
    this.markOwn('ai');
  }

  /** Whether the course allows the AI on this node: the switch is off and locked when it does not. */
  readonly aiAllowed = computed(() => this.aiEnabled());

  /** Why the AI switch is where it is: the course forbids it, or what it does for the node. */
  readonly usesAiHint = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.aiAllowed() ? 'entityEditor.usesAiHint' : 'entityEditor.usesAiDisabledHint',
    );
  });

  /** Retries the challenge itself allows: the host's read when it made one, else the preview's. */
  private motorRetries(): number | null {
    return this.retriesFromMotor() ?? this.previewedChallenge()?.retries ?? null;
  }

  /** Level the challenge carries: the pool answers it, the preview covers what the pool omits. */
  readonly challengeDifficulty = computed<Difficulty | null>(() => {
    const id = this.challengeId();
    if (!id) return null;
    const fromPool = this.challengeCatalog().challenges.find(entry => entry.challengeId === id);
    const difficulty = fromPool?.difficulty ?? this.previewedChallenge()?.difficulty;
    return difficulty ?? null;
  });

  /**
   * Retries of the challenge the node has chosen right now, with the precedence the teacher needs:
   * leaving the node's attempts empty uses the challenge's own, and a filled field that differs
   * says it is overriding the challenge (T-37). Hidden without a challenge.
   */
  readonly retriesHint = computed(() => {
    this.i18n.lang();
    if (!this.isChallengeType() || !this.challengeId()) return '';
    const challenge = this.motorRetries();
    if (challenge === null) return '';
    const typed = this.allowedRetriesField().trim();
    const value = Number(typed);
    return typed && Number.isFinite(value) && value !== challenge
      ? this.i18n.t('entityEditor.challengeValueOverride', { value: String(challenge) })
      : this.i18n.t('entityEditor.retries', { n: challenge });
  });

  /** Time limit of the challenge (T-37): what an empty field uses, or the override in force. */
  readonly timeLimitHint = computed(() => {
    this.i18n.lang();
    if (!this.isChallengeType() || !this.challengeId()) return '';
    const challenge = this.previewedChallenge()?.settings?.timeLimitMinutes;
    if (challenge === null || challenge === undefined) return '';
    const typed = this.timeLimitField().trim();
    const value = Number(typed);
    return typed && Number.isFinite(value) && value !== challenge
      ? this.i18n.t('entityEditor.challengeValueOverride', {
          value: this.i18n.t('entityEditor.minutesValue', { n: challenge }),
        })
      : this.i18n.t('entityEditor.timeLimitInherited', { n: challenge });
  });

  /** XP the difficulty awards, plus the challenge's level when the node departs from it (T-37). */
  readonly difficultyHint = computed(() => {
    this.i18n.lang();
    const xp = this.i18n.t('entityEditor.difficultyXp', { xp: this.difficultyXp() });
    const challenge = this.challengeDifficulty();
    if (!challenge || challenge === this.difficulty()) return xp;
    const level = this.i18n.t('entityEditor.difficulties.' + challenge);
    return `${xp} · ${this.i18n.t('entityEditor.challengeValueOverride', { value: level })}`;
  });

  setLivesPolicy(policy: string): void {
    if (policy !== 'STANDARD' && policy !== 'RECOVERY' && policy !== 'LLM') return;
    this.livesPolicy.set(policy);
  }

  /** Difficulty the teacher can change: it decides the XP the node awards. */
  readonly difficultyOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    // The value is normalized like `difficulty()` keeps it, so the select matches the current key.
    return this.difficultyOptionsInput().map(option => ({
      value: toNodeDifficulty(option.key),
      label: this.difficultyLabel(option.key),
    }));
  });

  /** Label of a PAR-01 key: base keys share the challenge labels, custom ones read as saved. */
  difficultyLabel(key: string): string {
    const normalized =
      key === 'BASIC' ? 'easy' : key === 'MEDIUM' ? 'medium' : key === 'ADVANCED' ? 'hard' : key;
    const base: readonly string[] = BASE_DIFFICULTIES;
    if (base.includes(normalized)) {
      const challengeKey =
        normalized === 'easy' ? 'BASIC' : normalized === 'hard' ? 'ADVANCED' : 'MEDIUM';
      return this.i18n.t(`teacherCatalog.difficulties.${challengeKey}`);
    }
    return key.replace(/[_-]+/g, ' ').replace(/\b\p{L}/gu, letter => letter.toUpperCase());
  }

  /**
   * The value the select shows. A node that does not override its difficulty inherits the
   * challenge's, so the field reads that one instead of a made-up default: the teacher sees the
   * configuration in force for this node, and the badge says where it comes from.
   */
  get difficultyValue(): string {
    if (this.difficultyOrigin() === 'inherit') {
      const inherited = this.inherited().difficulty;
      if (inherited) return toNodeDifficulty(inherited);
    }
    return this.difficulty();
  }
  set difficultyValue(value: string) {
    if (this.difficultyOptionsInput().some(option => option.key === value)) {
      this.difficulty.set(value);
    }
  }

  // `GenericSelect` binds a string; these bridges keep the unions in the signals and validate.
  get biomeValue(): string {
    return this.biome();
  }
  set biomeValue(value: string) {
    this.biome.set(normalizeBiome(value));
  }

  get typeValue(): string {
    return this.type();
  }
  set typeValue(value: string) {
    this.type.set(
      this.types.includes(value as AttachmentType) ? (value as AttachmentType) : 'document',
    );
  }

  /** Value of the native color input (no `Generic*` colour picker exists yet). */
  inputValue(e: Event): string {
    return (e.target as HTMLInputElement | null)?.value ?? '';
  }

  /**
   * Whether a recovery node carries a saved rule that has to be cleared: it has no prerequisites,
   * it only opens when the student has no lives left.
   */
  private readonly clearsRules = computed(
    () =>
      this.kind() === 'node' &&
      this.livesPolicy() === 'RECOVERY' &&
      (this.initialRule() !== undefined ||
        this.initialRuleIds().length > 0 ||
        this.ruleIds().length > 0),
  );

  /**
   * Whether the rule section applies: a node with something it can require. A node that does not
   * exist yet has no id to take candidates from, so the host offers it the full picker options.
   */
  readonly showRules = computed(() => {
    if (this.kind() !== 'node' || this.livesPolicy() === 'RECOVERY') return false;
    return this.isNew() ? this.ruleOptions().elements.length > 0 : this.ruleCandidates().length > 0;
  });

  /**
   * Whether the rule travels in the result. A saved node always sends it; a new one only once the
   * teacher touched the rules tab (or came back from the Motor with rules already chosen), so an
   * untouched tab leaves the default (unlock after the previous node of the unit) as it was. A
   * recovery node always sends an empty rule: the host clears any saved one and skips the default.
   */
  private readonly sendsRule = computed(
    () =>
      this.clearsRules() ||
      (this.showsRulePicker() &&
        (!this.isNew() || this.ruleDraft() !== null || this.initialRuleIds().length > 0)),
  );

  /** The full picker options, or a flat list built from the host's candidates. */
  readonly rulePickerOptions = computed<PrerequisiteOptions>(() => {
    const provided = this.ruleOptions();
    if (provided.elements.length > 0) return provided;
    const elements: PrerequisiteOption[] = this.ruleCandidates().map(candidate => ({
      id: candidate.id,
      kind: 'node',
      name: candidate.name,
      path: candidate.detail ?? '',
      blocked: candidate.blocked,
    }));
    const sections: PrerequisiteSection[] = elements.map(element => ({
      element,
      nodes: [],
      sections: [],
    }));
    return { sections, elements };
  });

  /** The picker can edit the rule unless a saved tree arrived without its options. */
  readonly showsRulePicker = computed(
    () => this.showRules() && (!this.rulesCombined() || this.initialRule() !== undefined),
  );

  private readonly ruleNames = computed(
    () => new Map(this.rulePickerOptions().elements.map(element => [element.id, element.name])),
  );

  private readonly rulePositions = computed(
    () => new Map(this.rulePickerOptions().elements.map((element, index) => [element.id, index])),
  );

  private readonly ruleKinds = computed(
    () =>
      new Map(
        this.rulePickerOptions().elements.map(element => [
          element.id,
          element.kind === 'section' ? ('unit' as const) : ('node' as const),
        ]),
      ),
  );

  private readonly ruleKnownIds = computed(
    () => new Set(optionIdsOf(this.rulePickerOptions(), true).map(ref => ref.id)),
  );

  private readonly savedRuleDraft = computed<RequirementDraft>(() => {
    const tree = this.initialRule();
    if (tree) return draftFromRule(tree, this.ruleKnownIds()).draft;
    return {
      op: this.initialRuleMode(),
      minXpText: '',
      operands: [...new Set(this.initialRuleIds())].map(id => requirementLeaf(id)),
    };
  });

  private readonly currentRuleDraft = computed(() => this.ruleDraft() ?? this.savedRuleDraft());

  readonly ruleLeafIds = computed(() => draftLeafIds(this.currentRuleDraft()));

  readonly ruleRows = computed<RequirementsRuleOperand[]>(() => {
    this.i18n.lang();
    return requirementOperandRows(
      this.currentRuleDraft(),
      id => this.ruleNameOf(id),
      n => this.i18n.t('requirementsPicker.groupLabel', { n }),
      id => this.ruleKindOf(id),
    );
  });

  readonly draftRuleMode = computed(() => this.currentRuleDraft().op);

  readonly ruleSummary = computed(() => {
    this.i18n.lang();
    return requirementSummary(this.currentRuleDraft(), id => this.ruleNameOf(id), {
      and: this.i18n.t('rulesWizard.group.and'),
      or: this.i18n.t('rulesWizard.group.or'),
      xp: minXp => this.i18n.t('requirementsPicker.xpValue', { xp: minXp }),
    });
  });

  private ruleNameOf(id: string): string {
    return this.ruleNames().get(id) ?? id;
  }

  private ruleKindOf(id: string): 'node' | 'unit' {
    return this.ruleKinds().get(id) ?? 'node';
  }

  /**
   * The tree is always pickable: the first pick opens the mode, and clearing the pick leaves it.
   * There is no «start selecting» step any more, so the mode follows the picks themselves.
   */

  toggleRuleLeaf(id: string): void {
    this.startRulePicking();
    const draft = this.currentRuleDraft();
    const wasRequired = draftLeafIds(draft).includes(id);
    this.writeRuleDraft(wasRequired ? removeDraftLeaf(draft, id) : addDraftLeaf(draft, id));
    this.ruleAnnouncement.set(
      this.i18n.t(
        wasRequired ? 'entityEditor.rulesPicker.removed' : 'entityEditor.rulesPicker.added',
        { name: this.ruleNameOf(id) },
      ),
    );
  }

  markRuleOperand(rowId: string): void {
    const marked = this.ruleMarked();
    this.ruleMarked.set(
      marked.includes(rowId) ? marked.filter(id => id !== rowId) : [...marked, rowId],
    );
  }

  groupRuleOperands(op: PrerequisiteMode): void {
    this.startRulePicking();
    const refs = this.markedRuleRefs();
    if (refs.length === 0) return;
    const draft = this.currentRuleDraft();
    const groupId = lastGroupId(draft) + 1;
    this.writeRuleDraft(groupMarkedOperands(draft, refs, op, groupId));
    this.ruleMarked.set([]);
    this.ruleAnnouncement.set(
      this.i18n.t('requirementsPicker.announce.grouped', { n: groupId, count: refs.length }),
    );
  }

  removeRuleOperand(rowId: string): void {
    this.startRulePicking();
    const draft = this.currentRuleDraft();
    const group = draft.operands.find(
      (operand): operand is RequirementGroupDraft =>
        operand.kind === 'group' && ruleOperandRowId(operand) === rowId,
    );
    this.writeRuleDraft(
      group ? dissolveDraftGroup(draft, group.id) : removeDraftLeaf(draft, rowId),
    );
    this.ruleMarked.set(this.ruleMarked().filter(id => id !== rowId));
    this.ruleAnnouncement.set(
      this.i18n.t('entityEditor.rulesPicker.removed', {
        name: group
          ? this.i18n.t('requirementsPicker.groupLabel', { n: group.id })
          : this.ruleNameOf(rowId),
      }),
    );
  }

  setRuleMode(op: PrerequisiteMode): void {
    this.startRulePicking();
    this.writeRuleDraft(setDraftOp(this.currentRuleDraft(), 0, op));
  }

  cancelRuleSelection(): void {
    const wasSelecting = this.selecting();
    this.ruleDraft.set(null);
    this.selecting.set(false);
    this.ruleMarked.set([]);
    if (wasSelecting) {
      this.ruleAnnouncement.set(this.i18n.t('entityEditor.rulesPicker.selectionCleared'));
    }
  }

  private startRulePicking(): void {
    if (this.ruleDraft() === null) this.ruleDraft.set(this.savedRuleDraft());
    if (!this.selecting()) {
      this.selecting.set(true);
      this.ruleMarked.set([]);
    }
  }

  private writeRuleDraft(draft: RequirementDraft): void {
    this.ruleDraft.set(draft);
    this.ruleIds.set(draftLeafIds(draft));
    this.ruleMode.set(draft.op);
    const rows = new Set(draft.operands.map(ruleOperandRowId));
    this.ruleMarked.set(this.ruleMarked().filter(id => rows.has(id)));
  }

  private markedRuleRefs(): RequirementRef[] {
    const draft = this.currentRuleDraft();
    const marked = this.ruleMarked();
    return draft.operands.flatMap<RequirementRef>(operand => {
      if (!marked.includes(ruleOperandRowId(operand))) return [];
      return operand.kind === 'leaf'
        ? [{ kind: 'leaf', itemId: operand.itemId }]
        : [{ kind: 'group', groupId: operand.id }];
    });
  }

  private ruleTree(): RuleGroup | undefined {
    const positions = this.rulePositions();
    const tree = draftToRule(
      this.currentRuleDraft(),
      id => positions.get(id) ?? Number.MAX_SAFE_INTEGER,
    );
    const typed = this.withSectionTypes(tree);
    const namesSection = ruleNamesSection(this.rulePickerOptions(), ruleLeavesTyped(typed, 'node'));
    return needsRuleTree(typed) || namesSection ? typed : undefined;
  }

  private withSectionTypes(rule: RuleGroup): RuleGroup {
    const sections = new Set(
      this.rulePickerOptions()
        .elements.filter(element => element.kind === 'section')
        .map(element => element.id),
    );
    const walk = (node: RuleNode): RuleNode =>
      isRuleGroup(node)
        ? { ...node, operands: node.operands.map(walk) }
        : sections.has(node.elementId)
          ? { ...node, elementType: 'SECTION' }
          : node;
    return walk(rule) as RuleGroup;
  }

  private ruleModeOfSave(): PrerequisiteMode {
    return this.ruleRows().length >= 2 ? this.draftRuleMode() : 'AND';
  }

  /** All/any only means something with two or more prerequisites. */
  readonly ruleModeApplies = computed(() => this.ruleIds().length >= 2);

  readonly ruleModeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'AND', label: this.i18n.t('rulesWizard.modeAll') },
      { value: 'OR', label: this.i18n.t('rulesWizard.modeAny') },
    ];
  });

  /** String bridge of the mode selector with the union. */
  get ruleModeValue(): string {
    return this.ruleMode();
  }
  set ruleModeValue(value: string | undefined) {
    if (value === 'AND' || value === 'OR') this.ruleMode.set(value);
  }

  /** Whether a candidate is ticked as a prerequisite of the node. */
  ruleSelected(id: string): boolean {
    return this.ruleIds().includes(id);
  }

  /** Ticks or unticks a prerequisite candidate. */
  toggleRule(id: string, checked: boolean): void {
    const current = this.ruleIds();
    this.ruleIds.set(checked ? [...new Set([...current, id])] : current.filter(x => x !== id));
  }

  /** XP the node gives by the selected difficulty, or the base fallback while loading. */
  readonly difficultyXp = computed(() => {
    const option = this.difficultyOptionsInput().find(entry => entry.key === this.difficulty());
    return option?.xp ?? FALLBACK_XP_BY_DIFFICULTY[this.difficulty()] ?? 0;
  });

  /** Whether the role may author the challenge of the node (gates the quiz-edit rules below). */
  readonly canAuthorChallenge = computed(
    () => this.kind() === 'node' && this.supportsChallengeConfig() && this.canCreateChallenge(),
  );

  /**
   * Saving is offered from the start: a first attempt with something missing shows what, next to
   * each field, instead of leaving the button dead and the reason in the footer from the opening.
   */
  readonly submitted = signal(false);

  /** A request is in flight (a new challenge in the Motor, an upload): saving waits for it. */
  readonly saveBlocked = computed(
    () =>
      this.saving() ||
      this.challengeAuthoring() ||
      this.uploadingResource() ||
      !!this.repositoryEditor()?.saving(),
  );

  /**
   * What the title field says after a first attempt to save: that it is missing (every form needs
   * one, and an empty field is not an error until then), or why the one typed is not valid.
   */
  readonly titleFieldError = computed(() => {
    this.i18n.lang();
    if (!this.submitted()) return '';
    return this.title().trim() ? this.titleError() : this.i18n.t('entityEditor.titleRequired');
  });

  save(): void {
    if (this.saveBlocked() || this.saving()) return;
    const repositoryEditor = this.repositoryEditor();
    if (repositoryEditor?.hasUnsavedChanges()) {
      if (!repositoryEditor.canSave()) {
        this.pendingRepositoryTab = null;
        this.pendingRepositoryNodeSave = false;
        repositoryEditor.save();
        return;
      }
      this.pendingRepositoryNodeSave = true;
      repositoryEditor.save();
      return;
    }
    if (!this.canSave()) {
      this.submitted.set(true);
      // A reading without material only says so once its field was left: leaving is trying.
      this.materialTouched.set(true);
      this.materialAttempt.set('save');
      if (this.hostedOnPage() && !this.isNew()) {
        this.activeTab.set(
          !this.title().trim() ||
            this.titleError() ||
            (this.nodeType() === 'theory' && !this.hasMaterial())
            ? 'identity'
            : 'availability',
        );
      }
      return;
    }
    if (this.pendingResource()) {
      // The resource is published first, so the node is saved already pointing at it.
      this.commitPendingResource().subscribe({
        next: () => this.saveResult.emit(this.snapshot()),
        error: () => undefined,
      });
      return;
    }
    this.saveResult.emit(this.snapshot());
  }

  /**
   * Earliest date the availability window accepts: today. A saved start before it is kept (the
   * field never invalidates what the node already has), but a new pick cannot go further back.
   */
  readonly earliestAvailableFrom = computed(() => {
    const now = this.nowField();
    const current = this.availableFromField();
    return current && current < now ? current : now;
  });

  /** What a count field says of a saved value: the number as text, or nothing when unset. */
  private textOfCount(value: number | undefined): string {
    return typeof value === 'number' ? String(value) : '';
  }

  /** Error of a count field that holds something other than a whole number of 0 or more. */
  private countError(value: string): string {
    if (!countIsInvalid(value)) return '';
    this.i18n.lang();
    return this.i18n.t('entityEditor.countInvalid');
  }

  /**
   * What the form holds, to tell a changed form from the one that opened. The content is the raw
   * choice: the snapshot words it by the state of the materials list, which is not an edit.
   */
  private formFingerprint(): string {
    const pending = this.pendingResource();
    return JSON.stringify({
      ...this.snapshot(),
      contentId: this.contentId(),
      pending: pending ? [pending.title, pending.source.kind] : null,
    });
  }

  /** What the form holds right now, as the host saves it. */
  snapshot(): EditorResult {
    return {
      title: this.title().trim(),
      description: this.description(),
      color: this.color(),
      biome: this.biome(),
      type: this.type(),
      url: this.url(),
      nodeType: this.nodeType(),
      challengeId: this.challengeId(),
      isMandatory: this.isMandatory() || this.isExam(),
      livesPolicy: this.livesPolicy(),
      available: this.available(),
      iconKey: this.iconKey(),
      // Keep a resource published from this drawer even while the materials query refreshes,
      // otherwise the node would be saved without a clickable content association.
      contentId:
        this.contentId() !== NO_MATERIAL
          ? this.contentId()
          : this.materials().status === 'ready'
            ? null
            : undefined,
      ruleIds: this.sendsRule() ? (this.clearsRules() ? [] : this.ruleLeafIds()) : undefined,
      ruleMode: this.sendsRule() ? (this.clearsRules() ? 'AND' : this.ruleModeOfSave()) : undefined,
      rule: this.sendsRule() && !this.clearsRules() ? this.ruleTree() : undefined,
      // An inherited difficulty travels as «no value», which is what the backend reads as
      // «the Motor decides»; a full replace clears the saved one with `null`.
      difficulty: this.supportsChallengeConfig() ? this.sentDifficulty() : undefined,
      availableFrom: this.availableFromIso(),
      availableUntil: this.availableUntilIso(),
      alwaysAvailable: this.alwaysAvailable(),
      allowedRetries:
        this.supportsChallengeConfig() && this.retriesOrigin() === 'own'
          ? countOf(this.allowedRetriesField())
          : undefined,
      timeLimitMinutes:
        this.supportsChallengeConfig() && this.timeLimitOrigin() === 'own'
          ? countOf(this.timeLimitField())
          : undefined,
      // «No override» is the whole catalogue, which the backend already reads as no restriction.
      allowedItemEffects: this.supportsChallengeConfig()
        ? this.itemEffectsInherited()
          ? undefined
          : [...this.itemEffects()]
        : undefined,
      // `null` gives the decision back to the challenge (the course still forbids it); a node saved
      // with the AI off keeps `false`, which is not the same as inheriting. A course without AI
      // sends nothing, so saving the node never pins it off for good.
      // A locked node sends no AI field at all, so saving something else never reaches the AI endpoint.
      usesAi:
        this.supportsAiConfig() && this.aiAllowed() && !this.initialAiLocked()
          ? this.aiOrigin() === 'own'
            ? this.usesAi()
            : null
          : undefined,
      // How the AI helps travels with the flag; only a node that uses it carries a mode.
      aiMode: this.aiResultActive() ? (this.usesAi() ? this.aiFields().aiMode : null) : undefined,
      agentLevel: this.aiResultActive()
        ? this.usesAi()
          ? this.aiFields().agentLevel
          : null
        : undefined,
      // Always explicit for a practical challenge: `null` inherits the challenge's assistants and
      // `[]` allows none. The assistants have their own origin, so a node that inherits the flag
      // keeps the override it already saved instead of erasing it. A theoretical challenge never
      // sends AI fields: its correction is configured per open-answer question.
      aiRoles:
        this.supportsAiConfig() && !this.initialAiLocked()
          ? this.aiRolesOrigin() === 'inherit'
            ? null
            : [...this.aiRoles()]
          : undefined,
    };
  }

  /**
   * Difficulty as it travels: the chosen one when the node sets it, `null` when it has to give
   * back the one it had saved, and `undefined` when the node never had one of its own.
   */
  private sentDifficulty(): Difficulty | null | undefined {
    if (this.difficultyOrigin() === 'own') return this.difficulty();
    return this.initialDifficulty() !== undefined ? null : undefined;
  }
}

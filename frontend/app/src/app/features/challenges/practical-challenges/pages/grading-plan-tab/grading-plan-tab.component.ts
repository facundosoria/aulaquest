import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';

import { Subscription, concat, defer, switchMap, toArray } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDrawer,
  GenericIcon,
  GenericOptionCard,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';

import {
  PlanIssue,
  PlanContext,
  evaluationOrder,
  locateServerIssues,
  countPlanChanges,
  planItemKey,
  validatePlan,
} from '../../data-access/grading-plan-draft';
import { FunctionModelsService } from '../../../../admin/slices/10-llm-models/data-access/function-models.service';
import { GradingKeyView, gradingKeyOf } from '../../data-access/grading-key';
import { planIssueText } from '../../data-access/grading-plan-issue-text';
import { planFromPreset } from '../../data-access/grading-plan-presets';
import {
  GradingPlanTemplate,
  planTemplateIdOf,
  planTemplateKey,
  sameTemplateName,
} from '../../data-access/grading-plan-templates.models';
import { GradingPlanTemplatesStore } from '../../data-access/grading-plan-templates.store';
import {
  GradingPlanDocument,
  GradingPlanItem,
  GradingPlanState,
  PLAN_MAX_ITEMS,
  PLAN_DIMENSIONS,
  PlanDimension,
  PlanPromptEntry,
  GradingPlanSimulationResponse,
  PlanSimulationCaseInput,
  adjustPlanWeights,
  newCatalogItem,
  newDimensionItem,
  newLlmItem,
  planBase,
  planWeightsTotal,
} from '../../data-access/grading-plan.models';
import { GradingPlanService, GradingPlanWriteError } from '../../data-access/grading-plan.service';
import { LanguageCatalogService } from '../../data-access/language-catalog.service';
import { LlmGradingInstructionSection } from '../../data-access/llm-grading-rubric.models';
import { percentFormatter } from '../../data-access/percent-format';
import {
  approvalCarriesOver,
  approvedSources,
  predictPublish,
  sameAiRules,
} from '../../data-access/publish-preview';
import { makeRoomFor, setGroupWeight } from '../../data-access/rebalance-weights';
import { RubricStyleCheck } from '../../data-access/rubric-authoring.models';
import { CatalogCriterion, paramKey } from '../../data-access/rubric-document.models';
import { CriterionSupport, criterionSupport, defaultParams } from '../../data-access/rubric-draft';
import { RubricSaveOptions } from '../../data-access/rubric-save-options';
import { injectChallengeGradingModeEditor } from '../../data-access/challenge-definition-editor';
import { challengeMutationErrorKey } from '../../../data-access/challenge-page-errors';
import {
  AddDialogMode,
  CatalogChoiceCategory,
  DimensionChoice,
  GradingPlanAddDialogComponent,
  NewAiCriterion,
} from '../../ui/grading-plan-add-dialog/grading-plan-add-dialog.component';
import { GradingKeyChipComponent } from '../../ui/grading-key-chip/grading-key-chip.component';
import { GradingKeyDrawerComponent } from '../../ui/grading-key-drawer/grading-key-drawer.component';
import { GradingPlanFirstRunComponent } from '../../ui/grading-plan-first-run/grading-plan-first-run.component';
import {
  GradingPlanItemBodyComponent,
  PlanItemChange,
  PlanParamChange,
  PlanPromptState,
} from '../../ui/grading-plan-item-body/grading-plan-item-body.component';
import {
  GradingPlanPromptComponent,
  PlanPromptCriterionChange,
} from '../../ui/grading-plan-prompt/grading-plan-prompt.component';
import { GradingPlanRowComponent } from '../../ui/grading-plan-row/grading-plan-row.component';
import { GradingPlanSimulationComponent } from '../../ui/grading-plan-simulation/grading-plan-simulation.component';
import {
  GradingPlanSummaryComponent,
  SummaryCheck,
  SummaryIssue,
} from '../../ui/grading-plan-summary/grading-plan-summary.component';
import {
  GradingPlanTemplateDialogComponent,
  TemplateDialogMode,
} from '../../ui/grading-plan-template-dialog/grading-plan-template-dialog.component';
import { LanguageCatalogNoticeComponent } from '../../ui/language-catalog-notice/language-catalog-notice.component';
import { SplitPart } from '../../ui/rubric-split-summary/rubric-split-summary.component';

/** Value of the starting point that means "none of the ready-made levels". */
const CUSTOM_PRESET_KEY = 'custom';

/** Key of the "Calidad del código" group row (the catalog criteria together). */
export const QUALITY_KEY = 'quality';

/** Key the issue list uses for the passing grade field of the summary. */
const THRESHOLD_KEY = 'threshold';

/** Pause after the last edit before the draft prompts are asked for again. */
const DRAFT_PROMPT_DEBOUNCE_MS = 600;

/**
 * Icons of the level cards, by position: the backend gives a name and a description only. They are
 * line icons the kit draws in every appearance (`medal` and `fire` are decorative and hidden in the
 * sober one).
 */
export const LEVEL_ICONS = ['star', 'trending-up', 'swords'] as const;

/** Colours the rows are told apart with; the tenth repeats the first. */
const TONES = 9;

/** One row of the plan on screen. */
export interface PlanRowView {
  readonly key: string;
  readonly index: number;
  readonly item: GradingPlanItem;
  readonly name: string;
  readonly description: string;
  readonly tone: number;
  readonly hasIssues: boolean;
  /** Where the prompt of an AI item stands; null for the system items. */
  readonly prompt: PlanPromptState | null;
}

/**
 * Container of the rubric tab when the hybrid grading plan is on. One plan holds the items the
 * system checks and the ones the AI grades, with absolute weights that add up to exactly 100.
 * Saving writes a candidate version that the backend activates once no AI item waits for a
 * prompt approval; the tab shows that state and lets the teacher review and approve the prompt.
 *
 * The plan is a list of rows (the catalog criteria grouped as "Calidad del código") with a
 * summary on the right; adding, templates, the prompt and the simulation open in a drawer or a
 * small modal. It keeps the public API the page uses (`pendingChanges`, `isDirty`, `isSaving`,
 * `canSaveChanges`, `saveFailureInline`, `promptKnown`, `promptPending`, `saveChanges`,
 * `discardChanges`, `focusPromptReview`) so the header buttons and the exit guard work as before.
 */
@Component({
  selector: 'app-grading-plan-tab',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDrawer,
    GenericIcon,
    GenericSkeleton,
    GradingKeyChipComponent,
    GradingKeyDrawerComponent,
    GradingPlanAddDialogComponent,
    GradingPlanFirstRunComponent,
    GradingPlanItemBodyComponent,
    GradingPlanPromptComponent,
    GradingPlanRowComponent,
    GradingPlanSimulationComponent,
    GradingPlanSummaryComponent,
    GradingPlanTemplateDialogComponent,
    HelpHintComponent,
    LanguageCatalogNoticeComponent,
    NgTemplateOutlet,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './grading-plan-tab.component.html',
  styleUrl: './grading-plan-tab.component.css',
  providers: [GradingPlanTemplatesStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingPlanTabComponent {
  protected readonly qualityKey = QUALITY_KEY;
  readonly challengeId = input.required<string>();
  /**
   * Grading mode of the challenge, read from the engine: an active plan is only honoured on the
   * automatic path, so the engine refuses to publish it paired with any other mode.
   */
  private readonly gradingModeEditor = injectChallengeGradingModeEditor(() => this.challengeId());
  readonly gradingMode = this.gradingModeEditor.gradingMode;
  /**
   * The mode was already written in this session: the engine reloads the version asynchronously,
   * so without this the save that follows would ask again over the mode it just changed.
   */
  private readonly automaticGradingGranted = signal(false);
  /** Whether the teacher is being asked to move to automatic grading before the plan is saved. */
  readonly gradingModePrompt = signal(false);
  /** Whether the challenge is graded in a way an active plan cannot be published with. */
  readonly automaticGradingNeeded = computed(() => {
    if (this.automaticGradingGranted()) return false;
    const mode = this.gradingMode();
    if (mode !== 'MANUAL' && mode !== 'MIXED') {
      return false;
    }
    // Without an active plan there is nothing to publish in another mode, and the action would
    // rewrite the whole definition of a challenge that has no plan at all.
    return this.activeVersion() !== null;
  });
  /** The current grading mode in the teacher's words, so the warning names what has to move. */
  readonly gradingModeLabel = computed(() => {
    this.i18n.lang();
    const mode = this.gradingMode();
    return mode ? this.i18n.t(`challengeCreate.rules.grading.${mode}`) : '';
  });
  /** The save the prompt interrupted; settled once the teacher chooses. */
  private pendingSave: RubricSaveOptions | undefined;
  /** Whether the course lets the AI grade: without it no AI criterion can be added. */
  readonly aiEnabled = input<boolean | undefined>(false);
  /** Whether an AI criterion can be added: the course (and the node) allow the AI. */
  readonly aiOffered = computed(() => this.aiEnabled() === true);
  /** Language of the challenge; the plan only applies to it. */
  readonly language = input('JAVA');
  /** Challenge type being authored; refactoring uses its own rubric metadata. */
  readonly challengeType = input<string | undefined>(undefined);
  /** Course of the challenge: the key that grades the AI criteria is the one of this course. */
  readonly courseId = input<string | null>(null);
  /** Whether the teacher may edit the course; if not, the key shows without its button. */
  readonly courseEditable = input(false);

  private readonly service = inject(GradingPlanService);
  private readonly languageCatalog = inject(LanguageCatalogService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly permissions = inject(PermissionsService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly functionModels = inject(FunctionModelsService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly promptPanel = viewChild(GradingPlanPromptComponent);
  private readonly templateDialog = viewChild(GradingPlanTemplateDialogComponent);

  /** The professor's own templates of this language, offered next to the built-in levels. */
  readonly templates = inject(GradingPlanTemplatesStore);

  readonly state = this.service.state(() => this.challengeId());
  /** The personal keys of the course, read only when the AI can grade it. */
  private readonly personalKeys = this.functionModels.personalKeysResource(() =>
    this.aiOffered() ? (this.courseId() ?? undefined) : undefined,
  );
  readonly keyLoading = computed(
    () => this.personalKeys.isLoading() && this.personalKeys.value().length === 0,
  );
  readonly keyFailed = computed(() => !!this.personalKeys.error());
  /** The key that grades the AI criteria now; null while it is read or if it could not be. */
  readonly gradingKey = computed<GradingKeyView | null>(() =>
    this.keyFailed() || this.keyLoading() ? null : gradingKeyOf(this.personalKeys.value()),
  );
  /** Only a professor of the course with edit rights may use their key from the editor. */
  readonly canManageKey = computed(
    () =>
      !!this.courseId() && this.courseEditable() && this.permissions.can('managePersonalAiKeys'),
  );
  readonly keyDrawerOpen = signal(false);
  /** The first AI criterion was just added in a course without a key of the teacher. */
  private readonly keyCalloutPending = signal(false);
  readonly keyCalloutOpen = computed(
    () => this.keyCalloutPending() && this.canManageKey() && this.gradingKey()?.kind !== 'personal',
  );
  private readonly catalogResource = this.service.catalog(() => true);
  private readonly presetsResource = this.service.presets(() => this.language());

  readonly ready = computed(() => this.state.hasValue());
  readonly loadFailed = computed(() => !!this.state.error());
  /** Without the language catalog the plan's dimensions are unknown: nothing is assumed or saved. */
  readonly catalogFailed = computed(() => this.languageCatalog.failed());
  readonly loading = computed(
    () =>
      (!this.ready() && !this.loadFailed()) ||
      (!this.catalogFailed() && !this.languageCatalog.ready()),
  );
  private readonly stored = computed<GradingPlanState | undefined>(() =>
    this.state.hasValue() ? this.state.value() : undefined,
  );
  /** The challenge already has a saved plan (candidate or active). */
  readonly hasStored = computed(() => (this.stored()?.candidate ?? this.stored()?.active) != null);
  private readonly base = computed<GradingPlanDocument | null>(() =>
    this.ready() ? planBase(this.stored(), this.language()) : null,
  );
  /** What the teacher edits; it starts over whenever the stored plan changes (save, reload). */
  readonly draft = linkedSignal<GradingPlanDocument | null, GradingPlanDocument | null>({
    source: this.base,
    computation: base => base,
  });

  readonly saving = signal(false);
  /** Item whose prompt approval is in flight. */
  readonly approving = signal<string | null>(null);
  /** The teacher asked for the prompt before the plan loaded: open it as soon as the draft arrives. */
  private readonly promptFocusPending = signal(false);
  /** The add drawer on screen, if any: a review the system makes or a criterion for the AI. */
  readonly addMode = signal<AddDialogMode | null>(null);
  /** What the add drawer shows; it keeps the last mode while the drawer closes. */
  readonly addDialogMode = signal<AddDialogMode>('system');
  readonly presetKey = signal(CUSTOM_PRESET_KEY);
  /** The level or template that would replace the edited evaluations, until it is confirmed. */
  readonly pendingPreset = signal<string | null>(null);
  readonly simulationResult = signal<GradingPlanSimulationResponse | null>(null);
  readonly simulationLoading = signal(false);
  readonly simulationFailed = signal(false);
  private simulationRequest: Subscription | null = null;
  /** Problems the backend found, placed on their rows. */
  private readonly serverIssues = signal<readonly PlanIssue[]>([]);
  /** The backend rejected the plan as a whole, without saying which field. */
  readonly rejectedAsWhole = signal(false);
  /** The last save failure is shown only on the form (marked problems or a rejected plan). */
  readonly saveFailureInline = computed(
    () => this.rejectedAsWhole() || this.serverIssues().length > 0,
  );
  /**
   * The plan the backend holds now, after a save answered 409. The teacher's draft is kept: the next
   * save starts from this candidate, unless they choose to load it instead of their edits.
   */
  private readonly conflict = signal<GradingPlanState | null>(null);
  /** Whether the conflict notice is on screen. */
  readonly conflictNotice = signal(false);

  // Preferences of the screen (never part of the plan).
  /** Moving a weight moves the others so the total stays at 100. */
  readonly autoBalance = signal(true);
  /** The rows show their priority. */
  readonly advanced = signal(false);
  /** Rows whose body is open, by key (an item key or {@link QUALITY_KEY}). */
  readonly expanded = signal<ReadonlySet<string>>(new Set());
  /** The teacher chose how to start, so the first-run picker is not offered again. */
  private readonly firstRunDismissed = signal(false);
  readonly promptOpen = signal(false);
  readonly simulationOpen = signal(false);

  // Language: what it weighs and which style checks it offers.
  private readonly descriptor = computed(() => {
    const listed = this.languageCatalog.descriptor(this.language());
    if (!listed || this.challengeType()?.toUpperCase() !== 'REFACTORING' || !listed.refactoring) {
      return listed;
    }
    return { ...listed, ...listed.refactoring };
  });
  /**
   * Without a descriptor (the catalog failed or does not offer the language) what the language
   * weighs is unknown: the saved plan is shown as stored, never reduced to correctness, and
   * nothing can be edited or saved until the descriptor is back.
   */
  readonly languageKnown = computed(() => this.descriptor() !== undefined);
  /** The plan is read-only because the language metadata is missing (not because a save is running). */
  readonly languageLocked = computed(() => !this.languageKnown());
  /** Display name of the challenge language, for the notice. */
  readonly languageName = computed(() => this.languageCatalog.definition(this.language()).label);
  private readonly applicableDimensions = computed<readonly string[] | undefined>(
    () => this.descriptor()?.applicableDimensions,
  );
  // Locked without a descriptor: the checks the plan already stores stay shown as chosen.
  readonly allStyleChecks = computed<readonly RubricStyleCheck[]>(
    () => this.descriptor()?.availableStyleChecks ?? this.styleChecks(),
  );
  readonly defaultStyleChecks = computed<readonly RubricStyleCheck[]>(
    () => this.descriptor()?.defaultStyleChecks ?? [],
  );

  // Problems.
  /** What the checks need to know of the challenge: its language and the catalog. */
  private readonly context = computed<PlanContext>(() => ({
    language: this.language(),
    catalog: this.catalogById(),
    applicableDimensions: this.applicableDimensions(),
  }));
  private readonly clientIssues = computed(() => {
    const draft = this.draft();
    return draft ? validatePlan(draft, this.context()) : [];
  });
  readonly issues = computed(() => [...this.clientIssues(), ...this.serverIssues()]);
  readonly planValid = computed(() => this.clientIssues().length === 0);
  readonly total = computed(() => planWeightsTotal(this.draft()?.items ?? []));

  // Public API of the tab (same as the legacy editors).
  readonly pendingChanges = computed(() => {
    const base = this.base();
    const draft = this.draft();
    return base && draft ? countPlanChanges(base, draft) : 0;
  });
  readonly isDirty = computed(() => this.pendingChanges() > 0);
  readonly isSaving = computed(() => this.saving());
  /** Disables every control: a save is running or the language metadata is missing. */
  readonly locked = computed(() => this.saving() || this.languageLocked());
  readonly canSaveChanges = computed(
    () =>
      this.ready() &&
      this.languageKnown() &&
      !this.saving() &&
      this.approving() === null &&
      this.clientIssues().length === 0 &&
      this.isDirty(),
  );

  // Candidate and active state.
  readonly activeVersion = computed(() => this.stored()?.active?.version ?? null);
  readonly candidateVersion = computed(() => this.stored()?.candidate?.version ?? null);
  readonly pendingItemIds = computed(() => this.stored()?.pendingPromptItemIds ?? []);
  /** The saved plan was read, so `promptPending` is an answer and not a blank. */
  readonly promptKnown = computed(() => this.state.hasValue());
  /** A saved AI prompt still waits for the teacher: leaving now would strand the plan half-approved. */
  readonly promptPending = computed(() => this.pendingItemIds().length > 0);
  readonly waiting = computed(
    () =>
      !!this.stored()?.candidate &&
      this.stored()?.candidate?.planVersionId !== this.stored()?.active?.planVersionId,
  );
  /**
   * What saving does, as the backend decides it: an AI criterion whose approval carries over (same
   * name, description and rules, not pending) does not hold the new version back.
   */
  readonly preview = computed(() => {
    const draft = this.draft();
    return draft ? predictPublish(draft, approvedSources(this.stored())) : null;
  });
  readonly previewNames = computed(() =>
    (this.draft()?.items ?? [])
      .filter(item => this.preview()?.aiItemIds.includes(item.itemId))
      .map(item => item.configuration.label || item.itemId)
      .join(', '),
  );

  // Prompts waiting for approval.
  readonly prompts = signal<readonly PlanPromptEntry[]>([]);
  readonly promptsLoading = signal(false);
  readonly promptsFailed = signal(false);
  private promptRequest: Subscription | null = null;

  // Catalog.
  readonly dimensionChoices = computed<readonly DimensionChoice[]>(() => {
    const items = this.draft()?.items ?? [];
    return PLAN_DIMENSIONS.map(value => ({
      value,
      blocked: !this.applicableDimensions()?.includes(value.toLowerCase())
        ? 'notApplicable'
        : items.some(item => item.refType === 'DIMENSION' && item.refId === value)
          ? 'added'
          : null,
    }));
  });
  private readonly catalog = computed(() =>
    this.catalogResource.hasValue() ? this.catalogResource.value() : undefined,
  );
  private readonly catalogById = computed(
    () =>
      new Map<string, CatalogCriterion>(
        (this.catalog()?.categories ?? []).flatMap(category =>
          category.criteria.map(criterion => [criterion.id, criterion] as const),
        ),
      ),
  );
  private readonly categoryOf = computed(
    () =>
      new Map<string, string>(
        (this.catalog()?.categories ?? []).flatMap(category =>
          category.criteria.map(criterion => [criterion.id, category.name] as const),
        ),
      ),
  );
  /** The catalog by category, each criterion with what the language and the plan say about it. */
  readonly catalogChoices = computed<readonly CatalogChoiceCategory[]>(() => {
    const used = (this.draft()?.items ?? [])
      .filter(item => item.refType === 'CATALOG_CRITERION')
      .map(item => item.refId);
    return (this.catalog()?.categories ?? []).map(category => ({
      id: category.id,
      name: category.name,
      criteria: category.criteria.map(criterion => {
        const support = criterionSupport(criterion, this.language());
        return {
          criterion,
          blocked: used.includes(criterion.id)
            ? ('added' as const)
            : support.applicability === 'NOT_APPLICABLE'
              ? ('notApplicable' as const)
              : null,
          partial: support.applicability === 'PARTIAL',
          reason: support.reason,
        };
      }),
    }));
  });
  /** Place of each item when the plan is graded. */
  readonly order = computed(() => evaluationOrder(this.draft()?.items ?? []));
  readonly full = computed(() => (this.draft()?.items.length ?? 0) >= PLAN_MAX_ITEMS);

  // Starting point.
  private readonly presets = computed(() =>
    this.presetsResource.hasValue() ? this.presetsResource.value().presets : [],
  );
  /** The catalog criteria the language can grade, which a level may bring. */
  private readonly applicableCriteria = computed(() =>
    [...this.catalogById().values()].filter(
      criterion => criterionSupport(criterion, this.language()).applicability !== 'NOT_APPLICABLE',
    ),
  );
  /**
   * One card per ready-made level of the language: its backend name and description, an icon by
   * position and a tag with the share of Correctness and the number of criteria it brings.
   */
  readonly levelCards = computed<GenericOptionCard[]>(() => {
    this.i18n.lang();
    const applicable = this.applicableDimensions();
    // The language only: the cards do not follow every edit of the draft.
    const language = this.language();
    return this.presets().map((preset, index) => {
      let tag: string | undefined;
      if (applicable) {
        const plan = planFromPreset(preset, language, applicable, this.applicableCriteria(), []);
        const correctness = plan.items.find(
          item => item.refType === 'DIMENSION' && item.refId === 'CORRECTNESS',
        );
        const count = plan.items.filter(item => item.refType === 'CATALOG_CRITERION').length;
        tag = this.i18n.t(
          count === 1
            ? 'rubricAuthoring.gradingPlan.firstRun.tagOne'
            : 'rubricAuthoring.gradingPlan.firstRun.tag',
          { weight: percentFormatter(this.i18n.locale())(correctness?.weight ?? 0), count },
        );
      }
      return {
        value: preset.id,
        title: preset.name,
        description: preset.description,
        icon: LEVEL_ICONS[index % LEVEL_ICONS.length],
        tag,
        tagTone: 'neutral' as const,
      };
    });
  });
  /**
   * The first visit to a challenge without a saved plan offers the levels before the rows. The
   * draft underneath is already the valid Correctness plan and stays untouched (not a change).
   */
  readonly showFirstRun = computed(
    () =>
      this.ready() &&
      !this.hasStored() &&
      this.itemsUntouched() &&
      !this.firstRunDismissed() &&
      !this.languageLocked() &&
      this.presetKey() === CUSTOM_PRESET_KEY,
  );
  /**
   * The evaluations are still the ones the editor started with. Only they count for the first run:
   * changing the passing grade first does not take the level picker away.
   */
  private readonly itemsUntouched = computed(
    () => JSON.stringify(this.draft()?.items ?? []) === JSON.stringify(this.base()?.items ?? []),
  );
  /** Name of the starting point on screen. */
  readonly startName = computed(() => {
    this.i18n.lang();
    const key = this.presetKey();
    const preset = this.presets().find(candidate => candidate.id === key);
    if (preset) return preset.name;
    const template = this.selectedTemplate();
    if (template) return template.name;
    if (this.startedFrom() === null && !this.isDirty()) {
      return this.i18n.t(
        this.hasStored()
          ? 'rubricAuthoring.gradingPlan.start.savedName'
          : 'rubricAuthoring.gradingPlan.start.blankName',
      );
    }
    return this.i18n.t('rubricAuthoring.preset.custom');
  });
  /**
   * The sentence under the starting point, saying what really happened: the level's description,
   * a template loaded or the plan just saved as one, edits made on top of a level or a template,
   * the saved plan as it is, or the plan with Correctness only.
   */
  readonly startNote = computed(() => {
    this.i18n.lang();
    if (this.presetDescription()) return '';
    const template = this.selectedTemplate();
    if (template) {
      return this.i18n.t(
        this.presetOrigin() === 'saved'
          ? 'rubricAuthoring.gradingPlan.start.savedAsTemplate'
          : 'rubricAuthoring.gradingPlan.templates.applied',
        { name: template.name },
      );
    }
    const from = this.startedFrom();
    if (from !== null)
      return this.i18n.t('rubricAuthoring.gradingPlan.start.customFrom', { name: from });
    if (this.isDirty()) return this.i18n.t('rubricAuthoring.gradingPlan.start.customEdited');
    return this.i18n.t(
      this.hasStored()
        ? 'rubricAuthoring.gradingPlan.start.savedText'
        : 'rubricAuthoring.gradingPlan.start.blankText',
    );
  });
  /** How the template on screen became the starting point: loaded from it, or the plan saved as it. */
  private readonly presetOrigin = signal<'picked' | 'saved'>('picked');
  /** The level or template the teacher started from in this visit, kept after editing it. */
  private readonly startedFrom = signal<string | null>(null);
  /**
   * What the starting point on screen is for, as the catalog describes it. Empty for Personalizada
   * and for a template of the professor, which only has a name.
   */
  readonly presetDescription = computed(
    () => this.presets().find(preset => preset.id === this.presetKey())?.description ?? '',
  );

  // Templates: saving the plan under a name and deleting templates.
  readonly templateDialogOpen = signal(false);
  readonly templateDialogMode = signal<TemplateDialogMode>('save');
  readonly startTab = signal<'levels' | 'mine'>('levels');
  readonly templateName = signal('');
  /**
   * The template the draft was last loaded from or saved as. Unlike the preset key it survives edits,
   * so the save dialog can still offer that name to update the template.
   */
  private readonly appliedTemplateId = signal<string | null>(null);
  /** The template the starting point shows now, while the draft is still untouched. */
  readonly selectedTemplate = computed(() => {
    const id = planTemplateIdOf(this.presetKey());
    return id ? this.templates.find(id) : undefined;
  });
  /** The template whose delete is waiting for the professor's answer. */
  readonly deleteTarget = signal<GradingPlanTemplate | null>(null);
  /** The name typed is one the professor already uses: saving replaces that template. */
  readonly overwritingTemplate = computed(() => {
    const name = this.templateName();
    return (
      name.trim() !== '' && this.templates.templates().some(t => sameTemplateName(t.name, name))
    );
  });
  /** Language of another template that already uses the typed name, or null. */
  readonly nameClashLanguage = computed(() => {
    const name = this.templateName();
    return name.trim() === '' ? null : this.templates.languageOfClash(name);
  });
  /** The professor has 50 templates and the typed name would be a new one. */
  readonly templateCapReached = computed(
    () => this.templates.atCapacity() && !this.overwritingTemplate() && !this.nameClashLanguage(),
  );
  /** Saving as a template needs a plan the editor already accepts. */
  readonly templateSaveDisabled = computed(
    () =>
      !this.planValid() ||
      this.templates.saving() ||
      this.draft() === null ||
      this.languageLocked(),
  );
  /** Nothing to manage while the professor has no templates (unless the list failed: retry). */
  readonly templateManageDisabled = computed(
    () => this.templates.templates().length === 0 && !this.templates.loadFailed(),
  );

  readonly styleItem = computed(() =>
    this.draft()?.items.find(item => item.refType === 'DIMENSION' && item.refId === 'STYLE'),
  );
  readonly styleChecks = computed<readonly RubricStyleCheck[]>(() => {
    const checks = this.styleItem()?.configuration.params['styleChecks'];
    return Array.isArray(checks) ? (checks as RubricStyleCheck[]) : [];
  });

  // Rows.
  readonly rows = computed<readonly PlanRowView[]>(() => {
    this.i18n.lang();
    const draft = this.draft();
    if (!draft) return [];
    const issues = this.issues();
    return draft.items.map((item, index) => ({
      key: planItemKey(item.itemId),
      index,
      item,
      name: this.nameOf(item),
      description: this.descriptionOf(item),
      tone: index % TONES,
      hasIssues: issues.some(issue => issue.target === 'item' && issue.index === index),
      prompt: this.promptStateOf(item, draft),
    }));
  });
  /** Correctness, Complexity and Style: one row each. */
  readonly dimensionRows = computed(() =>
    this.rows().filter(
      row => row.item.source === 'DETERMINISTIC' && row.item.refType === 'DIMENSION',
    ),
  );
  /** The catalog criteria, bundled in one "Calidad del código" row when there are two or more. */
  readonly qualityRows = computed(() =>
    this.rows().filter(row => row.item.refType === 'CATALOG_CRITERION'),
  );
  readonly aiRows = computed(() =>
    this.rows().filter(row => row.item.source === 'NON_DETERMINISTIC'),
  );
  readonly qualityBundled = computed(() => this.qualityRows().length > 1);
  readonly qualityWeight = computed(() =>
    planWeightsTotal(this.qualityRows().map(row => row.item)),
  );
  readonly qualityTones = computed(() => this.qualityRows().map(row => row.tone));
  readonly qualityFlagged = computed(() => this.qualityRows().some(row => row.hasIssues));
  readonly qualityDescription = computed(() => {
    this.i18n.lang();
    const names = this.qualityRows().map(row => row.name);
    const shown = names.slice(0, 3).join(', ');
    return names.length > 3
      ? this.i18n.t('rubricAuthoring.gradingPlan.quality.moreNames', {
          names: shown,
          count: names.length - 3,
        })
      : shown;
  });
  readonly systemSum = computed(() =>
    planWeightsTotal([...this.dimensionRows(), ...this.qualityRows()].map(row => row.item)),
  );
  readonly aiSum = computed(() => planWeightsTotal(this.aiRows().map(row => row.item)));
  /** Writes a share with the separators of the screen language ("89,84"), like the legend. */
  readonly percent = computed(() => percentFormatter(this.i18n.locale()));

  // Summary.
  /** One segment per item, in the order of the plan. */
  readonly splitParts = computed<readonly SplitPart[]>(() =>
    // Nothing is split yet while the first run waits for a starting point.
    (this.showFirstRun() ? [] : this.rows()).map(row => ({
      key: row.key,
      label: row.name,
      value: row.item.weight,
      tone: row.tone,
    })),
  );
  /** The legend: the dimensions, the quality group (with its members while open) and the AI. */
  readonly splitLegend = computed<readonly SplitPart[]>(() => {
    const part = (row: PlanRowView, sub = false): SplitPart => ({
      key: row.key,
      label: row.name,
      value: row.item.weight,
      tone: row.tone,
      sub,
    });
    const quality = this.qualityRows();
    const qualityParts: SplitPart[] =
      quality.length > 1
        ? [
            {
              key: QUALITY_KEY,
              label: this.i18n.t('rubricAuthoring.gradingPlan.quality.title'),
              value: this.qualityWeight(),
              tone: quality[0].tone,
            },
            ...(this.expanded().has(QUALITY_KEY) ? quality.map(row => part(row, true)) : []),
          ]
        : quality.map(row => part(row));
    return [
      ...this.dimensionRows().map(row => part(row)),
      ...qualityParts,
      ...this.aiRows().map(row => part(row)),
    ];
  });

  /** The problems to fix, with their place and the row they jump to. */
  readonly summaryIssues = computed<readonly SummaryIssue[]>(() => {
    this.i18n.lang();
    const draft = this.draft();
    if (!draft) return [];
    return this.issues()
      .filter(issue => issue.key !== 'weightTotal')
      .map(issue => ({
        where: this.whereOf(draft, issue),
        text: planIssueText(this.i18n, issue),
        target:
          issue.target === 'item' && issue.index !== null && draft.items[issue.index]
            ? planItemKey(draft.items[issue.index].itemId)
            : issue.target === 'threshold'
              ? THRESHOLD_KEY
              : null,
      }));
  });
  /** "Antes de guardar": what is graded, the split, the data and the prompt. */
  readonly checks = computed<readonly SummaryCheck[]>(() => {
    this.i18n.lang();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`rubricAuthoring.gradingPlan.summary.checks.${key}`, params);
    if (this.showFirstRun()) {
      // The plan underneath is only the start: the checks wait for a starting point.
      return [
        { id: 'what', tone: 'neutral', label: t('what'), value: t('whatNone') },
        { id: 'split', tone: 'neutral', label: t('split'), value: t('splitNone') },
        { id: 'data', tone: 'neutral', label: t('data'), value: t('dataNone') },
      ];
    }
    const count = this.draft()?.items.length ?? 0;
    const total = this.total();
    const dataIssues = this.summaryIssues().length;
    const difference = Math.round(Math.abs(100 - total) * 100) / 100;
    const list: SummaryCheck[] = [
      {
        id: 'what',
        tone: count > 0 ? 'success' : 'neutral',
        label: t('what'),
        value: count > 0 ? t(count === 1 ? 'whatOne' : 'whatMany', { count }) : t('whatNone'),
      },
      {
        id: 'split',
        tone: count === 0 ? 'neutral' : total === 100 ? 'success' : 'warning',
        label: t('split'),
        value:
          total === 100
            ? t('splitOk')
            : t(total > 100 ? 'splitOver' : 'splitUnder', { n: difference }),
      },
      {
        id: 'data',
        tone: dataIssues > 0 ? 'danger' : 'success',
        label: t('data'),
        value:
          dataIssues === 0
            ? t('dataOk')
            : t(dataIssues === 1 ? 'dataOne' : 'dataMany', { count: dataIssues }),
      },
    ];
    const ai = this.aiRows();
    if (ai.length > 0) {
      const unapproved = ai.filter(row => row.prompt !== 'approved').length;
      list.push({
        id: 'prompt',
        tone: unapproved > 0 ? 'warning' : 'success',
        label: t('prompt'),
        value:
          unapproved === 0
            ? t('promptOk')
            : t(this.showReview() ? 'promptPending' : 'promptAfterSave', { count: unapproved }),
      });
    }
    return list;
  });
  readonly statusText = computed(() => {
    this.i18n.lang();
    const count = this.issues().length;
    return this.i18n.t(
      count === 0
        ? 'rubricAuthoring.gradingPlan.status.ok'
        : 'rubricAuthoring.gradingPlan.status.issues',
      { count },
    );
  });
  /** "Qué pasa al guardar": always shown, also when there is nothing to save. */
  readonly saveSentence = computed(() => {
    this.i18n.lang();
    const before = this.preview();
    if (!before) return '';
    if (this.showFirstRun()) return this.i18n.t('rubricAuthoring.gradingPlan.summary.firstRunSave');
    if (!this.isDirty() && this.hasStored()) {
      return this.i18n.t('rubricAuthoring.gradingPlan.summary.noChanges');
    }
    if (!this.planValid()) return this.i18n.t('rubricAuthoring.gradingPlan.summary.fixFirst');
    return this.i18n.t(
      before.activatesNow
        ? 'rubricAuthoring.gradingPlan.publish.activates'
        : 'rubricAuthoring.gradingPlan.publish.waits',
      { items: this.previewNames() },
    );
  });
  readonly canSimulate = computed(
    () => this.planValid() && !this.languageLocked() && !this.showFirstRun(),
  );
  /** Icon of the starting point card: the level's, a folder for a template, sliders otherwise. */
  readonly startIcon = computed(() => {
    const index = this.presets().findIndex(preset => preset.id === this.presetKey());
    if (index >= 0) return LEVEL_ICONS[index % LEVEL_ICONS.length];
    return this.selectedTemplate() ? 'folder' : 'sliders';
  });

  thresholdError(): string {
    const issue = this.issues().find(candidate => candidate.target === 'threshold');
    return issue ? planIssueText(this.i18n, issue) : '';
  }

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.promptRequest?.unsubscribe();
      this.simulationRequest?.unsubscribe();
      this.draftRequest?.unsubscribe();
      if (this.draftTimer) clearTimeout(this.draftTimer);
    });
    effect(() => this.templates.language.set(this.language()));
    // The preview follows the draft once the teacher pauses typing.
    effect(() => {
      this.draft();
      const shown = this.showDraftPreview();
      untracked(() => {
        if (this.draftTimer) clearTimeout(this.draftTimer);
        this.draftTimer = shown
          ? setTimeout(() => this.refreshDraftPrompts(), DRAFT_PROMPT_DEBOUNCE_MS)
          : null;
      });
    });
    // The prompts to review belong to the saved candidate, whenever AI items wait for approval.
    effect(() => {
      const stored = this.stored();
      const challengeId = this.challengeId();
      untracked(() => this.loadPrompts(challengeId, stored));
    });
    // A focus requested before the plan arrived waits for the draft, then opens the prompt.
    effect(() => {
      if (!this.promptFocusPending()) return;
      if (this.reviewItems().length === 0) return;
      untracked(() => {
        this.promptFocusPending.set(false);
        this.openPromptReview();
      });
    });
  }

  /** Saves from outside the tab (the page header) down the same path. */
  saveChanges(options?: RubricSaveOptions): void {
    const draft = this.draft();
    if (!this.canSaveChanges() || !draft) {
      options?.onSettled?.(false);
      return;
    }
    // The engine refuses to publish an active plan that is not graded automatically: say so before
    // the plan is stored, while the mode can still be moved in the same action.
    if (this.automaticGradingNeeded()) {
      this.pendingSave = options;
      this.gradingModePrompt.set(true);
      return;
    }
    this.saving.set(true);
    this.service
      .save(this.challengeId(), this.expectedCandidateId(), draft, options?.approvePrompts ?? false)
      .subscribe({
        next: saved => {
          this.state.set(saved);
          this.clearConflict();
          this.saving.set(false);
          this.serverIssues.set([]);
          this.rejectedAsWhole.set(false);
          // A backend that does not know the teacher's rules ignores them and answers the plan it already
          // had: say so and keep the text, instead of showing a prompt that is not the one that was written.
          const sent = draft.promptInstructions ?? null;
          if (sent !== null && (saved.candidate?.document.promptInstructions ?? null) !== sent) {
            this.draft.set(draft);
            this.toast.error(this.i18n.t('rubricAuthoring.gradingPlan.prompt.notStored'));
            options?.onSettled?.(false);
            return;
          }
          if (options?.approvePrompts) {
            this.toast.success(this.i18n.t('rubricAuthoring.gradingPlan.prompt.approvedToast'));
          } else if (!options?.quietSuccess) {
            const active =
              !!saved.active && saved.active.planVersionId === saved.candidate?.planVersionId;
            this.toast.success(
              this.i18n.t(
                active
                  ? 'rubricAuthoring.gradingPlan.saved.active'
                  : 'rubricAuthoring.gradingPlan.saved.waiting',
              ),
            );
          }
          options?.onSettled?.(true);
        },
        error: (error: unknown) => {
          this.saving.set(false);
          this.handleSaveError(error);
          options?.onSettled?.(false);
        },
      });
  }

  /**
   * Writes the automatic grading an active plan needs, then runs the save the prompt interrupted.
   * The engine replaces the whole definition, so the rest of it travels as the latest version has
   * it; only the mode changes.
   * @param then the save to run once the mode is written, or none to only change it
   */
  private writeAutomaticGrading(then?: RubricSaveOptions): void {
    this.gradingModePrompt.set(false);
    this.saving.set(true);
    this.gradingModeEditor.setGradingMode('AUTOMATIC').subscribe({
      next: () => {
        this.automaticGradingGranted.set(true);
        this.saving.set(false);
        this.toast.success(this.i18n.t('rubricAuthoring.gradingPlan.automaticGradingApplied'));
        if (then) this.saveChanges(then);
      },
      error: (error: unknown) => {
        this.saving.set(false);
        then?.onSettled?.(false);
        this.toast.error(
          this.i18n.t(
            challengeMutationErrorKey(error, 'rubricAuthoring.gradingPlan.automaticGradingFailed'),
          ),
        );
      },
    });
  }

  /** The prompt's confirm: the mode changes and the interrupted save goes on. */
  confirmAutomaticGrading(): void {
    const options = this.pendingSave;
    this.pendingSave = undefined;
    this.writeAutomaticGrading(options);
  }

  /** The prompt's cancel: neither the mode nor the plan is written, and the save says so. */
  cancelAutomaticGrading(): void {
    this.gradingModePrompt.set(false);
    this.pendingSave?.onSettled?.(false);
    this.pendingSave = undefined;
  }

  /** The warning's own action: only the mode changes, the plan stays exactly as it is. */
  applyAutomaticGrading(): void {
    this.pendingSave = undefined;
    this.writeAutomaticGrading();
  }

  /** Goes back to the last saved plan. */
  discardChanges(): void {
    if (this.saving()) return;
    if (this.conflict()) {
      this.loadCurrent();
      return;
    }
    this.draft.set(this.base());
    this.serverIssues.set([]);
    this.rejectedAsWhole.set(false);
    this.presetKey.set(CUSTOM_PRESET_KEY);
    this.appliedTemplateId.set(null);
    this.startedFrom.set(null);
  }

  reload(): void {
    this.state.reload();
  }

  reloadLanguageCatalog(): void {
    this.languageCatalog.reload();
  }

  simulate(cases: readonly PlanSimulationCaseInput[]): void {
    const document = this.draft();
    if (!document || this.simulationLoading() || this.clientIssues().length > 0) return;
    this.simulationRequest?.unsubscribe();
    this.simulationResult.set(null);
    this.simulationFailed.set(false);
    this.simulationLoading.set(true);
    const submittedDraft = JSON.stringify(document);
    this.simulationRequest = this.service.simulate(this.challengeId(), document, cases).subscribe({
      next: result => {
        if (JSON.stringify(this.draft()) === submittedDraft) this.simulationResult.set(result);
        this.simulationLoading.set(false);
      },
      error: () => {
        this.simulationLoading.set(false);
        this.simulationFailed.set(true);
      },
    });
  }

  clearSimulation(): void {
    this.simulationResult.set(null);
    this.simulationFailed.set(false);
  }

  openSimulation(): void {
    if (this.canSimulate()) this.simulationOpen.set(true);
  }

  /** After a conflict: drops the teacher's edits and shows the plan the backend holds. */
  loadCurrent(): void {
    const latest = this.conflict();
    if (!latest) return;
    this.state.set(latest);
    this.clearConflict();
    this.serverIssues.set([]);
    this.rejectedAsWhole.set(false);
    this.presetKey.set(CUSTOM_PRESET_KEY);
    this.appliedTemplateId.set(null);
    this.startedFrom.set(null);
  }

  /** After a conflict: keeps editing; the next save is made on top of the current candidate. */
  keepEditing(): void {
    this.conflictNotice.set(false);
  }

  // Rows.
  isExpanded(key: string): boolean {
    return this.expanded().has(key);
  }

  setExpanded(key: string, open: boolean): void {
    this.expanded.update(current => {
      const next = new Set(current);
      if (open) next.add(key);
      else next.delete(key);
      return next;
    });
  }

  /**
   * Opens a row (and the quality group it sits in) and brings it into view with the focus on its
   * toggle; the threshold key focuses the passing grade field instead.
   */
  jumpTo(key: string): void {
    if (key === THRESHOLD_KEY) {
      afterNextRender(
        () =>
          this.host.nativeElement
            .querySelector<HTMLInputElement>('app-grading-plan-summary .pass input')
            ?.focus(),
        { injector: this.injector },
      );
      return;
    }
    if (
      key !== QUALITY_KEY &&
      this.qualityBundled() &&
      this.qualityRows().some(row => row.key === key)
    ) {
      this.setExpanded(QUALITY_KEY, true);
    }
    this.setExpanded(key, true);
    afterNextRender(() => this.revealRow(key), { injector: this.injector });
  }

  private revealRow(key: string): void {
    const row = this.host.nativeElement.querySelector<HTMLElement>(`[data-row-key="${key}"]`);
    if (!row) return;
    const reduceMotion =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches === true;
    row.scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'center' });
    row.querySelector<HTMLButtonElement>('.row-more button')?.focus({ preventScroll: true });
  }

  /** A weight moved on a row: with auto-balance the other items follow. */
  changeWeight(index: number, value: number): void {
    const draft = this.draft();
    if (!draft || this.locked()) return;
    const weights = setGroupWeight(
      draft.items.map(item => item.weight),
      [index],
      value,
      this.autoBalance(),
    );
    this.applyWeights(weights);
  }

  /** The weight of the quality group moved: its members scale in proportion. */
  changeQualityWeight(value: number): void {
    const draft = this.draft();
    if (!draft || this.locked()) return;
    const weights = setGroupWeight(
      draft.items.map(item => item.weight),
      this.qualityRows().map(row => row.index),
      value,
      this.autoBalance(),
    );
    this.applyWeights(weights);
  }

  private applyWeights(weights: readonly number[]): void {
    const draft = this.draft();
    if (!draft) return;
    if (draft.items.every((item, index) => item.weight === weights[index])) return;
    this.edit({
      ...draft,
      items: draft.items.map((item, index) => ({ ...item, weight: weights[index] })),
    });
  }

  /**
   * Opens the single plan prompt in its drawer and moves the focus to it. Used by the blocked exit,
   * by the AI rows and by the summary, so the teacher lands exactly where the approval happens.
   */
  focusPromptReview(): void {
    if (this.reviewItems().length === 0) {
      // The plan is still loading (for example, the rubric tab was never opened): remember the
      // request and let the effect open it when the draft has its AI criteria. A saved plan
      // without AI criteria has no prompt: nothing waits, so adding one later opens nothing.
      this.promptFocusPending.set(!this.hasStored());
      return;
    }
    this.promptFocusPending.set(false);
    this.openPromptReview();
  }

  /** The prompt drawer opened or closed; closing it drops a half-made approval confirmation. */
  setPromptOpen(open: boolean): void {
    this.promptOpen.set(open);
    if (!open) this.promptPanel()?.cancelApprove();
  }

  /** Opens the prompt drawer and reveals the prompt inside it. */
  private openPromptReview(): void {
    // Overlays are never stacked: whatever else is open gives way to the prompt.
    this.simulationOpen.set(false);
    this.addMode.set(null);
    this.templateDialogOpen.set(false);
    this.pendingPreset.set(null);
    this.deleteTarget.set(null);
    this.promptOpen.set(true);
    afterNextRender(() => this.promptPanel()?.revealNow(), { injector: this.injector });
  }

  changeItem(index: number, change: PlanItemChange): void {
    this.updateItem(index, item => ({
      ...item,
      weight: change.weight ?? item.weight,
      minimum: change.minimum === undefined ? item.minimum : change.minimum,
      priority: change.priority ?? item.priority,
      configuration: {
        ...item.configuration,
        label: change.label ?? item.configuration.label,
        description: change.description ?? item.configuration.description,
      },
    }));
  }

  /** Which evaluation the teacher is about to take out of the plan; null when none. */
  readonly removalIndex = signal<number | null>(null);

  /** Asks first: taking an evaluation out also drops what was written in it. */
  askRemoveItem(index: number): void {
    if (!this.draft() || this.saving()) return;
    this.removalIndex.set(index);
  }

  confirmRemoveItem(): void {
    const index = this.removalIndex();
    this.removalIndex.set(null);
    if (index !== null) this.removeItem(index);
  }

  cancelRemoveItem(): void {
    this.removalIndex.set(null);
  }

  /** Takes an item out; with auto-balance its weight goes to the others in proportion. */
  removeItem(index: number, handFocus = true): void {
    const draft = this.draft();
    if (!draft || this.saving()) return;
    const remaining = draft.items.filter((_, position) => position !== index);
    this.edit({
      ...draft,
      items: this.autoBalance() && remaining.length > 0 ? adjustPlanWeights(remaining) : remaining,
    });
    // The button that had the focus went with its row: hand the focus to the neighbour row.
    // Removing from the add drawer keeps the focus there, which handles it itself.
    const neighbour = remaining[index] ?? remaining[index - 1];
    if (handFocus && neighbour) {
      const key = planItemKey(neighbour.itemId);
      afterNextRender(() => this.focusRowToggle(key), { injector: this.injector });
    }
  }

  /**
   * Moves the focus to the toggle of a row. A row inside the closed quality group cannot take it:
   * the toggle of the group does, and with no row left the add button of the group.
   */
  private focusRowToggle(key: string): void {
    const root = this.host.nativeElement;
    const visible = (element: HTMLElement | null): element is HTMLElement =>
      !!element && element.closest('[hidden]') === null;
    const target = root.querySelector<HTMLButtonElement>(
      `[data-row-key="${key}"] .row-more button`,
    );
    const group = root.querySelector<HTMLButtonElement>(
      `[data-row-key="${QUALITY_KEY}"] .row-more button`,
    );
    const fallback = root.querySelector<HTMLButtonElement>('.group-add button');
    [target, group, fallback].find(visible)?.focus();
  }

  openAdd(mode: AddDialogMode): void {
    if (this.locked()) return;
    this.addDialogMode.set(mode);
    this.addMode.set(mode);
  }

  addDimension(dimension: PlanDimension): void {
    this.append(newDimensionItem(dimension, this.usedIds(), this.defaultStyleChecks()));
  }

  addCriterion(criterion: CatalogCriterion): void {
    this.append(newCatalogItem(criterion, this.usedIds(), defaultParams(criterion)));
  }

  /** The add drawer already asked inline: takes the dimension out through the row's own removal. */
  removeDimension(dimension: PlanDimension): void {
    this.removeByReference('DIMENSION', dimension);
  }

  removeCriterion(criterion: CatalogCriterion): void {
    this.removeByReference('CATALOG_CRITERION', criterion.id);
  }

  private removeByReference(refType: GradingPlanItem['refType'], refId: string): void {
    if (this.locked()) return;
    const index = (this.draft()?.items ?? []).findIndex(
      item => item.refType === refType && item.refId === refId,
    );
    if (index >= 0) this.removeItem(index, false);
  }

  addAi(criterion: NewAiCriterion): void {
    // The first AI criterion is the moment to offer the key of the teacher, in the editor itself.
    if (this.aiRows().length === 0) {
      this.keyCalloutPending.set(true);
    }
    this.append(newLlmItem(criterion.label, criterion.description, this.usedIds()));
    this.addMode.set(null);
  }

  /** A parameter of a catalog criterion changed. */
  changeParam(index: number, change: PlanParamChange): void {
    this.updateItem(index, item => ({
      ...item,
      configuration: {
        ...item.configuration,
        params: { ...item.configuration.params, [paramKey(change.id)]: change.value },
      },
    }));
  }

  /** What the catalog says about the criterion of an item, for its body. */
  criterionOf(item: GradingPlanItem): CatalogCriterion | undefined {
    return item.refType === 'CATALOG_CRITERION' ? this.catalogById().get(item.refId) : undefined;
  }

  categoryName(item: GradingPlanItem): string {
    return this.categoryOf().get(item.refId) ?? '';
  }

  supportOf(item: GradingPlanItem): CriterionSupport {
    const criterion = this.criterionOf(item);
    return criterion
      ? criterionSupport(criterion, this.language())
      : { applicability: 'APPLICABLE', reason: '' };
  }

  /** The key drawer activated a key: the line that says who grades is read again. */
  keyActivated(): void {
    this.keyCalloutPending.set(false);
    this.personalKeys.reload();
  }

  setThreshold(value: number): void {
    const draft = this.draft();
    if (draft && draft.passingThreshold !== value) this.edit({ ...draft, passingThreshold: value });
  }

  adjustWeights(): void {
    const draft = this.draft();
    if (draft && !this.saving()) this.edit({ ...draft, items: adjustPlanWeights(draft.items) });
  }

  /**
   * A level or a template replaces every evaluation of the draft: with unsaved edits it is asked
   * first (inside the dialog that offered it), so they are not lost by a pick.
   * @param id the level or template picked
   */
  requestPreset(id: string): void {
    this.firstRunDismissed.set(true);
    if (id === this.presetKey()) {
      this.closeStartDialog();
      return;
    }
    if (this.isDirty()) {
      this.pendingPreset.set(id);
      return;
    }
    this.choosePreset(id);
    this.closeStartDialog();
  }

  confirmPreset(): void {
    const id = this.pendingPreset();
    this.pendingPreset.set(null);
    if (id !== null) this.choosePreset(id);
    this.closeStartDialog();
  }

  cancelPreset(): void {
    this.pendingPreset.set(null);
  }

  /**
   * A level picked in the first run. The evaluations are still the initial ones, so nothing is
   * lost and nothing is asked; a passing grade typed before picking is kept.
   */
  pickFirstRunLevel(id: string): void {
    const threshold = this.draft()?.passingThreshold;
    this.firstRunDismissed.set(true);
    this.choosePreset(id);
    if (threshold !== undefined && Number.isFinite(threshold)) {
      this.draft.update(draft => (draft ? { ...draft, passingThreshold: threshold } : draft));
    }
  }

  /** "Empezar solo con Corrección": keeps the plan the editor starts with and hides the picker. */
  startBlank(): void {
    this.firstRunDismissed.set(true);
  }

  choosePreset(id: string): void {
    const templateId = planTemplateIdOf(id);
    if (templateId !== null) {
      this.chooseTemplate(id, templateId);
      return;
    }
    const draft = this.draft();
    const applicable = this.applicableDimensions();
    if (!applicable) return;
    const preset = this.presets().find(candidate => candidate.id === id);
    if (!draft || !preset) {
      this.presetKey.set(CUSTOM_PRESET_KEY);
      return;
    }
    this.edit(
      planFromPreset(
        preset,
        draft.language,
        applicable,
        this.applicableCriteria(),
        draft.instructionSections,
      ),
    );
    this.presetKey.set(id);
    this.presetOrigin.set('picked');
    this.startedFrom.set(preset.name);
    this.appliedTemplateId.set(null);
    this.expanded.set(new Set());
  }

  /** Loads a template of the professor into the draft, the way a built-in level is loaded. */
  private chooseTemplate(key: string, templateId: string): void {
    const draft = this.draft();
    const template = this.templates.find(templateId);
    if (!draft || !template) {
      this.presetKey.set(CUSTOM_PRESET_KEY);
      return;
    }
    this.edit({ ...template.document, language: draft.language });
    this.presetKey.set(key);
    this.presetOrigin.set('picked');
    this.startedFrom.set(template.name);
    this.appliedTemplateId.set(templateId);
    this.expanded.set(new Set());
  }

  /** "Cambiar": the levels and the templates, in the start mode of the templates dialog. */
  openStartDialog(tab: 'levels' | 'mine' = 'levels'): void {
    if (this.locked()) return;
    this.pendingPreset.set(null);
    this.startTab.set(tab);
    this.templateDialogMode.set('start');
    this.templateDialogOpen.set(true);
  }

  private closeStartDialog(): void {
    if (this.templateDialogMode() === 'start') this.templateDialogOpen.set(false);
  }

  openTemplateDialog(): void {
    if (this.templateSaveDisabled()) return;
    const applied = this.appliedTemplateId();
    // Starting from a template, even after editing it, the name offered is its own: saving again
    // updates it.
    this.templateName.set((applied ? this.templates.find(applied)?.name : undefined) ?? '');
    this.templates.clearSaveFailure();
    this.templateDialogMode.set('save');
    this.templateDialogOpen.set(true);
  }

  openManageTemplates(): void {
    this.deleteTarget.set(null);
    this.templateDialogMode.set('manage');
    this.templateDialogOpen.set(true);
  }

  closeTemplateDialog(): void {
    if (this.templates.saving() || this.templates.removingId() !== null) return;
    this.templateDialogOpen.set(false);
    this.templates.clearSaveFailure();
    this.deleteTarget.set(null);
    this.pendingPreset.set(null);
  }

  saveTemplate(name: string): void {
    const draft = this.draft();
    if (!draft || !this.planValid()) return;
    if (this.templates.languageOfClash(name) !== null || this.templateCapReached()) return;
    this.templates.save(name, draft, template => {
      // The plan was only stored under a name: nothing was loaded or replaced.
      this.presetOrigin.set('saved');
      this.presetKey.set(planTemplateKey(template.templateId));
      this.appliedTemplateId.set(template.templateId);
      this.templateDialogOpen.set(false);
    });
  }

  askDeleteTemplate(template: GradingPlanTemplate): void {
    if (this.templates.removingId() !== null) return;
    this.deleteTarget.set(template);
  }

  cancelDeleteTemplate(): void {
    if (this.templates.removingId() !== null) return;
    this.deleteTarget.set(null);
  }

  /** Deleting a template never touches the draft; only a starting point that pointed at it goes. */
  confirmDeleteTemplate(): void {
    const target = this.deleteTarget();
    if (!target) return;
    this.templates.remove(target, gone => {
      this.deleteTarget.set(null);
      if (gone && this.presetKey() === planTemplateKey(target.templateId)) {
        this.presetKey.set(CUSTOM_PRESET_KEY);
      }
      if (gone && this.appliedTemplateId() === target.templateId) this.appliedTemplateId.set(null);
      // The row that had the focus went with the template: hand it to the next one in the dialog.
      this.templateDialog()?.focusAfterRemoval();
    });
  }

  applyStyleChecks(checks: readonly RubricStyleCheck[]): void {
    const index = this.draft()?.items.findIndex(item => item === this.styleItem()) ?? -1;
    if (index < 0) return;
    this.updateItem(index, item => ({
      ...item,
      configuration: {
        ...item.configuration,
        params: { ...item.configuration.params, styleChecks: [...checks] },
      },
    }));
  }

  // Prompts.
  /** Whether the saved item is the one on screen, so its prompt is what the teacher is reading. */
  private matchesSaved(item: GradingPlanItem): boolean {
    const saved = this.stored()?.candidate?.document.items.find(
      candidate => candidate.itemId === item.itemId,
    );
    return (
      !!saved &&
      saved.configuration.label === item.configuration.label &&
      saved.configuration.description === item.configuration.description
    );
  }

  /** Where the prompt of a row stands: approved (carries over), pending in the saved plan, or a draft. */
  private promptStateOf(item: GradingPlanItem, draft: GradingPlanDocument): PlanPromptState | null {
    if (item.source !== 'NON_DETERMINISTIC') return null;
    if (approvalCarriesOver(item, draft, approvedSources(this.stored()))) return 'approved';
    return this.matchesSaved(item) && this.savedRulesOnScreen() ? 'pending' : 'draft';
  }

  /** The rules on screen are the saved ones. */
  private readonly savedRulesOnScreen = computed(() => {
    const draft = this.draft();
    // The prompt instructions and the private sections both go into every AI prompt.
    return !!draft && sameAiRules(draft, this.stored()?.candidate?.document);
  });

  /** The AI items of the plan on screen, whose prompts the teacher reviews together. */
  private readonly reviewItems = computed(() =>
    (this.draft()?.items ?? []).filter(item => item.source === 'NON_DETERMINISTIC'),
  );

  /**
   * The saved prompt of the plan, waiting for approval or already approved: shown only once every AI
   * item on screen and the rules are the saved ones, so what is read is what would be (or was)
   * approved. Anything else is the draft.
   */
  readonly showReview = computed(
    () =>
      this.savedHasAi() &&
      this.reviewItems().length > 0 &&
      this.reviewItems().every(item => this.matchesSaved(item)) &&
      this.savedRulesOnScreen(),
  );
  /** The saved plan has criteria the AI grades, so it has a saved prompt: waiting for approval or approved. */
  private readonly savedHasAi = computed(
    () =>
      this.stored()?.candidate?.document.items.some(item => item.source === 'NON_DETERMINISTIC') ??
      false,
  );
  /** The prompt drawer has something to show: the saved prompt to approve, or the draft. */
  readonly showPromptPanel = computed(
    () => this.promptOpen() && (this.showReview() || this.showDraftPreview()),
  );

  /**
   * An edit of the existing sections of the private guidance, made in the prompt itself. The platform rules are
   * not editable: own rules a stored plan already carries travel unchanged.
   */
  changeInstructionSections(sections: readonly LlmGradingInstructionSection[]): void {
    const draft = this.draft();
    if (draft && !this.saving()) this.edit({ ...draft, instructionSections: sections });
  }

  /** An edit of the teacher's text of an AI criterion, made in the prompt itself. */
  changeCriterionText(change: PlanPromptCriterionChange): void {
    const draft = this.draft();
    if (!draft || this.saving()) return;
    const { itemId, ...text } = change;
    this.edit({
      ...draft,
      items: draft.items.map(item =>
        item.itemId === itemId
          ? { ...item, configuration: { ...item.configuration, ...text } }
          : item,
      ),
    });
  }

  /** The issues of the guidance and of the items, which the prompt shows on its fields. */
  readonly promptIssues = computed(() =>
    this.issues().filter(issue => issue.target === 'section' || issue.target === 'item'),
  );

  /** The prompts of the AI items, in the order of the plan. */
  readonly reviewEntries = computed<readonly PlanPromptEntry[]>(() =>
    this.reviewItems().flatMap(
      item => this.prompts().find(entry => entry.itemId === item.itemId) ?? [],
    ),
  );

  /** The weight of each AI item in the plan, which the review shows instead of its own 100 %. */
  readonly reviewWeights = computed<ReadonlyMap<string, number>>(
    () => new Map(this.reviewItems().map(item => [item.itemId, item.weight])),
  );

  /** The AI criteria of the plan, so a draft preview also shows what the model will grade. */
  readonly promptCriteria = computed(() =>
    this.reviewItems().map(item => ({
      itemId: item.itemId,
      index: this.draft()?.items.indexOf(item) ?? -1,
      label: item.configuration.label || item.itemId,
      description: item.configuration.description,
      weight: item.weight,
    })),
  );

  // Live preview of the prompts of the plan being edited, before anything is saved.
  readonly draftPrompts = signal<readonly PlanPromptEntry[]>([]);
  readonly draftLoading = signal(false);
  readonly draftFailed = signal(false);
  private draftRequest: Subscription | null = null;
  private draftTimer: ReturnType<typeof setTimeout> | null = null;

  /** The prompt of the plan being edited is shown while there is no saved prompt to approve. */
  readonly showDraftPreview = computed(() => this.reviewItems().length > 0 && !this.showReview());

  /** Asks for the prompts of the draft now. */
  refreshDraftPrompts(): void {
    const draft = this.draft();
    this.draftRequest?.unsubscribe();
    if (!draft || this.reviewItems().length === 0) {
      this.draftPrompts.set([]);
      this.draftLoading.set(false);
      this.draftFailed.set(false);
      return;
    }
    this.draftLoading.set(true);
    this.draftFailed.set(false);
    this.draftRequest = this.service.previewPrompts(this.challengeId(), draft).subscribe({
      next: entries => {
        this.draftPrompts.set(entries);
        this.draftLoading.set(false);
      },
      error: () => {
        this.draftLoading.set(false);
        this.draftFailed.set(true);
      },
    });
  }

  retryPrompts(): void {
    this.loadPrompts(this.challengeId(), this.stored());
  }

  /** Approves the plan prompt once: the backend approves every pending criterion in one transaction. */
  approvePrompts(entries: readonly PlanPromptEntry[]): void {
    if (this.approving() !== null || entries.length === 0) return;
    if (!this.showReview()) {
      // A draft has nothing saved to approve: one request saves the plan and approves what it renders.
      this.saveChanges({ approvePrompts: true });
      return;
    }
    const challengeId = this.challengeId();
    const planVersionId = entries[0].planVersionId;
    this.approving.set(entries[0].itemId);
    this.service.approveAllPrompts(challengeId, planVersionId).subscribe({
      next: state => {
        this.applyReadState(state);
        this.toast.success(this.i18n.t('rubricAuthoring.gradingPlan.prompt.approvedToast'));
      },
      error: (error: unknown) => {
        // A frontend deployed before the backend does not know the one-call endpoint: approve the
        // same entries with the per-item contract instead of leaving the teacher stuck.
        if (this.unknownOneCallEndpoint(error)) {
          this.approveOneByOne(entries);
          return;
        }
        this.finishApprovalFailure(challengeId);
      },
    });
  }

  /**
   * The backend answered that the one-call route does not exist (an older deployment), not that
   * the challenge or the plan is missing. The backend names an unknown route with
   * `ROUTE_NOT_FOUND`; a real 404 carries `PRACTICAL_CHALLENGE_NOT_FOUND` or another code.
   */
  private unknownOneCallEndpoint(error: unknown): boolean {
    if (!(error instanceof GradingPlanWriteError)) return false;
    if (error.status === 405) return true;
    if (error.status !== 404) return false;
    const marker = (error.code ?? error.type ?? '')
      .split('/')
      .pop()
      ?.toUpperCase()
      .replaceAll('-', '_');
    return marker === 'ROUTE_NOT_FOUND';
  }

  /** Compatibility path for an older backend: approves each prompt with its exact identity and hash. */
  private approveOneByOne(entries: readonly PlanPromptEntry[]): void {
    const challengeId = this.challengeId();
    this.approving.set(entries[0].itemId);
    concat(
      ...entries.map(entry =>
        defer(() =>
          this.service.approvePrompt(challengeId, entry.planVersionId, entry.itemId, entry.prompt),
        ),
      ),
    )
      .pipe(
        toArray(),
        switchMap(() => this.service.read(challengeId)),
      )
      .subscribe({
        next: state => {
          this.applyReadState(state);
          this.toast.success(this.i18n.t('rubricAuthoring.gradingPlan.prompt.approvedToast'));
        },
        error: () => this.finishApprovalFailure(challengeId),
      });
  }

  /** Reports a failed approval and reads the prompts and the plan again, never retrying the same answer. */
  private finishApprovalFailure(challengeId: string): void {
    this.approving.set(null);
    this.toast.error(this.i18n.t('rubricAuthoring.gradingPlan.prompt.approveError'));
    this.loadPrompts(challengeId, this.stored());
    this.service.read(challengeId).subscribe({ next: state => this.applyReadState(state) });
  }

  /** The saved plan was read again: take it, but keep the edits made meanwhile. */
  private applyReadState(state: GradingPlanState): void {
    // Reading the plan gives the saved resource a new object identity. Keep any edits made before
    // or during the request instead of letting linkedSignal reset the draft.
    const currentDraft = this.draft();
    const hasPendingEdits = this.isDirty();
    this.approving.set(null);
    this.state.set(state);
    if (hasPendingEdits && currentDraft) this.draft.set(currentDraft);
  }

  // Helpers.
  issuesOfItem(index: number): readonly PlanIssue[] {
    return this.issues().filter(issue => issue.target === 'item' && issue.index === index);
  }

  /** The text of the weight issue of an item, for its row. */
  weightErrorOf(index: number): string {
    const issue = this.issuesOfItem(index).find(candidate => candidate.field === 'weight');
    return issue ? planIssueText(this.i18n, issue) : '';
  }

  /** The candidate the next save starts from: the one the backend holds after a conflict. */
  private expectedCandidateId(): string | null {
    const latest = this.conflict();
    return (latest ? latest.candidate : this.stored()?.candidate)?.planVersionId ?? null;
  }

  private clearConflict(): void {
    this.conflict.set(null);
    this.conflictNotice.set(false);
  }

  private usedIds(): readonly string[] {
    return (this.draft()?.items ?? []).map(item => item.itemId);
  }

  /** Adds an item; with auto-balance the rest of the plan makes room for its weight. */
  private append(item: GradingPlanItem): void {
    const draft = this.draft();
    if (!draft || this.full() || this.locked()) return;
    let items = [...draft.items, item];
    if (this.autoBalance()) {
      const weights = makeRoomFor(
        items.map(entry => entry.weight),
        items.length - 1,
      );
      items = items.map((entry, index) => ({ ...entry, weight: weights[index] }));
    }
    this.firstRunDismissed.set(true);
    // The new row stays collapsed (name, chips, weight and bar): the teacher opens it when needed.
    this.edit({ ...draft, items });
  }

  private updateItem(index: number, change: (item: GradingPlanItem) => GradingPlanItem): void {
    const draft = this.draft();
    if (!draft) return;
    this.edit({
      ...draft,
      items: draft.items.map((item, position) => (position === index ? change(item) : item)),
    });
  }

  /** Every edit by hand clears what the backend said about the previous version of the draft. */
  private edit(next: GradingPlanDocument): void {
    if (this.languageLocked()) return;
    // A prompt asked for before the plan loaded is about the saved plan, not about later edits.
    this.promptFocusPending.set(false);
    this.draft.set(next);
    this.clearSimulation();
    this.serverIssues.set([]);
    this.rejectedAsWhole.set(false);
    this.presetKey.set(CUSTOM_PRESET_KEY);
  }

  private nameOf(item: GradingPlanItem): string {
    if (item.refType === 'DIMENSION') {
      return this.i18n.t(`rubricAuthoring.dimensions.${item.refId.toLowerCase()}`);
    }
    if (item.configuration.label) return item.configuration.label;
    if (item.source === 'NON_DETERMINISTIC') return this.i18n.t('rubricAuthoring.plan.untitled');
    return this.criterionOf(item)?.name ?? item.refId;
  }

  private descriptionOf(item: GradingPlanItem): string {
    if (item.refType === 'DIMENSION') {
      return this.i18n.t(`rubricAuthoring.dimensionHints.${item.refId.toLowerCase()}`);
    }
    if (item.source === 'NON_DETERMINISTIC') {
      return (
        item.configuration.description || this.i18n.t('rubricAuthoring.gradingPlan.row.aiEmpty')
      );
    }
    return this.criterionOf(item)?.description ?? item.configuration.description;
  }

  private whereOf(draft: GradingPlanDocument, issue: PlanIssue): string {
    if (issue.target === 'item' && issue.index !== null) {
      const item = draft.items[issue.index];
      if (!item) return '';
      return item.refType === 'DIMENSION'
        ? this.i18n.t(`rubricAuthoring.dimensions.${item.refId.toLowerCase()}`)
        : item.configuration.label || this.i18n.t('rubricAuthoring.plan.untitled');
    }
    if (issue.target === 'section') return this.i18n.t('rubricAuthoring.plan.instructions');
    if (issue.target === 'threshold') return this.i18n.t('rubricAuthoring.plan.approveTitle');
    return '';
  }

  private loadPrompts(challengeId: string, stored: GradingPlanState | undefined): void {
    this.promptRequest?.unsubscribe();
    const version = stored?.candidate?.planVersionId;
    this.promptsFailed.set(false);
    const hasAi = stored?.candidate?.document.items.some(
      item => item.source === 'NON_DETERMINISTIC',
    );
    if (!version || !hasAi) {
      this.prompts.set([]);
      this.promptsLoading.set(false);
      return;
    }
    this.promptsLoading.set(true);
    this.promptRequest = this.service.prompts(challengeId, version).subscribe({
      next: entries => {
        this.prompts.set(entries);
        this.promptsLoading.set(false);
      },
      error: () => {
        this.promptsLoading.set(false);
        this.promptsFailed.set(true);
      },
    });
  }

  private handleSaveError(error: unknown): void {
    if (error instanceof GradingPlanWriteError && error.isConflict) {
      // The candidate changed meanwhile: the edits stay and the teacher chooses what to do.
      this.service.read(this.challengeId()).subscribe({
        next: latest => {
          this.conflict.set(latest);
          this.conflictNotice.set(true);
          this.toast.warning(this.i18n.t('rubricAuthoring.gradingPlan.conflict'));
        },
        error: () => this.toast.error(this.i18n.t('rubricAuthoring.saveError')),
      });
      return;
    }
    // A refused plan is explained once, on the form: the summary list and the marked fields, or
    // the callout of a plan rejected as a whole. No toast repeats them.
    if (error instanceof GradingPlanWriteError && error.issues.length > 0) {
      const located = locateServerIssues(error.issues);
      this.serverIssues.set(located);
      this.openRowsWith(located);
      return;
    }
    if (error instanceof GradingPlanWriteError && error.isSemantic) {
      this.rejectedAsWhole.set(true);
      return;
    }
    // The backend text never reaches the toast: say it in our own words.
    this.toast.error(
      this.i18n.t(
        error instanceof GradingPlanWriteError && error.status === 403
          ? 'llmGradingRubric.errors.forbidden'
          : 'rubricAuthoring.saveError',
      ),
    );
  }

  /** A closed row with an invalid field opens, so the problem is in sight. */
  private openRowsWith(issues: readonly PlanIssue[]): void {
    const items = this.draft()?.items ?? [];
    const keys = issues
      .filter(issue => issue.target === 'item' && issue.index !== null && items[issue.index])
      .map(issue => planItemKey(items[issue.index ?? 0].itemId));
    if (keys.length === 0) return;
    const quality = new Set(this.qualityRows().map(row => row.key));
    this.expanded.update(current => {
      const next = new Set(current);
      for (const key of keys) {
        next.add(key);
        if (quality.has(key) && this.qualityBundled()) next.add(QUALITY_KEY);
      }
      return next;
    });
  }
}

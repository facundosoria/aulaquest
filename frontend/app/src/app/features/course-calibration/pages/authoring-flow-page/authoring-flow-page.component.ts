import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, finalize, interval, map, Observable, of, switchMap, throwError } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericSegmented,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericStep,
  GenericStepper,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { OrganizationScopedStorageService } from '../../../../core/organization/organization-scoped-storage.service';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  criteriaSignature,
  criterionKeys,
  toDimensionInputs,
} from '../../data-access/authoring-criteria';
import { casesFromGoldenSet, goldenSetPreparedFor } from '../../data-access/base-draft';
import { CourseGoldenSetsService, QUIET_WIRE } from '../../data-access/course-calibration-api';
import {
  AUTHORING_STEPS,
  AuthoringFlowStore,
  AuthoringMode,
  AuthoringStep,
  RubricStart,
} from '../../data-access/authoring-flow.store';
import { AUTHORING_SCOPE } from '../../data-access/authoring-scope';
import { AUTHORING_SERVER_SUPPORT } from '../../data-access/authoring-server-support';
import { bundleFromDraft, DraftProblem, I18nText } from '../../data-access/bundle-draft';
import { describeBundleErrors } from '../../data-access/bundle-errors';
import { isModelChosen, modelFailureKey } from '../../data-access/calibration-models';
import { failureAnswer } from '../../data-access/calibration.models';
import { clearPendingJob, pendingJobStorage } from '../../data-access/pending-job';
import { PlatformAiRequest } from '../../data-access/platform-ai-request';
import { hasStaleWeights } from '../../data-access/prompt-parts';
import {
  authoringErrorCode,
  bundleErrorsOf,
  RubricAuthoringService,
} from '../../data-access/rubric-authoring-api';
import {
  AUTHORING_LIMITS,
  AUTHORING_POLICY_MESSAGE_KEYS,
  AuthoringErrorCode,
  RubricBundleConfirmation,
  RubricBundleConfirmationInput,
} from '../../data-access/rubric-authoring.models';
import { rubricStartOf } from '../../data-access/rubric-start';
import { CALIBRATION_HELP, CalibrationHelpId } from '../../help-topics';
import { CalibrationModelSelectComponent } from '../../ui/calibration-model-select/calibration-model-select.component';
import { CasesEditorComponent } from '../../ui/cases-editor/cases-editor.component';
import {
  CriteriaEditorComponent,
  CriterionEdit,
} from '../../ui/criteria-editor/criteria-editor.component';
import {
  ExternalAiPanelComponent,
  PasteCheck,
} from '../../ui/external-ai-panel/external-ai-panel.component';
import { LevelEdit, LevelsEditorComponent } from '../../ui/levels-editor/levels-editor.component';
import { PromptDialogComponent } from '../../ui/prompt-dialog/prompt-dialog.component';
import { RubricNameFieldComponent } from '../../ui/rubric-name-field/rubric-name-field.component';

const PLATFORM_TEMPLATE = 'platform:';
const COURSE_TEMPLATE = 'course:';
/** Title and help of each step. */
const STEP_TEXT: Record<AuthoringStep, { title: string; help: CalibrationHelpId }> = {
  criteria: { title: 'calibrationFlow.criteria.title', help: 'criteria' },
  request: { title: 'calibrationFlow.external.title', help: 'external' },
  levels: { title: 'calibrationFlow.levels.title', help: 'levels' },
  cases: { title: 'calibrationFlow.cases.title', help: 'cases' },
};
/** How many problems the bottom bar names before "y N más". */
const SHOWN_PROBLEMS = 2;

/** What the teacher reads when the confirmation is refused with a known code. */
const CONFIRM_ERRORS: Partial<Record<AuthoringErrorCode, string>> = {
  AUTHORING_CALIBRATION_UNAVAILABLE: 'calibrationFlow.confirm.unavailable',
  EVALUATION_AUTHORING_BLOCKED: 'calibrationFlow.confirm.blocked',
  LLM_RUBRIC_NAME_TAKEN: 'calibrationFlow.confirm.nameTaken',
  LLM_RUBRIC_DUPLICATE_CONTENT: 'calibrationFlow.confirm.duplicate',
  LLM_RUBRIC_VERSION_UNCHANGED: 'calibrationFlow.confirm.unchanged',
  LLM_GOLDEN_SET_NAME_TAKEN: 'calibrationFlow.confirm.nameTaken',
  ...AUTHORING_POLICY_MESSAGE_KEYS,
};

/**
 * Creating a rubric with the platform AI or with another AI, in focused mode (the course tabs step
 * aside): criteria → request (prompt dialog or copy and paste) → levels → test cases → start the
 * calibration. Everything lives in `AuthoringFlowStore`, so going back loses nothing; nothing is
 * saved until "Iniciar calibración", which saves the rubric, the cases and the run in one go.
 */
@Component({
  selector: 'app-authoring-flow-page',
  imports: [
    CalibrationModelSelectComponent,
    CasesEditorComponent,
    CriteriaEditorComponent,
    ExternalAiPanelComponent,
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericSegmented,
    GenericSelect,
    GenericSkeleton,
    GenericStepper,
    HelpHintComponent,
    LevelsEditorComponent,
    PageComponent,
    PromptDialogComponent,
    RouterLink,
    RubricNameFieldComponent,
    TPipe,
  ],
  providers: [AuthoringFlowStore, PlatformAiRequest],
  templateUrl: './authoring-flow-page.component.html',
  styleUrl: './authoring-flow-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // The course header and tabs step aside while a rubric is being created.
  host: { 'data-focus-task': '', '(window:beforeunload)': 'onBeforeUnload($event)' },
})
export class AuthoringFlowPageComponent {
  readonly store = inject(AuthoringFlowStore);
  readonly request = inject(PlatformAiRequest);
  private readonly api = inject(RubricAuthoringService);
  /** The course, or the platform for the admin: same screens, other endpoints. */
  readonly scope = inject(AUTHORING_SCOPE);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly storage = pendingJobStorage(inject(OrganizationScopedStorageService));
  private readonly query = toSignal(inject(ActivatedRoute).queryParamMap, { requireSync: true });

  protected readonly help = CALIBRATION_HELP;
  protected readonly limits = AUTHORING_LIMITS;
  protected readonly shownProblems = SHOWN_PROBLEMS;
  readonly courseId = this.scope.id;
  /**
   * "Ajustar puntajes y recalibrar" (`mode=scores&from=`): the next version of a rubric where only
   * the scores change (weights, the score of each level and those of each case). It is a version
   * made by hand, so the flow runs as `manual` with the rest of the draft read only.
   */
  readonly scoresMode = computed(() => this.query().get('mode') === 'scores');
  readonly mode = computed<AuthoringMode>(() => {
    const mode = this.query().get('mode');
    if (mode === 'scores') return 'manual';
    return mode === 'external' || mode === 'manual' ? mode : 'ai';
  });

  private readonly packs = this.scope.rubrics;
  private readonly goldenSetsApi = inject(CourseGoldenSetsService);
  /** Golden Sets of the course, read only when a next version starts from a base (`from`). */
  private readonly goldenSets = this.scope.platform
    ? null
    : this.goldenSetsApi.goldenSetsResource(
        () => (this.query().get('from') ? this.courseId() : undefined),
        QUIET_WIRE,
      );
  /** The cases of the base could not be read: the next version starts with blank ones. */
  readonly baseCasesMissing = signal(false);
  private beginning = false;
  /** The prompt saved with the base is being read: the AI request waits for it. */
  private readonly savedPromptPending = signal(false);
  private openWhenSaved = false;
  /** The saved prompt could not be read (not the same as having none): the AI starts from a suggestion. */
  readonly savedPromptFailed = signal(false);
  /** Platform templates a new course rubric may start from; the admin has none. */
  private readonly templates = this.scope.templates;
  private readonly publishedPacks = computed(() =>
    (this.packs.value()?.items ?? []).filter(item => item.state === 'PUBLISHED'),
  );

  /** The flow starts from a published rubric and waits for the Golden Sets to find its cases. */
  private readonly waitingForGoldenSets = computed(
    () =>
      AUTHORING_SERVER_SUPPORT.nextVersion &&
      !!this.query().get('from') &&
      !!this.goldenSets &&
      !this.goldenSets.value() &&
      !this.goldenSets.error(),
  );

  readonly catalogError = computed(() => !!this.packs.error() || !!this.templates?.error());

  retryCatalogs(): void {
    if (this.packs.error()) this.packs.reload();
    if (this.templates?.error()) this.templates.reload();
  }

  /** Ready once the course and its rubrics are known and the flow has started. */
  readonly ready = signal(false);
  private initialSignature = '';
  private finished = false;

  readonly leaveOpen = signal(false);
  private resolveLeave: ((allow: boolean) => void) | null = null;
  readonly changesOpen = signal(false);

  /** The copy-and-paste step. */
  readonly copyText = signal<string | null>(null);
  readonly copyError = signal('');
  readonly pasted = signal('');
  readonly checking = signal(false);
  readonly pasteCheck = signal<PasteCheck>(null);
  private externalFor = '';

  readonly confirming = signal(false);
  readonly confirmError = signal('');
  readonly confirmUncertain = signal(false);
  readonly confirmationLocked = computed(() => this.confirming() || this.confirmUncertain());
  private pendingConfirmation: RubricBundleConfirmationInput | null = null;
  /**
   * The model of the last attempt. A retry after a lost answer sends it again: the server refuses a
   * repeated key with another model.
   */
  private lastModelSent: string | null = null;

  /** The model the calibration runs with: the scope's default until the teacher picks another. */
  readonly models = this.scope.models;
  readonly modelId = linkedSignal(() => this.models.defaultId());
  readonly modelReady = computed(() =>
    isModelChosen(this.models.options(), this.modelId(), this.models.failed()),
  );
  /** There are models, but none is chosen: the reason the start is disabled. */
  readonly modelPending = computed(
    () => !this.modelReady() && !this.models.failed() && this.models.options().length > 0,
  );
  /**
   * The model is required: without one chosen from the list nothing starts, also when the list
   * could not be read (the selector offers to read it again).
   */
  readonly modelBlocked = computed(() => !this.modelReady());

  /** Ticks every second while the prompt dialog is open (elapsed time and countdown). */
  readonly now = signal(Date.now());

  constructor() {
    // A rubric made or calibrated in this session may not be in the list the scope kept: read it
    // again before starting from one of them (`from`), and wait for it.
    if (this.query().get('from')) this.packs.reload();
    effect(() => {
      const courseId = this.courseId();
      if (
        !courseId ||
        !this.packs.value() ||
        this.packs.isLoading?.() ||
        (this.templates && !this.templates.value()) ||
        this.catalogError() ||
        this.waitingForGoldenSets() ||
        untracked(this.ready) ||
        this.beginning
      ) {
        return;
      }
      untracked(() => this.begin(courseId));
    });
    const tick = interval(1000).subscribe(() => {
      if (this.request.phase() !== 'closed') this.now.set(Date.now());
    });
    this.destroyRef.onDestroy(() => tick.unsubscribe());
  }

  private begin(courseId: string): void {
    const packs = this.publishedPacks();
    const fromId = this.query().get('from');
    const base =
      AUTHORING_SERVER_SUPPORT.nextVersion && fromId
        ? (packs.find(item => item.id === fromId) ?? null)
        : null;
    this.store.start(this.mode(), base ? rubricStartOf(base) : null);
    this.store.takenNames.set(
      [...new Set((this.packs.value()?.items ?? []).map(item => item.name))].filter(
        name => name !== base?.name,
      ),
    );
    this.store.courseRubrics.set(packs.map(rubricStartOf));
    const pending =
      this.query().get('resume') && this.mode() === 'ai' ? this.request.resume(courseId) : null;
    if (pending) this.store.restore(pending);
    if (base && !pending) {
      this.beginning = true;
      this.loadBase(courseId, base.id);
      return;
    }
    this.finishBegin();
  }

  private finishBegin(): void {
    this.initialSignature = this.snapshot();
    this.ready.set(true);
  }

  /**
   * A next version starts with the levels and test cases of its base, to change them: the levels
   * come with the rubric, the cases from the Golden Set it was calibrated with. Without that
   * Golden Set (or if it cannot be read) the levels are kept and the cases start blank.
   */
  private loadBase(courseId: string, baseId: string): void {
    const start = this.store.base();
    const levels = start?.levels ?? [];
    const keys = start?.keys?.every(Boolean)
      ? start.keys
      : criterionKeys((start?.criteria ?? []).map(item => item.name));
    this.loadSavedPrompt(courseId, baseId);
    const done = (cases: ReturnType<typeof casesFromGoldenSet> | null): void => {
      this.store.loadBaseDraft(levels, cases);
      this.baseCasesMissing.set(!cases?.length);
      this.beginning = false;
      this.finishBegin();
    };
    // "Ajustar puntajes" names the cases of the run (`cases=`): those are the ones it calibrated,
    // whatever the newest set prepared for the rubric is. Without it the newest one is used.
    const wanted = this.query().get('cases');
    const read = (id: string): Observable<ReturnType<typeof casesFromGoldenSet>> =>
      (this.scope.platform
        ? this.api.platformGoldenSet(id)
        : this.goldenSetsApi.detail(courseId, id)
      ).pipe(map(detail => casesFromGoldenSet(detail.cases, keys)));
    const source: Observable<ReturnType<typeof casesFromGoldenSet> | null> = wanted
      ? read(wanted)
      : this.scope.platform
        ? this.api.platformGoldenSets().pipe(
            switchMap(page => {
              const prepared = goldenSetPreparedFor(page.items ?? [], baseId);
              return prepared ? read(prepared.id) : of(null);
            }),
          )
        : (() => {
            const golden = goldenSetPreparedFor(this.goldenSets?.value()?.items ?? [], baseId);
            return golden ? read(golden.id) : of(null);
          })();
    // error-toast-exempt: the base cases are a convenience; without them the levels are kept and the screen says the cases start blank.
    source
      .pipe(
        catchError(() => of(null)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(cases => done(cases));
  }

  /**
   * Reads the prompt saved with the base, so the platform AI request starts from what the teacher
   * sent last time instead of a new suggestion. The admin reads it from the institutional template
   * (llm-service 4.59.0); a template with none starts from the suggested prompt.
   */
  private loadSavedPrompt(courseId: string, baseId: string): void {
    this.savedPromptPending.set(true);
    this.savedPromptFailed.set(false);
    // error-toast-exempt: a convenience; without it the dialog starts from the suggested prompt.
    this.api
      .detailedPrompt(courseId, baseId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: text => {
          this.store.savedPrompt.set(text);
          this.savedPromptRead();
        },
        // Unreadable is not "not read yet": nothing is known of it, so none is offered to refresh.
        error: () => {
          this.savedPromptFailed.set(true);
          this.store.savedPrompt.set(null);
          this.savedPromptRead();
        },
      });
  }

  private savedPromptRead(): void {
    this.savedPromptPending.set(false);
    if (!this.openWhenSaved) return;
    this.openWhenSaved = false;
    this.openRequest();
  }

  private snapshot(): string {
    return JSON.stringify([
      this.store.rubricName(),
      criteriaSignature(this.store.criteria()),
      this.store.caseCount(),
      this.pasted(),
    ]);
  }

  // ---- Steps -----------------------------------------------------------------------------

  /** By hand there is nothing to ask an AI: the flow goes from the criteria to the levels. */
  private readonly visibleSteps = computed(() =>
    AUTHORING_STEPS.filter(step => step !== 'request' || this.mode() !== 'manual'),
  );
  readonly stepIndex = computed(() => this.visibleSteps().indexOf(this.store.step()));

  readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    const current = this.stepIndex();
    const reachable = (step: AuthoringStep): boolean => {
      if (step === 'criteria') return true;
      if (step === 'request') return this.mode() === 'external' && !this.store.block();
      // The test cases wait for the levels to be fixed (see `levelsBlockCases`), except in scores mode.
      return this.store.draftReady() && (step !== 'cases' || !this.levelsBlockCases());
    };
    return this.visibleSteps().map((step, index) => ({
      id: step,
      label: this.i18n.t(
        step === 'request'
          ? `calibrationFlow.steps.request.${this.mode()}`
          : `calibrationFlow.steps.${step}`,
      ),
      locked: index > current && !reachable(step),
    }));
  });

  goToStep(event: { step: GenericStep; index: number }): void {
    if (event.step.locked || this.confirmationLocked()) return;
    const step = event.step.id as AuthoringStep;
    if (step === 'request') {
      // With the platform AI the "Prompt" step is its dialog: the copy-and-paste template would
      // start an EXTERNAL_AI draft inside an AI_ASSISTED flow.
      // Going to the prompt on purpose asks the AI again, even with a draft ready.
      if (this.mode() === 'ai') {
        if (!this.store.block()) this.openRequest();
      } else this.openExternal();
      return;
    }
    this.store.step.set(step);
  }

  /** The `h1` of the screen: the title of the step on display. */
  readonly stepTitle = computed(() => STEP_TEXT[this.store.step()].title);
  readonly stepHelp = computed(() => this.help[STEP_TEXT[this.store.step()].help]);

  readonly hubLink = this.scope.hubLink;

  // ---- Criteria --------------------------------------------------------------------------

  readonly templateOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const platform = (this.templates?.value()?.items ?? []).map(item => ({
      value: PLATFORM_TEMPLATE + item.id,
      label: this.i18n.t('calibrationFlow.criteria.platformTemplate', {
        name: item.name,
        n: item.dimensions?.length ?? 0,
      }),
    }));
    const course = this.publishedPacks().map(item => ({
      value: COURSE_TEMPLATE + item.id,
      label: this.i18n.t('calibrationFlow.criteria.courseTemplate', {
        name: item.name,
        version: item.version,
      }),
    }));
    return [
      { value: '', label: this.i18n.t('calibrationFlow.criteria.blankTemplate') },
      ...platform,
      ...course,
    ];
  });

  pickTemplate(value: string): void {
    let start: RubricStart | null = null;
    const platform = value.startsWith(PLATFORM_TEMPLATE);
    if (platform) {
      const found = this.templates
        ?.value()
        ?.items.find(item => item.id === value.slice(PLATFORM_TEMPLATE.length));
      start = found ? rubricStartOf(found) : null;
    } else if (value.startsWith(COURSE_TEMPLATE)) {
      const found = this.publishedPacks().find(
        item => item.id === value.slice(COURSE_TEMPLATE.length),
      );
      start = found ? rubricStartOf(found) : null;
    }
    this.store.applyTemplate(start ? { ...start, id: value } : null, platform);
  }

  readonly caseCountOptions = computed(() =>
    [3, 4, 5].map(n => ({ value: String(n), label: String(n) })),
  );

  readonly nameError = computed(() => {
    this.i18n.lang();
    const problem = this.store.nameProblem();
    return this.store.nameTried() && problem
      ? this.i18n.t(`calibrationFlow.name.problem.${problem}`, {
          max: AUTHORING_LIMITS.rubricNameMax,
        })
      : '';
  });

  readonly sameWarning = computed<{ key: string; params: Record<string, string> } | null>(() => {
    const templateId = this.store.templateId();
    if (this.store.templateBlocks()) {
      const label = this.templateOptions().find(item => item.value === templateId)?.label ?? '';
      return { key: 'calibrationFlow.criteria.templateUnchanged', params: { name: label } };
    }
    const duplicate = this.store.duplicateOf();
    return duplicate
      ? {
          key: 'calibrationFlow.criteria.duplicate',
          params: { name: `${duplicate.name} · v${duplicate.version}` },
        }
      : null;
  });

  readonly undoTitle = computed(() => {
    this.i18n.lang();
    const label = this.store.undoLabel();
    if (!label) return '';
    return this.i18n.t('calibrationFlow.criteria.undoTitle', {
      change: this.i18n.t(label.key, label.params ?? {}),
    });
  });

  readonly criteriaIntro = computed<{ key: string; params: Record<string, string | number> }>(
    (): { key: string; params: Record<string, string | number> } => {
      const base = this.store.base();
      if (base && this.scoresMode()) {
        return {
          key: 'calibrationFlow.scores.intro',
          params: { name: base.name, version: base.version + 1 },
        };
      }
      return base
        ? { key: 'calibrationFlow.criteria.introNext', params: { version: base.version + 1 } }
        : { key: 'calibrationFlow.criteria.intro', params: { version: '' } };
    },
  );

  editCriterion(edit: CriterionEdit): void {
    this.store.editCriterion(edit.index, edit.field, edit.value);
  }

  /** "Crear prompt" / "Generar texto para copiar". */
  next(): void {
    if (this.store.block()) return;
    if (this.store.changes().length && !this.store.changesAccepted()) {
      this.changesOpen.set(true);
      return;
    }
    if (this.mode() === 'manual') {
      this.store.startManualDraft();
      this.store.step.set('levels');
      return;
    }
    if (this.mode() === 'ai') {
      // A draft that still fits the criteria (only weights or scores changed) is kept: nothing is
      // asked to the AI again. The "Prompt" step of the stepper asks it on purpose.
      if (this.store.draftReady()) {
        this.store.step.set('levels');
        return;
      }
      this.openRequest();
      return;
    }
    this.openExternal();
  }

  /**
   * Opens the platform AI request with the text the teacher already has in it, or else the prompt
   * saved with the base rubric, or else (`null`) the one the server suggests.
   */
  openRequest(): void {
    const courseId = this.courseId();
    if (!courseId) return;
    if (this.savedPromptPending()) {
      // The saved prompt is still being read: opening now would ignore it, so it opens on arrival.
      this.openWhenSaved = true;
      return;
    }
    this.now.set(Date.now());
    const typed = this.request.prompt().trim() ? this.request.prompt() : null;
    const saved = this.store.savedPrompt() ?? null;
    this.request.open(
      {
        courseId,
        rubricName: this.store.rubricName(),
        criteria: this.store.criteria(),
        caseCount: this.store.caseCount(),
        templateId: this.store.templateId(),
      },
      typed ?? saved,
      !typed && !!saved,
    );
  }

  readonly changesMessage = computed(() => {
    this.i18n.lang();
    const base = this.store.base();
    if (!base) return '';
    const list = this.store.changes().map(change =>
      this.i18n.t(`calibrationFlow.changes.${change.kind}`, {
        name: change.name,
        from: 'from' in change ? change.from : '',
        to: 'to' in change ? change.to : '',
      }),
    );
    return [
      this.i18n.t('calibrationFlow.changes.body', {
        version: base.version,
        next: base.version + 1,
      }),
      ...list,
    ].join(' · ');
  });

  acceptChanges(): void {
    this.store.changesAccepted.set(true);
    this.changesOpen.set(false);
    this.next();
  }

  // ---- Platform AI -----------------------------------------------------------------------

  readonly missingNamed = computed(() => {
    const keys = criterionKeys(this.store.criteria().map(item => item.name));
    return this.request.missing().map(item => ({
      name: this.store.criteria()[keys.indexOf(item.key)]?.name ?? item.key,
      reason: item.reason,
    }));
  });

  fixCriteria(): void {
    const keys = criterionKeys(this.store.criteria().map(item => item.name));
    const first = this.request.missing()[0];
    this.request.close();
    this.store.step.set('criteria');
    if (first) this.store.selectCriterion(Math.max(0, keys.indexOf(first.key)));
  }

  reviewProposal(): void {
    const bundle = this.request.proposal();
    if (!bundle) return;
    this.store.setDraft(bundle, this.request.prompt().trim(), 'AI_ASSISTED');
    // The prompt before "Regenerar" belonged to the draft that was just replaced.
    this.promptBefore.set(null);
    this.request.finish();
    this.store.step.set('levels');
  }

  // ---- Prompt saved with the next version ------------------------------------------------

  private readonly weightsChanged = computed(() =>
    this.store.changes().some(change => change.kind === 'weight'),
  );

  /**
   * A next version whose weights changed keeps the prompt of its base (the server inherits it when
   * none is sent), and that prompt may name the old weights. The teacher is offered to save one
   * made for the new weights; without an answer nothing is sent and nothing blocks. A prompt that
   * was sent to an AI is never offered: what is saved is what was sent. The platform cannot read
   * the saved prompt yet, so the offer is made whenever its weights changed.
   */
  readonly promptStale = computed(() => {
    if (!this.store.base() || !this.weightsChanged()) return false;
    const criteria = this.store.criteria();
    const own = this.store.userPrompt();
    if (own) return this.promptBefore() !== null && hasStaleWeights(own, criteria);
    const saved = this.store.savedPrompt();
    return saved === undefined || (saved !== null && hasStaleWeights(saved, criteria));
  });
  readonly promptRegenerating = signal(false);
  readonly promptRegenerateFailed = signal(false);
  /** What was going to be saved before "Regenerar", to go back to it; null when not regenerated. */
  readonly promptBefore = signal<string | null>(null);

  /** Saves with the rubric the prompt the server suggests for the current weights. */
  regeneratePrompt(): void {
    const courseId = this.courseId();
    if (!courseId || this.promptRegenerating() || this.confirmationLocked()) return;
    this.promptRegenerating.set(true);
    this.promptRegenerateFailed.set(false);
    // error-toast-exempt: the warning callout says the prompt could not be regenerated.
    this.api
      .previewPrompt(courseId, toDimensionInputs(this.store.criteria()), this.store.caseCount())
      .pipe(
        finalize(() => this.promptRegenerating.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: preview => {
          if (this.promptBefore() === null) this.promptBefore.set(this.store.userPrompt());
          this.store.userPrompt.set(preview.user_prompt);
          this.store.confirmKey.set(crypto.randomUUID());
        },
        error: () => this.promptRegenerateFailed.set(true),
      });
  }

  /** Goes back to the prompt there was before "Regenerar" (none: the server keeps the base's). */
  keepPreviousPrompt(): void {
    const before = this.promptBefore();
    if (before === null || this.confirmationLocked()) return;
    this.store.userPrompt.set(before);
    this.promptBefore.set(null);
    this.store.confirmKey.set(crypto.randomUUID());
  }

  // ---- Adjusting scores ------------------------------------------------------------------

  /** "Ajustar puntajes" needs the rubric it starts from: without it there is nothing to adjust. */
  readonly scoresUnavailable = computed(
    () => this.scoresMode() && this.ready() && !this.store.base(),
  );
  /** The cases of the base could not be read: their scores cannot be adjusted. */
  readonly scoresCasesMissing = computed(() => this.scoresMode() && this.baseCasesMissing());

  // ---- Another AI ------------------------------------------------------------------------

  /** The suggested text last copied to the other AI. */
  private externalPrompt = '';

  openExternal(): void {
    this.store.step.set('request');
    // The text to copy names the weights: unlike the draft, it is made again when one changes.
    const signature = JSON.stringify([
      toDimensionInputs(this.store.criteria()),
      this.store.caseCount(),
    ]);
    if (this.externalFor === signature && this.copyText()) return;
    this.externalFor = signature;
    this.loadExternal();
  }

  loadExternal(): void {
    const courseId = this.courseId();
    if (!courseId) return;
    const dimensions = toDimensionInputs(this.store.criteria());
    const caseCount = this.store.caseCount();
    this.copyText.set(null);
    this.copyError.set('');
    this.pasteCheck.set(null);
    this.api.previewPrompt(courseId, dimensions, caseCount).subscribe({
      next: preview => {
        // The text the teacher copies to the other AI; it is not the prompt of the rubric unless
        // that AI's answer is pasted (a draft made by hand keeps no prompt it never received).
        this.externalPrompt = preview.user_prompt;
        this.api
          .externalTemplate(courseId, { dimensions, userPrompt: preview.user_prompt, caseCount })
          .subscribe({
            next: template =>
              this.copyText.set(
                `${template.instructions_text.trim()}\n\n${this.i18n.t(
                  'calibrationFlow.external.templateHeading',
                )}\n${JSON.stringify(template.json_template, null, 2)}`,
              ),
            error: (failure: unknown) => this.copyError.set(this.failureText(failure)),
          });
      },
      error: (failure: unknown) => this.copyError.set(this.failureText(failure)),
    });
  }

  setPasted(text: string): void {
    this.pasted.set(text.slice(0, AUTHORING_LIMITS.pastedMax));
    this.pasteCheck.set(null);
  }

  validatePasted(): void {
    const courseId = this.courseId();
    if (!courseId || !this.pasted().trim()) return;
    this.checking.set(true);
    const criteria = structuredClone(this.store.criteria());
    const text = this.pasted();
    const isCurrent = (): boolean =>
      text === this.pasted() && JSON.stringify(criteria) === JSON.stringify(this.store.criteria());
    this.api
      .validateExternal(courseId, toDimensionInputs(criteria), text)
      .pipe(finalize(() => this.checking.set(false)))
      .subscribe({
        next: result => {
          if (!isCurrent()) return;
          if (result.valid && result.bundle) {
            this.store.setDraft(result.bundle, this.externalPrompt, 'EXTERNAL_AI');
            this.promptBefore.set(null);
            this.pasteCheck.set({ valid: true });
            return;
          }
          this.pasteCheck.set({
            valid: false,
            problems: result.errors.flatMap(error =>
              describeBundleErrors(error, criteria).map(problem => this.problemText(problem)),
            ),
          });
        },
        error: (failure: unknown) => {
          if (isCurrent())
            this.pasteCheck.set({ valid: false, problems: [this.failureText(failure)] });
        },
      });
  }

  // ---- Levels and cases ------------------------------------------------------------------

  moveCriterion(delta: number): void {
    const count = this.store.criteria().length;
    this.store.levelIndex.update(index => (index + delta + count) % count);
  }

  changeLevel(edit: LevelEdit): void {
    this.store.updateLevel(this.store.levelIndex(), edit.level, edit.patch);
  }

  readonly problemTexts = computed(() =>
    this.store.problems().map(problem => ({ problem, text: this.problemText(problem) })),
  );

  readonly levelProblemCount = computed(
    () => this.store.problems().filter(problem => problem.step === 'levels').length,
  );

  /**
   * The test cases wait for the levels to be fixed. Not in the scores mode: its levels are
   * read-only there, so the teacher could never fix them.
   */
  readonly levelsBlockCases = computed(() => !this.scoresMode() && this.levelProblemCount() > 0);

  goToProblem(problem: DraftProblem): void {
    if (problem.step === 'criteria') {
      this.store.step.set('criteria');
      this.store.selectCriterion(problem.index);
    } else if (problem.step === 'levels') {
      this.store.levelIndex.set(problem.index);
      this.store.step.set('levels');
    } else {
      this.store.caseIndex.set(problem.index);
      this.store.step.set('cases');
    }
  }

  /** @returns "Corrección técnica · nivel medio: falta el ejemplo" */
  problemText(problem: DraftProblem): string {
    this.i18n.lang();
    return `${this.text(problem.where)}: ${this.text(problem.what)}`;
  }

  private text(value: I18nText): string {
    const params = { ...(value.params ?? {}) };
    if (typeof params['level'] === 'string') {
      params['level'] = this.i18n.t(`calibrationFlow.levels.levelLower.${params['level']}`);
    }
    return this.i18n.t(value.key, params);
  }

  // ---- Confirmation ----------------------------------------------------------------------

  /** Saves the rubric and its cases and starts the calibration, in one request. */
  start(): void {
    const courseId = this.courseId();
    const draft = this.store.draft();
    if (!courseId || !draft || !this.store.draftReady() || this.store.problems().length) return;
    if (this.modelBlocked() || this.scoresCasesMissing()) return;
    if (this.confirming() || this.store.unchangedFromBase()) return;
    this.confirming.set(true);
    this.confirmError.set('');
    const base = this.store.base();
    const prompt = this.store.userPrompt().trim();
    const body: RubricBundleConfirmationInput = this.pendingConfirmation ?? {
      // Adjusting scores is always by hand: no AI wrote the draft, and with a base an AI_ASSISTED
      // origin without a prompt is a 422. A regenerated prompt travels with it as `user_prompt`.
      origin: this.scoresMode() ? 'MANUAL' : this.store.origin(),
      // A next version (P2) keeps the family's name; a new rubric names itself.
      ...(base
        ? { base_rubric_version_id: base.id }
        : { rubric_name: this.store.rubricName().trim() }),
      // By hand there may be no prompt: the server takes MANUAL without one.
      ...(prompt ? { user_prompt: prompt } : {}),
      bundle: bundleFromDraft(this.store.criteria(), draft),
    };
    this.pendingConfirmation = body;
    // After a lost answer the run may exist: repeat the same key with the same model (none if the
    // first try had none), so the server replays it instead of refusing or starting a second one.
    // A definite failure already rotated the key, so a new model needs nothing else here.
    const model =
      this.confirmUncertain() && this.lastModelSent !== null
        ? this.lastModelSent
        : this.modelReady()
          ? this.modelId()
          : '';
    this.lastModelSent = model;
    this.confirmRequest(
      courseId,
      { ...body, ...(model ? { deployment_id: model } : {}) },
      this.store.confirmKey(),
    )
      .pipe(finalize(() => this.confirming.set(false)))
      .subscribe({
        next: confirmation => {
          this.pendingConfirmation = null;
          this.confirmUncertain.set(false);
          this.finished = true;
          clearPendingJob(courseId, this.storage);
          this.toast.success(this.i18n.t('calibrationFlow.confirm.started'));
          void this.router.navigate([...this.hubLink(), 'launch'], {
            queryParams: { run: confirmation.calibration_run_id },
          });
        },
        error: (failure: unknown) => this.confirmFailed(failure),
      });
  }

  /**
   * Confirms once, or again with a fresh key when the server saw the same key for another body.
   * The retry stays inside the request, so `confirming` keeps covering it.
   */
  private confirmRequest(
    courseId: string,
    body: RubricBundleConfirmationInput,
    key: string,
    retried = false,
  ): Observable<RubricBundleConfirmation> {
    return this.api.confirm(courseId, body, key).pipe(
      catchError((failure: unknown) => {
        if (authoringErrorCode(failure) !== 'LLM_IDEMPOTENCY_KEY_REUSED' || retried) {
          return throwError(() => failure);
        }
        const next = crypto.randomUUID();
        this.store.confirmKey.set(next);
        return this.confirmRequest(courseId, body, next, true);
      }),
    );
  }

  private confirmFailed(failure: unknown): void {
    const status = failureAnswer(failure)?.status;
    // A policy code is a definitive answer even as a 503: it is not an uncertain result.
    const policyCode = authoringErrorCode(failure);
    const isPolicy = policyCode !== null && policyCode in AUTHORING_POLICY_MESSAGE_KEYS;
    if (!isPolicy && (status === undefined || status === 0 || status === 408 || status >= 500)) {
      this.confirmUncertain.set(true);
      this.confirmError.set(this.i18n.t('calibrationFlow.confirm.uncertain'));
      return;
    }
    this.pendingConfirmation = null;
    this.confirmUncertain.set(false);
    this.store.confirmKey.set(crypto.randomUUID());
    const code = authoringErrorCode(failure);
    const modelKey = modelFailureKey(failure);
    if (modelKey) {
      this.models.reload();
      this.confirmError.set(
        this.i18n.t(modelKey) + ' ' + this.i18n.t('calibrationFlow.confirm.nothingSaved'),
      );
      return;
    }
    const errors = bundleErrorsOf(failure);
    if (errors.length) {
      const criteria = this.store.criteria();
      this.store.serverProblems.set(errors.flatMap(error => describeBundleErrors(error, criteria)));
      this.confirmError.set(this.i18n.t('calibrationFlow.confirm.invalid'));
      return;
    }
    this.confirmError.set(
      this.i18n.t(
        code && CONFIRM_ERRORS[code] ? CONFIRM_ERRORS[code] : 'calibrationFlow.confirm.failed',
      ) +
        ' ' +
        this.i18n.t('calibrationFlow.confirm.nothingSaved'),
    );
  }

  private failureText(failure: unknown): string {
    const status = failureAnswer(failure)?.status;
    return this.i18n.t(
      status === 403
        ? 'calibrationFlow.common.forbidden'
        : status === 404
          ? 'calibrationFlow.common.notEnabled'
          : 'calibrationFlow.common.failed',
    );
  }

  // ---- Leaving ---------------------------------------------------------------------------

  private dirty(): boolean {
    return this.store.draftEdited() || this.snapshot() !== this.initialSignature;
  }

  /** Leaving in the middle asks first, unless all that is on screen can be resumed from the hub. */
  private losesWork(): boolean {
    if (this.finished || !this.dirty()) return false;
    return this.store.draftEdited() || !!this.pasted() || !this.request.canResumeLater();
  }

  canLeave(): boolean | Promise<boolean> {
    if (!this.losesWork()) return true;
    this.leaveOpen.set(true);
    return new Promise<boolean>(resolve => (this.resolveLeave = resolve));
  }

  finishLeave(allow: boolean): void {
    this.leaveOpen.set(false);
    const resolve = this.resolveLeave;
    this.resolveLeave = null;
    resolve?.(allow);
  }

  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (this.losesWork()) event.preventDefault();
  }

  readonly leaveMessage = computed<{ key: string; params: Record<string, string | number> }>(() => {
    const base = this.store.base();
    return base
      ? { key: 'calibrationFlow.leave.messageNext', params: { name: base.name } }
      : { key: 'calibrationFlow.leave.message', params: { name: '' } };
  });
}

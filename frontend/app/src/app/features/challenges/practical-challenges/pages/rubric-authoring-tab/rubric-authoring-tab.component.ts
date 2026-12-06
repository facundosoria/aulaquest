import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { EMPTY, Subject, catchError, debounceTime, map, of, switchMap, tap } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericPageLoading,
  GenericSegmented,
  type GenericSegmentedOption,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';

import { GradingEvaluator, LlmGradingEvaluator } from '../../data-access/llm-grading-rubric.models';
import { RubricSaveOptions } from '../../data-access/rubric-save-options';
import {
  LlmGradingRubricService,
  isPromptApprovalRequired,
} from '../../data-access/llm-grading-rubric.service';
import { languageFailureKey, WriteHttpError } from '../../data-access/write-http-error';
import { LanguageCatalogService } from '../../data-access/language-catalog.service';
import { LanguageDescriptor } from '../../data-access/language-registry';
import { RUBRIC_DIMENSIONS } from '../../data-access/rubric-authoring.models';
import {
  RubricAuthoringService,
  RubricWriteError,
} from '../../data-access/rubric-authoring.service';
import { RubricLibraryService } from '../../data-access/rubric-library.service';
import {
  IDLE_VALIDATION,
  RubricDocument,
  RubricValidationState,
} from '../../data-access/rubric-document.models';
import { GRADING_PLAN_ENABLED } from '../../data-access/grading-plan.flag';
import { mandatoryConditionKind, ReferenceRunState } from '../../data-access/mandatory-conditions';
import { GradingPlanTabComponent } from '../grading-plan-tab/grading-plan-tab.component';
import { LlmGradingRubricTabComponent } from '../llm-grading-rubric-tab/llm-grading-rubric-tab.component';
import { LlmPromptApprovalModalComponent } from '../llm-prompt-approval-modal/llm-prompt-approval-modal.component';
import { LanguageCatalogNoticeComponent } from '../../ui/language-catalog-notice/language-catalog-notice.component';
import { MandatoryConditionsPanelComponent } from '../../ui/mandatory-conditions-panel/mandatory-conditions-panel.component';
import { RubricEditorComponent } from '../../ui/rubric-editor/rubric-editor.component';
import { RubricLibraryPanelComponent } from '../rubric-library-panel/rubric-library-panel.component';

/** Quiet time after the last edit before the rubric is checked against the backend. */
const VALIDATION_DELAY_MS = 400;

/** The evaluator control: the labels say what each one grades with, not just its enum name. */
const EVALUATOR_OPTIONS: readonly GenericSegmentedOption[] = [
  { value: 'INTERNAL', label: 'llmGradingRubric.evaluator.internal' },
  { value: 'LLM', label: 'llmGradingRubric.evaluator.llm' },
];

/** What the screen explains next to the evaluator control when it could not read or change it. */
interface EvaluatorFailure {
  readonly title: string;
  readonly message: string;
  /** Backend detail, shown verbatim when the API answered with a problem document. */
  readonly reason?: string;
  /** Whether the screen offers to read the evaluator again. */
  readonly retry: boolean;
}

/**
 * Container of the rubric tab of the authoring screen.
 *
 * When the course has AI enabled, it places the evaluator selection in the shared plan sidebar. `INTERNAL`
 * keeps the institutional editor exactly as it was; `LLM` swaps it for the challenge-owned LLM
 * rubric. A challenge without a stored LLM rubric is never activated with the template: the
 * teacher first reviews and saves it in the LLM editor, and only that save completes the
 * activation. A course without AI never sees the selector and never sends an LLM-related request.
 */
@Component({
  selector: 'app-rubric-authoring-tab',
  imports: [
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericPageLoading,
    GenericSegmented,
    GenericSpinner,
    GradingPlanTabComponent,
    LanguageCatalogNoticeComponent,
    HelpHintComponent,
    LlmGradingRubricTabComponent,
    LlmPromptApprovalModalComponent,
    MandatoryConditionsPanelComponent,
    RubricEditorComponent,
    RubricLibraryPanelComponent,
    TPipe,
  ],
  template: `
    <div class="rubric-tab" [attr.aria-busy]="isLoading() || evaluatorLoading() || aiPending()">
      <!-- Outside both editors on purpose: swapping them must not re-create the switch. -->
      @if (!planMode && aiEnabled()) {
        <section class="evaluator" [attr.aria-busy]="evaluatorLoading()">
          <div class="evaluator-row">
            <generic-segmented
              [label]="'llmGradingRubric.evaluator.label' | t"
              [options]="evaluatorOptions()"
              [(value)]="selection"
              (valueChange)="chooseEvaluator($event)"
            />
            <app-help-hint
              placement="bottom"
              [title]="'llmGradingRubric.evaluator.label' | t"
              [steps]="['llmGradingRubric.evaluator.hint' | t]"
            />
          </div>
          @if (evaluatorLoading()) {
            <generic-spinner size="sm" [label]="'llmGradingRubric.evaluator.loading' | t" />
          } @else if (evaluatorFailure(); as failure) {
            <generic-callout tone="warning" [title]="failure.title">
              <p>{{ failure.message }}</p>
              @if (failure.reason; as reason) {
                <p class="backend-reason">
                  {{ 'llmGradingRubric.evaluator.backendReason' | t }} {{ reason }}
                </p>
              }
              @if (failure.retry) {
                <generic-button action variant="secondary" size="sm" (click)="reloadEvaluator()">
                  {{ 'llmGradingRubric.errors.retry' | t }}
                </generic-button>
              }
            </generic-callout>
          } @else if (approvalPending()) {
            <generic-callout tone="warning" [title]="'llmPromptApproval.pending.title' | t">
              <p>
                {{
                  (approvalIntent() === 'activate'
                    ? 'llmPromptApproval.pending.activateBody'
                    : 'llmPromptApproval.pending.keepBody'
                  ) | t
                }}
              </p>
              <generic-button action variant="primary" size="sm" (click)="reviewPrompt()">
                {{ 'llmPromptApproval.pending.review' | t }}
              </generic-button>
            </generic-callout>
          } @else if (preparingLlm()) {
            <generic-callout tone="info" [title]="'llmGradingRubric.evaluator.preparingTitle' | t">
              <p>{{ 'llmGradingRubric.evaluator.preparingBody' | t }}</p>
            </generic-callout>
          }
        </section>
      }

      @if (mandatoryKind(); as kind) {
        <!-- Same panel in every mode: no evaluator, weight or preset can switch the condition off. -->
        <app-mandatory-conditions-panel
          [kind]="kind"
          [referenceRun]="referenceRun()"
          [minComplexityImprovementPct]="minComplexityImprovementPct()"
          [maxStyleRegressionPct]="maxStyleRegressionPct()"
          (editPolicy)="editPolicy.emit()"
        />
      }

      <!-- rubricPending() mirrors the branches below: a new branch here goes there too. -->
      <generic-page-loading
        [title]="'rubricAuthoring.loading' | t"
        [level]="2"
        [loading]="rubricPending()"
      />
      @if (planMode) {
        <!-- The hybrid plan holds both kinds of evaluation: there is no evaluator to choose. -->
        <app-grading-plan-tab
          [challengeId]="challengeId()"
          [aiEnabled]="aiEnabled()"
          [language]="language()"
          [challengeType]="challengeType()"
          [courseId]="courseId()"
          [courseEditable]="courseEditable()"
        />
      } @else if (aiPending() || evaluatorLoading()) {
        <!-- Neither editor until the evaluator is known: edits in the wrong one would be lost. While
             the evaluator is read, the spinner of the switch above says so; this one only covers
             the moment before the challenge tells whether it grades with AI, when there is no switch. -->
        @if (aiPending()) {
          <generic-spinner size="sm" [label]="'llmGradingRubric.evaluator.loading' | t" />
        }
      } @else if (evaluatorUnknown()) {
        <!-- The evaluator could not be read: the callout above offers to try again. -->
      } @else if (showLlm()) {
        <app-llm-grading-rubric-tab [challengeId]="challengeId()" (saved)="llmRubricSaved()" />
      } @else if (isReady()) {
        @if (conflictNotice()) {
          <generic-callout tone="warning" [title]="'rubricAuthoring.conflictNotice.title' | t">
            <p>{{ 'rubricAuthoring.conflictNotice.body' | t }}</p>
            <div action class="conflict-actions">
              <generic-button variant="secondary" size="sm" (click)="loadCurrentRubric()">
                {{ 'rubricAuthoring.gradingPlan.conflictLoad' | t }}
              </generic-button>
              <generic-button variant="quiet" size="sm" (click)="conflictNotice.set(false)">
                {{ 'rubricAuthoring.gradingPlan.conflictKeep' | t }}
              </generic-button>
            </div>
          </generic-callout>
        }
        <app-rubric-editor
          [document]="service.document.value()!"
          [catalog]="service.catalog.value()!"
          [presets]="service.presets.value()?.presets ?? []"
          [languageDescriptor]="editorDescriptor()"
          [validation]="validation()"
          [saving]="saving()"
        />
        <!-- After the editor on purpose: its computeds need the editor inputs, set earlier in the pass. -->
        <app-rubric-library-panel
          [challengeId]="challengeId()"
          [language]="service.document.value()!.language"
          [candidate]="libraryCandidate()"
          [dirty]="libraryDirty()"
          [rubricInvalid]="libraryRubricInvalid()"
          (applied)="libraryProfileApplied()"
        />
      } @else if (languageReadOnly()) {
        <!-- The language has no metadata anywhere: the saved rubric is shown as stored, never rewritten. -->
        <generic-callout
          tone="warning"
          [title]="'languageCatalog.metadataMissingTitle' | t: { name: languageName() }"
        >
          <p>{{ 'languageCatalog.metadataMissingBody' | t }}</p>
        </generic-callout>
        <section class="saved-rubric" [attr.aria-label]="'languageCatalog.savedWeights' | t">
          <h3>{{ 'languageCatalog.savedWeights' | t }}</h3>
          <ul>
            @for (weight of savedWeights(); track weight.dimension) {
              <li>
                {{ 'rubricAuthoring.dimensions.' + weight.dimension | t }}: {{ weight.value }}
              </li>
            }
          </ul>
          @if (savedStyleChecks().length > 0) {
            <h3>{{ 'languageCatalog.savedStyleChecks' | t }}</h3>
            <ul>
              @for (check of savedStyleChecks(); track check) {
                <li>{{ check }}</li>
              }
            </ul>
          }
        </section>
      } @else if (languageCatalog.failed()) {
        <!-- Neither the rubric nor the catalog describe the language: no editor and no assumed Java. -->
        <app-language-catalog-notice state="error" (retry)="languageCatalog.reload()" />
      } @else if (hasError()) {
        <generic-callout tone="danger" [title]="'rubricAuthoring.loadError' | t">
          <p>{{ 'rubricAuthoring.loadErrorDescription' | t }}</p>
          <generic-button variant="secondary" size="sm" (click)="service.reload()">
            {{ 'rubricAuthoring.retry' | t }}
          </generic-button>
        </generic-callout>
      }

      @if (!planMode && aiEnabled()) {
        <app-llm-prompt-approval-modal
          [challengeId]="challengeId()"
          [(open)]="approvalOpen"
          (approved)="promptApproved()"
          (dismissed)="promptDismissed()"
        />
        <generic-confirm-modal
          [open]="costOpen()"
          [title]="'llmGradingRubric.evaluator.costTitle' | t"
          [message]="'llmGradingRubric.evaluator.costBody' | t"
          [confirmLabel]="'llmGradingRubric.evaluator.activate' | t"
          [cancelLabel]="'llmGradingRubric.evaluator.cancel' | t"
          (confirmed)="confirmLlm()"
          (cancelled)="cancelLlm()"
        >
          <ul class="cost-list">
            <li>{{ 'llmGradingRubric.evaluator.costPointOne' | t }}</li>
            <li>{{ 'llmGradingRubric.evaluator.costPointTwo' | t }}</li>
            <li>{{ 'llmGradingRubric.evaluator.costPointThree' | t }}</li>
          </ul>
        </generic-confirm-modal>
      }
    </div>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .rubric-tab {
      display: grid;
      gap: 1.25rem;
    }

    .evaluator {
      display: grid;
      gap: 0.5rem;
    }

    .conflict-actions {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem;
    }

    .evaluator-row {
      display: flex;
      align-items: center;
      gap: 0.5rem;
    }

    .cost-list {
      margin: 0;
      padding-left: 1.1rem;
    }

    .saved-rubric h3 {
      margin: 0 0 0.25rem;
    }

    .saved-rubric ul {
      margin: 0 0 0.75rem;
      padding-left: 1.25rem;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricAuthoringTabComponent {
  readonly challengeId = input.required<string>();
  /**
   * Whether the course has AI enabled; it gates every LLM read and the evaluator control. While it
   * is `undefined` the answer is still pending and no editor is shown.
   */
  readonly aiEnabled = input<boolean | undefined>(false);
  /** Course of the challenge, so the plan can show and set the key that grades its AI criteria. */
  readonly courseId = input<string | null>(null);
  /** Whether the teacher may edit that course. */
  readonly courseEditable = input(false);
  /**
   * Intention carried from the creation flow (`aiEvaluator=LLM`). When `LLM` and the course allows
   * AI, preselects LLM in the evaluator UI and prepares it; as soon as the teacher saves the LLM
   * rubric, the evaluator is written as `LLM`. If the teacher switches back to `INTERNAL`, that is
   * respected (applied only once per load).
   */
  readonly evaluatorIntention = input<string | undefined>(undefined);
  /** The course has not answered whether it has AI: nothing can be edited yet. */
  readonly aiPending = computed(() => !this.planMode && this.aiEnabled() === undefined);
  /** Language of the challenge, for the hybrid grading plan. */
  readonly language = input('JAVA');
  /** Challenge type, so the hybrid plan uses refactoring rubric metadata when it applies. */
  readonly challengeType = input<string | undefined>(undefined);
  /** What the page knows of the reference run of the starter code, spelled out by the mandatory panel. */
  readonly referenceRun = input<ReferenceRunState>('unknown');
  /** Minimum complexity improvement the backend last reported for a refactoring draft, in percent. */
  readonly minComplexityImprovementPct = input<number | null>(null);
  /** Maximum style regression the backend last reported for a refactoring draft, in percent. */
  readonly maxStyleRegressionPct = input<number | null>(null);
  /** Asks the page to open the existing refactoring policy editor. */
  readonly editPolicy = output<void>();
  /** The mandatory condition of the challenge, decided only by its exact type; null for every other type. */
  readonly mandatoryKind = computed(() => mandatoryConditionKind(this.challengeType()));
  /** The tab edits the hybrid grading plan instead of the legacy rubric (see the flag). */
  protected readonly planMode = inject(GRADING_PLAN_ENABLED);

  readonly service = inject(RubricAuthoringService);
  readonly languageCatalog = inject(LanguageCatalogService);
  private readonly library = inject(RubricLibraryService);
  private readonly llm = inject(LlmGradingRubricService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly saving = signal(false);
  readonly costOpen = signal(false);
  readonly evaluatorSaving = signal(false);
  /** Failure the screen explains next to the evaluator control. */
  readonly evaluatorError = signal<EvaluatorFailure | null>(null);

  readonly evaluatorOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const locked = this.evaluatorLoading() || this.evaluatorSaving();
    return EVALUATOR_OPTIONS.map(option => ({
      ...option,
      label: this.i18n.t(option.label),
      disabled: locked,
    }));
  });

  /**
   * Evaluator of the selected challenge. A course without AI never reads it, so the tab behaves
   * exactly as before for those courses; a failed read shows no editor until a retry answers.
   */
  private readonly evaluatorResource = this.llm.evaluator(() =>
    this.aiEnabled() && !this.planMode ? this.challengeId() : undefined,
  );
  readonly evaluator = computed<GradingEvaluator>(() => {
    const value = this.evaluatorResource.hasValue() ? this.evaluatorResource.value() : undefined;
    return value?.challengeId === this.challengeId() ? value.evaluator : 'INTERNAL';
  });
  /**
   * A confirmed activation that waits for the teacher to save the first LLM rubric. Nothing has
   * been written yet: the evaluator is still the one in force until that save.
   */
  readonly preparingLlm = signal(false);
  /** The approval pop-up of the grading prompt is open. */
  readonly approvalOpen = signal(false);
  /** Why the teacher approves: to finish switching to `LLM`, or to unblock the one in force. */
  readonly approvalIntent = signal<'activate' | 'keep'>('keep');
  /** The saved prompt still needs approval, so no new LLM attempt can start until it has it. */
  readonly approvalPending = signal(false);
  /** The option the control stands on: `LLM` while its rubric is being prepared. */
  private readonly shown = computed<GradingEvaluator>(() =>
    this.preparingLlm() ? 'LLM' : this.evaluator(),
  );
  /**
   * What the control shows. The kit writes the clicked option here; the switch only keeps it once
   * the backend confirms, so a rejected activation snaps back to the evaluator that is in force.
   */
  readonly selection = linkedSignal<GradingEvaluator>(() => this.shown());
  readonly evaluatorLoading = computed(
    () =>
      !this.planMode &&
      this.aiEnabled() === true &&
      !this.evaluatorResource.hasValue() &&
      !this.evaluatorResource.error(),
  );
  /**
   * What the evaluator control explains: a rejected switch with its reason, or a read that could not
   * confirm the evaluator (no editor is shown meanwhile, see `evaluatorUnknown`).
   */
  readonly evaluatorFailure = computed<EvaluatorFailure | null>(() => {
    const failure = this.evaluatorError();
    if (failure) return failure;
    if (!this.evaluatorResource.error()) return null;
    return {
      title: this.i18n.t('llmGradingRubric.evaluator.readError'),
      message: this.i18n.t('llmGradingRubric.evaluator.readErrorBody'),
      retry: true,
    };
  });
  /**
   * The evaluator could not be read. Falling back to `INTERNAL` would let the teacher edit and save
   * an institutional rubric a challenge that grades with the LLM does not use, so no editor is
   * shown and nothing can be saved until a retry answers.
   */
  readonly evaluatorUnknown = computed(
    () => !!this.aiEnabled() && !!this.evaluatorResource.error(),
  );
  /** The LLM rubric is shown when the challenge grades with it or while it is being prepared. */
  readonly showLlm = computed(() => !this.planMode && this.aiEnabled() && this.shown() === 'LLM');

  /** Outcome of the last dry run for the rubric on screen. */
  readonly validation = signal<RubricValidationState>(IDLE_VALIDATION);
  /** The rubric changed while it was edited: the teacher chooses what to keep. */
  readonly conflictNotice = signal(false);
  /** The rubric in force has answered (or failed): only then is the descriptor final. */
  private readonly metadataSettled = computed(
    () => this.service.current.hasValue() || !!this.service.current.error(),
  );
  /**
   * What the language of the challenge weighs. The rubric in force wins because it is the
   * backend's own answer for this challenge; the language catalog only completes it. A language
   * neither describes has no descriptor: nothing is invented for it.
   */
  private readonly liveDescriptor = computed<LanguageDescriptor | undefined>(() => {
    if (!this.service.document.hasValue()) return undefined;
    const code = this.service.document.value().language;
    const listed = this.languageCatalog.descriptor(code);
    const rubric = this.service.current.hasValue() ? this.service.current.value() : undefined;
    if (
      rubric?.applicableDimensions &&
      rubric.availableStyleChecks &&
      rubric.defaultStyleChecks &&
      rubric.language.toUpperCase() === code.toUpperCase()
    ) {
      return {
        code,
        name: this.languageCatalog.definition(code).label,
        extensions: listed?.extensions ?? [],
        defaultFile: listed?.defaultFile ?? '',
        applicableDimensions: rubric.applicableDimensions,
        availableStyleChecks: rubric.availableStyleChecks,
        defaultStyleChecks: rubric.defaultStyleChecks,
        availableFrontendKinds: listed?.availableFrontendKinds ?? ['none'],
        refactoring: listed?.refactoring,
      };
    }
    return listed;
  });
  /**
   * The descriptor the editor works with. It outlives a catalog that fails or reloads while the
   * editor is mounted, so unsaved edits are never discarded; it starts over with the challenge.
   */
  readonly editorDescriptor = linkedSignal<
    { readonly challengeId: string; readonly live: LanguageDescriptor | undefined },
    LanguageDescriptor | undefined
  >({
    source: () => ({ challengeId: this.challengeId(), live: this.liveDescriptor() }),
    computation: (source, previous) =>
      source.live ??
      (previous?.source.challengeId === source.challengeId ? previous.value : undefined),
  });
  readonly isReady = computed(
    () =>
      this.service.document.hasValue() &&
      this.service.catalog.hasValue() &&
      this.metadataSettled() &&
      this.editorDescriptor() !== undefined,
  );
  /**
   * The rubric is loaded but no source describes its language (the catalog lists it as
   * unavailable, or omits it). It is shown read-only so the stored weights and style checks stay
   * visible and untouched.
   */
  readonly languageReadOnly = computed(
    () =>
      this.service.document.hasValue() &&
      this.service.catalog.hasValue() &&
      this.metadataSettled() &&
      this.languageCatalog.ready() &&
      this.editorDescriptor() === undefined,
  );
  readonly languageName = computed(() =>
    this.service.document.hasValue()
      ? this.languageCatalog.definition(this.service.document.value().language).label
      : '',
  );
  /** Weights exactly as stored, in the order they are presented. */
  readonly savedWeights = computed(() => {
    const weights: Readonly<Record<string, number>> = this.service.document.hasValue()
      ? this.service.document.value().base.weights
      : {};
    return RUBRIC_DIMENSIONS.filter(dimension => weights[dimension] !== undefined).map(
      dimension => ({ dimension, value: weights[dimension] }),
    );
  });
  readonly savedStyleChecks = computed(() =>
    this.service.document.hasValue() ? (this.service.document.value().base.styleChecks ?? []) : [],
  );
  readonly hasError = computed(
    () => !!this.service.document.error() || !!this.service.catalog.error(),
  );
  /**
   * The rubric is still on its way: none of the branches of the template applies yet. It mirrors
   * that chain, so the page loading can stay mounted outside it.
   */
  readonly rubricPending = computed(
    () =>
      !this.planMode &&
      !this.aiPending() &&
      !this.evaluatorLoading() &&
      !this.evaluatorUnknown() &&
      !this.showLlm() &&
      !this.isReady() &&
      !this.languageReadOnly() &&
      !this.languageCatalog.failed() &&
      !this.hasError(),
  );
  readonly isLoading = computed(
    () =>
      !this.isReady() &&
      !this.hasError() &&
      !this.languageReadOnly() &&
      !(this.languageCatalog.failed() && this.metadataSettled()),
  );

  private readonly editor = viewChild(RubricEditorComponent);
  /** The rubric on screen, which the library panel saves. */
  protected readonly libraryCandidate = computed(() => this.editor()?.builtDocument() ?? null);
  /** The editor has unsaved edits: the panel does not apply a profile over them. */
  protected readonly libraryDirty = computed(() => (this.editor()?.pendingChanges() ?? 0) > 0);
  /** The editor's own validation rejects the draft, so the backend would answer 400 to a save. */
  protected readonly libraryRubricInvalid = computed(
    () => this.validation().status === 'invalid' || (this.editor()?.styleBlocked() ?? false),
  );
  private readonly llmTab = viewChild(LlmGradingRubricTabComponent);
  private readonly planTab = viewChild(GradingPlanTabComponent);

  /** Whether `promptPending` is already an answer; the hybrid plan reads its state when it mounts. */
  readonly promptKnown = computed(() =>
    this.planMode ? (this.planTab()?.promptKnown() ?? false) : true,
  );
  /** A prompt waits for the teacher's approval, whichever evaluator flow holds it. */
  readonly promptPending = computed(() =>
    this.planMode ? (this.planTab()?.promptPending() ?? false) : this.approvalPending(),
  );

  /**
   * Opens the single plan prompt and brings its panel into view. The page calls it when the
   * teacher follows the prompt action from the blocked exit.
   */
  focusPromptReview(): void {
    this.planTab()?.focusPromptReview();
  }

  /** Whether a save is in flight, whichever evaluator editor started it. */
  readonly isSaving = computed(
    () =>
      this.saving() || (this.llmTab()?.saving() ?? false) || (this.planTab()?.isSaving() ?? false),
  );

  /** How many things differ from the saved rubric; the page shows it in its header. */
  readonly pendingChanges = computed(() =>
    this.planMode
      ? (this.planTab()?.pendingChanges() ?? 0)
      : this.showLlm()
        ? (this.llmTab()?.pendingChanges() ?? 0)
        : (this.editor()?.pendingChanges() ?? 0),
  );
  /** Whether there is something to save or discard. */
  readonly isDirty = computed(() => this.pendingChanges() > 0);
  /**
   * The last save failure is shown only inside the tab (marked problems or a rejected plan), so a
   * save started from another tab has to point here.
   */
  readonly saveFailureInline = computed(() =>
    this.planMode
      ? (this.planTab()?.saveFailureInline() ?? false)
      : !this.showLlm() && this.validation().status === 'invalid',
  );
  /** Shares the active editor's validation, including the problems the backend already found. */
  readonly canSaveChanges = computed(
    () =>
      !this.saving() &&
      !this.evaluatorUnknown() &&
      (this.planMode
        ? (this.planTab()?.canSaveChanges() ?? false)
        : this.showLlm()
          ? (this.llmTab()?.canSave() ?? false)
          : (this.editor()?.canSave() ?? false)),
  );

  private readonly checkRequests = new Subject<RubricDocument>();
  private handledChallengeId: string | null = null;

  constructor() {
    // The hybrid plan has its own reads: the legacy rubric is not requested while it is on.
    effect(() => this.service.select(this.planMode ? undefined : this.challengeId()));
    this.destroyRef.onDestroy(() => this.service.select(undefined));

    // The LLM intention from the create page is only a request: once per challenge, and once the
    // evaluator in force is known, it opens the same cost confirmation as choosing LLM by hand.
    effect(() => {
      if (this.planMode) return;
      const challengeId = this.challengeId();
      const ai = this.aiEnabled();
      if (ai === undefined || this.handledChallengeId === challengeId) return;
      if (ai === true && !this.evaluatorResource.hasValue() && !this.evaluatorResource.error()) {
        return;
      }
      this.handledChallengeId = challengeId;
      // An unreadable evaluator shows its own retry callout; do not ask to change what is unknown.
      if (this.evaluatorResource.error()) return;
      if (ai === true && this.evaluatorIntention() === 'LLM' && this.evaluator() !== 'LLM') {
        untracked(() => this.costOpen.set(true));
      }
    });

    // If the evaluator is already LLM in the backend, clear any pending preparation.
    effect(() => {
      if (this.evaluator() === 'LLM' && this.preparingLlm()) {
        this.preparingLlm.set(false);
      }
    });

    // Every edit is checked once the professor pauses, so the problems appear before saving.
    effect(() => {
      const document = this.editor()?.builtDocument();
      if (document) this.checkRequests.next(document);
    });
    this.checkRequests
      .pipe(
        debounceTime(VALIDATION_DELAY_MS),
        tap(document => this.validation.set({ ...IDLE_VALIDATION, status: 'checking', document })),
        switchMap(document =>
          this.service.validate(document).pipe(
            map((result): RubricValidationState => ({
              status: 'valid',
              document,
              result,
              issues: [],
            })),
            catchError((error: unknown) => of(this.failedCheck(document, error))),
          ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(state => untracked(() => this.validation.set(state)));
  }

  /** Saves from outside the editor (the page header) down the same path. */
  saveChanges(options?: RubricSaveOptions): void {
    if (!this.canSaveChanges()) {
      options?.onSettled?.(false);
      return;
    }
    if (this.planMode) {
      this.planTab()?.saveChanges(options);
      return;
    }
    if (this.showLlm()) {
      this.llmTab()?.save(undefined, options);
      return;
    }
    this.savePublished(options);
  }

  /** Goes back to the last saved rubric. */
  discardChanges(): void {
    if (this.saving()) return;
    if (this.planMode) {
      this.planTab()?.discardChanges();
      return;
    }
    if (this.showLlm()) {
      this.llmTab()?.reset();
      return;
    }
    this.editor()?.reset();
  }

  /** A library profile became the rubric of the challenge: the editor starts over from it. */
  libraryProfileApplied(): void {
    // Edits made while the request ran must not be overwritten by the stored document.
    if (this.libraryDirty()) return;
    this.service
      .refreshDocument()
      .pipe(
        catchError(() => {
          this.service.document.reload();
          return EMPTY;
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
  }

  reloadEvaluator(): void {
    this.evaluatorError.set(null);
    this.evaluatorResource.reload();
  }

  /** Selecting `LLM` asks for confirmation first: it turns on the paid evaluator. */
  chooseEvaluator(value: string): void {
    const current = this.shown();
    // The control follows the backend: a click that cannot change anything leaves the saved value.
    if (this.evaluatorSaving() || value === current) {
      this.selection.set(current);
      return;
    }
    // Switching swaps the editor on screen: its unsaved changes would be lost without a word.
    if (this.isDirty()) {
      this.selection.set(current);
      this.evaluatorError.set({
        title: this.i18n.t('llmGradingRubric.evaluator.unsavedTitle'),
        message: this.i18n.t('llmGradingRubric.evaluator.unsavedBody'),
        retry: false,
      });
      return;
    }
    if (value === 'LLM') {
      this.selection.set(current);
      this.costOpen.set(true);
      return;
    }
    // Leaving a preparation wrote nothing: the internal engine is still the evaluator in force.
    if (this.preparingLlm()) {
      this.preparingLlm.set(false);
      this.approvalPending.set(false);
      this.evaluatorError.set(null);
      return;
    }
    this.applyEvaluator('INTERNAL');
  }

  /** Leaves the confirmation without touching anything: the control goes back to the real value. */
  cancelLlm(): void {
    this.costOpen.set(false);
    this.selection.set(this.shown());
  }

  confirmLlm(): void {
    this.costOpen.set(false);
    this.activateLlm();
  }

  /**
   * The teacher stored the LLM rubric. A saved rubric is a new version whose prompt is not approved,
   * so the pop-up opens right away: a confirmed activation goes on only once it is approved, and a
   * challenge already on `LLM` cannot start new attempts until then.
   */
  llmRubricSaved(): void {
    this.requestApproval(this.preparingLlm() ? 'activate' : 'keep');
  }

  /** Opens the pop-up again after the teacher left it, from the notice that approval is pending. */
  reviewPrompt(): void {
    this.approvalOpen.set(true);
  }

  /** The prompt in force is approved: an activation that waited for it goes on now. */
  promptApproved(): void {
    this.approvalPending.set(false);
    if (this.approvalIntent() === 'activate') this.applyEvaluator('LLM');
  }

  /** The teacher left without approving: nothing changed, and the screen says what is blocked. */
  promptDismissed(): void {
    this.approvalPending.set(true);
  }

  private requestApproval(intent: 'activate' | 'keep'): void {
    this.approvalIntent.set(intent);
    this.approvalPending.set(false);
    this.approvalOpen.set(true);
  }

  /** After a conflict: drops the edits and shows the rubric the backend holds now. */
  loadCurrentRubric(): void {
    this.conflictNotice.set(false);
    this.service.document.reload();
  }

  /** Checks the rubric once more and then publishes it. */
  private savePublished(options?: RubricSaveOptions): void {
    const document = this.editor()?.builtDocument();
    if (!document) return;
    this.saving.set(true);
    this.service
      .validate(document)
      .pipe(
        tap(result => this.validation.set({ status: 'valid', document, result, issues: [] })),
        switchMap(() => this.service.saveDocument(document)),
        // The stored document is read again so the editor starts over from what was published.
        switchMap(() =>
          this.service.refreshDocument().pipe(
            catchError(() => {
              this.service.document.reload();
              return EMPTY;
            }),
          ),
        ),
      )
      .subscribe({
        complete: () => {
          this.saving.set(false);
          this.conflictNotice.set(false);
          // A published document is a new version of the challenge: no library profile is in force.
          this.library.current.reload();
          if (!options?.quietSuccess) this.toast.success(this.i18n.t('rubricAuthoring.saved'));
          options?.onSettled?.(true);
        },
        error: (error: unknown) => {
          this.handleSaveError(document, error);
          options?.onSettled?.(false);
        },
      });
  }

  private failedCheck(document: RubricDocument, error: unknown): RubricValidationState {
    const issues = error instanceof RubricWriteError ? error.issues : [];
    return issues.length > 0
      ? { status: 'invalid', document, result: null, issues }
      : { status: 'failed', document, result: null, issues: [] };
  }

  private handleSaveError(document: RubricDocument, error: unknown): void {
    this.saving.set(false);
    if (error instanceof RubricWriteError && error.status === 409) {
      // The rubric changed meanwhile. Reading it again would reset the draft and lose the edits:
      // the teacher chooses between the current version and going on with the draft.
      this.conflictNotice.set(true);
      return;
    }
    if (error instanceof RubricWriteError && error.issues.length > 0) {
      // The problems are marked on the rubric itself, next to what has to change: no toast
      // repeats the summary callout.
      this.validation.set(this.failedCheck(document, error));
      return;
    }
    // The backend text never reaches the toast (UUID-010). A 400 rejects the rubric itself (an
    // unknown style check, Style weighted with no active criterion): say so in our own words.
    const languageKey =
      error instanceof WriteHttpError ? languageFailureKey(error.code ?? error.type) : undefined;
    const invalid = !languageKey && error instanceof RubricWriteError && error.status === 400;
    this.toast.error(
      this.i18n.t(
        languageKey ?? (invalid ? 'rubricAuthoring.invalid' : 'rubricAuthoring.saveError'),
      ),
      invalid ? this.i18n.t('rubricAuthoring.invalidDetail') : undefined,
    );
  }

  private applyEvaluator(evaluator: GradingEvaluator): void {
    this.evaluatorError.set(null);
    this.evaluatorSaving.set(true);
    this.llm
      .selectEvaluator(this.challengeId(), evaluator)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: selected => this.evaluatorSaved(selected, evaluator),
        error: (failure: unknown) => this.evaluatorRejected(failure),
      });
  }

  /**
   * Turns `LLM` on once confirmed. The backend refuses it before the challenge has rubric content,
   * and the template is never stored on the teacher's behalf: without a stored rubric the LLM
   * editor opens to review and save it, and that save (`llmRubricSaved`) writes the evaluator.
   */
  private activateLlm(): void {
    this.evaluatorError.set(null);
    this.evaluatorSaving.set(true);
    this.llm
      .readRubric(this.challengeId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: stored => {
          if (stored) {
            this.applyEvaluator('LLM');
            return;
          }
          this.evaluatorSaving.set(false);
          this.preparingLlm.set(true);
        },
        error: (failure: unknown) => this.evaluatorRejected(failure),
      });
  }

  private evaluatorSaved(selected: LlmGradingEvaluator, evaluator: GradingEvaluator): void {
    this.evaluatorSaving.set(false);
    this.preparingLlm.set(false);
    this.approvalPending.set(false);
    this.evaluatorResource.set(selected);
    this.selection.set(selected.evaluator);
    this.toast.success(
      this.i18n.t(
        evaluator === 'LLM'
          ? 'llmGradingRubric.evaluator.activated'
          : 'llmGradingRubric.evaluator.deactivated',
      ),
    );
  }

  /**
   * Explains a rejected switch and puts the control back on the evaluator that is still in force.
   * A rubric the teacher saved while preparing stays stored, as they asked; choosing `LLM` again
   * finds it and only writes the evaluator.
   */
  private evaluatorRejected(failure: unknown): void {
    this.evaluatorSaving.set(false);
    if (isPromptApprovalRequired(failure)) {
      // The rubric is stored but its prompt is not approved: the teacher reviews it, then it goes on.
      this.evaluatorError.set(null);
      this.preparingLlm.set(true);
      this.requestApproval('activate');
      return;
    }
    this.preparingLlm.set(false);
    this.evaluatorError.set(this.backendFailure(failure));
    this.selection.set(this.evaluator());
  }

  /** @returns the backend answer of a failed request, or a generic retry when it carried none. */
  private backendFailure(failure: unknown): EvaluatorFailure {
    const status = failure instanceof WriteHttpError ? failure.status : undefined;
    const reason =
      failure instanceof WriteHttpError
        ? (failure.detail ?? failure.title ?? failure.code)
        : undefined;
    const title = this.i18n.t('llmGradingRubric.evaluator.changeError');

    if (status === 403) {
      return {
        title,
        message: this.i18n.t('llmGradingRubric.errors.forbidden'),
        reason,
        retry: false,
      };
    }
    if (status === 400) {
      return {
        title,
        message: this.i18n.t('llmGradingRubric.evaluator.needsRubric'),
        reason,
        retry: false,
      };
    }
    return {
      title,
      message: this.i18n.t('llmGradingRubric.evaluator.changeErrorBody'),
      reason,
      retry: false,
    };
  }
}

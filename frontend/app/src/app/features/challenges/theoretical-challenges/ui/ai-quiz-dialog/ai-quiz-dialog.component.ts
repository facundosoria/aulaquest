import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  model,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { Subscription } from 'rxjs';

import { GenericButton, GenericCallout, GenericDrawer, GenericSkeleton } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import { GenerationRequestFormComponent } from '../generation-request-form/generation-request-form.component';

import {
  AI_QUIZ_GENERATION_STAGES,
  AiQuizContext,
  AiQuizDraft,
  AiQuizError,
  AiQuizErrorView,
  AiQuizProgress,
  AiQuizStage,
  aiQuizErrorView,
  withChallengeContext,
} from '../../data-access/ai-quiz.rules';
import { AiQuizService } from '../../data-access/ai-quiz.service';
import { buildAutoQuizForm, normalizeDocumentName } from '../../data-access/auto-quiz-preset';
import {
  DEFAULT_GENERATION_FORM,
  withDrawnPlans,
  GenerationFormErrors,
  GenerationFormValue,
  toGenerationPayload,
  totalQuestionsOf,
  validateGenerationForm,
} from '../../data-access/question-generator.rules';
import { QuestionGeneratorService } from '../../data-access/question-generator.service';

/** Where the dialog is: asking, following the flow, or telling it failed. */
type DialogPhase = 'form' | 'running' | 'failed';

/** One line of the progress list. */
interface StepLine {
  stage: AiQuizStage;
  label: string;
  state: 'done' | 'active' | 'pending';
}

/**
 * "Crear con IA" of the composer: asks for a whole quiz (the same form as the question generator),
 * follows the generation of {@link AiQuizService} and hands the draft back when it is ready. Nothing
 * is approved here: the composer shows the questions for the professor to review.
 *
 * It opens in a side panel the whole height of the screen, as the bank of the quiz does: both add
 * questions to the same quiz, so the professor finds them in the same place.
 */
@Component({
  selector: 'app-ai-quiz-dialog',
  imports: [
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericSkeleton,
    GenerationRequestFormComponent,
    NgTemplateOutlet,
    OverlayFocusDirective,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './ai-quiz-dialog.component.css',
  template: `
    @if (embedded()) {
      <!-- Inside the «Agregar preguntas» panel of the wizard: the same content, without a drawer of its own. -->
      <div class="embedded">
        <ng-container [ngTemplateOutlet]="body" />
        @if (phase() !== 'form') {
          <div class="footer"><ng-container [ngTemplateOutlet]="footerButtons" /></div>
        }
      </div>
    } @else {
      <generic-drawer
        [(open)]="open"
        side="right"
        size="xl"
        [title]="'theoretical.aiQuiz.title' | t"
        [subtitle]="'theoretical.aiQuiz.subtitle' | t"
        [closeLabel]="'theoretical.aiQuiz.close' | t"
        [dismissable]="phase() !== 'running'"
        (closed)="onClosed()"
      >
        <ng-container [ngTemplateOutlet]="body" />
        <!-- One root, so the drawer can project it into its footer. -->
        @if (phase() !== 'form') {
          <div footer class="footer"><ng-container [ngTemplateOutlet]="footerButtons" /></div>
        }
      </generic-drawer>
    }
    <ng-template #body>
      @switch (phase()) {
        @case ('running') {
          <ol class="steps" [attr.aria-label]="'theoretical.aiQuiz.progressLabel' | t">
            @for (step of steps(); track step.stage) {
              <li class="step" [attr.data-state]="step.state">
                <span class="marker" aria-hidden="true">
                  {{ step.state === 'done' ? '✓' : step.state === 'active' ? '…' : '' }}
                </span>
                <span>{{ step.label }}</span>
              </li>
            }
          </ol>
          @if (autoAdjusting()) {
            <p class="hint" role="status">{{ 'theoretical.aiQuiz.autoAdjusting' | t }}</p>
          }
          <p class="hint">{{ 'theoretical.aiQuiz.cancelHint' | t }}</p>
          <p class="visually-hidden" role="status">{{ announcement() }}</p>
        }
        @case ('failed') {
          @if (failure(); as view) {
            <generic-callout tone="danger" [title]="'theoretical.aiQuiz.failedTitle' | t">
              <p>{{ view.message }}</p>
            </generic-callout>
          }
        }
        @default {
          @if (material.isLoading() && !material.hasValue()) {
            <div aria-busy="true">
              <generic-skeleton variant="text" [lines]="4" />
              <p class="visually-hidden" role="status">
                {{ 'theoretical.aiQuiz.loadingMaterial' | t }}
              </p>
            </div>
          } @else if (documents().length === 0) {
            <generic-callout tone="warning" [title]="'theoretical.aiQuiz.noMaterialTitle' | t">
              <p>{{ 'theoretical.aiQuiz.noMaterial' | t }}</p>
            </generic-callout>
          } @else if (
            autoGenerate() && suggestedDocumentsReady() && sectionDocuments().length === 0
          ) {
            <generic-callout
              tone="warning"
              [title]="'theoretical.aiQuiz.noSectionMaterialTitle' | t"
            >
              <p>{{ 'theoretical.aiQuiz.noSectionMaterial' | t }}</p>
            </generic-callout>
          } @else if (autoGenerate()) {
            <div aria-busy="true">
              <generic-skeleton variant="text" [lines]="3" />
              <p class="hint" role="status">{{ 'theoretical.aiQuiz.autoPreparing' | t }}</p>
            </div>
          } @else {
            <app-generation-request-form
              [(value)]="form"
              [material]="documents()"
              [collapsibleSections]="embedded()"
              [errors]="visibleErrors()"
              (submitted)="submit()"
            />
          }
        }
      }
    </ng-template>
    <ng-template #footerButtons>
      @if (phase() === 'running') {
        <generic-button variant="secondary" (click)="cancel()">
          {{ 'theoretical.aiQuiz.cancel' | t }}
        </generic-button>
      } @else {
        @if (failure()?.reviewRequestId; as requestId) {
          <generic-button variant="secondary" (click)="reviewDraft.emit(requestId)">
            {{ 'theoretical.aiQuiz.reviewDraft' | t }}
          </generic-button>
        }
        @if (autoGenerate()) {
          <generic-button variant="secondary" (click)="retryAuto()">
            {{ 'theoretical.aiQuiz.autoRetry' | t }}
          </generic-button>
          <generic-button variant="primary" (click)="closeAuto()">
            {{ 'theoretical.aiQuiz.close' | t }}
          </generic-button>
        } @else {
          <generic-button variant="primary" (click)="backToForm()">
            {{ 'theoretical.aiQuiz.back' | t }}
          </generic-button>
        }
      }
    </ng-template>
  `,
})
export class AiQuizDialogComponent {
  private readonly generator = inject(QuestionGeneratorService);
  private readonly aiQuiz = inject(AiQuizService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  /** The course the questions are for: they land in its bank. */
  readonly cohortId = input.required<string>();

  /** What the challenge being composed says about itself: the request starts from it. */
  readonly context = input<AiQuizContext>({});

  /** Material the request starts with, when the page already knows which contents to use. */
  readonly suggestedDocumentIds = input<readonly string[]>([]);
  /** Titles of the suggested material, to match when the catalog's ids differ from Courses'. */
  readonly suggestedDocumentNames = input<readonly string[]>([]);

  /** Whether the dialog is open. */
  readonly open = model(false);

  /**
   * Shown inside a panel of the host (the «Agregar preguntas» panel of the wizard) instead of in a
   * drawer of its own. The host keeps it open while it is on screen.
   */
  readonly embedded = input(false);

  /** Backoff between automatic retries, in ms. Empty keeps the manual retry only. */
  readonly retryDelaysMs = input<readonly number[]>([]);

  /**
   * Whether the dialog builds the request by itself: a random preset from the suggested contents,
   * no form. The recovery review uses it so the professor only reviews the draft.
   */
  readonly autoGenerate = input(false);

  /** Whether the section contents behind the suggested material are already loaded. */
  readonly suggestedDocumentsReady = input(true);

  /** Every retry failed (or the failure was not retryable): the recovery job must be marked. */
  readonly retryExhausted = output<void>();

  /** The draft is ready: its questions wait for the professor's review in the quiz. */
  readonly generated = output<AiQuizDraft>();

  /** The professor wants to review the draft by hand, from the failure message. */
  readonly reviewDraft = output<string>();

  /** The material is read only while the dialog is open. */
  protected readonly material = this.generator.materialResource(() =>
    this.open() ? this.cohortId() : undefined,
  );

  protected readonly documents = computed(() =>
    this.material.hasValue() ? (this.material.value()?.items ?? []) : [],
  );

  /**
   * Material the automatic preset may use: only the documents that belong to the suggested
   * section. A repository, video or link without a readable document leaves the section empty.
   */
  protected readonly sectionDocuments = computed(() => {
    const ids = new Set(this.suggestedDocumentIds());
    const names = new Set(this.suggestedDocumentNames().map(normalizeDocumentName));
    if (ids.size === 0 && names.size === 0) return [];
    return this.documents().filter(
      document => ids.has(document.id) || names.has(normalizeDocumentName(document.name)),
    );
  });

  private suggestedApplied = false;
  private readonly applySuggestedDocuments = effect(() => {
    // The automatic preset picks its own subset; this effect is for the form the professor fills.
    if (this.autoGenerate()) return;
    if (this.suggestedApplied || !this.open()) return;
    const ids = new Set(this.suggestedDocumentIds());
    const names = new Set(this.suggestedDocumentNames().map(normalizeDocumentName));
    if ((ids.size === 0 && names.size === 0) || !this.material.hasValue()) return;
    const known = this.documents().filter(
      document => ids.has(document.id) || names.has(normalizeDocumentName(document.name)),
    );
    if (known.length === 0) return;
    this.suggestedApplied = true;
    untracked(() =>
      this.form.update(value => ({
        ...value,
        documents: known.map(document => ({
          documentId: document.id,
          pageFrom: null,
          pageTo: null,
        })),
      })),
    );
  });

  private readonly resetSuggestedDocuments = effect(() => {
    if (!this.open()) this.suggestedApplied = false;
  });

  /** The automatic request starts once the material and the suggested contents are ready. */
  private autoStarted = false;
  private readonly autoGenerateWhenReady = effect(() => {
    if (!this.autoGenerate() || this.autoStarted || !this.open()) return;
    if (!this.suggestedDocumentsReady() || !this.material.hasValue()) return;
    if (this.phase() !== 'form' || this.sectionDocuments().length === 0) return;
    this.autoStarted = true;
    untracked(() => this.startAuto());
  });

  private readonly formSource = computed(() => ({
    cohortId: this.cohortId(),
    context: this.context(),
  }));

  /**
   * What the professor filled in, started from the challenge. Another course starts with no
   * documents chosen; a challenge that loads later only fills what is still empty, and its level
   * is set again only when it changes, so the split the professor chose stays.
   */
  protected readonly form = linkedSignal<
    { cohortId: string; context: AiQuizContext },
    GenerationFormValue
  >({
    source: this.formSource,
    computation: ({ cohortId, context }, previous) => {
      const start = previous?.value ?? withDrawnPlans(DEFAULT_GENERATION_FORM);
      const value = previous?.source.cohortId === cohortId ? start : { ...start, documents: [] };
      const sameLevel = previous?.source.context.difficulty === context.difficulty;
      return withChallengeContext(value, sameLevel ? { ...context, difficulty: null } : context);
    },
  });

  private readonly attempted = signal(false);

  protected readonly errors = computed<GenerationFormErrors>(() =>
    validateGenerationForm(this.form(), this.documents(), (key, params) =>
      this.i18n.t(key, params),
    ),
  );

  protected readonly visibleErrors = computed<GenerationFormErrors>(() =>
    this.attempted() ? this.errors() : {},
  );

  protected readonly phase = signal<DialogPhase>('form');
  protected readonly progress = signal<AiQuizProgress | null>(null);
  protected readonly failure = signal<AiQuizErrorView | null>(null);
  /** The automatic request is retrying with fewer questions because the material ran short. */
  protected readonly autoAdjusting = signal(false);
  private autoAdjustAttempts = 0;

  private readonly requestForm = viewChild(GenerationRequestFormComponent);

  /** One key per submission: asking again after a failure returns the same request. */
  private submission: { form: GenerationFormValue; key: string } | null = null;
  private subscription: Subscription | undefined;
  private retryAttempt = 0;
  private retryTimer: ReturnType<typeof setTimeout> | undefined;

  protected readonly steps = computed<StepLine[]>(() => {
    this.i18n.lang();
    const current = this.progress();
    const index = current ? AI_QUIZ_GENERATION_STAGES.indexOf(current.stage) : -1;
    return AI_QUIZ_GENERATION_STAGES.map((stage, position) => ({
      stage,
      label: this.stepLabel(stage, current),
      state: position < index ? 'done' : position === index ? 'active' : 'pending',
    }));
  });

  /** What the live region reads: the current step, so a screen reader follows the flow. */
  protected readonly announcement = computed(() => {
    this.i18n.lang();
    const current = this.progress();
    return current ? this.stepLabel(current.stage, current) : '';
  });

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.subscription?.unsubscribe();
      this.clearRetryTimer();
    });
  }

  /** Validates the form and starts the flow. */
  protected submit(): void {
    if (this.phase() === 'running') {
      return;
    }
    this.attempted.set(true);
    if (Object.keys(this.errors()).length > 0) {
      this.requestForm()?.focusFirstError(this.errors());
      return;
    }
    const form = this.form();
    if (this.submission?.form !== form) {
      this.submission = { form, key: crypto.randomUUID() };
    }
    this.retryAttempt = 0;
    this.start(this.submission.key, form);
  }

  private start(key: string, form: GenerationFormValue): void {
    this.clearRetryTimer();
    this.phase.set('running');
    this.failure.set(null);
    this.progress.set({ stage: 'requesting', done: 0, total: 0 });
    this.subscription?.unsubscribe();
    this.subscription = this.aiQuiz
      .generate(this.cohortId(), toGenerationPayload(form), key, progress =>
        this.progress.set(progress),
      )
      .subscribe({
        next: draft => {
          this.reset();
          this.open.set(false);
          this.generated.emit(draft);
        },
        error: (error: unknown) => {
          if (this.retryInsufficient(error)) return;
          const view = aiQuizErrorView(error, (name, params) => this.i18n.t(name, params));
          if (this.scheduleRetry(view.retryable, key, form)) return;
          this.autoAdjusting.set(false);
          this.phase.set('failed');
          this.failure.set(view);
          // A request that failed or ended with nothing usable would fail the same way: a new key.
          if (!view.retryable) {
            this.submission = null;
          }
          if (this.retryDelaysMs().length > 0) this.retryExhausted.emit();
        },
      });
  }

  /**
   * Builds a random preset and starts it: the material of the section, 5 to 10 questions, automatic
   * types and a drawn difficulty. A forced total comes from the insufficient-material fallback.
   * @param totalQuestions the total to ask for, or undefined for a random one
   */
  private startAuto(totalQuestions?: number): void {
    const preset = buildAutoQuizForm({
      material: this.documents(),
      suggestedIds: this.suggestedDocumentIds(),
      suggestedNames: this.suggestedDocumentNames(),
      sectionScoped: true,
      context: this.context(),
      ...(totalQuestions === undefined ? {} : { totalQuestions }),
    });
    this.form.set(preset);
    this.attempted.set(true);
    if (Object.keys(this.errors()).length > 0) {
      this.autoAdjusting.set(false);
      this.phase.set('failed');
      this.failure.set({
        message: this.i18n.t('theoretical.generator.failure.generic'),
        retryable: true,
      });
      return;
    }
    const form = this.form();
    this.submission = { form, key: crypto.randomUUID() };
    this.retryAttempt = 0;
    this.start(this.submission.key, form);
  }

  /**
   * The generator could not cover the asked questions with the material: ask for fewer with a new
   * request. It only runs for the automatic preset; the form asks the professor to adjust.
   * @param error what failed
   * @returns true when a smaller request was started
   */
  private retryInsufficient(error: unknown): boolean {
    if (!this.autoGenerate() || !(error instanceof AiQuizError)) return false;
    if (error.failureCode !== 'INSUFFICIENT_MATERIAL') return false;
    if (this.autoAdjustAttempts >= 3) return false;
    const total = totalQuestionsOf(this.form());
    const next = Math.max(1, total - 2);
    if (next >= total) return false;
    this.autoAdjustAttempts += 1;
    this.autoAdjusting.set(true);
    untracked(() => this.startAuto(next));
    return true;
  }

  /** From the failure message: another random preset, with the full range again. */
  protected retryAuto(): void {
    this.autoAdjustAttempts = 0;
    this.autoAdjusting.set(false);
    this.phase.set('form');
    this.failure.set(null);
    this.progress.set(null);
    this.startAuto();
  }

  /** Closes the panel from the failure message; the parent removes it from the page. */
  protected closeAuto(): void {
    this.open.set(false);
  }

  /**
   * Agenda el siguiente intento con la misma clave (la petición ya hecha se reutiliza).
   * @param retryable si el error admite reintento
   * @param key clave de idempotencia de la petición
   * @param form formulario de la petición
   * @returns true si quedó un reintento agendado
   */
  private scheduleRetry(retryable: boolean, key: string, form: GenerationFormValue): boolean {
    const delays = this.retryDelaysMs();
    if (!retryable || this.retryAttempt >= delays.length) return false;
    const delay = delays[this.retryAttempt];
    this.retryAttempt += 1;
    this.phase.set('running');
    this.retryTimer = setTimeout(() => this.start(key, form), delay);
    return true;
  }

  private clearRetryTimer(): void {
    if (this.retryTimer !== undefined) {
      clearTimeout(this.retryTimer);
      this.retryTimer = undefined;
    }
  }

  /** Stops following the request; it keeps going in the generator, under "Tus pedidos". */
  protected cancel(): void {
    this.subscription?.unsubscribe();
    this.subscription = undefined;
    this.clearRetryTimer();
    this.retryAttempt = 0;
    this.autoAdjusting.set(false);
    this.autoAdjustAttempts = 0;
    if (this.autoGenerate()) {
      // There is no form to go back to: the automatic request is the whole dialog.
      this.open.set(false);
      this.reset();
      return;
    }
    this.phase.set('form');
    this.progress.set(null);
  }

  protected backToForm(): void {
    this.phase.set('form');
    this.failure.set(null);
    this.progress.set(null);
  }

  /** The dialog closed by its close button or Esc: back to a clean form. */
  protected onClosed(): void {
    if (this.phase() !== 'running') {
      this.reset();
    }
  }

  private reset(): void {
    this.subscription = undefined;
    this.clearRetryTimer();
    this.retryAttempt = 0;
    this.submission = null;
    this.phase.set('form');
    this.failure.set(null);
    this.progress.set(null);
    this.attempted.set(false);
    this.autoAdjusting.set(false);
    this.autoAdjustAttempts = 0;
  }

  private stepLabel(stage: AiQuizStage, current: AiQuizProgress | null): string {
    if (current?.stage === stage && current.total > 0) {
      return this.i18n.t(`theoretical.aiQuiz.steps.${stage}Count`, {
        done: current.done,
        total: current.total,
      });
    }
    return this.i18n.t(`theoretical.aiQuiz.steps.${stage}`);
  }
}

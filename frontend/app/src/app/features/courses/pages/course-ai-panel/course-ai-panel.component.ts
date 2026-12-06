import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  output,
  signal,
  TemplateRef,
  untracked,
  viewChildren,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize, switchMap } from 'rxjs';

import { GenericButtonStyle, GenericCallout, type GenericSelectOption } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { errorBody, errorCode, userErrorMessage } from '../../../../core/http';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  DiscoveredModel,
  isKeyRefusal,
  MINE_SCOPE,
  toProviderProblem,
} from '../../../admin/slices/09-llm-providers/data-access/llm-provider.models';
import { LlmProvidersService } from '../../../admin/slices/09-llm-providers/data-access/llm-providers.service';
import {
  CourseModelItem,
  courseSlotsOf,
  EvaluatorSlot,
} from '../../../admin/slices/10-llm-models/data-access/evaluator-slots';
import {
  CalibrationModelsService,
  isPlatformModel,
} from '../../../course-calibration/data-access/calibration-models';
import {
  choicesOf,
  DEPLOYMENT_KIND_MISMATCH,
  holds,
  LlmFunction,
  ModelChoice,
  PERSONAL_KEY_DEACTIVATION_FORBIDDEN,
  PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED,
  PERSONAL_KEY_TERMS_REQUIRED,
  PersonalKeyActivation,
  PersonalKeyActivationOptions,
  PersonalKeyStudentCap,
  PersonalKeyUse,
} from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { FunctionModelsService } from '../../../admin/slices/10-llm-models/data-access/function-models.service';
import {
  admitsPersonalModel,
  FUNCTION_OF_USE,
  modelKindOfUse,
  noPersonalModelsKey,
  PERSONAL_KEY_USES,
  registeredDeploymentId,
  tutorFallbackOf,
} from '../../../admin/slices/10-llm-models/data-access/personal-key-uses';
import { practicalGraderListOf } from '../../../admin/slices/10-llm-models/data-access/practical-grader-models.models';
import { PracticalGraderModelsService } from '../../../admin/slices/10-llm-models/data-access/practical-grader-models.service';
import { reloadWhenDue } from '../../../../core/http/reload-when-due';
import {
  CourseAiFunction,
  CourseAiFunctionStatus,
  PersonalKeyRow,
} from '../../data-access/personal-key-row.models';
import {
  CourseAiModelsComponent,
  CourseFunctionStatus,
} from '../../ui/course-ai-models/course-ai-models.component';
import { PersonalKeyUseComponent } from '../../ui/personal-key-use/personal-key-use.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';

/** Every use has its key controls in the drawer of the card of its function. */
const USES = PERSONAL_KEY_USES;

/** Message when my key failed in a use; the uses not listed say the platform answered. */
const FAILURE_KEY: Partial<Record<PersonalKeyUse, string>> = {
  tutor: 'courses.aiSettings.personal.failedTutor',
  generator: 'courses.aiSettings.personal.failedGenerator',
};
const FAILURE_KEY_DEFAULT = 'courses.aiSettings.personal.failedPlatform';

/** Refusals the key drawer answers itself (it asks again, confirms or explains), with no toast. */
const DRAWER_CODES: readonly string[] = [
  PERSONAL_KEY_TERMS_REQUIRED,
  PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED,
  PERSONAL_KEY_DEACTIVATION_FORBIDDEN,
];

type BadgeTone = 'success' | 'gold' | 'danger' | 'neutral' | 'primary';

/** Literal keys, so every text the status shows is found by the i18n checks. */
const MODE_TEXT: Record<CourseAiFunction['effectiveMode'], { key: string; tone: BadgeTone }> = {
  ORGANIZATION: { key: 'courses.aiPolicy.status.orgCovers', tone: 'neutral' },
  TEACHER_KEY_ONLY: { key: 'courses.aiPolicy.status.requiresKey', tone: 'primary' },
  OFF: { key: 'courses.aiPolicy.status.off', tone: 'danger' },
};
const STATUS_TEXT: Record<CourseAiFunctionStatus, { key: string; tone: BadgeTone }> = {
  AVAILABLE: { key: 'courses.aiPolicy.status.available', tone: 'success' },
  DEGRADED: { key: 'courses.aiPolicy.status.degraded', tone: 'gold' },
  UNAVAILABLE: { key: 'courses.aiPolicy.status.unavailable', tone: 'danger' },
};
const PERIOD_TEXT = {
  MONTH: 'courses.aiPolicy.period.MONTH',
  WEEK: 'courses.aiPolicy.period.WEEK',
  COURSE: 'courses.aiPolicy.period.COURSE',
} as const;
const MODE_NAME = {
  ORGANIZATION: 'admin.llm.policy.mode.ORGANIZATION.name',
  TEACHER_KEY_ONLY: 'admin.llm.policy.mode.TEACHER_KEY_ONLY.name',
  OFF: 'admin.llm.policy.mode.OFF.name',
} as const;

/** One function of the course as the status list shows it, already worded. */
export interface AiFunctionStatusView {
  readonly function: CourseAiFunction['function'];
  readonly name: string;
  readonly mode: string;
  readonly modeTone: BadgeTone;
  readonly status: string;
  readonly statusTone: BadgeTone;
  readonly reason: string;
  /** "Cambia el dd/mm" when the administration scheduled a change, else empty. */
  readonly change: string;
  readonly pendingNotice: string;
  readonly fallback: string;
  /** Only the teacher's own activation; empty when they have none. */
  readonly activation: string;
  readonly detail: string;
}

/** Number in a `params` entry, which may come as text. */
function wholeNumber(value: unknown): number | null {
  const number = typeof value === 'string' ? Number(value) : value;
  return typeof number === 'number' && Number.isFinite(number) ? number : null;
}

/**
 * @param failure a refused activation
 * @returns the dimensions the model gave and the index needs when the refusal is about them
 *   (`LLM_DEPLOYMENT_KIND_MISMATCH` with both counts), else null
 */
function dimensionsOf(failure: unknown): { expected: number; actual: number } | null {
  if (errorCode(failure) !== DEPLOYMENT_KIND_MISMATCH) {
    return null;
  }
  const params = errorBody(failure)?.['params'] as Record<string, unknown> | undefined;
  const expected = wholeNumber(params?.['expectedDimensions'] ?? params?.['expected_dimensions']);
  const actual = wholeNumber(params?.['actualDimensions'] ?? params?.['actual_dimensions']);
  return expected !== null && actual !== null ? { expected, actual } : null;
}

/** Provider key of the embeddings that run inside llm-service. */
const LOCAL_EMBEDDINGS = 'onnx-local';

/**
 * "Modelos del curso" for a teacher: one read-only card per AI function, and in the cards of the
 * tutor and the theory generator the teacher can turn on a model of one of their personal keys
 * (only their requests for the generator; every student for the tutor, one per course). The rest
 * of the course AI keeps the platform key. The keys themselves live in the account ("Mis claves").
 */
@Component({
  selector: 'app-course-ai-panel',
  imports: [
    CourseAiModelsComponent,
    GenericButtonStyle,
    GenericCallout,
    NgTemplateOutlet,
    PersonalKeyUseComponent,
    TPipe,
  ],
  templateUrl: './course-ai-panel.component.html',
  styleUrl: './course-ai-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseAiPanelComponent {
  private readonly providers = inject(LlmProvidersService);
  private readonly models = inject(FunctionModelsService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly cohortContext = inject(CohortContextFacade);

  readonly courseId = input.required<string>();
  /** A use was turned on or off: whoever shows the course AI refreshes it. */
  readonly changed = output<void>();

  readonly uses = USES;
  readonly assignments = this.models.courseAssignmentsResource(() => this.courseId());
  readonly deployments = this.models.courseDeploymentsResource(() => this.courseId());
  readonly activations = this.models.personalKeysResource(() => this.courseId());
  /** Models admitted for grading, read from the course; unreadable admits any here. */
  private readonly graderAdmitted = inject(PracticalGraderModelsService).courseResource(() =>
    this.courseId(),
  );
  /** The models the course can calibrate with: the evaluator places, read only. */
  private readonly calibrationModels = inject(CalibrationModelsService).modelsResource(() =>
    this.courseId(),
  );
  /** The three evaluator places as the teacher sees them; null while unread or if it failed. */
  readonly evaluatorPlaces = computed<readonly EvaluatorSlot[] | null>(() =>
    this.calibrationModels.error() || !this.calibrationModels.value()
      ? null
      : // The teacher's own models are not evaluator places.
        courseSlotsOf(
          (this.calibrationModels.value()?.items ?? []).filter(
            (item): item is typeof item & CourseModelItem => isPlatformModel(item),
          ),
        ),
  );
  /** How each function stands in the course today, and what is scheduled. */
  readonly aiFunctions = this.models.courseAiFunctionsResource(() => this.courseId());
  readonly aiFunctionsFailed = computed(() => !!this.aiFunctions.error());
  /**
   * The "IA del curso" switches of this course, saved next to the panel: the status of every
   * function depends on them, but the request above only knows the course.
   */
  private readonly courseAiSwitches = computed(() => {
    const cohort = this.cohortContext.cohort();
    return cohort?.id === this.courseId()
      ? `${cohort.aiEnabled}|${cohort.authoringEnabled}`
      : undefined;
  });
  readonly statusViews = computed<AiFunctionStatusView[]>(() =>
    this.aiFunctionsFailed() ? [] : this.aiFunctions.value().map(item => this.viewOf(item)),
  );
  /** The same status, as each model card shows it under its model. */
  readonly cardStatuses = computed<CourseFunctionStatus[]>(() =>
    this.statusViews().map(view => ({
      function: view.function,
      status: view.status,
      statusTone: view.statusTone,
      change: view.change,
      notes: (
        [
          ['reason', view.reason],
          ['pending', view.pendingNotice],
          ['activation', view.activation],
          ['fallback', view.fallback],
          ['detail', view.detail],
        ] as const
      )
        .filter(([, text]) => !!text)
        .map(([part, text]) => ({ part, text })),
    })),
  );
  /** My personal keys; their models are the only ones that can be turned on. */
  readonly cards = this.providers.cardsResource(() => MINE_SCOPE);
  /** Models each of my keys offers, from one quiet connection test per key. */
  readonly discovered = signal<Readonly<Record<string, readonly DiscoveredModel[]>>>({});
  /** Picked model per use, before turning it on. */
  readonly picked = signal<Partial<Record<PersonalKeyUse, string>>>({});
  readonly busy = signal<Partial<Record<PersonalKeyUse, boolean>>>({});
  /** Contract code of the last refusal per use, for the drawer to ask again or explain. */
  readonly errorCodes = signal<Partial<Record<PersonalKeyUse, string>>>({});
  /** The data terms a key is turned on under; only a teacher with keys needs them. */
  readonly termsResource = this.models.personalKeyTermsResource(() => this.hasKeys());
  readonly terms = computed(() =>
    this.termsResource.error() ? null : (this.termsResource.value() ?? null),
  );
  readonly termsFailed = computed(() => !!this.termsResource.error());
  /** What turning the embedding key on reindexes; only read while the teacher has keys. */
  readonly estimateResource = this.models.embeddingReindexEstimateResource(
    () => this.courseId(),
    () => this.hasKeys(),
  );
  readonly estimate = computed(() =>
    this.estimateResource.error() ? null : (this.estimateResource.value() ?? null),
  );
  readonly estimateFailed = computed(() => !!this.estimateResource.error());
  /** The dimensions a refused embedding model gave, for the drawer to explain. */
  readonly dimensionError = signal<{ expected: number; actual: number } | null>(null);
  /** Whoever manages the course may turn off a key somebody else turned on (the server decides). */
  readonly isManager = computed(() => this.tokenStore.hasAnyRole(['GESTOR']));
  /** Keys whose connection test is in flight: until it answers their recommendations are unknown. */
  private readonly discovering = signal<ReadonlySet<string>>(new Set());
  /** Keys whose connection test the provider refused: their models cannot be listed. */
  private readonly rejected = signal<ReadonlySet<string>>(new Set());
  private readonly asked = new Set<string>();

  /** My keys that can answer chat: the local ONNX one only runs embeddings. */
  private readonly chatCards = computed(() =>
    this.cards.value().filter(card => card.providerKey !== LOCAL_EMBEDDINGS),
  );
  /** Chat models of my keys, registered or only offered by the provider. */
  readonly choices = computed<ModelChoice[]>(() =>
    choicesOf(this.chatCards(), this.discovered(), 'course').filter(
      choice => choice.kind !== 'embedding' && choice.kind !== 'moderation',
    ),
  );
  /** Embedding models of my keys (the embedding use takes those, not chat ones). */
  readonly embeddingChoices = computed<ModelChoice[]>(() =>
    choicesOf(this.chatCards(), this.discovered(), 'course').filter(
      choice => choice.kind === 'embedding',
    ),
  );
  /** The models of my keys a use takes, by their kind. */
  private choicesOfUse(use: PersonalKeyUse): ModelChoice[] {
    return modelKindOfUse(use) === 'embedding' ? this.embeddingChoices() : this.choices();
  }
  readonly options = computed<GenericSelectOption[]>(() =>
    this.choices().map(choice => ({
      value: choice.ref,
      label: `${choice.providerName} · ${choice.modelId}`,
    })),
  );
  /**
   * Models each use can turn on: only the recommended ones where llm-service recommends one, the
   * model the administration already calibrated for the evaluator (the server checks the rest),
   * and any chat model elsewhere.
   */
  readonly optionsByUse = computed<Record<PersonalKeyUse, GenericSelectOption[]>>(() => {
    const evaluatorModel = this.evaluatorModelId();
    return Object.fromEntries(
      USES.map(use => [
        use,
        this.choicesOfUse(use)
          .filter(choice =>
            admitsPersonalModel(use, choice, evaluatorModel, this.admittedForGrading()),
          )
          .map(choice => ({
            value: choice.ref,
            label: `${choice.providerName} · ${choice.modelId}`,
          })),
      ]),
    ) as Record<PersonalKeyUse, GenericSelectOption[]>;
  });
  /** A resource in error throws on value(): the key controls must survive the course models failing. */
  private readonly courseModelsLoaded = computed(
    () => !this.assignments.error() && !this.deployments.error(),
  );
  /** Model the course evaluator runs, the only one a personal key may use there. */
  private readonly evaluatorModelId = computed<string | null>(() => {
    if (!this.courseModelsLoaded()) {
      return null;
    }
    const id = this.assignments
      .value()
      .find(item => item.function === 'EVALUATOR')?.principalModelDeploymentId;
    return this.deployments.value().find(item => item.id === id)?.modelId ?? null;
  });
  /** The list apt for grading; empty when it cannot be read, so the server stays the authority. */
  private readonly admittedForGrading = computed(() =>
    this.graderAdmitted.error() ? [] : practicalGraderListOf(this.graderAdmitted.value()),
  );
  readonly hasKeys = computed(() => !this.cards.error() && this.cards.value().length > 0);
  /** The cards wait for the assignments; the key controls only need the activations to be there. */
  readonly loading = computed(
    () => this.assignments.isLoading() && this.assignments.value().length === 0,
  );
  /** Only the assignments feed the cards; each key drawer shows the errors of the keys itself. */
  readonly failed = computed(() => !!this.assignments.error());
  readonly deploymentsFailed = computed(() => !!this.deployments.error());
  readonly keysFailed = computed(() => !!this.cards.error());
  /** Names of my active keys the provider refused when listing their models (4xx). */
  readonly rejectedKeys = computed(() =>
    this.chatCards()
      .filter(card => this.rejected().has(card.id))
      .map(card => card.displayName),
  );

  /** What the course runs for the tutor when the personal key fails: principal, then backups. */
  readonly tutorFallback = computed(() =>
    this.courseModelsLoaded()
      ? tutorFallbackOf(this.assignments.value(), this.deployments.value())
      : [],
  );

  /** The model the platform runs for a use, or empty when the course does not know it. */
  platformModelOf(use: PersonalKeyUse): string {
    if (!this.courseModelsLoaded()) {
      return '';
    }
    if (use === 'tutor') {
      return this.tutorFallback()[0] ?? '';
    }
    const fn = FUNCTION_OF_USE[use];
    const id = this.assignments
      .value()
      .find(item => item.function === fn)?.principalModelDeploymentId;
    const deployment = id ? this.deployments.value().find(item => item.id === id) : undefined;
    return deployment
      ? `${deployment.credentialName ?? deployment.provider} · ${deployment.modelId}`
      : '';
  }

  /** The chain only matters while my key is the one answering: it is where the key falls back to. */
  fallbackOf(use: PersonalKeyUse): string[] {
    const row = this.rowFor(use);
    const live = row.state === 'mine' && row.activation?.status === 'ACTIVE';
    return use === 'tutor' && live ? this.tutorFallback() : [];
  }

  readonly rows = computed<PersonalKeyRow[]>(() =>
    USES.map(use => this.rowOf(use, this.activations.value())),
  );

  /** One drawer content per use, in the order of `USES` (the order they are declared in). */
  private readonly slots = viewChildren('slot', { read: TemplateRef });
  /** Where each use of a key lives: in the drawer of the card of its function. */
  readonly extras = computed<Partial<Record<LlmFunction, TemplateRef<unknown>>>>(() => {
    const slots = this.slots();
    // Until every slot is rendered the index would pair a template with the wrong use.
    return slots.length === USES.length
      ? Object.fromEntries(slots.map((slot, index) => [FUNCTION_OF_USE[USES[index]], slot]))
      : {};
  });

  constructor() {
    // "Cambia el dd/mm" changes by itself once the date passes.
    reloadWhenDue(
      () =>
        this.aiFunctionsFailed()
          ? []
          : this.aiFunctions.value().map(item => item.pendingChange?.effectiveAt),
      () => this.aiFunctions.reload(),
    );
    let seenSwitches: string | undefined;
    effect(() => {
      const switches = this.courseAiSwitches();
      if (switches !== undefined && seenSwitches !== undefined && switches !== seenSwitches) {
        untracked(() => this.aiFunctions.reload());
      }
      seenSwitches = switches ?? seenSwitches;
    });
    effect(() => {
      // A disabled key cannot be tested (404): it only offers what it already registered.
      for (const card of this.chatCards().filter(item => item.state === 'ACTIVE')) {
        untracked(() => this.discover(card.id));
      }
    });
  }

  /**
   * The recommendations only arrive with the connection test of each key, and the evaluator only
   * knows its model once the assignments and the deployments are here.
   *
   * @param use a use of the personal key
   * @returns whether its models are still being worked out
   */
  modelsPendingOf(use: PersonalKeyUse): boolean {
    const evaluatorPending =
      use === 'evaluator' && (this.assignments.isLoading() || this.deployments.isLoading());
    return this.discovering().size > 0 || evaluatorPending;
  }

  /**
   * @param use a use of the personal key
   * @returns what to say when no model of the teacher's keys can be turned on for it
   */
  noModelsKey(use: PersonalKeyUse): string {
    return noPersonalModelsKey(use);
  }

  /**
   * @param use generator or tutor
   * @returns the model picked for it, or the one it already runs with; only one its select offers,
   *   so a model the use no longer admits is never turned on again
   */
  pickedOf(use: PersonalKeyUse): string {
    const offered = new Set(this.optionsByUse()[use].map(option => option.value));
    return (
      [this.picked()[use], this.runningOf(use)].find(
        ref => ref !== undefined && offered.has(ref),
      ) ?? ''
    );
  }

  /**
   * @param use generator or tutor
   * @returns the selector value of the model its key runs with today, or empty
   */
  runningOf(use: PersonalKeyUse): string {
    const current =
      this.rows().find(row => row.use === use)?.activation?.model?.modelDeploymentId ?? null;
    return this.choicesOfUse(use).find(choice => holds(choice, current))?.ref ?? '';
  }

  /**
   * @param use generator or tutor
   * @param ref selector value
   */
  pick(use: PersonalKeyUse, ref: string): void {
    if (use === 'embedding') {
      this.dimensionError.set(null);
    }
    this.picked.update(current => ({ ...current, [use]: ref }));
  }

  /**
   * "Usar mi key": registers the model if it is only offered by the provider, then turns it on.
   *
   * @param use generator or tutor
   * @param options the terms version accepted, the optional student cap and the replace OK
   */
  activate(use: PersonalKeyUse, options: PersonalKeyActivationOptions): void {
    const choice = this.choicesOfUse(use).find(item => item.ref === this.pickedOf(use));
    if (!choice) {
      return;
    }
    this.setErrorCode(use, undefined);
    this.setBusy(use, true);
    registeredDeploymentId(this.providers, choice)
      .pipe(
        switchMap(deploymentId =>
          this.models.activatePersonalKey(this.courseId(), use, deploymentId, options),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.setBusy(use, false);
          this.toast.success(
            this.i18n.t('courses.aiSettings.personal.activated'),
            this.i18n.t(`courses.aiSettings.personal.uses.${use}.title`),
          );
          this.activations.reload();
          this.aiFunctions.reload();
          this.cards.reload();
          this.reloadEstimateOf(use);
          this.changed.emit();
        },
        error: (failure: unknown) => this.fail(use, failure),
      });
  }

  /**
   * "Dejar de usar": my generator, or the course tutor whoever turned it on.
   *
   * @param use generator or tutor
   */
  deactivate(use: PersonalKeyUse): void {
    this.setErrorCode(use, undefined);
    this.setBusy(use, true);
    // Read before the reload: under "Solo key del docente" the function does not go back anywhere.
    const done =
      this.policyModeOf(use) === 'TEACHER_KEY_ONLY'
        ? 'courses.aiSettings.personal.deactivate.done'
        : 'courses.aiSettings.personal.stopped';
    this.models
      .deactivatePersonalKey(this.courseId(), use)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.setBusy(use, false);
          this.picked.update(current => ({ ...current, [use]: undefined }));
          this.toast.success(
            this.i18n.t(done),
            this.i18n.t(`courses.aiSettings.personal.uses.${use}.title`),
          );
          this.activations.reload();
          this.aiFunctions.reload();
          this.reloadEstimateOf(use);
          this.changed.emit();
        },
        error: (failure: unknown) => this.fail(use, failure),
      });
  }

  /**
   * "Guardar tope": changes the per-student cap of my activation.
   *
   * @param use the use of the key
   * @param cap the new cap; a null amount removes it
   */
  updateStudentCap(use: PersonalKeyUse, cap: PersonalKeyStudentCap): void {
    this.setErrorCode(use, undefined);
    this.setBusy(use, true);
    this.models
      .updatePersonalKeyStudentCap(this.courseId(), use, cap)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.setBusy(use, false);
          this.toast.success(
            this.i18n.t('courses.aiSettings.personal.studentCap.saved'),
            this.i18n.t(`courses.aiSettings.personal.uses.${use}.title`),
          );
          this.activations.reload();
        },
        error: (failure: unknown) => this.fail(use, failure),
      });
  }

  /** Retry after the reindexing estimate failed to load. */
  retryEstimate(): void {
    this.estimateResource.reload();
  }

  /** The index is tied to the model of the key: once it changes, the estimate is another one. */
  private reloadEstimateOf(use: PersonalKeyUse): void {
    if (use === 'embedding') {
      this.estimateResource.reload();
    }
  }

  /** Retry after the data terms failed to load. */
  retryTerms(): void {
    this.termsResource.reload();
  }

  /**
   * "Probar": a real call with my key that reopens it if the platform had suspended it.
   *
   * @param use the use of the key
   */
  probe(use: PersonalKeyUse): void {
    this.setErrorCode(use, undefined);
    this.setBusy(use, true);
    this.models
      .probePersonalKey(this.courseId(), use)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.setBusy(use, false);
          this.toast.success(
            this.i18n.t('courses.aiSettings.personal.reopened'),
            this.i18n.t(`courses.aiSettings.personal.uses.${use}.title`),
          );
          this.activations.reload();
          // The card still said "suspendida".
          this.aiFunctions.reload();
          this.changed.emit();
        },
        error: (failure: unknown) => this.fail(use, failure),
      });
  }

  /** Retry after the cards or the activations failed to load. */
  retry(): void {
    this.assignments.reload();
    this.deployments.reload();
    this.activations.reload();
    this.aiFunctions.reload();
  }

  /**
   * @param use generator or tutor
   * @returns how that use stands for the teacher
   */
  rowFor(use: PersonalKeyUse): PersonalKeyRow {
    return this.rows().find(row => row.use === use) ?? this.rowOf(use, []);
  }

  /** Retry after the personal keys failed to load. */
  retryKeys(): void {
    this.cards.reload();
  }

  policyViewOf(use: PersonalKeyUse): AiFunctionStatusView | undefined {
    return this.statusViews().find(item => item.function === FUNCTION_OF_USE[use]);
  }

  policyModeOf(use: PersonalKeyUse): CourseAiFunction['effectiveMode'] | null {
    return this.aiFunctionsFailed()
      ? null
      : (this.aiFunctions.value().find(item => item.function === FUNCTION_OF_USE[use])
          ?.effectiveMode ?? null);
  }

  private viewOf(item: CourseAiFunction): AiFunctionStatusView {
    const mode = MODE_TEXT[item.effectiveMode];
    const status = STATUS_TEXT[item.effectiveStatus];
    const when = item.pendingChange ? this.formatDay(item.pendingChange.effectiveAt) : '';
    return {
      function: item.function,
      name: this.i18n.t(`admin.llm.functions.${item.function}.name`),
      mode: this.i18n.t(mode.key),
      modeTone: mode.tone,
      status: this.i18n.t(status.key),
      statusTone: status.tone,
      reason: this.unavailableReason(item),
      change:
        item.pendingChange && when
          ? this.i18n.t('courses.aiPolicy.status.changesOn', { date: when })
          : '',
      pendingNotice:
        item.pendingChange && when
          ? this.i18n.t('courses.aiPolicy.pendingNotice', {
              date: when,
              mode: this.i18n.t(MODE_NAME[item.pendingChange.mode]),
            })
          : '',
      fallback: this.fallbackText(item),
      activation: this.activationText(item),
      detail: item.ragIndexModel
        ? this.i18n.t('courses.aiPolicy.ragIndexModel', { model: item.ragIndexModel })
        : item.calibratedModel
          ? this.i18n.t('courses.aiPolicy.calibratedModel', { model: item.calibratedModel })
          : '',
    };
  }

  /** Why it is unavailable, only where no other line of the card says so:
   * a suspended key and an exhausted fallback already have their own line. */
  private unavailableReason(item: CourseAiFunction): string {
    if (item.effectiveStatus !== 'UNAVAILABLE') return '';
    if (item.unavailableReason === 'COURSE_AI_DISABLED') {
      return this.i18n.t('courses.aiPolicy.reason.courseAiDisabled');
    }
    if (item.effectiveMode === 'OFF') return this.i18n.t('courses.aiPolicy.reason.off');
    if (item.effectiveMode === 'TEACHER_KEY_ONLY' && !item.activation?.enabled) {
      return this.i18n.t(
        item.fallback.enabled
          ? 'courses.aiPolicy.reason.teacherKeyWithFallback'
          : 'courses.aiPolicy.reason.teacherKey',
      );
    }
    return '';
  }

  /** The backup only matters where a teacher key answers or may answer. */
  private fallbackText(item: CourseAiFunction): string {
    if (item.effectiveMode !== 'TEACHER_KEY_ONLY' && !item.activation) {
      return '';
    }
    const { enabled, capUsd, capPeriod, remainingUsd } = item.fallback;
    if (!enabled) {
      return this.i18n.t('courses.aiPolicy.fallback.disabled');
    }
    if (capUsd === undefined || !capPeriod) {
      return this.i18n.t('courses.aiPolicy.fallback.noCap');
    }
    if (remainingUsd === undefined) {
      return this.i18n.t('courses.aiPolicy.fallback.enabled');
    }
    return this.i18n.t(
      remainingUsd <= 0
        ? 'courses.aiPolicy.fallback.exhausted'
        : 'courses.aiPolicy.fallback.balance',
      {
        remaining: this.regionalFormat.number(remainingUsd, '1.2-2'),
        cap: this.regionalFormat.number(capUsd, '1.2-2'),
        period: this.i18n.t(PERIOD_TEXT[capPeriod]),
      },
    );
  }

  private activationText(item: CourseAiFunction): string {
    switch (item.activation?.status) {
      case 'ACTIVE':
        return this.i18n.t('courses.aiPolicy.status.keyActive');
      case 'SUSPENDED':
        return this.i18n.t('courses.aiPolicy.status.keySuspended');
      case 'UNAVAILABLE':
        return this.i18n.t('courses.aiSettings.personal.unavailable');
      default:
        return '';
    }
  }

  /** A day for the screen, or empty when the backend sent none or an unreadable one. */
  private formatDay(iso: string | null | undefined): string {
    if (!iso || Number.isNaN(Date.parse(iso))) {
      return '';
    }
    return this.regionalFormat.date(iso);
  }

  private rowOf(
    use: PersonalKeyUse,
    activations: readonly PersonalKeyActivation[],
  ): PersonalKeyRow {
    const activation = activations.find(item => item.function === use) ?? null;
    if (!activation) {
      return {
        use,
        state: 'platform',
        activation,
        // Under "Solo key del docente" the organization does not answer: without a key, nothing does.
        summary: this.i18n.t(
          this.policyModeOf(use) === 'TEACHER_KEY_ONLY'
            ? 'courses.aiSettings.personal.teacherOnlyNoKey'
            : 'courses.aiSettings.personal.platform',
        ),
        failure: '',
      };
    }
    if (!activation.mine) {
      return {
        use,
        state: 'other',
        activation,
        summary: this.i18n.t(
          activation.status === 'SUSPENDED'
            ? 'courses.aiSettings.personal.otherSuspended'
            : 'courses.aiSettings.personal.otherActive',
        ),
        failure: '',
      };
    }
    const summary = this.summaryOfMine(activation, use);
    const failure = activation.lastFailureAt
      ? this.i18n.t(FAILURE_KEY[use] ?? FAILURE_KEY_DEFAULT, {
          date: this.formatAt(activation.lastFailureAt),
        })
      : '';
    return { use, state: 'mine', activation, summary, failure };
  }

  private summaryOfMine(activation: PersonalKeyActivation, use: PersonalKeyUse): string {
    if (activation.status === 'SUSPENDED') {
      return this.suspendedSummary(activation);
    }
    if (use === 'practical_grader' && activation.allowed === false) {
      return this.i18n.t('courses.aiSettings.personal.notAllowedForGrading');
    }
    if (activation.status === 'UNAVAILABLE' || !activation.model) {
      return this.i18n.t('courses.aiSettings.personal.unavailable');
    }
    return this.i18n.t('courses.aiSettings.personal.mineActive', {
      key: activation.model.credentialName,
      model: activation.model.modelId,
    });
  }

  /** Why the platform cut the key and when it can come back, in words. */
  private suspendedSummary(activation: PersonalKeyActivation): string {
    const sinceDate = this.formatAt(activation.suspendedAt);
    const since = sinceDate
      ? this.i18n.t('courses.aiSettings.personal.sinceDate', { date: sinceDate })
      : '';
    const until = this.formatAt(activation.suspendedUntil);
    if (activation.suspendedReason === 'REPEATED_FAILURES') {
      return this.i18n.t(
        until
          ? 'courses.aiSettings.personal.suspendedFailuresUntil'
          : 'courses.aiSettings.personal.suspendedFailures',
        { since, until },
      );
    }
    return this.i18n.t('courses.aiSettings.personal.suspendedQuota', { since });
  }

  /** A date for the screen, or empty when the backend sent none or an unreadable one. */
  private formatAt(iso: string | null | undefined): string {
    if (!iso || Number.isNaN(Date.parse(iso))) {
      return '';
    }
    return this.regionalFormat.dateTime(iso);
  }

  private discover(credentialId: string): void {
    if (this.asked.has(credentialId)) {
      return;
    }
    this.asked.add(credentialId);
    this.discovering.update(current => new Set(current).add(credentialId));
    this.providers
      .testExisting(MINE_SCOPE, credentialId, { quiet: true })
      .pipe(
        finalize(() =>
          this.discovering.update(current => {
            const next = new Set(current);
            next.delete(credentialId);
            return next;
          }),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: result => {
          this.discovered.update(current => ({ ...current, [credentialId]: result.models }));
          this.rejected.update(current => {
            const next = new Set(current);
            next.delete(credentialId);
            return next;
          });
        },
        // A key that does not answer only offers its registered models. A refusal is a wrong or
        // revoked key, so the drawer names it; a 5xx or a network error may be transient.
        error: (failure: unknown) => {
          if (isKeyRefusal(toProviderProblem(failure).status)) {
            this.rejected.update(current => new Set(current).add(credentialId));
          }
        },
      });
  }

  private fail(use: PersonalKeyUse, failure: unknown): void {
    this.setBusy(use, false);
    const code = errorCode(failure);
    const dimensions = use === 'embedding' ? dimensionsOf(failure) : null;
    if (dimensions) {
      // The drawer explains which dimensions the model gave: no toast on top.
      this.dimensionError.set(dimensions);
      return;
    }
    if (code && DRAWER_CODES.includes(code)) {
      // The drawer asks again, confirms the replacement or explains: no toast on top.
      this.setErrorCode(use, code);
      if (code === PERSONAL_KEY_TERMS_REQUIRED) {
        this.termsResource.reload();
      }
      // Another teacher may have turned a key on or off meanwhile: show the use as it is now.
      this.reloadUses();
      return;
    }
    const problem = toProviderProblem(failure);
    if (problem.status === 404 || problem.status === 409) {
      // The activation is gone or changed under us (another teacher): read it again.
      this.reloadUses();
    }
    // A refusal (4xx) keeps its own reason (its code, or its agreed type); only a failure of the
    // service itself gets the "not available" text.
    this.toast.error(
      this.i18n.t('admin.llm.common.failedTitle'),
      problem.status === 0 || problem.status >= 500
        ? this.i18n.t('admin.llm.common.unavailable')
        : userErrorMessage(failure, this.i18n, this.i18n.t('admin.llm.common.unexpected')),
    );
    this.cards.reload();
  }

  private reloadUses(): void {
    this.activations.reload();
    this.aiFunctions.reload();
  }

  private setErrorCode(use: PersonalKeyUse, code: string | undefined): void {
    if (use === 'embedding') {
      this.dimensionError.set(null);
    }
    this.errorCodes.update(current => ({ ...current, [use]: code }));
  }

  private setBusy(use: PersonalKeyUse, value: boolean): void {
    this.busy.update(current => ({ ...current, [use]: value }));
  }
}

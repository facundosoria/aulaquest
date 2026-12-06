import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize, switchMap } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDrawer,
  GenericOptionCards,
  GenericSelect,
  GenericSkeleton,
  type GenericOptionCard,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { userErrorMessage } from '../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  DiscoveredModel,
  MINE_SCOPE,
  needsKey,
  NewProvider,
  ProviderCard,
  ProviderProblem,
  ProviderTestState,
  toProviderProblem,
} from '../../../../admin/slices/09-llm-providers/data-access/llm-provider.models';
import { LlmProvidersService } from '../../../../admin/slices/09-llm-providers/data-access/llm-providers.service';
import {
  choicesOf,
  ModelChoice,
  PersonalKeyTerms,
} from '../../../../admin/slices/10-llm-models/data-access/function-models.models';
import { FunctionModelsService } from '../../../../admin/slices/10-llm-models/data-access/function-models.service';
import { registeredDeploymentId } from '../../../../admin/slices/10-llm-models/data-access/personal-key-uses';
import {
  isAdmittedForGrading,
  practicalGraderListOf,
} from '../../../../admin/slices/10-llm-models/data-access/practical-grader-models.models';
import { PracticalGraderModelsService } from '../../../../admin/slices/10-llm-models/data-access/practical-grader-models.service';
import {
  DrawerError,
  LlmProviderDrawerComponent,
} from '../../../../admin/slices/09-llm-providers/ui/llm-provider-drawer/llm-provider-drawer.component';

/** The three steps of the drawer: the key, its model, and the terms with the activation. */
export type GradingKeyStep = 1 | 2 | 3;

const STEPS = 3;
/** Provider key of the local ONNX embeddings, which never answer chat. */
const LOCAL_EMBEDDINGS = 'onnx-local';
const TERMS_REQUIRED = 'LLM_PERSONAL_KEY_TERMS_REQUIRED';
const REPLACE_REQUIRED = 'LLM_PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED';
const NOT_ALLOWED = 'LLM_MODEL_NOT_ALLOWED_FOR_GRADING';

/**
 * "Key para corregir": the teacher picks (or adds) one of their keys, a model admitted for
 * grading, accepts the terms and activates it for the course, all from the rubric editor. Closing
 * it never navigates and never touches the draft of the editor behind it.
 */
@Component({
  selector: 'app-grading-key-drawer',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDrawer,
    GenericOptionCards,
    GenericSelect,
    GenericSkeleton,
    LlmProviderDrawerComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './grading-key-drawer.component.html',
  styleUrl: './grading-key-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingKeyDrawerComponent {
  private readonly providers = inject(LlmProvidersService);
  private readonly models = inject(FunctionModelsService);
  private readonly graderModels = inject(PracticalGraderModelsService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly open = model(false);
  /** The course whose AI criteria the key grades. */
  readonly courseId = input.required<string>();
  /** The key was activated: whoever shows which key grades refreshes it. */
  readonly activated = output<void>();

  protected readonly steps = STEPS;
  readonly step = signal<GradingKeyStep>(1);

  /** My keys, read only while the drawer is open. */
  readonly cards = this.providers.cardsResource(() => (this.open() ? MINE_SCOPE : undefined));
  private readonly protocols = this.providers.protocolsResource(() =>
    this.open() ? MINE_SCOPE : undefined,
  );
  /**
   * The models admitted for grading, read from the course so a teacher can. When it cannot be read
   * (an older backend), any model is offered and the server answers 422 for the rest.
   */
  private readonly admitted = this.graderModels.courseResource(() =>
    this.open() ? this.courseId() : undefined,
  );

  /** My keys that can answer chat. */
  private readonly chatCards = computed<readonly ProviderCard[]>(() =>
    this.cards.error()
      ? []
      : this.cards.value().filter(card => card.providerKey !== LOCAL_EMBEDDINGS),
  );
  protected readonly keysFailed = computed(() => !!this.cards.error());
  protected readonly keysLoading = computed(
    () => this.cards.isLoading() && this.cards.value().length === 0,
  );
  readonly keyOptions = computed<GenericOptionCard[]>(() =>
    this.chatCards().map(card => ({
      value: card.id,
      title: card.displayName,
      description: card.mask,
    })),
  );

  /** The key picked in step 1. */
  readonly pickedKey = signal<string | null>(null);
  private readonly discovered = signal<readonly DiscoveredModel[] | null>(null);
  protected readonly modelsLoading = signal(false);
  protected readonly modelsFailed = signal(false);
  /** Model picked in step 2, as the selector value (`choice.ref`). */
  readonly pickedModel = signal('');

  /** Chat models of the picked key the administration admits for grading. */
  private readonly choices = computed<readonly ModelChoice[]>(() => {
    const card = this.chatCards().find(item => item.id === this.pickedKey());
    const found = this.discovered();
    if (!card || found === null) {
      return [];
    }
    const admitted = this.admitted.error() ? [] : practicalGraderListOf(this.admitted.value());
    return choicesOf([card], { [card.id]: found }, 'course').filter(
      choice =>
        choice.kind === 'chat' &&
        isAdmittedForGrading(admitted, { providerKey: card.providerKey, modelId: choice.modelId }),
    );
  });
  readonly modelOptions = computed<GenericSelectOption[]>(() =>
    this.choices().map(choice => ({ value: choice.ref, label: choice.modelId })),
  );
  protected readonly noModels = computed(
    () => !this.modelsLoading() && !this.modelsFailed() && this.choices().length === 0,
  );

  protected readonly terms = signal<PersonalKeyTerms | null>(null);
  protected readonly termsLoading = signal(false);
  protected readonly termsFailed = signal(false);
  readonly accepted = signal(false);
  readonly busy = signal(false);
  protected readonly problem = signal<string | null>(null);
  /** Another teacher holds the function: the activation needs the confirmation to replace it. */
  protected readonly replaceNeeded = signal(false);

  // The "add a key" flow reuses the provider drawer of "Mis claves" on top of this one.
  protected readonly adding = signal(false);
  protected readonly addBusy = signal(false);
  protected readonly addTest = signal<ProviderTestState | null>(null);
  protected readonly addError = signal<DrawerError | null>(null);
  protected readonly addFieldErrors = signal<Readonly<Record<string, string>>>({});
  protected readonly addableProtocols = computed(() =>
    // A teacher brings a key: protocols that run without one (test, local models) are not offered.
    this.protocols.error() ? [] : this.protocols.value().filter(needsKey),
  );

  protected readonly canContinue = computed(() => {
    switch (this.step()) {
      case 1:
        return this.pickedKey() !== null;
      case 2:
        return this.choices().some(choice => choice.ref === this.pickedModel());
      default:
        return false;
    }
  });
  protected readonly canActivate = computed(
    () =>
      this.step() === 3 &&
      !this.busy() &&
      this.accepted() &&
      this.terms() !== null &&
      !this.termsFailed() &&
      this.choices().some(choice => choice.ref === this.pickedModel()),
  );

  /** @param open whether the drawer is shown; closing it forgets what was picked */
  setOpen(open: boolean): void {
    this.open.set(open);
    if (!open) {
      this.reset();
    }
  }

  /** @param id the key picked in step 1 */
  pickKey(id: string): void {
    if (id !== this.pickedKey()) {
      this.pickedKey.set(id);
      this.discovered.set(null);
      this.pickedModel.set('');
    }
  }

  /** @param ref the model picked in step 2 */
  pickModel(ref: string): void {
    this.pickedModel.set(ref);
  }

  next(): void {
    if (!this.canContinue()) {
      return;
    }
    this.problem.set(null);
    if (this.step() === 1) {
      this.step.set(2);
      this.loadModels();
    } else {
      this.step.set(3);
      this.loadTerms();
    }
  }

  back(): void {
    this.problem.set(null);
    this.replaceNeeded.set(false);
    if (this.step() === 3) {
      this.step.set(2);
    } else if (this.step() === 2) {
      this.step.set(1);
    }
  }

  retryKeys(): void {
    this.cards.reload();
  }

  retryModels(): void {
    this.loadModels();
  }

  retryTerms(): void {
    this.loadTerms();
  }

  /** "Activar para este curso": registers the model if needed, then turns the key on. */
  activate(replace = false): void {
    const choice = this.choices().find(item => item.ref === this.pickedModel());
    const terms = this.terms();
    if (!choice || !terms || !this.accepted() || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.problem.set(null);
    registeredDeploymentId(this.providers, choice)
      .pipe(
        switchMap(deploymentId =>
          this.models.activatePersonalKey(this.courseId(), 'practical_grader', deploymentId, {
            acceptTermsVersion: terms.version,
            replace,
          }),
        ),
        finalize(() => this.busy.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.toast.success(this.i18n.t('rubricAuthoring.gradingKey.drawer.activated'));
          this.activated.emit();
          this.setOpen(false);
        },
        error: (failure: unknown) => this.fail(failure),
      });
  }

  /** Confirms taking the function over from another teacher. */
  replace(): void {
    this.replaceNeeded.set(false);
    this.activate(true);
  }

  openAdd(): void {
    this.addTest.set(null);
    this.addError.set(null);
    this.addFieldErrors.set({});
    this.adding.set(true);
  }

  closeAdd(): void {
    this.adding.set(false);
  }

  /** @param provider what the add form has so far */
  testNewKey(provider: Omit<NewProvider, 'displayName'>): void {
    this.addTest.set({ status: 'running' });
    this.addError.set(null);
    this.providers
      .testNew(MINE_SCOPE, provider)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: result => this.addTest.set({ status: 'ok', latencyMs: result.latencyMs }),
        error: (failure: unknown) => this.failAdd(toProviderProblem(failure), failure, true),
      });
  }

  /** "Agregar": test first, then save; a rejected key stores nothing. */
  addKey(provider: NewProvider): void {
    this.addBusy.set(true);
    this.addError.set(null);
    this.addFieldErrors.set({});
    this.providers
      .testNew(MINE_SCOPE, provider)
      .pipe(
        switchMap(result => {
          this.addTest.set({ status: 'ok', latencyMs: result.latencyMs });
          return this.providers.create(MINE_SCOPE, provider);
        }),
        finalize(() => this.addBusy.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: card => {
          this.toast.success(this.i18n.t('rubricAuthoring.gradingKey.drawer.keyAdded'));
          this.adding.set(false);
          this.cards.reload();
          // The new key is the natural pick: the teacher goes straight to its models.
          this.pickKey(card.id);
        },
        error: (failure: unknown) => this.failAdd(toProviderProblem(failure), failure, false),
      });
  }

  private loadModels(): void {
    const id = this.pickedKey();
    if (!id) {
      return;
    }
    this.modelsLoading.set(true);
    this.modelsFailed.set(false);
    this.providers
      .testExisting(MINE_SCOPE, id, { quiet: true })
      .pipe(
        finalize(() => this.modelsLoading.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: result => this.discovered.set(result.models),
        // A key that does not answer still offers the models it already registered.
        error: () => {
          this.discovered.set([]);
          this.modelsFailed.set(true);
        },
      });
  }

  private loadTerms(): void {
    this.termsLoading.set(true);
    this.termsFailed.set(false);
    this.accepted.set(false);
    this.models
      .personalKeyTerms()
      .pipe(
        finalize(() => this.termsLoading.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: terms => this.terms.set(terms),
        error: () => this.termsFailed.set(true),
      });
  }

  private fail(failure: unknown): void {
    const code = failure instanceof ApiError ? failure.code : null;
    if (code === REPLACE_REQUIRED) {
      this.replaceNeeded.set(true);
      return;
    }
    if (code === TERMS_REQUIRED) {
      // The terms changed while the drawer was open: they must be read again.
      this.problem.set(this.i18n.t('rubricAuthoring.gradingKey.errors.termsChanged'));
      this.loadTerms();
      return;
    }
    if (code === NOT_ALLOWED) {
      // The list changed under the teacher: pick again among the models that are still admitted.
      this.problem.set(this.i18n.t('rubricAuthoring.gradingKey.errors.notAllowed'));
      this.admitted.reload();
      this.pickedModel.set('');
      this.step.set(2);
      return;
    }
    const status = toProviderProblem(failure).status;
    this.problem.set(
      status === 0 || status >= 500
        ? this.i18n.t('admin.llm.common.unavailable')
        : userErrorMessage(
            failure,
            this.i18n,
            this.i18n.t('rubricAuthoring.gradingKey.errors.generic'),
          ),
    );
  }

  private failAdd(problem: ProviderProblem, failure: unknown, testing: boolean): void {
    if (problem.error === 'credential_duplicated') {
      const field = problem.field === 'baseUrl' ? 'baseUrl' : 'displayName';
      this.addFieldErrors.set({
        [field]: this.i18n.t(
          field === 'baseUrl'
            ? 'admin.llm.providers.errors.duplicatedUrl'
            : 'admin.llm.providers.errors.duplicatedName',
        ),
      });
      return;
    }
    if (problem.status === 422 || testing) {
      this.addTest.set({
        status: 'error',
        message: this.i18n.t(
          problem.status === 422
            ? 'admin.llm.providers.errors.rejectedShort'
            : 'admin.llm.providers.errors.unreachableShort',
        ),
      });
    }
    this.addError.set(
      problem.status === 422
        ? {
            title: this.i18n.t('admin.llm.providers.errors.rejectedTitle'),
            body: this.i18n.t('admin.llm.providers.errors.rejectedBody'),
          }
        : {
            title: this.i18n.t('admin.llm.common.failedTitle'),
            body: userErrorMessage(failure, this.i18n, this.i18n.t('admin.llm.common.unexpected')),
          },
    );
  }

  private reset(): void {
    this.step.set(1);
    this.pickedKey.set(null);
    this.discovered.set(null);
    this.pickedModel.set('');
    this.terms.set(null);
    this.accepted.set(false);
    this.problem.set(null);
    this.replaceNeeded.set(false);
    this.adding.set(false);
  }
}

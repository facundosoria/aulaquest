import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  HostListener,
  OnDestroy,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDrawer,
  GenericEmptyState,
  GenericIcon,
  GenericSegmentedOption,
  GenericSkeleton,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { errorStatus } from '../../../../../../core/http';
import { I18nPort } from '../../../../../../core/i18n';
import { TPipe } from '../../../../../../core/i18n/t.pipe';

import { LeaveConfirmable } from '../../../../../../core/guards/unsaved-changes.guard';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import { AssistantUsageBudgetRequest } from '../../../data-access/assistant-usage-budget.models';
import {
  AssistantUsageBudgetService,
  AssistantUsageBudgetWriteError,
} from '../../../data-access/assistant-usage-budget.service';
import { AssistantUsageBudgetSectionComponent } from '../../../ui/assistant-usage-budget-section/assistant-usage-budget-section.component';
import { languageDefinition } from '../../../data-access/language-registry';
import {
  COMPOSITION_EVALUATION_PATH,
  COMPOSITION_PATH,
} from '../../../data-access/component-add.wire';
import { WorkspaceFileDto } from '../../../data-access/practical-challenges.models';
import { AutoGradingStore } from '../../data-access/auto-grading.store';
import { TestCard } from '../../data-access/cards/test-card.model';
import {
  compileGradingYaml,
  compileRetiredIdsYaml,
  compileSuitesYaml,
} from '../../data-access/compile/compile-grading-yaml';
import {
  GradingYamlParseError,
  patchGradingExecution,
  patchGradingRetiredIds,
  patchGradingSuites,
} from '../../data-access/grading-yaml.util';
import { syncSuiteToComponent } from '../../data-access/suite-to-component';
import { COMPONENT_TESTS_ROOT } from '../../data-access/test-tree/test-tree-from-files';
import { errorsForTarget } from '../../data-access/validation/field-error-map';
import {
  ExecutionServerErrorField,
  ServerFieldError,
} from '../../data-access/validation/grading-validation.models';
import { serverErrorsText } from '../../data-access/validation/server-error-text';
import { ExecutionLimitsFormComponent } from '../../ui/execution-limits-form/execution-limits-form.component';
import {
  sameTestsScope,
  TestsScope,
} from '../../data-access/execution-target/execution-target.models';
import { ExecutionTargetKind } from '../../data-access/execution-target/execution-target.models';
import { ExecutionTargetStore } from '../../data-access/execution-target/execution-target.store';
import { ValidationErrorsComponent } from '../../ui/validation-errors/validation-errors.component';
import {
  CardErrorSummary,
  GradingYamlPanelComponent,
  TargetChangeSummary,
} from '../../ui/grading-yaml-panel/grading-yaml-panel.component';
import { SaveBarComponent } from '../../ui/save-bar/save-bar.component';
import { TestCardsSectionComponent } from '../test-cards-section/test-cards-section.component';

/** Unique id of each page's "Ejecución" heading, so the card can be labelled by it. */
let nextPageId = 0;

const TARGET_KINDS: readonly ExecutionTargetKind[] = ['JENKINS', 'GITHUB_ACTIONS'];

/**
 * Container page for the "Ejecución y límites" step of practical challenge authoring (HU-8.1, HU-8.3, E6).
 *
 * Coordinates loading and error states from `AutoGradingStore` and passes domain data
 * down to the presentational `ExecutionLimitsFormComponent`, test cards section,
 * YAML side drawer panel, and the fixed bottom save bar.
 */
@Component({
  selector: 'app-auto-grading-page',
  standalone: true,
  imports: [
    AssistantUsageBudgetSectionComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDrawer,
    GenericEmptyState,
    GenericIcon,
    GenericSkeleton,
    GenericTitle,
    ExecutionLimitsFormComponent,
    GradingYamlPanelComponent,
    HelpHintComponent,
    OverlayFocusDirective,
    SaveBarComponent,
    TestCardsSectionComponent,
    TPipe,
    ValidationErrorsComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './auto-grading-page.component.html',
  styleUrl: './auto-grading-page.component.css',
})
export class AutoGradingPageComponent implements OnDestroy, LeaveConfirmable {
  readonly store = inject(AutoGradingStore);
  readonly executionTarget = inject(ExecutionTargetStore);
  private readonly i18n = inject(I18nPort);
  protected readonly titleId = `auto-grading-page-${nextPageId++}-title`;

  readonly challengeId = input<string | null>(null);
  readonly languageCode = input('JAVA');
  /** Language whose rules the card selectors validate: Java names, or the Vitest paths and titles. */
  readonly selectorLanguage = computed(() => languageDefinition(this.languageCode()));
  /**
   * Whether the draft carries a composition. Its components bring their own tests, in their own
   * dialect, so the cards are offered even when the challenge language authors tests as files.
   */
  readonly hasComposition = computed(() =>
    this.testFiles().some(file => file.path === COMPOSITION_PATH),
  );
  /** The cards are offered for every language with a grading profile, or for a composition. */
  readonly showsTestCards = computed(
    () => this.selectorLanguage().gradingProfile !== null || this.hasComposition(),
  );
  readonly gradingYaml = input<string | null>(null);
  /**
   * `tests/grading.yml` as the branch already has it committed, or null when the challenge
   * has no grading file yet. The "Ver YAML y cambios" panel compares the working copy
   * against it; with null, the panel explains that there is nothing to compare against.
   */
  readonly publishedGradingYaml = input<string | null>(null);
  /** Working copy of the template files; the tests section reads its test classes from them. */
  readonly testFiles = input<readonly WorkspaceFileDto[]>([]);
  /** Repository and path of the tests of the challenge; without it there is no target to pick. */
  readonly testsScope = input<TestsScope | null>(null);
  readonly gradingYamlChange = output<string>();

  /**
   * The teacher pressed Guardar: the editor saves the whole draft (this screen has just written its
   * YAML into it) and answers with `done(true)` or `done(false)`. Only a successful answer makes the
   * screen read "Guardado".
   */
  readonly saveRequested = output<(saved: boolean) => void>();
  /** Embedded in a screen that owns the save bar: the bottom bar would duplicate its actions. */
  readonly showSaveBar = input(true);

  // --- Turn budget of the assistant: a limit of the challenge, saved on its own ---
  private readonly destroyRef = inject(DestroyRef);
  private readonly toast = inject(ToastService);
  private readonly permissions = inject(PermissionsService);
  private readonly budgetService = inject(AssistantUsageBudgetService);
  private readonly budgetSection = viewChild(AssistantUsageBudgetSectionComponent);

  /** The viewer may read and may change the turn budget (rubric read and write). */
  readonly canReadBudget = computed(() => this.permissions.can('readAssistantUsageBudget'));
  readonly canEditBudget = computed(() => this.permissions.can('editAssistantUsageBudget'));

  /** Turn budget of the challenge; read once the challenge has an id and the viewer may read it. */
  protected readonly budget = this.budgetService.budget(() =>
    this.canReadBudget() ? (this.challengeId() ?? undefined) : undefined,
  );

  /** The stored budget, or nothing while it loads or failed. */
  readonly storedBudget = computed(() =>
    this.budget.hasValue() ? this.budget.value() : undefined,
  );

  /** HTTP status of a failed budget read (403, 404), or null. */
  readonly budgetErrorStatus = computed(() => {
    const error = this.budget.error();
    return error ? errorStatus(error) : null;
  });

  /** A budget save is in flight. */
  readonly budgetSaving = signal(false);

  protected readonly budgetTitleId = `${this.titleId}-budget`;

  /** The teacher changed the budget in its card and has not saved it yet. */
  readonly budgetDirty = computed(() => !!this.budgetSection()?.dirty());

  /** Save stays off while the value is invalid or a save is in flight. */
  readonly budgetSaveDisabled = computed(() => !this.budgetSection()?.canSave());

  /** The stored budget and the one in the card, as "sin límite → 20 turnos". */
  readonly budgetChangeText = computed(() => {
    this.i18n.lang();
    const pending = this.budgetSection()?.pendingTurns();
    return this.i18n.t('assistantUsageBudget.bar.change', {
      from: this.turnsText(this.storedBudget()?.maxTurns ?? null),
      to:
        pending === undefined
          ? this.i18n.t('assistantUsageBudget.bar.invalid')
          : this.turnsText(pending),
    });
  });

  /** What the save bar of the budget says: the change, or that it is being saved. */
  readonly budgetBarText = computed(() => {
    this.i18n.lang();
    return this.budgetSaving()
      ? this.i18n.t('assistantUsageBudget.saving')
      : this.i18n.t('assistantUsageBudget.bar.text', { change: this.budgetChangeText() });
  });

  /** Why the budget could not be read: title and explanation, and whether a retry can help. */
  readonly budgetLoadError = computed(() => {
    this.i18n.lang();
    if (!this.budget.error()) return null;
    const status = this.budgetErrorStatus();
    const key =
      status === 403 ? 'loadForbidden' : status === 404 ? 'loadNotFound' : ('load' as const);
    return {
      title: this.i18n.t(`assistantUsageBudget.errors.${key}`),
      body: this.i18n.t(`assistantUsageBudget.errors.${key}Body`),
      retry: key === 'load',
    };
  });

  /**
   * The budget holds an unsaved value or a save in flight. It has its own Save, apart from the
   * grading.yml one, so it holds back leaving the page without marking the YAML as changed.
   */
  readonly budgetPending = computed(() => this.budgetSaving() || this.budgetDirty());

  /** Parse error the last limits patch hit, or `null` when it applied. */
  readonly patchError = signal<GradingYamlParseError | null>(null);
  /** CI chosen in the form, saved with the rest when the teacher presses Guardar. */
  readonly draftTarget = signal('');
  /** The CI the form shows: the one picked and not saved yet, else the one jobs go to now. */
  readonly selectedTarget = computed(
    () => this.draftTarget() || (this.executionTarget.effectiveKind() ?? ''),
  );
  /** The two CIs a challenge can run on; one is disabled when no active target runs on it. */
  readonly targetOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    if (this.executionTarget.availableTargets().length === 0) {
      return [];
    }
    const locked = this.executionTarget.locked();
    return TARGET_KINDS.map(kind => ({
      value: kind,
      label: this.i18n.t(`autoGrading.target.kind.${kind}`),
      disabled: locked || this.executionTarget.targetOfKind(kind) === null,
    }));
  });
  /**
   * CI the jobs go to, for the summary: the one picked in the form while it is open, else the
   * effective one; null until the assignment is loaded. Shows the CI kind (Jenkins, GitHub Actions)
   * and not the registered target's name, which the backend may decorate (e.g. "(default)").
   */
  readonly targetSummary = computed(() => {
    this.i18n.lang();
    const effective = this.executionTarget.effectiveTarget();
    if (effective === null) {
      return null;
    }
    const draft = this.draftTarget();
    const picked =
      draft === '' ? null : this.executionTarget.targetOfKind(draft as ExecutionTargetKind);
    return this.i18n.t(`autoGrading.target.kind.${(picked ?? effective).kind}`);
  });
  readonly targetLockedReason = computed(() =>
    this.executionTarget.locked() ? this.i18n.t('autoGrading.target.locked') : '',
  );
  readonly targetError = computed(() => {
    switch (this.executionTarget.saveStatus()) {
      case 'failed':
        return this.i18n.t('autoGrading.target.saveFailed');
      case 'locked':
        return this.i18n.t('autoGrading.target.locked');
      case 'unavailable':
        return this.i18n.t('autoGrading.target.unavailable');
      default:
        return '';
    }
  });
  /** The profiles loaded and the grading.yml can be edited: the card shows the figures and actions. */
  readonly executionReady = computed(
    () =>
      this.store.profilesStatus() === 'loaded' &&
      !this.isYamlInvalid() &&
      this.store.profiles().length > 0,
  );
  readonly yamlDrawerOpen = signal(false);
  readonly selectedProfile = computed(
    () => this.store.profiles().find(p => p.id === this.store.selectedProfileId()) ?? null,
  );
  readonly timeoutMax = computed(() => this.selectedProfile()?.limits.maxTimeoutSec ?? null);
  readonly memoryMax = computed(() => this.selectedProfile()?.limits.maxMemoryMb ?? null);
  readonly timeoutMin = computed(() => this.selectedProfile()?.limits.minTimeoutSec ?? null);
  readonly memoryMin = computed(() => this.selectedProfile()?.limits.minMemoryMb ?? null);
  readonly selectedProfileName = computed(
    () =>
      this.store.profiles().find(p => p.id === this.store.selectedProfileId())?.displayName ?? null,
  );
  readonly isYamlInvalid = computed(() => this.store.yamlInvalid() || this.patchError() !== null);
  /**
   * What the invalid-YAML callout says: the line of the first syntax error when it has one, the
   * generic text otherwise. Never the parser message, which is English and technical.
   */
  readonly invalidYamlText = computed(() => {
    this.i18n.lang();
    const patchError = this.patchError();
    const line = patchError ? patchError.line : this.store.yamlErrorLine();
    return line === null
      ? this.i18n.t('autoGrading.invalidYamlDescription')
      : this.i18n.t('autoGrading.invalidYamlAtLine', { line });
  });

  /** Sandbox errors of each control of section 1 (HU-8.3-T9). */
  readonly executionErrors = computed(() => {
    const errors = this.store.validation().errors;
    const of = (field: ExecutionServerErrorField): ServerFieldError[] =>
      errorsForTarget(errors, { kind: 'execution', field });
    return {
      profile: of('profile'),
      timeoutSec: of('timeoutSec'),
      memoryMb: of('memoryMb'),
    };
  });

  /** The same errors as text, for the controls of the limits form. */
  readonly executionErrorTexts = computed(() => {
    this.i18n.lang();
    const { profile, timeoutSec, memoryMb } = this.executionErrors();
    return {
      profile: serverErrorsText(this.i18n, profile),
      timeoutSec: serverErrorsText(this.i18n, timeoutSec),
      memoryMb: serverErrorsText(this.i18n, memoryMb),
    };
  });

  private lastEmittedYaml: string | null = null;

  /** Last text handed to the Sandbox validation, so a change of the map inputs alone revalidates once. */
  private lastValidatedText: string | null = null;

  /**
   * The files the suite map is derived from: the evaluation and the hidden tests of the components.
   * Compared by path and content, so editing any other file of the draft does not revalidate.
   */
  private readonly suiteMapInputs = computed(
    () =>
      this.testFiles().filter(
        file =>
          file.path === COMPOSITION_EVALUATION_PATH || file.path.startsWith(COMPONENT_TESTS_ROOT),
      ),
    { equal: sameFiles },
  );

  /** True when the store is already loading this scope, or holds its loaded assignment. */
  /**
   * True only while the targets are requested with nothing to show yet. A reload (of the challenge,
   * or the one after a save) keeps the loaded targets on screen instead of flashing the spinner.
   */
  readonly targetsFirstLoad = computed(
    () => this.executionTarget.status() === 'loading' && this.executionTarget.assignment() === null,
  );

  private targetsCover(scope: TestsScope): boolean {
    const { status, assignment } = this.executionTarget;
    if (status() === 'loading') return true;
    return status() === 'loaded' && sameTestsScope(assignment(), scope);
  }
  /**
   * Suites last read from or written to `gradingYaml`. A card change that leaves them equal (for
   * example collapsing a card) is not written back.
   */
  private writtenSuites: string | null = null;

  // --- E6: Save Bar, Unsaved Changes, Scroll and Notifications State ---
  readonly isSaving = signal(false);
  readonly justSaved = signal(false);
  readonly showToTop = signal(false);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private scroller: HTMLElement | null = null;
  private stopListening: (() => void) | null = null;
  /**
   * Compiled YAML of what is saved: captured once the profiles load (so a fresh page reads "Sin
   * cambios") and renewed on every save. `null` until then, so nothing is dirty before the load.
   */
  private readonly savedYaml = signal<string | null>(null);
  /**
   * Whether the load raised a saved limit to the profile minimum: what is saved then differs from
   * the baseline compiled after the load, so the page keeps a pending change until it is saved.
   */
  private readonly limitsRaisedOnLoad = signal(false);

  /** Whether working copy has unsaved changes. */
  readonly isDirty = computed(() => {
    if (this.limitsRaisedOnLoad()) {
      return true;
    }
    const saved = this.savedYaml();
    if (saved !== null && this.store.compiledYaml().trim() !== saved.trim()) {
      return true;
    }
    return this.targetPending();
  });

  /**
   * Whether the CI chosen in "Profile and limits" differs from the one jobs go to now. It is sent
   * with the page Save, together with the grading.yml, never on its own.
   */
  readonly targetPending = computed(() => {
    const draft = this.draftTarget();
    return draft !== '' && draft !== (this.executionTarget.effectiveKind() ?? '');
  });

  /**
   * The text the YAML drawer shows and compares: the one the Save writes, with the comments and the
   * keys the form does not edit (like `image`), not the canonical compiled file.
   */
  readonly yamlToShow = computed(() => this.yamlToSave());

  /** Summary of card validation errors for yaml panel and save blocker. */
  readonly cardErrorsSummary = computed<readonly CardErrorSummary[]>(() => {
    this.i18n.lang();
    const cards = this.store.cards();
    const errorsByUid = this.store.cardErrors();
    const result: CardErrorSummary[] = [];

    for (const card of cards) {
      const errors = errorsByUid[card.uid];
      if (errors && Object.keys(errors).length > 0) {
        const firstKey = Object.keys(errors)[0];
        const rule = errors[firstKey as keyof typeof errors];
        let errorMsg = this.i18n.t('autoGrading.cards.errors.generic');
        if (firstKey === 'name') {
          errorMsg = this.i18n.t('autoGrading.cards.errors.nameRequired');
        } else if (firstKey === 'id') {
          if (rule === 'duplicate') {
            errorMsg = this.i18n.t('autoGrading.cards.errors.idDuplicate');
          } else if (rule === 'tooLong') {
            errorMsg = this.i18n.t('autoGrading.cards.errors.idTooLong');
          } else if (rule === 'format') {
            errorMsg = this.i18n.t('autoGrading.cards.errors.idFormat');
          } else if (rule === 'trailingDot') {
            errorMsg = this.i18n.t('autoGrading.cards.errors.idTrailingDot');
          } else if (rule === 'retired') {
            errorMsg = this.i18n.t('autoGrading.cards.errors.idRetired');
          } else {
            errorMsg = this.i18n.t('autoGrading.cards.errors.idRequired');
          }
        } else if (firstKey === 'points') {
          if (rule === 'min') {
            errorMsg = this.i18n.t('autoGrading.cards.errors.pointsMin');
          } else {
            errorMsg = this.i18n.t('autoGrading.cards.errors.pointsRequired');
          }
        } else if (firstKey === 'scoring') {
          errorMsg = this.i18n.t('autoGrading.cards.errors.scoringRequired');
        } else if (firstKey === 'typeId') {
          errorMsg = this.i18n.t('autoGrading.cards.errors.typeUnavailable');
        }
        result.push({
          name:
            card.name.trim() ||
            this.i18n.t('autoGrading.cards.defaultName', {
              n: result.length + 1,
            }),
          error: errorMsg,
        });
      }
    }
    return result;
  });

  /**
   * Why the page cannot save when the card summary lists nothing: derived from saveBlocker
   * (the single source of truth of the page), excluding only card errors and empty cards which
   * the panel handles separately with cardErrors and cardsCount.
   */
  readonly yamlBlockedReason = computed<string | null>(() => {
    this.i18n.lang();
    if (this.store.cards().length === 0 || this.cardErrorsSummary().length > 0) {
      return null;
    }
    const blocker = this.saveBlocker();
    if (blocker === null || blocker.key === 'errors' || blocker.key === 'empty') {
      return null;
    }
    return blocker.text;
  });

  /** Execution target diff notice for YAML panel. */
  readonly targetChange = computed<TargetChangeSummary | null>(() => {
    this.i18n.lang();
    const effective = this.executionTarget.effectiveKind();
    const draft = this.draftTarget();
    if (draft && effective && draft !== effective) {
      return {
        from: this.i18n.t(`autoGrading.target.kind.${effective}`),
        to: this.i18n.t(`autoGrading.target.kind.${draft}`),
      };
    }
    return null;
  });

  private readonly limitsForm = viewChild(ExecutionLimitsFormComponent);

  /** True while the limits form shows an invalid custom ("Otro") limit; the form is the only source. */
  readonly customLimitInvalid = computed(() => this.limitsForm()?.customLimitInvalid() ?? false);

  /** Save blocker key and human-readable explanation when saving cannot proceed. */
  readonly saveBlocker = computed<{
    key: 'errors' | 'empty' | 'unsupported' | 'profile' | 'limits' | 'store';
    text: string;
  } | null>(() => {
    this.i18n.lang();
    if (this.isYamlInvalid() || this.store.suitesUnsupported()) {
      return {
        key: 'unsupported',
        text: this.i18n.t('autoGrading.saveDisabled.yamlInvalid'),
      };
    }
    if (!this.store.selectedProfileId()) {
      return {
        key: 'profile',
        text: this.i18n.t('autoGrading.saveDisabled.needsProfile'),
      };
    }
    if (this.customLimitInvalid()) {
      return {
        key: 'limits',
        text: this.i18n.t('autoGrading.saveDisabled.invalidLimits'),
      };
    }
    const errorsCount = this.cardErrorsSummary().length;
    if (errorsCount > 0) {
      return {
        key: 'errors',
        text:
          errorsCount === 1
            ? this.i18n.t('autoGrading.saveBar.blockedErrorsOne')
            : this.i18n.t('autoGrading.saveBar.blockedErrorsMany', {
                count: errorsCount,
              }),
      };
    }
    if (this.store.cards().length === 0) {
      return {
        key: 'empty',
        text: this.i18n.t('autoGrading.saveBar.blockedEmpty'),
      };
    }
    // The store refuses the save on rules the checks above do not see (a test without its class
    // or methods, a Sandbox validation that failed): say it instead of a silent "Ready to save".
    if (!this.store.canSaveGradingConfig()) {
      return {
        key: 'store',
        text:
          this.store.saveDisabledReason() ?? this.i18n.t('autoGrading.saveBar.blockedErrorsOne'),
      };
    }
    return null;
  });

  /** Save bar status category. */
  readonly saveBarStatus = computed<'none' | 'saving' | 'saved' | 'ready' | 'blocked'>(() => {
    if (this.isSaving()) {
      return 'saving';
    }
    if (!this.isDirty()) {
      return this.justSaved() ? 'saved' : 'none';
    }
    if (this.saveBlocker() !== null) {
      return 'blocked';
    }
    return 'ready';
  });

  constructor() {
    let previousId: string | null | undefined = undefined;

    effect(() => {
      const currentId = this.challengeId();
      if (previousId !== undefined && currentId === previousId) {
        return;
      }
      previousId = currentId;
      untracked(() => {
        this.patchError.set(null);
        this.savedYaml.set(null);
        this.limitsRaisedOnLoad.set(false);
        this.store.reset();
        this.store.setLanguage(this.languageCode());
        this.applyGradingYaml(this.gradingYaml());
        this.store.loadProfiles();
      });
    });

    let previousYaml: string | null | undefined = undefined;
    effect(() => {
      const yaml = this.gradingYaml();
      if (previousYaml === undefined) {
        previousYaml = yaml;
        // The text the tab opens with is validated too, so the Sandbox line is there from the start.
        if (yaml !== null) {
          untracked(() => this.validate(yaml));
        }
        return;
      }
      if (yaml !== previousYaml) {
        previousYaml = yaml;
        this.patchError.set(null);
        // The echo of our own emit is consumed once, so a later return to that text reloads.
        const isEcho = yaml === this.lastEmittedYaml;
        this.lastEmittedYaml = null;
        if (!isEcho) {
          untracked(() => {
            this.applyGradingYaml(yaml);
          });
        }
        // Read-only: the Sandbox validation of the current text never rewrites it (HU-8.3-T9).
        untracked(() => this.validate(yaml));
      }
    });

    // The suite map also depends on the hidden tests and the evaluation: moving a test or selecting
    // another component without touching grading.yml must revalidate with the new map. Declared after
    // the effect above, which already validates when the text and the files change together.
    let suiteMapInputsSeen = false;
    effect(() => {
      this.suiteMapInputs();
      if (!suiteMapInputsSeen) {
        suiteMapInputsSeen = true;
        return;
      }
      untracked(() => {
        const yaml = this.gradingYaml();
        if (yaml !== null && this.validatedText(yaml) !== this.lastValidatedText) {
          this.validate(yaml);
        }
      });
    });

    effect(() => {
      const cards = this.store.cards();
      // Also when only the retired ids change: a save can retire the id of a card edited meanwhile.
      this.store.retiredIds();
      untracked(() => this.emitCards(cards));
    });

    effect(() => {
      const scope = this.testsScope();
      // The host loads the targets early; this only reloads when the scope is not already covered.
      untracked(() => {
        if (scope === null) this.executionTarget.reset();
        else if (!this.targetsCover(scope)) this.executionTarget.load(scope);
      });
    });

    // The saved baseline is the canonical YAML the store compiles right after the profiles load.
    effect(() => {
      if (this.store.profilesStatus() === 'loaded' && this.savedYaml() === null) {
        const compiled = this.store.compiledYaml();
        untracked(() => {
          this.savedYaml.set(compiled);
          this.limitsRaisedOnLoad.set(this.store.limitsRaised());
        });
      }
    });

    afterNextRender(() => this.listenToScroller());

    // Reset justSaved whenever unsaved changes are introduced
    effect(() => {
      if (this.isDirty()) {
        untracked(() => this.justSaved.set(false));
      }
    });
  }

  ngOnDestroy(): void {
    this.stopListening?.();
    this.patchError.set(null);
    this.store.reset();
  }

  /** Shows the "back to top" button once the container has scrolled past 500px. */
  updateToTop(scrollTop: number): void {
    this.showToTop.set(scrollTop >= 500);
  }

  /**
   * Listens to the nearest scrolling ancestor: the page lives in a tab panel with its own scroll,
   * so the window never scrolls and a window listener would never fire.
   */
  listenToScroller(): void {
    this.stopListening?.();
    const scroller = this.findScroller();
    if (scroller === null) {
      return;
    }
    const onScroll = (): void => this.updateToTop(scroller.scrollTop);
    scroller.addEventListener('scroll', onScroll, { passive: true });
    this.scroller = scroller;
    this.stopListening = (): void => scroller.removeEventListener('scroll', onScroll);
  }

  private findScroller(): HTMLElement | null {
    let element = this.host.nativeElement.parentElement;
    while (element !== null) {
      const { overflowY } = getComputedStyle(element);
      if (overflowY === 'auto' || overflowY === 'scroll') {
        return element;
      }
      element = element.parentElement;
    }
    return null;
  }

  @HostListener('window:beforeunload', ['$event'])
  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (this.isDirty() || this.budgetPending()) {
      event.preventDefault();
      event.returnValue = true;
    }
  }

  /**
   * Saves the turn budget of the assistant; attempts already open keep the budget they froze.
   * @param request the new budget
   */
  saveBudget(request: AssistantUsageBudgetRequest): void {
    const challengeId = this.challengeId();
    if (this.budgetSaving() || !challengeId) return;
    this.budgetSaving.set(true);
    this.budgetService
      .save(challengeId, request)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: saved => {
          this.budgetSaving.set(false);
          this.budget.set(saved);
          this.toast.success(this.i18n.t('assistantUsageBudget.saved'));
        },
        error: (failure: unknown) => {
          this.budgetSaving.set(false);
          const status = failure instanceof AssistantUsageBudgetWriteError ? failure.status : 0;
          const key =
            status === 403
              ? 'assistantUsageBudget.errors.forbidden'
              : status === 404
                ? 'assistantUsageBudget.errors.notFound'
                : 'assistantUsageBudget.errors.save';
          this.toast.error(this.i18n.t(key));
        },
      });
  }

  /** Puts the stored budget back in its card, dropping the change. */
  cancelBudgetChange(): void {
    this.budgetSection()?.reset();
  }

  /** Saves the budget the card holds. */
  saveBudgetChange(): void {
    const form = this.budgetSection();
    if (form?.canSave()) this.saveBudget(form.request());
  }

  /**
   * A budget in words: "sin límite", "1 turno" or "20 turnos".
   * @param turns the turns of an attempt, `null` for unlimited
   * @returns the text
   */
  private turnsText(turns: number | null): string {
    if (turns === null) return this.i18n.t('assistantUsageBudget.bar.unlimited');
    return turns === 1
      ? this.i18n.t('assistantUsageBudget.bar.turnsOne')
      : this.i18n.t('assistantUsageBudget.bar.turns', { count: turns });
  }

  scrollToTop(): void {
    this.scroller?.scrollTo({ top: 0, behavior: 'smooth' });
  }

  /** Records the CI the teacher picked in the form. */
  onTargetChange(value: string): void {
    this.draftTarget.set(value);
  }

  /**
   * Handles save action from the bottom save bar.
   * If blocked, triggers explanation and navigation to the error.
   */
  onSave(): void {
    if (this.isSaving()) {
      return;
    }
    const blocker = this.saveBlocker();
    if (blocker !== null) {
      this.onBlockedSave();
      return;
    }
    this.isSaving.set(true);
    this.applyTarget(
      () => {
        const compiled = this.yamlToSave();
        // What the page compares against is the canonical YAML of the form at this moment, not the
        // patched text that is written: a file with comments or `image` never equals the compiled one.
        const baseline = this.store.compiledYaml();
        const sentIds = this.store.cards().map(card => card.id);
        this.lastEmittedYaml = compiled;
        this.gradingYamlChange.emit(compiled);
        this.saveRequested.emit(saved => {
          this.isSaving.set(false);
          if (saved) {
            // What was sent is the base to retire ids from, also for cards added this session.
            this.store.markSaved(sentIds);
            this.savedYaml.set(baseline);
            this.limitsRaisedOnLoad.set(false);
            this.justSaved.set(true);
          }
        });
      },
      // The CI could not be assigned: its error is shown, and nothing else is sent.
      () => this.isSaving.set(false),
    );
  }

  /**
   * Closes the YAML drawer and scrolls/focuses the element blocking the save.
   */
  onYamlReview(): void {
    this.yamlDrawerOpen.set(false);
    this.onBlockedSave();
  }

  /**
   * Explains why saving is blocked and focuses/scrolls to the appropriate element.
   */
  onBlockedSave(): void {
    const blocker = this.saveBlocker();
    if (!blocker) {
      return;
    }
    if (blocker.key === 'errors') {
      this.reviewFirstError();
    } else if (blocker.key === 'store') {
      this.reviewFirstError();
    } else if (blocker.key === 'limits') {
      if (typeof document !== 'undefined') {
        const field = document.querySelector<HTMLElement>(
          'app-execution-limits-form [aria-invalid="true"]',
        );
        field?.scrollIntoView({ behavior: 'smooth', block: 'center' });
        field?.focus();
      }
    } else if (blocker.key === 'empty') {
      if (typeof document !== 'undefined') {
        const section = document.querySelector<HTMLElement>('app-test-cards-section');
        section?.scrollIntoView({ behavior: 'smooth', block: 'center' });
      }
    }
  }

  /**
   * Closes the YAML drawer if open, marks all controls touched in store,
   * and focuses the first invalid element in DOM.
   */
  reviewFirstError(): void {
    this.yamlDrawerOpen.set(false);
    this.store.markAllTouched();
    if (typeof document !== 'undefined') {
      setTimeout(() => {
        const firstInvalid = document.querySelector<HTMLElement>(
          'app-test-cards-section generic-input:not([error=""])[error] input, ' +
            'app-test-cards-section generic-select:not([error=""])[error] button, ' +
            'app-test-cards-section generic-select:not([error=""])[error] select, ' +
            'app-test-cards-section [aria-invalid="true"], ' +
            'app-test-cards-section .is-invalid',
        );
        if (firstInvalid) {
          firstInvalid.scrollIntoView({ behavior: 'smooth', block: 'center' });
          firstInvalid.focus();
        } else {
          const section = document.querySelector<HTMLElement>('app-test-cards-section');
          section?.scrollIntoView({ behavior: 'smooth', block: 'center' });
        }
      }, 50);
    }
  }

  /**
   * Saves the CI chosen in the form when it differs from the one jobs go to now.
   * @param onSettled runs once there is nothing left to save, right away when nothing changed
   * @param onFailed runs when the CI could not be assigned
   */
  private applyTarget(onSettled: () => void, onFailed: () => void): void {
    const scope = this.testsScope();
    if (scope === null || !this.targetPending()) {
      onSettled();
      return;
    }
    const target = this.executionTarget.targetOfKind(this.draftTarget() as ExecutionTargetKind);
    if (target === null) {
      onFailed();
      return;
    }
    // Choosing the CI of the default target goes back to the default instead of pinning it.
    this.executionTarget.assign(scope, target.isDefault ? null : target.id, saved => {
      if (saved) onSettled();
      else onFailed();
    });
  }

  /**
   * Header save path of this tab when the challenge editor owns the single action bar: settles
   * the CI choice first and tells the caller whether the rest of the save may go out.
   * @param settled true when nothing else was pending or the choice was saved, false when it failed
   */
  applyPendingTarget(settled: (saved: boolean) => void): void {
    this.applyTarget(
      () => settled(true),
      () => settled(false),
    );
  }

  onProfileChange(profileId: string): void {
    this.store.clearServerErrors({ kind: 'execution', field: 'profile' });
    const previous = this.store.selectedProfileId();
    this.store.selectProfile(profileId);
    this.emitPatch(() => {
      if (previous) {
        this.store.selectProfile(previous);
      }
    });
  }

  onTimeoutChange(timeoutSec: number): void {
    this.store.clearServerErrors({ kind: 'execution', field: 'timeoutSec' });
    const previous = this.store.timeoutSec();
    this.store.setTimeoutSec(timeoutSec);
    this.emitPatch(() => {
      if (previous !== null) {
        this.store.setTimeoutSec(previous);
      }
    });
  }

  onMemoryChange(memoryMb: number): void {
    this.store.clearServerErrors({ kind: 'execution', field: 'memoryMb' });
    const previous = this.store.memoryMb();
    this.store.setMemoryMb(memoryMb);
    this.emitPatch(() => {
      if (previous !== null) {
        this.store.setMemoryMb(previous);
      }
    });
  }

  /**
   * The text to save: the current file with the execution, the suites and the retired ids written
   * into it, so comments, order and keys the form does not edit (like `image`) stay. A file that
   * does not exist or cannot be patched is compiled whole.
   * @returns the `grading.yml` text
   */
  private yamlToSave(): string {
    const current = this.gradingYaml();
    if (current === null || current.trim() === '') {
      return this.store.compiledYaml();
    }
    try {
      const profile = this.store.selectedProfileId();
      const timeoutSec = this.store.timeoutSec();
      const memoryMb = this.store.memoryMb();
      const withExecution =
        profile && timeoutSec !== null && memoryMb !== null
          ? patchGradingExecution(current, { profile, timeoutSec, memoryMb })
          : current;
      return patchCardsAndRetiredIds(withExecution, this.store.cards(), this.store.retiredIds());
    } catch (error) {
      if (error instanceof GradingYamlParseError) {
        return this.store.compiledYaml();
      }
      throw error;
    }
  }

  /**
   * The text the Sandbox validates: the file with the suite map the backend derives when it saves,
   * so a composed challenge is judged as it will be stored (a Vitest suite of a frontend under a
   * Java profile is read with its own syntax only when the map names it). Never rewrites the draft.
   * @param yaml the current `grading.yml` text
   * @returns the text to validate
   */
  /**
   * Hands the text with its derived map to the Sandbox validation and remembers it.
   * @param yaml the current `grading.yml` text
   */
  private validate(yaml: string | null): void {
    const text = this.validatedText(yaml);
    this.lastValidatedText = text;
    this.store.gradingYamlChanged(text);
  }

  private validatedText(yaml: string | null): string | null {
    return yaml === null ? null : syncSuiteToComponent(yaml, untracked(this.testFiles));
  }

  private applyGradingYaml(yaml: string | null): void {
    this.store.applyGradingYaml(yaml);
    this.writtenSuites = suitesOf(this.store.cards(), this.store.retiredIds());
  }

  /**
   * Writes the cards to `gradingYaml`: only its `suites` when the file exists, the whole compiled file
   * otherwise. The compiler stays the single place that writes a suite. Skipped when their suites
   * did not change (cards just loaded, a collapsed card), before a profile is selected, and when the
   * file is invalid or not editable as cards, so opening the tab never marks the template as modified.
   * @param cards current cards of the store
   */
  private emitCards(cards: readonly TestCard[]): void {
    const profileId = this.store.selectedProfileId();
    const retiredIds = this.store.retiredIds();
    const suites = suitesOf(cards, retiredIds);
    if (suites === this.writtenSuites || this.isYamlInvalid() || this.store.suitesUnsupported()) {
      return;
    }
    const current = this.gradingYaml();
    let compiled: string;
    if (current !== null && current.trim() !== '') {
      // A composed challenge keeps its suite map in step with the cards: the Sandbox refuses a map
      // that misses a new suite or names a removed one.
      compiled = syncSuiteToComponent(
        patchCardsAndRetiredIds(current, cards, retiredIds),
        this.testFiles(),
      );
    } else if (profileId) {
      compiled = compileGradingYaml({
        profileId,
        timeoutSec: this.store.timeoutSec(),
        memoryMb: this.store.memoryMb(),
        cards,
        retiredIds,
      });
    } else {
      // Compiling a new file needs a profile; patching an existing one does not.
      return;
    }
    if (compiled === current) {
      return;
    }
    this.writtenSuites = suites;
    this.lastEmittedYaml = compiled;
    this.gradingYamlChange.emit(compiled);
  }

  private emitPatch(revert: () => void): void {
    const profile = this.store.selectedProfileId();
    const timeoutSec = this.store.timeoutSec();
    const memoryMb = this.store.memoryMb();
    if (!profile || timeoutSec === null || memoryMb === null) {
      return;
    }
    const currentYaml = this.gradingYaml();
    try {
      const patched = patchGradingExecution(currentYaml, {
        profile,
        timeoutSec,
        memoryMb,
      });
      this.lastEmittedYaml = patched;
      this.patchError.set(null);
      this.gradingYamlChange.emit(patched);
    } catch (error) {
      if (error instanceof GradingYamlParseError) {
        revert();
        this.patchError.set(error);
        return;
      }
      throw error;
    }
  }

  /**
   * Prevents navigation when there are unsaved changes (HU-8.3-T13 & E6).
   */
  canLeave(_targetUrl?: string): boolean {
    return !this.isDirty() && !this.budgetPending();
  }
}

/**
 * The fields of the cards and the retired ids that `grading.yml` stores, in card order; client-only
 * state is left out.
 * @param cards cards of the store
 * @param retiredIds ids that cannot be reused
 * @returns a comparable text of what the file keeps of them
 */
function sameFiles(left: readonly WorkspaceFileDto[], right: readonly WorkspaceFileDto[]): boolean {
  return (
    left.length === right.length &&
    left.every((file, i) => file.path === right[i].path && file.content === right[i].content)
  );
}

function suitesOf(cards: readonly TestCard[], retiredIds: readonly string[]): string {
  return JSON.stringify([
    retiredIds,
    cards.map(card => [
      card.typeId,
      card.name,
      card.id,
      card.points,
      card.scoring,
      card.visibility,
      card.className,
      card.methods,
    ]),
  ]);
}

/**
 * Writes the suites and the retired ids into the text of the file and keeps the rest of it.
 * @param text current `grading.yml` text
 * @param cards cards of the store
 * @param retiredIds ids that cannot be reused
 * @returns the patched text
 * @throws GradingYamlParseError when the text is not a valid YAML mapping
 */
function patchCardsAndRetiredIds(
  text: string,
  cards: readonly TestCard[],
  retiredIds: readonly string[],
): string {
  return patchGradingRetiredIds(
    patchGradingSuites(text, compileSuitesYaml(cards)),
    compileRetiredIdsYaml(retiredIds),
  );
}

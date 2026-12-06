import {
  CdkDrag,
  CdkDragDrop,
  CdkDragHandle,
  CdkDropList,
  moveItemInArray,
} from '@angular/cdk/drag-drop';
import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ApplicationRef,
  ElementRef,
  EnvironmentInjector,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  TemplateRef,
  viewChild,
  viewChildren,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';

import {
  type ButtonVariant,
  type GenericSegmentedOption,
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericTextarea,
  GenericDateTimeField,
  GenericSegmented,
  GenericCheckbox,
  GenericDrawer,
  GenericPopover,
  GenericSelect,
  GenericSelectOption,
  GenericStatusIcon,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { errorStatus } from '../../../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { organizationPathPrefix } from '../../../../../../core/organization/organization-route.util';
import type { HelpTopic } from '../../../../../../core/ui/help-hint/help-hint.models';
import { ProviderTestState } from '../../../09-llm-providers/ui/llm-provider-card/llm-provider-card.component';
import { LLM_MODELS_HELP_TOPICS } from '../../help-topics';
import { EvaluatorSlot } from '../../data-access/evaluator-slots';
import {
  FunctionDraft,
  CHAIN_FUNCTIONS,
  CourseFunctionPolicy,
  FunctionMode,
  FunctionPolicy,
  FunctionSpec,
  fitsKind,
  LlmFunction,
  MAX_BACKUPS,
  ModelChoice,
  sameDraft,
  SCHEDULED_MODES,
  tutorProblem,
} from '../../data-access/function-models.models';
import { FunctionModelsService } from '../../data-access/function-models.service';
import { EvaluatorCandidatesComponent } from '../evaluator-candidates/evaluator-candidates.component';
import {
  FunctionChatState,
  LlmChatProbeComponent,
} from '../llm-chat-probe/llm-chat-probe.component';
import { openFunctionPolicyImpactDialog } from '../function-policy-impact-dialog/function-policy-impact-dialog.component';
import { LlmFunctionPolicyComponent, PolicyChangeDecision } from './llm-function-policy.component';
import { cardBadge, PolicyBadge, summarizePolicy } from './llm-function-policy-summary';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';

const FUNCTION_HELP_KEY_MAP: Record<LlmFunction, keyof typeof LLM_MODELS_HELP_TOPICS> = {
  TUTOR: 'tutor',
  MODERATOR: 'moderator',
  EVALUATOR: 'evaluator',
  PRACTICAL_GRADER: 'practicalGrader',
  GENERATOR: 'generator',
  AUTHORING: 'authoring',
  OPEN_ANSWER_GRADER: 'openAnswerGrader',
  AGENT: 'agent',
  CODE_AGENT: 'codeAgent',
  EMBEDDING: 'embedding',
};

/** How a course stands on a function, for the course variant of the card. */
export interface CourseFunctionState {
  readonly source: 'COURSE' | 'GLOBAL';
  readonly policyLabel?: string;
  readonly pending: boolean;
  /** What the course uses today, readable ("Groq · llama-3.3-70b-versatile"). */
  readonly currentLabel: string;
  readonly currentModel?: string | null;
  readonly currentProvider?: string | null;
  readonly currentRef?: string | null;
  /** Who assigned it and when ("Asignado por vos el 16/10/2026"), or empty when GLOBAL. */
  readonly assignedLabel?: string;
  /** Whose personal key answers, when one does; absent when the platform does. */
  readonly keyOwner?: 'mine' | 'other';
  /** How the function stands in the course today ("Disponible"), shown next to its name. */
  readonly status?: string;
  readonly statusTone?: CourseStatusTone;
  /** "Cambia el dd/mm" when the administration scheduled a change. */
  readonly change?: string;
  /** Why it stands so, what is scheduled, the teacher's key and the backup, under the model. */
  readonly notes?: readonly CourseStatusNote[];
}

export type CourseStatusTone = 'success' | 'gold' | 'danger' | 'neutral' | 'primary';

/** One line under the model of a course card; `part` names it for tests and styles. */
export interface CourseStatusNote {
  readonly part: string;
  readonly text: string;
}

/** The platform evaluator: the one in use and the candidate waiting for calibration. */
export interface EvaluatorState {
  readonly activeModel?: string | null;
  readonly activeProvider?: string | null;
  readonly activeRef?: string | null;
  readonly activeLabel: string | null;
  readonly candidateId: string | null;
  readonly candidateLabel: string | null;
}

/** Clones a draft so staged snapshots stay isolated from later slot edits. */
function cloneDraft(draft: FunctionDraft): FunctionDraft {
  return { principal: draft.principal, backups: [...draft.backups] };
}

/**
 * One AI function card: concise overview on the card, opening a GenericDrawer on click
 * where the user can pick models, test them, and manage backups.
 */
@Component({
  selector: 'app-llm-function-card',
  imports: [
    CdkDrag,
    CdkDragHandle,
    CdkDropList,
    EvaluatorCandidatesComponent,
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericTextarea,
    GenericDateTimeField,
    GenericSegmented,
    GenericCheckbox,
    GenericDrawer,
    GenericPopover,
    GenericSelect,
    GenericStatusIcon,
    NgTemplateOutlet,
    OverlayFocusDirective,
    LlmChatProbeComponent,
    LlmFunctionPolicyComponent,
    TPipe,
    CoursePickerComponent,
  ],
  templateUrl: './llm-function-card.component.html',
  styleUrl: './llm-function-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmFunctionCardComponent {
  private readonly i18n = inject(I18nPort);
  /**
   * The models page under the organization the router is on: a link without `/o/<org>` is
   * redirected, and the redirect rebuilds the panel and aborts its requests.
   */
  protected readonly modelsPath = `${organizationPathPrefix(inject(Router).url)}/admin/llm/models`;
  private readonly destroyRef = inject(DestroyRef);
  private readonly models = inject(FunctionModelsService);
  private readonly courseCatalog = inject(AdminCourseCatalogService);
  private readonly loadCourseCatalog = effect(() => {
    if (this.showPolicy() && this.drawerOpen()) this.courseCatalog.ensureLoaded();
  });
  private readonly environment = inject(EnvironmentInjector);
  private readonly appRef = inject(ApplicationRef);
  private readonly dragHandles = viewChildren('dragHandle', { read: ElementRef });
  /** Handles of the backups in the models drawer of the summary card (the principal has none). */
  private readonly backupHandles = viewChildren('backupHandle', { read: ElementRef });

  readonly spec = input.required<FunctionSpec>();
  readonly scopeKind = input<'global' | 'course' | 'mine'>('global');
  /** Every model of the scope; the card keeps the ones of its kind. */
  readonly choices = input<readonly ModelChoice[]>([]);
  /** What is saved today. */
  readonly saved = input<FunctionDraft>({ principal: null, backups: [] });
  readonly busy = input(false);
  /** The chain is still being read: an empty card is not "unassigned" yet. */
  readonly loading = input(false);
  /** The Code agent row exists but is switched off: saving keeps it off. */
  readonly chainDisabled = input(false);
  readonly tests = input<Readonly<Record<string, ProviderTestState>>>({});
  /** Courses that override this function (platform variant). */
  readonly overrides = input(0);
  readonly evaluator = input<EvaluatorState | null>(null);
  /** Evaluator: the rows of "Candidatos (N de 3)"; null when they cannot be shown. */
  readonly places = input<readonly EvaluatorSlot[] | null>(null);
  /** Evaluator: the three places are taken, so no model can be proposed. */
  readonly placesFull = input(false);
  /** Evaluator: another administrator took the last place while this one was saving. */
  readonly slotRace = input(false);
  readonly course = input<CourseFunctionState | null>(null);
  /** Whether whoever looks may save the function or drop its candidate; otherwise it only reads. */
  readonly editable = input(true);
  readonly linkToFunctionPage = input(false);
  /** Render the model chain in the function page, keeping policy and exceptions in their tabs. */
  readonly inlineModelEditor = input(false);
  /** Function page: show the principal and each backup as read-only lines with an 'Editar modelos' button that opens the drawer. */
  readonly modelSummary = input(false);
  readonly navigatesToFunction = computed(
    () =>
      this.linkToFunctionPage() &&
      this.scopeKind() === 'global' &&
      this.editable() &&
      !this.readOnly(),
  );
  /**
   * Only shows what the function runs with: no selectors, no test, no save. A teacher sees the
   * course AI this way, since only an ADMIN changes the models of a course.
   */
  readonly readOnly = input(false);
  /**
   * Extra content for the drawer of a read-only card (a teacher's personal key for the tutor and
   * the theory generator). When it is set the card offers a link to it.
   */
  readonly drawerExtra = input<TemplateRef<unknown> | null>(null);
  /** Platform agent with a global model that can be removed. */
  readonly canRemoveAgentModel = input(false);
  /**
   * The mode policy of this function (ADR-032), read by the panel. The policy section is shown
   * only on the platform variant, to whoever has `manageAiModels`, and once this is set.
   */
  readonly policy = input<FunctionPolicy | null>(null);
  readonly courseExceptionCourse = signal('');
  readonly selectedCourseException = signal<CourseFunctionPolicy | null>(null);
  readonly removingCourseException = signal<CourseFunctionPolicy | null>(null);
  readonly removalReason = signal('');
  readonly confirmingCourseExceptionRemoval = signal(false);
  readonly removalFailure = signal(false);
  /** A removal got a 409: the next try reads the row again from the reloaded list. */
  private readonly staleRemoval = signal(false);
  readonly removalEffectiveAt = signal('');
  readonly removalChoice = signal<'now' | 'default' | 'scheduled'>('default');
  readonly acknowledgeRemovalDependents = signal(false);
  readonly removalNeedsDate = computed(() =>
    SCHEDULED_MODES.includes(this.policy()?.mode ?? 'ORGANIZATION'),
  );
  readonly removalNeedsAcknowledge = computed(
    () => this.key() === 'MODERATOR' && (this.policy()?.mode ?? 'ORGANIZATION') !== 'ORGANIZATION',
  );
  readonly removalEffectiveOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'now', label: this.i18n.t('admin.llm.policy.effectiveAt.now') },
    { value: 'default', label: this.i18n.t('admin.llm.policy.effectiveAt.default') },
    { value: 'scheduled', label: this.i18n.t('admin.llm.policy.effectiveAt.scheduled') },
  ]);
  readonly courseExceptions = this.models.coursePoliciesResource(
    () => this.key(),
    () => this.drawerOpen() && this.showPolicy(),
  );
  readonly availableExceptionCourses = computed(() => {
    const excluded = new Set(
      (this.courseExceptions.hasValue() ? this.courseExceptions.value() : []).map(
        item => item.courseId,
      ),
    );
    if (this.selectedCourseException()) excluded.delete(this.selectedCourseException()!.courseId);
    return this.courseCatalog
      .entries()
      .map(item => item.id)
      .filter(id => !excluded.has(id));
  });
  readonly courseExceptionName = (item: CourseFunctionPolicy): string =>
    item.courseName ??
    this.courseCatalog.entries().find(course => course.id === item.courseId)?.name ??
    this.i18n.t('admin.courseCatalog.unnamed');
  readonly exceptionPolicy = computed<FunctionPolicy | null>(() => {
    const selected = this.selectedCourseException();
    return selected ? { ...selected, isDefault: false } : null;
  });
  readonly courseExceptionBadge = (item: CourseFunctionPolicy): PolicyBadge =>
    cardBadge(summarizePolicy({ ...item, isDefault: false }), this.translate);
  policyDate(value: string): string {
    const date = new Date(value);
    const pad = (part: number): string => String(part).padStart(2, '0');
    return `${pad(date.getDate())}/${pad(date.getMonth() + 1)}`;
  }
  setRemovalChoice(value: string | undefined): void {
    if (value === 'now' || value === 'default' || value === 'scheduled') {
      this.removalChoice.set(value);
    }
  }
  minPolicyDate(): string {
    const date = new Date();
    const pad = (value: number): string => String(value).padStart(2, '0');
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
  }

  chooseExceptionCourse(courseId: string): void {
    this.courseExceptionCourse.set(courseId);
    this.selectedCourseException.set(null);
  }

  editCourseException(item: CourseFunctionPolicy): void {
    this.selectedCourseException.set(item);
    this.courseExceptionCourse.set(item.courseId);
  }

  startRemovingCourseException(item: CourseFunctionPolicy): void {
    this.removingCourseException.set(item);
    this.removalReason.set('');
    this.removalEffectiveAt.set('');
    this.removalChoice.set('default');
    this.acknowledgeRemovalDependents.set(false);
    this.removalFailure.set(false);
  }

  cancelCourseExceptionRemoval(): void {
    this.removingCourseException.set(null);
    this.confirmingCourseExceptionRemoval.set(false);
    this.removalReason.set('');
    this.removalEffectiveAt.set('');
    this.acknowledgeRemovalDependents.set(false);
  }

  addCourseException(): void {
    if (this.courseExceptionCourse()) this.selectedCourseException.set(null);
  }

  saveCourseException(): void {
    this.policyForms()
      .find(form => form.courseId() === this.courseExceptionCourse())
      ?.save();
  }

  toggleCourseExceptionHistory(): void {
    this.policyForms()
      .find(form => form.courseId() === this.courseExceptionCourse())
      ?.toggleHistory();
  }

  onCourseExceptionSaved(saved: FunctionPolicy): void {
    this.courseExceptions.reload();
    this.selectedCourseException.set(null);
    this.courseExceptionCourse.set('');
    this.policyChanged.emit(saved);
  }

  removeCourseException(): void {
    const item = this.staleRemoval() ? this.freshRemoval() : this.removingCourseException();
    const reason = this.removalReason().trim();
    if (!item || !reason) return;
    const effectiveAt = this.removalNeedsDate()
      ? this.removalChoice() === 'now'
        ? new Date().toISOString()
        : this.removalChoice() === 'scheduled' && this.removalEffectiveAt()
          ? new Date(this.removalEffectiveAt()).toISOString()
          : undefined
      : undefined;
    if (this.removalNeedsDate() && this.removalChoice() === 'scheduled' && !effectiveAt) return;
    this.removalFailure.set(false);
    this.models
      .removeCoursePolicy(this.key(), item.courseId, {
        reason,
        version: item.version,
        ...(effectiveAt ? { effectiveAt } : {}),
        ...(this.removalNeedsAcknowledge() && this.acknowledgeRemovalDependents()
          ? { acknowledgeDependents: true }
          : {}),
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.removingCourseException.set(null);
          this.confirmingCourseExceptionRemoval.set(false);
          this.removalReason.set('');
          this.removalEffectiveAt.set('');
          this.acknowledgeRemovalDependents.set(false);
          this.courseExceptions.reload();
        },
        error: (error: unknown) => {
          this.removalFailure.set(true);
          // A stale version (the worker applied the change meanwhile): the list comes again, so
          // the row shows what rules now and the next try sends the version just read.
          if (errorStatus(error) === 409) {
            this.staleRemoval.set(true);
            this.courseExceptions.reload();
          }
        },
      });
  }

  /**
   * After a 409, the row as the reloaded list shows it: the confirmed version is only replaced
   * by one read after the conflict, never by a background reload. Null while the list is still
   * loading; a row that is already gone closes the dialog instead of failing again.
   */
  private freshRemoval(): CourseFunctionPolicy | null {
    const item = this.removingCourseException();
    if (!item || this.courseExceptions.isLoading() || !this.courseExceptions.hasValue()) {
      return null;
    }
    this.staleRemoval.set(false);
    const fresh = this.courseExceptions.value().find(entry => entry.courseId === item.courseId);
    if (!fresh) {
      this.removalFailure.set(false);
      this.removingCourseException.set(null);
      return null;
    }
    this.removingCourseException.set(fresh);
    return fresh;
  }
  /** The open administrator chat of this function, or null when it is closed. */
  readonly chat = input<FunctionChatState | null>(null);

  /** Cards or list: in a list the card is one row. */
  readonly layout = input<'card' | 'row'>('card');
  /** Whether the card shows its drag handle (the panel lets the person reorder the cards). */
  readonly sortable = input(false);
  /** The handle was used with the keyboard: the panel moves the card one place. */
  readonly moveRequested = output<-1 | 1>();

  /** A policy was saved or its scheduled change cancelled: the panel keeps the new one. */
  readonly policyChanged = output<FunctionPolicy>();

  readonly saveRequested = output<FunctionDraft>();
  readonly testRequested = output<string>();
  /** The keys the person can ask for the models they offer but have not registered. */
  /** "Probar en chat" of a saved or picked model. */
  readonly chatRequested = output<string>();
  readonly chatSent = output<string>();
  /** The function whose chat ended, so only that conversation is dropped. */
  readonly chatClosed = output<LlmFunction>();
  readonly resetRequested = output<void>();
  /** The end of a save of the inline editor: `true` once the model is stored, `false` if it failed. */
  readonly modelSaved = output<boolean>();
  readonly dropCandidate = output<string>();
  readonly goToCalibration = output<void>();

  readonly maxBackups = MAX_BACKUPS;
  /** `saved` by value: a new object with the same models must not reset the draft. */
  private readonly savedValue = computed(() => this.saved(), { equal: sameDraft });
  readonly draft = linkedSignal<FunctionDraft>(() => this.savedValue());
  /** Baseline draft when the summary drawer opened: `saved` until Aplicar stages a newer one. */
  private readonly stagedDraft = linkedSignal<FunctionDraft>(() => this.savedValue());
  /** Course variant: the teacher opened the selectors of an inherited function. */
  readonly customizing = signal(false);
  readonly drawerOpen = signal(false);
  /** The "discard the unsaved changes?" question is open. */
  readonly confirmingDiscard = signal(false);
  readonly helpOpen = signal(false);
  readonly pipelineHelpOpen = signal(false);
  readonly saving = signal(false);
  /** The policy is being saved: the model waits for it (the policy goes first). */
  readonly policySaving = signal(false);
  /** The policy section of the drawer: its form is read and saved from here. */
  readonly policyForm = viewChild(LlmFunctionPolicyComponent);
  readonly policyForms = viewChildren(LlmFunctionPolicyComponent);

  /**
   * The only point the impact dialog plugs into: asked before a policy is saved.
   *
   * @param fn the function being changed
   * @param mode the mode it moves to
   * @returns whether to save, and whether the admin acknowledged the dependent functions
   */
  readonly confirmChange = (
    fn: LlmFunction,
    mode: FunctionMode,
    courseId?: string,
  ): Observable<PolicyChangeDecision> =>
    openFunctionPolicyImpactDialog(
      { function: fn, mode, ...(courseId ? { courseId } : {}) },
      this.environment,
      this.appRef,
    );

  readonly key = computed(() => this.spec().key);
  /** Tutor and Code agent: principal plus failover backups. */
  readonly hasChain = computed(() => CHAIN_FUNCTIONS.includes(this.key()));
  /** Summary card on the function page: Tutor and Code agent show principal + backups and open the drawer. */
  readonly showModelSummary = computed(
    () => this.modelSummary() && !this.inlineModelEditor() && this.hasChain(),
  );
  readonly isEvaluator = computed(() => this.key() === 'EVALUATOR');
  readonly isEmbedding = computed(() => this.key() === 'EMBEDDING');
  readonly isCourse = computed(() => this.scopeKind() === 'course');
  /** Platform variant with a policy to show; the section hides itself without `manageAiModels`. */
  readonly showPolicy = computed(
    () => !this.isCourse() && !this.readOnly() && this.policy() !== null,
  );
  readonly name = computed(() => this.i18n.t(`admin.llm.functions.${this.key()}.name`));
  readonly description = computed(() =>
    this.i18n.t(`admin.llm.functions.${this.key()}.description`),
  );
  readonly drawerSubtitle = computed(() =>
    this.showModelSummary()
      ? this.i18n.t('admin.llm.functionPage.modelsDrawer.subtitle')
      : this.description(),
  );

  readonly helpTopic = computed<HelpTopic>(() => {
    const helpKey = FUNCTION_HELP_KEY_MAP[this.key()];
    return LLM_MODELS_HELP_TOPICS[helpKey];
  });

  readonly principalModelInfo = computed(() => {
    const ref = this.draft().principal;
    if (!ref) {
      return null;
    }
    const choice = this.choices().find(c => c.ref === ref);
    if (choice) {
      return { provider: choice.providerName, model: choice.modelId };
    }
    const [provider, model] = ref.split('|');
    return { provider: provider ?? '', model: model ?? ref };
  });

  readonly evaluatorModelInfo = computed(() => {
    const ev = this.evaluator();
    if (!ev?.activeModel) {
      return null;
    }
    return { model: ev.activeModel, provider: ev.activeProvider ?? '' };
  });

  readonly courseModelInfo = computed(() => {
    const c = this.course();
    if (!c?.currentModel) {
      return null;
    }
    return { model: c.currentModel, provider: c.currentProvider ?? '' };
  });

  readonly backupCount = computed(() => {
    return this.draft().backups.filter((b): b is string => !!b).length;
  });

  /** Platform evaluator with a candidate: no selector until it is calibrated or dropped. */
  readonly hasCandidate = computed(() => this.isEvaluator() && !!this.evaluator()?.candidateId);

  /**
   * Platform evaluator with the three places taken: a model cannot be proposed (the back would
   * refuse it), so the selector and "Guardar" wait until a candidate is discarded.
   */
  readonly proposalBlocked = computed(
    () => this.isEvaluator() && !this.isCourse() && !this.readOnly() && this.placesFull(),
  );

  /** The course variant shows the selectors once personalized or while personalizing. */
  readonly showSelectors = computed(() => {
    if (this.readOnly() || this.hasCandidate()) {
      return false;
    }
    return !this.isCourse() || this.course()?.source === 'COURSE' || this.customizing();
  });

  readonly dirty = computed(() => !sameDraft(this.draft(), this.savedValue()));
  /** Whether the draft in the summary drawer changed since it opened. */
  readonly drawerDraftChanged = computed(() => !sameDraft(this.draft(), this.stagedDraft()));

  /** The policy form has a change that is not stored yet. */
  readonly policyDirty = computed(() => this.policyForm()?.dirty() ?? false);
  /** Either the model or the policy has a change: the drawer asks before it closes. */
  readonly hasChanges = computed(() => this.dirty() || this.policyDirty());
  /** The one Save of the drawer: the policy first, then the model. */
  readonly canSave = computed(
    () =>
      this.hasChanges() &&
      !this.busy() &&
      !this.loading() &&
      !this.proposalBlocked() &&
      !this.saving() &&
      !this.policySaving() &&
      !(this.dirty() && this.problem() !== null),
  );

  /** The stored policy, read as a summary for the card line and the drawer status. */
  /** What the model editor changes, as `before → after` lines for the review of the page. */
  readonly modelChanges = computed(() => {
    const none = this.i18n.t('admin.llm.functions.changes.none');
    const nameOf = (ref: string | null | undefined): string => {
      if (!ref) {
        return none;
      }
      const choice = this.choices().find(c => c.ref === ref);
      return choice ? this.label(choice) : ref;
    };
    const draft = this.draft();
    const saved = this.savedValue();
    const changes: { label: string; before: string; after: string }[] = [];
    if (draft.principal !== saved.principal) {
      changes.push({
        label: this.i18n.t('admin.llm.functions.changes.principal'),
        before: nameOf(saved.principal),
        after: nameOf(draft.principal),
      });
    }
    const slots = Math.max(draft.backups.length, saved.backups.length);
    for (let index = 0; index < slots; index++) {
      if ((draft.backups[index] ?? null) !== (saved.backups[index] ?? null)) {
        changes.push({
          label: this.i18n.t('admin.llm.functions.changes.backup', { n: index + 1 }),
          before: nameOf(saved.backups[index]),
          after: nameOf(draft.backups[index]),
        });
      }
    }
    return changes;
  });

  readonly policySummary = computed(() => summarizePolicy(this.policy()));
  private readonly translate = (key: string, params?: Record<string, string | number>): string =>
    this.i18n.t(key, params);
  /** The card line: the mode, the fallback and the cap, with the scheduled change as a chip. */
  readonly policyBadge = computed<PolicyBadge>(() => {
    const summary = this.policySummary();
    // Without an organization model the fallback cannot happen: the card says "sin respaldo".
    const blocked = !this.activeModelRef();
    return cardBadge(
      blocked ? { ...summary, fallback: false, cap: null } : summary,
      this.translate,
    );
  });
  /** The history button sits on the title, for whoever manages the policy. */
  readonly showHistoryButton = computed(
    () => this.showPolicy() && !!this.policyForm()?.canManage(),
  );

  readonly problem = computed(() => {
    const draft = this.draft();
    if (!draft.principal) {
      return 'missing';
    }
    return this.hasChain() ? tutorProblem(draft, this.choices()) : null;
  });

  readonly principalDisplayLabel = computed(() => {
    const ref = this.draft().principal;
    if (!ref) {
      return this.i18n.t('admin.llm.functions.noModelAssigned');
    }
    const choice = this.choices().find(c => c.ref === ref);
    return choice ? this.label(choice) : ref;
  });

  backupDisplayLabel(index: number): string {
    const ref = this.draft().backups[index];
    if (!ref) {
      return this.i18n.t('admin.llm.functions.noBackupAssigned');
    }
    const choice = this.choices().find(c => c.ref === ref);
    return choice ? this.label(choice) : ref;
  }

  readonly options = computed<GenericSelectOption[]>(() => {
    const kind = this.spec().kind;
    const fn = this.spec().key;
    const isRecommended = (choice: ModelChoice): number =>
      choice.recommendedFor.includes(fn) ? 0 : 1;
    return (
      this.choices()
        .filter(choice => fitsKind(choice, kind))
        // Recommended models first; the stable sort keeps the provider order inside each group.
        .sort((a, b) => isRecommended(a) - isRecommended(b))
        .map(choice => {
          const recommended = this.i18n.t('admin.llm.functions.recommended');
          return {
            value: choice.ref,
            label: this.label(choice),
            disabled: false,
            // A text badge with its own accessible name, not only a color or the star.
            ...(isRecommended(choice) === 0
              ? {
                  badge: {
                    label: `☆ ${recommended}`,
                    tone: 'primary' as const,
                    ariaLabel: recommended,
                  },
                }
              : {}),
          };
        })
    );
  });

  readonly status = computed<{ tone: 'success' | 'gold' | 'primary'; text: string }>(() => {
    if (this.dirty()) {
      return { tone: 'primary', text: this.i18n.t('admin.llm.functions.unsaved') };
    }
    const course = this.course();
    if (course?.pending) {
      return { tone: 'gold', text: this.i18n.t('admin.llm.functions.pendingCalibration') };
    }
    if (this.hasCandidate()) {
      return { tone: 'gold', text: this.i18n.t('admin.llm.functions.candidatePending') };
    }
    return { tone: 'success', text: this.i18n.t('admin.llm.functions.active') };
  });

  readonly saveLabel = computed(() => {
    if (this.busy() || this.policySaving()) {
      return this.i18n.t('admin.llm.functions.saving');
    }
    return this.i18n.t(
      this.isEmbedding() ? 'admin.llm.functions.saveReindex' : 'admin.llm.functions.save',
    );
  });

  optionsFor(picked: string | null): GenericSelectOption[] {
    return this.options().map(option =>
      option.value === picked ? { ...option, badge: undefined } : option,
    );
  }

  /** Labels of the selectors: principal, then "Respaldo N". */
  readonly slots = computed(() => {
    const draft = this.draft();
    const first = this.hasChain()
      ? 'admin.llm.functions.principal'
      : this.isEvaluator() && !this.isCourse()
        ? 'admin.llm.functions.changeTo'
        : 'admin.llm.functions.model';
    return [
      {
        index: 0,
        label: this.i18n.t(first),
        ref: draft.principal,
        removable: false,
        options: this.optionsFor(draft.principal),
      },
      ...draft.backups.map((ref, i) => ({
        index: i + 1,
        label: this.i18n.t('admin.llm.functions.backup', { n: i + 1 }),
        ref,
        removable: true,
        options: this.optionsFor(ref),
      })),
    ];
  });

  /** The Code agent without a model is disabled; it never falls back to the Tutor's. */
  readonly unassignedKey = computed(() =>
    this.key() === 'AGENT'
      ? 'admin.llm.functions.AGENT.unassigned'
      : this.key() === 'CODE_AGENT'
        ? 'admin.llm.functions.CODE_AGENT.unassigned'
        : 'admin.llm.functions.noModelAssigned',
  );

  /** A course card without a model: the Code agent says it is disabled, the rest say none. */
  readonly noCourseModelKey = computed(() =>
    this.key() === 'CODE_AGENT' || this.key() === 'AGENT'
      ? this.unassignedKey()
      : 'admin.llm.functions.none',
  );

  readonly pickedRef = computed(() => this.draft().principal);

  /**
   * The platform evaluator keeps no draft of its own (picking one proposes a candidate), so its
   * model in use is what the select shows until another one is picked.
   */
  private readonly inUseRef = computed(() =>
    this.isEvaluator() && !this.isCourse() ? (this.evaluator()?.activeRef ?? null) : null,
  );

  /** What the model select shows: the pick, or the model in use; empty only with none assigned. */
  readonly selectValue = computed(() => this.pickedRef() ?? this.inUseRef());

  /** Shown only when there is no model to show: it says why, never a bare "pick a model". */
  readonly selectPlaceholder = computed(() => this.i18n.t('admin.llm.functions.noModelPick'));

  readonly activeModelLabel = computed(() => {
    if (this.isCourse()) {
      const current = this.course()?.currentLabel;
      if (current) {
        return current;
      }
      return this.i18n.t(this.noCourseModelKey());
    }
    if (this.isEvaluator()) {
      const active = this.evaluator()?.activeLabel;
      if (active) {
        return active;
      }
      return this.i18n.t('admin.llm.functions.none');
    }
    const ref = this.saved().principal;
    if (!ref) {
      return this.i18n.t(this.unassignedKey());
    }
    const choice = this.choices().find(c => c.ref === ref);
    return choice ? this.label(choice) : ref;
  });

  readonly activeModelRef = computed(() => {
    if (this.isCourse()) {
      return this.course()?.currentRef ?? null;
    }
    if (this.isEvaluator()) {
      return this.evaluator()?.activeRef ?? null;
    }
    return this.saved().principal ?? null;
  });

  constructor() {
    effect(() => {
      const saved = this.savedValue();
      if (this.saving() && sameDraft(this.draft(), saved)) {
        this.saving.set(false);
        this.modelSaved.emit(true);
        // Saving closes the drawer without going through closeDrawer(): the chat must end too,
        // or its stream would keep running for a panel that is no longer shown.
        this.endChat();
        this.drawerOpen.set(false);
      }
    });

    effect(() => {
      if (this.saving() && !this.busy() && this.dirty()) {
        this.saving.set(false);
        this.modelSaved.emit(false);
      }
    });
  }

  /**
   * @param choice a model
   * @returns "Groq · llama-3.3-70b-versatile", with its origin in a course
   */
  // TODO(ui-kit#105): group the options by provider once GenericSelect supports option groups.
  label(choice: ModelChoice): string {
    const base =
      choice.origin === 'platform' && this.isCourse()
        ? `${this.i18n.t('admin.llm.functions.originPlatform')} · ${choice.modelId}`
        : `${choice.providerName} · ${choice.modelId}`;
    return this.isCourse() && choice.origin === 'course'
      ? `${this.i18n.t('admin.llm.functions.originCourse')} · ${base}`
      : base;
  }

  /**
   * @param ref selector value
   * @returns test badge text and tone, if the model was tested
   */
  testOf(ref: string | null): ProviderTestState | null {
    return ref ? (this.tests()[ref] ?? null) : null;
  }

  /**
   * @param result a finished test
   * @returns its badge text
   */
  testText(result: ProviderTestState): string {
    if (result.status === 'ok') {
      return this.i18n.t('admin.llm.common.testOk', { ms: result.latencyMs });
    }
    return result.status === 'error' ? result.message : '';
  }

  testButtonVariant(ref: string | null): ButtonVariant {
    const result = this.testOf(ref);
    if (!result) {
      return 'secondary';
    }
    if (result.status === 'ok') {
      return 'success';
    }
    if (result.status === 'error') {
      return 'danger';
    }
    return 'secondary';
  }

  /**
   * @param index 0 for the principal, N for backup N
   * @param ref picked model, or empty
   */
  pick(index: number, ref: string): void {
    // Picking the model that is already in use is not a candidate: the draft stays clean.
    const value = ref && !(index === 0 && ref === this.inUseRef()) ? ref : null;
    this.draft.update(draft =>
      index === 0
        ? { ...draft, principal: value }
        : {
            ...draft,
            backups: draft.backups.map((backup, i) => (i === index - 1 ? value : backup)),
          },
    );
  }

  addBackup(): void {
    this.draft.update(draft =>
      draft.backups.length >= MAX_BACKUPS ? draft : { ...draft, backups: [...draft.backups, null] },
    );
  }

  /**
   * Keyboard alternative to dragging a card.
   *
   * @param event the arrow key
   * @param offset -1 to move the card earlier, 1 later
   */
  onMoveKey(event: Event, offset: -1 | 1): void {
    event.preventDefault();
    this.moveRequested.emit(offset);
  }

  /** @param index backup number (1 or 2) */
  removeBackup(index: number): void {
    this.draft.update(draft => ({
      ...draft,
      backups: draft.backups.filter((_, i) => i !== index - 1),
    }));
  }

  /** The chain can be reordered while there are two models or more and nothing is saving. */
  readonly canReorder = computed(() => this.slots().length > 1 && !this.busy() && !this.saving());

  /**
   * Moves a model along the chain: the one on top is the principal, the next ones the backups in
   * order. The labels stay with the position, so a model dragged up becomes "Principal".
   *
   * @param from its position now (0 = principal)
   * @param to its new position
   */
  reorder(from: number, to: number): void {
    const draft = this.draft();
    const chain = [draft.principal, ...draft.backups];
    if (from === to || to < 0 || to >= chain.length) {
      return;
    }
    moveItemInArray(chain, from, to);
    this.draft.set({ principal: chain[0], backups: chain.slice(1) });
  }

  /** @param event a model dropped in the chain */
  dropSlot(event: CdkDragDrop<unknown>): void {
    this.reorder(event.previousIndex, event.currentIndex);
  }

  /**
   * Keyboard alternative to dragging: arrow up or down on the handle moves the model one place
   * and keeps the focus on it.
   *
   * @param event the arrow key
   * @param index its position now
   * @param offset -1 to move it up, 1 down
   */
  moveWithKeyboard(event: Event, index: number, offset: -1 | 1): void {
    event.preventDefault();
    const target = index + offset;
    this.reorder(index, target);
    // The slots are tracked by position, so the handle of the target place is already there.
    // Focusing it now (not after the next render) keeps a quick second arrow on the moved model.
    (this.dragHandles()[target]?.nativeElement as HTMLElement | undefined)?.focus();
  }

  /** @param event a backup dropped among the backups of the models drawer (summary card) */
  dropBackup(event: CdkDragDrop<unknown>): void {
    this.reorder(event.previousIndex + 1, event.currentIndex + 1);
  }

  /**
   * Keyboard alternative to dragging a backup of the models drawer: it never moves into the
   * principal place.
   *
   * @param event the arrow key
   * @param index its position in the chain now (1 = first backup)
   * @param offset -1 to move it up, 1 down
   */
  moveBackupWithKeyboard(event: Event, index: number, offset: -1 | 1): void {
    event.preventDefault();
    const target = index + offset;
    if (target < 1) {
      return;
    }
    this.reorder(index, target);
    (this.backupHandles()[target - 1]?.nativeElement as HTMLElement | undefined)?.focus();
  }

  private chatTrigger: HTMLElement | null = null;

  openDrawer(): void {
    if (this.showModelSummary()) {
      this.stagedDraft.set(cloneDraft(this.draft()));
    }
    this.drawerOpen.set(true);
  }

  /**
   * Opens the test chat of a model and remembers the button that opened it, so closing the chat
   * can give the keyboard back to that button instead of dropping the focus on the page.
   *
   * @param event the click that asked for the chat
   * @param ref selector value of the model
   */
  openChat(event: Event, ref: string): void {
    // The click bubbles from the kit's native button: that is the element that can take the focus.
    const button = event.target instanceof Element ? event.target.closest('button') : null;
    this.chatTrigger = button instanceof HTMLElement ? button : null;
    this.chatRequested.emit(ref);
  }

  /** Closes the inline chat and returns the focus to its trigger, without closing the drawer. */
  closeChat(): void {
    this.endChat();
    // Only here: with the drawer closing, the focus belongs to the overlay that is going away.
    this.chatTrigger?.focus();
    this.chatTrigger = null;
  }

  /**
   * The drawer's X, Esc and backdrop, and "Descartar": closes it, or asks first when it holds
   * changes that were not saved, so they are never dropped without a word.
   */
  requestClose(): void {
    if (this.inlineModelEditor()) {
      if (!this.busy() && !this.saving() && this.hasChanges()) {
        this.confirmingDiscard.set(true);
      } else {
        this.discard();
      }
      return;
    }
    const dirtyInDrawer = this.showModelSummary() ? this.drawerDraftChanged() : this.hasChanges();
    if (!this.busy() && !this.saving() && !this.policySaving() && dirtyInDrawer) {
      // The kit drawer closes itself on X, Esc and the backdrop: it stays for the question.
      this.drawerOpen.set(true);
      this.confirmingDiscard.set(true);
      return;
    }
    this.closeDrawer();
  }

  /** "Descartar" in the question: the changes go and the drawer closes. */
  confirmDiscard(): void {
    this.confirmingDiscard.set(false);
    this.closeDrawer();
  }

  /** Back to the drawer, with the changes kept. */
  keepEditing(): void {
    this.confirmingDiscard.set(false);
  }

  closeDrawer(): void {
    // While a save is in flight the drawer can refuse to close: the conversation must outlive the
    // attempt, or an answer still arriving would vanish from a panel that is still on screen.
    if (this.busy() || this.saving()) {
      if (!this.drawerOpen()) {
        // It closed anyway, so there is nothing left to show: the stream stops with it.
        this.endChat();
        this.chatTrigger = null;
      }
      return;
    }
    this.endChat();
    // The drawer is going away: the trigger cannot take the focus back.
    this.chatTrigger = null;
    if (this.showModelSummary()) {
      this.draft.set(cloneDraft(this.stagedDraft()));
      this.policyForm()?.resetForm();
    } else {
      this.discard();
    }
    this.drawerOpen.set(false);
  }

  /** Ends the inline chat: the container drops the conversation and its stream. */
  private endChat(): void {
    if (this.chat()) {
      this.chatClosed.emit(this.key());
    }
  }

  discard(): void {
    const saved = this.savedValue();
    this.draft.set(cloneDraft(saved));
    this.stagedDraft.set(cloneDraft(saved));
    this.customizing.set(false);
    this.policyForm()?.resetForm();
  }

  /**
   * The drawer's one Save. A changed policy goes first: its impact dialog may refuse, and then the
   * model waits. The model is saved (`saveRequested`) once the policy is stored, if it changed too.
   */
  save(): boolean {
    if (!this.canSave()) {
      return false;
    }
    const form = this.policyForm();
    if (this.policyDirty() && form) {
      this.policySaving.set(true);
      form.save();
      return true;
    }
    this.saving.set(true);
    this.saveRequested.emit(this.draft());
    return true;
  }

  /**
   * The end of the policy save: `saved` is false when the policy was not stored, which keeps the
   * drawer open with its changes. Otherwise the model goes next, or the drawer closes when only the
   * policy changed.
   *
   * @param saved whether the policy was stored
   */
  onPolicySaveDone(saved: boolean): void {
    this.policySaving.set(false);
    if (!saved) {
      return;
    }
    if (this.dirty() && !this.problem()) {
      this.saving.set(true);
      this.saveRequested.emit(this.draft());
      return;
    }
    this.closeDrawer();
  }

  personalize(): void {
    this.customizing.set(true);
  }
}

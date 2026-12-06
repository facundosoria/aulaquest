import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DestroyRef } from '@angular/core';
import { map, Observable, of, switchMap } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDateTimeField,
  GenericIcon,
  GenericIconName,
  GenericInput,
  GenericOptionCard,
  GenericOptionCards,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
  GenericStatusIcon,
  GenericSwitch,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import {
  errorCodeMessage,
  errorStatus,
  userErrorMessage,
} from '../../../../../../core/http/user-error-message';
import { I18nPort, TOrPipe, TPipe } from '../../../../../../core/i18n';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import {
  DEFAULT_AI_HOLD_HOURS,
  DEFAULT_MODE_DELAY_DAYS,
  FALLBACK_CAP_PERIODS,
  fallbackCapOf,
  FallbackCapPeriod,
  modesOf,
  FunctionMode,
  FunctionPolicy,
  FunctionPolicyChange,
  LlmFunction,
  SCHEDULED_MODES,
} from '../../data-access/function-models.models';
import { FunctionModelsService } from '../../data-access/function-models.service';

/** What the impact dialog answers before a policy is saved. */
export interface PolicyChangeDecision {
  readonly confirmed: boolean;
  readonly acknowledgeDependents: boolean;
}

/** The single point the impact dialog (F4) plugs into. */
export type PolicyChangeConfirmer = (
  fn: LlmFunction,
  mode: FunctionMode,
  courseId?: string,
  courseIds?: readonly string[],
) => Observable<PolicyChangeDecision>;

/** Hours a job can be held: the back accepts 1..8760. */
const MAX_HOLD_HOURS = 8760;
const MAX_REASON_LENGTH = 500;
type EffectiveChoice = 'default' | 'now' | 'scheduled';

/** What the person has typed in the form, kept across a read that brings a newer policy. */
interface PolicyDraft {
  readonly mode: FunctionMode;
  readonly effectiveChoice: EffectiveChoice;
  readonly scheduledAt: string;
  readonly fallback: string;
  readonly capAmount: string;
  readonly capPeriod: string;
  readonly holdHours: string;
  readonly reason: string;
}

const MODE_ICONS: Record<FunctionMode, GenericIconName> = {
  ORGANIZATION: 'users',
  TEACHER_KEY_ONLY: 'key',
  OFF: 'lock',
};

/** `yyyy-MM-ddTHH:mm` in local time, the format of `generic-date-time-field`. */
function localInputValue(date: Date): string {
  const pad = (n: number): string => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

/**
 * Mode, fallback, cap, retention hours and history of one AI function policy (ADR-032). It lives
 * in the drawer of the function: the drawer's footer saves it, through `save()`, before the model.
 * Only whoever has `manageAiModels` sees it.
 */
@Component({
  selector: 'app-llm-function-policy',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDateTimeField,
    GenericIcon,
    GenericInput,
    GenericOptionCards,
    GenericSegmented,
    GenericSelect,
    GenericStatusIcon,
    GenericSwitch,
    GenericTextarea,
    TOrPipe,
    TPipe,
  ],
  templateUrl: './llm-function-policy.component.html',
  styleUrl: './llm-function-policy.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmFunctionPolicyComponent {
  private readonly i18n = inject(I18nPort);
  private readonly models = inject(FunctionModelsService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly permissions = inject(PermissionsService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly fn = input.required<LlmFunction>();
  /** When set, all policy reads and writes are scoped to this course exception. */
  readonly courseId = input<string | null>(null);
  /** When set, the same rule is applied to all these courses in one atomic request. */
  readonly courseIds = input<readonly string[] | null>(null);
  /** Versions of the selected courses that already have an exception, for the bulk request. */
  readonly versions = input<Readonly<Record<string, number>>>({});
  /** Shows the whole form (reason and date) at once, as in a dialog that only edits a rule. */
  readonly dialogMode = input(false);
  /** Words for a failed save; `null` falls back to the generic message. */
  readonly errorText = input<((error: unknown) => string | null) | null>(null);
  /** The policy as the panel read it; null while it is not loaded. */
  readonly policy = input<FunctionPolicy | null>(null);
  /**
   * Policy to compare against in dialog mode when `policy` is null (e.g. the general rule for a
   * course without an exception or a bulk selection).
   */
  readonly baseline = input<FunctionPolicy | null>(null);
  /**
   * The organization has a saved, enabled model for this function. Without it the fallback has
   * nothing to fall back to: the switch stays off and disabled, and the change sends it off.
   */
  readonly organizationServes = input(true);
  /** Asked before saving; the impact dialog replaces the default, which confirms. */
  readonly confirmChange = input<PolicyChangeConfirmer>(() =>
    of({ confirmed: true, acknowledgeDependents: false }),
  );
  /** The policy after a save or a cancelled change, so the panel keeps it. */
  readonly policyChanged = output<FunctionPolicy>();
  /**
   * The policy on screen is old: a save was refused with a 409 (another version was saved), or
   * cancelling the scheduled change failed, most likely because it already applied. The panel
   * reads the policy again; after a 409 the form keeps what the person typed.
   */
  readonly policyStale = output<void>();
  /**
   * The end of a `save()` asked by the drawer: `true` when the policy is stored, `false` when it
   * was not (invalid, refused in the impact dialog or failed). The drawer saves the model next.
   */
  readonly saveDone = output<boolean>();

  readonly canManage = computed(() => this.permissions.can('manageAiModels'));
  readonly isEmbedding = computed(() => this.fn() === 'EMBEDDING');
  readonly isEvaluator = computed(() => this.fn() === 'EVALUATOR');
  readonly isGenerator = computed(() => this.fn() === 'GENERATOR');
  /** `ai_hold_hours` only acts in the two grading functions (tpi-llm: EvaluatorPolicyHold, PracticalGraderRoutes). */
  readonly holdApplies = computed(() => this.isEvaluator() || this.fn() === 'PRACTICAL_GRADER');

  /** The policy in force: the input until a save or a cancellation returns a newer one. */
  readonly current = linkedSignal<FunctionPolicy | null>(() => this.policy());
  /**
   * Effective policy used as the baseline in dialog mode: the target's own policy when present,
   * otherwise `baseline` (e.g. the general rule for a course without an exception or bulk).
   */
  private readonly effectiveBaseline = computed(
    () => this.current() ?? (this.dialogMode() ? this.baseline() : null),
  );
  /** What is stored, as form values: the form compares against it to know what changed. */
  readonly stored = computed(() => {
    const policy = this.effectiveBaseline();
    return {
      mode: policy?.mode ?? 'ORGANIZATION',
      fallback: (policy?.fallbackToOrganization ?? true) ? 'yes' : 'no',
      cap:
        policy?.fallbackCapUsd === null || policy?.fallbackCapUsd === undefined
          ? ''
          : String(policy.fallbackCapUsd),
      capPeriod: policy?.fallbackCapPeriod ?? 'MONTH',
      hold: String(policy?.aiHoldHours ?? DEFAULT_AI_HOLD_HOURS),
    };
  });
  readonly mode = linkedSignal<FunctionMode>(() => this.stored().mode);
  /**
   * "Now" while the credential stays the one stored: there are no teachers to warn, so a change
   * of the fallback or the cap needs no 7-day wait. A new credential starts on the default date.
   */
  readonly effectiveChoice = linkedSignal<EffectiveChoice>(() => {
    this.current();
    return this.defaultEffectiveChoice();
  });
  readonly scheduledAt = linkedSignal<string>(() => {
    this.current();
    return '';
  });
  readonly fallback = linkedSignal<string>(() => this.stored().fallback);
  readonly capAmount = linkedSignal<string>(() => this.stored().cap);
  readonly capPeriod = linkedSignal<string>(() => this.stored().capPeriod);
  readonly holdHours = linkedSignal<string>(() => this.stored().hold);
  readonly reason = linkedSignal<string>(() => {
    this.current();
    return '';
  });

  readonly submitted = signal(false);
  readonly saving = signal(false);
  readonly cancelling = signal(false);
  readonly confirmingCancel = signal(false);
  readonly historyOpen = signal(false);
  /** Why the last save or cancellation failed, in the person's words. */
  readonly failure = signal<string | null>(null);
  /** What the last successful action did, for the live region. */
  readonly notice = signal<string | null>(null);
  /**
   * The form of a save refused with a 409: someone else changed the policy. The panel reads it
   * again, which resets every field to the new policy; this puts back what the person typed, so
   * they only have to look at the failure and save again. It belongs to the function and the
   * courses it was typed for: a draft of another one is dropped, never shown.
   */
  private keptDraft: { readonly target: string; readonly draft: PolicyDraft } | null = null;
  /** What the form edits: the function, and the course or courses of an exception. */
  private readonly target = computed(() =>
    JSON.stringify([this.fn(), this.courseId(), this.courseIds()]),
  );

  constructor() {
    effect(() => {
      this.current();
      const target = this.target();
      const kept = this.keptDraft;
      if (!kept) return;
      this.keptDraft = null;
      if (kept.target === target) untracked(() => this.restore(kept.draft));
    });
  }

  readonly history = this.models.policyHistoryResource(
    () => this.fn(),
    () => this.historyOpen() && this.canManage(),
    () => this.courseId(),
  );

  readonly scheduledMode = computed(() => SCHEDULED_MODES.includes(this.mode()));
  readonly fallbackApplies = computed(() => this.mode() !== 'OFF');
  /** The fallback and its cap are edited only in teacher-key mode; elsewhere they keep what is stored. */
  readonly fallbackEditable = computed(() => this.mode() === 'TEACHER_KEY_ONLY');
  /**
   * The fallback the form keeps. A scheduled change carries it too: the back applies it together
   * with the mode on the chosen date (OpenAPI 4.132.0), so it is editable with any date.
   */
  readonly formFallback = computed(() => this.fallback());
  /** The fallback cap the form keeps. */
  readonly formCap = computed(() => this.capAmount().trim());
  /** The fallback cap period the form keeps. */
  readonly formCapPeriod = computed(() => this.capPeriod());
  readonly fallbackYes = computed(() => this.formFallback() === 'yes');
  /** In teacher-key mode the fallback needs an organization model to fall back to. */
  readonly fallbackBlocked = computed(() => this.fallbackEditable() && !this.organizationServes());
  /** The fallback as it is shown and sent: off whenever it is blocked. */
  readonly fallbackOn = computed(() => this.fallbackYes() && !this.fallbackBlocked());
  readonly minDateTime = computed(() => localInputValue(new Date()));

  /** Whether the form holds a change that is not stored yet: the drawer's Save depends on it. */
  readonly dirty = computed(() => {
    const stored = this.stored();
    if (this.dialogMode()) {
      return (
        (this.current() === null && (!!this.courseId() || (this.courseIds()?.length ?? 0) > 0)) ||
        this.mode() !== stored.mode ||
        this.limitDirty() ||
        (this.holdApplies() &&
          this.mode() !== 'ORGANIZATION' &&
          this.holdHours().trim() !== stored.hold)
      );
    }
    return (
      this.mode() !== stored.mode ||
      this.limitDirty() ||
      this.holdHours().trim() !== stored.hold ||
      (!!this.courseId() && this.policy() === null)
    );
  });

  /** The spending limit or its fallback differ from what is stored: the summary marks it. */
  readonly limitDirty = computed(() => {
    const stored = this.stored();
    return (
      this.formFallback() !== stored.fallback ||
      this.formCap() !== stored.cap ||
      this.formCapPeriod() !== stored.capPeriod
    );
  });

  /** What the form changes against what is stored, as `before → after` lines for a review. */
  readonly changes = computed(() => {
    const stored = this.stored();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`admin.llm.policy.${key}`, params);
    const yesNo = (value: string): string => t(value === 'yes' ? 'changes.yes' : 'changes.no');
    const cap = (amount: string, period: string): string =>
      amount ? t('changes.capValue', { amount, period: t(`period.${period}`) }) : t('cap.none');
    const lines: { label: string; before: string; after: string }[] = [];
    if (this.mode() !== stored.mode) {
      lines.push({
        label: t('changes.mode'),
        before: this.modeName(stored.mode),
        after: this.modeName(this.mode()),
      });
    }
    if (this.formFallback() !== stored.fallback) {
      lines.push({
        label: t('changes.fallback'),
        before: yesNo(stored.fallback),
        after: yesNo(this.formFallback()),
      });
    }
    if (this.formCap() !== stored.cap || this.formCapPeriod() !== stored.capPeriod) {
      lines.push({
        label: t('changes.cap'),
        before: cap(stored.cap, stored.capPeriod),
        after: cap(this.formCap(), this.formCapPeriod()),
      });
    }
    if (this.holdHours().trim() !== stored.hold) {
      lines.push({
        label: t('changes.hold'),
        before: t('changes.hours', { count: stored.hold }),
        after: t('changes.hours', { count: this.holdHours().trim() }),
      });
    }
    return lines;
  });

  readonly pendingMode = computed(() => {
    const policy = this.current();
    return policy?.pendingMode && policy.pendingEffectiveAt ? policy.pendingMode : null;
  });

  /**
   * The fallback the scheduled change brings, as one line for the pending callout; empty when the
   * change keeps the fallback in force (scheduled before OpenAPI 4.132.0) or the mode has none.
   */
  readonly pendingFallbackLine = computed(() => {
    const policy = this.current();
    if (!this.pendingMode() || policy?.pendingMode !== 'TEACHER_KEY_ONLY') return '';
    const on = policy.pendingFallbackToOrganization;
    if (on === null || on === undefined) return '';
    if (!on) return this.i18n.t('admin.llm.policy.pending.fallbackOff');
    const cap = fallbackCapOf(policy.pendingFallbackCapUsd, policy.pendingFallbackCapPeriod);
    return cap
      ? this.i18n.t('admin.llm.policy.pending.fallbackCapped', {
          amount: cap.amount,
          period: this.i18n.t(`admin.llm.policy.period.${cap.period}`),
        })
      : this.i18n.t('admin.llm.policy.pending.fallbackOn');
  });

  /** The modes this function offers: the Code agent has no teacher key. */
  readonly availableModes = computed(() => modesOf(this.fn()));

  /**
   * @param mode a mode of the function
   * @returns the line that explains it; without a teacher key, the organization one does not mention it
   */
  describeMode(mode: FunctionMode): string {
    const teacherKey = this.availableModes().includes('TEACHER_KEY_ONLY');
    return this.i18n.t(
      mode === 'ORGANIZATION' && !teacherKey
        ? 'admin.llm.policy.who.ORGANIZATION.descriptionOrgOnly'
        : `admin.llm.policy.who.${mode}.description`,
    );
  }

  /** Who pays, one card per mode: every explanation stays visible, not only the picked one. */

  readonly modeOptions = computed<GenericOptionCard[]>(() =>
    this.availableModes().map(value => ({
      value,
      title: this.i18n.t(`admin.llm.policy.segment.${value}`),
      description: this.describeMode(value),
      icon: MODE_ICONS[value],
    })),
  );

  /** Short choices that need no explanation: the line under them says the exact date. */
  readonly effectiveOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'now', label: this.i18n.t('admin.llm.policy.effectiveAt.now') },
    { value: 'default', label: this.i18n.t('admin.llm.policy.effectiveAt.default') },
    { value: 'scheduled', label: this.i18n.t('admin.llm.policy.effectiveAt.scheduled') },
  ]);

  /**
   * The line next to the date control: when the change takes effect. Going back to the
   * organization is immediate; "now" takes effect when applied; the rest, on the date chosen.
   * The notice to the teachers is said by the impact callout, not here.
   */
  readonly effectiveLine = computed(() => {
    if (this.mode() === 'ORGANIZATION') {
      return this.i18n.t('admin.llm.policy.effectiveLine.immediate');
    }
    if (this.scheduledMode() && this.effectiveChoice() === 'now') {
      return this.i18n.t('admin.llm.policy.effectiveLine.onApply');
    }
    const at =
      this.effectiveChoice() === 'scheduled'
        ? new Date(this.scheduledAt())
        : this.defaultEffectiveAt();
    if (Number.isNaN(at.getTime())) {
      return '';
    }
    return this.i18n.t('admin.llm.policy.effectiveLine.onDate', { date: this.formatDate(at) });
  });

  /** The single explanation of the fallback; with a date, it says it applies on that date too. */
  readonly fallbackHint = computed(() => {
    if (this.fallbackBlocked()) {
      return this.i18n.t('admin.llm.policy.fallback.noOrganizationModel');
    }
    const hint = this.i18n.t('admin.llm.policy.fallbackDialog.hint');
    return this.scheduledMode() && this.effectiveChoice() !== 'now'
      ? `${hint} ${this.i18n.t('admin.llm.policy.fallbackDialog.hintScheduled')}`
      : hint;
  });

  readonly periodOptions = computed<GenericSelectOption[]>(() =>
    FALLBACK_CAP_PERIODS.map(value => ({
      value,
      label: this.i18n.t(`admin.llm.policy.period.${value}`),
    })),
  );

  /** Field errors; only shown once the person tried to save. */
  readonly errors = computed(() => {
    const amount = this.capAmount().trim();
    const hold = this.holdHours().trim();
    const scheduled =
      this.scheduledMode() && this.effectiveChoice() === 'scheduled' ? this.scheduledAt() : null;
    return {
      reason: this.reason().trim() ? '' : this.i18n.t('admin.llm.policy.reason.required'),
      cap:
        this.fallbackEditable() &&
        this.fallbackOn() &&
        amount &&
        !(Number.isFinite(Number(amount)) && Number(amount) > 0)
          ? this.i18n.t('admin.llm.policy.cap.invalid')
          : '',
      hold:
        /^\d+$/.test(hold) && Number(hold) >= 1 && Number(hold) <= MAX_HOLD_HOURS
          ? ''
          : this.i18n.t('admin.llm.policy.hold.invalid'),
      effectiveAt:
        scheduled !== null && !(new Date(scheduled).getTime() > Date.now())
          ? this.i18n.t('admin.llm.policy.effectiveAt.past')
          : '',
    };
  });

  readonly invalid = computed(() => Object.values(this.errors()).some(Boolean));
  readonly maxReason = MAX_REASON_LENGTH;
  readonly maxHold = MAX_HOLD_HOURS;

  private lastSubmission: {
    readonly fingerprint: string;
    readonly key: string;
    readonly body: FunctionPolicyChange;
  } | null = null;

  /** @param value the mode the card picked */
  onMode(value: string | undefined): void {
    if (this.availableModes().includes(value as FunctionMode)) {
      this.mode.set(value as FunctionMode);
    }
  }

  /** @param checked the state of the fallback switch */
  onFallback(checked: boolean): void {
    this.fallback.set(checked ? 'yes' : 'no');
  }

  /** @param value the effective-date choice the segmented control picked */
  onEffective(value: string | undefined): void {
    if (value === 'default' || value === 'now' || value === 'scheduled') {
      this.effectiveChoice.set(value);
    }
  }

  /** @returns "now" when the mode picked is the one stored, else the default date */
  private defaultEffectiveChoice(): EffectiveChoice {
    return this.mode() === this.stored().mode ? 'now' : 'default';
  }

  /** @returns the date a change takes effect when the admin picks none */
  private defaultEffectiveAt(): Date {
    const date = new Date();
    date.setDate(date.getDate() + DEFAULT_MODE_DELAY_DAYS);
    return date;
  }

  /**
   * @param value a date or an ISO-8601 string
   * @returns it in the language of the person (`dd/mm/aaaa` in Spanish)
   */
  formatDate(value: Date | string | null | undefined): string {
    if (!value) {
      return '';
    }
    return new Intl.DateTimeFormat(this.i18n.locale(), {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
    }).format(new Date(value));
  }

  /**
   * @param mode a mode
   * @returns its readable name
   */
  modeName(mode: FunctionMode | null | undefined): string {
    return mode ? this.i18n.t(`admin.llm.policy.mode.${mode}.name`) : '';
  }

  /** Puts the form back to what is stored, as when the drawer is discarded. */
  resetForm(): void {
    const stored = this.stored();
    this.mode.set(stored.mode);
    this.fallback.set(stored.fallback);
    this.capAmount.set(stored.cap);
    this.capPeriod.set(stored.capPeriod);
    this.holdHours.set(stored.hold);
    this.effectiveChoice.set(this.defaultEffectiveChoice());
    this.scheduledAt.set('');
    this.reason.set('');
    this.submitted.set(false);
  }

  private body(decision: PolicyChangeDecision): FunctionPolicyChange {
    const amount = this.capAmount().trim();
    const capped =
      this.fallbackApplies() &&
      this.fallbackOn() &&
      !!amount &&
      Number.isFinite(Number(amount)) &&
      Number(amount) > 0;
    let effectiveAt: string | undefined;
    if (this.scheduledMode()) {
      if (this.effectiveChoice() === 'now') {
        effectiveAt = new Date().toISOString();
      } else if (this.effectiveChoice() === 'scheduled') {
        const at = new Date(this.scheduledAt());
        effectiveAt = Number.isNaN(at.getTime()) ? undefined : at.toISOString();
      }
    }
    return {
      mode: this.mode(),
      ...(effectiveAt ? { effectiveAt } : {}),
      // Without an organization model there is nothing to fall back to.
      fallbackToOrganization: this.fallbackBlocked() ? false : this.fallbackYes(),
      fallbackCapUsd: capped ? Number(amount) : null,
      fallbackCapPeriod: capped ? (this.capPeriod() as FallbackCapPeriod) : null,
      aiHoldHours: Number(this.holdHours()),
      ...(decision.acknowledgeDependents ? { acknowledgeDependents: true } : {}),
      reason: this.reason().trim(),
    };
  }

  /**
   * Validates, asks for the confirmation and saves; the idempotency key lives as long as the body.
   * It reports the end through `saveDone`, so the drawer can save the model after it.
   */
  save(): void {
    this.submitted.set(true);
    if (this.saving() || !this.canManage()) {
      this.saveDone.emit(false);
      return;
    }
    if (this.invalid()) {
      this.saveDone.emit(false);
      return;
    }
    this.saving.set(true);
    this.failure.set(null);
    this.notice.set(null);
    this.keptDraft = null;
    const fn = this.fn();
    this.confirmChange()(
      fn,
      this.mode(),
      this.courseId() ?? undefined,
      this.courseIds() ?? undefined,
    )
      .pipe(
        switchMap(decision => {
          if (!decision.confirmed) {
            return of(null);
          }
          const next = this.body(decision);
          // "Now" stamps the instant of each attempt: it is not part of what the admin decided, so a
          // retry keeps the first body and its key and the server replays the first answer.
          const fingerprint = JSON.stringify({
            ...next,
            effectiveAt: this.effectiveChoice() === 'now' ? 'now' : next.effectiveAt,
          });
          const submission =
            this.lastSubmission?.fingerprint === fingerprint
              ? this.lastSubmission
              : { fingerprint, key: crypto.randomUUID(), body: next };
          this.lastSubmission = submission;
          const body = submission.body;
          const courseId = this.courseId();
          const courseIds = this.courseIds();
          if (courseIds?.length) {
            return this.models
              .saveCoursePolicies(
                fn,
                { ...body, courseIds, versions: this.versions() },
                submission.key,
              )
              .pipe(
                map(response => ({
                  ...(response.items[0] ?? {}),
                  isDefault: false,
                })),
              );
          }
          return courseId
            ? this.models
                .saveCoursePolicy(
                  fn,
                  courseId,
                  { ...body, version: this.current()?.version ?? 0 },
                  submission.key,
                )
                .pipe(map(saved => ({ ...saved, isDefault: false })))
            : this.models.savePolicy(fn, body, submission.key);
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: saved => {
          this.saving.set(false);
          if (!saved) {
            this.saveDone.emit(false);
            return;
          }
          this.lastSubmission = null;
          this.submitted.set(false);
          this.current.set(saved);
          this.notice.set(
            saved.pendingMode && saved.pendingEffectiveAt
              ? this.i18n.t('admin.llm.policy.savedScheduled', {
                  date: this.formatDate(saved.pendingEffectiveAt),
                })
              : this.i18n.t('admin.llm.policy.saved'),
          );
          this.policyChanged.emit(saved);
          this.refreshHistory();
          this.saveDone.emit(true);
        },
        error: (error: unknown) => {
          this.saving.set(false);
          if (errorStatus(error) === 409) {
            // Taken before the error text, which may already ask the panel for the new policy.
            this.keptDraft = { target: this.target(), draft: this.draft() };
            // The next attempt goes against the new version: it is another request, not a replay.
            this.lastSubmission = null;
          }
          this.failure.set(this.errorText()?.(error) ?? this.failureText(error));
          if (errorStatus(error) === 409) this.policyStale.emit();
          this.saveDone.emit(false);
        },
      });
  }

  askCancelPending(): void {
    this.confirmingCancel.set(true);
  }

  /** Drops the scheduled change; the history keeps it as cancelled. */
  cancelPending(): void {
    // Only the organization policy has a scheduled change to cancel (`DELETE …/pending`).
    if (this.cancelling() || this.courseId() || this.courseIds()?.length) {
      return;
    }
    this.confirmingCancel.set(false);
    this.cancelling.set(true);
    this.failure.set(null);
    this.notice.set(null);
    this.models
      .cancelPendingPolicy(this.fn())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: saved => {
          this.cancelling.set(false);
          this.current.set(saved);
          this.notice.set(this.i18n.t('admin.llm.policy.pending.cancelled'));
          this.policyChanged.emit(saved);
          this.refreshHistory();
        },
        error: (error: unknown) => {
          this.cancelling.set(false);
          this.failure.set(this.errorText()?.(error) ?? this.failureText(error));
          this.policyStale.emit();
        },
      });
  }

  /**
   * The history renders at the end of the drawer, below the form: opening it scrolls there and
   * moves the focus to its heading, or the button would look like it does nothing.
   */
  toggleHistory(): void {
    this.historyOpen.update(open => !open);
    if (!this.historyOpen()) {
      return;
    }
    afterNextRender(
      () => {
        const heading = this.host.nativeElement.querySelector<HTMLElement>('.history-title');
        heading?.scrollIntoView({ behavior: 'smooth', block: 'start' });
        heading?.focus({ preventScroll: true });
      },
      { injector: this.injector },
    );
  }

  private draft(): PolicyDraft {
    return {
      mode: this.mode(),
      effectiveChoice: this.effectiveChoice(),
      scheduledAt: this.scheduledAt(),
      fallback: this.fallback(),
      capAmount: this.capAmount(),
      capPeriod: this.capPeriod(),
      holdHours: this.holdHours(),
      reason: this.reason(),
    };
  }

  private restore(draft: PolicyDraft): void {
    this.mode.set(draft.mode);
    this.effectiveChoice.set(draft.effectiveChoice);
    this.scheduledAt.set(draft.scheduledAt);
    this.fallback.set(draft.fallback);
    this.capAmount.set(draft.capAmount);
    this.capPeriod.set(draft.capPeriod);
    this.holdHours.set(draft.holdHours);
    this.reason.set(draft.reason);
  }

  private refreshHistory(): void {
    if (this.historyOpen()) {
      this.history.reload();
    }
  }

  private failureText(error: unknown): string {
    if (this.courseId() && errorStatus(error) === 409) {
      return this.i18n.t('admin.llm.policy.courseExceptions.errors.conflict');
    }
    return (
      errorCodeMessage(error, this.i18n) ??
      userErrorMessage(error, this.i18n, this.i18n.t('admin.llm.policy.saveError'))
    );
  }
}

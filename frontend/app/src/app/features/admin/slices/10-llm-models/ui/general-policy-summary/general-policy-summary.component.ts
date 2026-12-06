import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  InjectionToken,
  input,
  output,
} from '@angular/core';
import {
  GenericButton,
  GenericCallout,
  GenericIcon,
  GenericIconName,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { AppDateTimePipe } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  fallbackCapOf,
  FunctionMode,
  FunctionPolicy,
  LlmFunction,
  modesOf,
} from '../../data-access/function-models.models';

const MODE_ICONS: Record<FunctionMode, GenericIconName> = {
  ORGANIZATION: 'users',
  TEACHER_KEY_ONLY: 'key',
  OFF: 'lock',
};

/** Resolves the credential modes offered by a function; overridable in tests via TestBed. */
export const POLICY_SUMMARY_MODES_OF = new InjectionToken<
  (fn: LlmFunction) => readonly FunctionMode[]
>('POLICY_SUMMARY_MODES_OF', {
  factory: (): ((fn: LlmFunction) => readonly FunctionMode[]) => modesOf,
});

/**
 * Read-only summary of the general credential policy of a function: who pays, the organization
 * fallback of the teacher key and a scheduled change. Editing happens elsewhere; this only asks for it.
 */
@Component({
  selector: 'app-general-policy-summary',
  imports: [AppDateTimePipe, GenericButton, GenericCallout, GenericIcon, GenericSkeleton, TPipe],
  templateUrl: './general-policy-summary.component.html',
  styleUrl: './general-policy-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GeneralPolicySummaryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly resolveModes = inject(POLICY_SUMMARY_MODES_OF);

  /** General credential policy to summarize, or `null` when default or unavailable. */
  readonly policy = input<FunctionPolicy | null>(null);
  /** AI function summarized; used when `policy` is `null` so org-only functions omit teacher keys. */
  readonly fn = input<LlmFunction | null>(null);
  /** Whether the general policy is currently loading; renders a skeleton while true. */
  readonly loading = input(false);
  /** Whether the policy failed to load; renders "—" and hides mode details, fallback, and pending changes. */
  readonly unreadable = input(false);
  /** Disables the "Editar" action button when editing is blocked. */
  readonly editDisabled = input(false);
  /** Id of the element that says why "Editar" is disabled; `null` leaves `aria-describedby` out. */
  readonly editDescribedBy = input<string | null>(null);
  /** Emits when the user activates the "Editar" button to modify the general policy. */
  readonly edit = output<void>();

  readonly mode = computed<FunctionMode>(() => this.policy()?.mode ?? 'ORGANIZATION');
  readonly icon = computed(() => MODE_ICONS[this.mode()]);
  readonly modeTitle = computed(() =>
    this.unreadable() ? '—' : this.i18n.t(`admin.llm.policy.segment.${this.mode()}`),
  );

  /** The same texts the option cards show; without a teacher key the organization one omits it. */
  readonly modeDescription = computed(() => {
    if (this.unreadable()) {
      return '';
    }
    const mode = this.mode();
    const fn = this.fn() ?? this.policy()?.function;
    const orgOnly =
      mode === 'ORGANIZATION' && !!fn && !this.resolveModes(fn).includes('TEACHER_KEY_ONLY');
    return this.i18n.t(
      orgOnly
        ? 'admin.llm.policy.who.ORGANIZATION.descriptionOrgOnly'
        : `admin.llm.policy.who.${mode}.description`,
    );
  });

  /** The organization fallback line; only the teacher-key mode has one. */
  readonly fallbackLine = computed<string | null>(() => {
    if (this.unreadable()) {
      return null;
    }
    const policy = this.policy();
    if (this.mode() !== 'TEACHER_KEY_ONLY') {
      return null;
    }
    const base = 'admin.llm.functionPage.generalSummary.fallback';
    if (!policy?.fallbackToOrganization) {
      return this.i18n.t(`${base}.no`);
    }
    const cap = fallbackCapOf(policy.fallbackCapUsd, policy.fallbackCapPeriod);
    if (!cap) {
      return this.i18n.t(`${base}.yesNoCap`);
    }
    return this.i18n.t(`${base}.yesCap`, {
      cap: cap.amount,
      period: this.i18n.t(`admin.llm.policy.periodShort.${cap.period}`),
    });
  });

  readonly pending = computed(() => {
    if (this.unreadable()) {
      return null;
    }
    const policy = this.policy();
    return policy?.pendingMode && policy.pendingEffectiveAt
      ? { mode: policy.pendingMode, at: policy.pendingEffectiveAt }
      : null;
  });
  readonly pendingModeTitle = computed(() => {
    const pending = this.pending();
    return pending ? this.i18n.t(`admin.llm.policy.segment.${pending.mode}`) : '';
  });
}

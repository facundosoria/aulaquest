import {
  FallbackCapPeriod,
  FunctionMode,
  FunctionPolicy,
} from '../../data-access/function-models.models';

/** Translates a dictionary key with its parameters. */
export type PolicyTranslate = (key: string, params?: Record<string, string | number>) => string;

/** A policy read as the person sees it: the saved one, with the defaults filled in. */
export interface PolicySummary {
  /** The mode in force; `ORGANIZATION` when the policy has no row of its own. */
  readonly mode: FunctionMode;
  readonly fallback: boolean;
  /** The fallback cap per course and period, or null when there is none. */
  readonly cap: { readonly amount: number; readonly period: FallbackCapPeriod } | null;
  /** The scheduled change, when there is one. */
  readonly pending: { readonly mode: FunctionMode; readonly date: string } | null;
}

/** Shape of the card line: a tone for the badge, its text and the optional chips. */
export interface PolicyBadge {
  readonly tone: 'primary' | 'secondary' | 'neutral';
  readonly icon: 'info' | 'neutral' | 'warning';
  readonly text: string;
  /** The model of the card is shown dimmed: the function is off. */
  readonly dimmed: boolean;
  /** "Pasa a Apagada el 18/11", when a change is scheduled. */
  readonly pendingChip: string | null;
  /** The usual case (organization key, nothing scheduled): the list does not repeat it on every card. */
  readonly quiet: boolean;
}

/**
 * @param value a date in ISO-8601
 * @returns `dd/mm`, the short date the status lines use
 */
export function shortDate(value: string): string {
  const date = new Date(value);
  const pad = (n: number): string => String(n).padStart(2, '0');
  return `${pad(date.getDate())}/${pad(date.getMonth() + 1)}`;
}

/**
 * @param policy the saved policy of the function, or null when it is not loaded
 * @returns the policy with the defaults of ADR-032: `ORGANIZATION` with fallback, no cap, no change
 */
export function summarizePolicy(policy: FunctionPolicy | null): PolicySummary {
  // A policy without a row of its own (version 0) is the default one.
  const own = policy && policy.version > 0 ? policy : null;
  const hasCap = !!own?.fallbackCapUsd && !!own?.fallbackCapPeriod;
  const pendingMode = own?.pendingMode && own.pendingEffectiveAt ? own.pendingMode : null;
  return {
    mode: own?.mode ?? 'ORGANIZATION',
    fallback: own?.fallbackToOrganization ?? true,
    cap:
      hasCap && own?.fallbackCapUsd && own.fallbackCapPeriod
        ? { amount: own.fallbackCapUsd, period: own.fallbackCapPeriod }
        : null,
    pending:
      pendingMode && own?.pendingEffectiveAt
        ? { mode: pendingMode, date: shortDate(own.pendingEffectiveAt) }
        : null,
  };
}

/**
 * @param summary the policy to read
 * @param t the translate function
 * @returns the card line: the mode with the key and the cap for `TEACHER_KEY_ONLY`, and the chip of a scheduled change
 */
export function cardBadge(summary: PolicySummary, t: PolicyTranslate): PolicyBadge {
  const pendingChip = summary.pending
    ? t('admin.llm.policy.status.pendingChip', {
        mode: t(`admin.llm.policy.short.${summary.pending.mode}`),
        date: summary.pending.date,
      })
    : null;
  if (summary.mode === 'OFF') {
    return {
      tone: 'neutral',
      icon: 'neutral',
      text: t('admin.llm.policy.short.OFF'),
      dimmed: true,
      pendingChip,
      quiet: false,
    };
  }
  if (summary.mode === 'TEACHER_KEY_ONLY') {
    const fallback = summary.fallback
      ? t('admin.llm.policy.status.cardFallbackOrg')
      : t('admin.llm.policy.status.cardNoFallback');
    const cap = summary.cap
      ? ` · ${t('admin.llm.policy.status.cap', {
          amount: summary.cap.amount,
          period: t(`admin.llm.policy.periodShort.${summary.cap.period}`),
        })}`
      : '';
    return {
      tone: 'secondary',
      icon: 'info',
      text: `${t('admin.llm.policy.short.TEACHER_KEY_ONLY')} · ${fallback}${cap}`,
      dimmed: false,
      pendingChip,
      quiet: false,
    };
  }
  return {
    tone: 'primary',
    icon: 'info',
    text: t('admin.llm.policy.short.ORGANIZATION'),
    dimmed: false,
    pendingChip,
    quiet: pendingChip === null,
  };
}

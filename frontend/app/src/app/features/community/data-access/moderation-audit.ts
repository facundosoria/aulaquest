import type { Tone } from '@2026-p4-fe/ui';

import type { I18nPort } from '../../../core/i18n';
import {
  MODERATION_AUDIT_ACTIONS,
  MODERATION_AUDIT_ROLES,
  type ModerationAuditItem,
  type ModerationAuditPage,
  type ReportTargetType,
} from './community.models';

/** One audit entry as it arrives after the case-converter interceptor. */
interface WireModerationAuditItem {
  readonly id: string;
  readonly cohortId?: string;
  readonly moderatorUserId: string;
  readonly moderatorDisplayName?: string | null;
  readonly moderatorSystemRole?: string | null;
  readonly isCohortModeratorDelegation?: boolean;
  readonly action?: string | null;
  readonly targetType: ReportTargetType;
  readonly targetId: string;
  readonly targetPostId?: string | null;
  readonly targetExcerpt?: string | null;
  readonly reason?: string | null;
  readonly createdAt: string;
}

interface WireModerationAuditPage {
  readonly items?: readonly WireModerationAuditItem[];
  readonly page?: number;
  readonly size?: number;
  readonly total?: number;
}

const toModerationAuditItem = (wire: WireModerationAuditItem): ModerationAuditItem => ({
  id: wire.id,
  cohortId: wire.cohortId ?? '',
  createdAt: wire.createdAt,
  moderatorUserId: wire.moderatorUserId,
  moderatorDisplayName: wire.moderatorDisplayName ?? null,
  moderatorRole: wire.moderatorSystemRole ?? null,
  isDelegated: wire.isCohortModeratorDelegation === true,
  action: wire.action ?? '',
  targetType: wire.targetType,
  targetId: wire.targetId,
  targetPostId: wire.targetPostId ?? null,
  targetExcerpt: wire.targetExcerpt ?? null,
  reason: wire.reason ?? null,
});

/**
 * Adapts the `moderation-audit` body (`ModerationAuditPageResponse`) to the view model:
 * `moderator_system_role` becomes `moderatorRole` and `is_cohort_moderator_delegation`
 * becomes `isDelegated`.
 */
export function toModerationAuditPage(raw: unknown): ModerationAuditPage {
  if (!raw || typeof raw !== 'object') return { items: [], page: 0, size: 0, total: 0 };
  const wire = raw as WireModerationAuditPage;
  return {
    items: (wire.items ?? []).map(toModerationAuditItem),
    page: wire.page ?? 0,
    size: wire.size ?? 0,
    total: wire.total ?? 0,
  };
}

/** `CLOSE_POST` -> `Close post`: readable text for a code with no translation. */
function humanize(code: string): string {
  const words = code.toLowerCase().replaceAll('_', ' ').trim();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

const isOneOf = <T extends string>(values: readonly T[], value: string): value is T =>
  (values as readonly string[]).includes(value);

/** Label of an audit action code; unknown codes are humanized, a missing one says so. */
export function moderationAuditActionLabel(i18n: I18nPort, action: string): string {
  if (!action) return i18n.t('community.moderation.audit.actions.unknown');
  return isOneOf(MODERATION_AUDIT_ACTIONS, action)
    ? i18n.t(`community.moderation.audit.actions.${action}`)
    : humanize(action);
}

/** Label of the moderator's platform role; unknown roles are humanized, a missing one says so. */
export function moderationAuditRoleLabel(i18n: I18nPort, role: string | null): string {
  if (!role) return i18n.t('community.moderation.audit.roles.unknown');
  return isOneOf(MODERATION_AUDIT_ROLES, role)
    ? i18n.t(`community.moderation.audit.roles.${role}`)
    : humanize(role);
}

/** Badge tone of an audit action: restrictive actions in red, their reversals in green. */
export function moderationAuditActionTone(action: string): Tone {
  switch (action) {
    case 'HIDE_CONTENT':
    case 'LOCK_POST':
    case 'CLOSE_POST':
      return 'danger';
    case 'RESTORE_CONTENT':
    case 'UNLOCK_POST':
    case 'REOPEN_POST':
      return 'success';
    case 'FEATURE_POST':
      return 'gold';
    case 'MARK_DUPLICATE':
      return 'secondary';
    default:
      return 'neutral';
  }
}

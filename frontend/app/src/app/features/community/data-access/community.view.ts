import type { Tone } from '@2026-p4-fe/ui';

import type { ReportReason, ReportStatus, ReportTargetType } from './community.models';

/** Decision a moderation modal confirms. */
export type ModerationDecision = 'hide' | 'dismiss' | 'restore';

/**
 * Moderation steps that undo a sanction or feature a question: the backend takes them
 * without a reason and records «Sin motivo». Hiding, rejecting a report, closing, locking and
 * marking a duplicate still ask for one.
 */
const REASON_OPTIONAL: ReadonlySet<string> = new Set([
  'restore',
  'REOPEN',
  'UNLOCK',
  'FEATURE',
  'UNFEATURE',
]);

/**
 * Whether a moderation step can go without a written reason.
 *
 * @param step A decision of the reports tray or an action of the thread panel.
 * @returns `true` when the reason is optional.
 */
export function reasonIsOptional(step: string): boolean {
  return REASON_OPTIONAL.has(step);
}

/**
 * Palette tone of the badge that labels a reason. Each reason keeps a distinct word
 * too, so colour is never the only carrier of the meaning.
 *
 * @param reason Reason of the report.
 * @returns Tone of the badge.
 */
export function reasonTone(reason: ReportReason): Tone {
  switch (reason) {
    case 'OFFENSIVE':
    case 'INAPPROPRIATE':
      return 'danger';
    case 'DUPLICATE':
      return 'secondary';
    case 'SPAM':
      return 'gold';
    default:
      return 'neutral';
  }
}

/**
 * Palette tone of the badge that labels a report status.
 *
 * @param status Status of the report.
 * @returns Tone of the badge.
 */
export function statusTone(status: ReportStatus): Tone {
  switch (status) {
    case 'PENDING':
      return 'gold';
    case 'RESOLVED':
      return 'success';
    default:
      return 'neutral';
  }
}

/**
 * i18n key of a reason label.
 *
 * @param reason Reason of the report.
 * @returns Key under `community.moderation.reason`.
 */
export function reasonLabelKey(reason: ReportReason): string {
  return `community.moderation.reason.${reason.toLowerCase()}`;
}

/**
 * Whether the reason forces the free-text description, mirroring the backend rule.
 *
 * @param reason Reason picked in the report form.
 * @returns True when a description is mandatory.
 */
export function reasonRequiresDescription(reason: ReportReason): boolean {
  return reason === 'OTHER';
}

/** Reasons a report can carry, in the order the pickers list them. */
export const REPORT_REASONS: readonly ReportReason[] = [
  'SPAM',
  'OFFENSIVE',
  'DUPLICATE',
  'INAPPROPRIATE',
  'OTHER',
];

/**
 * i18n key of a kind of content.
 *
 * @param targetType Kind of the reported content.
 * @returns Key under `community.moderation.kind`.
 */
export function kindLabelKey(targetType: ReportTargetType): string {
  return `community.moderation.kind.${targetType.toLowerCase()}`;
}

/**
 * i18n key of a status label.
 *
 * @param status Status of the report.
 * @returns Key under `community.moderation.status`.
 */
export function statusLabelKey(status: ReportStatus): string {
  return `community.moderation.status.${status.toLowerCase()}`;
}

/** Moderation action that changes whether the reported content is shown. */
export type ContentAction = 'hide' | 'restore';

/**
 * Visibility action the tray offers on the content behind a report. It follows the current
 * state of the content, not the report status: a restore leaves a resolved report
 * `RESOLVED`, so the status alone cannot tell whether the content is still hidden.
 *
 * @param targetHidden Whether the content is hidden now, or `null` when it no longer exists.
 * @returns `restore` while hidden, `hide` while shown, `null` when there is nothing to act on.
 */
export function contentAction(targetHidden: boolean | null): ContentAction | null {
  if (targetHidden === null) return null;
  return targetHidden ? 'restore' : 'hide';
}

/**
 * i18n key of the current state of the reported content.
 *
 * @param status Status of the report.
 * @param targetHidden Whether the content is hidden now, or `null` when it no longer exists.
 * @returns Key under `community.moderation.contentState`.
 */
export function contentStateKey(status: ReportStatus, targetHidden: boolean | null): string {
  if (targetHidden === null) return 'community.moderation.contentState.gone';
  if (targetHidden) return 'community.moderation.contentState.hidden';
  return status === 'RESOLVED'
    ? 'community.moderation.contentState.restored'
    : 'community.moderation.contentState.visible';
}

/**
 * Whether the state of the content departs from what the tab implies, so the row should say
 * it: a resolved report whose content was restored, or an open or dismissed one whose
 * content another decision hid.
 *
 * @param status Status of the report.
 * @param targetHidden Whether the content is hidden now, or `null` when it no longer exists.
 * @returns True when the row should show the content state next to the reason.
 */
export function contentStateStandsOut(status: ReportStatus, targetHidden: boolean | null): boolean {
  if (targetHidden === null) return false;
  return status === 'RESOLVED' ? !targetHidden : targetHidden;
}

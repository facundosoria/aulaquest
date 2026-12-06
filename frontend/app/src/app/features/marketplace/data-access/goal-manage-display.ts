import { I18nPort } from '../../../core/i18n';
import type { RegionalFormatService } from '../../../core/format';
import { GoalStatus } from './course-goals-manage.models';
import { parseMarketDateTime } from './offer-publication';

/** Tone of each goal lifecycle status badge, shared by the goal cards, rows and detail pages. */
export const GOAL_STATUS_TONE: Record<
  GoalStatus,
  'primary' | 'secondary' | 'success' | 'danger' | 'gold' | 'neutral'
> = {
  DRAFT: 'neutral',
  OPEN: 'primary',
  SETTLING: 'gold',
  FUNDED: 'success',
  FORFEITING: 'gold',
  FAILED: 'danger',
  CANCELLED: 'neutral',
};

/** An action on a managed goal; each name is its key under `marketplace.goals.manage.actions`. */
export type GoalAction = 'viewDetail' | 'publish' | 'edit' | 'discardDraft' | 'cancel';

const MUTATIONS: Partial<Record<GoalStatus, readonly GoalAction[]>> = {
  DRAFT: ['publish', 'edit', 'discardDraft'],
  OPEN: ['edit', 'cancel'],
};

/**
 * Actions the professor can take on a goal, in display order. Only drafts and open goals
 * change; any other status, or a read-only professor, can only open the detail.
 * @param status the goal status
 * @param readOnly the professor cannot change the course market
 * @returns the actions to offer
 */
export function goalActionsFor(status: GoalStatus, readOnly: boolean): readonly GoalAction[] {
  return readOnly ? ['viewDetail'] : ['viewDetail', ...(MUTATIONS[status] ?? [])];
}

/**
 * The closing date of a goal in the active locale, with its time of day. The time left
 * next to it comes from `goalRemainingTimeText`, shared with the detail page.
 * @param i18n translation port, read in the active language
 * @param closesAt the zoneless closing date tpi-market sends
 * @returns the formatted date, or the raw value when it cannot be read
 */
export function goalClosingDate(
  i18n: I18nPort,
  format: Pick<RegionalFormatService, 'dateTime'>,
  closesAt: string,
): string {
  const date = parseMarketDateTime(closesAt);
  return date ? format.dateTime(date) : closesAt;
}

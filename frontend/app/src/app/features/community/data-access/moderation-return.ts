import type { ParamMap, Params } from '@angular/router';

import type { ReportStatus } from './community.models';

/** Value of `from` that marks a thread opened from the moderation screen. */
export const MODERATION_ORIGIN = 'moderation';

/** `?tab=` of the moderation screen for the tabs that open a thread. */
const AUDIT_TAB = 'auditoria';

const REPORT_STATUSES: readonly ReportStatus[] = ['PENDING', 'RESOLVED', 'DISMISSED'];

/**
 * Where the moderator was when they opened a thread: the tab, its zero-based page, and its
 * filters (the status and search of the reports, or the search, action and moderator of the
 * audit). It travels in the query of the thread link, so the thread offers the way back and
 * the moderation screen reopens at the same place.
 */
export interface ModerationPlace {
  readonly tab: 'REPORTS' | 'AUDIT';
  readonly page: number;
  readonly status?: ReportStatus;
  readonly search?: string;
  readonly action?: string;
  readonly moderator?: string;
}

/**
 * Query that reopens the moderation screen at `place`. Defaults (Reportes, pending, first page,
 * no filter) are left out, so a plain screen keeps a clean address.
 *
 * @param place Tab, page and filters.
 * @returns Query params of the moderation route.
 */
export function moderationQuery(place: ModerationPlace): Params {
  const query: Params = {};
  if (place.tab === 'AUDIT') query['tab'] = AUDIT_TAB;
  if (place.status && place.status !== 'PENDING') query['status'] = place.status;
  if (place.page > 0) query['page'] = place.page;
  if (place.search) query['search'] = place.search;
  if (place.action) query['action'] = place.action;
  if (place.moderator) query['moderator'] = place.moderator;
  return query;
}

/**
 * Query of a thread link opened from the moderation screen: the screen query plus the origin.
 *
 * @param place Tab, page and filters the moderator had.
 * @returns Query params of the thread route.
 */
export function threadFromModerationQuery(place: ModerationPlace): Params {
  return { from: MODERATION_ORIGIN, ...moderationQuery(place) };
}

/**
 * Reads the place from a query. Unknown values and malformed pages fall back to the defaults,
 * because the address can be edited by hand.
 *
 * @param query Query of the moderation route or of the thread route.
 * @returns The place, with defaults for whatever is missing.
 */
export function readModerationQuery(query: ParamMap): ModerationPlace {
  const status = query.get('status') as ReportStatus | null;
  const page = Number(query.get('page'));
  const search = query.get('search')?.trim();
  const action = query.get('action')?.trim();
  const moderator = query.get('moderator')?.trim();
  return {
    tab: query.get('tab') === AUDIT_TAB ? 'AUDIT' : 'REPORTS',
    page: Number.isInteger(page) && page > 0 ? page : 0,
    ...(status && REPORT_STATUSES.includes(status) ? { status } : {}),
    ...(search ? { search } : {}),
    ...(action ? { action } : {}),
    ...(moderator ? { moderator } : {}),
  };
}

/**
 * The place of a thread opened from the moderation screen, or `null` when the thread was
 * reached any other way: only then does it offer the way back to moderation.
 *
 * @param query Query of the thread route.
 * @returns The place to return to, or `null`.
 */
export function readModerationReturn(query: ParamMap): ModerationPlace | null {
  return query.get('from') === MODERATION_ORIGIN ? readModerationQuery(query) : null;
}

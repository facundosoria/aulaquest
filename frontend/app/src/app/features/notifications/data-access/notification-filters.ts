import type { UserNotification } from './models/notification.model';
import { tabForCategory } from './notification-filter-tabs';
import { presentedCategory } from './notification-presentation';

/**
 * Filters of the notification history, as the user picked them.
 * `from` and `to` are inclusive days in `yyyy-MM-dd`; `q` is the raw search box text.
 */
export interface NotificationFilters {
  readonly categories: readonly string[];
  readonly unreadOnly: boolean;
  readonly from: string | null;
  readonly to: string | null;
  readonly q: string;
}

/** No filter applied: the whole history. */
export const EMPTY_NOTIFICATION_FILTERS: NotificationFilters = {
  categories: [],
  unreadOnly: false,
  from: null,
  to: null,
  q: '',
};

type FilterParams = Record<string, string | boolean | readonly string[]>;

/** Whether any filter narrows the history. */
export function hasActiveFilters(filters: NotificationFilters): boolean {
  return (
    filters.categories.length > 0 ||
    filters.unreadOnly ||
    filters.from !== null ||
    filters.to !== null ||
    filters.q.trim().length > 0
  );
}

/** How many kinds of filter are in use; the categories count once, however many are picked. */
export function activeFilterCount(filters: NotificationFilters): number {
  return [
    filters.categories.length > 0,
    filters.unreadOnly,
    filters.from !== null,
    filters.to !== null,
    filters.q.trim().length > 0,
  ].filter(Boolean).length;
}

/**
 * Query parameters for `GET /api/notifications`. Only the filters in use are sent;
 * `categories` goes as a repeated parameter, which the backend accepts.
 */
export function toFilterParams(filters: NotificationFilters): FilterParams {
  const params: FilterParams = {};
  if (filters.categories.length > 0) {
    params['categories'] = serverCategories(filters.categories);
  }
  if (filters.unreadOnly) {
    params['unreadOnly'] = true;
  }
  if (filters.from) {
    params['from'] = filters.from;
  }
  if (filters.to) {
    params['to'] = filters.to;
  }
  const q = filters.q.trim();
  if (q.length > 0) {
    params['q'] = q;
  }
  return params;
}

/**
 * Whether a notification that just arrived live belongs in a list showing `filters`.
 * Search text and dates are resolved by the backend (accents, relative dates), so a list
 * filtered by them does not take live items; it shows them on its next load.
 */
export function acceptsLiveNotification(
  filters: NotificationFilters,
  notification: UserNotification,
): boolean {
  if (filters.q.trim().length > 0 || filters.from !== null || filters.to !== null) {
    return false;
  }
  return matchesCategoryFilter(filters, notification);
}

/**
 * Whether a notice belongs to the picked categories by the tab it shows under, not by the code
 * stored on the server. Grades and alerts are both stored as `NOTAS`, so the server's answer for
 * Calificaciones also brings the inactivity alerts; this keeps each one under its own tab.
 */
export function matchesCategoryFilter(
  filters: NotificationFilters,
  notification: UserNotification,
): boolean {
  if (filters.categories.length === 0) {
    return true;
  }
  const tabs = new Set(filters.categories.map(code => tabForCategory(code)));
  return tabs.has(tabForCategory(presentedCategory(notification)));
}

/**
 * Codes sent to the server for the picked categories. Alerts stored as `NOTAS` only come back
 * under Calificaciones, so asking for Alertas also asks for grades, and
 * {@link matchesCategoryFilter} drops the grades on arrival.
 */
function serverCategories(categories: readonly string[]): readonly string[] {
  const tabs = new Set(categories.map(code => tabForCategory(code)));
  if (!tabs.has('ALERTS') || tabs.has('GRADES')) {
    return categories;
  }
  return [...categories, 'GRADES'];
}

/** Two filter sets select the same history. */
export function sameFilters(a: NotificationFilters, b: NotificationFilters): boolean {
  return (
    a.unreadOnly === b.unreadOnly &&
    a.from === b.from &&
    a.to === b.to &&
    a.q.trim() === b.q.trim() &&
    a.categories.length === b.categories.length &&
    a.categories.every(code => b.categories.includes(code))
  );
}

/** Query parameter names of the history page; a shared link reopens the same view. */
export const FILTER_QUERY_PARAMS = {
  categories: 'categories',
  unreadOnly: 'unread',
  from: 'from',
  to: 'to',
  q: 'q',
  page: 'page',
} as const;

const DAY = /^\d{4}-\d{2}-\d{2}$/;

/** Reads the filters and the zero-based page from the URL; anything malformed is ignored. */
export function filtersFromQuery(read: (name: string) => string | null): {
  filters: NotificationFilters;
  page: number;
} {
  const day = (value: string | null): string | null => (value && DAY.test(value) ? value : null);
  const categories = (read(FILTER_QUERY_PARAMS.categories) ?? '')
    .split(',')
    .map(code => code.trim())
    .filter(code => code.length > 0);
  const page = Number(read(FILTER_QUERY_PARAMS.page) ?? '1');
  return {
    filters: {
      categories,
      unreadOnly: read(FILTER_QUERY_PARAMS.unreadOnly) === '1',
      from: day(read(FILTER_QUERY_PARAMS.from)),
      to: day(read(FILTER_QUERY_PARAMS.to)),
      q: read(FILTER_QUERY_PARAMS.q) ?? '',
    },
    // The URL shows pages from 1, as people count them; the pager works from 0.
    page: Number.isInteger(page) && page > 1 ? page - 1 : 0,
  };
}

/**
 * Query parameters for the filters and the zero-based page. Unused ones are `null`, so the
 * router removes them from the URL instead of leaving empty parameters behind.
 */
export function filtersToQuery(
  filters: NotificationFilters,
  page: number,
): Record<string, string | null> {
  const q = filters.q.trim();
  return {
    [FILTER_QUERY_PARAMS.categories]:
      filters.categories.length > 0 ? filters.categories.join(',') : null,
    [FILTER_QUERY_PARAMS.unreadOnly]: filters.unreadOnly ? '1' : null,
    [FILTER_QUERY_PARAMS.from]: filters.from,
    [FILTER_QUERY_PARAMS.to]: filters.to,
    [FILTER_QUERY_PARAMS.q]: q.length > 0 ? q : null,
    [FILTER_QUERY_PARAMS.page]: page > 0 ? String(page + 1) : null,
  };
}

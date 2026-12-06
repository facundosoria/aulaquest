import { FeedQuery, FeedView, viewOfTab } from './feed-view';

/** Query param that keeps the full list open even with no filter («Ver todo» of a discovery section). */
export const BROWSE_QUERY_PARAM = 'browse';

/** A filter the person has on, shown as a removable chip. */
export interface ActiveFilter {
  kind: 'q' | 'tag' | 'status';
  value: string;
}

/**
 * The status filter of the hero is the view of the tab: «Todas» (recent and popular) is no filter.
 * @param query the filters of the feed
 * @returns the status to show in the select
 */
export function statusOfQuery(query: FeedQuery): FeedView {
  return viewOfTab(query.tab);
}

/**
 * The filters that narrow the feed, in the order the chips show them.
 * @param query the filters of the feed
 * @returns one entry per filter that is on
 */
export function activeFilters(query: FeedQuery): ActiveFilter[] {
  const filters: ActiveFilter[] = [];
  if (query.q) filters.push({ kind: 'q', value: query.q });
  for (const tag of query.tags) filters.push({ kind: 'tag', value: tag });
  const status = statusOfQuery(query);
  if (status !== 'all') filters.push({ kind: 'status', value: status });
  return filters;
}

/**
 * Whether the page shows the discovery sections instead of the list: only with no search, no tag,
 * no status and no explicit «see all». Any of them turns the page into a results page.
 * @param query the filters of the feed
 * @param browse whether the person asked for the full list
 * @returns true for the default state
 */
export function isDiscoveryState(query: FeedQuery, browse: boolean): boolean {
  return !browse && activeFilters(query).length === 0;
}

/** Query keys that hold where the person was in the feed: forum, filters, page and «Ver todo». */
const FEED_CONTEXT_PARAMS = [
  'foro',
  'tab',
  'q',
  'tag',
  'page',
  'size',
  BROWSE_QUERY_PARAM,
] as const;

/**
 * The feed context a thread was opened with. The feed cards keep the query of the feed on their
 * link, so the back link of the thread returns to the same forum, filters and page.
 * @param params the query parameters of the thread route
 * @returns the feed parameters it carries, without the empty ones
 */
export function feedContextParams(params: {
  get(name: string): string | null;
  getAll(name: string): string[];
}): Record<string, string | string[]> {
  const context: Record<string, string | string[]> = {};
  for (const key of FEED_CONTEXT_PARAMS) {
    if (key === 'tag') {
      const tags = params.getAll(key).filter(Boolean);
      if (tags.length) context[key] = tags;
    } else {
      const value = params.get(key);
      if (value) context[key] = value;
    }
  }
  return context;
}

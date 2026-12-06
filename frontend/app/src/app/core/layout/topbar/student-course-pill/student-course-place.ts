import { stripOrganizationRoutePrefix } from '../../../organization/organization-route.util';

/** Market sections that can be kept when the student switches course (`offers` is the store). */
const MARKET_SECTIONS: ReadonlySet<string> = new Set(['catalog', 'auctions', 'goals', 'chests']);

/**
 * Where the course pill is shown: inside the market of a course (the course is in the path) or in
 * Billetera and the backpack (the course travels in `?course=`, absent until the page settles).
 */
export type CoursePlace =
  | { readonly kind: 'market'; readonly courseId: string; readonly section: string }
  | { readonly kind: 'accounting'; readonly courseId: string | null };

/**
 * Reads a router URL and tells which course screen it is, or `null` for any other screen, where the
 * pill is not drawn.
 */
export function coursePlaceOf(url: string): CoursePlace | null {
  const [location] = url.split('#');
  const [rawPath = '', query = ''] = location.split('?');
  const path = stripOrganizationRoutePrefix(rawPath);

  const market = /^\/courses\/([^/]+)\/market(?:\/([^/]+))?/.exec(path);
  if (market) {
    const segment = market[2] === 'offers' ? 'catalog' : (market[2] ?? '');
    return {
      kind: 'market',
      courseId: market[1],
      section: MARKET_SECTIONS.has(segment) ? segment : '',
    };
  }
  if (path === '/accounting' || path.startsWith('/accounting/')) {
    return { kind: 'accounting', courseId: new URLSearchParams(query).get('course') };
  }
  return null;
}

import { ParamMap, Router, UrlTree } from '@angular/router';

import { ReturnKind, roadmapReturnTarget } from './roadmap-return-context';

/** Where a screen goes back to, and what to call that place («Volver al roadmap» / «al curso»). */
export interface AttemptReturnLink {
  readonly target: readonly string[] | UrlTree;
  readonly kind: ReturnKind;
}

/**
 * Where an attempt goes back to, from what its entry point left in the query. A theoretical
 * attempt is not only opened from the world: the course list and the attempts list resume it too,
 * and each needs its own way back.
 *
 * In order: the origin the entry point named in `returnUrl` (a world or a course page of this
 * organisation), the unit the roadmap opened it from, and, knowing only the course, the worlds of
 * that course. `null` when nothing of it is usable.
 *
 * @param router parses and validates `returnUrl`, which arrives from the address bar
 * @param currentUrl URL of the attempt, whose organization `returnUrl` has to match
 * @param query query params of the attempt
 * @returns the router commands or tree and the kind of place they point at, or `null`
 */
export function attemptReturnLink(
  router: Router,
  currentUrl: string,
  query: ParamMap,
): AttemptReturnLink | null {
  const origin = roadmapReturnTarget(router, currentUrl, query.get('returnUrl'));
  if (origin) return { target: origin.tree, kind: origin.kind };
  const courseId = query.get('courseId');
  const sectionId = query.get('sectionId');
  if (courseId && sectionId) {
    return { target: ['/roadmap/play', courseId, sectionId], kind: 'world' };
  }
  return courseId ? { target: ['/roadmap/play', courseId], kind: 'world' } : null;
}

/** Navigates to a way back, whichever shape it has: router commands or an already-parsed tree. */
export function goToReturnLink(router: Router, target: readonly string[] | UrlTree): void {
  if (target instanceof UrlTree) void router.navigateByUrl(target);
  else void router.navigate(target);
}

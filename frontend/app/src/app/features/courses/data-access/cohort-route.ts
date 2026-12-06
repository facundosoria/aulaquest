import { Signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { combineLatest, map } from 'rxjs';

/** The cohort id belongs to the layout route, which is an ancestor of settings. */
export function cohortIdFromRoute(route: ActivatedRoute): string | null {
  for (const current of route.pathFromRoot) {
    const id = current.snapshot.paramMap.get('cohortId');
    if (id) return id;
  }
  return null;
}

/**
 * The cohort id of the route as a signal. A page reused for another course (same route config,
 * other `:cohortId`) sees the new id instead of the one it was created with. Call it in an
 * injection context.
 */
export function cohortIdSignal(route: ActivatedRoute): Signal<string | null> {
  return toSignal(
    combineLatest(route.pathFromRoot.map(part => part.paramMap)).pipe(
      map(maps => maps.map(params => params.get('cohortId')).find(Boolean) ?? null),
    ),
    { initialValue: cohortIdFromRoute(route) },
  );
}

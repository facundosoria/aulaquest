import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

/** The ways to build a rubric on `create` that the course keeps; `scores` adjusts a version. */
const KEPT_MODES = new Set(['manual', 'external', 'scores']);

/**
 * The assistant replaced "Con IA de la organización" in a course. `create` without a mode (which
 * used to mean `ai`), with `mode=ai` or with an unknown one, and an old link with `resume`,
 * land on the assistant; `manual`, `external` and `scores` open as always. The platform keeps
 * its own AI flow and does not use this guard.
 */
export const retiredAiAuthoringGuard: CanActivateFn = (route, state) => {
  if (KEPT_MODES.has(route.queryParamMap.get('mode') ?? '')) return true;
  const path = state.url.split(/[?#]/)[0];
  return inject(Router).parseUrl(path.replace(/\/create\/?$/, '/assistant'));
};

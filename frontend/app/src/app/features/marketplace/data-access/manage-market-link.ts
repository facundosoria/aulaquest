import { inject, InjectionToken } from '@angular/core';

/**
 * Where the professor's course market lives: `/courses/:courseId/market` under the course shell.
 */
export const MANAGE_MARKET_BASE = new InjectionToken<(courseId: string) => string[]>(
  'MANAGE_MARKET_BASE',
  {
    providedIn: 'root',
    factory:
      () =>
      (courseId: string): string[] => ['/courses', courseId, 'market'],
  },
);

/** Base path of the professor's market inside the course shell. */
export function injectManageMarketLink(): (
  courseId: string,
  ...segments: (string | number)[]
) => (string | number)[] {
  const base = inject(MANAGE_MARKET_BASE);
  return (courseId, ...segments) => [...base(courseId), ...segments];
}

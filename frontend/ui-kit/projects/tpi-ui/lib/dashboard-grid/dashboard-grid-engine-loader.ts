import { InjectionToken } from '@angular/core';

/** Module shape of the lazily loaded dashboard grid engine. */
export type DashboardGridEngineModule = typeof import('./dashboard-grid-engine');

/**
 * Loads the dashboard grid engine chunk. Internal: never exported from `public-api.ts`.
 * Exists so Vitest specs can inject a deterministic fake engine without mocking dynamic imports.
 */
export const DASHBOARD_GRID_ENGINE_LOADER = new InjectionToken<
  () => Promise<DashboardGridEngineModule>
>('DASHBOARD_GRID_ENGINE_LOADER', {
  providedIn: 'root',
  factory: () => () => import('./dashboard-grid-engine'),
});

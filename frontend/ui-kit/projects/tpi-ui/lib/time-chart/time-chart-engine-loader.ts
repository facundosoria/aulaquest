import { InjectionToken } from '@angular/core';

/** Module shape of the lazily loaded chart engine. */
export type TimeChartEngineModule = typeof import('./time-chart-engine');

/**
 * Loads the chart engine chunk. Internal: it is not exported from the public API. It exists so a
 * spec can provide its own loader, which the Angular test runner cannot do by mocking a relative
 * dynamic import.
 */
export const TIME_CHART_ENGINE_LOADER = new InjectionToken<() => Promise<TimeChartEngineModule>>(
  'TIME_CHART_ENGINE_LOADER',
  { providedIn: 'root', factory: () => () => import('./time-chart-engine') },
);

import { GridStack } from 'gridstack';

/*
 * The GridStack core side of `GenericDashboardGrid`, isolated in its own module and loaded via
 * dynamic `import()` so consumers who do not render a dashboard grid pay zero initial bundle cost.
 * Never exported from `public-api.ts`.
 */
export { GridStack };

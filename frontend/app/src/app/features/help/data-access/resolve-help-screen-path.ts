/** Longest path the backend stores (`help_feature_routes.route`). */
const MAX_ROUTE_LENGTH = 200;

/** What the backend accepts too: a path of the app, never a URL. */
const APP_PATH = /^\/[A-Za-z0-9._~/-]*$/;

/**
 * The route of a guide's screen, or null when it cannot be trusted. The backend stores it, but a
 * path that came over the network becomes a `routerLink`, so it is checked here too: it must be a
 * plain path of the app (no scheme, no host, no `..`, no `//`). The app's own `**` route answers
 * for a path no screen has, so a stale route lands on "not found" rather than somewhere else.
 *
 * The router config is not walked: the app's screens are lazy children under `o/:slug`, which a
 * config walk cannot see until they load.
 */
export function resolveHelpScreenPath(route: string | null | undefined): string | null {
  if (!route || route.length > MAX_ROUTE_LENGTH || !APP_PATH.test(route)) return null;
  if (route.includes('//') || route.split('/').includes('..')) return null;
  return route;
}

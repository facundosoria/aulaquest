import { environment } from '../../../environments/environment';

/** Readable cookies the local proxy turns into gateway identity headers. */
const USER_COOKIE = 'fu_dev_uid';
const ROLES_COOKIE = 'fu_dev_roles';

/**
 * Publishes the signed-in person for the local notifications proxy.
 * The access token stays in the HttpOnly `fu_at` cookie, which JavaScript cannot read.
 * WebSocket and SSE cannot set `X-User-Id` either, so the dev server reads these cookies
 * and injects the headers the microservice expects. Production does not set them:
 * the gateway reads `fu_at` and injects the headers itself.
 */
export function publishDevGatewayIdentity(userId: string, roles: readonly string[]): void {
  if (environment.production || typeof document === 'undefined') {
    return;
  }
  writeCookie(USER_COOKIE, userId);
  writeCookie(ROLES_COOKIE, roles.filter(role => role.length > 0).join(','));
}

/** Drops the dev identity cookies on logout. */
export function clearDevGatewayIdentity(): void {
  if (typeof document === 'undefined') {
    return;
  }
  expireCookie(USER_COOKIE);
  expireCookie(ROLES_COOKIE);
}

function writeCookie(name: string, value: string): void {
  document.cookie = `${name}=${encodeURIComponent(value)}; Path=/; SameSite=Lax`;
}

function expireCookie(name: string): void {
  document.cookie = `${name}=; Path=/; Max-Age=0; SameSite=Lax`;
}

import { environment } from '../../../../../../environments/environment';

/**
 * URL prefix of every Backoffice service endpoint (parameters, reports, audit, LLM).
 * The API Gateway only publishes the service under `/api/backoffice/**`.
 * The trailing slash keeps lookalike paths such as `/api/backoffices` out of scope.
 */
export const BACKOFFICE_API_PREFIX = `${environment.apiUrl}/backoffice/`;

const BACKOFFICE_BASE = `${environment.apiUrl}/backoffice`;

/**
 * Returns true when the request URL matches a Backoffice-owned endpoint
 * (`/api/backoffice`), either as an exact root path, with sub-routes
 * (`/api/backoffice/...`), or with query parameters (`/api/backoffice?...`).
 * It is built from `environment.apiUrl`, matching relative or base-prefixed URLs,
 * while strictly rejecting lookalikes (e.g. `/api/backoffices`) and other teams' endpoints.
 */
export function isAdminApiRequest(url: string): boolean {
  return (
    url === BACKOFFICE_BASE ||
    url.startsWith(`${BACKOFFICE_BASE}/`) ||
    url.startsWith(`${BACKOFFICE_BASE}?`)
  );
}

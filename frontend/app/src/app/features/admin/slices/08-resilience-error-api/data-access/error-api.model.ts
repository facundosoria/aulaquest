/**
 * Spring Boot Backoffice administration error response contract.
 *
 * Architectural Note on distinction from ApiErrorResponse:
 * The platform standard API error envelope defined in `src/app/core/models/api-response.model.ts` (`ApiErrorResponse`)
 * specifies `{ code: string, message: string, details?: Record<string, unknown>, timestamp: string }`.
 *
 * In contrast, the administration / Backoffice microservice (`/api/backoffice/*`) returns the default
 * Spring Boot web error structure modeled here as `ErrorApi` (`timestamp`, `status`, `error`, `message`).
 * Modeling this distinctly in this slice prevents leaking Backoffice-specific error shapes into core contracts
 * while providing type-safe resilience and normalization for backoffice features.
 */
export interface ErrorApi {
  timestamp: string;
  status: number;
  error: string;
  message: string;
}

/**
 * Toast / callout notification model displayed in the administration feature UI.
 */
export interface AdminNotification {
  id: string;
  type: 'error' | 'warning' | 'success' | 'info';
  title: string;
  message: string;
  status?: number;
  timestamp: string;
}

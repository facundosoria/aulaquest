/**
 * One account of the admin chat directory, as
 * `GET /api/chat/admin/users` returns it
 * (tpi-notifications, snake_case on the wire; the interceptor turns it camelCase).
 * The field `id` maps from the wire's `user_id`.
 */
export interface DirectoryUser {
  readonly id: string;
  readonly firstNames: string;
  readonly lastNames: string;
  readonly fullName: string;
  readonly email: string;
  readonly role: string;
  readonly legajo?: string;
}

/**
 * Paginated response from `GET /api/chat/admin/users`.
 */
export interface DirectorySearchPage {
  readonly content: readonly DirectoryUser[];
  readonly page: number;
  readonly size: number;
  readonly totalElements: number;
  readonly totalPages: number;
}

/** Minimum characters required before the admin search fires a request. */
export const ADMIN_SEARCH_MIN_LENGTH = 2;

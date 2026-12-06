/**
 * Standard backend response envelope for single-item endpoints.
 * @template T Type of the payload enclosed in `data`.
 */
export interface ApiResponse<T> {
  data: T;
  message?: string;
  success: boolean;
  timestamp: string;
}

/**
 * Standard pagination metadata returned by list queries.
 */
export interface PaginationMeta {
  page: number;
  pageSize: number;
  totalItems: number;
  totalPages: number;
}

/**
 * Standard backend response envelope for paginated collections.
 * @template T Type of individual items in the `data` array.
 */
export interface PaginatedResponse<T> {
  data: T[];
  pagination: PaginationMeta;
  success: boolean;
  message?: string;
  timestamp: string;
}

/**
 * Standard API error contract returned by backend microservices and interceptors.
 */
export interface ApiErrorResponse {
  code: string;
  message: string;
  details?: Record<string, unknown>;
  timestamp: string;
}

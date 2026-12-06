import { AccountStatus, Role } from '../../../core/models/auth.model';

export interface AdminUser {
  id: string;
  /** Opaque reference for public URLs, so that they do not carry the internal id. */
  publicRef?: string | null;
  firstNames: string;
  lastNames: string;
  email: string;
  role: Role;
  accountStatus: AccountStatus;
  legajo?: string;
  createdAt?: string;
  /** Presigned GET url (valid ~1h), or null when the account has no avatar. */
  avatarUrl?: string | null;
}

/** Body of `PATCH /api/users/{id}/role` (users-service `RoleChangeRequest`, one role per account). */
export interface ChangeRoleRequest {
  role: Role;
}

export interface DeleteUserRequest {
  password: string;
  twoFactorCode: string;
  usernameConfirmation: string;
}

export type WhitelistRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'EXPIRED';

export interface WhitelistRequest {
  id: string;
  email: string;
  requestedBy?: string;
  status: WhitelistRequestStatus;
  reason?: string;
  rejectionReason?: string;
  createdAt?: string;
  reviewedAt?: string;
  expiresAt?: string;
}

/**
 * Matches the backend `RequestSummaryResponse` (`GET /whitelist/requests/summary`): counts of the
 * whole review queue by persisted status. Overdue requests stay `pending` until the expiration job runs.
 */
export interface WhitelistRequestsSummary {
  totalElements: number;
  pending: number;
  approved: number;
  rejected: number;
  expired: number;
}

export interface CreateWhitelistRequest {
  email: string;
  reason?: string;
}

/** Role a whitelist entry can grant. An ADMIN may invite ADMIN, GESTOR, or PROFESSOR. */
export type WhitelistableRole = 'ADMIN' | 'GESTOR' | 'PROFESSOR';

/** Filters and order the whitelist listing accepts (`GET /whitelist`). */
export interface WhitelistListQuery {
  /** Literal contains over the whole whitelist. */
  email?: string;
  /** Keeps the entries of any of these roles. */
  roles?: readonly WhitelistableRole[];
  sort?: 'createdAt' | 'email';
  direction?: 'asc' | 'desc';
}

/** Matches the backend `AddEmailRequest` record (ADMIN/GESTOR direct add). */
export interface AddEmailRequest {
  email: string;
  role: WhitelistableRole;
}

/** Row of the whitelist itself (ADMIN/GESTOR CRUD) — GET /api/users/whitelist. */
export interface WhitelistEntry {
  id: string;
  email: string;
  role: WhitelistableRole;
  createdAt?: string;
  invitation?: {
    id: string;
    state:
      | 'ISSUED'
      | 'REGISTERING'
      | 'OTP_PENDING'
      | 'VERIFIED'
      | 'SUPERSEDED'
      | 'REVOKED'
      | 'EXPIRED'
      | 'LOCKED';
    expiresAt: string;
  } | null;
}

/** `GET /api/users`: one page of active accounts (envelope uses `items`, unlike `/paged`). */
export interface UserDirectoryPage {
  items: AdminUser[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** Sortable columns accepted by `GET /api/users/paged`. */
export type UsersListSortKey = 'name' | 'email' | 'createdAt' | 'role' | 'status';

/** Query parameters accepted by `GET /api/users/paged`. */
export interface UsersListQuery {
  page: number;
  size: number;
  q?: string;
  roles?: readonly string[];
  statuses?: readonly string[];
  sort: UsersListSortKey;
  direction: 'asc' | 'desc';
}

/** One server-side page of active whitelist entries. */
export interface WhitelistPageResponse {
  content: WhitelistEntry[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** One server-side page of the review queue (`GET /whitelist/requests/paged`). */
export interface WhitelistRequestPageResponse {
  content: WhitelistRequest[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** Matches the backend `ResolveWhitelistRequest` record. */
export interface ReviewWhitelistRequest {
  approve: boolean;
  rejectionReason?: string;
}

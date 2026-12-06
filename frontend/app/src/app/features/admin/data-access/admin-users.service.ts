import { Injectable, inject } from '@angular/core';
import { HttpContext } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API } from '../../../core/config/api.config';
import { HttpGenericService, MAX_DIRECTORY_PAGE_SIZE, fetchAllPages } from '../../../core/http';
import { SKIP_ERROR_TOAST, skipErrorToast } from '../../../core/interceptors/auth.interceptor';
import { AccountStatus } from '../../../core/models/auth.model';
import { SpringPage } from '../../../core/pagination/pagination';
import {
  AddEmailRequest,
  AdminUser,
  ChangeRoleRequest,
  CreateWhitelistRequest,
  DeleteUserRequest,
  ReviewWhitelistRequest,
  UserDirectoryPage,
  UsersListQuery,
  WhitelistListQuery,
  WhitelistPageResponse,
  WhitelistRequest,
  WhitelistRequestPageResponse,
  WhitelistRequestStatus,
} from './admin-users.model';

@Injectable({ providedIn: 'root' })
export class AdminUsersService {
  private readonly http = inject(HttpGenericService);

  /**
   * ADMIN directory — GET /api/users (active accounts, newest first). The endpoint answers one
   * page envelope (`items`, max 100 per page), so every page is read: the callers sort, filter or
   * count the whole directory in the client.
   * @param options `quiet` skips the interceptor's error toast, for a caller that explains the failure itself.
   */
  listUsers(options: { quiet?: boolean } = {}): Observable<AdminUser[]> {
    return fetchAllPages(page =>
      this.http.get<UserDirectoryPage>(API.users, {
        params: { page, size: MAX_DIRECTORY_PAGE_SIZE },
        context: new HttpContext().set(SKIP_ERROR_TOAST, options.quiet ?? false),
      }),
    );
  }

  /**
   * Server-paginated, filtered and sorted user directory — `GET /api/users/paged`.
   * @param query pagination, search, role/status filters and sort parameters
   * @param options `quiet` skips the interceptor's error toast, for a caller that explains the failure itself.
   */
  listUsersPage(
    query: UsersListQuery,
    options: { quiet?: boolean } = {},
  ): Observable<SpringPage<AdminUser>> {
    const params: Record<string, string | number> = {
      page: query.page,
      size: query.size,
      sort: query.sort,
      direction: query.direction,
    };
    const q = query.q?.trim();
    if (q) params['q'] = q;
    if (query.roles?.length) params['role'] = query.roles.join(',');
    if (query.statuses?.length) params['status'] = query.statuses.join(',');
    return this.http.get<SpringPage<AdminUser>>(API.usersPaged, {
      params,
      context: new HttpContext().set(SKIP_ERROR_TOAST, options.quiet ?? false),
    });
  }

  /**
   * How many accounts are in an account state — GET /api/users/paged?status=...&size=1.
   * Only `totalElements` is read, so a count never downloads the directory.
   * @param status account state to count
   * @param options `quiet` skips the interceptor's error toast, for a caller that explains the failure itself.
   */
  countUsersByStatus(status: AccountStatus, options: { quiet?: boolean } = {}): Observable<number> {
    return this.http
      .get<SpringPage<AdminUser>>(API.usersPaged, {
        params: { status, size: 1 },
        context: new HttpContext().set(SKIP_ERROR_TOAST, options.quiet ?? false),
      })
      .pipe(map(page => page.totalElements));
  }

  /** The delete modal explains every failure itself, so there is no global toast. */
  deleteUser(id: string, body: DeleteUserRequest): Observable<void> {
    return this.http.deleteWithBody<void, DeleteUserRequest>(API.userById(id), body, {
      context: skipErrorToast(),
    });
  }

  /** The role drawer explains every failure itself, so there is no global toast. */
  changeRole(id: string, body: ChangeRoleRequest): Observable<AdminUser> {
    return this.http.patch<AdminUser, ChangeRoleRequest>(API.userRole(id), body, {
      context: skipErrorToast(),
    });
  }

  createWhitelistRequest(body: CreateWhitelistRequest): Observable<WhitelistRequest> {
    return this.http.post<WhitelistRequest, CreateWhitelistRequest>(API.whitelistRequests, body);
  }

  /**
   * ADMIN/GESTOR direct add — POST /api/users/whitelist (DEC-29). Both callers (the new user
   * drawer and the whitelist page) explain every failure themselves, so there is no global toast.
   */
  addEmailToWhitelist(body: AddEmailRequest): Observable<{ id: string }> {
    return this.http.post<{ id: string }, AddEmailRequest>(API.whitelist, body, {
      context: skipErrorToast(),
    });
  }

  /**
   * ADMIN/GESTOR whitelist page — GET /api/users/whitelist.
   * @param query optional email search, roles and order, applied by the backend across the whole
   *   whitelist before counting and paging. Blank or empty ones are left out, so a plain page
   *   request stays the legacy `page`/`size` call.
   * The page explains the failure itself, so there is no global toast.
   */
  listWhitelist(
    page = 0,
    size = 10,
    query: WhitelistListQuery = {},
  ): Observable<WhitelistPageResponse> {
    const params: Record<string, string | number> = { page, size };
    const email = query.email?.trim();
    if (email) params['email'] = email;
    if (query.roles?.length) params['role'] = query.roles.join(',');
    if (query.sort) {
      params['sort'] = query.sort;
      params['direction'] = query.direction ?? 'asc';
    }
    return this.http.get<WhitelistPageResponse>(API.whitelist, {
      params,
      context: skipErrorToast(),
    });
  }

  /**
   * ADMIN/GESTOR remove from whitelist — DELETE /api/users/whitelist/{id}. The whitelist page
   * words the failure in its own toast, so the global one would repeat it.
   */
  removeWhitelistEntry(id: string): Observable<void> {
    return this.http.delete<void>(`${API.whitelist}/${id}`, { context: skipErrorToast() });
  }

  /** Reissues an expired invitation for an existing whitelist entry. */
  resendStaffInvitation(id: string): Observable<unknown> {
    return this.http.post<unknown, Record<string, never>>(API.staffInvitationResend(id), {});
  }

  /**
   * ADMIN/GESTOR review queue — every request, read through GET /api/users/whitelist/requests/paged
   * (the unpaginated route is not used). The whitelist page splits pending/resolved in the client.
   * Skips the interceptor's toast: the whitelist page explains the failure in its own callout.
   */
  listWhitelistRequests(): Observable<WhitelistRequest[]> {
    return fetchAllPages(page =>
      // No `size`: the route's default and ceiling are a deployment setting
      // (`users.pagination.default-size` / `max-size`), so the server picks the size it supports
      // and the walk follows the `totalPages` it answers.
      this.listWhitelistRequestsPage({ page, size: null, quiet: true }).pipe(
        map(body => ({ items: body.content, totalPages: body.totalPages })),
      ),
    );
  }

  /**
   * One page of the review queue, newest first, optionally narrowed to one status —
   * GET /api/users/whitelist/requests/paged. Its `totalElements` counts the whole filtered
   * queue, so a caller can show "N pending" without downloading every request.
   * `quiet` skips the interceptor's error toast, for a caller that explains the failure itself.
   * `size: null` sends no size, so the server applies its configured default.
   */
  listWhitelistRequestsPage(
    options: {
      status?: WhitelistRequestStatus | readonly WhitelistRequestStatus[];
      page?: number;
      size?: number | null;
      quiet?: boolean;
    } = {},
  ): Observable<WhitelistRequestPageResponse> {
    const params: Record<string, string | number> = { page: options.page ?? 0 };
    if (options.size !== null) params['size'] = options.size ?? 10;
    if (typeof options.status === 'string') {
      params['status'] = options.status;
    } else if (options.status?.length) {
      params['status'] = options.status.join(',');
    }
    return this.http.get<WhitelistRequestPageResponse>(API.whitelistRequestsPaged, {
      params,
      context: new HttpContext().set(SKIP_ERROR_TOAST, options.quiet ?? false),
    });
  }

  /** The whitelist page words the failure in its own toast, so the global one would repeat it. */
  reviewWhitelistRequest(id: string, body: ReviewWhitelistRequest): Observable<void> {
    return this.http.patch<void, ReviewWhitelistRequest>(API.whitelistRequestById(id), body, {
      context: skipErrorToast(),
    });
  }
}

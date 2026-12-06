import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { ApiResponse, PaginatedResponse } from '../../../core/models';

import {
  GitCredential,
  GitCredentialActivity,
  GitCredentialActivityFilters,
  GitCredentialFilters,
  GitCredentialGroup,
  GitCredentialGroupFilters,
  GitCredentialMetadataPatch,
  GitCredentialRevocationResult,
  GitCredentialRevocationSelector,
  GitCredentialSummary,
} from './git-credentials.models';

/** Base of the personal Git credential routes; `HttpGenericService` prefixes `/api`. */
export const GIT_CREDENTIALS_API_PATH = '/practical-challenge/git-local';

const AUTHORIZATIONS = `${GIT_CREDENTIALS_API_PATH}/authorizations`;
const GROUPS = `${GIT_CREDENTIALS_API_PATH}/credential-groups`;
const ACTIVITY = `${GIT_CREDENTIALS_API_PATH}/activity`;

/** Query values as the service names them: snake_case, because the case converter ignores queries. */
type QueryParams = Record<string, string | number | boolean>;

const definedParams = (
  entries: readonly [string, string | number | boolean | undefined][],
): QueryParams => {
  const params: QueryParams = {};
  for (const [key, value] of entries) {
    if (value !== undefined) params[key] = value;
  }
  return params;
};

/**
 * Data access of the personal Git credentials of the profile: credentials, groups, summary and
 * audit history, plus the metadata/revocation mutations.
 *
 * Queries are `httpResource`s that follow the signals read in their request function; undefined
 * holds the request so an organization or capability boundary never fires a stale one. Mutations
 * are Observables fired by the screen. Every request carries `SKIP_ERROR_TOAST`: the screen shows
 * each failure in place and the global toast would duplicate it.
 */
@Injectable({ providedIn: 'root' })
export class GitCredentialsService {
  private readonly httpService = inject(HttpGenericService);

  /** One filtered page of own credentials; undefined holds the request. */
  credentialsResource(
    filters: () => GitCredentialFilters | undefined,
  ): HttpResourceRef<PaginatedResponse<GitCredential> | undefined> {
    return this.httpService.resource<PaginatedResponse<GitCredential>>(() => {
      const current = filters();
      return (
        current && {
          url: AUTHORIZATIONS,
          params: definedParams([
            ['q', current.q],
            ['status', current.status],
            ['access_mode', current.accessMode],
            ['challenge_id', current.challengeId],
            ['group_id', current.groupId],
            ['ungrouped', current.ungrouped],
            ['sort', current.sort],
            ['page', current.page],
            ['page_size', current.pageSize],
          ]),
          context: skipErrorToast(),
        }
      );
    });
  }

  /** Unfiltered own totals; `enabled` false holds the request. */
  summaryResource(
    enabled: () => boolean,
  ): HttpResourceRef<ApiResponse<GitCredentialSummary> | undefined> {
    return this.httpService.resource<ApiResponse<GitCredentialSummary>>(() =>
      enabled() ? { url: `${AUTHORIZATIONS}/summary`, context: skipErrorToast() } : undefined,
    );
  }

  /** One filtered page of own groups; undefined holds the request. */
  groupsResource(
    filters: () => GitCredentialGroupFilters | undefined,
  ): HttpResourceRef<PaginatedResponse<GitCredentialGroup> | undefined> {
    return this.httpService.resource<PaginatedResponse<GitCredentialGroup>>(() => {
      const current = filters();
      return (
        current && {
          url: GROUPS,
          params: definedParams([
            ['q', current.q],
            ['page', current.page],
            ['page_size', current.pageSize],
          ]),
          context: skipErrorToast(),
        }
      );
    });
  }

  /** One filtered page of the audit history; undefined holds the request. */
  activityResource(
    filters: () => GitCredentialActivityFilters | undefined,
  ): HttpResourceRef<PaginatedResponse<GitCredentialActivity> | undefined> {
    return this.httpService.resource<PaginatedResponse<GitCredentialActivity>>(() => {
      const current = filters();
      return (
        current && {
          url: ACTIVITY,
          params: definedParams([
            ['authorization_id', current.authorizationId],
            ['group_id', current.groupId],
            ['action', current.action],
            ['outcome', current.outcome],
            ['from', current.from],
            ['to', current.to],
            ['page', current.page],
            ['page_size', current.pageSize],
          ]),
          context: skipErrorToast(),
        }
      );
    });
  }

  /** One credential; undefined holds the request. */
  credentialResource(
    id: () => string | undefined,
  ): HttpResourceRef<ApiResponse<GitCredential> | undefined> {
    return this.httpService.resource<ApiResponse<GitCredential>>(() => {
      const current = id();
      return current
        ? { url: `${AUTHORIZATIONS}/${encodeURIComponent(current)}`, context: skipErrorToast() }
        : undefined;
    });
  }

  /** Renames and/or groups a credential; expiration is not part of the contract. */
  updateCredential(
    id: string,
    patch: GitCredentialMetadataPatch,
  ): Observable<ApiResponse<GitCredential>> {
    return this.httpService.patch<ApiResponse<GitCredential>>(
      `${AUTHORIZATIONS}/${encodeURIComponent(id)}`,
      patch,
      { context: skipErrorToast() },
    );
  }

  /** Reduces an ACTIVE READ_WRITE credential to READ_ONLY; there is no upgrade. */
  reduceAccess(id: string): Observable<ApiResponse<GitCredential>> {
    return this.httpService.patch<ApiResponse<GitCredential>>(
      `${AUTHORIZATIONS}/${encodeURIComponent(id)}/access-mode`,
      { accessMode: 'READ_ONLY' },
      { context: skipErrorToast() },
    );
  }

  /** Revokes the selected IDs, one group, or every own key of the current organization. */
  revokeCredentials(
    selector: GitCredentialRevocationSelector,
  ): Observable<ApiResponse<GitCredentialRevocationResult>> {
    return this.httpService.post<ApiResponse<GitCredentialRevocationResult>>(
      `${AUTHORIZATIONS}/revocations`,
      selector,
      { context: skipErrorToast() },
    );
  }

  /** Revokes one credential; the contract answers 204 with no body. */
  revokeCredential(id: string): Observable<void> {
    return this.httpService.delete<void>(`${AUTHORIZATIONS}/${encodeURIComponent(id)}`, {
      context: skipErrorToast(),
    });
  }

  createGroup(name: string): Observable<ApiResponse<GitCredentialGroup>> {
    return this.httpService.post<ApiResponse<GitCredentialGroup>>(
      GROUPS,
      { name },
      {
        context: skipErrorToast(),
      },
    );
  }

  renameGroup(id: string, name: string): Observable<ApiResponse<GitCredentialGroup>> {
    return this.httpService.patch<ApiResponse<GitCredentialGroup>>(
      `${GROUPS}/${encodeURIComponent(id)}`,
      { name },
      { context: skipErrorToast() },
    );
  }

  /** Deletes a group: revokes its keys and cancels pending bootstraps, keeping the history. */
  deleteGroup(id: string): Observable<ApiResponse<GitCredentialRevocationResult>> {
    return this.httpService.delete<ApiResponse<GitCredentialRevocationResult>>(
      `${GROUPS}/${encodeURIComponent(id)}`,
      { context: skipErrorToast() },
    );
  }
}

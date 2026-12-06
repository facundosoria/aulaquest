import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { skipErrorToast } from '../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import {
  AccessScope,
  AccountAccess,
  CreateOrganizationPackRequest,
  EffectivePermissions,
  PermissionCatalogueItem,
  PermissionEffect,
  PermissionPack,
  PermissionRole,
  RolePermissionPack,
} from './access-admin.models';

/**
 * Options of a request whose failure the screen shows itself, so the global toast is skipped.
 * A new context per request, because the interceptor writes to it.
 */
function quiet(): { context: HttpContext } {
  return { context: skipErrorToast() };
}

/**
 * Read and mutation operations for organization and platform permission administration. Every
 * request skips the global toast: each screen shows the failure of its reads and of every change
 * next to it (access denied, conflicts, validation), or absorbs a read it can do without (see
 * `catalogue`).
 */
@Injectable({ providedIn: 'root' })
export class AccessAdminService {
  private readonly http = inject(HttpGenericService);

  /**
   * The account access page and the permissions page show a failed catalogue; the platform
   * accounts page absorbs it (a pack then lists its permission codes instead of their names).
   */
  catalogue(
    scope: () => AccessScope | undefined,
  ): HttpResourceRef<readonly PermissionCatalogueItem[] | undefined> {
    return this.http.resource(() => {
      const value = scope();
      if (!value) return undefined;
      return {
        url:
          value === 'platform'
            ? API.platformPermissionCatalogue
            : API.organizationPermissionCatalogue,
        ...quiet(),
      };
    });
  }

  /**
   * Its three readers show a failure: the permissions page (its error state), the account access
   * page (a callout over «Agregar pack») and the platform accounts page (a callout that holds the
   * invitation).
   */
  packs(
    scope: () => AccessScope | undefined,
  ): HttpResourceRef<readonly PermissionPack[] | undefined> {
    return this.http.resource(() => {
      const value = scope();
      if (!value) return undefined;
      return { url: value === 'platform' ? API.platformPacks : API.organizationPacks, ...quiet() };
    });
  }

  /** Its only reader, the account access page, stops the editor with an error and a retry. */
  rolePack(
    scope: () => AccessScope,
    role: () => PermissionRole | undefined,
  ): HttpResourceRef<RolePermissionPack | undefined> {
    return this.http.resource(() => {
      let url: string;
      if (scope() === 'platform') {
        url = API.platformPermissionRole('PLATFORM_SUPER_ADMIN');
      } else {
        const roleValue = role();
        if (!roleValue) return undefined;
        url = API.organizationPermissionRole(roleValue);
      }
      return { url, ...quiet() };
    });
  }

  /** The account access page shows a failed read with a retry. */
  accountAccess(
    scope: () => AccessScope,
    userId: () => string | undefined,
  ): HttpResourceRef<AccountAccess | undefined> {
    return this.http.resource(() => {
      const id = userId();
      if (!id) return undefined;
      const url =
        scope() === 'platform' ? API.platformAccountAccess(id) : API.organizationAccountAccess(id);
      return { url, ...quiet() };
    });
  }

  /** The account access page shows a failed read with a retry. */
  effectivePermissions(
    scope: () => AccessScope,
    userId: () => string | undefined,
  ): HttpResourceRef<EffectivePermissions | undefined> {
    return this.http.resource(() => {
      const id = userId();
      if (!id) return undefined;
      const url =
        scope() === 'platform'
          ? API.platformAccountEffectivePermissions(id)
          : API.organizationAccountEffectivePermissions(id);
      return { url, ...quiet() };
    });
  }

  createPack(scope: AccessScope, body: CreateOrganizationPackRequest): Observable<PermissionPack> {
    const endpoint = scope === 'platform' ? API.platformPacks : API.organizationPacks;
    return this.http.post<PermissionPack, CreateOrganizationPackRequest>(endpoint, body, quiet());
  }

  updatePlatformPack(
    packId: string,
    body: CreateOrganizationPackRequest,
  ): Observable<PermissionPack> {
    return this.http.put<PermissionPack, CreateOrganizationPackRequest>(
      API.platformPack(packId),
      body,
      quiet(),
    );
  }

  updatePackPermissions(
    scope: AccessScope,
    packId: string,
    permissions: readonly string[],
  ): Observable<void> {
    const endpoint =
      scope === 'platform'
        ? API.platformPackPermissions(packId)
        : API.organizationPackPermissions(packId);
    return this.http.put<void, { permissions: readonly string[] }>(
      endpoint,
      { permissions },
      quiet(),
    );
  }

  /** Drops the organization's customization of a factory pack. */
  resetPackPermissions(packId: string): Observable<void> {
    return this.http.delete<void>(API.organizationPackPermissions(packId), quiet());
  }

  deletePack(scope: AccessScope, packId: string): Observable<void> {
    const endpoint = scope === 'platform' ? API.platformPack(packId) : API.organizationPack(packId);
    return this.http.delete<void>(endpoint, quiet());
  }

  setPackDefault(
    scope: AccessScope,
    packId: string,
    role: PermissionRole | null,
  ): Observable<void> {
    const endpoint =
      scope === 'platform' ? API.platformPackDefault(packId) : API.organizationPackDefault(packId);
    return this.http.put<void, { default_for_role: PermissionRole | null }>(
      endpoint,
      { default_for_role: role },
      quiet(),
    );
  }

  assignPack(scope: AccessScope, userId: string, packId: string): Observable<void> {
    const endpoint =
      scope === 'platform'
        ? API.platformAccountPack(userId, packId)
        : API.organizationAccountPack(userId, packId);
    return this.http.put<void>(endpoint, null, quiet());
  }

  removePack(scope: AccessScope, userId: string, packId: string): Observable<void> {
    const endpoint =
      scope === 'platform'
        ? API.platformAccountPack(userId, packId)
        : API.organizationAccountPack(userId, packId);
    return this.http.delete<void>(endpoint, quiet());
  }

  setPermission(
    scope: AccessScope,
    userId: string,
    permissionCode: string,
    effect: PermissionEffect,
  ): Observable<void> {
    const endpoint =
      scope === 'platform'
        ? API.platformAccountPermission(userId, permissionCode)
        : API.organizationAccountPermission(userId, permissionCode);
    return this.http.put<void, { effect: PermissionEffect }>(endpoint, { effect }, quiet());
  }

  clearPermission(scope: AccessScope, userId: string, permissionCode: string): Observable<void> {
    const endpoint =
      scope === 'platform'
        ? API.platformAccountPermission(userId, permissionCode)
        : API.organizationAccountPermission(userId, permissionCode);
    return this.http.delete<void>(endpoint, quiet());
  }
}

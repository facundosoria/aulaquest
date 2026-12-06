import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { Observable, from, map, switchMap, throwError } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService, putFileToPresignedUrl, skipErrorToast } from '../../../core/http';
import {
  CreatePlatformOrganizationRequest,
  OrganizationLogoUploadUrl,
  PlatformOrganization,
  PlatformOrganizationPage,
  UpdatePlatformOrganizationBrandingRequest,
} from './platform-organizations.models';
import { UpdateOrganizationEmailDomainsRequest } from './organization-domains.models';
import { LOGO_MAX_BYTES, LogoTooLargeError, downscaleLogo } from './organization-logo.models';
import { readAllItems } from './read-all-items';

/** Rows asked per request when the whole directory is read. */
const READ_SIZE = 100;

/**
 * Options of a request whose failure the screen shows itself, so the global toast is skipped.
 * A new context per request, because the interceptor writes to it.
 */
function quiet(): { context: HttpContext } {
  return { context: skipErrorToast() };
}

/**
 * Users API for platform organization management. The list, create and detail screens show every
 * failure themselves (forbidden, not found, conflict, validation in the form), so no request
 * toasts.
 */
@Injectable({ providedIn: 'root' })
export class PlatformOrganizationsService {
  private readonly http = inject(HttpGenericService);

  /** Every organization, read page by page: the API filters nothing, so the screen searches the set. */
  all(enabled: () => boolean): ResourceRef<PlatformOrganizationPage | undefined> {
    return rxResource({
      params: () => (enabled() ? true : undefined),
      stream: () =>
        readAllItems<PlatformOrganization>(page =>
          this.http.get<PlatformOrganizationPage>(
            `${API.platformOrganizations}?page=${page}&size=${READ_SIZE}`,
            quiet(),
          ),
        ),
    });
  }

  /** Loads one organization for its routed detail screen. */
  organization(id: () => string | undefined): HttpResourceRef<PlatformOrganization | undefined> {
    return this.http.resource<PlatformOrganization>(() => {
      const value = id();
      return value ? { url: API.platformOrganization(value), ...quiet() } : undefined;
    });
  }

  /** Creates an organization and asks Users to issue its first administrator invitation. */
  create(body: CreatePlatformOrganizationRequest): Observable<PlatformOrganization> {
    return this.http.post<PlatformOrganization, CreatePlatformOrganizationRequest>(
      API.platformOrganizations,
      body,
      quiet(),
    );
  }

  /** Suspends an organization and revokes its active sessions. */
  suspend(id: string): Observable<void> {
    return this.http.post<void>(API.suspendPlatformOrganization(id), {}, quiet());
  }

  /** Reactivates an organization; its users must sign in again. */
  reactivate(id: string): Observable<void> {
    return this.http.post<void>(API.reactivatePlatformOrganization(id), {}, quiet());
  }

  /** Replaces the full set of email domains allowed for an organization. */
  updateAllowedEmailDomains(
    id: string,
    body: UpdateOrganizationEmailDomainsRequest,
  ): Observable<void> {
    return this.http.put<void, UpdateOrganizationEmailDomainsRequest>(
      API.platformOrganizationEmailDomains(id),
      body,
      quiet(),
    );
  }

  /** Whether students of the organization must link a Git provider to finish onboarding. */
  gitLinkRequired(
    id: () => string | undefined,
  ): HttpResourceRef<{ gitLinkRequired: boolean } | undefined> {
    return this.http.resource<{ gitLinkRequired: boolean }>(() => {
      const value = id();
      return value
        ? { url: API.platformOrganizationGitLinkSettings(value), ...quiet() }
        : undefined;
    });
  }

  /** Changes the Git link requirement of an organization; users-service answers with the new value. */
  updateGitLinkRequired(id: string, gitLinkRequired: boolean): Observable<void> {
    return this.http
      .put<{ gitLinkRequired: boolean }, { gitLinkRequired: boolean }>(
        API.platformOrganizationGitLinkSettings(id),
        { gitLinkRequired },
        quiet(),
      )
      .pipe(map(() => undefined));
  }

  /** Replaces the login name and accent color shown for an organization; the logo has its own endpoints. */
  updateBranding(id: string, body: UpdatePlatformOrganizationBrandingRequest): Observable<void> {
    return this.http.put<void, UpdatePlatformOrganizationBrandingRequest>(
      API.platformOrganizationBranding(id),
      body,
      quiet(),
    );
  }

  /** Step 1 of a logo upload: asks users-service for a presigned PUT url. The form shows the error. */
  requestLogoUpload(file: File): Observable<OrganizationLogoUploadUrl> {
    return this.http.post<OrganizationLogoUploadUrl>(
      API.platformOrganizationLogoUploadUrl,
      { contentType: file.type, size: file.size },
      quiet(),
    );
  }

  /** Step 3: tells users-service the object is uploaded; it replaces the previous logo. */
  confirmLogo(id: string, key: string): Observable<PlatformOrganization> {
    return this.http.put<PlatformOrganization>(API.platformOrganizationLogo(id), { key }, quiet());
  }

  /** Removes the stored logo; the organization falls back to its initials. */
  deleteLogo(id: string): Observable<void> {
    return this.http.delete<void>(API.platformOrganizationLogo(id), quiet());
  }

  /** Existing organization: presign, PUT the bytes, confirm; emits the updated organization. */
  uploadLogo(id: string, file: File): Observable<PlatformOrganization> {
    return this.uploadLogoFile(file).pipe(switchMap(key => this.confirmLogo(id, key)));
  }

  /** Shared by create and edit: shrink (then enforce the size cap on the result), presign and PUT the bytes; emits the storage key. */
  uploadLogoFile(file: File): Observable<string> {
    return from(downscaleLogo(file)).pipe(
      switchMap(small =>
        small.size > LOGO_MAX_BYTES
          ? throwError(() => new LogoTooLargeError())
          : this.requestLogoUpload(small).pipe(
              switchMap(({ url, key }) => putFileToPresignedUrl(url, small).pipe(map(() => key))),
            ),
      ),
    );
  }
}

import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { API } from '../../../../../core/config/api.config';
import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';

/** Administrative response, camel-cased by the shared HTTP interceptor. */
export interface OrganizationGitIntegration {
  provider: string;
  /** GitHub login, not the institutional UUID. */
  organization: string;
  /** Institutional UUID of this installation. */
  organizationId: string;
  apiBaseUrl: string;
  installationId: number;
  enabled: boolean;
  status: string;
  updatedAt: string;
}

export interface OrganizationGitInstallationStart {
  authorizationUrl: string;
  expiresAt: string;
}

/** Read-only view of one organization installation, independent of any settings draft. */
export interface OrganizationGitField {
  loading: boolean;
  failed: boolean;
  organization: string;
  state: 'linked' | 'disabled' | 'attention';
  linking: boolean;
  disabled: boolean;
  message: string;
  result: string;
}

@Injectable({ providedIn: 'root' })
export class OrganizationGitIntegrationService {
  private readonly http = inject(HttpGenericService);
  private readonly permissions = inject(PermissionsService);
  private readonly tokenStore = inject(TokenStoreService);

  /** No request without the capability and an organization session. */
  integrationResource(): HttpResourceRef<OrganizationGitIntegration | undefined> {
    return this.http.resource<OrganizationGitIntegration>(
      () => {
        if (!this.permissions.can('manageOrganizationGit')) return undefined;
        if (this.tokenStore.organizationId() === null) return undefined;
        return {
          url: API.adminOrganizationGitIntegration,
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        };
      },
      { parse: value => this.parseIntegration(value) },
    );
  }

  startInstallation(returnPath: string): Observable<OrganizationGitInstallationStart> {
    return this.http.post<OrganizationGitInstallationStart>(
      `${API.adminOrganizationGitIntegration}/installations`,
      { returnPath },
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /** Rejects a response without tenant, or of another tenant, instead of showing it here. */
  private parseIntegration(value: unknown): OrganizationGitIntegration {
    if (typeof value !== 'object' || value === null) {
      throw new Error('The organization Git integration response must be an object.');
    }
    const integration = value as OrganizationGitIntegration;
    const organizationId = integration.organizationId;
    const sessionOrganizationId = this.tokenStore.organizationId();
    if (typeof organizationId !== 'string' || organizationId.trim() === '') {
      throw new Error('The organization Git integration response has no organization id.');
    }
    if (sessionOrganizationId === null) {
      throw new Error('The organization Git integration needs an organization session.');
    }
    if (organizationId !== sessionOrganizationId) {
      throw new Error('The organization Git integration belongs to another organization.');
    }
    return integration;
  }
}

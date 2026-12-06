import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { API } from '../../../../../core/config/api.config';
import { HttpGenericService, skipErrorToast } from '../../../../../core/http';
import type { MascotSettings } from '../../../../../core/mascot/mascot.models';
import { OrganizationScopedStorageService } from '../../../../../core/organization/organization-scoped-storage.service';

/**
 * Admin data access for the mascot of the signed-in organization (Users): which one and where it
 * shows. The resource is only created while the caller has validated the organization capability,
 * and it is read again when the organization or account changes, so the mascot of organization A
 * is never shown, nor written, under organization B.
 */
@Injectable({ providedIn: 'root' })
export class MascotSettingsService {
  private readonly http = inject(HttpGenericService);
  private readonly scope = inject(OrganizationScopedStorageService).scope;

  /** The settings screen shows a failed read beside the fields, with a retry: no global toast. */
  settingsResource(enabled: () => boolean): HttpResourceRef<MascotSettings | undefined> {
    return this.http.resource<MascotSettings>(() => {
      // Reading the scope here refetches the value when the organization or account changes.
      this.scope();
      return enabled()
        ? { url: API.myOrganizationMascotSettings, context: skipErrorToast() }
        : undefined;
    });
  }

  /** The settings screen shows a failure next to the fields and in its save summary: no toast. */
  update(settings: MascotSettings): Observable<MascotSettings> {
    return this.http.put<MascotSettings, MascotSettings>(
      API.myOrganizationMascotSettings,
      settings,
      { context: skipErrorToast() },
    );
  }
}

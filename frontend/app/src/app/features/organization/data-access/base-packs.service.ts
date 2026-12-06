import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { skipErrorToast } from '../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import {
  BasePackHistoryEntry,
  PermissionCatalogueItem,
  PermissionPack,
} from './access-admin.models';

/** How many history entries the base packs screen shows. */
export const BASE_PACK_HISTORY_LIMIT = 20;

/**
 * Options of a request whose failure the screen shows itself, so the global toast is skipped.
 * A new context per request, because the interceptor writes to it.
 */
function quiet(): { context: HttpContext } {
  return { context: skipErrorToast() };
}

/**
 * Reads and edits the platform-wide base packs every organization starts from. Its only screen
 * shows every failure itself (load state, history notice, change callout), so no request toasts.
 */
@Injectable({ providedIn: 'root' })
export class BasePacksService {
  private readonly http = inject(HttpGenericService);

  packs(): HttpResourceRef<readonly PermissionPack[] | undefined> {
    return this.http.resource(() => ({ url: API.platformBasePacks, ...quiet() }));
  }

  /** The whole catalogue, of both scopes, with the registry's labels. */
  catalogue(): HttpResourceRef<readonly PermissionCatalogueItem[] | undefined> {
    return this.http.resource(() => ({ url: API.platformBasePackCatalogue, ...quiet() }));
  }

  history(): HttpResourceRef<readonly BasePackHistoryEntry[] | undefined> {
    return this.http.resource(() => ({
      url: `${API.platformBasePackHistory}?limit=${BASE_PACK_HISTORY_LIMIT}`,
      ...quiet(),
    }));
  }

  /** Adds a permission; ADMIN and ORG_ADMIN change together. */
  addPermission(packKey: string, code: string): Observable<void> {
    return this.http.put<void>(API.platformBasePackPermission(packKey, code), null, quiet());
  }

  /** Removes a permission; ADMIN and ORG_ADMIN change together. */
  removePermission(packKey: string, code: string): Observable<void> {
    return this.http.delete<void>(API.platformBasePackPermission(packKey, code), quiet());
  }
}

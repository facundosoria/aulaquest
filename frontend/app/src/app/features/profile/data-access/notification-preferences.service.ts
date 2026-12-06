import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http/http-generic.service';
import { API } from '../../../core/config/api.config';

export type NotificationPreferenceKey =
  'STAFF_ACCESS_REQUESTED' | 'STAFF_ACCESS_APPROVED' | 'STAFF_ACCESS_REJECTED';

export interface NotificationPreference {
  key: NotificationPreferenceKey;
  enabled: boolean;
}

export interface NotificationPreferencesResponse {
  preferences: NotificationPreference[];
}

export type NotificationPreferenceState = Record<NotificationPreferenceKey, boolean>;

export function defaultNotificationPreferences(): NotificationPreferenceState {
  return {
    STAFF_ACCESS_REQUESTED: true,
    STAFF_ACCESS_APPROVED: true,
    STAFF_ACCESS_REJECTED: true,
  };
}

@Injectable({ providedIn: 'root' })
export class NotificationPreferencesService {
  private readonly http = inject(HttpGenericService);

  get(): Observable<NotificationPreferencesResponse> {
    return this.http.get<NotificationPreferencesResponse>(API.notificationPreferences);
  }

  update(
    key: NotificationPreferenceKey,
    enabled: boolean,
  ): Observable<NotificationPreferencesResponse> {
    return this.http.put<NotificationPreferencesResponse>(API.notificationPreference(key), {
      enabled,
    });
  }
}

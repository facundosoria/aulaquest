import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { skipErrorToast } from '../../../core/interceptors/auth.interceptor';
import {
  CreateNotificationTriggerRequest,
  NotificationTrigger,
  UpdateNotificationTriggerRequest,
} from './notification-trigger.models';

/**
 * Service responsible for interacting with the backend Notification Trigger Catalog API.
 * Provides a declarative Signal-based resource for fetching catalog entries.
 */
@Injectable({ providedIn: 'root' })
export class NotificationTriggerService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Reactive query resource for loading the trigger catalog.
   * Endpoint: GET /api/notifications/admin/notification-triggers
   * The catalog page shows a failed read in its own callout, so there is no global toast.
   */
  readonly triggersResource = this.httpService.resource<NotificationTrigger[]>(() => ({
    url: '/notifications/admin/notification-triggers',
    context: skipErrorToast(),
  }));

  /**
   * Refreshes the triggers resource from the backend without a full browser reload.
   */
  reload(): void {
    this.triggersResource.reload();
  }

  /**
   * Creates a new notification trigger (POST /api/notifications/admin/notification-triggers).
   *
   * @param payload creation payload with mandatory triggerId and reason.
   * @returns Observable emitting the created NotificationTrigger.
   */
  createTrigger(payload: CreateNotificationTriggerRequest): Observable<NotificationTrigger> {
    return this.httpService.post<NotificationTrigger>(
      '/notifications/admin/notification-triggers',
      payload,
      { context: skipErrorToast() },
    );
  }

  /**
   * Updates an existing notification trigger (PATCH /api/notifications/admin/notification-triggers/{triggerId}).
   *
   * @param triggerId target trigger identifier.
   * @param payload partial update payload with mandatory reason.
   * @returns Observable emitting the updated NotificationTrigger.
   */
  updateTrigger(
    triggerId: string,
    payload: UpdateNotificationTriggerRequest,
  ): Observable<NotificationTrigger> {
    return this.httpService.patch<NotificationTrigger>(
      `/notifications/admin/notification-triggers/${triggerId}`,
      payload,
      {
        context: skipErrorToast(),
      },
    );
  }
}

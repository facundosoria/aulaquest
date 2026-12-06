import { inject, Injectable } from '@angular/core';
import { Router } from '@angular/router';

import { scopeOrganizationPath } from '../../../core/organization/organization-route.util';
import { isChatUrl } from '../../chat/data-access/chat-notification-target';
import { ChatPanelStateService } from '../../chat/data-access/chat-panel-state.service';
import type { UserNotification } from './models/notification.model';
import { fallbackRouteForNotification } from './notification-route';

/**
 * Shared navigation logic for notification items — used by both the bell and the
 * history page so the two stay consistent.
 *
 * Priority: targetUrl → fallback by category → no-op.
 * Chat URLs open the panel (or the panel list); everything else is a router navigation.
 */
@Injectable({ providedIn: 'root' })
export class NotificationNavigatorService {
  private readonly router = inject(Router);
  private readonly chatPanel = inject(ChatPanelStateService);

  /**
   * Navigates to the screen associated with `item`.
   * @param routePrefix  Active organization prefix (e.g. `/o/utn`), empty string outside orgs.
   */
  navigate(item: UserNotification, routePrefix: string): void {
    // Treat empty string the same as null: fall through to the category fallback.
    // eslint-disable-next-line @typescript-eslint/prefer-nullish-coalescing
    const target = item.targetUrl || fallbackRouteForNotification(item);
    if (!target) return;
    if (this.chatPanel.openFromUrl(target)) return;
    if (isChatUrl(target)) {
      this.chatPanel.open();
      return;
    }
    void this.router.navigateByUrl(scopeOrganizationPath(routePrefix, target));
  }
}

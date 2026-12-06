import type { NotificationGroupId } from './notification-filter-tabs';
import { tabForCategoryOrNull } from './notification-filter-tabs';
import type { UserNotification } from './models/notification.model';

/**
 * Feature paths keyed by group id. ALERTS is intentionally absent: retention alerts carry a
 * specific `targetUrl` when actionable; without one there is no generic destination.
 */
const ROUTE_FOR_TAB: Readonly<Partial<Record<NotificationGroupId, string>>> = {
  GRADES: '/courses',
  CHALLENGES: '/courses',
  CHAT: '/chat',
  MARKET: '/marketplace',
  SYSTEM: '/profile',
};

/**
 * Returns the feature path a notification should navigate to when it carries no `targetUrl`.
 * Delegates category → tab resolution to {@link tabForCategoryOrNull} so alias additions in
 * the filter config are automatically picked up here.
 * Returns `null` when the category is absent, unknown, or has no mapped route (e.g. ALERTS).
 */
export function fallbackRouteForNotification(item: UserNotification): string | null {
  const tab = tabForCategoryOrNull(item.category);
  if (!tab) return null;
  return ROUTE_FOR_TAB[tab] ?? null;
}

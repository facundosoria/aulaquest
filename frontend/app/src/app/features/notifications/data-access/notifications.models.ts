import type { ArcadeTone } from '@2026-p4-fe/ui';
import type { UserNotification, UserNotificationsPage } from './models/notification.model';

/**
 * Domain model representing an in-app user notification item.
 * Conforms to the backend UserNotificationDTO contract.
 */
export type UserNotificationItem = UserNotification;

/**
 * Paginated response from the user notifications query endpoint.
 * Conforms to UserNotificationsPageResponse from the backend.
 */
export type UserNotificationsPageResponse = UserNotificationsPage;

/**
 * Identifies whether a notification is an urgent data retention alert (US el equipo del módulo).
 * Checks for legal retention keywords or admin retention actions.
 *
 * @param notification notification item to inspect.
 * @returns true if the notification is a data retention alert.
 */
export function isRetentionAlert(notification: UserNotificationItem): boolean {
  if (!notification) {
    return false;
  }
  const type = (notification.notificationType ?? '').toUpperCase();
  if (
    type.includes('RETENTION') ||
    type.includes('CONSERVACION') ||
    type.includes('VENCIMIENTO') ||
    type.includes('PREAVISO')
  ) {
    return true;
  }

  const title = (notification.title ?? '').toLowerCase();
  const body = (notification.body ?? '').toLowerCase();
  const target = (notification.targetUrl ?? '').toLowerCase();

  return (
    title.includes('conservación') ||
    title.includes('conservacion') ||
    title.includes('vencimiento') ||
    title.includes('preaviso') ||
    title.includes('retención') ||
    title.includes('retencion') ||
    title.includes('retention') ||
    title.includes('expiration') ||
    body.includes('conservación') ||
    body.includes('conservacion') ||
    body.includes('plazo legal') ||
    body.includes('eliminación definitiva') ||
    body.includes('eliminacion definitiva') ||
    body.includes('legal deadline') ||
    body.includes('permanent deletion') ||
    body.includes('5 años') ||
    body.includes('5 years') ||
    body.includes('90 días') ||
    body.includes('90 dias') ||
    body.includes('90 days') ||
    target.includes('/admin/retention')
  );
}

/**
 * Returns the appropriate visual arcade tone for a notification.
 * Urgent retention alerts receive 'danger' or 'gold', while regular items are 'neutral'.
 *
 * @param notification notification item to evaluate.
 * @returns ArcadeTone appropriate for badges and visual callouts.
 */
export function getAlertTone(notification: UserNotificationItem): ArcadeTone {
  if (!isRetentionAlert(notification)) {
    return 'neutral';
  }
  const type = (notification.notificationType ?? '').toUpperCase();
  if (
    type.includes('PREAVISO') ||
    type.includes('90D') ||
    type.includes('90_D') ||
    type.includes('WARNING')
  ) {
    return 'gold';
  }
  if (
    type.includes('VENCIMIENTO') ||
    type.includes('5A') ||
    type.includes('5_Y') ||
    type.includes('5Y') ||
    type.includes('EXPIR')
  ) {
    return 'danger';
  }

  const text = `${notification.title ?? ''} ${notification.body ?? ''}`.toLowerCase();

  // If 90-day preaviso warning, use gold
  if (
    text.includes('preaviso') ||
    text.includes('90 d') ||
    text.includes('90d') ||
    text.includes('90 day')
  ) {
    return 'gold';
  }

  // If final 5-year expiration, use danger (maximum urgency)
  if (
    text.includes('vencimiento') ||
    text.includes('5 años') ||
    text.includes('5a') ||
    text.includes('5 years') ||
    text.includes('5y') ||
    text.includes('expiration')
  ) {
    return 'danger';
  }
  return 'gold';
}

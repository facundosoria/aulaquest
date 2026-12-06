import { computed, inject, Injectable, signal } from '@angular/core';

import { I18nPort } from '../../../../../core/i18n';
import { redactTechnicalIds } from '../../../utils/redact-technical-ids.util';
import { isErrorApi } from './error-api.adapter';
import { AdminNotification, ErrorApi } from './error-api.model';

let fallbackIdCounter = 0;

/** Shown when a message was nothing but a technical id. */
const DEFAULT_MESSAGE_KEY = 'errors.unexpected';

/** Title of a notification raised with a plain message, which brings none of its own. */
const DEFAULT_TITLE_KEY = 'admin.backoffice.notifications.errorTitle';

/**
 * Generates a unique identifier for notifications across runtime environments.
 */
function generateNotificationId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  fallbackIdCounter = (fallbackIdCounter + 1) % 1_000_000;
  return `admin-notif-${Date.now()}-${fallbackIdCounter}-${Math.random().toString(36).substring(2, 9)}`;
}

/**
 * Two notifications are the same when the user would read them as the same message.
 */
function isSameNotification(a: AdminNotification, b: AdminNotification): boolean {
  return (
    a.type === b.type && a.status === b.status && a.title === b.title && a.message === b.message
  );
}

/**
 * Maximum number of active notifications kept in memory to prevent DOM bloating and memory leaks.
 */
export const MAX_NOTIFICATIONS = 5;

/**
 * Service managing active notifications and backoffice error states.
 * Operates strictly with Angular Signals in a Zoneless-ready architecture.
 */
@Injectable({
  providedIn: 'root',
})
export class AdminErrorNotificationService {
  private readonly i18n = inject(I18nPort);

  /**
   * Immutable signal collection of active administrative notifications.
   */
  readonly notifications = signal<readonly AdminNotification[]>([]);

  /**
   * Computed signal projecting the most recently received active error notification, if any (LIFO).
   */
  readonly activeError = computed(
    () =>
      [...this.notifications()].reverse().find(notification => notification.type === 'error') ??
      null,
  );

  /** Banners on screen right now: a Backoffice page shows one, any other page none. */
  private readonly outlets = signal(0);

  /**
   * Whether a banner is on screen to show a notification. Outside the Backoffice layout there is
   * none, so a failure there must still be told some other way (the global toast).
   */
  readonly hasOutlet = computed(() => this.outlets() > 0);

  /**
   * Pushes an error notification into the active queue.
   * Accepts either an adapted `ErrorApi` or a direct string message.
   * A notification identical to one already queued replaces it and moves to the most recent position,
   * so a repeating error never evicts a distinct one the user has not seen yet.
   */
  showError(error: ErrorApi | string, title?: string): void {
    const isErrorObject = isErrorApi(error);

    const notification: AdminNotification = {
      id: generateNotificationId(),
      type: 'error',
      title: title ?? (isErrorObject ? error.error : this.i18n.t(DEFAULT_TITLE_KEY)),
      // The text may come from the backend, which writes it for developers: no id reaches the user.
      message: redactTechnicalIds(
        isErrorObject ? error.message : error,
        this.i18n.t(DEFAULT_MESSAGE_KEY),
      ),
      status: isErrorObject ? error.status : undefined,
      timestamp: isErrorObject ? error.timestamp : new Date().toISOString(),
    };

    this.notifications.update(current =>
      [
        ...current.filter(existing => !isSameNotification(existing, notification)),
        notification,
      ].slice(-MAX_NOTIFICATIONS),
    );
  }

  /**
   * Dismisses a notification by its unique ID.
   */
  dismiss(id: string): void {
    this.notifications.update(current => current.filter(notification => notification.id !== id));
  }

  /**
   * Clears all active notifications.
   */
  clear(): void {
    this.notifications.set([]);
  }

  /** Tells the service a banner is on screen; the returned function says it left. */
  attachOutlet(): () => void {
    this.outlets.update(count => count + 1);
    let attached = true;
    return () => {
      if (attached) {
        attached = false;
        this.outlets.update(count => Math.max(0, count - 1));
      }
    };
  }
}

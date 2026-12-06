/** Unread counter returned by `GET /api/notifications/unread-count`. */
export interface UnreadCountResponse {
  count: number;
}

/** Origin of notification text: SYSTEM for template strings, CUSTOM for admin or free-text. */
export type NotificationTextSource = 'SYSTEM' | 'CUSTOM';

/** One in-app notification addressed to the signed-in user. */
export interface UserNotification {
  readonly id: string;
  readonly userId: string;
  readonly title: string;
  readonly body: string;
  readonly isRead: boolean;
  readonly createdAt: string;
  readonly targetUrl: string | null;
  readonly deliveryStatus?: string | null;
  readonly moderationStatus?: string | null;
  readonly notificationType?: string | null;
  /** Category code from the admin catalog, `OTHER` when the type has none. */
  readonly category?: string | null;
  /**
   * Set by the backend on an `APPEAL_RESOLUTION` notice: the verdict and the message it
   * was about. Absent on any other notice.
   */
  readonly messageId?: string | null;
  readonly resolutionStatus?: 'ACCEPTED' | 'REJECTED' | null;
  readonly isActionable?: boolean;
  readonly actionLabel?: string | null;
  readonly actionType?: string | null;
  readonly actionPayload?: string | Record<string, unknown> | null;
  readonly actionExecutedAt?: string | null;
  readonly isActionExecuted?: boolean;
  readonly textSource?: NotificationTextSource | null;
  readonly params?: Record<string, unknown> | null;
}

/** One page of the notification history. */
export interface UserNotificationsPage {
  items: UserNotification[];
  notifications?: UserNotification[];
  page: number;
  size: number;
  total: number;
  totalElements?: number;
  totalPages: number;
  hasNext: boolean;
}

/** One entry of `GET /api/notifications/categories`: a category the user has notifications in. */
export interface NotificationCategorySummary {
  /** Stable key; the label is translated from `notifications.categories.<code>`. */
  code: string;
  /** Spanish label sent by the backend, shown when the dictionary has no translation. */
  defaultLabel: string;
  sortOrder: number;
  total: number;
  unread: number;
}

/** Body of `GET /api/notifications/categories`. */
export interface NotificationCategoriesResponse {
  categories: NotificationCategorySummary[];
}

/** Live events pushed by `GET /api/notifications/stream`. */
export type NotificationStreamEventType =
  'NOTIFICATION_RECEIVED' | 'NOTIFICATION_UPDATED' | 'NOTIFICATION_READ' | 'ALL_NOTIFICATIONS_READ';

/** Payload of one server-sent notification event. */
export interface NotificationStreamEvent {
  type: NotificationStreamEventType;
  occurredAt: string;
  unreadCount: number;
  notification: UserNotification | null;
}

const STREAM_EVENT_TYPES: readonly NotificationStreamEventType[] = [
  'NOTIFICATION_RECEIVED',
  'NOTIFICATION_UPDATED',
  'NOTIFICATION_READ',
  'ALL_NOTIFICATIONS_READ',
];

/** Narrows an unknown SSE payload to {@link NotificationStreamEvent}. */
export function isNotificationStreamEvent(value: unknown): value is NotificationStreamEvent {
  if (typeof value !== 'object' || value === null) {
    return false;
  }
  const candidate = value as { type?: unknown; occurredAt?: unknown; unreadCount?: unknown };
  return (
    STREAM_EVENT_TYPES.includes(candidate.type as NotificationStreamEventType) &&
    typeof candidate.occurredAt === 'string' &&
    typeof candidate.unreadCount === 'number'
  );
}

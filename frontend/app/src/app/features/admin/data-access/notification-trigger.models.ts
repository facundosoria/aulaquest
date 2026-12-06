/**
 * Represents the activation status of a notification trigger in the platform catalog.
 */
export type TriggerStatus = 'ACTIVO' | 'INACTIVO';

/**
 * Supported notification delivery channels. Currently limited to In-App notifications.
 */
export type NotificationChannel = 'IN_APP';

/**
 * Domain model representing a notification event trigger in the ADMIN catalog.
 */
export interface NotificationTrigger {
  /** Technical event identifier, e.g. 'NUEVO_DESAFIO_PUBLICADO' */
  triggerId: string;
  /** Human-readable identification for the ADMIN */
  triggerName: string;
  /** Identifier of the assigned template */
  templateId: string;
  /** Operational status: ACTIVO or INACTIVO */
  status: TriggerStatus;
  /** Delivery channel: currently IN_APP */
  channel: NotificationChannel;
  /** Flag indicating whether the trigger is protected/mandatory by institutional policy */
  systemRequired: boolean;
  /** Optional last update timestamp */
  updatedAt?: string;
  /** Optional ID of the admin who performed the last update */
  updatedByAdminId?: string;
}

/**
 * Request payload for creating a new notification trigger (POST /api/notifications/admin/notification-triggers).
 * Notifications always creates it ACTIVO on IN_APP: it does not read a status or a channel.
 */
export interface CreateNotificationTriggerRequest {
  triggerId: string;
  triggerName: string;
  templateId: string;
  /** Audit reason; the backend field is `reason`. */
  reason: string;
}

/**
 * Request payload for updating an existing notification trigger (PATCH /api/notifications/admin/notification-triggers/{trigger_id}).
 * Only the template and the status can change: the name and the channel are fixed after creation.
 */
export interface UpdateNotificationTriggerRequest {
  templateId?: string;
  status?: TriggerStatus;
  /** Audit reason; the backend field is `reason`. */
  reason: string;
}

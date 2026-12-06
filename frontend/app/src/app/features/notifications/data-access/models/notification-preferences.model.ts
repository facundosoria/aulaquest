/**
 * Official 6 categories for the notification preferences center (HU2/29). Community notices
 * (`COMMUNITY`) follow `COMUNIDAD`, not `SISTEMA` (issue #379).
 */
export type NotificationPreferenceCategoryCode =
  'MENSAJES' | 'DESAFIOS' | 'NOTAS' | 'SUBASTAS' | 'COMUNIDAD' | 'SISTEMA';

/** Ordered list of the 6 official categories. */
export const OFFICIAL_PREFERENCE_CATEGORIES: readonly NotificationPreferenceCategoryCode[] = [
  'MENSAJES',
  'DESAFIOS',
  'NOTAS',
  'SUBASTAS',
  'COMUNIDAD',
  'SISTEMA',
] as const;

/**
 * Backend response from `GET /api/notifications/preferences` and `PUT /api/notifications/preferences`.
 */
export interface NotificationPreferencesResponse {
  readonly categories: Record<string, boolean>;
  readonly sound_enabled: boolean;
  /** Chime of incoming chat messages, independent of `sound_enabled`. Absent on older backends. */
  readonly chat_sound_enabled?: boolean;
  readonly channel_preferences?: Record<string, Record<string, boolean>>;
}

/**
 * Request body for `PUT /api/notifications/preferences`.
 */
export interface UpdateNotificationPreferencesPayload {
  readonly categories?: Record<string, boolean>;
  readonly sound_enabled?: boolean;
  readonly chat_sound_enabled?: boolean;
  readonly channel_preferences?: Record<string, Record<string, boolean>>;
}

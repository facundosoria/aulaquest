/**
 * Notification categories supported by the platform catalog. `COMMUNITY` only sends answers,
 * comments, accepted answers and moderation to the personal channels; the rest stays in the bell.
 */
export type NotificationCategory =
  'GRADES' | 'CHALLENGES' | 'ALERTS' | 'CHAT' | 'MARKET' | 'COMMUNITY' | 'SYSTEM';

/**
 * All official notification categories.
 */
export const ALL_NOTIFICATION_CATEGORIES: readonly NotificationCategory[] = [
  'GRADES',
  'CHALLENGES',
  'ALERTS',
  'CHAT',
  'MARKET',
  'COMMUNITY',
  'SYSTEM',
] as const;

/**
 * 1:1 Personal external notification account settings for the authenticated user.
 */
export interface UserExternalAccountView {
  readonly user_id: string;
  readonly telegram_linked: boolean;
  readonly telegram_chat_id_masked: string | null;
  readonly discord_linked: boolean;
  readonly discord_dm_reachable?: boolean;
  readonly available_categories: readonly NotificationCategory[];
  readonly telegram_categories: readonly NotificationCategory[];
  readonly discord_categories: readonly NotificationCategory[];
  readonly linked_at: string | null;
  readonly updated_at: string | null;
}

/**
 * Personal bot bind code deep link returned by Telegram bind-code.
 */
export interface TelegramBindCodeResponse {
  readonly deep_link: string;
  readonly expires_at: string;
}

/**
 * One-time Discord OAuth URL that binds personal identify.
 */
export interface DiscordUserOAuthResponse {
  readonly authorize_url: string;
  readonly expires_at: string;
}

/**
 * Discord OAuth return after the user authorized identify.
 */
export interface DiscordUserCallbackRequest {
  readonly state: string;
  readonly code: string;
}

/**
 * Request payload to update personal 1:1 notification preferences.
 */
export interface UpdatePersonalPreferencesRequest {
  readonly telegram_categories?: readonly NotificationCategory[];
  readonly discord_categories?: readonly NotificationCategory[];
}

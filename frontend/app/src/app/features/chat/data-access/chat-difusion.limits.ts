/**
 * What the server accepts in a diffusion (`ChatBroadcastService` of the notifications service).
 * The screen holds the sender to these before sending, so a campaign is not refused for its size
 * after the sender wrote it and picked everybody.
 */

/** Most people one campaign may reach. */
export const DIFUSION_MAX_RECIPIENTS = 500;

/** Longest campaign name, in characters. */
export const DIFUSION_MAX_NAME_LENGTH = 120;

/** Longest message, in characters. */
export const DIFUSION_MAX_BODY_LENGTH = 2000;

/** Contract code of a request whose first send is still going. */
export const SEND_IN_PROGRESS_CODE = 'NOTIFICATIONS_CHAT_SEND_IN_PROGRESS';

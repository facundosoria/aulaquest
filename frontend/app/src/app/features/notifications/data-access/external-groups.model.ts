export type ExternalGroupStatus = 'ACTIVE' | 'CLOSED';

/** Public view of a course's Telegram/Discord groups. Secrets stay on the server. */
export interface ExternalGroupView {
  readonly telegram_join_url: string | null;
  readonly discord_join_url: string | null;
  readonly telegram_ready: boolean;
  readonly discord_ready: boolean;
  readonly telegram_thread_id?: number | null;
  readonly discord_thread_id?: string | null;
  readonly discord_thread_name?: string | null;
  readonly discord_guild_id?: string | null;
  readonly discord_channel_id?: string | null;
  readonly discord_bot_ready?: boolean;
  readonly status: ExternalGroupStatus;
  readonly closed_at?: string | null;
  readonly closed_by?: string | null;
}

/** Professor edit. A null field is left unchanged on the server; a blank string clears it. */
export interface UpdateExternalGroupRequest {
  readonly telegram_invite_url?: string | null;
  readonly telegram_thread_id?: number | null;
  readonly discord_invite_url?: string | null;
  readonly discord_thread_id?: string | null;
  readonly discord_thread_name?: string | null;
  readonly discord_guild_id?: string | null;
  readonly discord_channel_id?: string | null;
}

export interface TelegramBindCodeResponse {
  readonly deep_link: string;
  readonly expires_at: string;
}

/** One-time Discord OAuth URL that adds the faculty bot to a server. */
export interface DiscordBotInviteResponse {
  readonly invite_url: string;
  readonly expires_at: string;
}

/** Discord OAuth return after the professor invited the bot. */
export interface DiscordBotCallbackRequest {
  readonly state: string;
  readonly code: string;
  readonly guild_id?: string | null;
}

export interface DiscordGuildChannelView {
  readonly id: string;
  readonly name: string;
  readonly type: number;
}

export interface DiscordGuildChannelsResponse {
  readonly channels: readonly DiscordGuildChannelView[];
}

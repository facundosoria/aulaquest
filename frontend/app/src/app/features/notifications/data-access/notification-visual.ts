import type { GenericIconName } from '@2026-p4-fe/ui';

/**
 * Colour family of a notification icon tile. Each one maps to a kit token in the
 * `app-notification-icon` stylesheet, so the tiles follow the light and dark themes.
 */
export type NotificationTone = 'success' | 'info' | 'accent' | 'warning' | 'danger' | 'neutral';

/** Icon and colour that identify a notification category at a glance. */
export interface NotificationVisual {
  readonly icon: GenericIconName;
  readonly tone: NotificationTone;
}

const CATEGORY_VISUALS: Readonly<Record<string, NotificationVisual>> = {
  GRADES: { icon: 'check', tone: 'success' },
  NOTAS: { icon: 'check', tone: 'success' },
  CHALLENGES: { icon: 'swords', tone: 'accent' },
  DESAFIOS: { icon: 'swords', tone: 'accent' },
  COURSES: { icon: 'book', tone: 'info' },
  CHAT: { icon: 'chat', tone: 'info' },
  MENSAJES: { icon: 'chat', tone: 'info' },
  MESSAGES: { icon: 'chat', tone: 'info' },
  // `coin` is a decorative icon the kit hides in the sober appearance, leaving the tile empty.
  MARKET: { icon: 'store', tone: 'warning' },
  SUBASTAS: { icon: 'store', tone: 'warning' },
  AUCTIONS: { icon: 'store', tone: 'warning' },
  COMMUNITY: { icon: 'users', tone: 'info' },
  COMUNIDAD: { icon: 'users', tone: 'info' },
  BIENESTAR: { icon: 'heart', tone: 'success' },
  WELLBEING: { icon: 'heart', tone: 'success' },
  ACCOUNT: { icon: 'user', tone: 'neutral' },
  ALERTS: { icon: 'alert', tone: 'danger' },
  SYSTEM: { icon: 'alert', tone: 'warning' },
  SISTEMA: { icon: 'alert', tone: 'warning' },
};

const COMMUNITY_VISUALS: Readonly<Record<string, NotificationVisual>> = {
  COMMUNITY_ANSWER_RECEIVED: { icon: 'chat', tone: 'accent' },
  COMMUNITY_COMMENT_RECEIVED: { icon: 'chat', tone: 'accent' },
  COMMUNITY_ANSWER_ACCEPTED: { icon: 'star', tone: 'success' },
  COMMUNITY_REPORT_CREATED: { icon: 'chat', tone: 'danger' },
  COMMUNITY_REPORTS_PENDING_REMINDER: { icon: 'chat', tone: 'danger' },
  COMMUNITY_REPORT_REVIEWED: { icon: 'chat', tone: 'info' },
  COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED: { icon: 'check', tone: 'success' },
  COMMUNITY_AGENT_REPLY_READY: { icon: 'bot', tone: 'info' },
  COMMUNITY_CONTENT_EDITED: { icon: 'edit', tone: 'info' },
  COMMUNITY_TEACHER_VALIDATION_CHANGED: { icon: 'users', tone: 'info' },
  COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED: { icon: 'users', tone: 'info' },
};

/**
 * Moderation actions that sanction the author. Mirrors the community service's
 * `ModerationAction.requiresReason()`: an action that needs a written reason is restrictive.
 * The reversible ones (RESTORE, REOPEN, UNLOCK) and any unknown action stay informational.
 */
const RESTRICTIVE_MODERATION_ACTIONS: ReadonlySet<string> = new Set([
  'HIDE',
  'DUPLICATE',
  'CLOSE',
  'LOCK',
]);

const COMMUNITY_FALLBACK: NotificationVisual = { icon: 'users', tone: 'info' };
const FALLBACK_VISUAL: NotificationVisual = { icon: 'bell', tone: 'neutral' };

/** Selects a community event visual, or falls back to the category visual. */
export function notificationVisual(
  category: string | null | undefined,
  notificationType?: string | null,
  params?: Readonly<Record<string, unknown>> | null,
): NotificationVisual {
  const type = (notificationType ?? '').trim().toUpperCase();
  if (type === 'COMMUNITY_CONTENT_MODERATED') {
    const action =
      typeof params?.['action'] === 'string' ? params['action'].trim().toUpperCase() : '';
    return { icon: 'chat', tone: RESTRICTIVE_MODERATION_ACTIONS.has(action) ? 'danger' : 'info' };
  }
  if (type.startsWith('COMMUNITY_')) return COMMUNITY_VISUALS[type] ?? COMMUNITY_FALLBACK;

  const key = (category ?? '').toUpperCase().trim();
  return CATEGORY_VISUALS[key] ?? FALLBACK_VISUAL;
}

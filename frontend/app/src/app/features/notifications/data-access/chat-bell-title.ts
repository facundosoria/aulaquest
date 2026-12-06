import { I18nPort } from '../../../core/i18n';

const CHAT_TITLE = /^chat:(direct|group):([0-9a-f-]{36})$/i;
const LEGACY_APPEALS_TITLE = /^chat:appeals:[0-9a-f-]{36}$/i;
const UUID_TEXT = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/gi;
const LEGACY_CHAT_TITLE = /^Alumno:\s*(.+(?:te envió un mensaje|publicó en el canal grupal))$/i;

/** Sender id encoded in a chat bell title, or null when the title is already a sentence. */
export function chatNotificationAuthorId(title: string): string | null {
  return CHAT_TITLE.exec(title.trim())?.[2] ?? null;
}

/**
 * Sentence shown in the bell for a chat alert.
 * A title that is already prose is left as the service stored it.
 */
export function chatNotificationTitle(
  title: string,
  senderName: string | null,
  notificationType: string | null | undefined,
  i18n: I18nPort,
): string {
  const match = CHAT_TITLE.exec(title.trim());
  const name =
    senderName && senderName.trim().length > 0
      ? senderName.trim()
      : i18n.t('notifications.chat.someone');
  const place = match?.[1].toLowerCase();
  // Alerts of the retired appeal flow are still stored: they render as a generic chat notice.
  if (LEGACY_APPEALS_TITLE.test(title.trim())) return i18n.t('notifications.chat.news');
  if (notificationType?.trim().toUpperCase() === 'APPEAL_RESOLUTION') {
    return i18n.t('notifications.chat.news');
  }
  if (place === 'group') return i18n.t('notifications.chat.group', { name });
  if (place === 'direct') return i18n.t('notifications.chat.direct', { name });
  return normalizeChatTitle(title)
    .replace(UUID_TEXT, '')
    .replace(/\s{2,}/g, ' ')
    .trim();
}

/** Drops raw payloads and ids from the text a person reads. */
export function visibleNoticeBody(body: string | null | undefined): string {
  const trimmed = body?.trim() ?? '';
  if (!trimmed || trimmed.startsWith('{') || trimmed.startsWith('[')) return '';
  return trimmed
    .replace(UUID_TEXT, '')
    .replace(/\s{2,}/g, ' ')
    .trim();
}

/** Removes the legacy hardcoded role prefix from already-rendered chat titles. */
export function normalizeChatTitle(title: string): string {
  return LEGACY_CHAT_TITLE.exec(title.trim())?.[1] ?? title;
}

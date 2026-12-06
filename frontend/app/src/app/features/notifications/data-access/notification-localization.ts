import type { I18nPort } from '../../../core/i18n';
import {
  chatNotificationAuthorId,
  chatNotificationTitle,
  visibleNoticeBody,
} from './chat-bell-title';
import type { UserNotification } from './models/notification.model';

/**
 * The dictionary writes its placeholders in the backend's snake_case (`{{ course_name }}`), but the
 * case converter delivers every payload key in camelCase (`courseName`), so the placeholder would
 * stay empty. Each camelCase key is also offered in snake_case.
 */
const toSnakeCase = (key: string): string =>
  key.replace(/[A-Z]/g, letter => `_${letter.toLowerCase()}`);

/**
 * Formats a generic parameter map into primitive string/number values suitable for Transloco.
 * Multi-word keys are available both as received and in snake_case, as the dictionary writes them.
 */
export function formatParams(
  params?: Record<string, unknown> | null,
): Record<string, string | number> {
  if (!params) return {};
  const formatted: Record<string, string | number> = {};
  for (const [key, value] of Object.entries(params)) {
    let primitive: string | number | undefined;
    if (typeof value === 'number') {
      primitive = value;
    } else if (typeof value === 'string') {
      primitive = value;
    } else if (typeof value === 'boolean') {
      primitive = String(value);
    }
    if (primitive === undefined) continue;
    formatted[key] = primitive;
    const snake = toSnakeCase(key);
    if (snake !== key && !(snake in formatted)) formatted[snake] = primitive;
  }
  return formatted;
}

/**
 * Resolves the localized title of a notification.
 * - If `textSource !== 'CUSTOM'` and `notificationType` has a dictionary entry, renders translated text with `params`.
 * - For `CHAT_MESSAGE_SENT`, determines direct vs. group chat and uses the sender name.
 * - Falls back to legacy title formatting (`chatNotificationTitle` or `item.title`).
 */
export function resolveNotificationTitle(
  item: UserNotification,
  i18n: I18nPort,
  senderName?: string | null,
): string {
  i18n.lang();
  const isCustom = item.textSource === 'CUSTOM';

  if (!isCustom && item.notificationType) {
    const type = item.notificationType.trim();

    if (type === 'CHAT_MESSAGE_SENT') {
      const author = (item.params?.['authorName'] ?? item.params?.['name'] ?? senderName) as
        string | undefined;
      const name =
        author && author.trim().length > 0 ? author.trim() : i18n.t('notifications.chat.someone');
      const isGroup = Boolean(item.params?.['group'] ?? item.targetUrl?.includes('/chat/group/'));
      const key = isGroup
        ? 'notifications.codes.CHAT_MESSAGE_SENT.group'
        : 'notifications.codes.CHAT_MESSAGE_SENT.direct';

      if (i18n.has(key)) {
        return i18n.t(key, { authorName: name, name });
      }
    }

    const key = `notifications.codes.${type}.title`;
    if (i18n.has(key)) {
      return i18n.t(key, formatParams(item.params));
    }
  }

  if (
    chatNotificationAuthorId(item.title) ||
    item.category === 'CHAT' ||
    item.targetUrl?.startsWith('/chat/')
  ) {
    const legacy = chatNotificationTitle(
      item.title,
      senderName ?? null,
      item.notificationType,
      i18n,
    );
    if (legacy.length > 0) return legacy;
  }

  const title = (item.title ?? '').trim();
  return title.length > 0 ? title : i18n.t('notifications.untitled');
}

/**
 * Resolves the localized body of a notification.
 * - If `textSource !== 'CUSTOM'` and `notificationType` has a dictionary body entry, renders translated text with `params`.
 * - Falls back to sanitized message body or detail snippet.
 */
export function resolveNotificationBody(
  item: UserNotification,
  i18n: I18nPort,
  detailFallback?: string | null,
): string {
  i18n.lang();
  const isCustom = item.textSource === 'CUSTOM';

  if (!isCustom && item.notificationType) {
    const type = item.notificationType.trim();
    const key = `notifications.codes.${type}.body`;
    if (i18n.has(key)) {
      return i18n.t(key, formatParams(item.params));
    }
  }

  const visible = visibleNoticeBody(item.body);
  if (visible.length > 0) return visible;
  if (detailFallback && detailFallback.trim().length > 0) return detailFallback.trim();
  return (item.body ?? '').trim();
}

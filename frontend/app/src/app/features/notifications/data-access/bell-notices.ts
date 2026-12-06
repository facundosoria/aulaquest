import { isChatUrl } from '../../chat/data-access/chat-notification-target';
import type { UserNotification } from './models/notification.model';

/**
 * Notices the chat button counts: a message and a mention. The backend already keeps them out of
 * the bell; the list leaves them out too, so an older server or a live push cannot bring them back.
 */
const CHAT_BUTTON_TYPES: ReadonlySet<string> = new Set(['CHAT_MESSAGE_SENT', 'CHAT_MENTION']);

/** Whether the notice belongs on the chat button instead of the bell. */
export function isChatButtonNotice(item: UserNotification): boolean {
  return CHAT_BUTTON_TYPES.has((item.notificationType ?? '').trim().toUpperCase());
}

/**
 * Notices the bell and the history list. Chat messages and mentions never: the chat button counts
 * them. Message requests, declined requests and group invitations stay for a role with the chat
 * panel. A role without it sees no chat notice at all, since it has nowhere to open one.
 */
export function bellNotices(
  items: readonly UserNotification[],
  canOpenChat: boolean,
): UserNotification[] {
  return items.filter(
    item => !isChatButtonNotice(item) && (canOpenChat || !isChatUrl(item.targetUrl)),
  );
}

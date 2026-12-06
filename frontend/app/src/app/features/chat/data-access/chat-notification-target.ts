import { Conversation } from './chat.models';
import { ChatPanelTab, ChatPanelTarget } from './chat-panel.models';

// `/chat/direct/:id` and the bare `/chat/:id` (the one chat notifications carry) are both a
// direct conversation: the full-page chat routes the two to the same page.
const CHAT_URL = /^\/chat(?:\/|$)/i;
const COURSE_CHAT_URL = /^\/courses\/[0-9a-f-]{36}\/chat(?:\/|$)/i;
const DIRECT_URL = /^\/chat\/(?:direct\/)?([0-9a-f-]{36})$/i;
const COURSE_URL = /^\/chat\/courses\/([0-9a-f-]{36})$/i;
const MESSAGE_ID = /^[0-9a-f-]{36}$/i;
// Where the bell sends an invitation to a friend group (HU-06): the pending invitations.
const INVITATIONS_URL = /^\/chat\/invitations$/i;

/**
 * Where the chat panel has to land to show a notification target. `courseId` is `null` for a room
 * bound to no course (a global direct chat or a friend group): the selected course stays as it is.
 */
export interface ResolvedPanelTarget {
  readonly courseId: string | null;
  readonly tab: ChatPanelTab;
  readonly target: ChatPanelTarget;
}

/** True when the url is the pending invitations to friend groups, which live in the panel list. */
export function isGroupInvitationsUrl(url: string | null): boolean {
  return INVITATIONS_URL.test((url ?? '').split(/[?#]/)[0]);
}

/** True when the url is a chat route. Those routes no longer open a screen of their own. */
export function isChatUrl(url: string | null): boolean {
  const path = (url ?? '').split(/[?#]/)[0];
  return CHAT_URL.test(path) || COURSE_CHAT_URL.test(path);
}

/**
 * Conversation a chat notification points at, read from its `targetUrl`, or `null` when the
 * url is not a direct conversation or a course room.
 * A course room keeps the `?message=` a mention points at; a malformed one is dropped.
 */
export function chatTargetFromUrl(url: string | null): ChatPanelTarget | null {
  const [path, query = ''] = (url ?? '').split('#', 1)[0].split('?', 2);
  const direct = DIRECT_URL.exec(path);
  if (direct) {
    return { kind: 'direct', conversationId: direct[1] };
  }
  const course = COURSE_URL.exec(path);
  if (!course) {
    return null;
  }
  const messageId = new URLSearchParams(query).get('message');
  return messageId && MESSAGE_ID.test(messageId)
    ? { kind: 'course', courseId: course[1], messageId }
    : { kind: 'course', courseId: course[1] };
}

/**
 * Course and tab where a target lives, or `null` when the conversation is not loaded (yet).
 *
 * A course room carries its course. Notifications link every other room as `/chat/{id}`, read as a
 * direct conversation, so the loaded conversation decides how it opens:
 * - a friend group (bound to no course) opens in the group tab, with the name `roomNames` gives it;
 * - a conversation of a course opens in that course's individual tab;
 * - one bound to no course (the global direct chat) opens in the individual tab, course unchanged.
 */
export function resolvePendingTarget(
  target: ChatPanelTarget,
  conversations: readonly Conversation[],
  roomNames: ReadonlyMap<string, string> = new Map(),
): ResolvedPanelTarget | null {
  if (target.kind === 'course') {
    return { courseId: target.courseId, tab: 'group', target };
  }
  const conversation = conversations.find(item => item.id === target.conversationId);
  if (!conversation) {
    return null;
  }
  if (conversation.kind === 'FRIEND_GROUP') {
    const title = target.kind === 'friend' ? target.title : (roomNames.get(conversation.id) ?? '');
    return {
      courseId: null,
      tab: 'group',
      target: { kind: 'friend', conversationId: conversation.id, title },
    };
  }
  return {
    courseId: conversation.courseId,
    tab: 'individual',
    target: { kind: 'direct', conversationId: conversation.id },
  };
}

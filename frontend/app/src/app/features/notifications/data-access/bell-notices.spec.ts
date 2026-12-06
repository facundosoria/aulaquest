import { describe, expect, it } from 'vitest';

import { bellNotices, isChatButtonNotice } from './bell-notices';
import type { UserNotification } from './models/notification.model';

const ROOM = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';

function notice(id: string, notificationType: string | null, targetUrl: string): UserNotification {
  return {
    id,
    userId: 'user-1',
    title: id,
    body: '',
    isRead: false,
    createdAt: '2026-11-04T12:00:00.000Z',
    targetUrl,
    notificationType,
  };
}

const MESSAGE = notice('message', 'CHAT_MESSAGE_SENT', `/chat/${ROOM}`);
const MENTION = notice('mention', 'chat_mention', `/chat/courses/${ROOM}`);
const REQUEST = notice('request', 'CHAT_MESSAGE_REQUEST', '/chat/requests');
const DECLINED = notice('declined', 'CHAT_MESSAGE_REQUEST_DECLINED', '/chat');
const INVITATION = notice('invitation', 'CHAT_GROUP_INVITATION', '/chat/invitations');
const CHALLENGE = notice('challenge', 'CHALLENGE_PUBLISHED', '/challenges/1');

describe('bell notices', () => {
  it('sends messages and mentions to the chat button, whatever the casing', () => {
    expect(isChatButtonNotice(MESSAGE)).toBe(true);
    expect(isChatButtonNotice(MENTION)).toBe(true);
    expect(isChatButtonNotice(REQUEST)).toBe(false);
    expect(isChatButtonNotice(notice('legacy', null, `/chat/${ROOM}`))).toBe(false);
  });

  it('keeps requests, declined requests and invitations for a role with the chat panel', () => {
    const shown = bellNotices([MESSAGE, MENTION, REQUEST, DECLINED, INVITATION, CHALLENGE], true);

    expect(shown.map(item => item.id)).toEqual(['request', 'declined', 'invitation', 'challenge']);
  });

  it('leaves out every chat notice for a role without the chat panel', () => {
    const shown = bellNotices([MESSAGE, MENTION, REQUEST, DECLINED, INVITATION, CHALLENGE], false);

    expect(shown.map(item => item.id)).toEqual(['challenge']);
  });
});

import { describe, expect, it } from 'vitest';

import {
  chatTargetFromUrl,
  isGroupInvitationsUrl,
  resolvePendingTarget,
} from './chat-notification-target';
import { Conversation } from './chat.models';

const ID = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';

function conversation(
  id: string,
  courseId: string | null,
  kind: Conversation['kind'] = 'STUDENT_PAIR',
): Conversation {
  return {
    id,
    kind,
    courseId,
    access: 'OPEN',
    canWrite: true,
    archive: {
      archiveEffect: 'NONE',
      aiInteractionsPreserved: false,
      pendingModerationKept: false,
    },
    memberIds: [],
    muted: false,
  };
}

describe('chatTargetFromUrl', () => {
  it('reads a direct conversation url', () => {
    expect(chatTargetFromUrl(`/chat/direct/${ID}`)).toEqual({
      kind: 'direct',
      conversationId: ID,
    });
  });

  it('reads the bare channel url the notifications carry as a direct conversation', () => {
    expect(chatTargetFromUrl(`/chat/${ID}`)).toEqual({ kind: 'direct', conversationId: ID });
  });

  it('keeps the named chat sections out of the panel', () => {
    expect(chatTargetFromUrl('/chat/appeals')).toBeNull();
    expect(chatTargetFromUrl('/chat/teacher')).toBeNull();
    expect(chatTargetFromUrl('/chat/support')).toBeNull();
  });

  it('reads a course room url', () => {
    expect(chatTargetFromUrl(`/chat/courses/${ID}`)).toEqual({ kind: 'course', courseId: ID });
  });

  it('keeps the message a mention notification points at (HU3/16)', () => {
    const messageId = '9a1c2d3e-4f50-4a6b-8c7d-0e1f2a3b4c5d';

    expect(chatTargetFromUrl(`/chat/courses/${ID}?message=${messageId}`)).toEqual({
      kind: 'course',
      courseId: ID,
      messageId,
    });
    expect(chatTargetFromUrl(`/chat/courses/${ID}?message=nope#x`)).toEqual({
      kind: 'course',
      courseId: ID,
    });
  });

  it('ignores the query string and the fragment', () => {
    expect(chatTargetFromUrl(`/chat/direct/${ID}?from=bell#top`)).toEqual({
      kind: 'direct',
      conversationId: ID,
    });
  });

  it('leaves every other url alone', () => {
    expect(chatTargetFromUrl(null)).toBeNull();
    expect(chatTargetFromUrl('/courses')).toBeNull();
    expect(chatTargetFromUrl('/chat')).toBeNull();
    expect(chatTargetFromUrl(`/chat/courses/${ID}/appeals`)).toBeNull();
    expect(chatTargetFromUrl('/chat/direct/not-an-id')).toBeNull();
  });
});

describe('resolvePendingTarget', () => {
  it('keeps the course of a course room', () => {
    expect(resolvePendingTarget({ kind: 'course', courseId: 'c1' }, [])).toEqual({
      courseId: 'c1',
      tab: 'group',
      target: { kind: 'course', courseId: 'c1' },
    });
    expect(
      resolvePendingTarget({ kind: 'course', courseId: 'c1', messageId: 'm1' }, [])?.target,
    ).toEqual({ kind: 'course', courseId: 'c1', messageId: 'm1' });
  });

  it('finds the course of a direct conversation in the loaded conversations', () => {
    const target = { kind: 'direct', conversationId: 'd1' } as const;

    expect(
      resolvePendingTarget(target, [conversation('d0', 'c9'), conversation('d1', 'c2')]),
    ).toEqual({
      courseId: 'c2',
      tab: 'individual',
      target,
    });
  });

  it('gives up on a conversation that is not loaded', () => {
    const target = { kind: 'direct', conversationId: 'd1' } as const;

    expect(resolvePendingTarget(target, [])).toBeNull();
    expect(resolvePendingTarget(target, [conversation('d0', 'c1')])).toBeNull();
  });

  it('opens a global direct chat, bound to no course, without a course to select', () => {
    const target = { kind: 'direct', conversationId: 'd1' } as const;

    expect(resolvePendingTarget(target, [conversation('d1', null, 'DIRECT')])).toEqual({
      courseId: null,
      tab: 'individual',
      target,
    });
  });

  it('opens a friend group on the group tab with its name, whatever the url said', () => {
    const names = new Map([['g1', 'Estudio de Física']]);

    expect(
      resolvePendingTarget(
        { kind: 'direct', conversationId: 'g1' },
        [conversation('g1', null, 'FRIEND_GROUP')],
        names,
      ),
    ).toEqual({
      courseId: null,
      tab: 'group',
      target: { kind: 'friend', conversationId: 'g1', title: 'Estudio de Física' },
    });
  });

  it('gives a friend group with no known name an empty title, as the list does', () => {
    expect(
      resolvePendingTarget({ kind: 'direct', conversationId: 'g1' }, [
        conversation('g1', null, 'FRIEND_GROUP'),
      ])?.target,
    ).toEqual({ kind: 'friend', conversationId: 'g1', title: '' });
  });
});

describe('isGroupInvitationsUrl', () => {
  it('recognises the pending group invitations the bell links to', () => {
    expect(isGroupInvitationsUrl('/chat/invitations')).toBe(true);
    expect(isGroupInvitationsUrl('/chat/invitations?from=bell')).toBe(true);
  });

  it('rejects any other url', () => {
    expect(isGroupInvitationsUrl('/chat/requests')).toBe(false);
    expect(isGroupInvitationsUrl('/chat/invitations/extra')).toBe(false);
    expect(isGroupInvitationsUrl(null)).toBe(false);
  });
});

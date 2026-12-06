import { describe, expect, it } from 'vitest';

import { LocalChatMessage } from './chat.models';
import { isReportableRoomKind } from './chat-reports.models';
import { reviewOf } from './chat-review.logic';

const message = (extra: Partial<LocalChatMessage> = {}): LocalChatMessage => ({
  id: 'm1',
  clientMessageId: 'm1',
  channelId: 'c1',
  authorId: 'u1',
  text: 'hola',
  status: 'DELIVERED',
  from: 'them',
  createdAt: '2026-10-19T14:00:00Z',
  ...extra,
});

describe('reviewOf', () => {
  it('has no review for a plain line', () => {
    expect(reviewOf(message(), new Set(), new Set())).toBeUndefined();
  });

  it('is pending for a line the viewer reported', () => {
    expect(reviewOf(message(), new Set(['m1']), new Set())).toBe('pending');
  });

  it('is cleared once the moderation let the reported line stand', () => {
    expect(reviewOf(message(), new Set(['m1']), new Set(['m1']))).toBe('cleared');
  });

  it('is pending for a line in review that someone else reported', () => {
    expect(reviewOf(message({ moderationStatus: 'PENDING_REVIEW' }), new Set(), new Set())).toBe(
      'pending',
    );
  });

  it('does not treat the held message of its own author as a report in review', () => {
    expect(
      reviewOf(
        message({ status: 'PENDING_REVIEW', moderationStatus: 'PENDING_REVIEW' }),
        new Set(),
        new Set(),
      ),
    ).toBeUndefined();
  });
});

describe('isReportableRoomKind', () => {
  it.each(['GROUP', 'STUDENT_TEACHER'])('accepts %s', kind => {
    expect(isReportableRoomKind(kind)).toBe(true);
  });

  it.each(['STUDENT_PAIR', 'DIRECT', 'FRIEND_GROUP', 'STAFF', 'ADMIN_DIRECT', '', null, undefined])(
    'refuses %s',
    kind => {
      expect(isReportableRoomKind(kind)).toBe(false);
    },
  );
});

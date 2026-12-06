import { afterEach, describe, expect, it } from 'vitest';

import { lastSeenOwnId, noteRead, resetChatReceipts, type SeenCandidate } from './chat-receipt';

const ROOM = 'room-1';
const MESSAGES: readonly SeenCandidate[] = [
  { id: 'old', from: 'me', status: 'DELIVERED', createdAt: '2020-01-01T00:00:00Z' },
  { id: 'theirs', from: 'them', status: 'DELIVERED', createdAt: '2020-01-01T00:01:00Z' },
  { id: 'newer', from: 'me', status: 'DELIVERED', createdAt: '2099-01-01T00:00:00Z' },
];

describe('lastSeenOwnId', () => {
  afterEach(() => resetChatReceipts());

  it('keeps visto on the last message already read when a newer one is still unread', () => {
    noteRead(ROOM, 'peer');

    expect(lastSeenOwnId(ROOM, 'me', ['me', 'peer'], MESSAGES)).toBe('old');
  });

  it('marks the newest message of mine once that one was read too', () => {
    noteRead(ROOM, 'peer');

    expect(
      lastSeenOwnId(
        ROOM,
        'me',
        ['me', 'peer'],
        [
          MESSAGES[0],
          { id: 'fresh', from: 'me', status: 'DELIVERED', createdAt: '2020-06-01T00:00:00Z' },
        ],
      ),
    ).toBe('fresh');
  });
});

import { describe, expect, it } from 'vitest';

import { chatFeedKey } from './chat-feed-scroll.logic';

describe('chatFeedKey', () => {
  const voiceNote = { id: 'm2', kind: 'AUDIO', audioSource: null };

  it('stays the same when a message only changes inside, like a voice note being downloaded', () => {
    const before = [{ id: 'm1' }, voiceNote];
    const after = [{ id: 'm1' }, { ...voiceNote, audioSource: { status: 'loading' } }];

    expect(chatFeedKey(after)).toBe(chatFeedKey(before));
  });

  it('changes when a message arrives', () => {
    expect(chatFeedKey([{ id: 'm1' }, { id: 'm2' }])).not.toBe(chatFeedKey([{ id: 'm1' }]));
  });

  it('changes when a message is replaced, like a sent one getting its server id', () => {
    expect(chatFeedKey([{ id: 'm1' }, { id: 'server-2' }])).not.toBe(
      chatFeedKey([{ id: 'm1' }, { id: 'local-2' }]),
    );
  });

  it('is empty for an empty chat', () => {
    expect(chatFeedKey([])).toBe('');
  });
});

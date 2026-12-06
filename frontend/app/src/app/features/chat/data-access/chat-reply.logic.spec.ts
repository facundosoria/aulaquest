import { describe, expect, it } from 'vitest';

import { LocalChatMessage } from './chat.models';
import { REPLY_PREVIEW_LENGTH, previewOf, quoteOf, referenceTo } from './chat-reply.logic';

const PARENT: LocalChatMessage = {
  id: '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30',
  clientMessageId: '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30',
  channelId: 'channel-1',
  authorId: 'ana',
  text: 'prueba',
  status: 'DELIVERED',
  from: 'them',
  createdAt: '2026-10-19T12:00:00Z',
};

describe('previewOf', () => {
  it('keeps a short text as it is', () => {
    expect(previewOf('prueba')).toBe('prueba');
  });

  it('cuts a long text to the length of a preview', () => {
    expect(previewOf('a'.repeat(500))).toHaveLength(REPLY_PREVIEW_LENGTH);
  });

  it('never splits a character made of two units when cutting', () => {
    const text = `${'a'.repeat(REPLY_PREVIEW_LENGTH - 1)}😀cola`;

    const preview = previewOf(text);

    expect([...preview]).toHaveLength(REPLY_PREVIEW_LENGTH);
    expect(preview.endsWith('😀')).toBe(true);
  });
});

describe('referenceTo', () => {
  it('quotes the message it answers with who wrote it and its first words', () => {
    expect(referenceTo(PARENT)).toEqual({
      messageId: PARENT.id,
      type: 'QUOTE',
      authorId: 'ana',
      content: 'prueba',
      available: true,
    });
  });
});

describe('quoteOf', () => {
  const nameOf = (userId: string): string | null => (userId === 'ana' ? 'Ana Paz' : null);

  it('names the author and shows the text', () => {
    expect(quoteOf(referenceTo(PARENT), { viewerId: 'user-99', youLabel: 'Vos', nameOf })).toEqual({
      authorName: 'Ana Paz',
      text: 'prueba',
      available: true,
    });
  });

  it('says "you" when the viewer wrote the message that was answered', () => {
    const own = { ...referenceTo(PARENT), authorId: 'user-99' };

    expect(quoteOf(own, { viewerId: 'user-99', youLabel: 'Vos', nameOf }).authorName).toBe('Vos');
  });

  it('leaves the author unnamed when the roster does not know them', () => {
    const stranger = { ...referenceTo(PARENT), authorId: 'someone' };

    expect(
      quoteOf(stranger, { viewerId: 'user-99', youLabel: 'Vos', nameOf }).authorName,
    ).toBeNull();
  });

  it('shows no author and no text when the original is not available', () => {
    const gone = {
      messageId: PARENT.id,
      type: 'QUOTE' as const,
      authorId: null,
      content: null,
      available: false,
    };

    expect(quoteOf(gone, { viewerId: 'user-99', youLabel: 'Vos', nameOf })).toEqual({
      authorName: null,
      text: null,
      available: false,
    });
  });
});

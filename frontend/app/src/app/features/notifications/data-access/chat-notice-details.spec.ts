import { describe, expect, it } from 'vitest';

import { closestMessagePreview } from './chat-notice-details';

describe('closestMessagePreview', () => {
  const author = '123e4567-e89b-12d3-a456-426614174000';

  it("picks that person's line closest to the notice", () => {
    expect(
      closestMessagePreview(
        [
          { authorId: author, content: 'primero', createdAt: '2026-10-25T12:00:00Z' },
          { authorId: author, content: 'el de ahora', createdAt: '2026-10-25T12:05:00Z' },
          { authorId: 'other', content: 'ajeno', createdAt: '2026-10-25T12:05:01Z' },
        ],
        author,
        '2026-10-25T12:05:02Z',
      ),
    ).toBe('el de ahora');
  });

  it('is empty when that person has no text on the page', () => {
    expect(
      closestMessagePreview(
        [{ authorId: 'other', content: 'hola', createdAt: '2026-10-25T12:00:00Z' }],
        author,
        '2026-10-25T12:00:00Z',
      ),
    ).toBe('');
  });
});

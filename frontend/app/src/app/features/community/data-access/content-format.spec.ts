import { describe, expect, it } from 'vitest';

import { commentMarkupFormat, draftPostFormat, postMarkupFormat } from './content-format';

describe('content format mapping', () => {
  it.each([
    ['MARKDOWN', 'markdown'],
    ['HTML', 'html'],
    [null, 'markdown'],
    [undefined, 'markdown'],
  ] as const)('reads a post or answer in %s as %s', (format, expected) => {
    expect(postMarkupFormat(format)).toBe(expected);
  });

  it.each([
    ['MARKDOWN', 'markdown'],
    ['TEXT', 'text'],
    [null, 'text'],
    [undefined, 'text'],
  ] as const)('reads a comment in %s as %s', (format, expected) => {
    expect(commentMarkupFormat(format)).toBe(expected);
  });

  it('starts an editor draft in the stored format, Markdown when there is none', () => {
    expect(draftPostFormat('HTML')).toBe('HTML');
    expect(draftPostFormat('MARKDOWN')).toBe('MARKDOWN');
    expect(draftPostFormat(null)).toBe('MARKDOWN');
    expect(draftPostFormat(undefined)).toBe('MARKDOWN');
  });
});

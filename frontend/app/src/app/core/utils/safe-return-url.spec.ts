import { describe, expect, it } from 'vitest';

import { safeReturnUrl } from './safe-return-url';

describe('safeReturnUrl', () => {
  it.each(['/', '/courses', '/courses/12?tab=goals', '/a/b#fragment'])(
    'keeps the same-origin path %s',
    path => {
      expect(safeReturnUrl(path)).toBe(path);
    },
  );

  it.each([
    ['null', null],
    ['empty', ''],
    ['absolute https URL', 'https://evil.example/login'],
    ['absolute http URL', 'http://evil.example'],
    ['protocol-relative URL', '//evil.example'],
    ['relative path without a leading slash', 'courses'],
    ['javascript scheme', 'javascript:alert(1)'],
    ['leading backslash', '/\\evil.example'],
    ['backslash in the middle', '/ok\\evil.example'],
    ['slash followed by backslash authority', '/\\/evil.example'],
  ])('rejects %s', (_label, raw) => {
    expect(safeReturnUrl(raw)).toBeNull();
  });
});

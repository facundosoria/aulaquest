import { describe, expect, it } from 'vitest';

import { resolveHelpScreenPath } from './resolve-help-screen-path';

describe('resolveHelpScreenPath', () => {
  it('keeps a plain path of the app', () => {
    expect(resolveHelpScreenPath('/admin/alerts')).toBe('/admin/alerts');
    expect(resolveHelpScreenPath('/admin/reports/academic-summary')).toBe(
      '/admin/reports/academic-summary',
    );
  });

  it.each([
    'http://evil.example',
    '//evil.example',
    'javascript:alert(1)',
    '/a/../b',
    '/a b',
    'admin/alerts',
    '/admin?x=1',
    '',
  ])('rejects %s', route => {
    expect(resolveHelpScreenPath(route)).toBeNull();
  });

  it('rejects null, undefined and a path over the backend limit', () => {
    expect(resolveHelpScreenPath(null)).toBeNull();
    expect(resolveHelpScreenPath(undefined)).toBeNull();
    expect(resolveHelpScreenPath('/' + 'a'.repeat(200))).toBeNull();
  });
});

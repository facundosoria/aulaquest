import { describe, expect, it } from 'vitest';
import { hasBlockedScheme } from './link-url';

describe('hasBlockedScheme', () => {
  it.each([
    'javascript:alert(1)',
    'DATA:text/html,x',
    'vbscript:msgbox(1)',
    ' Java\tScript:alert(1)',
  ])('blocks dangerous scheme %s', value => expect(hasBlockedScheme(value)).toBe(true));

  it.each([
    'tel:+5411',
    'ftp://example.org/file',
    'custom:value',
    'localhost:3000/path',
    '/relative/path',
    '#section',
    'not a URL',
  ])('allows non-dangerous address %s', value => expect(hasBlockedScheme(value)).toBe(false));
});

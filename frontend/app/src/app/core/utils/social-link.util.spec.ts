import { describe, expect, it } from 'vitest';

import { describeSocialLink, networkOf, SocialNetwork } from './social-link.util';

const network = (url: string): SocialNetwork => networkOf(new URL(url));

describe('networkOf', () => {
  it.each([
    ['https://www.linkedin.com/in/jane-doe', 'linkedin'],
    ['https://ar.linkedin.com/in/jane-doe/', 'linkedin'],
    ['https://linkedin.com/company/acme', 'website'],
    ['https://linkedin.com/in/-bad-', 'website'],
    ['https://linkedin.com/in/ab', 'website'],
    ['https://github.com/octocat', 'github'],
    ['https://www.github.com/octo-cat/', 'github'],
    ['https://github.com/octo--cat', 'website'],
    ['https://github.com/-octo', 'website'],
    ['https://github.com/octocat/repo', 'website'],
    ['https://github.com/settings', 'website'],
    ['https://gist.github.com/octocat', 'website'],
    ['https://instagram.com/jane.doe_1', 'instagram'],
    ['https://instagram.com/jane..doe', 'website'],
    ['https://instagram.com/.jane', 'website'],
    ['https://instagram.com/jane.', 'website'],
    ['https://instagram.com/explore', 'website'],
    ['https://example.com/jane', 'website'],
    ['https://notgithub.com/octocat', 'website'],
  ] as const)('%s -> %s', (url, expected) => {
    expect(network(url)).toBe(expected);
  });

  it('ignores a trailing dot in the host and letter case', () => {
    expect(network('https://GitHub.com./Octocat')).toBe('github');
  });

  it('treats reserved names case-insensitively', () => {
    expect(network('https://github.com/Settings')).toBe('website');
  });
});

describe('describeSocialLink', () => {
  it('returns null for text that is not a URL', () => {
    expect(describeSocialLink('not a url')).toBeNull();
  });

  it.each(['ftp://example.com', 'javascript:alert(1)', 'mailto:a@b.c'])(
    'returns null for the non-http scheme %s',
    url => {
      expect(describeSocialLink(url)).toBeNull();
    },
  );

  it('hides the scheme, www and a trailing slash', () => {
    expect(describeSocialLink('https://www.github.com/octocat/')).toEqual({
      network: 'github',
      visible: 'github.com/octocat',
      href: 'https://www.github.com/octocat/',
    });
  });

  it('shows only the host for a root address', () => {
    expect(describeSocialLink('https://example.com/')?.visible).toBe('example.com');
  });

  it('keeps the query string in the visible text', () => {
    expect(describeSocialLink('https://example.com/p?x=1')?.visible).toBe('example.com/p?x=1');
  });

  it('keeps the original address as the link target', () => {
    const url = 'http://ar.linkedin.com/in/jane-doe';
    expect(describeSocialLink(url)).toMatchObject({ network: 'linkedin', href: url });
  });
});

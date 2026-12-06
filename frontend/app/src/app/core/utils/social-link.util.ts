/** Classifies saved social profile addresses, the same way the backend does when it stores them. */

/** Which mark to draw next to a saved address. `website` is any other http(s) address. */
export type SocialNetwork = 'linkedin' | 'github' | 'instagram' | 'website';

/** A saved address, ready to show as a row. */
export interface SocialLinkView {
  network: SocialNetwork;
  /** Host and path, without the scheme. */
  visible: string;
  href: string;
}

/** GitHub paths that are site sections, not a person's profile. */
const GITHUB_RESERVED = new Set([
  'about',
  'account',
  'apps',
  'codespaces',
  'collections',
  'contact',
  'customer-stories',
  'enterprise',
  'events',
  'explore',
  'features',
  'git-guides',
  'issues',
  'join',
  'login',
  'logout',
  'marketplace',
  'new',
  'notifications',
  'organizations',
  'orgs',
  'pricing',
  'pulls',
  'readme',
  'search',
  'security',
  'settings',
  'signup',
  'site',
  'sponsors',
  'team',
  'topics',
  'trending',
]);

/** Instagram paths that are site sections, not a person's profile. */
const INSTAGRAM_RESERVED = new Set([
  'about',
  'accounts',
  'developer',
  'direct',
  'directory',
  'emails',
  'explore',
  'legal',
  'p',
  'privacy',
  'reel',
  'reels',
  'stories',
  'tags',
  'tv',
]);

/** `/in/{slug}`: 3 to 100 letters, digits or hyphens, not starting or ending with a hyphen. */
const LINKEDIN_PROFILE = /^\/in\/[a-z0-9][a-z0-9-]{1,98}[a-z0-9]$/i;

/** `/{username}`: GitHub's 1 to 39 character name, no leading, trailing or doubled hyphen. */
const GITHUB_USER = /^\/[a-z0-9](?:[a-z0-9]|-(?=[a-z0-9])){0,38}$/i;

/** `/{username}`: Instagram's 1 to 30 character name, no leading, trailing or doubled dot. */
const INSTAGRAM_USER = /^\/(?!\.)(?!.*\.\.)[a-z0-9._]{1,30}(?<!\.)$/i;

/** Host without a trailing dot or a leading `www.`. */
function bareHost(hostname: string): string {
  const host = hostname.toLowerCase().replace(/\.+$/, '');
  return host.startsWith('www.') ? host.slice(4) : host;
}

function matchesDomain(host: string, domain: string): boolean {
  return host === domain || host.endsWith(`.${domain}`);
}

/** Path used to recognize a profile. A single trailing slash does not count. */
function profilePath(pathname: string): string {
  if (pathname.length > 1 && pathname.endsWith('/')) return pathname.slice(0, -1);
  return pathname || '/';
}

/**
 * Same rule as the backend: a real LinkedIn (any country subdomain), GitHub or
 * Instagram profile belongs to its network; any other address is a website.
 */
export function networkOf(url: URL): SocialNetwork {
  const host = bareHost(url.hostname);
  const path = profilePath(url.pathname);
  const username = path.slice(1).toLowerCase();
  if (matchesDomain(host, 'linkedin.com') && LINKEDIN_PROFILE.test(path)) return 'linkedin';
  if (host === 'github.com' && GITHUB_USER.test(path) && !GITHUB_RESERVED.has(username)) {
    return 'github';
  }
  if (host === 'instagram.com' && INSTAGRAM_USER.test(path) && !INSTAGRAM_RESERVED.has(username)) {
    return 'instagram';
  }
  return 'website';
}

/** How a stored address is drawn: mark and the part without the scheme. */
export function describeSocialLink(url: string): SocialLinkView | null {
  let parsed: URL;
  try {
    parsed = new URL(url);
  } catch {
    return null;
  }
  if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') return null;
  const host = bareHost(parsed.hostname);
  const visiblePath = `${parsed.pathname}${parsed.search}`.replace(/\/$/, '');
  return {
    network: networkOf(parsed),
    visible: `${host}${visiblePath && visiblePath !== '/' ? visiblePath : ''}`,
    href: url,
  };
}

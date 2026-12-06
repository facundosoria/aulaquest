import { organizationSegmentFromPath, organizationSlugFromUrl } from './organization-slug.util';

describe('organizationSegmentFromPath', () => {
  it('returns the raw segment of a scoped path', () => {
    expect(organizationSegmentFromPath('/o/tup/dashboard')).toBe('tup');
    expect(organizationSegmentFromPath('/o/a%20b')).toBe('a%20b');
  });

  it('returns null outside an organization route', () => {
    expect(organizationSegmentFromPath('/platform/login')).toBeNull();
    expect(organizationSegmentFromPath('/o')).toBeNull();
    expect(organizationSegmentFromPath('/other/o/tup')).toBeNull();
  });
});

describe('organizationSlugFromUrl', () => {
  it('reads the slug from the path and ignores the query and the fragment', () => {
    expect(organizationSlugFromUrl('/o/tup/login?x=1#frag')).toBe('tup');
    expect(organizationSlugFromUrl('/o/tup')).toBe('tup');
  });

  it('decodes the slug', () => {
    expect(organizationSlugFromUrl('/o/a%20b/login')).toBe('a b');
  });

  it('answers null for a malformed encoding', () => {
    expect(organizationSlugFromUrl('/o/%E0%A4%A/login')).toBeNull();
    expect(organizationSlugFromUrl('/login?returnUrl=%2Fo%2F%25E0%25A4%25A%2Fx')).toBeNull();
  });

  it('falls back to the returnUrl of an unscoped path', () => {
    expect(organizationSlugFromUrl('/login?returnUrl=%2Fo%2Futn%2Fattendance%2Fscan')).toBe('utn');
    expect(organizationSlugFromUrl('/login?returnUrl=%2Fo%2Futn')).toBe('utn');
  });

  it('does not look at the returnUrl of a platform path', () => {
    expect(organizationSlugFromUrl('/platform/login?returnUrl=%2Fo%2Futn%2Fx')).toBeNull();
  });

  it('answers null when no organization is named', () => {
    expect(organizationSlugFromUrl('/login')).toBeNull();
    expect(organizationSlugFromUrl('/login?returnUrl=%2Fprofile')).toBeNull();
    expect(organizationSlugFromUrl('')).toBeNull();
  });
});

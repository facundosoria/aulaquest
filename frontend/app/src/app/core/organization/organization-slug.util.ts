const ORGANIZATION_PATH = /^\/o\/([^/]+)(?:\/|$)/;

/** The raw (still encoded) `/o/<slug>` segment of a path, or `null` when the path is not scoped. */
export function organizationSegmentFromPath(path: string): string | null {
  return ORGANIZATION_PATH.exec(path)?.[1] ?? null;
}

/**
 * The organization slug a URL belongs to: the `/o/<slug>` segment of its path or, on a path that
 * is neither scoped nor in the platform namespace (`/login?returnUrl=/o/<slug>/...`), the slug of
 * its `returnUrl`. A malformed percent-encoding yields `null`. This is the only place that parses
 * the slug out of a URL; every guard, interceptor and service goes through it.
 */
export function organizationSlugFromUrl(url: string): string | null {
  const path = url.split(/[?#]/, 1)[0] ?? '';
  const segment = organizationSegmentFromPath(path);
  if (segment) return decodeSlug(segment);
  if (path === '/platform' || path.startsWith('/platform/')) return null;

  const query = url.split('?', 2)[1]?.split('#', 1)[0] ?? '';
  const returnUrl = new URLSearchParams(query).get('returnUrl');
  const returnSegment = organizationSegmentFromPath(returnUrl?.split(/[?#]/, 1)[0] ?? '');
  return returnSegment ? decodeSlug(returnSegment) : null;
}

function decodeSlug(value: string): string | null {
  try {
    return decodeURIComponent(value);
  } catch {
    return null;
  }
}

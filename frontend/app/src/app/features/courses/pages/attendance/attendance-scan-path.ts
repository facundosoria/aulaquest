/** Path of the student scan page inside an organization: `/o/<slug>/attendance/scan`. */
export function attendanceScanPath(slug: string): string {
  return `/o/${encodeURIComponent(slug)}/attendance/scan`;
}

/** Returns the organization a scan belongs to, or null when neither route nor session names it. */
export function attendanceScanSlug(
  routeSlug: string | null,
  sessionSlug: string | null,
): string | null {
  return routeSlug ?? sessionSlug;
}

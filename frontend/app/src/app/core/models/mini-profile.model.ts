/** Profile card of another account (`GET /api/users/profile/{id}/mini`). */
export interface MiniProfile {
  id: string;
  /** Opaque reference for public URLs, so that they do not carry the internal id. */
  publicRef?: string | null;
  firstNames: string;
  lastNames: string;
  githubUsername?: string | null;
  /** Presigned GET url (valid ~1h), or null when the user has no avatar. */
  avatarUrl?: string | null;
  /** Presigned GET url (valid ~1h), or null when the user has no banner. */
  bannerUrl?: string | null;
  description?: string | null;
  /** ISO-3166-1 alpha-2 code. */
  country?: string | null;
  city?: string | null;
  /** IANA time zone id, e.g. `America/Argentina/Cordoba`. */
  timeZone?: string | null;
  workplace?: string | null;
  /** Absolute http(s) profile addresses; empty when none are set. */
  socialLinks?: string[];
}

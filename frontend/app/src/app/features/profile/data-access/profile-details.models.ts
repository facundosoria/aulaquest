import { SocialNetwork, describeSocialLink, networkOf } from '../../../core/utils/social-link.util';

/** Max length of `city`, counted after whitespace normalization. */
export const CITY_MAX_LENGTH = 100;

/** Max length of `workplace`, counted after whitespace normalization. */
export const WORKPLACE_MAX_LENGTH = 100;

/** Max length of one social profile address. */
export const SOCIAL_LINK_MAX_LENGTH = 300;

/** How many social profile addresses the form and the service accept. */
export const SOCIAL_LINK_LIMIT = 4;

/** Max length of `description`; longer texts get a `validation` problem from users-service. */
export const DESCRIPTION_MAX_LENGTH = 250;

/**
 * The caller's own extended profile, from GET /api/users/me/profile-details.
 *
 * The endpoint never answers 404: a field never set comes back `null`
 * (`false` for `emailVisibleToCourse`). The access timestamps stay `null`
 * until the first successful login.
 */
export interface ProfileDetails {
  /** ISO-3166-1 alpha-2 code. */
  country: string | null;
  city: string | null;
  /** IANA time zone id, e.g. `America/Argentina/Cordoba`. */
  timeZone: string | null;
  /** Short bio, shown and edited in place on the identity card (task #4489). */
  description: string | null;
  emailVisibleToCourse: boolean;
  firstAccessAt: string | null;
  lastAccessAt: string | null;
  /** Free-text workplace, or `null` until set. */
  workplace: string | null;
  /** Absolute profile addresses. Empty when none are set. */
  socialLinks: string[];
}

/**
 * The extended profile of another account, as users-service scopes it to the caller's role:
 * `email` and the access dates arrive `null` when the role may not see them.
 */
export interface OtherProfileDetails extends ProfileDetails {
  email: string | null;
}

/**
 * Partial update for PATCH /api/users/me/profile-details: a field left out
 * keeps its current value. `city` and `description` are cleared by sending a blank
 * string; `country` and `timeZone` cannot be cleared, only changed. `socialLinks`
 * replaces the whole list; an empty array clears it.
 */
export interface UpdateProfileDetailsRequest {
  country?: string;
  city?: string;
  description?: string;
  timeZone?: string;
  emailVisibleToCourse?: boolean;
  workplace?: string;
  socialLinks?: string[];
}

/** What the edit form holds; every text field is the raw input value. */
export interface ProfileDetailsFormValue {
  country: string;
  city: string;
  timeZone: string;
  emailVisibleToCourse: boolean;
  workplace: string;
  /** One value per field. Empty strings are not sent. */
  socialLinks: Readonly<Record<SocialNetwork, string>>;
}

/** Same whitespace rule as the backend: trim and collapse runs of whitespace. */
export function normalizeText(value: string): string {
  return value.trim().replace(/\s+/g, ' ');
}

/** Same rule as the backend: `<` followed by a letter, `/letter`, `!` or `?` is a tag. */
const HTML_TAG = /<(?:\/?[A-Za-z]|[!?])/;

/** Whether the text would be rejected by the backend for containing HTML. */
export function containsHtml(value: string): boolean {
  return HTML_TAG.test(value);
}

/** A field the profile form has its own input for. `website` takes any http(s) address. */
export type ProfileNetwork = SocialNetwork;

/** One field per network, in the order the form and the read view show them. */
export const PROFILE_NETWORKS: readonly ProfileNetwork[] = [
  'github',
  'linkedin',
  'website',
  'instagram',
];

/**
 * Order the addresses are sent in. The backend gives a profile to its own network
 * first and any later one to the website, so the website goes last.
 */
const SEND_ORDER: readonly ProfileNetwork[] = ['github', 'linkedin', 'instagram', 'website'];

const PROFILE_ERROR: Record<Exclude<ProfileNetwork, 'website'>, string> = {
  linkedin: 'profile.details.errors.linkedin',
  github: 'profile.details.errors.github',
  instagram: 'profile.details.errors.instagram',
};

/** A URI scheme; `host:8080` is a port, not a scheme. */
const SCHEME = /^[a-z][a-z0-9+.-]*:(?!\d+(?:[/?#]|$))/i;

interface ParsedHttpUrl {
  url: URL;
  /** What we store: the address as the URL parser writes it, with `https://` added when it had no scheme. */
  stored: string;
}

/**
 * Parses an http(s) address. `null` when the text is blank, HTML, too long,
 * carries credentials, or is not an http(s) URL.
 */
function parseHttpUrl(value: string): ParsedHttpUrl | null {
  const trimmed = value.trim();
  if (!trimmed || containsHtml(trimmed) || trimmed.length > SOCIAL_LINK_MAX_LENGTH) return null;
  const withScheme = SCHEME.test(trimmed) ? trimmed : `https://${trimmed}`;
  if (withScheme.length > SOCIAL_LINK_MAX_LENGTH) return null;
  let url: URL;
  try {
    url = new URL(withScheme);
  } catch {
    return null;
  }
  if (url.protocol !== 'http:' && url.protocol !== 'https:') return null;
  if (!url.hostname || url.username || url.password) return null;
  return { url, stored: url.href };
}

/**
 * Turns what the person typed into the absolute URL the service stores.
 * A blank slot is `null`. An address without a scheme is stored as `https://`.
 * Returns `null` when the text is not an http(s) address.
 */
export function normalizeSocialLink(value: string): string | null {
  return parseHttpUrl(value)?.stored ?? null;
}

/**
 * Message key for one field. Empty when the slot is blank or valid: the LinkedIn,
 * GitHub and Instagram fields need a profile of that network; the website takes
 * any http(s) address, even a profile that is also in its own field.
 * The card translates the key.
 */
export function socialLinkError(value: string, network: ProfileNetwork): string {
  const trimmed = value.trim();
  if (!trimmed) return '';
  if (containsHtml(trimmed)) return 'profile.details.errors.html';
  if (trimmed.length > SOCIAL_LINK_MAX_LENGTH) return 'profile.details.errors.maxLength';
  const parsed = parseHttpUrl(trimmed);
  if (!parsed) return 'profile.details.errors.http';
  if (network === 'website') return '';
  return networkOf(parsed.url) === network ? '' : PROFILE_ERROR[network];
}

/** The address as the URL parser writes it, so two spellings of one address compare equal. */
function canonicalLink(link: string): string {
  try {
    return new URL(link).href;
  } catch {
    return link;
  }
}

/** Same addresses, whatever their order. */
function sameLinks(left: readonly string[], right: readonly string[]): boolean {
  const a = left.map(canonicalLink).sort();
  const b = right.map(canonicalLink).sort();
  return a.length === b.length && a.every((link, index) => link === b[index]);
}

/**
 * Puts each stored address in a field, in the order stored, like the backend:
 * the first profile of a network takes its field and any other address is the
 * website. The backend keeps at most one address per field, so none is lost.
 */
export function assignLinkSlots(
  links: readonly string[] | null | undefined,
): Record<ProfileNetwork, string> {
  const slots: Record<ProfileNetwork, string> = {
    linkedin: '',
    github: '',
    instagram: '',
    website: '',
  };
  for (const link of links ?? []) {
    const described = describeSocialLink(link);
    if (!described) continue;
    const network = slots[described.network] ? 'website' : described.network;
    if (!slots[network]) slots[network] = link;
  }
  return slots;
}

/**
 * Builds the PATCH body with only what changed, so an untouched field is never
 * re-sent. Returns `null` when nothing changed (no request needed).
 */
export function buildProfileDetailsUpdate(
  current: ProfileDetails,
  form: ProfileDetailsFormValue,
): UpdateProfileDetailsRequest | null {
  const body: UpdateProfileDetailsRequest = {};

  if (form.country && form.country !== current.country) body.country = form.country;
  if (form.timeZone && form.timeZone !== current.timeZone) body.timeZone = form.timeZone;

  const city = normalizeText(form.city);
  if (city !== (current.city ?? '')) body.city = city;

  const workplace = normalizeText(form.workplace);
  if (workplace !== (current.workplace ?? '')) body.workplace = workplace;

  const socialLinks = SEND_ORDER.map(network =>
    normalizeSocialLink(form.socialLinks[network]),
  ).filter((link): link is string => link !== null);
  if (!sameLinks(socialLinks, current.socialLinks ?? [])) body.socialLinks = socialLinks;

  if (form.emailVisibleToCourse !== current.emailVisibleToCourse) {
    body.emailVisibleToCourse = form.emailVisibleToCourse;
  }

  return Object.keys(body).length > 0 ? body : null;
}

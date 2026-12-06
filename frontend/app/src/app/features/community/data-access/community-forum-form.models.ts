/**
 * Shared contract between the forum form, the forum actions and the community page (HU-C2.1-T2).
 */

/** Editable fields of a forum, keyed as the form and the server errors refer to them. */
export type ForumFieldKey = 'title' | 'description';

/** Per-field error messages as i18n keys (never raw backend text). */
export type ForumFieldErrors = Partial<Record<ForumFieldKey, string>>;

/** Values the forum form emits on submit; the page maps them to a create or update request. */
export interface ForumFormValue {
  title: string;
  description: string;
}

/**
 * Most forums a cohort can have, archived ones included. It mirrors the backend limit (409
 * `forum-limit-reached` past it); the screen uses it to explain the disabled «Nuevo foro» before
 * the request, and as the `max` of the message when the problem carries no `params`.
 *
 * Mirror of `ForumService.MAX_FORUMS_PER_COHORT` in tpi-community, added by the backend PR
 * https://github.com/2026-P4-BE/tpi-community/pull/299: change both together.
 */
export const FORUM_MAX_PER_COHORT = 50;

/** Longest title the backend accepts (VARCHAR(150) of forums.title). */
export const FORUM_TITLE_MAX_LENGTH = 150;

/** Frontend-only cap: the backend has no description limit (reported to the tpi-community team). */
export const FORUM_DESCRIPTION_MAX_LENGTH = 400;

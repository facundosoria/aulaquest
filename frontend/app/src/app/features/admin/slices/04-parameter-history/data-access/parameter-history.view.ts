import { isSystemActor } from '../../../data-access/system-actor';
import { UserLookup } from '../../../data-access/user-lookup.service';
import {
  HistoryAuthorInfo,
  HistoryUser,
  HistoryVersionView,
  ParameterHistoryEntry,
} from './parameter-history.model';

/** Localized labels supplied by the presentation layer; this mapper stays independent of i18n. */
export interface HistoryAuthorLabels {
  readonly loading: string;
  readonly unknown: string;
}

/** Spanish defaults preserve the existing pure-mapper API for callers and tests. */
export const DEFAULT_HISTORY_AUTHOR_LABELS: HistoryAuthorLabels = {
  loading: 'Cargando autor…',
  unknown: 'Usuario sin nombre',
};

/** Shown for an author the users directory could not name: its account id tells a person nothing. */
export const UNKNOWN_AUTHOR_LABEL = DEFAULT_HISTORY_AUTHOR_LABELS.unknown;

/** True for a write made by the platform itself: no author, or a `SYSTEM` actor. */
export function isSystemAuthor(changedBy: string | null | undefined): boolean {
  return !changedBy || isSystemActor(changedBy);
}

/**
 * Account ids to look up for a history: each real author once, in order of appearance. System
 * actors are not accounts, so they are never asked for.
 */
export function historyAuthorIds(entries: readonly ParameterHistoryEntry[]): string[] {
  return [
    ...new Set(entries.map(entry => entry.changedBy).filter(author => !isSystemAuthor(author))),
  ];
}

/**
 * Indexes the accounts looked up, as the history names them. The key is always the id that was
 * asked for (what the history carries in `changedBy`), never the `id` of the answer: users-service
 * may write the same id in another form (e.g. another letter case) and the author would not be
 * found. An account without names falls back to its email; one with neither is left out, so the
 * history reads it as an unnamed user.
 */
export function toHistoryUserMap(users: ReadonlyMap<string, UserLookup>): Map<string, HistoryUser> {
  const map = new Map<string, HistoryUser>();
  for (const [requestedId, user] of users) {
    const name = [user.firstNames, user.lastNames].filter(Boolean).join(' ').trim();
    const fullName = name || user.email;
    if (fullName) {
      map.set(requestedId, { fullName, email: user.email });
    }
  }
  return map;
}

/**
 * Resolves an author identifier into what the history displays: name and optional email. The
 * account id of a user is never shown, not even in a tooltip: an author the directory cannot name
 * reads as an unnamed user.
 *
 * Every system actor (`SYSTEM`, `SYSTEM_SEED`, `SYSTEM_ALIGN`, ...) is a write made by
 * the platform itself, never a directory user, so all of them read as "Sistema" while the
 * tooltip keeps the name of the job.
 */
export function formatHistoryAuthor(
  changedBy: string | null | undefined,
  userMap?: Map<string, HistoryUser>,
  authorLoading = false,
  labels: HistoryAuthorLabels = DEFAULT_HISTORY_AUTHOR_LABELS,
): HistoryAuthorInfo {
  if (!changedBy) {
    return { displayName: 'Sistema', tooltip: 'SYSTEM' };
  }
  if (isSystemActor(changedBy)) {
    return { displayName: 'Sistema', tooltip: changedBy };
  }
  const user = userMap?.get(changedBy);
  if (user) {
    return {
      displayName: user.fullName,
      // The name falls back to the email when a user has no names: show it only once.
      email: user.email && user.email !== user.fullName ? user.email : undefined,
    };
  }
  return { displayName: authorLoading ? labels.loading : labels.unknown };
}

/** What `UserLookupService` knows so far: the accounts it resolved and the ids it could not. */
export interface HistoryAuthorLookups {
  users: ReadonlyMap<string, UserLookup>;
  unknown: ReadonlySet<string>;
  failed: ReadonlySet<string>;
}

/**
 * Newest version first, each with its author resolved, so the history page and the catalog
 * side panel render the same list. An author reads as loading until its own lookup answers,
 * in whatever way; after a 404 or a failure it reads as an unnamed user.
 */
export function withHistoryAuthors(
  entries: readonly ParameterHistoryEntry[],
  lookups: HistoryAuthorLookups,
  labels: HistoryAuthorLabels = DEFAULT_HISTORY_AUTHOR_LABELS,
): HistoryVersionView[] {
  const userMap = toHistoryUserMap(lookups.users);
  const settled = (id: string): boolean =>
    lookups.users.has(id) || lookups.unknown.has(id) || lookups.failed.has(id);
  return [...entries]
    .sort((a, b) => b.version - a.version)
    .map(entry => ({
      ...entry,
      author: formatHistoryAuthor(entry.changedBy, userMap, !settled(entry.changedBy), labels),
    }));
}

import { HttpContext } from '@angular/common/http';
import { Injectable, type Signal, inject, signal } from '@angular/core';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { httpStatusOf } from '../../../core/models/problem-details.model';
import { joinedPersonName } from './person-name';

/** A person the chat directory knows, as `GET /chat/directory/people` names them. */
export interface ChatPersonName {
  readonly userId: string;
  readonly firstNames: string;
  readonly lastNames: string;
  readonly fullName: string;
  readonly role: string;
}

/** Ids the backend names in one request. */
export const CHAT_PEOPLE_PAGE = 50;

const PEOPLE_API = '/notifications/chat/directory/people';

/** Directory and chat ids are UUIDs: compare them trimmed and lower-cased. */
function idKey(id: string | null | undefined): string {
  return id?.trim().toLowerCase() ?? '';
}

/**
 * Whether a failed lookup is worth asking again later: the network failed (status 0, or no HTTP
 * status at all) or the server did (5xx). A 4xx answers the same way every time, so asking again
 * would only repeat the same failure.
 */
function isRetryable(error: unknown): boolean {
  const status = httpStatusOf(error);
  return status === null || status === 0 || status >= 500;
}

/** Name to show for a directory entry: first and last names, else its full name, else null. */
function displayNameOf(person: ChatPersonName): string | null {
  return (
    joinedPersonName(person.firstNames, person.lastNames) ?? joinedPersonName(person.fullName, null)
  );
}

/**
 * Names people for the chat list and the bell from the chat directory. Unlike the users profile,
 * the directory answers students too, so a student sees who wrote to them instead of a placeholder.
 *
 * Ids are compared trimmed and lower-cased, so the same person asked for as `ABC…` and `abc…` is
 * one request and one entry. Ids asked for in the same tick go out together, at most
 * {@link CHAT_PEOPLE_PAGE} per request, and each id is asked for once.
 *
 * Only entries that carry a real name are kept: an entry without one, or an id the response leaves
 * out, stays unnamed so callers keep their own fallback (the public profile, the roster) instead of
 * a placeholder. A failed request is optional and never toasts: callers keep their fallback. Its ids
 * are forgotten, so a later call asks again, only when the network or the server failed (status 0
 * or 5xx). After a 4xx (for example a role the directory does not answer) they stay asked and are
 * not requested again in this session: the effects that call {@link request} would otherwise send
 * the same failing request every time the chat or the bell renders.
 */
@Injectable({ providedIn: 'root' })
export class ChatPeopleNamesService {
  private readonly http = inject(HttpGenericService);

  private readonly asked = new Set<string>();
  private queued: string[] = [];
  private flushScheduled = false;
  private readonly known = signal<ReadonlyMap<string, ChatPersonName>>(new Map());

  /** People named so far, keyed by the trimmed, lower-cased id. It only grows. */
  readonly users: Signal<ReadonlyMap<string, ChatPersonName>> = this.known.asReadonly();

  /** Asks for the names of the given ids. Blank ids and ids already asked for are skipped. */
  request(ids: Iterable<string>): void {
    for (const id of ids) {
      const key = idKey(id);
      if (key && !this.asked.has(key)) {
        this.asked.add(key);
        this.queued.push(key);
      }
    }
    if (this.queued.length > 0 && !this.flushScheduled) {
      this.flushScheduled = true;
      queueMicrotask(() => this.flush());
    }
  }

  /** Full name of `id` if the directory already named it, whatever the casing of `id`. */
  nameOf(id: string | null | undefined): string | null {
    const key = idKey(id);
    if (!key) return null;
    const person = this.known().get(key);
    return person ? displayNameOf(person) : null;
  }

  private flush(): void {
    this.flushScheduled = false;
    const ids = this.queued;
    this.queued = [];
    for (let start = 0; start < ids.length; start += CHAT_PEOPLE_PAGE) {
      this.fetch(ids.slice(start, start + CHAT_PEOPLE_PAGE));
    }
  }

  private fetch(ids: readonly string[]): void {
    // error-toast-exempt: a background read; on a failure the callers keep their own fallback.
    this.http
      .get<readonly ChatPersonName[] | null>(PEOPLE_API, {
        params: { ids: ids.join(',') },
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .subscribe({
        next: people => this.remember(ids, Array.isArray(people) ? people : []),
        error: (error: unknown) => {
          if (isRetryable(error)) ids.forEach(id => this.asked.delete(id));
        },
      });
  }

  /** Keeps the named entries of `people` that answer one of `ids`; a named entry wins a duplicate. */
  private remember(ids: readonly string[], people: readonly ChatPersonName[]): void {
    const wanted = new Set(ids);
    const named = new Map<string, ChatPersonName>();
    for (const person of people) {
      const key = idKey(typeof person?.userId === 'string' ? person.userId : null);
      if (!wanted.has(key) || named.has(key) || !displayNameOf(person)) continue;
      named.set(key, person);
    }
    if (named.size === 0) return;
    this.known.update(current => {
      const next = new Map(current);
      named.forEach((person, key) => next.set(key, person));
      return next;
    });
  }
}

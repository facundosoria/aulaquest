import { Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, Subject, catchError, debounce, map, of, switchMap, tap, timer } from 'rxjs';

import type { GlobalDirectoryPerson, ParticipantRole } from './chat.models';
import { ChatService } from './chat.service';
import type { PanelSearchResult } from './chat-panel.models';
import { joinedPersonName } from './person-name';

/** Quiet time after the last keystroke before the directory is asked. */
export const DIRECTORY_SEARCH_DEBOUNCE_MS = 250;

/** Outcome of one search: the rows to show, or none when the directory could not answer. */
interface SearchOutcome {
  readonly rows: readonly PanelSearchResult[];
  readonly failed: boolean;
}

/** The row the panel shows for a person of the global directory. */
function toResult(person: GlobalDirectoryPerson): PanelSearchResult {
  return {
    userId: person.userId,
    name: joinedPersonName(person.firstNames, person.lastNames) ?? person.fullName ?? '',
    legajo: null,
    role: person.role as ParticipantRole,
    kind: 'DIRECT',
    access: 'OPEN',
    existingConversationId: person.conversationId ?? null,
    requestStatus: person.requestStatus ?? null,
    incomingRequestFolder: person.incomingRequestFolder ?? null,
    courseId: null,
    courseTag: null,
  };
}

/**
 * Search of the floating chat panel over every student and professor of the platform, not only the
 * people of the caller's courses. Each person appears once, with the room or request the caller
 * already has with them.
 *
 * Typing is debounced and an older answer never overwrites a newer query: the last query wins. A
 * blank query clears the results at once and asks nothing. A failed search shows no one and is
 * reported through {@link failed}, so the next query starts clean.
 */
@Injectable({ providedIn: 'root' })
export class ChatDirectorySearchService {
  private readonly chat = inject(ChatService);
  private readonly queries = new Subject<string>();
  private readonly resultsState = signal<readonly PanelSearchResult[]>([]);
  private readonly loadingState = signal(false);
  private readonly failedState = signal(false);

  /** People that match the last query. */
  readonly results = this.resultsState.asReadonly();
  /** Whether a query is waiting for its answer, from the first keystroke on. */
  readonly loading = this.loadingState.asReadonly();
  /** Whether the last search could not be answered. */
  readonly failed = this.failedState.asReadonly();

  constructor() {
    this.queries
      .pipe(
        debounce(query => (query ? timer(DIRECTORY_SEARCH_DEBOUNCE_MS) : of(0))),
        switchMap(query => this.search(query)),
        takeUntilDestroyed(),
      )
      .subscribe(outcome => {
        this.resultsState.set(outcome.rows);
        this.failedState.set(outcome.failed);
        this.loadingState.set(false);
      });
  }

  /** Sets the text to search; a blank one clears the results. */
  setQuery(raw: string): void {
    const query = raw.trim();
    if (!query) {
      this.resultsState.set([]);
      this.failedState.set(false);
    }
    this.loadingState.set(query.length > 0);
    this.queries.next(query);
  }

  private search(query: string): Observable<SearchOutcome> {
    if (!query) {
      return of({ rows: [], failed: false });
    }
    return this.chat.searchDirectory(query).pipe(
      map(found => ({ rows: found.content.map(toResult), failed: false })),
      tap({ error: () => this.loadingState.set(false) }),
      catchError(() => of({ rows: [], failed: true })),
    );
  }
}

import { TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  ChatDirectorySearchService,
  DIRECTORY_SEARCH_DEBOUNCE_MS,
} from './chat-directory-search.service';
import type { GlobalDirectoryPage, GlobalDirectoryPerson } from './chat.models';
import { ChatService } from './chat.service';

function person(overrides: Partial<GlobalDirectoryPerson> = {}): GlobalDirectoryPerson {
  return {
    userId: 'ana',
    firstNames: 'Ana',
    lastNames: 'Gómez',
    fullName: 'Ana Gómez',
    role: 'STUDENT',
    sharesCourse: false,
    conversationId: null,
    requestStatus: null,
    incomingRequestFolder: null,
    ...overrides,
  };
}

function page(...content: GlobalDirectoryPerson[]): GlobalDirectoryPage {
  return { content, totalElements: content.length };
}

describe('ChatDirectorySearchService', () => {
  let service: ChatDirectorySearchService;
  let handler: (query: string) => Observable<GlobalDirectoryPage>;
  const searchDirectory = vi.fn((query: string) => handler(query));

  beforeEach(() => {
    vi.useFakeTimers();
    searchDirectory.mockClear();
    handler = (): Observable<GlobalDirectoryPage> => of(page());
    TestBed.configureTestingModule({
      providers: [{ provide: ChatService, useValue: { searchDirectory } }],
    });
    service = TestBed.inject(ChatDirectorySearchService);
  });

  afterEach(() => {
    vi.useRealTimers();
    TestBed.resetTestingModule();
  });

  it('keeps the folder of the request a person sent the caller', () => {
    handler = (): Observable<GlobalDirectoryPage> =>
      of(page(person({ incomingRequestFolder: 'SPAM' }), person({ userId: 'luis' })));

    service.setQuery('a');
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS);

    expect(service.results()[0].incomingRequestFolder).toBe('SPAM');
    expect(service.results()[1].incomingRequestFolder).toBeNull();
  });

  it('asks the directory once, after the person stops typing', () => {
    service.setQuery('a');
    service.setQuery('an');
    service.setQuery('ana');
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS - 1);
    expect(searchDirectory).not.toHaveBeenCalled();

    vi.advanceTimersByTime(1);

    expect(searchDirectory).toHaveBeenCalledTimes(1);
    expect(searchDirectory).toHaveBeenCalledWith('ana');
  });

  it('reads as loading from the first keystroke until the answer arrives', () => {
    const answer = new Subject<GlobalDirectoryPage>();
    handler = (): Observable<GlobalDirectoryPage> => answer;

    service.setQuery('ana');
    expect(service.loading()).toBe(true);
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS);
    expect(service.loading()).toBe(true);

    answer.next(page(person()));

    expect(service.loading()).toBe(false);
  });

  it('lists a person once, with the room and the request state the directory reports', () => {
    handler = (): Observable<GlobalDirectoryPage> =>
      of(
        page(
          person({ conversationId: 'room-1' }),
          person({ userId: 'luis', firstNames: 'Luis', lastNames: 'Pérez', fullName: null }),
          person({
            userId: 'eva',
            fullName: 'Eva Díaz',
            role: 'PROFESSOR',
            requestStatus: 'PENDING',
          }),
        ),
      );

    service.setQuery('a');
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS);

    const rows = service.results();
    expect(rows.map(row => row.userId)).toEqual(['ana', 'luis', 'eva']);
    expect(rows[0]).toMatchObject({
      name: 'Ana Gómez',
      role: 'STUDENT',
      existingConversationId: 'room-1',
      courseId: null,
      requestStatus: null,
    });
    expect(rows[1].name).toBe('Luis Pérez');
    expect(rows[1].existingConversationId).toBeNull();
    expect(rows[2]).toMatchObject({ role: 'PROFESSOR', requestStatus: 'PENDING' });
  });

  it('reads a directory without the room and request fields as having neither', () => {
    const legacy = {
      userId: 'ana',
      firstNames: 'Ana',
      lastNames: 'Gómez',
      fullName: 'Ana Gómez',
      role: 'STUDENT',
      sharesCourse: true,
    } as unknown as GlobalDirectoryPerson;
    handler = (): Observable<GlobalDirectoryPage> => of({ content: [legacy], totalElements: 1 });

    service.setQuery('ana');
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS);

    expect(service.results()[0].existingConversationId).toBeNull();
    expect(service.results()[0].requestStatus).toBeNull();
  });

  it('keeps only the answer of the last query', () => {
    const first = new Subject<GlobalDirectoryPage>();
    const second = new Subject<GlobalDirectoryPage>();
    handler = (query: string): Observable<GlobalDirectoryPage> =>
      query === 'ana' ? first : second;

    service.setQuery('ana');
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS);
    service.setQuery('luis');
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS);
    first.next(page(person()));
    second.next(page(person({ userId: 'luis', fullName: 'Luis Pérez' })));

    expect(service.results().map(row => row.userId)).toEqual(['luis']);
  });

  it('clears the results and asks nothing for a blank query', () => {
    handler = (): Observable<GlobalDirectoryPage> => of(page(person()));
    service.setQuery('ana');
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS);
    expect(service.results()).toHaveLength(1);
    searchDirectory.mockClear();

    service.setQuery('   ');

    expect(service.results()).toEqual([]);
    expect(service.loading()).toBe(false);
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS * 2);
    expect(searchDirectory).not.toHaveBeenCalled();
  });

  it('trims the query it sends', () => {
    service.setQuery('  ana ');
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS);

    expect(searchDirectory).toHaveBeenCalledWith('ana');
  });

  it('shows no one and keeps working after a failed search', () => {
    handler = (): Observable<GlobalDirectoryPage> => throwError(() => new Error('down'));
    service.setQuery('ana');
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS);

    expect(service.results()).toEqual([]);
    expect(service.loading()).toBe(false);
    expect(service.failed()).toBe(true);

    handler = (): Observable<GlobalDirectoryPage> => of(page(person()));
    service.setQuery('luis');
    vi.advanceTimersByTime(DIRECTORY_SEARCH_DEBOUNCE_MS);

    expect(service.failed()).toBe(false);
    expect(service.results()).toHaveLength(1);
  });
});

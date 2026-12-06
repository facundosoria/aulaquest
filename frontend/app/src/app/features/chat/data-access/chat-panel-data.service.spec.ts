import '@angular/compiler';
import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { SKIP_ERROR_TOAST } from '../../../core/http/http-context-tokens';
import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import type { Role } from '../../../core/models/auth.model';
import { TokenStoreService } from '../../../core/services/token-store.service';
import type { AdminUser } from '../../admin/data-access/admin-users.model';
import { AdminUsersService } from '../../admin/data-access/admin-users.service';
import type { CohortParticipant } from '../../courses/data-access/cohort-groups.models';
import type { MyCohortSummary } from '../../courses/data-access/course-cohort.models';
import { CoursesService } from '../../courses/data-access/courses.service';
import { ChatPeopleDirectory } from './chat-people-directory';
import { ChatRecencyService } from './chat-recency.service';
import type {
  ChatRoom,
  ChatUnreadBreakdown,
  ChatUnreadChannel,
  Conversation,
  ConversationOffer,
  CourseChannel,
  DirectoryRequest,
  OpenConversationRequest,
} from './chat.models';
import { ChatService } from './chat.service';
import { ChatPanelDataService } from './chat-panel-data.service';
import type { PanelDirectoryPerson } from './chat-panel.models';

const ARCHIVE = {
  archiveEffect: 'NONE',
  aiInteractionsPreserved: false,
  pendingModerationKept: false,
} as const;

class CoursesServiceStub {
  calls = 0;
  readonly cohorts$ = new Subject<MyCohortSummary[]>();

  getMyCohorts(_status?: string): Observable<MyCohortSummary[]> {
    this.calls += 1;
    return this.cohorts$.asObservable();
  }
}

class HttpGenericServiceStub {
  readonly calls: string[] = [];
  readonly options: (RequestOptions | undefined)[] = [];
  handler: (endpoint: string) => Observable<unknown> = (): Observable<unknown> =>
    of({ content: [] });

  get<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.calls.push(endpoint);
    this.options.push(options);
    return this.handler(endpoint) as Observable<T>;
  }
}

class ChatServiceStub {
  reloadCalls = 0;
  unreadCalls = 0;
  sentCalls = 0;
  sentMessageRequests = (): Observable<{ content: never[]; totalElements: number }> => {
    this.sentCalls += 1;
    return of({ content: [], totalElements: 0 });
  };
  markReadCalls: string[] = [];
  markReadHandler: (channelId: string) => Observable<unknown> = (): Observable<unknown> => of({});
  openRequests: OpenConversationRequest[] = [];
  directoryRequests: DirectoryRequest[] = [];
  channelHandler: (courseId: string) => Observable<CourseChannel> = (): Observable<CourseChannel> =>
    throwError(() => new Error('no channel'));
  unreadHandler: () => Observable<ChatUnreadBreakdown> = (): Observable<ChatUnreadBreakdown> =>
    of<ChatUnreadBreakdown>({ total: 0, channels: [] });
  openHandler: (request: OpenConversationRequest) => Observable<Conversation> =
    (): Observable<Conversation> => throwError(() => new Error('open not stubbed'));
  directoryHandler: (request: DirectoryRequest) => Observable<ConversationOffer[]> = (): Observable<
    ConversationOffer[]
  > => of<ConversationOffer[]>([]);

  private readonly conversationRows = signal<readonly Conversation[]>([]);
  private readonly conversationError = signal<Error | undefined>(undefined);
  private readonly conversationLoading = signal(false);
  private readonly conversationHasValue = signal(true);
  /** Like `httpResource`, `value()` throws while the resource is in error. */
  readonly conversations = {
    value: (): readonly Conversation[] => {
      const error = this.conversationError();
      if (error) throw error;
      return this.conversationRows();
    },
    hasValue: (): boolean => this.conversationHasValue() && this.conversationError() === undefined,
    error: this.conversationError.asReadonly(),
    isLoading: this.conversationLoading.asReadonly(),
    reload: (): void => {
      this.reloadCalls += 1;
    },
  };

  private readonly roomRows = signal<readonly ChatRoom[]>([]);
  readonly rooms = {
    value: this.roomRows.asReadonly(),
    error: signal<Error | undefined>(undefined).asReadonly(),
    isLoading: signal(false).asReadonly(),
    reload: (): void => undefined,
  };

  setRooms(rows: readonly ChatRoom[]): void {
    this.roomRows.set(rows);
  }

  setConversations(rows: readonly Conversation[]): void {
    this.conversationRows.set(rows);
  }

  setConversationsError(error: Error | undefined): void {
    this.conversationError.set(error);
  }

  setConversationsLoading(loading: boolean): void {
    this.conversationLoading.set(loading);
  }

  setConversationsHasValue(hasValue: boolean): void {
    this.conversationHasValue.set(hasValue);
  }

  fetchCourseChannel(courseId: string): Observable<CourseChannel> {
    return this.channelHandler(courseId);
  }

  unreadBreakdown(): Observable<ChatUnreadBreakdown> {
    this.unreadCalls += 1;
    return this.unreadHandler();
  }

  markRead(channelId: string): Observable<unknown> {
    this.markReadCalls.push(channelId);
    return this.markReadHandler(channelId);
  }

  openConversation(request: OpenConversationRequest): Observable<Conversation> {
    this.openRequests.push(request);
    return this.openHandler(request);
  }

  directory(request: DirectoryRequest): Observable<ConversationOffer[]> {
    this.directoryRequests.push(request);
    return this.directoryHandler(request);
  }
}

class AdminUsersServiceStub {
  calls = 0;
  handler: () => Observable<AdminUser[]> = (): Observable<AdminUser[]> => of<AdminUser[]>([]);

  listUsers(): Observable<AdminUser[]> {
    this.calls += 1;
    return this.handler();
  }
}

class AuthServiceStub {
  readonly currentUser = signal<{ id: string } | null>({ id: 'me' });
}

class TokenStoreServiceStub {
  readonly userId = signal<string | null>('me');
  readonly roles = signal<readonly Role[]>(['STUDENT']);
}

describe('ChatPanelDataService', () => {
  let service: ChatPanelDataService;
  let coursesStub: CoursesServiceStub;
  let httpStub: HttpGenericServiceStub;
  let chatStub: ChatServiceStub;
  let usersStub: AdminUsersServiceStub;
  let directory: ChatPeopleDirectory;
  let authStub: AuthServiceStub;
  let tokenStub: TokenStoreServiceStub;

  beforeEach(() => {
    coursesStub = new CoursesServiceStub();
    httpStub = new HttpGenericServiceStub();
    chatStub = new ChatServiceStub();
    usersStub = new AdminUsersServiceStub();
    directory = new ChatPeopleDirectory();
    authStub = new AuthServiceStub();
    tokenStub = new TokenStoreServiceStub();

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: CoursesService, useValue: coursesStub },
        { provide: HttpGenericService, useValue: httpStub },
        { provide: ChatService, useValue: chatStub },
        { provide: AdminUsersService, useValue: usersStub },
        { provide: ChatPeopleDirectory, useValue: directory },
        { provide: AuthService, useValue: authStub },
        { provide: TokenStoreService, useValue: tokenStub },
      ],
    });
    service = TestBed.inject(ChatPanelDataService);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  /** Loads a single course `c-1` with one student and one professor already in its roster. */
  function loadOneCourse(): void {
    httpStub.handler = (endpoint: string): Observable<unknown> =>
      endpoint.includes('role=STUDENT')
        ? of({ content: [participant('ana', 'Ana', 'STUDENT')] })
        : of({ content: [participant('profe', 'Luis', 'PROFESSOR')] });
    chatStub.channelHandler = (courseId: string): Observable<CourseChannel> =>
      of(channel(`g-${courseId}`, courseId, 1));

    service.load();
    coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
    coursesStub.cohorts$.complete();
  }

  describe('courses that could not be read', () => {
    const status = (code: number): HttpErrorResponse =>
      new HttpErrorResponse({ status: code, url: '/x' });

    it('says which course failed to give its people or its room, instead of leaving them out silently', () => {
      httpStub.handler = (endpoint: string): Observable<unknown> =>
        endpoint.includes('role=STUDENT')
          ? throwError(() => status(503))
          : of({ content: [participant('profe', 'Luis', 'PROFESSOR')] });
      chatStub.channelHandler = (courseId: string): Observable<CourseChannel> =>
        courseId === 'c-2'
          ? throwError(() => status(0))
          : of(channel(`g-${courseId}`, courseId, 1));

      service.load();
      coursesStub.cohorts$.next([cohort('c-1', 'Matemática'), cohort('c-2', 'Física')]);
      coursesStub.cohorts$.complete();

      expect(service.status()).toBe('ready');
      expect([...service.failedCourses()].sort()).toEqual(['c-1', 'c-2']);
      expect(service.coursesIncomplete()).toBe(true);
    });

    it('does not count a refusal as a failure: a role may not list that roster', () => {
      httpStub.handler = (endpoint: string): Observable<unknown> =>
        endpoint.includes('role=PROFESSOR')
          ? throwError(() => status(403))
          : of({ content: [participant('ana', 'Ana', 'STUDENT')] });
      chatStub.channelHandler = (): Observable<CourseChannel> => throwError(() => status(404));

      service.load();
      coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
      coursesStub.cohorts$.complete();

      expect(service.failedCourses().size).toBe(0);
      expect(service.coursesIncomplete()).toBe(false);
    });

    it('forgets the failures when it loads again', () => {
      httpStub.handler = (): Observable<unknown> => throwError(() => status(500));
      service.load();
      coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
      coursesStub.cohorts$.complete();
      expect(service.coursesIncomplete()).toBe(true);

      service.reload();

      expect(service.failedCourses().size).toBe(0);
    });
  });

  it('walks idle -> loading -> ready and hydrates every signal', () => {
    httpStub.handler = (endpoint: string): Observable<unknown> =>
      endpoint.includes('role=STUDENT')
        ? of({ content: [participant('ana', 'Ana', 'STUDENT')] })
        : of({ content: [participant('profe', 'Luis', 'PROFESSOR')] });
    chatStub.channelHandler = (courseId: string): Observable<CourseChannel> =>
      of(channel(`g-${courseId}`, courseId, 12));
    chatStub.unreadHandler = (): Observable<ChatUnreadBreakdown> =>
      of(
        unreadBreakdown([
          { channelId: 'conv-1', count: 2 },
          { channelId: 'g-c-1', count: 5 },
        ]),
      );
    chatStub.setConversations([direct('conv-1', 'c-1', ['me', 'ana'])]);

    expect(service.status()).toBe('idle');

    service.load();
    expect(service.status()).toBe('loading');
    expect(coursesStub.calls).toBe(1);

    coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
    coursesStub.cohorts$.complete();

    expect(service.status()).toBe('ready');
    expect(httpStub.calls).toEqual([
      '/course/course-cohorts/c-1/participants?role=STUDENT&page=0&size=100',
      '/course/course-cohorts/c-1/participants?role=PROFESSOR&page=0&size=100',
    ]);
    expect(chatStub.reloadCalls).toBe(1);
    expect(directory.nameOf('ana')).toBe('Ana');
    expect(directory.roleOf('profe')).toBe('PROFESSOR');
    expect(service.conversations()).toEqual([direct('conv-1', 'c-1', ['me', 'ana'])]);
    expect(service.groupChannels().get('c-1')?.id).toBe('g-c-1');
    expect(service.unread().get('conv-1')).toBe(2);
    expect(service.courses()).toEqual([{ id: 'c-1', name: 'Matemática', unread: 7 }]);
  });

  it('names each course by its cohort so two cohorts of one subject can be told apart', () => {
    service.load();
    coursesStub.cohorts$.next([
      { ...cohort('c-1', 'Matemática'), settings: { displayName: 'Comisión 1' } },
      { ...cohort('c-2', 'Matemática'), settings: { displayName: 'Comisión 2' } },
    ]);
    coursesStub.cohorts$.complete();

    expect(service.courses().map(course => course.name)).toEqual(['Comisión 1', 'Comisión 2']);
  });

  it('marks a direct conversation read by its id and then refreshes the unread counts', () => {
    loadOneCourse();
    const unreadBefore = chatStub.unreadCalls;

    service.markTargetRead({ kind: 'direct', conversationId: 'conv-1' });

    expect(chatStub.markReadCalls).toEqual(['conv-1']);
    expect(chatStub.unreadCalls).toBe(unreadBefore + 1);
  });

  it('lists the people of every course, each tagged with its course', () => {
    loadOneCourse();

    const people = service.allPeople();

    expect(people.length).toBeGreaterThan(0);
    expect(people.every(person => person.courseId === 'c-1')).toBe(true);
    expect(people.every(person => person.courseTag === 'MAT')).toBe(true);
  });

  it('names and tags the group room of each course after its course', () => {
    loadOneCourse();

    const [row] = service.allGroupRows();

    expect(row.key).toBe('course:c-1');
    expect(row.title).toBe('Matemática');
    expect(row.courseTag).toBe('MAT');
  });

  it('marks a friend group read by its id', () => {
    loadOneCourse();

    service.markTargetRead({ kind: 'friend', conversationId: 'fg-1', title: 'Estudio' });

    expect(chatStub.markReadCalls).toEqual(['fg-1']);
  });

  it('lists the friend groups after the course room, named by the channel list', () => {
    loadOneCourse();
    chatStub.setConversations([
      direct('conv-1', 'c-1', ['me', 'ana']),
      { ...direct('fg-1', null, ['me', 'ana', 'bruno']), kind: 'FRIEND_GROUP' },
    ]);
    chatStub.setRooms([{ id: 'fg-1', name: 'Estudio' }]);

    const rows = service.rowsFor('c-1', 'group');

    expect(rows.map(row => row.key)).toEqual(['course:c-1', 'friend:fg-1']);
    expect(rows[1].title).toBe('Estudio');
    expect(rows[1].memberCount).toBe(3);
    expect(service.rowsFor('c-1', 'individual').map(row => row.key)).toEqual(['direct:conv-1']);
  });

  it('marks the group room read through the channel id of the course', () => {
    loadOneCourse();

    service.markTargetRead({ kind: 'course', courseId: 'c-1' });

    expect(chatStub.markReadCalls).toEqual(['g-c-1']);
  });

  it('does nothing for a course whose group channel is unknown', () => {
    loadOneCourse();
    const unreadBefore = chatStub.unreadCalls;

    service.markTargetRead({ kind: 'course', courseId: 'unknown' });

    expect(chatStub.markReadCalls).toEqual([]);
    expect(chatStub.unreadCalls).toBe(unreadBefore);
  });

  it('refreshes the unread counts and stays silent when marking as read fails', () => {
    loadOneCourse();
    chatStub.markReadHandler = (): Observable<unknown> => throwError(() => new Error('down'));
    const unreadBefore = chatStub.unreadCalls;

    expect(() =>
      service.markTargetRead({ kind: 'direct', conversationId: 'conv-1' }),
    ).not.toThrow();

    expect(chatStub.unreadCalls).toBe(unreadBefore + 1);
  });

  it('reads the rosters without the global toast, since a refused one only leaves names out', () => {
    loadOneCourse();

    expect(httpStub.options.length).toBeGreaterThan(0);
    expect(httpStub.options.every(options => options?.context?.get(SKIP_ERROR_TOAST))).toBe(true);
  });

  it('tolerates one roster failing and still ends ready', () => {
    httpStub.handler = (endpoint: string): Observable<unknown> =>
      endpoint.includes('role=STUDENT')
        ? throwError(() => new Error('roster down'))
        : of({ content: [participant('profe', 'Luis', 'PROFESSOR')] });
    chatStub.channelHandler = (courseId: string): Observable<CourseChannel> =>
      of(channel(`g-${courseId}`, courseId, 3));

    service.load();
    coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
    coursesStub.cohorts$.complete();

    expect(service.status()).toBe('ready');
    expect(httpStub.calls).toHaveLength(2);
    expect(directory.nameOf('profe')).toBe('Luis');
    expect(service.courses()).toEqual([{ id: 'c-1', name: 'Matemática', unread: 0 }]);
  });

  it('tolerates one course channel failing and keeps the rest', () => {
    chatStub.channelHandler = (courseId: string): Observable<CourseChannel> =>
      courseId === 'c-2'
        ? throwError(() => new Error('no channel'))
        : of(channel(`g-${courseId}`, courseId, 3));

    service.load();
    coursesStub.cohorts$.next([cohort('c-1', 'Matemática'), cohort('c-2', 'Física')]);
    coursesStub.cohorts$.complete();

    expect(service.status()).toBe('ready');
    expect(service.groupChannels().has('c-2')).toBe(false);
    expect(service.rowsFor('c-1', 'group')[0].memberCount).toBe(3);
    expect(service.rowsFor('c-2', 'group')[0].memberCount).toBeNull();
  });

  it('sets error when the cohorts call fails', () => {
    service.load();
    expect(service.status()).toBe('loading');

    coursesStub.cohorts$.error(new Error('cohorts down'));

    expect(service.status()).toBe('error');
  });

  it('does not request again while a load is already in flight', () => {
    service.load();
    service.load();

    expect(coursesStub.calls).toBe(1);
    expect(httpStub.calls).toEqual([]);
    expect(service.status()).toBe('loading');
  });

  describe('most recent message first', () => {
    it('puts the chat with the newest message on top, across courses, and the silent ones last', () => {
      loadOneCourse();
      chatStub.setConversations([
        { ...direct('conv-a', 'c-1', ['me', 'ana']), lastMessageAt: '2026-11-06T10:00:00Z' },
        { ...direct('conv-silent', null, ['me', 'bruno']), lastMessageAt: null },
        { ...direct('conv-b', 'c-1', ['me', 'profe']), lastMessageAt: '2026-11-06T12:00:00Z' },
      ]);

      expect(service.allIndividualRows().map(row => row.key)).toEqual([
        'direct:conv-b',
        'direct:conv-a',
        'direct:conv-silent',
      ]);
    });

    it('moves a chat to the top as soon as a message arrives live', () => {
      loadOneCourse();
      chatStub.setConversations([
        { ...direct('conv-a', 'c-1', ['me', 'ana']), lastMessageAt: '2026-11-06T10:00:00Z' },
        { ...direct('conv-b', 'c-1', ['me', 'profe']), lastMessageAt: '2026-11-06T12:00:00Z' },
      ]);

      TestBed.inject(ChatRecencyService).touch('conv-a', '2026-11-06T13:00:00Z');

      expect(service.allIndividualRows().map(row => row.key)).toEqual([
        'direct:conv-a',
        'direct:conv-b',
      ]);
      expect(service.rowsFor('c-1', 'individual').map(row => row.key)).toEqual([
        'direct:conv-a',
        'direct:conv-b',
      ]);
    });

    it('orders the course room and the friend groups by their newest message too', () => {
      loadOneCourse();
      chatStub.setConversations([
        {
          ...direct('fg-1', null, ['me', 'ana', 'bruno']),
          kind: 'FRIEND_GROUP',
          lastMessageAt: '2026-11-06T09:00:00Z',
        },
      ]);
      chatStub.setRooms([{ id: 'fg-1', name: 'Estudio' }]);

      expect(service.allGroupRows().map(row => row.key)).toEqual(['friend:fg-1', 'course:c-1']);

      TestBed.inject(ChatRecencyService).touch('g-c-1', '2026-11-06T11:00:00Z');

      expect(service.allGroupRows().map(row => row.key)).toEqual(['course:c-1', 'friend:fg-1']);
    });
  });

  it('builds the individual rows of a course from the loaded data', () => {
    chatStub.setConversations([direct('conv-1', 'c-1', ['me', 'ana'])]);

    service.load();
    coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
    coursesStub.cohorts$.complete();

    const rows = service.rowsFor('c-1', 'individual');

    expect(rows).toHaveLength(1);
    expect(rows[0].target).toEqual({ kind: 'direct', conversationId: 'conv-1' });
    expect(rows[0].title).toBeNull();
  });

  it('leaves the counterpart unknown when no source knows the signed-in user', () => {
    authStub.currentUser.set(null);
    tokenStub.userId.set(null);
    httpStub.handler = (endpoint: string): Observable<unknown> =>
      endpoint.includes('role=STUDENT')
        ? of({ content: [participant('ana', 'Ana', 'STUDENT')] })
        : of({ content: [participant('me', 'Yo', 'PROFESSOR')] });
    chatStub.channelHandler = (courseId: string): Observable<CourseChannel> =>
      of(channel(`g-${courseId}`, courseId, 1));
    chatStub.setConversations([direct('conv-1', 'c-1', ['me', 'ana'])]);

    service.load();
    coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
    coursesStub.cohorts$.complete();

    expect(directory.nameOf('me')).toBe('Yo');

    const rows = service.rowsFor('c-1', 'individual');

    expect(rows).toHaveLength(1);
    expect(rows[0].title).toBeNull();
    expect(rows[0].isProfessor).toBe(false);
  });

  it('refreshUnread updates only the unread map', () => {
    chatStub.unreadHandler = (): Observable<ChatUnreadBreakdown> =>
      of(unreadBreakdown([{ channelId: 'conv-1', count: 2 }]));
    chatStub.setConversations([direct('conv-1', 'c-1', ['me', 'ana'])]);

    service.load();
    coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
    coursesStub.cohorts$.complete();

    const conversationsBefore = service.conversations();
    const channelsBefore = service.groupChannels();
    const reloadsBefore = chatStub.reloadCalls;

    chatStub.unreadHandler = (): Observable<ChatUnreadBreakdown> =>
      of(unreadBreakdown([{ channelId: 'conv-1', count: 9 }]));
    service.refreshUnread();

    expect(service.unread().get('conv-1')).toBe(9);
    expect(service.conversations()).toBe(conversationsBefore);
    expect(service.groupChannels()).toBe(channelsBefore);
    expect(chatStub.reloadCalls).toBe(reloadsBefore);
  });

  it('reads the requests the caller sent with every refresh of the counts', () => {
    const before = chatStub.sentCalls;

    service.refreshUnread();

    expect(chatStub.sentCalls).toBe(before + 1);
  });

  it('stays loading until the last parallel request finishes, then turns ready', () => {
    httpStub.handler = (): Observable<unknown> => of({ content: [] });
    chatStub.channelHandler = (courseId: string): Observable<CourseChannel> =>
      of(channel(`g-${courseId}`, courseId, 1));
    const unread$ = new Subject<ChatUnreadBreakdown>();
    chatStub.unreadHandler = (): Observable<ChatUnreadBreakdown> => unread$.asObservable();

    service.load();
    expect(service.status()).toBe('loading');

    coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
    coursesStub.cohorts$.complete();

    expect(service.status()).toBe('loading');

    unread$.next(unreadBreakdown([{ channelId: 'conv-1', count: 1 }]));
    unread$.complete();

    expect(service.status()).toBe('ready');
  });

  it('ends ready even when the rosters, the channels and the unread call all fail', () => {
    httpStub.handler = (): Observable<unknown> => throwError(() => new Error('roster down'));
    chatStub.channelHandler = (): Observable<CourseChannel> =>
      throwError(() => new Error('no channel'));
    chatStub.unreadHandler = (): Observable<ChatUnreadBreakdown> =>
      throwError(() => new Error('unread down'));

    service.load();
    coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
    coursesStub.cohorts$.complete();

    expect(service.status()).toBe('ready');
    expect(service.groupChannels().size).toBe(0);
    expect(service.unread().size).toBe(0);
  });

  it('stays loading until the course channel of the last cohort finishes', () => {
    httpStub.handler = (): Observable<unknown> => of({ content: [] });
    chatStub.unreadHandler = (): Observable<ChatUnreadBreakdown> =>
      of(unreadBreakdown([{ channelId: 'conv-1', count: 1 }]));
    const channel$ = new Subject<CourseChannel>();
    chatStub.channelHandler = (): Observable<CourseChannel> => channel$.asObservable();

    service.load();
    coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
    coursesStub.cohorts$.complete();

    expect(service.status()).toBe('loading');

    channel$.next(channel('g-c-1', 'c-1', 1));
    channel$.complete();

    expect(service.status()).toBe('ready');
  });

  it('has the roster names ready at the moment it becomes ready', () => {
    const studentRoster$ = new Subject<{ content: CohortParticipant[] }>();
    httpStub.handler = (endpoint: string): Observable<unknown> =>
      endpoint.includes('role=STUDENT') ? studentRoster$.asObservable() : of({ content: [] });
    chatStub.channelHandler = (courseId: string): Observable<CourseChannel> =>
      of(channel(`g-${courseId}`, courseId, 1));

    service.load();
    coursesStub.cohorts$.next([cohort('c-1', 'Matemática')]);
    coursesStub.cohorts$.complete();

    expect(service.status()).toBe('loading');

    studentRoster$.next({ content: [participant('ana', 'Ana', 'STUDENT')] });
    studentRoster$.complete();

    expect(service.status()).toBe('ready');
    expect(directory.nameOf('ana')).toBe('Ana');
  });

  it('reports a failed conversations resource through conversationsFailed', () => {
    expect(service.conversationsFailed()).toBe(false);

    chatStub.setConversationsError(new Error('conversations down'));

    expect(service.conversationsFailed()).toBe(true);
  });

  it('does not read the value of a failed conversations resource', () => {
    chatStub.setConversationsHasValue(false);
    chatStub.setConversationsError(new Error('conversations down'));

    expect(service.conversations()).toEqual([]);
    expect(service.conversationsFailed()).toBe(true);
  });

  it('lists no conversations instead of throwing while the conversations resource failed', () => {
    chatStub.setConversations([direct('conv-1', 'c-1', ['me', 'ana'])]);
    chatStub.setConversationsError(new Error('conversations down'));

    expect(service.conversations()).toEqual([]);
    expect(service.conversationsFailed()).toBe(true);
  });

  it('asks for the cohorts of the panel quietly, since it shows its own error state', () => {
    const quiet = vi.spyOn(coursesStub, 'getMyCohorts');

    service.load();

    expect(quiet).toHaveBeenCalledWith('ACTIVE', undefined, { quiet: true });
  });

  it('keeps conversationsFailed false after a successful conversations resource', () => {
    chatStub.setConversations([direct('conv-1', 'c-1', ['me', 'ana'])]);
    chatStub.setConversationsError(undefined);

    expect(service.conversationsFailed()).toBe(false);
  });

  it('exposes the loading state of the conversations resource', () => {
    expect(service.conversationsLoading()).toBe(false);

    chatStub.setConversationsLoading(true);

    expect(service.conversationsLoading()).toBe(true);
  });

  it('exposes the roster of each loaded course read-only', () => {
    loadOneCourse();

    expect(service.rosters().get('c-1')).toEqual([
      { userId: 'ana', name: 'Ana', legajo: null, role: 'STUDENT' },
      { userId: 'profe', name: 'Luis', legajo: null, role: 'PROFESSOR' },
    ]);
  });

  it('asks the directory of a course once and keeps the offers', () => {
    loadOneCourse();
    chatStub.directoryHandler = (): Observable<ConversationOffer[]> => of([offer('ana')]);

    service.ensureOffers('c-1');

    expect(chatStub.directoryRequests).toHaveLength(1);
    expect(chatStub.directoryRequests[0]).toEqual({
      actor: { id: 'me', role: 'STUDENT' },
      people: [
        { id: 'ana', role: 'STUDENT' },
        { id: 'profe', role: 'PROFESSOR' },
      ],
      courses: [{ id: 'c-1', phase: 'ACTIVE', studentIds: ['ana', 'me'], teacherIds: ['profe'] }],
    });
    expect(service.offers().get('c-1')).toEqual([offer('ana')]);

    service.ensureOffers('c-1');

    expect(chatStub.directoryRequests).toHaveLength(1);
  });

  it('keeps empty offers when the directory of the course fails, and still searches it', () => {
    loadOneCourse();
    chatStub.directoryHandler = (): Observable<ConversationOffer[]> =>
      throwError(() => new Error('directory down'));

    service.ensureOffers('c-1');

    expect(service.offers().get('c-1')).toEqual([]);
    expect(service.searchPeople('c-1', 'ana').map(result => result.userId)).toEqual(['ana']);
  });

  it('searches only the roster of the selected course', () => {
    httpStub.handler = (endpoint: string): Observable<unknown> =>
      endpoint.includes('c-1')
        ? of({ content: [participant('ana', 'Ana', 'STUDENT')] })
        : of({ content: [participant('zora', 'Zora', 'STUDENT')] });
    chatStub.channelHandler = (courseId: string): Observable<CourseChannel> =>
      of(channel(`g-${courseId}`, courseId, 1));

    service.load();
    coursesStub.cohorts$.next([cohort('c-1', 'Matemática'), cohort('c-2', 'Física')]);
    coursesStub.cohorts$.complete();

    expect(service.searchPeople('c-1', 'a').map(result => result.userId)).toEqual(['ana']);
    expect(service.searchPeople('c-2', 'a').map(result => result.userId)).toEqual(['zora']);
  });

  it('marks the existing direct room of the course in the search results', () => {
    loadOneCourse();
    chatStub.setConversations([direct('conv-1', 'c-1', ['me', 'ana'])]);

    const [result] = service.searchPeople('c-1', 'ana');

    expect(result.existingConversationId).toBe('conv-1');
  });

  it('loads no staff up front for an admin: the directory search is driven by the admin support service', () => {
    tokenStub.roles.set(['ADMIN']);

    service.load();
    coursesStub.cohorts$.next([]);
    coursesStub.cohorts$.complete();

    expect(httpStub.calls.some(call => call.includes('/chat/directory'))).toBe(false);
    expect(httpStub.calls).not.toContain('/users');
    expect(service.searchPeople(null, 'lui')).toEqual([]);
    expect(service.peopleFor(null)).toEqual([]);
  });

  it('still reaches ready when the cohorts call fails for an admin', () => {
    tokenStub.roles.set(['ADMIN']);

    service.load();
    coursesStub.cohorts$.error(new Error('cohorts down'));

    expect(service.status()).toBe('ready');
  });

  it('leaves the organization administrators out of the staff of a professor', () => {
    tokenStub.roles.set(['PROFESSOR']);
    httpStub.handler = (endpoint: string): Observable<unknown> =>
      endpoint.includes('/notifications/chat/directory')
        ? of({
            content: [
              {
                userId: 'ada',
                firstNames: 'Ada',
                lastNames: 'Lovelace',
                fullName: null,
                role: 'ADMIN',
              },
              {
                userId: 'luis',
                firstNames: 'Luis',
                lastNames: 'Gómez',
                fullName: null,
                role: 'PROFESSOR',
              },
              {
                userId: 'ana',
                firstNames: 'Ana',
                lastNames: 'Pérez',
                fullName: null,
                role: 'STUDENT',
              },
            ],
          })
        : of({ content: [] });

    service.load();
    coursesStub.cohorts$.next([]);
    coursesStub.cohorts$.complete();

    expect(httpStub.calls).toContain('/notifications/chat/directory?scope=all&page=0&size=50');
    // Admins have no chat, so they are not offered; only professors are kept.
    expect(directory.roleOf('ada')).toBeNull();
    expect(directory.roleOf('luis')).toBe('PROFESSOR');
    // Only staff is kept: a student of the directory is not offered to a professor here.
    expect(directory.roleOf('ana')).toBeNull();
    // A refused list only leaves the staff out: no global toast.
    const staff = httpStub.calls.findIndex(url => url.startsWith('/notifications/chat/directory'));
    expect(httpStub.options[staff]?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('never calls the admin users service during a student search', () => {
    loadOneCourse();

    service.ensureOffers('c-1');
    service.searchPeople('c-1', 'ana');

    expect(usersStub.calls).toBe(0);
  });

  it('opens the direct room of a person with the course context', () => {
    loadOneCourse();
    chatStub.openHandler = (): Observable<Conversation> =>
      of(direct('conv-9', 'c-1', ['me', 'ana']));

    const person: PanelDirectoryPerson = {
      userId: 'ana',
      name: 'Ana',
      legajo: null,
      role: 'STUDENT',
    };

    let opened: Conversation | undefined;
    service.openWith(person, 'c-1').subscribe(conversation => (opened = conversation));

    expect(opened?.id).toBe('conv-9');
    expect(chatStub.openRequests).toHaveLength(1);
    expect(chatStub.openRequests[0]).toEqual({
      actor: { id: 'me', role: 'STUDENT' },
      peer: { id: 'ana', role: 'STUDENT' },
      course: { id: 'c-1', phase: 'ACTIVE', studentIds: ['ana', 'me'], teacherIds: ['profe'] },
      reason: null,
    });
  });

  it('does not call the backend when the actor is unknown', () => {
    authStub.currentUser.set(null);
    tokenStub.userId.set(null);

    const person: PanelDirectoryPerson = {
      userId: 'ana',
      name: 'Ana',
      legajo: null,
      role: 'STUDENT',
    };

    let failed = false;
    service.openWith(person, 'c-1').subscribe({ error: () => (failed = true) });

    expect(failed).toBe(true);
    expect(chatStub.openRequests).toHaveLength(0);
  });
});

function cohort(id: string, courseBaseName: string): MyCohortSummary {
  return {
    id,
    courseBaseName,
    status: 'ACTIVE',
    startDate: '2026-01-01',
    endDate: '2026-06-01',
  };
}

function participant(
  userId: string,
  firstName: string,
  role: 'STUDENT' | 'PROFESSOR',
): CohortParticipant {
  return { userId, firstName, role };
}

function offer(peerId: string): ConversationOffer {
  return { kind: 'STUDENT_PAIR', courseId: 'c-1', peerId, access: 'OPEN' };
}

function channel(id: string, courseId: string, memberCount: number): CourseChannel {
  return {
    id,
    courseId,
    type: 'COURSE_GROUP',
    status: 'ACTIVE',
    members: Array.from({ length: memberCount }, (_, index) => ({
      userId: `member-${index}`,
      role: 'STUDENT',
    })),
  };
}

function direct(
  id: string,
  courseId: string | null,
  memberIds: readonly string[],
  muted = false,
): Conversation {
  return {
    id,
    kind: 'STUDENT_PAIR',
    courseId,
    access: 'OPEN',
    canWrite: true,
    archive: ARCHIVE,
    memberIds,
    muted,
  };
}

function unreadBreakdown(channels: readonly ChatUnreadChannel[]): ChatUnreadBreakdown {
  return { total: channels.reduce((total, entry) => total + entry.count, 0), channels };
}

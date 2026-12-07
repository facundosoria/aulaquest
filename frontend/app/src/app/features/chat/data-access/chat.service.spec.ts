import '@angular/compiler';
import {
  HttpContext,
  HttpResourceRef,
  HttpResourceRequest,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Injector } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { Observable, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  CHAT_CONVERSATIONS_PAGE_SIZE,
  CHAT_ROOMS_PAGE_SIZE,
  ChannelMuteState,
  ChatMessageDto,
  chatRoomsOf,
  conversationsOf,
  Conversation,
  ChatUnreadBreakdown,
  CourseChannel,
  DirectoryRequest,
  OpenConversationRequest,
} from './chat.models';
import {
  BROADCAST_HISTORY_PAGE_SIZE,
  BROADCAST_MESSAGES_PAGE_SIZE,
  ChatService,
} from './chat.service';

class HttpGenericServiceStub {
  readonly capturedRequestFns: (() => string | HttpResourceRequest | undefined)[] = [];
  getEndpoint = '';
  getOptions: RequestOptions | undefined;
  getResult: unknown = { total: 0, channels: [] };
  postEndpoint = '';
  postBody: unknown;
  postOptions: RequestOptions | undefined;
  postResult: ChatMessageDto = {
    roomId: 'room-1',
    authorId: 'user-1',
    body: 'hola',
    blocked: false,
  };
  putEndpoint = '';
  putBody: unknown;
  putResult: ChannelMuteState = { channelId: 'channel-7', muted: true };

  resource<T>(
    urlOrRequestFn: () => string | HttpResourceRequest | undefined,
  ): HttpResourceRef<T | undefined> {
    this.capturedRequestFns.push(urlOrRequestFn);
    return {} as HttpResourceRef<T | undefined>;
  }

  get<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.getEndpoint = endpoint;
    this.getOptions = options;
    return of(this.getResult as T);
  }

  post<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.postEndpoint = endpoint;
    this.postBody = body;
    this.postOptions = options;
    return of(this.postResult as unknown as T);
  }

  putOptions: RequestOptions | undefined;

  put<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.putEndpoint = endpoint;
    this.putBody = body;
    this.putOptions = options;
    return of(this.putResult as unknown as T);
  }

  deleteEndpoint = '';

  deleteOptions: RequestOptions | undefined;

  delete<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.deleteEndpoint = endpoint;
    this.deleteOptions = options;
    return of(undefined as T);
  }
}

describe('ChatService', () => {
  let service: ChatService;
  let httpStub: HttpGenericServiceStub;

  beforeEach(() => {
    httpStub = new HttpGenericServiceStub();
    const injector = Injector.create({
      providers: [ChatService, { provide: HttpGenericService, useValue: httpStub }],
    });
    service = injector.get(ChatService);
  });

  it('queries GET /chat/channels quietly and leaves casing to the interceptor', () => {
    const request = httpStub.capturedRequestFns[0]() as HttpResourceRequest;

    expect(request.url).toBe('/notifications/chat/channels');
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.headers).toBeUndefined();
  });

  it('asks GET /chat/channels for its largest page, since the endpoint is paged', () => {
    const request = httpStub.capturedRequestFns[0]() as HttpResourceRequest;

    expect(request.params).toEqual({ size: CHAT_ROOMS_PAGE_SIZE });
  });

  describe('chatRoomsOf', () => {
    const rooms = [
      { id: 'room-1', name: 'el equipo del módulo' },
      { id: 'room-2', name: 'Amigos' },
    ];

    it('reads the rooms of a page answer', () => {
      expect(chatRoomsOf({ content: rooms, page: 0, size: 100, totalElements: 2 })).toEqual(rooms);
    });

    it('still reads the bare list older backends answer', () => {
      expect(chatRoomsOf(rooms)).toEqual(rooms);
    });

    it('names no room for an answer with neither shape', () => {
      expect(chatRoomsOf(null)).toEqual([]);
      expect(chatRoomsOf({ total: 2 })).toEqual([]);
    });
  });

  it('lists 1:1 conversations quietly, without a user header', () => {
    const request = httpStub.capturedRequestFns[1]() as HttpResourceRequest;

    expect(request.url).toBe('/notifications/chat/conversations');
    expect(request.headers).toBeUndefined();
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('asks GET /chat/conversations for its largest page, since the endpoint is paged', () => {
    const request = httpStub.capturedRequestFns[1]() as HttpResourceRequest;

    expect(request.params).toEqual({ size: CHAT_CONVERSATIONS_PAGE_SIZE });
  });

  describe('conversationsOf', () => {
    const sampleConversations: Conversation[] = [
      {
        id: 'conv-1',
        kind: 'STUDENT_PAIR',
        courseId: 'c-1',
        access: 'OPEN',
        canWrite: true,
        archive: {
          archiveEffect: 'NONE',
          aiInteractionsPreserved: false,
          pendingModerationKept: false,
        },
        memberIds: ['u-1', 'u-2'],
        muted: false,
      },
    ];

    it('reads the conversations of a page answer', () => {
      expect(
        conversationsOf({
          content: sampleConversations,
          page: 0,
          size: 20,
          totalElements: 1,
          totalPages: 1,
        }),
      ).toEqual(sampleConversations);
    });

    it('still reads the bare list older backends answer', () => {
      expect(conversationsOf(sampleConversations)).toEqual(sampleConversations);
    });

    it('names no conversation for an answer with neither shape', () => {
      expect(conversationsOf(null)).toEqual([]);
      expect(conversationsOf(undefined)).toEqual([]);
      expect(conversationsOf({ total: 2 })).toEqual([]);
    });
  });

  it('queries history for the open channel', () => {
    const history = service.history(() => 'room-1');
    const request = httpStub.capturedRequestFns.at(-1)?.() as HttpResourceRequest;

    expect(history).toBeTruthy();
    expect(request.url).toBe('/notifications/chat/channels/room-1/messages');
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('queries access for the open conversation', () => {
    service.access(() => 'room-1');
    const request = httpStub.capturedRequestFns.at(-1)?.() as HttpResourceRequest;

    expect(request.url).toBe('/notifications/chat/conversations/room-1/access');
    expect(request.headers).toBeUndefined();
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('queries the course group channel by courseId', () => {
    service.courseChannel(() => 'course-1');
    const request = httpStub.capturedRequestFns.at(-1)?.() as HttpResourceRequest;

    expect(request.url).toBe('/notifications/chat/courses/course-1/channel');
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('leaves the course channel idle without a courseId', () => {
    service.courseChannel(() => undefined);
    const request = httpStub.capturedRequestFns.at(-1)?.();

    expect(request).toBeUndefined();
  });

  it('queries GET /chat/unread and returns the camelCase breakdown', () => {
    let result: ChatUnreadBreakdown | undefined;
    httpStub.getResult = { total: 3, channels: [{ channelId: 'channel-1', count: 3 }] };

    service.unreadBreakdown().subscribe(breakdown => {
      result = breakdown;
    });

    expect(httpStub.getEndpoint).toBe('/notifications/chat/unread');
    expect(httpStub.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(result).toEqual({ total: 3, channels: [{ channelId: 'channel-1', count: 3 }] });
  });

  it('marks a channel as read with POST /chat/channels/{channelId}/read and an empty body', () => {
    let completed = false;

    service.markRead('channel-7').subscribe({ complete: () => (completed = true) });

    expect(httpStub.postEndpoint).toBe('/notifications/chat/channels/channel-7/read');
    expect(httpStub.postBody).toEqual({});
    // The panel marks channels on its own: a failure must not toast.
    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(completed).toBe(true);
  });

  it('mutes a channel with PUT /chat/channels/{channelId}/mute and only the flag in the body', () => {
    let result: ChannelMuteState | undefined;

    service.setMuted('channel-7', true).subscribe(state => {
      result = state;
    });

    expect(httpStub.putEndpoint).toBe('/notifications/chat/channels/channel-7/mute');
    expect(httpStub.putBody).toEqual({ muted: true });
    // The room reports a failed change itself: no global toast on top.
    expect(httpStub.putOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(result).toEqual({ channelId: 'channel-7', muted: true });
  });

  it('asks for the alerts back through the same endpoint with a false flag', () => {
    httpStub.putResult = { channelId: 'channel-7', muted: false };

    service.setMuted('channel-7', false).subscribe();

    expect(httpStub.putEndpoint).toBe('/notifications/chat/channels/channel-7/mute');
    expect(httpStub.putBody).toEqual({ muted: false });
  });

  it('reads one folder of message requests quietly, in one page', () => {
    service.messageRequests('SPAM').subscribe();

    expect(httpStub.getEndpoint).toBe('/notifications/chat/requests?folder=spam&size=50');
    expect(httpStub.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('accepts and declines a message request quietly with POST and an empty body', () => {
    service.acceptMessageRequest('req-1').subscribe();
    expect(httpStub.postEndpoint).toBe('/notifications/chat/requests/req-1/accept');
    expect(httpStub.postBody).toEqual({});
    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);

    service.declineMessageRequest('req-1').subscribe();
    expect(httpStub.postEndpoint).toBe('/notifications/chat/requests/req-1/decline');
    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('asks someone new for a conversation quietly', () => {
    service
      .createMessageRequest({ peerId: 'ana', courseId: 'course-1', preview: null })
      .subscribe();

    expect(httpStub.postEndpoint).toBe('/notifications/chat/requests');
    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('creates a friend group quietly with its name and the people to invite', () => {
    service.createFriendGroup({ title: 'Estudio', memberIds: ['ana', 'bruno'] }).subscribe();

    expect(httpStub.postEndpoint).toBe('/notifications/chat/groups');
    expect(httpStub.postBody).toEqual({ title: 'Estudio', memberIds: ['ana', 'bruno'] });
    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('invites more people to a friend group and leaves it', () => {
    service.inviteToFriendGroup('group-1', ['carla']).subscribe();
    expect(httpStub.postEndpoint).toBe('/notifications/chat/groups/group-1/members');
    expect(httpStub.postBody).toEqual({ memberIds: ['carla'] });

    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);

    service.leaveFriendGroup('group-1').subscribe();
    expect(httpStub.deleteEndpoint).toBe('/notifications/chat/groups/group-1/members/me');
    expect(httpStub.deleteOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reads the pending group invitations quietly with GET /chat/groups/invitations', () => {
    service.groupInvitations().subscribe();

    expect(httpStub.getEndpoint).toBe('/notifications/chat/groups/invitations');
    expect(httpStub.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('accepts and declines a group invitation quietly with POST and an empty body', () => {
    service.acceptGroupInvitation('inv-1').subscribe();
    expect(httpStub.postEndpoint).toBe('/notifications/chat/groups/invitations/inv-1/accept');
    expect(httpStub.postBody).toEqual({});
    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);

    service.declineGroupInvitation('inv-1').subscribe();
    expect(httpStub.postEndpoint).toBe('/notifications/chat/groups/invitations/inv-1/decline');
    expect(httpStub.postBody).toEqual({});
    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('clears a room for the caller with POST /chat/rooms/{roomId}/clear and an empty body', () => {
    service.clearRoom('room-7').subscribe();

    expect(httpStub.postEndpoint).toBe('/notifications/chat/rooms/room-7/clear');
    expect(httpStub.postBody).toEqual({});
    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('queries GET /chat/courses/{courseId}/channel for the group room', () => {
    let result: CourseChannel | undefined;
    httpStub.getResult = {
      id: 'g-1',
      courseId: 'course-1',
      type: 'COURSE_GROUP',
      status: 'ACTIVE',
      members: [{ userId: 'user-1', role: 'STUDENT' }],
    };

    service.fetchCourseChannel('course-1').subscribe(channel => {
      result = channel;
    });

    expect(httpStub.getEndpoint).toBe('/notifications/chat/courses/course-1/channel');
    expect(result).toEqual(httpStub.getResult);
  });

  it('reads a group channel when the id arrives as channelId or nested', () => {
    let result: CourseChannel | undefined;
    httpStub.getResult = {
      channel: { channelId: 'g-2', courseId: 'course-1', status: 'ACTIVE', memberIds: ['user-1'] },
    };

    service.fetchCourseChannel('course-1').subscribe(channel => {
      result = channel;
    });

    expect(result).toEqual({
      id: 'g-2',
      courseId: 'course-1',
      type: 'COURSE_GROUP',
      status: 'ACTIVE',
      members: [{ userId: 'user-1', role: '' }],
    });
  });

  it('posts the directory and opens one offered conversation in camelCase', () => {
    const directoryRequest: DirectoryRequest = {
      actor: { id: 'student-1', role: 'STUDENT' },
      people: [{ id: 'teacher-1', role: 'PROFESSOR' }],
      courses: [
        {
          id: 'course-1',
          phase: 'ACTIVE',
          studentIds: ['student-1'],
          teacherIds: ['teacher-1'],
        },
      ],
    };
    const openRequest: OpenConversationRequest = {
      actor: { id: 'student-1', role: 'STUDENT' },
      peer: { id: 'teacher-1', role: 'PROFESSOR' },
      course: directoryRequest.courses[0],
    };

    service.directory(directoryRequest).subscribe();
    expect(httpStub.postEndpoint).toBe('/notifications/chat/directory');
    expect(httpStub.postBody).toEqual(directoryRequest);
    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);

    service.openConversation(openRequest).subscribe();
    expect(httpStub.postEndpoint).toBe('/notifications/chat/conversations');
    expect(httpStub.postBody).toEqual(openRequest);
    expect(httpStub.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reads one page of the read state with page and size', () => {
    service.readState('channel-7', 1).subscribe();

    expect(httpStub.getEndpoint).toBe('/notifications/chat/channels/channel-7/read-state');
    expect(httpStub.getOptions?.params).toEqual({ page: 1, size: 50 });
    expect(httpStub.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sends the Idempotency-Key header of campaign mutations when given', () => {
    service
      .createBroadcast({ name: 'Aviso', body: 'Hola', recipients: [] }, 'create-key')
      .subscribe();
    expect(httpStub.postEndpoint).toBe('/notifications/chat/broadcasts');
    expect(httpStub.postOptions?.headers).toEqual({ 'Idempotency-Key': 'create-key' });

    service.appendBroadcastMessage('b-1', 'Otro', 'append-key').subscribe();
    expect(httpStub.postEndpoint).toBe('/notifications/chat/broadcasts/b-1/messages');
    expect(httpStub.postOptions?.headers).toEqual({ 'Idempotency-Key': 'append-key' });
  });

  describe('diffusion campaigns', () => {
    const quiet = (options: { context?: HttpContext } | undefined): boolean | undefined =>
      options?.context?.get(SKIP_ERROR_TOAST);

    it('sends a create without a key as a bare quiet request, with the body as given', () => {
      const request = {
        name: 'Aviso',
        body: 'Hola',
        recipients: [{ userId: 'u-1', courseId: 'c-1' }],
      };

      service.createBroadcast(request).subscribe();

      expect(httpStub.postEndpoint).toBe('/notifications/chat/broadcasts');
      expect(httpStub.postBody).toEqual(request);
      expect(httpStub.postOptions?.headers).toBeUndefined();
      expect(quiet(httpStub.postOptions)).toBe(true);
    });

    it('sends an append with only the text, quietly, and no key when none is given', () => {
      service.appendBroadcastMessage('b-1', 'Otro').subscribe();

      expect(httpStub.postEndpoint).toBe('/notifications/chat/broadcasts/b-1/messages');
      expect(httpStub.postBody).toEqual({ body: 'Otro' });
      expect(httpStub.postOptions?.headers).toBeUndefined();
      expect(quiet(httpStub.postOptions)).toBe(true);
    });

    it('keeps the key of a mutation quiet too, so the screen words the failure itself', () => {
      service.createBroadcast({ name: 'A', body: 'B', recipients: [] }, 'k').subscribe();
      expect(quiet(httpStub.postOptions)).toBe(true);

      service.appendBroadcastMessage('b-1', 'B', 'k').subscribe();
      expect(quiet(httpStub.postOptions)).toBe(true);
    });

    it('reads the first page of twenty campaigns by default', () => {
      service.broadcasts().subscribe();

      expect(httpStub.getEndpoint).toBe('/notifications/chat/broadcasts');
      expect(httpStub.getOptions?.params).toEqual({ page: 0, size: BROADCAST_HISTORY_PAGE_SIZE });
      expect(BROADCAST_HISTORY_PAGE_SIZE).toBe(20);
      expect(quiet(httpStub.getOptions)).toBe(true);
    });

    it('passes the page and the size of the history through', () => {
      service.broadcasts(3, 7).subscribe();

      expect(httpStub.getOptions?.params).toEqual({ page: 3, size: 7 });
    });

    it('reads one campaign by its id, quietly', () => {
      service.broadcastDetail('b-9').subscribe();

      expect(httpStub.getEndpoint).toBe('/notifications/chat/broadcasts/b-9');
      expect(quiet(httpStub.getOptions)).toBe(true);
    });

    it('reads the first page of five messages of a campaign by default', () => {
      service.broadcastMessages('b-9').subscribe();

      expect(httpStub.getEndpoint).toBe('/notifications/chat/broadcasts/b-9/messages');
      expect(httpStub.getOptions?.params).toEqual({ page: 0, size: BROADCAST_MESSAGES_PAGE_SIZE });
      expect(BROADCAST_MESSAGES_PAGE_SIZE).toBe(5);
      expect(quiet(httpStub.getOptions)).toBe(true);
    });

    it('passes the page and the size of the messages through', () => {
      service.broadcastMessages('b-9', 2, 10).subscribe();

      expect(httpStub.getOptions?.params).toEqual({ page: 2, size: 10 });
    });

    it('deletes a campaign by its id, quietly', () => {
      service.deleteBroadcast('b-9').subscribe();

      expect(httpStub.deleteEndpoint).toBe('/notifications/chat/broadcasts/b-9');
      expect(quiet(httpStub.deleteOptions)).toBe(true);
    });
  });

  it('sends POST /chat/messages as camelCase and returns the backend payload', () => {
    let result: ChatMessageDto | undefined;

    service
      .sendMessage({ roomId: 'room-1', authorId: 'user-1', body: 'hola' })
      .subscribe(response => {
        result = response;
      });

    expect(httpStub.postEndpoint).toBe('/notifications/chat/messages');
    expect(httpStub.postBody).toEqual({
      roomId: 'room-1',
      authorId: 'user-1',
      body: 'hola',
      blocked: false,
    });
    expect(httpStub.postOptions).toBeUndefined();
    expect(result).toEqual(httpStub.postResult);
  });
});

describe('ChatService wire contract', () => {
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    TestBed.resetTestingModule();
  });

  it('sends room fields as snake_case and reads the answer as camelCase', () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    const service = TestBed.inject(ChatService);
    const http = TestBed.inject(HttpTestingController);
    let result: ChatMessageDto | undefined;

    service
      .sendMessage({ roomId: 'room-1', authorId: 'user-1', body: 'hola' })
      .subscribe(response => {
        result = response;
      });

    const request = http.expectOne('/api/notifications/chat/messages');
    expect(request.request.body).toEqual({
      room_id: 'room-1',
      author_id: 'user-1',
      body: 'hola',
      blocked: false,
    });
    request.flush({
      room_id: 'room-1',
      author_id: 'user-1',
      body: 'hola',
      blocked: true,
    });

    expect(result).toEqual({
      roomId: 'room-1',
      authorId: 'user-1',
      body: 'hola',
      blocked: true,
    });
  });

  it('sends the mute flag alone and reads channel_id back as camelCase', () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    const service = TestBed.inject(ChatService);
    const http = TestBed.inject(HttpTestingController);
    let result: ChannelMuteState | undefined;

    service.setMuted('channel-7', true).subscribe(state => {
      result = state;
    });

    const request = http.expectOne('/api/notifications/chat/channels/channel-7/mute');
    expect(request.request.method).toBe('PUT');
    // The gateway header carries the identity, so the body holds nothing but the flag.
    expect(request.request.body).toEqual({ muted: true });
    request.flush({ channel_id: 'channel-7', muted: true });

    expect(result).toEqual({ channelId: 'channel-7', muted: true });
  });
});

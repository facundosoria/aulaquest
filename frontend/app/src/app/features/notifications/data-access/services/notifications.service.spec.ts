import { HttpErrorResponse, HttpParams } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { Observable, of, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import {
  HttpGenericService,
  type RequestOptions,
} from '../../../../core/http/http-generic.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { SKIP_CASE_CONVERSION } from '../../../../core/interceptors/case-converter.interceptor';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { NotificationSoundEngineService } from '../../../../core/services/notification-sound-engine.service';
import { ToastService } from '../../../../core/services/toast.service';
import type {
  NotificationCategoriesResponse,
  UnreadCountResponse,
  UserNotification,
  UserNotificationsPage,
} from '../models/notification.model';
import { EMPTY_NOTIFICATION_FILTERS } from '../notification-filters';
import {
  NOTIFICATION_EVENT_SOURCE_FACTORY,
  NotificationsService,
  type NotificationEventSourceFactory,
} from './notifications.service';

interface RecordedCall {
  method: 'GET' | 'PATCH' | 'POST';
  endpoint: string;
  body?: unknown;
  options?: RequestOptions;
}

class FakeEventSource {
  static last: FakeEventSource | null = null;
  closed = false;
  onmessage: ((event: MessageEvent<string>) => void) | null = null;
  onopen: (() => void) | null = null;
  private readonly listeners = new Map<string, EventListener[]>();

  constructor(
    readonly url: string,
    readonly withCredentials: boolean,
  ) {
    FakeEventSource.last = this;
  }

  addEventListener(type: string, listener: EventListener): void {
    const current = this.listeners.get(type) ?? [];
    current.push(listener);
    this.listeners.set(type, current);
  }

  close(): void {
    this.closed = true;
  }

  emit(type: string, data: string): void {
    const event = new MessageEvent(type, { data });
    if (type === 'message') {
      this.onmessage?.(event);
      return;
    }
    for (const listener of this.listeners.get(type) ?? []) {
      listener(event);
    }
  }
}

class HttpStub {
  readonly calls: RecordedCall[] = [];
  failPatch = false;
  failUnread = false;
  failCategories = false;
  /** What a failing request throws: by default what the interceptor lets through with no answer. */
  failure: unknown = new HttpErrorResponse({ status: 0, statusText: 'Unknown Error' });
  failPost = false;
  pages = new Map<number, UserNotificationsPage>();
  unread: UnreadCountResponse = { count: 2 };
  categories: NotificationCategoriesResponse = { categories: [] };

  get<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.calls.push({ method: 'GET', endpoint, options });
    if (endpoint.endsWith('/unread-count')) {
      if (this.failUnread) return throwError(() => this.failure);
      return of(this.unread as T);
    }
    if (endpoint.endsWith('/categories')) {
      if (this.failCategories) return throwError(() => this.failure);
      return of(this.categories as T);
    }
    const page = pageOf(options);
    const body = this.pages.get(page);
    if (!body) {
      return throwError(() => new Error('missing page'));
    }
    return of(body as T);
  }

  patch<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.calls.push({ method: 'PATCH', endpoint, body, options });
    if (this.failPatch) {
      return throwError(() => this.failure);
    }
    return of(undefined as T);
  }

  post<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.calls.push({ method: 'POST', endpoint, body, options });
    if (this.failPost) {
      return throwError(() => this.failure);
    }
    return of(undefined as T);
  }
}

function pageOf(options?: RequestOptions): number {
  const params = options?.params;
  if (!params || params instanceof HttpParams) {
    return 0;
  }
  return Number(params['page']);
}

function notification(id: string, isRead = false): UserNotification {
  return {
    id,
    userId: 'user-1',
    title: `Titulo ${id}`,
    body: `Cuerpo ${id}`,
    isRead,
    createdAt: '2026-09-29T12:00:00.000Z',
    targetUrl: '/courses',
  };
}

function page(
  pageNumber: number,
  items: UserNotification[],
  hasNext: boolean,
): UserNotificationsPage {
  return {
    items,
    page: pageNumber,
    size: 10,
    total: items.length,
    totalPages: hasNext ? pageNumber + 2 : pageNumber + 1,
    hasNext,
  };
}

describe('NotificationsService', () => {
  let service: NotificationsService;
  let http: HttpStub;
  let router: { url: string };
  let toast: { info: ReturnType<typeof vi.fn>; warning: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    http = new HttpStub();
    router = { url: '/dashboard' };
    toast = { info: vi.fn(), warning: vi.fn() };
    FakeEventSource.last = null;
    const factory: NotificationEventSourceFactory = (url, withCredentials) =>
      new FakeEventSource(url, withCredentials) as unknown as EventSource;

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        NotificationsService,
        { provide: HttpGenericService, useValue: http },
        { provide: Router, useValue: router },
        { provide: ToastService, useValue: toast },
        { provide: NOTIFICATION_EVENT_SOURCE_FACTORY, useValue: factory },
      ],
    });
    service = TestBed.inject(NotificationsService);
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('stores the unread count without opting out of case conversion', () => {
    service.fetchUnreadCount();

    expect(service.unreadCount()).toBe(2);
    const call = http.calls[0];
    expect(call?.endpoint).toBe('/api/notifications/unread-count');
    expect(call?.options?.context?.get(SKIP_CASE_CONVERSION)).toBe(false);
    expect(call?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('renders 99+ once the unread count passes 99', () => {
    http.unread = { count: 120 };
    service.fetchUnreadCount();

    expect(service.badgeLabel()).toBe('99+');
  });

  it('replaces the list on page 0 and appends later pages', () => {
    http.pages.set(0, page(0, [notification('a')], true));
    http.pages.set(1, page(1, [notification('b')], false));

    service.fetchNotifications(0, 10);
    expect(service.notifications().map(item => item.id)).toEqual(['a']);
    expect(service.hasMore()).toBe(true);
    expect(service.currentPage()).toBe(0);
    expect(service.isLoading()).toBe(false);

    service.fetchNotifications(1, 10);
    expect(service.notifications().map(item => item.id)).toEqual(['a', 'b']);
    expect(service.hasMore()).toBe(false);

    const listCall = http.calls.find(call => call.endpoint === '/api/notifications');
    expect(listCall?.options?.context?.get(SKIP_CASE_CONVERSION)).toBe(false);
    // The bell and the history page show the feed's own load error: no global toast on top.
    expect(listCall?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('filters blocked chat notifications from history pages', () => {
    http.pages.set(
      0,
      page(
        0,
        [
          { ...notification('blocked'), targetUrl: '/chat/room-1', moderationStatus: 'BLOCKED' },
          { ...notification('allowed'), targetUrl: '/chat/room-1' },
        ],
        false,
      ),
    );

    service.fetchNotifications(0, 10);

    expect(service.notifications().map(item => item.id)).toEqual(['allowed']);
  });

  it('does not filter chat notifications whose type contains BLOCKED as a substring', () => {
    http.pages.set(
      0,
      page(
        0,
        [
          {
            ...notification('unblocked'),
            targetUrl: '/chat/room-1',
            notificationType: 'CHAT_MESSAGE_UNBLOCKED',
          },
        ],
        false,
      ),
    );

    service.fetchNotifications(0, 10);

    expect(service.notifications().map(item => item.id)).toEqual(['unblocked']);
  });

  it('filters chat notifications with a prefixed blocked notification type', () => {
    http.pages.set(
      0,
      page(
        0,
        [
          {
            ...notification('blocked-type'),
            targetUrl: '/chat/room-1',
            notificationType: 'CHAT_MESSAGE_BLOCKED',
          },
        ],
        false,
      ),
    );

    service.fetchNotifications(0, 10);

    expect(service.notifications().map(item => item.id)).toEqual([]);
  });

  it('marks one notification read before the server answers and reverts on failure', () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    http.unread = { count: 1 };
    service.fetchUnreadCount();
    http.failPatch = true;

    service.markAsRead('a');

    expect(service.notifications()[0]?.isRead).toBe(false);
    expect(service.unreadCount()).toBe(1);
    const patch = http.calls.find(call => call.method === 'PATCH');
    expect(patch?.endpoint).toBe('/api/notifications/a/read');
    // The service tells its own failures, so the interceptor's toast is off.
    expect(patch?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('tells the person when marking one read never reached the server', () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    http.failPatch = true;

    service.markAsRead('a');

    expect(toast.warning).toHaveBeenCalledWith(expect.stringContaining('marcar la notificación'));
  });

  it('tells an answered failure with the text it already carries, not the generic one', () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    http.failPatch = true;
    const problem: ProblemDetails = {
      type: 'about:blank',
      title: 'Server error',
      status: 500,
      detail: 'x',
      instance: '/',
      requestId: 'r',
    };
    http.failure = new ApiError(problem, null, 'Esperá un momento y probá de nuevo.');

    service.markAsRead('a');

    expect(toast.warning).toHaveBeenCalledOnce();
    expect(toast.warning).toHaveBeenCalledWith('Esperá un momento y probá de nuevo.');
  });

  it('tells a failed unread-count read once, until a read works again', () => {
    http.failUnread = true;

    service.fetchUnreadCount();
    service.fetchUnreadCount();

    expect(toast.warning).toHaveBeenCalledTimes(1);
    expect(toast.warning).toHaveBeenCalledWith(
      expect.stringContaining('contador de notificaciones'),
    );

    http.failUnread = false;
    service.fetchUnreadCount();
    http.failUnread = true;
    service.fetchUnreadCount();

    expect(toast.warning).toHaveBeenCalledTimes(2);
  });

  it('tells a failed categories read once, with its own text', () => {
    http.failCategories = true;

    service.fetchCategories();
    service.fetchCategories();

    expect(toast.warning).toHaveBeenCalledTimes(1);
    expect(toast.warning).toHaveBeenCalledWith(
      expect.stringContaining('categorías de notificaciones'),
    );
    const call = http.calls.find(recorded => recorded.endpoint === '/api/notifications/categories');
    expect(call?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('tells a server failure of the unread count once, with the text it carries', () => {
    http.failUnread = true;
    http.failure = new ApiError(
      {
        type: 'about:blank',
        title: 'Internal Server Error',
        status: 500,
        detail: 'x',
        instance: '/',
        requestId: 'r',
      },
      null,
      'El servidor tuvo un problema.',
    );

    service.fetchUnreadCount();
    service.fetchUnreadCount();

    expect(toast.warning).toHaveBeenCalledOnce();
    expect(toast.warning).toHaveBeenCalledWith('El servidor tuvo un problema.');
  });

  it('tells a repeated failure of marking read once, until one works again', () => {
    http.pages.set(0, page(0, [notification('a'), notification('b')], false));
    service.fetchNotifications(0, 10);
    http.failPatch = true;

    service.markAsRead('a');
    service.markAsRead('b');

    expect(toast.warning).toHaveBeenCalledTimes(1);

    http.failPatch = false;
    service.markAsRead('a');
    http.failPatch = true;
    service.markAsRead('b');

    expect(toast.warning).toHaveBeenCalledTimes(2);
  });

  it('tells a failed mark-all even when a failed mark-one was already told', () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    http.failPatch = true;
    http.failPost = true;

    service.markAsRead('a');
    service.markAllAsRead();

    expect(toast.warning).toHaveBeenCalledTimes(2);
  });

  it('stays quiet when the failure is a lost session, which already goes to login', () => {
    http.failUnread = true;
    http.failure = new ApiError(
      {
        type: 'about:blank',
        title: 'Unauthorized',
        status: 401,
        detail: 'x',
        instance: '/',
        requestId: 'r',
      },
      null,
      'Tu sesión terminó.',
    );

    service.fetchUnreadCount();

    expect(toast.warning).not.toHaveBeenCalled();
  });

  it('stays quiet when the failure is a gate, which already takes the person to its page', () => {
    http.failUnread = true;
    http.failure = new ApiError(
      {
        type: 'https://errors.example/terms-pending',
        title: 'Forbidden',
        status: 403,
        detail: 'x',
        instance: '/',
        requestId: 'r',
      },
      'terms-pending',
      'Tenés que aceptar los términos.',
    );

    service.fetchUnreadCount();

    expect(toast.warning).not.toHaveBeenCalled();
  });

  it('does not let a silent failure use up the notice of an explicit one', () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    http.failPatch = true;

    service.markAsRead('a', { silent: true });
    service.markAsRead('a');

    expect(toast.warning).toHaveBeenCalledTimes(1);
  });

  it('tells it when marking every notification read never reached the server', () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    http.failPost = true;

    service.markAllAsRead();

    expect(service.notifications()[0]?.isRead).toBe(false);
    expect(toast.warning).toHaveBeenCalledWith(
      expect.stringContaining('marcar las notificaciones como leídas'),
    );
  });

  it('does not tell a failed read the app made by itself (silent)', () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    http.failPatch = true;

    service.markAsRead('a', { silent: true });

    expect(service.notifications()[0]?.isRead).toBe(false);
    expect(toast.warning).not.toHaveBeenCalled();
  });

  it('drops the read notice from the bell when the server accepts it', () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    http.unread = { count: 4 };
    service.fetchUnreadCount();

    service.markAsRead('a');

    expect(service.notifications()).toEqual([]);
    expect(service.unreadCount()).toBe(3);
  });

  it('fills the bell again after a read when the server has more unread notices', () => {
    http.pages.set(0, page(0, [notification('a')], true));
    service.fetchNotifications(0, 10);
    const listCalls = (): number =>
      http.calls.filter(call => call.endpoint === '/api/notifications').length;
    const before = listCalls();
    http.pages.set(0, page(0, [notification('b')], false));

    service.markAsRead('a');

    expect(listCalls()).toBe(before + 1);
    expect(service.notifications().map(item => item.id)).toEqual(['b']);
  });

  it('marks every notification read and reverts the whole list on failure', () => {
    http.pages.set(0, page(0, [notification('a'), notification('b')], false));
    service.fetchNotifications(0, 10);
    http.unread = { count: 2 };
    service.fetchUnreadCount();
    http.failPost = true;

    service.markAllAsRead();

    expect(service.notifications().every(item => item.isRead)).toBe(false);
    expect(service.unreadCount()).toBe(2);
    const post = http.calls.find(call => call.method === 'POST');
    expect(post?.endpoint).toBe('/api/notifications/read-all');
    expect(post?.options?.context?.get(SKIP_CASE_CONVERSION)).toBe(false);
    expect(post?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('lets the bell load more again after a failed read-all', () => {
    http.pages.set(0, page(0, [notification('a'), notification('b')], true));
    service.fetchNotifications(0, 10);
    http.failPost = true;

    service.markAllAsRead();

    expect(service.notifications().map(item => item.id)).toEqual(['a', 'b']);
    expect(service.hasMore()).toBe(true);
  });

  it('lets the bell load more again after a failed read, without filling it', () => {
    http.pages.set(0, page(0, [notification('a'), notification('b')], true));
    service.fetchNotifications(0, 10);
    const listCalls = (): number =>
      http.calls.filter(call => call.endpoint === '/api/notifications').length;
    const before = listCalls();
    http.failPatch = true;

    service.markAsRead('a');

    expect(service.notifications().map(item => item.id)).toEqual(['a', 'b']);
    expect(service.hasMore()).toBe(true);
    expect(listCalls()).toBe(before);
  });

  it('opens one credentialed stream and ignores keep-alive comments', () => {
    const first = service.connectStream();
    const second = service.connectStream();

    expect(first).toBe(second);
    expect(FakeEventSource.last?.url).toBe('/api/notifications/stream');
    expect(FakeEventSource.last?.withCredentials).toBe(true);

    FakeEventSource.last?.emit('message', ': keep-alive');
    expect(service.notifications()).toEqual([]);
    expect(service.unreadCount()).toBe(0);
  });

  it('counts every time the stream connects, so a reconnection can be told apart', () => {
    service.connectStream();
    expect(service.streamOpens()).toBe(0);

    FakeEventSource.last?.onopen?.();
    FakeEventSource.last?.onopen?.();

    expect(service.streamOpens()).toBe(2);
  });

  it('updates a grouped notification without counting it as a new arrival', () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    service.connectStream();
    FakeEventSource.last?.emit(
      'NOTIFICATION_UPDATED',
      JSON.stringify({
        type: 'NOTIFICATION_UPDATED',
        occurred_at: '2026-09-29T12:00:00.000Z',
        unread_count: 1,
        notification: { ...notification('a'), title: 'Actualizada' },
      }),
    );
    expect(service.notifications()[0]?.title).toBe('Actualizada');
    expect(service.notifications()).toHaveLength(1);
    expect(service.unreadCount()).toBe(1);
  });

  it('counts the terms notices that arrive on the stream, and only those', () => {
    service.connectStream();
    const arrive = (id: string, notificationType: string): void => {
      FakeEventSource.last?.emit(
        'NOTIFICATION_RECEIVED',
        JSON.stringify({
          type: 'NOTIFICATION_RECEIVED',
          occurred_at: '2026-09-29T12:00:00.000Z',
          unread_count: 1,
          notification: {
            id,
            user_id: 'user-1',
            title: 'Aviso',
            body: 'Llegó',
            is_read: false,
            created_at: '2026-09-29T12:00:00.000Z',
            target_url: '/profile',
            notification_type: notificationType,
          },
        }),
      );
    };
    expect(service.termsNotices()).toBe(0);

    arrive('n-1', 'TERMS_VERSION_SCHEDULED');
    arrive('n-2', 'TERMS_VERSION_SCHEDULE_CANCELLED');
    arrive('n-3', 'CHALLENGE_PUBLISHED');

    expect(service.termsNotices()).toBe(2);
  });

  it('counts the notices that tell a message request was declined', () => {
    service.connectStream();
    const arrive = (id: string, notificationType: string): void => {
      FakeEventSource.last?.emit(
        'NOTIFICATION_RECEIVED',
        JSON.stringify({
          type: 'NOTIFICATION_RECEIVED',
          occurred_at: '2026-09-29T12:00:00.000Z',
          unread_count: 1,
          notification: {
            id,
            user_id: 'user-1',
            title: 'Bruno rechazó tu solicitud',
            body: '',
            is_read: false,
            created_at: '2026-09-29T12:00:00.000Z',
            target_url: '/chat',
            notification_type: notificationType,
          },
        }),
      );
    };
    expect(service.requestDeclinedNotices()).toBe(0);

    arrive('n-1', 'CHAT_MESSAGE_REQUEST_DECLINED');
    arrive('n-2', 'CHAT_MESSAGE_REQUEST');

    expect(service.requestDeclinedNotices()).toBe(1);
  });

  it('reads a snake_case stream event as camelCase', () => {
    service.connectStream();
    FakeEventSource.last?.emit(
      'NOTIFICATION_RECEIVED',
      JSON.stringify({
        type: 'NOTIFICATION_RECEIVED',
        occurred_at: '2026-09-29T12:00:00.000Z',
        unread_count: 4,
        notification: {
          id: 'live-wire',
          user_id: 'user-1',
          title: 'Aviso',
          body: 'Llegó',
          is_read: false,
          created_at: '2026-09-29T12:00:00.000Z',
          target_url: '/chat/room-1',
        },
      }),
    );

    const received = service.notifications()[0];
    expect(service.unreadCount()).toBe(4);
    expect(received?.id).toBe('live-wire');
    expect(received?.userId).toBe('user-1');
    expect(received?.isRead).toBe(false);
    expect(received?.createdAt).toBe('2026-09-29T12:00:00.000Z');
    expect(received?.targetUrl).toBe('/chat/room-1');
  });

  it('prepends a received notification and updates the unread count', () => {
    service.connectStream();
    const incoming = notification('live');
    FakeEventSource.last?.emit(
      'NOTIFICATION_RECEIVED',
      JSON.stringify({
        type: 'NOTIFICATION_RECEIVED',
        occurredAt: '2026-09-29T12:00:00.000Z',
        unreadCount: 5,
        notification: incoming,
      }),
    );

    expect(service.unreadCount()).toBe(5);
    expect(service.notifications()[0]?.id).toBe('live');
  });

  it('ignores blocked chat notifications from the stream', () => {
    service.connectStream();
    FakeEventSource.last?.emit(
      'NOTIFICATION_RECEIVED',
      JSON.stringify({
        type: 'NOTIFICATION_RECEIVED',
        occurred_at: '2026-09-29T12:00:00.000Z',
        unread_count: 7,
        notification: {
          id: 'blocked-live',
          user_id: 'user-1',
          title: 'Alumno: Ana Paz te envió un mensaje',
          body: 'No debería mostrarse',
          is_read: false,
          created_at: '2026-09-29T12:00:00.000Z',
          target_url: '/chat/room-1',
          delivery_status: 'BLOCKED',
        },
      }),
    );

    expect(service.unreadCount()).toBe(7);
    expect(service.notifications()).toEqual([]);
    expect(toast.info).not.toHaveBeenCalled();
  });

  it('marks an active focused chat notification read without showing a toast', () => {
    router.url = '/chat/channel-101';
    vi.spyOn(document, 'hasFocus').mockReturnValue(true);
    service.connectStream();
    const incoming: UserNotification = {
      ...notification('chat-live'),
      targetUrl: '/chat/channel-101',
    };

    FakeEventSource.last?.emit(
      'NOTIFICATION_RECEIVED',
      JSON.stringify({
        type: 'NOTIFICATION_RECEIVED',
        occurredAt: '2026-09-29T12:00:00.000Z',
        unreadCount: 1,
        notification: incoming,
      }),
    );

    expect(toast.info).not.toHaveBeenCalled();
    expect(service.unreadCount()).toBe(0);
    expect(service.notifications().some(item => item.id === 'chat-live')).toBe(false);
    expect(http.calls.some(call => call.endpoint === '/api/notifications/chat-live/read')).toBe(
      true,
    );
  });

  it('does not silently mark read a chat notification for the active room when the tab is unfocused', () => {
    router.url = '/chat/channel-101';
    vi.spyOn(document, 'hasFocus').mockReturnValue(false);
    service.connectStream();
    const incoming: UserNotification = {
      ...notification('chat-unfocused'),
      targetUrl: '/chat/channel-101',
    };

    FakeEventSource.last?.emit(
      'NOTIFICATION_RECEIVED',
      JSON.stringify({
        type: 'NOTIFICATION_RECEIVED',
        occurredAt: '2026-09-29T12:00:00.000Z',
        unreadCount: 1,
        notification: incoming,
      }),
    );

    expect(service.notifications()[0]?.isRead).toBe(false);
    expect(service.unreadCount()).toBe(1);
    expect(http.calls.some(call => call.method === 'PATCH')).toBe(false);
  });

  it('shows a toast for chat notifications outside the active focused room', () => {
    router.url = '/chat/other-channel';
    vi.spyOn(document, 'hasFocus').mockReturnValue(true);
    service.connectStream();
    const incoming: UserNotification = {
      ...notification('chat-live'),
      title: 'Nuevo mensaje',
      body: 'Te escribieron en la sala',
      targetUrl: '/chat/channel-101',
    };

    FakeEventSource.last?.emit(
      'NOTIFICATION_RECEIVED',
      JSON.stringify({
        type: 'NOTIFICATION_RECEIVED',
        occurredAt: '2026-09-29T12:00:00.000Z',
        unreadCount: 1,
        notification: incoming,
      }),
    );

    expect(toast.info).not.toHaveBeenCalled();
    expect(service.unreadCount()).toBe(1);
    expect(http.calls.some(call => call.method === 'PATCH')).toBe(false);
  });

  it('normalizes legacy chat toast titles', () => {
    router.url = '/chat/other-channel';
    vi.spyOn(document, 'hasFocus').mockReturnValue(true);
    service.connectStream();
    const incoming: UserNotification = {
      ...notification('chat-live'),
      title: 'Alumno: Ana Paz te envió un mensaje',
      body: 'Te escribieron en la sala',
      targetUrl: '/chat/channel-101',
    };

    FakeEventSource.last?.emit(
      'NOTIFICATION_RECEIVED',
      JSON.stringify({
        type: 'NOTIFICATION_RECEIVED',
        occurredAt: '2026-09-29T12:00:00.000Z',
        unreadCount: 1,
        notification: incoming,
      }),
    );

    expect(toast.info).not.toHaveBeenCalled();
  });

  it('closes the stream', () => {
    service.connectStream();
    service.disconnectStream();

    expect(FakeEventSource.last?.closed).toBe(true);
    const reconnected = service.connectStream();
    expect(reconnected).not.toBeNull();
    expect(FakeEventSource.last?.closed).toBe(false);
  });

  it('keeps the stream open while another subscriber remains', () => {
    service.connectStream();
    service.connectStream();
    const opened = FakeEventSource.last;
    if (!opened) {
      throw new Error('Stream was not opened');
    }

    service.disconnectStream();

    expect(FakeEventSource.last).toBe(opened);
    expect(opened.closed).toBe(false);

    service.disconnectStream();
    expect(opened.closed).toBe(true);
  });

  it('applies a read that arrives from another tab', async () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    http.unread = { count: 3 };
    service.fetchUnreadCount();

    const remote = new BroadcastChannel('notifications_channel');
    try {
      remote.postMessage({ type: 'NOTIFICATION_READ', notificationId: 'a' });

      await vi.waitFor(() => {
        expect(service.notifications()).toEqual([]);
        expect(service.unreadCount()).toBe(2);
      });
    } finally {
      remote.close();
    }
  });

  it('marks a notification read when NOTIFICATION_READ arrives on the SSE stream', () => {
    http.pages.set(0, page(0, [notification('a')], false));
    service.fetchNotifications(0, 10);
    const history = service.createFeed();
    history.fetch(0, 10);
    http.unread = { count: 3 };
    service.fetchUnreadCount();
    service.connectStream();

    FakeEventSource.last?.emit(
      'NOTIFICATION_READ',
      JSON.stringify({
        type: 'NOTIFICATION_READ',
        occurred_at: '2026-09-29T12:00:00.000Z',
        unread_count: 2,
        notification: {
          id: 'a',
          user_id: 'user-1',
          title: 'Titulo a',
          body: 'Cuerpo a',
          is_read: true,
          created_at: '2026-09-29T12:00:00.000Z',
          target_url: '/courses',
        },
      }),
    );

    // The history keeps the notice as read; the bell lists unread notices only, so it drops it.
    expect(history.items()[0]?.isRead).toBe(true);
    expect(service.notifications().some(item => item.id === 'a')).toBe(false);
    expect(service.unreadCount()).toBe(2);
  });

  it('marks every notification read when ALL_NOTIFICATIONS_READ arrives on the SSE stream', () => {
    http.pages.set(0, page(0, [notification('a'), notification('b')], false));
    service.fetchNotifications(0, 10);
    http.unread = { count: 2 };
    service.fetchUnreadCount();
    service.connectStream();

    FakeEventSource.last?.emit(
      'ALL_NOTIFICATIONS_READ',
      JSON.stringify({
        type: 'ALL_NOTIFICATIONS_READ',
        occurred_at: '2026-09-29T12:00:00.000Z',
        unread_count: 0,
      }),
    );

    expect(service.notifications().every(n => n.isRead)).toBe(true);
    expect(service.unreadCount()).toBe(0);
  });

  describe('filters and categories', () => {
    function lastListParams(): Record<string, unknown> {
      const call = [...http.calls].reverse().find(entry => entry.endpoint === '/api/notifications');
      return (call?.options?.params ?? {}) as Record<string, unknown>;
    }

    it('sends only the filters in use, with categories as a repeated parameter', () => {
      http.pages.set(0, page(0, [notification('a')], false));

      service.setFilters(
        {
          ...EMPTY_NOTIFICATION_FILTERS,
          categories: ['CHAT', 'MARKET'],
          unreadOnly: true,
          q: ' parcial ',
        },
        20,
      );

      expect(lastListParams()).toEqual({
        page: 0,
        size: 20,
        categories: ['CHAT', 'MARKET'],
        unreadOnly: true,
        q: 'parcial',
      });
      expect(service.filters().categories).toEqual(['CHAT', 'MARKET']);
    });

    it('keeps the filters when loading the next page', () => {
      http.pages.set(0, page(0, [notification('a')], true));
      http.pages.set(1, page(1, [notification('b')], false));
      service.setFilters(
        { ...EMPTY_NOTIFICATION_FILTERS, from: '2026-10-01', to: '2026-10-15' },
        10,
      );

      service.fetchNotifications(1, 10);

      expect(lastListParams()).toEqual({
        page: 1,
        size: 10,
        from: '2026-10-01',
        to: '2026-10-15',
        unreadOnly: true,
      });
      expect(service.notifications().map(item => item.id)).toEqual(['a', 'b']);
    });

    it('gives the history page its own filters, independent from the bell', () => {
      http.pages.set(0, page(0, [notification('a'), notification('b')], false));
      service.fetchNotifications(0, 10);
      const feed = service.createFeed();

      feed.setFilters({ ...EMPTY_NOTIFICATION_FILTERS, unreadOnly: true }, 10);

      expect(feed.filters().unreadOnly).toBe(true);
      expect(service.filters().unreadOnly).toBe(false);
      expect(service.notifications().map(item => item.id)).toEqual(['a', 'b']);
    });

    it('applies a read to every live feed and stops after the feed is released', () => {
      http.pages.set(0, page(0, [notification('a')], false));
      service.fetchNotifications(0, 10);
      const feed = service.createFeed();
      feed.fetch(0, 10);

      service.markAsRead('a');
      expect(feed.items()[0]?.isRead).toBe(true);
      expect(service.notifications()).toEqual([]);

      service.releaseFeed(feed);
      feed.restore({ ...feed.snapshot(), items: [notification('a')] });
      service.markAllAsRead();
      expect(feed.items()[0]?.isRead).toBe(false);
    });

    it('keeps read notices on the history page while the bell drops them', () => {
      http.pages.set(0, page(0, [notification('a'), notification('b')], false));
      service.fetchNotifications(0, 10);
      const history = service.createFeed();
      history.fetch(0, 10);

      service.markAsRead('a');
      expect(history.items().map(item => [item.id, item.isRead])).toEqual([
        ['a', true],
        ['b', false],
      ]);
      expect(service.notifications().map(item => item.id)).toEqual(['b']);

      service.markAllAsRead();
      expect(history.items().map(item => item.isRead)).toEqual([true, true]);
      expect(service.notifications()).toEqual([]);
      const historyCall = http.calls.filter(call => call.endpoint === '/api/notifications').at(-1);
      expect(
        (historyCall?.options?.params as Record<string, unknown>)['unreadOnly'],
      ).toBeUndefined();
    });

    it('loads categories in filter order', () => {
      http.categories = {
        categories: [
          { code: 'MARKET', defaultLabel: 'Mercado', sortOrder: 20, total: 3, unread: 1 },
          { code: 'CHAT', defaultLabel: 'Chat', sortOrder: 10, total: 5, unread: 2 },
        ],
      };

      service.fetchCategories();

      expect(service.categories().map(category => category.code)).toEqual(['CHAT', 'MARKET']);
      expect(service.categoriesLoaded()).toBe(true);
    });

    it('discounts a read from its category and zeroes every category on read-all', () => {
      http.categories = {
        categories: [
          { code: 'CHAT', defaultLabel: 'Chat', sortOrder: 10, total: 5, unread: 2 },
          { code: 'MARKET', defaultLabel: 'Mercado', sortOrder: 20, total: 3, unread: 1 },
        ],
      };
      service.fetchCategories();
      http.pages.set(0, page(0, [{ ...notification('a'), category: 'CHAT' }], false));
      service.fetchNotifications(0, 10);

      service.markAsRead('a');
      expect(service.categories().find(category => category.code === 'CHAT')?.unread).toBe(1);

      service.markAllAsRead();
      expect(service.categories().every(category => category.unread === 0)).toBe(true);
    });

    it('adds a live arrival only to feeds whose filters accept it, and counts it once', () => {
      http.categories = {
        categories: [{ code: 'CHAT', defaultLabel: 'Chat', sortOrder: 10, total: 1, unread: 0 }],
      };
      service.fetchCategories();
      const marketOnly = service.createFeed();
      marketOnly.setFilters({ ...EMPTY_NOTIFICATION_FILTERS, categories: ['MARKET'] }, 10);
      http.pages.set(0, page(0, [], false));
      service.fetchNotifications(0, 10);
      service.connectStream();

      FakeEventSource.last?.emit(
        'NOTIFICATION_RECEIVED',
        JSON.stringify({
          type: 'NOTIFICATION_RECEIVED',
          occurred_at: '2026-10-16T12:00:00.000Z',
          unread_count: 1,
          notification: {
            id: 'live-chat',
            user_id: 'user-1',
            title: 'Aviso',
            body: 'Nuevo mensaje',
            is_read: false,
            created_at: '2026-10-16T12:00:00.000Z',
            target_url: '/courses',
            category: 'CHAT',
          },
        }),
      );

      expect(service.notifications().map(item => item.id)).toEqual(['live-chat']);
      expect(marketOnly.items()).toEqual([]);
      const chat = service.categories()[0];
      expect([chat?.code, chat?.total, chat?.unread]).toEqual(['CHAT', 2, 1]);
    });

    it('reloads the categories when a live arrival brings a category it does not know', () => {
      service.fetchCategories();
      service.connectStream();
      const before = http.calls.filter(call => call.endpoint.endsWith('/categories')).length;

      FakeEventSource.last?.emit(
        'NOTIFICATION_RECEIVED',
        JSON.stringify({
          type: 'NOTIFICATION_RECEIVED',
          occurred_at: '2026-10-16T12:00:00.000Z',
          unread_count: 1,
          notification: {
            id: 'live-new',
            user_id: 'user-1',
            title: 'Aviso',
            body: 'Nuevo',
            is_read: false,
            created_at: '2026-10-16T12:00:00.000Z',
            target_url: '/courses',
            category: 'BRAND_NEW',
          },
        }),
      );

      expect(http.calls.filter(call => call.endpoint.endsWith('/categories')).length).toBe(
        before + 1,
      );
    });
  });

  describe('sound notifications', () => {
    it('plays category-specific sound when a new notification is received via stream', () => {
      const soundEngine = TestBed.inject(NotificationSoundEngineService);
      const playSpy = vi.spyOn(soundEngine, 'playSound').mockReturnValue(true);
      service.connectStream();

      const incoming: UserNotification = {
        ...notification('notif-challenge-1'),
        category: 'CHALLENGES',
      };

      FakeEventSource.last?.emit(
        'NOTIFICATION_RECEIVED',
        JSON.stringify({
          type: 'NOTIFICATION_RECEIVED',
          occurredAt: '2026-09-29T12:00:00.000Z',
          unreadCount: 1,
          notification: incoming,
        }),
      );

      expect(playSpy).toHaveBeenCalledWith('Desafios', 'notif-challenge-1');
    });

    it('does not play a sound for a blocked chat notification', () => {
      const soundEngine = TestBed.inject(NotificationSoundEngineService);
      const playSpy = vi.spyOn(soundEngine, 'playSound').mockReturnValue(true);
      service.connectStream();

      FakeEventSource.last?.emit(
        'NOTIFICATION_RECEIVED',
        JSON.stringify({
          type: 'NOTIFICATION_RECEIVED',
          occurred_at: '2026-09-29T12:00:00.000Z',
          unread_count: 7,
          notification: {
            id: 'blocked-sound',
            user_id: 'user-1',
            title: 'Alumno: Ana Paz te envió un mensaje',
            body: 'No debería reproducir sonido',
            is_read: false,
            created_at: '2026-09-29T12:00:00.000Z',
            target_url: '/chat/room-1',
            delivery_status: 'BLOCKED',
          },
        }),
      );

      expect(playSpy).not.toHaveBeenCalled();
    });
  });
});

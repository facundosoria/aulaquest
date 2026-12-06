import { signal } from '@angular/core';
import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import {
  ActivatedRoute,
  DefaultUrlSerializer,
  type ParamMap,
  Router,
  convertToParamMap,
} from '@angular/router';

import { BehaviorSubject, type Observable, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { GenericPagination, GenericTabs } from '@2026-p4-fe/ui';

import {
  HttpGenericService,
  type RequestOptions,
} from '../../../../core/http/http-generic.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ChatPanelStateService } from '../../../chat/data-access/chat-panel-state.service';
import type {
  NotificationCategoriesResponse,
  UserNotification,
  UserNotificationsPage,
} from '../../data-access/models/notification.model';
import { EMPTY_NOTIFICATION_FILTERS } from '../../data-access/notification-filters';
import {
  NOTIFICATION_EVENT_SOURCE_FACTORY,
  NotificationsService,
} from '../../data-access/services/notifications.service';
import type { ExternalInvitation } from '../../data-access/models/external-invitations.model';
import { ExternalInvitationsService } from '../../data-access/services/external-invitations.service';
import { PersonalPreferencesService } from '../../data-access/services/personal-preferences.service';
import { NotificationChannelsComponent } from '../../ui/notification-channels/notification-channels.component';
import { HISTORY_PAGE_SIZE, NotificationsPageComponent } from './notifications-page.component';

class FakeEventSource {
  onmessage: ((event: MessageEvent<string>) => void) | null = null;
  addEventListener(): void {
    return undefined;
  }
  close(): void {
    return undefined;
  }
}

class HttpStub {
  items: UserNotification[] = [];
  total = 0;
  fail = false;
  categories: NotificationCategoriesResponse = { categories: [] };
  readonly listParams: RequestOptions['params'][] = [];
  readonly posts: string[] = [];

  get<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    if (endpoint.endsWith('/categories')) {
      return of(this.categories as T);
    }
    if (endpoint.endsWith('/unread-count')) {
      return of({ count: 0 } as T);
    }
    this.listParams.push(options?.params);
    if (this.fail) {
      return throwError(() => new Error('down'));
    }
    const body: UserNotificationsPage = {
      items: this.items,
      page: 0,
      size: HISTORY_PAGE_SIZE,
      total: this.total || this.items.length,
      totalPages: 1,
      hasNext: false,
    };
    return of(body as T);
  }

  /** Idle resource for the queries the page pulls in (system settings, managed cohorts). */
  resource(): unknown {
    return {
      value: signal(undefined),
      hasValue: () => false,
      isLoading: signal(false),
      error: signal(undefined),
      reload: vi.fn(),
    };
  }

  patch<T>(): Observable<T> {
    return of(undefined as T);
  }

  post<T>(endpoint: string): Observable<T> {
    this.posts.push(endpoint);
    return of(undefined as T);
  }
}

function notification(id: string, overrides: Partial<UserNotification> = {}): UserNotification {
  return {
    id,
    userId: 'user-1',
    title: `Aviso ${id}`,
    body: `Cuerpo ${id}`,
    isRead: false,
    createdAt: '2026-10-16T12:00:00.000Z',
    targetUrl: `/destino/${id}`,
    category: 'CHAT',
    ...overrides,
  };
}

describe('NotificationsPageComponent', () => {
  let fixture: ComponentFixture<NotificationsPageComponent>;
  let http: HttpStub;
  let queryParams: BehaviorSubject<ParamMap>;
  let router: {
    url: string;
    parseUrl: DefaultUrlSerializer['parse'];
    serializeUrl: DefaultUrlSerializer['serialize'];
    navigate: ReturnType<typeof vi.fn>;
    navigateByUrl: ReturnType<typeof vi.fn>;
  };

  let roles: string[];
  let pendingInvitations: ExternalInvitation[];
  let invitationsFailure: unknown;
  let invitationsApi: {
    pending: () => unknown;
    managedCourses: () => unknown;
    accept: ReturnType<typeof vi.fn>;
    decline: ReturnType<typeof vi.fn>;
    reloads: number;
  };

  function create(params: Record<string, string> = {}): void {
    queryParams = new BehaviorSubject(convertToParamMap(params));
    TestBed.configureTestingModule({
      imports: [NotificationsPageComponent],
      providers: [
        NotificationsService,
        { provide: HttpGenericService, useValue: http },
        {
          provide: NOTIFICATION_EVENT_SOURCE_FACTORY,
          useValue: (): EventSource => new FakeEventSource() as unknown as EventSource,
        },
        { provide: Router, useValue: router },
        {
          provide: ActivatedRoute,
          useValue: {
            queryParamMap: queryParams,
            snapshot: { queryParamMap: queryParams.value },
          },
        },
        { provide: ToastService, useValue: { info: (): string => '', warning: (): string => '' } },
        {
          provide: PersonalPreferencesService,
          useValue: {
            createPreferencesResource: (): Record<string, () => unknown> => ({
              value: (): undefined => undefined,
              hasValue: (): boolean => false,
              isLoading: (): boolean => true,
              error: (): undefined => undefined,
              reload: (): void => undefined,
            }),
          },
        },
        provideSpanishI18n(),
        { provide: TokenStoreService, useValue: { roles: (): string[] => roles } },
        { provide: ExternalInvitationsService, useValue: invitationsApi },
      ],
    });
    fixture = TestBed.createComponent(NotificationsPageComponent);
    fixture.detectChanges();
  }

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    http = new HttpStub();
    router = {
      url: '/notifications',
      parseUrl: new DefaultUrlSerializer().parse,
      serializeUrl: new DefaultUrlSerializer().serialize,
      navigate: vi.fn().mockResolvedValue(true),
      navigateByUrl: vi.fn().mockResolvedValue(true),
    };
    roles = [];
    pendingInvitations = [];
    invitationsFailure = undefined;
    invitationsApi = {
      pending: (): Record<string, () => unknown> => ({
        value: (): ExternalInvitation[] => {
          if (invitationsFailure) throw new Error('The resource is in error');
          return pendingInvitations;
        },
        hasValue: (): boolean => !invitationsFailure,
        isLoading: (): boolean => false,
        error: (): unknown => invitationsFailure,
        reload: (): void => {
          invitationsApi.reloads++;
        },
      }),
      managedCourses: (): Record<string, () => unknown> => ({
        value: signal([]),
        hasValue: (): boolean => true,
        isLoading: (): boolean => false,
        error: (): undefined => undefined,
        reload: (): void => undefined,
      }),
      accept: vi.fn().mockReturnValue(of({ invite_url: 'https://t.me/+curso' })),
      decline: vi.fn().mockReturnValue(of(undefined)),
      reloads: 0,
    };
  });

  it('pages by ten', () => {
    expect(HISTORY_PAGE_SIZE).toBe(10);
  });

  it('marks every notice as read through the service', () => {
    create();

    fixture.componentInstance.markAllRead();

    expect(http.posts.some(endpoint => endpoint.endsWith('/read-all'))).toBe(true);
  });

  it('loads the page and filters written in the URL', () => {
    create({ categories: 'CHAT,MARKET', unread: '1', q: 'parcial', page: '3' });

    expect(http.listParams.at(-1)).toEqual({
      page: 2,
      size: HISTORY_PAGE_SIZE,
      categories: ['CHAT', 'MARKET'],
      unreadOnly: true,
      q: 'parcial',
    });
    expect(fixture.componentInstance.filters().categories).toEqual(['CHAT', 'MARKET']);
  });

  it('writes new filters to the URL from the first page, replacing the entry', () => {
    create({ page: '4' });

    fixture.componentInstance.applyFilters({ ...EMPTY_NOTIFICATION_FILTERS, unreadOnly: true });

    const [, extras] = router.navigate.mock.calls.at(-1) as [unknown[], Record<string, unknown>];
    expect(extras['queryParams']).toEqual({
      categories: null,
      unread: '1',
      from: null,
      to: null,
      q: null,
      page: null,
    });
    expect(extras['replaceUrl']).toBe(true);
  });

  it('reloads when the URL changes', () => {
    create();

    queryParams.next(convertToParamMap({ from: '2026-10-01', to: '2026-10-15' }));
    fixture.detectChanges();

    expect(http.listParams.at(-1)).toEqual({
      page: 0,
      size: HISTORY_PAGE_SIZE,
      from: '2026-10-01',
      to: '2026-10-15',
    });
  });

  it('offers to clear the filters from the empty state they cause, and clears them', () => {
    http.items = [];
    create({ q: 'parcial' });
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const empty = host.querySelector('generic-empty-state');
    expect(empty?.textContent).toContain('Ninguna notificación coincide');
    const clear = Array.from(empty?.querySelectorAll('button') ?? []).find(button =>
      button.textContent?.includes('Limpiar filtros'),
    );
    expect(clear).toBeDefined();

    clear?.click();

    const [, extras] = router.navigate.mock.calls.at(-1) as [unknown[], Record<string, unknown>];
    expect(extras['queryParams']).toEqual({
      categories: null,
      unread: null,
      from: null,
      to: null,
      q: null,
      page: null,
    });
  });

  it('keeps its own filters apart from the bell', () => {
    create({ unread: '1' });

    expect(TestBed.inject(NotificationsService).filters().unreadOnly).toBe(false);
  });

  it('pages with the pager when there is more than one page, and keeps the filters', () => {
    http.items = [notification('a')];
    http.total = 45;
    create({ unread: '1' });

    const pager = fixture.debugElement.query(By.directive(GenericPagination));
    expect(pager).not.toBeNull();
    pager.triggerEventHandler('pageChange', 1);

    const [, extras] = router.navigate.mock.calls.at(-1) as [unknown[], Record<string, unknown>];
    expect((extras['queryParams'] as Record<string, unknown>)['page']).toBe('2');
    expect((extras['queryParams'] as Record<string, unknown>)['unread']).toBe('1');
  });

  it('hides the pager when everything fits on one page', () => {
    http.items = [notification('a')];
    create();

    expect(fixture.debugElement.query(By.directive(GenericPagination))).toBeNull();
  });

  it('groups the notices of a page by day, with the unread count of each day', () => {
    const today = new Date();
    http.items = [
      notification('a', { createdAt: today.toISOString() }),
      notification('b', { createdAt: today.toISOString(), isRead: true }),
    ];
    create();

    const days = host().querySelectorAll('.history-day');
    expect(days.length).toBe(1);
    expect(days[0].querySelector('.history-day-label')?.textContent).toContain('hoy');
    expect(days[0].querySelector('.history-day-unread')?.textContent).toContain('1 sin leer');
    expect(days[0].querySelectorAll('app-notification-card').length).toBe(2);
  });

  it('has no cards/list switch and no scroll of its own', () => {
    http.items = [notification('a')];
    create();

    expect(host().querySelector('generic-view-toggle')).toBeNull();
    expect(host().querySelector('.history-list.history-cards')).toBeNull();
  });

  it('shows the history tab with the unread count and opens the channel tab from the URL', () => {
    create();
    const tabs = fixture.debugElement.query(By.directive(GenericTabs))
      .componentInstance as GenericTabs;
    expect(tabs.tabs().map(tab => tab.id)).toEqual(['history', 'channels']);
    expect(tabs.activeId()).toBe('history');

    queryParams.next(convertToParamMap({ tab: 'channels' }));
    fixture.detectChanges();

    expect(host().querySelector('app-notification-channels')).not.toBeNull();
    expect(host().querySelector('app-notification-filters')).toBeNull();
  });

  it('keeps the tab in the URL when another one is picked', () => {
    create();

    fixture.debugElement
      .query(By.directive(GenericTabs))
      .triggerEventHandler('tabChange', { id: 'channels', label: 'Configuración de canales' });

    const [, extras] = router.navigate.mock.calls.at(-1) as [unknown[], Record<string, unknown>];
    expect(extras['queryParams']).toEqual({ tab: 'channels' });
    expect(extras['queryParamsHandling']).toBe('merge');
  });

  describe('unsaved changes of the channels tab', () => {
    function changeChannels(): void {
      const channels = fixture.debugElement.query(By.directive(NotificationChannelsComponent))
        .componentInstance as NotificationChannelsComponent;
      vi.spyOn(channels, 'isDirty').mockReturnValue(true);
    }

    it('lets the person leave right away when nothing changed', () => {
      create({ tab: 'channels' });

      expect(fixture.componentInstance.canLeave()).toBe(true);
    });

    it('asks before switching tabs, and stays on channels when the person goes back', async () => {
      create({ tab: 'channels' });
      changeChannels();
      router.navigate.mockClear();

      fixture.componentInstance.selectTab('history');
      expect(fixture.componentInstance.confirmLeave()).toBe(true);
      expect(router.navigate).not.toHaveBeenCalled();

      fixture.componentInstance.resolveLeave(false);
      await Promise.resolve();
      expect(router.navigate).not.toHaveBeenCalled();
      const tabs = fixture.debugElement.query(By.directive(GenericTabs))
        .componentInstance as GenericTabs;
      expect(tabs.activeId()).toBe('channels');
    });

    it('switches tabs once the person confirms dropping the changes', async () => {
      create({ tab: 'channels' });
      changeChannels();
      router.navigate.mockClear();

      fixture.componentInstance.selectTab('history');
      fixture.componentInstance.resolveLeave(true);
      await Promise.resolve();

      const [, extras] = router.navigate.mock.calls.at(-1) as [unknown[], Record<string, unknown>];
      expect(extras['queryParams']).toEqual({ tab: null });
    });

    it('asks the route guard too, before leaving the page', () => {
      create({ tab: 'channels' });
      changeChannels();

      expect(fixture.componentInstance.canLeave()).toBeInstanceOf(Promise);
    });
  });

  it('says there are no unread notifications and nothing else', () => {
    create({ unread: '1' });

    expect(host().textContent).toContain('No tienen notificaciones sin leer');
    expect(host().textContent).not.toContain('Limpiar filtros');
  });

  it('does not offer a clear button next to the filters', () => {
    http.items = [notification('a')];
    create({ unread: '1' });

    expect(host().querySelector('app-notification-filters .filters-clear')).toBeNull();
  });

  it('shows the plain empty state when there are no filters', () => {
    create();

    expect(host().textContent).toContain('Sin notificaciones');
  });

  it('shows the load error with a retry', () => {
    http.fail = true;
    create();

    expect(host().querySelector('app-error-state [role="alert"]')?.textContent).toContain(
      'No se pudieron cargar las notificaciones.',
    );
    http.fail = false;
    http.items = [notification('a')];
    fixture.componentInstance.reload();
    fixture.detectChanges();

    expect(host().textContent).toContain('Aviso a');
  });

  it('names each card by its category and announces the result count', () => {
    http.categories = {
      categories: [{ code: 'CHAT', defaultLabel: 'Chat', sortOrder: 30, total: 1, unread: 1 }],
    };
    http.items = [notification('a')];
    create();

    expect(host().querySelector('.category-badge')?.textContent).toContain('Mensajes');
    expect(host().querySelector('[role="status"]')?.textContent).toContain('1 resultado');
  });

  describe('invitations tab (disabled)', () => {
    function tabIds(): string[] {
      const tabs = fixture.debugElement.query(By.directive(GenericTabs))
        .componentInstance as GenericTabs;
      return tabs.tabs().map(tab => tab.id);
    }

    it('is not offered to professors or students, and its URL falls back to history', () => {
      roles = ['PROFESSOR'];
      create({ tab: 'invitations' });

      expect(tabIds()).toEqual(['history', 'channels']);
      expect(host().querySelector('app-notification-filters')).not.toBeNull();
      expect(host().querySelector('app-invitation-manager')).toBeNull();
      expect(host().querySelector('app-invitation-list')).toBeNull();
    });

    it('is not offered to students and falls back to history', () => {
      roles = ['STUDENT'];
      create({ tab: 'invitations' });

      expect(tabIds()).toEqual(['history', 'channels']);
      expect(host().querySelector('app-notification-filters')).not.toBeNull();
      expect(host().querySelector('app-invitation-manager')).toBeNull();
      expect(host().querySelector('app-invitation-list')).toBeNull();
    });

    it('is not offered to other roles, and its URL falls back to the history', () => {
      roles = ['ADMIN'];
      create({ tab: 'invitations' });

      expect(tabIds()).toEqual(['history', 'channels']);
      expect(host().querySelector('app-notification-filters')).not.toBeNull();
    });
  });

  describe('onNotificationSelected (single owner of navigation)', () => {
    it('marks an unread notification read and navigates to its target', () => {
      http.items = [notification('a')];
      create();
      const service = TestBed.inject(NotificationsService);
      const markAsRead = vi.spyOn(service, 'markAsRead');

      fixture.componentInstance.onNotificationSelected(notification('a'));

      expect(markAsRead).toHaveBeenCalledWith('a');
      expect(router.navigateByUrl).toHaveBeenCalledWith('/destino/a');
    });

    it('does not mark a read notification again, but still navigates', () => {
      create();
      const markAsRead = vi.spyOn(TestBed.inject(NotificationsService), 'markAsRead');

      fixture.componentInstance.onNotificationSelected(notification('b', { isRead: true }));

      expect(markAsRead).not.toHaveBeenCalled();
      expect(router.navigateByUrl).toHaveBeenCalledWith('/destino/b');
    });

    it('opens the chat panel instead of navigating for a chat notification', () => {
      const chatUrl =
        '/chat/courses/3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30?message=aa0e8400-e29b-41d4-a716-446655440000';
      create();
      TestBed.inject(ChatPanelStateService).setAvailable(true);

      fixture.componentInstance.onNotificationSelected(
        notification('chat', { targetUrl: chatUrl }),
      );

      expect(TestBed.inject(ChatPanelStateService).isOpen()).toBe(true);
      expect(TestBed.inject(ChatPanelStateService).pendingTarget()).toEqual({
        kind: 'course',
        courseId: '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30',
        messageId: 'aa0e8400-e29b-41d4-a716-446655440000',
      });
      expect(router.navigateByUrl).not.toHaveBeenCalled();
    });

    it('opens the chat panel on its list for a message request', () => {
      create();
      const chatPanel = TestBed.inject(ChatPanelStateService);
      chatPanel.setAvailable(true);

      fixture.componentInstance.onNotificationSelected(
        notification('request', { targetUrl: '/chat/requests' }),
      );

      expect(chatPanel.isOpen()).toBe(true);
      expect(chatPanel.pendingTarget()).toBeNull();
      expect(router.navigateByUrl).not.toHaveBeenCalled();
    });

    it('hides a chat notification when the signed-in role has no chat panel', () => {
      http.items = [
        notification('chat', { targetUrl: '/chat/direct/3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30' }),
        notification('otro'),
      ];
      create();

      expect(host().textContent).not.toContain('Aviso chat');
      expect(host().textContent).toContain('Aviso otro');
      expect(router.navigateByUrl).not.toHaveBeenCalled();
    });

    /** One of each chat notice, as the backend types them, and a notice of another kind. */
    function chatNoticesAndOther(): UserNotification[] {
      const room = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';
      return [
        notification('mensaje', {
          notificationType: 'CHAT_MESSAGE_SENT',
          targetUrl: `/chat/${room}`,
        }),
        notification('mencion', {
          notificationType: 'CHAT_MENTION',
          targetUrl: `/chat/courses/${room}`,
        }),
        notification('solicitud', {
          notificationType: 'CHAT_MESSAGE_REQUEST',
          targetUrl: '/chat/requests',
        }),
        notification('invitacion', {
          notificationType: 'CHAT_GROUP_INVITATION',
          targetUrl: '/chat/invitations',
        }),
        notification('otro', { category: 'MARKET' }),
      ];
    }

    // The topbar turns the chat panel on for students and professors only.
    it.each(['STUDENT', 'PROFESSOR'])(
      'lists a %s message requests and invitations, but no messages or mentions',
      () => {
        http.items = chatNoticesAndOther();
        create();
        TestBed.inject(ChatPanelStateService).setAvailable(true);
        fixture.detectChanges();

        const text = host().textContent ?? '';
        expect(text).not.toContain('Aviso mensaje');
        expect(text).not.toContain('Aviso mencion');
        expect(text).toContain('Aviso solicitud');
        expect(text).toContain('Aviso invitacion');
        expect(text).toContain('Aviso otro');
      },
    );

    it.each(['ADMIN', 'GESTOR'])('lists a %s, who has no chat panel, no chat notice at all', () => {
      http.items = chatNoticesAndOther();
      create();
      TestBed.inject(ChatPanelStateService).setAvailable(false);
      fixture.detectChanges();

      const text = host().textContent ?? '';
      expect(text).not.toContain('Aviso mensaje');
      expect(text).not.toContain('Aviso mencion');
      expect(text).not.toContain('Aviso solicitud');
      expect(text).not.toContain('Aviso invitacion');
      expect(text).toContain('Aviso otro');
    });

    it('marks it read without navigating when there is no target', () => {
      create();
      const markAsRead = vi.spyOn(TestBed.inject(NotificationsService), 'markAsRead');

      fixture.componentInstance.onNotificationSelected(notification('c', { targetUrl: null }));

      expect(markAsRead).toHaveBeenCalledWith('c');
      expect(router.navigateByUrl).not.toHaveBeenCalled();
    });
  });
});

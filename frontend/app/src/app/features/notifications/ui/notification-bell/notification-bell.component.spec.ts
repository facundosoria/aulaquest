import { DebugElement, getDebugNode, untracked } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router } from '@angular/router';

import { GenericIcon } from '@2026-p4-fe/ui';

import { Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import {
  HttpGenericService,
  type RequestOptions,
} from '../../../../core/http/http-generic.service';
import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n, provideSwitchableI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ChatPanelStateService } from '../../../chat/data-access/chat-panel-state.service';
import { ExternalInvitationsService } from '../../data-access/services/external-invitations.service';
import type {
  NotificationCategoriesResponse,
  UnreadCountResponse,
  UserNotification,
  UserNotificationsPage,
} from '../../data-access/models/notification.model';
import { EMPTY_NOTIFICATION_FILTERS } from '../../data-access/notification-filters';
import {
  NOTIFICATION_EVENT_SOURCE_FACTORY,
  NotificationsService,
} from '../../data-access/services/notifications.service';
import { NotificationIconComponent } from '../notification-icon/notification-icon.component';
import { NotificationBellComponent } from './notification-bell.component';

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
  count = 3;
  items: UserNotification[] = [];
  hasNext = false;
  failList = false;
  categories: NotificationCategoriesResponse = { categories: [] };
  readonly gets: string[] = [];
  readonly params: RequestOptions['params'][] = [];
  readonly posts: string[] = [];

  get<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.gets.push(endpoint);
    if (endpoint.endsWith('/unread-count')) {
      return of({ count: this.count } as T & UnreadCountResponse);
    }
    if (endpoint.endsWith('/categories')) {
      return of(this.categories as T);
    }
    this.params.push(options?.params);
    if (this.failList) {
      return throwError(() => new Error('network'));
    }
    const body: UserNotificationsPage = {
      items: this.items,
      page: 0,
      size: 20,
      total: this.items.length,
      totalPages: 1,
      hasNext: this.hasNext,
    };
    return of(body as T);
  }

  patch<T>(): Observable<T> {
    return of(undefined as T);
  }

  post<T>(endpoint: string): Observable<T> {
    this.posts.push(endpoint);
    return of(undefined as T);
  }
}

function notification(id: string): UserNotification {
  return {
    id,
    userId: 'user-1',
    title: 'Nuevo desafio',
    body: 'Ya podes resolverlo',
    isRead: false,
    createdAt: '2026-09-29T12:00:00.000Z',
    targetUrl: '/challenges/1',
  };
}

function marketNotification(id: string): UserNotification {
  return {
    ...notification(id),
    title: 'Canje de prueba',
    body: 'Nuevo item en la tienda de canjes. Costo: 120 puntos.',
    targetUrl: '/courses/course-101/trades/offer-123',
  };
}

function actionableNotification(id: string): UserNotification {
  return {
    ...notification(id),
    isActionable: true,
    actionLabel: 'Confirmar asistencia',
  };
}

describe('NotificationBellComponent', () => {
  let fixture: ComponentFixture<NotificationBellComponent>;
  let http: HttpStub;
  const navigated: string[] = [];
  const navigatedCommands: { commands: unknown[]; extras?: unknown }[] = [];
  let toastSpy: {
    success: ReturnType<typeof vi.fn>;
    error: ReturnType<typeof vi.fn>;
    info: ReturnType<typeof vi.fn>;
  };

  async function create(): Promise<void> {
    fixture = TestBed.createComponent(NotificationBellComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  beforeEach(async () => {
    http = new HttpStub();
    navigated.length = 0;
    navigatedCommands.length = 0;
    toastSpy = {
      success: vi.fn(),
      error: vi.fn(),
      info: vi.fn(),
    };
    await TestBed.configureTestingModule({
      imports: [NotificationBellComponent],
      providers: [
        NotificationsService,
        { provide: HttpGenericService, useValue: http },
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        {
          provide: NOTIFICATION_EVENT_SOURCE_FACTORY,
          useValue: (): EventSource => new FakeEventSource() as unknown as EventSource,
        },
        {
          provide: Router,
          useValue: {
            navigateByUrl: (url: string): Promise<boolean> => {
              navigated.push(url);
              return Promise.resolve(true);
            },
            navigate: (commands: unknown[], extras?: unknown): Promise<boolean> => {
              navigated.push(commands[0] as string);
              navigatedCommands.push({ commands, extras });
              return Promise.resolve(true);
            },
          },
        },
        { provide: ToastService, useValue: toastSpy },
        { provide: TokenStoreService, useValue: { roles: (): string[] => [] } },
        {
          provide: ExternalInvitationsService,
          useValue: {
            pending: (): Record<string, unknown> => ({
              value: (): unknown[] => [],
              hasValue: (): boolean => true,
              isLoading: (): boolean => false,
              error: (): undefined => undefined,
              reload: (): void => undefined,
            }),
          },
        },
        provideSpanishI18n(),
      ],
    }).compileComponents();
  });

  it('shows the unread badge', async () => {
    await create();

    const badge = host().querySelector('generic-badge');
    expect(badge?.textContent).toContain('3');
  });

  it('renames the bell when the language changes', async () => {
    // Like Transloco, `t()` answers for the current language without subscribing to it.
    const switchable = (provideSwitchableI18n() as { useValue: I18nPort }).useValue;
    const port = Object.create(switchable) as I18nPort;
    port.t = (key, params): string => untracked(() => switchable.t(key, params));
    TestBed.overrideProvider(I18nPort, { useValue: port });
    await create();
    expect(host().querySelector('[aria-label^="Centro de notificaciones"]')).not.toBeNull();

    await port.setLang('en');
    fixture.detectChanges();

    expect(host().querySelector('[aria-label^="Notification center"]')).not.toBeNull();
    expect(host().querySelector('[aria-label^="Centro de notificaciones"]')).toBeNull();
  });

  it('hides the badge when nothing is unread', async () => {
    http.count = 0;
    await create();

    expect(host().querySelector('generic-badge')).toBeNull();
  });

  it('caps the badge label at 99+', async () => {
    http.count = 120;
    await create();

    expect(host().querySelector('generic-badge')?.textContent).toContain('99+');
  });

  it('opens an empty panel with the up-to-date message as a background, not as a notice', async () => {
    await create();
    await clickTrigger();

    const message = panel().querySelector('.bell-caught-up');
    expect(message?.textContent).toContain('Estás al día con tus notificaciones');
    expect(message?.textContent).toContain('Las que ya leíste siguen en el historial.');
    expect(message?.closest('.bell-item, .bell-list')).toBeNull();
    expect(panel().querySelector('.bell-item')).toBeNull();
  });

  it('announces panel updates politely', async () => {
    await create();
    await clickTrigger();

    expect(panel().getAttribute('aria-live')).toBe('polite');
    expect(panel().closest('[role="dialog"]')?.getAttribute('aria-label')).toBe(
      'Notificaciones recientes',
    );
  });

  it('lists the latest notices only, with no "load more"', async () => {
    http.items = [notification('n1')];
    http.hasNext = true;
    await create();
    await clickTrigger();

    expect(panel().textContent).toContain('Nuevo desafio');
    expect(http.params.at(-1)).toEqual({ page: 0, size: 10, unreadOnly: true });
    const loadMore = [...panel().querySelectorAll('button, generic-button')].find(element =>
      element.textContent?.includes('Cargar más'),
    );
    expect(loadMore).toBeUndefined();
  });

  it('shows the header of the design with the count of new notices', async () => {
    await create();
    await clickTrigger();

    expect(panel().querySelector('.bell-eyebrow')).toBeNull();
    expect(panel().querySelector('.bell-title')?.textContent).toContain('Notificaciones');
    expect(panel().querySelector('.bell-new')?.textContent).toContain('3 nuevas');
  });

  it('closes the panel from its close button', async () => {
    await create();
    await clickTrigger();

    panel().querySelector<HTMLButtonElement>('button[aria-label="Cerrar notificaciones"]')?.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(TestBed.inject(NotificationsService).isPanelOpen()).toBe(false);
  });

  it('closes the chat panel when the bell opens, and the bell when the chat opens', async () => {
    const chatPanel = TestBed.inject(ChatPanelStateService);
    chatPanel.open();
    await create();
    await clickTrigger();

    expect(chatPanel.isOpen()).toBe(false);
    expect(TestBed.inject(NotificationsService).isPanelOpen()).toBe(true);

    chatPanel.open();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(TestBed.inject(NotificationsService).isPanelOpen()).toBe(false);
  });

  it('opens the chat panel on its list for a message request', async () => {
    http.items = [
      {
        ...notification('request-1'),
        title: 'Ana Gómez quiere enviarte un mensaje',
        body: 'Nuevo mensaje',
        category: 'CHAT',
        notificationType: 'CHAT_MESSAGE_REQUEST',
        targetUrl: '/chat/requests',
      },
    ];
    await create();
    const chatPanel = TestBed.inject(ChatPanelStateService);
    chatPanel.setAvailable(true);
    await clickTrigger();

    panel().querySelector<HTMLButtonElement>('.bell-item')?.click();
    fixture.detectChanges();

    expect(chatPanel.isOpen()).toBe(true);
    expect(chatPanel.pendingTarget()).toBeNull();
    expect(navigated).toEqual([]);
  });

  it('renders a market notification from title, body and target url', async () => {
    http.items = [marketNotification('market-1')];
    await create();
    await clickTrigger();

    expect(panel().textContent).toContain('Canje de prueba');
    expect(panel().textContent).toContain('Costo: 120 puntos');
  });

  it('closes the panel on Escape and returns focus to the bell', async () => {
    await create();
    await clickTrigger();
    const trigger = bellTrigger();

    document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(fixture.componentInstance.service.isPanelOpen()).toBe(false);
    expect(document.querySelector('.bell-panel')).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('marks the item read and follows its target url', async () => {
    http.items = [notification('n1')];
    await create();
    await clickTrigger();

    const item = panel().querySelector('.bell-item');
    if (!(item instanceof HTMLButtonElement)) {
      throw new Error('Notification item was not rendered');
    }
    item.click();
    fixture.detectChanges();

    expect(navigated).toEqual(['/challenges/1']);
    const service = TestBed.inject(NotificationsService);
    expect(service.notifications()).toEqual([]);
    expect(service.isPanelOpen()).toBe(false);
  });

  it('opens the chat panel on the conversation instead of navigating to the full chat', async () => {
    const conversationId = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';
    http.items = [{ ...notification('chat-1'), targetUrl: `/chat/direct/${conversationId}` }];
    await create();
    TestBed.inject(ChatPanelStateService).setAvailable(true);
    await clickTrigger();

    const item = panel().querySelector('.bell-item');
    if (!(item instanceof HTMLButtonElement)) {
      throw new Error('Notification item was not rendered');
    }
    item.click();
    fixture.detectChanges();

    const chatPanel = TestBed.inject(ChatPanelStateService);
    expect(chatPanel.isOpen()).toBe(true);
    expect(chatPanel.pendingTarget()).toEqual({ kind: 'direct', conversationId });
    expect(navigated).toEqual([]);
    expect(TestBed.inject(NotificationsService).isPanelOpen()).toBe(false);
  });

  it('hides a chat notification when the role has no chat panel', async () => {
    http.items = [
      {
        ...notification('chat-1'),
        title: 'Mencion en el chat',
        targetUrl: '/chat/direct/3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30',
      },
      notification('other'),
    ];
    await create();
    await clickTrigger();

    expect(panel().textContent).not.toContain('Mencion en el chat');
    expect(panel().textContent).toContain('Nuevo desafio');
    expect(TestBed.inject(ChatPanelStateService).isOpen()).toBe(false);
    expect(navigated).toEqual([]);
  });

  /** One of each chat notice, as the backend types them. */
  function chatNotices(): UserNotification[] {
    const room = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';
    return [
      {
        ...notification('message'),
        title: 'Aviso de mensaje',
        category: 'CHAT',
        notificationType: 'CHAT_MESSAGE_SENT',
        targetUrl: `/chat/${room}`,
      },
      {
        ...notification('mention'),
        title: 'Aviso de mencion',
        category: 'CHAT',
        notificationType: 'CHAT_MENTION',
        targetUrl: `/chat/courses/${room}`,
      },
      {
        ...notification('request'),
        title: 'Solicitud de mensaje',
        category: 'CHAT',
        notificationType: 'CHAT_MESSAGE_REQUEST',
        targetUrl: '/chat/requests',
      },
      {
        ...notification('invitation'),
        title: 'Invitacion a un grupo',
        category: 'CHAT',
        notificationType: 'CHAT_GROUP_INVITATION',
        targetUrl: '/chat/invitations',
      },
    ];
  }

  // The topbar turns the chat panel on for students and professors only.
  it.each(['STUDENT', 'PROFESSOR'])(
    'shows a %s message requests and invitations, but no messages or mentions',
    async () => {
      http.items = [...chatNotices(), notification('other')];
      await create();
      TestBed.inject(ChatPanelStateService).setAvailable(true);
      await clickTrigger();

      const text = panel().textContent ?? '';
      expect(text).not.toContain('Aviso de mensaje');
      expect(text).not.toContain('Aviso de mencion');
      expect(text).toContain('Solicitud de mensaje');
      expect(text).toContain('Invitacion a un grupo');
      expect(text).toContain('Nuevo desafio');
    },
  );

  it.each(['ADMIN', 'GESTOR'])(
    'shows a %s, who has no chat panel, no chat notice at all',
    async () => {
      http.items = [...chatNotices(), notification('other')];
      await create();
      TestBed.inject(ChatPanelStateService).setAvailable(false);
      await clickTrigger();

      const text = panel().textContent ?? '';
      expect(text).not.toContain('Aviso de mensaje');
      expect(text).not.toContain('Aviso de mencion');
      expect(text).not.toContain('Solicitud de mensaje');
      expect(text).not.toContain('Invitacion a un grupo');
      expect(text).toContain('Nuevo desafio');
    },
  );

  it('follows the target url the backend stored for a market notification', async () => {
    http.items = [marketNotification('market-1')];
    await create();
    await clickTrigger();

    const item = panel().querySelector('.bell-item');
    if (!(item instanceof HTMLButtonElement)) {
      throw new Error('Notification item was not rendered');
    }
    item.click();
    fixture.detectChanges();

    expect(navigated).toEqual(['/courses/course-101/trades/offer-123']);
    const service = TestBed.inject(NotificationsService);
    expect(service.notifications()).toEqual([]);
    expect(service.isPanelOpen()).toBe(false);
  });

  it('lists unread notices with a dot and a screen-reader label, and never a read one', async () => {
    http.items = [notification('n1'), { ...notification('n2'), title: 'Ya leido', isRead: true }];
    await create();
    await clickTrigger();

    const items = [...panel().querySelectorAll('.bell-item')];
    expect(items.length).toBe(1);
    expect(items[0]?.classList.contains('bell-item-unread')).toBe(true);
    expect(items[0]?.querySelector('.bell-dot')).not.toBeNull();
    expect(items[0]?.textContent).toContain('No leída');
    expect(panel().textContent).not.toContain('Ya leido');
  });

  it('has no "unread" checkbox: the bell only lists unread notices', async () => {
    await create();
    await clickTrigger();

    expect(panel().querySelector('generic-checkbox')).toBeNull();
  });

  it('takes a notice out of the list when it is opened, then says you are up to date', async () => {
    http.items = [notification('n1'), { ...notification('n2'), title: 'Segundo aviso' }];
    await create();
    await clickTrigger();

    // The server no longer lists a notice once it is read.
    http.items = [{ ...notification('n2'), title: 'Segundo aviso' }];
    panel().querySelector<HTMLButtonElement>('.bell-item')?.click();
    fixture.detectChanges();
    expect(
      TestBed.inject(NotificationsService)
        .notifications()
        .map(item => item.id),
    ).toEqual(['n2']);
    await clickTrigger();

    expect(panel().querySelectorAll('.bell-item').length).toBe(1);
    expect(panel().textContent).toContain('Segundo aviso');

    http.items = [];
    panel().querySelector<HTMLButtonElement>('.bell-item')?.click();
    fixture.detectChanges();
    await clickTrigger();

    expect(panel().querySelector('.bell-item')).toBeNull();
    expect(panel().querySelector('.bell-caught-up')?.textContent).toContain(
      'Estás al día con tus notificaciones',
    );
  });

  it('empties the list on "mark all as read" and shows the up-to-date message', async () => {
    http.items = [notification('n1'), notification('n2')];
    await create();
    await clickTrigger();

    const markAll = [...panel().querySelectorAll<HTMLButtonElement>('button')].find(button =>
      button.textContent?.includes('Marcar todo como leído'),
    );
    markAll?.click();
    fixture.detectChanges();

    expect(http.posts).toContain('/api/notifications/read-all');
    expect(panel().querySelector('.bell-item')).toBeNull();
    expect(panel().querySelector('.bell-caught-up')?.textContent).toContain(
      'Estás al día con tus notificaciones',
    );
  });

  it('loads the categories when the panel opens and names each item by its category', async () => {
    http.categories = {
      categories: [{ code: 'CHAT', defaultLabel: 'Chat', sortOrder: 30, total: 1, unread: 1 }],
    };
    http.items = [{ ...notification('n1'), category: 'CHAT' }];
    await create();
    await clickTrigger();

    expect(http.gets).toContain('/api/notifications/categories');
    const item = panel().querySelector('.bell-item');
    expect(item?.textContent).toContain('Mensajes');
    expect(item?.querySelector('app-notification-icon .tile')?.getAttribute('data-tone')).toBe(
      'info',
    );
  });

  it.each([
    {
      type: 'COMMUNITY_CONTENT_MODERATED',
      params: { action: 'UNLOCK' },
      icon: 'chat',
      tone: 'info',
    },
    { type: 'COMMUNITY_REPORT_CREATED', params: null, icon: 'chat', tone: 'danger' },
    { type: 'COMMUNITY_REPORT_REVIEWED', params: null, icon: 'chat', tone: 'info' },
    {
      type: 'COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED',
      params: null,
      icon: 'check',
      tone: 'success',
    },
    { type: undefined, params: null, icon: 'users', tone: 'info' },
  ])('renders community notice $type with its visual', async ({ type, params, icon, tone }) => {
    const item = {
      ...notification('community-1'),
      category: 'COMUNIDAD',
      title: 'Aviso de comunidad',
      body: 'Hay novedades en comunidad.',
      notificationType: type,
      params,
    };
    http.items = [item];
    await create();
    await clickTrigger();

    const element = panel().querySelector('app-notification-icon');
    if (!element) throw new Error('Notification icon was not rendered');
    const debug = getDebugNode(element) as DebugElement | null;
    if (!debug) throw new Error('Notification icon debug node was not found');
    const child = debug.injector.get(NotificationIconComponent);
    const drawing = debug.query(By.directive(GenericIcon)).componentInstance as GenericIcon;
    expect(child.notificationType()).toBe(type);
    expect(child.params()).toEqual(params);
    expect(drawing.name()).toBe(icon);
    expect(element.querySelector('.tile')?.getAttribute('data-tone')).toBe(tone);
    expect(element.querySelector('.tile')?.getAttribute('aria-hidden')).toBe('true');
    expect(panel().textContent).toContain(item.title);
  });

  it('reloads the panel with the filters picked in it', async () => {
    await create();
    await clickTrigger();

    fixture.componentInstance.applyFilters({
      categories: ['CHAT'],
      unreadOnly: true,
      from: null,
      to: null,
      q: '',
    });
    fixture.detectChanges();

    expect(http.params.at(-1)).toEqual({
      page: 0,
      size: 10,
      categories: ['CHAT'],
      unreadOnly: true,
    });
  });

  it('says a category tab has nothing unread, and clears back to every unread notice', async () => {
    await create();
    await clickTrigger();
    fixture.componentInstance.applyFilters({
      ...EMPTY_NOTIFICATION_FILTERS,
      categories: ['MARKET'],
    });
    fixture.detectChanges();

    const message = panel().querySelector('.bell-caught-up');
    expect(message?.textContent).toContain('No tenés avisos sin leer en esta categoría.');
    expect(message?.textContent).not.toContain('Estás al día');
    expect(panel().textContent).not.toContain('Limpiar filtros');
    fixture.componentInstance.clearFilters();
    fixture.detectChanges();

    expect(http.params.at(-1)).toEqual({ page: 0, size: 10, unreadOnly: true });
  });

  it('shows a failed load as a danger callout with a retry', async () => {
    http.failList = true;
    await create();
    await clickTrigger();

    const callout = panel().querySelector('generic-callout');
    expect(callout?.textContent).toContain('No se pudieron cargar las notificaciones.');
    const listCalls = (): number =>
      http.gets.filter(endpoint => endpoint === '/api/notifications').length;
    const before = listCalls();

    http.failList = false;
    callout?.querySelector<HTMLButtonElement>('generic-button[action] button')?.click();
    fixture.detectChanges();

    expect(listCalls()).toBe(before + 1);
    expect(panel().querySelector('generic-callout')).toBeNull();
  });

  it('clamps the title and body of each item to two lines', async () => {
    http.items = [notification('n1')];
    await create();
    await clickTrigger();

    const item = panel().querySelector('.bell-item');
    expect(item?.querySelector('.bell-item-title')?.classList).toContain('bell-clamp');
    expect(item?.querySelector('.bell-item-body')?.classList).toContain('bell-clamp');
  });

  it('shows the full text over the list while the pointer is on a clamped item', async () => {
    const long = 'Completaste un desafío. Revisá tu resultado en la plataforma. '.repeat(4);
    http.items = [{ ...notification('n1'), body: long }];
    await create();
    await clickTrigger();
    const item = panel().querySelector<HTMLElement>('.bell-item');
    if (!item) throw new Error('Notification item was not rendered');
    clampText(item);

    item.dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();

    const peek = panel().querySelector('.bell-peek');
    expect(peek?.getAttribute('aria-hidden')).toBe('true');
    expect(peek?.querySelector('.bell-item-body')?.classList).not.toContain('bell-clamp');
    expect(peek?.textContent).toContain(long.trim());

    item.dispatchEvent(new MouseEvent('mouseleave'));
    fixture.detectChanges();

    expect(panel().querySelector('.bell-peek')).toBeNull();
  });

  it('shows no full card for an item whose text fits', async () => {
    http.items = [notification('n1')];
    await create();
    await clickTrigger();
    const item = panel().querySelector<HTMLElement>('.bell-item');

    item?.dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();

    expect(panel().querySelector('.bell-peek')).toBeNull();
  });

  it('opens the full history from the panel', async () => {
    await create();
    await clickTrigger();

    const seeAll = [...panel().querySelectorAll('generic-button')].find(element =>
      element.textContent?.includes('Ver todo en pantalla completa'),
    );
    (seeAll as HTMLElement).click();
    fixture.detectChanges();

    expect(navigated).toEqual(['/notifications']);
    expect(TestBed.inject(NotificationsService).isPanelOpen()).toBe(false);
  });

  it('opens the channel settings of the history page from the settings button', async () => {
    await create();
    await clickTrigger();

    panel()
      .querySelector<HTMLButtonElement>('button[aria-label="Configuración de canales"]')
      ?.click();
    fixture.detectChanges();

    expect(navigatedCommands[0]).toEqual({
      commands: ['/notifications'],
      extras: { queryParams: { tab: 'channels' } },
    });
    expect(TestBed.inject(NotificationsService).isPanelOpen()).toBe(false);
  });

  it('keeps invitation navigation within the active organization namespace', async () => {
    await create();
    fixture.componentRef.setInput('routePrefix', '/o/utn');
    fixture.detectChanges();

    fixture.componentInstance.openInvitations();

    expect(navigatedCommands[0]).toEqual({
      commands: ['/o/utn/notifications'],
      extras: { queryParams: { tab: 'invitations' } },
    });
  });

  it('renders no direct action for a legacy actionable notification', async () => {
    // notifications-service dropped `POST /{id}/execute-action` on develop: an old row still
    // flagged as actionable must not offer a button that can only answer 404.
    http.items = [actionableNotification('act-1')];
    await create();
    await clickTrigger();

    expect(panel().querySelector('.bell-item-actions')).toBeNull();
    expect(panel().textContent).not.toContain('Confirmar asistencia');
    expect(http.posts.some(endpoint => endpoint.endsWith('/execute-action'))).toBe(false);
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** The kit popover trigger, which carries the bell icon and the unread badge. */
  function bellTrigger(): HTMLButtonElement {
    const trigger = host().querySelector('generic-popover button.tpi-popover-trigger');
    if (!(trigger instanceof HTMLButtonElement)) {
      throw new Error('Bell trigger was not rendered');
    }
    return trigger;
  }

  /** The panel content, rendered by the popover in the CDK overlay outside the host. */
  function panel(): HTMLElement {
    const element = document.querySelector<HTMLElement>('.bell-panel');
    if (!element) {
      throw new Error('Bell panel is not open');
    }
    return element;
  }

  /** jsdom lays nothing out, so a clamped text is faked by a content taller than its box. */
  function clampText(item: HTMLElement): void {
    for (const text of item.querySelectorAll('.bell-clamp')) {
      Object.defineProperty(text, 'scrollHeight', { configurable: true, value: 80 });
      Object.defineProperty(text, 'clientHeight', { configurable: true, value: 40 });
    }
  }

  async function clickTrigger(): Promise<void> {
    bellTrigger().click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }
});

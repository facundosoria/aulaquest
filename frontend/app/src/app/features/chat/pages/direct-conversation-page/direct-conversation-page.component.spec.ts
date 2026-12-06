import '@angular/compiler';
import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { fakeHttpResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { ChatChannelStateService } from '../../data-access/chat-channel-state.service';
import { ChatStompService } from '../../data-access/chat-stomp.service';
import {
  ChannelMessagePage,
  ChannelMuteState,
  Conversation,
  LocalChatMessage,
} from '../../data-access/chat.models';
import { ChatBlockService } from '../../data-access/chat-block.service';
import { ChatPanelDataService } from '../../data-access/chat-panel-data.service';
import { ChatService } from '../../data-access/chat.service';
import type { PresenceStatus } from '../../data-access/presence.models';
import { PresenceService } from '../../data-access/presence.service';
import { ChatBlockConfirmComponent } from '../../ui/chat-block-confirm/chat-block-confirm.component';
import { ChatClearConfirmComponent } from '../../ui/chat-clear-confirm/chat-clear-confirm.component';
import { DirectConversationViewComponent } from '../../ui/direct-conversation-view/direct-conversation-view.component';
import { DirectConversationPageComponent } from './direct-conversation-page.component';

const ROOM_ID = 'conv-1';

function room(muted: boolean): Conversation {
  return {
    id: ROOM_ID,
    kind: 'STUDENT_TEACHER',
    courseId: 'course-1',
    access: 'OPEN',
    canWrite: true,
    archive: {
      archiveEffect: 'NONE',
      aiInteractionsPreserved: false,
      pendingModerationKept: false,
    },
    memberIds: ['student-1', 'teacher-1'],
    muted,
  };
}

class MockChatService {
  /** Like `httpResource`, `value()` throws while `error()` is set. */
  readonly accessRef = fakeHttpResource<Conversation | undefined>(room(false));
  readonly accessValue = this.accessRef.value;
  readonly historyRef = fakeHttpResource<ChannelMessagePage | undefined>({
    messages: [],
    nextCursor: null,
  });
  readonly historyValue = this.historyRef.value;
  readonly conversationRows = signal<readonly Conversation[]>([]);
  readonly conversations = {
    value: this.conversationRows.asReadonly(),
    hasValue: (): boolean => true,
    reload: vi.fn(),
  };
  readonly rooms = { reload: vi.fn() };
  readonly inviteToFriendGroup = vi.fn((): Observable<Conversation> => of(room(false)));
  readonly leaveFriendGroup = vi.fn((): Observable<void> => of(undefined));
  readonly mutedCalls: { channelId: string; muted: boolean }[] = [];
  readonly reload = vi.fn();
  readonly clearRoom = vi.fn((): Observable<void> => of(undefined));
  muteHandler: (channelId: string, muted: boolean) => Observable<ChannelMuteState> = (
    channelId,
    muted,
  ): Observable<ChannelMuteState> => of({ channelId, muted });

  access(): HttpResourceRef<Conversation | undefined> {
    return { ...this.accessRef, reload: this.reload } as unknown as HttpResourceRef<
      Conversation | undefined
    >;
  }

  history(): HttpResourceRef<ChannelMessagePage | undefined> {
    return { ...this.historyRef, reload: this.reload } as unknown as HttpResourceRef<
      ChannelMessagePage | undefined
    >;
  }

  setMuted(channelId: string, muted: boolean): Observable<ChannelMuteState> {
    this.mutedCalls.push({ channelId, muted });
    return this.muteHandler(channelId, muted);
  }
}

class MockAuthService {
  readonly currentUser = signal<{ id: string; role: string } | null>({
    id: 'student-1',
    role: 'STUDENT',
  });
}

class MockChatChannelStateService {
  readonly messages = signal<readonly LocalChatMessage[]>([]);
  readonly reportedMessageIds = signal<ReadonlySet<string>>(new Set());
  readonly clearedReportIds = signal<ReadonlySet<string>>(new Set());
  readonly pendingCount = signal(0);
  readonly readState = signal(null);
  readonly typingUserIds = signal<readonly string[]>([]);
  readonly replyTarget = signal<LocalChatMessage | null>(null);
  initializeChannel = vi.fn();
  leaveChannel = vi.fn();
  seedDelivered = vi.fn();
  sendMessage = vi.fn();
  startReply = vi.fn();
  cancelReply = vi.fn();
  clearLocalMessages = vi.fn();
  notifyTyping = vi.fn();
  upsertAudio = vi.fn();
}

class MockChatStompService {
  readonly errors = new Subject<string>();

  subscribe<T>(destination: string): Observable<T> {
    if (destination === '/user/queue/errors') {
      return this.errors.asObservable() as unknown as Observable<T>;
    }
    return of();
  }
}

class MockToastService {
  readonly error = vi.fn();
  readonly success = vi.fn();
}

/** Blocks of the viewer, kept in memory like the real service after its first read. */
class MockChatBlockService {
  readonly blockedIds = signal<ReadonlySet<string>>(new Set());
  readonly load = vi.fn();
  readonly block = vi.fn((userId: string): Observable<void> => {
    this.blockedIds.set(new Set([userId]));
    return of(undefined);
  });
  readonly unblock = vi.fn((): Observable<void> => {
    this.blockedIds.set(new Set());
    return of(undefined);
  });

  isBlocked(userId: string | null | undefined): boolean {
    return userId ? this.blockedIds().has(userId) : false;
  }

  isPending(): boolean {
    return false;
  }
}

class MockChatPanelDataService {
  readonly refreshUnread = vi.fn();
  readonly requestStatus = signal<'PENDING' | 'DECLINED' | null>(null);
  readonly sentRequestStatus = vi.fn(() => this.requestStatus());
  readonly allPeople = vi.fn(() => [
    { userId: 'student-2', name: 'Bea', role: 'STUDENT', courseTag: 'PIV' },
    { userId: 'student-9', name: 'Ciro', role: 'STUDENT', courseTag: 'PIV' },
    { userId: 'admin-1', name: 'Ada', role: 'ADMIN', courseTag: null },
  ]);
}

/** Presence the page reads, with no HTTP and no polling behind it. */
class MockPresenceService {
  readonly presenceState = signal<ReadonlyMap<string, PresenceStatus>>(new Map());
  readonly presence = this.presenceState.asReadonly();
  readonly watchUsers = vi.fn();
  readonly watchChannel = vi.fn();

  statusOf(userId: string | null | undefined): PresenceStatus {
    return (userId ? this.presenceState().get(userId) : undefined) ?? 'UNKNOWN';
  }
}

describe('DirectConversationPageComponent', () => {
  let fixture: ComponentFixture<DirectConversationPageComponent>;
  let chatService: MockChatService;
  let toast: MockToastService;
  let auth: MockAuthService;
  let presence: MockPresenceService;
  let channelState: MockChatChannelStateService;
  let stomp: MockChatStompService;
  let panelData: MockChatPanelDataService;
  let blocks: MockChatBlockService;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    chatService = new MockChatService();
    toast = new MockToastService();
    auth = new MockAuthService();
    presence = new MockPresenceService();
    channelState = new MockChatChannelStateService();
    stomp = new MockChatStompService();
    panelData = new MockChatPanelDataService();
    blocks = new MockChatBlockService();

    await TestBed.configureTestingModule({
      imports: [DirectConversationPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              paramMap: {
                get: (key: string): string | null => (key === 'conversationId' ? ROOM_ID : null),
              },
            },
            paramMap: of({
              get: (key: string): string | null => (key === 'conversationId' ? ROOM_ID : null),
            }),
          },
        },
        { provide: ChatService, useValue: chatService },
        { provide: AuthService, useValue: auth },
        { provide: PresenceService, useValue: presence },
        { provide: ChatChannelStateService, useValue: channelState },
        { provide: ChatStompService, useValue: stomp },
        { provide: ToastService, useValue: toast },
        { provide: ChatPanelDataService, useValue: panelData },
        { provide: ChatBlockService, useValue: blocks },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(DirectConversationPageComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  function muteButton(): HTMLButtonElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'app-chat-mute-toggle button.chat-mute',
    );
  }

  it('shows the load error, not a frozen view, when the access of the room fails', () => {
    chatService.accessRef.error.set(new Error('access down'));
    fixture.detectChanges();

    const callout = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');
    expect(callout?.textContent).toContain('No se pudo cargar la conversación.');
    expect(fixture.componentInstance.readOnly()).toBe(false);
  });

  it('shows the load error when the history of the room fails', () => {
    chatService.historyRef.error.set(new Error('history down'));
    fixture.detectChanges();

    const callout = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');
    expect(callout?.textContent).toContain('No se pudo cargar la conversación.');
  });

  it('leaves the channel when the view goes away, so the server stops counting it as open', () => {
    expect(channelState.leaveChannel).not.toHaveBeenCalled();

    fixture.destroy();

    expect(channelState.leaveChannel).toHaveBeenCalledWith(ROOM_ID);
  });

  it('closes the composer and says why while the request of the caller waits for an answer', () => {
    panelData.requestStatus.set('PENDING');
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector<HTMLInputElement>('.conversation__composer input')?.disabled).toBe(
      true,
    );
    expect(element.textContent).toContain('Solicitud pendiente');
    expect(panelData.sentRequestStatus).toHaveBeenCalledWith(ROOM_ID);
  });

  it('closes the composer and says the person declined the request', () => {
    panelData.requestStatus.set('DECLINED');
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector<HTMLInputElement>('.conversation__composer input')?.disabled).toBe(
      true,
    );
    expect(element.textContent).toContain('La persona rechazó tu solicitud');
  });

  it('shows the mute control with the state the access answer carries', () => {
    chatService.accessValue.set(room(true));
    fixture.detectChanges();

    expect(muteButton()?.getAttribute('aria-pressed')).toBe('true');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-chat-mute-toggle [role="status"]')
        ?.textContent,
    ).toContain('Chat silenciado');
  });

  it('silences the conversation and shows it without reloading anything', () => {
    muteButton()?.click();
    fixture.detectChanges();

    expect(chatService.mutedCalls).toEqual([{ channelId: ROOM_ID, muted: true }]);
    expect(muteButton()?.getAttribute('aria-pressed')).toBe('true');
    expect(chatService.reload).not.toHaveBeenCalled();
  });

  it('asks for the alerts back when the room is already silenced', () => {
    chatService.accessValue.set(room(true));
    fixture.detectChanges();

    muteButton()?.click();
    fixture.detectChanges();

    expect(chatService.mutedCalls).toEqual([{ channelId: ROOM_ID, muted: false }]);
    expect(muteButton()?.getAttribute('aria-pressed')).toBe('false');
  });

  it('tells the person when the change fails and puts the control back', () => {
    const inFlight = new Subject<ChannelMuteState>();
    chatService.muteHandler = (): Observable<ChannelMuteState> => inFlight.asObservable();

    muteButton()?.click();
    fixture.detectChanges();
    expect(muteButton()?.getAttribute('aria-pressed')).toBe('true');

    inFlight.error(new Error('nope'));
    fixture.detectChanges();

    expect(toast.error).toHaveBeenCalledWith(
      'No se pudo cambiar el silencio del chat. Intentá de nuevo.',
    );
    expect(muteButton()?.getAttribute('aria-pressed')).toBe('false');
  });

  describe('report availability', () => {
    function reportableFor(kind: Conversation['kind']): boolean {
      chatService.accessValue.set({ ...room(false), kind });
      fixture.detectChanges();
      return fixture.componentInstance.reportable();
    }

    function viewReportable(): boolean {
      const view = fixture.debugElement.query(By.directive(DirectConversationViewComponent))
        .componentInstance as DirectConversationViewComponent;
      return view.reportable();
    }

    it.each(['STUDENT_TEACHER', 'GROUP'] as const)(
      'lets the messages of a %s room be reported',
      kind => {
        expect(reportableFor(kind)).toBe(true);
        expect(viewReportable()).toBe(true);
      },
    );

    it.each(['STUDENT_PAIR', 'DIRECT', 'FRIEND_GROUP', 'STAFF', 'ADMIN_DIRECT'] as const)(
      'does not let the messages of a %s room be reported',
      kind => {
        expect(reportableFor(kind)).toBe(false);
        expect(viewReportable()).toBe(false);
      },
    );

    it('does not let a friend group be reported, even when it is known only by its title', () => {
      chatService.accessValue.set(undefined);
      fixture.componentRef.setInput('groupTitle', 'Estudio');
      fixture.detectChanges();

      expect(fixture.componentInstance.reportable()).toBe(false);
    });

    it('does not let messages be reported while the access of the room is unavailable', () => {
      chatService.accessRef.error.set(new Error('access down'));
      fixture.detectChanges();

      expect(fixture.componentInstance.reportable()).toBe(false);
    });
  });

  describe('friend group (HU-06)', () => {
    beforeEach(() => {
      chatService.accessValue.set({
        ...room(false),
        kind: 'FRIEND_GROUP',
        courseId: null,
        memberIds: ['student-1', 'student-2', 'student-3'],
      });
      fixture.componentRef.setInput('groupTitle', 'Estudio');
      fixture.detectChanges();
    });

    it('is titled with the group name and has no single counterpart', () => {
      const view = fixture.nativeElement as HTMLElement;

      expect(view.querySelector('.conversation__title')?.textContent).toContain('Estudio');
      expect(fixture.componentInstance.peerId()).toBeNull();
    });

    it('offers no block, since a block applies only to 1:1 chats', () => {
      expect(fixture.componentInstance.blockable()).toBe(false);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('button.conversation__block'),
      ).toBeNull();
    });

    it('offers inviting more people, with the members unavailable and no admins or self', () => {
      (fixture.nativeElement as HTMLElement)
        .querySelector<HTMLButtonElement>('button.conversation__invite')
        ?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.invitingOpen()).toBe(true);
      expect(fixture.componentInstance.inviteCandidates().map(person => person.userId)).toEqual([
        'student-2',
        'student-9',
      ]);
      expect([...fixture.componentInstance.memberIds()]).toContain('student-2');
    });

    it('invites the people chosen and closes the picker', () => {
      fixture.componentInstance.openInvite();
      fixture.componentInstance.inviteSelection.set(new Set(['student-9']));

      fixture.componentInstance.sendInvites();

      expect(chatService.inviteToFriendGroup).toHaveBeenCalledWith(ROOM_ID, ['student-9']);
      expect(fixture.componentInstance.invitingOpen()).toBe(false);
      expect(toast.success).toHaveBeenCalledWith('Invitamos a 1 personas');
    });

    it('keeps the picker open and says why when a block stops the invitation', () => {
      chatService.inviteToFriendGroup.mockReturnValueOnce(
        throwError(
          () =>
            new ApiError(
              {
                type: 'about:blank',
                title: 'Forbidden',
                status: 403,
                detail: '',
                instance: '',
                requestId: 'r-1',
              },
              'access-denied',
            ),
        ),
      );
      fixture.componentInstance.openInvite();
      fixture.componentInstance.inviteSelection.set(new Set(['student-9']));

      fixture.componentInstance.sendInvites();

      expect(fixture.componentInstance.invitingOpen()).toBe(true);
      expect(fixture.componentInstance.inviteError()).toBe(
        'No podés invitar a alguien con quien hay un bloqueo.',
      );
    });

    it('leaves the group after confirming and reloads the rooms', () => {
      fixture.componentInstance.leaveGroup();

      expect(chatService.leaveFriendGroup).toHaveBeenCalledWith(ROOM_ID);
      expect(chatService.conversations.reload).toHaveBeenCalled();
      expect(chatService.rooms.reload).toHaveBeenCalled();
      expect(toast.success).toHaveBeenCalledWith('Saliste de Estudio');
    });
  });

  describe('block (HU-13)', () => {
    const pairRoom = (): Conversation => ({
      ...room(false),
      kind: 'STUDENT_PAIR',
      memberIds: ['student-1', 'student-2'],
    });
    const view = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const blockButton = (): HTMLButtonElement | null =>
      view().querySelector<HTMLButtonElement>('button.conversation__block');
    const composerInput = (): HTMLInputElement | null =>
      view().querySelector<HTMLInputElement>('.conversation__composer input');

    it('reads the blocks of the viewer when the conversation opens', () => {
      expect(blocks.load).toHaveBeenCalled();
    });

    it('does not offer to block a teacher', () => {
      expect(blockButton()).toBeNull();
    });

    it('asks before blocking a classmate and does not block on the first click', () => {
      chatService.accessValue.set(pairRoom());
      fixture.detectChanges();

      blockButton()?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.confirmingBlock()).toBe(true);
      expect(blocks.block).not.toHaveBeenCalled();
    });

    it('blocks the classmate once confirmed and closes the composer', () => {
      chatService.accessValue.set(pairRoom());
      fixture.detectChanges();

      const confirm = fixture.debugElement.query(By.directive(ChatBlockConfirmComponent))
        .componentInstance as ChatBlockConfirmComponent;
      confirm.confirmed.emit();
      fixture.detectChanges();

      expect(blocks.block).toHaveBeenCalledWith('student-2');
      expect(toast.success).toHaveBeenCalledWith('Bloqueaste a esta persona');
      expect(fixture.componentInstance.blockState()).toBe('BY_ME');
      expect(composerInput()?.disabled).toBe(true);
      expect(blockButton()).toBeNull();
    });

    it('lifts the block from the notice', () => {
      blocks.blockedIds.set(new Set(['student-2']));
      chatService.accessValue.set(pairRoom());
      fixture.detectChanges();

      view()
        .querySelector<HTMLButtonElement>(
          '.conversation__unblock button, button.conversation__unblock',
        )
        ?.click();
      fixture.detectChanges();

      expect(blocks.unblock).toHaveBeenCalledWith('student-2');
      expect(fixture.componentInstance.blockState()).toBe('NONE');
    });

    it('closes the composer when the other person blocked the viewer', () => {
      chatService.accessValue.set(pairRoom());
      fixture.detectChanges();

      stomp.errors.next('403 PEER_BLOCKED');
      fixture.detectChanges();

      expect(fixture.componentInstance.blockState()).toBe('BY_PEER');
      expect(view().textContent).toContain('No podés enviar mensajes en esta conversación.');
      expect(composerInput()?.disabled).toBe(true);
    });

    it('reports a failed block and keeps the chat open', () => {
      blocks.block.mockReturnValueOnce(throwError(() => new Error('nope')));
      chatService.accessValue.set(pairRoom());
      fixture.detectChanges();

      fixture.componentInstance.blockPeer();
      fixture.detectChanges();

      expect(toast.error).toHaveBeenCalledWith(
        'No se pudo bloquear a esta persona. Intentá de nuevo.',
      );
      expect(fixture.componentInstance.blockState()).toBe('NONE');
    });
  });

  describe('clear chat', () => {
    const clearButton = (): HTMLButtonElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        'button.conversation__clear',
      );
    const confirmClear = (): void => {
      const confirm = fixture.debugElement.query(By.directive(ChatClearConfirmComponent))
        .componentInstance as ChatClearConfirmComponent;
      confirm.confirmed.emit();
      fixture.detectChanges();
    };

    it('asks before clearing and does not call the server on the first click', () => {
      clearButton()?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.confirmingClear()).toBe(true);
      expect(chatService.clearRoom).not.toHaveBeenCalled();
    });

    it('clears the room, empties the thread, reloads the history and the unread count', () => {
      clearButton()?.click();
      fixture.detectChanges();
      chatService.reload.mockClear();

      confirmClear();

      expect(chatService.clearRoom).toHaveBeenCalledWith(ROOM_ID);
      expect(channelState.clearLocalMessages).toHaveBeenCalled();
      expect(chatService.reload).toHaveBeenCalled();
      expect(panelData.refreshUnread).toHaveBeenCalled();
      expect(toast.success).toHaveBeenCalledWith('Vaciaste el chat');
      expect(fixture.componentInstance.clearing()).toBe(false);
    });

    it('keeps the thread and tells the person when the clear fails', () => {
      chatService.clearRoom.mockReturnValueOnce(throwError(() => new Error('nope')));

      confirmClear();

      expect(channelState.clearLocalMessages).not.toHaveBeenCalled();
      expect(panelData.refreshUnread).not.toHaveBeenCalled();
      expect(toast.error).toHaveBeenCalledWith('No se pudo vaciar el chat. Intentá de nuevo.');
      expect(fixture.componentInstance.clearing()).toBe(false);
    });
  });

  // ── Presence of the counterpart (HU3/18 T07) ───────────────────────────────

  describe('peer presence', () => {
    function presenceLabel(): string | null {
      return (
        (fixture.nativeElement as HTMLElement)
          .querySelector('.conversation__header app-presence-dot .presence-label')
          ?.textContent?.trim() ?? null
      );
    }

    it('asks for the presence of the other member, not of the viewer', () => {
      expect(presence.watchUsers).toHaveBeenCalledWith('direct-conversation', ['teacher-1']);
    });

    it('shows the presence of the other member', () => {
      presence.presenceState.set(new Map<string, PresenceStatus>([['teacher-1', 'ONLINE']]));
      fixture.detectChanges();

      expect(presenceLabel()).toBe('En línea');
    });

    it('asks for nobody when the session id is unknown', () => {
      // Without a signed-in id the two members cannot be told apart. Picking the
      // first one would ask for the viewer's own presence about half the time
      // and show it as the other person's.
      presence.watchUsers.mockClear();
      auth.currentUser.set(null);
      fixture.detectChanges();

      expect(presence.watchUsers).toHaveBeenCalledWith('direct-conversation', []);
    });

    it('shows no indicator when the session id is unknown', () => {
      presence.presenceState.set(
        new Map<string, PresenceStatus>([
          ['teacher-1', 'ONLINE'],
          ['student-1', 'ONLINE'],
        ]),
      );
      auth.currentUser.set(null);
      fixture.detectChanges();

      expect(presenceLabel()).toBeNull();
    });
  });

  describe('reply (HU3/22)', () => {
    const SERVER_ID = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';
    const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const line = (overrides: Partial<LocalChatMessage> = {}): LocalChatMessage => ({
      id: SERVER_ID,
      clientMessageId: SERVER_ID,
      channelId: 'conv-1',
      authorId: 'teacher-1',
      text: 'Buenas tardes',
      status: 'DELIVERED',
      from: 'them',
      createdAt: '2026-10-19T12:00:00Z',
      ...overrides,
    });

    it('draws the quote of a line that answers another, naming the viewer as Vos', () => {
      channelState.messages.set([
        line({
          id: '4f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a31',
          replyTo: {
            messageId: SERVER_ID,
            type: 'QUOTE',
            authorId: 'student-1',
            content: 'mi pregunta',
            available: true,
          },
        }),
      ]);
      fixture.detectChanges();

      const quote = element().querySelector('.message__quote');
      expect(quote?.querySelector('.message__quote-name')?.textContent?.trim()).toBe('Vos');
      expect(quote?.textContent).toContain('mi pregunta');
    });

    it('says the original is not available when the server could not show it', () => {
      channelState.messages.set([
        line({
          replyTo: {
            messageId: '4f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a31',
            type: 'QUOTE',
            authorId: null,
            content: null,
            available: false,
          },
        }),
      ]);
      fixture.detectChanges();

      expect(element().querySelector('.message__quote')?.textContent).toContain(
        'Mensaje no disponible',
      );
    });

    it('starts the reply of the message the person picked in its menu', () => {
      channelState.messages.set([line()]);
      fixture.detectChanges();

      element().querySelector<HTMLButtonElement>('.message__actions button')?.click();
      fixture.detectChanges();
      document.querySelector<HTMLButtonElement>('.message-menu__item')?.click();

      expect(channelState.startReply).toHaveBeenCalledWith(SERVER_ID);
    });

    it('shows whom the next message answers above the text field', () => {
      channelState.replyTarget.set(
        line({ authorId: 'student-1', from: 'me', text: 'mi pregunta' }),
      );
      fixture.detectChanges();

      const bar = element().querySelector('app-chat-reply-bar');
      expect(bar?.textContent).toContain('Respondiendo a Vos');
      expect(bar?.textContent).toContain('mi pregunta');
    });

    it('gives the reply up from the bar', () => {
      channelState.replyTarget.set(line());
      fixture.detectChanges();

      element().querySelector<HTMLButtonElement>('app-chat-reply-bar button')?.click();

      expect(channelState.cancelReply).toHaveBeenCalled();
    });

    it('tells the person the original is gone when the broker refuses the parent', () => {
      stomp.errors.next('422 REPLY_PARENT_NOT_FOUND');
      fixture.detectChanges();

      expect(element().textContent).toContain('ya no está disponible');
    });
  });
});

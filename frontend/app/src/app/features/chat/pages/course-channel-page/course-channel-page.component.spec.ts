import '@angular/compiler';
import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { ActivatedRoute, ParamMap, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject, Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChatChannelStateService } from '../../data-access/chat-channel-state.service';
import { ChatPeopleDirectory } from '../../data-access/chat-people-directory';
import { ChatStompService } from '../../data-access/chat-stomp.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  ChannelMessagePage,
  ChannelMuteState,
  Conversation,
  CourseChannel,
  LocalChatMessage,
} from '../../data-access/chat.models';
import { ChatPanelDataService } from '../../data-access/chat-panel-data.service';
import { ChatService } from '../../data-access/chat.service';
import { ChatClearConfirmComponent } from '../../ui/chat-clear-confirm/chat-clear-confirm.component';
import { CourseChannelPageComponent } from './course-channel-page.component';

class MockChatService {
  readonly channelValue = signal<CourseChannel | undefined>({
    id: 'channel-1',
    courseId: 'course-1',
    type: 'COURSE_GROUP',
    status: 'ACTIVE',
    members: [
      { userId: 'teacher-1', role: 'PROFESSOR' },
      { userId: 'student-1', role: 'STUDENT' },
    ],
  });

  readonly historyValue = signal<ChannelMessagePage | undefined>({
    messages: [
      {
        id: 'm-1',
        authorId: 'teacher-1',
        authorRole: 'PROFESSOR',
        content: 'Buenas tardes',
        createdAt: '2026-10-09T12:00:00Z',
      },
    ],
    nextCursor: null,
  });

  readonly reload = vi.fn();
  readonly clearRoom = vi.fn((): Observable<void> => of(undefined));

  readonly conversationRows = signal<readonly Conversation[]>([]);
  readonly conversations = {
    value: this.conversationRows.asReadonly(),
    hasValue: (): boolean => true,
    error: (): undefined => undefined,
  };
  readonly mutedCalls: { channelId: string; muted: boolean }[] = [];
  muteHandler: (channelId: string, muted: boolean) => Observable<ChannelMuteState> = (
    channelId,
    muted,
  ): Observable<ChannelMuteState> => of({ channelId, muted });

  setMuted(channelId: string, muted: boolean): Observable<ChannelMuteState> {
    this.mutedCalls.push({ channelId, muted });
    return this.muteHandler(channelId, muted);
  }

  readonly channelError = signal<unknown>(null);

  courseChannel(): HttpResourceRef<CourseChannel | undefined> {
    return {
      value: this.channelValue,
      isLoading: signal(false),
      error: this.channelError,
      reload: this.reload,
    } as unknown as HttpResourceRef<CourseChannel | undefined>;
  }

  /** Message the page asked the history around, read when the test needs it. */
  around: () => string | null | undefined = () => null;

  history(
    _channelId: () => string | undefined,
    around: () => string | null | undefined,
  ): HttpResourceRef<ChannelMessagePage | undefined> {
    this.around = around;
    return {
      value: this.historyValue,
      isLoading: signal(false),
      error: signal(null),
      reload: this.reload,
    } as unknown as HttpResourceRef<ChannelMessagePage | undefined>;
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
  readonly pinnedMessages = signal([]);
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
  loadPins = vi.fn();
  setPins = vi.fn();
  notifyTyping = vi.fn();
  upsertPoll = vi.fn();
  upsertAudio = vi.fn();
}

class MockToastService {
  readonly error = vi.fn();
  readonly success = vi.fn();
}

class MockChatPanelDataService {
  readonly refreshUnread = vi.fn();
  readonly courses = vi.fn(() => []);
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

function delivered(id: string, text: string, mentions?: readonly string[]): LocalChatMessage {
  return {
    id,
    clientMessageId: id,
    channelId: 'channel-1',
    authorId: 'teacher-1',
    text,
    status: 'DELIVERED',
    from: 'them',
    createdAt: '2026-10-09T12:00:00Z',
    ...(mentions ? { mentions } : {}),
  };
}

describe('CourseChannelPageComponent', () => {
  let fixture: ComponentFixture<CourseChannelPageComponent>;
  let chatService: MockChatService;
  let channelState: MockChatChannelStateService;
  let stomp: MockChatStompService;
  let toast: MockToastService;
  let panelData: MockChatPanelDataService;
  let queryParams: BehaviorSubject<ParamMap>;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    chatService = new MockChatService();
    channelState = new MockChatChannelStateService();
    stomp = new MockChatStompService();
    toast = new MockToastService();
    panelData = new MockChatPanelDataService();
    queryParams = new BehaviorSubject(convertToParamMap({}));

    await TestBed.configureTestingModule({
      imports: [CourseChannelPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              paramMap: {
                get: (key: string): string | null => (key === 'courseId' ? 'course-1' : null),
              },
            },
            queryParamMap: queryParams.asObservable(),
          },
        },
        { provide: ChatService, useValue: chatService },
        { provide: AuthService, useValue: new MockAuthService() },
        { provide: ChatChannelStateService, useValue: channelState },
        { provide: ChatStompService, useValue: stomp },
        { provide: ToastService, useValue: toast },
        { provide: ChatPanelDataService, useValue: panelData },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(CourseChannelPageComponent);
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

  it('initializes the shared channel state with the resolved channel id', () => {
    expect(channelState.initializeChannel).toHaveBeenCalledWith('channel-1');
  });

  it('leaves the channel when the view goes away, so the server stops counting it as open', () => {
    expect(channelState.leaveChannel).not.toHaveBeenCalled();

    fixture.destroy();

    expect(channelState.leaveChannel).toHaveBeenCalledWith('channel-1');
  });

  it('opens the sala grupal from the GROUP conversation when the channel request fails', () => {
    chatService.channelError.set(new Error('missing'));
    chatService.conversationRows.set([
      {
        id: 'group-room',
        kind: 'GROUP',
        courseId: 'course-1',
        access: 'OPEN',
        canWrite: true,
        archive: {
          archiveEffect: 'NONE',
          aiInteractionsPreserved: false,
          pendingModerationKept: false,
        },
        memberIds: ['student-1', 'teacher-1'],
        muted: false,
      },
    ]);
    fixture.detectChanges();

    expect(channelState.initializeChannel).toHaveBeenCalledWith('group-room');
  });

  it('keeps the professor role when the sala grupal is opened from member ids', () => {
    chatService.channelError.set(new Error('missing'));
    chatService.conversationRows.set([
      {
        id: 'group-room',
        kind: 'GROUP',
        courseId: 'course-1',
        access: 'OPEN',
        canWrite: true,
        archive: {
          archiveEffect: 'NONE',
          aiInteractionsPreserved: false,
          pendingModerationKept: false,
        },
        memberIds: ['student-1', 'teacher-1'],
        members: [
          { userId: 'teacher-1', role: 'PROFESSOR' },
          { userId: 'student-1', role: 'STUDENT' },
        ],
        muted: false,
      },
    ]);
    TestBed.inject(ChatPeopleDirectory).remember([
      { userId: 'teacher-1', name: 'Brenda Gil', role: 'STUDENT' },
      { userId: 'student-1', name: 'Ana Álvarez', role: 'STUDENT' },
    ]);
    channelState.messages.set([
      delivered('m-teacher', 'hola curso'),
      { ...delivered('m-student', 'presente'), authorId: 'student-1' },
    ]);
    fixture.detectChanges();

    expect(fixture.componentInstance.messages().map(message => message.authorRole)).toEqual([
      'PROFESSOR',
      'STUDENT',
    ]);
    expect(fixture.componentInstance.mentionCandidates()).toEqual([
      { userId: 'teacher-1', name: 'Brenda Gil', role: 'PROFESSOR' },
    ]);
  });

  it('seeds the shared state with the REST history', () => {
    expect(channelState.seedDelivered).toHaveBeenCalledWith(expect.any(Array), 'student-1');
  });

  it('renders the course channel view for an active course', () => {
    const view = (fixture.nativeElement as HTMLElement).querySelector('app-course-channel-view');
    expect(view).not.toBeNull();
  });

  describe('mention candidates (HU3/16)', () => {
    beforeEach(() => {
      chatService.channelValue.set({
        id: 'channel-1',
        courseId: 'course-1',
        type: 'COURSE_GROUP',
        status: 'ACTIVE',
        members: [
          { userId: 'teacher-1', role: 'PROFESSOR' },
          { userId: 'student-1', role: 'STUDENT' },
          { userId: 'student-2', role: 'STUDENT' },
          { userId: 'student-3', role: 'STUDENT' },
        ],
      });
      TestBed.inject(ChatPeopleDirectory).remember([
        { userId: 'teacher-1', name: 'Brenda Gil', role: 'PROFESSOR' },
        { userId: 'student-1', name: 'Ana Álvarez', role: 'STUDENT' },
        { userId: 'student-2', name: 'Bruno Pérez', role: 'STUDENT' },
      ]);
    });

    it('offers the named members of an active group, without the author nor the agent', () => {
      expect(fixture.componentInstance.mentionCandidates()).toEqual([
        { userId: 'teacher-1', name: 'Brenda Gil', role: 'PROFESSOR' },
        { userId: 'student-2', name: 'Bruno Pérez', role: 'STUDENT' },
      ]);
    });

    it('offers nobody once the course is read-only', () => {
      chatService.channelValue.update(channel => channel && { ...channel, status: 'READ_ONLY' });

      expect(fixture.componentInstance.mentionCandidates()).toEqual([]);
    });

    it('hands the mentions of the draft to the shared state', () => {
      fixture.componentInstance.send({ text: '@Bruno Pérez mirá', mentions: ['student-2'] });

      expect(channelState.sendMessage).toHaveBeenCalledWith('student-1', '@Bruno Pérez mirá', [
        'student-2',
      ]);
    });

    it('shows the names of the people a line mentions, leaving unknown ones out', () => {
      channelState.messages.set([
        delivered('m-1', '@Bruno Pérez mirá', ['student-2', 'student-3']),
      ]);

      expect(fixture.componentInstance.messages()[0].mentions).toEqual(['Bruno Pérez']);
    });
  });

  describe('the course @agente', () => {
    it('names the agent lines as the agent and keeps their sources', () => {
      channelState.messages.set([
        {
          ...delivered('m-1', 'Una pila es LIFO.'),
          authorId: 'llm-service',
          agent: true,
          citations: [{ documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'LIFO' }],
        },
      ]);

      const [line] = fixture.componentInstance.messages();
      expect(line.agent).toBe(true);
      expect(line.authorRole).toBe('AGENT');
      expect(line.authorName).toBe('Agente');
      expect(line.citations).toEqual([
        { documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'LIFO' },
      ]);
    });
  });

  describe('opening on a mentioned message (HU3/16)', () => {
    const MESSAGE_ID = '9a1c2d3e-4f50-4a6b-8c7d-0e1f2a3b4c5d';

    it('asks the history around the message the panel gives and highlights it', () => {
      fixture.componentRef.setInput('focusMessageId', MESSAGE_ID);
      channelState.messages.set([delivered(MESSAGE_ID, 'hola'), delivered('m-2', 'chau')]);

      expect(chatService.around()).toBe(MESSAGE_ID);
      expect(fixture.componentInstance.showingOlder()).toBe(true);
      expect(fixture.componentInstance.messages().map(message => message.highlighted)).toEqual([
        true,
        false,
      ]);
    });

    it('reads the message from the ?message= of the full-page route', () => {
      queryParams.next(convertToParamMap({ message: MESSAGE_ID }));

      expect(chatService.around()).toBe(MESSAGE_ID);
    });

    it('ignores a malformed message id', () => {
      queryParams.next(convertToParamMap({ message: 'not-an-id' }));

      expect(chatService.around()).toBeNull();
    });

    it('goes back to the newest lines when the person asks for them', () => {
      fixture.componentRef.setInput('focusMessageId', MESSAGE_ID);
      fixture.detectChanges();

      fixture.componentInstance.aroundMessageId.set(null);

      expect(chatService.around()).toBeNull();
      expect(fixture.componentInstance.showingOlder()).toBe(false);
    });
  });

  it('hides the channel from a student while the course is a draft', () => {
    chatService.channelValue.set({
      id: 'channel-1',
      courseId: 'course-1',
      type: 'COURSE_GROUP',
      status: 'DRAFT',
      members: [{ userId: 'student-1', role: 'STUDENT' }],
    });
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('app-course-channel-view')).toBeNull();
    expect(element.querySelector('generic-empty-state')).not.toBeNull();
  });

  it('flips the channel to read-only when the broker reports ROOM_CLOSED', () => {
    stomp.errors.next('422 ROOM_CLOSED');
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector<HTMLInputElement>('.channel__composer input')?.disabled).toBe(
      true,
    );
    expect(element.textContent).toContain('Solo lectura');
  });

  it('shows the mute control with the stored state of the group channel', () => {
    chatService.conversationRows.set([
      {
        id: 'channel-1',
        kind: 'GROUP',
        courseId: 'course-1',
        access: 'OPEN',
        canWrite: true,
        archive: {
          archiveEffect: 'NONE',
          aiInteractionsPreserved: false,
          pendingModerationKept: false,
        },
        memberIds: ['student-1'],
        muted: true,
      },
    ]);
    fixture.detectChanges();

    expect(muteButton()?.getAttribute('aria-pressed')).toBe('true');
  });

  it('silences the group channel and shows it without reloading the channel', () => {
    muteButton()?.click();
    fixture.detectChanges();

    expect(chatService.mutedCalls).toEqual([{ channelId: 'channel-1', muted: true }]);
    expect(muteButton()?.getAttribute('aria-pressed')).toBe('true');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-chat-mute-toggle [role="status"]')
        ?.textContent,
    ).toContain('Chat silenciado');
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

  describe('clear chat', () => {
    const clearButton = (): HTMLButtonElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        'button.channel__clear',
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
      chatService.reload.mockClear();

      confirmClear();

      expect(chatService.clearRoom).toHaveBeenCalledWith('channel-1');
      expect(channelState.clearLocalMessages).toHaveBeenCalled();
      expect(chatService.reload).toHaveBeenCalled();
      expect(panelData.refreshUnread).toHaveBeenCalled();
      expect(toast.success).toHaveBeenCalledWith('Vaciaste el chat');
    });

    it('keeps the thread and tells the person when the clear fails', () => {
      chatService.clearRoom.mockReturnValueOnce(throwError(() => new Error('nope')));

      confirmClear();

      expect(channelState.clearLocalMessages).not.toHaveBeenCalled();
      expect(panelData.refreshUnread).not.toHaveBeenCalled();
      expect(toast.error).toHaveBeenCalledWith('No se pudo vaciar el chat. Intentá de nuevo.');
    });
  });

  it('shows a send error for any other broker rejection', () => {
    stomp.errors.next('429 RATE_LIMITED');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No se pudo enviar el mensaje.',
    );
  });

  describe('reply (HU3/22)', () => {
    const SERVER_ID = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';
    const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const line = (overrides: Partial<LocalChatMessage> = {}): LocalChatMessage => ({
      id: SERVER_ID,
      clientMessageId: SERVER_ID,
      channelId: 'channel-1',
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

    it('quotes an answered line the server sent as unavailable from the loaded history', () => {
      const QUESTION_ID = '4f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a31';
      channelState.messages.set([
        line({ id: QUESTION_ID, authorId: 'student-1', text: '@agente que es Java?' }),
        line({
          agent: true,
          authorId: 'llm-service',
          text: 'Java es un lenguaje orientado a objetos.',
          replyTo: {
            messageId: QUESTION_ID,
            type: 'QUOTE',
            authorId: null,
            content: null,
            available: false,
          },
        }),
      ]);
      fixture.detectChanges();

      const quote = element().querySelector('.message__quote');
      expect(quote?.textContent).toContain('@agente que es Java?');
      expect(quote?.textContent).not.toContain('Mensaje no disponible');
    });

    it('draws no quote on an agent answer whose question is not loaded', () => {
      channelState.messages.set([
        line({
          agent: true,
          authorId: 'llm-service',
          text: 'Hola, ¿de qué tema querés hablar hoy?',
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

      expect(element().querySelector('.message__quote')).toBeNull();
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

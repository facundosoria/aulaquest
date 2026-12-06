import '@angular/compiler';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, Signal, input, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by the test runner
}

import { AuthService } from '../../../../core/auth/auth.service';
import { HttpGenericService } from '../../../../core/http/http-generic.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { Role } from '../../../../core/models/auth.model';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import type { CohortParticipant } from '../../../courses/data-access/cohort-groups.models';
import type { MyCohortSummary } from '../../../courses/data-access/course-cohort.models';
import { CoursesService } from '../../../courses/data-access/courses.service';
import type {
  ChannelMuteState,
  ChatRoom,
  ChatUnreadBreakdown,
  Conversation,
  ConversationOffer,
  CourseChannel,
  CreateMessageRequest,
  GlobalDirectoryPage,
  GlobalDirectoryPerson,
  GroupInvitation,
  MessageRequestOutcome,
  OpenConversationRequest,
} from '../../data-access/chat.models';
import { ChatService } from '../../data-access/chat.service';
import { DIRECTORY_SEARCH_DEBOUNCE_MS } from '../../data-access/chat-directory-search.service';
import { ChatMuteService } from '../../data-access/chat-mute.service';
import { ChatPanelStateService } from '../../data-access/chat-panel-state.service';
import { ChatUnreadPollingService } from '../../data-access/chat-unread-polling.service';
import { EphemeralNote } from '../../data-access/notes.models';
import { NotesSessionService } from '../../data-access/notes-session.service';
import { ChatNotesComponent } from '../chat-notes/chat-notes.component';
import { CourseChannelPageComponent } from '../course-channel-page/course-channel-page.component';
import { DirectConversationPageComponent } from '../direct-conversation-page/direct-conversation-page.component';
import { ChatPanelPageComponent } from './chat-panel-page.component';

/**
 * End-to-end flow of the floating chat panel for a student, in jsdom: the real state, data and
 * polling services and the real panel components talk to each other; only the network edge
 * (courses, chat and the http client) and the two hosted conversation pages are replaced.
 */

const ARCHIVE = {
  archiveEffect: 'NONE',
  aiInteractionsPreserved: false,
  pendingModerationKept: false,
} as const;

@Component({
  selector: 'app-direct-conversation-page',
  standalone: true,
  template: '<p class="stub-direct">{{ conversationId() }}</p>',
})
class DirectConversationPageStub {
  readonly conversationId = input<string | undefined>();
  readonly typingUserIds = signal<readonly string[]>([]);
  readonly blockable = signal(false);
  readonly blockState = signal('NONE');
  readonly blockBusy = signal(false);
  readonly confirmingBlock = signal(false);
  readonly readOnly = signal(false);
  readonly clearing = signal(false);
  readonly confirmingClear = signal(false);
  readonly confirmingLeave = signal(false);
  readonly muted = signal(false);
  readonly muteBusy = signal(false);
  readonly isFriendGroup = signal(false);
  readonly peerPresence = signal<string>('UNKNOWN');
  readonly setMuted = vi.fn();
  readonly openInvite = vi.fn();
}

@Component({
  selector: 'app-course-channel-page',
  standalone: true,
  template: '<p class="stub-course" [attr.data-message]="focusMessageId()">{{ courseId() }}</p>',
})
class CourseChannelPageStub {
  readonly courseId = input<string | undefined>();
  readonly focusMessageId = input<string | null>(null);
  readonly typingUserIds = signal<readonly string[]>([]);
  readonly channelId = signal<string | null>(null);
  readonly readOnly = signal(false);
  readonly clearing = signal(false);
  readonly confirmingClear = signal(false);
  readonly muted = signal(false);
  readonly muteBusy = signal(false);
  readonly setMuted = vi.fn();
}

class CoursesServiceStub {
  readonly cohorts$ = new Subject<MyCohortSummary[]>();

  getMyCohorts(): Observable<MyCohortSummary[]> {
    return this.cohorts$.asObservable();
  }
}

class HttpGenericServiceStub {
  resource(): {
    value: Signal<undefined>;
    isLoading: Signal<boolean>;
    error: Signal<undefined>;
    set: (value: undefined) => void;
  } {
    return {
      value: signal(undefined),
      isLoading: signal(false),
      error: signal(undefined),
      set: () => undefined,
    };
  }

  get<T>(endpoint: string): Observable<T> {
    const content: CohortParticipant[] = endpoint.includes('role=STUDENT')
      ? [
          { userId: 'ana', firstName: 'Ana', role: 'STUDENT' },
          { userId: 'bruno', firstName: 'Bruno', role: 'STUDENT' },
        ]
      : [{ userId: 'profe', firstName: 'Luis', role: 'PROFESSOR' }];
    return of({ content }) as Observable<T>;
  }
}

function directoryPerson(
  userId: string,
  firstNames: string,
  conversationId: string | null,
): GlobalDirectoryPerson {
  return {
    userId,
    firstNames,
    lastNames: 'Gómez',
    fullName: `${firstNames} Gómez`,
    role: 'STUDENT',
    sharesCourse: true,
    conversationId,
    requestStatus: null,
    incomingRequestFolder: null,
  };
}

class ChatServiceStub {
  unread: ChatUnreadBreakdown = { total: 3, channels: [{ channelId: 'conv-1', count: 3 }] };
  readonly markReadCalls: string[] = [];
  readonly muteCalls: { channelId: string; muted: boolean }[] = [];
  readonly openRequests: OpenConversationRequest[] = [];
  readonly messageRequestCreates: CreateMessageRequest[] = [];

  private readonly rows = signal<readonly Conversation[]>([
    conversation('conv-1', 'c-1', ['me', 'ana']),
  ]);
  readonly conversations = {
    value: this.rows.asReadonly(),
    hasValue: (): boolean => true,
    error: signal<Error | undefined>(undefined).asReadonly(),
    isLoading: signal(false).asReadonly(),
    reload: (): void => undefined,
  };

  readonly rooms = {
    value: signal<readonly ChatRoom[]>([]).asReadonly(),
    error: signal<Error | undefined>(undefined).asReadonly(),
    isLoading: signal(false).asReadonly(),
    reload: (): void => undefined,
  };

  groupInvitations(): Observable<GroupInvitation[]> {
    return of([]);
  }

  messageRequests(): Observable<{ content: never[]; totalElements: number }> {
    return of({ content: [], totalElements: 0 });
  }

  sentMessageRequests(): Observable<{ content: never[]; totalElements: number }> {
    return of({ content: [], totalElements: 0 });
  }

  fetchCourseChannel(courseId: string): Observable<CourseChannel> {
    return of({
      id: `g-${courseId}`,
      courseId,
      type: 'COURSE_GROUP',
      status: 'ACTIVE',
      members: [{ userId: 'ana', role: 'STUDENT' }],
    });
  }

  unreadBreakdown(): Observable<ChatUnreadBreakdown> {
    return of(this.unread);
  }

  setRows(rows: readonly Conversation[]): void {
    this.rows.set(rows);
  }

  setMuted(channelId: string, muted: boolean): Observable<ChannelMuteState> {
    this.muteCalls.push({ channelId, muted });
    return of({ channelId, muted });
  }

  markRead(channelId: string): Observable<unknown> {
    this.markReadCalls.push(channelId);
    this.unread = { total: 0, channels: [] };
    return of({});
  }

  /** Everyone on the platform: `ana` already has a room with the caller, `bruno` does not. */
  searchDirectory(query: string): Observable<GlobalDirectoryPage> {
    const people: GlobalDirectoryPerson[] = [
      directoryPerson('ana', 'Ana', 'conv-1'),
      directoryPerson('bruno', 'Bruno', null),
    ];
    const content = people.filter(person =>
      (person.firstNames ?? '').toLowerCase().includes(query.toLowerCase()),
    );
    return of({ content, totalElements: content.length });
  }

  directory(): Observable<ConversationOffer[]> {
    return of([
      { kind: 'STUDENT_PAIR', courseId: 'c-1', peerId: 'ana', access: 'OPEN' },
      { kind: 'STUDENT_PAIR', courseId: 'c-1', peerId: 'bruno', access: 'OPEN' },
    ]);
  }

  openConversation(request: OpenConversationRequest): Observable<Conversation> {
    this.openRequests.push(request);
    return of(conversation('conv-9', 'c-1', ['me', 'bruno']));
  }

  createMessageRequest(request: CreateMessageRequest): Observable<MessageRequestOutcome> {
    this.messageRequestCreates.push(request);
    return of({ requestId: 'req-1', channelId: 'conv-9', status: 'PENDING', messageId: null });
  }
}

function conversation(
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

describe('Chat panel (student, end to end)', () => {
  let fixture: ComponentFixture<ChatPanelPageComponent>;
  let element: HTMLElement;
  let state: ChatPanelStateService;
  let polling: ChatUnreadPollingService;
  let courses: CoursesServiceStub;
  let chat: ChatServiceStub;
  const noteFeed = signal<readonly EphemeralNote[]>([]);
  const actorRoles = signal<readonly Role[]>(['STUDENT']);

  const settle = async (): Promise<void> => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };

  /** Types a query and waits for the debounced search of the whole platform to answer. */
  const searchFor = async (query: string): Promise<void> => {
    state.setQuery(query);
    await settle();
    await new Promise(resolve => setTimeout(resolve, DIRECTORY_SEARCH_DEBOUNCE_MS + 50));
    await settle();
  };

  /** Opens the panel and lets the cohorts arrive, as the backend would. */
  const openAndLoad = async (): Promise<void> => {
    state.open();
    await settle();
    courses.cohorts$.next([
      {
        id: 'c-1',
        courseBaseName: 'Matemática',
        status: 'ACTIVE',
        startDate: '2026-01-01',
        endDate: '2026-06-01',
      },
    ]);
    courses.cohorts$.complete();
    await settle();
  };

  const rows = (): HTMLButtonElement[] =>
    Array.from(element.querySelectorAll<HTMLButtonElement>('.conv-item'));

  beforeEach(async () => {
    TestBed.resetTestingModule();
    courses = new CoursesServiceStub();
    chat = new ChatServiceStub();
    noteFeed.set([]);
    actorRoles.set(['STUDENT']);
    await TestBed.configureTestingModule({
      imports: [ChatPanelPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: CoursesService, useValue: courses },
        { provide: HttpGenericService, useClass: HttpGenericServiceStub },
        { provide: ChatService, useValue: chat },
        { provide: AuthService, useValue: { currentUser: signal({ id: 'me' }) } },
        {
          provide: TokenStoreService,
          useValue: {
            userId: signal('me'),
            roles: actorRoles,
            isAuthenticated: signal(true),
            mustChangePassword: signal(false),
            onboardingPending: signal(false),
            termsReacceptanceRequired: signal(false),
          },
        },
        {
          provide: ToastService,
          useValue: { error: vi.fn(), success: vi.fn(), warning: vi.fn(), info: vi.fn() },
        },
      ],
    })
      .overrideComponent(ChatPanelPageComponent, {
        remove: { imports: [DirectConversationPageComponent, CourseChannelPageComponent] },
        add: { imports: [DirectConversationPageStub, CourseChannelPageStub] },
      })
      .overrideComponent(ChatNotesComponent, {
        set: {
          providers: [
            {
              provide: NotesSessionService,
              useValue: {
                notes: noteFeed,
                ownNoteKnown: signal(true),
                authors: signal([]),
                loading: signal(false),
                hasMore: signal(false),
                visibilityPartial: signal(false),
                readError: signal(null),
                configure: vi.fn(),
                touch: vi.fn(),
                refresh: vi.fn(),
                loadMore: vi.fn(),
              },
            },
          ],
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(ChatPanelPageComponent);
    element = fixture.nativeElement as HTMLElement;
    state = TestBed.inject(ChatPanelStateService);
    // Mounted without the topbar, which is what marks the panel available for the role.
    state.setAvailable(true);
    polling = TestBed.inject(ChatUnreadPollingService);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    // The panel moves its full-screen <dialog> to the body of the document, which every spec of
    // the test process shares, and does not take it back when it is destroyed: a later spec that
    // reads the whole document would find this one's screen in it.
    document.querySelectorAll('dialog.chat-expanded-overlay').forEach(dialog => dialog.remove());
  });

  it('loads the course, lists the conversation with its unread count and badges the total', async () => {
    await openAndLoad();

    // No course picker: each row carries its course as a chip.
    expect(
      rows().every(row => row.querySelector('.conv-course')?.textContent?.trim() === 'MAT'),
    ).toBe(true);
    expect(rows()).toHaveLength(1);
    const ana = rows().find(row => row.textContent?.includes('Ana'));
    expect(ana?.textContent).toContain('3');
    expect(element.textContent).not.toContain('Luis');
    expect(TestBed.inject(ChatPanelStateService).tab()).toBe('individual');
    expect(polling.total()).toBe(3);
  });

  it('opens a conversation, marks it read and clears the badge', async () => {
    await openAndLoad();

    rows()[0].click();
    await settle();

    expect(element.querySelector('.stub-direct')?.textContent).toContain('conv-1');
    expect(chat.markReadCalls).toEqual(['conv-1']);
    expect(polling.total()).toBe(0);
  });

  it('names a silenced conversation in the list and follows a change without reloading', async () => {
    chat.setRows([conversation('conv-1', 'c-1', ['me', 'ana'], true)]);
    await openAndLoad();

    expect(rows()[0].textContent).toContain('Silenciado');

    TestBed.inject(ChatMuteService).setMuted('conv-1', false).subscribe();
    await settle();

    expect(chat.muteCalls).toEqual([{ channelId: 'conv-1', muted: false }]);
    expect(rows()[0].textContent).not.toContain('Silenciado');
  });

  it('goes back to the list from the conversation', async () => {
    await openAndLoad();
    rows()[0].click();
    await settle();

    element.querySelector<HTMLButtonElement>('.panel-back')?.click();
    await settle();

    expect(state.view()).toBe('list');
    expect(rows()).toHaveLength(1);
  });

  it('finds a classmate with no chat yet and sends them a message request', async () => {
    await openAndLoad();

    await searchFor('bruno');
    const result = element.querySelector<HTMLButtonElement>('.search-item');
    expect(result?.textContent).toContain('Bruno');

    result?.click();
    await settle();

    // The request needs its first line, so the form opens before anything is sent.
    expect(chat.openRequests).toHaveLength(0);
    expect(chat.messageRequestCreates).toHaveLength(0);
    expect(element.querySelector('app-chat-first-message')).not.toBeNull();

    fixture.componentInstance.sendFirstMessage('Hola Bruno');
    await settle();

    expect(chat.messageRequestCreates).toHaveLength(1);
    expect(chat.messageRequestCreates[0]).toMatchObject({
      peerId: 'bruno',
      courseId: 'c-1',
      preview: 'Hola Bruno',
    });
    expect(state.target()).toBeNull();
  });

  it('opens the existing conversation instead of creating another one', async () => {
    await openAndLoad();

    await searchFor('ana');
    element.querySelector<HTMLButtonElement>('.search-item')?.click();
    await settle();

    expect(chat.openRequests).toHaveLength(0);
    expect(state.target()).toEqual({ kind: 'direct', conversationId: 'conv-1' });
  });

  async function showNote(authorId: string): Promise<HTMLButtonElement> {
    await openAndLoad();
    noteFeed.set([
      {
        id: 'note-' + authorId,
        authorId,
        text: 'Full external note 👩🏽‍💻',
        createdAt: new Date().toISOString(),
        expiresAt: new Date(Date.now() + 86_400_000).toISOString(),
      },
    ]);
    await settle();
    const tile = element.querySelector<HTMLButtonElement>(`[data-note-author="${authorId}"]`);
    expect(tile).not.toBeNull();
    return tile!;
  }

  it.each([
    ['bruno', 'conv-9', 1],
    ['ana', 'conv-1', 0],
  ] as const)(
    'reads the real %s note immediately and opens Chat only on its next activation',
    async (authorId, conversationId, requests) => {
      const tile = await showNote(authorId);
      tile.dispatchEvent(new PointerEvent('click', { pointerType: 'mouse', detail: 1 }));
      fixture.detectChanges();
      expect(element.querySelector('[data-note-viewer]')?.textContent).toContain(
        'Full external note',
      );
      expect(chat.openRequests).toHaveLength(0);
      expect(state.target()).toBeNull();
      tile.click();
      await settle();
      expect(element.querySelector('[data-note-viewer]')).toBeNull();
      expect(chat.openRequests).toHaveLength(requests);
      if (requests) {
        expect(chat.openRequests[0].actor).toEqual({ id: 'me', role: 'STUDENT' });
        expect(chat.openRequests[0].peer).toEqual({ id: authorId, role: 'STUDENT' });
        expect(chat.openRequests[0].course?.id).toBe('c-1');
      }
      expect(state.target()).toEqual({ kind: 'direct', conversationId });
    },
  );

  it('retains keyboard focus for a second native activation with no viewer Chat action', async () => {
    const tile = await showNote('bruno');
    tile.focus();
    tile.click();
    await settle();
    expect(element.querySelector('[data-note-viewer]')?.textContent).toContain(
      'Full external note 👩🏽‍💻',
    );
    expect(chat.openRequests).toHaveLength(0);
    expect(document.activeElement).toBe(tile);
    expect(element.querySelector('[data-note-open-chat]')).toBeNull();
    expect(element.querySelectorAll('[data-note-viewer] button')).toHaveLength(1);
    tile.click();
    await settle();
    expect(chat.openRequests).toHaveLength(1);
    expect(state.target()).toEqual({ kind: 'direct', conversationId: 'conv-9' });
  });

  it('preserves exact selection after a server denial and retries on the next activation', async () => {
    const tile = await showNote('bruno');
    const open = vi.spyOn(chat, 'openConversation');
    open.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 403 })));
    tile.click();
    await settle();
    tile.click();
    await settle();
    expect(open).toHaveBeenCalledOnce();
    expect(TestBed.inject(ToastService).error).toHaveBeenCalledWith(
      'Esa conversación todavía no está habilitada.',
    );
    expect(element.querySelector('[data-note-viewer]')).not.toBeNull();
    expect(tile.getAttribute('aria-expanded')).toBe('true');
    expect(state.target()).toBeNull();
    tile.click();
    await settle();
    expect(open).toHaveBeenCalledTimes(2);
    expect(state.target()).toEqual({ kind: 'direct', conversationId: 'conv-9' });
  });

  it.each(['viewer-close', 'removed', 'replacement', 'panel-close', 'role'])(
    'cancels the real pending Chat request when %s invalidates selection',
    async change => {
      const tile = await showNote('bruno');
      const response = new Subject<Conversation>();
      const cancelled = vi.fn();
      const open = vi.spyOn(chat, 'openConversation').mockReturnValue(
        new Observable(subscriber => {
          const subscription = response.subscribe(subscriber);
          return (): void => {
            cancelled();
            subscription.unsubscribe();
          };
        }),
      );
      tile.click();
      await settle();
      tile.click();
      await settle();
      expect(open).toHaveBeenCalledOnce();
      tile.click();
      expect(open).toHaveBeenCalledOnce();
      if (change === 'viewer-close')
        element.querySelector<HTMLButtonElement>('[data-note-viewer] button')!.click();
      if (change === 'removed') noteFeed.set([]);
      if (change === 'replacement') noteFeed.update(value => [{ ...value[0], id: 'replacement' }]);
      if (change === 'panel-close') state.close();
      if (change === 'role') actorRoles.set(['PROFESSOR']);
      await settle();
      expect(cancelled).toHaveBeenCalledOnce();
      response.next(conversation('late-room', 'c-1', ['me', 'bruno']));
      expect(state.target()).toBeNull();
      expect(TestBed.inject(ToastService).error).not.toHaveBeenCalled();
      expect(fixture.componentInstance.opening()).toBe(false);
    },
  );

  it('opens the group room of the course from the group tab', async () => {
    await openAndLoad();

    state.selectTab('group');
    await settle();
    rows()[0].click();
    await settle();

    expect(element.querySelector('.stub-course')?.textContent).toContain('c-1');
    expect(chat.markReadCalls).toEqual(['g-c-1']);
  });

  it('lands on the conversation a notification points at', async () => {
    state.openFromUrl('/chat/3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30');
    await settle();
    expect(state.pendingTarget()).not.toBeNull();

    courses.cohorts$.next([
      {
        id: 'c-1',
        courseBaseName: 'Matemática',
        status: 'ACTIVE',
        startDate: '2026-01-01',
        endDate: '2026-06-01',
      },
    ]);
    courses.cohorts$.complete();
    await settle();

    // The id of the notification is not a known conversation, so the panel reloads once and
    // then falls back to the list instead of staying stuck.
    expect(state.view()).toBe('list');
  });

  describe('accessibility', () => {
    const CONTROLS =
      'button, a[href], input, select, textarea, [role="tab"], [role="option"], [role="button"]';

    const nameOf = (control: Element): string => {
      const doc = control.ownerDocument;
      const labelledBy = (control.getAttribute('aria-labelledby') ?? '')
        .split(' ')
        .map(id => doc.getElementById(id)?.textContent ?? '')
        .join(' ');
      const label = control.id
        ? (doc.querySelector(`label[for="${control.id}"]`)?.textContent ?? '')
        : '';
      return [
        labelledBy,
        control.getAttribute('aria-label'),
        label,
        control.textContent,
        control.getAttribute('title'),
        control.getAttribute('placeholder'),
      ]
        .join(' ')
        .trim();
    };

    /** Visible controls of the panel (not inside an aria-hidden subtree) that have no name. */
    const unnamedControls = (): string[] =>
      Array.from(element.querySelectorAll(CONTROLS))
        .filter(control => control.closest('[aria-hidden="true"]') === null)
        .filter(control => nameOf(control) === '')
        .map(control => control.outerHTML.slice(0, 120));

    it('gives every control of the list view an accessible name', async () => {
      await openAndLoad();

      expect(element.querySelectorAll(CONTROLS).length).toBeGreaterThan(3);
      expect(unnamedControls()).toEqual([]);
    });

    it('gives every control of the search view an accessible name', async () => {
      await openAndLoad();
      await searchFor('a');

      expect(element.querySelectorAll('.search-item').length).toBeGreaterThan(0);
      expect(unnamedControls()).toEqual([]);
    });

    it('gives every control of the conversation view an accessible name', async () => {
      await openAndLoad();
      rows()[0].click();
      await settle();

      expect(element.querySelector('.panel-back')).not.toBeNull();
      expect(unnamedControls()).toEqual([]);
    });

    it('exposes the three tabs as toggle buttons with exactly one pressed', async () => {
      await openAndLoad();

      const tabs = Array.from(element.querySelectorAll<HTMLButtonElement>('.panel-tabs button'));
      expect(tabs).toHaveLength(3);
      expect(tabs.filter(tab => tab.getAttribute('aria-pressed') === 'true')).toHaveLength(1);
    });

    it('never forces a custom tab order', async () => {
      await openAndLoad();
      rows()[0].click();
      await settle();

      const positive = Array.from(element.querySelectorAll('[tabindex]')).filter(
        node => Number(node.getAttribute('tabindex')) > 0,
      );
      expect(positive).toEqual([]);
    });

    it('hides the decorative avatars and icons from assistive technology', async () => {
      await openAndLoad();

      const avatars = Array.from(element.querySelectorAll('.conv-item generic-avatar'));
      expect(avatars.length).toBeGreaterThan(0);
      expect(avatars.every(avatar => avatar.getAttribute('aria-hidden') === 'true')).toBe(true);
    });

    it('says the unread count in words, not only with a badge', async () => {
      await openAndLoad();

      expect(rows()[0].querySelector('.conv-unread-text')?.textContent?.trim()).toBe('3 sin leer');
    });

    it('announces how many people the search found', async () => {
      await openAndLoad();
      await searchFor('bruno');

      const live = element.querySelector('.search-count[aria-live="polite"]');
      expect(live?.textContent).toContain('Resultados: 1');
    });

    it('keeps one page heading and a back button that names where it goes', async () => {
      await openAndLoad();
      rows()[0].click();
      await settle();

      expect(element.querySelectorAll('h2')).toHaveLength(1);
      expect(element.querySelector('.panel-back')?.getAttribute('aria-label')).toBe(
        'Volver a la lista',
      );
    });
  });
});

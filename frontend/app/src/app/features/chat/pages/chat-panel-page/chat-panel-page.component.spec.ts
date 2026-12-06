import '@angular/compiler';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, input, output, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericInput, GenericPagination, GenericTextarea } from '@2026-p4-fe/ui';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by the test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuthService } from '../../../../core/auth/auth.service';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import {
  ChatPanelDataService,
  ChatPanelDataStatus,
} from '../../data-access/chat-panel-data.service';
import {
  BroadcastCreated,
  BroadcastDetail,
  BroadcastMessageResult,
  BroadcastMessageSummary,
  BroadcastPageOf,
  BroadcastSummary,
  Conversation,
  CreateMessageRequest,
  GroupInvitation,
  MessageRequest,
} from '../../data-access/chat.models';
import { ChatDifusionHistoryService } from '../../data-access/chat-difusion-history.service';
import { ChatDirectorySearchService } from '../../data-access/chat-directory-search.service';
import { ChatGroupInvitationsService } from '../../data-access/chat-group-invitations.service';
import { ChatMessageRequestsService } from '../../data-access/chat-message-requests.service';
import { ChatService } from '../../data-access/chat.service';
import { PanelCourse, PanelRow } from '../../data-access/chat-panel.logic';
import {
  ChatPanelTab,
  PanelDirectoryPerson,
  PanelPersonRow,
  PanelSearchResult,
} from '../../data-access/chat-panel.models';
import { ChatPanelStateService } from '../../data-access/chat-panel-state.service';
import { CHAT_COMPACT_LAYOUT } from '../../data-access/chat-layout.token';
import {
  PRESENCE_COUNT_UNAVAILABLE,
  type ChannelPresenceCount,
  type PresenceStatus,
} from '../../data-access/presence.models';
import { PresenceService } from '../../data-access/presence.service';
import { ChatPanelListComponent } from '../../ui/chat-panel-list/chat-panel-list.component';
import { CourseChannelPageComponent } from '../course-channel-page/course-channel-page.component';
import { ChatNotesComponent } from '../chat-notes/chat-notes.component';
import { DirectConversationPageComponent } from '../direct-conversation-page/direct-conversation-page.component';
import { ChatComposeListComponent } from '../../ui/chat-compose-list/chat-compose-list.component';
import { ChatPanelSearchResultsComponent } from '../../ui/chat-panel-search-results/chat-panel-search-results.component';
import { ChatPanelPageComponent } from './chat-panel-page.component';

const COURSES: readonly PanelCourse[] = [
  { id: 'c1', name: 'Matemática', unread: 0 },
  { id: 'c2', name: 'Física', unread: 4 },
];

const DIRECT_ROW: PanelRow = {
  key: 'direct:1',
  target: { kind: 'direct', conversationId: '1' },
  title: 'Ana Pérez',
  peerId: 'u-ana',
  isGroup: false,
  isProfessor: false,
  memberCount: null,
  unread: 0,
  muted: false,
};

const ANA: PanelSearchResult = {
  userId: 'ana',
  name: 'Ana Pérez',
  legajo: '100',
  role: 'STUDENT',
  kind: 'STUDENT_PAIR',
  access: 'OPEN',
  existingConversationId: null,
};

const ANA_EXISTING: PanelSearchResult = { ...ANA, existingConversationId: 'conv-1' };

/** Stand-ins for the two real pages: the panel only has to pass them the right id. */
@Component({
  selector: 'app-direct-conversation-page',
  standalone: true,
  template: '<p class="stub-direct" [attr.data-group]="groupTitle()">{{ conversationId() }}</p>',
})
class DirectConversationPageStub {
  readonly conversationId = input<string | undefined>();
  readonly groupTitle = input<string | null>(null);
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

/** The calls the panel makes itself: a message request or a friend group. */
class ChatServiceStub {
  readonly conversations = { reload: vi.fn() };
  readonly rooms = { reload: vi.fn() };
  readonly createFriendGroup = vi.fn((): Observable<{ id: string }> => of({ id: 'fg-new' }));
  requestHandler: () => Observable<{ requestId: string }> = () => of({ requestId: 'req-1' });
  readonly createMessageRequest = vi.fn((_request: CreateMessageRequest) => this.requestHandler());
}

/** Message requests, without HTTP. */
class ChatMessageRequestsServiceStub {
  readonly inbox = signal<{ requests: readonly MessageRequest[]; total: number }>({
    requests: [],
    total: 0,
  });
  readonly spam = signal<{ requests: readonly MessageRequest[]; total: number }>({
    requests: [],
    total: 0,
  });
  readonly pending = signal<ReadonlySet<string>>(new Set());
  readonly sent = signal<readonly never[]>([]);
  readonly failed = signal(false);
  readonly load = vi.fn();
  readonly loadSent = vi.fn();
  readonly accept = vi.fn((): Observable<string> => of('room-r-1'));
  readonly decline = vi.fn((): Observable<void> => of(undefined));
}

/** Pending invitations to friend groups, without HTTP. */
class ChatGroupInvitationsServiceStub {
  readonly invitations = signal<readonly GroupInvitation[]>([]);
  readonly pending = signal<ReadonlySet<string>>(new Set());
  readonly failed = signal(false);
  readonly load = vi.fn();
  readonly accept = vi.fn((): Observable<void> => of(undefined));
  readonly decline = vi.fn((): Observable<void> => of(undefined));
}

/** The search of the whole platform: the page feeds it the query and reads the rows back. */
class DirectorySearchStub {
  readonly query = signal('');
  readonly results = signal<readonly PanelSearchResult[]>([]);
  readonly loading = signal(false);
  readonly setQuery = vi.fn((query: string): void => this.query.set(query));
}

@Component({
  selector: 'app-chat-notes',
  standalone: true,
  template: '',
})
class ChatNotesStub {
  readonly active = input(false);
  readonly visible = input(false);
  readonly cohortId = input<string | null>(null);
  readonly roster = input<readonly unknown[]>([]);
  readonly roleFilter = input('ALL');
  readonly openingChat = input(false);
  readonly openChat = output<unknown>();
  chatSelection(): null {
    return null;
  }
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

/** Presence the page reads, with no HTTP behind it. */
class PresenceServiceStub {
  readonly presenceState = signal<ReadonlyMap<string, PresenceStatus>>(new Map());
  readonly presence = this.presenceState.asReadonly();
  readonly watchUsers = vi.fn();
  readonly watchChannel = vi.fn();

  statusOf(userId: string | null | undefined): PresenceStatus {
    return (userId ? this.presenceState().get(userId) : undefined) ?? 'UNKNOWN';
  }

  countOf(_channelId: string | null | undefined): ChannelPresenceCount {
    return PRESENCE_COUNT_UNAVAILABLE;
  }
}

class ChatPanelDataServiceStub {
  readonly markTargetRead = vi.fn((_target: unknown): void => undefined);
  readonly refreshUnread = vi.fn((): void => undefined);
  readonly status = signal<ChatPanelDataStatus>('idle');
  readonly conversationsFailed = signal(false);
  readonly coursesIncomplete = signal(false);
  readonly conversationsLoading = signal(false);
  readonly courses = signal<readonly PanelCourse[]>([]);
  readonly conversations = signal<readonly Conversation[]>([]);
  readonly roomNames = signal<ReadonlyMap<string, string>>(new Map());
  readonly rosters = signal<ReadonlyMap<string, readonly PanelDirectoryPerson[]>>(new Map());
  readonly searchLoadingState = signal(false);
  readonly searchResults = signal<readonly PanelSearchResult[]>([]);
  openHandler: () => Observable<{ id: string }> = () => of({ id: 'conv-9' });

  readonly load = vi.fn((): void => this.status.set('loading'));
  readonly reload = vi.fn((): void => this.status.set('loading'));
  readonly ensureOffers = vi.fn((_courseId: string): void => undefined);
  readonly searchLoading = vi.fn((_courseId: string | null): boolean => this.searchLoadingState());
  readonly searchPeople = vi.fn(
    (_courseId: string | null, _query: string): readonly PanelSearchResult[] =>
      this.searchResults(),
  );
  readonly openWith = vi.fn(
    (_person: PanelDirectoryPerson, _courseId: string | null): Observable<{ id: string }> =>
      this.openHandler(),
  );
  readonly rowsFor = vi.fn((_courseId: string, tab: ChatPanelTab): readonly PanelRow[] =>
    tab === 'individual' ? [DIRECT_ROW] : [],
  );
  readonly actorRole = vi.fn(() => 'STUDENT' as const);
  /** Phase of each course; a course not listed here is running. */
  readonly phases = new Map<string, string>();
  readonly coursePhase = vi.fn((courseId: string): string => this.phases.get(courseId) ?? 'ACTIVE');
  readonly groupRowsState = signal<readonly PanelRow[]>([]);
  readonly allGroupRows = vi.fn((): readonly PanelRow[] => this.groupRowsState());
  readonly searchAll = vi.fn((_query: string): readonly PanelSearchResult[] =>
    this.searchResults(),
  );
  readonly searchingAny = vi.fn((): boolean => this.searchLoadingState());
  readonly allPeople = vi.fn((): readonly PanelPersonRow[] => this.peopleFor());
  readonly allIndividualRows = vi.fn((): readonly PanelRow[] => this.rowsFor('', 'individual'));
  readonly peopleFor = vi.fn((): readonly PanelPersonRow[] => [
    {
      userId: 'u-ana',
      name: 'Ana Pérez',
      legajo: null,
      role: 'STUDENT',
      kind: 'STUDENT_PAIR',
      access: 'OPEN',
      existingConversationId: '1',
      unread: 0,
      muted: false,
    },
  ]);
}

const GROUP_ROW_FIXTURE: PanelRow = {
  key: 'course:c1',
  target: { kind: 'course', courseId: 'c1' },
  title: 'Matemática',
  peerId: null,
  isGroup: true,
  isProfessor: false,
  memberCount: 3,
  unread: 0,
  muted: false,
  courseTag: 'MAT',
};

/** A 403 as the interceptor delivers it: every problem+json answer becomes an `ApiError`. */
function forbidden(): ApiError {
  return new ApiError(
    {
      type: 'about:blank',
      title: 'Forbidden',
      status: 403,
      detail: '',
      instance: '',
      requestId: 'r-1',
    },
    'access-denied',
  );
}

/** Empty states of the panel itself, not the ones the results and requests views draw inside. */
function panelEmptyStates(root: HTMLElement): Element[] {
  return Array.from(root.querySelectorAll('generic-empty-state')).filter(
    notice => notice.closest('app-chat-panel-search-results, app-chat-panel-requests') === null,
  );
}

describe('ChatPanelPageComponent', () => {
  let fixture: ComponentFixture<ChatPanelPageComponent>;
  let element: HTMLElement;
  let state: ChatPanelStateService;
  let data: ChatPanelDataServiceStub;
  let toast: {
    error: ReturnType<typeof vi.fn>;
    success: ReturnType<typeof vi.fn>;
    warning: ReturnType<typeof vi.fn>;
  };
  let invitations: ChatGroupInvitationsServiceStub;
  let requests: ChatMessageRequestsServiceStub;
  let chat: ChatServiceStub;
  let directorySearch: DirectorySearchStub;
  const currentUser = signal({ id: 'self' });

  beforeEach(async () => {
    TestBed.resetTestingModule();
    toast = { error: vi.fn(), success: vi.fn(), warning: vi.fn() };
    invitations = new ChatGroupInvitationsServiceStub();
    requests = new ChatMessageRequestsServiceStub();
    chat = new ChatServiceStub();
    directorySearch = new DirectorySearchStub();
    currentUser.set({ id: 'self' });
    await TestBed.configureTestingModule({
      imports: [ChatPanelPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: ChatPanelDataService, useClass: ChatPanelDataServiceStub },
        { provide: PresenceService, useClass: PresenceServiceStub },
        { provide: ToastService, useValue: toast },
        { provide: AuthService, useValue: { currentUser } },
        { provide: ChatGroupInvitationsService, useValue: invitations },
        { provide: ChatMessageRequestsService, useValue: requests },
        { provide: ChatService, useValue: chat },
        { provide: ChatDirectorySearchService, useValue: directorySearch },
      ],
    })
      .overrideComponent(ChatPanelPageComponent, {
        remove: {
          imports: [
            DirectConversationPageComponent,
            CourseChannelPageComponent,
            ChatNotesComponent,
          ],
        },
        add: { imports: [DirectConversationPageStub, CourseChannelPageStub, ChatNotesStub] },
      })
      .compileComponents();

    fixture = TestBed.createComponent(ChatPanelPageComponent);
    element = fixture.nativeElement as HTMLElement;
    state = TestBed.inject(ChatPanelStateService);
    // Mounted without the topbar, which is what marks the panel available for the role.
    state.setAvailable(true);
    data = TestBed.inject(ChatPanelDataService) as unknown as ChatPanelDataServiceStub;
    fixture.detectChanges();
    await fixture.whenStable();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    // The panel moves its full-screen <dialog> to the body of the document, which every spec of
    // the test process shares, and does not take it back when it is destroyed: a later spec that
    // reads the whole document would find this one's screen in it.
    document.querySelectorAll('dialog.chat-expanded-overlay').forEach(dialog => dialog.remove());
  });

  it('loads the data once when the panel opens while idle', async () => {
    expect(data.load).not.toHaveBeenCalled();

    state.open();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(data.load).toHaveBeenCalledTimes(1);

    fixture.detectChanges();
    await fixture.whenStable();

    expect(data.load).toHaveBeenCalledTimes(1);
  });

  it('puts the dropdown back on screen when the full-screen chat closes, so it can open again', () => {
    // The popover keeps one overlay pane for all its openings: a class left on it hides every later one.
    const host = document.createElement('div');
    host.className = 'chat-panel-host';
    const pane = document.createElement('div');
    pane.className = 'cdk-overlay-pane';
    pane.appendChild(host);
    document.body.appendChild(pane);
    try {
      fixture.componentInstance.setExpanded(true);
      expect(pane.classList.contains('chat-dropdown-hidden')).toBe(true);

      fixture.componentInstance.setExpanded(false);

      expect(pane.classList.contains('chat-dropdown-hidden')).toBe(false);
    } finally {
      pane.remove();
    }
  });

  it('does not load the data while the panel stays closed', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    expect(data.load).not.toHaveBeenCalled();
  });

  it('selects the first course once the data is ready with no selection', async () => {
    expect(state.courseId()).toBeNull();

    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(state.courseId()).toBe('c1');
  });

  it('selects the first course as soon as the courses are known, even if the rest failed or is still loading', async () => {
    data.courses.set(COURSES);
    data.status.set('loading');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(state.courseId()).toBe('c1');
  });

  it('reselects the first course when the selected one is no longer available', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(state.courseId()).toBe('c1');

    data.courses.set([COURSES[1]]);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(state.courseId()).toBe('c2');
  });

  it('keeps the selected course when it is still available', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();

    state.selectCourse('c2');
    data.courses.set(COURSES);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(state.courseId()).toBe('c2');
  });

  it('opens the row target when the list emits a row selection', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();

    const row = element.querySelector<HTMLButtonElement>('.conv-item');
    expect(row).not.toBeNull();
    row?.click();
    fixture.detectChanges();

    expect(state.target()).toEqual({ kind: 'direct', conversationId: '1' });
  });

  it('changes the tab through the state service', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();

    const tabs = Array.from(element.querySelectorAll<HTMLButtonElement>('.panel-tabs button'));
    tabs[1].click();
    fixture.detectChanges();

    expect(state.tab()).toBe('group');
  });

  it('reports the error state when the conversations request failed', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    data.conversationsFailed.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    const list = fixture.debugElement.query(By.directive(ChatPanelListComponent));
    expect(list).not.toBeNull();
    expect((list.componentInstance as ChatPanelListComponent).status()).toBe('error');
  });

  it('reloads the data when the list asks for a retry', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    data.conversationsFailed.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    const list = fixture.debugElement.query(By.directive(ChatPanelListComponent));
    (list.componentInstance as ChatPanelListComponent).retry.emit();
    fixture.detectChanges();

    expect(data.reload).toHaveBeenCalledTimes(1);
  });

  it('reports loading while the data is not ready yet', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    const list = fixture.debugElement.query(By.directive(ChatPanelListComponent));
    expect(list).not.toBeNull();
    expect((list.componentInstance as ChatPanelListComponent).status()).toBe('loading');
  });

  it('reports loading while the conversations are still loading', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    data.conversationsLoading.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    const list = fixture.debugElement.query(By.directive(ChatPanelListComponent));
    expect(list).not.toBeNull();
    expect((list.componentInstance as ChatPanelListComponent).status()).toBe('loading');
  });

  it('does not flash the empty state while the conversations load', async () => {
    data.courses.set([]);
    data.status.set('ready');
    data.conversationsLoading.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.querySelector('generic-empty-state')).toBeNull();
    expect(element.querySelector('app-chat-panel-list')).not.toBeNull();
  });

  it('shows the no-courses empty state when ready without courses or conversations', async () => {
    data.courses.set([]);
    data.rowsFor.mockReturnValue([]);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.querySelector('app-chat-panel-list')).toBeNull();
    expect(element.querySelector('generic-empty-state')).not.toBeNull();
  });

  it('says the requests could not be read and reads both lists again on retry', async () => {
    data.status.set('ready');
    state.open();
    state.selectTab('requests');
    requests.failed.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    const failed = element.querySelector('.requests-failed');

    expect(failed?.textContent).toContain('No pudimos leer tus solicitudes');
    const loadsBefore = [invitations.load.mock.calls.length, requests.load.mock.calls.length];
    failed?.querySelector('button')?.click();
    expect(invitations.load.mock.calls.length).toBe(loadsBefore[0] + 1);
    expect(requests.load.mock.calls.length).toBe(loadsBefore[1] + 1);
  });

  it('keeps the requests tab on screen for someone without courses', async () => {
    data.courses.set([]);
    data.rowsFor.mockReturnValue([]);
    data.status.set('ready');
    state.open();
    state.selectTab('requests');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.querySelector('app-chat-panel-requests')).not.toBeNull();
    expect(panelEmptyStates(element)).toHaveLength(0);
  });

  it('keeps the direct chats of someone without courses on the list', async () => {
    data.courses.set([]);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.querySelector('app-chat-panel-list')).not.toBeNull();
    expect(panelEmptyStates(element)).toHaveLength(0);
  });

  it('keeps the search results on screen for someone without courses', async () => {
    data.courses.set([]);
    data.status.set('ready');
    state.setQuery('ana');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.querySelector('app-chat-panel-search-results')).not.toBeNull();
    expect(panelEmptyStates(element)).toHaveLength(0);
  });

  it('shows the no-courses empty state again when the search is cleared', async () => {
    data.courses.set([]);
    data.rowsFor.mockReturnValue([]);
    data.status.set('ready');
    state.setQuery('ana');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(panelEmptyStates(element)).toHaveLength(0);

    state.setQuery('');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(panelEmptyStates(element)).toHaveLength(1);
  });

  it('has no course picker: every course is listed at once', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.querySelector('app-chat-panel-course-picker')).toBeNull();
    expect(element.querySelector('generic-search-field')).not.toBeNull();
    expect(data.allIndividualRows).toHaveBeenCalled();
  });

  it('counts the conversations with something unread in the footer', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    data.groupRowsState.set([{ ...GROUP_ROW_FIXTURE, unread: 2 }]);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.querySelector('.panel-footer .panel-unread')?.textContent?.trim()).toBe(
      '1 conversaciones sin leer',
    );
  });

  it('projects the search and the tabs into the panel tools slot and the list into the body', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();

    const tools = element.querySelector('.panel-tools');
    const body = element.querySelector('.panel-body');

    expect(tools?.querySelector('generic-search-field')).not.toBeNull();
    expect(tools?.querySelector('.panel-tabs')).not.toBeNull();
    expect(tools?.querySelector('app-chat-panel-list')).toBeNull();
    expect(body?.querySelector('app-chat-panel-list')).not.toBeNull();
  });

  it('offers Individuales, Grupales and Solicitudes as labelled toggle chips', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    invitations.invitations.set([
      {
        invitationId: 'inv-1',
        channelId: 'fg-1',
        groupTitle: 'Estudio',
        inviterId: 'ana',
        inviterName: 'Ana Gómez',
        invitedAt: '2026-10-23T12:00:00Z',
      },
    ]);
    fixture.detectChanges();
    await fixture.whenStable();

    const options = Array.from(element.querySelectorAll<HTMLButtonElement>('.panel-tabs button'));
    // The count is not part of the label: it hangs on the corner of its tab as a red bubble.
    expect(options.map(option => option.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
      'Individuales',
      'Grupales',
      'Solicitudes',
    ]);
    const bubbles = Array.from(element.querySelectorAll('.panel-tab-slot')).map(
      slot => slot.querySelector('.panel-tab-count')?.textContent?.trim() ?? null,
    );
    expect(bubbles).toEqual([null, null, '1']);
    expect(options[2].getAttribute('aria-label')).toBe('Solicitudes, 1');
    expect(options[0].getAttribute('aria-label')).toBeNull();
    expect(options[0].getAttribute('aria-pressed')).toBe('true');
    expect(element.querySelector('.role-filters')).toBeNull();
  });

  it('sends the typed text to the state, resolves the offers and swaps the list for the results', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();

    const input = element.querySelector<HTMLInputElement>('generic-search-field input');
    expect(input).not.toBeNull();
    input!.value = '  matias ';
    input!.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(state.query()).toBe('  matias ');
    expect(element.querySelector('app-chat-panel-search-results')).not.toBeNull();
    expect(element.querySelector('app-chat-panel-list')).toBeNull();
  });

  it('keeps the normal list while the query is only spaces', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();

    state.setQuery('   ');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.querySelector('app-chat-panel-search-results')).toBeNull();
    expect(element.querySelector('app-chat-panel-list')).not.toBeNull();
  });

  it('searches every course with the trimmed query and renders the matches', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    directorySearch.results.set([ANA]);
    fixture.detectChanges();
    await fixture.whenStable();

    state.setQuery('  ana ');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(directorySearch.setQuery).toHaveBeenCalledWith('ana');
    expect(element.textContent).toContain('Ana Pérez');
  });

  it('sends the search loading state to the results', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    directorySearch.loading.set(true);
    directorySearch.results.set([ANA]);
    state.setQuery('ana');
    fixture.detectChanges();
    await fixture.whenStable();

    const results = fixture.debugElement.query(By.directive(ChatPanelSearchResultsComponent));
    expect(results).not.toBeNull();
    expect((results.componentInstance as ChatPanelSearchResultsComponent).loading()).toBe(true);
  });

  it('asks for a first message when a result has no room yet, then sends it as the request', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    directorySearch.results.set([ANA]);
    state.setQuery('ana');
    fixture.detectChanges();
    await fixture.whenStable();

    const row = element.querySelector<HTMLButtonElement>('.search-item');
    expect(row).not.toBeNull();
    row!.click();
    fixture.detectChanges();
    await fixture.whenStable();

    // The form opens first, so the request travels with a first line.
    expect(chat.createMessageRequest).not.toHaveBeenCalled();
    expect(element.querySelector('app-chat-first-message')).not.toBeNull();

    fixture.componentInstance.sendFirstMessage('Hola, ¿te puedo consultar algo?');
    fixture.detectChanges();

    expect(chat.createMessageRequest).toHaveBeenCalledTimes(1);
    const [request] = chat.createMessageRequest.mock.calls[0];
    expect(request.peerId).toBe('ana');
    expect(request.preview).toBe('Hola, ¿te puedo consultar algo?');
    expect(request.clientMessageId).not.toBe('');
    expect(data.openWith).not.toHaveBeenCalled();
    expect(chat.conversations.reload).toHaveBeenCalled();
    expect(fixture.componentInstance.firstMessageTo()).toBeNull();
    expect(state.target()).toBeNull();
    expect(state.view()).toBe('list');
    expect(toast.success).toHaveBeenCalledWith('Le enviaste una solicitud a Ana Pérez');
  });

  it('keeps the first-message form with the backend reason when the request is refused', () => {
    chat.requestHandler = (): Observable<{ requestId: string }> =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 403,
            error: { code: 'NOTIFICATIONS_CHAT_REQUEST_PENDING' },
          }),
      );
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.componentInstance.openResult(ANA);
    fixture.componentInstance.sendFirstMessage('Hola');
    fixture.detectChanges();

    expect(fixture.componentInstance.firstMessageTo()).toMatchObject({
      userId: 'ana',
      name: 'Ana Pérez',
    });
    expect(fixture.componentInstance.firstMessageError()).toBe(
      'Tu solicitud de mensaje sigue esperando la respuesta de la otra persona. No podés escribir más hasta que la acepte.',
    );
    expect(toast.success).not.toHaveBeenCalled();
  });

  it('opens an existing chat without calling the backend', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    directorySearch.results.set([ANA_EXISTING]);
    state.setQuery('ana');
    fixture.detectChanges();
    await fixture.whenStable();

    const row = element.querySelector<HTMLButtonElement>('.search-item');
    expect(row).not.toBeNull();
    row!.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(data.openWith).not.toHaveBeenCalled();
    expect(state.target()).toEqual({ kind: 'direct', conversationId: 'conv-1' });
    expect(state.view()).toBe('conversation');
  });

  it('shows the direct conversation of the target in place of the list', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();
    state.open();
    state.openTarget({ kind: 'direct', conversationId: 'conv-5' });
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.querySelector('.stub-direct')?.textContent).toContain('conv-5');
    expect(element.querySelector('app-chat-panel-list')).toBeNull();
    expect(element.querySelector('app-chat-panel-course-picker')).toBeNull();
  });

  it('takes the conversation away while the panel is closed and brings it back when it opens', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();
    state.open();
    state.openTarget({ kind: 'direct', conversationId: 'conv-5' });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(element.querySelector('.stub-direct')).not.toBeNull();

    state.close();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(element.querySelector('.stub-direct')).toBeNull();

    state.open();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(element.querySelector('.stub-direct')?.textContent).toContain('conv-5');
  });

  it('shows the group room of a course target', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();
    state.open();
    state.openTarget({ kind: 'course', courseId: 'c2' });
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.querySelector('.stub-course')?.textContent).toContain('c2');
    expect(element.querySelector('.stub-direct')).toBeNull();
  });

  it('marks the opened target as read once', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();
    state.openTarget({ kind: 'direct', conversationId: 'conv-5' });
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(data.markTargetRead).toHaveBeenCalledTimes(1);
    expect(data.markTargetRead).toHaveBeenCalledWith({ kind: 'direct', conversationId: 'conv-5' });
  });

  it('goes back to the list and refreshes the unread counts', async () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();
    state.openTarget({ kind: 'direct', conversationId: 'conv-5' });
    fixture.detectChanges();
    await fixture.whenStable();

    element.querySelector<HTMLButtonElement>('button[aria-label="Volver a la lista"]')!.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(state.view()).toBe('list');
    expect(data.refreshUnread).toHaveBeenCalledTimes(1);
    expect(element.querySelector('app-chat-panel-list')).not.toBeNull();
  });

  it('gives the hosted conversation the compact layout', () => {
    expect(fixture.debugElement.injector.get(CHAT_COMPACT_LAYOUT)).toBe(true);
  });

  it('sends a first message once while it is in flight and frees the form afterwards', () => {
    const pending = new Subject<{ requestId: string }>();
    data.courses.set(COURSES);
    data.status.set('ready');
    chat.requestHandler = (): Observable<{ requestId: string }> => pending;
    fixture.componentInstance.openResult(ANA);

    fixture.componentInstance.sendFirstMessage('Hola');
    fixture.componentInstance.sendFirstMessage('Hola');
    expect(chat.createMessageRequest).toHaveBeenCalledTimes(1);
    expect(fixture.componentInstance.opening()).toBe(true);

    pending.error(new HttpErrorResponse({ status: 500, statusText: 'Server Error' }));

    expect(fixture.componentInstance.opening()).toBe(false);
    expect(fixture.componentInstance.firstMessageError()).not.toBeNull();
  });

  it('opens the folder of a request the person sent instead of the first-message form', () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    state.setQuery('ana');

    const asker: PanelSearchResult = { ...ANA, incomingRequestFolder: 'SPAM' };

    fixture.componentInstance.openResult(asker);

    expect(state.tab()).toBe('requests');
    expect(fixture.componentInstance.expandedTab()).toBe('requests');
    expect(fixture.componentInstance.requestsFolder()).toBe('SPAM');
    expect(state.query()).toBe('');
    expect(requests.load).toHaveBeenCalled();
    expect(fixture.componentInstance.firstMessageTo()).toBeNull();
  });

  it('reads the received requests again after a first message, since it may have accepted one', () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    fixture.componentInstance.openResult(ANA);
    requests.load.mockClear();

    fixture.componentInstance.sendFirstMessage('Hola');

    expect(requests.load).toHaveBeenCalled();
  });

  it('falls back to its own text on the form when a refusal carries no code', () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    chat.requestHandler = (): Observable<{ requestId: string }> =>
      throwError(() => new HttpErrorResponse({ status: 403, statusText: 'Forbidden' }));
    fixture.componentInstance.openResult(ANA);

    fixture.componentInstance.sendFirstMessage('Hola');

    expect(fixture.componentInstance.firstMessageError()).toBe(
      'No pudimos enviar la solicitud. Probá de nuevo en un rato.',
    );
    expect(toast.error).not.toHaveBeenCalled();
    expect(state.target()).toBeNull();
    expect(state.view()).toBe('list');
  });

  describe('new friend group (HU-06)', () => {
    async function openGroupTab(): Promise<void> {
      data.courses.set(COURSES);
      data.status.set('ready');
      state.open();
      state.selectTab('group');
      fixture.detectChanges();
      await fixture.whenStable();
    }

    it('offers "Nuevo grupo" in the group tab and opens the form', async () => {
      await openGroupTab();

      element.querySelector<HTMLButtonElement>('button.panel-new-group-button')?.click();
      fixture.detectChanges();

      expect(element.querySelector('app-chat-compose-list')).not.toBeNull();
      expect(element.querySelector('app-chat-panel-list')).toBeNull();
    });

    it('searches the whole platform for the people to invite once something is typed', async () => {
      await openGroupTab();
      element.querySelector<HTMLButtonElement>('button.panel-new-group-button')?.click();
      directorySearch.results.set([ANA]);

      state.setQuery('ana');
      fixture.detectChanges();
      await fixture.whenStable();

      const rows = Array.from(element.querySelectorAll('app-chat-compose-list .compose-row'));
      expect(rows.map(row => row.textContent)).toEqual([expect.stringContaining('Ana Pérez')]);
    });

    it('tells the people list that the search is still waiting for its answer', async () => {
      await openGroupTab();
      element.querySelector<HTMLButtonElement>('button.panel-new-group-button')?.click();
      directorySearch.loading.set(true);

      state.setQuery('ana');
      fixture.detectChanges();
      await fixture.whenStable();

      const list = fixture.debugElement.query(By.directive(ChatComposeListComponent));
      expect((list.componentInstance as ChatComposeListComponent).loading()).toBe(true);
    });

    it('offers the students and professors of the courses, never the caller', async () => {
      await openGroupTab();

      expect(fixture.componentInstance.groupCandidates().every(p => p.userId !== 'self')).toBe(
        true,
      );
      expect(
        fixture.componentInstance
          .groupCandidates()
          .every(p => p.role === 'STUDENT' || p.role === 'PROFESSOR'),
      ).toBe(true);
    });

    it('creates the group, reloads the rooms and opens it', async () => {
      await openGroupTab();
      fixture.componentInstance.openNewGroup();

      fixture.componentInstance.createGroup({ title: 'Estudio', memberIds: ['u-ana'] });

      expect(chat.createFriendGroup).toHaveBeenCalledWith({
        title: 'Estudio',
        memberIds: ['u-ana'],
      });
      expect(chat.conversations.reload).toHaveBeenCalled();
      expect(fixture.componentInstance.newGroupOpen()).toBe(false);
      expect(state.target()).toEqual({
        kind: 'friend',
        conversationId: 'fg-new',
        title: 'Estudio',
      });
      expect(toast.success).toHaveBeenCalledWith('Creaste Estudio e invitamos a 1 personas');
    });

    it('closes the new group directory when the panel is closed, so it does not come back open', async () => {
      await openGroupTab();
      fixture.componentInstance.openNewGroup();
      expect(fixture.componentInstance.newGroupOpen()).toBe(true);

      state.close();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(fixture.componentInstance.newGroupOpen()).toBe(false);
    });

    it('names a group left without a name "Grupo"', async () => {
      await openGroupTab();

      fixture.componentInstance.createGroup({ title: '', memberIds: ['u-ana'] });

      expect(state.target()).toEqual({ kind: 'friend', conversationId: 'fg-new', title: 'Grupo' });
    });

    it('keeps the form and says why when a block stops the group', async () => {
      chat.createFriendGroup.mockReturnValueOnce(throwError(() => forbidden()));
      await openGroupTab();
      fixture.componentInstance.openNewGroup();

      fixture.componentInstance.createGroup({ title: 'Estudio', memberIds: ['u-ana'] });

      expect(fixture.componentInstance.newGroupOpen()).toBe(true);
      expect(fixture.componentInstance.newGroupError()).toBe(
        'No podés invitar a alguien con quien hay un bloqueo.',
      );
    });
  });

  describe('broadcast from the small panel', () => {
    it('is not offered to a student', () => {
      state.open();
      fixture.detectChanges();

      expect(element.querySelector('.panel-difusion')).toBeNull();
    });

    it('is not offered to an administrator or a gestor, who have no chat', () => {
      for (const role of ['ADMIN', 'GESTOR']) {
        data.actorRole.mockReturnValue(role as never);
        const person = TestBed.createComponent(ChatPanelPageComponent);
        state.open();
        person.detectChanges();

        expect((person.nativeElement as HTMLElement).querySelector('.panel-difusion')).toBeNull();
        expect(person.componentInstance.canSendDifusion()).toBe(false);
      }
    });

    it('lets a professor open the full screen straight on the broadcast', () => {
      data.actorRole.mockReturnValue('PROFESSOR' as never);
      const professor = TestBed.createComponent(ChatPanelPageComponent);
      state.open();
      professor.detectChanges();

      const button = (professor.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        'button.panel-difusion',
      );
      expect(button).not.toBeNull();
      button?.click();

      expect(professor.componentInstance.expandedTab()).toBe('difusion');
      expect(professor.componentInstance.expanded()).toBe(true);
      professor.componentInstance.expanded.set(false);
      professor.detectChanges();
    });
  });

  describe('full screen dialog on destroy', () => {
    it('leaves no chat dialog in the body once the component is destroyed', () => {
      const fixture = TestBed.createComponent(ChatPanelPageComponent);
      state.open();
      fixture.detectChanges();
      fixture.componentInstance.expanded.set(true);
      fixture.detectChanges();
      const dialog = fixture.debugElement.query(By.css('dialog'))
        .nativeElement as HTMLDialogElement;
      expect(dialog.parentElement).toBe(document.body);

      fixture.destroy();

      expect(dialog.isConnected).toBe(false);
      expect(document.body.querySelectorAll('dialog').length).toBe(0);
    });

    it('also removes the dialog when it is destroyed without ever having been opened', () => {
      const fixture = TestBed.createComponent(ChatPanelPageComponent);
      state.open();
      fixture.detectChanges();
      const dialog = fixture.debugElement.query(By.css('dialog'))
        .nativeElement as HTMLDialogElement;

      fixture.destroy();

      expect(dialog.isConnected).toBe(false);
    });
  });

  describe('broadcast history in the full screen', () => {
    const CAMPAIGN: BroadcastSummary = {
      broadcastId: 'b1',
      name: 'Aviso de parcial',
      createdAt: '2026-10-25T09:00:00Z',
      recipientCount: 2,
      courseNames: ['Matemática'],
      messageCount: 6,
      lastMessage: null,
    };
    const DETAIL: BroadcastDetail = {
      broadcastId: 'b1',
      name: 'Aviso de parcial',
      createdAt: '2026-10-25T09:00:00Z',
      recipientCount: 2,
      courseNames: ['Matemática'],
      messageCount: 6,
      recipients: [{ userId: 'u1', courseId: 'c1' }],
    };
    const messagesPage = (page: number): BroadcastPageOf<BroadcastMessageSummary> => ({
      content: [
        {
          messageId: `m-${page}`,
          body: `Mensaje de la página ${page + 1}`,
          sentAt: '2026-10-25T10:00:00Z',
          recipientCount: 2,
          sentCount: 2,
          failedCount: 0,
        },
      ],
      page,
      size: 5,
      totalElements: 6,
      totalPages: 2,
    });
    let broadcasts: Subject<BroadcastPageOf<BroadcastSummary>>;
    let broadcastMessages: ReturnType<typeof vi.fn>;
    let professor: ComponentFixture<ChatPanelPageComponent>;
    let host: HTMLElement;
    /** The full screen is a dialog, so it is found through the component tree, not the host. */
    const section = (selector: string): HTMLElement =>
      professor.debugElement.query(By.css(selector)).nativeElement as HTMLElement;

    beforeEach(() => {
      broadcasts = new Subject();
      broadcastMessages = vi.fn((_id: string, page: number) => of(messagesPage(page)));
      Object.assign(chat, {
        broadcasts: vi.fn(() => broadcasts),
        broadcastDetail: vi.fn(() => of(DETAIL)),
        broadcastMessages,
      });
      data.actorRole.mockReturnValue('PROFESSOR' as never);
      professor = TestBed.createComponent(ChatPanelPageComponent);
      host = professor.nativeElement as HTMLElement;
      state.open();
      professor.detectChanges();
      host.querySelector<HTMLButtonElement>('button.panel-difusion')!.click();
      professor.detectChanges();
      professor.detectChanges();
    });

    it('shows a skeleton and announces the read, then the empty state', () => {
      const rail = section('.difusion-rail');
      expect(rail.querySelector('[aria-busy="true"] generic-skeleton')).not.toBeNull();
      expect(rail.querySelector('p[role="status"]')!.textContent).toContain('Cargando difusiones…');

      broadcasts.next({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
      professor.detectChanges();

      expect(rail.querySelector('generic-skeleton')).toBeNull();
      expect(rail.querySelector('p[role="status"]')!.textContent.trim()).toBe('');
      expect(rail.querySelector('generic-empty-state')!.textContent).toContain(
        'Elegí una difusión o enviá el primer mensaje.',
      );
    });

    it('pages the messages of an open campaign with the kit pager', () => {
      broadcasts.next({ content: [CAMPAIGN], page: 0, size: 20, totalElements: 1, totalPages: 1 });
      TestBed.inject(ChatDifusionHistoryService).open('b1');
      professor.detectChanges();

      const history = section('.difusion-message-history');
      expect(history.querySelector('.difusion-message-body')!.textContent).toContain(
        'Mensaje de la página 1',
      );
      const pager = professor.debugElement.query(By.directive(GenericPagination));
      expect(pager).not.toBeNull();

      (pager.componentInstance as GenericPagination).go(1);
      professor.detectChanges();

      expect(broadcastMessages).toHaveBeenLastCalledWith('b1', 1);
      expect(history.querySelector('.difusion-message-body')!.textContent).toContain(
        'Mensaje de la página 2',
      );
    });
  });

  describe('broadcast compose in the full screen', () => {
    const WHEN = '2026-11-12T10:00:00Z';
    const person = (
      userId: string,
      name: string,
      courseId: string,
      courseTag: string,
    ): PanelPersonRow => ({
      userId,
      name,
      legajo: null,
      role: 'STUDENT',
      kind: 'STUDENT_TEACHER',
      access: 'OPEN',
      existingConversationId: null,
      unread: 0,
      muted: false,
      courseId,
      courseTag,
    });
    /**
     * The directory lists a person once per course they share. Ana is listed first under a course
     * that already ended, which is how a roster really arrives; Dani only has that ended course.
     */
    const DIRECTORY: readonly PanelPersonRow[] = [
      person('ana', 'Ana Pérez', 'c3', 'QUI'),
      person('ana', 'Ana Pérez', 'c1', 'MAT'),
      person('ana', 'Ana Pérez', 'c2', 'FIS'),
      person('beto', 'Beto Gómez', 'c1', 'MAT'),
      person('caro', 'Caro Díaz', 'c2', 'FIS'),
      person('dani', 'Dani Ruiz', 'c3', 'QUI'),
    ];
    const CAMPAIGN: BroadcastSummary = {
      broadcastId: 'b1',
      name: 'Aviso de parcial',
      createdAt: WHEN,
      recipientCount: 2,
      courseNames: ['Matemática'],
      messageCount: 1,
      lastMessage: null,
    };
    const DETAIL: BroadcastDetail = {
      broadcastId: 'b1',
      name: 'Aviso de parcial',
      createdAt: WHEN,
      recipientCount: 2,
      courseNames: ['Matemática'],
      messageCount: 1,
      recipients: [
        { userId: 'ana', courseId: 'c1' },
        { userId: 'beto', courseId: 'c1' },
      ],
    };
    const created = (sent: number): BroadcastCreated => ({
      broadcastId: 'b-new',
      name: 'Aviso de parcial',
      createdAt: WHEN,
      recipientCount: 3,
      courseNames: ['Matemática', 'Física'],
      message: {
        messageId: 'm-1',
        body: 'Mañana hay parcial',
        sentAt: WHEN,
        recipientCount: 3,
        sentCount: sent,
        failedCount: 3 - sent,
        recipients: [
          {
            userId: 'ana',
            courseId: 'c1',
            channelId: 'r1',
            messageId: 'x1',
            status: 'SENT',
            error: null,
          },
          {
            userId: 'beto',
            courseId: 'c1',
            channelId: 'r2',
            messageId: 'x2',
            status: 'SENT',
            error: null,
          },
          sent === 3
            ? {
                userId: 'caro',
                courseId: 'c2',
                channelId: 'r3',
                messageId: 'x3',
                status: 'SENT',
                error: null,
              }
            : {
                userId: 'caro',
                courseId: 'c2',
                channelId: null,
                messageId: null,
                status: 'FAILED',
                error: 'NOT_ELIGIBLE',
              },
        ],
      },
    });
    const appended: BroadcastMessageResult = {
      messageId: 'm-2',
      body: 'Segundo aviso',
      sentAt: WHEN,
      recipientCount: 2,
      sentCount: 2,
      failedCount: 0,
      recipients: [],
    };
    const emptyMessages: BroadcastPageOf<BroadcastMessageSummary> = {
      content: [],
      page: 0,
      size: 5,
      totalElements: 0,
      totalPages: 1,
    };

    let professor: ComponentFixture<ChatPanelPageComponent>;
    let createBroadcast: ReturnType<typeof vi.fn>;
    let appendBroadcastMessage: ReturnType<typeof vi.fn>;
    let deleteBroadcast: ReturnType<typeof vi.fn>;

    const detect = (): void => {
      professor.detectChanges();
      professor.detectChanges();
    };
    const find = (selector: string): HTMLElement =>
      professor.debugElement.query(By.css(selector)).nativeElement as HTMLElement;
    const emit = (selector: string, output: string, value: unknown): void => {
      professor.debugElement.query(By.css(selector)).triggerEventHandler(output, value);
      detect();
    };
    const rows = (): HTMLElement[] =>
      professor.debugElement
        .queryAll(By.css('.difusion-people .difusion-person'))
        .map(row => row.nativeElement as HTMLElement);
    const nameOf = (row: HTMLElement): string =>
      row.querySelector('.difusion-person-name')!.textContent.trim();
    const names = (): string[] => rows().map(nameOf);
    const tagsOf = (name: string): string[] =>
      Array.from(
        rows()
          .find(row => nameOf(row) === name)!
          .querySelectorAll('.difusion-tag'),
      ).map(tag => tag.textContent.trim());
    const chooseCourses = (ids: string[]): void =>
      emit('app-multi-select-dropdown', 'selectionChange', ids);
    const selectAll = (checked = true): void =>
      emit('.difusion-select-all', 'checkedChange', checked);
    const clickPerson = (name: string): void => {
      rows()
        .find(row => nameOf(row) === name)!
        .querySelector<HTMLButtonElement>('.difusion-person-hit')!
        .click();
      detect();
    };
    const fill = (name: string, text: string): void => {
      emit('.difusion-name-field', 'valueChange', name);
      emit('.difusion-compose generic-textarea', 'valueChange', text);
    };
    const sendButton = (): HTMLButtonElement =>
      find('.difusion-sendbar button') as HTMLButtonElement;
    const send = (): void => {
      sendButton().click();
      detect();
    };
    const recipientsSent = (call = 0): unknown =>
      (createBroadcast.mock.calls[call][0] as { recipients: unknown }).recipients;
    const page = (): ChatPanelPageComponent => professor.componentInstance;
    /** The full screen is a dialog, so its text is read through the component tree, not the host. */
    const screen = (): string => find('.difusion-board').textContent;
    const error = (status: number): Observable<never> =>
      throwError(() => new HttpErrorResponse({ status }));
    /** A refusal as the interceptor delivers it: the contract code and the fields it names. */
    const problem = (
      status: number,
      code: string | null,
      fields: readonly string[] = [],
    ): Observable<never> =>
      throwError(
        () =>
          new ApiError(
            {
              type: 'about:blank',
              title: 'Error',
              status,
              detail: '',
              instance: '',
              requestId: 'r-1',
              ...(code ? { code } : {}),
              errors: fields.map(field => ({
                field,
                code: 'VALIDATION_INVALID_VALUE',
                params: {},
              })),
            },
            null,
          ),
      );
    const openScreen = (): void => {
      professor = TestBed.createComponent(ChatPanelPageComponent);
      state.open();
      professor.detectChanges();
      (professor.nativeElement as HTMLElement)
        .querySelector<HTMLButtonElement>('button.panel-difusion')!
        .click();
      detect();
    };

    beforeEach(() => {
      data.courses.set([...COURSES, { id: 'c3', name: 'Química', unread: 0 }]);
      data.phases.set('c3', 'ENDED');
      data.allPeople.mockReturnValue(DIRECTORY);
      data.actorRole.mockReturnValue('PROFESSOR' as never);
      data.status.set('ready');
      createBroadcast = vi.fn(() => of(created(3)));
      appendBroadcastMessage = vi.fn(() => of(appended));
      deleteBroadcast = vi.fn(() => of(undefined));
      Object.assign(chat, {
        broadcasts: vi.fn(() =>
          of({ content: [CAMPAIGN], page: 0, size: 20, totalElements: 1, totalPages: 1 }),
        ),
        broadcastDetail: vi.fn(() => of(DETAIL)),
        broadcastMessages: vi.fn(() => of(emptyMessages)),
        createBroadcast,
        appendBroadcastMessage,
        deleteBroadcast,
      });
      openScreen();
    });

    describe('the people list', () => {
      it('shows each person once, with a tag for every active course they share', () => {
        expect(names()).toEqual(['Ana Pérez', 'Beto Gómez', 'Caro Díaz']);
        expect(tagsOf('Ana Pérez')).toEqual(['MAT', 'FIS']);
        expect(tagsOf('Beto Gómez')).toEqual(['MAT']);
      });

      it('leaves out a person whose only course has ended, and the ended course of the others', () => {
        expect(names()).not.toContain('Dani Ruiz');
        expect(tagsOf('Ana Pérez')).not.toContain('QUI');
      });

      it('narrows the list to the chosen courses and restores it when none is chosen', () => {
        chooseCourses(['c2']);
        expect(names()).toEqual(['Ana Pérez', 'Caro Díaz']);

        chooseCourses(['c1']);
        expect(names()).toEqual(['Ana Pérez', 'Beto Gómez']);

        chooseCourses([]);
        expect(names()).toEqual(['Ana Pérez', 'Beto Gómez', 'Caro Díaz']);
      });

      it('narrows the list to what the sender types', () => {
        page().difusionQuery.set('gó');
        detect();

        expect(names()).toEqual(['Beto Gómez']);
      });

      it('says so when nobody is left to choose', () => {
        data.courses.set([]);
        page().difusionCourseIds.set(['c9']);
        detect();

        expect(names()).toEqual([]);
        expect(find('.difusion-empty').textContent).toContain('No hay personas en este curso.');
      });
    });

    describe('choosing who receives it', () => {
      it('checks every person once, counts them and clears them on the next pass', () => {
        selectAll();

        expect(find('.difusion-people-head .difusion-card-meta').textContent).toContain(
          '3 seleccionadas',
        );
        expect(find('.difusion-count').textContent).toContain('3 destinatarios');

        selectAll(false);

        expect(find('.difusion-people-head .difusion-card-meta').textContent).toContain(
          '0 seleccionadas',
        );
        expect(find('.difusion-count').textContent).toContain('0 destinatarios');
      });

      it('counts a person who shares two courses as one', () => {
        clickPerson('Ana Pérez');

        expect(find('.difusion-people-head .difusion-card-meta').textContent).toContain(
          '1 seleccionada',
        );
        expect(find('.difusion-count').textContent).toContain('1 destinatarios');
      });

      it('checks only the people of the chosen course, and adds those of the next one', () => {
        chooseCourses(['c2']);
        selectAll();
        expect(find('.difusion-count').textContent).toContain('2 destinatarios');

        chooseCourses(['c1']);
        selectAll();

        // Ana was already checked through the other course: three people, not four.
        expect(find('.difusion-count').textContent).toContain('3 destinatarios');
      });

      it('unchecks one person by clicking their row again', () => {
        selectAll();

        clickPerson('Beto Gómez');

        expect(find('.difusion-count').textContent).toContain('2 destinatarios');
      });
    });

    describe('sending a new campaign', () => {
      it('does not let a send start without a name, a text and at least one person', () => {
        expect(sendButton().disabled).toBe(true);

        fill('Aviso de parcial', 'Mañana hay parcial');
        expect(sendButton().disabled).toBe(true);

        selectAll();
        expect(sendButton().disabled).toBe(false);

        fill('', 'Mañana hay parcial');
        expect(sendButton().disabled).toBe(true);

        fill('Aviso de parcial', '   ');
        expect(sendButton().disabled).toBe(true);
      });

      it('sends each person once, through an active course, never through the one that ended', () => {
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();

        expect(createBroadcast).toHaveBeenCalledTimes(1);
        expect(createBroadcast.mock.calls[0][0]).toEqual({
          name: 'Aviso de parcial',
          body: 'Mañana hay parcial',
          recipients: [
            { userId: 'ana', courseId: 'c1' },
            { userId: 'beto', courseId: 'c1' },
            { userId: 'caro', courseId: 'c2' },
          ],
        });
        expect(JSON.stringify(recipientsSent())).not.toContain('c3');
      });

      it('writes through the course the sender filtered by, when the person shares several', () => {
        chooseCourses(['c2']);
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();

        expect(recipientsSent()).toEqual([
          { userId: 'ana', courseId: 'c2' },
          { userId: 'caro', courseId: 'c2' },
        ]);
      });

      it('keeps the people already checked when the filter changes before sending', () => {
        chooseCourses(['c1']);
        selectAll();
        chooseCourses(['c2']);
        fill('Aviso de parcial', 'Mañana hay parcial');

        send();

        expect(recipientsSent()).toEqual([
          { userId: 'ana', courseId: 'c2' },
          { userId: 'beto', courseId: 'c1' },
        ]);
      });

      it('sends with a key, and a second send of the same attempt carries the same one', () => {
        createBroadcast.mockReturnValueOnce(error(500)).mockReturnValueOnce(of(created(3)));
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();
        send();

        const first = createBroadcast.mock.calls[0][1] as string;
        expect(first).toMatch(/^[0-9a-f-]{36}$/);
        expect(createBroadcast.mock.calls[1][1]).toBe(first);
      });

      it('uses a new key for the next campaign', () => {
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();
        send();

        find('.difusion-rail-head button').click();
        detect();
        fill('Otro aviso', 'Otro texto');
        selectAll();
        send();

        expect(createBroadcast).toHaveBeenCalledTimes(2);
        expect(createBroadcast.mock.calls[1][1]).not.toBe(createBroadcast.mock.calls[0][1]);
      });

      it('clears the text, announces how many got it and opens the campaign it created', () => {
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();

        expect(page().difusionDraft()).toBe('');
        expect(toast.success).toHaveBeenCalledWith('Enviaste el mensaje a 3 personas');
        expect(toast.warning).not.toHaveBeenCalled();
        expect(page().difusionThread()?.broadcastId).toBe('b-new');
        expect(page().difusionAudienceLocked()).toBe(true);
      });

      it('warns how many got it and names who did not when some recipients fail', () => {
        createBroadcast.mockReturnValue(of(created(2)));
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();

        expect(toast.warning).toHaveBeenCalledWith('Llegó a 2 de 3 personas');
        expect(toast.success).not.toHaveBeenCalled();
        expect(screen()).toContain('No llegó a: Caro Díaz.');
        // The technical reason of the failure is never put in front of the sender.
        expect(screen()).not.toContain('NOT_ELIGIBLE');
      });

      it('sends with Enter and leaves Shift+Enter for a new line', () => {
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        emit(
          '.difusion-compose generic-textarea',
          'keydown',
          new KeyboardEvent('keydown', {
            key: 'Enter',
            shiftKey: true,
          }),
        );
        expect(createBroadcast).not.toHaveBeenCalled();

        emit(
          '.difusion-compose generic-textarea',
          'keydown',
          new KeyboardEvent('keydown', {
            key: 'Enter',
          }),
        );
        expect(createBroadcast).toHaveBeenCalledTimes(1);
      });

      it('keeps the text and the people checked when the send fails', () => {
        createBroadcast.mockReturnValue(error(500));
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();

        expect(page().difusionDraft()).toBe('Mañana hay parcial');
        expect(page().difusionSelectedRecipients().size).toBe(3);
        expect(page().difusionThread()).toBeNull();
        expect(toast.success).not.toHaveBeenCalled();
        expect(sendButton().disabled).toBe(false);
      });

      it.each([
        [400, 'Revisá el nombre, el mensaje y las personas elegidas.'],
        [422, 'Revisá el nombre, el mensaje y las personas elegidas.'],
        [403, 'Solo quien creó la difusión puede seguir escribiéndole.'],
        [404, 'Esta difusión ya no existe.'],
        [409, 'La difusión cambió mientras la enviabas.'],
        [500, 'No pudimos enviar el mensaje de la difusión.'],
        [0, 'No pudimos enviar el mensaje de la difusión.'],
      ])('explains a %i in words the sender can act on', (status, words) => {
        createBroadcast.mockReturnValue(error(status));
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();

        expect(screen()).toContain(words);
        expect(toast.error).not.toHaveBeenCalled();
      });

      it('clears the explanation of a failure when the next send starts', () => {
        createBroadcast.mockReturnValueOnce(error(500)).mockReturnValueOnce(of(created(3)));
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();
        send();
        expect(screen()).toContain('No pudimos enviar el mensaje de la difusión.');

        send();

        expect(page().difusionError()).toBeNull();
        expect(screen()).not.toContain('No pudimos enviar el mensaje de la difusión.');
      });

      it('tells a double click that the first send is still going, not that the campaign changed', () => {
        createBroadcast.mockReturnValue(problem(409, 'NOTIFICATIONS_CHAT_SEND_IN_PROGRESS'));
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();

        expect(screen()).toContain('Tu difusión ya se está enviando.');
        expect(screen()).not.toContain('La difusión cambió mientras la enviabas.');
      });

      it('keeps the key of a send that is still going, so the retry gets its stored result', () => {
        createBroadcast
          .mockReturnValueOnce(problem(409, 'NOTIFICATIONS_CHAT_SEND_IN_PROGRESS'))
          .mockReturnValueOnce(of(created(3)));
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();
        send();

        expect(createBroadcast.mock.calls[1][1]).toBe(createBroadcast.mock.calls[0][1]);
        expect(toast.success).toHaveBeenCalledWith('Enviaste el mensaje a 3 personas');
      });

      it('keeps the text of the conflict of a campaign that changed for any other 409', () => {
        createBroadcast.mockReturnValue(problem(409, 'NOTIFICATIONS_CHAT_COURSE_ARCHIVED'));
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();

        expect(screen()).toContain('La difusión cambió mientras la enviabas.');
      });

      it.each([
        [['recipients.user_id'], 'ya no está en un curso tuyo que siga activo'],
        [['recipients.course_id'], 'ya no está en un curso tuyo que siga activo'],
        [['recipients'], 'Elegí entre 1 y 500 personas'],
        [['name'], 'es obligatorio y llega hasta 120 caracteres'],
        [['body'], 'es obligatorio y llega hasta 2000 caracteres'],
        [['something.else'], 'Revisá el nombre, el mensaje y las personas elegidas.'],
        [[], 'Revisá el nombre, el mensaje y las personas elegidas.'],
      ])('names what a 400 on %j asks the sender to fix', (fields, words) => {
        createBroadcast.mockReturnValue(problem(400, 'VALIDATION_ERROR', fields));
        fill('Aviso de parcial', 'Mañana hay parcial');
        selectAll();

        send();

        expect(screen()).toContain(words);
        expect(page().difusionDraft()).toBe('Mañana hay parcial');
      });
    });

    describe('the limits of the server', () => {
      const EVERYBODY = Array.from({ length: 501 }, (_, index) =>
        person(`u${index}`, `Persona ${index}`, 'c1', 'MAT'),
      );
      const instanceOf = <T>(selector: string): T =>
        professor.debugElement.query(By.css(selector)).componentInstance as T;

      beforeEach(() => {
        professor.destroy();
        data.allPeople.mockReturnValue(EVERYBODY);
        openScreen();
      });

      it('does not let 501 people be sent and says how many to take out', () => {
        fill('Aviso general', 'Hola a todos');
        selectAll();

        expect(sendButton().disabled).toBe(true);
        expect(screen()).toContain('Elegiste 501 personas');
        expect(screen()).toContain('Sacá 1 para poder enviar.');
      });

      it('sends nothing from the keyboard either while over the limit', () => {
        fill('Aviso general', 'Hola a todos');
        selectAll();

        emit(
          '.difusion-compose generic-textarea',
          'keydown',
          new KeyboardEvent('keydown', { key: 'Enter' }),
        );

        expect(createBroadcast).not.toHaveBeenCalled();
      });

      it('lets exactly 500 people be sent and drops the warning', () => {
        fill('Aviso general', 'Hola a todos');
        selectAll();

        clickPerson('Persona 0');

        expect(sendButton().disabled).toBe(false);
        expect(screen()).not.toContain('Elegiste');
        send();
        expect((recipientsSent() as unknown[]).length).toBe(500);
      });

      it('stops the name at 120 characters and the text at 2000, as the server counts them', () => {
        expect(instanceOf<GenericInput>('.difusion-name-field').maxlength()).toBe(120);
        expect(instanceOf<GenericTextarea>('.difusion-compose generic-textarea').maxLength()).toBe(
          2000,
        );
      });
    });

    describe('what the fields tell the sender', () => {
      const instanceOf = <T>(selector: string): T =>
        professor.debugElement.query(By.css(selector)).componentInstance as T;

      it('gives the message field a name a screen reader can read', () => {
        const label = find('.difusion-compose label') as HTMLLabelElement;
        const field = find('.difusion-compose textarea') as HTMLTextAreaElement;

        expect(label.textContent.trim()).toBe('Mensaje');
        expect(field.id).not.toBe('');
        expect(label.htmlFor).toBe(field.id);
      });

      it('counts the characters of the message against its limit, in the language of the screen', () => {
        const area = instanceOf<GenericTextarea>('.difusion-compose generic-textarea');
        expect(area.showCount()).toBe(true);
        // The kit fills {used} and {max} itself; its own default text is Spanish whatever the locale.
        expect(area.countLabel()).toBe('Usaste {used} de {max} caracteres');

        emit('.difusion-compose generic-textarea', 'valueChange', 'Hola');

        expect(find('.difusion-compose').textContent).toMatch(/4\s*\/\s*2000/);
      });

      it('says how long the name may be', () => {
        expect(instanceOf<GenericInput>('.difusion-name-field').hint()).toBe(
          'Hasta 120 caracteres.',
        );
      });

      it('announces how many people are chosen and how many will receive it as they change', () => {
        expect(find('.difusion-people-head .difusion-card-meta').getAttribute('role')).toBe(
          'status',
        );
        expect(find('.difusion-count').getAttribute('role')).toBe('status');
      });
    });

    describe('continuing a campaign that is open', () => {
      const open = (): void => {
        TestBed.inject(ChatDifusionHistoryService).open('b1');
        detect();
      };

      it('shows its own audience checked and refuses to change it', () => {
        open();

        expect(page().difusionAudienceLocked()).toBe(true);
        expect(page().difusionSelectedRecipients()).toEqual(new Set(['ana', 'beto']));
        expect(find('.difusion-people-head').textContent).toContain(
          'Una difusión siempre escribe a las mismas personas.',
        );

        // Opening a campaign filters the list to its courses: Beto is there, already checked.
        expect(names()).toEqual(['Ana Pérez', 'Beto Gómez']);
        clickPerson('Beto Gómez');
        selectAll(false);

        expect(page().difusionSelectedRecipients()).toEqual(new Set(['ana', 'beto']));
        expect(find('.difusion-count').textContent).toContain('2 destinatarios');
      });

      it('sends the next message to that audience with its own key, and creates nothing', () => {
        open();
        emit('.difusion-compose generic-textarea', 'valueChange', 'Segundo aviso');

        send();

        expect(createBroadcast).not.toHaveBeenCalled();
        expect(appendBroadcastMessage).toHaveBeenCalledTimes(1);
        expect(appendBroadcastMessage.mock.calls[0][0]).toBe('b1');
        expect(appendBroadcastMessage.mock.calls[0][1]).toBe('Segundo aviso');
        expect(appendBroadcastMessage.mock.calls[0][2]).toMatch(/^[0-9a-f-]{36}$/);
        expect(toast.success).toHaveBeenCalledWith('Enviaste el mensaje a 2 personas');
        expect(page().difusionDraft()).toBe('');
      });

      it('retries the same message with the same key after a failure', () => {
        appendBroadcastMessage.mockReturnValueOnce(error(500)).mockReturnValueOnce(of(appended));
        open();
        emit('.difusion-compose generic-textarea', 'valueChange', 'Segundo aviso');

        send();
        send();

        expect(appendBroadcastMessage.mock.calls[1][2]).toBe(
          appendBroadcastMessage.mock.calls[0][2],
        );
      });

      it('goes back to a blank new campaign, with the list free again', () => {
        open();

        find('.difusion-rail-head button').click();
        detect();

        expect(page().difusionThread()).toBeNull();
        expect(page().difusionAudienceLocked()).toBe(false);
        expect(page().difusionSelectedRecipients().size).toBe(0);
        expect(page().difusionName()).toBe('');
        expect(names()).toEqual(['Ana Pérez', 'Beto Gómez', 'Caro Díaz']);
      });
    });

    describe('deleting a campaign', () => {
      const askToDelete = (): void => {
        find('.difusion-rail-delete').click();
        detect();
      };

      it('asks first and sends nothing to the server until the sender confirms', () => {
        askToDelete();

        expect(page().difusionDeleteOpen()).toBe(true);
        expect(page().difusionToDelete()?.broadcastId).toBe('b1');
        expect(deleteBroadcast).not.toHaveBeenCalled();
      });

      it('removes it from the history only after the server deleted it', () => {
        askToDelete();

        page().confirmDeleteDifusion();
        detect();

        expect(deleteBroadcast).toHaveBeenCalledWith('b1');
        expect(toast.success).toHaveBeenCalledWith('Eliminaste la difusión Aviso de parcial');
        expect(page().difusionHistory()).toEqual([]);
        expect(page().difusionDeleteOpen()).toBe(false);
      });

      it('keeps it in the history and says so when the server could not delete it', () => {
        deleteBroadcast.mockReturnValue(error(500));
        askToDelete();

        page().confirmDeleteDifusion();
        detect();

        expect(toast.error).toHaveBeenCalledWith(
          'No pudimos eliminar la difusión. Sigue en tu historial: probá de nuevo en un momento.',
        );
        expect(
          page()
            .difusionHistory()
            .map(item => item.broadcastId),
        ).toEqual(['b1']);
        expect(page().difusionDeleteOpen()).toBe(false);
      });

      it('returns to a blank new campaign when the one that was open is deleted', () => {
        TestBed.inject(ChatDifusionHistoryService).open('b1');
        detect();
        askToDelete();

        page().confirmDeleteDifusion();
        detect();

        expect(page().difusionThread()).toBeNull();
        expect(page().difusionAudienceLocked()).toBe(false);
      });

      it('leaves the history alone when the sender backs out', () => {
        askToDelete();

        page().setDifusionDeleteOpen(false);
        detect();

        expect(page().difusionDeleteOpen()).toBe(false);
        expect(deleteBroadcast).not.toHaveBeenCalled();
        expect(page().difusionHistory()).toHaveLength(1);
      });
    });
  });

  describe('friend groups (HU-06)', () => {
    const INVITATION: GroupInvitation = {
      invitationId: 'inv-1',
      channelId: 'fg-1',
      groupTitle: 'Estudio',
      inviterId: 'ana',
      inviterName: 'Ana Gómez',
      invitedAt: '2026-10-23T12:00:00Z',
    };

    async function openWithInvitation(): Promise<void> {
      invitations.invitations.set([INVITATION]);
      data.courses.set(COURSES);
      data.status.set('ready');
      state.open();
      state.selectTab('requests');
      fixture.detectChanges();
      await fixture.whenStable();
    }

    it('reads the invitations when the panel opens and shows them in the requests tab', async () => {
      await openWithInvitation();

      expect(invitations.load).toHaveBeenCalled();
      const tab = element.querySelector('app-chat-panel-requests')?.textContent ?? '';
      expect(tab).toContain('Ana Gómez');
      expect(tab).toContain('Te invitó a Estudio');
    });

    it('hides the invitations while searching', async () => {
      await openWithInvitation();
      state.setQuery('ana');
      fixture.detectChanges();

      expect(element.querySelector('app-chat-panel-requests')).toBeNull();
    });

    it('accepting joins the group and shows the group tab', async () => {
      await openWithInvitation();

      fixture.componentInstance.acceptInvitation(INVITATION);

      expect(invitations.accept).toHaveBeenCalledWith('inv-1');
      expect(state.tab()).toBe('group');
      expect(toast.success).toHaveBeenCalledWith('Te sumaste a Estudio');
    });

    it('reports an answer that failed', async () => {
      invitations.decline.mockReturnValueOnce(throwError(() => new Error('nope')));
      await openWithInvitation();

      fixture.componentInstance.declineInvitation(INVITATION);

      expect(toast.error).toHaveBeenCalledWith(
        'No se pudo responder la invitación. Intentá de nuevo.',
      );
    });

    it('counts the received requests and the invitations on the requests tab', async () => {
      requests.inbox.set({ requests: [], total: 2 });
      await openWithInvitation();

      expect(fixture.componentInstance.pendingRequests()).toBe(3);
      expect(requests.load).toHaveBeenCalled();
    });

    it('accepting a message request opens its conversation', async () => {
      await openWithInvitation();

      fixture.componentInstance.acceptRequest({
        requestId: 'r-1',
        channelId: 'room-r-1',
        requesterId: 'ana',
        requesterName: 'Ana Gómez',
        requesterRole: 'STUDENT',
        preview: 'Hola',
        requestedAt: '2026-10-23T12:00:00Z',
        folder: 'INBOX',
        sharedCourses: [],
      });

      expect(requests.accept).toHaveBeenCalledWith('r-1');
      expect(state.target()).toEqual({ kind: 'direct', conversationId: 'room-r-1' });
      expect(toast.success).toHaveBeenCalledWith('Aceptaste la solicitud');
    });

    it('opens a friend group as a conversation titled with its name', async () => {
      state.open();
      state.openTarget({ kind: 'friend', conversationId: 'fg-1', title: 'Estudio' });
      fixture.detectChanges();
      await fixture.whenStable();

      const conversation = element.querySelector('.stub-direct');
      expect(conversation?.textContent).toContain('fg-1');
      expect(conversation?.getAttribute('data-group')).toBe('Estudio');
    });
  });

  describe('pending target from a notification', () => {
    const DIRECT_ID = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';
    const conversation = (
      id: string,
      courseId: string | null,
      kind: Conversation['kind'] = 'STUDENT_PAIR',
    ): Conversation => ({
      id,
      kind,
      courseId,
      access: 'OPEN',
      canWrite: true,
      archive: {
        archiveEffect: 'NONE',
        aiInteractionsPreserved: false,
        pendingModerationKept: false,
      },
      memberIds: [],
      muted: false,
    });

    it('waits for the data before resolving the target', async () => {
      data.courses.set(COURSES);
      data.conversations.set([conversation(DIRECT_ID, 'c2')]);
      state.openFromUrl(`/chat/direct/${DIRECT_ID}`);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(state.pendingTarget()).not.toBeNull();
      expect(state.target()).toBeNull();
    });

    it('opens a direct conversation in the course it belongs to', async () => {
      data.courses.set(COURSES);
      data.conversations.set([conversation(DIRECT_ID, 'c2')]);
      data.status.set('ready');
      state.openFromUrl(`/chat/direct/${DIRECT_ID}`);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(state.courseId()).toBe('c2');
      expect(state.tab()).toBe('individual');
      expect(state.target()).toEqual({ kind: 'direct', conversationId: DIRECT_ID });
      expect(state.pendingTarget()).toBeNull();
    });

    it('opens a global direct chat, bound to no course, without changing the course', async () => {
      data.courses.set(COURSES);
      data.conversations.set([conversation(DIRECT_ID, null, 'DIRECT')]);
      data.status.set('ready');
      state.selectCourse('c1');
      state.openFromUrl(`/chat/${DIRECT_ID}`);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(state.courseId()).toBe('c1');
      expect(state.tab()).toBe('individual');
      expect(state.target()).toEqual({ kind: 'direct', conversationId: DIRECT_ID });
      expect(state.pendingTarget()).toBeNull();
    });

    it('opens a friend group on the group tab with its name', async () => {
      data.courses.set(COURSES);
      data.conversations.set([conversation(DIRECT_ID, null, 'FRIEND_GROUP')]);
      data.roomNames.set(new Map([[DIRECT_ID, 'Estudio de Física']]));
      data.status.set('ready');
      state.openFromUrl(`/chat/${DIRECT_ID}`);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(state.tab()).toBe('group');
      expect(state.target()).toEqual({
        kind: 'friend',
        conversationId: DIRECT_ID,
        title: 'Estudio de Física',
      });
    });

    it('shows the list, not the chat open before, when the target cannot be found', async () => {
      data.courses.set(COURSES);
      data.conversations.set([conversation('other-room', 'c1')]);
      data.status.set('ready');
      state.openTarget({ kind: 'direct', conversationId: 'other-room' });
      state.openFromUrl(`/chat/${DIRECT_ID}`);
      fixture.detectChanges();
      await fixture.whenStable();
      data.status.set('ready');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(state.pendingTarget()).toBeNull();
      expect(state.target()).toBeNull();
    });

    it('opens a course room on the group tab', async () => {
      data.courses.set([...COURSES, { id: DIRECT_ID, name: 'Química', unread: 0 }]);
      data.status.set('ready');
      state.openFromUrl(`/chat/courses/${DIRECT_ID}`);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(state.courseId()).toBe(DIRECT_ID);
      expect(state.tab()).toBe('group');
      expect(state.target()).toEqual({ kind: 'course', courseId: DIRECT_ID });
    });

    it('opens the course room on the message a mention points at (HU3/16)', async () => {
      const messageId = '9a1c2d3e-4f50-4a6b-8c7d-0e1f2a3b4c5d';
      data.courses.set([...COURSES, { id: DIRECT_ID, name: 'Química', unread: 0 }]);
      data.status.set('ready');
      state.openFromUrl(`/chat/courses/${DIRECT_ID}?message=${messageId}`);
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      const room = (fixture.nativeElement as HTMLElement).querySelector('.stub-course');
      expect(room?.getAttribute('data-message')).toBe(messageId);
    });

    it('reloads once when the direct conversation is not known yet, then gives up', async () => {
      data.courses.set(COURSES);
      data.status.set('ready');
      state.openFromUrl(`/chat/direct/${DIRECT_ID}`);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(data.reload).toHaveBeenCalledTimes(1);

      data.status.set('ready');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(data.reload).toHaveBeenCalledTimes(1);
      expect(state.pendingTarget()).toBeNull();
      expect(state.target()).toBeNull();
    });

    it('drops the pending target when the data failed to load', async () => {
      data.status.set('error');
      state.openFromUrl(`/chat/courses/${DIRECT_ID}`);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(state.pendingTarget()).toBeNull();
    });
  });

  it('keeps the list and the form with a generic text when the request fails unexpectedly', () => {
    data.courses.set(COURSES);
    data.status.set('ready');
    chat.requestHandler = (): Observable<{ requestId: string }> =>
      throwError(() => new Error('boom'));
    fixture.componentInstance.openResult(ANA);

    fixture.componentInstance.sendFirstMessage('Hola');

    expect(fixture.componentInstance.firstMessageError()).toBe(
      'No pudimos enviar la solicitud. Probá de nuevo en un rato.',
    );
    expect(state.target()).toBeNull();
    expect(state.view()).toBe('list');
  });

  // ── Presence wiring (HU3/18 T07) ───────────────────────────────────────────

  describe('presence', () => {
    let presence: PresenceServiceStub;

    beforeEach(() => {
      presence = TestBed.inject(PresenceService) as unknown as PresenceServiceStub;
    });

    async function openListWith(entries: readonly [string, PresenceStatus][]): Promise<void> {
      presence.presenceState.set(new Map(entries));
      data.courses.set(COURSES);
      data.status.set('ready');
      state.open();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      await fixture.whenStable();
    }

    it('asks for the counterparts of the listed rows in one batch', async () => {
      await openListWith([]);

      expect(presence.watchUsers).toHaveBeenCalledWith('chat-panel', ['u-ana']);
    });

    it('stops asking for presence once the panel is closed', async () => {
      await openListWith([]);
      presence.watchUsers.mockClear();

      state.close();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(presence.watchUsers).toHaveBeenCalledWith('chat-panel', []);
    });

    it('shows the dot of an online person in the list', async () => {
      await openListWith([['u-ana', 'ONLINE']]);

      expect(element.querySelector('app-presence-dot .presence-online')).not.toBeNull();
      expect(element.textContent).toContain('En línea');
    });

    it('shows no indicator when the presence of that person is UNKNOWN', async () => {
      await openListWith([['u-ana', 'UNKNOWN']]);

      expect(element.querySelector('app-presence-dot .presence')).toBeNull();
      expect(element.textContent).not.toContain('Desconectado');
    });
  });
});

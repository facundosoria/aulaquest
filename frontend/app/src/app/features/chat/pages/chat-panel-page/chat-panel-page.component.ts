import { OverlayContainer } from '@angular/cdk/overlay';
import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, Subscription, finalize } from 'rxjs';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericInput,
  GenericPagination,
  GenericSearchField,
  GenericSegmentedOption,
  GenericSkeleton,
  GenericTextarea,
} from '@2026-p4-fe/ui';
import { CountBubbleDirective } from '../../../../shared/ui/count-bubble/count-bubble.directive';

import { AuthService } from '../../../../core/auth/auth.service';
import { RegionalFormatService } from '../../../../core/format/regional-format.service';
import { userErrorMessage } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { MultiSelectDropdownComponent } from '../../../../shared/ui/multi-select-dropdown/multi-select-dropdown.component';
import { MultiSelectOption } from '../../../../shared/ui/multi-select-dropdown/multi-select-dropdown.models';
import { CHAT_COMPACT_LAYOUT } from '../../data-access/chat-layout.token';
import { resolvePendingTarget } from '../../data-access/chat-notification-target';
import {
  ChatDifusionHistoryService,
  DifusionHistoryItem,
} from '../../data-access/chat-difusion-history.service';
import { ChatPanelDataService } from '../../data-access/chat-panel-data.service';
import { BROADCAST_MESSAGES_PAGE_SIZE, ChatService } from '../../data-access/chat.service';
import { difusionErrorText } from '../../data-access/chat-difusion-errors';
import {
  DIFUSION_MAX_BODY_LENGTH,
  DIFUSION_MAX_NAME_LENGTH,
  DIFUSION_MAX_RECIPIENTS,
} from '../../data-access/chat-difusion.limits';
import {
  DifusionPerson,
  difusionTargets,
  groupDifusionPeople,
  isInCourses,
} from '../../data-access/chat-difusion-people.logic';
import { PanelRow, tabUnread } from '../../data-access/chat-panel.logic';
import {
  ChatPanelTab,
  ChatRoleFilter,
  PanelDirectoryPerson,
  PanelPersonRow,
  PanelSearchResult,
} from '../../data-access/chat-panel.models';
import { ChatPanelStateService } from '../../data-access/chat-panel-state.service';
import { ChatDirectorySearchService } from '../../data-access/chat-directory-search.service';
import { ChatGroupInvitationsService } from '../../data-access/chat-group-invitations.service';
import { NotificationsService } from '../../../notifications/data-access/services/notifications.service';
import { ChatMessageRequestsService } from '../../data-access/chat-message-requests.service';
import {
  BroadcastRecipient,
  CreateFriendGroupRequest,
  GroupInvitation,
  MessageRequest,
  MessageRequestFolder,
  ParticipantRole,
} from '../../data-access/chat.models';
import { NotePerson } from '../../data-access/notes.models';
import { PresenceService } from '../../data-access/presence.service';
import { ChatPanelListComponent } from '../../ui/chat-panel-list/chat-panel-list.component';
import { ChatPanelSearchResultsComponent } from '../../ui/chat-panel-search-results/chat-panel-search-results.component';
import { ChatPanelComponent } from '../../ui/chat-panel/chat-panel.component';
import { ChatPanelRequestsComponent } from '../../ui/chat-panel-requests/chat-panel-requests.component';
import { ChatBroadcastIconComponent } from '../../ui/chat-broadcast-icon/chat-broadcast-icon.component';
import { ChatComposeListComponent } from '../../ui/chat-compose-list/chat-compose-list.component';
import { ChatFirstMessageComponent } from '../../ui/chat-first-message/chat-first-message.component';
import { ChatMuteToggleComponent } from '../../ui/chat-mute-toggle/chat-mute-toggle.component';
import { PickablePerson } from '../../ui/chat-people-picker/chat-people-picker.component';
import { CourseChannelPageComponent } from '../course-channel-page/course-channel-page.component';
import { DirectConversationPageComponent } from '../direct-conversation-page/direct-conversation-page.component';
import { ChatNotesComponent } from '../chat-notes/chat-notes.component';

/** Key this container registers its presence watch under. */
const PRESENCE_OWNER = 'chat-panel';

/** Status the list consumes: the data layer `'idle'` folds into `'loading'`. */
type ChatPanelListStatus = 'loading' | 'ready' | 'error';

/**
 * Container of the floating chat panel: pulls the rows and the unread totals from
 * `ChatPanelDataService`, holds the view state in `ChatPanelStateService` and wires both children.
 * There is no course picker: the individual and group tabs list every course at once, each row
 * tagged with its course, and the requests tab holds what waits for an answer. The people search
 * covers the caller's course rosters: the container never reads a global directory, so a student
 * session stays inside its courses.
 */
/** A tab of the panel and how many things are new in it. */
interface PanelTabOption extends GenericSegmentedOption {
  readonly count: number;
}

@Component({
  selector: 'app-chat-panel-page',
  standalone: true,
  imports: [
    ChatPanelComponent,
    ChatPanelRequestsComponent,
    ChatComposeListComponent,
    ChatFirstMessageComponent,
    ChatMuteToggleComponent,
    ChatNotesComponent,
    ChatPanelListComponent,
    ChatPanelSearchResultsComponent,
    CountBubbleDirective,
    CourseChannelPageComponent,
    DirectConversationPageComponent,
    GenericBadge,
    GenericButtonStyle,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    ChatBroadcastIconComponent,
    MultiSelectDropdownComponent,
    GenericTextarea,
    TPipe,
  ],
  // The hosted conversation views were drawn for a full page: tell them they live in the panel.
  providers: [{ provide: CHAT_COMPACT_LAYOUT, useValue: true }],
  templateUrl: './chat-panel-page.component.html',
  styleUrls: ['./chat-panel-page.component.css', './chat-panel-page.forms.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatPanelPageComponent {
  readonly state = inject(ChatPanelStateService);
  readonly data = inject(ChatPanelDataService);
  readonly invitations = inject(ChatGroupInvitationsService);
  readonly requests = inject(ChatMessageRequestsService);

  /** Something waiting for an answer could not be read: an empty list may not mean there is none. */
  readonly requestsFailed = computed(() => this.requests.failed() || this.invitations.failed());

  /** Reads the requests and the invitations again. */
  retryRequests(): void {
    this.invitations.load();
    this.requests.load();
  }
  private readonly notifications = inject(NotificationsService);

  private readonly presence = inject(PresenceService);
  private readonly auth = inject(AuthService);
  private readonly toast = inject(ToastService);
  private readonly chat = inject(ChatService);
  private readonly directorySearch = inject(ChatDirectorySearchService);
  private readonly difusionHistoryStore = inject(ChatDifusionHistoryService);
  private readonly regional = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly document = inject(DOCUMENT);
  private readonly overlays = inject(OverlayContainer);

  readonly isAdmin = computed(() => this.data.actorRole() === 'ADMIN');
  readonly isProfessor = computed(() => this.data.actorRole() === 'PROFESSOR');
  /**
   * A diffusion is a private message to each person, so it belongs to whoever has a chat:
   * professors. Administrators and gestores have none, and the server answers them 403.
   */
  readonly canSendDifusion = computed(() => this.isProfessor());
  /** Role filter the Notes strip follows. The panel itself no longer filters by role. */
  readonly roleFilter = signal<ChatRoleFilter>('ALL');
  /** Classmates of the selected course. Users authorizes each one on `GET /users/notes`. */
  readonly notesRoster = computed<readonly NotePerson[]>(() => {
    const courseId = this.state.courseId();
    const roster = courseId ? (this.data.rosters().get(courseId) ?? []) : [];
    return roster.map(person => ({
      userId: person.userId,
      name: person.name,
      role: person.role,
    }));
  });

  /** People of every course the caller may write to, each tagged with its course. */
  readonly directoryPeople = computed<readonly PanelPersonRow[]>(() => this.data.allPeople());

  /** Whether the "Nuevo grupo" form is on screen (HU-06). */
  readonly newGroupOpen = signal(false);
  /** True while the group is being created. */
  readonly creatingGroup = signal(false);
  /** Why the last attempt to create a group failed; null when nothing failed. */
  readonly newGroupError = signal<string | null>(null);

  /** Person a first message is being written to; null while that form is closed. */
  readonly firstMessageTo = signal<{
    readonly userId: string;
    readonly name: string;
    readonly courseId: string | null;
  } | null>(null);
  /** Why the last first message could not be sent; null when nothing failed. */
  readonly firstMessageError = signal<string | null>(null);

  /**
   * People the "+" directory lists, once each and never the caller. Typing searches every student and
   * professor of the platform; with nothing typed it suggests the people of the caller's courses.
   */
  readonly composePeople = computed<readonly PanelDirectoryPerson[]>(() => {
    const self = this.auth.currentUser()?.id ?? null;
    const seen = new Set<string>();
    const people: PanelDirectoryPerson[] = [];
    const source = this.isSearching() ? this.searchResults() : this.directoryPeople();
    for (const person of source) {
      if (!person.userId || person.userId === self || seen.has(person.userId)) continue;
      seen.add(person.userId);
      people.push(person);
    }
    return people;
  });

  /**
   * People the caller may invite to a friend group: students and professors of their courses, never
   * themselves. Admins belong to no course, so they are not offered.
   */
  readonly groupCandidates = computed<readonly PickablePerson[]>(() => {
    const self = this.auth.currentUser()?.id ?? null;
    return this.directoryPeople()
      .filter(
        person =>
          person.userId !== self && (person.role === 'STUDENT' || person.role === 'PROFESSOR'),
      )
      .map(person => ({
        userId: person.userId,
        name: person.name,
        role: person.role,
        courseTag: person.courseTag ?? null,
      }));
  });

  /** Group rooms of every course, followed by the friend groups. */
  readonly groupRows = computed<readonly PanelRow[]>(() => this.data.allGroupRows());

  /** Person or room open on the right. The full-screen header uses it instead of "Mensajes". */
  readonly openRoomTitle = computed(() => {
    const target = this.state.target();
    if (target === null) return null;
    if (target.kind === 'friend') return target.title;
    if (target.kind === 'course') {
      return this.data.courses().find(course => course.id === target.courseId)?.name ?? null;
    }
    return (
      this.directoryPeople().find(person => person.existingConversationId === target.conversationId)
        ?.name ?? null
    );
  });

  /**
   * Counterparts of the listed rows, whose presence the panel shows. Read as one
   * batch per refresh (HU3/18 T07), never one call per row.
   */
  readonly listedPeerIds = computed<readonly string[]>(() =>
    this.directoryPeople().map(person => person.userId),
  );

  /** Presence of the listed people, keyed by user id. */
  readonly presenceByUser = this.presence.presence;

  readonly individualUnread = computed(() =>
    this.directoryPeople().reduce((total, person) => total + person.unread, 0),
  );
  readonly groupUnread = computed(() => tabUnread(this.groupRows()));

  /** What waits for the caller's answer: received message requests and group invitations. */
  readonly pendingRequests = computed(
    () => this.requests.inbox().total + this.invitations.invitations().length,
  );

  /** Folder of the requests tab on screen. */
  readonly requestsFolder = signal<MessageRequestFolder>('INBOX');

  /** Requests and invitations whose answer is in flight. */
  readonly answering = computed<ReadonlySet<string>>(
    () => new Set([...this.requests.pending(), ...this.invitations.pending()]),
  );

  /**
   * Individuales, Grupales and Solicitudes, with what is new in each. Admins only chat 1:1. The count
   * is not part of the label: the tab draws it as a small red bubble on its corner.
   */
  readonly tabOptions = computed<PanelTabOption[]>(() => {
    this.i18n.lang();
    const tab = (value: ChatPanelTab, count: number): PanelTabOption => ({
      value,
      label: this.i18n.t(`chat.panel.tabs.${value}`),
      count,
    });
    if (this.isAdmin()) {
      return [tab('individual', this.individualUnread())];
    }
    return [
      tab('individual', this.individualUnread()),
      tab('group', this.groupUnread()),
      tab('requests', this.pendingRequests()),
    ];
  });

  /** Conversations with something unread, for the footer of the panel. */
  readonly unreadConversations = computed(
    () =>
      this.directoryPeople().filter(person => person.unread > 0).length +
      this.groupRows().filter(row => row.unread > 0).length,
  );

  readonly listStatus = computed<ChatPanelListStatus>(() => {
    const status = this.data.status();
    if (status === 'error' || this.data.conversationsFailed()) {
      return 'error';
    }
    if (status !== 'ready' || this.data.conversationsLoading()) {
      return 'loading';
    }
    return 'ready';
  });

  /**
   * Whether the list is replaced by the "no courses" notice. Chat is not tied to a course: the search,
   * a first message and a new group work across the whole directory, the requests tab holds what other
   * people wrote, and a request that was accepted leaves a direct room that belongs to no course. The
   * notice only stands in for a panel with nothing else to show.
   */
  readonly showsNoCourses = computed(
    () =>
      this.listStatus() === 'ready' &&
      this.data.courses().length === 0 &&
      this.state.tab() !== 'requests' &&
      !this.isSearching() &&
      this.firstMessageTo() === null &&
      !this.newGroupOpen() &&
      this.data.allIndividualRows().length === 0 &&
      this.groupRows().length === 0,
  );

  /** Raw search text with the surrounding spaces trimmed. */
  readonly trimmedQuery = computed(() => this.state.query().trim());

  /** Whether the user is searching for someone. */
  readonly isSearching = computed(() => this.trimmedQuery().length > 0);

  /** Every student and professor of the platform that matches the query, once each. */
  readonly searchResults = computed<readonly PanelSearchResult[]>(() =>
    this.directorySearch.results(),
  );

  /** Whether the search is still waiting for its answer. */
  readonly searchLoading = computed(() => this.directorySearch.loading());

  /** A new room is being opened: the results stay on screen but cannot be selected again. */
  readonly opening = signal(false);
  private noteOpen: Subscription | null = null;
  private pendingNoteScope: string | null = null;
  private readonly notes = viewChild<ChatNotesComponent>('notes');
  private readonly noteScope = computed(() =>
    [
      this.auth.currentUser()?.id,
      this.data.actorRole(),
      this.state.courseId(),
      this.roleFilter(),
      this.state.isOpen(),
      this.state.view(),
      this.isSearching(),
      this.notes()?.chatSelection(),
    ].join(':'),
  );
  /** Whether the chat is shown in the full-screen expanded overlay. */
  readonly expanded = signal(false);
  /** Tells the messages popover to stay open while the full screen is up. */
  readonly expandedChange = output<boolean>();
  private readonly expandedDialog = viewChild<ElementRef<HTMLDialogElement>>('expandedDialog');
  /** Active tab in the expanded sidebar. */
  readonly expandedTab = signal<'individual' | 'group' | 'requests' | 'difusion'>('individual');

  /** Id of the direct conversation the panel is showing, or null for the list or a group room. */
  readonly directConversationId = computed(() => {
    const target = this.state.target();
    return target?.kind === 'direct' ? target.conversationId : null;
  });

  /** Course whose group room the panel is showing, or null for the list or a direct chat. */
  readonly courseRoomId = computed(() => {
    const target = this.state.target();
    return target?.kind === 'course' ? target.courseId : null;
  });

  /** Friend group the panel is showing (HU-06), or null for the list or another room. */
  readonly friendGroup = computed(() => {
    const target = this.state.target();
    return target?.kind === 'friend' ? target : null;
  });

  private readonly panelCoursePage = viewChild<CourseChannelPageComponent>('panelCoursePage');
  private readonly panelDirectPage = viewChild<DirectConversationPageComponent>('panelDirectPage');

  /** Conversation open in the dropdown panel (not the expanded overlay). */
  readonly panelConversationTarget = computed(() => {
    if (!this.state.isOpen() || this.expanded() || this.state.view() !== 'conversation') {
      return null;
    }
    return this.state.target();
  });

  readonly panelIsDirectIndividual = computed(() => {
    const target = this.panelConversationTarget();
    if (target?.kind !== 'direct') return false;
    return !this.panelDirectPage()?.isFriendGroup();
  });

  readonly panelSubheading = computed<string | null>(() => {
    const target = this.panelConversationTarget();
    this.i18n.lang();
    const courseTyping = this.panelCoursePage()?.typingUserIds()?.length ?? 0;
    const directTyping = this.panelDirectPage()?.typingUserIds()?.length ?? 0;
    if (target?.kind === 'course') {
      if (courseTyping > 0) {
        return this.i18n.t('chat.receipt.typing');
      }
      const channelId = this.panelCoursePage()?.channelId() ?? null;
      const count = channelId ? this.presence.countOf(channelId) : null;
      if (!count?.available) return null;
      const key =
        count.online === 0
          ? 'chat.presence.count.none'
          : count.online === 1
            ? 'chat.presence.count.one'
            : 'chat.presence.count.many';
      return this.i18n.t(key, { count: count.online });
    }
    if (target?.kind === 'friend') {
      if (directTyping > 0) {
        return this.i18n.t('chat.receipt.typing');
      }
      const count = this.presence.countOf(target.conversationId);
      if (!count.available) return null;
      const key =
        count.online === 0
          ? 'chat.presence.count.none'
          : count.online === 1
            ? 'chat.presence.count.one'
            : 'chat.presence.count.many';
      return this.i18n.t(key, { count: count.online });
    }
    if (this.panelIsDirectIndividual()) {
      if (directTyping > 0) {
        return this.i18n.t('chat.receipt.typing');
      }
      const status = this.panelDirectPage()?.peerPresence();
      if (status === 'ONLINE') return this.i18n.t('chat.presence.online');
      if (status === 'OFFLINE') return this.i18n.t('chat.presence.offline');
      return null;
    }
    return null;
  });

  readonly panelPresenceDot = computed<boolean | null>(() => {
    if (!this.panelIsDirectIndividual()) return null;
    const status = this.panelDirectPage()?.peerPresence();
    if (status === 'ONLINE') return true;
    if (status === 'OFFLINE') return false;
    return null;
  });

  /** Message of the group room a mention notification asked to show, if any (HU3/16). */
  readonly courseRoomMessageId = computed(() => {
    const target = this.state.target();
    return target?.kind === 'course' ? (target.messageId ?? null) : null;
  });

  /** A direct conversation from a notification may be newer than the loaded list: reload once. */
  private reloadedForPending = false;

  constructor() {
    // The directory of the "+" is a pass through: it must not be open again the next time the
    // panel opens.
    effect(() => {
      if (this.state.isOpen()) return;
      untracked(() => this.closeNewGroup());
    });

    effect(() => {
      const query = this.trimmedQuery();
      untracked(() => this.directorySearch.setQuery(query));
    });

    effect(() => {
      const scope = this.noteScope();
      untracked(() => {
        if (this.pendingNoteScope !== null && this.pendingNoteScope !== scope) {
          this.noteOpen?.unsubscribe();
          this.noteOpen = null;
          this.pendingNoteScope = null;
        }
      });
    });

    // A notification asked for a conversation: once the data is loaded, select its course (when it
    // has one) and tab and open it. A chat the list does not know yet triggers one reload before
    // giving up; giving up leaves the list on screen, never the conversation that was open before.
    effect(() => {
      const pending = this.state.pendingTarget();
      const status = this.data.status();
      if (pending === null || status === 'idle' || status === 'loading') {
        return;
      }
      const resolved =
        status === 'ready'
          ? resolvePendingTarget(pending, this.data.conversations(), this.data.roomNames())
          : null;
      untracked(() => {
        if (resolved !== null) {
          // A room bound to no course keeps the selected course, or takes the first one now: left
          // for later, the automatic course selection would close the conversation just opened.
          const courseId = resolved.courseId ?? this.courseForCourselessRoom();
          if (courseId !== null) this.state.selectCourse(courseId);
          this.state.selectTab(resolved.tab);
          this.state.openTarget(resolved.target);
        } else if (status === 'ready' && !this.reloadedForPending) {
          this.reloadedForPending = true;
          this.data.reload();
          return;
        }
        this.reloadedForPending = false;
        this.state.clearPending();
      });
    });

    effect(() => {
      if (!this.state.isOpen() || this.data.status() !== 'idle') {
        return;
      }
      untracked(() => this.data.load());
    });

    // What waits for an answer is read each time the panel opens, so a new request shows up.
    effect(() => {
      if (this.state.isOpen() && !this.isAdmin()) {
        untracked(() => {
          this.invitations.load();
          this.requests.load();
        });
      }
    });

    // Somebody declined a request of the caller: its room stops saying "Pendiente" and shuts for good.
    effect(() => {
      if (this.notifications.requestDeclinedNotices() > 0) {
        untracked(() => this.requests.loadSent());
      }
    });

    // The courses are known as soon as the cohorts arrive, so the selector must not wait for
    // the rosters, channels or unread counts (which may be slow or fail) to show a course.
    effect(() => {
      const courses = this.data.courses();
      const current = this.state.courseId();
      const isAvailable = current !== null && courses.some(course => course.id === current);
      if (courses.length === 0 || isAvailable) {
        return;
      }
      untracked(() => this.state.selectCourse(courses[0].id));
    });

    // Every course is listed at once, so each one resolves who the caller may write to once its
    // roster arrives.
    effect(() => {
      if (this.isAdmin()) {
        return;
      }
      const courses = this.data.courses();
      const rosters = this.data.rosters();
      untracked(() => {
        for (const course of courses) {
          if (rosters.has(course.id)) {
            this.data.ensureOffers(course.id);
          }
        }
      });
    });

    // Opening a conversation reads it: tell the backend and refresh the badges.
    effect(() => {
      const target = this.state.target();
      if (target === null) {
        return;
      }
      untracked(() => this.data.markTargetRead(target));
    });

    // The diffusion history is read from the server the first time its tab is on screen.
    effect(() => {
      if (
        this.expanded() &&
        this.expandedTab() === 'difusion' &&
        this.canSendDifusion() &&
        this.difusionHistoryStore.status() === 'idle'
      ) {
        untracked(() => this.difusionHistoryStore.load());
      }
    });

    // An open campaign shows its own audience, checked, in the people list.
    effect(() => {
      const thread = this.difusionThread();
      if (!thread) return;
      untracked(() => {
        this.difusionSelectedRecipients.set(
          new Set(thread.recipients.map(person => person.userId)),
        );
        this.difusionCourseIds.set([...new Set(thread.recipients.map(person => person.courseId))]);
      });
    });

    // Presence is only polled while the panel is open and showing the list.
    effect(() => {
      const peerIds = this.state.isOpen() ? this.listedPeerIds() : [];
      untracked(() => this.presence.watchUsers(PRESENCE_OWNER, peerIds));
    });

    // The messages popover is a 384px pane positioned with a transform, so a
    // position:fixed layer stays inside it and the three columns spill over the page.
    // A modal dialog on document.body is in the top layer and covers the viewport.
    effect(() => {
      const open = this.expanded();
      const dialog = this.expandedDialog()?.nativeElement;
      if (!dialog) return;
      this.syncExpandedDialog(dialog, open);
    });

    this.destroyRef.onDestroy(() => {
      this.releaseOverlays();
      const dialog = this.expandedDialog()?.nativeElement;
      if (!dialog) return;
      if (dialog.open && typeof dialog.close === 'function') dialog.close();
      // The full screen moved the dialog to document.body; Angular only removes it from where
      // it was rendered, so without this every visit leaves an orphan dialog with old messages.
      dialog.remove();
    });
  }

  /** People search also respects the role filter. */
  readonly filteredSearch = computed(() => {
    const filter = this.roleFilter();
    const results = this.searchResults();
    return filter === 'ALL' ? results : results.filter(person => person.role === filter);
  });

  /** Value picked in the tabs; only the tabs the role has are accepted. */
  selectTab(value: string): void {
    const tab = this.tabOptions().find(option => option.value === value);
    if (!tab) return;
    if (tab.value !== this.state.tab()) {
      this.closeNewGroup();
      this.closeFirstMessage();
    }
    this.state.selectTab(tab.value as ChatPanelTab);
  }

  goBack(): void {
    this.state.back();
    this.data.refreshUnread();
  }

  reload(): void {
    this.data.reload();
  }

  /** Second activation of someone else's note opens their direct chat. */
  openNoteChat(person: NotePerson): void {
    const role = person.role;
    if (
      !this.auth.currentUser()?.id ||
      person.userId === this.auth.currentUser()?.id ||
      !this.state.isOpen() ||
      this.state.view() !== 'list' ||
      this.isSearching() ||
      this.opening() ||
      !this.isNoteRole(role)
    ) {
      return;
    }
    const directory = this.data.peopleFor(this.isAdmin() ? null : this.state.courseId());
    const recipient = directory.find(entry => entry.userId === person.userId) ?? {
      userId: person.userId,
      name: person.name,
      role,
      legajo: null,
    };
    const scope = this.noteScope();
    this.pendingNoteScope = scope;
    this.noteOpen = this.openDirectoryChat(recipient, () => this.noteScope() === scope) ?? null;
  }

  /**
   * Course to show behind a room bound to no course: the selected one while it is still listed,
   * otherwise the first course, the same choice the automatic course selection makes.
   */
  private courseForCourselessRoom(): string | null {
    const courses = this.data.courses();
    const current = this.state.courseId();
    if (current !== null && courses.some(course => course.id === current)) return current;
    return courses[0]?.id ?? null;
  }

  private isNoteRole(role: string): role is ParticipantRole {
    return role === 'STUDENT' || role === 'PROFESSOR' || role === 'ADMIN' || role === 'GESTOR';
  }

  /** Opens the direct room of a note. An existing room skips another round-trip. */
  private openDirectoryChat(
    result: PanelDirectoryPerson & { readonly existingConversationId?: string | null },
    isCurrent: () => boolean,
  ): Subscription | undefined {
    if (this.opening() || !isCurrent()) return;
    if (result.existingConversationId != null) {
      this.state.openTarget({ kind: 'direct', conversationId: result.existingConversationId });
      return;
    }
    this.opening.set(true);
    return this.data
      .openWith(result, result.courseId ?? this.state.courseId())
      .pipe(
        finalize(() => this.opening.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: conversation => {
          if (isCurrent())
            this.state.openTarget({ kind: 'direct', conversationId: conversation.id });
        },
        error: (error: unknown) => {
          if (isCurrent()) this.toast.error(this.openErrorText(error));
        },
      });
  }

  /**
   * Opens the direct conversation of a searched person and switches the panel to it.
   * A person who already has a room of their course opens it directly, without a
   * round-trip; a person whose request waits for the caller's answer opens that request; anybody
   * else gets the first-message form, since a request needs its text.
   */
  openResult(
    result: PanelDirectoryPerson & {
      readonly existingConversationId?: string | null;
      readonly incomingRequestFolder?: MessageRequestFolder | null;
    },
    isCurrent: () => boolean = () => true,
  ): void {
    if (this.opening() || !isCurrent()) return;
    if (result.incomingRequestFolder) {
      this.openIncomingRequests(result.incomingRequestFolder);
      return;
    }
    if (result.existingConversationId != null) {
      this.state.openTarget({ kind: 'direct', conversationId: result.existingConversationId });
      return;
    }
    this.startFirstMessage(result, this.state.courseId());
  }

  /** Leaves the search for the folder that holds a request, read again so it is on the list. */
  private openIncomingRequests(folder: MessageRequestFolder): void {
    this.requests.load();
    this.requestsFolder.set(folder);
    this.state.setQuery('');
    this.selectTab('requests');
    this.selectExpandedTab('requests');
  }

  /** Opens the first-message form for someone the caller has never written to. */
  private startFirstMessage(person: PanelDirectoryPerson, fallbackCourseId: string | null): void {
    this.newGroupOpen.set(false);
    this.firstMessageError.set(null);
    this.firstMessageTo.set({
      userId: person.userId,
      name: person.name,
      courseId: person.courseId ?? fallbackCourseId,
    });
  }

  /** Leaves the first-message form without sending anything. */
  closeFirstMessage(): void {
    this.firstMessageTo.set(null);
    this.firstMessageError.set(null);
  }

  /**
   * Sends the request with its first message. On success the form closes and the rooms and requests
   * reload, since writing to someone who asked first accepts their request; a refusal (a block, a request already waiting, a rejected text) stays on the form with the
   * backend's reason.
   */
  sendFirstMessage(content: string): void {
    const person = this.firstMessageTo();
    if (!person || this.opening()) return;
    this.opening.set(true);
    this.firstMessageError.set(null);
    this.chat
      .createMessageRequest({
        peerId: person.userId,
        courseId: person.courseId,
        preview: content,
        clientMessageId: crypto.randomUUID(),
      })
      .pipe(
        finalize(() => this.opening.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.firstMessageTo.set(null);
          this.chat.conversations.reload();
          this.requests.load();
          this.toast.success(this.i18n.t('chat.compose.sent', { name: person.name }));
        },
        error: (error: unknown) =>
          this.firstMessageError.set(
            userErrorMessage(error, this.i18n, this.i18n.t('chat.firstMessage.errors.generic')),
          ),
      });
  }

  /** Accepts a message request and opens its conversation, where both may now write. */
  acceptRequest(request: MessageRequest): void {
    this.requests
      .accept(request.requestId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: channelId => {
          this.toast.success(this.i18n.t('chat.requests.accepted'));
          this.state.openTarget({ kind: 'direct', conversationId: channelId });
        },
        error: () => this.toast.error(this.i18n.t('chat.requests.error')),
      });
  }

  /** Declines a message request. The requester is never told. */
  declineRequest(request: MessageRequest): void {
    this.requests
      .decline(request.requestId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.toast.success(this.i18n.t('chat.requests.declined')),
        error: () => this.toast.error(this.i18n.t('chat.requests.error')),
      });
  }

  /**
   * Opens the broadcast from the small panel. The compose form needs the room of the full-screen
   * view, so the panel expands straight onto it.
   */
  /**
   * Opens or closes the full-screen chat. The dropdown stays mounted while the dialog is open
   * (the dialog belongs to it) but is hidden; closing the dialog closes the dropdown too.
   */
  /** Panel to open in the expanded conversation when expanding from a composer tool. */
  readonly expandedOpenPoll = signal(false);

  onExpandRequested(): void {
    this.expandedOpenPoll.set(true);
    this.setExpanded(true);
  }

  setExpanded(open: boolean): void {
    this.expanded.set(open);
    this.expandedChange.emit(open);
    if (open) {
      this.hideDropdown();
      return;
    }
    this.expandedOpenPoll.set(false);
    // The popover reuses one overlay pane for every opening, so the class that hid it has to go
    // now, or the dropdown would stay invisible the next time the chat button opens it.
    this.showDropdown();
    this.state.close();
  }

  /** The dropdown stays mounted (it owns the dialog) but must leave the screen. */
  private hideDropdown(): void {
    const host = this.document.querySelector('.chat-panel-host');
    host?.closest('.cdk-overlay-pane')?.classList.add('chat-dropdown-hidden');
  }

  /** Puts the dropdown back on screen after `hideDropdown`. */
  private showDropdown(): void {
    const host = this.document.querySelector('.chat-panel-host');
    host?.closest('.cdk-overlay-pane')?.classList.remove('chat-dropdown-hidden');
  }

  /** Escape closes the full screen and the dropdown that opened it. */
  onExpandedCancel(event: Event): void {
    event.preventDefault();
    this.setExpanded(false);
  }

  openDifusion(): void {
    this.expandedTab.set('difusion');
    this.setExpanded(true);
  }

  /**
   * Reply and report open in a CDK overlay on `document.body`. A modal dialog paints above
   * that layer, so while the full-screen chat is open those menus have to live inside it.
   */
  private parkOverlays(dialog: HTMLDialogElement): void {
    const container = this.overlays.getContainerElement();
    if (container.parentElement !== dialog) dialog.appendChild(container);
  }

  /** Puts the overlay layer back on the page once the full-screen chat is gone. */
  private releaseOverlays(): void {
    const container = this.overlays.getContainerElement();
    const body = this.document.body;
    if (body && container.parentElement !== body) body.appendChild(container);
  }

  private syncExpandedDialog(dialog: HTMLDialogElement, open: boolean): void {
    const body = this.document.body;
    if (open) {
      if (body && dialog.parentElement !== body) {
        body.appendChild(dialog);
      }
      this.parkOverlays(dialog);
      if (dialog.open) return;
      if (typeof dialog.showModal !== 'function') {
        dialog.setAttribute('open', '');
        return;
      }
      try {
        dialog.showModal();
      } catch {
        dialog.setAttribute('open', '');
      }
      return;
    }
    this.releaseOverlays();
    if (!dialog.open) return;
    if (typeof dialog.close !== 'function') {
      dialog.removeAttribute('open');
      return;
    }
    try {
      dialog.close();
    } catch {
      dialog.removeAttribute('open');
    }
  }

  /** Opens the people directory. The search at the top filters it. */
  openNewGroup(): void {
    this.newGroupError.set(null);
    this.newGroupOpen.set(true);
  }

  /**
   * Starts a 1:1 with one person. An existing room opens; anybody else gets the
   * first-message form, whose text opens the request.
   */
  writeTo(person: PanelDirectoryPerson): void {
    if (this.opening()) return;
    const existing = (person as PanelPersonRow).existingConversationId;
    if (existing) {
      this.newGroupOpen.set(false);
      this.state.openTarget({ kind: 'direct', conversationId: existing });
      return;
    }
    this.startFirstMessage(person, null);
  }

  /** Leaves the form without creating anything. */
  closeNewGroup(): void {
    this.newGroupOpen.set(false);
    this.newGroupError.set(null);
  }

  /**
   * Creates the group and invites the people chosen (HU-06). On success the rooms are reloaded so the
   * group is listed, and the group opens; a failure stays on the form with a clear reason.
   */
  createGroup(request: CreateFriendGroupRequest): void {
    if (this.creatingGroup()) {
      return;
    }
    this.creatingGroup.set(true);
    this.newGroupError.set(null);
    this.chat
      .createFriendGroup(request)
      .pipe(
        finalize(() => this.creatingGroup.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: group => {
          const title = request.title || this.i18n.t('chat.newGroup.defaultTitle');
          this.chat.conversations.reload();
          this.chat.rooms.reload();
          this.newGroupOpen.set(false);
          this.toast.success(
            this.i18n.t('chat.newGroup.created', { group: title, count: request.memberIds.length }),
          );
          this.state.openTarget({ kind: 'friend', conversationId: group.id, title });
        },
        error: (error: unknown) => this.newGroupError.set(this.createGroupErrorText(error)),
      });
  }

  /** Joins the group of an invitation and shows the group tab, where it is now listed. */
  acceptInvitation(invitation: GroupInvitation): void {
    this.invitations
      .accept(invitation.invitationId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.state.selectTab('group');
          this.toast.success(
            this.i18n.t('chat.invitations.accepted', { group: invitation.groupTitle }),
          );
        },
        error: () => this.toast.error(this.i18n.t('chat.invitations.error')),
      });
  }

  /** Declines an invitation. Nobody is told. */
  declineInvitation(invitation: GroupInvitation): void {
    this.invitations
      .decline(invitation.invitationId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.toast.success(this.i18n.t('chat.invitations.declined')),
        error: () => this.toast.error(this.i18n.t('chat.invitations.error')),
      });
  }

  /** Tabs shown in the expanded sidebar — same as the panel (Difusión has its own nav button). */
  readonly expandedTabOptions = computed<PanelTabOption[]>(() => {
    this.i18n.lang();
    return [...this.tabOptions()];
  });

  /** Signals for the Difusión compose flow. */
  readonly difusionName = signal('');
  readonly difusionDraft = signal('');
  readonly difusionQuery = signal('');
  /** Course ids included in the broadcast. Empty means every active course. */
  readonly difusionCourseIds = signal<string[]>([]);
  /** Only cohorts the platform still marks as active. */
  readonly difusionCourses = computed(() =>
    this.data.courses().filter(course => this.data.coursePhase(course.id) === 'ACTIVE'),
  );
  readonly difusionCourseOptions = computed<MultiSelectOption[]>(() =>
    this.difusionCourses().map(course => ({ value: course.id, label: course.name })),
  );
  readonly difusionSelectedRecipients = signal<ReadonlySet<string>>(new Set());
  /** Campaigns of the signed-in person, as the server lists them. */
  readonly difusionHistory = this.difusionHistoryStore.items;
  readonly difusionHistoryStatus = this.difusionHistoryStore.status;
  /** The campaign open on screen, or null while a new one is being written. */
  readonly difusionThread = this.difusionHistoryStore.thread;
  readonly difusionThreadLoading = this.difusionHistoryStore.threadLoading;
  readonly difusionThreadFailed = this.difusionHistoryStore.threadFailed;
  readonly difusionMessagePage = computed(() => this.difusionThread()?.page ?? 0);
  readonly difusionPageCount = computed(() => this.difusionThread()?.totalPages ?? 1);
  /** Messages per page of a campaign, as the history store reads them. */
  readonly difusionPageSize = BROADCAST_MESSAGES_PAGE_SIZE;
  readonly difusionVisibleMessages = computed(() => this.difusionThread()?.messages ?? []);
  /** True while a message of the diffusion is on its way. */
  readonly difusionSending = signal(false);
  /** Stable key of a campaign creating attempt, reused when the person retries it. */
  private readonly difusionCreateKey = signal<string | null>(null);
  /** Stable key of an appended message attempt, reused when the person retries it. */
  private readonly difusionAppendKey = signal<string | null>(null);
  /** Why the last send failed, in words for the person; null when nothing failed. */
  readonly difusionError = signal<string | null>(null);
  /** Campaign waiting for the person to confirm its deletion. */
  readonly difusionToDelete = signal<DifusionHistoryItem | null>(null);
  readonly difusionDeleteOpen = computed(() => this.difusionToDelete() !== null);
  /** True while a deletion is in flight. */
  readonly difusionDeleting = signal(false);

  /** People of the last message sent who did not get it, by name. */
  readonly difusionFailedNames = computed<readonly string[]>(() => {
    const result = this.difusionHistoryStore.lastResult();
    if (!result) return [];
    return result.recipients
      .filter(recipient => recipient.status === 'FAILED')
      .map(recipient => this.personName(recipient.userId));
  });

  /** Counters of the last message sent: how many got it out of how many. */
  readonly difusionLastResult = this.difusionHistoryStore.lastResult;

  /**
   * Everyone the sender can reach through an active course, once each: a person who shares two
   * courses is one entry with both courses, not two rows.
   */
  private readonly difusionPeople = computed<readonly DifusionPerson[]>(() =>
    groupDifusionPeople(
      this.directoryPeople(),
      new Map(this.difusionCourses().map(course => [course.id, course.name])),
    ),
  );

  /** People of the selected active courses. An empty selection keeps every active course. */
  readonly difusionFilteredPeople = computed<readonly DifusionPerson[]>(() => {
    const selected = new Set(this.difusionCourseIds());
    const query = this.difusionQuery().trim().toLocaleLowerCase();
    return this.difusionPeople().filter(
      person =>
        isInCourses(person, selected) &&
        (!query || person.name.toLocaleLowerCase().includes(query)),
    );
  });

  /** True when every person in the current list is already checked. */
  readonly difusionAllVisibleSelected = computed(() => {
    const people = this.difusionFilteredPeople();
    if (people.length === 0) return false;
    const selected = this.difusionSelectedRecipients();
    return people.every(person => selected.has(person.userId));
  });

  /**
   * A campaign keeps the audience of its first message: while one is open its people are shown
   * checked and cannot change. Another audience is a new diffusion.
   */
  readonly difusionAudienceLocked = computed(() => this.difusionThread() !== null);

  /** Recipients of the next message: the audience of the open campaign, or the people checked. */
  readonly difusionRecipientCount = computed(
    () => this.difusionThread()?.recipients.length ?? this.selectedDifusionRecipients().length,
  );

  /** Limits the server holds a campaign to, shown on the fields and in the warning. */
  readonly difusionMaxRecipients = DIFUSION_MAX_RECIPIENTS;
  readonly difusionNameMaxLength = DIFUSION_MAX_NAME_LENGTH;
  readonly difusionBodyMaxLength = DIFUSION_MAX_BODY_LENGTH;

  /** How many people have to come out of the list for the campaign to fit; zero when it fits. */
  readonly difusionExtraRecipients = computed(() =>
    Math.max(0, this.difusionRecipientCount() - DIFUSION_MAX_RECIPIENTS),
  );

  readonly canSendDifusionMessage = computed(
    () =>
      this.difusionDraft().trim().length > 0 &&
      this.difusionRecipientCount() > 0 &&
      // The server refuses a campaign of more people than it takes: say so before, not after.
      this.difusionExtraRecipients() === 0 &&
      !this.difusionSending() &&
      !this.difusionThreadLoading() &&
      // A campaign that failed to open may leave the previous audience checked.
      !this.difusionThreadFailed() &&
      // A new campaign is stored under the name the person typed, never under the message.
      (this.difusionThread() !== null || this.difusionName().trim().length > 0),
  );

  initials(name: string): string {
    const parts = name
      .trim()
      .split(/\s+/)
      .filter(part => part.length > 0);
    return ((parts[0]?.[0] ?? '') + (parts[1]?.[0] ?? '')).toUpperCase();
  }

  setDifusionCourses(ids: readonly string[]): void {
    this.difusionCourseIds.set([...ids]);
  }

  toggleDifusionRecipient(userId: string): void {
    if (this.difusionAudienceLocked()) return;
    this.difusionSelectedRecipients.update(set => {
      const next = new Set(set);
      if (next.has(userId)) {
        next.delete(userId);
      } else {
        next.add(userId);
      }
      return next;
    });
  }

  /** Checks every visible person, or clears them when they are already all checked. */
  setAllVisibleRecipients(checked: boolean): void {
    if (this.difusionAudienceLocked()) return;
    const people = this.difusionFilteredPeople();
    this.difusionSelectedRecipients.update(set => {
      const next = new Set(set);
      for (const person of people) {
        if (checked) next.add(person.userId);
        else next.delete(person.userId);
      }
      return next;
    });
  }

  clearDifusionRecipients(): void {
    if (this.difusionAudienceLocked()) return;
    this.difusionSelectedRecipients.set(new Set());
  }

  historyWhen(sentAt: string): string {
    return this.regional.dateTime(sentAt);
  }

  /** Shows a page of the open campaign, counted from 0 like the pager. */
  showDifusionPage(page: number): void {
    this.difusionHistoryStore.showPage(page);
  }

  /** Reads the history again after it failed. */
  reloadDifusionHistory(): void {
    this.difusionHistoryStore.load();
  }

  /** Tries the failed campaign, or the failed page of it, again. */
  retryDifusionThread(): void {
    this.difusionHistoryStore.retryThread();
  }

  /** Opens a campaign: its name, its audience and its messages, so the next text continues it. */
  reuseHistoryItem(item: DifusionHistoryItem): void {
    this.difusionName.set(item.name);
    this.difusionDraft.set('');
    this.difusionError.set(null);
    this.resetDifusionKeys();
    this.difusionHistoryStore.open(item.broadcastId);
  }

  /** Clears the open diffusion so the next send starts a different one. */
  startNewDifusion(): void {
    this.difusionHistoryStore.clearThread();
    this.difusionName.set('');
    this.difusionDraft.set('');
    this.difusionError.set(null);
    this.difusionSelectedRecipients.set(new Set());
    this.difusionCourseIds.set([]);
    this.resetDifusionKeys();
  }

  /** Asks to confirm before deleting: the history of the campaign cannot be recovered. */
  deleteDifusion(item: DifusionHistoryItem): void {
    this.difusionToDelete.set(item);
  }

  setDifusionDeleteOpen(open: boolean): void {
    if (!open && !this.difusionDeleting()) this.difusionToDelete.set(null);
  }

  /** Deletes the campaign once confirmed. A failure keeps it listed. */
  confirmDeleteDifusion(): void {
    const item = this.difusionToDelete();
    if (!item || this.difusionDeleting()) return;
    const wasOpen = this.difusionThread()?.broadcastId === item.broadcastId;
    this.difusionDeleting.set(true);
    this.difusionHistoryStore
      .remove(item.broadcastId)
      .pipe(
        finalize(() => {
          this.difusionDeleting.set(false);
          this.difusionToDelete.set(null);
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          if (wasOpen) this.startNewDifusion();
          this.toast.success(this.i18n.t('chat.difusion.deleted', { name: item.name }));
        },
        error: () => this.toast.error(this.i18n.t('chat.difusion.deleteFailed')),
      });
  }

  /** Enter sends. Shift+Enter keeps a line break in the draft. */
  onDifusionDraftKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Enter' || event.shiftKey || event.isComposing || event.defaultPrevented) {
      return;
    }
    event.preventDefault();
    this.sendDifusion();
  }

  /**
   * Sends the draft: a new campaign when none is open, or one more message of the open one, to
   * the same audience. Nothing is added to the history until the server stored it.
   */
  sendDifusion(): void {
    const message = this.difusionDraft().trim();
    if (!message || !this.canSendDifusionMessage()) return;
    const current = this.difusionThread();
    this.difusionError.set(null);
    if (current) {
      const key = this.difusionAppendKey() ?? crypto.randomUUID();
      this.difusionAppendKey.set(key);
      this.dispatchDifusion(
        this.difusionHistoryStore.append(current.broadcastId, message, key),
        current.recipients.length,
        () => this.difusionAppendKey.set(null),
      );
      return;
    }
    const name = this.difusionName().trim();
    const recipients = this.selectedDifusionRecipients();
    if (!name || recipients.length === 0) return;
    const key = this.difusionCreateKey() ?? crypto.randomUUID();
    this.difusionCreateKey.set(key);
    this.dispatchDifusion(
      this.difusionHistoryStore.create(name, message, recipients, key),
      recipients.length,
      () => this.difusionCreateKey.set(null),
    );
  }

  private dispatchDifusion(
    request: Observable<{ readonly sentCount?: number; readonly message?: { sentCount: number } }>,
    total: number,
    onSuccess: () => void,
  ): void {
    this.difusionSending.set(true);
    request
      .pipe(
        finalize(() => this.difusionSending.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: answer => {
          onSuccess();
          this.difusionDraft.set('');
          const thread = this.difusionThread();
          if (thread) this.difusionName.set(thread.name);
          const sent = answer.message?.sentCount ?? answer.sentCount ?? total;
          if (sent < total) {
            this.toast.warning(this.i18n.t('chat.difusion.partial', { sent, total }));
          } else {
            this.toast.success(this.i18n.t('chat.difusion.sent', { count: total }));
          }
        },
        error: (error: unknown) => this.difusionError.set(this.difusionErrorText(error)),
      });
  }

  /** Drops the keys of the previous attempt; a new campaign or message gets a new one. */
  private resetDifusionKeys(): void {
    this.difusionCreateKey.set(null);
    this.difusionAppendKey.set(null);
  }

  /**
   * The people checked, once each, with an active course they share with the sender. The server
   * refuses the whole campaign when one recipient has an inactive course, so the course comes from
   * the same active, filtered list the sender is looking at.
   */
  private selectedDifusionRecipients(): BroadcastRecipient[] {
    return difusionTargets(
      this.difusionPeople(),
      this.difusionSelectedRecipients(),
      new Set(this.difusionCourseIds()),
    );
  }

  /** Name of a person of the directory, or a neutral label when the roster does not have them. */
  private personName(userId: string): string {
    return (
      this.directoryPeople().find(person => person.userId === userId)?.name ??
      this.i18n.t('chat.difusion.unknownRecipient')
    );
  }

  /** Why a diffusion message was not sent, in words the sender can act on. */
  private difusionErrorText(error: unknown): string {
    const text = difusionErrorText(error);
    return this.i18n.t(text.key, text.params);
  }

  selectExpandedTab(value: string): void {
    const valid = ['individual', 'group', 'requests', 'difusion'] as const;
    if ((valid as readonly string[]).includes(value)) {
      if (value !== this.expandedTab()) {
        this.closeNewGroup();
        this.closeFirstMessage();
      }
      this.expandedTab.set(value as 'individual' | 'group' | 'requests' | 'difusion');
    }
  }

  /** Why a group could not be created: a block, somebody no longer listed, or a bad form. */
  private createGroupErrorText(error: unknown): string {
    const status = httpStatusOf(error);
    if (status === 403) return this.i18n.t('chat.newGroup.errors.blocked');
    if (status === 404) return this.i18n.t('chat.newGroup.errors.notFound');
    if (status === 400 || status === 422) return this.i18n.t('chat.newGroup.errors.invalid');
    return this.i18n.t('chat.newGroup.errors.generic');
  }

  /** User-facing text of a failed open: a 403 means the room is not enabled yet. */
  private openErrorText(error: unknown): string {
    if (httpStatusOf(error) === 403) {
      return this.i18n.t('chat.panel.errors.notEnabled');
    }
    return this.i18n.t('chat.panel.errors.openFailed');
  }
}

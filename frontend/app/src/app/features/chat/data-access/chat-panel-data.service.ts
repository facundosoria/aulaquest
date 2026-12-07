import { DestroyRef, Injectable, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, catchError, forkJoin, of, tap, throwError } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { errorStatus, skipErrorToast } from '../../../core/http';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { I18nPort } from '../../../core/i18n';
import { TokenStoreService } from '../../../core/services/token-store.service';
import type {
  CohortParticipant,
  CohortParticipantPageResponse,
} from '../../courses/data-access/cohort-groups.models';
import { cohortDisplayName } from '../../courses/data-access/cohort-settings.models';
import type { MyCohortSummary } from '../../courses/data-access/course-cohort.models';
import { CoursesService } from '../../courses/data-access/courses.service';
import { ChatMessageRequestsService } from './chat-message-requests.service';
import { ChatMuteService } from './chat-mute.service';
import { ChatRecencyService } from './chat-recency.service';
import { ChatPeopleDirectory } from './chat-people-directory';
import type {
  GroupRowsArgs,
  IndividualRowsArgs,
  PanelCourse,
  PanelRow,
  PendingRecipient,
} from './chat-panel.logic';
import {
  byRecentMessage,
  courseTag,
  courseUnread,
  friendGroupRows,
  groupRows,
  individualRows,
  listPanelPeople,
  searchPeople as matchPanelPeople,
  unreadByChannel,
} from './chat-panel.logic';
import type {
  ChatPanelTab,
  ChatPanelTarget,
  PanelDirectoryPerson,
  PanelPersonRow,
  PanelSearchResult,
} from './chat-panel.models';
import type {
  ChatUnreadBreakdown,
  Conversation,
  ConversationOffer,
  CourseChannel,
  DirectoryCourse,
  DirectoryPerson,
  OpenConversationRequest,
  ParticipantRole,
} from './chat.models';
import { normalizeCourseChannel } from './chat.models';
import { ChatService } from './chat.service';
import type { RosterPerson } from './course-people.logic';
import { PlatformDirectoryService } from './platform-directory.service';
import {
  chatPhase,
  chatRole,
  courseSnapshot,
  directoryRequest,
  rosterPerson,
} from './course-people.logic';

/** One person returned by `GET /api/notifications/chat/directory`. */
interface ChatDirectoryPerson {
  readonly userId: string;
  readonly firstNames: string | null;
  readonly lastNames: string | null;
  readonly fullName: string | null;
  readonly role: string;
}

/** Paginated response from `GET /api/notifications/chat/directory`. */
interface ChatDirectoryPage {
  readonly content: readonly ChatDirectoryPerson[];
}

/** Loading lifecycle of the floating chat panel data. */
export type ChatPanelDataStatus = 'idle' | 'loading' | 'ready' | 'error';

/** Identity of a course, before its unread count is merged in. */
interface CourseIdentity {
  readonly id: string;
  readonly name: string;
}

/** Course roster roles the panel hydrates from the cohorts endpoint. */
type RosterRole = 'STUDENT' | 'PROFESSOR';

/**
 * Data access of the floating chat panel (Notificaciones y chat, PR 2A).
 * Loads the caller's active cohorts, their rosters, the group channels, the
 * conversations and the unread breakdown, and exposes every read as a signal.
 *
 * Students and professors search the roster of the selected course. An admin has
 * no course: their list and their search use the staff directory (admins and
 * professors), which loads on its own and does not wait for the cohorts call.
 */
@Injectable({ providedIn: 'root' })
export class ChatPanelDataService {
  private readonly chat = inject(ChatService);
  private readonly http = inject(HttpGenericService);
  private readonly coursesService = inject(CoursesService);
  private readonly directory = inject(ChatPeopleDirectory);
  private readonly platformDirectory = inject(PlatformDirectoryService);
  private readonly mute = inject(ChatMuteService);
  private readonly messageRequests = inject(ChatMessageRequestsService);
  private readonly auth = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly i18n = inject(I18nPort);
  private readonly recency = inject(ChatRecencyService);

  private readonly statusState = signal<ChatPanelDataStatus>('idle');
  private readonly failedCoursesState = signal<ReadonlySet<string>>(new Set());
  private readonly coursesBase = signal<readonly CourseIdentity[]>([]);
  private readonly groupChannelsState = signal<ReadonlyMap<string, CourseChannel>>(new Map());
  private readonly unreadState = signal<ReadonlyMap<string, number>>(new Map());
  private readonly coursePhasesState = signal<ReadonlyMap<string, string>>(new Map());
  private readonly courseRostersState = signal<ReadonlyMap<string, readonly RosterPerson[]>>(
    new Map(),
  );
  private readonly offersState = signal<ReadonlyMap<string, readonly ConversationOffer[]>>(
    new Map(),
  );
  private readonly offersPendingState = signal<ReadonlySet<string>>(new Set());
  private readonly staffState = signal<readonly RosterPerson[]>([]);

  constructor() {
    // A group room often arrives as a GROUP conversation before, or instead of,
    // GET /courses/{id}/channel. Keep that id so the sala grupal can open.
    effect(() => {
      const conversations = this.conversations();
      this.groupChannelsState.update(current => {
        let changed = false;
        const next = new Map(current);
        for (const conversation of conversations) {
          if (conversation.kind !== 'GROUP' || !conversation.courseId) continue;
          if (next.has(conversation.courseId)) continue;
          next.set(
            conversation.courseId,
            normalizeCourseChannel({
              id: conversation.id,
              courseId: conversation.courseId,
              status: conversation.canWrite ? 'ACTIVE' : 'READ_ONLY',
              members: conversation.members,
              memberIds: conversation.memberIds,
            }),
          );
          changed = true;
        }
        return changed ? next : current;
      });
    });
  }

  /** Lifecycle of the last load. */
  readonly status = this.statusState.asReadonly();
  /** Courses whose people or group room could not be read, so the lists may lack them. */
  readonly failedCourses = this.failedCoursesState.asReadonly();
  readonly coursesIncomplete = computed(() => this.failedCoursesState().size > 0);
  /** Every conversation the caller belongs to. */
  readonly conversations = computed<readonly Conversation[]>(() =>
    this.chat.conversations.hasValue() ? (this.chat.conversations.value() ?? []) : [],
  );
  /**
   * Whether the conversations resource failed.
   * A silent `GET /conversations` failure does not change `status`, so the
   * container combines this with `status === 'error'` to show the error state.
   */
  readonly conversationsFailed = computed(() => this.chat.conversations.error() !== undefined);
  /** Whether the conversations resource is still fetching, so the list does not flash empty. */
  readonly conversationsLoading = computed(() => this.chat.conversations.isLoading());
  /**
   * Room name per channel id, from `GET /channels`. The conversation answer carries no name, and
   * a friend group (HU-06) is listed by the one its members gave it. A failed read names nothing.
   */
  readonly roomNames = computed<ReadonlyMap<string, string>>(() => {
    const rooms = this.chat.rooms.error() ? [] : (this.chat.rooms.value() ?? []);
    return new Map(rooms.map(room => [room.id, room.name]));
  });
  /** Time of the newest message of each room, as the conversations answer said, by channel id. */
  private readonly storedLastMessages = computed<ReadonlyMap<string, string>>(() => {
    const times = new Map<string, string>();
    for (const conversation of this.conversations()) {
      if (conversation.lastMessageAt) times.set(conversation.id, conversation.lastMessageAt);
    }
    return times;
  });
  /** Courses of the caller, with their unread count. */
  readonly courses = computed<readonly PanelCourse[]>(() => {
    const conversations = this.conversations();
    const channels = this.groupChannelsState();
    const unread = this.unreadState();
    return this.coursesBase().map(course => ({
      id: course.id,
      name: course.name,
      unread: courseUnread(course.id, conversations, channels, unread),
    }));
  });
  /** Group channel of every loaded course, keyed by course id. */
  readonly groupChannels = this.groupChannelsState.asReadonly();
  /** Unread count per channel id. */
  readonly unread = this.unreadState.asReadonly();
  /** Mute flag per channel id, with the changes made from the panel already applied. */
  readonly muted = this.mute.muted;
  /** Valid roster of every loaded course, keyed by course id; the search scope of the panel. */
  readonly rosters = this.courseRostersState.asReadonly();
  /** Offers the directory resolved per course, keyed by course id. */
  readonly offers = this.offersState.asReadonly();

  /** Checks if a channel ID corresponds to a group/course conversation. */
  isGroupChannel(channelId: string): boolean {
    const conv = this.conversations().find(c => c.id === channelId);
    if (conv) {
      return conv.kind === 'GROUP';
    }
    for (const channel of this.groupChannelsState().values()) {
      if (channel.id === channelId) {
        return true;
      }
    }
    return false;
  }

  /** Loads courses, rosters, group channels, conversations and unread counts. */
  load(): void {
    if (this.statusState() === 'loading') {
      return;
    }
    this.statusState.set('loading');
    this.loadStaff();
    this.coursesService
      // The panel shows its own error state, so the failure raises no global toast.
      .getMyCohorts('ACTIVE', undefined, { quiet: true })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: cohorts => {
          this.hydrate(cohorts);
        },
        error: () => {
          // An admin's directory is staff, not a cohort. A failed cohorts call
          // must not hide that list behind the error callout.
          if (this.actorRole() === 'ADMIN') {
            this.hydrate([]);
            return;
          }
          this.statusState.set('error');
        },
      });
  }

  /**
   * Refreshes the unread counts and the requests the caller sent, leaving the loaded lists untouched.
   * A person may accept or refuse a request at any time and nothing pushes the acceptance, so reading
   * them with every refresh keeps "Pendiente" from outliving the answer.
   */
  refreshUnread(): void {
    this.loadUnread();
    this.messageRequests.loadSent();
  }

  /**
   * Marks the channel behind a target as read and then refreshes the unread counts, so the
   * badges follow what the person just opened. A group room whose channel never loaded is
   * skipped, and a failure to mark is silent: the refresh shows what the backend knows.
   */
  markTargetRead(target: ChatPanelTarget): void {
    const channelId =
      target.kind === 'course'
        ? this.groupChannelsState().get(target.courseId)?.id
        : target.conversationId;
    if (!channelId) {
      return;
    }
    this.chat
      .markRead(channelId)
      .pipe(
        catchError(() => of(null)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => this.loadUnread());
  }

  /** Resets the panel state and loads again. */
  reload(): void {
    this.statusState.set('idle');
    this.coursesBase.set([]);
    this.groupChannelsState.set(new Map());
    this.unreadState.set(new Map());
    this.coursePhasesState.set(new Map());
    this.courseRostersState.set(new Map());
    this.failedCoursesState.set(new Set());
    this.offersState.set(new Map());
    this.offersPendingState.set(new Set());
    this.staffState.set([]);
    this.load();
  }

  /** Rows of one course and tab, ready for the list. */
  rowsFor(courseId: string, tab: ChatPanelTab): readonly PanelRow[] {
    if (tab === 'group') {
      const args: GroupRowsArgs = {
        courseId,
        channel: this.groupChannelsState().get(courseId) ?? null,
        unread: this.unreadState(),
        muted: this.mute.muted(),
      };
      return this.newestFirst([
        ...groupRows(args),
        ...friendGroupRows({
          conversations: this.conversations(),
          names: this.roomNames(),
          unread: this.unreadState(),
          muted: this.mute.muted(),
        }),
      ]);
    }
    const args: IndividualRowsArgs = {
      courseId,
      selfId: this.selfId(),
      conversations: this.conversations(),
      unread: this.unreadState(),
      muted: this.mute.muted(),
      nameOf: userId => this.directory.nameOf(userId),
      roleOf: userId => this.directory.roleOf(userId),
      locale: this.i18n.locale(),
    };
    return this.newestFirst(individualRows(args));
  }

  /**
   * Resolves the offers of one course once, so the search knows whom the directory
   * makes reachable and which pairs are read-only. A failure is tolerated with empty
   * offers, which keeps the roster people the directory omits visible. A course that
   * was already requested is never asked again.
   */
  ensureOffers(courseId: string): void {
    if (this.offersState().has(courseId) || this.offersPendingState().has(courseId)) {
      return;
    }
    const roster = this.courseRostersState().get(courseId);
    const actor = this.actor();
    if (!roster || !actor) {
      return;
    }
    this.offersPendingState.update(current => new Set(current).add(courseId));
    const course = courseSnapshot(courseId, this.phaseOf(courseId), roster, actor);
    this.chat
      .directory(directoryRequest(actor, course, roster))
      .pipe(
        catchError(() => of<readonly ConversationOffer[]>([])),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(offers => {
        this.offersState.update(current => new Map(current).set(courseId, offers));
        this.offersPendingState.update(current => {
          const next = new Set(current);
          next.delete(courseId);
          return next;
        });
      });
  }

  /** Whether the offers of a course are still being resolved. */
  searchLoading(courseId: string | null): boolean {
    return courseId !== null && this.offersPendingState().has(courseId);
  }

  /**
   * People that match the query, ready for the results list.
   * An admin searches staff even when no course is selected. Everyone else
   * searches the selected course. Empty without a signed-in actor, and without
   * a course when the actor is not an admin.
   */
  searchPeople(courseId: string | null, query: string): readonly PanelSearchResult[] {
    const actor = this.actor();
    if (!actor) {
      return [];
    }
    const scope = actor.role === 'ADMIN' ? 'staff' : courseId;
    if (!scope) {
      return [];
    }
    return matchPanelPeople({
      courseId: scope,
      actor,
      roster: this.rosterFor(scope, actor),
      offers: actor.role === 'ADMIN' ? [] : (this.offersState().get(scope) ?? []),
      conversations: this.conversations(),
      query,
      locale: this.i18n.locale(),
    });
  }

  /**
   * People the signed-in role may write to. Admins see admins and professors.
   * Everyone else sees the selected course, plus admins when the role may contact them.
   */
  peopleFor(courseId: string | null): readonly PanelPersonRow[] {
    const actor = this.actor();
    if (!actor || actor.role === 'GESTOR') return [];
    const scope = actor.role === 'ADMIN' ? 'staff' : courseId;
    if (!scope) return [];
    return listPanelPeople({
      courseId: scope,
      actor,
      roster: this.rosterFor(scope, actor),
      offers: actor.role === 'ADMIN' ? [] : (this.offersState().get(scope) ?? []),
      conversations: this.conversations(),
      query: '',
      unread: this.unreadState(),
      muted: this.mute.muted(),
      locale: this.i18n.locale(),
    });
  }

  /**
   * Everyone the caller may write to across all their courses, each tagged with the course it was
   * listed under, since the panel has no course picker. A person who shares two courses appears once
   * per course: each course has its own room. An admin, who belongs to no course, appears once.
   * Admins themselves keep their staff list.
   */
  allPeople(): readonly PanelPersonRow[] {
    if (this.actorRole() === 'ADMIN') {
      return this.peopleFor(null);
    }
    return withCourses(this.courses(), course => this.peopleFor(course.id));
  }

  /** People of every course that match the query, tagged like {@link allPeople}. */
  searchAll(query: string): readonly PanelSearchResult[] {
    if (this.actorRole() === 'ADMIN') {
      return this.searchPeople(null, query);
    }
    return withCourses(this.courses(), course => this.searchPeople(course.id, query));
  }

  /** Whether the offers of any course are still being resolved. */
  searchingAny(): boolean {
    return this.offersPendingState().size > 0;
  }

  /**
   * Direct rooms the caller can already write in. A request that is still waiting, or one that
   * was declined, stays out: the room is not `OPEN` until somebody accepts it.
   */
  allIndividualRows(): readonly PanelRow[] {
    const shared = {
      selfId: this.selfId(),
      conversations: this.conversations(),
      unread: this.unreadState(),
      muted: this.mute.muted(),
      nameOf: (userId: string): string | null => this.directory.nameOf(userId),
      roleOf: (userId: string): string | null => this.directory.roleOf(userId),
      locale: this.i18n.locale(),
      pendingRecipients: this.pendingRecipients(),
    };
    const courseRows = this.courses().flatMap(course =>
      individualRows({ ...shared, courseId: course.id }).map(row => ({
        ...row,
        courseTag: courseTag(course.name),
      })),
    );
    const unbound = individualRows({ ...shared, courseId: null });
    return this.newestFirst([...courseRows, ...unbound]);
  }

  /** Who each room with a request of the caller that nobody accepted was addressed to, by room id. */
  private pendingRecipients(): ReadonlyMap<string, PendingRecipient> {
    return new Map(
      this.messageRequests.sent().map(request => [
        request.channelId,
        {
          recipientId: request.recipientId,
          recipientName: request.recipientName,
          status: request.status,
        },
      ]),
    );
  }

  /**
   * State of the caller's request in a direct room that nobody accepted, or null for any other room:
   * the composer stays shut while the person has not answered, and for good once they refused.
   */
  sentRequestStatus(channelId: string | null | undefined): 'PENDING' | 'DECLINED' | null {
    if (!channelId) return null;
    return (
      this.messageRequests.sent().find(request => request.channelId === channelId)?.status ?? null
    );
  }

  /**
   * Group rows of every course, named and tagged by their course, followed by the friend groups
   * (HU-06), which belong to no course.
   */
  allGroupRows(): readonly PanelRow[] {
    const unread = this.unreadState();
    const muted = this.mute.muted();
    const courseRows = this.courses().flatMap(course =>
      groupRows({
        courseId: course.id,
        channel: this.groupChannelsState().get(course.id) ?? null,
        unread,
        muted,
      }).map(row => ({ ...row, title: course.name, courseTag: courseTag(course.name) })),
    );
    return this.newestFirst([
      ...courseRows,
      ...friendGroupRows({
        conversations: this.conversations(),
        names: this.roomNames(),
        unread,
        muted,
      }),
    ]);
  }

  /**
   * The room with the most recent message first. Rooms with no message keep their usual order
   * (unread first, then by name) after the rest.
   */
  private newestFirst(rows: readonly PanelRow[]): PanelRow[] {
    const stored = this.storedLastMessages();
    const live = this.recency.latest();
    return byRecentMessage(rows, row => {
      const channelId =
        row.target.kind === 'course'
          ? this.groupChannelsState().get(row.target.courseId)?.id
          : row.target.conversationId;
      if (!channelId) return null;
      return newerTime(stored.get(channelId), live.get(channelId));
    });
  }

  /** Role of the signed-in person, as the chat directory understands it. */
  actorRole(): ParticipantRole {
    return chatRole(this.tokenStore.roles()[0] ?? null);
  }

  /**
   * Asks the backend to open (or reuse) the direct conversation with a person and
   * returns it. `courseId` is `null` when the panel has no course selected.
   * Without a signed-in actor the call is refused before it crosses the wire.
   */
  openWith(person: PanelDirectoryPerson, courseId: string | null): Observable<Conversation> {
    const actor = this.actor();
    if (!actor) {
      return throwError(() => new Error('The chat panel needs a signed-in actor to open a room.'));
    }
    const request: OpenConversationRequest = {
      actor,
      peer: { id: person.userId, role: person.role },
      course:
        actor.role === 'ADMIN' || person.role === 'ADMIN' || courseId === null
          ? null
          : this.courseFor(courseId, actor),
      reason: person.role === 'ADMIN' || actor.role === 'ADMIN' ? 'Consulta de la cursada' : null,
    };
    return this.chat.openConversation(request);
  }

  /** Cohort phase the chat stored. Unknown courses count as active. */
  coursePhase(courseId: string): string {
    return this.phaseOf(courseId);
  }

  /** The category phase of a course, defaulting to `'ACTIVE'` when it is unknown. */
  private phaseOf(courseId: string): string {
    return this.coursePhasesState().get(courseId) ?? 'ACTIVE';
  }

  /** Signed-in actor of the directory and open calls; null when the session is unknown. */
  private actor(): DirectoryPerson | null {
    const id = this.selfId();
    if (!id) {
      return null;
    }
    return { id, role: this.actorRole() };
  }

  /** Signed-in person, used to find the counterpart of a one-to-one room; null when unknown. */
  private selfId(): string | null {
    const id = this.auth.currentUser()?.id ?? this.tokenStore.userId() ?? '';
    return id.trim() || null;
  }

  /** Roster the directory may offer: course people, plus staff the role may contact. */
  private rosterFor(courseId: string, actor: DirectoryPerson): readonly RosterPerson[] {
    if (actor.role === 'ADMIN') {
      return this.staffState().filter(
        person => person.role === 'ADMIN' || person.role === 'PROFESSOR',
      );
    }
    const course = this.courseRostersState().get(courseId) ?? [];
    if (actor.role !== 'PROFESSOR') return course;
    const known = new Set(course.map(person => person.userId));
    const admins = this.staffState().filter(
      person => person.role === 'ADMIN' && !known.has(person.userId),
    );
    return [...course, ...admins];
  }

  /**
   * Professors the signed-in professor may see in the floating panel, loaded from
   * `GET /api/notifications/chat/directory?scope=all` (tpi-notifications, paginates up
   * to 50 per request, cached server-side with Redis).
   *
   * Only PROFESSOR loads this on init, to name and offer other professors. Admins have no chat,
   * so they are left out of the staff a professor may contact.
   * ADMINs do not use this method — their directory search is driven by
   * AdminSupportService reactively when they type a query.
   * A forbidden or failed call stays empty silently, without the global toast.
   */
  private loadStaff(): void {
    const role = this.actorRole();
    if (role !== 'PROFESSOR') return;
    this.http
      .get<ChatDirectoryPage>('/notifications/chat/directory?scope=all&page=0&size=50', {
        context: skipErrorToast(),
      })
      .pipe(
        catchError(() => of<ChatDirectoryPage>({ content: [] })),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(page => {
        const people = (page.content ?? []).flatMap(person => {
          const staffRole = chatRole(person.role);
          if (staffRole !== 'PROFESSOR') return [];
          const name =
            person.fullName?.trim() ??
            `${person.firstNames ?? ''} ${person.lastNames ?? ''}`.trim();
          if (!person.userId || !name) return [];
          return [
            {
              userId: person.userId,
              name,
              legajo: null,
              role: staffRole,
            },
          ];
        });
        this.directory.remember(people);
        this.staffState.set(people);
      });
  }

  /** The course snapshot of `openWith`, built from the roster loaded during hydration. */
  private courseFor(courseId: string, actor: DirectoryPerson): DirectoryCourse | null {
    const roster = this.courseRostersState().get(courseId);
    if (!roster) {
      return null;
    }
    return courseSnapshot(courseId, this.phaseOf(courseId), roster, actor);
  }

  /**
   * Fills every signal of the panel from the loaded cohorts.
   * Reloads the conversations resource as a fire-and-forget trigger (its own
   * failure is surfaced by `conversationsFailed`), then joins every roster,
   * every course channel and the unread breakdown so `status` turns `'ready'`
   * only once all of them have settled.
   */
  private hydrate(cohorts: readonly MyCohortSummary[]): void {
    // The cohort's own name: a student in several cohorts of one subject must tell them apart.
    this.coursesBase.set(
      cohorts.map(cohort => ({ id: cohort.id, name: cohortDisplayName(cohort) })),
    );
    this.coursePhasesState.set(
      new Map(cohorts.map(cohort => [cohort.id, chatPhase(cohort.status)])),
    );
    const rosters = cohorts.flatMap(cohort => [
      this.roster$(cohort.id, 'STUDENT'),
      this.roster$(cohort.id, 'PROFESSOR'),
    ]);
    const channels = cohorts.map(cohort => this.channel$(cohort.id));
    this.chat.conversations.reload();
    // `unread$` is always part of the join so the stream emits even with no
    // cohorts: `forkJoin([])` would complete without emitting.
    forkJoin([...rosters, ...channels, this.unread$()])
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.statusState.set('ready'));
  }

  /**
   * One role of a course roster, tolerating a failing request. The panel reads it on its own and a
   * refusal (a roster this role may not list) only leaves those names out, so it raises no toast.
   */
  private roster$(cohortId: string, role: RosterRole): Observable<CohortParticipantPageResponse> {
    return this.http
      .get<CohortParticipantPageResponse>(
        `/course/course-cohorts/${encodeURIComponent(cohortId)}/participants?role=${role}&page=0&size=100`,
        { context: skipErrorToast() },
      )
      .pipe(
        catchError((error: unknown) => {
          this.noteFailure(cohortId, error);
          return of<CohortParticipantPageResponse>({ content: [] });
        }),
        tap(page => this.rememberRoster(cohortId, page.content ?? [])),
      );
  }

  /**
   * Stores the valid participants of a roster in the shared people directory, for
   * the bubble names, and keeps the per-course roster the search and the course
   * snapshot of `openWith` read.
   */
  private rememberRoster(cohortId: string, participants: readonly CohortParticipant[]): void {
    const people = participants
      .map(participant => rosterPerson(participant))
      .filter((person): person is RosterPerson => person !== null);
    if (people.length === 0) {
      return;
    }
    this.directory.remember(
      people.map(person => ({ userId: person.userId, name: person.name, role: person.role })),
    );
    this.courseRostersState.update(current => {
      const next = new Map(current);
      const known = next.get(cohortId) ?? [];
      const byId = new Map(known.map(person => [person.userId, person]));
      for (const person of people) {
        byId.set(person.userId, person);
      }
      next.set(cohortId, [...byId.values()]);
      return next;
    });
  }

  /**
   * Remembers a course whose read failed for a reason that may pass. A refusal or a missing room is
   * expected (a role may not list a roster, a course may have no room), so it is not a failure.
   */
  private noteFailure(cohortId: string, error: unknown): void {
    if ([401, 403, 404].includes(errorStatus(error))) return;
    this.failedCoursesState.update(current => new Set(current).add(cohortId));
  }

  /** The group channel of one course, tolerating a failing request. */
  private channel$(cohortId: string): Observable<CourseChannel | null> {
    return this.chat.fetchCourseChannel(cohortId).pipe(
      catchError((error: unknown) => {
        this.noteFailure(cohortId, error);
        return of<CourseChannel | null>(null);
      }),
      tap(channel => {
        if (channel?.id) {
          this.groupChannelsState.update(current => new Map(current).set(cohortId, channel));
        }
      }),
    );
  }

  /** The unread breakdown, keeping the previous map when it fails. */
  private unread$(): Observable<ChatUnreadBreakdown | null> {
    return this.chat.unreadBreakdown().pipe(
      catchError(() => of<ChatUnreadBreakdown | null>(null)),
      tap(breakdown => {
        if (breakdown) {
          this.unreadState.set(unreadByChannel(breakdown));
        }
      }),
    );
  }

  /** Refreshes the unread counts, leaving the loaded lists untouched. */
  private loadUnread(): void {
    this.unread$().pipe(takeUntilDestroyed(this.destroyRef)).subscribe();
  }
}

/**
 * Rows of every course, each tagged with its course. A person who belongs to no course (an admin
 * offered to every course) is kept once, with no tag.
 */
function withCourses<T extends PanelDirectoryPerson>(
  courses: readonly PanelCourse[],
  rowsOf: (course: PanelCourse) => readonly T[],
): readonly T[] {
  const rows: T[] = [];
  const outsideCourses = new Set<string>();
  for (const course of courses) {
    for (const row of rowsOf(course)) {
      if (row.role === 'ADMIN') {
        if (!outsideCourses.has(row.userId)) {
          outsideCourses.add(row.userId);
          rows.push({ ...row, courseId: null, courseTag: null });
        }
        continue;
      }
      rows.push({ ...row, courseId: course.id, courseTag: courseTag(course.name) });
    }
  }
  return rows;
}

/** The later of two instants, either of which may be missing. */
function newerTime(a: string | undefined, b: string | undefined): string | null {
  if (!a || !b) return a ?? b ?? null;
  return Date.parse(b) > Date.parse(a) ? b : a;
}

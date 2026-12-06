import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { finalize, map, of, switchMap } from 'rxjs';

import { GenericEmptyState } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { AGENT_ROLE } from '../../../../shared/agent/agent.models';
import { ChatAudioPlaybackService } from '../../data-access/chat-audio-playback.service';
import { ChatChannelStateService } from '../../data-access/chat-channel-state.service';
import {
  ReplyQuote,
  ReplyQuoteContext,
  quoteOf,
  referenceTo,
} from '../../data-access/chat-reply.logic';
import { ChatReplyBarTarget } from '../../ui/chat-reply-bar/chat-reply-bar.component';
import { ChatMuteService } from '../../data-access/chat-mute.service';
import { ChatService } from '../../data-access/chat.service';
import { ChatPanelDataService } from '../../data-access/chat-panel-data.service';
import { ChatStompService } from '../../data-access/chat-stomp.service';
import {
  CHAT_AUDIO_MAX_BYTES,
  CourseChannelStatus,
  LocalChatMessage,
  normalizeCourseChannel,
} from '../../data-access/chat.models';
import { ChatRecordedAudio } from '../../ui/chat-audio-recorder/chat-audio-recorder.component';
import { ChatPollDraft } from '../../ui/chat-poll-composer/chat-poll-composer.component';
import { ChatPeopleDirectory, courseAccent } from '../../data-access/chat-people-directory';
import { reviewOf } from '../../data-access/chat-review.logic';
import { MentionCandidate } from '../../data-access/chat-mentions.logic';
import { PresenceService } from '../../data-access/presence.service';
import { CourseChannelMessage } from '../../ui/channel-message-item/channel-message-item.component';
import { ChatReportDockComponent } from '../../ui/chat-report-dock/chat-report-dock.component';
import {
  ChannelPinnedView,
  ChannelPollVote,
  CourseChannelDraft,
  CourseChannelViewComponent,
} from '../../ui/course-channel-view/course-channel-view.component';
import { ChatClearConfirmComponent } from '../../ui/chat-clear-confirm/chat-clear-confirm.component';

/** Private broker queue where the backend reports send failures (`<status> <CODE>`). */
const CHANNEL_ERROR_DESTINATION = '/user/queue/errors';

/** Shape of a server message id, so a malformed `?message=` is ignored. */
const MESSAGE_ID = /^[0-9a-f-]{36}$/i;

/** Key this container registers its presence watch under. */
const PRESENCE_OWNER = 'course-channel';

/**
 * Container of a course group channel (HU3/1).
 *
 * Resolves the course channel, seeds the shared `ChatChannelStateService` with
 * the REST history and the live STOMP feed, and mirrors the channel state
 * (status, membership) down to the presentational view. Sending goes over STOMP,
 * the same path the channel page uses.
 *
 * A `422 ROOM_CLOSED` on `/user/queue/errors` flips the channel to read-only, so
 * an archived course blocks sending even without a reload. The author role of
 * each message is resolved from the channel membership; the live payload does
 * not carry it.
 */
@Component({
  selector: 'app-course-channel-page',
  standalone: true,
  imports: [
    GenericEmptyState,
    CourseChannelViewComponent,
    ChatReportDockComponent,
    ChatClearConfirmComponent,
    TPipe,
  ],
  template: `
    @if (isDraftForStudent()) {
      <generic-empty-state
        [title]="'chat.courseChannel.draftUnavailableTitle' | t"
        [description]="'chat.courseChannel.draftUnavailableDescription' | t"
      />
    } @else {
      <app-course-channel-view
        [channelName]="channelName()"
        [channelId]="channelId() ?? null"
        [selfId]="authorId()"
        [memberIds]="receiptMembers()"
        [readState]="readState()"
        [typingUserIds]="typingUserIds()"
        (typingChange)="notifyTyping($event)"
        [status]="status()"
        [onlineCount]="onlineCount()"
        [messages]="messages()"
        [readOnly]="readOnly()"
        [sending]="sending()"
        [isLoading]="isLoading()"
        [loadError]="loadError()"
        [sendError]="sendError()"
        [muted]="muted()"
        [muteBusy]="muteBusy()"
        [clearBusy]="clearing()"
        [mentionCandidates]="mentionCandidates()"
        [showingOlder]="showingOlder()"
        [replyingTo]="replyingTo()"
        [pinned]="pinnedViews()"
        [pinBusy]="pinBusy()"
        [pinError]="pinError()"
        [pollBusy]="creatingPoll()"
        [pollError]="pollError()"
        [audioBusy]="sendingAudio()"
        [audioError]="audioError()"
        (pinToggle)="togglePin($event.messageId, $event.pin)"
        (openMessage)="aroundMessageId.set($event)"
        (createPoll)="createPoll($event)"
        (vote)="vote($event)"
        (closePoll)="closePoll($event)"
        (sendAudio)="sendAudio($event)"
        (loadAudio)="audioPlayback.load($event)"
        (soundEffect)="sendSoundEffect($event)"
        (send)="send($event)"
        (reply)="startReply($event)"
        (replyCancel)="cancelReply()"
        (retry)="reload()"
        (report)="reports.open($event.id)"
        (mutedChange)="setMuted($event)"
        (clearRequested)="confirmingClear.set(true)"
        (jumpToLatest)="aroundMessageId.set(null)"
        (expandRequested)="expandRequested.emit()"
        [initialPanel]="initialPanel()"
      >
        <app-chat-report-dock #reports chatComposerTop />
      </app-course-channel-view>
    }

    <app-chat-clear-confirm [(open)]="confirmingClear" (confirmed)="clearConversation()" />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseChannelPageComponent {
  private readonly chat = inject(ChatService);
  private readonly auth = inject(AuthService);
  private readonly channelState = inject(ChatChannelStateService);
  private readonly stomp = inject(ChatStompService);
  private readonly i18n = inject(I18nPort);
  /** Name of the agent on its lines; follows the language. */
  private readonly agentName = this.i18n.translate('agent.name');
  private readonly mute = inject(ChatMuteService);
  private readonly toast = inject(ToastService);
  private readonly people = inject(ChatPeopleDirectory);
  private readonly presence = inject(PresenceService);
  private readonly panelData = inject(ChatPanelDataService);
  readonly audioPlayback = inject(ChatAudioPlaybackService);
  private readonly route = inject(ActivatedRoute, { optional: true });
  private readonly destroyRef = inject(DestroyRef);

  readonly courseId = input<string | undefined>(
    this.route?.snapshot.paramMap.get('courseId') ?? undefined,
  );

  /** Message to open the room on, given by the chat panel (a mention notification, HU3/16). */
  readonly focusMessageId = input<string | null>(null);
  /** Asks the host to open the expanded chat view. */
  readonly expandRequested = output<void>();
  /** Panel to open initially in the channel view. */
  readonly initialPanel = input<'none' | 'emoji' | 'sound' | 'poll' | 'audio'>('none');

  /** `?message=` of the full-page route, the other way a mention notification opens the room. */
  private readonly routeMessageId = toSignal(
    this.route?.queryParamMap.pipe(map(params => params.get('message'))) ?? of(null),
    { initialValue: null },
  );

  /** Message whose surroundings the feed shows; cleared to go back to the newest lines. */
  readonly aroundMessageId = linkedSignal<string | null>(() => {
    const requested = this.focusMessageId() ?? this.routeMessageId();
    return requested && MESSAGE_ID.test(requested) ? requested : null;
  });

  readonly courseChannelResource = this.chat.courseChannel(() => this.courseId());

  readonly historyResource = this.chat.history(
    () => this.channelId(),
    () => this.aroundMessageId(),
  );

  readonly channel = computed(() => {
    const fetched = this.courseChannelResource.error() ? null : this.courseChannelResource.value();
    if (fetched?.id) return fetched;
    const courseId = this.courseId();
    if (!courseId || this.chat.conversations.error()) return fetched ?? undefined;
    const conversation = (this.chat.conversations.value() ?? []).find(
      item => item.courseId === courseId && item.kind === 'GROUP',
    );
    if (!conversation) return fetched ?? undefined;
    return normalizeCourseChannel({
      id: conversation.id,
      courseId: conversation.courseId,
      status: conversation.canWrite ? 'ACTIVE' : 'READ_ONLY',
      members: conversation.members,
      memberIds: conversation.memberIds,
    });
  });
  readonly channelId = computed(() => this.channel()?.id);

  readonly authorId = computed<string | null>(() => this.auth.currentUser()?.id ?? null);
  readonly isStudent = computed(() => this.auth.currentUser()?.role === 'STUDENT');

  /** Set when the broker rejects a send because the course is archived. */
  readonly forcedReadOnly = signal(false);
  readonly sendError = signal<string | null>(null);
  /** True while the "clear chat" confirmation is open. */
  readonly confirmingClear = signal(false);
  /** True while the clear request is in flight. */
  readonly clearing = signal(false);

  readonly status = computed<CourseChannelStatus>(() => this.channel()?.status ?? 'ACTIVE');
  readonly readOnly = computed(
    () => this.channel()?.status === 'READ_ONLY' || this.forcedReadOnly(),
  );
  readonly isDraftForStudent = computed(
    () => this.isStudent() && this.channel()?.status === 'DRAFT',
  );

  /** Whether the person silenced this group channel (HU3/17). */
  readonly muted = computed(() => this.mute.isMuted(this.channelId()));
  /** True while a mute change of this channel is in flight. */
  readonly muteBusy = computed(() => this.mute.isPending(this.channelId()));

  readonly isLoading = computed(
    () => this.courseChannelResource.isLoading() || this.historyResource.isLoading(),
  );

  readonly loadError = computed<string | null>(() => {
    const channelMissing =
      !this.channel()?.id &&
      (this.courseChannelResource.error() ?? this.chat.conversations.error());
    if (channelMissing || this.historyResource.error()) {
      return this.i18n.t('chat.courseChannel.loadError');
    }
    return null;
  });

  /** The sala takes the course name. A friend-style title stays on the direct room. */
  readonly channelName = computed(() => {
    const courseId = this.courseId();
    const course = courseId
      ? this.panelData.courses().find(item => item.id === courseId)
      : undefined;
    return course?.name ?? this.i18n.t('chat.courseChannel.title');
  });

  readonly receiptMembers = computed(() =>
    (this.channel()?.members ?? []).map(member => member.userId),
  );

  /**
   * Channel whose online count is read. Null while the channel resource is in
   * an error state, where reading its value would throw.
   */
  readonly presenceChannelId = computed<string | null>(() => this.channel()?.id ?? null);

  /** People online in this channel; unavailable renders no line (HU3/18 T07). */
  readonly onlineCount = computed(() => this.presence.countOf(this.presenceChannelId()));

  readonly sending = computed(() => this.channelState.pendingCount() > 0);

  /**
   * Members that can be mentioned (HU3/16): only in an active group, never the author, and
   * only people whose name the roster gave, since the mention is written as `@Name`.
   */
  readonly mentionCandidates = computed<MentionCandidate[]>(() => {
    const channel = this.channel();
    if (channel?.status !== 'ACTIVE' || this.readOnly()) {
      return [];
    }
    const viewerId = this.authorId();
    return channel.members.flatMap(member => {
      const name = member.userId === viewerId ? null : this.people.nameOf(member.userId);
      const role = this.roleFor(member.userId);
      return name && role ? [{ userId: member.userId, name, role }] : [];
    });
  });

  /** How to name the author of an answered message: the viewer reads "Vos" for their own. */
  private readonly quoteContext = computed<ReplyQuoteContext>(() => ({
    viewerId: this.authorId(),
    youLabel: this.i18n.t('chat.reply.you'),
    nameOf: (userId: string): string | null => this.people.nameOf(userId),
  }));

  /** Whom the next message answers (HU3/22), for the bar above the text field. */
  readonly replyingTo = computed<ChatReplyBarTarget | null>(() => {
    const target = this.channelState.replyTarget();
    if (!target) {
      return null;
    }
    const quote = quoteOf(referenceTo(target), this.quoteContext());
    return { authorName: quote.authorName, text: quote.text ?? '' };
  });

  /**
   * The quote of an answered message. The chat may send the answered message as unavailable (the
   * agent answers it from llm-service), while that message is right above in the loaded history:
   * then it is quoted from there. An agent answer without it shows no quote, not "unavailable".
   */
  private replyQuote(message: LocalChatMessage): ReplyQuote | undefined {
    const reference = message.replyTo;
    if (!reference) {
      return undefined;
    }
    if (!reference.available) {
      const parent = this.channelState.messages().find(item => item.id === reference.messageId);
      if (parent) {
        return quoteOf(referenceTo(parent), this.quoteContext());
      }
      if (message.agent) {
        return undefined;
      }
    }
    return quoteOf(reference, this.quoteContext());
  }

  readonly messages = computed<CourseChannelMessage[]>(() => {
    const reportedIds = this.channelState.reportedMessageIds();
    const clearedIds = this.channelState.clearedReportIds();
    return this.channelState.messages().map(message => ({
      id: message.id || message.clientMessageId,
      text: message.text,
      from: message.from,
      authorRole: message.agent ? AGENT_ROLE : this.roleFor(message.authorId),
      authorName: message.agent ? this.agentName() : this.people.nameOf(message.authorId),
      agent: message.agent ?? false,
      citations: message.citations ?? [],
      broadcast: message.broadcast === true,
      authorId: message.authorId,
      courseAccent:
        this.roleFor(message.authorId) === 'PROFESSOR' ? courseAccent(this.courseId() ?? '') : null,
      status: message.status,
      createdAt: message.createdAt,
      displayMessage: message.displayMessage,
      mentions: (message.mentions ?? []).flatMap(userId => this.people.nameOf(userId) ?? []),
      highlighted: message.id === this.aroundMessageId(),
      replyTo: this.replyQuote(message),
      reported: reportedIds.has(message.id || message.clientMessageId),
      conductBlock: message.conductBlock === true,
      review: reviewOf(message, reportedIds, clearedIds),
      ...(message.kind === 'POLL' && message.poll
        ? {
            kind: 'POLL' as const,
            poll: message.poll,
            pollBusy: this.pollsInFlight().has(message.poll.pollId),
          }
        : {}),
      ...(message.kind === 'AUDIO' && message.audio
        ? {
            kind: 'AUDIO' as const,
            audio: message.audio,
            audioSource: this.audioPlayback.sources().get(message.audio.attachmentId) ?? null,
          }
        : {}),
      pinned: this.pinnedIds().has(message.id),
    }));
  });

  /** When each member last read the channel; null until the server answered. */
  readonly readState = this.channelState.readState;
  /** Other members writing right now. */
  readonly typingUserIds = this.channelState.typingUserIds;

  /** True while a pin change is in flight. */
  readonly pinBusy = signal(false);
  /** Why the last pin change failed. */
  readonly pinError = signal<string | null>(null);
  readonly creatingPoll = signal(false);
  readonly pollError = signal<string | null>(null);
  /** Polls with a vote or a close in flight. */
  readonly pollsInFlight = signal<ReadonlySet<string>>(new Set());
  readonly sendingAudio = signal(false);
  readonly audioError = signal<string | null>(null);

  /** Pinned messages, with their authors named, for the "Anclados" list. */
  readonly pinnedViews = computed<ChannelPinnedView[]>(() =>
    this.channelState.pinnedMessages().map(pin => ({
      id: pin.id,
      authorName:
        pin.authorType === 'AGENT' || pin.authorRole === AGENT_ROLE
          ? this.agentName()
          : this.people.nameOf(pin.authorId),
      text: pin.content,
      kind: pin.kind,
    })),
  );

  private readonly pinnedIds = computed(
    () => new Set(this.channelState.pinnedMessages().map(pin => pin.id)),
  );

  /** True while the feed shows the lines around a mentioned message, not the newest ones. */
  readonly showingOlder = computed(() => this.aroundMessageId() !== null);

  constructor() {
    effect(() => {
      const id = this.channelId();
      if (id) {
        this.channelState.initializeChannel(id);
        // Pins belong to course channels only: the direct rooms never ask for them.
        untracked(() => this.channelState.loadPins());
      }
    });

    // The channel state lives as long as the app: without this, the server keeps counting the
    // person as reading the room after the view is gone, and sends them no notice.
    this.destroyRef.onDestroy(() => {
      const id = untracked(() => this.channelId());
      if (id) {
        this.channelState.leaveChannel(id);
      }
      this.audioPlayback.reset();
    });

    effect(() => {
      const id = this.channelId();
      const viewerId = this.authorId();
      if (!id || !viewerId || this.historyResource.error()) return;
      const page = this.historyResource.value();
      const messages = page?.messages;
      if (messages) this.channelState.seedDelivered(messages, viewerId);
    });

    effect(() => {
      const channelId = this.presenceChannelId();
      untracked(() => this.presence.watchChannel(PRESENCE_OWNER, channelId));
    });

    this.stomp
      .subscribe<string>(CHANNEL_ERROR_DESTINATION)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(raw => this.handleRealtimeError(raw));
  }

  /** The person picked "Responder" in a message: the next send answers it. */
  startReply(message: CourseChannelMessage): void {
    this.channelState.startReply(message.id);
  }

  cancelReply(): void {
    this.channelState.cancelReply();
  }

  send(draft: CourseChannelDraft): void {
    const authorId = this.authorId();
    if (!authorId || !this.channelId()) {
      return;
    }
    this.sendError.set(null);
    this.channelState.sendMessage(authorId, draft.text, draft.mentions);
  }

  sendSoundEffect(soundId: string): void {
    this.channelState.sendSoundEffect(soundId);
  }

  /** The viewer is writing (or stopped): the state throttles what reaches the others. */
  notifyTyping(typing: boolean): void {
    if (!this.readOnly()) this.channelState.notifyTyping(typing);
  }

  /**
   * Pins or unpins a message. Any member may; the channel keeps three at most, so a fourth one is
   * explained instead of failing silently. The list follows the server's answer.
   */
  togglePin(messageId: string, pin: boolean): void {
    const channelId = this.channelId();
    if (!channelId || this.pinBusy()) return;
    this.pinBusy.set(true);
    this.pinError.set(null);
    const request = pin
      ? this.chat.pin(channelId, messageId)
      : this.chat.unpin(channelId, messageId);
    request
      .pipe(
        finalize(() => this.pinBusy.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: answer => {
          this.channelState.setPins(answer.pinnedMessages ?? []);
          this.toast.success(this.i18n.t(pin ? 'chat.pins.pinned' : 'chat.pins.unpinned'));
        },
        error: (error: unknown) => {
          const status = httpStatusOf(error);
          this.pinError.set(
            this.i18n.t(
              status === 409
                ? 'chat.pins.errors.limit'
                : status === 404
                  ? 'chat.pins.errors.gone'
                  : status === 403
                    ? 'chat.pins.errors.forbidden'
                    : 'chat.pins.errors.generic',
            ),
          );
          // Someone else may have changed the pins meanwhile: show what the server has.
          this.channelState.loadPins();
        },
      });
  }

  /** Creates a poll; its question becomes a line of the channel with the poll inside. */
  createPoll(draft: ChatPollDraft): void {
    const channelId = this.channelId();
    const authorId = this.authorId();
    if (!channelId || !authorId || this.creatingPoll()) return;
    this.creatingPoll.set(true);
    this.pollError.set(null);
    this.chat
      .createPoll(channelId, { ...draft, clientMessageId: crypto.randomUUID() })
      .pipe(
        finalize(() => this.creatingPoll.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: poll => this.channelState.upsertPoll(poll, authorId),
        error: (error: unknown) => this.pollError.set(this.pollErrorText(error)),
      });
  }

  /** Votes in a poll, replacing the viewer's previous vote. */
  vote(vote: ChannelPollVote): void {
    this.runPoll(vote.pollId, this.chat.votePoll(vote.pollId, vote.optionIds));
  }

  /** Closes a poll: only its creator or the staff see the action. */
  closePoll(pollId: string): void {
    this.runPoll(pollId, this.chat.closePoll(pollId));
  }

  /**
   * Uploads a voice note and sends it as a message. The upload is checked against the 16 MB limit
   * first; the server answers its own limits with 400 or 413.
   */
  sendAudio(take: ChatRecordedAudio): void {
    const channelId = this.channelId();
    const authorId = this.authorId();
    if (!channelId || !authorId || this.sendingAudio()) return;
    if (take.blob.size > CHAT_AUDIO_MAX_BYTES) {
      this.audioError.set(this.i18n.t('chat.audio.errors.tooLarge'));
      return;
    }
    this.sendingAudio.set(true);
    this.audioError.set(null);
    this.chat
      .uploadAudio(channelId, take.blob, take.durationMs)
      .pipe(
        switchMap(attachment =>
          this.chat.sendAudioMessage(channelId, {
            attachmentId: attachment.attachmentId,
            clientMessageId: crypto.randomUUID(),
            durationMs: Math.round(take.durationMs),
          }),
        ),
        finalize(() => this.sendingAudio.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: sent => this.channelState.upsertAudio(sent, authorId),
        error: (error: unknown) => this.audioError.set(this.audioErrorText(error)),
      });
  }

  private runPoll(pollId: string, request: ReturnType<ChatService['votePoll']>): void {
    if (this.pollsInFlight().has(pollId)) return;
    this.pollsInFlight.update(ids => new Set([...ids, pollId]));
    request
      .pipe(
        finalize(() =>
          this.pollsInFlight.update(ids => new Set([...ids].filter(id => id !== pollId))),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: poll => this.channelState.upsertPoll(poll),
        error: (error: unknown) => this.toast.error(this.pollErrorText(error)),
      });
  }

  private pollErrorText(error: unknown): string {
    switch (httpStatusOf(error)) {
      case 409:
        return this.i18n.t('chat.poll.errors.closed');
      case 403:
        return this.i18n.t('chat.poll.errors.forbidden');
      case 404:
        return this.i18n.t('chat.poll.errors.gone');
      case 400:
        return this.i18n.t('chat.poll.errors.invalid');
      default:
        return this.i18n.t('chat.poll.errors.generic');
    }
  }

  private audioErrorText(error: unknown): string {
    switch (httpStatusOf(error)) {
      case 413:
        return this.i18n.t('chat.audio.errors.tooLarge');
      case 422:
        return this.i18n.t('chat.audio.errors.rejected');
      case 404:
        return this.i18n.t('chat.audio.missing');
      case 400:
        return this.i18n.t('chat.audio.errors.rejected');
      case 403:
        return this.i18n.t('chat.audio.errors.forbidden');
      default:
        return this.i18n.t('chat.audio.errors.generic');
    }
  }

  /**
   * Silences or unsilences the group channel. The control already shows the new state,
   * so a failure only has to report itself: the service puts the previous state back.
   */
  setMuted(muted: boolean): void {
    const channelId = this.channelId();
    if (!channelId) {
      return;
    }
    this.mute
      .setMuted(channelId, muted)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ error: () => this.toast.error(this.i18n.t('chat.mute.error')) });
  }

  /**
   * Clears the conversation for the signed-in person only. The local thread is emptied before the
   * history is fetched again, since seeding merges what is still on screen.
   */
  clearConversation(): void {
    const channelId = this.channelId();
    if (!channelId || this.clearing()) {
      return;
    }
    this.clearing.set(true);
    this.chat
      .clearRoom(channelId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.channelState.clearLocalMessages();
          this.historyResource.reload();
          this.panelData.refreshUnread();
          this.toast.success(this.i18n.t('chat.clear.success'));
          this.clearing.set(false);
        },
        error: () => {
          this.toast.error(this.i18n.t('chat.clear.error'));
          this.clearing.set(false);
        },
      });
  }

  reload(): void {
    this.courseChannelResource.reload();
    this.historyResource.reload();
  }

  private handleRealtimeError(raw: string): void {
    const code = this.errorCode(raw);
    if (code === 'ROOM_CLOSED') {
      this.forcedReadOnly.set(true);
      return;
    }
    if (code.endsWith('PARENT_NOT_FOUND')) {
      this.sendError.set(this.i18n.t('chat.reply.parentGone'));
      return;
    }
    this.sendError.set(this.i18n.t('chat.courseChannel.sendError'));
  }

  private errorCode(raw: string): string {
    return /([A-Z][A-Z_]+)\s*$/.exec(raw.trim())?.[1] ?? '';
  }

  private roleFor(authorId: string): string | null {
    const listed = this.channel()
      ?.members.find(member => member.userId === authorId)
      ?.role.trim();
    if (listed) {
      return listed;
    }
    return this.people.roleOf(authorId);
  }
}

import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { finalize, switchMap } from 'rxjs';

import { GenericButton, GenericCallout, GenericConfirmModal } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { valueOr } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { ChatAudioPlaybackService } from '../../data-access/chat-audio-playback.service';
import { ChatChannelStateService } from '../../data-access/chat-channel-state.service';
import { ChatRecordedAudio } from '../../ui/chat-audio-recorder/chat-audio-recorder.component';
import { ReplyQuoteContext, quoteOf, referenceTo } from '../../data-access/chat-reply.logic';
import { ChatReplyBarTarget } from '../../ui/chat-reply-bar/chat-reply-bar.component';
import { ChatMuteService } from '../../data-access/chat-mute.service';
import { ChatStompService } from '../../data-access/chat-stomp.service';
import { ChatService } from '../../data-access/chat.service';
import { ChatPanelDataService } from '../../data-access/chat-panel-data.service';
import { ChatPeopleDirectory, courseAccent } from '../../data-access/chat-people-directory';
import { isReportableRoomKind } from '../../data-access/chat-reports.models';
import { reviewOf } from '../../data-access/chat-review.logic';
import { PresenceService } from '../../data-access/presence.service';
import { CourseChannelMessage } from '../../ui/channel-message-item/channel-message-item.component';
import { ChatReportDockComponent } from '../../ui/chat-report-dock/chat-report-dock.component';
import { DirectConversationViewComponent } from '../../ui/direct-conversation-view/direct-conversation-view.component';
import { ChatClearConfirmComponent } from '../../ui/chat-clear-confirm/chat-clear-confirm.component';
import { ChatBlockConfirmComponent } from '../../ui/chat-block-confirm/chat-block-confirm.component';
import { ChatBlockService } from '../../data-access/chat-block.service';
import {
  BLOCKABLE_KINDS,
  CHAT_AUDIO_MAX_BYTES,
  ChatBlockState,
  FRIEND_GROUP_MAX_MEMBERS,
} from '../../data-access/chat.models';
import { ChatPanelStateService } from '../../data-access/chat-panel-state.service';
import {
  ChatPeoplePickerComponent,
  PickablePerson,
} from '../../ui/chat-people-picker/chat-people-picker.component';

/** Private broker queue where the backend reports send failures (`<status> <CODE>`). */
const CHANNEL_ERROR_DESTINATION = '/user/queue/errors';

/** Key this container registers its presence watch under. */
const PRESENCE_OWNER = 'direct-conversation';

/**
 * Direct student-teacher conversation (HU3/4 T07/T08).
 *
 * Reuses the shared chat transport and state; the institutional badge is shown
 * when the conversation kind is `STUDENT_TEACHER`. The author role of each
 * message is derived from the viewer (their own messages carry their role, the
 * peer's carry the opposite one), because the live payload does not include it.
 */
@Component({
  selector: 'app-direct-conversation-page',
  standalone: true,
  imports: [
    DirectConversationViewComponent,
    ChatReportDockComponent,
    ChatClearConfirmComponent,
    ChatBlockConfirmComponent,
    ChatPeoplePickerComponent,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    TPipe,
  ],
  template: `
    <app-direct-conversation-view
      [title]="peerTitle()"
      [channelId]="roomId() ?? null"
      [selfId]="actorId()"
      [memberIds]="receiptMembers()"
      [peerPresence]="peerPresence()"
      [messages]="messages()"
      [institutional]="institutional()"
      [readOnly]="readOnly()"
      [sending]="sending()"
      [isLoading]="isLoading()"
      [loadError]="loadError()"
      [sendError]="sendError()"
      [muted]="muted()"
      [muteBusy]="muteBusy()"
      [clearBusy]="clearing()"
      [blockable]="blockable()"
      [blockState]="blockState()"
      [requestStatus]="requestStatus()"
      [blockBusy]="blockBusy()"
      [friendGroup]="isFriendGroup()"
      [reportable]="reportable()"
      [replyingTo]="replyingTo()"
      [readState]="readState()"
      [typingUserIds]="typingUserIds()"
      (typingChange)="notifyTyping($event)"
      [audioBusy]="sendingAudio()"
      [audioError]="audioError()"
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
      (blockRequested)="confirmingBlock.set(true)"
      (unblockRequested)="unblockPeer()"
      (inviteRequested)="openInvite()"
      (leaveRequested)="confirmingLeave.set(true)"
    >
      <app-chat-report-dock #reports chatComposerTop />
      @if (invitingOpen()) {
        <div chatComposerTop class="group-invite">
          <app-chat-people-picker
            [people]="inviteCandidates()"
            [(selected)]="inviteSelection"
            [unavailable]="memberIds()"
            [max]="inviteRoom()"
            [disabled]="sendingInvites()"
          />
          @if (inviteError(); as message) {
            <generic-callout tone="danger" [title]="'chat.friendGroup.inviteErrorTitle' | t">
              <p class="group-invite-error">{{ message }}</p>
            </generic-callout>
          }
          <div class="group-invite-actions">
            <generic-button
              variant="ghost"
              size="sm"
              type="button"
              [disabled]="sendingInvites()"
              (click)="closeInvite()"
            >
              {{ 'chat.friendGroup.cancel' | t }}
            </generic-button>
            <generic-button
              size="sm"
              type="button"
              class="group-invite-send"
              [disabled]="inviteSelection().size === 0 || sendingInvites()"
              (click)="sendInvites()"
            >
              {{ 'chat.friendGroup.send' | t: { count: inviteSelection().size } }}
            </generic-button>
          </div>
        </div>
      }
    </app-direct-conversation-view>

    <generic-confirm-modal
      [(open)]="confirmingLeave"
      [title]="'chat.friendGroup.leaveTitle' | t: { group: peerTitle() }"
      [message]="'chat.friendGroup.leaveBody' | t"
      [confirmLabel]="'chat.friendGroup.leave' | t"
      [cancelLabel]="'chat.friendGroup.cancel' | t"
      [destructive]="true"
      (confirmed)="leaveGroup()"
    />

    <app-chat-clear-confirm [(open)]="confirmingClear" (confirmed)="clearConversation()" />
    <app-chat-block-confirm
      [(open)]="confirmingBlock"
      [name]="peerTitle()"
      (confirmed)="blockPeer()"
    />
  `,
  styles: `
    /* Inviting more people sits above the composer, like the report form. */
    .group-invite {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      max-height: 60vh;
      overflow: hidden auto;
    }

    .group-invite-error {
      margin: 0;
    }

    .group-invite-actions {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: var(--space-2);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DirectConversationPageComponent {
  private readonly chat = inject(ChatService);
  private readonly auth = inject(AuthService);
  private readonly channelState = inject(ChatChannelStateService);
  private readonly stomp = inject(ChatStompService);
  private readonly i18n = inject(I18nPort);
  private readonly people = inject(ChatPeopleDirectory);
  private readonly presence = inject(PresenceService);
  private readonly mute = inject(ChatMuteService);
  private readonly toast = inject(ToastService);
  private readonly panelData = inject(ChatPanelDataService);
  private readonly blocks = inject(ChatBlockService);
  private readonly panelState = inject(ChatPanelStateService);
  private readonly route = inject(ActivatedRoute, { optional: true });
  private readonly destroyRef = inject(DestroyRef);

  readonly conversationId = input<string | undefined>(undefined);
  /**
   * Name of the friend group this room is (HU-06), which titles the conversation instead of a
   * counterpart. Null for a 1:1 chat.
   */
  readonly groupTitle = input<string | null>(null);

  private readonly routeId = signal<string | undefined>(this.readRouteId());

  readonly roomId = computed((): string | undefined => this.conversationId() ?? this.routeId());

  readonly accessResource = this.chat.access(() => this.roomId());

  /** Whether this room is a friend group (HU-06), which can invite more people and be left. */
  readonly isFriendGroup = computed(
    () =>
      this.groupTitle() !== null ||
      (!this.accessResource.error() && this.accessResource.value()?.kind === 'FRIEND_GROUP'),
  );

  /**
   * Whether this room's messages can be reported: only the student-teacher room, which belongs to a
   * course. The backend refuses a report in the other direct rooms, social groups included.
   */
  readonly reportable = computed(
    () =>
      this.groupTitle() === null &&
      !this.accessResource.error() &&
      isReportableRoomKind(this.accessResource.value()?.kind),
  );

  /** True while the "invite people" picker is open. */
  readonly invitingOpen = signal(false);
  /** People chosen to invite. */
  readonly inviteSelection = signal<ReadonlySet<string>>(new Set());
  /** True while the invitations are being sent. */
  readonly sendingInvites = signal(false);
  /** Why the last invitations failed; null when nothing failed. */
  readonly inviteError = signal<string | null>(null);
  /** True while the "leave the group" confirmation is open. */
  readonly confirmingLeave = signal(false);

  /** Members of the room, who cannot be invited again. */
  readonly memberIds = computed<ReadonlySet<string>>(
    () =>
      new Set(this.accessResource.error() ? [] : (this.accessResource.value()?.memberIds ?? [])),
  );

  /** How many more people fit in the group; the backend also counts the pending invitations. */
  readonly inviteRoom = computed(() =>
    Math.max(0, FRIEND_GROUP_MAX_MEMBERS - this.memberIds().size),
  );

  /** Students and professors of the caller's courses, the same people a new group offers. */
  readonly inviteCandidates = computed<readonly PickablePerson[]>(() => {
    const self = this.actorId();
    return this.panelData
      .allPeople()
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
  readonly historyResource = this.chat.history(() => this.roomId());

  readonly actorId = computed<string | null>(() => this.auth.currentUser()?.id ?? null);
  readonly viewerRole = computed(() => this.auth.currentUser()?.role ?? null);

  readonly forcedReadOnly = signal(false);
  readonly sendError = signal<string | null>(null);
  /** True while the "clear chat" confirmation is open. */
  readonly confirmingClear = signal(false);
  /** True while the clear request is in flight. */
  readonly clearing = signal(false);

  readonly institutional = computed(
    () => valueOr(this.accessResource, undefined)?.kind === 'STUDENT_TEACHER',
  );

  /**
   * The other member of the room. Null while the room is unknown or the two
   * members cannot be told apart, and then no presence is asked for.
   *
   * The access resource may be in an error state, where reading `value()`
   * throws, so the error is checked first.
   */
  readonly peerId = computed<string | null>(() => {
    if (this.accessResource.error()) {
      return null;
    }
    // A friend group has many members and no single counterpart.
    if (this.groupTitle() !== null || this.accessResource.value()?.kind === 'FRIEND_GROUP') {
      return null;
    }
    const self = this.actorId();
    if (!self) {
      // Without a signed-in id the two members cannot be told apart, and
      // `find(id => id !== null)` would answer the first one — the viewer
      // themself half the time — so their presence would be shown as the
      // peer's. The panel's `counterpartOf` guards the same way.
      return null;
    }
    return this.accessResource.value()?.memberIds.find(id => id !== self) ?? null;
  });

  readonly peerTitle = computed(() => {
    const groupTitle = this.groupTitle();
    if (groupTitle) {
      return groupTitle;
    }
    const peerId = this.peerId();
    const peerName = peerId ? this.people.nameOf(peerId) : undefined;
    if (peerName) return peerName;
    const roomId = this.roomId();
    const fromPanel = this.panelData
      .allPeople()
      .find(person => person.userId === peerId || person.existingConversationId === roomId);
    return fromPanel?.name ?? this.i18n.t('chat.panel.unknownPerson');
  });

  readonly receiptMembers = computed(() =>
    this.accessResource.error() ? [] : [...(this.accessResource.value()?.memberIds ?? [])],
  );

  /** Presence of the counterpart; `UNKNOWN` renders no indicator. */
  readonly peerPresence = computed(() => this.presence.statusOf(this.peerId()));

  /** True while the "block" confirmation is open. */
  readonly confirmingBlock = signal(false);
  /** Set when a send was refused because the other person blocked the viewer (`PEER_BLOCKED`). */
  private readonly blockedByPeer = signal(false);

  /** A block applies only to 1:1 chats between peers, never to a chat with a teacher (HU-13). */
  readonly blockable = computed(() => {
    const kind = this.accessResource.error() ? undefined : this.accessResource.value()?.kind;
    return this.peerId() !== null && kind !== undefined && BLOCKABLE_KINDS.includes(kind);
  });

  /** Who stopped this chat. The viewer's own block wins: it is the one they can lift. */
  readonly audioPlayback = inject(ChatAudioPlaybackService);
  readonly sendingAudio = signal(false);
  readonly audioError = signal<string | null>(null);

  /** When each member last read the room; null until the server answered. */
  readonly readState = this.channelState.readState;
  /** Other members writing right now. */
  readonly typingUserIds = this.channelState.typingUserIds;

  readonly blockState = computed<ChatBlockState>(() => {
    if (this.blocks.isBlocked(this.peerId())) {
      return 'BY_ME';
    }
    return this.blockedByPeer() ? 'BY_PEER' : 'NONE';
  });

  /** True while a block or unblock of the other member is in flight. */
  readonly blockBusy = computed(() => this.blocks.isPending(this.peerId()));

  /** The caller's message request in this room while nobody accepted it: waiting, or declined. */
  readonly requestStatus = computed(() => this.panelData.sentRequestStatus(this.roomId()));

  readonly readOnly = computed(
    () => valueOr(this.accessResource, undefined)?.canWrite === false || this.forcedReadOnly(),
  );

  readonly isLoading = computed(
    () => this.accessResource.isLoading() || this.historyResource.isLoading(),
  );

  readonly loadError = computed<string | null>(() =>
    this.accessResource.error() || this.historyResource.error()
      ? this.i18n.t('chat.teacherDirect.loadError')
      : null,
  );

  readonly sending = computed(() => this.channelState.pendingCount() > 0);

  /**
   * Whether the person silenced this conversation (HU3/17). The access answer carries the
   * stored flag, so the control is right even before the conversation list has loaded.
   */
  readonly muted = computed(() =>
    this.mute.isMuted(this.roomId(), valueOr(this.accessResource, undefined)?.muted ?? false),
  );
  /** True while a mute change of this conversation is in flight. */
  readonly muteBusy = computed(() => this.mute.isPending(this.roomId()));

  /** How to name the author of an answered message: the viewer reads "Vos" for their own. */
  private readonly quoteContext = computed<ReplyQuoteContext>(() => ({
    viewerId: this.actorId(),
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

  readonly messages = computed<CourseChannelMessage[]>(() => {
    const reportedIds = this.channelState.reportedMessageIds();
    const clearedIds = this.channelState.clearedReportIds();
    return this.channelState.messages().map(message => ({
      id: message.id || message.clientMessageId,
      text: message.text,
      from: message.from,
      authorRole: this.roleFor(message.authorId),
      authorName: this.people.nameOf(message.authorId),
      broadcast: message.broadcast === true,
      authorId: message.authorId,
      courseAccent:
        this.roleFor(message.authorId) === 'PROFESSOR'
          ? courseAccent(valueOr(this.accessResource, undefined)?.courseId ?? this.roomId() ?? '')
          : null,
      status: message.status,
      createdAt: message.createdAt,
      displayMessage: message.displayMessage,
      replyTo: message.replyTo ? quoteOf(message.replyTo, this.quoteContext()) : undefined,
      reported: reportedIds.has(message.id || message.clientMessageId),
      conductBlock: message.conductBlock === true,
      review: reviewOf(message, reportedIds, clearedIds),
      ...(message.kind === 'AUDIO' && message.audio
        ? {
            kind: 'AUDIO' as const,
            audio: message.audio,
            audioSource: this.audioPlayback.sources().get(message.audio.attachmentId) ?? null,
          }
        : {}),
    }));
  });

  constructor() {
    this.route?.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(params => {
      this.routeId.set(params.get('conversationId') ?? params.get('channelId') ?? undefined);
    });

    effect(() => {
      const id = this.roomId();
      if (id) {
        this.channelState.initializeChannel(id);
      }
      // A refusal belongs to the room it came from: another room starts unblocked.
      this.blockedByPeer.set(false);
    });

    this.blocks.load();

    // The channel state lives as long as the app: without this, the server keeps counting the
    // person as reading the conversation after the view is gone, and sends them no notice.
    this.destroyRef.onDestroy(() => {
      const id = untracked(() => this.roomId());
      if (id) {
        this.channelState.leaveChannel(id);
      }
      this.audioPlayback.reset();
    });

    effect(() => {
      const peerId = this.peerId();
      untracked(() => this.presence.watchUsers(PRESENCE_OWNER, peerId ? [peerId] : []));
    });

    effect(() => {
      const id = this.roomId();
      const viewerId = this.actorId();
      const page = valueOr(this.historyResource, undefined);
      if (id && viewerId && page) {
        this.channelState.seedDelivered(page.messages, viewerId);
      }
    });

    this.stomp
      .subscribe<string>(CHANNEL_ERROR_DESTINATION)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(raw => this.handleRealtimeError(raw));
  }

  private readRouteId(): string | undefined {
    const params = this.route?.snapshot.paramMap;
    return params?.get('conversationId') ?? params?.get('channelId') ?? undefined;
  }

  /** The person picked "Responder" in a message: the next send answers it. */
  startReply(message: CourseChannelMessage): void {
    this.channelState.startReply(message.id);
  }

  cancelReply(): void {
    this.channelState.cancelReply();
  }

  /**
   * Uploads a voice note and sends it as a message. The upload is checked against the 16 MB limit
   * first; the server answers its own limits with 400 or 413.
   */
  sendAudio(take: ChatRecordedAudio): void {
    const roomId = this.roomId();
    const actorId = this.actorId();
    if (!roomId || !actorId || this.sendingAudio()) return;
    if (take.blob.size > CHAT_AUDIO_MAX_BYTES) {
      this.audioError.set(this.i18n.t('chat.audio.errors.tooLarge'));
      return;
    }
    this.sendingAudio.set(true);
    this.audioError.set(null);
    this.chat
      .uploadAudio(roomId, take.blob, take.durationMs)
      .pipe(
        switchMap(attachment =>
          this.chat.sendAudioMessage(roomId, {
            attachmentId: attachment.attachmentId,
            clientMessageId: crypto.randomUUID(),
            durationMs: Math.round(take.durationMs),
          }),
        ),
        finalize(() => this.sendingAudio.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: sent => this.channelState.upsertAudio(sent, actorId),
        error: (error: unknown) => this.audioError.set(this.audioErrorText(error)),
      });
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

  /** The viewer is writing (or stopped): the state throttles what reaches the others. */
  notifyTyping(typing: boolean): void {
    if (!this.readOnly()) this.channelState.notifyTyping(typing);
  }

  send(text: string): void {
    const actorId = this.actorId();
    if (!actorId || !this.roomId()) {
      return;
    }
    this.sendError.set(null);
    this.channelState.sendMessage(actorId, text);
  }

  sendSoundEffect(soundId: string): void {
    this.channelState.sendSoundEffect(soundId);
  }

  /**
   * Silences or unsilences the conversation. The control already shows the new state, so a
   * failure only has to report itself: the service puts the previous state back.
   */
  setMuted(muted: boolean): void {
    const roomId = this.roomId();
    if (!roomId) {
      return;
    }
    this.mute
      .setMuted(roomId, muted)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ error: () => this.toast.error(this.i18n.t('chat.mute.error')) });
  }

  /**
   * Clears the conversation for the signed-in person only. The local thread is emptied before the
   * history is fetched again, since seeding merges what is still on screen.
   */
  clearConversation(): void {
    const roomId = this.roomId();
    if (!roomId || this.clearing()) {
      return;
    }
    this.clearing.set(true);
    this.chat
      .clearRoom(roomId)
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

  /** Blocks the other member after the person confirmed it. The chat closes both ways. */
  blockPeer(): void {
    const peerId = this.peerId();
    if (!peerId || this.blockBusy()) {
      return;
    }
    this.blocks
      .block(peerId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.channelState.cancelReply();
          this.toast.success(this.i18n.t('chat.block.blocked'));
        },
        error: () => this.toast.error(this.i18n.t('chat.block.error')),
      });
  }

  /** Lifts the viewer's own block. A block the other person placed stays in force. */
  unblockPeer(): void {
    const peerId = this.peerId();
    if (!peerId || this.blockBusy()) {
      return;
    }
    this.blocks
      .unblock(peerId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.toast.success(this.i18n.t('chat.block.unblocked')),
        error: () => this.toast.error(this.i18n.t('chat.block.unblockError')),
      });
  }

  /** Opens the picker to invite more people to the friend group. */
  openInvite(): void {
    this.inviteSelection.set(new Set());
    this.inviteError.set(null);
    this.invitingOpen.set(true);
  }

  closeInvite(): void {
    this.invitingOpen.set(false);
    this.inviteError.set(null);
  }

  /** Invites the people chosen. Each gets an invitation in the bell; members are skipped. */
  sendInvites(): void {
    const roomId = this.roomId();
    const chosen = [...this.inviteSelection()];
    if (!roomId || chosen.length === 0 || this.sendingInvites()) {
      return;
    }
    this.sendingInvites.set(true);
    this.inviteError.set(null);
    this.chat
      .inviteToFriendGroup(roomId, chosen)
      .pipe(
        finalize(() => this.sendingInvites.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.invitingOpen.set(false);
          this.toast.success(this.i18n.t('chat.friendGroup.invited', { count: chosen.length }));
        },
        error: (error: unknown) => this.inviteError.set(this.groupErrorText(error)),
      });
  }

  /** Leaves the friend group after the person confirmed it, and goes back to the list. */
  leaveGroup(): void {
    const roomId = this.roomId();
    if (!roomId) {
      return;
    }
    const group = this.peerTitle();
    this.chat
      .leaveFriendGroup(roomId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.chat.conversations.reload();
          this.chat.rooms.reload();
          this.toast.success(this.i18n.t('chat.friendGroup.left', { group }));
          this.panelState.back();
        },
        error: () => this.toast.error(this.i18n.t('chat.friendGroup.leaveError')),
      });
  }

  /** Why people could not be invited: a block, somebody no longer listed, or a full group. */
  private groupErrorText(error: unknown): string {
    const status = httpStatusOf(error);
    if (status === 403) return this.i18n.t('chat.newGroup.errors.blocked');
    if (status === 404) return this.i18n.t('chat.newGroup.errors.notFound');
    if (status === 400 || status === 422) return this.i18n.t('chat.friendGroup.full');
    return this.i18n.t('chat.friendGroup.inviteError');
  }

  reload(): void {
    this.accessResource.reload();
    this.historyResource.reload();
  }

  private roleFor(authorId: string): string | null {
    const actorId = this.actorId();
    if (!actorId) {
      return null;
    }
    if (authorId === actorId) {
      return this.viewerRole();
    }
    const remembered = this.people.roleOf(authorId);
    if (remembered) {
      return remembered;
    }
    const kind = valueOr(this.accessResource, undefined)?.kind;
    if (kind === 'STUDENT_PAIR') {
      return 'STUDENT';
    }
    if (kind === 'STAFF') {
      return 'PROFESSOR';
    }
    const viewer = this.viewerRole();
    if (viewer === 'STUDENT') {
      return 'PROFESSOR';
    }
    if (viewer === 'PROFESSOR') {
      return 'STUDENT';
    }
    return null;
  }

  private handleRealtimeError(raw: string): void {
    const code = /([A-Z][A-Z_]+)\s*$/.exec(raw.trim())?.[1] ?? '';
    if (code === 'ROOM_CLOSED' || code === 'NOT_ALLOWED') {
      this.forcedReadOnly.set(true);
      return;
    }
    if (code === 'PEER_BLOCKED') {
      // The backend refuses in both ways; the viewer's own block is already on screen, so a
      // refusal without it means the other person blocked them.
      if (!this.blocks.isBlocked(this.peerId())) {
        this.blockedByPeer.set(true);
      }
      return;
    }
    if (code.endsWith('PARENT_NOT_FOUND')) {
      this.sendError.set(this.i18n.t('chat.reply.parentGone'));
      return;
    }
    this.sendError.set(this.i18n.t('chat.teacherDirect.sendError'));
  }
}

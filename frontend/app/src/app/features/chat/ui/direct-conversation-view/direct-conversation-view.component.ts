import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericInput,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format/regional-format.service';
import { TPipe } from '../../../../core/i18n';
import { stripUnsupportedEmoji } from '../../data-access/chat-emoji.logic';
import { chatFeedKey } from '../../data-access/chat-feed-scroll.logic';
import { chatMessageDays, indexOfDayOnTop } from '../../data-access/chat-message-days.logic';
import { CHAT_COMPACT_LAYOUT } from '../../data-access/chat-layout.token';
import {
  lastSeenOwnId,
  lastSeenOwnIdFromReads,
  noteRead,
  noteTyping,
  othersTyping,
} from '../../data-access/chat-receipt';
import {
  CHAT_MESSAGE_MAX_LENGTH,
  ChatBlockState,
  SeenReadState,
} from '../../data-access/chat.models';
import type { PresenceStatus } from '../../data-access/presence.models';
import {
  ChannelMessageItemComponent,
  CourseChannelMessage,
} from '../channel-message-item/channel-message-item.component';
import {
  ChatReplyBarComponent,
  ChatReplyBarTarget,
} from '../chat-reply-bar/chat-reply-bar.component';
import { ChatEmojiComposerDirective } from '../chat-emoji-picker/chat-emoji-composer.directive';
import { ChatEmojiPickerComponent } from '../chat-emoji-picker/chat-emoji-picker.component';
import { ChatSoundPickerComponent } from '../chat-sound-picker/chat-sound-picker.component';
import { ChatMuteToggleComponent } from '../chat-mute-toggle/chat-mute-toggle.component';
import {
  ChatAudioRecorderComponent,
  ChatRecordedAudio,
} from '../chat-audio-recorder/chat-audio-recorder.component';
import { ChatDaySeparatorComponent } from '../chat-day-separator/chat-day-separator.component';
import { ChatTypingIndicatorComponent } from '../chat-typing-indicator/chat-typing-indicator.component';
import { PresenceDotComponent } from '../presence-dot/presence-dot.component';

/**
 * Presentational view of a direct student-teacher conversation (HU3/4 T07/T08).
 *
 * The header and every teacher message carry the "Mensaje Institucional
 * Docente" badge, and the feed is a polite live region (`role="log"`), so the
 * institutional origin is both visible and announced without stealing focus.
 */
@Component({
  selector: 'app-direct-conversation-view',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    ChatEmojiComposerDirective,
    ChatEmojiPickerComponent,
    ChatSoundPickerComponent,
    GenericSpinner,
    ChannelMessageItemComponent,
    ChatDaySeparatorComponent,
    ChatTypingIndicatorComponent,
    ChatReplyBarComponent,
    ChatMuteToggleComponent,
    ChatAudioRecorderComponent,
    PresenceDotComponent,
    TPipe,
  ],
  template: `
    <section class="conversation">
      <header class="conversation__header">
        <div class="conversation__identity">
          <h2 class="conversation__title">{{ title() }}</h2>
          <app-chat-typing-indicator [active]="peerTyping()" />
        </div>
        <app-presence-dot [status]="peerPresence()" [showLabel]="true" />
        <div class="conversation__controls">
          @if (dayOnTop(); as day) {
            <app-chat-day-separator
              class="conversation__current-day"
              [label]="day.labelKey ? (day.labelKey | t) : day.date"
            />
          }
          @if (!readOnly()) {
            <button
              genericIconButton
              size="sm"
              type="button"
              class="conversation__clear conversation__header-action"
              [attr.aria-label]="'chat.clear.action' | t"
              [attr.title]="'chat.clear.action' | t"
              [disabled]="clearBusy()"
              (click)="clearRequested.emit()"
            >
              <generic-icon name="trash" [size]="16" />
            </button>
          }
          @if (friendGroup()) {
            <button
              genericIconButton
              size="sm"
              type="button"
              class="conversation__invite conversation__header-action"
              [attr.aria-label]="'chat.friendGroup.invite' | t"
              [attr.title]="'chat.friendGroup.invite' | t"
              (click)="inviteRequested.emit()"
            >
              <generic-icon name="users" [size]="16" />
            </button>
            <button
              genericIconButton
              size="sm"
              type="button"
              class="conversation__leave conversation__header-action"
              [attr.aria-label]="'chat.friendGroup.leave' | t"
              [attr.title]="'chat.friendGroup.leave' | t"
              (click)="leaveRequested.emit()"
            >
              <generic-icon name="logout" [size]="16" />
            </button>
          }
          @if (blockable() && blockState() !== 'BY_ME') {
            <button
              genericIconButton
              size="sm"
              type="button"
              class="conversation__block conversation__header-action"
              [attr.aria-label]="'chat.block.action' | t"
              [attr.title]="'chat.block.action' | t"
              [disabled]="blockBusy()"
              (click)="blockRequested.emit()"
            >
              <generic-icon name="lock" [size]="16" />
            </button>
          }
          <app-chat-mute-toggle
            class="conversation__mute conversation__header-action"
            [muted]="muted()"
            [busy]="muteBusy()"
            (mutedChange)="mutedChange.emit($event)"
          />
        </div>
      </header>

      <!-- The spinner only stands in for an empty feed: a reload keeps the messages, busy. -->
      @if (isLoading() && messages().length === 0) {
        <generic-spinner size="sm" [label]="'chat.teacherDirect.loadingConversation' | t" />
      } @else if (loadError(); as message) {
        <generic-callout tone="danger" [title]="'chat.teacherDirect.errorTitle' | t">
          <p>{{ message }}</p>
          <generic-button variant="ghost" size="sm" type="button" (click)="retry.emit()">
            {{ 'chat.teacherDirect.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else {
        <div
          #feed
          class="conversation__feed"
          role="log"
          aria-live="polite"
          aria-relevant="additions"
          [attr.aria-busy]="isLoading()"
          (scroll)="syncDayOnTop()"
        >
          @if (messages().length === 0) {
            <generic-empty-state
              [title]="'chat.teacherDirect.emptyTitle' | t"
              [description]="'chat.teacherDirect.emptyDescription' | t"
            />
          } @else {
            @for (day of messageDays(); track day.key) {
              <div class="conversation__day">
                @if (day.day) {
                  <app-chat-day-separator [label]="day.labelKey ? (day.labelKey | t) : day.date" />
                }
                @for (message of day.messages; track message.id) {
                  <app-channel-message-item
                    [message]="message"
                    [institutional]="institutional()"
                    [seen]="message.id === seenId()"
                    [reportable]="reportable()"
                    (reply)="reply.emit(message)"
                    (report)="report.emit(message)"
                    (loadAudio)="message.audio && loadAudio.emit(message.audio.attachmentId)"
                  />
                }
              </div>
            }
          }
        </div>

        @if (blockState() === 'BY_ME') {
          <generic-callout tone="warning" [title]="'chat.block.byMeTitle' | t">
            <p>{{ 'chat.block.byMeNotice' | t }}</p>
            <generic-button
              variant="ghost"
              size="sm"
              type="button"
              class="conversation__unblock"
              [disabled]="blockBusy()"
              (click)="unblockRequested.emit()"
            >
              {{ 'chat.block.unblock' | t }}
            </generic-button>
          </generic-callout>
        } @else if (blockState() === 'BY_PEER') {
          <generic-callout tone="warning" [title]="'chat.block.byPeerTitle' | t">
            <p>{{ 'chat.block.byPeerNotice' | t }}</p>
          </generic-callout>
        } @else if (requestStatus() === 'PENDING') {
          <generic-callout tone="info" [title]="'chat.teacherDirect.requestPendingTitle' | t">
            <p>{{ 'chat.teacherDirect.requestPendingNotice' | t }}</p>
          </generic-callout>
        } @else if (requestStatus() === 'DECLINED') {
          <generic-callout tone="warning" [title]="'chat.teacherDirect.requestDeclinedTitle' | t">
            <p>{{ 'chat.teacherDirect.requestDeclinedNotice' | t }}</p>
          </generic-callout>
        } @else if (readOnly()) {
          <generic-callout tone="warning" [title]="'chat.teacherDirect.readOnlyTitle' | t">
            <p>{{ 'chat.teacherDirect.readOnlyNotice' | t }}</p>
          </generic-callout>
        }

        @if (sendError(); as message) {
          <generic-callout tone="danger" [title]="'chat.teacherDirect.errorTitle' | t">
            <p>{{ message }}</p>
          </generic-callout>
        }

        @if (replyingTo(); as target) {
          <app-chat-reply-bar
            [authorName]="target.authorName"
            [text]="target.text"
            (dismiss)="replyCancel.emit()"
          />
        }

        <!-- Panels the page places above the composer, such as the report form. -->
        <ng-content select="[chatComposerTop]" />

        @if (activePanel() === 'audio' && !composerLocked()) {
          <app-chat-audio-recorder
            #audioRecorder
            [busy]="audioBusy()"
            [error]="audioError()"
            (recorded)="sendAudio.emit($event)"
            (closed)="closePanel()"
          />
        }

        <form
          #composer
          #emojiGuard="appChatEmojiComposer"
          appChatEmojiComposer
          class="conversation__composer"
          (submit)="$event.preventDefault(); submit()"
          (focusout)="typingChange.emit(false)"
          (keydown)="cancelReplyOnEscape($event)"
        >
          <generic-input
            [label]="'chat.teacherDirect.inputLabel' | t"
            [labelHidden]="true"
            [ariaLabel]="'chat.teacherDirect.inputLabel' | t"
            [placeholder]="'chat.teacherDirect.placeholder' | t"
            [disabled]="composerLocked() || sending() || activePanel() === 'audio'"
            [maxlength]="messageMaxLength"
            [value]="draft()"
            (valueChange)="onDraftChange($event)"
          />
          <p class="conversation__sr-only" role="status">
            @if (emojiGuard.removed()) {
              {{ 'chat.emoji.removed' | t }}
            }
          </p>
          <div class="conversation__actions">
            <app-chat-sound-picker
              [disabled]="composerLocked()"
              [open]="activePanel() === 'sound'"
              (openChange)="onPanelOpen('sound', $event)"
              (soundSelected)="sendSound($event)"
            />
            <app-chat-emoji-picker
              [disabled]="composerLocked() || sending()"
              [open]="activePanel() === 'emoji'"
              (openChange)="onPanelOpen('emoji', $event)"
              (emojiSelected)="emojiGuard.insert($event)"
            />
            <button
              genericIconButton
              class="conversation__control"
              type="button"
              [disabled]="composerLocked()"
              [attr.aria-label]="'chat.audio.open' | t"
              [attr.title]="'chat.audio.tooltip' | t"
              [attr.aria-pressed]="activePanel() === 'audio'"
              (click)="toggleAudioPanel()"
            >
              <svg
                class="conversation__mic"
                viewBox="0 0 24 24"
                width="18"
                height="18"
                fill="none"
                stroke="currentColor"
                stroke-width="1.75"
                aria-hidden="true"
              >
                <rect x="9" y="3" width="6" height="11" rx="3" />
                <path d="M6 11a6 6 0 0 0 12 0" />
                <path d="M12 17v3" />
                <path d="M8 21h8" />
              </svg>
            </button>
            <button
              genericButton
              iconOnly
              class="conversation__control conversation__send"
              type="submit"
              [disabled]="!canSend()"
              [attr.aria-label]="'chat.teacherDirect.send' | t"
              [attr.title]="'chat.teacherDirect.send' | t"
            >
              <generic-icon name="arrow-right" [size]="18" />
            </button>
          </div>
          @if (emojiGuard.removed()) {
            <p class="conversation__notice" aria-hidden="true">{{ 'chat.emoji.removed' | t }}</p>
          }
        </form>
      }
    </section>
  `,
  styles: `
    :host {
      display: flex;
      flex: 1 1 auto;
      flex-direction: column;
      width: 100%;
      min-width: 0;
      min-height: 100%;
      padding: 0.75rem 1rem 1rem;
      font-family: var(--font-ui);
    }

    .conversation {
      display: flex;
      flex: 1 1 auto;
      flex-direction: column;
      gap: 0.75rem;
      width: 100%;
      min-height: calc(100vh - 8rem);
    }

    .conversation__header {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.75rem;
    }

    /* The clear, block and mute controls sit together at the end of the header, after the peer
       name, whichever of them the room shows. The day takes the free space at the start. */
    .conversation__controls {
      display: flex;
      flex: 0 0 auto;
      align-items: center;
      justify-content: flex-end;
      gap: 0.125rem;
      margin-inline-start: auto;
    }

    .conversation__header-action {
      border: 0;
      background: transparent;
      box-shadow: none;
    }

    /* The presence state sits next to the title, and inside the chat panel this
       header is narrow: let the name wrap (even an unbroken one) instead of
       pushing the state out of the row. */
    .conversation__identity {
      display: flex;
      flex-direction: column;
      gap: 0.1rem;
      min-width: 0;
    }

    .conversation__title {
      margin: 0;
      min-width: 0;
      overflow-wrap: anywhere;
    }

    .conversation__current-day {
      margin-inline-end: auto;
    }

    /* In the dropdown the panel header owns the name/actions; hide the inner header. */
    :host-context(.panel-conversation) .conversation__header {
      display: none;
    }

    .conversation__header app-presence-dot:empty {
      display: none;
    }

    .conversation__day {
      display: grid;
      gap: 0.75rem;
      min-width: 0;
    }

    .conversation__feed {
      display: grid;
      flex: 1 1 auto;
      align-content: start;
      gap: 0.75rem;
      min-width: 0;
      min-height: 16rem;
      overflow-x: hidden;
      overflow-y: auto;
      padding: 0.75rem;
      border: 1px solid var(--tpi-border, #e5e7eb);
      border-radius: var(--radius-control, 0.375rem);
      background: var(--tpi-bg, #f9fafb);
    }

    .conversation__actions {
      display: flex;
      gap: 0.5rem;
      align-items: center;
    }

    /* In the floating chat the text field takes the whole width and the buttons go below it. */
    :host-context(.panel-conversation) .conversation__composer {
      grid-template-columns: minmax(0, 1fr);
    }

    :host-context(.panel-conversation) .conversation__actions {
      grid-column: 1 / -1;
      justify-content: flex-end;
    }

    /* Every control is as tall as the text field (38px, the kit's default button), none is smaller. */
    .conversation__actions button.conversation__control {
      width: 2.375rem;
      height: 2.375rem;
      padding: 0;
    }

    /* Send: the platform's light blue, rounded like its neighbours, dimmed while there is nothing to send. */
    .conversation__actions button.conversation__send {
      border: var(--border-width, 1px) solid transparent;
      border-radius: var(--radius-control, 0.5rem);
      background: var(--accent-primary);
      color: var(--on-accent-primary, #03131f);
      transition:
        background-color 0.15s ease,
        box-shadow 0.15s ease,
        filter 0.15s ease,
        transform 0.15s ease;
    }

    .conversation__actions button.conversation__send:hover:not(:disabled) {
      box-shadow: 0 4px 12px color-mix(in srgb, var(--accent-primary) 45%, transparent);
      filter: brightness(1.12);
      transform: translateY(-1px);
    }

    .conversation__actions button.conversation__send:active:not(:disabled) {
      box-shadow: none;
      filter: brightness(0.94);
      transform: none;
    }

    .conversation__actions button.conversation__send:focus-visible {
      outline: 2px solid var(--accent-primary);
      outline-offset: 2px;
    }

    .conversation__actions button.conversation__send:disabled {
      border-color: var(--border-subtle);
      background: var(--bg-surface-alt, var(--tpi-surface));
      box-shadow: none;
      color: var(--text-muted);
      cursor: not-allowed;
      filter: none;
      opacity: 1;
    }

    @media (prefers-reduced-motion: reduce) {
      .conversation__actions button.conversation__send {
        transition: none;
      }

      .conversation__actions button.conversation__send:hover:not(:disabled) {
        transform: none;
      }
    }

    /* The sentence is also read through the live region, so the visible copy stays silent. */
    .conversation__notice {
      grid-column: 1 / -1;
      margin: 0;
      color: var(--text-muted);
      font-size: var(--fs-small);
    }

    .conversation__sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      margin: -1px;
      overflow: hidden;
      clip: rect(0 0 0 0);
      white-space: nowrap;
    }

    .conversation__composer {
      position: relative;
      display: grid;
      grid-template-columns: minmax(0, 1fr) auto;
      gap: 0.75rem;
      align-items: end;
    }

    /* Inside the chat panel: fill the panel instead of asking for the viewport height. */
    :host(.conversation-compact) {
      flex: 1 1 0;
      min-height: 0;
      padding: var(--space-2) var(--space-3) var(--space-3);
    }

    :host(.conversation-compact) .conversation {
      flex: 1 1 0;
      min-height: 0;
      gap: var(--space-2);
    }

    :host(.conversation-compact) .conversation__title {
      font-size: var(--fs-body);
      line-height: 1.3;
    }

    /* The dropdown header already names the room, next to the close control. */
    :host-context(.panel-conversation) .conversation__title {
      position: absolute;
      width: 1px;
      height: 1px;
      margin: -1px;
      overflow: hidden;
      clip: rect(0 0 0 0);
      white-space: nowrap;
    }

    :host(.conversation-compact) .conversation__feed {
      flex: 1 1 0;
      min-width: 0;
      min-height: 0;
      padding: var(--space-2);
      border: 0;
      border-radius: 0;
      background: transparent;
    }
  `,
  host: { '[class.conversation-compact]': 'compact' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DirectConversationViewComponent {
  /** True when the full-page views are hosted in the chat panel (see `CHAT_COMPACT_LAYOUT`). */
  protected readonly compact = inject(CHAT_COMPACT_LAYOUT);

  readonly title = input('');
  /** Room these receipts belong to. Empty turns typing and "visto" off. */
  readonly channelId = input<string | null>(null);
  readonly selfId = input<string | null>(null);
  readonly memberIds = input<readonly string[]>([]);
  /**
   * Presence of the person on the other side (HU3/18 T07). `UNKNOWN` — the
   * default — renders no indicator, because it means the presence could not be
   * determined and not that the person is away.
   */
  readonly peerPresence = input<PresenceStatus>('UNKNOWN');
  readonly messages = input.required<readonly CourseChannelMessage[]>();
  private readonly regional = inject(RegionalFormatService);
  /** The feed split by the day each message was sent. */
  protected readonly messageDays = computed(() => chatMessageDays(this.messages(), this.regional));
  /** Changes only when a message is added, removed or replaced: see {@link chatFeedKey}. */
  private readonly feedKey = computed(() => chatFeedKey(this.messages()));

  private readonly dayOnTopIndex = signal(0);

  /** The day being read, named in the header; `null` when its messages carry no date. */
  protected readonly dayOnTop = computed(() => {
    const day = this.messageDays()[this.dayOnTopIndex()];
    return day?.day ? day : null;
  });
  readonly institutional = input(false);
  readonly readOnly = input(false);
  readonly sending = input(false);
  readonly isLoading = input(false);
  readonly loadError = input<string | null>(null);
  readonly sendError = input<string | null>(null);
  /** Whether the person silenced this conversation (HU3/17). */
  readonly muted = input(false);
  /** True while a mute change is in flight. */
  readonly muteBusy = input(false);
  /** True while clearing the conversation. */
  readonly clearBusy = input(false);
  /** Whether a block applies to this room (HU-13): only 1:1 chats between peers. */
  readonly blockable = input(false);
  /** Who stopped this chat, if anyone; any block locks the composer, since it cuts both ways. */
  readonly blockState = input<ChatBlockState>('NONE');
  /**
   * State of the caller's message request while nobody accepted it: waiting for the other person, or
   * declined by them. Either way the room cannot be written in, and the notice says why.
   */
  readonly requestStatus = input<'PENDING' | 'DECLINED' | null>(null);
  /** True while a block or unblock is in flight. */
  readonly blockBusy = input(false);
  /** Who the next message answers (HU3/22); null when it answers nothing. */
  readonly replyingTo = input<ChatReplyBarTarget | null>(null);

  readonly send = output<string>();
  /** The person picked "Responder" in this message. */
  readonly reply = output<CourseChannelMessage>();
  /** The person gave the reply up. */
  readonly replyCancel = output<void>();
  readonly report = output<CourseChannelMessage>();
  readonly retry = output<void>();
  /** Mute state the person asked for. */
  readonly mutedChange = output<boolean>();
  /** The person asked to clear the conversation. */
  readonly clearRequested = output<void>();
  /** The person asked to block the other member. */
  readonly blockRequested = output<void>();
  /** The person asked to lift their block. */
  readonly unblockRequested = output<void>();
  /** Whether this room is a friend group (HU-06): it offers inviting more people and leaving. */
  readonly friendGroup = input(false);
  /** Whether the room accepts reports: only the student-teacher room, not the other directs. */
  readonly reportable = input(false);
  /** The person asked to invite more people to the friend group. */
  readonly inviteRequested = output<void>();
  /** The person asked to leave the friend group. */
  readonly leaveRequested = output<void>();

  /**
   * When each member last read the room, from the server. Null until it answers: the local notes
   * decide "visto" meanwhile.
   */
  readonly readState = input<SeenReadState | null>(null);
  /** Other members writing right now, as the server announced them. */
  readonly typingUserIds = input<readonly string[]>([]);
  /** Whether the viewer is writing: true on each keystroke with text, false when it stops. */
  readonly typingChange = output<boolean>();

  /** True while a voice note is being sent; the recorder closes once it ends without an error. */
  readonly audioBusy = input(false);
  readonly audioError = input<string | null>(null);
  readonly sendAudio = output<ChatRecordedAudio>();
  /** The person wants to hear a voice note: the container downloads it by attachment id. */
  readonly loadAudio = output<string>();
  /** An ephemeral soundboard effect to send to the conversation. */
  readonly soundEffect = output<string>();
  /** Panel open above the composer (emoji, sound, audio). */
  readonly activePanel = signal<'none' | 'emoji' | 'sound' | 'audio'>('none');

  protected onPanelOpen(panel: 'emoji' | 'sound', open: boolean): void {
    if (open) {
      this.activePanel.set(panel);
    } else if (this.activePanel() === panel) {
      this.activePanel.set('none');
    }
  }

  protected togglePanel(panel: 'audio'): void {
    this.activePanel.update(current => (current === panel ? 'none' : panel));
  }

  protected toggleAudioPanel(): void {
    if (this.activePanel() !== 'audio') {
      this.activePanel.set('audio');
      return;
    }
    const audio = this.audioRecorder();
    if (audio?.isRecording()) {
      audio.stop();
      return;
    }
    this.activePanel.set('none');
  }

  protected closePanel(): void {
    this.activePanel.set('none');
  }

  readonly draft = signal('');
  private readonly receiptTick = signal(0);

  /** Keeps the draft and tells the others whether there is something being written. */
  onDraftChange(value: string): void {
    this.draft.set(value);
    this.typingChange.emit(value.trim().length > 0);
  }

  readonly peerTyping = computed(() => {
    this.receiptTick();
    if (this.typingUserIds().length > 0) return true;
    const channelId = this.channelId();
    return channelId ? othersTyping(channelId, this.selfId()) : false;
  });

  /** Newest message of mine that the other person already saw. A later one stays unmarked. */
  readonly seenId = computed(() => {
    this.receiptTick();
    const channelId = this.channelId();
    if (!channelId) return null;
    const reads = this.readState();
    return reads
      ? lastSeenOwnIdFromReads(reads, this.selfId(), this.memberIds(), this.messages())
      : lastSeenOwnId(channelId, this.selfId(), this.memberIds(), this.messages());
  });

  /**
   * The text field is closed in a read-only room, while a block stands (in either way) and while a
   * message request waits for its answer or was declined.
   */
  readonly composerLocked = computed(
    () => this.readOnly() || this.blockState() !== 'NONE' || this.requestStatus() !== null,
  );

  protected syncDayOnTop(): void {
    const feed = this.feed()?.nativeElement;
    if (feed === undefined) {
      return;
    }
    const tops = Array.from(
      feed.querySelectorAll('.conversation__day'),
      day => day.getBoundingClientRect().top,
    );
    this.dayOnTopIndex.set(indexOfDayOnTop(tops, feed.getBoundingClientRect().top));
  }

  private readonly composer = viewChild<ElementRef<HTMLElement>>('composer');
  private readonly feed = viewChild<ElementRef<HTMLElement>>('feed');
  private readonly audioRecorder = viewChild<ChatAudioRecorderComponent>('audioRecorder');
  private readonly injector = inject(Injector);
  private hasAutoFocused = false;

  constructor() {
    const destroyRef = inject(DestroyRef);
    const onStorage = (): void => this.receiptTick.update(tick => tick + 1);
    window.addEventListener('storage', onStorage);
    const timer = window.setInterval(onStorage, 1000);
    destroyRef.onDestroy(() => {
      window.removeEventListener('storage', onStorage);
      window.clearInterval(timer);
    });
    effect(() => {
      this.receiptTick();
      const channelId = this.channelId();
      const selfId = this.selfId();
      if (channelId && selfId) noteRead(channelId, selfId);
    });
    effect(() => {
      const channelId = this.channelId();
      const selfId = this.selfId();
      if (channelId && selfId && this.draft().trim()) noteTyping(channelId, selfId);
    });
    // A voice note that went out closes the recorder; a failure keeps it open with the error.
    let audioWasBusy = false;
    effect(() => {
      const busy = this.audioBusy();
      const failed = this.audioError() !== null;
      if (audioWasBusy && !busy && !failed && untracked(this.activePanel) === 'audio') {
        this.activePanel.set('none');
      }
      audioWasBusy = busy;
    });
    // A reply starts from the menu of a message: the text field takes the focus, so it can be written.
    effect(() => {
      if (this.replyingTo() !== null) {
        afterNextRender(
          () =>
            this.composer()?.nativeElement.querySelector<HTMLElement>('input, textarea')?.focus(),
          { injector: this.injector },
        );
      }
    });

    // A chat opens on its newest message and follows new ones: the feed scrolls on its own
    // inside the panel, so when a message is added or replaced it is moved to its end. A change
    // inside a message (a voice note downloading, a vote) keeps the person where they are.
    effect(() => {
      this.feedKey();
      const feed = this.feed();
      if (feed === undefined) {
        return;
      }
      afterNextRender(
        () => {
          feed.nativeElement.scrollTop = feed.nativeElement.scrollHeight;
        },
        { injector: this.injector },
      );
    });

    // New messages move the days without any scroll, so the header follows them too.
    effect(() => {
      this.messageDays();
      if (this.feed() !== undefined) {
        afterNextRender(() => this.syncDayOnTop(), { injector: this.injector });
      }
    });

    effect(() => {
      const host = this.composer();
      if (host !== undefined && !this.composerLocked() && !this.hasAutoFocused) {
        this.hasAutoFocused = true;
        host.nativeElement.querySelector<HTMLElement>('input, textarea')?.focus();
      }
    });
  }

  readonly messageMaxLength = CHAT_MESSAGE_MAX_LENGTH;

  readonly canSend = computed(() => {
    if (this.activePanel() === 'audio') {
      const audio = this.audioRecorder();
      return (
        !!audio &&
        (audio.canSend() || audio.isRecording()) &&
        !this.composerLocked() &&
        !this.audioBusy()
      );
    }
    const trimmed = this.draft().trim();
    return (
      Boolean(trimmed) &&
      trimmed.length <= CHAT_MESSAGE_MAX_LENGTH &&
      !this.composerLocked() &&
      !this.sending()
    );
  });

  /** Escape in the text field gives the reply up, without closing what hosts the chat. */
  protected cancelReplyOnEscape(event: KeyboardEvent): void {
    if (event.key === 'Escape' && this.replyingTo() !== null) {
      event.stopPropagation();
      event.preventDefault();
      this.replyCancel.emit();
    }
  }

  protected sendSound(soundId: string): void {
    this.soundEffect.emit(soundId);
  }

  submit(): void {
    if (this.activePanel() === 'audio') {
      const audio = this.audioRecorder();
      if (audio?.isRecording() && !this.composerLocked()) {
        audio.stopAndSend();
      } else if (audio?.canSend() && !this.composerLocked()) {
        audio.send();
      }
      return;
    }
    const text = stripUnsupportedEmoji(this.draft()).text.trim();
    if (!text || text.length > CHAT_MESSAGE_MAX_LENGTH || this.composerLocked() || this.sending()) {
      return;
    }
    this.send.emit(text);
    this.typingChange.emit(false);
    this.draft.set('');
  }
}

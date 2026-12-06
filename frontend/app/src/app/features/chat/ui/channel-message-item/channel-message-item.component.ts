import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericBadge, GenericButtonStyle, GenericIcon, GenericPopover } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format/regional-format.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { CHAT_COMPACT_LAYOUT } from '../../data-access/chat-layout.token';
import { chatRoleLabelKey } from '../../data-access/course-people.logic';
import {
  ChannelMessageKind,
  ChatAudioAttachment,
  ChatPoll,
  LocalMessageDeliveryStatus,
} from '../../data-access/chat.models';
import { ChatAudioSourceState } from '../../data-access/chat-audio-playback.service';
import { linkSegments, mentionSegments } from '../../data-access/chat-mentions.logic';
import { ReplyQuote } from '../../data-access/chat-reply.logic';
import { AgentCitation, stripInlineCitations } from '../../../../shared/agent/agent.models';
import { AgentSourcesComponent } from '../../../../shared/ui/agent-sources/agent-sources.component';
import { UserMiniProfileComponent } from '../../../../shared/ui/user-mini-profile/user-mini-profile.component';
import { isPlaceholderPersonName } from '../../data-access/person-name';
import { ChatAudioMessageComponent } from '../chat-audio-message/chat-audio-message.component';
import { ChatPollCardComponent } from '../chat-poll-card/chat-poll-card.component';
import { ChatBroadcastIconComponent } from '../chat-broadcast-icon/chat-broadcast-icon.component';
import { InstitutionalMessageBadgeComponent } from '../institutional-message-badge/institutional-message-badge.component';
import { ResolvedPersonNameComponent } from '../resolved-person-name/resolved-person-name.component';

/** A tap on any of these uses that control: it does not ask for the time of the message. */
const BUBBLE_CONTROLS = 'a, button, input, select, textarea, audio, [role="button"]';

const SERVER_MESSAGE_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** One entry of the actions menu of a message. */
interface MessageMenuItem {
  readonly id: 'reply' | 'copy' | 'pin' | 'unpin' | 'report';
  readonly label: string;
  readonly danger?: boolean;
}

/** One line of a course channel, already resolved for the view. */
export interface CourseChannelMessage {
  readonly id: string;
  readonly text: string;
  readonly from: 'me' | 'them';
  /** Platform role of the author, or `null` when it cannot be resolved. */
  readonly authorRole: string | null;
  /** Person's name. When present it replaces the generic "Alumno" label. */
  readonly authorName?: string | null;
  /** Account of the author; with it, another person's name opens their profile card. */
  readonly authorId?: string | null;
  /** Accent of the course, applied to a teacher's bubble. */
  readonly courseAccent?: string | null;
  readonly status: LocalMessageDeliveryStatus;
  /** Neutral text from moderation. Absent uses the shared blocked notice. */
  readonly displayMessage?: string;
  /** Names of the people the message mentions, marked in the text (HU3/16). */
  readonly mentions?: readonly string[];
  /** The message a mention notification opened the room on. */
  readonly highlighted?: boolean;
  /** The message this one answers, already with the author named (HU3/22). */
  readonly replyTo?: ReplyQuote;
  /** Written by the course @agente: it gets its badge, its own bubble and its sources. */
  readonly agent?: boolean;
  /** Sources of an answer of the agent. */
  readonly citations?: readonly AgentCitation[];
  /** Delivered by a teacher broadcast: the bubble carries the megaphone. */
  readonly broadcast?: boolean;
  /** True when the viewer has reported this message; shows the "En revisión" indicator. */
  readonly reported?: boolean;
  /** pending while moderation decides; cleared once the message is allowed to stand. */
  readonly review?: 'pending' | 'cleared';
  /** Removed after a report. The red notice replaces the original text. */
  readonly conductBlock?: boolean;
  /** When the message was sent, so a later read can mark it visto. */
  readonly createdAt?: string;
  /** `POLL` or `AUDIO` when the line is not plain text. */
  readonly kind?: ChannelMessageKind;
  /** The poll of a `POLL` line; its question replaces the text. */
  readonly poll?: ChatPoll;
  /** True while a vote or a close of that poll is in flight. */
  readonly pollBusy?: boolean;
  /** The voice note of an `AUDIO` line; it replaces the placeholder text. */
  readonly audio?: ChatAudioAttachment;
  /** Where the sound of that voice note is, once the person asked to hear it. */
  readonly audioSource?: ChatAudioSourceState | null;
  /** True when the message is pinned in the channel. */
  readonly pinned?: boolean;
}

/**
 * One chat bubble. A blocked send replaces the original text with the red notice.
 * A teacher's bubble takes the course colour.
 *
 * Mentions (HU3/16): each `@Name` is a focusable mark announced as "mención a {name}" and
 * styled with weight and an underline, not only colour. The message a notification opened
 * the room on carries a thick outline and a text badge, and can take the focus.
 */
@Component({
  selector: 'app-channel-message-item',
  standalone: true,
  imports: [
    ChatAudioMessageComponent,
    ChatPollCardComponent,
    TPipe,
    GenericBadge,
    GenericButtonStyle,
    GenericIcon,
    GenericPopover,
    ChatBroadcastIconComponent,
    InstitutionalMessageBadgeComponent,
    AgentSourcesComponent,
    ResolvedPersonNameComponent,
    VisionColorPipe,
    UserMiniProfileComponent,
  ],
  template: `
    <article
      class="message"
      tabindex="-1"
      [class.message--me]="message().from === 'me'"
      [class.message--agent]="message().agent"
      [class.message--professor]="isTeacher()"
      [class.message--role-admin]="message().authorRole === 'ADMIN'"
      [class.message--role-student]="message().authorRole === 'STUDENT'"
      [class.message--blocked]="isBlocked()"
      [class.message--review]="isUnderReview()"
      [class.message--highlighted]="message().highlighted"
      [class.message--pending]="isPending()"
      [class.message--with-menu]="hasMenu()"
      [class.message--poll]="message().kind === 'POLL'"
      [class.message--emoji-only]="emojiOnly()"
      [class.message--time-shown]="timeShown()"
      [style.--course-accent]="message().courseAccent || '#f59e0b' | visionColor"
      (click)="toggleTime($event)"
      (keydown.enter)="toggleTime($event)"
    >
      <div class="message__meta">
        @if (miniProfileUserId(); as userId) {
          <app-user-mini-profile
            [userId]="userId"
            [name]="heading() || ('chat.panel.unknownPerson' | t)"
          >
            @if (heading(); as name) {
              <span class="message__name">{{ name }}</span>
            } @else {
              <app-resolved-person-name [userId]="userId" />
            }
          </app-user-mini-profile>
        } @else if (heading(); as name) {
          <span class="message__name">{{ name }}</span>
        }
        @if (roleLabelKey(); as key) {
          <span class="message__sr-only">{{ key | t }}</span>
        }
        @if (showInstitutional()) {
          <app-institutional-message-badge />
        }
        @if (message().broadcast) {
          <span class="message__broadcast" [attr.title]="'chat.teacherDirect.broadcastLabel' | t">
            <app-chat-broadcast-icon />
            <span class="message__sr-only">{{ 'chat.teacherDirect.broadcastLabel' | t }}</span>
          </span>
        }
        @if (message().agent) {
          <span class="message__agent-icon" aria-hidden="true">
            <svg viewBox="0 0 16 16" width="14" height="14" fill="currentColor">
              <path d="M8 1l1.5 3.5L13 6l-3.5 1.5L8 11l-1.5-3.5L3 6l3.5-1.5L8 1Z" opacity=".9" />
              <path
                d="M13 10l.8 1.8L15.6 12l-1.8.8L13 14.6l-.8-1.8L10.4 12l1.8-.8L13 10Z"
                opacity=".6"
              />
              <path
                d="M4 11l.5 1.2 1.2.5-1.2.5L4 14.4l-.5-1.2L2.3 12.7l1.2-.5L4 11Z"
                opacity=".45"
              />
            </svg>
          </span>
          <span class="message__agent-label">{{ 'agent.badge' | t }}</span>
        }
        @if (message().pinned) {
          <generic-badge tone="neutral" appearance="outline" size="sm">
            {{ 'chat.pins.badge' | t }}
          </generic-badge>
        }
        @if (message().highlighted) {
          <generic-badge tone="gold" appearance="soft" size="sm">
            {{ 'chat.mentions.highlighted' | t }}
          </generic-badge>
        }
      </div>
      @if (isBlocked()) {
        <p class="message__text">
          {{
            isConductBlock()
              ? ('chat.channel.blockedByNorms' | t)
              : message().displayMessage ||
                ((message().from === 'me'
                  ? 'chat.channel.blockedNotice'
                  : 'chat.channel.blockedNoticeThem'
                ) | t)
          }}
        </p>
      } @else {
        @if (message().replyTo; as quote) {
          <div class="message__quote" [class.message__quote--unavailable]="!quote.available">
            <span class="message__sr-only">{{ 'chat.reply.inReplyTo' | t }}</span>
            @if (quote.available) {
              <span class="message__quote-name">
                {{ quote.authorName ?? ('chat.reply.participant' | t) }}
              </span>
            }
            <span class="message__quote-text">
              {{ quote.available ? quoteText(quote.text) : ('chat.reply.unavailable' | t) }}
            </span>
          </div>
        }
        @if (pollOf(); as poll) {
          <app-chat-poll-card
            [poll]="poll"
            [busy]="message().pollBusy ?? false"
            (vote)="vote.emit($event)"
            (closePoll)="closePoll.emit()"
          />
        } @else if (audioOf(); as audio) {
          <app-chat-audio-message
            [audio]="audio"
            [source]="message().audioSource ?? null"
            (requestLoad)="loadAudio.emit()"
          />
        } @else {
          <p class="message__text">
            @for (segment of segments(); track $index) {
              @if (segment.mention; as name) {
                <mark class="message__mention" tabindex="0">
                  <span class="message__sr-only">
                    {{ 'chat.mentions.mentionOf' | t: { name: name } }}
                  </span>
                  <span aria-hidden="true">{{ segment.text }}</span>
                </mark>
              } @else if (segment.href; as href) {
                <a class="message__link" [href]="href" target="_blank" rel="noopener noreferrer">
                  {{ segment.text }}
                </a>
              } @else {
                <!-- Wrapped so the template's line breaks do not add spaces around the text. -->
                <span>{{ segment.text }}</span>
              }
            }
          </p>
        }
        @if (message().agent && (message().citations?.length ?? 0) > 0) {
          <app-agent-sources [citations]="message().citations ?? []" [collapsibleExcerpts]="true" />
        }
        @if (message().status === 'SENDING') {
          <span class="message__status" role="status">{{ 'chat.courseChannel.sending' | t }}</span>
        } @else if (isPending()) {
          <span
            class="message__status"
            role="status"
            [attr.title]="'chat.channel.pendingReviewTooltip' | t"
          >
            <span aria-hidden="true">🕒</span>
            {{ 'chat.channel.statusPendingReview' | t }}
          </span>
        } @else if (isUnderReview()) {
          <span class="message__status message__status--reported" role="status">
            <span aria-hidden="true">🕒</span>
            {{ 'chat.channel.statusReportedReview' | t }}
          </span>
        } @else if (seen() && message().from === 'me') {
          <span class="message__seen" role="status">{{ 'chat.receipt.seen' | t }}</span>
        }
      }
      @if (hasMenu()) {
        <div class="message__actions">
          <generic-popover
            placement="bottom"
            alignment="end"
            [width]="168"
            [triggerLabel]="menuLabel()"
            [panelLabel]="menuLabel()"
            [open]="menuOpen()"
            (openChange)="menuOpen.set($event)"
          >
            <span popoverTrigger class="message__chevron" aria-hidden="true">
              <generic-icon name="chevron" [size]="14" />
            </span>
            <ul class="message-menu" role="list">
              @for (item of menuItems(); track item.id) {
                <li class="message-menu__row" [class.message-menu__row--danger]="item.danger">
                  <button
                    genericButton
                    type="button"
                    variant="quiet"
                    size="sm"
                    class="message-menu__item"
                    [class.message-menu__item--danger]="item.danger"
                    (click)="onMenuSelect(item)"
                  >
                    {{ item.label }}
                  </button>
                </li>
              }
            </ul>
          </generic-popover>
        </div>
      }
    </article>
    @if (sentTime(); as time) {
      <time class="message__time" [attr.datetime]="message().createdAt">{{ time }}</time>
    }
    @if (isReviewed()) {
      <span
        class="message__reviewed"
        role="img"
        [attr.title]="'chat.channel.statusReviewed' | t"
        [attr.aria-label]="'chat.channel.statusReviewed' | t"
      >
        <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
          <path
            d="M5 12.5 10 17.5 19 7"
            fill="none"
            stroke="currentColor"
            stroke-width="2.5"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
        </svg>
      </span>
    }
  `,
  styles: `
    :host {
      display: flex;
      align-items: center;
      gap: 0.35rem;
      width: 100%;
      min-width: 0;
      max-width: 100%;
      box-sizing: border-box;
      font-family: var(--font-ui);
    }

    :host:has(.message--me) {
      justify-content: flex-end;
    }

    .message {
      position: relative;
      display: grid;
      box-sizing: border-box;
      /* minmax(0, 1fr): a long unbroken word or file name wraps instead of widening the bubble. */
      grid-template-columns: minmax(0, 1fr);
      min-width: 0;
      gap: 0.35rem;
      max-width: min(36rem, 90%);
      padding: 0.8rem 1rem;
      border: 1px solid var(--border-subtle, var(--tpi-border));
      border-radius: 1.15rem 1.15rem 1.15rem 0.35rem;
      background: var(--bg-surface-alt, var(--tpi-surface));
      box-shadow: 0 8px 18px rgb(0 0 0 / 12%);
      color: var(--text-primary, var(--tpi-text));
      overflow-wrap: break-word;
      word-break: normal;
      hyphens: none;
    }

    .message--me {
      border: 0;
      border-radius: 1.15rem 1.15rem 0.35rem 1.15rem;
      background: #d7e4eb;
      box-shadow: 0 3px 8px rgb(90 120 140 / 14%);
      color: #111;
    }

    .message:not(.message--me) {
      background: #e6eaee;
      color: #111;
      border: 1px solid #d6dde4;
    }

    .message--professor:not(.message--me) {
      border: 2px solid #e0b15a;
      box-shadow: none;
    }

    .message--blocked,
    .message--me.message--blocked,
    .message--professor.message--blocked {
      background: #ef4444;
      border: 2px solid #b91c1c;
      box-shadow: none;
      color: #fff;
    }

    .message--blocked .message__name,
    .message--blocked ::ng-deep .trigger {
      color: #fff !important;
    }

    .message--review:not(.message--blocked),
    .message--me.message--review:not(.message--blocked),
    .message--professor.message--review:not(.message--blocked) {
      background: #facc15;
      border: 2px solid #ca8a04;
      box-shadow: none;
      color: #111;
    }

    .message--review:not(.message--blocked) .message__name,
    .message--review:not(.message--blocked) ::ng-deep .trigger,
    .message--review .message__status--reported {
      color: #111 !important;
    }

    :host-context(:root:not([data-appearance='sober']))
      .message:not(.message--blocked):not(.message--review),
    :host-context(:root:not([data-appearance='sober']))
      .message--me:not(.message--blocked):not(.message--review) {
      box-shadow: var(--press-offset) var(--press-offset) 0 #000;
    }

    :host-context([data-appearance='sober']) .message:not(.message--blocked):not(.message--review),
    :host-context([data-appearance='sober'])
      .message--me:not(.message--blocked):not(.message--review) {
      box-shadow: var(--shadow-card, none);
    }

    .message__meta {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.5rem;
      min-width: 0;
    }

    /* A small down arrow in the corner of the bubble: it takes no room of its own. */
    .message__actions {
      position: absolute;
      top: 0.25rem;
      right: 0.25rem;
      border-radius: var(--radius-control);
      background: inherit;
      opacity: 0;
      transition: opacity 120ms ease;
    }

    .message--with-menu .message__meta {
      padding-right: 1.75rem;
    }

    /* The arrow is small, but the click target keeps 24px (WCAG 2.2 target size). */
    .message__chevron {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 1.5rem;
      height: 1.5rem;
    }

    .message__chevron generic-icon {
      transform: rotate(90deg);
    }

    .message-menu {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      margin: 0;
      padding: var(--space-1);
      list-style: none;
    }

    .message-menu__item {
      width: 100%;
      justify-content: flex-start;
    }

    .message-menu__item--danger {
      color: var(--tpi-danger);
    }

    .message-menu__row--danger {
      margin-top: var(--space-1);
      padding-top: var(--space-1);
      border-top: 1px solid var(--border-subtle);
    }

    /* Beside the bubble, with its room always kept: showing it never moves the conversation. */
    .message__time {
      flex: none;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      font-variant-numeric: tabular-nums;
      opacity: 0;
      transition: opacity 120ms ease;
    }

    :host:has(.message--me) .message__time {
      order: -1;
    }

    .message:focus-visible ~ .message__time,
    .message:has(:focus-visible) ~ .message__time {
      opacity: 1;
    }

    @media (hover: hover) {
      .message:hover ~ .message__time {
        opacity: 1;
      }
    }

    /* No hover on touch screens: a tap on the bubble shows it and a second one hides it. */
    @media (hover: none) {
      .message--time-shown ~ .message__time {
        opacity: 1;
      }
    }

    .message:hover .message__actions,
    .message:focus-within .message__actions,
    .message__actions:has([aria-expanded='true']) {
      opacity: 1;
    }

    /* No hover on touch screens: the dots stay visible there. */
    @media (hover: none) {
      .message__actions {
        opacity: 1;
      }
    }

    @media (prefers-reduced-motion: reduce) {
      .message__actions {
        transition: none;
      }
    }

    .message__name,
    .message__meta .trigger {
      color: #111 !important;
      font-size: var(--fs-body-sm);
      font-weight: 800;
      letter-spacing: 0.01em;
    }

    .message--me .message__name,
    .message--me .trigger {
      color: #111 !important;
      font-weight: 700;
    }

    .message ::ng-deep .trigger {
      color: #111 !important;
      font-weight: 800;
    }

    .message--me ::ng-deep .trigger {
      color: #111 !important;
      font-weight: 700;
    }

    .message--professor:not(.message--me) .message__name,
    .message--professor:not(.message--me) ::ng-deep .trigger {
      color: #c4922a !important;
      font-weight: 800;
    }

    .message__reviewed {
      display: inline-grid;
      flex: none;
      place-items: center;
      color: var(--tpi-success, #22c55e);
      line-height: 0;
    }

    /* The answered message above the text, as in a messaging app: a bar, its author and two lines. */
    .message__quote {
      display: grid;
      min-width: 0;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--space-1);
      padding: var(--space-1) var(--space-2);
      border-left: 3px solid color-mix(in srgb, currentColor 60%, transparent);
      border-radius: var(--radius-control);
      background: color-mix(in srgb, currentColor 12%, transparent);
    }

    .message__quote-name {
      font-size: var(--fs-small);
      font-weight: 700;
      min-width: 0;
      overflow-wrap: break-word;
      word-break: normal;
    }

    .message__quote-text {
      display: -webkit-box;
      overflow: hidden;
      font-size: var(--fs-small);
      overflow-wrap: break-word;
      word-break: normal;
      -webkit-box-orient: vertical;
      -webkit-line-clamp: 2;
      min-width: 0;
    }

    .message__quote--unavailable .message__quote-text {
      font-style: italic;
    }

    .message__text {
      margin: 0;
      min-width: 0;
      overflow-wrap: break-word;
      word-break: normal;
      hyphens: none;
      font-size: var(--fs-title-2);
      line-height: 1.45;
    }

    /* Only the plain-text spans keep their line breaks: the template's own spaces stay collapsed. */
    .message__text > span {
      white-space: pre-wrap;
    }

    .message--emoji-only .message__text {
      font-size: var(--fs-display, 3.5rem);
      line-height: 1.15;
    }

    .message--blocked .message__text {
      color: inherit;
      font-weight: 600;
    }

    .message--pending .message__text {
      opacity: 0.75;
    }

    .message--pending .message__status {
      opacity: 1;
    }

    .message--poll {
      width: 100%;
      max-width: 100%;
    }

    :host:has(.message--poll) {
      justify-content: flex-start;
    }

    .message__status {
      font-size: var(--fs-caption);
      opacity: 0.8;
    }

    .message__seen {
      align-self: flex-end;
      color: #53bdeb;
      font-size: var(--fs-micro);
      font-weight: 600;
      letter-spacing: 0.02em;
    }

    .message__status--reported {
      color: var(--tpi-warning);
      opacity: 1;
    }

    /* A mention reads as one: bold and underlined, in the bubble's own text colour. */
    .message__mention {
      border-radius: var(--radius-control);
      background: transparent;
      color: inherit;
      font-weight: 700;
      text-decoration: underline;
      text-underline-offset: 0.2em;
    }

    .message__link {
      color: inherit;
      font-weight: 700;
      text-decoration: underline;
      text-underline-offset: 0.2em;
      overflow-wrap: anywhere;
      min-width: 0;
    }

    .message__mention:focus-visible,
    .message__link:focus-visible,
    .message:focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 2px;
    }

    .message--highlighted {
      outline: 3px solid var(--tpi-warning);
      outline-offset: 2px;
    }

    .message__broadcast {
      display: inline-flex;
      align-items: center;
      color: var(--text-muted);
    }

    .message__sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      margin: -1px;
      overflow: hidden;
      clip: rect(0 0 0 0);
      white-space: nowrap;
    }

    /* Inside the chat panel: smaller text, tighter bubble and no glow, as in the panel mock. */
    :host(.message-compact) .message {
      gap: var(--space-1);
      max-width: 90%;
      min-width: 0;
      padding: var(--space-2) var(--space-3);
      box-shadow: none;
    }

    :host(.message-compact) .message__text {
      font-size: var(--fs-lead);
      line-height: 1.4;
    }

    /* Agent bubble: distinct indigo tint, stronger border, no rounded bottom-left (comes from AI). */
    .message--agent:not(.message--blocked):not(.message--review) {
      background: color-mix(in srgb, var(--tpi-primary, #6366f1) 9%, var(--tpi-bg, #fff));
      border: 1.5px solid color-mix(in srgb, var(--tpi-primary, #6366f1) 30%, transparent);
      border-radius: 0.35rem 1.15rem 1.15rem 1.15rem;
      box-shadow: none;
      color: var(--tpi-text);
    }

    .message--agent .message__meta {
      gap: 0.3rem;
    }

    .message--agent .message__name,
    .message--agent .message__meta .trigger,
    .message--agent ::ng-deep .trigger {
      color: var(--tpi-text) !important;
    }

    /* Spark icon + label in the meta: rendered instead of the generic-badge. */
    .message__agent-icon {
      display: inline-flex;
      align-items: center;
      color: var(--tpi-primary, #6366f1);
    }

    .message__agent-label {
      font-size: var(--fs-micro, 0.7rem);
      font-weight: 700;
      letter-spacing: 0.06em;
      text-transform: uppercase;
      color: var(--tpi-primary, #6366f1);
      opacity: 0.85;
    }

    /* Agent text: slightly looser line-height for better readability of longer answers. */
    .message--agent .message__text {
      line-height: 1.55;
    }

    /* Sources section sits in a contained block below the text. */
    .message--agent app-agent-sources {
      display: block;
      min-width: 0;
    }
  `,
  host: { '[class.message-compact]': 'compact' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChannelMessageItemComponent {
  /** True when the message is shown inside the chat panel (see `CHAT_COMPACT_LAYOUT`). */
  protected readonly compact = inject(CHAT_COMPACT_LAYOUT);
  readonly message = input.required<CourseChannelMessage>();
  /** The last message I sent, once the other members have it open. */
  readonly seen = input(false);
  /** When true, teacher messages also carry the institutional badge (HU3/4). */
  readonly institutional = input(false);
  /** Report of someone else's message to LLM moderation and teaching staff (HU 5/3). */
  readonly report = output<void>();
  /** Whether the room accepts reports; only course groups do, 1:1 rooms hide the action. */
  readonly reportable = input(true);
  /** The person picked "Responder". The reply itself is built by a later feature. */
  readonly reply = output<void>();
  /** Whether the room lets its members pin messages (course channels only). */
  readonly pinnable = input(false);
  /** The person asked to pin (true) or unpin (false) this message. */
  readonly pinToggle = output<boolean>();
  /** The person voted in the poll of this line, replacing a previous vote. */
  readonly vote = output<readonly string[]>();
  /** The person closed the poll of this line. */
  readonly closePoll = output<void>();
  /** The person wants to hear the voice note of this line. */
  readonly loadAudio = output<void>();

  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  private readonly toast = inject(ToastService);
  private readonly document = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  constructor() {
    // The popover ignores a click that lands in another overlay, and the chat panel is itself
    // inside the overlay of the topbar: so while the menu is open, any click outside it closes it.
    effect(onCleanup => {
      if (!this.menuOpen()) return;
      const closeOnOutsideClick = (event: Event): void => {
        const target = event.target instanceof Element ? event.target : null;
        // This arrow toggles the menu by itself and a click inside the menu is a choice.
        if (target?.closest('.message-menu')) return;
        const arrow = target?.closest('.message__actions');
        if (arrow && this.host.nativeElement.contains(arrow)) return;
        this.menuOpen.set(false);
      };
      this.document.addEventListener('click', closeOnOutsideClick);
      onCleanup(() => this.document.removeEventListener('click', closeOnOutsideClick));
    });
  }

  readonly isTeacher = computed(() => {
    const role = this.message().authorRole;
    return role === 'PROFESSOR' || role === 'TEACHER';
  });

  /** Author whose card the name opens: someone else's, never the viewer's own line. */
  readonly miniProfileUserId = computed(() =>
    this.message().from === 'me' || this.message().agent ? null : (this.message().authorId ?? null),
  );

  readonly isBlocked = computed(() => this.message().status === 'BLOCKED');

  /** A report (or the moderation that followed it) took the message down. */
  readonly isConductBlock = computed(
    () =>
      this.isBlocked() &&
      (this.message().reported === true || this.message().conductBlock === true),
  );

  readonly isPending = computed(() => this.message().status === 'PENDING_REVIEW');

  /** True when the viewer reported this message and moderation has not decided yet. */
  readonly isUnderReview = computed(
    () => this.message().review === 'pending' && this.message().status === 'DELIVERED',
  );

  /** The report was dismissed: the message stands and cannot be reported again. */
  readonly isReviewed = computed(() => this.message().review === 'cleared');

  /** Only a message the server has stored can be answered: the backend refuses a parent it does not know. */
  private readonly canReply = computed(() => SERVER_MESSAGE_ID.test(this.message().id));

  /** A delivered message from someone else that the server stored can be reported, unless already reported. */
  readonly canReport = computed(
    () =>
      this.reportable() &&
      !this.message().agent &&
      !this.message().reported &&
      this.message().review === undefined &&
      this.message().from === 'them' &&
      this.message().status === 'DELIVERED' &&
      SERVER_MESSAGE_ID.test(this.message().id),
  );

  /** Only a delivered, non-reported message has actions. */
  /** When the message was sent, in the regional format; empty without a readable date. */
  protected readonly sentTime = computed(() => {
    const createdAt = this.message().createdAt;
    return createdAt && this.regional.dayKey(createdAt) ? this.regional.time(createdAt) : '';
  });

  /** The person tapped the bubble to read its time, since a touch screen has no hover. */
  protected readonly timeShown = signal(false);

  protected toggleTime(event: Event): void {
    if (event.target instanceof Element && event.target.closest(BUBBLE_CONTROLS)) return;
    this.timeShown.update(shown => !shown);
  }

  protected readonly hasMenu = computed(
    () => this.message().status === 'DELIVERED' && !this.isUnderReview(),
  );

  protected readonly menuLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('chat.channel.menuLabel', { name: this.heading() });
  });

  protected readonly menuOpen = signal(false);

  /** The poll of a `POLL` line, drawn instead of its question as plain text. */
  protected readonly pollOf = computed(() =>
    this.message().kind === 'POLL' ? (this.message().poll ?? null) : null,
  );

  /** The voice note of an `AUDIO` line, drawn instead of its placeholder text. */
  protected readonly audioOf = computed(() =>
    this.message().kind === 'AUDIO' ? (this.message().audio ?? null) : null,
  );

  /** A stored message of a course channel can be pinned or unpinned by any member. */
  private readonly canPin = computed(
    () =>
      this.pinnable() &&
      this.message().status === 'DELIVERED' &&
      SERVER_MESSAGE_ID.test(this.message().id),
  );

  protected readonly menuItems = computed<MessageMenuItem[]>(() => {
    this.i18n.lang();
    // A voice note has no text worth copying: its line only says "Nota de voz".
    const items: MessageMenuItem[] =
      this.audioOf() === null
        ? [{ id: 'copy', label: this.i18n.t('chat.channel.actionCopy') }]
        : [];
    if (this.canReply()) {
      items.unshift({ id: 'reply', label: this.i18n.t('chat.channel.actionReply') });
    }
    if (this.canPin()) {
      items.push(
        this.message().pinned
          ? { id: 'unpin', label: this.i18n.t('chat.pins.unpin') }
          : { id: 'pin', label: this.i18n.t('chat.pins.pin') },
      );
    }
    if (this.canReport()) {
      items.push({ id: 'report', label: this.i18n.t('chat.channel.actionReport'), danger: true });
    }
    return items;
  });

  protected onMenuSelect(item: MessageMenuItem): void {
    this.menuOpen.set(false);
    if (item.id === 'reply') {
      this.reply.emit();
    } else if (item.id === 'copy') {
      void this.copyText();
    } else if (item.id === 'pin' || item.id === 'unpin') {
      this.pinToggle.emit(item.id === 'pin');
    } else if (item.id === 'report') {
      this.report.emit();
    }
  }

  protected readonly cleanText = computed(() => {
    const { text, agent, citations } = this.message();
    return agent && (citations?.length ?? 0) > 0 ? stripInlineCitations(text, citations) : text;
  });

  /** Preview of the answered message, without the inline `(ver archivo.pdf)` of an agent answer. */
  protected quoteText(text: string | null): string {
    return text === null ? '' : stripInlineCitations(text);
  }

  private async copyText(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.cleanText());
      this.toast.success(this.i18n.t('chat.channel.copied'));
    } catch {
      // No clipboard in an insecure context, or the browser refused it.
      this.toast.error(this.i18n.t('chat.channel.copyFailed'));
    }
  }

  readonly showInstitutional = computed(() => this.institutional() && this.isTeacher());

  readonly segments = computed(() =>
    mentionSegments(this.cleanText(), this.message().mentions ?? []).flatMap(segment =>
      segment.mention ? [segment] : linkSegments(segment.text),
    ),
  );

  /** A text-only message made of emoji: shown larger. */
  readonly emojiOnly = computed(() => {
    const text = this.cleanText().trim();
    if (!text || this.message().kind === 'POLL' || this.message().kind === 'AUDIO') return false;
    const hasEmoji = /\p{Extended_Pictographic}/u.test(text);
    return (
      hasEmoji &&
      /^(?:\p{Extended_Pictographic}|\p{Emoji_Component}|\uFE0F|\u200D|\s)+$/u.test(text)
    );
  });

  /** Role announced to assistive tech. The visible heading stays the person's name. */
  readonly roleLabelKey = computed(() => chatRoleLabelKey(this.message().authorRole));

  readonly heading = computed(() => {
    const name = this.message().authorName?.trim();
    if (name && !isPlaceholderPersonName(name)) return name;
    if (this.message().from === 'me') return 'Vos';
    return '';
  });
}

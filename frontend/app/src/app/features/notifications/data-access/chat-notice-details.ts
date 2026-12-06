import { Injectable, inject, signal } from '@angular/core';
import { catchError, of } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { ChatPeopleDirectory } from '../../chat/data-access/chat-people-directory';
import { chatTargetFromUrl } from '../../chat/data-access/chat-notification-target';
import type { CohortParticipant } from '../../courses/data-access/cohort-groups.models';
import { rosterPerson, type RosterPerson } from '../../chat/data-access/course-people.logic';
import { isPlaceholderPersonName } from '../../chat/data-access/person-name';
import { chatNotificationAuthorId, visibleNoticeBody } from './chat-bell-title';
import type { UserNotification } from './models/notification.model';

/** One line of a channel, the only fields the bell needs to quote it. */
interface ChannelLine {
  readonly authorId?: string;
  readonly content?: string;
  readonly createdAt?: string;
}

/**
 * Text of the message a chat notice is about: the author's line closest to when the notice
 * was created. Empty when that page has no line of theirs.
 */
export function closestMessagePreview(
  messages: readonly ChannelLine[],
  authorId: string,
  noticeAt: string,
): string {
  const noticeTime = Date.parse(noticeAt);
  let best: { text: string; distance: number } | null = null;
  for (const message of messages) {
    if (message.authorId !== authorId) continue;
    const text = message.content?.trim() ?? '';
    if (!text) continue;
    const time = Date.parse(message.createdAt ?? '');
    const distance =
      Number.isNaN(noticeTime) || Number.isNaN(time)
        ? Number.MAX_SAFE_INTEGER
        : Math.abs(time - noticeTime);
    if (!best || distance < best.distance) {
      best = { text, distance };
    }
  }
  return best?.text ?? '';
}

/**
 * Names and message text the bell cannot read from the notice itself.
 * The notice stores `chat:direct:{id}` and an empty body; the course roster has the name
 * and the channel has the message. These reads are the bell's own: a failure only leaves the
 * generic title, so none of them raises the global toast.
 */
@Injectable({ providedIn: 'root' })
export class ChatNoticeDetails {
  private readonly http = inject(HttpGenericService);
  private readonly directory = inject(ChatPeopleDirectory);
  private readonly previews = signal<ReadonlyMap<string, string>>(new Map());
  private readonly asked = new Set<string>();
  private namesRequested = false;

  /** Roster name of a sender, when the course list already has one. */
  nameFor(authorId: string | null): string | null {
    if (!authorId) return null;
    const known = this.directory.nameOf(authorId);
    return known && !isPlaceholderPersonName(known) ? known : null;
  }

  /**
   * Message under a chat notice. A body the server already wrote wins. Otherwise the
   * channel is read once and the author's line closest to the notice is kept.
   */
  messageOf(item: UserNotification): string {
    const stored = visibleNoticeBody(item.body);
    if (stored) return stored;
    const authorId = chatNotificationAuthorId(item.title);
    const target = chatTargetFromUrl(item.targetUrl);
    if (!authorId || target?.kind !== 'direct') return '';
    const key = `${target.conversationId}:${authorId}:${item.createdAt}`;
    return this.previews().get(key) ?? '';
  }

  /** Starts the roster read and the message reads for the notices on screen. */
  prepare(items: readonly UserNotification[]): void {
    const needsName = items.some(item => chatNotificationAuthorId(item.title));
    if (needsName) this.loadNames();
    for (const item of items) this.queueMessage(item);
  }

  private loadNames(): void {
    if (this.namesRequested) return;
    this.namesRequested = true;
    this.http
      .get<{ content?: readonly { id?: string }[] }>(
        '/course/course-cohorts/me?page=0&size=100&status=ACTIVE',
        { context: skipErrorToast() },
      )
      .pipe(catchError(() => of(null)))
      .subscribe(page => {
        for (const row of page?.content ?? []) {
          if (row.id) this.loadRoster(row.id);
        }
      });
  }

  private loadRoster(courseId: string): void {
    for (const role of ['STUDENT', 'PROFESSOR'] as const) {
      this.http
        .get<{ content?: readonly CohortParticipant[] }>(
          `/course/course-cohorts/${encodeURIComponent(courseId)}/participants?role=${role}&page=0&size=100`,
          { context: skipErrorToast() },
        )
        .pipe(catchError(() => of(null)))
        .subscribe(page => {
          const people = (page?.content ?? [])
            .map(person => rosterPerson(person))
            .filter((person): person is RosterPerson => person !== null);
          if (people.length === 0) return;
          this.directory.remember(
            people.map(person => ({
              userId: person.userId,
              name: person.name,
              role: person.role,
            })),
          );
        });
    }
  }

  private queueMessage(item: UserNotification): void {
    if (visibleNoticeBody(item.body)) return;
    const authorId = chatNotificationAuthorId(item.title);
    const target = chatTargetFromUrl(item.targetUrl);
    if (!authorId || target?.kind !== 'direct') return;
    const key = `${target.conversationId}:${authorId}:${item.createdAt}`;
    if (this.asked.has(key)) return;
    this.asked.add(key);
    this.http
      .get<{ messages?: readonly ChannelLine[] }>(
        `/notifications/chat/channels/${encodeURIComponent(target.conversationId)}/messages`,
        { params: { size: '20' }, context: skipErrorToast() },
      )
      .pipe(catchError(() => of(null)))
      .subscribe(page => {
        const text = closestMessagePreview(page?.messages ?? [], authorId, item.createdAt);
        this.previews.update(current => new Map(current).set(key, text));
      });
  }
}

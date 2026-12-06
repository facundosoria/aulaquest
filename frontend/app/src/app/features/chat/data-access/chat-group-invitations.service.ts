import { Injectable, inject, signal } from '@angular/core';
import { Observable, finalize, map, tap } from 'rxjs';

import { GroupInvitation } from './chat.models';
import { ChatService } from './chat.service';

/**
 * Invitations to friend groups waiting for the signed-in person (HU-06 T03).
 *
 * The panel reads them when it opens and keeps them in step with the person's answers. Accepting
 * one reloads the rooms, so the group shows up in the group tab right away.
 */
@Injectable({ providedIn: 'root' })
export class ChatGroupInvitationsService {
  private readonly chat = inject(ChatService);

  private readonly invitationsState = signal<readonly GroupInvitation[]>([]);
  private readonly pendingState = signal<ReadonlySet<string>>(new Set());
  private readonly failedState = signal(false);

  /** Invitations still waiting for an answer, newest first. */
  readonly invitations = this.invitationsState.asReadonly();
  /** Ids of the invitations whose answer is in flight. */
  readonly pending = this.pendingState.asReadonly();

  /** The last read failed, so an empty list may not mean there are none. */
  readonly failed = this.failedState.asReadonly();

  /** Reads the invitations again. A failure keeps what is on screen and says it failed. */
  load(): void {
    this.failedState.set(false);
    this.chat.groupInvitations().subscribe({
      next: invitations => this.invitationsState.set(invitations),
      error: () => this.failedState.set(true),
    });
  }

  /** Joins the group of the invitation, and reloads the rooms so it is listed. */
  accept(invitationId: string): Observable<void> {
    this.setPending(invitationId, true);
    return this.chat.acceptGroupInvitation(invitationId).pipe(
      tap(() => {
        this.forget(invitationId);
        this.chat.conversations.reload();
        this.chat.rooms.reload();
      }),
      map(() => undefined),
      finalize(() => this.setPending(invitationId, false)),
    );
  }

  /** Declines the invitation. Nobody is told. */
  decline(invitationId: string): Observable<void> {
    this.setPending(invitationId, true);
    return this.chat.declineGroupInvitation(invitationId).pipe(
      tap(() => this.forget(invitationId)),
      finalize(() => this.setPending(invitationId, false)),
    );
  }

  private forget(invitationId: string): void {
    this.invitationsState.update(current =>
      current.filter(invitation => invitation.invitationId !== invitationId),
    );
  }

  private setPending(invitationId: string, pending: boolean): void {
    this.pendingState.update(current => {
      const next = new Set(current);
      if (pending) {
        next.add(invitationId);
      } else {
        next.delete(invitationId);
      }
      return next;
    });
  }
}

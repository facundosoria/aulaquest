import { Injector } from '@angular/core';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { ChatGroupInvitationsService } from './chat-group-invitations.service';
import { Conversation, GroupInvitation } from './chat.models';
import { ChatService } from './chat.service';

function invitation(invitationId: string, groupTitle = 'Estudio'): GroupInvitation {
  return {
    invitationId,
    channelId: `group-${invitationId}`,
    groupTitle,
    inviterId: 'ana',
    inviterName: 'Ana Gómez',
    invitedAt: '2026-10-23T12:00:00Z',
  };
}

class ChatServiceStub {
  invitations: Observable<GroupInvitation[]> = of([invitation('inv-1'), invitation('inv-2')]);
  readonly conversations = { reload: vi.fn() };
  readonly rooms = { reload: vi.fn() };
  readonly groupInvitations = vi.fn((): Observable<GroupInvitation[]> => this.invitations);
  readonly acceptGroupInvitation = vi.fn((): Observable<Conversation> =>
    of({ id: 'group-inv-1' } as Conversation),
  );
  readonly declineGroupInvitation = vi.fn((): Observable<void> => of(undefined));
}

describe('ChatGroupInvitationsService', () => {
  let service: ChatGroupInvitationsService;
  let chat: ChatServiceStub;

  beforeEach(() => {
    chat = new ChatServiceStub();
    const injector = Injector.create({
      providers: [ChatGroupInvitationsService, { provide: ChatService, useValue: chat }],
    });
    service = injector.get(ChatGroupInvitationsService);
  });

  it('reads the pending invitations', () => {
    service.load();

    expect(service.invitations().map(item => item.invitationId)).toEqual(['inv-1', 'inv-2']);
  });

  it('keeps what is on screen when the read fails', () => {
    service.load();
    chat.invitations = throwError(() => new Error('nope'));

    service.load();

    expect(service.invitations()).toHaveLength(2);
  });

  it('says the read failed and clears it on the next good read', () => {
    service.load();
    expect(service.failed()).toBe(false);
    const good = chat.invitations;
    chat.invitations = throwError(() => new Error('nope'));

    service.load();

    expect(service.failed()).toBe(true);

    chat.invitations = good;
    service.load();

    expect(service.failed()).toBe(false);
  });

  it('accepting drops the invitation and reloads the rooms so the group is listed', () => {
    service.load();

    service.accept('inv-1').subscribe();

    expect(chat.acceptGroupInvitation).toHaveBeenCalledWith('inv-1');
    expect(service.invitations().map(item => item.invitationId)).toEqual(['inv-2']);
    expect(chat.conversations.reload).toHaveBeenCalled();
    expect(chat.rooms.reload).toHaveBeenCalled();
  });

  it('declining drops the invitation without reloading the rooms', () => {
    service.load();

    service.decline('inv-2').subscribe();

    expect(chat.declineGroupInvitation).toHaveBeenCalledWith('inv-2');
    expect(service.invitations().map(item => item.invitationId)).toEqual(['inv-1']);
    expect(chat.conversations.reload).not.toHaveBeenCalled();
  });

  it('marks the invitation as pending only while the answer is in flight', () => {
    const inFlight = new Subject<Conversation>();
    chat.acceptGroupInvitation.mockReturnValueOnce(inFlight.asObservable());
    service.load();

    service.accept('inv-1').subscribe();
    expect(service.pending().has('inv-1')).toBe(true);

    inFlight.next({ id: 'group-inv-1' } as Conversation);
    inFlight.complete();
    expect(service.pending().has('inv-1')).toBe(false);
  });

  it('keeps the invitation when the answer fails', () => {
    chat.declineGroupInvitation.mockReturnValueOnce(throwError(() => new Error('nope')));
    service.load();

    service.decline('inv-1').subscribe({ error: () => undefined });

    expect(service.invitations()).toHaveLength(2);
    expect(service.pending().size).toBe(0);
  });
});

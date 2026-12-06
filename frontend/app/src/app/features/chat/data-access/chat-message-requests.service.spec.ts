import { Injector } from '@angular/core';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { ChatMessageRequestsService } from './chat-message-requests.service';
import {
  MessageRequest,
  MessageRequestFolder,
  MessageRequestOutcome,
  MessageRequestPage,
  SentMessageRequestPage,
} from './chat.models';
import { ChatService } from './chat.service';

function request(requestId: string, folder: MessageRequestFolder): MessageRequest {
  return {
    requestId,
    channelId: `room-${requestId}`,
    requesterId: 'ana',
    requesterName: 'Ana Gómez',
    requesterRole: 'STUDENT',
    preview: 'Hola, ¿me pasás el apunte?',
    requestedAt: '2026-10-23T12:00:00Z',
    folder,
    sharedCourses: [],
  };
}

class ChatServiceStub {
  pages: Record<MessageRequestFolder, Observable<MessageRequestPage>> = {
    INBOX: of({ content: [request('r-1', 'INBOX'), request('r-2', 'INBOX')], totalElements: 2 }),
    SPAM: of({ content: [request('r-9', 'SPAM')], totalElements: 1 }),
  };
  sentPage: Observable<SentMessageRequestPage> = of({
    content: [
      {
        requestId: 's-1',
        channelId: 'room-s-1',
        recipientId: 'bruno',
        recipientName: 'Bruno Alumno',
        preview: 'Hola Bruno',
        requestedAt: '2026-10-23T12:00:00Z',
        status: 'PENDING',
      },
    ],
    totalElements: 1,
  });
  readonly conversations = { reload: vi.fn() };
  readonly sentMessageRequests = vi.fn((): Observable<SentMessageRequestPage> => this.sentPage);
  readonly messageRequests = vi.fn(
    (folder: MessageRequestFolder): Observable<MessageRequestPage> => this.pages[folder],
  );
  readonly acceptMessageRequest = vi.fn((requestId: string): Observable<MessageRequestOutcome> =>
    of({ requestId, channelId: `room-${requestId}` }),
  );
  readonly declineMessageRequest = vi.fn((): Observable<void> => of(undefined));
}

describe('ChatMessageRequestsService', () => {
  let service: ChatMessageRequestsService;
  let chat: ChatServiceStub;

  beforeEach(() => {
    chat = new ChatServiceStub();
    const injector = Injector.create({
      providers: [ChatMessageRequestsService, { provide: ChatService, useValue: chat }],
    });
    service = injector.get(ChatMessageRequestsService);
  });

  it('reads both folders', () => {
    service.load();

    expect(service.inbox().requests.map(item => item.requestId)).toEqual(['r-1', 'r-2']);
    expect(service.inbox().total).toBe(2);
    expect(service.spam().total).toBe(1);
  });

  it('says a folder could not be read, keeps what it had, and clears it on the next good read', () => {
    service.load();
    expect(service.failed()).toBe(false);
    chat.pages.SPAM = throwError(() => new Error('nope'));

    service.load();

    expect(service.failed()).toBe(true);
    expect(service.inbox().total).toBe(2);
    expect(service.spam().total).toBe(1);

    chat.pages.SPAM = of({ content: [], totalElements: 0 });
    service.load();

    expect(service.failed()).toBe(false);
  });

  it('reads the requests the caller sent, to name the rooms still waiting for an answer', () => {
    service.load();

    expect(service.sent().map(item => [item.channelId, item.recipientName])).toEqual([
      ['room-s-1', 'Bruno Alumno'],
    ]);
  });

  it('reads the rooms again when a sent request left the list, because it was accepted', () => {
    service.loadSent();
    chat.conversations.reload.mockClear();
    chat.sentPage = of({ content: [], totalElements: 0 });

    service.loadSent();

    expect(service.sent()).toEqual([]);
    expect(chat.conversations.reload).toHaveBeenCalledTimes(1);
  });

  it('keeps the rooms as they are while the same requests are still there', () => {
    service.loadSent();
    chat.conversations.reload.mockClear();

    service.loadSent();

    expect(chat.conversations.reload).not.toHaveBeenCalled();
  });

  it('keeps the sent requests on screen when reading them again fails', () => {
    service.loadSent();
    chat.sentPage = throwError(() => new Error('nope'));

    service.loadSent();

    expect(service.sent()).toHaveLength(1);
  });

  it('keeps a folder on screen when reading it again fails', () => {
    service.load();
    chat.pages.SPAM = throwError(() => new Error('nope'));

    service.load();

    expect(service.spam().total).toBe(1);
  });

  it('accepting answers the room, drops the request and reloads the rooms', () => {
    service.load();
    let room: string | undefined;

    service.accept('r-1').subscribe(channelId => (room = channelId));

    expect(room).toBe('room-r-1');
    expect(service.inbox().requests.map(item => item.requestId)).toEqual(['r-2']);
    expect(service.inbox().total).toBe(1);
    expect(chat.conversations.reload).toHaveBeenCalled();
  });

  it('declining drops the request from its folder only', () => {
    service.load();

    service.decline('r-9').subscribe();

    expect(chat.declineMessageRequest).toHaveBeenCalledWith('r-9');
    expect(service.spam().total).toBe(0);
    expect(service.inbox().total).toBe(2);
  });

  it('marks a request as pending only while the answer is in flight', () => {
    const inFlight = new Subject<MessageRequestOutcome>();
    chat.acceptMessageRequest.mockReturnValueOnce(inFlight.asObservable());
    service.load();

    service.accept('r-1').subscribe();
    expect(service.pending().has('r-1')).toBe(true);

    inFlight.next({ requestId: 'r-1', channelId: 'room-r-1' });
    inFlight.complete();
    expect(service.pending().has('r-1')).toBe(false);
  });

  it('keeps the request when the answer fails', () => {
    chat.declineMessageRequest.mockReturnValueOnce(throwError(() => new Error('nope')));
    service.load();

    service.decline('r-1').subscribe({ error: () => undefined });

    expect(service.inbox().total).toBe(2);
    expect(service.pending().size).toBe(0);
  });
});

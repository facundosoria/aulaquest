import '@angular/compiler';
import { DestroyRef, Injector } from '@angular/core';
import { Observable, Subject } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { MessageBlockedFeedback, SendStompChatMessagePayload } from './chat.models';
import type { ChatMessageModeratedEvent } from './chat-reports.models';
import { ChatChannelStateService, CHAT_FEEDBACK_DESTINATION } from './chat-channel-state.service';
import { ChatRecencyService } from './chat-recency.service';
import { ChatStompService } from './chat-stomp.service';

class MockChatStompService {
  readonly status = {
    set: vi.fn(),
  };

  readonly sentMessages: { destination: string; payload: unknown }[] = [];
  private readonly streams = new Map<string, Subject<unknown>>();

  connect = vi.fn();
  disconnect = vi.fn();

  subscribe<T>(destination: string): Observable<T> {
    if (!this.streams.has(destination)) {
      this.streams.set(destination, new Subject<unknown>());
    }
    return this.streams.get(destination)!.asObservable() as Observable<T>;
  }

  send(destination: string, payload: unknown): void {
    this.sentMessages.push({ destination, payload });
  }

  /** Whether somebody is still listening to the destination. */
  isListening(destination: string): boolean {
    return this.streams.get(destination)?.observed ?? false;
  }

  emitToDestination<T>(destination: string, data: T): void {
    if (!this.streams.has(destination)) {
      this.streams.set(destination, new Subject<unknown>());
    }
    this.streams.get(destination)!.next(data);
  }
}

describe('ChatChannelStateService (HU 4/4 & RF-CHT-12 Correlation)', () => {
  let service: ChatChannelStateService;
  let stompMock: MockChatStompService;

  beforeEach(() => {
    stompMock = new MockChatStompService();
    const injector = Injector.create({
      providers: [
        ChatChannelStateService,
        { provide: ChatStompService, useValue: stompMock },
        { provide: DestroyRef, useValue: { onDestroy: vi.fn() } },
      ],
    });
    service = injector.get(ChatChannelStateService);
  });

  describe('Channel Initialization & Private Queue Subscription', () => {
    it('initializes channel and subscribes to /user/queue/chat-feedback', () => {
      service.initializeChannel('channel-101');

      expect(service.currentChannelId()).toBe('channel-101');
      expect(stompMock.connect).toHaveBeenCalled();
    });

    it('does not re-subscribe when initialized twice with the same channel', () => {
      service.initializeChannel('channel-101');
      const connectCalls = stompMock.connect.mock.calls.length;

      service.initializeChannel('channel-101');

      expect(stompMock.connect.mock.calls.length).toBe(connectCalls);
      expect(service.currentChannelId()).toBe('channel-101');
      // A broadcast on the topic is processed exactly once, not duplicated by a second subscription.
      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'server-id-1',
        channelId: 'channel-101',
        authorId: 'other-user',
        body: 'Hola',
        createdAt: '2026-10-08T12:00:00Z',
      });
      expect(service.messages().filter(m => m.text === 'Hola').length).toBe(1);
    });
  });

  describe('Leaving the channel', () => {
    it('stops listening to the channel and to the feedback queue, and forgets the channel', () => {
      service.initializeChannel('channel-101');
      expect(stompMock.isListening('/topic/channels/channel-101')).toBe(true);
      expect(stompMock.isListening(CHAT_FEEDBACK_DESTINATION)).toBe(true);

      service.leaveChannel('channel-101');

      expect(stompMock.isListening('/topic/channels/channel-101')).toBe(false);
      expect(stompMock.isListening(CHAT_FEEDBACK_DESTINATION)).toBe(false);
      expect(service.currentChannelId()).toBeNull();
    });

    it('does nothing when the channel it is asked to leave is not the current one', () => {
      service.initializeChannel('channel-101');

      service.leaveChannel('channel-202');

      expect(stompMock.isListening('/topic/channels/channel-101')).toBe(true);
      expect(service.currentChannelId()).toBe('channel-101');
    });

    it('does nothing when no channel is open', () => {
      expect(() => service.leaveChannel('channel-101')).not.toThrow();
      expect(service.currentChannelId()).toBeNull();
    });

    it('drops the messages of the channel it left', () => {
      service.initializeChannel('channel-101');
      service.sendMessage('user-99', 'Hola');

      service.leaveChannel('channel-101');

      expect(service.messages()).toEqual([]);
    });

    it('listens again when the same channel is opened after leaving it', () => {
      service.initializeChannel('channel-101');
      service.leaveChannel('channel-101');

      service.initializeChannel('channel-101');

      expect(service.currentChannelId()).toBe('channel-101');
      expect(stompMock.isListening('/topic/channels/channel-101')).toBe(true);
    });
  });

  describe('Clearing the channel on screen', () => {
    it('drops the local lines but keeps the channel open and listening', () => {
      service.initializeChannel('channel-101');
      service.sendMessage('user-99', 'Hola');

      service.clearLocalMessages();

      expect(service.messages()).toEqual([]);
      expect(service.currentChannelId()).toBe('channel-101');
      expect(stompMock.isListening('/topic/channels/channel-101')).toBe(true);
      expect(stompMock.isListening(CHAT_FEEDBACK_DESTINATION)).toBe(true);
    });
  });

  describe('Optimistic Message Sending & STOMP Dispatch', () => {
    it('appends optimistic message with SENDING status and unique clientMessageId', () => {
      service.initializeChannel('channel-101');

      const correlationId = service.sendMessage('user-99', 'Hola a todos');

      expect(correlationId).toBeDefined();
      expect(typeof correlationId).toBe('string');

      const messages = service.messages();
      expect(messages.length).toBe(1);

      const msg = messages[0];
      expect(msg.clientMessageId).toBe(correlationId);
      expect(msg.text).toBe('Hola a todos');
      expect(msg.status).toBe('SENDING');
      expect(msg.from).toBe('me');
      expect(msg.channelId).toBe('channel-101');
      expect(msg.authorId).toBe('user-99');
      expect(service.pendingCount()).toBe(1);

      // Verify STOMP frame dispatched
      expect(stompMock.sentMessages.length).toBe(1);
      const dispatched = stompMock.sentMessages[0];
      expect(dispatched.destination).toBe('/app/channels/channel-101/send');

      const payload = dispatched.payload as SendStompChatMessagePayload;
      expect(payload.clientMessageId).toBe(correlationId);
      expect(payload.content).toBe('Hola a todos');
      expect(payload).not.toHaveProperty('authorId');
      expect(payload).not.toHaveProperty('client_message_id');
      expect(payload).not.toHaveProperty('mentions');
    });

    it('sends the people a message mentions and sends them again on a retry (HU3/16)', () => {
      service.initializeChannel('channel-101');

      const correlationId = service.sendMessage('user-99', '@Bruno Pérez mirá', ['u-bruno']);
      service.retryMessage(correlationId);

      const [first, retried] = stompMock.sentMessages.map(
        sent => sent.payload as SendStompChatMessagePayload,
      );
      expect(first.mentions).toEqual(['u-bruno']);
      expect(retried.mentions).toEqual(['u-bruno']);
    });

    it('throws error when attempting to send without active channel', () => {
      expect(() => service.sendMessage('user-1', 'Test')).toThrow(
        'Cannot send message: No active channel initialized.',
      );
    });

    it('throws error when message body is empty', () => {
      service.initializeChannel('channel-101');
      expect(() => service.sendMessage('user-1', '   ')).toThrow('Cannot send empty message.');
    });
  });

  describe('Correlation of Blocked Feedback (HU 4/4)', () => {
    it('correlates incoming MessageBlockedFeedbackDto and transitions optimistic message to BLOCKED', () => {
      service.initializeChannel('channel-101');
      const correlationId = service.sendMessage('user-99', 'Texto inapropiado');

      expect(service.messages()[0].status).toBe('SENDING');

      // Incoming feedback event matching client_message_id
      const feedbackDto: MessageBlockedFeedback = {
        messageId: 'backend-msg-555',
        channelId: 'channel-101',
        clientMessageId: correlationId,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Tu mensaje no pudo ser entregado por las políticas de convivencia.',
        timestamp: '2026-10-08T12:00:00Z',
      };

      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, feedbackDto);

      const messages = service.messages();
      expect(messages.length).toBe(1);

      const blockedMsg = messages[0];
      expect(blockedMsg.id).toBe('backend-msg-555');
      expect(blockedMsg.status).toBe('BLOCKED');
      expect(blockedMsg.displayMessage).toBe(
        'Tu mensaje no pudo ser entregado por las políticas de convivencia.',
      );
      expect(blockedMsg.blockedAt).toBe('2026-10-08T12:00:00Z');
      expect(blockedMsg.clientMessageId).toBe(correlationId);

      // Verify computed properties
      expect(service.hasBlockedMessages()).toBe(true);
      expect(service.blockedMessages().length).toBe(1);
      expect(service.pendingCount()).toBe(0);

      // Verify banner signal
      expect(service.latestBlockedFeedback()).toEqual({
        messageId: 'backend-msg-555',
        channelId: 'channel-101',
        clientMessageId: correlationId,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Tu mensaje no pudo ser entregado por las políticas de convivencia.',
        timestamp: '2026-10-08T12:00:00Z',
      });
    });

    it('gracefully handles unmatched feedback without mutating other messages', () => {
      service.initializeChannel('channel-101');
      service.sendMessage('user-99', 'Mensaje válido');

      const unmatchedDto: MessageBlockedFeedback = {
        messageId: 'backend-msg-999',
        clientMessageId: 'unmatched-uuid-888',
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Mensaje no entregado.',
        timestamp: '2026-10-08T12:05:00Z',
      };

      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, unmatchedDto);

      // Original message should remain SENDING
      expect(service.messages()[0].status).toBe('SENDING');
      expect(service.hasBlockedMessages()).toBe(false);
      expect(service.latestBlockedFeedback()).toBeNull();
    });

    it('falls back to matching message_id if client_message_id is not provided', () => {
      service.initializeChannel('channel-101');
      const correlationId = service.sendMessage('user-99', 'Mensaje sospechoso');

      const fallbackDto: MessageBlockedFeedback = {
        messageId: correlationId,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Tu mensaje fue retenido.',
        timestamp: '2026-10-08T12:10:00Z',
      };

      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, fallbackDto);

      expect(service.messages()[0].status).toBe('BLOCKED');
      expect(service.messages()[0].displayMessage).toBe('Tu mensaje fue retenido.');
    });
  });

  describe('Author Remediation Actions (Retry, Edit, Discard)', () => {
    it('retries a blocked message by generating a new clientMessageId and resending over STOMP', () => {
      service.initializeChannel('channel-101');
      const initialId = service.sendMessage('user-99', 'Texto bloqueado');

      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, {
        messageId: 'msg-1',
        clientMessageId: initialId,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Bloqueado por convivencia.',
        timestamp: '2026-10-08T12:00:00Z',
      });

      expect(service.messages()[0].status).toBe('BLOCKED');

      // User retries
      const newCorrelationId = service.retryMessage(initialId);

      expect(newCorrelationId).toBeDefined();
      expect(newCorrelationId).not.toBe(initialId);

      const retriedMsg = service.messages()[0];
      expect(retriedMsg.status).toBe('SENDING');
      expect(retriedMsg.clientMessageId).toBe(newCorrelationId);
      expect(retriedMsg.displayMessage).toBeUndefined();
      expect(retriedMsg.moderationStatus).toBeUndefined();
      expect(retriedMsg.conductBlock).toBeUndefined();

      // Verify second STOMP dispatch
      expect(stompMock.sentMessages.length).toBe(2);
      const retryDispatch = stompMock.sentMessages[1].payload as SendStompChatMessagePayload;
      expect(stompMock.sentMessages[1].destination).toBe('/app/channels/channel-101/send');
      expect(retryDispatch.clientMessageId).toBe(newCorrelationId);
      expect(retryDispatch.content).toBe('Texto bloqueado');
    });

    it('retryMessage returns null and does not mutate when the id is unknown', () => {
      service.initializeChannel('channel-101');
      service.sendMessage('user-99', 'Texto');

      const result = service.retryMessage('unknown-uuid');

      expect(result).toBeNull();
      expect(service.messages().length).toBe(1);
      expect(stompMock.sentMessages.length).toBe(1);
    });

    it('edits a blocked message body, resets status to SENDING, and re-dispatches', () => {
      service.initializeChannel('channel-101');
      const initialId = service.sendMessage('user-99', 'Texto con error');

      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, {
        messageId: 'msg-1',
        clientMessageId: initialId,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Bloqueado.',
        timestamp: '2026-10-08T12:00:00Z',
      });

      const newId = service.editMessage(initialId, 'Texto corregido y educado');

      expect(newId).toBeDefined();
      const editedMsg = service.messages()[0];
      expect(editedMsg.text).toBe('Texto corregido y educado');
      expect(editedMsg.status).toBe('SENDING');
      expect(editedMsg.clientMessageId).toBe(newId);
      expect(editedMsg.moderationStatus).toBeUndefined();
      expect(editedMsg.conductBlock).toBeUndefined();

      expect(stompMock.sentMessages.length).toBe(2);
      const editDispatch = stompMock.sentMessages[1].payload as SendStompChatMessagePayload;
      expect(editDispatch.content).toBe('Texto corregido y educado');
    });

    it('editMessage returns null when the id is not found', () => {
      service.initializeChannel('channel-101');

      const result = service.editMessage('unknown-uuid', 'Texto nuevo');

      expect(result).toBeNull();
      expect(service.messages().length).toBe(0);
    });

    it('editMessage returns null and does not resend when the new text is empty', () => {
      service.initializeChannel('channel-101');
      const id = service.sendMessage('user-99', 'Original');

      const result = service.editMessage(id, '   ');

      expect(result).toBeNull();
      expect(service.messages()[0].text).toBe('Original');
      expect(stompMock.sentMessages.length).toBe(1);
    });

    it('discards a blocked message removing it from the local messages list', () => {
      service.initializeChannel('channel-101');
      const initialId = service.sendMessage('user-99', 'Texto a descartar');

      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, {
        messageId: 'msg-1',
        clientMessageId: initialId,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Bloqueado.',
        timestamp: '2026-10-08T12:00:00Z',
      });

      expect(service.messages().length).toBe(1);
      expect(service.latestBlockedFeedback()).not.toBeNull();

      service.discardMessage(initialId);

      expect(service.messages().length).toBe(0);
      expect(service.latestBlockedFeedback()).toBeNull();
      expect(service.hasBlockedMessages()).toBe(false);
    });

    it('clearBlockedNotice clears the banner without removing the blocked message', () => {
      service.initializeChannel('channel-101');
      const id = service.sendMessage('user-99', 'Texto bloqueado');

      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, {
        messageId: 'msg-1',
        clientMessageId: id,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Bloqueado.',
        timestamp: '2026-10-08T12:00:00Z',
      });

      expect(service.latestBlockedFeedback()).not.toBeNull();

      service.clearBlockedNotice();

      expect(service.latestBlockedFeedback()).toBeNull();
      expect(service.messages().length).toBe(1);
      expect(service.messages()[0].status).toBe('BLOCKED');
    });

    it('discardMessage is a no-op when the id does not match any message', () => {
      service.initializeChannel('channel-101');
      service.sendMessage('user-99', 'Texto');

      service.discardMessage('unknown-uuid');

      expect(service.messages().length).toBe(1);
    });
  });

  describe('Delivery Confirmation & Public Broadcasts', () => {
    it('marks a pending message DELIVERED when matching public broadcast arrives', () => {
      service.initializeChannel('channel-101');
      const myId = service.sendMessage('user-99', 'Mensaje exitoso');

      expect(service.messages()[0].status).toBe('SENDING');

      // Public broadcast arrives reflecting the sent message
      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'server-id-1',
        channelId: 'channel-101',
        authorId: 'user-99',
        body: 'Mensaje exitoso',
        createdAt: '2026-10-08T12:00:00Z',
      });

      expect(service.messages()[0].status).toBe('DELIVERED');
      expect(service.messages()[0].id).toBe('server-id-1');
      expect(service.messages()[0].clientMessageId).toBe(myId);
    });

    it('appends incoming message from other authors as DELIVERED with from: them', () => {
      service.initializeChannel('channel-101');

      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'server-id-2',
        channelId: 'channel-101',
        authorId: 'other-user',
        body: 'Hola compañero',
        createdAt: '2026-10-08T12:00:00Z',
      });

      const messages = service.messages();
      expect(messages.length).toBe(1);
      expect(messages[0].from).toBe('them');
      expect(messages[0].authorId).toBe('other-user');
      expect(messages[0].text).toBe('Hola compañero');
      expect(messages[0].status).toBe('DELIVERED');
    });
  });

  describe('Order of the chat list', () => {
    it('moves the room to the top for a message of the person and of anyone else', () => {
      const recency = new ChatRecencyService();
      const injector = Injector.create({
        providers: [
          ChatChannelStateService,
          { provide: ChatStompService, useValue: stompMock },
          { provide: DestroyRef, useValue: { onDestroy: vi.fn() } },
          { provide: ChatRecencyService, useValue: recency },
        ],
      });
      const state = injector.get(ChatChannelStateService);
      state.initializeChannel('channel-101');
      state.sendMessage('user-99', 'Mio');

      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'server-1',
        channelId: 'channel-101',
        authorId: 'user-99',
        body: 'Mio',
        createdAt: '2026-11-06T12:00:00Z',
      });
      expect(recency.latest().get('channel-101')).toBe('2026-11-06T12:00:00Z');

      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'server-2',
        channelId: 'channel-101',
        authorId: 'other-user',
        body: 'Respuesta',
        createdAt: '2026-11-06T12:05:00Z',
      });
      expect(recency.latest().get('channel-101')).toBe('2026-11-06T12:05:00Z');
    });
  });

  describe('Replies (HU3/22)', () => {
    const PARENT_ID = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';

    function seedParent(): void {
      service.initializeChannel('channel-101');
      service.seedDelivered(
        [
          {
            id: PARENT_ID,
            authorId: 'ana',
            authorRole: 'STUDENT',
            content: 'prueba',
            createdAt: '2026-10-19T12:00:00Z',
          },
        ],
        'user-99',
      );
    }

    const QUOTE = {
      messageId: PARENT_ID,
      type: 'QUOTE',
      authorId: 'ana',
      content: 'prueba',
      available: true,
    } as const;

    it('starts a reply to a delivered message that has a server id', () => {
      seedParent();

      service.startReply(PARENT_ID);

      expect(service.replyTarget()?.id).toBe(PARENT_ID);
    });

    it('does not start a reply to a message the server has not stored', () => {
      service.initializeChannel('channel-101');
      const localId = service.sendMessage('user-99', 'todavia sin guardar');

      service.startReply(localId);

      expect(service.replyTarget()).toBeNull();
    });

    it('does not start a reply to a message that is not in the channel', () => {
      seedParent();

      service.startReply('4f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a31');

      expect(service.replyTarget()).toBeNull();
    });

    it('cancels the reply', () => {
      seedParent();
      service.startReply(PARENT_ID);

      service.cancelReply();

      expect(service.replyTarget()).toBeNull();
    });

    it('sends the reply as a quote of its parent and shows the quote while it is sent', () => {
      seedParent();
      service.startReply(PARENT_ID);

      service.sendMessage('user-99', 'probando');

      const payload = stompMock.sentMessages[0].payload as SendStompChatMessagePayload;
      expect(payload.content).toBe('probando');
      expect(payload.parentMessageId).toBe(PARENT_ID);
      expect(payload.replyType).toBe('QUOTE');
      expect(service.messages().at(-1)?.replyTo).toEqual(QUOTE);
    });

    it('answers one message at a time: the reply is over once it is sent', () => {
      seedParent();
      service.startReply(PARENT_ID);
      service.sendMessage('user-99', 'probando');

      service.sendMessage('user-99', 'otro mensaje');

      const second = stompMock.sentMessages[1].payload as SendStompChatMessagePayload;
      expect(second.parentMessageId).toBeUndefined();
      expect(second.replyType).toBeUndefined();
      expect(service.replyTarget()).toBeNull();
    });

    it('sends a plain message when nothing is being answered', () => {
      service.initializeChannel('channel-101');

      service.sendMessage('user-99', 'hola');

      const payload = stompMock.sentMessages[0].payload as SendStompChatMessagePayload;
      expect(Object.keys(payload).sort()).toEqual(['clientMessageId', 'content']);
    });

    it('forgets the reply when the channel changes', () => {
      seedParent();
      service.startReply(PARENT_ID);

      service.initializeChannel('channel-202');

      expect(service.replyTarget()).toBeNull();
    });

    it('keeps the parent when a blocked reply is retried', () => {
      seedParent();
      service.startReply(PARENT_ID);
      const initialId = service.sendMessage('user-99', 'texto bloqueado');
      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, {
        messageId: 'msg-1',
        clientMessageId: initialId,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Bloqueado.',
        timestamp: '2026-10-19T12:00:00Z',
      });

      service.retryMessage(initialId);

      const retry = stompMock.sentMessages[1].payload as SendStompChatMessagePayload;
      expect(retry.parentMessageId).toBe(PARENT_ID);
      expect(retry.replyType).toBe('QUOTE');
    });

    it('keeps the parent when an edited blocked reply is sent again', () => {
      seedParent();
      service.startReply(PARENT_ID);
      const initialId = service.sendMessage('user-99', 'texto con error');
      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, {
        messageId: 'msg-1',
        clientMessageId: initialId,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Bloqueado.',
        timestamp: '2026-10-19T12:00:00Z',
      });

      service.editMessage(initialId, 'texto corregido');

      const resent = stompMock.sentMessages[1].payload as SendStompChatMessagePayload;
      expect(resent.parentMessageId).toBe(PARENT_ID);
    });

    it('reads the quote of a line of the history', () => {
      service.initializeChannel('channel-101');

      service.seedDelivered(
        [
          {
            id: '5f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a32',
            authorId: 'user-99',
            authorRole: 'STUDENT',
            content: 'probando',
            createdAt: '2026-10-19T12:01:00Z',
            replyTo: QUOTE,
          },
        ],
        'user-99',
      );

      expect(service.messages()[0].replyTo).toEqual(QUOTE);
    });

    it('reads the quote of a message that arrives live', () => {
      service.initializeChannel('channel-101');

      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'server-id-3',
        channelId: 'channel-101',
        authorId: 'other-user',
        body: 'probando',
        createdAt: '2026-10-19T12:01:00Z',
        replyTo: QUOTE,
      });

      expect(service.messages()[0].replyTo).toEqual(QUOTE);
    });

    it('takes the quote the server confirms when my own reply is delivered', () => {
      seedParent();
      service.startReply(PARENT_ID);
      service.sendMessage('user-99', 'probando');

      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'server-id-4',
        channelId: 'channel-101',
        authorId: 'user-99',
        body: 'probando',
        createdAt: '2026-10-19T12:01:00Z',
        replyTo: { ...QUOTE, content: 'prueba (editada)' },
      });

      const mine = service.messages().at(-1);
      expect(mine?.status).toBe('DELIVERED');
      expect(mine?.replyTo?.content).toBe('prueba (editada)');
    });
  });

  describe('Asynchronous Moderation Review (F1 & F2)', () => {
    it('marks a SENDING message as PENDING_REVIEW and tracks pendingReviewCount', () => {
      service.initializeChannel('channel-101');
      const correlationId = service.sendMessage('user-99', 'Texto para revisión');

      expect(service.pendingCount()).toBe(1);
      expect(service.pendingReviewCount()).toBe(0);

      const updated = service.markPendingReview(correlationId);
      expect(updated).toBe(true);

      const msg = service.messages()[0];
      expect(msg.status).toBe('PENDING_REVIEW');
      expect(msg.moderationStatus).toBe('PENDING_REVIEW');
      expect(msg.isPendingLocal).toBe(true);
      expect(service.pendingCount()).toBe(0);
      expect(service.pendingReviewCount()).toBe(1);
    });

    it('resolves PENDING_REVIEW to DELIVERED when approved broadcast arrives', () => {
      service.initializeChannel('channel-101');
      const correlationId = service.sendMessage('user-99', 'Texto aprobado');
      service.markPendingReview(correlationId);

      expect(service.messages()[0].status).toBe('PENDING_REVIEW');

      // Deferred live broadcast arrives on public topic
      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'resolved-msg-1',
        channelId: 'channel-101',
        authorId: 'user-99',
        body: 'Texto aprobado',
        createdAt: '2026-10-08T12:05:00Z',
      });

      const resolved = service.messages()[0];
      expect(resolved.status).toBe('DELIVERED');
      expect(resolved.moderationStatus).toBe('ALLOWED');
      expect(resolved.isPendingLocal).toBe(false);
      expect(resolved.id).toBe('resolved-msg-1');
      expect(service.pendingReviewCount()).toBe(0);
    });

    it('resolves PENDING_REVIEW to BLOCKED when private feedback arrives', () => {
      service.initializeChannel('channel-101');
      const correlationId = service.sendMessage('user-99', 'Texto infractor diferido');
      service.markPendingReview(correlationId);

      // Private feedback arrives on /user/queue/chat-feedback
      stompMock.emitToDestination('/user/queue/chat-feedback', {
        messageId: 'blocked-msg-1',
        channelId: 'channel-101',
        clientMessageId: correlationId,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'El mensaje no fue enviado porque incumple las normas.',
        timestamp: '2026-10-08T12:10:00Z',
      });

      const blocked = service.messages()[0];
      expect(blocked.status).toBe('BLOCKED');
      expect(blocked.moderationStatus).toBe('BLOCKED');
      expect(blocked.isPendingLocal).toBe(false);
      expect(blocked.id).toBe('blocked-msg-1');
      expect(blocked.displayMessage).toBe('El mensaje no fue enviado porque incumple las normas.');
      expect(service.pendingReviewCount()).toBe(0);
    });

    it('mutates delivered message to BLOCKED upon receiving MESSAGE_MODERATED on channel topic', () => {
      service.initializeChannel('channel-101');

      // Seed a delivered message from another user in the room
      service.seedDelivered(
        [
          {
            id: 'msg-reported-123',
            authorId: 'user-offender',
            authorRole: 'STUDENT',
            content: 'Mensaje que bypasseó el filtro',
            createdAt: '2026-10-19T14:00:00Z',
          },
        ],
        'viewer-1',
      );

      expect(service.messages()[0].status).toBe('DELIVERED');

      // Real-time moderation broadcast arrives on /topic/channels/channel-101
      stompMock.emitToDestination('/topic/channels/channel-101', {
        eventType: 'MESSAGE_MODERATED',
        messageId: 'msg-reported-123',
        channelId: 'channel-101',
        deliveryStatus: 'BLOCKED',
        moderationStatus: 'BLOCKED',
        displayMessage: 'Este mensaje fue eliminado por moderación.',
        timestamp: '2026-10-19T14:30:00Z',
      });

      const updated = service.messages()[0];
      expect(updated.status).toBe('BLOCKED');
      expect(updated.moderationStatus).toBe('BLOCKED');
      expect(updated.displayMessage).toBe('Este mensaje fue eliminado por moderación.');
      expect(updated.blockedAt).toBe('2026-10-19T14:30:00Z');
    });

    describe('Reported messages (report flow)', () => {
      const line = (id: string, extra: Record<string, unknown> = {}) => ({
        id,
        authorId: 'user-offender',
        authorRole: 'STUDENT',
        content: 'texto original',
        createdAt: '2026-10-19T14:00:00Z',
        ...extra,
      });

      beforeEach(() => service.initializeChannel('channel-101'));

      it('keeps a reported line in review after a reload, marked as reported and not reportable again', () => {
        service.seedDelivered(
          [line('m1', { moderation: 'PENDING', reported: true, content: 'Mensaje en revisión' })],
          'viewer-1',
        );

        const message = service.messages()[0];
        expect(message.status).toBe('DELIVERED');
        expect(message.moderationStatus).toBe('PENDING_REVIEW');
        expect(message.text).toBe('Mensaje en revisión');
        expect(service.reportedMessageIds().has('m1')).toBe(true);
        expect(service.clearedReportIds().has('m1')).toBe(false);
      });

      it('shows a line the verdict took down as removed for conduct after a reload', () => {
        service.seedDelivered(
          [line('m2', { moderation: 'BLOCKED', reported: true, content: 'Mensaje eliminado' })],
          'viewer-1',
        );

        const message = service.messages()[0];
        expect(message.status).toBe('BLOCKED');
        expect(message.moderationStatus).toBe('BLOCKED');
        expect(message.conductBlock).toBe(true);
        expect(service.reportedMessageIds().has('m2')).toBe(true);
      });

      it('gives a reported line the moderation let stand its reviewed mark after a reload', () => {
        service.seedDelivered([line('m3', { reported: true })], 'viewer-1');

        expect(service.messages()[0].status).toBe('DELIVERED');
        expect(service.reportedMessageIds().has('m3')).toBe(true);
        expect(service.clearedReportIds().has('m3')).toBe(true);
      });

      it('shows the review of a line someone else reported without marking it as the viewer report', () => {
        service.seedDelivered(
          [line('m4', { moderation: 'PENDING', content: 'Mensaje en revisión' })],
          'viewer-1',
        );

        expect(service.messages()[0].moderationStatus).toBe('PENDING_REVIEW');
        expect(service.reportedMessageIds().has('m4')).toBe(false);
      });

      it('puts a line in review, not removed, when the in-review event arrives', () => {
        service.seedDelivered([line('m5')], 'viewer-1');

        stompMock.emitToDestination('/topic/channels/channel-101', {
          eventType: 'MESSAGE_MODERATED',
          messageId: 'm5',
          channelId: 'channel-101',
          deliveryStatus: 'PENDING',
          moderationStatus: 'PENDING',
          displayMessage: 'Mensaje en revisión',
          timestamp: '2026-10-19T14:30:00Z',
        });

        const message = service.messages()[0];
        expect(message.status).toBe('DELIVERED');
        expect(message.moderationStatus).toBe('PENDING_REVIEW');
        expect(message.conductBlock).toBeUndefined();
        expect(message.text).toBe('Mensaje en revisión');
      });

      it('gives the original text back and the reviewed mark when the verdict clears the line', () => {
        service.seedDelivered([line('m6')], 'viewer-1');
        service.markReported('m6');
        stompMock.emitToDestination('/topic/channels/channel-101', {
          eventType: 'MESSAGE_MODERATED',
          messageId: 'm6',
          channelId: 'channel-101',
          deliveryStatus: 'PENDING',
          moderationStatus: 'PENDING',
          displayMessage: 'Mensaje en revisión',
          timestamp: '2026-10-19T14:30:00Z',
        });

        stompMock.emitToDestination('/topic/channels/channel-101', {
          eventType: 'MESSAGE_MODERATED',
          messageId: 'm6',
          channelId: 'channel-101',
          deliveryStatus: 'DELIVERED',
          moderationStatus: 'ALLOWED',
          displayMessage: 'texto original',
          timestamp: '2026-10-19T14:31:00Z',
        });

        const message = service.messages()[0];
        expect(message.status).toBe('DELIVERED');
        expect(message.moderationStatus).toBe('ALLOWED');
        expect(message.text).toBe('texto original');
        expect(service.clearedReportIds().has('m6')).toBe(true);
      });
    });

    it('returns false without mutating messages when handleMessageModeratedEvent receives null or non-existent messageId', () => {
      service.initializeChannel('channel-101');
      service.seedDelivered(
        [
          {
            id: 'msg-existing-1',
            authorId: 'user-1',
            authorRole: 'STUDENT',
            content: 'Mensaje normal',
            createdAt: '2026-10-19T14:00:00Z',
          },
        ],
        'viewer-1',
      );

      const initialMessages = service.messages();

      // Null event
      expect(service.handleMessageModeratedEvent(null)).toBe(false);
      expect(service.messages()).toBe(initialMessages);

      // Event with missing messageId
      expect(
        service.handleMessageModeratedEvent({
          messageId: '',
        } as unknown as ChatMessageModeratedEvent),
      ).toBe(false);
      expect(service.messages()).toBe(initialMessages);

      // Event with non-existent messageId
      const nonExistentResult = service.handleMessageModeratedEvent({
        eventType: 'MESSAGE_MODERATED',
        messageId: 'msg-non-existent-999',
        channelId: 'channel-101',
        deliveryStatus: 'BLOCKED',
        moderationStatus: 'BLOCKED',
        displayMessage: 'Blocked',
        timestamp: '2026-10-19T14:35:00Z',
      });
      expect(nonExistentResult).toBe(false);
      expect(service.messages()).toBe(initialMessages);
      expect(service.messages()[0].status).toBe('DELIVERED');
    });

    it('markPendingReview returns false without mutating a BLOCKED message', () => {
      service.initializeChannel('channel-101');
      const id = service.sendMessage('user-99', 'Texto bloqueado');
      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, {
        messageId: 'msg-1',
        clientMessageId: id,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Bloqueado.',
        timestamp: '2026-10-08T12:00:00Z',
      });

      const result = service.markPendingReview(id);

      expect(result).toBe(false);
      expect(service.messages()[0].status).toBe('BLOCKED');
    });

    it('markReportDenied blocks a delivered message with conductBlock:true', () => {
      service.initializeChannel('channel-101');
      service.seedDelivered(
        [
          {
            id: 'msg-reported-456',
            authorId: 'user-offender',
            authorRole: 'STUDENT',
            content: 'Mensaje reportado y bloqueado',
            createdAt: '2026-10-19T14:00:00Z',
          },
        ],
        'viewer-1',
      );

      service.markReportDenied('msg-reported-456');

      const msg = service.messages()[0];
      expect(msg.status).toBe('BLOCKED');
      expect(msg.moderationStatus).toBe('BLOCKED');
      expect(msg.conductBlock).toBe(true);
    });
  });

  describe('Publishing a blocked message after moderation releases it', () => {
    function blockMessage(): void {
      service.initializeChannel('channel-101');
      const correlationId = service.sendMessage('user-99', 'Texto bloqueado');
      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, {
        messageId: 'blocked-msg-1',
        channelId: 'channel-101',
        clientMessageId: correlationId,
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Tu mensaje no fue enviado.',
        timestamp: '2026-10-08T12:10:00Z',
      });
    }

    function broadcast(extra: { body?: string; authorId?: string }): void {
      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'blocked-msg-1',
        channelId: 'channel-101',
        authorId: 'user-99',
        body: 'Texto liberado por el docente',
        createdAt: '2026-10-08T12:20:00Z',
        ...extra,
      });
    }

    it('publishes the text the server released', () => {
      blockMessage();

      broadcast({});

      const message = service.messages()[0];
      expect(message.status).toBe('DELIVERED');
      expect(message.moderationStatus).toBe('ALLOWED');
      expect(message.text).toBe('Texto liberado por el docente');
    });

    it('keeps the block when the broadcast carries no text', () => {
      blockMessage();

      broadcast({ body: '' });

      const message = service.messages()[0];
      expect(message.status).toBe('BLOCKED');
      expect(message.text).toBe('Texto bloqueado');
    });

    it('keeps the block when the broadcast comes from another author', () => {
      blockMessage();

      broadcast({ authorId: 'user-7' });

      expect(service.messages()[0].status).toBe('BLOCKED');
    });
  });

  describe('Messages delivered by a teacher broadcast', () => {
    beforeEach(() => service.initializeChannel('channel-101'));

    const live = (extra: Record<string, unknown> = {}): void =>
      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'm-1',
        channelId: 'channel-101',
        authorId: 'teacher-1',
        body: 'Aviso para todos',
        createdAt: '2026-10-22T12:00:00Z',
        ...extra,
      });

    it('marks the live line a broadcast delivered', () => {
      live({ broadcast: true });

      expect(service.messages()[0].broadcast).toBe(true);
    });

    it('leaves a live line typed in the room unmarked', () => {
      live({ broadcast: false });

      expect(service.messages()[0].broadcast).toBeUndefined();
    });

    it('marks the broadcast lines of the history and only those', () => {
      service.seedDelivered(
        [
          {
            id: 'b-1',
            authorId: 'teacher-1',
            authorRole: 'PROFESSOR',
            content: 'Aviso',
            createdAt: '2026-10-22T12:00:00Z',
            broadcast: true,
          },
          {
            id: 'b-2',
            authorId: 'teacher-1',
            authorRole: 'PROFESSOR',
            content: 'Hola',
            createdAt: '2026-10-22T12:01:00Z',
          },
        ],
        'user-99',
      );

      expect(service.messages().map(message => message.broadcast)).toEqual([undefined, true]);
    });
  });

  describe('Old messages of the course @agente', () => {
    beforeEach(() => service.initializeChannel('channel-101'));

    it('marks a live agent line with its sources', () => {
      stompMock.emitToDestination('/topic/channels/channel-101', {
        messageId: 'agent-1',
        channelId: 'channel-101',
        authorId: 'llm-service',
        authorType: 'AGENT',
        body: 'Una pila es LIFO.',
        createdAt: '2026-10-22T12:00:00Z',
        citations: [{ documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'LIFO' }],
      });

      const answer = service.messages()[0];
      expect(answer.agent).toBe(true);
      expect(answer.citations).toEqual([
        { documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'LIFO' },
      ]);
    });

    it('ignores the old agent states of the feedback queue', () => {
      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, {
        eventType: 'AGENT_UNAVAILABLE',
        requestId: 'r-1',
        reason: 'FAILED',
      });

      expect(service.messages()).toEqual([]);
      expect(service.latestBlockedFeedback()).toBeNull();
    });

    it('still handles a blocked message that carries another event type', () => {
      const blocked = vi.spyOn(service, 'handleBlockedFeedback');
      const feedback = {
        eventType: 'MESSAGE_BLOCKED',
        deliveryStatus: 'BLOCKED',
        clientMessageId: 'local-1',
      };
      stompMock.emitToDestination(CHAT_FEEDBACK_DESTINATION, feedback);

      expect(blocked).toHaveBeenCalledWith(feedback);
    });

    it('marks the agent lines of the history', () => {
      service.seedDelivered(
        [
          {
            id: 'agent-1',
            authorId: 'llm-service',
            authorRole: 'AGENT',
            authorType: 'AGENT',
            content: 'Una pila es LIFO.',
            createdAt: '2026-10-22T12:00:00Z',
            citations: [{ documentName: 'apunte.pdf', excerpt: 'LIFO' }],
          },
        ],
        'user-99',
      );

      expect(service.messages()[0].agent).toBe(true);
      expect(service.messages()[0].citations).toEqual([
        { documentName: 'apunte.pdf', excerpt: 'LIFO' },
      ]);
    });
  });

  describe('Report tracking (markReported, markReportCleared)', () => {
    it('adds a message id to reportedMessageIds', () => {
      service.initializeChannel('channel-101');

      service.markReported('msg-abc');

      expect(service.reportedMessageIds().has('msg-abc')).toBe(true);
    });

    it('markReportCleared adds to both reported and cleared sets', () => {
      service.initializeChannel('channel-101');

      service.markReportCleared('msg-abc');

      expect(service.reportedMessageIds().has('msg-abc')).toBe(true);
      expect(service.clearedReportIds().has('msg-abc')).toBe(true);
    });

    it('leaves reportedMessageIds empty when no message has been reported', () => {
      service.initializeChannel('channel-101');

      expect(service.reportedMessageIds().size).toBe(0);
      expect(service.clearedReportIds().size).toBe(0);
    });
  });
});

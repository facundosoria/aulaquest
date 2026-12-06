import '@angular/compiler';
import { Injector } from '@angular/core';
import { Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import {
  BroadcastCreated,
  BroadcastPageOf,
  BroadcastMessageResult,
  BroadcastMessageSummary,
  BroadcastSummary,
} from './chat.models';
import { ChatDifusionHistoryService } from './chat-difusion-history.service';
import { ChatService } from './chat.service';

const summary = (id: string, body = 'Hola'): BroadcastMessageSummary => ({
  messageId: id,
  body,
  sentAt: '2026-10-25T10:00:00Z',
  recipientCount: 2,
  sentCount: 2,
  failedCount: 0,
});

const campaign = (id: string, messageCount = 1): BroadcastSummary => ({
  broadcastId: id,
  name: `Aviso ${id}`,
  createdAt: '2026-10-25T09:00:00Z',
  recipientCount: 2,
  courseNames: ['Programación IV'],
  messageCount,
  lastMessage: summary(`${id}-m1`),
});

const result = (id: string, failed = 0): BroadcastMessageResult => ({
  ...summary(id, 'Segundo aviso'),
  sentCount: 2 - failed,
  failedCount: failed,
  recipients: [
    {
      userId: 'u1',
      courseId: 'c1',
      channelId: 'ch1',
      messageId: 'pm1',
      status: 'SENT',
      error: null,
    },
    {
      userId: 'u2',
      courseId: 'c1',
      channelId: null,
      messageId: null,
      status: failed ? 'FAILED' : 'SENT',
      error: null,
    },
  ],
});

describe('ChatDifusionHistoryService', () => {
  let chat: Record<string, ReturnType<typeof vi.fn>>;
  let service: ChatDifusionHistoryService;

  beforeEach(() => {
    chat = {
      broadcasts: vi.fn(() =>
        of({
          content: [campaign('b1'), campaign('b2')],
          page: 0,
          size: 20,
          totalElements: 2,
          totalPages: 1,
        }),
      ),
      broadcastDetail: vi.fn(() =>
        of({
          broadcastId: 'b2',
          name: 'Aviso b2',
          createdAt: '2026-10-25T09:00:00Z',
          recipientCount: 2,
          courseNames: ['Programación IV'],
          messageCount: 7,
          recipients: [
            { userId: 'u1', courseId: 'c1' },
            { userId: 'u2', courseId: 'c1' },
          ],
        }),
      ),
      broadcastMessages: vi.fn((_id: string, page: number) =>
        of({
          content: [summary(`p${page}-a`), summary(`p${page}-b`)],
          page,
          size: 5,
          totalElements: 7,
          totalPages: 2,
        }),
      ),
      createBroadcast: vi.fn(),
      appendBroadcastMessage: vi.fn(),
      deleteBroadcast: vi.fn(),
    };
    service = Injector.create({
      providers: [ChatDifusionHistoryService, { provide: ChatService, useValue: chat }],
    }).get(ChatDifusionHistoryService);
  });

  it('reads the history from the server', () => {
    service.load();
    expect(service.status()).toBe('ready');
    expect(service.items().map(item => item.broadcastId)).toEqual(['b1', 'b2']);
  });

  it('marks the history as failed when it cannot be read', () => {
    chat['broadcasts'].mockReturnValue(throwError(() => new Error('down')));
    service.load();
    expect(service.status()).toBe('error');
  });

  it('opens a campaign with its audience and its newest messages', () => {
    service.open('b2');
    const thread = service.thread();
    expect(thread?.recipients).toHaveLength(2);
    expect(thread?.messages.map(message => message.messageId)).toEqual(['p0-a', 'p0-b']);
    expect(thread?.totalPages).toBe(2);
    service.showPage(1);
    expect(service.thread()?.page).toBe(1);
    expect(chat['broadcastMessages']).toHaveBeenLastCalledWith('b2', 1);
  });

  it('drops the read of another page when the person goes back to the one on screen', () => {
    service.open('b2');
    const pending = new Subject<BroadcastPageOf<BroadcastMessageSummary>>();
    chat['broadcastMessages'].mockReturnValueOnce(pending);
    service.showPage(1);
    expect(service.threadLoading()).toBe(true);

    service.showPage(0);
    expect(service.threadLoading()).toBe(false);
    pending.next({ content: [summary('p1-a')], page: 1, size: 5, totalElements: 7, totalPages: 2 });

    expect(service.thread()?.page).toBe(0);
    expect(service.thread()?.messages.map(message => message.messageId)).toEqual(['p0-a', 'p0-b']);
  });

  it('reads again the campaign that failed to open', () => {
    service.open('b1');
    chat['broadcastDetail'].mockReturnValueOnce(throwError(() => new Error('down')));
    service.open('b2');
    expect(service.thread()).toBeNull();
    expect(service.threadFailed()).toBe(true);
    service.retryThread();
    expect(chat['broadcastDetail']).toHaveBeenLastCalledWith('b2');
    expect(service.threadFailed()).toBe(false);
    expect(service.thread()?.broadcastId).toBe('b2');
  });

  it('lists a new campaign only after the server created it', () => {
    service.load();
    const created: BroadcastCreated = {
      broadcastId: 'b3',
      name: 'Nueva',
      createdAt: '2026-10-25T11:00:00Z',
      recipientCount: 2,
      courseNames: ['Programación IV'],
      message: result('m-new'),
    };
    chat['createBroadcast'].mockReturnValue(of(created));
    service.create('Nueva', 'Hola', [{ userId: 'u1', courseId: 'c1' }]).subscribe();
    expect(chat['createBroadcast']).toHaveBeenCalledWith(
      {
        name: 'Nueva',
        body: 'Hola',
        recipients: [{ userId: 'u1', courseId: 'c1' }],
      },
      undefined,
    );
    expect(service.items()[0].broadcastId).toBe('b3');
    expect(service.thread()?.broadcastId).toBe('b3');
  });

  it('continues the open campaign instead of creating another one', () => {
    service.load();
    service.open('b2');
    chat['appendBroadcastMessage'].mockReturnValue(of(result('m-next', 1)));
    service.append('b2', 'Segundo aviso').subscribe();
    expect(chat['appendBroadcastMessage']).toHaveBeenCalledWith('b2', 'Segundo aviso', undefined);
    expect(chat['createBroadcast']).not.toHaveBeenCalled();
    expect(service.items()[0]).toMatchObject({ broadcastId: 'b2', messageCount: 2 });
    expect(service.thread()?.messages[0].messageId).toBe('m-next');
    expect(service.thread()?.messageCount).toBe(8);
    expect(service.lastResult()?.failedCount).toBe(1);
  });

  it('sends the key and does not count the same message twice when it is replayed', () => {
    service.load();
    service.open('b2');
    chat['appendBroadcastMessage'].mockReturnValue(of(result('m-next', 1)));
    service.append('b2', 'Segundo aviso', 'key-1').subscribe();
    expect(chat['appendBroadcastMessage']).toHaveBeenCalledWith('b2', 'Segundo aviso', 'key-1');
    service.append('b2', 'Segundo aviso', 'key-1').subscribe();
    expect(service.thread()?.messageCount).toBe(8);
    expect(
      service.thread()?.messages.filter(message => message.messageId === 'm-next'),
    ).toHaveLength(1);
    expect(service.items()[0]).toMatchObject({ broadcastId: 'b2', messageCount: 2 });
  });

  it('retries the page that failed, not the one on screen', () => {
    service.load();
    service.open('b2');
    chat['broadcastMessages'].mockReturnValueOnce(throwError(() => new Error('down')));
    service.showPage(1);
    expect(service.threadFailed()).toBe(true);
    chat['broadcastMessages'].mockReturnValueOnce(
      of({
        content: [summary('p1-a')],
        page: 1,
        size: 5,
        totalElements: 7,
        totalPages: 2,
      }),
    );
    service.retryThread();
    expect(chat['broadcastMessages']).toHaveBeenLastCalledWith('b2', 1);
    expect(service.thread()?.page).toBe(1);
    expect(service.threadFailed()).toBe(false);
  });

  it('leaves everything as it was when a send fails', () => {
    service.load();
    service.open('b2');
    chat['appendBroadcastMessage'].mockReturnValue(throwError(() => new Error('403')));
    service.append('b2', 'x').subscribe({ error: () => undefined });
    expect(service.items()[1]).toMatchObject({ broadcastId: 'b2', messageCount: 1 });
    expect(service.thread()?.messages[0].messageId).toBe('p0-a');
  });

  it('removes a campaign only after the server deleted it', () => {
    service.load();
    service.open('b2');
    chat['deleteBroadcast'].mockReturnValue(throwError(() => new Error('500')));
    service.remove('b2').subscribe({ error: () => undefined });
    expect(service.items()).toHaveLength(2);
    chat['deleteBroadcast'].mockReturnValue(of(undefined));
    service.remove('b2').subscribe();
    expect(service.items().map(item => item.broadcastId)).toEqual(['b1']);
    expect(service.thread()).toBeNull();
  });
});

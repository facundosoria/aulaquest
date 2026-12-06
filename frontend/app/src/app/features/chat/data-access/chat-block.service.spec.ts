import { HttpContext } from '@angular/common/http';
import { Injector } from '@angular/core';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ChatBlockService } from './chat-block.service';
import { ChatUserBlock } from './chat.models';

const ANA = 'user-ana';
const BRUNO = 'user-bruno';

function blockOf(blockedUserId: string, active = true): ChatUserBlock {
  return { blockedUserId, createdAt: '2026-10-23T12:00:00Z', active };
}

class HttpStub {
  getResult: Observable<unknown> = of([]);
  readonly get = vi.fn((): Observable<unknown> => this.getResult);
  readonly post = vi.fn((): Observable<unknown> => of(blockOf(BRUNO)));
  readonly delete = vi.fn((): Observable<unknown> => of(undefined));
}

describe('ChatBlockService', () => {
  let service: ChatBlockService;
  let http: HttpStub;

  beforeEach(() => {
    http = new HttpStub();
    const injector = Injector.create({
      providers: [ChatBlockService, { provide: HttpGenericService, useValue: http }],
    });
    service = injector.get(ChatBlockService);
  });

  it('reads the active blocks once, quietly, and ignores lifted ones', () => {
    http.getResult = of([blockOf(ANA), blockOf(BRUNO, false)]);

    service.load();
    service.load();

    expect(http.get).toHaveBeenCalledTimes(1);
    const [endpoint, options] = http.get.mock.calls[0] as unknown as [
      string,
      { context: { get: (token: unknown) => unknown } },
    ];
    expect(endpoint).toBe('/notifications/chat/blocks');
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(service.isBlocked(ANA)).toBe(true);
    expect(service.isBlocked(BRUNO)).toBe(false);
  });

  it('reads the list again after a failed first read', () => {
    http.getResult = throwError(() => new Error('nope'));
    service.load();
    http.getResult = of([blockOf(ANA)]);

    service.load();

    expect(http.get).toHaveBeenCalledTimes(2);
    expect(service.isBlocked(ANA)).toBe(true);
  });

  it('blocks with POST /blocks/{userId} and remembers it', () => {
    service.block(BRUNO).subscribe();

    const [url, body, options] = http.post.mock.calls[0] as unknown as [
      string,
      unknown,
      { context: HttpContext },
    ];
    expect(url).toBe('/notifications/chat/blocks/user-bruno');
    expect(body).toEqual({});
    // The conversation reports a failed block itself: no global toast on top.
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(service.isBlocked(BRUNO)).toBe(true);
  });

  it('unblocks with DELETE /blocks/{userId} and forgets it', () => {
    service.block(BRUNO).subscribe();

    service.unblock(BRUNO).subscribe();

    const [url, options] = http.delete.mock.calls[0] as unknown as [
      string,
      { context: HttpContext },
    ];
    expect(url).toBe('/notifications/chat/blocks/user-bruno');
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(service.isBlocked(BRUNO)).toBe(false);
  });

  it('marks the person as pending only while the change is in flight', () => {
    const inFlight = new Subject<unknown>();
    http.post.mockReturnValueOnce(inFlight.asObservable());

    service.block(BRUNO).subscribe();
    expect(service.isPending(BRUNO)).toBe(true);

    inFlight.next(blockOf(BRUNO));
    inFlight.complete();
    expect(service.isPending(BRUNO)).toBe(false);
  });

  it('keeps the person unblocked when the block fails', () => {
    http.post.mockReturnValueOnce(throwError(() => new Error('nope')));

    service.block(BRUNO).subscribe({ error: () => undefined });

    expect(service.isBlocked(BRUNO)).toBe(false);
    expect(service.isPending(BRUNO)).toBe(false);
  });

  it('answers false for an unknown person', () => {
    expect(service.isBlocked(null)).toBe(false);
    expect(service.isPending(undefined)).toBe(false);
  });
});

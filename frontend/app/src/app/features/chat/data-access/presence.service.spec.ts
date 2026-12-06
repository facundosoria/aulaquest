import '@angular/compiler';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import type { TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { PRESENCE_BATCH_LIMIT, PRESENCE_REFRESH_MS } from './presence.logic';
import type { PresenceStatus } from './presence.models';
import { PresenceService } from './presence.service';

const PRESENCE_URL = '/api/notifications/chat/presence';

/** Requests the controller has for the batch presence endpoint. */
function presenceRequests(controller: HttpTestingController): TestRequest[] {
  return controller.match(request => request.url === PRESENCE_URL);
}

/** The `userIds` query parameter of one captured request, split back into ids. */
function requestedIds(request: TestRequest): readonly string[] {
  return (request.request.params.get('userIds') ?? '').split(',').filter(Boolean);
}

describe('PresenceService', () => {
  let service: PresenceService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        // The real interceptor, so the specs prove the snake_case wire is read
        // as camelCase instead of repeating camelCase mocks.
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(PresenceService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    controller.verify();
  });

  // ── The batch endpoint ──────────────────────────────────────────────────────

  describe('presenceOf', () => {
    it('reads a whole list in ONE call, not one call per person', () => {
      service.presenceOf(['a', 'b', 'c']).subscribe();

      const requests = presenceRequests(controller);
      expect(requests).toHaveLength(1);
      expect(requestedIds(requests[0])).toEqual(['a', 'b', 'c']);
      requests[0].flush([]);
    });

    it('polls without the global error toast: a failure only leaves people unknown', () => {
      service.presenceOf(['a']).subscribe();

      const [request] = presenceRequests(controller);
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush([]);
    });

    it('reads the snake_case wire as camelCase', () => {
      let presence: ReadonlyMap<string, PresenceStatus> | undefined;
      service.presenceOf(['u-1']).subscribe(result => (presence = result));

      controller
        .expectOne(request => request.url === PRESENCE_URL)
        .flush([{ user_id: 'u-1', status: 'ONLINE' }]);

      expect(presence?.get('u-1')).toBe('ONLINE');
    });

    it('splits a list longer than 50 into several calls, since 50 is the maximum', () => {
      const ids = Array.from({ length: PRESENCE_BATCH_LIMIT + 2 }, (_, index) => `u-${index}`);
      service.presenceOf(ids).subscribe();

      const requests = presenceRequests(controller);
      expect(requests).toHaveLength(2);
      expect(requestedIds(requests[0])).toHaveLength(PRESENCE_BATCH_LIMIT);
      expect(requestedIds(requests[1])).toHaveLength(2);
      for (const request of requests) {
        request.flush([]);
      }
    });

    it('asks for nothing when there is nobody to ask about', () => {
      let called = false;
      service.presenceOf([]).subscribe(() => (called = true));

      expect(presenceRequests(controller)).toHaveLength(0);
      expect(called).toBe(true);
    });

    it('keeps UNKNOWN as UNKNOWN and never turns it into OFFLINE', () => {
      let presence: ReadonlyMap<string, PresenceStatus> | undefined;
      service.presenceOf(['u-1']).subscribe(result => (presence = result));

      controller
        .expectOne(request => request.url === PRESENCE_URL)
        .flush([{ user_id: 'u-1', status: 'UNKNOWN' }]);

      expect(presence?.get('u-1')).toBe('UNKNOWN');
      expect(presence?.get('u-1')).not.toBe('OFFLINE');
    });

    it('leaves a person the backend omitted unknown, not offline', () => {
      let presence: ReadonlyMap<string, PresenceStatus> | undefined;
      service.presenceOf(['u-1', 'u-2']).subscribe(result => (presence = result));

      controller
        .expectOne(request => request.url === PRESENCE_URL)
        .flush([{ user_id: 'u-1', status: 'ONLINE' }]);

      expect(presence?.has('u-2')).toBe(false);
      expect(service.statusOf('u-2')).toBe('UNKNOWN');
    });

    it('leaves the people of a failed batch unknown, not offline', () => {
      let presence: ReadonlyMap<string, PresenceStatus> | undefined;
      service.presenceOf(['u-1']).subscribe(result => (presence = result));

      controller
        .expectOne(request => request.url === PRESENCE_URL)
        .flush({ detail: 'down' }, { status: 503, statusText: 'Service Unavailable' });

      expect(presence?.size).toBe(0);
      expect(service.statusOf('u-1')).toBe('UNKNOWN');
    });
  });

  // ── The channel count endpoint ──────────────────────────────────────────────

  describe('channelCountOf', () => {
    it('reads an available count', () => {
      let count: unknown;
      service.channelCountOf('ch-1').subscribe(result => (count = result));

      controller
        .expectOne('/api/notifications/chat/channels/ch-1/presence/count')
        .flush({ available: true, online: 5 });

      expect(count).toEqual({ available: true, online: 5 });
    });

    it('reads available:false as unavailable, so no "0 personas" is ever shown', () => {
      let count: unknown;
      service.channelCountOf('ch-1').subscribe(result => (count = result));

      controller
        .expectOne('/api/notifications/chat/channels/ch-1/presence/count')
        .flush({ available: false, online: 0 });

      expect(count).toEqual({ available: false });
    });

    it('reads a failure as unavailable rather than as nobody online', () => {
      let count: unknown;
      service.channelCountOf('ch-1').subscribe(result => (count = result));

      controller
        .expectOne('/api/notifications/chat/channels/ch-1/presence/count')
        .flush({ detail: 'down' }, { status: 503, statusText: 'Service Unavailable' });

      expect(count).toEqual({ available: false });
    });

    it('polls the count without the global error toast', () => {
      service.channelCountOf('ch-1').subscribe();

      const request = controller.expectOne('/api/notifications/chat/channels/ch-1/presence/count');
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush({ available: false });
    });

    it('encodes the channel id into the path', () => {
      service.channelCountOf('ch 1/2').subscribe();

      controller
        .expectOne('/api/notifications/chat/channels/ch%201%2F2/presence/count')
        .flush({ available: false });
    });
  });

  // ── Reading the state ───────────────────────────────────────────────────────

  describe('statusOf / countOf', () => {
    it('reads an unwatched person as UNKNOWN', () => {
      expect(service.statusOf('nobody')).toBe('UNKNOWN');
    });

    it('reads a null person as UNKNOWN', () => {
      expect(service.statusOf(null)).toBe('UNKNOWN');
    });

    it('reads an unwatched channel as unavailable', () => {
      expect(service.countOf('ch-9')).toEqual({ available: false });
    });

    it('reads a null channel as unavailable', () => {
      expect(service.countOf(null)).toEqual({ available: false });
    });
  });

  // ── Watching and polling ────────────────────────────────────────────────────

  describe('watchUsers', () => {
    it('reads the watched people immediately and exposes them as a signal', () => {
      service.watchUsers('panel', ['u-1', 'u-2']);

      const requests = presenceRequests(controller);
      expect(requests).toHaveLength(1);
      requests[0].flush([
        { user_id: 'u-1', status: 'ONLINE' },
        { user_id: 'u-2', status: 'OFFLINE' },
      ]);

      expect(service.presence().get('u-1')).toBe('ONLINE');
      expect(service.statusOf('u-2')).toBe('OFFLINE');
    });

    it('polls the union of every owner in one call per round', () => {
      service.watchUsers('panel', ['u-1']);
      presenceRequests(controller).forEach(request => request.flush([]));

      service.watchUsers('conversation', ['u-2']);
      const requests = presenceRequests(controller);
      expect(requests).toHaveLength(1);
      expect(requestedIds(requests[0])).toEqual(['u-1', 'u-2']);
      requests[0].flush([]);
    });

    it('ignores a reorder of the same people, so a new message fires no round', () => {
      service.watchUsers('panel', ['u-1', 'u-2']);
      presenceRequests(controller).forEach(request => request.flush([]));

      // The panel sorts its rows by unread count, so an incoming message hands
      // the same people back in a different order.
      service.watchUsers('panel', ['u-2', 'u-1']);

      expect(presenceRequests(controller)).toHaveLength(0);
    });

    it('does not let an older round overwrite a newer one', () => {
      service.watchUsers('panel', ['u-1']);
      const first = presenceRequests(controller);
      expect(first).toHaveLength(1);

      // A second round starts while the first is still in flight.
      service.watchUsers('conversation', ['u-2']);
      const second = presenceRequests(controller);
      expect(second).toHaveLength(1);

      // The newer round answers first, then the older one lands.
      second[0].flush([{ user_id: 'u-2', status: 'ONLINE' }]);
      first[0].flush([{ user_id: 'u-1', status: 'ONLINE' }]);

      // The stale answer is dropped, so the person the newer round resolved is
      // not stranded without an indicator.
      expect(service.statusOf('u-2')).toBe('ONLINE');
    });

    it('does not hand out a new state when the round confirms what is on screen', () => {
      vi.useFakeTimers();
      service.watchUsers('panel', ['u-1']);
      presenceRequests(controller).forEach(request =>
        request.flush([{ user_id: 'u-1', status: 'ONLINE' }]),
      );
      const before = service.presence();

      vi.advanceTimersByTime(PRESENCE_REFRESH_MS);
      presenceRequests(controller).forEach(request =>
        request.flush([{ user_id: 'u-1', status: 'ONLINE' }]),
      );

      // Signals compare by reference: an equal-but-new map would re-render the
      // list every window for nothing.
      expect(service.presence()).toBe(before);
    });

    it('ignores a repeated watch of the same people, so no extra call is made', () => {
      service.watchUsers('panel', ['u-1']);
      presenceRequests(controller).forEach(request => request.flush([]));

      service.watchUsers('panel', ['u-1']);

      expect(presenceRequests(controller)).toHaveLength(0);
    });

    it('re-reads the watched people on every refresh window', () => {
      vi.useFakeTimers();
      service.watchUsers('panel', ['u-1']);
      presenceRequests(controller).forEach(request => request.flush([]));

      vi.advanceTimersByTime(PRESENCE_REFRESH_MS);

      const requests = presenceRequests(controller);
      expect(requests).toHaveLength(1);
      requests[0].flush([{ user_id: 'u-1', status: 'OFFLINE' }]);
      expect(service.statusOf('u-1')).toBe('OFFLINE');
    });

    it('skips a refresh window while the previous round is still in flight', () => {
      vi.useFakeTimers();
      service.watchUsers('panel', ['u-1']);
      const first = presenceRequests(controller);
      expect(first).toHaveLength(1);

      vi.advanceTimersByTime(PRESENCE_REFRESH_MS * 3);
      expect(presenceRequests(controller)).toHaveLength(0);

      first[0].flush([]);
      vi.advanceTimersByTime(PRESENCE_REFRESH_MS);
      presenceRequests(controller).forEach(request => request.flush([]));
    });

    it('does not poll while the tab is hidden and reads again when it comes back', () => {
      vi.useFakeTimers();
      const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
      service.watchUsers('panel', ['u-1']);
      presenceRequests(controller).forEach(request => request.flush([]));

      vi.advanceTimersByTime(PRESENCE_REFRESH_MS * 3);
      expect(presenceRequests(controller)).toHaveLength(0);

      visibility.mockReturnValue('visible');
      document.dispatchEvent(new Event('visibilitychange'));
      const requests = presenceRequests(controller);
      expect(requests).toHaveLength(1);
      requests[0].flush([]);
      visibility.mockRestore();
    });

    it('stops polling once nothing is watched any more', () => {
      vi.useFakeTimers();
      service.watchUsers('panel', ['u-1']);
      presenceRequests(controller).forEach(request => request.flush([]));

      service.watchUsers('panel', []);
      vi.advanceTimersByTime(PRESENCE_REFRESH_MS * 3);

      expect(presenceRequests(controller)).toHaveLength(0);
    });
  });

  describe('watchChannel', () => {
    it('reads the channel count immediately and exposes it', () => {
      service.watchChannel('channel-view', 'ch-1');

      controller
        .expectOne('/api/notifications/chat/channels/ch-1/presence/count')
        .flush({ available: true, online: 3 });

      expect(service.countOf('ch-1')).toEqual({ available: true, online: 3 });
    });

    it('does not report a stale count when a channel is watched again', () => {
      service.watchChannel('channel-view', 'ch-1');
      controller
        .expectOne('/api/notifications/chat/channels/ch-1/presence/count')
        .flush({ available: true, online: 3 });
      expect(service.countOf('ch-1')).toEqual({ available: true, online: 3 });

      service.watchChannel('channel-view', null);

      expect(service.countOf('ch-1')).toEqual({ available: false });
    });

    it('ignores a repeated watch of the same channel', () => {
      service.watchChannel('channel-view', 'ch-1');
      controller
        .expectOne('/api/notifications/chat/channels/ch-1/presence/count')
        .flush({ available: false });

      service.watchChannel('channel-view', 'ch-1');

      controller.expectNone('/api/notifications/chat/channels/ch-1/presence/count');
    });

    it('reports a person the next poll stops mentioning as UNKNOWN, not as stale', () => {
      vi.useFakeTimers();
      service.watchUsers('panel', ['u-1']);
      presenceRequests(controller).forEach(request =>
        request.flush([{ user_id: 'u-1', status: 'ONLINE' }]),
      );
      expect(service.statusOf('u-1')).toBe('ONLINE');

      // A later round no longer mentions them: a permission that changed, or a
      // presence store that could not answer for them.
      vi.advanceTimersByTime(PRESENCE_REFRESH_MS);
      presenceRequests(controller).forEach(request => request.flush([]));

      expect(service.statusOf('u-1')).toBe('UNKNOWN');
    });

    it('drops the indicator when a later poll fails instead of keeping the old dot', () => {
      vi.useFakeTimers();
      service.watchUsers('panel', ['u-1']);
      presenceRequests(controller).forEach(request =>
        request.flush([{ user_id: 'u-1', status: 'ONLINE' }]),
      );

      vi.advanceTimersByTime(PRESENCE_REFRESH_MS);
      presenceRequests(controller).forEach(request =>
        request.flush({ detail: 'down' }, { status: 503, statusText: 'Service Unavailable' }),
      );

      expect(service.statusOf('u-1')).toBe('UNKNOWN');
    });

    it('keeps a person the next poll still reports', () => {
      vi.useFakeTimers();
      service.watchUsers('panel', ['u-1', 'u-2']);
      presenceRequests(controller).forEach(request =>
        request.flush([
          { user_id: 'u-1', status: 'ONLINE' },
          { user_id: 'u-2', status: 'OFFLINE' },
        ]),
      );

      vi.advanceTimersByTime(PRESENCE_REFRESH_MS);
      presenceRequests(controller).forEach(request =>
        request.flush([
          { user_id: 'u-1', status: 'OFFLINE' },
          { user_id: 'u-2', status: 'OFFLINE' },
        ]),
      );

      expect(service.statusOf('u-1')).toBe('OFFLINE');
      expect(service.statusOf('u-2')).toBe('OFFLINE');
    });

    it('forgets a person who stops being watched', () => {
      service.watchUsers('panel', ['u-1']);
      presenceRequests(controller).forEach(request =>
        request.flush([{ user_id: 'u-1', status: 'ONLINE' }]),
      );

      service.watchUsers('panel', ['u-2']);
      presenceRequests(controller).forEach(request => request.flush([]));

      expect(service.statusOf('u-1')).toBe('UNKNOWN');
    });

    it('stops polling the channel once it is cleared', () => {
      vi.useFakeTimers();
      service.watchChannel('channel-view', 'ch-1');
      controller
        .expectOne('/api/notifications/chat/channels/ch-1/presence/count')
        .flush({ available: false });

      service.watchChannel('channel-view', null);
      vi.advanceTimersByTime(PRESENCE_REFRESH_MS * 2);

      controller.expectNone('/api/notifications/chat/channels/ch-1/presence/count');
    });
  });
});

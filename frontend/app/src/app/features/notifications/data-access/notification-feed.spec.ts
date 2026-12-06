import { Subject, of } from 'rxjs';

import type { UserNotification, UserNotificationsPage } from './models/notification.model';
import { NotificationFeed, type NotificationPageLoader } from './notification-feed';
import { EMPTY_NOTIFICATION_FILTERS } from './notification-filters';

function item(id: string, category = 'OTHER'): UserNotification {
  return {
    id,
    userId: 'user-1',
    title: `Titulo ${id}`,
    body: `Cuerpo ${id}`,
    isRead: false,
    createdAt: '2026-10-16T12:00:00.000Z',
    targetUrl: null,
    category,
  };
}

function page(items: UserNotification[], pageNumber = 0, hasNext = false): UserNotificationsPage {
  return { items, page: pageNumber, size: 10, total: items.length, totalPages: 1, hasNext };
}

function feedWith(load: NotificationPageLoader): NotificationFeed {
  return new NotificationFeed({ load, hides: () => false, loadErrorMessage: 'error' });
}

describe('NotificationFeed', () => {
  it('drops a response that arrives after a newer request', () => {
    const older = new Subject<UserNotificationsPage>();
    const newer = new Subject<UserNotificationsPage>();
    const responses = [older, newer];
    const feed = feedWith(() => responses.shift() ?? older);

    feed.setFilters({ ...EMPTY_NOTIFICATION_FILTERS, q: 'par' }, 10);
    feed.setFilters({ ...EMPTY_NOTIFICATION_FILTERS, q: 'parcial' }, 10);
    newer.next(page([item('new')]));
    newer.complete();
    older.next(page([item('old')]));
    older.complete();

    expect(feed.items().map(entry => entry.id)).toEqual(['new']);
    expect(feed.isLoading()).toBe(false);
  });

  it('passes its filters to the loader', () => {
    const calls: unknown[] = [];
    const feed = feedWith((pageNumber, size, filters) => {
      calls.push({ pageNumber, size, filters });
      return of(page([]));
    });
    const filters = { ...EMPTY_NOTIFICATION_FILTERS, categories: ['CHAT'] };

    feed.setFilters(filters, 20);

    expect(calls).toEqual([{ pageNumber: 0, size: 20, filters }]);
  });

  it('shows the load error and keeps the previous items', () => {
    const feed = feedWith(() => of(page([item('a')])));
    feed.fetch(0, 10);
    const failing = new Subject<UserNotificationsPage>();
    const broken = feedWith(() => failing);
    broken.fetch(0, 10);
    failing.error(new Error('down'));

    expect(broken.loadError()).toBe('error');
    expect(feed.items().map(entry => entry.id)).toEqual(['a']);
  });

  it('takes a live arrival only when its filters accept it', () => {
    const feed = feedWith(() => of(page([])));
    feed.setFilters({ ...EMPTY_NOTIFICATION_FILTERS, categories: ['CHAT'] }, 10);

    expect(feed.applyReceived(item('market', 'MARKET'))).toBe(false);
    expect(feed.applyReceived(item('chat', 'CHAT'))).toBe(true);
    expect(feed.applyReceived(item('chat', 'CHAT'))).toBe(false);
    expect(feed.items().map(entry => entry.id)).toEqual(['chat']);
  });

  it('keeps a read item in an unread-only list until the next load', () => {
    const feed = feedWith(() => of(page([item('a')])));
    feed.setFilters({ ...EMPTY_NOTIFICATION_FILTERS, unreadOnly: true }, 10);

    const previous = feed.applyRead('a');

    expect(previous?.isRead).toBe(false);
    expect(feed.items()[0]?.isRead).toBe(true);
  });

  it('replaces the list with each page when used by a pager, and keeps the total', () => {
    const pages = [page([item('a')], 0, true), page([item('b')], 1, false)];
    const feed = feedWith(() => of({ ...(pages.shift() ?? page([])), total: 25 }));

    feed.showPage(EMPTY_NOTIFICATION_FILTERS, 0, 20);
    feed.showPage(EMPTY_NOTIFICATION_FILTERS, 1, 20);

    expect(feed.items().map(entry => entry.id)).toEqual(['b']);
    expect(feed.total()).toBe(25);
  });

  it('keeps the inactivity alerts the server files as grades out of Calificaciones', () => {
    const alert = { ...item('alert', 'NOTAS'), title: 'Alerta de inactividad en la campaña' };
    const grade = { ...item('grade', 'NOTAS'), title: 'Nueva calificación' };
    const feed = feedWith(() => of(page([alert, grade])));

    feed.setFilters({ ...EMPTY_NOTIFICATION_FILTERS, categories: ['GRADES', 'COURSES'] }, 10);
    expect(feed.items().map(entry => entry.id)).toEqual(['grade']);

    feed.setFilters({ ...EMPTY_NOTIFICATION_FILTERS, categories: ['ALERTS'] }, 10);
    expect(feed.items().map(entry => entry.id)).toEqual(['alert']);

    feed.setFilters(EMPTY_NOTIFICATION_FILTERS, 10);
    expect(feed.items().map(entry => entry.id)).toEqual(['alert', 'grade']);
  });

  it('supports notifications array and totalElements payload format', () => {
    const rawBackendPayload = {
      notifications: [item('backend-notice')],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      hasNext: false,
    } as unknown as UserNotificationsPage;
    const feed = feedWith(() => of(rawBackendPayload));

    feed.fetch(0, 20);

    expect(feed.items().map(entry => entry.id)).toEqual(['backend-notice']);
    expect(feed.total()).toBe(1);
  });

  describe('unread only, as the bell', () => {
    function bellFeed(load: NotificationPageLoader): NotificationFeed {
      return new NotificationFeed({
        load,
        hides: () => false,
        loadErrorMessage: 'error',
        unreadOnly: true,
      });
    }

    it('asks the server for unread items only, without changing its own filters', () => {
      const asked: unknown[] = [];
      const feed = bellFeed((_page, _size, filters) => {
        asked.push(filters.unreadOnly);
        return of(page([]));
      });

      feed.setFilters(EMPTY_NOTIFICATION_FILTERS, 10);

      expect(asked).toEqual([true]);
      expect(feed.filters().unreadOnly).toBe(false);
    });

    it('never lists a read item, loaded or live', () => {
      const feed = bellFeed(() => of(page([item('a'), { ...item('b'), isRead: true }])));
      feed.fetch(0, 10);

      expect(feed.applyReceived({ ...item('c'), isRead: true })).toBe(false);
      expect(feed.items().map(entry => entry.id)).toEqual(['a']);
    });

    it('drops an item as soon as it is read, and every item on read-all', () => {
      const feed = bellFeed(() => of(page([item('a'), item('b')])));
      feed.fetch(0, 10);

      const previous = feed.applyRead('a');
      expect(previous?.isRead).toBe(false);
      expect(feed.items().map(entry => entry.id)).toEqual(['b']);
      expect(feed.total()).toBe(1);

      feed.applyAllRead();
      expect(feed.items()).toEqual([]);
      expect(feed.total()).toBe(0);
    });

    it('loads its first page again after a read when the server had more unread items', () => {
      const pages = [page([item('a')], 0, true), page([item('b')], 0, false)];
      let loads = 0;
      const feed = bellFeed((_page, size) => {
        loads++;
        expect(size).toBe(10);
        return of(pages.shift() ?? page([]));
      });
      feed.fetch(0, 10);

      feed.applyRead('a');
      feed.refill();

      expect(loads).toBe(2);
      expect(feed.items().map(entry => entry.id)).toEqual(['b']);
      feed.refill();
      expect(loads).toBe(2);
    });

    it('puts the paging back with the items when a read-all is rolled back', () => {
      const feed = bellFeed(() => of({ ...page([item('a'), item('b')], 0, true), total: 7 }));
      feed.fetch(0, 10);
      const before = feed.snapshot();

      feed.applyAllRead();
      expect(feed.hasMore()).toBe(false);
      expect(feed.total()).toBe(0);

      feed.restore(before);

      expect(feed.items().map(entry => entry.id)).toEqual(['a', 'b']);
      expect(feed.hasMore()).toBe(true);
      expect(feed.total()).toBe(7);
      expect(feed.currentPage()).toBe(0);
    });

    it('puts the total back when a single read is rolled back', () => {
      const feed = bellFeed(() => of({ ...page([item('a'), item('b')], 0, true), total: 7 }));
      feed.fetch(0, 10);
      const before = feed.snapshot();

      feed.applyRead('a');
      expect(feed.total()).toBe(6);

      feed.restore(before);

      expect(feed.items().map(entry => entry.id)).toEqual(['a', 'b']);
      expect(feed.hasMore()).toBe(true);
      expect(feed.total()).toBe(7);
    });

    it('leaves a feed that keeps read items alone on refill', () => {
      let loads = 0;
      const feed = feedWith(() => {
        loads++;
        return of(page([item('a')], 0, true));
      });
      feed.fetch(0, 10);

      feed.refill();

      expect(loads).toBe(1);
    });
  });
});

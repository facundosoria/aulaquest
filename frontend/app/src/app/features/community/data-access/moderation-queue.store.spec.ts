import { computed, signal, type Signal, type WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';
import { PAGE_SIZE } from '../../../core/pagination';
import type { CohortMe, ReportItem, ReportPage, ReportPageQuery } from './community.models';
import { ModerationQueueStore } from './moderation-queue.store';

interface FakeResource<T> {
  readonly value: Signal<T | undefined>;
  readonly isLoading: WritableSignal<boolean>;
  readonly error: WritableSignal<unknown>;
  hasValue(): boolean;
  reload: ReturnType<typeof vi.fn>;
  set(value: T | undefined): void;
  update(fn: (current: T | undefined) => T | undefined): void;
}

/**
 * Stand-in of `HttpResourceRef`: the store only reads these members. Like the real one,
 * `value()` throws while the resource is in error, so a careless read fails the spec.
 */
function fakeResource<T>(initial?: T): FakeResource<T> {
  const value = signal<T | undefined>(initial);
  const isLoading = signal(false);
  const error = signal<unknown>(undefined);
  return {
    value: computed(() => {
      if (error() !== undefined) throw new Error('ResourceValueError: the resource failed');
      return value();
    }),
    isLoading,
    error,
    hasValue: () => error() === undefined && value() !== undefined,
    reload: vi.fn(),
    set: next => value.set(next),
    update: fn => value.update(fn),
  };
}

const permissions: CohortMe['permissions'] = {
  canCreatePosts: true,
  canReply: true,
  canVote: true,
  canEditTagsAndTitles: true,
  canCloseQuestions: true,
  canMarkDuplicates: true,
  canHideContent: true,
  canManageReports: true,
  canValidateOfficially: true,
  canLockPosts: true,
  canFeaturePosts: true,
  canAssignModerators: true,
  canViewAudit: true,
  canCreateForums: true,
};

const me = (overrides: Partial<CohortMe> = {}): CohortMe => ({
  userId: 'user-9',
  cohortId: 'cohort-1',
  cohortRole: 'PROFESSOR',
  isCohortModerator: false,
  isReadOnly: false,
  permissions,
  ...overrides,
});

const report = (id: string, status: ReportItem['status'] = 'PENDING'): ReportItem => ({
  id,
  cohortId: 'cohort-1',
  targetType: 'POST',
  targetId: `post-${id}`,
  reason: 'SPAM',
  description: null,
  status,
  createdAt: '2026-10-19T12:00:00Z',
  reporterUserId: 'user-2',
  reporterDisplayName: 'Denunciante 2',
  reporterAvatarUrl: null,
  reviewedByUserId: null,
  reviewedByDisplayName: null,
  reviewedAt: null,
  resolutionNotes: null,
  lastModifiedAt: null,
  targetAuthorUserId: 'user-3',
  targetAuthorDisplayName: 'Autor 3',
  targetAuthorAvatarUrl: null,
  targetExcerpt: 'texto reportado',
  targetPostId: `post-${id}`,
  targetHidden: status === 'RESOLVED',
});

const page = (items: ReportItem[], total = items.length): ReportPage => ({
  items,
  page: 0,
  size: 10,
  total,
});

describe('ModerationQueueStore', () => {
  let communityStore: CommunityStore;
  let pageResource: FakeResource<ReportPage>;
  /** Live view of the query the store asked the service for, or `undefined` while idle. */
  let pageQuery: Signal<ReportPageQuery | undefined>;

  const load = (): ModerationQueueStore => {
    TestBed.configureTestingModule({
      providers: [
        ModerationQueueStore,
        {
          provide: CommunityService,
          useValue: {
            reportPage: vi.fn((source: () => ReportPageQuery | undefined) => {
              // A real `httpResource` re-reads its reactive source on every change, so the
              // fake keeps a computed instead of the single value seen at construction.
              pageQuery = computed(source);
              return pageResource;
            }),
          },
        },
      ],
    });
    communityStore = TestBed.inject(CommunityStore);
    return TestBed.inject(ModerationQueueStore);
  };

  beforeEach(() => {
    localStorage.clear();
    pageResource = fakeResource<ReportPage>();
    pageQuery = computed(() => undefined);
  });

  it('starts on the pending tab, first page, with nothing read yet', () => {
    const store = load();

    expect(store.status()).toBe('PENDING');
    expect(store.page()).toBe(0);
    expect(store.reports()).toEqual([]);
    expect(store.total()).toBe(0);
    expect(store.canManageReports()).toBe(false);
    expect(store.isReadOnly()).toBe(false);
  });

  it('reads the permissions and the reports of the cohort it was pointed at', () => {
    const store = load();
    communityStore.setCohortId('cohort-1');

    communityStore.setMe(me());
    pageResource.set(page([report('report-1')], 1));

    expect(pageQuery()?.cohortId).toBe('cohort-1');
    expect(store.canManageReports()).toBe(true);
    expect(store.reports().map(item => item.id)).toEqual(['report-1']);
    expect(store.total()).toBe(1);
  });

  it('does not ask the backend for reports while the caller may not moderate', () => {
    const store = load();
    communityStore.setCohortId('cohort-1');
    communityStore.setMe(me({ permissions: { ...permissions, canManageReports: false } }));

    expect(store.canManageReports()).toBe(false);
    // The store keeps the query idle instead of firing a request it knows will 403.
    expect(pageQuery()).toBeUndefined();
  });

  it('reports the read-only state so the screen can refuse to write', () => {
    const store = load();
    communityStore.setCohortId('cohort-1');
    communityStore.setMe(me({ isReadOnly: true }));

    expect(store.isReadOnly()).toBe(true);
  });

  it('exposes the failure of either read, so the page can explain it', () => {
    const store = load();
    communityStore.setCohortId('cohort-1');
    const failure = new Error('odio');
    pageResource.error.set(failure);
    communityStore.setError('community.errorState');

    expect(store.pageError()).toBe(failure);
    expect(store.permissionsError()).toBe('community.errorState');
  });

  it('answers an empty page instead of throwing while the list failed', () => {
    const store = load();
    communityStore.setCohortId('cohort-1');
    communityStore.setMe(me());
    pageResource.set(page([report('report-1')], 1));
    pageResource.error.set(new Error('503'));

    expect(store.reports()).toEqual([]);
    expect(store.total()).toBe(0);
  });

  describe('page past the end', () => {
    it('moves back to the last page that still has reports', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      store.selectPage(2);

      // The last report of page 3 was resolved: 40 remain, which fill pages 1 and 2.
      pageResource.set(page([], 40));
      TestBed.tick();

      expect(store.page()).toBe(1);
      expect(pageQuery()?.page).toBe(1);
    });

    it('stays put on an empty tab and on a page that has reports', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      store.selectPage(2);

      pageResource.set(page([], 0));
      TestBed.tick();
      expect(store.page()).toBe(2);

      pageResource.set(page([report('report-1')], 21));
      TestBed.tick();
      expect(store.page()).toBe(2);
    });
  });

  describe('applyDecision', () => {
    const withTarget = (
      id: string,
      targetId: string,
      status: ReportItem['status'] = 'PENDING',
    ): ReportItem => ({ ...report(id, status), targetId });

    const open = (items: ReportItem[], total: number, pageIndex = 0): ModerationQueueStore => {
      pageResource = fakeResource<ReportPage>(page(items, total));
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      if (pageIndex > 0) store.selectPage(pageIndex);
      return store;
    };

    const siblings = (): ReportItem[] => [
      withTarget('r1', 'target-a'),
      withTarget('r2', 'target-a'),
      withTarget('r3', 'target-b'),
    ];

    it('removes the decided report without requesting the page again', () => {
      const [r1, r2, r3] = siblings();
      const store = open([r1, r2, r3], 5);

      store.applyDecision(r3, 'RESOLVED', true);

      expect(store.reports().map(item => item.id)).toEqual(['r1', 'r2']);
      expect(store.total()).toBe(4);
      expect(pageResource.reload).not.toHaveBeenCalled();
    });

    it('removes the other pending reports of the same target', () => {
      const [r1, r2, r3] = siblings();
      const store = open([r1, r2, r3], 3);

      store.applyDecision(r1, 'RESOLVED', true);

      expect(store.reports().map(item => item.id)).toEqual(['r3']);
      expect(store.total()).toBe(1);
    });

    it('only patches the hidden flag when the report stays in the current tab', () => {
      const x = withTarget('x', 'target-a', 'RESOLVED');
      const y = withTarget('y', 'target-a', 'RESOLVED');
      const z = withTarget('z', 'target-b', 'RESOLVED');
      const store = open([x, y, z], 3);
      store.selectStatus('RESOLVED');

      store.applyDecision(x, 'RESOLVED', false);

      expect(store.reports().map(item => item.id)).toEqual(['x', 'y', 'z']);
      expect(store.reports().map(item => item.targetHidden)).toEqual([false, false, true]);
      expect(store.total()).toBe(3);
    });

    it('does nothing while the page has no value', () => {
      const store = open([], 0);
      pageResource.set(undefined);

      store.applyDecision(report('r1'), 'RESOLVED', true);

      expect(store.reports()).toEqual([]);
      expect(pageResource.reload).not.toHaveBeenCalled();
    });

    it('reloads when the first page empties but reports remain', () => {
      const only = withTarget('r1', 'target-a');
      const store = open([only], 11);

      store.applyDecision(only, 'RESOLVED', true);
      TestBed.tick();

      expect(store.total()).toBe(10);
      expect(store.page()).toBe(0);
      expect(pageResource.reload).toHaveBeenCalledTimes(1);
    });

    it('lets the page effect move back instead of reloading', () => {
      const only = withTarget('r1', 'target-a');
      const store = open([only], 11, 1);

      store.applyDecision(only, 'RESOLVED', true);
      TestBed.tick();

      expect(pageResource.reload).not.toHaveBeenCalled();
      expect(store.page()).toBe(0);
    });
  });

  it('exposes the display name of the community', () => {
    const store = load();
    communityStore.setCohortId('cohort-1');
    communityStore.setCommunity({
      id: 'community-1',
      cohortId: 'cohort-1',
      courseBaseId: 'course-1',
      name: 'Programación II 2026',
      status: 'ACTIVE',
      createdAt: '2026-03-01T00:00:00Z',
      archivedAt: null,
    });

    expect(store.cohortCommunity()?.name).toBe('Programación II 2026');
  });

  describe('cohort', () => {
    it('follows the cohort the community access guard resolved', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      expect(pageQuery()?.cohortId).toBe('cohort-1');

      communityStore.setCohortId('cohort-2');

      expect(store.cohortId()).toBe('cohort-2');
      expect(pageQuery()?.cohortId).toBe('cohort-2');
    });

    it('keeps the tray idle until the guard resolved a cohort', () => {
      load();
      communityStore.setMe(me());

      expect(pageQuery()).toBeUndefined();
    });
  });

  describe('setPageSize', () => {
    it('asks for the new size from the first page', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      store.selectPage(3);

      store.setPageSize(50);

      expect(store.pageSize()).toBe(50);
      expect(store.page()).toBe(0);
      expect(pageQuery()?.page).toBe(0);
      expect(pageQuery()?.size).toBe(50);
    });
  });

  describe('selectStatus', () => {
    it('switches the tab and returns to the first page', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      store.selectPage(4);

      store.selectStatus('RESOLVED');

      expect(store.status()).toBe('RESOLVED');
      expect(store.page()).toBe(0);
      expect(pageQuery()?.status).toBe('RESOLVED');
    });

    it('ignores the tab already showing', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      store.selectPage(4);

      store.selectStatus('PENDING');

      expect(store.page()).toBe(4);
    });
  });

  describe('selectPage', () => {
    it('never accepts a negative index', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');

      store.selectPage(-3);

      expect(store.page()).toBe(0);
    });

    it('asks the backend for the page it moved to', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());

      store.selectPage(2);

      expect(pageQuery()?.page).toBe(2);
    });
  });

  describe('setPageSize', () => {
    it('asks the backend for the first page with the new size', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      store.selectPage(3);

      store.setPageSize(50);

      expect(store.pageSize()).toBe(50);
      expect(store.page()).toBe(0);
      expect(pageQuery()?.page).toBe(0);
      expect(pageQuery()?.size).toBe(50);
    });

    it('ignores the size already active, so the tray keeps its page', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      store.selectPage(3);

      store.setPageSize(PAGE_SIZE.dense);

      expect(store.page()).toBe(3);
      expect(pageQuery()?.page).toBe(3);
      expect(pageQuery()?.size).toBe(PAGE_SIZE.dense);
    });

    it('clamps sizes exceeding the backend maximum to 50', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      store.selectPage(3);

      store.setPageSize(100);

      expect(store.pageSize()).toBe(50);
      expect(store.page()).toBe(0);
      expect(pageQuery()?.size).toBe(50);
    });

    it('ignores non-finite sizes and truncates decimals', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      store.selectPage(3);

      store.setPageSize(Number.NaN);
      expect(store.pageSize()).toBe(20);
      expect(store.page()).toBe(3);

      store.setPageSize(12.7);
      expect(store.pageSize()).toBe(12);
      expect(store.page()).toBe(0);
    });

    it('clamps stored preference on startup if it exceeds the backend limit', () => {
      localStorage.setItem('tpi.pageSize.community.moderation.reports', '100');
      const store = load();
      expect(store.pageSize()).toBe(20);
      expect(localStorage.getItem('tpi.pageSize.community.moderation.reports')).toBe('20');
    });
  });

  describe('setSearch', () => {
    it('searches through the backend and returns to the first page', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      store.selectPage(3);

      store.setSearch('duplicado');

      expect(store.search()).toBe('duplicado');
      expect(store.page()).toBe(0);
      expect(pageQuery()?.search).toBe('duplicado');
    });

    it('sends no term while the moderator cleared the field', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());

      store.setSearch('   ');

      expect(store.search()).toBe('');
      expect(pageQuery()?.search).toBeUndefined();
    });

    it('ignores the same term, so a re-render does not reset the tray', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');
      communityStore.setMe(me());
      store.setSearch('punteros');
      store.selectPage(2);

      store.setSearch('punteros');

      expect(store.page()).toBe(2);
    });
  });

  describe('reload', () => {
    it('re-reads the tray', () => {
      const store = load();
      communityStore.setCohortId('cohort-1');

      store.reload();

      expect(pageResource.reload).toHaveBeenCalled();
    });
  });
});

import { computed, signal, type Signal, type WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { PAGE_SIZE } from '../../../core/pagination';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';
import type {
  CohortMe,
  ModerationAuditItem,
  ModerationAuditPage,
  ModerationAuditQuery,
} from './community.models';
import { ModerationAuditStore } from './moderation-audit.store';

interface FakeResource<T> {
  readonly value: Signal<T | undefined>;
  readonly isLoading: WritableSignal<boolean>;
  readonly error: WritableSignal<unknown>;
  hasValue(): boolean;
  reload: ReturnType<typeof vi.fn>;
  set(value: T | undefined): void;
}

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

const auditItem = (
  id: string,
  overrides: Partial<ModerationAuditItem> = {},
): ModerationAuditItem => ({
  id,
  cohortId: 'cohort-1',
  createdAt: '2026-10-25T12:00:00Z',
  moderatorUserId: 'user-mod-1',
  moderatorDisplayName: 'Profe Moderador',
  moderatorRole: 'PROFESSOR',
  isDelegated: false,
  action: 'HIDE_CONTENT',
  targetType: 'POST',
  targetId: 'post-123',
  targetPostId: 'post-123',
  targetExcerpt: 'Texto reportado',
  reason: 'Spam reiterado',
  ...overrides,
});

const auditPage = (items: ModerationAuditItem[], total = items.length): ModerationAuditPage => ({
  items,
  page: 0,
  size: 10,
  total,
});

describe('ModerationAuditStore', () => {
  let store: ModerationAuditStore;
  let resource: FakeResource<ModerationAuditPage | undefined>;
  let capturedQuery: (() => ModerationAuditQuery | undefined) | undefined;
  let communityServiceMock: { moderationAuditPage: ReturnType<typeof vi.fn> };
  let communityStoreMock: {
    currentCohortId: typeof currentCohortId;
    me: typeof meSignal;
    isLoading: typeof isLoadingSignal;
  };

  const currentCohortId = signal<string | null>('cohort-1');
  const meSignal = signal<CohortMe | null>(me());
  const isLoadingSignal = signal(false);

  beforeEach(() => {
    localStorage.clear();
    capturedQuery = undefined;
    resource = fakeResource<ModerationAuditPage | undefined>(undefined);
    currentCohortId.set('cohort-1');
    meSignal.set(me());
    isLoadingSignal.set(false);

    communityServiceMock = {
      moderationAuditPage: vi.fn(
        (
          queryFn: () => ModerationAuditQuery | undefined,
        ): FakeResource<ModerationAuditPage | undefined> => {
          capturedQuery = queryFn;
          return resource;
        },
      ),
    };

    communityStoreMock = {
      currentCohortId,
      me: meSignal,
      isLoading: isLoadingSignal,
    };

    TestBed.configureTestingModule({
      providers: [
        ModerationAuditStore,
        { provide: CommunityService, useValue: communityServiceMock },
        { provide: CommunityStore, useValue: communityStoreMock },
      ],
    });

    store = TestBed.inject(ModerationAuditStore);
  });

  it('does not ask for the audit when the caller cannot read it', () => {
    meSignal.set(me({ permissions: { ...permissions, canViewAudit: false } }));

    expect(capturedQuery?.()).toBeUndefined();
  });

  it('does not ask for the audit while the permissions are unknown', () => {
    meSignal.set(null);

    expect(capturedQuery?.()).toBeUndefined();
  });

  it('initializes with default pagination and empty filters', () => {
    expect(store.page()).toBe(0);
    expect(store.pageSize()).toBe(PAGE_SIZE.dense);
    expect(store.action()).toBeNull();
    expect(store.moderatorUserId()).toBeNull();
    expect(store.canViewAudit()).toBe(true);

    const q = capturedQuery?.();
    expect(q).toEqual({
      cohortId: 'cohort-1',
      page: 0,
      size: PAGE_SIZE.dense,
      action: undefined,
      moderatorUserId: undefined,
    });
  });

  it('reflects canViewAudit false when user lacks the permission', () => {
    meSignal.set(
      me({
        cohortRole: 'STUDENT',
        permissions: { ...permissions, canViewAudit: false },
      }),
    );
    expect(store.canViewAudit()).toBe(false);
  });

  it('asks for the new size from the first page with setPageSize', () => {
    store.selectPage(3);

    store.setPageSize(50);

    expect(store.pageSize()).toBe(50);
    expect(store.page()).toBe(0);
    expect(capturedQuery?.()).toEqual(expect.objectContaining({ page: 0, size: 50 }));
  });

  it('updates page index with selectPage', () => {
    store.selectPage(2);
    expect(store.page()).toBe(2);

    const q = capturedQuery?.();
    expect(q?.page).toBe(2);
  });

  it('asks for the first page with the new size via setPageSize', () => {
    store.selectPage(3);
    store.setPageSize(50);

    expect(store.pageSize()).toBe(50);
    expect(store.page()).toBe(0);

    const q = capturedQuery?.();
    expect(q?.page).toBe(0);
    expect(q?.size).toBe(50);
  });

  it('ignores the size already active, keeping the page', () => {
    store.selectPage(3);
    store.setPageSize(PAGE_SIZE.dense);

    const q = capturedQuery?.();
    expect(q?.page).toBe(3);
    expect(q?.size).toBe(PAGE_SIZE.dense);
  });

  it('clamps sizes exceeding 50 to the maximum', () => {
    store.selectPage(3);
    store.setPageSize(100);

    expect(store.pageSize()).toBe(50);
    expect(store.page()).toBe(0);
    const q = capturedQuery?.();
    expect(q?.page).toBe(0);
    expect(q?.size).toBe(50);
  });

  it('ignores non-finite sizes and truncates decimals', () => {
    store.selectPage(3);

    store.setPageSize(Number.NaN);
    expect(store.pageSize()).toBe(20);
    expect(store.page()).toBe(3);

    store.setPageSize(15.8);
    expect(store.pageSize()).toBe(15);
    expect(store.page()).toBe(0);
  });

  it('clamps stored preference on startup if it exceeds the backend limit', () => {
    localStorage.setItem('tpi.pageSize.community.moderation.audit', '100');
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        ModerationAuditStore,
        { provide: CommunityService, useValue: communityServiceMock },
        { provide: CommunityStore, useValue: communityStoreMock },
      ],
    });
    const freshStore = TestBed.inject(ModerationAuditStore);
    expect(freshStore.pageSize()).toBe(20);
    expect(localStorage.getItem('tpi.pageSize.community.moderation.audit')).toBe('20');
  });

  it('applies action filter and resets page to 0', () => {
    store.selectPage(3);
    store.filterByAction('HIDE_CONTENT');

    expect(store.action()).toBe('HIDE_CONTENT');
    expect(store.page()).toBe(0);

    const q = capturedQuery?.();
    expect(q?.action).toBe('HIDE_CONTENT');
    expect(q?.page).toBe(0);
  });

  it('applies moderator filter and resets page to 0', () => {
    store.selectPage(2);
    store.filterByModerator('mod-42');

    expect(store.moderatorUserId()).toBe('mod-42');
    expect(store.page()).toBe(0);

    const q = capturedQuery?.();
    expect(q?.moderatorUserId).toBe('mod-42');
  });

  it('applies a search term, trimmed, and resets page to 0', () => {
    store.selectPage(2);
    store.setSearch('  ocultar ');

    expect(store.search()).toBe('ocultar');
    expect(store.page()).toBe(0);
    expect(capturedQuery?.()?.search).toBe('ocultar');
  });

  it('leaves the search out of the query when it is empty', () => {
    store.setSearch('ocultar');
    store.setSearch('');

    expect(capturedQuery?.()?.search).toBeUndefined();
  });

  it('clears all filters with resetFilters', () => {
    store.filterByAction('CLOSE_POST');
    store.filterByModerator('mod-42');
    store.setSearch('sofia');
    store.selectPage(3);

    store.resetFilters();

    expect(store.action()).toBeNull();
    expect(store.moderatorUserId()).toBeNull();
    expect(store.search()).toBe('');
    expect(store.page()).toBe(0);
  });

  it('returns items and total when resource resolves data', () => {
    const item1 = auditItem('1');
    const item2 = auditItem('2');
    resource.set(auditPage([item1, item2], 2));

    expect(store.items()).toEqual([item1, item2]);
    expect(store.total()).toBe(2);
  });

  it('reloads query via reload()', () => {
    store.reload();
    expect(resource.reload).toHaveBeenCalledOnce();
  });
});

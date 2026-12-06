import { HttpErrorResponse } from '@angular/common/http';
import { computed, signal, type Signal, type WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { ApiError, type ProblemDetails } from '../../../core/models/problem-details.model';
import { PAGE_SIZE } from '../../../core/pagination';
import type {
  CohortParticipant,
  CohortParticipantPageResponse,
} from '../../courses/data-access/cohort-participant.models';
import { CohortParticipantsService } from '../../courses/data-access/cohort-participants.service';
import { CohortModeratorsService } from './cohort-moderators.service';
import { CohortModeratorsStore } from './cohort-moderators.store';
import { CommunityStore } from './community.store';
import type { CohortMe, CohortModerator, ModeratorPage } from './community.models';

interface FakeResource {
  readonly value: Signal<CohortParticipantPageResponse | undefined>;
  readonly isLoading: WritableSignal<boolean>;
  readonly error: WritableSignal<unknown>;
  hasValue(): boolean;
  reload: ReturnType<typeof vi.fn>;
  set(value: CohortParticipantPageResponse | undefined): void;
}

function fakeResource(): FakeResource {
  const value = signal<CohortParticipantPageResponse | undefined>(undefined);
  const isLoading = signal(false);
  const error = signal<unknown>(undefined);
  return {
    value: computed(() => {
      if (error() !== undefined) throw new Error('ResourceValueError');
      return value();
    }),
    isLoading,
    error,
    hasValue: () => error() === undefined && value() !== undefined,
    reload: vi.fn(),
    set: next => value.set(next),
  };
}

const permissions = (canAssignModerators: boolean): CohortMe['permissions'] => ({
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
  canAssignModerators,
  canViewAudit: true,
  canCreateForums: true,
});

const me = (canAssignModerators: boolean): CohortMe => ({
  userId: 'prof-1',
  cohortId: 'cohort-1',
  cohortRole: 'PROFESSOR',
  isCohortModerator: false,
  isReadOnly: false,
  permissions: permissions(canAssignModerators),
});

const moderator = (id: string, overrides: Partial<CohortModerator> = {}): CohortModerator => ({
  id,
  studentUserId: `student-${id}`,
  assignedByUserId: 'prof-1',
  assignedAt: '2026-10-01T10:00:00Z',
  expiresAt: null,
  revokedAt: null,
  revokedByUserId: null,
  reason: null,
  revocationReason: null,
  active: true,
  ...overrides,
});

const student = (userId: string, fullName: string): CohortParticipant => ({
  id: `p-${userId}`,
  userId,
  fullName,
  email: `${userId}@utn.test`,
  role: 'STUDENT',
  status: 'ACTIVE',
});

const pageOf = (
  content: CohortParticipant[],
  page = 0,
  totalPages = 1,
): CohortParticipantPageResponse => ({
  content,
  page,
  size: 100,
  totalElements: content.length,
  totalPages,
});

const problemBody = (status: number, extra: object = {}): ProblemDetails => ({
  type: 'https://tpi.utn.frc/errors/validation-failed',
  title: 'Invalid',
  status,
  detail: 'detail',
  instance: '/api/community',
  requestId: 'req-1',
  ...extra,
});

const invalid = (field: string): ApiError =>
  new ApiError(problemBody(422, { errors: [{ field, message: 'bad' }] }), 'validation-failed');

/** A page with every row, and the active students the backend derives from them. */
function historyOf(items: CohortModerator[]): ModeratorPage {
  return {
    items,
    page: 0,
    size: PAGE_SIZE.dense,
    total: items.length,
    activeStudentIds: items.filter(m => m.active && !m.revokedAt).map(m => m.studentUserId),
  };
}

describe('CohortModeratorsStore', () => {
  let moderators: {
    list: ReturnType<typeof vi.fn>;
    assign: ReturnType<typeof vi.fn>;
    revoke: ReturnType<typeof vi.fn>;
  };
  let participants: FakeResource;
  let pageFn: () => number;
  let sizeFn: () => number;
  let searchFn: () => string;
  let roleFn: () => string;
  let communityStore: CommunityStore;

  const setup = (canAssign = true): CohortModeratorsStore => {
    communityStore = TestBed.inject(CommunityStore);
    communityStore.setCohortId('cohort-1');
    communityStore.setMe(me(canAssign));
    return TestBed.inject(CohortModeratorsStore);
  };

  beforeEach(() => {
    localStorage.clear();
    moderators = {
      list: vi.fn(() => of(historyOf([]))),
      assign: vi.fn(() => of(moderator('new'))),
      revoke: vi.fn(() => of(undefined)),
    };
    participants = fakeResource();
    TestBed.configureTestingModule({
      providers: [
        CohortModeratorsStore,
        { provide: AuthService, useValue: { currentUser: signal({ id: 'prof-1' }) } },
        { provide: CohortModeratorsService, useValue: moderators },
        {
          provide: CohortParticipantsService,
          useValue: {
            getCohortParticipantsResource: (
              _cohort: () => string | null | undefined,
              search: () => string,
              role: () => string,
              page: () => number,
              size: () => number,
            ): FakeResource => {
              searchFn = search;
              roleFn = role;
              pageFn = page;
              sizeFn = size;
              return participants;
            },
          },
        },
      ],
    });
  });

  it('does not load when the caller cannot assign moderators', () => {
    const store = setup(false);

    store.load();

    expect(store.canAssign()).toBe(false);
    expect(moderators.list).not.toHaveBeenCalled();
  });

  it('asks the participants endpoint for students only', () => {
    setup();

    expect(roleFn()).toBe('STUDENT');
  });

  it('loads assignments and maps rows with status and student names', () => {
    const past = '2020-01-01T00:00:00Z';
    const future = '2999-01-01T00:00:00Z';
    moderators.list.mockReturnValue(
      of(
        historyOf([
          moderator('1'),
          moderator('2', { revokedAt: past, active: false }),
          moderator('3', { active: false }),
          moderator('4', { expiresAt: past }),
          moderator('5', { expiresAt: future }),
          moderator('6', { studentUserId: 'ghost' }),
        ]),
      ),
    );
    const store = setup();
    participants.set(
      pageOf([
        student('student-1', 'Ana'),
        student('student-2', 'Beto'),
        student('student-3', 'Cris'),
      ]),
    );

    TestBed.tick();
    store.load();

    expect(moderators.list).toHaveBeenCalledWith(
      'cohort-1',
      expect.objectContaining({ page: 0, size: PAGE_SIZE.dense }),
    );
    const rows = store.rows();
    expect(rows.map(r => r.status)).toEqual([
      'active',
      'revoked',
      'expired',
      'expired',
      'active',
      'active',
    ]);
    expect(rows[0].studentName).toBe('Ana');
    expect(rows[5].studentName).toBeNull();
    expect(store.loadError()).toBeNull();
    expect(store.loading()).toBe(false);
  });

  it('offers only students without an active assignment', () => {
    moderators.list.mockReturnValue(
      of(
        historyOf([
          moderator('1'),
          moderator('2', {
            studentUserId: 'student-2',
            revokedAt: '2020-01-01T00:00:00Z',
            active: false,
          }),
        ]),
      ),
    );
    const store = setup();
    participants.set(pageOf([student('student-1', 'Ana'), student('student-2', 'Beto')]));

    TestBed.tick();
    store.load();

    expect(store.studentOptions()).toEqual([
      { value: 'student-2', label: 'Beto', studentNumber: null, email: 'student-2@utn.test' },
    ]);
  });

  it('offers only validated students with an account', () => {
    const store = setup();
    participants.set(
      pageOf([
        { ...student('student-1', 'Ana'), status: 'VALIDATED' },
        { ...student('student-2', 'Beto'), status: 'PENDING' },
        // An invited student who has not signed up yet: pending, no user id and no name.
        {
          ...student('', ''),
          userId: null as unknown as string,
          fullName: undefined,
          status: 'PENDING',
        },
        { ...student('student-3', 'Carla'), status: 'REJECTED' },
      ]),
    );

    TestBed.tick();
    store.load();

    expect(store.studentOptions().map(o => o.value)).toEqual(['student-1']);
  });

  it('parses Spring content pagination and derives activeStudentIds', () => {
    moderators.list.mockReturnValue(
      of({
        content: [moderator('1'), moderator('2', { active: false })],
        totalElements: 2,
      } as unknown as ModeratorPage),
    );
    const store = setup();
    participants.set(pageOf([student('student-1', 'Ana'), student('student-2', 'Beto')]));

    TestBed.tick();
    store.load();

    expect(store.rows()).toHaveLength(2);
    expect(store.total()).toBe(2);
    expect(store.activeStudentIds().has('student-1')).toBe(true);
    expect(store.activeStudentIds().has('student-2')).toBe(false);
    expect(store.studentOptions()).toEqual([
      { value: 'student-2', label: 'Beto', studentNumber: null, email: 'student-2@utn.test' },
    ]);
  });

  it('carries the student number, trimmed, so the picker can tell namesakes apart', () => {
    const store = setup();
    participants.set(pageOf([{ ...student('student-3', 'Carla'), studentNumber: '  45678 ' }]));

    TestBed.tick();
    store.load();

    expect(store.studentOptions()).toEqual([
      { value: 'student-3', label: 'Carla', studentNumber: '45678', email: 'student-3@utn.test' },
    ]);
  });

  it('reads a blank student number as missing', () => {
    const store = setup();
    participants.set(pageOf([{ ...student('student-4', 'Dani'), studentNumber: '   ' }]));

    TestBed.tick();
    store.load();

    expect(store.studentOptions()[0].studentNumber).toBeNull();
  });

  it('reads one small page of students and never walks the rest', () => {
    const store = setup();

    participants.set(pageOf([student('a', 'Ana')], 0, 50));
    TestBed.tick();

    expect(store.studentOptions().map(o => o.value)).toEqual(['a']);
    expect(pageFn()).toBe(0);
    expect(sizeFn()).toBe(20);
  });

  describe('student search', () => {
    beforeEach(() => vi.useFakeTimers());
    afterEach(() => vi.useRealTimers());

    it('sends the term to the backend once typing pauses', () => {
      const store = setup();

      store.searchStudents('an');
      store.searchStudents('ana');
      vi.advanceTimersByTime(299);
      expect(searchFn()).toBe('');

      vi.advanceTimersByTime(1);
      expect(searchFn()).toBe('ana');
    });

    it('trims the term and ignores one that did not change', () => {
      const store = setup();
      store.searchStudents('ana');
      vi.advanceTimersByTime(300);

      store.searchStudents('  ana ');
      store.searchStudents('');
      store.searchStudents('ana');
      vi.advanceTimersByTime(300);

      expect(searchFn()).toBe('ana');
    });

    it('drops a pending search when the store is destroyed', () => {
      const store = setup();
      store.searchStudents('ana');

      TestBed.resetTestingModule();
      vi.advanceTimersByTime(300);

      expect(searchFn()).toBe('');
    });
  });

  it('keeps the names it has seen after the search moves on', () => {
    moderators.list.mockReturnValue(of(historyOf([moderator('1')])));
    const store = setup();
    participants.set(pageOf([student('student-1', 'Ana')]));
    TestBed.tick();
    store.load();

    participants.set(pageOf([student('other', 'Zoe')]));
    TestBed.tick();

    expect(store.rows()[0].studentName).toBe('Ana');
    expect(store.studentOptions().map(o => o.label)).toEqual(['Zoe']);
  });

  it('prefers the name the backend sends over the ones it has seen', () => {
    moderators.list.mockReturnValue(
      of(
        historyOf([
          moderator('1', { studentName: 'Ana Perez' }),
          moderator('2', { studentName: null }),
          moderator('3'),
        ]),
      ),
    );
    const store = setup();
    participants.set(pageOf([student('student-1', 'Ana (search)'), student('student-2', 'Beto')]));
    TestBed.tick();

    store.load();

    expect(store.rows().map(r => r.studentName)).toEqual(['Ana Perez', 'Beto', null]);
  });

  it('asks the backend again from the first page for a search, a status or an order', () => {
    const store = setup();
    store.load();
    store.selectPage(2);
    expect(store.page()).toBe(2);

    store.setSearch('  ana ');
    expect(moderators.list).toHaveBeenLastCalledWith(
      'cohort-1',
      expect.objectContaining({ search: 'ana', page: 0 }),
    );

    store.selectPage(1);
    store.setStatus('REVOKED');
    expect(moderators.list).toHaveBeenLastCalledWith(
      'cohort-1',
      expect.objectContaining({ status: 'REVOKED', search: 'ana', page: 0 }),
    );

    store.setSort('STUDENT', 'ASC');
    expect(moderators.list).toHaveBeenLastCalledWith(
      'cohort-1',
      expect.objectContaining({ sort: 'STUDENT', direction: 'ASC', page: 0 }),
    );
  });

  it('asks the backend for the page it moves to, with the same size', () => {
    const store = setup();
    store.load();

    store.selectPage(2);

    expect(moderators.list).toHaveBeenLastCalledWith(
      'cohort-1',
      expect.objectContaining({ page: 2, size: PAGE_SIZE.dense }),
    );
  });

  it('asks the backend again from the first page with a new page size', () => {
    const store = setup();
    store.load();
    store.selectPage(2);

    store.setPageSize(50);

    expect(store.page()).toBe(0);
    expect(store.pageSize()).toBe(50);
    expect(moderators.list).toHaveBeenLastCalledWith(
      'cohort-1',
      expect.objectContaining({ page: 0, size: 50 }),
    );
  });

  it('ignores the page size already active, without asking the backend again', () => {
    const store = setup();
    store.load();
    store.selectPage(2);
    const calls = moderators.list.mock.calls.length;

    store.setPageSize(PAGE_SIZE.dense);

    expect(moderators.list).toHaveBeenCalledTimes(calls);
    expect(store.page()).toBe(2);
  });

  it('clamps sizes exceeding 50 to the maximum', () => {
    const store = setup();
    store.load();
    store.selectPage(2);

    store.setPageSize(100);

    expect(store.page()).toBe(0);
    expect(store.pageSize()).toBe(50);
    expect(moderators.list).toHaveBeenLastCalledWith(
      'cohort-1',
      expect.objectContaining({ page: 0, size: 50 }),
    );
  });

  it('ignores non-finite sizes and truncates decimals', () => {
    const store = setup();
    store.load();
    store.selectPage(2);
    const calls = moderators.list.mock.calls.length;

    store.setPageSize(Number.NaN);
    expect(store.pageSize()).toBe(PAGE_SIZE.dense);
    expect(store.page()).toBe(2);
    expect(moderators.list).toHaveBeenCalledTimes(calls);

    store.setPageSize(14.6);
    expect(store.pageSize()).toBe(14);
    expect(store.page()).toBe(0);
  });

  it('clamps stored preference on startup if it exceeds the backend limit', () => {
    localStorage.setItem('tpi.pageSize.community.moderators', '100');
    const store = setup();
    expect(store.pageSize()).toBe(20);
    expect(localStorage.getItem('tpi.pageSize.community.moderators')).toBe('20');
  });

  it('keeps the total and the active students of the whole cohort from the page', () => {
    moderators.list.mockReturnValue(
      of({ ...historyOf([moderator('1')]), total: 37, activeStudentIds: ['student-9'] }),
    );
    const store = setup();
    store.load();

    expect(store.total()).toBe(37);
    expect([...store.activeStudentIds()]).toEqual(['student-9']);
  });

  it('drops the answer of a load that a newer one overtook', () => {
    const slow = new Subject<ModeratorPage>();
    moderators.list
      .mockReturnValueOnce(slow)
      .mockReturnValueOnce(of(historyOf([moderator('new')])));
    const store = setup();
    store.load();
    store.setSearch('ana');

    slow.next(historyOf([moderator('old')]));

    expect(store.rows().map(r => r.id)).toEqual(['new']);
  });

  it('keeps the history when the student search fails', () => {
    moderators.list.mockReturnValue(of(historyOf([moderator('1')])));
    const store = setup();
    store.load();

    participants.error.set(new HttpErrorResponse({ status: 503 }));

    expect(store.loadError()).toBeNull();
    expect(store.studentsError()).toBe('community.errors.load.unavailable');
    expect(store.rows().length).toBe(1);
  });

  it('sets the load error key when the list fails', () => {
    moderators.list.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    const store = setup();

    store.load();

    expect(store.loadError()).toBe('community.errors.load.unavailable');
    expect(store.rows()).toEqual([]);
    expect(store.loading()).toBe(false);
  });

  it('assigns and adds the returned moderator without listing again', async () => {
    const store = setup();
    const listCallsBefore = moderators.list.mock.calls.length;
    const saving: boolean[] = [];
    moderators.assign.mockImplementation(() => {
      saving.push(store.saving());
      return of(moderator('new', { studentUserId: 'student-1' }));
    });

    const ok = await store.assign({ studentUserId: 'student-1', reason: 'helps' });

    expect(ok).toBe(true);
    expect(moderators.assign).toHaveBeenCalledWith('cohort-1', {
      studentUserId: 'student-1',
      reason: 'helps',
    });
    expect(saving).toEqual([true]);
    expect(store.saving()).toBe(false);
    expect(moderators.list).toHaveBeenCalledTimes(listCallsBefore);
    expect(store.rows().find(r => r.id === 'new')?.status).toBe('active');
    expect(store.total()).toBe(1);
    expect(store.activeStudentIds().has('student-1')).toBe(true);
  });

  it('keeps a full first page at its size when it adds the new moderator on top', async () => {
    const full = Array.from({ length: PAGE_SIZE.dense }, (_, i) => moderator(String(i)));
    moderators.list.mockReturnValue(of({ ...historyOf(full), total: 25 }));
    const store = setup();
    store.load();

    await store.assign({ studentUserId: 'student-new' });

    expect(store.rows().map(r => r.id)).toEqual([
      'new',
      ...full.slice(0, PAGE_SIZE.dense - 1).map(m => m.id),
    ]);
    expect(store.total()).toBe(26);
  });

  it('lists the first page again with the new size when the page size changes', () => {
    const store = setup();
    store.selectPage(2);
    moderators.list.mockClear();

    store.setPageSize(50);

    expect(store.pageSize()).toBe(50);
    expect(store.page()).toBe(0);
    expect(moderators.list).toHaveBeenCalledWith(
      'cohort-1',
      expect.objectContaining({ page: 0, size: 50 }),
    );
  });

  it('lists the page again after assigning when only the backend knows where the row lands', async () => {
    const store = setup();
    store.setSearch('ana');
    const listCallsBefore = moderators.list.mock.calls.length;

    await store.assign({ studentUserId: 'student-new' });

    expect(moderators.list).toHaveBeenCalledTimes(listCallsBefore + 1);
  });

  it('leaves a revoked-only history as it is after assigning', async () => {
    const store = setup();
    store.setStatus('REVOKED');
    const listCallsBefore = moderators.list.mock.calls.length;

    await store.assign({ studentUserId: 'student-new' });

    expect(moderators.list).toHaveBeenCalledTimes(listCallsBefore);
    expect(store.rows()).toEqual([]);
    expect(store.total()).toBe(0);
    expect(store.activeStudentIds().has('student-new')).toBe(true);
  });

  it('ignores a second assign while the first one is still running', async () => {
    const pending = new Subject<CohortModerator>();
    moderators.assign.mockReturnValue(pending);
    const store = setup();

    const first = store.assign({ studentUserId: 'student-1', reason: 'helps' });
    const second = await store.assign({ studentUserId: 'student-1', reason: 'helps' });
    pending.next(moderator('new'));
    pending.complete();

    expect(second).toBe(false);
    expect(await first).toBe(true);
    expect(moderators.assign).toHaveBeenCalledTimes(1);
  });

  it('routes an assign 409 to the student field', async () => {
    moderators.assign.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
    const store = setup();

    const ok = await store.assign({ studentUserId: 'student-1' });

    expect(ok).toBe(false);
    expect(store.fieldErrors().student).toBe('community.errors.assign.conflict');
    expect(store.saving()).toBe(false);
    expect(moderators.list).not.toHaveBeenCalled();
  });

  it('routes an assign 422 to the field the backend names', async () => {
    moderators.assign.mockReturnValue(throwError(() => invalid('expires_at')));
    const store = setup();

    await store.assign({ studentUserId: 'student-1', expiresAt: '2020-01-01T00:00:00Z' });

    expect(store.fieldErrors().expiresAt).toBe('community.errors.field.expiresAt');
  });

  it('routes an assign 422 on reason to the reason field', async () => {
    moderators.assign.mockReturnValue(throwError(() => invalid('reason')));
    const store = setup();

    await store.assign({ studentUserId: 'student-1' });

    expect(store.fieldErrors().reason).toBe('community.errors.field.moderatorReason');
  });

  it('keeps other assign failures out of the fields', async () => {
    moderators.assign.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    const store = setup();

    await store.assign({ studentUserId: 'student-1' });

    expect(store.fieldErrors()).toEqual({});
    expect(store.actionError()).toBe('community.errors.assign.server');
  });

  it('clears field errors', async () => {
    moderators.assign.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
    const store = setup();
    await store.assign({ studentUserId: 'student-1' });

    store.clearFieldErrors();

    expect(store.fieldErrors()).toEqual({});
    expect(store.actionError()).toBeNull();
  });

  it('revokes and marks the row revoked without listing again', async () => {
    moderators.list.mockReturnValue(
      of(historyOf([moderator('1', { studentUserId: 'student-1' })])),
    );
    const store = setup();
    store.load();
    const listCallsBefore = moderators.list.mock.calls.length;

    const ok = await store.revoke('student-1', 'left the course');

    expect(ok).toBe(true);
    expect(moderators.revoke).toHaveBeenCalledWith('cohort-1', 'student-1', {
      revocationReason: 'left the course',
    });
    expect(moderators.list).toHaveBeenCalledTimes(listCallsBefore);
    const row = store.rows().find(r => r.id === '1');
    expect(row?.status).toBe('revoked');
    expect(row?.revokedByUserId).toBe('prof-1');
    expect(row?.revocationReason).toBe('left the course');
    expect(store.total()).toBe(1);
    expect(store.activeStudentIds().has('student-1')).toBe(false);
    expect(store.saving()).toBe(false);
  });

  it('lists the page again after revoking when the row leaves an active-only history', async () => {
    moderators.list.mockReturnValue(
      of(historyOf([moderator('1', { studentUserId: 'student-1' })])),
    );
    const store = setup();
    store.setStatus('ACTIVE');
    const listCallsBefore = moderators.list.mock.calls.length;

    await store.revoke('student-1', 'left the course');

    expect(moderators.list).toHaveBeenCalledTimes(listCallsBefore + 1);
  });

  it('leaves an expired-only history as it is after revoking', async () => {
    const store = setup();
    store.setStatus('EXPIRED');
    const listCallsBefore = moderators.list.mock.calls.length;

    await store.revoke('student-1', 'left the course');

    expect(moderators.list).toHaveBeenCalledTimes(listCallsBefore);
  });

  it('routes a revoke 404 to the action error, not to a field', async () => {
    moderators.revoke.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
    const store = setup();

    const ok = await store.revoke('student-1', 'x');

    expect(ok).toBe(false);
    expect(store.actionError()).toBe('community.errors.revoke.notFound');
    expect(store.fieldErrors()).toEqual({});
  });

  it('routes a revoke 422 to the revocation reason field', async () => {
    moderators.revoke.mockReturnValue(throwError(() => invalid('revocation_reason')));
    const store = setup();

    await store.revoke('student-1', '');

    expect(store.fieldErrors().revocationReason).toBe('community.errors.field.revocationReason');
    expect(store.actionError()).toBeNull();
  });
});

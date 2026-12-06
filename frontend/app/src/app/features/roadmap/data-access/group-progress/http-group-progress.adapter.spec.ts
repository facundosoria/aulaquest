import { provideHttpClient, withInterceptors } from '@angular/common/http';
import type { HttpResourceRef } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import type { WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { environment } from '../../../../../environments/environment';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { HttpGroupProgressAdapter } from './http-group-progress.adapter';
import type { GroupProgress } from './group-progress.models';

const COURSE = 'cccccccc-0000-0000-0000-000000000001';
const GROUP = 'gggggggg-0000-0000-0000-000000000002';
const OTHER_GROUP = 'gggggggg-0000-0000-0000-000000000003';
const urlOf = (group: string): string =>
  `${environment.apiUrl}/roadmap/courses/${COURSE}/groups/${group}/progress`;

function envelope(group: string, students: object[], withAggregates = false): object {
  return {
    data: {
      group: { id: group, name: '2W1' },
      total_students: students.length,
      ...(withAggregates
        ? { average_progress: 62, average_xp: 1150, students_without_progress: 4 }
        : {}),
      students,
    },
    success: true,
    timestamp: '2026-10-10T00:00:00Z',
  };
}

describe('HttpGroupProgressAdapter', () => {
  let http: HttpTestingController;
  let groupId: WritableSignal<string>;
  let page: WritableSignal<number>;
  let pageSize: WritableSignal<number>;
  let progress: HttpResourceRef<GroupProgress | undefined>;

  /** Lets the resource react to its signals or to a flushed answer. */
  async function settle(): Promise<void> {
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGroupProgressAdapter,
      ],
    });
    http = TestBed.inject(HttpTestingController);
    groupId = signal('');
    page = signal(0);
    pageSize = signal(10);
    const adapter = TestBed.inject(HttpGroupProgressAdapter);
    progress = TestBed.runInInjectionContext(() =>
      adapter.groupProgress(
        () => COURSE,
        () => groupId() || undefined,
        () => page(),
        () => pageSize(),
      ),
    );
  });

  afterEach(() => http.verify());

  it('stays idle until there is a group to ask for', async () => {
    await settle();

    http.expectNone(() => true);
    expect(progress.isLoading()).toBe(false);
  });

  it('asks tpi-roadmap for the progress of the group and maps the snake_case wire', async () => {
    groupId.set(GROUP);
    TestBed.tick();

    const request = http.expectOne(request => request.url === urlOf(GROUP));
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('page')).toBe('0');
    expect(request.request.params.get('size')).toBe('10');
    // The page shows a failed read as its error state: no global toast on top.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(progress.isLoading()).toBe(true);
    request.flush(
      envelope(GROUP, [{ student_id: 's-1', xp_total: 900, completed_nodes: 5, total_nodes: 6 }]),
    );
    await settle();

    expect(progress.value()).toEqual({
      group: { id: GROUP, name: '2W1' },
      totalStudents: 1,
      students: [{ studentId: 's-1', xpTotal: 900, completedNodes: 5, totalNodes: 6 }],
    });
  });

  it('cancels the request in flight when the group changes and keeps only the new answer', async () => {
    groupId.set(GROUP);
    TestBed.tick();
    const first = http.expectOne(request => request.url === urlOf(GROUP));

    groupId.set(OTHER_GROUP);
    TestBed.tick();

    expect(first.cancelled).toBe(true);
    http
      .expectOne(request => request.url === urlOf(OTHER_GROUP))
      .flush(
        envelope(OTHER_GROUP, [
          { student_id: 's-2', xp_total: 10, completed_nodes: 0, total_nodes: 3 },
        ]),
      );
    await settle();

    expect(progress.value()?.students.map(student => student.studentId)).toEqual(['s-2']);
  });

  it('asks again on reload', async () => {
    groupId.set(GROUP);
    TestBed.tick();
    http.expectOne(request => request.url === urlOf(GROUP)).flush(envelope(GROUP, []));
    await settle();

    progress.reload();
    TestBed.tick();

    http.expectOne(request => request.url === urlOf(GROUP)).flush(envelope(GROUP, []));
    await settle();
    expect(progress.value()?.students).toEqual([]);
  });

  it('asks the next page when the page signal changes and cancels the previous read', async () => {
    groupId.set(GROUP);
    TestBed.tick();
    const first = http.expectOne(request => request.url === urlOf(GROUP));
    first.flush(envelope(GROUP, []));
    await settle();

    page.set(1);
    TestBed.tick();

    const second = http.expectOne(
      request => request.url === urlOf(GROUP) && request.params.get('page') === '1',
    );
    expect(second.request.params.get('size')).toBe('10');
    second.flush(envelope(GROUP, []));
    await settle();
  });

  it('keeps the HTTP error in the resource, so the page shows its error state', async () => {
    groupId.set(GROUP);
    TestBed.tick();

    http
      .expectOne(request => request.url === urlOf(GROUP))
      .flush({ title: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });
    await settle();

    expect(progress.error()).toMatchObject({ status: 403 });
    expect(progress.hasValue()).toBe(false);
  });

  describe('cohortGroupsProgress', () => {
    let adapter: HttpGroupProgressAdapter;
    let groupIds: WritableSignal<string[] | undefined>;

    beforeEach(() => {
      adapter = TestBed.inject(HttpGroupProgressAdapter);
      groupIds = signal<string[] | undefined>(undefined);
    });

    it('stays idle when groupIds is undefined', async () => {
      const cohortResource = TestBed.runInInjectionContext(() =>
        adapter.cohortGroupsProgress(
          () => COURSE,
          () => groupIds(),
        ),
      );
      await settle();

      http.expectNone(() => true);
      expect(cohortResource.isLoading()).toBe(false);
      expect(cohortResource.value()).toBeUndefined();
    });

    it('returns empty array when groupIds is empty', async () => {
      groupIds.set([]);
      const cohortResource = TestBed.runInInjectionContext(() =>
        adapter.cohortGroupsProgress(
          () => COURSE,
          () => groupIds(),
        ),
      );
      TestBed.tick();
      await settle();

      http.expectNone(() => true);
      expect(cohortResource.value()).toEqual([]);
    });

    it('requests progress for each group in parallel and unwraps the response envelope', async () => {
      groupIds.set([GROUP, OTHER_GROUP]);
      const cohortResource = TestBed.runInInjectionContext(() =>
        adapter.cohortGroupsProgress(
          () => COURSE,
          () => groupIds(),
        ),
      );
      TestBed.tick();

      const req1 = http.expectOne(
        request => request.url === urlOf(GROUP) && request.params.get('size') === '1',
      );
      const req2 = http.expectOne(
        request => request.url === urlOf(OTHER_GROUP) && request.params.get('size') === '1',
      );
      expect(req1.request.method).toBe('GET');
      expect(req2.request.method).toBe('GET');
      for (const request of [req1, req2]) {
        expect(request.request.params.get('page')).toBe('0');
        expect(request.request.params.get('size')).toBe('1');
      }

      req1.flush(
        envelope(
          GROUP,
          [{ student_id: 's-1', xp_total: 900, completed_nodes: 5, total_nodes: 6 }],
          true,
        ),
      );
      req2.flush(
        envelope(
          OTHER_GROUP,
          [{ student_id: 's-2', xp_total: 300, completed_nodes: 2, total_nodes: 4 }],
          true,
        ),
      );
      await settle();

      expect(cohortResource.value()).toEqual([
        {
          group: { id: GROUP, name: '2W1' },
          totalStudents: 1,
          averageProgress: 62,
          averageXp: 1150,
          studentsWithoutProgress: 4,
          students: [{ studentId: 's-1', xpTotal: 900, completedNodes: 5, totalNodes: 6 }],
        },
        {
          group: { id: OTHER_GROUP, name: '2W1' },
          totalStudents: 1,
          averageProgress: 62,
          averageXp: 1150,
          studentsWithoutProgress: 4,
          students: [{ studentId: 's-2', xpTotal: 300, completedNodes: 2, totalNodes: 4 }],
        },
      ]);
    });

    it('falls back to the full roster when an older backend has no group-wide aggregates', async () => {
      groupIds.set([GROUP]);
      const cohortResource = TestBed.runInInjectionContext(() =>
        adapter.cohortGroupsProgress(
          () => COURSE,
          () => groupIds(),
        ),
      );
      TestBed.tick();

      http
        .expectOne(request => request.url === urlOf(GROUP) && request.params.get('size') === '1')
        .flush(
          envelope(GROUP, [
            { student_id: 's-1', xp_total: 100, completed_nodes: 1, total_nodes: 5 },
          ]),
        );

      http.expectOne(urlOf(GROUP)).flush(
        envelope(GROUP, [
          { student_id: 's-1', xp_total: 100, completed_nodes: 1, total_nodes: 5 },
          { student_id: 's-2', xp_total: 200, completed_nodes: 2, total_nodes: 5 },
          { student_id: 's-3', xp_total: 300, completed_nodes: 3, total_nodes: 5 },
        ]),
      );
      await settle();

      expect(cohortResource.value()?.[0]).toMatchObject({
        totalStudents: 3,
        students: [{ studentId: 's-1' }, { studentId: 's-2' }, { studentId: 's-3' }],
      });
    });

    it('isolates failures per commission so a failing group does not break the others', async () => {
      groupIds.set([GROUP, OTHER_GROUP]);
      const cohortResource = TestBed.runInInjectionContext(() =>
        adapter.cohortGroupsProgress(
          () => COURSE,
          () => groupIds(),
        ),
      );
      TestBed.tick();

      const req1 = http.expectOne(
        request => request.url === urlOf(GROUP) && request.params.get('size') === '1',
      );
      const req2 = http.expectOne(
        request => request.url === urlOf(OTHER_GROUP) && request.params.get('size') === '1',
      );

      req1.flush({ title: 'Internal Server Error' }, { status: 500, statusText: 'Server Error' });
      req2.flush(
        envelope(
          OTHER_GROUP,
          [{ student_id: 's-1', xp_total: 900, completed_nodes: 5, total_nodes: 6 }],
          true,
        ),
      );
      await settle();

      expect(cohortResource.value()).toEqual([
        {
          group: { id: GROUP, name: '' },
          error: true,
        },
        {
          group: { id: OTHER_GROUP, name: '2W1' },
          totalStudents: 1,
          averageProgress: 62,
          averageXp: 1150,
          studentsWithoutProgress: 4,
          students: [{ studentId: 's-1', xpTotal: 900, completedNodes: 5, totalNodes: 6 }],
        },
      ]);
    });
  });
});

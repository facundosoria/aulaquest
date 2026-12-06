import { TestBed } from '@angular/core/testing';

import { Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { PendingCorrectionQueue } from './pending-correction-queue';
import {
  PendingCorrection,
  PendingCorrectionsService,
  PendingQueuePage,
  PendingQueueQuery,
  PendingScope,
} from './pending-corrections.service';

const attempt = (attemptId: string): PendingCorrection => ({
  attemptId,
  challengeId: 'c1',
  challengeTitle: 'Loops',
  contentType: 'PRACTICAL',
  studentId: 's1',
  studentName: 'Ana',
  attemptNumber: 1,
  submittedAt: null,
});

const result = (ids: string[], total = ids.length): PendingQueuePage => ({
  items: ids.map(attempt),
  total,
});

describe('PendingCorrectionQueue', () => {
  const page = vi.fn();
  const scope: PendingScope = { cohortId: 'course-1', challenges: [], students: new Map() };
  const query: PendingQueueQuery = {
    cohortId: 'course-1',
    page: 0,
    size: 2,
    sort: 'submitted_at_asc',
    challengeIds: [],
    studentIds: [],
    matchAny: false,
  };
  const ids = (queue: PendingCorrectionQueue): string[] =>
    queue.items().map(item => item.attemptId);

  const queue = (): PendingCorrectionQueue => TestBed.inject(PendingCorrectionQueue);
  const start = (list: string[], total = list.length, at: PendingQueueQuery = query): void =>
    queue().start(scope, at, list.map(attempt), total);

  beforeEach(() => {
    page.mockReset();
    TestBed.configureTestingModule({
      providers: [{ provide: PendingCorrectionsService, useValue: { page } }],
    });
  });

  it('starts with the list: every attempt is a member and the course is known', () => {
    start(['a1', 'a2']);

    expect(ids(queue())).toEqual(['a1', 'a2']);
    expect(queue().isMember('a1')).toBe(true);
    expect(queue().isMember('other')).toBe(false);
    expect(queue().isMember(null)).toBe(false);
    expect(queue().cohortId()).toBe('course-1');
  });

  it('forgets everything when it is cleared', () => {
    start(['a1']);

    queue().clear();

    expect(ids(queue())).toEqual([]);
    expect(queue().isMember('a1')).toBe(false);
    expect(queue().cohortId()).toBeNull();
    expect(queue().total()).toBe(0);
  });

  it('knows how far into the whole queue the page is and whether there are more pages', () => {
    start(['a3', 'a4'], 5, { ...query, page: 1 });

    expect(queue().total()).toBe(5);
    expect(queue().offset()).toBe(2);
    expect(queue().hasPreviousPage()).toBe(true);
    expect(queue().hasNextPage()).toBe(true);

    start(['a5'], 5, { ...query, page: 2 });
    expect(queue().hasNextPage()).toBe(false);
  });

  it('queueAdvancesIntoTheNextPage', () => {
    start(['a1', 'a2'], 4);
    page.mockReturnValue(of(result(['a3', 'a4'], 4)));
    let first: PendingCorrection | null | undefined;

    queue()
      .next()
      .subscribe(value => (first = value));

    expect(page).toHaveBeenCalledWith({ ...query, page: 1 }, scope);
    expect(first?.attemptId).toBe('a3');
    expect(ids(queue())).toEqual(['a3', 'a4']);
    expect(queue().offset()).toBe(2);
    expect(queue().isMember('a1')).toBe(true);
    expect(queue().isMember('a4')).toBe(true);
  });

  it('queueGoesBackIntoThePreviousPage', () => {
    start(['a3', 'a4'], 4, { ...query, page: 1 });
    page.mockReturnValue(of(result(['a1', 'a2'], 4)));
    let last: PendingCorrection | null | undefined;

    queue()
      .previous()
      .subscribe(value => (last = value));

    expect(page).toHaveBeenCalledWith({ ...query, page: 0 }, scope);
    expect(last?.attemptId).toBe('a2');
    expect(queue().offset()).toBe(0);
  });

  it('does not read before the first page nor without a walk', () => {
    start(['a1', 'a2'], 4);
    let moved: PendingCorrection | null | undefined;

    queue()
      .previous()
      .subscribe(value => (moved = value));

    expect(page).not.toHaveBeenCalled();
    expect(moved).toBeNull();
  });

  it('keeps the page when the neighbour page cannot be read', () => {
    start(['a1', 'a2'], 4);
    page.mockReturnValue(throwError(() => new Error('offline')));
    const error = vi.fn();

    queue().next().subscribe({ error });

    expect(error).toHaveBeenCalled();
    expect(ids(queue())).toEqual(['a1', 'a2']);
    expect(queue().offset()).toBe(0);
  });

  it('drops a corrected attempt from the pending list but keeps it as a member', () => {
    start(['a1', 'a2', 'a3']);
    page.mockReturnValue(of(result(['a1', 'a3'])));

    queue().refresh();

    expect(ids(queue())).toEqual(['a1', 'a3']);
    expect(queue().isMember('a2')).toBe(true);
  });

  it('adds an attempt that became pending meanwhile to the walk, so its review keeps the bar', () => {
    start(['a1']);
    page.mockReturnValue(of(result(['a1', 'new'])));

    queue().refresh();

    expect(ids(queue())).toEqual(['a1', 'new']);
    expect(queue().isMember('new')).toBe(true);
  });

  it('refreshes the page the walk is on, with the same filters', () => {
    start(['a3', 'a4'], 4, { ...query, page: 1, studentIds: ['s1'] });
    page.mockReturnValue(of(result(['a3', 'a4'], 4)));

    queue().refresh();

    expect(page).toHaveBeenCalledWith({ ...query, page: 1, studentIds: ['s1'] }, scope);
  });

  it('keeps the list when the read fails', () => {
    start(['a1']);
    page.mockReturnValue(throwError(() => new Error('offline')));

    queue().refresh();

    expect(ids(queue())).toEqual(['a1']);
  });

  it('ignores the answer of a read that a newer one replaced', () => {
    start(['a1', 'a2']);
    const first = new Subject<PendingQueuePage>();
    page.mockReturnValueOnce(first).mockReturnValueOnce(of(result(['a2'])));

    queue().refresh();
    queue().refresh();
    first.next(result(['a1', 'a2']));

    expect(ids(queue())).toEqual(['a2']);
  });

  it('does not read anything without a walk in progress', () => {
    queue().refresh();

    expect(page).not.toHaveBeenCalled();
  });
});

import { describe, expect, it } from 'vitest';

import type { GroupProgress } from './group-progress.models';
import { summarizeGroupProgress } from './group-progress-summary';

describe('summarizeGroupProgress', () => {
  it('returns zeroes for an empty group with no students', () => {
    const progress: GroupProgress = {
      group: { id: 'g-1', name: '2W1' },
      totalStudents: 0,
      students: [],
    };

    const summary = summarizeGroupProgress(progress);

    expect(summary).toEqual({
      group: { id: 'g-1', name: '2W1' },
      totalStudents: 0,
      averageProgress: 0,
      averageXp: 0,
      studentsWithoutProgress: 0,
    });
  });

  it('uses group-wide aggregates instead of calculating from only the requested page', () => {
    const progress: GroupProgress = {
      group: { id: 'g-1', name: '2W1' },
      totalStudents: 240,
      averageProgress: 62,
      averageXp: 1150,
      studentsWithoutProgress: 4,
      students: [{ studentId: 's-1', xpTotal: 0, completedNodes: 0, totalNodes: 5 }],
      page: 0,
      size: 1,
      totalElements: 240,
      totalPages: 240,
    };

    expect(summarizeGroupProgress(progress)).toMatchObject({
      totalStudents: 240,
      averageProgress: 62,
      averageXp: 1150,
      studentsWithoutProgress: 4,
    });
  });

  it('excludes students with totalNodes === 0 from the average progress calculation', () => {
    const progress: GroupProgress = {
      group: { id: 'g-1', name: '2W1' },
      totalStudents: 2,
      students: [
        { studentId: 's-1', xpTotal: 100, completedNodes: 0, totalNodes: 0 },
        { studentId: 's-2', xpTotal: 200, completedNodes: 5, totalNodes: 10 },
      ],
    };

    const summary = summarizeGroupProgress(progress);

    expect(summary.averageProgress).toBe(50);
    expect(summary.averageXp).toBe(150);
    expect(summary.studentsWithoutProgress).toBe(1);
    expect(summary.totalStudents).toBe(2);
  });

  it('rounds average progress and average XP to the nearest integer', () => {
    const progress: GroupProgress = {
      group: { id: 'g-1', name: '2W1' },
      totalStudents: 3,
      students: [
        { studentId: 's-1', xpTotal: 100, completedNodes: 1, totalNodes: 3 },
        { studentId: 's-2', xpTotal: 100, completedNodes: 1, totalNodes: 3 },
        { studentId: 's-3', xpTotal: 105, completedNodes: 1, totalNodes: 3 },
      ],
    };

    const summary = summarizeGroupProgress(progress);

    expect(summary.averageProgress).toBe(33);
    expect(summary.averageXp).toBe(102);
    expect(summary.studentsWithoutProgress).toBe(0);
  });

  it('handles groups where all students have no progress', () => {
    const progress: GroupProgress = {
      group: { id: 'g-1', name: '2W1' },
      totalStudents: 2,
      students: [
        { studentId: 's-1', xpTotal: 0, completedNodes: 0, totalNodes: 5 },
        { studentId: 's-2', xpTotal: 50, completedNodes: 0, totalNodes: 10 },
      ],
    };

    const summary = summarizeGroupProgress(progress);

    expect(summary.averageProgress).toBe(0);
    expect(summary.averageXp).toBe(25);
    expect(summary.studentsWithoutProgress).toBe(2);
  });

  it('returns 0 average progress if every student has totalNodes === 0', () => {
    const progress: GroupProgress = {
      group: { id: 'g-1', name: '2W1' },
      totalStudents: 1,
      students: [{ studentId: 's-1', xpTotal: 30, completedNodes: 0, totalNodes: 0 }],
    };

    const summary = summarizeGroupProgress(progress);

    expect(summary.averageProgress).toBe(0);
    expect(summary.averageXp).toBe(30);
    expect(summary.studentsWithoutProgress).toBe(1);
  });
});

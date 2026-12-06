import { describe, expect, it } from 'vitest';

import {
  difusionTargets,
  groupDifusionPeople,
  isInCourses,
  recipientCourseId,
} from './chat-difusion-people.logic';
import { PanelPersonRow } from './chat-panel.models';

function row(userId: string, name: string, courseId: string | null, tag = ''): PanelPersonRow {
  return {
    userId,
    name,
    legajo: null,
    role: 'STUDENT',
    kind: 'STUDENT_TEACHER',
    access: 'OPEN',
    existingConversationId: null,
    unread: 0,
    muted: false,
    courseId,
    courseTag: tag,
  };
}

const ACTIVE = new Map([
  ['piv', 'Programación IV'],
  ['mat', 'Matemática'],
]);

describe('groupDifusionPeople', () => {
  it('lists a person who shares two courses once, with both courses', () => {
    const people = groupDifusionPeople(
      [row('ana', 'Ana', 'piv', 'PIV'), row('ana', 'Ana', 'mat', 'MAT'), row('bea', 'Bea', 'piv')],
      ACTIVE,
    );

    expect(people.map(person => person.userId)).toEqual(['ana', 'bea']);
    expect(people[0].courses).toEqual([
      { id: 'piv', name: 'Programación IV', tag: 'PIV' },
      { id: 'mat', name: 'Matemática', tag: 'MAT' },
    ]);
  });

  it('keeps one course when the same pair is listed twice', () => {
    const people = groupDifusionPeople(
      [row('ana', 'Ana', 'piv', 'PIV'), row('ana', 'Ana', 'piv', 'PIV')],
      ACTIVE,
    );

    expect(people).toHaveLength(1);
    expect(people[0].courses).toHaveLength(1);
  });

  it('drops rows without a course and rows of a course that is not active', () => {
    const people = groupDifusionPeople(
      [row('admin', 'Ada', null), row('old', 'Old', 'ended'), row('ana', 'Ana', 'piv')],
      ACTIVE,
    );

    expect(people.map(person => person.userId)).toEqual(['ana']);
  });

  it('does not list a person whose only courses are inactive', () => {
    const people = groupDifusionPeople(
      [row('ana', 'Ana', 'ended'), row('ana', 'Ana', 'piv')],
      ACTIVE,
    );

    expect(people[0].courses.map(course => course.id)).toEqual(['piv']);
  });
});

describe('isInCourses', () => {
  const [ana] = groupDifusionPeople([row('ana', 'Ana', 'piv'), row('ana', 'Ana', 'mat')], ACTIVE);

  it('keeps everybody when no course is selected', () => {
    expect(isInCourses(ana, new Set())).toBe(true);
  });

  it('keeps a person who shares any selected course', () => {
    expect(isInCourses(ana, new Set(['mat']))).toBe(true);
    expect(isInCourses(ana, new Set(['other']))).toBe(false);
  });
});

describe('recipientCourseId', () => {
  const [ana] = groupDifusionPeople([row('ana', 'Ana', 'piv'), row('ana', 'Ana', 'mat')], ACTIVE);

  it('prefers the filtered course', () => {
    expect(recipientCourseId(ana, new Set(['mat']))).toBe('mat');
  });

  it('falls back to the first active course', () => {
    expect(recipientCourseId(ana, new Set())).toBe('piv');
    expect(recipientCourseId(ana, new Set(['other']))).toBe('piv');
  });
});

describe('difusionTargets', () => {
  it('sends each checked person once, through an active course', () => {
    // `ended` comes first in the directory, as it did before the fix.
    const people = groupDifusionPeople(
      [
        row('ana', 'Ana', 'ended'),
        row('ana', 'Ana', 'piv'),
        row('ana', 'Ana', 'mat'),
        row('bea', 'Bea', 'piv'),
        row('cai', 'Cai', 'mat'),
      ],
      ACTIVE,
    );

    const targets = difusionTargets(people, new Set(['ana', 'bea']), new Set());

    expect(targets).toEqual([
      { userId: 'ana', courseId: 'piv' },
      { userId: 'bea', courseId: 'piv' },
    ]);
  });

  it('ignores checked people that are no longer listed', () => {
    const people = groupDifusionPeople([row('ana', 'Ana', 'piv')], ACTIVE);

    expect(difusionTargets(people, new Set(['ana', 'gone']), new Set())).toEqual([
      { userId: 'ana', courseId: 'piv' },
    ]);
  });

  it('writes through the filtered course', () => {
    const people = groupDifusionPeople(
      [row('ana', 'Ana', 'piv'), row('ana', 'Ana', 'mat')],
      ACTIVE,
    );

    expect(difusionTargets(people, new Set(['ana']), new Set(['mat']))).toEqual([
      { userId: 'ana', courseId: 'mat' },
    ]);
  });
});

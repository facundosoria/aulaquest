import { signal } from '@angular/core';

import { spanishI18n } from '../../../../../core/i18n/i18n-testing';

import { StudentActivitySummary } from '../../../data-access/reports.models';

import { AttentionState, createAttentionState } from './teacher-panel.attention-state';
import { StudentIdentity } from './teacher-panel.models';

/** The instant every test counts the days from. */
const NOW = Date.parse('2026-11-10T12:00:00Z');

const student = (overrides: Partial<StudentActivitySummary> = {}): StudentActivitySummary => ({
  courseId: 'CURS-1',
  studentId: 'stu-1',
  lastActivityAt: new Date(NOW - 86_400_000).toISOString(),
  attempts: 10,
  passed: 8,
  failed: 2,
  livesExhausted: 0,
  riskLevel: 'GREEN',
  riskFactors: null,
  riskComputedAt: null,
  previousRiskLevel: null,
  ...overrides,
});

/** Students out of lives: every one of them needs attention, with the same urgency. */
const needing = (count: number): StudentActivitySummary[] =>
  Array.from({ length: count }, (_, index) =>
    student({ studentId: `need-${index}`, currentLives: 0 }),
  );

describe('createAttentionState', () => {
  const students = signal<StudentActivitySummary[]>([]);
  const identities = signal<ReadonlyMap<string, StudentIdentity>>(new Map());
  const visible = signal<string[]>([]);

  const build = (): AttentionState =>
    createAttentionState({
      students,
      identities,
      visibleStudentIds: visible,
      rowIdOf: candidate => candidate.studentId,
      i18n: spanishI18n(),
      now: () => NOW,
    });

  beforeEach(() => {
    students.set([]);
    identities.set(new Map());
    visible.set([]);
  });

  it('attentionState_moreStudentsThanTheBlockLists_cutsTheRowsAndKeepsTheTotal', () => {
    // GIVEN
    students.set([...needing(12), student({ studentId: 'fine' })]);

    // WHEN
    const state = build();

    // THEN: the block lists eight
    expect(state.total()).toBe(12);
    expect(state.rows().length).toBe(8);
    expect(state.rows()[0].id).toBe('need-0');
  });

  it('attentionState_namesArrive_theRowsTakeThem', () => {
    // GIVEN
    students.set(needing(1));
    const state = build();
    expect(state.rows()[0].name).toBe('Alumno sin datos de cuenta');

    // WHEN
    identities.set(new Map([['need-0', { name: 'Rosa Rojo', email: null, legajo: null }]]));

    // THEN
    expect(state.rows()[0].name).toBe('Rosa Rojo');
  });

  it('attentionState_noPageOfTheTableOnScreen_asksForTheNamesOfEveryStudentListed', () => {
    // GIVEN: the table is not drawn (e.g. a risk filter that matches nobody), so nobody else asks
    students.set(needing(10));

    // WHEN
    const state = build();

    // THEN: the eight most urgent ones, the ones the block lists
    expect(state.idsOffThePage()).toEqual([
      'need-0',
      'need-1',
      'need-2',
      'need-3',
      'need-4',
      'need-5',
      'need-6',
      'need-7',
    ]);
  });

  it('attentionState_aNameOfTheBlockStillBeingLookedUp_isPending', () => {
    // GIVEN
    students.set([...needing(2), student({ studentId: 'fine' })]);
    const pending = signal<ReadonlySet<string>>(new Set(['need-1']));
    const state = createAttentionState({
      students,
      identities,
      visibleStudentIds: visible,
      namePending: id => pending().has(id),
      rowIdOf: candidate => candidate.studentId,
      i18n: spanishI18n(),
      now: () => NOW,
    });
    expect(state.namesPending()).toBe(true);

    // WHEN: the only one pending is a student the block does not list
    pending.set(new Set(['fine']));

    // THEN
    expect(state.namesPending()).toBe(false);
  });

  it('attentionState_courseOfEachStudent_isSaidByTheRowsWhenGiven', () => {
    // GIVEN: the panel of the platform names the course of every row
    students.set([
      student({ courseId: 'CURS-1', studentId: 'need-0', currentLives: 0 }),
      student({ courseId: 'CURS-2', studentId: 'need-0', currentLives: 0 }),
    ]);
    const courses = new Map([
      ['CURS-1', 'Programación IV'],
      ['CURS-2', 'Redes'],
    ]);

    // WHEN
    const state = createAttentionState({
      students,
      identities,
      visibleStudentIds: visible,
      rowIdOf: candidate => `${candidate.courseId}|${candidate.studentId}`,
      courseOf: candidate => courses.get(candidate.courseId) ?? '',
      i18n: spanishI18n(),
      now: () => NOW,
    });

    // THEN
    expect(state.rows().map(row => row.course)).toEqual(['Programación IV', 'Redes']);
  });

  it('attentionState_withoutACourse_rowsSayNone', () => {
    // GIVEN / WHEN: inside one course
    students.set(needing(1));

    // THEN
    expect(build().rows()[0].course).toBe('');
  });

  it('attentionState_withoutALookup_isNeverPending', () => {
    // GIVEN / WHEN
    students.set(needing(2));

    // THEN
    expect(build().namesPending()).toBe(false);
  });

  it('attentionState_studentsOfTheBlockOffThePageOnScreen_areTheOnesToLookUp', () => {
    // GIVEN
    students.set(needing(4));
    const state = build();

    // WHEN: the page of the table holds two of the four
    visible.set(['need-0', 'need-2', 'someone-else']);

    // THEN
    expect(state.idsOffThePage()).toEqual(['need-1', 'need-3']);
  });
});

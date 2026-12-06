import { describe, expect, it } from 'vitest';

import { CohortParticipant } from '../../../../courses/data-access/cohort-participant.models';
import { RetestCandidate } from './challenge-retest.models';
import { attemptDirectory, attemptOf, studentDirectory } from './challenge-retest.view';

const candidate = (overrides: Partial<RetestCandidate> = {}): RetestCandidate => ({
  attemptId: 'attempt-1',
  studentId: 'student-1',
  gradingKind: 'ENGINE',
  courseCohortId: 'cohort-1',
  submittedSha: 'a'.repeat(40),
  testsShaUsed: null,
  currentQuality: 60,
  currentRevision: 1,
  outdated: false,
  eligible: true,
  skipReason: null,
  rubricOutdated: false,
  ...overrides,
});

const participant = (overrides: Partial<CohortParticipant> = {}): CohortParticipant => ({
  id: 'participant-1',
  userId: 'student-1',
  fullName: 'Ana Pérez',
  email: 'ana@example.com',
  role: 'STUDENT',
  status: 'VALIDATED',
  studentNumber: '12345',
  ...overrides,
});

describe('challenge retest view', () => {
  describe('studentDirectory', () => {
    it('names each attempt with the roster of its cohort and keeps the legajo', () => {
      const directory = studentDirectory([candidate()], [participant()]);

      expect(directory.get('attempt-1')).toEqual({ name: 'Ana Pérez', studentNumber: '12345' });
    });

    it('falls back to the email of the roster when it has no name and leaves out unknown students', () => {
      const withoutName = participant({
        userId: 'student-2',
        fullName: undefined,
        firstName: undefined,
        lastName: undefined,
        studentNumber: undefined,
      });
      const directory = studentDirectory(
        [candidate({ attemptId: 'a2', studentId: 'student-2' }), candidate({ attemptId: 'a3' })],
        [withoutName],
      );

      expect(directory.get('a2')?.name).toBe('ana@example.com');
      expect(directory.get('a2')?.studentNumber).toBeNull();
      expect(directory.has('a3')).toBe(false);
    });
  });

  describe('attemptDirectory', () => {
    it('numbers each attempt inside the submissions of its student', () => {
      const directory = attemptDirectory([
        candidate({ attemptId: 'a1', attemptOrdinal: 1, submittedAt: '2026-10-01T10:00:00Z' }),
        candidate({ attemptId: 'a2', attemptOrdinal: 2, submittedAt: '2026-10-20T10:00:00Z' }),
        candidate({ attemptId: 'a3', studentId: 'student-2', attemptOrdinal: 1 }),
      ]);

      expect(directory.get('a1')).toEqual({
        ordinal: 1,
        total: 2,
        submittedAt: '2026-10-01T10:00:00Z',
        countsForGrade: null,
      });
      expect(directory.get('a2')?.total).toBe(2);
      expect(directory.get('a3')?.total).toBe(1);
    });

    it('degrades when the backend does not send the ordinal or the date', () => {
      const directory = attemptDirectory([candidate()]);

      expect(directory.get('attempt-1')).toEqual({
        ordinal: null,
        total: null,
        submittedAt: null,
        countsForGrade: null,
      });
    });

    it('does not name more attempts than the candidates list contains', () => {
      const directory = attemptDirectory([candidate({ attemptOrdinal: 2 })]);

      expect(directory.get('attempt-1')?.ordinal).toBe(2);
      expect(directory.get('attempt-1')?.total).toBeNull();
    });

    it('never invents which attempt counts for the grade', () => {
      const directory = attemptDirectory([candidate()]);

      expect(directory.get('attempt-1')?.countsForGrade).toBeNull();
    });
  });

  describe('attemptOf', () => {
    it('uses the directory of the candidates when the batch item is there', () => {
      const directory = attemptDirectory([
        candidate({ attemptId: 'attempt-0', attemptOrdinal: 1 }),
        candidate({ attemptId: 'attempt-1', attemptOrdinal: 2 }),
      ]);

      expect(attemptOf(directory, { attemptId: 'attempt-1' })).toEqual({
        ordinal: 2,
        total: 2,
        submittedAt: null,
        countsForGrade: null,
      });
    });

    it('falls back to the optional fields of the item when the candidates are not loaded', () => {
      expect(
        attemptOf(new Map(), {
          attemptId: 'attempt-9',
          attemptOrdinal: 3,
          submittedAt: '2026-10-20T10:00:00Z',
        }),
      ).toEqual({
        ordinal: 3,
        total: null,
        submittedAt: '2026-10-20T10:00:00Z',
        countsForGrade: null,
      });
    });
  });
});

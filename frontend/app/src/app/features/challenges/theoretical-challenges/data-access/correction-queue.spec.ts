import { describe, expect, it } from 'vitest';

import { GradedAnswer, groupQueue, nextToGrade } from './correction-queue';
import { PendingCorrection } from './manual-correction.models';

const item = (
  correctionId: string,
  contentId = 'content-1',
  challengeId?: string,
): PendingCorrection => ({
  correctionId,
  contentId,
  challengeId,
  statement: `Pregunta ${correctionId}`,
  instructions: null,
  rubric: null,
  points: 25,
  answer: 'x',
  gradeScale: 100,
  dueSoon: false,
});

const graded = (answer: PendingCorrection): GradedAnswer => ({
  item: answer,
  points: '20,00',
  feedback: null,
  challengeGraded: false,
});

describe('correction queue (HU123)', () => {
  describe('groupQueue', () => {
    it('groups the answers by content, in the order of the first answer of each', () => {
      const groups = groupQueue(
        [item('a'), item('b', 'content-2'), item('c')],
        [],
        [],
        ['a', 'b', 'c'],
      );

      expect(groups.map(group => group.contentId)).toEqual(['content-1', 'content-2']);
      expect(groups.map(group => group.position)).toEqual([1, 2]);
      expect(groups[0]?.answers.map(answer => answer.item.correctionId)).toEqual(['a', 'c']);
    });

    it('puts the answers to the same question together, in the order each question first showed up', () => {
      const asked = (id: string, statement: string): PendingCorrection => ({
        ...item(id),
        statement,
      });
      const [group] = groupQueue(
        [
          asked('a', 'Polimorfismo'),
          asked('b', 'Herencia'),
          asked('c', 'Polimorfismo'),
          asked('d', 'Herencia'),
        ],
        [],
        [],
        ['a', 'b', 'c', 'd'],
      );

      expect(group?.answers.map(answer => answer.item.correctionId)).toEqual(['a', 'c', 'b', 'd']);
    });

    it('keeps a graded answer in its place instead of moving it to the end', () => {
      const b = item('b');
      const groups = groupQueue([item('a'), item('c')], [], [graded(b)], ['a', 'b', 'c']);

      expect(groups[0]?.answers.map(answer => answer.item.correctionId)).toEqual(['a', 'b', 'c']);
      expect(groups[0]?.answers[1]?.graded).not.toBeNull();
      expect(groups[0]?.pending.map(answer => answer.correctionId)).toEqual(['a', 'c']);
      expect(groups[0]?.gradedCount).toBe(1);
    });

    it('takes the challenge from the answers, or from the counts, and the deadline from the counts', () => {
      const groups = groupQueue(
        [item('a', 'content-1', 'ch-1'), item('b', 'content-2')],
        [
          { contentId: 'content-1', pending: 1, nextDueAt: '2026-10-12T17:00:00Z' },
          { contentId: 'content-2', challengeId: 'ch-2', pending: 1, nextDueAt: null },
        ],
        [],
        ['a', 'b'],
      );

      expect(groups.map(group => group.challengeId)).toEqual(['ch-1', 'ch-2']);
      expect(groups.map(group => group.dueAt)).toEqual(['2026-10-12T17:00:00Z', null]);
      expect(groups.map(group => group.teacherDueAt)).toEqual([null, null]);
    });

    it('HU96: takes the real cutoff and the professor deadline, before the HU82 deadline', () => {
      const [group] = groupQueue(
        [item('a')],
        [
          {
            contentId: 'content-1',
            pending: 1,
            nextDueAt: '2026-10-12T17:00:00Z',
            nextTeacherDueAt: '2026-10-11T18:00:00Z',
            nextEditableUntil: '2026-10-12T16:50:00Z',
          },
        ],
        [],
        ['a'],
      );

      expect(group?.dueAt).toBe('2026-10-12T16:50:00Z');
      expect(group?.teacherDueAt).toBe('2026-10-11T18:00:00Z');
    });
  });

  describe('nextToGrade', () => {
    it('moves forward to the next answer still to grade after the one just graded', () => {
      const [group] = groupQueue(
        [item('a'), item('b'), item('c')],
        [],
        [graded(item('b'))],
        ['a', 'b', 'c'],
      );

      expect(nextToGrade(group, 'a')).toBe('c');
    });

    it('goes back to an earlier answer when none is left after it, and to none when all are graded', () => {
      const [group] = groupQueue([item('a'), item('b')], [], [], ['a', 'b']);
      expect(nextToGrade(group, 'b')).toBe('a');

      const [done] = groupQueue([item('a')], [], [], ['a']);
      expect(nextToGrade(done, 'a')).toBeNull();
    });
  });
});

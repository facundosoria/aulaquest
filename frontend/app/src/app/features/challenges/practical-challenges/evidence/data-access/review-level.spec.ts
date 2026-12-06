import type { CourseIntegrityRow } from './evidence-integrity';
import { compareByAttention, reviewLevel, reviewRank, similarityLevel } from './review-level';

const row = (
  attemptId: string,
  priorityCount: number,
  maxSimilarity: number | null,
): CourseIntegrityRow => ({
  attemptId,
  studentId: attemptId,
  submitted: true,
  reviewSignalCount: priorityCount,
  integritySignalCount: 0,
  priorityCount,
  maxSimilarity,
  similarityStatus: 'DONE',
  origin: 'ENVIRONMENT',
});

describe('review level', () => {
  it('follows the level the backend calibrated over the score', () => {
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: 0.95, similarityLevel: 'LOW' })).toBe(
      'normal',
    );
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: 0.45, similarityLevel: 'MEDIUM' })).toBe(
      'grave',
    );
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: 0.72, similarityLevel: 'HIGH' })).toBe(
      'critical',
    );
    expect(reviewLevel({ priorityCount: 1, maxSimilarity: 0.45, similarityLevel: 'MEDIUM' })).toBe(
      'critical',
    );
    expect(reviewLevel({ priorityCount: 1, maxSimilarity: 0.3, similarityLevel: 'LOW' })).toBe(
      'grave',
    );
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: null, similarityLevel: 'NONE' })).toBe(
      'normal',
    );
  });

  it('falls back to the shared thresholds when an older backend sends only the score', () => {
    expect(similarityLevel({ maxSimilarity: null })).toBe('NONE');
    expect(similarityLevel({ maxSimilarity: 0.59, similarityLevel: null })).toBe('LOW');
    expect(similarityLevel({ maxSimilarity: 0.6 })).toBe('MEDIUM');
    expect(similarityLevel({ maxSimilarity: 0.85 })).toBe('HIGH');
  });

  it('is normal with no signal and no similar submission', () => {
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: null })).toBe('normal');
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: 0.59 })).toBe('normal');
  });

  it('is grave with a signal or a similarity from 60 %', () => {
    expect(reviewLevel({ priorityCount: 1, maxSimilarity: null })).toBe('grave');
    expect(reviewLevel({ priorityCount: 2, maxSimilarity: 0.3 })).toBe('grave');
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: 0.6 })).toBe('grave');
  });

  it('is critical with three signals, a similarity from 85 % or a signal next to a similar submission', () => {
    expect(reviewLevel({ priorityCount: 3, maxSimilarity: null })).toBe('critical');
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: 0.85 })).toBe('critical');
    expect(reviewLevel({ priorityCount: 1, maxSimilarity: 0.6 })).toBe('critical');
  });

  it('is never below grave when the AI grade is held under review', () => {
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: null }, true)).toBe('grave');
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: null }, false)).toBe('normal');
    expect(reviewLevel({ priorityCount: 3, maxSimilarity: null }, true)).toBe('critical');
    expect(reviewLevel({ priorityCount: 0, maxSimilarity: 0.9 }, true)).toBe('critical');
  });

  it('puts a held grade before a grave one of the same level when ordering', () => {
    const rows = [row('b', 1, null), row('a', 0, null)];
    const sorted = [...rows].sort((left, right) =>
      compareByAttention(
        left,
        right,
        item => item.attemptId,
        item => item.attemptId === 'a',
      ),
    );
    expect(sorted.map(item => item.attemptId)).toEqual(['a', 'b']);
  });

  it('ranks the levels from the least to the most urgent', () => {
    expect(['normal', 'grave', 'critical'].map(level => reviewRank(level as never))).toEqual([
      0, 1, 2,
    ]);
  });

  it('orders the most urgent first and breaks ties by signals, similarity and name', () => {
    const rows = [
      row('d', 0, null),
      row('b', 1, 0.2),
      row('a', 3, null),
      row('c', 1, 0.5),
      row('e', 0, 0.9),
    ];
    const sorted = [...rows].sort((left, right) =>
      compareByAttention(left, right, item => item.attemptId),
    );
    expect(sorted.map(item => item.attemptId)).toEqual(['a', 'e', 'c', 'b', 'd']);
  });
});

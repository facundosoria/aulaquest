import { describe, expect, it } from 'vitest';
import { editorWindowModeOf, exerciseTargetOf } from './exercise-target';

describe('exercise target after pairing', () => {
  it('opens the usual workspace for a workspace attempt, for no session and for an old stored one', () => {
    expect(exerciseTargetOf({ exerciseKind: 'WORKSPACE', attemptId: 'a1' })).toEqual({
      kind: 'workspace',
    });
    expect(exerciseTargetOf(undefined)).toEqual({ kind: 'workspace' });
    expect(exerciseTargetOf({ attemptId: 'a1' })).toEqual({ kind: 'workspace' });
  });

  it('opens the SQL screen for an SQL attempt, on its attempt and answer path', () => {
    expect(
      exerciseTargetOf({
        exerciseKind: 'SQL',
        attemptId: 'a1',
        answerPath: 'queries/solution.sql',
      }),
    ).toEqual({ kind: 'sql', attemptId: 'a1', answerPath: 'queries/solution.sql' });
  });

  it('never reads an incomplete SQL session as a workspace', () => {
    expect(exerciseTargetOf({ exerciseKind: 'SQL', answerPath: 'solution.sql' })).toEqual({
      kind: 'unavailable',
      reason: 'missing-attempt-id',
    });
    expect(exerciseTargetOf({ exerciseKind: 'SQL', attemptId: 'a1' })).toEqual({
      kind: 'unavailable',
      reason: 'missing-answer-path',
    });
  });
});

describe('editor window mode after pairing', () => {
  it('shows code-server for workspace, missing and old stored sessions', () => {
    expect(editorWindowModeOf({ exerciseKind: 'WORKSPACE' })).toBe('code-server');
    expect(editorWindowModeOf({})).toBe('code-server');
    expect(editorWindowModeOf(undefined)).toBe('code-server');
  });

  it('shows the SQL view only for an SQL session that can be opened', () => {
    expect(
      editorWindowModeOf({ exerciseKind: 'SQL', attemptId: 'a1', answerPath: 'starter.sql' }),
    ).toBe('sql');
  });

  it('keeps code-server for an SQL session without answer path or attempt, never an empty window', () => {
    expect(editorWindowModeOf({ exerciseKind: 'SQL', attemptId: 'a1' })).toBe('code-server');
    expect(editorWindowModeOf({ exerciseKind: 'SQL', answerPath: 'starter.sql' })).toBe(
      'code-server',
    );
    expect(editorWindowModeOf({ exerciseKind: 'SQL' })).toBe('code-server');
  });
});

import { describe, expect, it } from 'vitest';

import {
  answerKeyProblems,
  blankIdsOf,
  blankMarker,
  emptyAnswerKey,
  fromAnswerKeyFile,
  isMarkableSpan,
  markerSpan,
  nextBlankId,
  syncBlanksWithSource,
  toAnswerKeyFile,
  trimSpan,
} from './inline-answer-key';
import { ChallengeType } from './practical-challenges.models';

describe('inline answer key', () => {
  it('writes a bug hunting key the backend reads as YAML and reads it back', () => {
    const key = {
      ...emptyAnswerKey(ChallengeType.BugHunting),
      bugs: [{ id: 'bug-1', lines: { from: 5, to: 7 } }],
    };

    const file = toAnswerKeyFile(key);

    expect(JSON.parse(file)).toEqual({
      schema_version: 1,
      type: 'BUG_HUNTING',
      source: 'src/main/java/ar/edu/utn/Main.java',
      bugs: [{ id: 'bug-1', lines: { from: 5, to: 7 } }],
    });
    expect(fromAnswerKeyFile(file, ChallengeType.BugHunting)).toEqual(key);
  });

  it('reads a key saved with bug descriptions and drops them on the next write', () => {
    const legacy = JSON.stringify({
      schema_version: 1,
      type: 'BUG_HUNTING',
      bugs: [{ id: 'bug-1', lines: { from: 2, to: 3 }, description: 'Off by one' }],
    });

    const key = fromAnswerKeyFile(legacy, ChallengeType.BugHunting);

    expect(key?.bugs).toEqual([{ id: 'bug-1', lines: { from: 2, to: 3 } }]);
    expect(toAnswerKeyFile(key!)).not.toContain('description');
  });

  it('writes a code completion key without empty options', () => {
    const key = {
      ...emptyAnswerKey(ChallengeType.CodeCompletion),
      scoringMode: 'PROPORTIONAL' as const,
      blanks: [{ id: 'cond', options: [' i < n ', '', 'i <= n'], correct: 'i < n', accepted: [] }],
    };

    expect(JSON.parse(toAnswerKeyFile(key))).toEqual({
      schema_version: 1,
      type: 'CODE_COMPLETION',
      source: 'src/main/java/ar/edu/utn/Main.java',
      scoring_mode: 'PROPORTIONAL',
      blanks: [
        {
          id: 'cond',
          kind: 'OPTIONS',
          options: ['i < n', 'i <= n'],
          correct: 'i < n',
        },
      ],
    });
  });

  it('writes a key whose blanks are written by the student and reads its mode back', () => {
    const key = {
      ...emptyAnswerKey(ChallengeType.CodeCompletion),
      answerMode: 'FREE_TEXT' as const,
      blanks: [
        { id: 'cond', options: ['i < n', ''], correct: ' i < n ', accepted: ['n > i', ' '] },
      ],
    };

    const file = toAnswerKeyFile(key);

    expect((JSON.parse(file) as { blanks: unknown }).blanks).toEqual([
      { id: 'cond', kind: 'FREE_TEXT', correct: 'i < n', accepted: ['n > i'] },
    ]);
    expect(fromAnswerKeyFile(file, ChallengeType.CodeCompletion)).toEqual({
      ...key,
      blanks: [{ id: 'cond', options: [], correct: 'i < n', accepted: ['n > i'] }],
    });
    expect(
      answerKeyProblems(
        { ...key, blanks: [{ id: 'cond', options: [], correct: ' ', accepted: [] }] },
        'x',
      ),
    ).toEqual(['inlineAuthoring.problems.blankAnswer']);
  });

  it('does not read a key written by hand in plain YAML', () => {
    expect(
      fromAnswerKeyFile('schema_version: 1\ntype: BUG_HUNTING', ChallengeType.BugHunting),
    ).toBeUndefined();
    expect(fromAnswerKeyFile('[1, 2]', ChallengeType.BugHunting)).toBeUndefined();
    expect(fromAnswerKeyFile('{}', ChallengeType.CodeCompletion)).toEqual(
      emptyAnswerKey(ChallengeType.CodeCompletion),
    );
  });

  it('keeps one blank per marker, in the order of the code', () => {
    const source = `a(${blankMarker('second')}); b(${blankMarker('first')}); c(${blankMarker('second')});`;
    const key = {
      ...emptyAnswerKey(ChallengeType.CodeCompletion),
      blanks: [
        { id: 'first', options: ['x', 'y'], correct: 'x', accepted: [] },
        { id: 'gone', options: ['x', 'y'], correct: 'x', accepted: [] },
      ],
    };

    expect(blankIdsOf(source)).toEqual(['second', 'first']);
    expect(syncBlanksWithSource(key, source).blanks).toEqual([
      { id: 'second', options: ['', ''], correct: '', accepted: [] },
      { id: 'first', options: ['x', 'y'], correct: 'x', accepted: [] },
    ]);
  });

  it('picks the first blank id used neither by the code nor by the key', () => {
    const key = {
      ...emptyAnswerKey(ChallengeType.CodeCompletion),
      blanks: [{ id: 'blank-2', options: [], correct: '', accepted: [] }],
    };

    expect(nextBlankId('', emptyAnswerKey(ChallengeType.CodeCompletion))).toBe('blank-1');
    expect(nextBlankId(`x(${blankMarker('blank-1')});`, key)).toBe('blank-3');
  });

  it('marks only a one-line fragment with text that does not touch another blank', () => {
    const source = `if (i < n) {\n  call(${blankMarker('blank-1')});\n}`;
    const span = (text: string): { start: number; end: number } => ({
      start: source.indexOf(text),
      end: source.indexOf(text) + text.length,
    });

    expect(isMarkableSpan(source, span('i < n'))).toBe(true);
    expect(isMarkableSpan(source, span(' (i < n) '))).toBe(true);
    expect(isMarkableSpan(source, span('  '))).toBe(false);
    expect(isMarkableSpan(source, span('{\n  call'))).toBe(false);
    expect(isMarkableSpan(source, span('call(/*@blank'))).toBe(false);
    expect(isMarkableSpan(source, span('blank id'))).toBe(false);
  });

  it('narrows a selection to its text and finds the marker of a blank', () => {
    const source = `a = ${blankMarker('blank-1')};`;

    expect(trimSpan('  x + 1  ', { start: 0, end: 9 })).toEqual({ start: 2, end: 7 });
    expect(markerSpan(source, 'blank-1')).toEqual({
      start: 4,
      end: 4 + blankMarker('blank-1').length,
    });
    expect(markerSpan(source, 'blank-9')).toBeUndefined();
  });

  it('lists the problems of a key before saving', () => {
    expect(
      answerKeyProblems(emptyAnswerKey(ChallengeType.BugHunting), 'x\n'.repeat(9) + 'x'),
    ).toEqual(['inlineAuthoring.problems.noBugs']);
    expect(
      answerKeyProblems(
        {
          ...emptyAnswerKey(ChallengeType.BugHunting),
          bugs: [{ id: 'bug-1', lines: { from: 9, to: 12 } }],
        },
        'x\n'.repeat(9) + 'x',
      ),
    ).toEqual(['inlineAuthoring.problems.bugOutside']);
    expect(
      answerKeyProblems(emptyAnswerKey(ChallengeType.CodeCompletion), 'x\n'.repeat(9) + 'x'),
    ).toEqual(['inlineAuthoring.problems.noBlanks']);
    expect(
      answerKeyProblems(
        {
          ...emptyAnswerKey(ChallengeType.CodeCompletion),
          blanks: [{ id: 'a', options: ['x', 'x'], correct: 'x', accepted: [] }],
        },
        'x\n'.repeat(9) + 'x',
      ),
    ).toEqual(['inlineAuthoring.problems.blankOptions']);
    expect(
      answerKeyProblems(
        {
          ...emptyAnswerKey(ChallengeType.CodeCompletion),
          blanks: [{ id: 'a', options: ['x', 'y'], correct: 'y', accepted: [] }],
        },
        'x\n'.repeat(9) + 'x',
      ),
    ).toEqual([]);
  });

  it.each([
    [
      { from: 2, to: 4 },
      { from: 2, to: 4 },
    ],
    [
      { from: 2, to: 4 },
      { from: 4, to: 5 },
    ],
    [
      { from: 2, to: 5 },
      { from: 3, to: 4 },
    ],
  ])('rejects bugs that share a line: %j and %j', (first, second) => {
    const key = {
      ...emptyAnswerKey(ChallengeType.BugHunting),
      bugs: [first, second].map((lines, index) => ({ id: 'bug-' + index, lines })),
    };
    expect(answerKeyProblems(key, 'x\n'.repeat(6))).toEqual([
      'inlineAuthoring.problems.bugOverlap',
    ]);
  });

  it('accepts adjacent bugs and rejects duplicate blank markers', () => {
    expect(
      answerKeyProblems(
        {
          ...emptyAnswerKey(ChallengeType.BugHunting),
          bugs: [
            { id: 'a', lines: { from: 1, to: 2 } },
            { id: 'b', lines: { from: 3, to: 4 } },
          ],
        },
        'x\n'.repeat(4),
      ),
    ).toEqual([]);
    const key = {
      ...emptyAnswerKey(ChallengeType.CodeCompletion),
      blanks: [{ id: 'a', options: ['x', 'y'], correct: 'x', accepted: [] }],
    };
    expect(answerKeyProblems(key, blankMarker('a') + blankMarker('a'))).toEqual([
      'inlineAuthoring.problems.duplicateBlank',
    ]);
  });
});

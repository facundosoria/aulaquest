import { describe, expect, it } from 'vitest';

import { AnswerKeyDraft, emptyAnswerKey } from './inline-answer-key';
import {
  answerRows,
  authoringIssues,
  authoringRows,
  blankAlternatives,
  blankLine,
  blocksOfLines,
  cleanAlternatives,
  configureBlank,
  guessCodeLanguage,
  isLineMarked,
  isSpanMarked,
  linesInRanges,
  markBlank,
  markLineSpan,
  normalizeBlocks,
  removeBlank,
  toggleLine,
  toggleLineSpan,
  unmarkLineSpan,
  withAnswerMode,
  withBugBlocks,
} from './inline-workbench';
import { ChallengeType } from './practical-challenges.models';

const completion = (overrides: Partial<AnswerKeyDraft> = {}): AnswerKeyDraft => ({
  ...emptyAnswerKey(ChallengeType.CodeCompletion),
  ...overrides,
});

describe('inline workbench line marks', () => {
  it('groups marked lines into blocks of consecutive lines', () => {
    expect(blocksOfLines([15, 11, 12, 13, 11, 20])).toEqual([
      { from: 11, to: 13 },
      { from: 15, to: 15 },
      { from: 20, to: 20 },
    ]);
    expect(blocksOfLines([0, -1, 2.5])).toEqual([]);
  });

  it('reads the lines of ranges and merges ranges that touch or overlap', () => {
    const ranges = [
      { from: 5, to: 5 },
      { from: 6, to: 8 },
      { from: 7, to: 9 },
    ];
    expect(linesInRanges(ranges)).toEqual([5, 6, 7, 8, 9]);
    expect(normalizeBlocks(ranges)).toEqual([{ from: 5, to: 9 }]);
  });

  it('toggles one line, splitting a block when a line inside it is unmarked', () => {
    const block = [{ from: 3, to: 5 }];

    expect(toggleLine(block, 4)).toEqual([
      { from: 3, to: 3 },
      { from: 5, to: 5 },
    ]);
    expect(toggleLine(block, 6)).toEqual([{ from: 3, to: 6 }]);
    expect(isLineMarked(block, 5)).toBe(true);
    expect(isLineMarked(block, 6)).toBe(false);
  });

  it('marks and unmarks a span in either direction', () => {
    expect(markLineSpan([{ from: 1, to: 1 }], 6, 3)).toEqual([
      { from: 1, to: 1 },
      { from: 3, to: 6 },
    ]);
    expect(unmarkLineSpan([{ from: 1, to: 9 }], 7, 3)).toEqual([
      { from: 1, to: 2 },
      { from: 8, to: 9 },
    ]);
  });

  it('toggles a span: it fills a span partly marked and unmarks one fully marked', () => {
    const block = [{ from: 3, to: 5 }];

    expect(isSpanMarked(block, 5, 3)).toBe(true);
    expect(isSpanMarked(block, 2, 4)).toBe(false);
    expect(toggleLineSpan(block, 2, 4)).toEqual([{ from: 2, to: 5 }]);
    expect(toggleLineSpan(block, 5, 4)).toEqual([{ from: 3, to: 3 }]);
  });

  it('writes the bugs of the key as numbered blocks', () => {
    const key = withBugBlocks(emptyAnswerKey(ChallengeType.BugHunting), [
      { from: 12, to: 12 },
      { from: 11, to: 11 },
      { from: 15, to: 15 },
    ]);

    expect(key.bugs).toEqual([
      { id: 'bug-1', lines: { from: 11, to: 12 } },
      { id: 'bug-2', lines: { from: 15, to: 15 } },
    ]);
  });
});

describe('inline workbench rows', () => {
  it('splits the authoring source at its blank markers keeping the source offsets', () => {
    const source = 'int a;\nreturn /*@blank id=blank-1@*/ + b;\n';
    const rows = authoringRows(source);

    expect(rows.map(row => row.number)).toEqual([1, 2]);
    expect(rows[1].pieces).toEqual([
      { text: 'return ', start: 7 },
      { text: '/*@blank id=blank-1@*/', start: 14, blankId: 'blank-1' },
      { text: ' + b;', start: 36 },
    ]);
    expect(source.slice(rows[1].pieces[2].start, rows[1].pieces[2].start + 5)).toBe(' + b;');
  });

  it('keeps an empty line as one empty piece and ignores the carriage return of a line', () => {
    const rows = authoringRows('a\r\n\r\nb');

    expect(rows.map(row => row.pieces.map(piece => piece.text))).toEqual([['a'], [''], ['b']]);
    expect(rows[2].start).toBe(5);
  });

  it('splits the student code at its placeholders', () => {
    expect(answerRows('x = [[1]] + [[2]];\ny;')).toEqual([
      {
        number: 1,
        pieces: [
          { text: 'x = ' },
          { text: '[[1]]', blankNumber: 1 },
          { text: ' + ' },
          { text: '[[2]]', blankNumber: 2 },
          { text: ';' },
        ],
      },
      { number: 2, pieces: [{ text: 'y;' }] },
    ]);
  });

  it('tells the line of a blank marker', () => {
    expect(blankLine('a\nb /*@blank id=x@*/\n', 'x')).toBe(2);
    expect(blankLine('a', 'x')).toBeUndefined();
  });
});

describe('inline workbench blank edits', () => {
  it('marks a fragment as a blank whose correct answer is the fragment', () => {
    const marked = markBlank('return a + b;', completion(), { start: 6, end: 12 });

    expect(marked?.source).toBe('return /*@blank id=blank-1@*/;');
    expect(marked?.blankId).toBe('blank-1');
    expect(marked?.key.blanks).toEqual([
      { id: 'blank-1', options: ['a + b'], correct: 'a + b', accepted: [] },
    ]);
  });

  it('refuses a fragment that spans lines or touches another blank', () => {
    expect(markBlank('a\nb', completion(), { start: 0, end: 3 })).toBeUndefined();
    expect(
      markBlank('x /*@blank id=blank-1@*/ y', completion(), { start: 0, end: 10 }),
    ).toBeUndefined();
  });

  it('removes a blank putting its correct answer back in the code', () => {
    const key = completion({
      blanks: [{ id: 'blank-1', options: ['a + b', 'a - b'], correct: 'a + b', accepted: [] }],
    });

    const removed = removeBlank('return /*@blank id=blank-1@*/;', key, 'blank-1');

    expect(removed.source).toBe('return a + b;');
    expect(removed.key.blanks).toEqual([]);
  });

  it('configures the options of a blank with the correct one first and no repeats', () => {
    const key = completion({
      blanks: [{ id: 'blank-1', options: ['a + b'], correct: 'a + b', accepted: ['keep'] }],
    });

    const configured = configureBlank(key, 'blank-1', {
      correct: ' a + b ',
      alternatives: ['a - b', '', 'a - b', 'a + b', ' a * b '],
    });

    expect(configured.blanks[0]).toEqual({
      id: 'blank-1',
      options: ['a + b', 'a - b', 'a * b'],
      correct: 'a + b',
      accepted: ['keep'],
    });
    expect(blankAlternatives(configured.blanks[0], 'OPTIONS')).toEqual(['a - b', 'a * b']);
  });

  it('configures the accepted answers of a written blank and keeps its options', () => {
    const key = completion({
      answerMode: 'FREE_TEXT',
      blanks: [{ id: 'blank-1', options: ['x', 'y'], correct: 'x', accepted: [] }],
    });

    const configured = configureBlank(key, 'blank-1', {
      correct: 'a+b',
      alternatives: ['b + a'],
    });

    expect(configured.blanks[0]).toEqual({
      id: 'blank-1',
      options: ['x', 'y'],
      correct: 'a+b',
      accepted: ['b + a'],
    });
    expect(cleanAlternatives(['  ', 'q', 'q'], 'p')).toEqual(['q']);
  });

  it('adds the correct answer to the options when switching to options', () => {
    const key = completion({
      answerMode: 'FREE_TEXT',
      blanks: [{ id: 'blank-1', options: ['a - b'], correct: 'a + b', accepted: [] }],
    });

    expect(withAnswerMode(key, 'OPTIONS').blanks[0].options).toEqual(['a + b', 'a - b']);
    expect(withAnswerMode(key, 'FREE_TEXT').blanks).toBe(key.blanks);
  });
});

describe('inline workbench authoring issues', () => {
  it('lists the statement, the code and the missing bugs', () => {
    expect(authoringIssues(' ', '', emptyAnswerKey(ChallengeType.BugHunting))).toEqual([
      { kind: 'statement' },
      { kind: 'code' },
      { kind: 'noBugs' },
    ]);
  });

  it('flags bugs outside the code and bugs that share lines', () => {
    const key = {
      ...emptyAnswerKey(ChallengeType.BugHunting),
      bugs: [
        { id: 'bug-1', lines: { from: 1, to: 2 } },
        { id: 'bug-2', lines: { from: 2, to: 9 } },
      ],
    };

    expect(authoringIssues('Consigna', 'a\nb\nc', key)).toEqual([
      { kind: 'bugOutside' },
      { kind: 'bugOverlap' },
    ]);
  });

  it('names each blank that misses its answer or a wrong option', () => {
    const key = completion({
      blanks: [
        { id: 'b1', options: ['x'], correct: 'x', accepted: [] },
        { id: 'b2', options: ['', 'y'], correct: ' ', accepted: [] },
      ],
    });

    expect(authoringIssues('Consigna', 'a /*@blank id=b1@*/ /*@blank id=b2@*/', key)).toEqual([
      { kind: 'blankOptions', blankId: 'b1', number: 1 },
      { kind: 'blankAnswer', blankId: 'b2', number: 2 },
    ]);
    expect(
      authoringIssues('Consigna', 'a /*@blank id=b1@*/', { ...key, answerMode: 'FREE_TEXT' }),
    ).toEqual([{ kind: 'blankAnswer', blankId: 'b2', number: 0 }]);
  });

  it('asks for a blank when the code has none, and flags a repeated marker', () => {
    expect(authoringIssues('Consigna', 'x', completion())).toEqual([{ kind: 'noBlanks' }]);
    expect(
      authoringIssues('Consigna', '/*@blank id=b1@*/ /*@blank id=b1@*/', completion()),
    ).toEqual([{ kind: 'duplicateBlank' }, { kind: 'noBlanks' }]);
  });
});

describe('inline workbench language guess', () => {
  it('recognizes the languages of the inline challenges', () => {
    expect(guessCodeLanguage('package ar.edu.utn;\npublic class Main {}')).toBe('java');
    expect(guessCodeLanguage('using System;\nConsole.WriteLine(1);')).toBe('csharp');
    expect(guessCodeLanguage('SELECT nombre FROM alumno;')).toBe('sql');
    expect(guessCodeLanguage('const total = items.reduce((a, b) => a + b);')).toBe('javascript');
    expect(guessCodeLanguage('hola mundo')).toBe('plaintext');
  });
});

import { describe, expect, it } from 'vitest';

import { BugFixBaseline } from './challenge-authoring.models';
import { bugFixTestMarks } from './bug-fix-test-marks';

const PATH = 'tests/src/test/java/ar/edu/utn/hidden/MainTest.java';
const LABELS = { failing: 'Detecta el bug', passing: 'Ya pasa' };

const SOURCE = [
  'package ar.edu.utn.hidden;', // 1
  '', // 2
  'class MainTest {', // 3
  '', // 4
  '    @Test', // 5
  '    void sumAddsEveryValue() {', // 6
  '        assertEquals(6, Main.sum(new int[] {1, 2, 3}));', // 7
  '    }', // 8
  '', // 9
  '    @Test', // 10
  '    @DisplayName("negatives")', // 11
  '    void maxOfNegativeValues() {', // 12
  '        if (true) {', // 13
  '            assertEquals(-2, Main.max(new int[] {-5, -2}));', // 14
  '        }', // 15
  '    }', // 16
  '}', // 17
].join('\n');

const run = (failing: string[], passing: string[]): BugFixBaseline => ({
  baselineId: 'run-1',
  status: 'READY',
  templateCommitSha: 'a'.repeat(40),
  testsCommitSha: 'b'.repeat(40),
  failingTests: failing,
  passingTests: passing,
  reason: null,
  requestedAt: '2026-10-20T12:00:00Z',
  completedAt: null,
});

describe('bugFixTestMarks', () => {
  it('groups repeated and parameterized outcomes on one span, preferring a failure', () => {
    const marks = bugFixTestMarks(
      PATH,
      SOURCE,
      run(
        ['ar.edu.utn.hidden.MainTest#sumAddsEveryValue(int)[2]'],
        [
          'ar.edu.utn.hidden.MainTest#sumAddsEveryValue(int)[1]',
          'ar.edu.utn.hidden.MainTest#sumAddsEveryValue(int)[3]',
          'ar.edu.utn.hidden.MainTest#maxOfNegativeValues()[1]',
          'ar.edu.utn.hidden.MainTest#maxOfNegativeValues()[2]',
        ],
      ),
      LABELS,
    );

    expect(marks).toEqual([
      { from: 5, to: 8, label: LABELS.failing, tone: 'danger' },
      { from: 10, to: 16, label: LABELS.passing, tone: 'success' },
    ]);
  });
  it('marks each test method of the file red or green, annotations and body included', () => {
    const marks = bugFixTestMarks(
      PATH,
      SOURCE,
      run(
        ['ar.edu.utn.hidden.MainTest#maxOfNegativeValues'],
        ['ar.edu.utn.hidden.MainTest#sumAddsEveryValue'],
      ),
      LABELS,
    );

    expect(marks).toEqual([
      { from: 5, to: 8, label: 'Ya pasa', tone: 'success' },
      { from: 10, to: 16, label: 'Detecta el bug', tone: 'danger' },
    ]);
  });

  it('reads the method names JUnit reports with parameters or indices', () => {
    const marks = bugFixTestMarks(
      PATH,
      SOURCE,
      run(
        [
          'ar.edu.utn.hidden.MainTest#maxOfNegativeValues()',
          'ar.edu.utn.hidden.MainTest#sumAddsEveryValue(int)[2]',
        ],
        [],
      ),
      LABELS,
    );

    expect(marks.map(mark => mark.from)).toEqual([5, 10]);
  });

  it('places a nested test class in the file of its outer class', () => {
    const marks = bugFixTestMarks(
      PATH,
      SOURCE,
      run(['ar.edu.utn.hidden.MainTest$Nested#sumAddsEveryValue'], []),
      LABELS,
    );

    expect(marks).toHaveLength(1);
  });

  it('skips the tests of other files and the methods it cannot find', () => {
    expect(
      bugFixTestMarks(
        PATH,
        SOURCE,
        run(
          ['ar.edu.utn.hidden.OtherTest#maxOfNegativeValues', 'ar.edu.utn.hidden.MainTest#gone'],
          [],
        ),
        LABELS,
      ),
    ).toEqual([]);
    expect(
      bugFixTestMarks(PATH, SOURCE, run(['no-method', 'ar.edu.utn.hidden.MainTest#'], []), LABELS),
    ).toEqual([]);
  });

  it('marks nothing without a run, a path or a Java file', () => {
    const baseline = run(['ar.edu.utn.hidden.MainTest#maxOfNegativeValues'], []);

    expect(bugFixTestMarks(PATH, SOURCE, null, LABELS)).toEqual([]);
    expect(bugFixTestMarks(null, SOURCE, baseline, LABELS)).toEqual([]);
    expect(bugFixTestMarks('README.md', SOURCE, baseline, LABELS)).toEqual([]);
  });

  it('marks only the declaration line of a method whose body is not closed yet', () => {
    const marks = bugFixTestMarks(
      PATH,
      'class MainTest {\n    void maxOfNegativeValues() {\n        assertEquals(1, 1);',
      run(['ar.edu.utn.hidden.MainTest#maxOfNegativeValues'], []),
      LABELS,
    );

    expect(marks).toEqual([{ from: 2, to: 2, label: 'Detecta el bug', tone: 'danger' }]);
  });

  it('marks the declaration of the test, not an earlier call with the same name', () => {
    const source = [
      'class CalcTest {', // 1
      '    private final Calc calc = new Calc();', // 2
      '    private int total() {', // 3
      '        return add(calc.add(1, 2));', // 4
      '    }', // 5
      '    @Test', // 6
      '    void add() {', // 7
      '        assertEquals(3, calc.add(1, 2));', // 8
      '    }', // 9
      '}', // 10
    ].join('\n');

    const marks = bugFixTestMarks(
      'tests/src/test/java/CalcTest.java',
      source,
      run(['CalcTest#add'], []),
      LABELS,
    );

    expect(marks).toEqual([{ from: 6, to: 9, label: 'Detecta el bug', tone: 'danger' }]);
  });

  it('prefers the method annotated as a test over a helper with the same name', () => {
    const source = [
      'class CalcTest {', // 1
      '    static int add(int a) {', // 2
      '        return a;', // 3
      '    }', // 4
      '    @Test', // 5
      '    void add() {', // 6
      '    }', // 7
      '}', // 8
    ].join('\n');

    const marks = bugFixTestMarks(
      'tests/src/test/java/CalcTest.java',
      source,
      run([], ['CalcTest#add']),
      LABELS,
    );

    expect(marks.map(mark => [mark.from, mark.to])).toEqual([[5, 7]]);
  });

  it('ignores braces inside strings, characters and comments', () => {
    const source = [
      'class CalcTest {', // 1
      '    @Test', // 2
      '    void braces() {', // 3
      '        String open = "{ \\" {";', // 4
      "        char close = '}';", // 5
      '        // }', // 6
      '        /* { */', // 7
      '        /*', // 8
      '          }', // 9
      '        */', // 10
      '    }', // 11
      '    void after() {', // 12
      '    }', // 13
      '}', // 14
    ].join('\n');

    const marks = bugFixTestMarks(
      'tests/src/test/java/CalcTest.java',
      source,
      run(['CalcTest#braces'], []),
      LABELS,
    );

    expect(marks.map(mark => [mark.from, mark.to])).toEqual([[2, 11]]);
  });
});

describe('bugFixTestMarks for a Vitest file', () => {
  const TS_PATH = 'tests/hidden/boundary.test.ts';
  const TS_SOURCE = [
    "import { describe, expect, it } from 'vitest';", // 1
    "import { shippingCostCents } from '../src/shipping.js';", // 2
    '', // 3
    "describe('free shipping threshold', () => {", // 4
    "  it('a cart exactly at the threshold ships for free', () => {", // 5
    '    expect(shippingCostCents(5000, false)).toBe(0);', // 6
    '  });', // 7
    '', // 8
    "  it('one cent below the threshold still pays the standard fee', () => {", // 9
    '    if (true) {', // 10
    '      expect(shippingCostCents(4999, false)).toBe(799);', // 11
    '    }', // 12
    '  });', // 13
    '});', // 14
  ].join('\n');

  const FAILING =
    'hidden/boundary.test.ts#free shipping threshold > a cart exactly at the threshold ships for free#0';
  const PASSING =
    'hidden/boundary.test.ts#free shipping threshold > one cent below the threshold still pays the standard fee#2';

  it('marks each case by the title of its it, from the call to its closing brace', () => {
    const marks = bugFixTestMarks(TS_PATH, TS_SOURCE, run([FAILING], [PASSING]), LABELS);

    expect(marks).toEqual([
      { from: 5, to: 7, label: 'Detecta el bug', tone: 'danger' },
      { from: 9, to: 13, label: 'Ya pasa', tone: 'success' },
    ]);
  });

  it('reads a backslash path and a visible suite', () => {
    const visible = [
      "describe('shipping cost', () => {",
      "  it('a small cart pays the standard fee', () => {",
      '    expect(1).toBe(1);',
      '  });',
      '});',
    ].join('\n');
    const marks = bugFixTestMarks(
      String.raw`visible\shipping.test.ts`,
      visible,
      run([], ['visible/shipping.test.ts#shipping cost > a small cart pays the standard fee#0']),
      LABELS,
    );

    expect(marks).toEqual([{ from: 2, to: 4, label: 'Ya pasa', tone: 'success' }]);
  });

  it('skips cases of another suite, of a file that does not hold them, and titles it cannot find', () => {
    expect(
      bugFixTestMarks('tests/hidden/other.test.ts', TS_SOURCE, run([FAILING], [PASSING]), LABELS),
    ).toEqual([]);
    expect(
      bugFixTestMarks(
        TS_PATH,
        TS_SOURCE,
        run(['hidden/boundary.test.ts#suite > not here#0'], []),
        LABELS,
      ),
    ).toEqual([]);
    expect(bugFixTestMarks(TS_PATH, TS_SOURCE, run(['not-a-case'], []), LABELS)).toEqual([]);
  });

  it('prefers a failure when a title repeats, and marks a one-line case on its line', () => {
    const source = "it('same', () => expect(1).toBe(1));\n";
    const marks = bugFixTestMarks(
      'visible/a.test.ts',
      source,
      run(['visible/a.test.ts#same#1'], ['visible/a.test.ts#same#0']),
      LABELS,
    );

    expect(marks).toEqual([{ from: 1, to: 1, label: 'Detecta el bug', tone: 'danger' }]);
  });

  it('does not count braces inside strings or comments of the test', () => {
    const source = [
      "it('braces', () => {",
      "  expect(text).toBe('}');", // a brace in a string
      '  // }',
      '});',
    ].join('\n');

    expect(
      bugFixTestMarks('visible/b.test.ts', source, run(['visible/b.test.ts#braces#0'], []), LABELS),
    ).toEqual([{ from: 1, to: 4, label: 'Detecta el bug', tone: 'danger' }]);
  });
});

describe('bugFixTestMarks for repeated Vitest titles', () => {
  const marksOf = (
    source: string,
    failing: string[],
    passing: string[],
  ): ReturnType<typeof bugFixTestMarks> =>
    bugFixTestMarks('tests/hidden/a.test.ts', source, run(failing, passing), LABELS);

  it('tells apart the same title in two describe blocks by its full name', () => {
    const source = [
      "describe('A', () => {", // 1
      "  it('same', () => {});", // 2
      '});', // 3
      "describe('B', () => {", // 4
      "  it('same', () => {});", // 5
      '});', // 6
    ].join('\n');

    expect(
      marksOf(source, ['hidden/a.test.ts#B > same#1'], ['hidden/a.test.ts#A > same#0']),
    ).toEqual([
      { from: 2, to: 2, label: 'Ya pasa', tone: 'success' },
      { from: 5, to: 5, label: 'Detecta el bug', tone: 'danger' },
    ]);
  });

  it('follows nested describe blocks', () => {
    const source = [
      "describe('outer', () => {", // 1
      "  describe('inner', () => {", // 2
      "    it('works', () => {", // 3
      '      expect(1).toBe(1);', // 4
      '    });', // 5
      '  });', // 6
      "  it('works', () => {});", // 7
      '});', // 8
    ].join('\n');

    expect(
      marksOf(
        source,
        ['hidden/a.test.ts#outer > inner > works#0'],
        ['hidden/a.test.ts#outer > works#1'],
      ),
    ).toEqual([
      { from: 3, to: 5, label: 'Detecta el bug', tone: 'danger' },
      { from: 7, to: 7, label: 'Ya pasa', tone: 'success' },
    ]);
  });

  it('marks nothing when two calls have the same full name, instead of attaching a result to a guess', () => {
    const source = [
      "describe('A', () => {",
      "  it('same', () => {});",
      "  it('same', () => {});",
      '});',
    ].join('\n');

    expect(marksOf(source, ['hidden/a.test.ts#A > same#0'], [])).toEqual([]);
  });

  it('does not read a title that only appears in a string or a comment as a test', () => {
    const source = [
      'const note = "it(\'quoted\', () => {})";', // 1
      "// it('quoted', () => {})", // 2
      "it('quoted', () => {});", // 3
    ].join('\n');

    expect(marksOf(source, ['hidden/a.test.ts#quoted#0'], [])).toEqual([
      { from: 3, to: 3, label: 'Detecta el bug', tone: 'danger' },
    ]);
  });
});

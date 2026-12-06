import { compileGradingYaml } from '../compile/compile-grading-yaml';
import { FORM_CANONICAL_V1_YAML } from '../compile/form-canonical-v1.golden';

import { readGradingSuites } from './grading-yaml-to-cards';
import { TestCard, TestCardDraft } from './test-card.model';

const HEADER = 'schemaVersion: 1\nprofile: java21-junit\n';

/**
 * Builds a `grading.yml` with the given `suites` block after the usual header.
 * @param suites YAML of the `suites` key, without the key itself
 * @returns the file text
 */
function withSuites(suites: string): string {
  return `${HEADER}suites:\n${suites}`;
}

/**
 * Builds the draft expected for a loaded suite; each test overrides only what it checks.
 * @param overrides fields that differ from the defaults
 * @returns the expected draft
 */
function draft(overrides: Partial<TestCardDraft> = {}): TestCardDraft {
  return {
    typeId: 'class',
    name: '',
    id: '',
    idEdited: true,
    points: null,
    scoring: 'proportional',
    visibility: 'tests',
    className: '',
    methods: [],
    collapsed: false,
    ...overrides,
  };
}

describe('readGradingSuites', () => {
  const EMPTY_CASES: [string, string | null][] = [
    ['null', null],
    ['empty text', ''],
    ['blank text', '  \n'],
    ['no suites key', HEADER],
    ['an empty suites list', `${HEADER}suites: []\n`],
  ];
  for (const [label, text] of EMPTY_CASES) {
    it(`returnsNoCardsFor ${label}`, () => {
      expect(readGradingSuites(text)).toEqual({ cards: [], unsupported: false });
    });
  }

  it('returnsNoCardsForInvalidYaml', () => {
    expect(readGradingSuites('suites: [\n')).toEqual({ cards: [], unsupported: false });
  });

  it('readsTheGoldenSuitesInOrder', () => {
    expect(readGradingSuites(FORM_CANONICAL_V1_YAML)).toEqual({
      unsupported: false,
      cards: [
        draft({
          typeId: 'methods',
          id: 'base-tests',
          name: 'Casos Base y Conectividad Directa',
          points: 30,
          className: 'ar.edu.utn.dijkstra.BasicDijkstraTest',
          methods: ['testCaminoDirectoDosNodos', 'testGrafoLineaSimple'],
        }),
        draft({
          typeId: 'methods',
          id: 'complex-graphs',
          name: 'Grafos Complejos y Ciclos',
          points: 40,
          scoring: 'all_or_nothing',
          visibility: 'score',
          className: 'ar.edu.utn.dijkstra.ComplexGraphTest',
          methods: ['testGrafoConCiclosPonderados', 'testGrafoDesconexoInfinito'],
        }),
        draft({
          id: 'stress-suite',
          name: 'Batería de Pruebas de Estrés y Rendimiento',
          points: 30,
          className: 'ar.edu.utn.dijkstra.StressPerformanceTest',
        }),
      ],
    });
  });

  it('readsAWholeClassSuiteWithoutMethods', () => {
    const text = withSuites(
      '  - id: all\n    scoring: proportional\n    select:\n      classes:\n        - a.B\n      methods: []\n',
    );

    expect(readGradingSuites(text)).toEqual({
      unsupported: false,
      cards: [draft({ id: 'all', className: 'a.B' })],
    });
  });

  it('readsOctalPointsAsTheSandboxDoes', () => {
    const text = withSuites(
      '  - scoring: proportional\n    points: 017\n    select:\n      classes: []\n',
    );

    expect(readGradingSuites(text)).toEqual({
      unsupported: false,
      cards: [draft({ points: 15 })],
    });
  });

  it('readsMissingFieldsAsEmpty', () => {
    const text = withSuites('  - scoring: all_or_nothing\n    select:\n      classes: []\n');

    expect(readGradingSuites(text)).toEqual({
      unsupported: false,
      cards: [draft({ scoring: 'all_or_nothing' })],
    });
  });

  it('readsQuotedAmbiguousScalarsAsText', () => {
    const text = withSuites(
      '  - id: "1234"\n    name: "on"\n    scoring: proportional\n    visibility: status\n' +
        '    select:\n      classes:\n        - "a.Outer$Inner"\n      methods:\n        - "yes"\n',
    );

    expect(readGradingSuites(text)).toEqual({
      unsupported: false,
      cards: [
        draft({
          typeId: 'methods',
          id: '1234',
          name: 'on',
          visibility: 'status',
          className: 'a.Outer$Inner',
          methods: ['yes'],
        }),
      ],
    });
  });

  it('readsDecimalPoints', () => {
    const text = withSuites(
      '  - scoring: proportional\n    points: 30.0\n    select:\n      classes: []\n',
    );

    expect(readGradingSuites(text)).toEqual({
      unsupported: false,
      cards: [draft({ points: 30 })],
    });
  });

  it('readsWeightsThatDoNotAddUpTo100AndKeepsTheirDecimals', () => {
    const suite = (points: string): string =>
      `  - scoring: proportional\n    points: ${points}\n    select:\n      classes: []\n`;
    const text = withSuites(suite('1') + suite('2.5') + suite('0.01'));

    const result = readGradingSuites(text);

    expect(result.unsupported).toBe(false);
    expect(result.cards.map(c => c.points)).toEqual([1, 2.5, 0.01]);
  });

  it('readsLeadingDotDecimalPoints', () => {
    const text = withSuites(
      '  - scoring: proportional\n    points: .5\n    select:\n      classes: []\n',
    );

    expect(readGradingSuites(text)).toEqual({
      unsupported: false,
      cards: [draft({ points: 0.5 })],
    });
  });

  const UNSUPPORTED_CASES: [string, string][] = [
    ['suites is not a list', `${HEADER}suites: nope\n`],
    ['a schemaVersion other than 1', 'schemaVersion: 2\nprofile: java21-junit\nsuites: []\n'],
    [
      'points that are not a valid octal',
      withSuites('  - scoring: proportional\n    points: 08\n    select:\n      classes: []\n'),
    ],
    [
      'points in exponent form',
      withSuites('  - scoring: proportional\n    points: 1e2\n    select:\n      classes: []\n'),
    ],
    [
      'a plain id the Sandbox reads as a number',
      withSuites('  - id: 12_34\n    scoring: proportional\n    select:\n      classes: []\n'),
    ],
    [
      'a plain name the Sandbox reads as a date',
      withSuites(
        '  - name: 2026-10-19\n    scoring: proportional\n    select:\n      classes: []\n',
      ),
    ],
    ['a suite is not a mapping', withSuites('  - just-text\n')],
    [
      'several classes',
      withSuites(
        '  - scoring: proportional\n    select:\n      classes:\n        - a.B\n        - a.C\n',
      ),
    ],
    [
      'a select key other than classes and methods',
      withSuites('  - scoring: proportional\n    select:\n      classes: []\n      tags: [slow]\n'),
    ],
    ['an unknown scoring', withSuites('  - scoring: weighted\n    select:\n      classes: []\n')],
    ['a missing scoring', withSuites('  - id: a\n    select:\n      classes: []\n')],
    [
      'an unknown visibility',
      withSuites(
        '  - scoring: proportional\n    visibility: hidden\n    select:\n      classes: []\n',
      ),
    ],
    [
      'text points',
      withSuites('  - scoring: proportional\n    points: "10"\n    select:\n      classes: []\n'),
    ],
    [
      'a numeric id',
      withSuites('  - id: 12\n    scoring: proportional\n    select:\n      classes: []\n'),
    ],
    [
      'a boolean name',
      withSuites('  - name: yes\n    scoring: proportional\n    select:\n      classes: []\n'),
    ],
    [
      'a non text class',
      withSuites('  - scoring: proportional\n    select:\n      classes:\n        - 7\n'),
    ],
    [
      'a non text method',
      withSuites(
        '  - scoring: proportional\n    select:\n      classes:\n        - a.B\n      methods:\n        - true\n',
      ),
    ],
    [
      'an unknown suite key',
      withSuites('  - scoring: proportional\n    timeoutSec: 5\n    select:\n      classes: []\n'),
    ],
    ['a select that is not a mapping', withSuites('  - scoring: proportional\n    select: all\n')],
    [
      'the whole file is a flow mapping',
      '{schemaVersion: 1, profile: java21-junit, suites: [{scoring: proportional, select: {classes: []}}]}\n',
    ],
    [
      'the suites carry an anchor',
      `${HEADER}suites: &s\n  - scoring: proportional\n    select:\n      classes: []\nbackup: *s\n`,
    ],
    [
      'a suite carries an anchor',
      withSuites('  - &base\n    scoring: proportional\n    select:\n      classes: []\n'),
    ],
  ];
  for (const [label, text] of UNSUPPORTED_CASES) {
    it(`marksUnsupportedWhen ${label}`, () => {
      expect(readGradingSuites(text)).toEqual({ cards: [], unsupported: true });
    });
  }

  const KEPT_OUTSIDE_SUITES: [string, string][] = [
    ['an unknown top-level key', `${HEADER}runner: custom\n`],
    ['an image that is not text', `${HEADER}image: 12\n`],
    ['limits that are not a mapping', `${HEADER}limits: 20\n`],
    ['an unknown limits key', `${HEADER}limits:\n  cpus: 2\n`],
  ];
  for (const [label, header] of KEPT_OUTSIDE_SUITES) {
    it(`readsTheSuitesWhenTheFileHas ${label}`, () => {
      const text = `${header}suites:\n  - scoring: proportional\n    select:\n      classes: []\n`;

      expect(readGradingSuites(text)).toEqual({ unsupported: false, cards: [draft()] });
    });
  }

  it('readsAFileWithTheDeprecatedImage', () => {
    const text = `schemaVersion: 1\nprofile: java21-junit\nimage: custom@sha256:1\nsuites:\n  - id: all\n    scoring: proportional\n    select:\n      classes:\n        - a.B\n`;
    const read = readGradingSuites(text);

    expect(read).toEqual({
      unsupported: false,
      cards: [draft({ id: 'all', className: 'a.B' })],
    });
  });

  it('roundTripsTheGolden', () => {
    const cards: TestCard[] = readGradingSuites(FORM_CANONICAL_V1_YAML).cards.map(
      (loaded, index) => ({ ...loaded, uid: `uid-${index}` }),
    );

    expect(
      compileGradingYaml({ profileId: 'java21-junit', timeoutSec: 20, memoryMb: 512, cards }),
    ).toBe(FORM_CANONICAL_V1_YAML);
  });

  it('readsRetiredIdsWhenPresent', () => {
    const text = `${HEADER}suites: []\nretiredIds:\n  - old-one\n  - old-two\n`;
    expect(readGradingSuites(text)).toEqual({
      unsupported: false,
      cards: [],
      retiredIds: ['old-one', 'old-two'],
    });
  });

  it('toleratesInvalidRetiredIdsWithoutMarkingUnsupported', () => {
    const nonList = `${HEADER}suites: []\nretiredIds: "not-a-list"\n`;
    expect(readGradingSuites(nonList)).toEqual({
      unsupported: false,
      cards: [],
    });

    const nonStringItems = `${HEADER}suites: []\nretiredIds:\n  - 123\n  - true\n`;
    expect(readGradingSuites(nonStringItems)).toEqual({
      unsupported: false,
      cards: [],
    });

    const mappingRetired = `${HEADER}suites: []\nretiredIds:\n  foo: bar\n`;
    expect(readGradingSuites(mappingRetired)).toEqual({
      unsupported: false,
      cards: [],
    });
  });

  it('reads the suites of a file whose suite_to_component map the server wrote', () => {
    const text = `${HEADER}suites:
  - id: web-tests
    points: 30
    scoring: proportional
    select:
      classes:
        - src/sum.spec.ts
      methods:
        - sums two numbers
suite_to_component:
  web-tests: web
`;
    const read = readGradingSuites(text);

    expect(read.unsupported).toBe(false);
    expect(read.cards).toEqual([
      draft({
        typeId: 'methods',
        id: 'web-tests',
        points: 30,
        className: 'src/sum.spec.ts',
        methods: ['sums two numbers'],
      }),
    ]);
  });
});

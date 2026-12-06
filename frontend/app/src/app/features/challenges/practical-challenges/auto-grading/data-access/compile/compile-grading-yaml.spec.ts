import { TestCard } from '../cards/test-card.model';

import { compileGradingYaml, GradingFormModel } from './compile-grading-yaml';
import { FORM_CANONICAL_V1_YAML } from './form-canonical-v1.golden';

/**
 * Builds a card with neutral defaults; each test overrides only what it checks.
 * @param overrides fields that differ from the defaults
 * @returns a complete test card
 */
function card(overrides: Partial<TestCard> = {}): TestCard {
  return {
    uid: 'uid-1',
    typeId: 'methods',
    name: 'Prueba 1',
    id: 'prueba-1',
    idEdited: false,
    points: 100,
    scoring: 'proportional',
    visibility: 'tests',
    className: 'ar.edu.utn.Foo',
    methods: ['testOne'],
    collapsed: false,
    ...overrides,
  };
}

/**
 * Builds a form model around the given cards, with the mockup limits.
 * @param cards cards of the model
 * @returns the form model
 */
function model(cards: TestCard[], overrides: Partial<GradingFormModel> = {}): GradingFormModel {
  return { profileId: 'java21-junit', timeoutSec: 20, memoryMb: 512, cards, ...overrides };
}

const MOCKUP_CARDS: TestCard[] = [
  card({
    uid: 'a',
    name: 'Casos Base y Conectividad Directa',
    id: 'base-tests',
    points: 30,
    className: 'ar.edu.utn.dijkstra.BasicDijkstraTest',
    methods: ['testCaminoDirectoDosNodos', 'testGrafoLineaSimple'],
  }),
  card({
    uid: 'b',
    name: 'Grafos Complejos y Ciclos',
    id: 'complex-graphs',
    points: 40,
    scoring: 'all_or_nothing',
    visibility: 'score',
    className: 'ar.edu.utn.dijkstra.ComplexGraphTest',
    methods: ['testGrafoConCiclosPonderados', 'testGrafoDesconexoInfinito'],
  }),
  card({
    uid: 'c',
    typeId: 'class',
    name: 'Batería de Pruebas de Estrés y Rendimiento',
    id: 'stress-suite',
    points: 30,
    className: 'ar.edu.utn.dijkstra.StressPerformanceTest',
    methods: [],
  }),
];

describe('compileGradingYaml', () => {
  it('matchesTheCanonicalExampleOfSection6', () => {
    expect(compileGradingYaml(model(MOCKUP_CARDS))).toBe(FORM_CANONICAL_V1_YAML);
  });

  it('completeClassCardHasNoMethods', () => {
    const yaml = compileGradingYaml(
      model([card({ typeId: 'class', methods: ['leftoverFromAnotherType'] })]),
    );

    expect(yaml).not.toContain('methods');
    expect(yaml).not.toContain('leftoverFromAnotherType');
    expect(yaml.endsWith('      classes:\n        - ar.edu.utn.Foo\n')).toBe(true);
  });

  it('neverEmitsImage', () => {
    expect(compileGradingYaml(model(MOCKUP_CARDS))).not.toMatch(/^\s*image:/m);
  });

  it('schemaVersionIsAnInteger', () => {
    expect(compileGradingYaml(model([card()])).startsWith('schemaVersion: 1\n')).toBe(true);
  });

  it('quotesAmbiguousScalars', () => {
    const yaml = compileGradingYaml(
      model([card({ id: '1234', className: 'a.b.Outer$Inner', methods: ['on', 'plainName'] })]),
    );

    expect(yaml).toContain('  - id: "1234"\n');
    expect(yaml).toContain('        - "a.b.Outer$Inner"\n');
    expect(yaml).toContain('        - "on"\n');
    expect(yaml).toContain('        - plainName\n');
  });

  it('quotesYamlKeywordsWithoutCaseSensitivity', () => {
    const yaml = compileGradingYaml(
      model([card({ id: 'NULL', methods: ['Yes', 'OFF', 'n', '~', '1-basic'] })]),
    );

    expect(yaml).toContain('  - id: "NULL"\n');
    for (const method of ['Yes', 'OFF', 'n', '~', '1-basic']) {
      expect(yaml).toContain(`        - "${method}"\n`);
    }
  });

  it('escapesQuotesAndBackslashInNames', () => {
    const yaml = compileGradingYaml(model([card({ name: 'Say "hi"\\ now\tplease ñandú' })]));

    expect(yaml).toContain('    name: "Say \\"hi\\"\\\\ now\\tplease ñandú"\n');
  });

  it('omitsVisibilityWhenTests', () => {
    const tests = compileGradingYaml(model([card({ visibility: 'tests' })]));
    const status = compileGradingYaml(model([card({ visibility: 'status' })]));

    expect(tests).not.toContain('visibility');
    expect(status).toContain('    scoring: proportional\n    visibility: status\n    select:\n');
  });

  it('writesVisibilityOnlyForStatusAndScore', () => {
    const yaml = compileGradingYaml(
      model([
        card({ uid: 'a', id: 'a', visibility: 'tests' }),
        card({ uid: 'b', id: 'b', visibility: 'status' }),
        card({ uid: 'c', id: 'c', visibility: 'score' }),
      ]),
    );
    const suites = yaml.split('\n\n');

    expect(yaml.match(/visibility:/g)?.length).toBe(2);
    expect(suites[0]).not.toContain('visibility');
    expect(suites[1]).toContain('    scoring: proportional\n    visibility: status\n    select:\n');
    expect(suites[2]).toContain('    scoring: proportional\n    visibility: score\n    select:\n');
  });

  it('writesWeightsAsTheyAreWhateverTheyAddUpTo', () => {
    const yaml = compileGradingYaml(
      model([card({ points: 1 }), card({ id: 'b', points: 2.5 }), card({ id: 'c', points: 0.01 })]),
    );

    expect(yaml.match(/points: [\d.]+/g)).toEqual(['points: 1', 'points: 2.5', 'points: 0.01']);
  });

  it('omitsEmptyValues', () => {
    const yaml = compileGradingYaml(
      model([card({ id: '', name: '', points: null, className: '', methods: [] })]),
    );

    expect(yaml).toBe(
      [
        'schemaVersion: 1',
        'profile: java21-junit',
        'limits:',
        '  timeoutSec: 20',
        '  memoryMb: 512',
        'suites:',
        '  - scoring: proportional',
        '    select:',
        '      classes: []',
        '',
      ].join('\n'),
    );
  });

  it('omitsLimitsWhenNull', () => {
    const none = compileGradingYaml(model([card()], { timeoutSec: null, memoryMb: null }));
    const onlyMemory = compileGradingYaml(model([card()], { timeoutSec: null, memoryMb: 512 }));

    expect(none).toContain('profile: java21-junit\nsuites:\n');
    expect(onlyMemory).toContain('profile: java21-junit\nlimits:\n  memoryMb: 512\nsuites:\n');
  });

  it('keepsCardOrder', () => {
    const yaml = compileGradingYaml(model([...MOCKUP_CARDS].reverse()));
    const ids = [...yaml.matchAll(/^ {2}- id: (.+)$/gm)].map(match => match[1]);

    expect(ids).toEqual(['stress-suite', 'complex-graphs', 'base-tests']);
  });

  it('isDeterministic', () => {
    expect(compileGradingYaml(model(MOCKUP_CARDS))).toBe(compileGradingYaml(model(MOCKUP_CARDS)));
  });

  it('separatesSuitesWithOneBlankLineAndEndsWithOneNewline', () => {
    const yaml = compileGradingYaml(model(MOCKUP_CARDS));

    expect(yaml).not.toContain('\r');
    expect(yaml).not.toContain('\n\n\n');
    expect(yaml.endsWith('\n')).toBe(true);
    expect(yaml.endsWith('\n\n')).toBe(false);
  });

  it('emitsAnEmptySuiteListWithoutCards', () => {
    expect(compileGradingYaml(model([]))).toBe(
      'schemaVersion: 1\nprofile: java21-junit\nlimits:\n  timeoutSec: 20\n  memoryMb: 512\nsuites: []\n',
    );
  });

  it('omitsRetiredIdsWhenEmptyOrUndefined', () => {
    expect(compileGradingYaml(model(MOCKUP_CARDS, { retiredIds: undefined }))).toBe(
      FORM_CANONICAL_V1_YAML,
    );
    expect(compileGradingYaml(model(MOCKUP_CARDS, { retiredIds: [] }))).toBe(
      FORM_CANONICAL_V1_YAML,
    );
  });

  it('emitsRetiredIdsAtTheEndWhenPresent', () => {
    const yaml = compileGradingYaml(model([], { retiredIds: ['old-suite', 'second-suite'] }));

    expect(yaml).toBe(
      [
        'schemaVersion: 1',
        'profile: java21-junit',
        'limits:',
        '  timeoutSec: 20',
        '  memoryMb: 512',
        'suites: []',
        'retiredIds:',
        '  - old-suite',
        '  - second-suite',
        '',
      ].join('\n'),
    );
  });

  it('quotesAmbiguousRetiredIds', () => {
    const yaml = compileGradingYaml(model([], { retiredIds: ['1234', 'yes', 'valid-id'] }));

    expect(yaml).toContain('retiredIds:\n  - "1234"\n  - "yes"\n  - valid-id\n');
  });

  it('never writes the suite_to_component map the server derives', () => {
    const yaml = compileGradingYaml(
      model(
        [
          card({
            uid: 'a',
            id: 'web-sum',
            points: 30,
            className: 'src/sum.spec.ts',
            methods: ['sums two numbers'],
          }),
          card({
            uid: 'b',
            id: 'web-sign',
            points: 20,
            typeId: 'class',
            className: 'src/sign.test.ts',
            methods: [],
          }),
        ],
        { profileId: 'node22-vitest', timeoutSec: 60, memoryMb: 1024 },
      ),
    );

    expect(yaml).not.toContain('suite_to_component');
    expect(yaml).toContain('id: web-sum\n    name: "Prueba 1"\n    points: 30\n');
    expect(yaml).toContain('id: web-sign\n    name: "Prueba 1"\n    points: 20\n');
  });

  it('compiles a component test file as the class selector and keeps its titles bare', () => {
    const yaml = compileGradingYaml(
      model([
        card({
          id: 'web-tests',
          className: 'tests/deep/sum.spec.ts',
          methods: ['sums two numbers', 'keeps the sign'],
        }),
      ]),
    );

    expect(yaml).toContain(
      'select:\n      classes:\n        - "tests/deep/sum.spec.ts"\n      methods:\n' +
        '        - "sums two numbers"\n        - "keeps the sign"\n',
    );
  });
});

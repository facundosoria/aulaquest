import { describe, expect, it } from 'vitest';

import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';

import { syncSuiteToComponent } from './suite-to-component';

const EVALUATION = 'tests/composition-evaluation.json';
const API_TEST = 'tests/components/api/src/test/java/ar/edu/utn/hidden/GeneratedBugFixTest.java';
const MAIN_TEST = 'tests/components/api/src/test/java/ar/edu/utn/hidden/MainTest.java';
const WEB_TEST = 'tests/components/web/tests/hidden/bug-fix.test.js';

const selecting = (...ids: string[]): WorkspaceFileDto => ({
  path: EVALUATION,
  content: JSON.stringify({ composition_version: 2, selected_components: ids }),
});

/** The tests branch of a Java + JavaScript bug-fixing challenge, as the backend seeds it. */
const FILES: readonly WorkspaceFileDto[] = [
  selecting('api', 'web'),
  { path: API_TEST, content: 'class GeneratedBugFixTest {}' },
  { path: MAIN_TEST, content: 'class MainTest {}' },
  { path: WEB_TEST, content: "it('works', () => {});" },
];

const HEADER = [
  'schemaVersion: 1',
  'profile: java21-junit',
  'limits:',
  '  timeoutSec: 120',
  '  memoryMb: 1024',
  '',
].join('\n');

const SUITES = [
  'suites:',
  '  - id: backend',
  '    points: 50',
  '    scoring: proportional',
  '    select:',
  '      classes: ["ar.edu.utn.hidden.GeneratedBugFixTest", "ar.edu.utn.hidden.MainTest"]',
  '  - id: frontend',
  '    points: 50',
  '    scoring: proportional',
  '    select:',
  '      classes: ["tests/hidden/bug-fix.test.js"]',
  '',
].join('\n');

const MAP = 'suite_to_component:\n  backend: api\n  frontend: web\n';

describe('syncSuiteToComponent', () => {
  it('adds the map the hidden test folders give, keeping the rest of the file', () => {
    expect(syncSuiteToComponent(HEADER + SUITES, FILES)).toBe(HEADER + SUITES + MAP);
  });

  // Java + JavaScript and Java + TypeScript share the path: only the extension of the Vitest file changes.
  it.each(['test.js', 'test.ts', 'spec.js', 'spec.ts', 'test.mts'])(
    'maps the frontend suite of a Java challenge whose frontend test is a .%s file',
    extension => {
      const file = `tests/hidden/bug-fix.${extension}`;
      const files = [...FILES.slice(0, 3), { path: `tests/components/web/${file}`, content: '' }];
      const suites = SUITES.replace('tests/hidden/bug-fix.test.js', file);

      expect(syncSuiteToComponent(HEADER + suites, files)).toBe(HEADER + suites + MAP);
    },
  );

  it('leaves a file whose map already says the same untouched, however it is written', () => {
    const flow = `${HEADER}${SUITES}suite_to_component: {frontend: web, backend: api}\n`;

    expect(syncSuiteToComponent(HEADER + SUITES + MAP, FILES)).toBe(HEADER + SUITES + MAP);
    expect(syncSuiteToComponent(flow, FILES)).toBe(flow);
  });

  it('rewrites a stale map: a new suite is added and a removed one is dropped', () => {
    const stale = `${HEADER}${SUITES}suite_to_component:\n  backend: api\n  old: web\n`;

    expect(syncSuiteToComponent(stale, FILES)).toBe(HEADER + SUITES + MAP);
  });

  it('reads nested classes, ./ prefixes and block lists like the backend', () => {
    const text = [
      'schemaVersion: 1',
      'suites:',
      '  - id: nested',
      '    select:',
      '      classes:',
      '        - ar.edu.utn.hidden.MainTest$Inner',
      '  - id: web-suite',
      '    select:',
      '      classes:',
      '        - ./tests/hidden/bug-fix.test.js',
      '',
    ].join('\n');

    expect(syncSuiteToComponent(text, FILES)).toBe(
      `${text}suite_to_component:\n  nested: api\n  web-suite: web\n`,
    );
  });

  it('quotes a suite id YAML would read as another value', () => {
    const text = [
      'schemaVersion: 1',
      'suites:',
      '  - id: "yes"',
      '    select:',
      '      classes: [ar.edu.utn.hidden.MainTest]',
      '',
    ].join('\n');

    expect(syncSuiteToComponent(text, FILES)).toBe(`${text}suite_to_component:\n  "yes": api\n`);
  });

  it('keeps the line endings of the file', () => {
    const crlf = (HEADER + SUITES).replaceAll('\n', '\r\n');

    expect(syncSuiteToComponent(crlf, FILES)).toBe(crlf + MAP.replaceAll('\n', '\r\n'));
  });

  // Review of PR 2932: the backend resolves the C# types declared in a component folder, so the
  // editor must too, or a C# + frontend composition keeps an unsynced map.
  describe('with C# tests in a component folder', () => {
    const CSHARP_TEST = [
      '// namespace Commented.Out;',
      'namespace Exercise.Hidden;',
      '',
      '[TestClass]',
      'public class SomeTests',
      '{',
      '    [TestMethod] public void Adds() { }',
      '}',
      '',
    ].join('\n');
    const csharpFiles: WorkspaceFileDto[] = [
      selecting('api', 'web'),
      { path: 'tests/components/api/tests/hidden/SomeTests.cs', content: CSHARP_TEST },
      { path: WEB_TEST, content: "it('works', () => {});" },
    ];
    const csharpSuites = SUITES.replace(
      '["ar.edu.utn.hidden.GeneratedBugFixTest", "ar.edu.utn.hidden.MainTest"]',
      '["Exercise.Hidden.SomeTests"]',
    );

    it('maps a suite to the component whose folder declares its qualified type', () => {
      expect(syncSuiteToComponent(HEADER + csharpSuites, csharpFiles)).toBe(
        HEADER + csharpSuites + MAP,
      );
    });

    it('reads block namespaces and ignores the commented ones', () => {
      const block = CSHARP_TEST.replace(
        'namespace Exercise.Hidden;',
        'namespace Exercise.Hidden {',
      ).concat('}\n');
      const files = [csharpFiles[0], { ...csharpFiles[1], content: block }, csharpFiles[2]];
      const commented = csharpSuites.replace(
        'Exercise.Hidden.SomeTests',
        'Commented.Out.SomeTests',
      );

      expect(syncSuiteToComponent(HEADER + csharpSuites, files)).toBe(HEADER + csharpSuites + MAP);
      expect(syncSuiteToComponent(HEADER + commented, files)).toBe(HEADER + commented);
    });
  });

  describe('leaves the text as it is', () => {
    it('without an evaluation that selects components', () => {
      const withoutEvaluation = FILES.slice(1);

      expect(syncSuiteToComponent(HEADER + SUITES, withoutEvaluation)).toBe(HEADER + SUITES);
      expect(syncSuiteToComponent(HEADER + SUITES, [selecting(), ...withoutEvaluation])).toBe(
        HEADER + SUITES,
      );
      expect(
        syncSuiteToComponent(HEADER + SUITES, [
          { path: EVALUATION, content: '{ broken' },
          ...withoutEvaluation,
        ]),
      ).toBe(HEADER + SUITES);
    });

    it('for the legacy layout, where no suite has its classes in a component folder', () => {
      const legacy = [
        selecting('api'),
        { path: 'tests/src/test/java/ar/edu/utn/hidden/MainTest.java', content: '' },
      ];
      const text = `${HEADER}suites:\n  - id: all\n    select:\n      classes: [ar.edu.utn.hidden.MainTest]\n`;

      expect(syncSuiteToComponent(text, legacy)).toBe(text);
    });

    it('when a suite matches no folder, more than one, or a component the evaluation leaves out', () => {
      const unknown = SUITES.replace(
        'tests/hidden/bug-fix.test.js',
        'tests/hidden/missing.test.js',
      );
      const spanning = SUITES.replace(
        '"ar.edu.utn.hidden.MainTest"]',
        '"ar.edu.utn.hidden.MainTest", "tests/hidden/bug-fix.test.js"]',
      );

      expect(syncSuiteToComponent(HEADER + unknown, FILES)).toBe(HEADER + unknown);
      expect(syncSuiteToComponent(HEADER + spanning, FILES)).toBe(HEADER + spanning);
      expect(syncSuiteToComponent(HEADER + SUITES, [selecting('api'), ...FILES.slice(1)])).toBe(
        HEADER + SUITES,
      );
    });

    it('when the file is empty, invalid or has no suites list', () => {
      for (const text of ['', 'suites: [unclosed', 'schemaVersion: 1\n', '- a\n- b\n']) {
        expect(syncSuiteToComponent(text, FILES)).toBe(text);
      }
    });
  });
});

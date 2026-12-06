import { describe, expect, it } from 'vitest';

import { readGradingSuites } from '../auto-grading/data-access/cards/grading-yaml-to-cards';

import { fitSampleToComposition } from './bug-fix-graded-frontend-sample';
import { WorkspaceFileDto } from './practical-challenges.models';
import { buildBugFixingSample } from './sample-bug-fixing.fixture';

const COMPOSITION = '.tpi/composition.json';
const EVALUATION = 'tests/composition-evaluation.json';
const GRADING = 'tests/grading.yml';
const BACKEND_TEST =
  'tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java';
const CLASSIC_TEST = 'tests/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java';
const FRONTEND_TEST = 'tests/components/web/tests/hidden/bug-fix.test.ts';
const FRONTEND_HELPER = 'tests/components/web/tests/hidden/helpers.ts';

const graded = JSON.stringify({
  composition_version: 2,
  components: [
    { id: 'api', function: 'BACKEND', root: '.' },
    { id: 'web', function: 'FRONTEND', root: 'frontend', stack_id: 'typescript-frontend' },
  ],
});

const ungraded = JSON.stringify({
  composition_version: 2,
  components: [
    { id: 'api', function: 'BACKEND', root: '.' },
    { id: 'web', function: 'FRONTEND', root: 'frontend' },
  ],
});

const selecting = (...ids: string[]): string => JSON.stringify({ selected_components: ids });

/** A Java bug-fixing draft whose frontend is graded, as the backend lays it out. */
const DRAFT: readonly WorkspaceFileDto[] = [
  { path: COMPOSITION, content: graded },
  { path: EVALUATION, content: selecting('api', 'web') },
  { path: 'tests/components/api/src/test/java/ar/edu/utn/hidden/MainTest.java', content: 'old' },
  { path: FRONTEND_TEST, content: 'web test' },
  { path: FRONTEND_HELPER, content: 'helper' },
  { path: 'frontend/src/main.ts', content: 'app' },
];

/** The same draft with another evaluation, or with none. */
const draftSelecting = (evaluation: string | null): WorkspaceFileDto[] =>
  DRAFT.flatMap(file => {
    if (file.path !== EVALUATION) return [file];
    return evaluation === null ? [] : [{ path: EVALUATION, content: evaluation }];
  });

const paths = (files: readonly WorkspaceFileDto[]): string[] => files.map(file => file.path);

const gradingOf = (files: readonly WorkspaceFileDto[]): string =>
  files.find(file => file.path === GRADING)?.content ?? '';

/** The draft files a save would delete: the ones the fitted sample no longer holds, the frontend project aside. */
const dropped = (
  draft: readonly WorkspaceFileDto[],
  fitted: readonly WorkspaceFileDto[],
): string[] =>
  paths(draft).filter(path => !path.startsWith('frontend/') && !paths(fitted).includes(path));

describe('fitSampleToComposition', () => {
  const sample = buildBugFixingSample('readme');

  it('leaves the sample as it is when the draft has no composition', () => {
    expect(fitSampleToComposition([], sample)).toEqual(sample);
    expect(
      fitSampleToComposition([{ path: 'frontend/src/main.ts', content: 'app' }], sample),
    ).toEqual(sample);
  });

  describe('with both components selected', () => {
    it('moves the private Java tests of the sample under the backend component', () => {
      const fitted = paths(fitSampleToComposition(DRAFT, sample));

      expect(fitted).toContain(BACKEND_TEST);
      expect(fitted).toContain(
        'tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingRulesTest.java',
      );
      expect(fitted.some(path => path.startsWith('tests/src/'))).toBe(false);
    });

    it('keeps the composition, the evaluation and the frontend tests of the draft', () => {
      const fitted = fitSampleToComposition(DRAFT, sample);

      for (const kept of DRAFT.slice(0, 2).concat(DRAFT.slice(3, 5))) {
        expect(fitted).toContainEqual(kept);
      }
      // The old Java tests and the frontend project are not the sample's: the editor keeps or drops them itself.
      expect(dropped(DRAFT, fitted)).toEqual([
        'tests/components/api/src/test/java/ar/edu/utn/hidden/MainTest.java',
      ]);
      expect(paths(fitted)).not.toContain('frontend/src/main.ts');
    });

    it('grades the frontend next to the suites of the sample', () => {
      const grading = gradingOf(fitSampleToComposition(DRAFT, sample));

      expect(grading).toContain('ar.edu.utn.hidden.ShippingBoundaryTest');
      expect(grading).toContain('- id: frontend');
      expect(grading).toContain('- tests/hidden/bug-fix.test.ts');
      expect(grading).not.toContain('helpers.ts');
    });

    it('shows the student only the score of the frontend suite, like the suites of the sample', () => {
      const grading = gradingOf(fitSampleToComposition(DRAFT, sample));
      const frontendSuite = grading.slice(grading.indexOf('- id: frontend'));

      expect(frontendSuite).toMatch(/^ {4}visibility: score$/m);
      expect(frontendSuite.indexOf('visibility: score')).toBeLessThan(
        frontendSuite.indexOf('select:'),
      );
    });

    // Issue 2026-P4-BE/tpi-practical-challenge#656: without the map the Sandbox reads the Vitest file
    // of the frontend suite with the Java syntax of java21-junit and refuses the draft.
    it('maps every suite to the component whose folder holds its tests', () => {
      const grading = gradingOf(fitSampleToComposition(DRAFT, sample));

      expect(grading).toMatch(
        /\nsuite_to_component:\n {2}boundary: api\n {2}rules: api\n {2}frontend: web\n$/,
      );
    });
  });

  // The two composed bug-fixing types of the issue, laid out as the backend seeds them: the Java project
  // under components/api and the frontend graded by its own stack.
  describe.each([
    { language: 'JavaScript', stack: 'javascript-frontend', test: 'bug-fix.test.js' },
    { language: 'TypeScript', stack: 'typescript-frontend', test: 'bug-fix.test.ts' },
  ])('for a Java + $language challenge', ({ stack, test }) => {
    const seeded: readonly WorkspaceFileDto[] = [
      {
        path: COMPOSITION,
        content: JSON.stringify({
          composition_version: 2,
          components: [
            { id: 'api', function: 'BACKEND', root: 'components/api' },
            { id: 'web', function: 'FRONTEND', root: 'frontend', stack_id: stack },
          ],
        }),
      },
      { path: EVALUATION, content: selecting('api', 'web') },
      { path: `tests/components/web/tests/hidden/${test}`, content: "it('ok', () => {});" },
      { path: GRADING, content: 'schemaVersion: 1\nprofile: java21-junit\nsuites: []\n' },
    ];

    it('grades the frontend test and maps every suite to its component', () => {
      const fitted = fitSampleToComposition(seeded, sample);
      const grading = gradingOf(fitted);

      expect(paths(fitted)).toContain(BACKEND_TEST);
      expect(paths(fitted)).toContain(`tests/components/web/tests/hidden/${test}`);
      expect(grading).toContain(`- tests/hidden/${test}`);
      expect(grading).toMatch(
        /\nsuite_to_component:\n {2}boundary: api\n {2}rules: api\n {2}frontend: web\n$/,
      );
    });

    it('leaves a grading file the test cards can edit, hiding the frontend test names', () => {
      const read = readGradingSuites(gradingOf(fitSampleToComposition(seeded, sample)));

      expect(read.unsupported).toBe(false);
      expect(read.cards.map(card => [card.id, card.points])).toEqual([
        ['boundary', 20],
        ['rules', 30],
        ['frontend', 50],
      ]);
      // The test names of the frontend suite ("a cart exactly at the threshold…") would hint at the bug.
      expect(read.cards.find(card => card.id === 'frontend')?.visibility).toBe('score');
    });

    // The template seeds a second private Vitest file (web-starter) next to bug-fix: one suite that selected both
    // could not be edited as cards, and the whole execution tab became read-only.
    it('gives each private Vitest file its own suite, sharing the frontend points', () => {
      const starter = test.replace('bug-fix', 'web-starter');
      const fitted = fitSampleToComposition(
        [...seeded, { path: `tests/components/web/tests/hidden/${starter}`, content: 'ok' }],
        sample,
      );
      const grading = gradingOf(fitted);
      const read = readGradingSuites(grading);

      expect(read.unsupported).toBe(false);
      expect(read.cards.map(card => [card.id, card.points, card.className])).toEqual([
        ['boundary', 20, 'ar.edu.utn.hidden.ShippingBoundaryTest'],
        ['rules', 30, 'ar.edu.utn.hidden.ShippingRulesTest'],
        ['frontend-bug-fix', 25, `tests/hidden/${test}`],
        ['frontend-web-starter', 25, `tests/hidden/${starter}`],
      ]);
      expect(grading).toMatch(
        /\nsuite_to_component:\n {2}boundary: api\n {2}rules: api\n {2}frontend-bug-fix: web\n {2}frontend-web-starter: web\n$/,
      );
    });
  });

  it('gives the first frontend suite the remainder when the files do not share the points evenly', () => {
    const files = ['a.test.ts', 'b.test.ts', 'c.test.ts'].map(name => ({
      path: `tests/components/web/tests/hidden/${name}`,
      content: 'ok',
    }));
    const read = readGradingSuites(gradingOf(fitSampleToComposition([...DRAFT, ...files], sample)));

    expect(
      read.cards.filter(card => card.id.startsWith('frontend')).map(card => card.points),
    ).toEqual([14, 12, 12, 12]);
    expect(read.cards.reduce((sum, card) => sum + (card.points ?? 0), 0)).toBe(100);
  });

  describe('when the evaluation leaves out a frontend that has a stack', () => {
    const backendOnly = draftSelecting(selecting('api'));

    it('keeps the composition, its selection and the private tests of the frontend', () => {
      const fitted = fitSampleToComposition(backendOnly, sample);

      for (const kept of [backendOnly[0], backendOnly[1], backendOnly[3], backendOnly[4]]) {
        expect(fitted).toContainEqual(kept);
      }
      // Only the old tests of the backend go, which the sample replaces: a save deletes nothing else.
      expect(dropped(backendOnly, fitted)).toEqual([
        'tests/components/api/src/test/java/ar/edu/utn/hidden/MainTest.java',
      ]);
    });

    it('puts the private Java tests under the backend component, which the evaluation grades from there', () => {
      const fitted = paths(fitSampleToComposition(backendOnly, sample));

      expect(fitted).toContain(BACKEND_TEST);
      expect(fitted.some(path => path.startsWith('tests/src/'))).toBe(false);
    });

    it('adds no frontend suite, so the grading file agrees with the evaluation', () => {
      const grading = gradingOf(fitSampleToComposition(backendOnly, sample));

      // The suites are the sample's; only the map of their component is added, as the backend writes it.
      expect(grading).toBe(
        `${gradingOf(sample)}suite_to_component:\n  boundary: api\n  rules: api\n`,
      );
      expect(grading).not.toContain('- id: frontend');
    });
  });

  it('keeps the composition of a frontend without a stack and adds no suite for it', () => {
    const draft = [
      { path: COMPOSITION, content: ungraded },
      ...draftSelecting(selecting('api', 'web')).slice(1),
    ];

    const fitted = fitSampleToComposition(draft, sample);

    expect(dropped(draft, fitted)).toEqual([
      'tests/components/api/src/test/java/ar/edu/utn/hidden/MainTest.java',
    ]);
    expect(paths(fitted)).toContain(BACKEND_TEST);
    expect(gradingOf(fitted)).not.toContain('- id: frontend');
  });

  it('keeps the composition and leaves the tests in the classic folder when no evaluation selects the backend', () => {
    for (const draft of [draftSelecting(null), draftSelecting('{ broken')]) {
      const fitted = fitSampleToComposition(draft, sample);

      expect(paths(fitted)).toContain(COMPOSITION);
      expect(paths(fitted)).toContain(CLASSIC_TEST);
      expect(paths(fitted)).not.toContain(BACKEND_TEST);
      expect(gradingOf(fitted)).not.toContain('- id: frontend');
      // Without a selected backend the sample fills no component, so the tests of both are the draft's own.
      expect(dropped(draft, fitted)).toEqual([]);
    }
  });

  describe('when the backend component lives under components/api', () => {
    const composed = JSON.stringify({
      composition_version: 2,
      components: [
        { id: 'api', function: 'BACKEND', root: 'components/api' },
        { id: 'web', function: 'FRONTEND', root: 'frontend', stack_id: 'typescript-frontend' },
      ],
    });
    const draft: readonly WorkspaceFileDto[] = [
      { path: COMPOSITION, content: composed },
      { path: EVALUATION, content: selecting('api', 'web') },
      { path: '.gitignore', content: 'node_modules/\n' },
      { path: 'components/api/pom.xml', content: 'old pom' },
      { path: FRONTEND_TEST, content: 'web test' },
    ];

    it('places the Java project under the root of the backend component', () => {
      const fitted = paths(fitSampleToComposition(draft, sample));

      expect(fitted).toContain('components/api/pom.xml');
      expect(fitted).toContain('components/api/.gitignore');
      expect(fitted).toContain('components/api/src/main/java/ar/edu/utn/Main.java');
      expect(fitted).toContain(
        'components/api/src/test/java/ar/edu/utn/visible/ShippingCalculatorVisibleTest.java',
      );
      expect(fitted).toContain(BACKEND_TEST);
      expect(fitted).toContain('README.md');
      expect(fitted).toContain(GRADING);
      expect(fitted).not.toContain('pom.xml');
      expect(fitted.some(path => path.startsWith('src/'))).toBe(false);
      expect(fitted.some(path => path.startsWith('tests/src/'))).toBe(false);
    });

    it('keeps the root .gitignore of the draft', () => {
      expect(fitSampleToComposition(draft, sample)).toContainEqual({
        path: '.gitignore',
        content: 'node_modules/\n',
      });
    });
  });

  it('still lays the sample out at the repository root for a backend with root ".", none or "./"', () => {
    for (const root of [{ root: '.' }, {}, { root: './' }]) {
      const composition = JSON.stringify({
        composition_version: 2,
        components: [{ id: 'api', function: 'BACKEND', ...root }],
      });
      const draft = [
        { path: COMPOSITION, content: composition },
        { path: EVALUATION, content: selecting('api') },
      ];

      const fitted = paths(fitSampleToComposition(draft, sample));

      expect(fitted).toContain('pom.xml');
      expect(fitted).toContain('src/main/java/ar/edu/utn/Main.java');
      expect(fitted).toContain(BACKEND_TEST);
    }
  });

  describe('the grading points', () => {
    const pointsOf = (grading: string): number[] =>
      [...grading.matchAll(/^\s*points:\s*(\d+)\s*$/gm)].map(match => Number(match[1]));
    const sum = (values: number[]): number => values.reduce((total, value) => total + value, 0);
    const withSuites = (...points: number[]): WorkspaceFileDto[] => [
      {
        path: GRADING,
        content: [
          'schemaVersion: 1',
          'suites:',
          ...points.flatMap((value, i) => [
            `  - id: s${i}`,
            `    points: ${value}`,
            '    scoring: proportional',
          ]),
          '',
        ].join('\n'),
      },
    ];

    it('add up to 100 with the frontend suite for the two suites of the sample', () => {
      const points = pointsOf(gradingOf(fitSampleToComposition(DRAFT, sample)));

      expect(points).toEqual([20, 30, 50]);
      expect(sum(points)).toBe(100);
    });

    it('add up to 100 with the frontend suite for three suites that do not divide evenly', () => {
      const points = pointsOf(gradingOf(fitSampleToComposition(DRAFT, withSuites(30, 30, 40))));

      expect(points).toHaveLength(4);
      expect(points[3]).toBe(50);
      expect(sum(points)).toBe(100);

      const uneven = pointsOf(gradingOf(fitSampleToComposition(DRAFT, withSuites(33, 33, 34))));
      expect(sum(uneven)).toBe(100);
      expect(uneven.every(value => value > 0)).toBe(true);
    });

    it('stay as the sample has them when no frontend suite is added', () => {
      const backendOnly = draftSelecting(selecting('api'));

      expect(pointsOf(gradingOf(fitSampleToComposition(backendOnly, sample)))).toEqual([40, 60]);
    });
  });

  it('never changes the files it was given', () => {
    const before = JSON.stringify([DRAFT, sample]);

    fitSampleToComposition(DRAFT, sample);

    expect(JSON.stringify([DRAFT, sample])).toBe(before);
  });
});

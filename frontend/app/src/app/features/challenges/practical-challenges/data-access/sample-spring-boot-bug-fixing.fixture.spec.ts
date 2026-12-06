import { describe, expect, it } from 'vitest';

import { readGradingSuites } from '../auto-grading/data-access/cards/grading-yaml-to-cards';

import { WorkspaceFileDto } from './practical-challenges.models';
import {
  buildSpringBootBugFixingSample,
  replaceSpringBootExercise,
  springBootSampleMainPath,
} from './sample-spring-boot-bug-fixing.fixture';

const ROOT = 'components/api';

// The tree the Spring Boot (no database) template provisions, as read from a real challenge repository.
const TEMPLATE: readonly WorkspaceFileDto[] = [
  '.gitignore',
  '.tpi/composition.json',
  `${ROOT}/.gitignore`,
  `${ROOT}/README.md`,
  `${ROOT}/examples/EXAMPLES.md`,
  `${ROOT}/pom.xml`,
  `${ROOT}/src/main/java/ar/edu/utn/Application.java`,
  `${ROOT}/src/main/java/ar/edu/utn/student/Student.java`,
  `${ROOT}/src/main/java/ar/edu/utn/student/StudentController.java`,
  `${ROOT}/src/main/java/ar/edu/utn/student/StudentService.java`,
  `${ROOT}/src/main/resources/application.properties`,
  `${ROOT}/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java`,
  'tests/composition-evaluation.json',
  'tests/grading.yml',
  'tests/reference/ar/edu/utn/student/StudentService.java',
  `tests/${ROOT}/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java`,
].map(path => ({ path, content: `template ${path}` }));

const paths = (files: readonly WorkspaceFileDto[]): string[] => files.map(file => file.path);

describe('Spring Boot bug-fixing sample', () => {
  it('opens the file that holds the defect, which the sample ships', () => {
    const main = springBootSampleMainPath(ROOT);

    expect(main).toBe(`${ROOT}/src/main/java/ar/edu/utn/shipping/ShippingCalculator.java`);
    expect(paths(buildSpringBootBugFixingSample(ROOT, 'readme'))).toContain(main);
  });

  it('puts the code and the visible test under the component and the private tests in the tests folder', () => {
    const sample = paths(buildSpringBootBugFixingSample(ROOT, 'readme'));

    expect(sample).toEqual(
      expect.arrayContaining([
        `${ROOT}/README.md`,
        `${ROOT}/src/main/java/ar/edu/utn/shipping/ShippingCalculator.java`,
        `${ROOT}/src/test/java/ar/edu/utn/visible/ShippingCalculatorVisibleTest.java`,
        'tests/grading.yml',
        `tests/${ROOT}/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java`,
        `tests/${ROOT}/src/test/java/ar/edu/utn/hidden/ShippingRulesTest.java`,
      ]),
    );
    expect(sample.filter(path => path.startsWith('src/'))).toEqual([]);
    expect(new Set(sample).size).toBe(sample.length);
  });

  it('grades with the stack profile and selects the private classes it ships', () => {
    const sample = buildSpringBootBugFixingSample(ROOT, 'readme');
    const grading = sample.find(file => file.path === 'tests/grading.yml')?.content ?? '';

    expect(grading).toContain('profile: java21-spring');
    expect(grading).not.toContain('java21-junit');
    for (const name of ['ShippingBoundaryTest', 'ShippingRulesTest']) {
      expect(grading).toContain(`ar.edu.utn.hidden.${name}`);
      expect(paths(sample)).toContain(`tests/${ROOT}/src/test/java/ar/edu/utn/hidden/${name}.java`);
    }
  });

  it('keeps the deliberate defect and ships no reference solution', () => {
    const sample = buildSpringBootBugFixingSample(ROOT, 'readme');
    const main =
      sample.find(file => file.path.endsWith('shipping/ShippingCalculator.java'))?.content ?? '';

    expect(main).toContain('cartTotalCents > freeShippingThresholdCents');
    expect(main).not.toContain('>= freeShippingThresholdCents');
    expect(paths(sample).some(path => path.startsWith('tests/reference/'))).toBe(false);
  });

  it('replaces the owned exercise of the template and keeps the project around it', () => {
    const next = paths(replaceSpringBootExercise(TEMPLATE, ROOT, 'readme'));

    for (const kept of [
      '.tpi/composition.json',
      'tests/composition-evaluation.json',
      `${ROOT}/pom.xml`,
      `${ROOT}/src/main/java/ar/edu/utn/Application.java`,
      `${ROOT}/src/main/resources/application.properties`,
      `${ROOT}/examples/EXAMPLES.md`,
      `${ROOT}/.gitignore`,
      '.gitignore',
    ]) {
      expect(next).toContain(kept);
    }
    for (const removed of [
      `${ROOT}/src/main/java/ar/edu/utn/student/Student.java`,
      `${ROOT}/src/main/java/ar/edu/utn/student/StudentController.java`,
      `${ROOT}/src/main/java/ar/edu/utn/student/StudentService.java`,
      `${ROOT}/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java`,
      'tests/reference/ar/edu/utn/student/StudentService.java',
      `tests/${ROOT}/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java`,
    ]) {
      expect(next).not.toContain(removed);
    }
    expect(next).toContain(`${ROOT}/src/main/java/ar/edu/utn/shipping/ShippingCalculator.java`);
    expect(new Set(next).size).toBe(next.length);
  });

  it('replaces the files it owns with its own content and never edits the draft it was given', () => {
    const before = JSON.stringify(TEMPLATE);
    const next = replaceSpringBootExercise(TEMPLATE, ROOT, 'the assignment');

    expect(next.find(file => file.path === `${ROOT}/README.md`)?.content).toBe('the assignment');
    expect(next.find(file => file.path === 'tests/grading.yml')?.content).toContain(
      'java21-spring',
    );
    expect(JSON.stringify(TEMPLATE)).toBe(before);
  });

  it('is idempotent: loading it twice leaves the same files', () => {
    const once = replaceSpringBootExercise(TEMPLATE, ROOT, 'readme');
    const twice = replaceSpringBootExercise(once, ROOT, 'readme');

    expect(paths(twice).sort()).toEqual(paths(once).sort());
  });

  it('keeps unrelated files of another component untouched', () => {
    const extra = { path: 'frontend/package.json', content: '{}' };
    const next = replaceSpringBootExercise([...TEMPLATE, extra], ROOT, 'readme');

    expect(next).toContainEqual(extra);
  });

  it('removes the hidden tests an older draft still holds in the classic folder', () => {
    const legacy = {
      path: 'tests/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java',
      content: 'legacy',
    };
    const next = paths(replaceSpringBootExercise([...TEMPLATE, legacy], ROOT, 'readme'));

    expect(next).not.toContain(legacy.path);
    expect(next.filter(path => path.includes('/hidden/'))).toEqual([
      `tests/${ROOT}/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java`,
      `tests/${ROOT}/src/test/java/ar/edu/utn/hidden/ShippingRulesTest.java`,
    ]);
  });
});

// The tree the Spring Boot with JPA and H2 template provisions, as read from a real challenge repository: the same
// module plus the persistence files around the exercise.
const H2_TEMPLATE: readonly WorkspaceFileDto[] = [
  ...TEMPLATE,
  ...[
    `${ROOT}/src/main/java/ar/edu/utn/student/StudentRepository.java`,
    `${ROOT}/src/main/resources/schema.sql`,
    `${ROOT}/src/main/resources/data.sql`,
  ].map(path => ({ path, content: `template ${path}` })),
];

describe('Spring Boot bug-fixing sample over the JPA and H2 template', () => {
  const next = (): string[] => paths(replaceSpringBootExercise(H2_TEMPLATE, ROOT, 'readme'));

  it('removes the whole template exercise, the entity and the repository included', () => {
    const files = next();

    for (const removed of [
      `${ROOT}/src/main/java/ar/edu/utn/student/Student.java`,
      `${ROOT}/src/main/java/ar/edu/utn/student/StudentRepository.java`,
      `${ROOT}/src/main/java/ar/edu/utn/student/StudentService.java`,
      `${ROOT}/src/main/java/ar/edu/utn/student/StudentController.java`,
    ]) {
      expect(files).not.toContain(removed);
    }
  });

  it('keeps the database setup the stack ships: schema, seed rows and the datasource properties', () => {
    const files = next();

    for (const kept of [
      `${ROOT}/src/main/resources/schema.sql`,
      `${ROOT}/src/main/resources/data.sql`,
      `${ROOT}/src/main/resources/application.properties`,
      `${ROOT}/pom.xml`,
      `${ROOT}/src/main/java/ar/edu/utn/Application.java`,
    ]) {
      expect(files).toContain(kept);
    }
  });

  it('never rewrites the files it keeps and ships the same exercise as for the other variant', () => {
    const replaced = replaceSpringBootExercise(H2_TEMPLATE, ROOT, 'readme');
    const plain = replaceSpringBootExercise(TEMPLATE, ROOT, 'readme');
    const bytesOf = (files: readonly WorkspaceFileDto[], path: string): string | undefined =>
      files.find(file => file.path === path)?.content;

    for (const kept of [`${ROOT}/src/main/resources/schema.sql`, `${ROOT}/pom.xml`]) {
      expect(bytesOf(replaced, kept)).toBe(bytesOf(H2_TEMPLATE, kept));
    }
    for (const owned of paths(buildSpringBootBugFixingSample(ROOT, 'readme'))) {
      expect(bytesOf(replaced, owned)).toBe(bytesOf(plain, owned));
    }
  });

  it('is idempotent over the JPA and H2 tree too', () => {
    const once = replaceSpringBootExercise(H2_TEMPLATE, ROOT, 'readme');

    expect(paths(replaceSpringBootExercise(once, ROOT, 'readme')).sort()).toEqual(
      paths(once).sort(),
    );
  });
});

describe('Spring Boot sample grading.yml', () => {
  const draftWith = (grading: string): WorkspaceFileDto[] =>
    TEMPLATE.map(file =>
      file.path === 'tests/grading.yml' ? { ...file, content: grading } : file,
    );
  const gradingOf = (files: readonly WorkspaceFileDto[]): string =>
    files.find(file => file.path === 'tests/grading.yml')?.content ?? '';

  it('keeps the profile, the limits and the other keys of the draft grading and replaces the suites', () => {
    const header = [
      'schemaVersion: 1',
      'profile: java21-spring',
      'limits:',
      '  timeoutSec: 30',
      '  memoryMb: 256',
      'suites:',
      '  - id: old',
      '    name: "Old"',
      '    points: 100',
      '',
    ].join('\n');

    const grading = gradingOf(replaceSpringBootExercise(draftWith(header), ROOT, 'r'));

    expect(grading).toContain('timeoutSec: 30');
    expect(grading).toContain('memoryMb: 256');
    expect(grading).not.toContain('id: old');
    expect(grading).toContain('ar.edu.utn.hidden.ShippingBoundaryTest');
  });

  it('uses 60 s and 512 MB when the draft has no grading file', () => {
    const draft = TEMPLATE.filter(file => file.path !== 'tests/grading.yml');

    const grading = gradingOf(replaceSpringBootExercise(draft, ROOT, 'r'));

    expect(grading).toContain('profile: java21-spring');
    expect(grading).toContain('timeoutSec: 60');
    expect(grading).toContain('memoryMb: 512');
  });
});

describe('Spring Boot sample over a draft that grades a frontend', () => {
  const GRADING = 'tests/grading.yml';
  const composition = (stack: string): string =>
    JSON.stringify({
      composition_version: 2,
      components: [
        { id: 'api', function: 'BACKEND', root: ROOT },
        { id: 'web', function: 'FRONTEND', root: 'components/web', stack_id: stack },
      ],
    });
  const evaluation = (...ids: string[]): string => JSON.stringify({ selected_components: ids });
  const draftFor = (stack: string, test: string, selected = ['api', 'web']): WorkspaceFileDto[] =>
    [
      ...TEMPLATE.filter(file => file.path !== '.tpi/composition.json'),
      { path: '.tpi/composition.json', content: composition(stack) },
      { path: 'tests/composition-evaluation.json', content: evaluation(...selected) },
      { path: `tests/components/web/${test}`, content: 'web test' },
    ].map(file =>
      file.path === 'tests/composition-evaluation.json'
        ? { path: file.path, content: evaluation(...selected) }
        : file,
    );
  const gradingOf = (files: readonly WorkspaceFileDto[]): string =>
    files.find(file => file.path === GRADING)?.content ?? '';
  const pointsOf = (grading: string): number[] =>
    [...grading.matchAll(/^\s+points:\s*(\d+)\s*$/gm)].map(match => Number(match[1]));
  const mapOf = (grading: string): string =>
    grading
      .slice(grading.search(/^suite_to_component:/m))
      .replace(/\s+/g, ' ')
      .trim();

  it.each([
    ['javascript-frontend', 'tests/hidden/bug-fix.test.js'],
    ['typescript-frontend', 'tests/hidden/bug-fix.test.ts'],
  ])('keeps a frontend suite and maps every suite to its component (%s)', (stack, test) => {
    const grading = gradingOf(replaceSpringBootExercise(draftFor(stack, test), ROOT, 'r'));

    expect(grading).toContain('id: boundary');
    expect(grading).toContain('id: rules');
    expect(grading).toContain('id: frontend');
    expect(grading).toContain(`- ${test}`);
    expect(pointsOf(grading).reduce((sum, points) => sum + points, 0)).toBe(100);
    expect(pointsOf(grading)).toEqual([20, 30, 50]);
    expect(mapOf(grading)).toBe('suite_to_component: boundary: api rules: api frontend: web');
    // Every suite shows the student only its score, the frontend one too, as the backend seed writes them.
    expect([...grading.matchAll(/^\s+visibility:\s*(\S+)\s*$/gm)].map(match => match[1])).toEqual([
      'score',
      'score',
      'score',
    ]);
  });

  // The JavaScript template seeds web-starter.test.js next to bug-fix.test.js: one suite selecting both made the
  // execution tab say the file could not be edited as cards.
  it('gives the bug-fix and the web-starter Vitest files a suite each, still editable as cards', () => {
    const draft = [
      ...draftFor('javascript-frontend', 'tests/hidden/bug-fix.test.js'),
      { path: 'tests/components/web/tests/hidden/web-starter.test.js', content: 'starter' },
    ];
    const grading = gradingOf(replaceSpringBootExercise(draft, ROOT, 'r'));

    expect(readGradingSuites(grading).unsupported).toBe(false);
    expect(pointsOf(grading)).toEqual([20, 30, 25, 25]);
    expect(grading).toContain(
      'visibility: score\n    scoring: proportional\n    select:\n      classes:\n        - tests/hidden/web-starter.test.js',
    );
    expect(mapOf(grading)).toBe(
      'suite_to_component: boundary: api rules: api frontend-bug-fix: web frontend-web-starter: web',
    );
  });

  it('adds no frontend suite and no extra points when the evaluation leaves the frontend out', () => {
    const grading = gradingOf(
      replaceSpringBootExercise(
        draftFor('typescript-frontend', 'tests/hidden/a.test.ts', ['api']),
        ROOT,
        'r',
      ),
    );

    expect(grading).not.toContain('id: frontend');
    expect(pointsOf(grading)).toEqual([40, 60]);
  });

  it('keeps the grading of a draft without a frontend as before, with the map the backend derives', () => {
    const grading = gradingOf(replaceSpringBootExercise(TEMPLATE, ROOT, 'r'));

    expect(grading).not.toContain('id: frontend');
    expect(pointsOf(grading)).toEqual([40, 60]);
    expect(grading).not.toContain('suite_to_component');
  });

  it('refreshes a stale suite_to_component map', () => {
    const base = draftFor('typescript-frontend', 'tests/hidden/bug-fix.test.ts');
    const stale = base.map(file =>
      file.path === GRADING
        ? {
            path: file.path,
            content: [
              'schemaVersion: 1',
              'profile: java21-spring',
              'suites:',
              '  - id: old',
              '    points: 100',
              'suite_to_component:',
              '  old: api',
              '',
            ].join('\n'),
          }
        : file,
    );

    const grading = gradingOf(replaceSpringBootExercise(stale, ROOT, 'r'));

    expect(grading).not.toContain('id: old');
    expect(mapOf(grading)).toBe('suite_to_component: boundary: api rules: api frontend: web');
  });
});

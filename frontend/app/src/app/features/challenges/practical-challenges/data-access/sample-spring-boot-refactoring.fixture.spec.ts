import { describe, expect, it } from 'vitest';

import { WorkspaceFileDto } from './practical-challenges.models';
import {
  buildSpringBootRefactoringSample,
  replaceSpringBootRefactoringExercise,
  springBootRefactoringMainPath,
} from './sample-spring-boot-refactoring.fixture';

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
  `${ROOT}/src/main/java/ar/edu/utn/student/StudentService.java`,
  `${ROOT}/src/main/resources/application.properties`,
  `${ROOT}/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java`,
  'tests/composition-evaluation.json',
  'tests/grading.yml',
  'tests/reference/ar/edu/utn/student/StudentService.java',
  `tests/${ROOT}/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java`,
].map(path => ({ path, content: `template ${path}` }));

const paths = (files: readonly WorkspaceFileDto[]): string[] => files.map(file => file.path);

describe('Spring Boot refactoring sample', () => {
  it('opens the file the student has to refactor, which the sample ships', () => {
    const main = springBootRefactoringMainPath(ROOT);

    expect(main).toBe(`${ROOT}/src/main/java/ar/edu/utn/tickets/TicketPricer.java`);
    expect(paths(buildSpringBootRefactoringSample(ROOT, 'readme'))).toContain(main);
  });

  it('puts the code under the component, and the tests, the grading and the policy in the tests folder', () => {
    const sample = paths(buildSpringBootRefactoringSample(ROOT, 'readme'));

    expect(sample).toEqual(
      expect.arrayContaining([
        `${ROOT}/README.md`,
        `${ROOT}/src/main/java/ar/edu/utn/tickets/TicketPricer.java`,
        `${ROOT}/src/test/java/ar/edu/utn/visible/TicketPricerVisibleTest.java`,
        'tests/grading.yml',
        'tests/refactoring.yml',
        `tests/${ROOT}/src/test/java/ar/edu/utn/hidden/TicketPriceTableTest.java`,
        `tests/${ROOT}/src/test/java/ar/edu/utn/hidden/TicketCategoryRulesTest.java`,
      ]),
    );
    expect(sample.filter(path => path.startsWith('src/'))).toEqual([]);
    expect(new Set(sample).size).toBe(sample.length);
  });

  it('grades with the stack profile and selects the private classes it ships', () => {
    const sample = buildSpringBootRefactoringSample(ROOT, 'readme');
    const grading = sample.find(file => file.path === 'tests/grading.yml')?.content ?? '';

    expect(grading).toContain('profile: java21-spring');
    expect(grading).not.toContain('java21-junit');
    for (const name of ['TicketPriceTableTest', 'TicketCategoryRulesTest']) {
      expect(grading).toContain(`ar.edu.utn.hidden.${name}`);
      expect(paths(sample)).toContain(`tests/${ROOT}/src/test/java/ar/edu/utn/hidden/${name}.java`);
    }
  });

  it('ships a valid policy and no reference refactoring', () => {
    const sample = buildSpringBootRefactoringSample(ROOT, 'readme');
    const policy = sample.find(file => file.path === 'tests/refactoring.yml')?.content ?? '';

    expect(policy).toContain('type: REFACTORING');
    expect(policy).toContain('require_all_regression_tests_pass: true');
    expect(paths(sample).some(path => path.startsWith('tests/reference/'))).toBe(false);
  });

  it('replaces the owned exercise of the template, adds the policy and keeps the project around it', () => {
    const next = paths(replaceSpringBootRefactoringExercise(TEMPLATE, ROOT, 'readme'));

    for (const kept of [
      '.tpi/composition.json',
      'tests/composition-evaluation.json',
      `${ROOT}/pom.xml`,
      `${ROOT}/src/main/java/ar/edu/utn/Application.java`,
      `${ROOT}/src/main/resources/application.properties`,
      `${ROOT}/examples/EXAMPLES.md`,
      '.gitignore',
    ]) {
      expect(next).toContain(kept);
    }
    for (const removed of [
      `${ROOT}/src/main/java/ar/edu/utn/student/Student.java`,
      `${ROOT}/src/main/java/ar/edu/utn/student/StudentService.java`,
      `${ROOT}/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java`,
      'tests/reference/ar/edu/utn/student/StudentService.java',
      `tests/${ROOT}/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java`,
    ]) {
      expect(next).not.toContain(removed);
    }
    expect(next).toContain('tests/refactoring.yml');
    expect(new Set(next).size).toBe(next.length);
  });

  it('is idempotent and never edits the draft it was given', () => {
    const before = JSON.stringify(TEMPLATE);
    const once = replaceSpringBootRefactoringExercise(TEMPLATE, ROOT, 'readme');
    const twice = replaceSpringBootRefactoringExercise(once, ROOT, 'readme');

    expect(paths(twice).sort()).toEqual(paths(once).sort());
    expect(JSON.stringify(TEMPLATE)).toBe(before);
  });

  it('keeps unrelated files of another component untouched', () => {
    const extra = { path: 'frontend/package.json', content: '{}' };

    expect(
      replaceSpringBootRefactoringExercise([...TEMPLATE, extra], ROOT, 'readme'),
    ).toContainEqual(extra);
  });

  // A Spring Boot draft holds the suite map of its starter exercise. Keeping it named a suite the
  // sample removes, and the Sandbox refused the draft ("unknown suite: suite_to_component.students").
  it('derives the suite map again instead of keeping the one of the replaced exercise', () => {
    const grading = [
      'schemaVersion: 1',
      'profile: java21-spring',
      'limits:',
      '  timeoutSec: 60',
      '  memoryMb: 512',
      'suites:',
      '  - id: students',
      '    name: "Students"',
      '    points: 100',
      '    select:',
      '      classes:',
      '        - ar.edu.utn.hidden.StudentPrefixHiddenTest',
      'suite_to_component:',
      '  students: api',
      '',
    ].join('\n');
    const evaluation = JSON.stringify({
      composition_version: 2,
      selected_components: ['api'],
      components: [{ component_id: 'api', source_root: ROOT, hidden_tests: [] }],
    });
    const draft = TEMPLATE.map(file => {
      if (file.path === 'tests/grading.yml') return { path: file.path, content: grading };
      if (file.path === 'tests/composition-evaluation.json') {
        return { path: file.path, content: evaluation };
      }
      return file;
    });

    const next = replaceSpringBootRefactoringExercise(draft, ROOT, 'readme');
    const result = next.find(file => file.path === 'tests/grading.yml')!.content;

    expect(result).toContain('profile: java21-spring');
    expect(result).not.toContain('students');
    expect(result.replace(/\s+/g, ' ')).toContain('suite_to_component: prices: api rules: api');
  });
});

// The tree the Spring Boot with JPA and H2 template provisions: the same module plus the persistence files.
const H2_TEMPLATE: readonly WorkspaceFileDto[] = [
  ...TEMPLATE,
  ...[
    `${ROOT}/src/main/java/ar/edu/utn/student/StudentRepository.java`,
    `${ROOT}/src/main/resources/schema.sql`,
    `${ROOT}/src/main/resources/data.sql`,
  ].map(path => ({ path, content: `template ${path}` })),
];

describe('Spring Boot refactoring sample over the JPA and H2 template', () => {
  const next = (): string[] =>
    paths(replaceSpringBootRefactoringExercise(H2_TEMPLATE, ROOT, 'readme'));

  it('removes the whole template exercise, the entity and the repository included', () => {
    const files = next();

    expect(files.filter(path => path.includes('/ar/edu/utn/student/'))).toEqual([]);
    expect(files).not.toContain('tests/reference/ar/edu/utn/student/StudentService.java');
  });

  it('keeps the database setup the stack ships and adds the refactoring policy', () => {
    const files = next();

    for (const kept of [
      `${ROOT}/src/main/resources/schema.sql`,
      `${ROOT}/src/main/resources/data.sql`,
      `${ROOT}/src/main/resources/application.properties`,
      `${ROOT}/pom.xml`,
    ]) {
      expect(files).toContain(kept);
    }
    expect(files).toContain('tests/refactoring.yml');
    expect(new Set(files).size).toBe(files.length);
  });

  it('ships the same exercise as for the other variant and is idempotent', () => {
    const replaced = replaceSpringBootRefactoringExercise(H2_TEMPLATE, ROOT, 'readme');
    const plain = replaceSpringBootRefactoringExercise(TEMPLATE, ROOT, 'readme');
    const bytesOf = (files: readonly WorkspaceFileDto[], path: string): string | undefined =>
      files.find(file => file.path === path)?.content;

    for (const owned of paths(buildSpringBootRefactoringSample(ROOT, 'readme'))) {
      expect(bytesOf(replaced, owned)).toBe(bytesOf(plain, owned));
    }
    expect(paths(replaceSpringBootRefactoringExercise(replaced, ROOT, 'readme')).sort()).toEqual(
      paths(replaced).sort(),
    );
  });
});

describe('Spring Boot refactoring sample grading.yml', () => {
  const gradingOf = (files: readonly WorkspaceFileDto[]): string =>
    files.find(file => file.path === 'tests/grading.yml')?.content ?? '';

  it('keeps the limits of the draft grading', () => {
    const draft = TEMPLATE.map(file =>
      file.path === 'tests/grading.yml'
        ? {
            ...file,
            content:
              'schemaVersion: 1\nprofile: java21-spring\nlimits:\n  timeoutSec: 20\n  memoryMb: 256\nsuites: []\n',
          }
        : file,
    );

    const grading = gradingOf(replaceSpringBootRefactoringExercise(draft, ROOT, 'r'));

    expect(grading).toContain('timeoutSec: 20');
    expect(grading).toContain('ar.edu.utn.hidden.TicketPriceTableTest');
  });

  it('uses 60 s and 512 MB when the draft has no grading file', () => {
    const draft = TEMPLATE.filter(file => file.path !== 'tests/grading.yml');

    const grading = gradingOf(replaceSpringBootRefactoringExercise(draft, ROOT, 'r'));

    expect(grading).toContain('timeoutSec: 60');
    expect(grading).toContain('memoryMb: 512');
  });
});

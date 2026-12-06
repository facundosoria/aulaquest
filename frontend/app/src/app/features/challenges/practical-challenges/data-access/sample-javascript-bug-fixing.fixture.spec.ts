import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';
import { isValidAuthoringPath } from './authoring-file-templates';
import { bugFixPreviewProblem } from './bug-fix-baseline-notice';
import {
  buildJavaScriptBugFixingSample,
  JAVASCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH,
  replaceJavaScriptBugFixingExercise,
} from './sample-javascript-bug-fixing.fixture';

/**
 * Shape checks of the JavaScript bug-fixing sample. They cannot prove which tests fail: that was proven by running
 * the exact bytes of the builder with Vitest, laying the private tests at `hidden/` as the Sandbox does. The starter
 * passed the two visible tests and the five rules tests, and failed two of the three boundary tests.
 */
describe('JavaScript bug-fixing sample fixture', () => {
  const readme = '# Assignment text for the student';
  const files = buildJavaScriptBugFixingSample(readme);
  const content = (path: string): string => files.find(file => file.path === path)?.content ?? '';
  const hiddenTests = files.filter(file => file.path.startsWith('tests/hidden/'));
  const visibleTests = files.filter(file => file.path.startsWith('visible/'));

  it('uses valid, unique repository paths within the size budget', () => {
    const paths = files.map(file => file.path);

    expect(paths.every(isValidAuthoringPath)).toBe(true);
    expect(new Set(paths).size).toBe(paths.length);
    expect(files.length).toBeLessThan(50);
    expect(files.reduce((total, file) => total + file.content.length, 0)).toBeLessThan(256 * 1024);
  });

  it('has the entry point, the file to open and the README it was given', () => {
    expect(content('README.md')).toBe(readme);
    expect(content('src/index.js')).toContain("from './shipping.js'");
    expect(content(JAVASCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH)).toContain('export function');
  });

  it('carries the defect and not its fix', () => {
    const main = content(JAVASCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH);

    expect(main).toContain('cartTotalCents > FREE_SHIPPING_THRESHOLD_CENTS');
    expect(main).not.toContain('>=');
    expect(files.some(file => file.path.startsWith('tests/reference/'))).toBe(false);
  });

  it('keeps the private tests apart from the visible ones, as Vitest cases in describe blocks', () => {
    expect(visibleTests.map(file => file.path)).toEqual(['visible/shipping.test.js']);
    expect(hiddenTests.map(file => file.path)).toEqual([
      'tests/hidden/boundary.test.js',
      'tests/hidden/rules.test.js',
    ]);
    for (const test of [...visibleTests, ...hiddenTests]) {
      expect(test.content).toContain("from 'vitest'");
      expect(test.content).toContain('describe(');
      expect(test.content).toContain("from '../src/shipping.js'");
    }
  });

  it('grades both private suites with the Vitest profile and 100 points in all', () => {
    const grading = content('tests/grading.yml');

    expect(grading).toContain('profile: node22-vitest');
    expect(grading).toContain('- hidden/boundary.test.js');
    expect(grading).toContain('- hidden/rules.test.js');
    const points = [...grading.matchAll(/points: (\d+)/g)].map(match => Number(match[1]));
    expect(points.reduce((total, value) => total + value, 0)).toBe(100);
  });

  it('is judged complete by the draft check', () => {
    expect(bugFixPreviewProblem(files, 'JAVASCRIPT')).toBeNull();
  });

  it('returns fresh objects on every call', () => {
    const again = buildJavaScriptBugFixingSample(readme);

    expect(again).toEqual(files);
    expect(again[0]).not.toBe(files[0]);
  });
});

describe('replaceJavaScriptBugFixingExercise', () => {
  const readme = '# Assignment text for the student';
  const TEMPLATE = [
    { path: 'README.md', content: '# JavaScript challenge base template' },
    { path: 'package.json', content: '{"name":"javascript-challenge"}' },
    { path: 'package-lock.json', content: '{"lockfileVersion":3}' },
    { path: 'vitest.config.js', content: 'export default {};' },
    { path: 'vite.config.js', content: 'export default {};' },
    { path: 'index.html', content: '<main id="app"></main>' },
    { path: 'src/style.css', content: 'body {}' },
    { path: '.gitignore', content: 'node_modules/' },
    { path: 'src/index.js', content: 'export function greet(name) { return `Hello, ${name}!`; }' },
    { path: 'visible/index.test.js', content: 'test("greets", () => {});' },
    { path: 'tests/hidden/index.spec.js', content: 'test("keeps the name", () => {});' },
    { path: 'tests/grading.yml', content: 'profile: node22-vitest' },
  ];
  const paths = (draft: readonly { path: string }[]): string[] => draft.map(file => file.path);
  const sample = buildJavaScriptBugFixingSample(readme);

  it('keeps the descriptor, the lock file and the configuration of the template', () => {
    const result = replaceJavaScriptBugFixingExercise(TEMPLATE, readme);

    for (const kept of TEMPLATE.slice(1, 8)) {
      expect(result).toContainEqual(kept);
    }
  });

  it('replaces the generic exercise of the template with the sample', () => {
    const result = replaceJavaScriptBugFixingExercise(TEMPLATE, readme);

    for (const file of sample) {
      expect(result).toContainEqual(file);
    }
    for (const dropped of ['visible/index.test.js', 'tests/hidden/index.spec.js']) {
      expect(paths(result)).not.toContain(dropped);
    }
    expect(result.find(file => file.path === 'src/index.js')?.content).not.toContain('greet');
    expect(new Set(paths(result)).size).toBe(result.length);
  });

  it('drops a script the author added under the exercise folders, and keeps other files', () => {
    const result = replaceJavaScriptBugFixingExercise(
      [
        ...TEMPLATE,
        { path: 'src/helpers/format.js', content: 'export const a = 1;' },
        { path: 'docs/notes.md', content: 'notes' },
      ],
      readme,
    );

    expect(paths(result)).not.toContain('src/helpers/format.js');
    expect(paths(result)).toContain('docs/notes.md');
    expect(paths(result)).toContain('src/style.css');
  });

  it('gives the draft the descriptor of the template only when it has none', () => {
    const withoutDescriptor = replaceJavaScriptBugFixingExercise(
      TEMPLATE.filter(file => file.path !== 'package.json'),
      readme,
    );
    const descriptor = withoutDescriptor.find(file => file.path === 'package.json');

    expect(descriptor?.content).toContain('"type": "module"');
    expect(descriptor?.content).toContain('"test": "vitest run"');
    expect(paths(withoutDescriptor).filter(path => path === 'package.json')).toHaveLength(1);
    expect(
      replaceJavaScriptBugFixingExercise(TEMPLATE, readme).find(
        file => file.path === 'package.json',
      )?.content,
    ).toBe('{"name":"javascript-challenge"}');
  });

  it('does not change the draft it was given', () => {
    const before = TEMPLATE.map(file => ({ ...file }));

    replaceJavaScriptBugFixingExercise(TEMPLATE, readme);

    expect(TEMPLATE).toEqual(before);
  });
});

describe('the README of the JavaScript bug-fixing sample', () => {
  const LANGUAGES = [
    { name: 'es', readme: es.practicalAuthoringV2.loadSample.javascriptBugFixingReadme },
    { name: 'en', readme: en.practicalAuthoringV2.loadSample.javascriptBugFixingReadme },
    { name: 'pt', readme: pt.practicalAuthoringV2.loadSample.javascriptBugFixingReadme },
  ];

  for (const { name, readme } of LANGUAGES) {
    describe(name, () => {
      it('names the file of its exercise and the numbers its tests check', () => {
        expect(readme).toContain('`shippingCostCents`');
        expect(readme).toContain('src/shipping.js');
        for (const amount of ['799', '5000', '1500', 'RangeError']) {
          expect(readme).toContain(amount);
        }
      });

      it('is text for the student: it ships no solution and no private path', () => {
        expect(readme).not.toContain('>=');
        expect(readme).not.toContain('tests/hidden');
        expect(readme).not.toContain('tests/reference');
        expect(readme).not.toContain('grading.yml');
      });

      it('tells how to run the tests with npm, without a build step the project does not have', () => {
        expect(readme).toContain('npm ci');
        expect(readme).toContain('npm test');
        expect(readme).not.toContain('npm run build');
      });
    });
  }
});

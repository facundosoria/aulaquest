import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';
import { isValidAuthoringPath } from './authoring-file-templates';
import {
  buildTypeScriptBugFixingSample,
  TYPESCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH,
} from './sample-typescript-bug-fixing.fixture';
import {
  buildTypeScriptRefactoringSample,
  TYPESCRIPT_REFACTORING_SAMPLE_MAIN_PATH,
  TYPESCRIPT_REFACTORING_SAMPLE_POLICY_PATH,
} from './sample-typescript-refactoring.fixture';

/**
 * Shape checks of the TypeScript samples. They cannot prove that the code type-checks or which tests fail: that was
 * proven by running the exact bytes of these builders with TypeScript 5.9.3 and Vitest 3.2.7 (see the plan
 * `docs/typed-challenge-js-ts-plan.md`, section 14).
 */
const SAMPLES = [
  {
    name: 'bug fixing',
    build: buildTypeScriptBugFixingSample,
    main: TYPESCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH,
  },
  {
    name: 'refactoring',
    build: buildTypeScriptRefactoringSample,
    main: TYPESCRIPT_REFACTORING_SAMPLE_MAIN_PATH,
  },
] as const;

for (const sample of SAMPLES) {
  describe(`TypeScript ${sample.name} sample fixture`, () => {
    const readme = '# Assignment text for the student';
    const files = sample.build(readme);
    const content = (path: string): string => files.find(file => file.path === path)?.content ?? '';
    const hiddenTests = files.filter(file => file.path.startsWith('tests/hidden/'));
    const visibleTests = files.filter(file => file.path.startsWith('visible/'));

    it('uses valid, unique repository paths within the size budget', () => {
      const paths = files.map(file => file.path);

      expect(paths.every(isValidAuthoringPath)).toBe(true);
      expect(new Set(paths).size).toBe(paths.length);
      expect(files.length).toBeLessThan(50);
      expect(files.reduce((total, file) => total + file.content.length, 0)).toBeLessThan(
        256 * 1024,
      );
    });

    it('has the entry point, the pinned toolchain and the file to open', () => {
      expect(content('src/index.ts')).toContain('export');
      expect(content('package.json')).toContain('"vitest": "3.2.7"');
      expect(content('package.json')).toContain('"typescript": "5.9.3"');
      expect(content('package.json')).toContain('"test": "vitest run visible"');
      expect(content('tsconfig.json')).toContain('"strict": true');
      expect(content(sample.main)).toContain('export function');
      expect(content('.gitignore')).toContain('node_modules/');
    });

    it('puts the translated assignment text in the README as given', () => {
      expect(content('README.md')).toBe(readme);
    });

    // The README asks for `npm ci`, which refuses to run without a lockfile that agrees with package.json.
    it('ships a lockfile that agrees with its package.json, so npm ci works on a fresh checkout', () => {
      const descriptor = JSON.parse(content('package.json')) as {
        name: string;
        devDependencies: Record<string, string>;
      };
      const lock = JSON.parse(content('package-lock.json')) as {
        name: string;
        lockfileVersion: number;
        packages: Record<string, { devDependencies?: Record<string, string> }>;
      };

      expect(files.some(file => file.path === 'package-lock.json')).toBe(true);
      expect(lock.lockfileVersion).toBeGreaterThanOrEqual(1);
      expect(lock.name).toBe(descriptor.name);
      expect(lock.packages[''].devDependencies).toEqual(descriptor.devDependencies);
      for (const [name, version] of Object.entries(descriptor.devDependencies)) {
        expect(lock.packages[`node_modules/${name}`]).toMatchObject({ version });
      }
    });

    it('keeps private tests only under tests/hidden and visible tests only under visible', () => {
      expect(hiddenTests.length).toBeGreaterThanOrEqual(2);
      expect(visibleTests.length).toBeGreaterThanOrEqual(1);
      expect(hiddenTests.every(file => file.path.endsWith('.test.ts'))).toBe(true);
      expect(visibleTests.every(file => file.path.endsWith('.test.ts'))).toBe(true);
      expect(files.filter(file => file.path.endsWith('.test.ts')).length).toBe(
        hiddenTests.length + visibleTests.length,
      );
    });

    it('imports the sources the way the Sandbox overlay lays them out', () => {
      for (const test of [...hiddenTests, ...visibleTests]) {
        expect(test.content).toMatch(/from '\.\.\/src\/[\w-]+\.js'/);
      }
    });

    it('selects in the grading manifest exactly the private suites it ships', () => {
      const grading = content('tests/grading.yml');
      const selected = [...grading.matchAll(/^\s+- (hidden\/[\w-]+\.test\.ts)$/gm)].map(
        match => match[1],
      );
      const shipped = hiddenTests.map(file => file.path.replace('tests/', ''));
      const points = [...grading.matchAll(/points: (\d+)/g)].map(match => Number(match[1]));

      expect(grading).toContain('schemaVersion: 1');
      expect(grading).toContain('profile: node22-vitest');
      expect(selected.sort()).toEqual(shipped.sort());
      expect(points.reduce((total, value) => total + value, 0)).toBe(100);
    });

    it('declares no duplicate test names inside a test file and ships no reference solution', () => {
      for (const test of [...hiddenTests, ...visibleTests]) {
        const names = [...test.content.matchAll(/\bit\('([^']+)'/g)].map(match => match[1]);
        expect({ path: test.path, unique: new Set(names).size }).toEqual({
          path: test.path,
          unique: names.length,
        });
      }
      expect(files.some(file => /solution|reference|answer/i.test(file.path))).toBe(false);
      expect(files.some(file => /TODO|FIXME|BUG:/.test(file.content))).toBe(false);
    });

    it('carries no credential, local path or generated build output', () => {
      // The lockfile lists public packages by name (`js-tokens` contains "token"), so it is judged apart.
      expect(
        files
          .filter(file => file.path !== 'package-lock.json')
          .some(file => /password|secret|token|C:\\|\/Users\//i.test(file.content)),
      ).toBe(false);
      expect(content('package-lock.json')).not.toMatch(/C:\\|\/Users\//);
      expect(files.some(file => file.path.startsWith('node_modules/'))).toBe(false);
    });

    it('returns fresh copies on every call, so editing one load never changes the next', () => {
      const first = sample.build(readme);
      const second = sample.build(readme);

      expect(first).not.toBe(second);
      expect(first[0]).not.toBe(second[0]);
      expect(first).toEqual(second);
    });
  });
}

describe('TypeScript bug-fixing sample defect', () => {
  const files = buildTypeScriptBugFixingSample('# r');
  const content = (path: string): string => files.find(file => file.path === path)?.content ?? '';

  it('keeps the seeded defect, which only a private test detects', () => {
    expect(content(TYPESCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH)).toContain(
      'cartTotalCents > FREE_SHIPPING_THRESHOLD_CENTS',
    );
    expect(content(TYPESCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH)).not.toContain('>=');
    for (const test of files.filter(file => file.path.startsWith('visible/'))) {
      expect(test.content).not.toContain('5000');
    }
    expect(
      files
        .filter(file => file.path.startsWith('tests/hidden/'))
        .some(file => file.content.includes('shippingCostCents(5000, false)')),
    ).toBe(true);
  });

  it('does not inherit the refactoring manifest', () => {
    expect(files.some(file => file.path === TYPESCRIPT_REFACTORING_SAMPLE_POLICY_PATH)).toBe(false);
  });
});

describe('TypeScript refactoring sample policy', () => {
  const files = buildTypeScriptRefactoringSample('# r');
  const policy = files.find(file => file.path === TYPESCRIPT_REFACTORING_SAMPLE_POLICY_PATH);

  it('ships the manifest the analyzer reads, with no allowed style regression', () => {
    expect(policy?.content).toContain('type: REFACTORING');
    expect(policy?.content).toContain('min_improvement_pct: 25');
    expect(policy?.content).toContain('max_regression_pct: 0');
  });

  it('starts deeply nested and repetitive, so there is room to improve', () => {
    const starter =
      files.find(file => file.path === TYPESCRIPT_REFACTORING_SAMPLE_MAIN_PATH)?.content ?? '';

    expect((starter.match(/if \(/g) ?? []).length).toBeGreaterThan(10);
    expect(starter).toContain('price = 600 + 100 - 100;');
  });
});

describe('the README of the TypeScript samples', () => {
  const COPIES = [
    { name: 'es', copy: es.practicalAuthoringV2.loadSample },
    { name: 'en', copy: en.practicalAuthoringV2.loadSample },
    { name: 'pt', copy: pt.practicalAuthoringV2.loadSample },
  ];

  for (const { name, copy } of COPIES) {
    it(`tells how to install, build and test it, in ${name}`, () => {
      for (const readme of [copy.typescriptBugFixingReadme, copy.typescriptRefactoringReadme]) {
        expect(readme).toContain('npm ci\nnpm run build\nnpm test');
        expect(readme).toContain('TypeScript');
        expect(readme).toContain('RangeError');
        expect(readme).not.toContain('mvn');
        expect(readme).not.toContain('IllegalArgumentException');
      }
    });
  }

  it('names the source file the exercise lives in', () => {
    expect(es.practicalAuthoringV2.loadSample.typescriptBugFixingReadme).toContain(
      TYPESCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH,
    );
    expect(es.practicalAuthoringV2.loadSample.typescriptRefactoringReadme).toContain(
      TYPESCRIPT_REFACTORING_SAMPLE_MAIN_PATH,
    );
  });
});

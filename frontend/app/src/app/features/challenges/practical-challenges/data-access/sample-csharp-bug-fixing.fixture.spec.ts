import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';

import { isValidAuthoringPath } from './authoring-file-templates';
import { bugFixPreviewProblem } from './bug-fix-baseline-notice';
import { languageDefinition, validLanguageTestPath } from './language-registry';
import {
  buildCsharpBugFixingSample,
  CSHARP_BUG_FIXING_SAMPLE_MAIN_PATH,
  replaceCsharpBugFixingExercise,
} from './sample-csharp-bug-fixing.fixture';

/** Shape checks of the C# bug-fixing sample; compiling it is proven by running it with the .NET SDK. */
describe('C# bug-fixing sample fixture', () => {
  const readme = '# Assignment text for the student';
  const files = buildCsharpBugFixingSample(readme);
  const content = (path: string): string => files.find(file => file.path === path)?.content ?? '';
  const csharp = languageDefinition('CSHARP');

  it('uses valid, unique repository paths', () => {
    const paths = files.map(file => file.path);

    expect(paths.every(isValidAuthoringPath)).toBe(true);
    expect(new Set(paths).size).toBe(paths.length);
  });

  it('keeps the structure of the C# language definition: project, visible and hidden tests', () => {
    expect(content('README.md')).toBe(readme);
    expect(content(csharp.descriptor)).toContain('net10.0');
    expect(content(CSHARP_BUG_FIXING_SAMPLE_MAIN_PATH)).toContain('class Shipping');
    expect(content('visible/VisibleTests.csproj')).toContain('IsTestProject');
    expect(content('tests/hidden/HiddenTests.csproj')).toContain('IsTestProject');
    const tests = files.filter(file => file.path.endsWith('Tests.cs')).map(file => file.path);
    expect(tests).toEqual([
      'visible/ShippingTests.cs',
      'tests/hidden/ShippingBoundaryTests.cs',
      'tests/hidden/ShippingRulesTests.cs',
    ]);
    expect(tests.every(path => validLanguageTestPath(path, csharp))).toBe(true);
  });

  it('is a complete draft for the backend preview, so the editor does not stop it', () => {
    expect(bugFixPreviewProblem(files, 'CSHARP')).toBeNull();
  });

  it('keeps the defect in the starter: the threshold comparison excludes the threshold itself', () => {
    const starter = content(CSHARP_BUG_FIXING_SAMPLE_MAIN_PATH);

    expect(starter).toContain('cartTotalCents > FreeShippingThresholdCents');
    expect(starter).not.toContain('>=');
  });

  it('grades the hidden classes it ships, with the .NET profile', () => {
    const grading = content('tests/grading.yml');
    const selected = [...grading.matchAll(/^\s+- (Exercise\.Hidden\.\w+)$/gm)].map(
      match => match[1],
    );

    expect(grading).toContain('profile: dotnet10-mstest');
    expect(selected).toEqual([
      'Exercise.Hidden.ShippingBoundaryTests',
      'Exercise.Hidden.ShippingRulesTests',
    ]);
    for (const type of selected) {
      const name = type.split('.').pop();
      const source = content(`tests/hidden/${name}.cs`);
      expect(source).toContain(`class ${name}`);
      expect(source).toContain('namespace Exercise.Hidden;');
    }
  });

  it('only uses plain test methods: a parameterized case shares one identifier with its siblings', () => {
    const sources = files.filter(file => file.path.endsWith('.cs')).map(file => file.content);

    for (const source of sources) {
      expect(source).not.toMatch(/\[\s*(?:DataRow|DataTestMethod|DynamicData)\b/);
    }
  });

  it('declares DoNotParallelize once per test assembly', () => {
    const count = (prefix: string): number =>
      files
        .filter(file => file.path.startsWith(prefix) && file.path.endsWith('.cs'))
        .reduce((total, file) => total + (file.content.match(/DoNotParallelize/g)?.length ?? 0), 0);

    expect(count('visible/')).toBe(1);
    expect(count('tests/hidden/')).toBe(1);
  });

  it('ships no reference solution and no refactoring policy', () => {
    expect(files.some(file => file.path.startsWith('tests/reference/'))).toBe(false);
    expect(files.some(file => file.path.startsWith('reference/'))).toBe(false);
    expect(files.some(file => file.path === 'tests/refactoring.yml')).toBe(false);
  });

  it('returns fresh objects on every call', () => {
    expect(buildCsharpBugFixingSample(readme)).not.toBe(files);
    expect(buildCsharpBugFixingSample(readme)[0]).not.toBe(files[0]);
  });

  it('keeps the build files the C# layout requires and drops the old exercise', () => {
    const draft = [
      { path: 'global.json', content: '{"sdk":{"version":"10.0.401"}}' },
      { path: 'NuGet.Config', content: '<configuration/>' },
      { path: 'src/Exercise/packages.lock.json', content: '{}' },
      { path: 'visible/packages.lock.json', content: '{}' },
      { path: 'tests/hidden/packages.lock.json', content: '{}' },
      { path: '.gitignore', content: 'bin/' },
      { path: '.vscode/tasks.json', content: '{}' },
      { path: 'custom/keep.txt', content: 'keep' },
      { path: 'src/Exercise/Solution.cs', content: 'class Solution {}' },
      { path: 'visible/AdditionTests.cs', content: 'class AdditionTests {}' },
      { path: 'tests/hidden/AdditionTests.cs', content: 'class AdditionTests {}' },
      { path: 'tests/reference/Solution.cs', content: 'class Solution {}' },
    ];

    const paths = replaceCsharpBugFixingExercise(draft, readme).map(file => file.path);

    for (const path of [
      'global.json',
      'NuGet.Config',
      'src/Exercise/packages.lock.json',
      'visible/packages.lock.json',
      'tests/hidden/packages.lock.json',
      '.gitignore',
      '.vscode/tasks.json',
      'custom/keep.txt',
    ]) {
      expect(paths).toContain(path);
    }
    for (const path of [
      'src/Exercise/Solution.cs',
      'visible/AdditionTests.cs',
      'tests/hidden/AdditionTests.cs',
      'tests/reference/Solution.cs',
    ]) {
      expect(paths).not.toContain(path);
    }
  });

  it('loads over a draft that already holds the sample without duplicating a file', () => {
    const once = replaceCsharpBugFixingExercise([], readme);
    const twice = replaceCsharpBugFixingExercise(once, readme);
    const paths = twice.map(file => file.path);

    expect(new Set(paths).size).toBe(paths.length);
    expect(paths.sort()).toEqual(files.map(file => file.path).sort());
  });
});

describe('the README of the C# bug-fixing sample', () => {
  const COPIES = [
    { name: 'es', copy: es.practicalAuthoringV2.loadSample },
    { name: 'en', copy: en.practicalAuthoringV2.loadSample },
    { name: 'pt', copy: pt.practicalAuthoringV2.loadSample },
  ];

  for (const { name, copy } of COPIES) {
    it(`tells how to test it and what it checks, in ${name}`, () => {
      const readme = copy.csharpBugFixingReadme;

      expect(readme).toContain('dotnet test visible/VisibleTests.csproj');
      expect(readme).toContain('C#');
      expect(readme).toContain('ArgumentOutOfRangeException');
      for (const amount of ['799', '5000', '1500']) expect(readme).toContain(amount);
      expect(readme).toContain(CSHARP_BUG_FIXING_SAMPLE_MAIN_PATH);
      expect(readme).not.toContain('npm');
      expect(readme).not.toContain('mvn');
    });

    it(`is text for the student, with no solution and no private path, in ${name}`, () => {
      const readme = copy.csharpBugFixingReadme;

      expect(readme).not.toContain('>=');
      expect(readme).not.toContain('tests/hidden');
      expect(readme).not.toContain('grading.yml');
    });
  }
});

import { languageDefinition, validLanguageTestPath } from './language-registry';
import { isValidAuthoringPath, REFACTORING_POLICY_PATH } from './authoring-file-templates';
import {
  buildCsharpRefactoringSample,
  CSHARP_REFACTORING_SAMPLE_MAIN_PATH,
  CSHARP_REFACTORING_SAMPLE_REFERENCE_PATH,
  replaceCsharpExercise,
} from './sample-refactoring-csharp.fixture';

/** Shape checks of the C# refactoring sample; compiling it is proven by running it with the .NET SDK. */
describe('C# refactoring sample fixture', () => {
  const readme = '# Assignment text for the student';
  const files = buildCsharpRefactoringSample(readme);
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
    expect(content(CSHARP_REFACTORING_SAMPLE_MAIN_PATH)).toContain('class TicketPricer');
    expect(content('visible/VisibleTests.csproj')).toContain('IsTestProject');
    expect(content('tests/hidden/HiddenTests.csproj')).toContain('IsTestProject');
    const tests = files.filter(file => file.path.endsWith('Tests.cs')).map(file => file.path);
    expect(tests.length).toBeGreaterThanOrEqual(3);
    expect(tests.every(path => validLanguageTestPath(path, csharp))).toBe(true);
  });

  it('has the starter as nested branches and a reference solution that is flatter', () => {
    const starter = content(CSHARP_REFACTORING_SAMPLE_MAIN_PATH);
    const reference = content(CSHARP_REFACTORING_SAMPLE_REFERENCE_PATH);

    expect(starter.match(/\bif \(/g)?.length).toBeGreaterThan(10);
    expect(reference.match(/\bif \(/g)?.length).toBeLessThanOrEqual(4);
    expect(starter).toContain('private static int ListPriceCents');
    expect(reference).not.toContain('else');
    expect(reference).toContain('class TicketPricer');
  });

  it('grades the hidden classes it ships, with the .NET profile', () => {
    const grading = content('tests/grading.yml');
    const selected = [...grading.matchAll(/^\s+- (Exercise\.Hidden\.\w+)$/gm)].map(
      match => match[1],
    );

    expect(grading).toContain('profile: dotnet10-mstest');
    expect(selected.length).toBe(2);
    for (const type of selected) {
      const name = type.split('.').pop();
      expect(content(`tests/hidden/${name}.cs`)).toContain(`class ${name}`);
    }
  });

  it('ships the refactoring policy at the path the authoring page knows', () => {
    const policy = content(REFACTORING_POLICY_PATH);

    expect(policy).toContain('type: REFACTORING');
    expect(policy).toContain('require_all_regression_tests_pass: true');
    expect(policy).toContain('min_improvement_pct: 25');
  });

  it('returns fresh objects on every call', () => {
    expect(buildCsharpRefactoringSample(readme)).not.toBe(files);
    expect(buildCsharpRefactoringSample(readme)[0]).not.toBe(files[0]);
  });

  it('keeps the reference on the hidden tests branch, never on the student branch', () => {
    expect(CSHARP_REFACTORING_SAMPLE_REFERENCE_PATH.startsWith('tests/')).toBe(true);
    expect(files.some(file => file.path.startsWith('reference/'))).toBe(false);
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
      { path: 'reference/TicketPricer.cs', content: 'class TicketPricer {}' },
      { path: 'tests/reference/Solution.cs', content: 'class Solution {}' },
    ];

    const paths = replaceCsharpExercise(draft, readme).map(file => file.path);

    for (const path of [
      'global.json',
      'NuGet.Config',
      'src/Exercise/packages.lock.json',
      'visible/packages.lock.json',
      'tests/hidden/packages.lock.json',
      '.gitignore',
      '.vscode/tasks.json',
      'custom/keep.txt',
      CSHARP_REFACTORING_SAMPLE_REFERENCE_PATH,
    ]) {
      expect(paths).toContain(path);
    }
    for (const path of [
      'src/Exercise/Solution.cs',
      'visible/AdditionTests.cs',
      'tests/hidden/AdditionTests.cs',
      'reference/TicketPricer.cs',
      'tests/reference/Solution.cs',
    ]) {
      expect(paths).not.toContain(path);
    }
  });
});

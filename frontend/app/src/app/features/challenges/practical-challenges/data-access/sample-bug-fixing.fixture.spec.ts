import { isValidAuthoringPath } from './authoring-file-templates';
import { BUG_FIXING_SAMPLE_MAIN_PATH, buildBugFixingSample } from './sample-bug-fixing.fixture';

/**
 * Shape checks of the bug-fixing sample. They cannot prove that it compiles or which tests fail: that is proven by
 * running the exact bytes of this builder with Maven and reading the result with the backend rules (see the plan
 * `docs/typed-challenge-samples-plan.md`, increment 1).
 */
describe('bug-fixing sample fixture', () => {
  const readme = '# Assignment text for the student';
  const files = buildBugFixingSample(readme);
  const content = (path: string): string => files.find(file => file.path === path)?.content ?? '';
  const javaFiles = files.filter(file => file.path.endsWith('.java'));
  const hiddenTests = files.filter(
    file => file.path.startsWith('tests/src/test/java/') && file.path.endsWith('Test.java'),
  );
  const visibleTests = files.filter(file => file.path.startsWith('src/test/java/'));

  it('uses valid, unique repository paths within the size budget', () => {
    const paths = files.map(file => file.path);

    expect(paths.every(isValidAuthoringPath)).toBe(true);
    expect(new Set(paths).size).toBe(paths.length);
    expect(files.length).toBeLessThan(50);
    expect(files.reduce((total, file) => total + file.content.length, 0)).toBeLessThan(256 * 1024);
  });

  it('has the entry point the backend requires, the build descriptor and the file to open', () => {
    expect(content('src/main/java/ar/edu/utn/Main.java')).toContain('public static void main');
    expect(content('pom.xml')).toContain('<exec.mainClass>ar.edu.utn.Main</exec.mainClass>');
    expect(content('pom.xml')).toContain('<maven.compiler.release>21</maven.compiler.release>');
    expect(content(BUG_FIXING_SAMPLE_MAIN_PATH)).toContain('class ShippingCalculator');
  });

  it('puts the translated assignment text in the README as given', () => {
    expect(content('README.md')).toBe(readme);
  });

  it('keeps the seeded defect and ships no reference solution', () => {
    const calculator = content(BUG_FIXING_SAMPLE_MAIN_PATH);

    expect(calculator).toContain('cartTotalCents > freeShippingThresholdCents');
    expect(calculator).not.toContain('>=');
    expect(files.some(file => /solution|reference|answer/i.test(file.path))).toBe(false);
    expect(files.some(file => /TODO|FIXME|BUG:/.test(file.content))).toBe(false);
  });

  it('does not inherit the refactoring manifest', () => {
    expect(files.some(file => file.path === 'tests/refactoring.yml')).toBe(false);
  });

  it('keeps private tests only under tests/ and visible tests only under src/test/', () => {
    expect(hiddenTests.length).toBeGreaterThanOrEqual(2);
    expect(visibleTests.length).toBeGreaterThanOrEqual(1);
    expect(
      visibleTests.every(file => file.path.startsWith('src/test/java/ar/edu/utn/visible/')),
    ).toBe(true);
    expect(files.filter(file => file.path.includes('/hidden/')).map(file => file.path)).toEqual(
      hiddenTests.map(file => file.path),
    );
  });

  it('keeps the threshold case out of the visible tests, so only a private test detects the bug', () => {
    for (const test of visibleTests) {
      expect(test.content).not.toContain('5000');
    }
    expect(hiddenTests.some(file => file.content.includes('shippingCostCents(5000, false)'))).toBe(
      true,
    );
  });

  it('selects in the grading manifest exactly the private classes it ships', () => {
    const grading = content('tests/grading.yml');
    const selected = [...grading.matchAll(/^\s+- (ar\.edu\.utn\.hidden\.\w+)$/gm)].map(
      match => match[1],
    );
    const shipped = hiddenTests.map(file =>
      file.path.replace('tests/src/test/java/', '').replace('.java', '').replaceAll('/', '.'),
    );
    const points = [...grading.matchAll(/points: (\d+)/g)].map(match => Number(match[1]));

    expect(grading).toContain('schemaVersion: 1');
    expect(selected.sort()).toEqual(shipped.sort());
    expect(points.reduce((total, value) => total + value, 0)).toBe(100);
  });

  it('declares no duplicate test method names inside a test class', () => {
    for (const test of [...hiddenTests, ...visibleTests]) {
      const names = [...test.content.matchAll(/void\s+(\w+)\s*\(/g)].map(match => match[1]);
      expect({ path: test.path, unique: new Set(names).size }).toEqual({
        path: test.path,
        unique: names.length,
      });
    }
  });

  // The platform style analyzer flags UPPER_SNAKE constants and block comments, so a student who has not touched
  // the starter must not begin with style findings that the sample itself causes.
  it('declares no UPPER_SNAKE constants and no block comments in the Java sources', () => {
    const constants = javaFiles.flatMap(file => [
      ...file.content.matchAll(/static final \w+ ([A-Z][A-Z0-9_]+)\s*=/g),
    ]);
    const blockComments = javaFiles
      .filter(file => file.content.includes('/*') || file.content.includes('*/'))
      .map(file => file.path);

    expect(constants.map(match => match[1])).toEqual([]);
    expect(blockComments).toEqual([]);
  });

  it('carries no credential, local path or generated build output', () => {
    expect(files.some(file => /password|secret|token|C:\\|\/Users\//i.test(file.content))).toBe(
      false,
    );
    expect(files.some(file => file.path.startsWith('target/'))).toBe(false);
    expect(content('.gitignore')).toContain('target/');
  });

  it('returns fresh copies on every call, so editing one load never changes the next', () => {
    const first = buildBugFixingSample(readme);
    const second = buildBugFixingSample(readme);

    expect(first).not.toBe(second);
    expect(first[0]).not.toBe(second[0]);
    expect(first).toEqual(second);
  });
});

import { REFACTORING_POLICY_PATH, isValidAuthoringPath } from './authoring-file-templates';
import {
  REFACTORING_SAMPLE_MAIN_PATH,
  REFACTORING_SAMPLE_POLICY_PATH,
  buildRefactoringSample,
} from './sample-refactoring.fixture';

/**
 * Shape checks of the refactoring sample. They cannot prove that it compiles, that the analyzer reports metrics or
 * that a refactoring meets the policy: that is proven by running the exact bytes of this builder with Maven and the
 * backend analyzer (see the plan `docs/typed-challenge-samples-plan.md`, increment 2).
 */
describe('refactoring sample fixture', () => {
  const readme = '# Assignment text for the student';
  const files = buildRefactoringSample(readme);
  const content = (path: string): string => files.find(file => file.path === path)?.content ?? '';
  const javaFiles = files.filter(file => file.path.endsWith('.java'));
  const hiddenTests = files.filter(
    file => file.path.startsWith('tests/src/test/java/') && file.path.endsWith('Test.java'),
  );
  const visibleTests = files.filter(file => file.path.startsWith('src/test/java/'));
  const policy = content(REFACTORING_SAMPLE_POLICY_PATH);

  it('uses valid, unique repository paths within the size budget', () => {
    const paths = files.map(file => file.path);

    expect(paths.every(isValidAuthoringPath)).toBe(true);
    expect(new Set(paths).size).toBe(paths.length);
    expect(files.length).toBeLessThan(50);
    expect(files.reduce((total, file) => total + file.content.length, 0)).toBeLessThan(256 * 1024);
  });

  it('has the entry point the backend requires, the build descriptor and the file to refactor', () => {
    expect(content('src/main/java/ar/edu/utn/Main.java')).toContain('public static void main');
    expect(content('pom.xml')).toContain('<exec.mainClass>ar.edu.utn.Main</exec.mainClass>');
    expect(content('pom.xml')).toContain('<maven.compiler.release>21</maven.compiler.release>');
    expect(content(REFACTORING_SAMPLE_MAIN_PATH)).toContain('class TicketPricer');
  });

  it('puts the translated assignment text in the README as given', () => {
    expect(content('README.md')).toBe(readme);
  });

  it('ships the policy the authoring page already knows, with every required key', () => {
    expect(REFACTORING_SAMPLE_POLICY_PATH).toBe(REFACTORING_POLICY_PATH);
    expect(policy).toContain('schema_version: 1');
    expect(policy).toContain('type: REFACTORING');
    expect(policy).toContain('require_all_regression_tests_pass: true');
    expect(policy).toContain('require_improvement: true');
  });

  it('asks for a nonzero complexity improvement and no style regression, within the 0 to 100 range', () => {
    const improvement = Number(/min_improvement_pct: (\d+(?:\.\d+)?)/.exec(policy)?.[1]);
    const regression = Number(/max_regression_pct: (\d+(?:\.\d+)?)/.exec(policy)?.[1]);

    expect(improvement).toBeGreaterThan(0);
    expect(improvement).toBeLessThanOrEqual(100);
    expect(regression).toBeGreaterThanOrEqual(0);
    expect(regression).toBeLessThanOrEqual(100);
  });

  it('ships a correct but repetitive starter and no reference refactoring', () => {
    const pricer = content(REFACTORING_SAMPLE_MAIN_PATH);

    expect(pricer.split('if (weekend)').length - 1).toBeGreaterThanOrEqual(4);
    expect(pricer).not.toContain('private static int basePrice');
    expect(files.some(file => /solution|reference|answer/i.test(file.path))).toBe(false);
    expect(files.some(file => /TODO|FIXME/.test(file.content))).toBe(false);
  });

  it('does not inherit the bug-fixing sample', () => {
    expect(files.some(file => file.path.includes('shipping'))).toBe(false);
    expect(files.some(file => file.content.includes('ShippingCalculator'))).toBe(false);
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

  // The platform style analyzer flags UPPER_SNAKE constants and block comments; the starter's style baseline must
  // come from the code the student is asked to improve, not from those conventions.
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
    const first = buildRefactoringSample(readme);
    const second = buildRefactoringSample(readme);

    expect(first).not.toBe(second);
    expect(first[0]).not.toBe(second[0]);
    expect(first).toEqual(second);
  });
});

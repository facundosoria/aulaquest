import { isValidAuthoringPath } from './authoring-file-templates';
import { SAMPLE_CHALLENGE_MAIN_PATH, buildSampleChallenge } from './sample-challenge.fixture';

describe('sample challenge fixture', () => {
  const files = buildSampleChallenge();
  const hiddenTests = files.filter(
    file => file.path.startsWith('tests/src/test/java/') && file.path.endsWith('Test.java'),
  );

  it('uses valid, unique repository paths within the size budget', () => {
    const paths = files.map(file => file.path);

    expect(paths.every(isValidAuthoringPath)).toBe(true);
    expect(new Set(paths).size).toBe(paths.length);
    expect(files.length).toBeLessThan(50);
    expect(files.reduce((total, file) => total + file.content.length, 0)).toBeLessThan(256 * 1024);
  });

  it('contains the main file to open and no reference solution', () => {
    expect(files.some(file => file.path === SAMPLE_CHALLENGE_MAIN_PATH)).toBe(true);
    expect(files.some(file => file.path.startsWith('solution/'))).toBe(false);
  });

  it('includes the grading profile and at least one hidden test class', () => {
    const grading = files.find(file => file.path === 'tests/grading.yml');

    expect(grading?.content).toContain('schemaVersion: 1');
    expect(grading?.content).toContain('suites:');
    expect(hiddenTests.length).toBeGreaterThanOrEqual(1);
  });

  it('declares no duplicate test method names inside a hidden class', () => {
    for (const test of hiddenTests) {
      const names = [...test.content.matchAll(/void\s+(\w+)\s*\(/g)].map(match => match[1]);
      expect({ path: test.path, unique: new Set(names).size }).toEqual({
        path: test.path,
        unique: names.length,
      });
    }
  });

  it('ships a working baseline with no TODO stubs and a runnable main class', () => {
    const main = files.filter(file => file.path.startsWith('src/main/java/'));
    const pom = files.find(file => file.path === 'pom.xml');

    expect(main.some(file => /\bTODO\b/.test(file.content))).toBe(false);
    expect(pom?.content).toContain('<exec.mainClass>ar.edu.utn.Main</exec.mainClass>');
    expect(files.some(file => file.path === 'src/main/java/ar/edu/utn/Main.java')).toBe(true);
  });

  it('keeps every Spanish switch documented in the sources and the README', () => {
    const ids = [
      'COMPILE-1',
      'FAIL-1',
      'FAIL-3',
      'FAIL-SUITE-A',
      'FAIL-SUITE-B',
      'RUNTIME',
      'STYLE-NAMING',
      'STYLE-LONG-METHOD',
      'COMPLEXITY',
      'PERF',
    ];
    const sources = files
      .filter(file => file.path.startsWith('src/main/java/'))
      .map(file => file.content)
      .join('\n');
    const readme = files.find(file => file.path === 'README.md')?.content ?? '';

    for (const id of ids) {
      expect(sources).toContain(`SWITCH [${id}]`);
      expect(readme).toContain(`| ${id} |`);
    }
  });

  // The platform style analyzer flags UPPER_SNAKE constants as non-camelCase findings.
  it('declares no UPPER_SNAKE constants in the Java sources', () => {
    const constants = files
      .filter(file => file.path.startsWith('src/main/java/'))
      .flatMap(file => [...file.content.matchAll(/static final \w+ ([A-Z][A-Z0-9_]+)\s*=/g)]);

    expect(constants.map(match => match[1])).toEqual([]);
  });

  it('uses no block-comment markers in the Java sources', () => {
    const javaFiles = files.filter(file => file.path.endsWith('.java'));

    expect(javaFiles.length).toBeGreaterThan(0);
    const offenders = javaFiles
      .filter(file => file.content.includes('/*') || file.content.includes('*/'))
      .map(file => file.path);
    expect(offenders).toEqual([]);
  });

  it('keeps the alternative implementations compiling behind a one-token switch', () => {
    const service = files.find(file => file.path.endsWith('service/LibraryService.java'))?.content;
    const fees = files.find(file => file.path.endsWith('util/FeeCalculator.java'))?.content;

    expect(service).toContain('return findBookIndexed(isbn);');
    expect(service).toContain('private Optional<Book> findBookByScan(String isbn)');
    expect(service).toContain('return buildShortReport(today);');
    expect(service).toContain('private String buildFullReport(LocalDate today)');
    expect(fees).toContain('return feeByTiers(dueDate, returnDate);');
    expect(fees).toContain('private static double feeLegacy(');
  });

  it('returns a fresh list on every call', () => {
    expect(buildSampleChallenge()).not.toBe(buildSampleChallenge());
  });
});

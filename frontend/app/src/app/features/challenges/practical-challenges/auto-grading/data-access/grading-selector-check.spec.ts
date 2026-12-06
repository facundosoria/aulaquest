import { describe, expect, it } from 'vitest';

import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';

import { findMissingGradingSelectors } from './grading-selector-check';

const file = (path: string, content: string): WorkspaceFileDto => ({ path, content });

const JAVA_HEADER = 'schemaVersion: 1\nprofile: java21-junit\n';
const VITEST_HEADER = 'schemaVersion: 1\nprofile: node22-vitest\n';
const CSHARP_HEADER = 'schemaVersion: 1\nprofile: dotnet10-mstest\n';

describe('findMissingGradingSelectors', () => {
  it('returns an empty list when tests/grading.yml is missing, blank, invalid or empty', () => {
    const javaTest = file(
      'tests/src/test/java/ar/edu/utn/CalcTest.java',
      'class CalcTest { @Test void adds() {} }',
    );

    expect(findMissingGradingSelectors([])).toEqual([]);
    expect(findMissingGradingSelectors([javaTest])).toEqual([]);
    expect(findMissingGradingSelectors([javaTest, file('tests/grading.yml', '   ')])).toEqual([]);
    expect(
      findMissingGradingSelectors([javaTest, file('tests/grading.yml', 'suites: [broken')]),
    ).toEqual([]);
    expect(
      findMissingGradingSelectors([
        javaTest,
        file('tests/grading.yml', `${JAVA_HEADER}suites: []\n`),
      ]),
    ).toEqual([]);
  });

  describe('Java (JUnit 5)', () => {
    const CALC_TEST = file(
      'tests/src/test/java/ar/edu/utn/CalcTest.java',
      [
        'package ar.edu.utn;',
        'class CalcTest {',
        '  @Test void adds() {}',
        '  @ParameterizedTest void parameterized() {}',
        '}',
      ].join('\n'),
    );

    it('returns an empty list when every referenced class and method exists', () => {
      const grading = file(
        'tests/grading.yml',
        `${JAVA_HEADER}suites:
  - id: basics
    points: 50
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.CalcTest
      methods:
        - adds
        - parameterized
  - id: whole
    points: 50
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.CalcTest
`,
      );

      expect(findMissingGradingSelectors([CALC_TEST, grading])).toEqual([]);
    });

    it('detects missing Java methods as Class#method and missing classes as Class', () => {
      const grading = file(
        'tests/grading.yml',
        `${JAVA_HEADER}suites:
  - id: basics
    points: 50
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.CalcTest
      methods:
        - adds
        - ghostMethod
        - anotherMissing
  - id: missing-class
    points: 50
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.DeletedTest
`,
      );

      expect(findMissingGradingSelectors([CALC_TEST, grading])).toEqual([
        'ar.edu.utn.CalcTest#ghostMethod',
        'ar.edu.utn.CalcTest#anotherMissing',
        'ar.edu.utn.DeletedTest',
      ]);
    });

    it('normalizes backslash file paths and deduplicates repeated missing selectors', () => {
      const windowsJava = file(
        'tests\\src\\test\\java\\ar\\edu\\utn\\CalcTest.java',
        CALC_TEST.content,
      );
      const grading = file(
        'tests\\grading.yml',
        `${JAVA_HEADER}suites:
  - id: first
    points: 50
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.CalcTest
      methods:
        - missingOne
  - id: second
    points: 50
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.CalcTest
      methods:
        - missingOne
`,
      );

      expect(findMissingGradingSelectors([windowsJava, grading])).toEqual([
        'ar.edu.utn.CalcTest#missingOne',
      ]);
    });
  });

  describe('Vitest (TypeScript and JavaScript)', () => {
    const TS_TEST = file(
      'tests/hidden/math.test.ts',
      [
        "import { describe, it } from 'vitest';",
        "describe('math', () => {",
        "  it('sums', () => {});",
        '});',
        "test('top level', () => {});",
      ].join('\n'),
    );
    const JS_TEST = file('tests/hidden/string.spec.js', "it('trims text', () => {});");

    it('returns an empty list when Vitest files and test titles match', () => {
      const grading = file(
        'tests/grading.yml',
        `${VITEST_HEADER}suites:
  - id: ts-suite
    points: 50
    scoring: proportional
    select:
      classes:
        - ./hidden/math.test.ts
      methods:
        - math > sums
        - top level
  - id: js-suite
    points: 50
    scoring: proportional
    select:
      classes:
        - hidden/string.spec.js
      methods:
        - trims text
`,
      );

      expect(findMissingGradingSelectors([TS_TEST, JS_TEST, grading])).toEqual([]);
    });

    it('formats missing Vitest tests as "file > test" and missing files as "file"', () => {
      const grading = file(
        'tests/grading.yml',
        `${VITEST_HEADER}suites:
  - id: ts-suite
    points: 50
    scoring: proportional
    select:
      classes:
        - hidden/math.test.ts
      methods:
        - math > sums
        - math > divides
  - id: js-suite
    points: 50
    scoring: proportional
    select:
      classes:
        - hidden/deleted.spec.js
      methods:
        - trims text
`,
      );

      expect(findMissingGradingSelectors([TS_TEST, JS_TEST, grading])).toEqual([
        'hidden/math.test.ts > math > divides',
        'hidden/deleted.spec.js',
      ]);
    });
  });

  describe('C# (MSTest)', () => {
    const CS_TEST = file(
      'tests/hidden/AdditionTests.cs',
      [
        'namespace Exercise.Hidden;',
        '[TestClass]',
        'public class AdditionTests',
        '{',
        '  [TestMethod] public void Adds() {}',
        '  [DataTestMethod] public void AddsRows() {}',
        '}',
      ].join('\n'),
    );

    it('returns an empty list when C# classes and methods match', () => {
      const grading = file(
        'tests/grading.yml',
        `${CSHARP_HEADER}suites:
  - id: cs-suite
    points: 100
    scoring: proportional
    select:
      classes:
        - Exercise.Hidden.AdditionTests
      methods:
        - Adds
        - AddsRows
`,
      );

      expect(findMissingGradingSelectors([CS_TEST, grading])).toEqual([]);
    });

    it('detects missing C# methods as Class#method and missing classes as Class', () => {
      const grading = file(
        'tests/grading.yml',
        `${CSHARP_HEADER}suites:
  - id: cs-suite
    points: 50
    scoring: proportional
    select:
      classes:
        - Exercise.Hidden.AdditionTests
      methods:
        - Adds
        - Subtracts
  - id: missing-cs
    points: 50
    scoring: proportional
    select:
      classes:
        - Exercise.Hidden.GhostTests
`,
      );

      expect(findMissingGradingSelectors([CS_TEST, grading])).toEqual([
        'Exercise.Hidden.AdditionTests#Subtracts',
        'Exercise.Hidden.GhostTests',
      ]);
    });
  });

  it('detects missing selectors per component dialect in a mixed composition', () => {
    const apiTest = file(
      'tests/components/api/src/test/java/ar/edu/utn/OrdersTest.java',
      'class OrdersTest { @Test void placesOrder() {} }',
    );
    const webTest = file(
      'tests/components/web/tests/hidden/app.test.ts',
      "it('renders', () => {});",
    );
    const grading = file(
      'tests/grading.yml',
      `${JAVA_HEADER}suites:
  - id: api
    points: 50
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.OrdersTest
      methods:
        - cancelsOrder
  - id: web
    points: 50
    scoring: proportional
    select:
      classes:
        - tests/hidden/app.test.ts
      methods:
        - submitsForm
suite_to_component:
  api: api
  web: web
`,
    );

    expect(findMissingGradingSelectors([apiTest, webTest, grading])).toEqual([
      'ar.edu.utn.OrdersTest#cancelsOrder',
      'tests/hidden/app.test.ts > submitsForm',
    ]);
  });
});

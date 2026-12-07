import { WorkspaceFileDto } from '../../../data-access/practical-challenges.models';

import { csharpTestClasses } from './csharp-test-classes';
import { TestClass } from './test-tree.models';
import { VITEST_TEST_FILE_PATTERN, vitestTestNames } from './vitest-names';

/**
 * Template folders whose test classes the cards can grade. Only the private tests: the public ones
 * (`src/test/java/`) live in the student repo and the student can edit them to always pass, while
 * the private overlay only replaces a file with the same path. An earlier root wins a duplicate.
 */
export const TEST_SOURCE_ROOTS: readonly string[] = ['tests/src/test/java/'];

/**
 * Folder of the hidden tests of a composition, one per selected component: the Sandbox derives the
 * component of a suite from the folder its classes live in, so the form only names them.
 */
export const COMPONENT_TESTS_ROOT = 'tests/components/';

/**
 * Hidden tests of a challenge without a composition (Vitest or C#). The Sandbox strips the leading
 * `tests/` when it repacks the archive, so a Vitest file is named by its path below `tests/`.
 */
export const HIDDEN_TESTS_ROOT = 'tests/hidden/';

/** Java test sources inside a component folder, relative to it. */
const COMPONENT_JAVA_ROOT = 'src/test/java/';

/** JUnit 5 annotations that make a method a test the Sandbox can select by name. */
const TEST_ANNOTATIONS: ReadonlySet<string> = new Set([
  'Test',
  'ParameterizedTest',
  'RepeatedTest',
  'TestFactory',
  'TestTemplate',
]);

/** Comments, text blocks, strings and char literals, blanked before scanning the code. */
const COMMENTS_AND_LITERALS =
  /\/\/[^\n]*|\/\*[\s\S]*?\*\/|"""[\s\S]*?"""|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'/g;

const IDENTIFIER_BEFORE_PAREN = /([\p{L}_$][\p{L}\p{N}_$]*)\s*$/u;

/**
 * Test tree of a challenge read from its template files (HU-8.3-T6, el equipo del módulo agreement #194): one class
 * per Java file under {@link TEST_SOURCE_ROOTS}, named after its path, with the test methods
 * declared directly in it (methods of nested classes are not listed).
 *
 * A challenge with a composition keeps its hidden tests under {@link COMPONENT_TESTS_ROOT}, one
 * folder per component. A Java file there is named by its package like any other; a Vitest file is
 * named by its path below the component folder, which is what the Sandbox matches, and its tests
 * are the `it` and `test` titles. A C# file at any depth below the component folder is named
 * `<namespace>.<Class>` like the legacy root and keeps the Java dialect rules. Every class of a
 * component carries its id and the dialect of its own test file, so a mixed composition validates
 * each card with the language its tests use. The
 * classes of the legacy root come first and keep no component nor dialect, so the selector can
 * group them and a challenge without a composition keeps the same tree as before.
 *
 * Pure; never throws.
 * @param files the template files, with their current content
 * @returns the test classes, legacy ones first and then by component and name
 */
export function testTreeFromFiles(files: readonly WorkspaceFileDto[]): TestClass[] {
  const classes: TestClass[] = [];
  const seen = new Set<string>();

  const add = (testClass: TestClass, key: string): void => {
    if (key !== '' && !seen.has(key)) {
      seen.add(key);
      classes.push(testClass);
    }
  };

  TEST_SOURCE_ROOTS.forEach(root => {
    files
      .filter(file => file.path.startsWith(root) && file.path.endsWith('.java'))
      .forEach(file => {
        const name = file.path.slice(root.length, -'.java'.length).replaceAll('/', '.');
        add({ name, methods: testMethods(file.content) }, name);
      });
  });

  files
    .filter(file => file.path.startsWith(HIDDEN_TESTS_ROOT))
    .forEach(file => {
      if (VITEST_TEST_FILE_PATTERN.test(file.path)) {
        const name = file.path.slice('tests/'.length);
        add({ name, methods: vitestTestNames(file.content) }, name);
      } else if (file.path.endsWith('.cs')) {
        csharpTestClasses(file.content).forEach(testClass => add(testClass, testClass.name));
      }
    });

  componentFiles(files).forEach(({ component, relative, file }) => {
    if (relative.startsWith(COMPONENT_JAVA_ROOT) && relative.endsWith('.java')) {
      const name = relative.slice(COMPONENT_JAVA_ROOT.length, -'.java'.length).replaceAll('/', '.');
      add(
        { name, methods: testMethods(file.content), component, selectorKind: 'java' },
        `${component}\u0000${name}`,
      );
    } else if (VITEST_TEST_FILE_PATTERN.test(relative)) {
      add(
        {
          name: relative,
          methods: vitestTestNames(file.content),
          component,
          selectorKind: 'vitest',
        },
        `${component}\u0000${relative}`,
      );
    } else if (relative.endsWith('.cs')) {
      csharpTestClasses(file.content).forEach(testClass =>
        add(
          { ...testClass, component, selectorKind: 'java' },
          `${component}\u0000${testClass.name}`,
        ),
      );
    }
  });

  return classes.sort(
    (left, right) =>
      (left.component ?? '').localeCompare(right.component ?? '') ||
      left.name.localeCompare(right.name),
  );
}

/**
 * The template files that live inside a component folder of the composition.
 * @param files the template files
 * @returns each file with the component that holds it and its path below that folder
 */
function componentFiles(
  files: readonly WorkspaceFileDto[],
): { component: string; relative: string; file: WorkspaceFileDto }[] {
  const result: { component: string; relative: string; file: WorkspaceFileDto }[] = [];
  for (const file of files) {
    if (!file.path.startsWith(COMPONENT_TESTS_ROOT)) {
      continue;
    }
    const below = file.path.slice(COMPONENT_TESTS_ROOT.length);
    const slash = below.indexOf('/');
    if (slash > 0 && slash < below.length - 1) {
      result.push({
        component: below.slice(0, slash),
        relative: below.slice(slash + 1),
        file,
      });
    }
  }
  return result;
}

function testMethods(content: string): string[] {
  const code = content.replace(COMMENTS_AND_LITERALS, ' ');
  const methods: string[] = [];
  let depth = 0;
  let index = 0;
  while (index < code.length) {
    const char = code[index];
    if (char === '@') {
      const annotation = readAnnotation(code, index);
      if (depth === 1 && TEST_ANNOTATIONS.has(annotation.name)) {
        const method = methodNameAfter(code, annotation.end);
        if (method !== null && !methods.includes(method)) {
          methods.push(method);
        }
      }
      index = annotation.end;
      continue;
    }
    if (char === '{') {
      depth++;
    } else if (char === '}') {
      depth--;
    }
    index++;
  }
  return methods;
}

/** Reads the annotation at `at` (`@` included), skipping its arguments. */
function readAnnotation(code: string, at: number): { name: string; end: number } {
  const pattern = /@\s*([\p{L}_$][\p{L}\p{N}_$.]*)/uy;
  pattern.lastIndex = at;
  const match = pattern.exec(code);
  if (match === null) {
    return { name: '', end: at + 1 };
  }
  const qualified = match[1];
  const afterName = at + match[0].length;
  const next = skipSpaces(code, afterName);
  return {
    name: qualified.slice(qualified.lastIndexOf('.') + 1),
    end: code[next] === '(' ? skipParens(code, next) : afterName,
  };
}

/** Name of the method declared after the test annotation, or null when it is not a method. */
function methodNameAfter(code: string, from: number): string | null {
  let index = skipSpaces(code, from);
  while (code[index] === '@') {
    index = skipSpaces(code, readAnnotation(code, index).end);
  }
  const stop = code.slice(index).search(/[({;=]/);
  if (stop < 0 || code[index + stop] !== '(') {
    return null;
  }
  return IDENTIFIER_BEFORE_PAREN.exec(code.slice(index, index + stop))?.[1] ?? null;
}

function skipSpaces(code: string, from: number): number {
  let index = from;
  while (index < code.length && /\s/.test(code[index])) {
    index++;
  }
  return index;
}

/** Index right after the parenthesis that closes the one at `open`, or the end of the code. */
function skipParens(code: string, open: number): number {
  let depth = 0;
  for (let index = open; index < code.length; index++) {
    if (code[index] === '(') {
      depth++;
    } else if (code[index] === ')') {
      depth--;
      if (depth === 0) {
        return index + 1;
      }
    }
  }
  return code.length;
}

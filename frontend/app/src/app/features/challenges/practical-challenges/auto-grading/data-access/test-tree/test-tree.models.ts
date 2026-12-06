/**
 * How a card names what it selects: the Java binary class names the Sandbox parses as JUnit, or
 * the Vitest test file paths and titles of the Node profiles.
 */
export type SelectorKind = 'java' | 'vitest';

/**
 * Domain representation of one test class and its test methods.
 * `name` is the binary class name for a Java test (nested classes use `$`), or the path of the test
 * file below its component folder for a Vitest one: what the Sandbox reads in `select.classes`.
 * `component` is the composition component whose folder holds the test, absent for the legacy
 * private root (`tests/src/test/java/`), which belongs to no component.
 * `selectorKind` is the dialect of the component's own test file, so a mixed composition validates
 * each card with the language its tests were written in. It is absent for the legacy root, whose
 * dialect still comes from the challenge language.
 */
export interface TestClass {
  readonly name: string;
  readonly methods: readonly string[];
  readonly component?: string;
  readonly selectorKind?: SelectorKind;
}

/**
 * UI state of the test tree: `tree` when the template has test classes to pick from, `manual` when
 * it has none and the class and methods are typed by hand.
 */
export type TestTreeStatus = 'tree' | 'manual';

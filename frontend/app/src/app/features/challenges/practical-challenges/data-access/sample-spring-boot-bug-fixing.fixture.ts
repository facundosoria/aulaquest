import { syncSuiteToComponent } from '../auto-grading/data-access/suite-to-component';
import { withDraftFrontendSuite } from './bug-fix-graded-frontend-sample';
import { springBootStarterExercisePrefix } from './composed-stack';
import { buildBugFixingSample } from './sample-bug-fixing.fixture';
import { patchGradingSuites } from '../auto-grading/data-access/grading-yaml.util';
import { WorkspaceFileDto } from './practical-challenges.models';
import { sampleLines } from './sample-java-scaffold';

/**
 * File the editor opens after the sample is loaded: the one that holds the deliberate defect.
 *
 * @param root component folder, such as `components/api`
 * @returns the repository path of the file
 */
export function springBootSampleMainPath(root: string): string {
  return `${root}/src/main/java/ar/edu/utn/shipping/ShippingCalculator.java`;
}

/** Private folder of the instructor tests, shared by every stack template. */
const PRIVATE_TESTS = 'tests/';

const SHIPPING_MAIN = 'src/main/java/ar/edu/utn/shipping/ShippingCalculator.java';
const SHIPPING_VISIBLE = 'src/test/java/ar/edu/utn/visible/ShippingCalculatorVisibleTest.java';
const GRADING_PATH = 'tests/grading.yml';
/** Folder of the private tests of the plain Java samples, which a composed draft no longer grades from. */
const HIDDEN_PREFIX = 'tests/src/test/java/ar/edu/utn/hidden/';

/**
 * Folder of the private tests of a Spring Boot component. The Sandbox grades a composition per component and only
 * gives a component the tests under `tests/components/<id>/`, so the backend moves the template's hidden tests here
 * when it lays the stack out; the sample ships its own here too.
 *
 * @param root component folder, such as `components/api`
 * @returns the folder prefix, with a trailing slash
 */
export function springBootHiddenTestPrefix(root: string): string {
  return `${PRIVATE_TESTS}${root}/src/test/java/ar/edu/utn/hidden/`;
}

/**
 * Moves the private tests of a plain Java sample under the Spring Boot component, keeping their package.
 *
 * @param files files of a plain Java sample
 * @param root component folder, such as `components/api`
 * @returns its private tests, at the component's folder
 */
export function springBootHiddenTests(
  files: readonly WorkspaceFileDto[],
  root: string,
): WorkspaceFileDto[] {
  return files
    .filter(file => file.path.startsWith(HIDDEN_PREFIX))
    .map(file => ({
      path: springBootHiddenTestPrefix(root) + file.path.slice(HIDDEN_PREFIX.length),
      content: file.content,
    }));
}

/**
 * What the sample owns in a Spring Boot draft: these paths are replaced, everything else (the composition
 * documents, `pom.xml`, the application class, the properties, `.gitignore` and the stack's `examples/`) is kept
 * because it is what makes the project a coherent Spring Boot module. The template's hidden tests are owned both at
 * the component's folder, where the backend moves them, and at the classic folder an older draft may still hold:
 * left behind, they would test the exercise the sample removes and stop the private tests from compiling.
 *
 * @param root component folder, such as `components/api`
 * @returns exact paths and folder prefixes owned by the sample
 */
export function springBootSampleOwnership(root: string): {
  readonly exact: readonly string[];
  readonly prefixes: readonly string[];
} {
  return {
    exact: [`${root}/README.md`, GRADING_PATH],
    prefixes: [
      springBootStarterExercisePrefix(root),
      `${root}/src/test/java/ar/edu/utn/visible/`,
      HIDDEN_PREFIX,
      springBootHiddenTestPrefix(root),
      `${PRIVATE_TESTS}reference/`,
    ],
  };
}

/**
 * Prepared bug-fixing sample for a Spring Boot component, reusing the shipping-cost exercise of the plain Java
 * sample so both prove the same defect: the comparison at the free-shipping threshold is wrong, the private
 * boundary tests fail on the starter and the private rule tests pass. Only the build around it changes: the code
 * lives under the component folder, and `grading.yml` names the stack's grading profile instead of the plain one.
 * The reference fix is not part of it.
 *
 * @param root component folder, such as `components/api`
 * @param readme assignment text for the student, already translated
 * @returns the files the sample adds, paths relative to the repository root
 */
export function buildSpringBootBugFixingSample(
  root: string,
  readme: string,
): readonly WorkspaceFileDto[] {
  const plain = buildBugFixingSample(readme);
  const contentOf = (path: string): string => {
    const file = plain.find(item => item.path === path);
    if (!file) throw new Error(`The plain bug-fixing sample lost ${path}`);
    return file.content;
  };
  return [
    { path: `${root}/README.md`, content: readme },
    { path: `${root}/${SHIPPING_MAIN}`, content: contentOf(SHIPPING_MAIN) },
    { path: `${root}/${SHIPPING_VISIBLE}`, content: contentOf(SHIPPING_VISIBLE) },
    { path: GRADING_PATH, content: springGrading() },
    ...springBootHiddenTests(plain, root),
  ];
}

/**
 * Replaces the exercise of a Spring Boot draft with the sample: it removes what the sample owns, adds the sample
 * files and keeps every other file as it was.
 *
 * @param draft current editor files
 * @param root component folder, such as `components/api`
 * @param readme assignment text for the student, already translated
 * @returns the new draft
 */
export function replaceSpringBootExercise(
  draft: readonly WorkspaceFileDto[],
  root: string,
  readme: string,
): readonly WorkspaceFileDto[] {
  // The frontend suite joins the sample's suites before they replace the draft's, so the grading file keeps its
  // header and any other key that follows the suites.
  const sample = buildSpringBootBugFixingSample(root, readme).map(file =>
    file.path === GRADING_PATH
      ? { path: file.path, content: withDraftFrontendSuite(draft, file.content) }
      : file,
  );
  const result = replaceOwnedFiles(
    draft,
    keepDraftGradingHeader(draft, sample),
    springBootSampleOwnership(root),
  );
  // Derive the suite_to_component map from the hidden test folders, as the backend does on save.
  return result.map(file =>
    file.path === GRADING_PATH
      ? { path: file.path, content: syncSuiteToComponent(file.content, result) }
      : file,
  );
}

/**
 * Makes the sample's `tests/grading.yml` keep what the draft's one already declares before its suites (profile,
 * limits and any other top-level key), as the backend seed does, and replaces only the suites. The sandbox profile
 * bounds the limits, so overwriting them with the sample's own could make the file invalid. A draft without a
 * readable grading file keeps the sample's defaults.
 *
 * @param draft current editor files
 * @param sample the files the sample adds
 * @returns the sample files, with the grading file merged into the draft's header
 */
export function keepDraftGradingHeader(
  draft: readonly WorkspaceFileDto[],
  sample: readonly WorkspaceFileDto[],
): readonly WorkspaceFileDto[] {
  const current = draft.find(file => file.path === GRADING_PATH)?.content;
  if (!current || current.trim() === '') return sample;
  return sample.map(file => {
    if (file.path !== GRADING_PATH) return file;
    const at = file.content.search(/^suites:/m);
    if (at < 0) return file;
    try {
      return { path: file.path, content: patchGradingSuites(current, file.content.slice(at)) };
    } catch {
      return file;
    }
  });
}

/**
 * Swaps what a sample owns in a draft: it removes the files the sample owns, adds the sample files and keeps every
 * other file as it was. Shared by every Spring Boot sample so they all treat the project around the exercise alike.
 *
 * @param draft current editor files
 * @param sample the files the sample adds
 * @param owned exact paths and folder prefixes the sample owns
 * @returns the new draft
 */
export function replaceOwnedFiles(
  draft: readonly WorkspaceFileDto[],
  sample: readonly WorkspaceFileDto[],
  owned: { readonly exact: readonly string[]; readonly prefixes: readonly string[] },
): readonly WorkspaceFileDto[] {
  const added = new Set(sample.map(file => file.path));
  const kept = draft.filter(
    file =>
      !added.has(file.path) &&
      !owned.exact.includes(file.path) &&
      !owned.prefixes.some(prefix => file.path.startsWith(prefix)),
  );
  return [...kept, ...sample];
}

function springGrading(): string {
  return sampleLines(
    'schemaVersion: 1',
    'profile: java21-spring',
    'limits:',
    '  timeoutSec: 60',
    '  memoryMb: 512',
    'suites:',
    '  - id: boundary',
    '    name: "Free shipping threshold"',
    '    points: 40',
    '    visibility: score',
    '    scoring: all_or_nothing',
    '    select:',
    '      classes:',
    '        - ar.edu.utn.hidden.ShippingBoundaryTest',
    '',
    '  - id: rules',
    '    name: "Shipping rules"',
    '    points: 60',
    '    visibility: score',
    '    scoring: proportional',
    '    select:',
    '      classes:',
    '        - ar.edu.utn.hidden.ShippingRulesTest',
  );
}

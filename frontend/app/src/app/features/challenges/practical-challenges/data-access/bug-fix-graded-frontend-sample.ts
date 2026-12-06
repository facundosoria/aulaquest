import { syncSuiteToComponent } from '../auto-grading/data-access/suite-to-component';

import {
  componentRootPrefix,
  draftComponents,
  gradedFrontend,
  selectedComponents,
} from './bug-fix-frontend-scope';
import { COMPOSITION_EVALUATION_PATH, COMPOSITION_PATH } from './component-add.wire';
import { WorkspaceFileDto } from './practical-challenges.models';

/** Grading file on the tests branch. */
const GRADING_PATH = 'tests/grading.yml';

/** Folder of the private tests of the plain Java samples. */
const CLASSIC_HIDDEN = 'tests/src/test/java/';

/** A Vitest file name, the only kind the frontend runner selects. */
const VITEST_FILE = /\.(?:test|spec)\.[mc]?[jt]s$/i;

/** Folder of the private tests of a component. */
const componentTests = (id: string): string => `tests/components/${id}/`;

/** Points of the frontend suite; the suites of the sample share the rest of the 100 the Sandbox requires. */
const FRONTEND_POINTS = 50;
const TOTAL_POINTS = 100;

/** The files of the Java project in the sample; the README, the grading file and the private tests are not. */
const isJavaProjectFile = (path: string): boolean =>
  path === 'pom.xml' || path === '.gitignore' || path.startsWith('src/');

/**
 * Fits a plain Java bug-fixing sample into a draft that has a composition. The sample is the Java side of the
 * challenge and replaces the exercise, never the structure: loading it must not delete the composition, the evaluation
 * that selects its components or the private tests of another component, which the next save would then remove from
 * the repository.
 *
 * What the draft declares decides how the sample is laid out:
 * - The composition and the evaluation are kept as the draft holds them, with the private tests of every component
 *   other than the backend the sample fills.
 * - The Java project of the sample (pom, sources, visible tests and its `.gitignore`) goes under the root of the
 *   backend component the composition declares: the repository root of an old draft, `components/api` of a newer one.
 *   Its `.gitignore` is then a nested one, which the editor merges into the one the draft has at that path, and the
 *   root `.gitignore` of the draft is kept untouched, as the rest of the editor treats nested ignore files.
 * - When the evaluation selects the backend, each component is graded from its own folder, so
 *   the private tests of the sample move from the classic folder to the backend component's. Otherwise they stay in
 *   the classic folder, where a run without that selection reads them.
 * - The grading file gets a frontend suite next to the sample's own suites only when the frontend is graded: it has a
 *   stack of its own and the evaluation selects it. A frontend the evaluation leaves out keeps its files and gets no
 *   suite, because a suite for a component the evaluation does not select would grade nothing.
 * - The grading file gets the `suite_to_component` map its folders give, as the backend writes it on save: the Sandbox
 *   only reads the Vitest file of the frontend suite with its own syntax when the map names that suite.
 *
 * A draft without a composition gets the sample unchanged.
 *
 * @param draft the files of the draft before the sample
 * @param sample the files of the plain Java bug-fixing sample
 * @returns the sample to apply over the draft, with the files of the composition it keeps
 */
export function fitSampleToComposition(
  draft: readonly WorkspaceFileDto[],
  sample: readonly WorkspaceFileDto[],
): WorkspaceFileDto[] {
  if (!draft.some(file => file.path === COMPOSITION_PATH)) return sample.map(file => ({ ...file }));
  const backend = selectedComponents(draft).find(component => component.function === 'BACKEND');
  const prefix = componentRootPrefix(backend);
  const otherTests = draftComponents(draft)
    .filter(component => component.id !== backend?.id)
    .map(component => componentTests(component.id));
  const kept = draft.filter(
    file =>
      file.path === COMPOSITION_PATH ||
      file.path === COMPOSITION_EVALUATION_PATH ||
      (!!backend && prefix !== '' && file.path === '.gitignore') ||
      otherTests.some(folder => file.path.startsWith(folder)),
  );
  const vitestFiles = gradedVitestFiles(draft, kept);
  const fitted = sample.map(file => {
    if (backend && file.path.startsWith(CLASSIC_HIDDEN)) {
      return {
        path: `${componentTests(backend.id)}src/test/java/${file.path.slice(CLASSIC_HIDDEN.length)}`,
        content: file.content,
      };
    }
    if (file.path === GRADING_PATH && vitestFiles.length > 0) {
      return { path: file.path, content: withFrontendSuite(file.content, vitestFiles) };
    }
    if (backend && prefix !== '' && isJavaProjectFile(file.path)) {
      return { path: `${prefix}${file.path}`, content: file.content };
    }
    return { ...file };
  });
  const fittedPaths = new Set(fitted.map(file => file.path));
  const result = [
    ...fitted,
    ...kept.filter(file => !fittedPaths.has(file.path)).map(file => ({ ...file })),
  ];
  // The grading file of the sample knows nothing of components: without the map the Sandbox reads
  // the frontend suite with the Java syntax of the profile and refuses its Vitest file.
  return result.map(file =>
    file.path === GRADING_PATH
      ? { path: file.path, content: syncSuiteToComponent(file.content, result) }
      : file,
  );
}

/**
 * Adds the suite of the frontend a draft grades to a sample's grading file, rescaling the sample's suites so the total
 * stays 100. The suite is rebuilt from the private Vitest files under the frontend's tests folder, as
 * {@link fitSampleToComposition} does, rather than carried over from the draft: the sample replaces every suite of the
 * draft, and the files are the source of truth the Sandbox selects from. A draft that grades no frontend leaves the
 * grading text unchanged.
 *
 * @param draft the files of the draft
 * @param grading the grading file text of the sample
 * @returns the grading text with the frontend suite when the draft grades one
 */
export function withDraftFrontendSuite(
  draft: readonly WorkspaceFileDto[],
  grading: string,
): string {
  const vitestFiles = gradedVitestFiles(draft, draft);
  return vitestFiles.length > 0 ? withFrontendSuite(grading, vitestFiles) : grading;
}

/**
 * The private Vitest files of the frontend the draft grades, relative to the tests folder of its component, which is
 * how the runner names them; none when the draft grades no frontend.
 */
function gradedVitestFiles(
  draft: readonly WorkspaceFileDto[],
  kept: readonly WorkspaceFileDto[],
): string[] {
  const frontend = gradedFrontend(draft);
  if (!frontend) return [];
  const folder = componentTests(frontend.id);
  return kept
    .filter(file => file.path.startsWith(folder) && VITEST_FILE.test(file.path))
    .map(file => file.path.slice(folder.length))
    .sort();
}

/**
 * Appends the suites that grade the frontend's private Vitest files to a grading file: one suite per file, because the
 * test cards edit a suite that selects a single file and give up on the whole grading file otherwise. A single file
 * keeps the `frontend` suite the backend seed writes; several share its points, the remainder going to the first.
 * They show the student the score and not the test names, which would hint at the bug.
 */
function withFrontendSuite(grading: string, vitestFiles: readonly string[]): string {
  const rescaled = rescaleSuitePoints(grading, TOTAL_POINTS - FRONTEND_POINTS);
  const base = rescaled.endsWith('\n') ? rescaled : `${rescaled}\n`;
  const share = Math.floor(FRONTEND_POINTS / vitestFiles.length);
  const ids = frontendSuiteIds(vitestFiles);
  const suites = vitestFiles.flatMap((file, index) => [
    `  - id: ${ids[index]}`,
    vitestFiles.length === 1
      ? '    name: "Frontend tests"'
      : `    name: "Frontend tests: ${fileName(file)}"`,
    `    points: ${index === 0 ? FRONTEND_POINTS - share * (vitestFiles.length - 1) : share}`,
    '    visibility: score',
    '    scoring: proportional',
    '    select:',
    '      classes:',
    `        - ${file}`,
  ]);
  return [base, ...suites, ''].join('\n');
}

/**
 * The ids of the frontend suites: `frontend` for a single file, `frontend-<file name without .test.*>` for several,
 * made unique and kept to the characters a suite id accepts.
 */
function frontendSuiteIds(vitestFiles: readonly string[]): string[] {
  if (vitestFiles.length === 1) return ['frontend'];
  const used = new Set<string>();
  return vitestFiles.map(file => {
    const stem = fileName(file)
      .replace(VITEST_FILE, '')
      .replace(/[^A-Za-z0-9._-]+/g, '-')
      .replace(/^[^A-Za-z0-9]+|-+$/g, '');
    const base = stem === '' ? 'frontend' : `frontend-${stem}`;
    let id = base;
    for (let n = 2; used.has(id); n++) id = `${base}-${n}`;
    used.add(id);
    return id;
  });
}

/** The last segment of a path. */
const fileName = (path: string): string => path.slice(path.lastIndexOf('/') + 1);

/**
 * Scales the points of the suites of a grading file so they add up to `target`, in integer points: each suite gets its
 * proportional share rounded down (at least 1) and the remainder goes to the suite with the most points. The Sandbox
 * rejects a grading file whose suites do not add up to 100.
 */
function rescaleSuitePoints(grading: string, target: number): string {
  const pointsLine = /^(\s*points:\s*)(\d+)(\s*)$/;
  const lines = grading.split('\n');
  const suites: { index: number; points: number }[] = [];
  lines.forEach((text, index) => {
    const match = pointsLine.exec(text);
    if (match) suites.push({ index, points: Number(match[2]) });
  });
  const total = suites.reduce((sum, suite) => sum + suite.points, 0);
  if (suites.length === 0 || total <= 0) return grading;
  const scaled = suites.map(suite => Math.max(1, Math.floor((suite.points * target) / total)));
  const largest = suites.reduce(
    (best, suite, i) => (suite.points > suites[best].points ? i : best),
    0,
  );
  scaled[largest] += target - scaled.reduce((sum, points) => sum + points, 0);
  suites.forEach((suite, i) => {
    lines[suite.index] = lines[suite.index].replace(pointsLine, `$1${scaled[i]}$3`);
  });
  return lines.join('\n');
}

import type { WorkspaceFileDto } from '../../../challenges/practical-challenges/data-access/practical-challenges.models';
import type { TemplateSyncRequest } from '../../../challenges/practical-challenges/data-access/challenge-authoring.models';

import type { ImportPracticalTemplate, ImportTemplateFile } from './course-import.schema';

/** Path of the grading descriptor every practical repository carries; the import always writes it. */
export const GRADING_PATH = 'tests/grading.yml';

/** Package of the hidden tests: their classes are the ones the grading descriptor selects. */
const HIDDEN_PACKAGE = 'ar.edu.utn.hidden';

/** Refs the template sync is based on, as the backend names them. */
const MAIN_REF = 'refs/heads/main';
const TESTS_REF = 'refs/heads/tests';

/** The template read at the commits it is served at: the files and the `main` and `tests` shas. */
export interface CourseImportTemplateBase {
  readonly files: readonly WorkspaceFileDto[];
  readonly mainSha: string;
  readonly testsSha: string;
}

/**
 * Files of a practical repository once the import has loaded its template: the base files, with the
 * files of the document written over them (same path replaces, new path is added) and the grading
 * descriptor generated from the hidden tests, which always replaces the base one. The example tests of the
 * base that the document does not replace are left out (the sync deletes them).
 * @param baseFiles the files of the base template
 * @param template the code and tests of the document
 * @returns one entry per path, the base order first
 */
export function composeTemplateFiles(
  baseFiles: readonly WorkspaceFileDto[],
  template: ImportPracticalTemplate,
): WorkspaceFileDto[] {
  const incoming: readonly ImportTemplateFile[] = [
    ...template.starterFiles,
    ...template.visibleTests,
    ...template.hiddenTests,
    { path: GRADING_PATH, content: buildGradingYml(template.hiddenTests) },
  ];
  const byPath = new Map<string, WorkspaceFileDto>();
  for (const file of baseFiles) byPath.set(file.path, { path: file.path, content: file.content });
  for (const file of incoming) byPath.set(file.path, { path: file.path, content: file.content });
  // The example tests the sync deletes must not travel in `files`: the repository would keep them.
  for (const path of staleTestPaths(baseFiles, template)) byPath.delete(path);
  return [...byPath.values()];
}

/** Directories whose Java tests belong to the exercise: an example test of the base would not compile against it. */
const TEST_DIRECTORIES = [
  'src/test/java/ar/edu/utn/visible/',
  'tests/src/test/java/ar/edu/utn/hidden/',
] as const;

/**
 * Example tests the base template ships in the visible and hidden test directories that the document
 * does not replace. They were written for the base code, so they are removed with the new content.
 * @param baseFiles the files of the base template
 * @param template the code and tests of the document
 * @returns the paths to delete, sorted
 */
export function staleTestPaths(
  baseFiles: readonly WorkspaceFileDto[],
  template: ImportPracticalTemplate,
): string[] {
  const incoming = new Set(
    [...template.starterFiles, ...template.visibleTests, ...template.hiddenTests].map(
      file => file.path,
    ),
  );
  return baseFiles
    .map(file => file.path)
    .filter(path => TEST_DIRECTORIES.some(dir => path.startsWith(dir)) && !incoming.has(path))
    .sort();
}

/**
 * The grading descriptor of a practical: one suite of 100 proportional points over the hidden test
 * classes, named by their file names under the hidden package, sorted.
 * @param hiddenTests the hidden test files
 * @returns the YAML text, ending with a line break
 */
export function buildGradingYml(hiddenTests: readonly ImportTemplateFile[]): string {
  const classes = hiddenTests.map(file => `${HIDDEN_PACKAGE}.${classNameOf(file.path)}`).sort();
  return [
    'schemaVersion: 1',
    'profile: java21-junit',
    'suites:',
    '  - id: hidden',
    '    name: Hidden tests',
    '    points: 100',
    '    scoring: proportional',
    '    select:',
    `      classes: [${classes.join(', ')}]`,
    '',
  ].join('\n');
}

/**
 * Body of the template sync of a practical: the composed files, committed over the commits the base
 * was read at. `operationId` depends on those commits and on the import, so a repeat of the same
 * sync is replayed by the backend, while a sync against newer commits is a new operation.
 * @param base the template read (files and shas)
 * @param template the code and tests of the document
 * @param commitMessage the message of the commit
 * @param importId the import the practical belongs to
 * @param ref the challenge ref in the document
 * @param retryToken set on a second attempt after a 409: a new operation id, because the backend keeps an
 *   operation that FAILED as failed and answers 409 to every replay of it
 * @returns the body of `POST template/sync`
 */
export function buildTemplateSyncRequest(
  base: CourseImportTemplateBase,
  template: ImportPracticalTemplate,
  commitMessage: string,
  importId: string,
  ref: string,
  retryToken?: string,
): TemplateSyncRequest {
  return {
    files: composeTemplateFiles(base.files, template),
    deletedPaths: staleTestPaths(base.files, template),
    expectedRefs: [
      { ref: MAIN_REF, sha: base.mainSha },
      { ref: TESTS_REF, sha: base.testsSha },
    ],
    commitMessage,
    operationId: templateOperationId(
      `${importId}:${ref}:template:${base.mainSha}:${base.testsSha}${retryToken ? `:retry:${retryToken}` : ''}`,
    ),
  };
}

/**
 * Whether two template reads show the same commits of `main` and `tests`: the branches did not move
 * between them.
 * @param before the read the sync body was built from
 * @param after a later read of the same template
 * @returns true when both commits are the same
 */
export function sameTemplateRefs(
  before: { readonly mainSha: string; readonly testsSha: string },
  after: { readonly mainSha: string; readonly testsSha: string },
): boolean {
  return before.mainSha === after.mainSha && before.testsSha === after.testsSha;
}

/**
 * Whether the files of a template read already hold the code and tests of the document: a sync that
 * landed before its answer was lost, or an earlier run that wrote the same files.
 * @param files the files of the read
 * @param template the code and tests of the document
 * @returns true when every incoming file has the same content and no stale test file remains
 */
export function isTemplateInPlace(
  files: readonly WorkspaceFileDto[],
  template: ImportPracticalTemplate,
): boolean {
  const current = new Map(files.map(file => [file.path, file.content]));
  const incoming = composeTemplateFiles([], template);
  return (
    incoming.every(file => current.get(file.path) === file.content) &&
    staleTestPaths(files, template).length === 0
  );
}

/**
 * A UUID-shaped id derived from a seed, the same for the same seed. Four 32-bit FNV-1a hashes with
 * different offsets make the 128 bits; the version and variant bits are set as for a v4 UUID. It is
 * an idempotency id, not a secret, so a fast hash is enough and keeps the step synchronous.
 * @param seed the text the id derives from
 * @returns the UUID text, lower case
 */
export function templateOperationId(seed: string): string {
  const hex = [0x811c9dc5, 0x01000193, 0xdeadbeef, 0x12345678]
    .map(offset => fnv1a32(seed, offset).toString(16).padStart(8, '0'))
    .join('');
  const variant = ((parseInt(hex.charAt(16), 16) & 0x3) | 0x8).toString(16);
  return [
    hex.slice(0, 8),
    hex.slice(8, 12),
    `4${hex.slice(13, 16)}`,
    `${variant}${hex.slice(17, 20)}`,
    hex.slice(20, 32),
  ].join('-');
}

/** 32-bit FNV-1a of a text, from an offset basis. */
function fnv1a32(text: string, offset: number): number {
  let hash = offset >>> 0;
  for (let index = 0; index < text.length; index++) {
    hash ^= text.charCodeAt(index);
    hash = Math.imul(hash, 0x01000193);
  }
  return hash >>> 0;
}

/** Class name of a Java file: its file name without the `.java` extension. */
function classNameOf(path: string): string {
  const name = path.slice(path.lastIndexOf('/') + 1);
  return name.replace(/\.java$/, '');
}

/**
 * Path of the private tests inside the challenge repository: the directory that holds the hidden
 * test sources and `grading.yml`.
 */
export const PRIVATE_TESTS_PATH = 'tests';

/**
 * Where the tests of a challenge live: the key the Sandbox assigns an execution target to.
 */
export interface TestsScope {
  /** Repository as `owner/name`. */
  readonly testsRepo: string;
  readonly testsPath: string;
}

/**
 * CI a grading job can be sent to.
 */
export type ExecutionTargetKind = 'JENKINS' | 'GITHUB_ACTIONS';

/**
 * One registered target the teacher can pick, as the Sandbox lists it.
 */
export interface ExecutionTargetOption {
  readonly id: number;
  readonly name: string;
  readonly kind: ExecutionTargetKind;
  readonly isDefault: boolean;
  readonly active: boolean;
}

/**
 * Body of `GET` and `PUT /grading/targets/assignment`. `assignedTargetId` is `null` while the
 * challenge uses the default target.
 */
export interface ExecutionTargetAssignment {
  readonly testsRepo: string;
  readonly testsPath: string;
  readonly availableTargets: readonly ExecutionTargetOption[];
  readonly assignedTargetId: number | null;
  readonly effectiveTargetId: number;
  /** True once real student submissions exist: the target can no longer change. */
  readonly locked: boolean;
  readonly lockReason: string | null;
}

/**
 * Body of the `PUT`: a `null` target clears the assignment and goes back to the default.
 */
export interface ExecutionTargetAssignmentRequest extends TestsScope {
  readonly targetId: number | null;
}

const GITHUB_REPOSITORY_URL =
  /^https:\/\/github\.com\/([A-Za-z0-9._-]+\/[A-Za-z0-9._-]+?)(?:\.git)?\/?$/;

/**
 * Builds the scope of a challenge from the URL of its repository.
 * @param repositoryUrl URL of the challenge repository, when the challenge is loaded
 * @returns the scope, or null when the challenge has no GitHub repository yet
 */
export function buildTestsScope(repositoryUrl: string | null | undefined): TestsScope | null {
  const repository = GITHUB_REPOSITORY_URL.exec(repositoryUrl ?? '')?.[1];
  return repository ? { testsRepo: repository, testsPath: PRIVATE_TESTS_PATH } : null;
}

/**
 * Whether two scopes name the same tests, so a rebuilt scope does not count as a change.
 * @param a one scope, or null
 * @param b the other scope, or null
 * @returns true when both are null or both have the same repository and path
 */
export function sameTestsScope(
  a: Pick<TestsScope, 'testsRepo' | 'testsPath'> | null | undefined,
  b: Pick<TestsScope, 'testsRepo' | 'testsPath'> | null | undefined,
): boolean {
  if (a == null || b == null) return a == b;
  return a.testsRepo === b.testsRepo && a.testsPath === b.testsPath;
}

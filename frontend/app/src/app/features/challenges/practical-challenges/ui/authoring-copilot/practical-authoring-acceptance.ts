import { sha256Hex } from '../../data-access/sha256-hex';
import { isValidAuthoringPath } from '../../data-access/authoring-file-templates';

/** File operation published by an authoring proposal. */
export type AuthoringFileChangeKind = 'CREATE' | 'MODIFY' | 'DELETE';

/**
 * One file change of a proposal, narrowed to the fields the editor needs to
 * validate and apply it. A production proposal operation satisfies this shape.
 */
export interface AuthoringFileChange {
  readonly path: string;
  readonly operation: AuthoringFileChangeKind;
  readonly beforeSha256: string | null;
  readonly afterContent: string | null;
}

/** Draft file as the editor keeps it locally. */
export interface AuthoringDraftFile {
  readonly path: string;
  readonly content: string;
}

/** Why a selection or a decision response cannot be applied. */
export type AuthoringAcceptanceFailureCode =
  | 'empty-selection'
  | 'duplicate-path'
  | 'unknown-path'
  | 'unsafe-path'
  | 'path-conflict'
  | 'missing-file'
  | 'hash-mismatch'
  | 'invalid-change'
  | 'unexpected-path'
  | 'mismatched-change'
  | 'merge-conflict';

/** One reason that blocks an acceptance, tied to the path that caused it. */
export interface AuthoringAcceptanceFailure {
  readonly code: AuthoringAcceptanceFailureCode;
  readonly path?: string;
}

/** Result of validating a selection against the current draft. */
export type AuthoringAcceptanceValidation =
  | { readonly ok: true }
  | { readonly ok: false; readonly failures: readonly AuthoringAcceptanceFailure[] };

/** Context that must still be current when an asynchronous decision resolves. */
export interface AuthoringContextSnapshot {
  readonly challengeId: string;
  readonly operationId: string | null;
  readonly proposalId: string | null;
  readonly userId: string | null;
  readonly editorGeneration: number;
}

/** Proposal as returned by the accept decision. */
export interface AcceptedProposalResponse {
  readonly challengeId: string;
  readonly operationId: string;
  readonly proposalId: string;
  readonly status: string;
  readonly operations: readonly AuthoringFileChange[];
}

/** Everything needed to apply an accept decision safely. */
export interface AcceptDecisionExpectation {
  readonly challengeId: string;
  readonly operationId: string;
  readonly proposalId: string;
  readonly selectedPaths: readonly string[];
  readonly proposalChanges: readonly AuthoringFileChange[];
  readonly draftFiles: readonly AuthoringDraftFile[];
  /** Saved content the proposal was generated from; defaults to the draft. */
  readonly baselineFiles?: readonly AuthoringDraftFile[];
  readonly requestedContext: AuthoringContextSnapshot;
  readonly currentContext: AuthoringContextSnapshot;
}

/** Outcome of applying an accept decision to the local draft. */
export type AcceptDecisionResult =
  | {
      readonly kind: 'applied';
      readonly files: readonly AuthoringDraftFile[];
      readonly appliedPaths: readonly string[];
    }
  | { readonly kind: 'context-changed' }
  | { readonly kind: 'invalid'; readonly failures: readonly AuthoringAcceptanceFailure[] };

type AcceptancePlan =
  | {
      readonly ok: true;
      readonly files: readonly AuthoringDraftFile[];
      readonly appliedPaths: readonly string[];
    }
  | { readonly ok: false; readonly failures: readonly AuthoringAcceptanceFailure[] };

const SHA256 = /^[a-f0-9]{64}$/;

/** Largest base-times-change grid the local three-way merge is allowed to build. */
const MAX_MERGE_CELLS = 4_000_000;

/**
 * Compares two repository paths the way the editor's own creation flow does:
 * case-insensitively, including the folder-prefix cases. It only folds case for
 * the comparison; the paths sent to the backend and written to the draft keep
 * their original bytes.
 * @param left repository relative path
 * @param right repository relative path
 * @returns whether the two paths would collide in the draft
 */
const pathsCollide = (left: string, right: string): boolean => {
  const foldedLeft = left.toLowerCase();
  const foldedRight = right.toLowerCase();
  return (
    foldedLeft === foldedRight ||
    foldedLeft.startsWith(`${foldedRight}/`) ||
    foldedRight.startsWith(`${foldedLeft}/`)
  );
};

/** @returns whether two authoring contexts identify the same challenge, attempt and editor. */
export const sameAuthoringContext = (
  left: AuthoringContextSnapshot,
  right: AuthoringContextSnapshot,
): boolean =>
  left.challengeId === right.challengeId &&
  left.operationId === right.operationId &&
  left.proposalId === right.proposalId &&
  left.userId === right.userId &&
  left.editorGeneration === right.editorGeneration;

/**
 * Validates a non-empty selection against the draft exactly as it is now. The
 * proposal is checked against the saved baseline it was generated from, because
 * accepted changes may already be in the local draft. Every change is checked
 * before any file is touched: a single failure leaves the editor untouched.
 * @param changes proposal operations
 * @param selectedPaths paths the professor chose to accept
 * @param draftFiles current local draft
 * @param baselineFiles saved content the proposal was generated from
 * @returns whether the whole selection can be applied, or every reason it cannot
 */
export async function validateAuthoringAcceptance(
  changes: readonly AuthoringFileChange[],
  selectedPaths: readonly string[],
  draftFiles: readonly AuthoringDraftFile[],
  baselineFiles: readonly AuthoringDraftFile[] = draftFiles,
): Promise<AuthoringAcceptanceValidation> {
  const plan = await planAuthoringAcceptance(changes, selectedPaths, draftFiles, baselineFiles);
  return plan.ok ? { ok: true } : { ok: false, failures: plan.failures };
}

/**
 * Applies an ACCEPT response only when it still belongs to the same challenge,
 * operation, proposal, user and editor, returns a subset of the paths that were
 * sent and every returned change still matches the draft. Any doubt returns
 * `invalid` or `context-changed`, and the caller must not touch the draft.
 * @param response proposal returned by the decision
 * @param expectation identifiers, selection and current draft to check against
 * @returns the new draft files, or why nothing may be applied
 */
export async function applyAcceptedDecision(
  response: AcceptedProposalResponse,
  expectation: AcceptDecisionExpectation,
): Promise<AcceptDecisionResult> {
  if (!sameAuthoringContext(expectation.requestedContext, expectation.currentContext)) {
    return { kind: 'context-changed' };
  }

  const failures: AuthoringAcceptanceFailure[] = [];
  if (!responseMatchesExpectation(response, expectation)) {
    failures.push({ code: 'mismatched-change' });
  }

  const selected = new Set(expectation.selectedPaths);
  const proposalByPath = new Map(expectation.proposalChanges.map(change => [change.path, change]));
  const seen = new Set<string>();
  const responsePaths: string[] = [];
  if (response.operations.length === 0) failures.push({ code: 'empty-selection' });
  for (const operation of response.operations) {
    if (seen.has(operation.path)) {
      failures.push({ code: 'duplicate-path', path: operation.path });
      continue;
    }
    seen.add(operation.path);
    responsePaths.push(operation.path);
    if (!selected.has(operation.path)) {
      failures.push({ code: 'unexpected-path', path: operation.path });
      continue;
    }
    const proposed = proposalByPath.get(operation.path);
    if (!proposed || !sameChange(proposed, operation)) {
      failures.push({ code: 'mismatched-change', path: operation.path });
    }
  }

  const baselineFiles = expectation.baselineFiles ?? expectation.draftFiles;
  const responsePlan = await planAuthoringAcceptance(
    response.operations,
    responsePaths,
    expectation.draftFiles,
    baselineFiles,
  );
  if (!responsePlan.ok) failures.push(...responsePlan.failures);

  // ACCEPT may return a subset: the selected paths it omits were still reviewed, so a
  // change to one of them during the decision must block every local application.
  const selectionPlan = await planAuthoringAcceptance(
    expectation.proposalChanges,
    expectation.selectedPaths,
    expectation.draftFiles,
    baselineFiles,
  );
  if (!selectionPlan.ok) failures.push(...selectionPlan.failures);
  if (failures.length) return { kind: 'invalid', failures: dedupe(failures) };

  return {
    kind: 'applied',
    files: responsePlan.ok ? responsePlan.files : expectation.draftFiles,
    appliedPaths: responsePaths,
  };
}

/** @returns whether the response identifies the challenge, operation and proposal that were sent. */
function responseMatchesExpectation(
  response: AcceptedProposalResponse,
  expectation: AcceptDecisionExpectation,
): boolean {
  return (
    response.status === 'ACCEPTED' &&
    response.challengeId === expectation.challengeId &&
    response.operationId === expectation.operationId &&
    response.proposalId === expectation.proposalId
  );
}

/**
 * Validates and plans every selected change against the saved baseline and the
 * local draft. A change whose local bytes still equal the baseline is applied
 * directly; a change whose local bytes drifted is merged line by line so
 * accepted changes and unrelated edits survive a later proposal. Overlapping
 * edits fail closed instead of overwriting the local buffer.
 */
async function planAuthoringAcceptance(
  changes: readonly AuthoringFileChange[],
  selectedPaths: readonly string[],
  draftFiles: readonly AuthoringDraftFile[],
  baselineFiles: readonly AuthoringDraftFile[],
): Promise<AcceptancePlan> {
  const failures: AuthoringAcceptanceFailure[] = [];
  if (selectedPaths.length === 0) failures.push({ code: 'empty-selection' });

  const changesByPath = new Map<string, AuthoringFileChange>();
  const changeCounts = new Map<string, number>();
  for (const change of changes) {
    changesByPath.set(change.path, change);
    changeCounts.set(change.path, (changeCounts.get(change.path) ?? 0) + 1);
  }
  const draftByPath = new Map(draftFiles.map(file => [file.path, file]));
  const baselineByPath = new Map(baselineFiles.map(file => [file.path, file]));
  const seen = new Set<string>();
  const uniquePaths: string[] = [];
  for (const path of selectedPaths) {
    if (seen.has(path)) failures.push({ code: 'duplicate-path', path });
    else {
      seen.add(path);
      uniquePaths.push(path);
    }
  }

  for (const path of uniquePaths) {
    const change = changesByPath.get(path);
    if (!change) {
      failures.push({ code: 'unknown-path', path });
      continue;
    }
    if (!isValidAuthoringPath(path)) {
      failures.push({ code: 'unsafe-path', path });
      continue;
    }
    if ((changeCounts.get(path) ?? 0) > 1) {
      failures.push({ code: 'duplicate-path', path });
      continue;
    }
    withChangeFailure(change, draftByPath, baselineByPath, failures);
    if (change.operation === 'CREATE') {
      const collision = [...draftFiles, ...baselineFiles].find(
        file => file.path !== path && pathsCollide(file.path, path),
      );
      if (collision) failures.push({ code: 'path-conflict', path });
    }
  }

  await withHashes(uniquePaths, changesByPath, baselineByPath, failures);
  for (const path of uniquePaths) {
    const change = changesByPath.get(path);
    if (change?.operation !== 'CREATE') continue;
    const collision = uniquePaths.find(other => other !== path && pathsCollide(other, path));
    if (collision) failures.push({ code: 'path-conflict', path });
  }

  if (failures.length) return { ok: false, failures: dedupe(failures) };

  const byPath = new Map(changesByPath);
  const removed = new Set<string>();
  const replacements = new Map<string, string>();
  const created: AuthoringDraftFile[] = [];
  for (const path of uniquePaths) {
    const change = byPath.get(path);
    if (!change) continue;
    const draft = draftByPath.get(path);
    const base = baselineByPath.get(path);
    if (change.operation === 'CREATE') {
      if (draft) {
        if (draft.content !== change.afterContent) failures.push({ code: 'path-conflict', path });
      } else if (base) {
        failures.push({ code: 'path-conflict', path });
      } else {
        created.push({ path, content: change.afterContent ?? '' });
      }
      continue;
    }
    if (change.operation === 'DELETE') {
      if (!draft) continue;
      if (base?.content === draft.content) removed.add(path);
      else failures.push({ code: 'merge-conflict', path });
      continue;
    }
    if (!draft || !base) {
      failures.push({ code: 'missing-file', path });
      continue;
    }
    const proposedContent = change.afterContent ?? '';
    if (draft.content === proposedContent) continue;
    if (draft.content === base.content) {
      replacements.set(path, proposedContent);
      continue;
    }
    const merged = mergeAuthoringText(base.content, draft.content, proposedContent);
    if (merged === null) failures.push({ code: 'merge-conflict', path });
    else replacements.set(path, merged);
  }

  if (failures.length) return { ok: false, failures: dedupe(failures) };

  const files = draftFiles
    .filter(file => !removed.has(file.path))
    .map(file => {
      const replacement = replacements.get(file.path);
      return replacement === undefined ? file : { path: file.path, content: replacement };
    });
  const known = new Set(files.map(file => file.path));
  for (const file of created) {
    if (!known.has(file.path)) {
      files.push(file);
      known.add(file.path);
    }
  }
  return { ok: true, files, appliedPaths: uniquePaths };
}

/**
 * Three-way text merge over whole lines. It returns the local text with the
 * proposal's changes when both diffs touch disjoint base ranges, and null when
 * they overlap, so a conflict is never resolved by guessing.
 * @param base content the proposal was generated from
 * @param ours current local content
 * @param theirs proposed content
 * @returns the merged content, or null on overlapping edits
 */
export function mergeAuthoringText(base: string, ours: string, theirs: string): string | null {
  if (ours === base || ours === theirs) return theirs;
  if (theirs === base) return ours;
  const baseLines = splitLines(base);
  const baseToOurs = diffHunks(baseLines, splitLines(ours));
  const baseToTheirs = diffHunks(baseLines, splitLines(theirs));
  if (baseToOurs === null || baseToTheirs === null) return null;
  const hunks = uniqueHunks([...baseToOurs, ...baseToTheirs]).sort(
    (left, right) => left.start - right.start || left.end - right.end,
  );
  for (let index = 1; index < hunks.length; index += 1) {
    if (overlaps(hunks[index - 1], hunks[index])) return null;
  }
  const merged: string[] = [];
  let position = 0;
  for (const hunk of hunks) {
    if (hunk.start < position) return null;
    merged.push(...baseLines.slice(position, hunk.start), ...hunk.lines);
    position = hunk.end;
  }
  merged.push(...baseLines.slice(position));
  return merged.join('');
}

interface Hunk {
  /** First base line replaced by this hunk. */
  readonly start: number;
  /** Base line after the last replaced one. */
  readonly end: number;
  /** Replacement lines, empty for a deletion. */
  readonly lines: readonly string[];
}

/** Splits text into lines while preserving the original line endings. */
function splitLines(text: string): string[] {
  return text.match(/[^\n]*\n|[^\n]+$/g) ?? [];
}

/** Diff from base to changed as base-coordinate hunks, or null when it is too large. */
function diffHunks(base: readonly string[], changed: readonly string[]): Hunk[] | null {
  const rows = base.length;
  const columns = changed.length;
  if (rows * columns > MAX_MERGE_CELLS) return null;
  const lcs = new Uint32Array((rows + 1) * (columns + 1));
  const at = (row: number, column: number): number => row * (columns + 1) + column;
  for (let row = rows - 1; row >= 0; row -= 1) {
    for (let column = columns - 1; column >= 0; column -= 1) {
      lcs[at(row, column)] =
        base[row] === changed[column]
          ? lcs[at(row + 1, column + 1)] + 1
          : Math.max(lcs[at(row + 1, column)], lcs[at(row, column + 1)]);
    }
  }
  const hunks: Hunk[] = [];
  let row = 0;
  let column = 0;
  let start = -1;
  let lines: string[] = [];
  while (row < rows || column < columns) {
    if (row < rows && column < columns && base[row] === changed[column]) {
      if (start >= 0) {
        hunks.push({ start, end: row, lines });
        start = -1;
        lines = [];
      }
      row += 1;
      column += 1;
      continue;
    }
    if (start < 0) start = row;
    if (
      column < columns &&
      (row === rows || lcs[at(row + 1, column)] <= lcs[at(row, column + 1)])
    ) {
      lines.push(changed[column]);
      column += 1;
    } else {
      row += 1;
    }
  }
  if (start >= 0) hunks.push({ start, end: row, lines });
  return hunks;
}

/**
 * Drops a hunk both diffs produce identically, so an edit already present on both
 * sides is applied once instead of being reported as an overlap.
 * @param hunks hunks from both diffs
 * @returns the distinct hunks
 */
function uniqueHunks(hunks: readonly Hunk[]): Hunk[] {
  const unique = new Map<string, Hunk>();
  for (const hunk of hunks) {
    unique.set(`${hunk.start}:${hunk.end}:${JSON.stringify(hunk.lines)}`, hunk);
  }
  return [...unique.values()];
}

/** @returns whether two base-coordinate hunks would overwrite the same local edit. */
function overlaps(left: Hunk, right: Hunk): boolean {
  const leftEmpty = left.start === left.end;
  const rightEmpty = right.start === right.end;
  if (leftEmpty && rightEmpty) return left.start === right.start;
  if (leftEmpty) return left.start > right.start && left.start < right.end;
  if (rightEmpty) return right.start > left.start && right.start < left.end;
  return left.start < right.end && right.start < left.end;
}

/** Adds the shape checks that do not need the content hash. */
function withChangeFailure(
  change: AuthoringFileChange,
  draftByPath: ReadonlyMap<string, AuthoringDraftFile>,
  baselineByPath: ReadonlyMap<string, AuthoringDraftFile>,
  failures: AuthoringAcceptanceFailure[],
): void {
  const path = change.path;
  if (change.operation === 'CREATE') {
    if (change.beforeSha256 !== null || change.afterContent === null) {
      failures.push({ code: 'invalid-change', path });
    }
    return;
  }
  if (!baselineByPath.has(path)) {
    // A path absent from both the saved baseline and the draft is the previous
    // missing-file case; a path only missing from the baseline is invalid.
    failures.push({ code: draftByPath.has(path) ? 'invalid-change' : 'missing-file', path });
    return;
  }
  if (
    !change.beforeSha256 ||
    !SHA256.test(change.beforeSha256) ||
    (change.operation === 'MODIFY' && change.afterContent === null) ||
    (change.operation === 'DELETE' && change.afterContent !== null)
  ) {
    failures.push({ code: 'invalid-change', path });
  }
  if (change.operation === 'MODIFY' && !draftByPath.has(path)) {
    failures.push({ code: 'missing-file', path });
  }
}

/** Hashes only the baseline content the proposal was generated from; a mismatch is a failure. */
async function withHashes(
  paths: readonly string[],
  changesByPath: ReadonlyMap<string, AuthoringFileChange>,
  baselineByPath: ReadonlyMap<string, AuthoringDraftFile>,
  failures: AuthoringAcceptanceFailure[],
): Promise<void> {
  await Promise.all(
    paths.map(async path => {
      const change = changesByPath.get(path);
      const baseline = baselineByPath.get(path);
      if (!change || change.operation === 'CREATE' || !change.beforeSha256) return;
      if (!SHA256.test(change.beforeSha256)) return;
      if (!baseline) return;
      if ((await sha256Hex(baseline.content)) !== change.beforeSha256) {
        failures.push({ code: 'hash-mismatch', path });
      }
    }),
  );
}

/** @returns whether the accepted operation is exactly the one the professor reviewed. */
function sameChange(left: AuthoringFileChange, right: AuthoringFileChange): boolean {
  return (
    left.path === right.path &&
    left.operation === right.operation &&
    left.beforeSha256 === right.beforeSha256 &&
    left.afterContent === right.afterContent
  );
}

/** Removes repeated failures so one cause is reported once. */
function dedupe(failures: readonly AuthoringAcceptanceFailure[]): AuthoringAcceptanceFailure[] {
  const seen = new Set<string>();
  return failures.filter(failure => {
    const key = `${failure.code}:${failure.path ?? ''}`;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

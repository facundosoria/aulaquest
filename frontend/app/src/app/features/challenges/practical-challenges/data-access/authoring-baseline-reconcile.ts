import { WorkspaceFileDto } from './practical-challenges.models';

/**
 * Outcome of re-basing a local authoring draft onto a new baseline.
 */
export interface BaselineReconciliation {
  /** Working copy to continue with: the new baseline plus the local edits. */
  readonly files: WorkspaceFileDto[];
  /** Paths that both the repository and the professor changed differently. */
  readonly conflictingPaths: string[];
  /** Whether the new baseline differs from the previous one at all. */
  readonly baselineChanged: boolean;
}

/**
 * Three-way merge of an authoring draft onto a new baseline, per repository
 * path. `previous` is the baseline the draft was written against (the template
 * snapshot), `next` is the baseline the repository now serves and `draft` is the
 * professor working copy.
 *
 * - A path the professor did not touch takes the new baseline.
 * - A path only the professor touched keeps the local edit (or deletion).
 * - A path both touched with the same result converges silently.
 * - A path both touched differently is a conflict: the draft wins, so nothing
 *   the professor wrote is lost, and the path is reported for review.
 * @param previous baseline the draft was written against
 * @param next baseline the repository serves now
 * @param draft current working copy
 * @returns the reconciled working copy and the conflicting paths
 */
export function reconcileBaseline(
  previous: readonly WorkspaceFileDto[],
  next: readonly WorkspaceFileDto[],
  draft: readonly WorkspaceFileDto[],
): BaselineReconciliation {
  const before = toContentMap(previous);
  const after = toContentMap(next);
  const local = toContentMap(draft);
  const paths = new Set([...next, ...draft, ...previous].map(file => file.path));
  const files: WorkspaceFileDto[] = [];
  const conflictingPaths: string[] = [];
  let baselineChanged = false;

  for (const path of paths) {
    const base = before.get(path);
    const remote = after.get(path);
    const mine = local.get(path);
    const remoteChanged = remote !== base;
    const localChanged = mine !== base;
    baselineChanged ||= remoteChanged;

    let result: string | undefined;
    if (!localChanged) {
      result = remote;
    } else if (!remoteChanged || mine === remote) {
      result = mine;
    } else {
      result = mine;
      conflictingPaths.push(path);
    }
    if (result !== undefined) {
      files.push({ path, content: result });
    }
  }
  return { files, conflictingPaths: conflictingPaths.sort(), baselineChanged };
}

function toContentMap(files: readonly WorkspaceFileDto[]): Map<string, string> {
  return new Map(files.map(file => [file.path, file.content]));
}

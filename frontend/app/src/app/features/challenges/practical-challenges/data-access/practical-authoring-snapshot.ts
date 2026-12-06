import { sha256Hex } from './sha256-hex';

import { isValidAuthoringPath } from './authoring-file-templates';
import { PracticalAuthoringDraftFile } from './practical-authoring.models';

/** One file of the effective snapshot the backend froze for a generation. */
export interface PracticalAuthoringSnapshotFile {
  readonly path: string;
  readonly content: string;
  readonly sha256: string;
}

/** Effective snapshot persisted with one authoring operation. */
export interface PracticalAuthoringSnapshot {
  readonly operationId: string;
  readonly challengeId: string;
  readonly baseRevision: string;
  readonly snapshotSha256: string;
  readonly files: readonly PracticalAuthoringSnapshotFile[];
}

/** Identity the front binds the snapshot to before showing or accepting a proposal. */
export interface AuthoringSnapshotExpectation {
  readonly challengeId: string;
  readonly operationId: string;
  readonly baseRevision: string;
  readonly snapshotSha256: string;
  /** Exact draft sent with the generation, when this browser froze it. */
  readonly frozenFiles?: readonly PracticalAuthoringDraftFile[];
}

/** Why a server snapshot cannot prove the generation base. */
export type AuthoringSnapshotFailureCode =
  | 'challenge-mismatch'
  | 'operation-mismatch'
  | 'revision-mismatch'
  | 'snapshot-mismatch'
  | 'duplicate-path'
  | 'unsafe-path'
  | 'file-hash-mismatch'
  | 'file-set-mismatch';

/** One reason that blocks a snapshot proof, tied to the path that caused it. */
export interface AuthoringSnapshotFailure {
  readonly code: AuthoringSnapshotFailureCode;
  readonly path?: string;
}

/** Result of proving a server snapshot against the expected generation identity. */
export type AuthoringSnapshotVerification =
  | { readonly ok: true; readonly files: readonly PracticalAuthoringDraftFile[] }
  | { readonly ok: false; readonly failures: readonly AuthoringSnapshotFailure[] };

/**
 * Proves the exact server snapshot that generated a proposal: operation,
 * challenge, revision and snapshot hash must match, every path must be safe and
 * unique, every server hash must match its content, and the frozen draft must
 * be byte-for-byte the same file set.
 * @param snapshot effective snapshot read from the backend
 * @param expectation identity and optional frozen draft of the generation
 * @returns the exact generation base files, or every reason the proof failed
 */
export async function verifyAuthoringSnapshot(
  snapshot: PracticalAuthoringSnapshot,
  expectation: AuthoringSnapshotExpectation,
): Promise<AuthoringSnapshotVerification> {
  const failures: AuthoringSnapshotFailure[] = [];
  if (snapshot.operationId !== expectation.operationId) {
    failures.push({ code: 'operation-mismatch' });
  }
  if (snapshot.challengeId !== expectation.challengeId) {
    failures.push({ code: 'challenge-mismatch' });
  }
  if (snapshot.baseRevision !== expectation.baseRevision) {
    failures.push({ code: 'revision-mismatch' });
  }
  if (snapshot.snapshotSha256 !== expectation.snapshotSha256) {
    failures.push({ code: 'snapshot-mismatch' });
  }

  const paths = new Set<string>();
  for (const file of snapshot.files) {
    const foldedPath = file.path.toLowerCase();
    if (paths.has(foldedPath)) {
      failures.push({ code: 'duplicate-path', path: file.path });
      continue;
    }
    paths.add(foldedPath);
    if (!isValidAuthoringPath(file.path)) {
      failures.push({ code: 'unsafe-path', path: file.path });
      continue;
    }
    if ((await sha256Hex(file.content)) !== file.sha256) {
      failures.push({ code: 'file-hash-mismatch', path: file.path });
    }
  }

  if (expectation.frozenFiles && !snapshotMatchesFrozen(snapshot.files, expectation.frozenFiles)) {
    failures.push({ code: 'file-set-mismatch' });
  }
  if (failures.length) return { ok: false, failures };

  return {
    ok: true,
    files: (expectation.frozenFiles ?? snapshotAsDraftFiles(snapshot)).map(file => ({
      path: file.path,
      content: file.content,
    })),
  };
}

/**
 * Compares the server manifest with the frozen draft as an unordered file set:
 * the backend stores it in canonical path order, while the draft keeps its own.
 * @param serverFiles server files with hashes
 * @param frozenFiles exact draft sent with the generation
 * @returns whether both hold the same complete paths and content
 */
function snapshotMatchesFrozen(
  serverFiles: readonly PracticalAuthoringSnapshotFile[],
  frozenFiles: readonly PracticalAuthoringDraftFile[],
): boolean {
  if (serverFiles.length !== frozenFiles.length) return false;
  const serverByPath = new Map(serverFiles.map(file => [file.path, file.content]));
  return frozenFiles.every(file => serverByPath.get(file.path) === file.content);
}

/**
 * Drops the server hash, keeping only the path and exact content.
 * @param snapshot verified server snapshot
 * @returns its files as an authoring draft
 */
export function snapshotAsDraftFiles(
  snapshot: PracticalAuthoringSnapshot,
): PracticalAuthoringDraftFile[] {
  return snapshot.files.map(file => ({ path: file.path, content: file.content }));
}

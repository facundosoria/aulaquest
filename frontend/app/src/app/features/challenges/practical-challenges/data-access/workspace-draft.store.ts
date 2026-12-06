import { InjectionToken } from '@angular/core';

import { WorkspaceFileDto } from './practical-challenges.models';

/**
 * Version of the persisted draft payload. Bumping it invalidates older drafts
 * instead of reading a shape this build cannot interpret.
 */
export const DRAFT_VERSION = 1;

/**
 * Kind of difference between the saved version and the local working copy.
 */
export type WorkspaceFileDiffKind = 'modified' | 'added' | 'removed';

/**
 * A single file difference between the saved version and the working copy.
 */
export interface WorkspaceFileDiff {
  readonly path: string;
  readonly kind: WorkspaceFileDiffKind;
}

/**
 * Local, per-device draft of the resolution space. It is only a cache: the
 * source of truth is always the saved version returned by the workspace files
 * endpoint.
 */
export interface WorkspaceDraft {
  readonly version: number;
  readonly attemptId: string;
  readonly baseCommitSha: string | null;
  readonly savedAt: string;
  readonly files: readonly WorkspaceFileDto[];
}

/**
 * Minimal storage contract used to persist drafts, so tests can substitute an
 * in-memory implementation without touching the browser storage.
 */
export interface DraftStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

/**
 * In-memory draft storage used as a safe fallback when the browser storage is
 * unavailable (private mode, disabled storage, SSR or tests).
 */
export class MemoryDraftStorage implements DraftStorage {
  private readonly entries = new Map<string, string>();

  getItem(key: string): string | null {
    return this.entries.get(key) ?? null;
  }

  setItem(key: string, value: string): void {
    this.entries.set(key, value);
  }

  removeItem(key: string): void {
    this.entries.delete(key);
  }
}

/**
 * Resolves the browser storage when it is usable, falling back to an in-memory
 * store otherwise. The probe write catches environments that expose the API
 * but reject writes (private mode, full storage).
 * @returns the draft storage to use
 */
export const browserDraftStorage = (): DraftStorage => {
  try {
    if (typeof localStorage !== 'undefined') {
      const probe = '__tpi_draft_probe__';
      localStorage.setItem(probe, '1');
      localStorage.removeItem(probe);
      return localStorage;
    }
  } catch {
    // Storage is disabled or full: the in-memory fallback keeps the session alive.
  }
  return new MemoryDraftStorage();
};

/**
 * Provider token of the draft storage, so the container receives it through DI
 * and tests can inject a deterministic in-memory store.
 */
export const DRAFT_STORAGE = new InjectionToken<DraftStorage>('DRAFT_STORAGE', {
  providedIn: 'root',
  factory: browserDraftStorage,
});

/**
 * Builds the storage key of an attempt draft.
 * @param attemptId attempt identifier
 * @returns the storage key
 */
export const draftKey = (attemptId: string): string => `practical-challenge:draft:${attemptId}`;

/**
 * Indicates whether a value is a well-formed workspace file.
 * @param value value to inspect
 * @returns whether the value is a workspace file
 */
export const isWorkspaceFile = (value: unknown): value is WorkspaceFileDto => {
  if (typeof value !== 'object' || value === null) {
    return false;
  }
  const candidate = value as Partial<WorkspaceFileDto>;
  return typeof candidate.path === 'string' && typeof candidate.content === 'string';
};

/**
 * Parses a persisted draft payload, discarding anything this build cannot read.
 * @param raw raw payload read from storage
 * @returns the parsed draft, or null when it is missing or invalid
 */
export const parseDraft = (raw: string | null): WorkspaceDraft | null => {
  if (!raw) {
    return null;
  }
  try {
    const parsed: unknown = JSON.parse(raw);
    if (typeof parsed !== 'object' || parsed === null) {
      return null;
    }
    const candidate = parsed as Partial<WorkspaceDraft>;
    if (
      candidate.version !== DRAFT_VERSION ||
      typeof candidate.attemptId !== 'string' ||
      !Array.isArray(candidate.files)
    ) {
      return null;
    }
    return {
      version: DRAFT_VERSION,
      attemptId: candidate.attemptId,
      baseCommitSha: typeof candidate.baseCommitSha === 'string' ? candidate.baseCommitSha : null,
      savedAt: typeof candidate.savedAt === 'string' ? candidate.savedAt : '',
      files: candidate.files.filter(isWorkspaceFile),
    };
  } catch {
    return null;
  }
};

/**
 * Reads the draft of an attempt.
 * @param storage draft storage
 * @param attemptId attempt identifier
 * @returns the stored draft, or null when there is none or it is invalid
 */
export const readDraft = (storage: DraftStorage, attemptId: string): WorkspaceDraft | null =>
  parseDraft(storage.getItem(draftKey(attemptId)));

/**
 * Persists the draft of an attempt, ignoring storage failures so a full or
 * disabled storage never breaks the resolution space.
 * @param storage draft storage
 * @param draft draft to persist
 */
export const writeDraft = (storage: DraftStorage, draft: WorkspaceDraft): void => {
  try {
    storage.setItem(draftKey(draft.attemptId), JSON.stringify(draft));
  } catch {
    // A failed write only costs the local cache; the editor keeps the content.
  }
};

/**
 * Removes the draft of an attempt.
 * @param storage draft storage
 * @param attemptId attempt identifier
 */
export const clearDraft = (storage: DraftStorage, attemptId: string): void => {
  try {
    storage.removeItem(draftKey(attemptId));
  } catch {
    // Nothing to recover from a failed removal.
  }
};

/**
 * Computes the per-file differences between the saved version and the working
 * copy.
 * @param saved files of the saved version
 * @param working files of the local working copy
 * @returns the differences, ordered by path
 */
export const diffFiles = (
  saved: readonly WorkspaceFileDto[],
  working: readonly WorkspaceFileDto[],
): WorkspaceFileDiff[] => {
  const savedByPath = new Map(saved.map((file): [string, string] => [file.path, file.content]));
  const workingByPath = new Map(working.map((file): [string, string] => [file.path, file.content]));
  const paths = new Set<string>([...savedByPath.keys(), ...workingByPath.keys()]);
  const diffs: WorkspaceFileDiff[] = [];
  for (const path of paths) {
    const inSaved = savedByPath.has(path);
    const inWorking = workingByPath.has(path);
    if (inSaved && inWorking) {
      if (savedByPath.get(path) !== workingByPath.get(path)) {
        diffs.push({ path, kind: 'modified' });
      }
    } else if (inWorking) {
      diffs.push({ path, kind: 'added' });
    } else {
      diffs.push({ path, kind: 'removed' });
    }
  }
  return diffs.sort((left, right) => left.path.localeCompare(right.path));
};

/**
 * Classifies a draft against the saved version.
 * @param draft stored draft, or null when there is none
 * @param saved files of the saved version
 * @returns whether the draft is absent, identical to the saved version, or different
 */
export const draftStatus = (
  draft: WorkspaceDraft | null,
  saved: readonly WorkspaceFileDto[],
): 'none' | 'identical' | 'different' => {
  if (!draft) {
    return 'none';
  }
  return diffFiles(saved, draft.files).length === 0 ? 'identical' : 'different';
};

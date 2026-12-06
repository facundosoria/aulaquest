import { TemplateSource } from './challenge-authoring.models';
import { WorkspaceFileDto } from './practical-challenges.models';
import { DraftStorage, isWorkspaceFile } from './workspace-draft.store';

/**
 * Version of the persisted authoring draft payload. Bumping it invalidates older
 * drafts instead of reading a shape this build cannot interpret.
 */
export const AUTHORING_DRAFT_VERSION = 2;

/**
 * Stable signature of the files a draft holds, used to tell whether a result computed from an
 * earlier draft (the refactoring preview) still describes the current one.
 * @param files files to summarize
 * @returns a deterministic string that changes when a path or its content changes
 */
export const draftFilesSignature = (files: readonly WorkspaceFileDto[]): string =>
  [...files]
    .sort((left, right) => left.path.localeCompare(right.path))
    .map(file => `${file.path}\u0000${file.content}`)
    .join('\u0001');

/**
 * Local, per-device draft of a challenge template the professor is authoring.
 * It is only a cache: the source of truth is always the template the backend
 * returns. The `originalPaths` are the paths the template had when it was
 * loaded. The `originalFiles` retain the corresponding content so recovery can
 * reject a draft when another author changed an existing server file.
 */
export interface AuthoringDraft {
  readonly version: number;
  readonly challengeId: string;
  readonly savedAt: string;
  readonly files: readonly WorkspaceFileDto[];
  readonly originalPaths: readonly string[];
  readonly originalFiles: readonly WorkspaceFileDto[];
  /**
   * Where the original files came from. `SNAPSHOT` marks a baseline that was
   * served from the base template while the repository was still being
   * created, so a later load can re-base the draft instead of discarding it.
   * Absent on drafts written before asynchronous provisioning.
   */
  readonly originalSource?: TemplateSource;
  /**
   * Paths the repository and the draft changed differently when the draft was
   * persisted. Restored on load so the professor always keeps the "review
   * these files" prompt; absent on drafts written before it was persisted.
   */
  readonly conflictPaths?: readonly string[];
}

/**
 * Builds the storage key of a challenge authoring draft.
 * @param challengeId challenge identifier
 * @returns the storage key
 */
export const authoringDraftKey = (challengeId: string): string =>
  `practical-challenge:authoring-draft:${challengeId}`;

/**
 * Parses a persisted authoring draft, discarding anything this build cannot
 * read.
 * @param raw raw payload read from storage
 * @returns the parsed draft, or null when it is missing or invalid
 */
export const parseAuthoringDraft = (raw: string | null): AuthoringDraft | null => {
  if (!raw) {
    return null;
  }
  try {
    const parsed: unknown = JSON.parse(raw);
    if (typeof parsed !== 'object' || parsed === null) {
      return null;
    }
    const candidate = parsed as Partial<AuthoringDraft>;
    if (
      candidate.version !== AUTHORING_DRAFT_VERSION ||
      typeof candidate.challengeId !== 'string' ||
      !Array.isArray(candidate.files) ||
      !Array.isArray(candidate.originalPaths) ||
      !Array.isArray(candidate.originalFiles)
    ) {
      return null;
    }
    return {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: candidate.challengeId,
      savedAt: typeof candidate.savedAt === 'string' ? candidate.savedAt : '',
      files: candidate.files.filter(isWorkspaceFile),
      originalPaths: candidate.originalPaths.filter(
        (path): path is string => typeof path === 'string',
      ),
      originalFiles: candidate.originalFiles.filter(isWorkspaceFile),
      ...(candidate.originalSource === 'SNAPSHOT' || candidate.originalSource === 'REPOSITORY'
        ? { originalSource: candidate.originalSource }
        : {}),
      ...(Array.isArray(candidate.conflictPaths)
        ? {
            conflictPaths: candidate.conflictPaths.filter(
              (path): path is string => typeof path === 'string',
            ),
          }
        : {}),
    };
  } catch {
    return null;
  }
};

/**
 * Reads the authoring draft of a challenge.
 * @param storage draft storage
 * @param challengeId challenge identifier
 * @returns the stored draft, or null when there is none or it is invalid
 */
export const readAuthoringDraft = (
  storage: DraftStorage,
  challengeId: string,
): AuthoringDraft | null => parseAuthoringDraft(storage.getItem(authoringDraftKey(challengeId)));

/**
 * Persists the authoring draft of a challenge, ignoring storage failures so a
 * full or disabled storage never breaks the editor.
 * @param storage draft storage
 * @param draft draft to persist
 */
export const writeAuthoringDraft = (storage: DraftStorage, draft: AuthoringDraft): void => {
  try {
    storage.setItem(authoringDraftKey(draft.challengeId), JSON.stringify(draft));
  } catch {
    // A failed write only costs the local cache; the editor keeps the content.
  }
};

/**
 * Removes the authoring draft of a challenge.
 * @param storage draft storage
 * @param challengeId challenge identifier
 */
export const clearAuthoringDraft = (storage: DraftStorage, challengeId: string): void => {
  try {
    storage.removeItem(authoringDraftKey(challengeId));
  } catch {
    // Nothing to recover from a failed removal.
  }
};

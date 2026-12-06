/** Where the text of a version of the base evaluator guide comes from. */
export type BaseGuideSource = 'PLATFORM' | 'ORGANIZATION' | 'REVERT';

/** `GET /llm/evaluator-base-guide` (and `/versions/{version}`): one version with its text. */
export interface BaseGuideVersion {
  readonly version: number;
  readonly text: string;
  readonly source: BaseGuideSource;
  readonly reason: string | null;
  /** Account that saved it; null for the version the platform ships. */
  readonly authorId: string | null;
  /** ISO-8601. */
  readonly createdAt: string;
  /** The version a `REVERT` copies. */
  readonly revertedFrom: number | null;
}

/** One row of the history (no text). */
export interface BaseGuideHistoryEntry {
  readonly version: number;
  readonly source: BaseGuideSource;
  readonly reason: string | null;
  readonly authorId: string | null;
  /** ISO-8601. */
  readonly createdAt: string;
  readonly revertedFrom: number | null;
  /** True when the version changes the rules no teacher can override. */
  readonly floorChanged: boolean;
  readonly current: boolean;
}

/** `GET /llm/evaluator-base-guide/history`, newest first. */
export interface BaseGuideHistory {
  readonly versions: readonly BaseGuideHistoryEntry[];
}

export type BaseGuideDiffLineType = 'SAME' | 'ADDED' | 'REMOVED';

export interface BaseGuideDiffLine {
  readonly type: BaseGuideDiffLineType;
  readonly text: string;
}

/** `GET /llm/evaluator-base-guide/diff?from=&to=`. */
export interface BaseGuideDiff {
  readonly from: number;
  readonly to: number;
  readonly floorChanged: boolean;
  readonly lines: readonly BaseGuideDiffLine[];
}

/** Body of `POST /llm/evaluator-base-guide/versions`. */
export interface SaveBaseGuide {
  readonly text: string;
  readonly reason: string;
  /** The version the editor had loaded (concurrency control). */
  readonly baseVersion: number;
  readonly confirmFloorChange?: boolean;
}

/** Body of `POST /llm/evaluator-base-guide/revert`. */
export interface RevertBaseGuide {
  readonly version: number;
  readonly reason: string;
  readonly baseVersion: number;
  readonly confirmFloorChange?: boolean;
}

/** Longest text the guide accepts. */
export const MAX_BASE_GUIDE_TEXT = 20000;

/** Longest reason of a change. */
export const MAX_BASE_GUIDE_REASON = 500;

/** 409: someone else saved a version since the editor loaded. */
export const BASE_GUIDE_VERSION_CONFLICT = 'LLM_BASE_GUIDE_VERSION_CONFLICT';

/** 409: the change alters the floor rules and was not confirmed. */
export const BASE_GUIDE_FLOOR_CONFIRMATION_REQUIRED = 'LLM_BASE_GUIDE_FLOOR_CONFIRMATION_REQUIRED';

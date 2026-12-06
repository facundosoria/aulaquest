import type { ImageRole } from '@tpi/core';

/**
 * The view of the "prepare my equipment" tutorial, shared by main and renderer. Plain data only:
 * serializable, with no URLs, tokens, stack descriptions or raw Docker output. Every reason and step
 * is a short stable code the UI maps to its own copy.
 */

/** The toolchains the tutorial may download. */
export type ToolchainFamily = 'java' | 'node' | 'csharp';

/** Why the tutorial cannot be offered right now. */
export type TutorialUnavailableReason = 'session' | 'restoring' | 'docker';

export interface TutorialReviewImage {
  readonly role: ImageRole;
  /** Which toolchain a `toolchain` image is, so two of them are not both "build tools". */
  readonly family?: ToolchainFamily;
  /** Estimated size; never zero for an image whose size is unknown. */
  readonly sizeBytes: number;
}

/** The informed-acceptance screen: what will be downloaded before the student says yes. */
export interface TutorialReviewPlan {
  readonly images: readonly TutorialReviewImage[];
  readonly totalBytes: number;
  /** Families the student asked for that the backend does not declare yet. */
  readonly omitted: readonly ToolchainFamily[];
  readonly includeNodeAndCsharp: boolean;
  /**
   * False when the backend does not declare Java: nothing replaces it, so the hello-world cannot run.
   * The platform and the other available toolchains can still be downloaded.
   */
  readonly javaAvailable: boolean;
}

/** What the tutorial achieved, told apart so the final screen never claims more than happened. */
export interface TutorialOutcomeSummary {
  /** The toolchains whose images were downloaded (the platform images are always in). */
  readonly families: readonly ToolchainFamily[];
  /** Families the student asked for that the backend does not declare. */
  readonly omitted: readonly ToolchainFamily[];
  /** False when Java was not declared: the hello-world could not run at all. */
  readonly javaAvailable: boolean;
  /** The sample's tests ran here and passed (a TEST run with exit code 0). */
  readonly testsVerified: boolean;
}

export type TutorialPreparingStep = 'workspace' | 'sample' | 'dependencies' | 'editor';

export type TutorialView =
  | { readonly kind: 'idle' }
  | { readonly kind: 'unavailable'; readonly reason: TutorialUnavailableReason }
  | { readonly kind: 'review'; readonly plan: TutorialReviewPlan }
  | {
      readonly kind: 'downloading';
      readonly done: number;
      readonly total: number;
      readonly current?: ImageRole;
      readonly cancelling: boolean;
    }
  | { readonly kind: 'preparing'; readonly step: TutorialPreparingStep }
  /** The IDE is open; the UI shows the banner, the guide and the checklist. */
  | { readonly kind: 'editor'; readonly testsPassed: boolean }
  | { readonly kind: 'cleaning' }
  /** Images ready, and the tutorial's containers, network and volumes are gone. */
  | ({ readonly kind: 'finished' } & TutorialOutcomeSummary)
  /**
   * The closing or the cleanup failed: something of the tutorial may still be on the computer. `summary`
   * is what the run achieved, when it got that far; the UI never says "ready" for this state.
   */
  | { readonly kind: 'cleanup-pending'; readonly summary?: TutorialOutcomeSummary }
  /** `reason` is a short stable code; `retry` says whether the UI may offer trying again. */
  | { readonly kind: 'failed'; readonly reason: string; readonly retry: boolean };

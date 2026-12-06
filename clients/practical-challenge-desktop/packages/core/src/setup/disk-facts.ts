/**
 * The numbers of a disk-full failure, so the student-facing `FREE_DISK` message can say how much is
 * needed, how much there is and on which disk. Optional: a failure that could not be measured keeps
 * the generic (still actionable) sentence.
 *
 * Never carries Docker output, a registry URL or a personal path beyond the disk the app already
 * measured for the checks.
 */
export interface SetupDiskFacts {
  /** Bytes the setup still needs (missing images plus headroom), when it could compute them. */
  readonly requiredBytes?: number;
  /** Free bytes on the scarcest volume that holds the images, when it could be measured. */
  readonly freeBytes?: number;
  /** The drive (`C:`) or mount point of that volume. */
  readonly path?: string;
}

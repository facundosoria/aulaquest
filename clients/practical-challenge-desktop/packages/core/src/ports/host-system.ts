import type { Wsl2Status } from '../requirements';

export type HostOs = 'windows' | 'macos' | 'linux';

/** WSL2 verdict plus the raw cause when it is unusable (shown to the student). */
export interface Wsl2Report {
  readonly status: Wsl2Status;
  readonly detail?: string;
}

/**
 * Host facts needed by requirement checks and port allocation.
 *
 * Serves: DSK-002 (requirement checks), DSK-005 (predefined host ports), RUN-006.
 */
export interface HostSystemPort {
  os(): HostOs;
  totalRamBytes(): Promise<number>;
  /** Free bytes on the volume that will hold the workspace and images. */
  freeDiskBytes(path?: string): Promise<number>;
  /**
   * The path or drive `freeDiskBytes()` measures by default, for the checks report. Optional so
   * existing test doubles keep working: without it the report just omits the location.
   */
  diskPath?(): string;
  /** `not-applicable` on non-Windows hosts; `broken` when WSL2 exists but its VM cannot start. */
  wsl2Status(): Promise<Wsl2Report>;
  /**
   * Finds a free TCP port on loopback, preferring `preferred`. Rejects with
   * `PortError('conflict')` when none is available.
   */
  findFreePort(preferred?: number): Promise<number>;
}

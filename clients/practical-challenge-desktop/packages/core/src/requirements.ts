/** Requirement checks run before pairing (DSK-002). Pure logic: facts are gathered by `HostSystemPort`. */

import type { HostOs } from './ports/host-system';
import { m } from './messages/index';
import { MIN_ENGINE_MEMORY_BYTES, RECOMMENDED_ENGINE_MEMORY_BYTES } from './wsl-standard';

export const GIB = 1024 ** 3;

export type RequirementCheckId =
  | 'app-build'
  | 'docker-access'
  | 'docker-running'
  | 'docker-version'
  | 'engine-os-type'
  | 'engine-memory'
  | 'engine-supported'
  | 'wsl2'
  | 'ram'
  | 'disk'
  | 'connectivity'
  // Container flavour only (see `container-checks.ts`).
  | 'display'
  | 'network-mode'
  | 'data-volume'
  // MicroVM runtime checks (DSK-036).
  | 'vm-accelerator'
  | 'vm-engine';

/**
 * `skipped` means the check could not run because a prerequisite check failed. `not-applicable`
 * means the check does not apply to this run (a host check inside the container flavour): it never
 * fails the gate and always says why in `detail`. `warn` is a passed check with advice: it never
 * closes the gate (a machine with enough room for what it must download keeps working even below
 * the recommended free space).
 */
export type RequirementStatus = 'pass' | 'warn' | 'fail' | 'skipped' | 'not-applicable';

export interface RequirementCheck {
  readonly id: RequirementCheckId;
  readonly status: RequirementStatus;
  /** Present when `status` is `fail`: what the student must do (DSK-002). */
  readonly remediation?: string;
  /** Observed value or raw cause, shown next to the check (for example `27.1.0` or `4.0 GB`). */
  readonly detail?: string;
}

/** Minimum host capabilities. Defaults match DSK-002; every value is overridable. */
export interface RequirementThresholds {
  readonly minRamBytes: number;
  /**
   * Recommended free space: below it the check only WARNS. It used to be the hard minimum; a machine
   * that already has what it needs no longer blocks for being under it (option A, audit 2026-11-10).
   */
  readonly minFreeDiskBytes: number;
  /** Hard floor of the disk check: below it the setup cannot work even with every image present. */
  readonly minHostFreeDiskBytes: number;
  /** Room kept on top of the missing images: layers are unpacked and the workspace needs space too. */
  readonly diskHeadroomBytes: number;
  readonly minDockerMajor: number;
  /**
   * Memory the container engine must expose (decision D3): below it the app cannot start the
   * assessment and `engine-memory` fails. The same floor for every engine.
   */
  readonly minEngineMemoryBytes: number;
  /**
   * Recommended engine memory: between the floor and this value `engine-memory` only WARNS (the
   * assessment works, maybe slower). A value under the floor is read as the floor.
   */
  readonly recommendedEngineMemoryBytes: number;
}

/**
 * First Docker Engine major whose bridge driver has `com.docker.network.bridge.inhibit_ipv4`
 * (included in 20.10.0, moby/libnetwork#2317). The session networks need it so that containers on
 * them have no address in the Docker host (IDE-009). The floor below stays well above it; the app
 * also reads every network back after creating it and refuses one without the option.
 */
export const HOST_ISOLATION_MIN_DOCKER_MAJOR = 20;

export const DEFAULT_THRESHOLDS: RequirementThresholds = {
  minRamBytes: 8 * GIB,
  // Recommended (warn below it), not the hard minimum: see `evaluateDisk`.
  minFreeDiskBytes: 15 * GIB,
  // The floor the audit measured for a pull plus a workspace (4-5 GiB): below it, setup cannot work.
  minHostFreeDiskBytes: 4 * GIB,
  // Unpacking layers and the workspace on top of the downloaded images.
  diskHeadroomBytes: 2 * GIB,
  minDockerMajor: 24,
  minEngineMemoryBytes: MIN_ENGINE_MEMORY_BYTES,
  recommendedEngineMemoryBytes: RECOMMENDED_ENGINE_MEMORY_BYTES,
};

/** `broken`: WSL2 is installed but its virtual machine fails to start. */
export type Wsl2Status = 'ok' | 'missing' | 'broken' | 'not-applicable';

/** Facts about the host, collected by adapters and evaluated here without side effects. */
export interface HostFacts {
  readonly totalRamBytes: number;
  readonly freeDiskBytes: number;
  /**
   * Bytes the images still missing need, defaults included (computed before the check). 0 or absent
   * means every image is present: no pull room is demanded beyond the floor.
   */
  readonly missingImageBytes?: number;
  /** The drive or path the reading belongs to, for the remediation. Never a personal value. */
  readonly diskPath?: string;
  readonly dockerRunning: boolean;
  /**
   * The Docker CLI was refused the daemon socket (Linux, user outside the `docker` group). The
   * daemon may well be running: its state is unknown, not stopped (DSK-031).
   */
  readonly dockerPermissionDenied?: boolean;
  /** The host system: it picks the remediation of a refused Docker daemon (DSK-031). */
  readonly os?: HostOs;
  /** Docker Engine version string such as `24.0.7`; absent when the daemon is unreachable. */
  readonly dockerVersion?: string;
  readonly wsl2: Wsl2Status;
  /** Raw cause reported by the host when `wsl2` is `broken`. */
  readonly wsl2Detail?: string;
}

/** Extracts the major number from a Docker version like `24.0.7` or `v27.1.0-rc1`. */
export function parseDockerMajor(version: string): number | undefined {
  const match = /^v?(\d+)(?:\.|$)/.exec(version.trim());
  const major = match?.[1];
  return major === undefined ? undefined : Number(major);
}

const gib = (bytes: number): string => (bytes / GIB).toFixed(1);

/**
 * What the student must do when their user may not use the Docker daemon socket (DSK-031), on
 * Linux. The app only says it: it never runs the command itself.
 */
export const DOCKER_PERMISSION_REMEDIATION = (): string =>
  m('requirements.tu-usuario-no-puede-usar');

/** The same fix on Windows: Docker Desktop only lets members of the local `docker-users` group in. */
const DOCKER_PERMISSION_REMEDIATION_WINDOWS = (): string =>
  m('requirements.tu-usuario-no-puede-usar-2');

const DOCKER_PERMISSION_REMEDIATION_OTHER = (): string =>
  m('requirements.tu-usuario-no-puede-usar-3');

/**
 * The remediation of a refused Docker daemon for the host system (DSK-031). Used by the requirement
 * checks and by a setup that lost access midway. Unknown systems get the generic text.
 */
export function dockerPermissionRemediation(os: HostOs | undefined): string {
  switch (os) {
    case 'linux':
      return DOCKER_PERMISSION_REMEDIATION();
    case 'windows':
      return DOCKER_PERMISSION_REMEDIATION_WINDOWS();
    default:
      return DOCKER_PERMISSION_REMEDIATION_OTHER();
  }
}

/** Detail of an engine check that could not run because the Docker socket was refused. */
export const SKIPPED_FOR_DOCKER_PERMISSION = (): string =>
  m('requirements.no-se-reviso-porque-este');

const SKIPPED_FOR_DOCKER_STOPPED = (): string => m('requirements.no-se-reviso-porque-docker');

/** Whether the user may use the Docker daemon (DSK-031). Known only when the daemon answered or refused. */
function evaluateDockerAccess(facts: HostFacts): RequirementCheck {
  if (facts.dockerPermissionDenied === true) {
    return {
      id: 'docker-access',
      status: 'fail',
      remediation: dockerPermissionRemediation(facts.os),
    };
  }
  return facts.dockerRunning
    ? { id: 'docker-access', status: 'pass' }
    : { id: 'docker-access', status: 'skipped', detail: SKIPPED_FOR_DOCKER_STOPPED() };
}

/**
 * Evaluates host facts against thresholds (DSK-002). Never throws: unknown or unparseable
 * values fail the related check with a remediation message.
 */
export function evaluateThresholds(
  facts: HostFacts,
  overrides: Partial<RequirementThresholds> = {},
): RequirementCheck[] {
  const t: RequirementThresholds = { ...DEFAULT_THRESHOLDS, ...overrides };
  const checks: RequirementCheck[] = [evaluateDockerAccess(facts)];

  if (facts.dockerPermissionDenied === true) {
    // The daemon was not reached, so it is not reported as stopped (DSK-031).
    checks.push(
      { id: 'docker-running', status: 'skipped', detail: SKIPPED_FOR_DOCKER_PERMISSION() },
      { id: 'docker-version', status: 'skipped', detail: SKIPPED_FOR_DOCKER_PERMISSION() },
    );
  } else {
    checks.push(...evaluateDocker(facts, t));
  }

  checks.push(evaluateWsl2(facts));

  checks.push(
    facts.totalRamBytes >= t.minRamBytes
      ? { id: 'ram', status: 'pass', detail: `${gib(facts.totalRamBytes)} GB` }
      : {
          id: 'ram',
          status: 'fail',
          detail: `${gib(facts.totalRamBytes)} GB`,
          remediation: m('requirements.hace-falta-al-menos-minrambytes', {
            minRamBytes: gib(t.minRamBytes),
            totalRamBytes: gib(facts.totalRamBytes),
          }),
        },
  );

  checks.push(evaluateDisk(facts, t));

  return checks;
}

/**
 * Disk check of option A (audit 2026-11-10):
 *
 * - BLOCKS below `max(floor, missing images + headroom)`: there is not room for what this machine
 *   still has to download.
 * - WARNS below the recommended 15 GiB when there is room for the work: warning never closes the gate.
 * - PASSES at or above the recommended size.
 *
 * `missingImageBytes` is 0 when every image is present, so an offline machine with everything
 * downloaded only needs the floor (or the recommended size, but that is advice, not a block).
 */
function evaluateDisk(facts: HostFacts, t: RequirementThresholds): RequirementCheck {
  const missing = facts.missingImageBytes ?? 0;
  const requiredBytes =
    missing > 0
      ? Math.max(t.minHostFreeDiskBytes, missing + t.diskHeadroomBytes)
      : t.minHostFreeDiskBytes;
  const detail = m('requirements.gb-libres', { gb: gib(facts.freeDiskBytes) });
  if (facts.freeDiskBytes < requiredBytes) {
    return {
      id: 'disk',
      status: 'fail',
      detail,
      remediation:
        facts.diskPath === undefined
          ? m('requirements.no-hay-espacio-para-preparar', {
              requiredGb: gib(requiredBytes),
              freeGb: gib(facts.freeDiskBytes),
            })
          : m('requirements.no-hay-espacio-para-preparar-en', {
              requiredGb: gib(requiredBytes),
              freeGb: gib(facts.freeDiskBytes),
              path: facts.diskPath,
            }),
    };
  }
  if (facts.freeDiskBytes < t.minFreeDiskBytes) {
    return {
      id: 'disk',
      status: 'warn',
      detail,
      remediation: m('requirements.poco-espacio-libre', {
        freeGb: gib(facts.freeDiskBytes),
        minFreeDiskBytes: gib(t.minFreeDiskBytes),
      }),
    };
  }
  return { id: 'disk', status: 'pass', detail };
}

function evaluateDocker(facts: HostFacts, t: RequirementThresholds): RequirementCheck[] {
  const running: RequirementCheck = facts.dockerRunning
    ? { id: 'docker-running', status: 'pass' }
    : {
        id: 'docker-running',
        status: 'fail',
        remediation: m('requirements.docker-no-esta-disponible-instala'),
      };

  const major =
    facts.dockerVersion === undefined ? undefined : parseDockerMajor(facts.dockerVersion);
  const version: RequirementCheck =
    major !== undefined && major >= t.minDockerMajor
      ? {
          id: 'docker-version',
          status: 'pass',
          detail: m('requirements.motor-version', { version: facts.dockerVersion ?? '' }),
        }
      : {
          id: 'docker-version',
          status: 'fail',
          remediation: m('requirements.hace-falta-docker-engine-mindockermajor', {
            minDockerMajor: t.minDockerMajor,
            version: facts.dockerVersion ?? m('requirements.unknown-version'),
          }),
        };
  return [running, version];
}

function evaluateWsl2(facts: HostFacts): RequirementCheck {
  switch (facts.wsl2) {
    case 'missing':
      return {
        id: 'wsl2',
        status: 'fail',
        remediation: m('requirements.en-windows-hace-falta-wsl'),
      };
    case 'broken':
      return {
        id: 'wsl2',
        status: 'fail',
        ...(facts.wsl2Detail === undefined ? {} : { detail: facts.wsl2Detail }),
        remediation: m('requirements.wsl-2-esta-instalado-pero'),
      };
    case 'ok':
    case 'not-applicable':
      return { id: 'wsl2', status: 'pass' };
  }
}

/**
 * True only when every check passed or does not apply to this run (a skipped check never counts as
 * passed).
 */
export function allRequirementsPassed(checks: readonly RequirementCheck[]): boolean {
  return checks.every(
    (check) =>
      check.status === 'pass' || check.status === 'warn' || check.status === 'not-applicable',
  );
}

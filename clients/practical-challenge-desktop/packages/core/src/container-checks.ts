/**
 * Requirement checks of the container flavour (the app running inside a Linux container on Docker
 * Desktop, shown through WSLg; see `docs/container-mode.md`). Pure logic: the facts come from a
 * `ContainerRuntimeProbe` the desktop app implements.
 *
 * Inside the container the host checks do not apply as they are: there is no `wsl.exe`, and the RAM
 * and disk the container sees are the Docker VM's. They are reported as `not-applicable` (with the
 * reason) and replaced by what the container CAN see: the engine's OS type and memory, the free space
 * of the Docker data disk, the display, the network mode and the data volume.
 *
 * The engine classifier (`engine-compat.ts`) reads the same `docker info` facts, but it classifies
 * the engine by the Docker context and endpoint of the CLI the app runs, which inside the container
 * describe the mounted socket, not the student's engine. So `engine-supported` is `not-applicable`
 * here, and the OS type and memory checks share their ids with the host flavour.
 */

import { ENGINE_MEMORY_REPORTING_MARGIN } from './engine-compat';
import { GIB, type RequirementCheck } from './requirements';
import { m } from './messages/index';

/** What the engine reports about itself (`docker info` OSType and MemTotal). */
export interface EngineResources {
  readonly osType: string;
  readonly memTotalBytes: number;
}

export interface DisplayReport {
  /** `missing`: no display configured (`DISPLAY` unset, no X socket); `unreachable`: it does not answer. */
  readonly status: 'ok' | 'missing' | 'unreachable';
  readonly detail?: string;
  /** The display is a TCP one (`host:N`, such as XQuartz on macOS), not a local X socket. */
  readonly network?: boolean;
}

export interface DataVolumeReport {
  /** The user data directory is its own mount (a Docker volume), not the container's writable layer. */
  readonly mounted: boolean;
  readonly writable: boolean;
  readonly detail?: string;
}

/** The facts the container flavour checks, gathered by the desktop app. */
export interface ContainerRuntimeProbe {
  engineResources(): Promise<EngineResources>;
  display(): Promise<DisplayReport>;
  /** `HostConfig.NetworkMode` of the app's own container (`host`, `bridge`, ...); `undefined` if unknown. */
  networkMode(): Promise<string | undefined>;
  dataVolume(): Promise<DataVolumeReport>;
  /** Free bytes of the Docker data disk (the disk the data volume, the images and the workspaces live on). */
  dataFreeBytes(): Promise<number>;
  /**
   * The path `dataFreeBytes` measures (the user data mount). Shown to the student: Docker keeps images
   * and volumes in its own data root, which can be on another disk than a bind-mounted data directory.
   */
  readonly dataPath?: string;
}

const gib = (bytes: number): string => (bytes / GIB).toFixed(1);

/**
 * The text the container entrypoint prints to stderr and `docs/run-command-contract.md` documents for
 * the course web page, which matches these exact words: English by contract, never translated.
 */
export const DISPLAY_REMEDIATION =
  'The app cannot reach the Windows display (WSLg). In PowerShell run "wsl --update", then "wsl --shutdown", restart Docker Desktop and run the docker command again. WSLg needs Windows 10 21H2 or newer, or Windows 11, and the docker command must include the WSLg options (-e DISPLAY=:0 and the /run/desktop/mnt/host/wslg mounts).';

/** Same text as the entrypoint's network display branch (`docker/desktop/entrypoint.sh`; a test keeps them equal). */
export const DISPLAY_REMEDIATION_NETWORK =
  'The app cannot reach the X server at the display it was given. On macOS install XQuartz, open XQuartz > Settings > Security and enable "Allow connections from network clients", restart XQuartz, run "xhost +localhost" in a Terminal, then run the docker command again.';
/** What the requirement check shows the student for a network display (the same advice, in Spanish). */
export const DISPLAY_REMEDIATION_NETWORK_ES = (): string =>
  m('containerChecks.la-app-no-puede-llegar');
/** What the requirement check shows the student in the app (the same advice, in Spanish). */
export const DISPLAY_REMEDIATION_ES = (): string => m('containerChecks.la-app-no-puede-llegar-2');

export function evaluateEngineOs(osType: string | undefined): RequirementCheck {
  if (osType === 'linux') {
    return { id: 'engine-os-type', status: 'pass', detail: m('engineCompat.contenedores-linux') };
  }
  return {
    id: 'engine-os-type',
    status: 'fail',
    detail: osType ?? m('engineCompat.desconocido'),
    remediation: m('containerChecks.docker-desktop-tiene-que-usar'),
  };
}

/**
 * The memory of the Docker VM (decision D3 of the dynamic WSL memory plan). Only a VM too small to
 * start the assessment fails; a smaller one than recommended only warns, so nobody is kept out while
 * the app can start. Both thresholds are configured sizes, compared against `MemTotal` with the
 * reporting margin.
 */
export function evaluateEngineMemory(
  memTotalBytes: number | undefined,
  minBytes: number,
  recommendedBytes: number,
): RequirementCheck {
  if (memTotalBytes === undefined) {
    return {
      id: 'engine-memory',
      status: 'fail',
      remediation: m('containerChecks.la-app-no-pudo-leer'),
    };
  }
  const detail = `${gib(memTotalBytes)} GB`;
  const recommended = Math.max(recommendedBytes, minBytes);
  if (memTotalBytes >= recommended * ENGINE_MEMORY_REPORTING_MARGIN) {
    return { id: 'engine-memory', status: 'pass', detail };
  }
  if (memTotalBytes >= minBytes * ENGINE_MEMORY_REPORTING_MARGIN) {
    return {
      id: 'engine-memory',
      status: 'warn',
      detail,
      remediation: m('containerChecks.docker-tiene-memtotalbytes-gb-podes-seguir', {
        memTotalBytes: gib(memTotalBytes),
        recommendedGb: String(Math.round(recommended / GIB)),
      }),
    };
  }
  return {
    id: 'engine-memory',
    status: 'fail',
    detail,
    remediation: m('containerChecks.docker-tiene-memtotalbytes-gb-de', {
      memTotalBytes: gib(memTotalBytes),
      minBytes: gib(minBytes),
      recommendedGb: String(Math.round(recommended / GIB)),
    }),
  };
}

/** How the app shows its UI: through WSLg (a Windows window) or through the student's browser. */
export type ContainerUi = 'wslg' | 'web';

/**
 * In browser mode the app starts with no display (headless Electron), so the display requirement
 * does not apply and the probe's answer is ignored.
 */
export function evaluateDisplay(
  report: DisplayReport | undefined,
  ui: ContainerUi = 'wslg',
): RequirementCheck {
  if (ui === 'web') {
    return { id: 'display', status: 'not-applicable', detail: NOT_APPLICABLE_IN_CONTAINER.display };
  }
  if (report?.status === 'ok') {
    return {
      id: 'display',
      status: 'pass',
      ...(report.detail === undefined ? {} : { detail: report.detail }),
    };
  }
  return {
    id: 'display',
    status: 'fail',
    ...(report?.detail === undefined ? {} : { detail: report.detail }),
    remediation:
      report?.network === true ? DISPLAY_REMEDIATION_NETWORK_ES() : DISPLAY_REMEDIATION_ES(),
  };
}

export function evaluateNetworkMode(
  mode: string | undefined,
  accepted: readonly string[],
): RequirementCheck {
  if (mode !== undefined && accepted.includes(mode)) {
    return { id: 'network-mode', status: 'pass', detail: mode };
  }
  return {
    id: 'network-mode',
    status: 'fail',
    detail: mode ?? m('engineCompat.desconocido'),
    remediation: m('containerChecks.el-contenedor-de-la-app'),
  };
}

export function evaluateDataVolume(report: DataVolumeReport | undefined): RequirementCheck {
  if (report === undefined) {
    return {
      id: 'data-volume',
      status: 'fail',
      remediation: m('containerChecks.la-app-no-pudo-revisar'),
    };
  }
  const detail = report.detail === undefined ? {} : { detail: report.detail };
  if (!report.mounted) {
    return {
      id: 'data-volume',
      status: 'fail',
      ...detail,
      remediation: m('containerChecks.la-app-necesita-un-volumen'),
    };
  }
  if (!report.writable) {
    return {
      id: 'data-volume',
      status: 'fail',
      ...detail,
      remediation: m('containerChecks.la-app-no-puede-escribir'),
    };
  }
  return { id: 'data-volume', status: 'pass', ...detail };
}

/** Why each host check does not apply inside the container. */
export const NOT_APPLICABLE_IN_CONTAINER = {
  get wsl2() {
    return m('containerChecks.no-se-revisa-dentro-del');
  },
  get engineSupported() {
    return m('containerChecks.la-clasificacion-del-motor-no');
  },
  get display() {
    return m('containerChecks.no-hace-falta-en-modo');
  },
  get ram() {
    return m('containerChecks.el-contenedor-no-ve-la');
  },
} as const;

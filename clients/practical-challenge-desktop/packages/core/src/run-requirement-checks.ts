import {
  NOT_APPLICABLE_IN_CONTAINER,
  evaluateDataVolume,
  evaluateDisplay,
  evaluateEngineMemory,
  evaluateEngineOs,
  evaluateNetworkMode,
  type ContainerRuntimeProbe,
  type ContainerUi,
} from './container-checks';
import {
  classifyEngine,
  evaluateEngineCompat,
  type EngineClassification,
  type EngineInfo,
} from './engine-compat';
import { PortError } from './errors';
import type { BackendConnectivityPort } from './ports/connectivity';
import type { ContainerEngineProbe, EngineVersion } from './ports/container-engine';
import type { HostOs, HostSystemPort, Wsl2Report } from './ports/host-system';
import {
  DEFAULT_THRESHOLDS,
  GIB,
  SKIPPED_FOR_DOCKER_PERMISSION,
  allRequirementsPassed,
  evaluateThresholds,
  type HostFacts,
  type RequirementCheck,
  type RequirementCheckId,
  type RequirementThresholds,
} from './requirements';
import { IMAGE_DISK_HEADROOM_BYTES } from './setup/image-provisioner';
import { estimatedImagesBytes } from './image-sizes';
import { m } from './messages/index';

/** One image the preflight knows about before the setup runs (today, the platform images of the lock). */
export interface PlatformImageRequirement {
  readonly reference: string;
  /** Its role in the setup; used to estimate a size when the lock does not carry one. */
  readonly role?: string;
  /** Uncompressed size when known (the build's lockfile). */
  readonly sizeBytes?: number;
}

export interface RunRequirementChecksDeps {
  readonly host: HostSystemPort;
  readonly engine: ContainerEngineProbe;
  readonly connectivity: BackendConnectivityPort;
  /** Overrides for the DSK-002 defaults (RAM 8 GB, engine 5 GB, free disk 15 GB, Docker Engine >= 24). */
  readonly thresholds?: Partial<RequirementThresholds>;
  /**
   * The platform images known at startup (the bundled lock): the report says which ones are missing
   * and how many bytes they still need. The stack's images are only known once the challenge arrives,
   * so their pull is checked in the setup step.
   */
  readonly platformImages?: readonly PlatformImageRequirement[];
  /**
   * The app runs in the container flavour: the host checks are replaced by the container ones
   * (`container-checks.ts`). `networkModes` are the network modes of the app's own container that
   * the app works with.
   */
  readonly container?: {
    readonly probe: ContainerRuntimeProbe;
    readonly networkModes: readonly string[];
    /** Browser mode has no display to probe; defaults to `wslg`. */
    readonly ui?: ContainerUi;
  };
}

/** Facts reported to the backend (DSK-010) and shown next to the checks. */
export interface SystemReport {
  readonly os: HostOs;
  readonly runtime?: 'docker' | 'vm';
  readonly dockerVersion?: string;
  readonly vmEngineVersion?: string;
  readonly hypervisor?: string;
  readonly totalRamBytes?: number;
  /** The scarcest reading: the same value the threshold uses. */
  readonly freeDiskBytes?: number;
  /** Free space on the host volume (the workspace's), with the drive or path it belongs to. */
  readonly hostFreeBytes?: number;
  readonly hostPath?: string;
  /** Free space of the engine's data root, only when the host can measure it. */
  readonly dockerFreeBytes?: number;
  readonly dockerPath?: string;
  /**
   * `measured` when `dockerFreeBytes` is a real reading; `not-measured` when the engine keeps its
   * data inside a VM (Docker Desktop on Windows/macOS) or the reading failed. Never faked.
   */
  readonly dockerDiskStatus?: 'measured' | 'not-measured';
  /** Bytes the known missing images still need, including the pull headroom; 0 when all are present. */
  readonly requiredBytes?: number;
  /** Platform images the engine confirmed missing at startup. */
  readonly missingImages?: readonly string[];
  /** Detected engine flavour and tier (diagnostics and the checks screen only, never reported). */
  readonly engine?: EngineClassification;
}

export interface RequirementsReport {
  readonly checks: readonly RequirementCheck[];
  readonly passed: boolean;
  readonly system: SystemReport;
}

interface DiskReading {
  readonly label: string;
  readonly freeBytes: number;
  /** The drive or path the reading belongs to, when the adapter can name it. */
  readonly path?: string;
  /** True for the engine's data root: the report exposes it as the Docker reading. */
  readonly docker?: boolean;
}

/**
 * The daemon answered `ping` but then did not answer `docker info` in time: it is still starting. That is
 * not a verdict on the engine, so it is `skipped` (not `fail`); `skipped` never counts as passed, so the
 * gate stays closed until the checks are run again.
 */
function stillStarting(id: RequirementCheckId): RequirementCheck {
  return {
    id,
    status: 'skipped',
    detail: m('runRequirementChecks.docker-todavia-esta-iniciando'),
    remediation: m('runRequirementChecks.docker-todavia-esta-iniciando-y'),
  };
}

/** Runs a port call and turns any rejection into `undefined`: checks must never crash the app. */
async function attempt<T>(call: () => Promise<T>): Promise<T | undefined> {
  try {
    return await call();
  } catch {
    return undefined;
  }
}

/**
 * Whether the daemon answers and its version. `version` runs alongside `ping`: when the daemon does
 * not answer it tells why (a user refused the daemon socket, DSK-031, is not a stopped daemon), and
 * running both at once keeps a hung daemon to one CLI timeout instead of two (R3-002).
 */
async function probeEngine(
  engine: ContainerEngineProbe,
): Promise<{ running: boolean; version?: EngineVersion; permissionDenied: boolean }> {
  const pinged = attempt(() => engine.ping());
  // Started from a promise so that a synchronous throw is an answer too, never a crash.
  const versioned = Promise.resolve()
    .then(() => engine.version())
    .then(
      (version) => ({ version }),
      (error: unknown) => ({ error }),
    );
  const [up, answer] = await Promise.all([pinged, versioned]);
  if (up === true) {
    return {
      running: true,
      ...('version' in answer ? { version: answer.version } : {}),
      permissionDenied: false,
    };
  }
  return {
    running: false,
    permissionDenied:
      'error' in answer && answer.error instanceof PortError && answer.error.code === 'permission',
  };
}

const gib = (bytes: number): string => (bytes / GIB).toFixed(1);

function unreadable(id: RequirementCheckId, what: string): RequirementCheck {
  return {
    id,
    status: 'fail',
    remediation: m('runRequirementChecks.la-app-no-pudo-leer', { what: what }),
  };
}

/**
 * Gathers host, engine and backend facts and evaluates them (DSK-002). Never throws. When the
 * Docker daemon is not reachable, checks that need the engine are `skipped` and the engine is only
 * asked why (a refused socket, DSK-031); host-only checks still run so the student sees every
 * problem at once.
 */
export async function runRequirementChecks(
  deps: RunRequirementChecksDeps,
): Promise<RequirementsReport> {
  if (deps.container !== undefined) return runContainerChecks(deps, deps.container);
  const { host, engine, connectivity, thresholds } = deps;
  const os = host.os();

  const [probed, ramBytes, workspaceFree, wsl2, backend] = await Promise.all([
    probeEngine(engine),
    attempt(() => host.totalRamBytes()),
    attempt(() => host.freeDiskBytes()),
    attempt(() => host.wsl2Status()),
    attempt(() => connectivity.check()),
  ]);
  const dockerRunning = probed.running;
  const dockerVersion = probed.version?.engineVersion;

  let engineInfo: EngineInfo | undefined;
  let engineInfoFailed = false;
  let engineInfoTimedOut = false;
  const hostPath = await attempt(() => Promise.resolve(host.diskPath?.()));
  const disks: DiskReading[] = [];
  if (workspaceFree !== undefined) {
    disks.push({
      label: m('runRequirementChecks.volumen-del-espacio-de-trabajo'),
      freeBytes: workspaceFree,
      ...(hostPath === undefined ? {} : { path: hostPath }),
    });
  }
  let dockerReading: DiskReading | undefined;
  if (dockerRunning) {
    if (engine.info !== undefined) {
      try {
        engineInfo = await engine.info();
      } catch (error) {
        engineInfoFailed = true;
        engineInfoTimedOut = error instanceof PortError && error.code === 'timeout';
      }
    }
    const root = await attempt(() => engine.dataRoot());
    if (root !== undefined) {
      const rootFree = await attempt(() => host.freeDiskBytes(root));
      if (rootFree !== undefined) {
        dockerReading = {
          label: m('runRequirementChecks.datos-de-docker'),
          freeBytes: rootFree,
          path: root,
          docker: true,
        };
        disks.push(dockerReading);
      }
    }
  }

  // Only the platform images are known before the challenge arrives. A failed presence read is
  // "unknown", never "missing": the report says what it measured and nothing more.
  let missingImages: readonly string[] | undefined;
  let missingImageBytes: number | undefined;
  let requiredBytes: number | undefined;
  if (dockerRunning && deps.platformImages !== undefined && engine.hasImage !== undefined) {
    const hasImage = engine.hasImage.bind(engine);
    const present = await Promise.all(
      deps.platformImages.map((image) => attempt(() => hasImage(image.reference))),
    );
    const missing = deps.platformImages.filter((_, index) => present[index] === false);
    missingImages = missing.map((image) => image.reference);
    missingImageBytes = estimatedImagesBytes(missing);
    requiredBytes = missing.length === 0 ? 0 : missingImageBytes + IMAGE_DISK_HEADROOM_BYTES;
  }

  const scarcest = disks.reduce<DiskReading | undefined>(
    (min, disk) => (min === undefined || disk.freeBytes < min.freeBytes ? disk : min),
    undefined,
  );

  const wsl2Report: Wsl2Report = wsl2 ?? { status: os === 'windows' ? 'broken' : 'not-applicable' };
  const facts: HostFacts = {
    totalRamBytes: ramBytes ?? 0,
    freeDiskBytes: scarcest?.freeBytes ?? 0,
    ...(missingImageBytes === undefined ? {} : { missingImageBytes }),
    ...(scarcest?.path === undefined ? {} : { diskPath: scarcest.path }),
    dockerRunning,
    os,
    ...(probed.permissionDenied ? { dockerPermissionDenied: true } : {}),
    ...(dockerVersion === undefined ? {} : { dockerVersion }),
    wsl2: wsl2Report.status,
    ...(wsl2Report.detail === undefined ? {} : { wsl2Detail: wsl2Report.detail }),
  };

  const evaluated = new Map(evaluateThresholds(facts, thresholds).map((c) => [c.id, c] as const));
  const pick = (id: RequirementCheckId): RequirementCheck => {
    const check = evaluated.get(id);
    if (check === undefined) {
      throw new Error(`evaluateThresholds did not produce ${id}`);
    }
    return check;
  };

  /** Empty when the probe cannot describe the engine at all (no `info()`): nothing to judge. */
  function engineCompatChecks(): RequirementCheck[] {
    const ids = ['engine-os-type', 'engine-memory', 'engine-supported'] as const;
    if (engine.info === undefined) return [];
    if (!dockerRunning) {
      return ids.map((id) => ({
        id,
        status: 'skipped' as const,
        detail: probed.permissionDenied
          ? SKIPPED_FOR_DOCKER_PERMISSION()
          : m('requirements.no-se-reviso-porque-docker'),
      }));
    }
    if (engineInfoTimedOut) return ids.map(stillStarting);
    if (engineInfo === undefined || engineInfoFailed) {
      return ids.map((id) => unreadable(id, m('runRequirementChecks.los-datos-del-motor-de')));
    }
    return evaluateEngineCompat(engineInfo, os, thresholds);
  }

  const dockerCheck = pick('docker-version');
  const diskCheck = pick('disk');
  const engineChecks: RequirementCheck[] = engineCompatChecks();
  const diskDetail = [
    ...disks.map((disk) =>
      disk.path === undefined
        ? m('runRequirementChecks.label-gb-libres', { label: disk.label, gb: gib(disk.freeBytes) })
        : disk.docker === true
          ? m('runRequirementChecks.datos-de-docker-en', {
              path: disk.path,
              gb: gib(disk.freeBytes),
            })
          : m('runRequirementChecks.disco-de-la-unidad', {
              unit: disk.path,
              gb: gib(disk.freeBytes),
            }),
    ),
    ...(dockerRunning && dockerReading === undefined
      ? [m('runRequirementChecks.datos-de-docker-no-medidos')]
      : []),
    ...(requiredBytes === undefined || requiredBytes === 0
      ? []
      : [
          m('runRequirementChecks.se-necesitan-para-preparar', {
            requiredGb: gib(requiredBytes),
            count: missingImages?.length ?? 0,
          }),
        ]),
  ].join('; ');
  const checks: RequirementCheck[] = [
    pick('docker-access'),
    pick('docker-running'),
    dockerRunning
      ? dockerCheck
      : {
          id: 'docker-version',
          status: 'skipped',
          detail: probed.permissionDenied
            ? SKIPPED_FOR_DOCKER_PERMISSION()
            : m('requirements.no-se-reviso-porque-docker'),
        },
    ...engineChecks,
    wsl2 === undefined && os === 'windows'
      ? unreadable('wsl2', m('runRequirementChecks.el-estado-de-wsl-2'))
      : pick('wsl2'),
    ramBytes === undefined
      ? unreadable('ram', m('runRequirementChecks.la-ram-instalada'))
      : pick('ram'),
    scarcest === undefined
      ? unreadable('disk', m('runRequirementChecks.el-espacio-libre-en-disco'))
      : { ...diskCheck, detail: diskDetail },
    backendCheck(backend),
  ];

  return {
    checks,
    passed: allRequirementsPassed(checks),
    system: {
      os,
      ...(dockerVersion === undefined ? {} : { dockerVersion }),
      ...(engineInfo === undefined ? {} : { engine: classifyEngine(engineInfo, os) }),
      ...(ramBytes === undefined ? {} : { totalRamBytes: ramBytes }),
      ...(scarcest === undefined ? {} : { freeDiskBytes: scarcest.freeBytes }),
      ...(workspaceFree === undefined ? {} : { hostFreeBytes: workspaceFree }),
      ...(hostPath === undefined ? {} : { hostPath }),
      ...(dockerReading === undefined
        ? dockerRunning
          ? { dockerDiskStatus: 'not-measured' as const }
          : {}
        : {
            dockerFreeBytes: dockerReading.freeBytes,
            ...(dockerReading.path === undefined ? {} : { dockerPath: dockerReading.path }),
            dockerDiskStatus: 'measured' as const,
          }),
      ...(requiredBytes === undefined ? {} : { requiredBytes }),
      ...(missingImages === undefined || missingImages.length === 0 ? {} : { missingImages }),
    },
  };
}

/**
 * The container flavour (`container-checks.ts`). The host port is not called at all: inside the
 * container its RAM, disk and WSL answers would describe the Docker VM, not the student's computer.
 * Engine-dependent checks are `skipped` while Docker is not reachable; every probe failure becomes a
 * failed check, never a crash.
 */
async function runContainerChecks(
  deps: RunRequirementChecksDeps,
  container: NonNullable<RunRequirementChecksDeps['container']>,
): Promise<RequirementsReport> {
  const { engine, connectivity } = deps;
  const t: RequirementThresholds = { ...DEFAULT_THRESHOLDS, ...deps.thresholds };
  const { probe } = container;
  const ui = container.ui ?? 'wslg';
  const [probed, display, dataVolume, dataFree, backend] = await Promise.all([
    probeEngine(engine),
    // In browser mode there is no display to probe.
    ui === 'web' ? Promise.resolve(undefined) : attempt(() => probe.display()),
    attempt(() => probe.dataVolume()),
    attempt(() => probe.dataFreeBytes()),
    attempt(() => connectivity.check()),
  ]);
  const dockerRunning = probed.running;
  const dockerVersion = probed.version?.engineVersion;
  const slow = { resources: false };
  const [resources, networkMode] = dockerRunning
    ? await Promise.all([
        // Started from a promise so that a synchronous throw is an answer too, never a crash.
        Promise.resolve()
          .then(() => probe.engineResources())
          .catch((error: unknown) => {
            slow.resources = error instanceof PortError && error.code === 'timeout';
            return undefined;
          }),
        attempt(() => probe.networkMode()),
      ])
    : [undefined, undefined];

  // Only the Docker checks are taken from the host evaluation; RAM and disk come from the container.
  const facts: HostFacts = {
    totalRamBytes: 0,
    freeDiskBytes: 0,
    dockerRunning,
    os: 'linux',
    ...(probed.permissionDenied ? { dockerPermissionDenied: true } : {}),
    ...(dockerVersion === undefined ? {} : { dockerVersion }),
    wsl2: 'not-applicable',
  };
  const evaluated = new Map(evaluateThresholds(facts, t).map((c) => [c.id, c] as const));
  const pick = (id: RequirementCheckId): RequirementCheck => {
    const check = evaluated.get(id);
    if (check === undefined) throw new Error(`evaluateThresholds did not produce ${id}`);
    return check;
  };
  const engineSkipped = (id: RequirementCheckId): RequirementCheck => ({
    id,
    status: 'skipped',
    detail: probed.permissionDenied
      ? SKIPPED_FOR_DOCKER_PERMISSION()
      : m('requirements.no-se-reviso-porque-docker'),
  });
  const diskDetail =
    dataFree === undefined
      ? ''
      : probe.dataPath === undefined
        ? `Disco de datos de Docker: ${gib(dataFree)} GB libres`
        : m('runRequirementChecks.disco-de-datos-de-la-app', {
            path: probe.dataPath,
            dataFree: gib(dataFree),
          });
  const diskCheck: RequirementCheck =
    dataFree === undefined
      ? unreadable('disk', m('runRequirementChecks.el-espacio-libre-del-disco'))
      : dataFree < t.minHostFreeDiskBytes
        ? {
            id: 'disk',
            status: 'fail',
            detail: diskDetail,
            remediation:
              probe.dataPath === undefined
                ? m('requirements.no-hay-espacio-para-preparar', {
                    requiredGb: gib(t.minHostFreeDiskBytes),
                    freeGb: gib(dataFree),
                  })
                : m('requirements.no-hay-espacio-para-preparar-en', {
                    requiredGb: gib(t.minHostFreeDiskBytes),
                    freeGb: gib(dataFree),
                    path: probe.dataPath,
                  }),
          }
        : dataFree < t.minFreeDiskBytes
          ? {
              id: 'disk',
              status: 'warn',
              detail: diskDetail,
              remediation: m('requirements.poco-espacio-libre', {
                freeGb: gib(dataFree),
                minFreeDiskBytes: gib(t.minFreeDiskBytes),
              }),
            }
          : { id: 'disk', status: 'pass', detail: diskDetail };

  const checks: RequirementCheck[] = [
    pick('docker-access'),
    pick('docker-running'),
    dockerRunning ? pick('docker-version') : engineSkipped('docker-version'),
    !dockerRunning
      ? engineSkipped('engine-os-type')
      : slow.resources
        ? stillStarting('engine-os-type')
        : evaluateEngineOs(resources?.osType),
    !dockerRunning
      ? engineSkipped('engine-memory')
      : slow.resources
        ? stillStarting('engine-memory')
        : evaluateEngineMemory(
            resources?.memTotalBytes,
            t.minEngineMemoryBytes,
            t.recommendedEngineMemoryBytes,
          ),
    {
      id: 'engine-supported',
      status: 'not-applicable',
      detail: NOT_APPLICABLE_IN_CONTAINER.engineSupported,
    },
    { id: 'wsl2', status: 'not-applicable', detail: NOT_APPLICABLE_IN_CONTAINER.wsl2 },
    { id: 'ram', status: 'not-applicable', detail: NOT_APPLICABLE_IN_CONTAINER.ram },
    diskCheck,
    evaluateDisplay(display, ui),
    dockerRunning
      ? evaluateNetworkMode(networkMode, container.networkModes)
      : engineSkipped('network-mode'),
    evaluateDataVolume(dataVolume),
    backendCheck(backend),
  ];
  return {
    checks,
    passed: allRequirementsPassed(checks),
    system: {
      os: 'linux',
      ...(dockerVersion === undefined ? {} : { dockerVersion }),
      ...(dataFree === undefined ? {} : { freeDiskBytes: dataFree }),
      ...(dataFree === undefined ? {} : { hostFreeBytes: dataFree }),
      ...(probe.dataPath === undefined ? {} : { hostPath: probe.dataPath }),
      ...(dataFree === undefined
        ? {}
        : {
            dockerFreeBytes: dataFree,
            ...(probe.dataPath === undefined ? {} : { dockerPath: probe.dataPath }),
            dockerDiskStatus: 'measured' as const,
          }),
    },
  };
}

function backendCheck(
  result: { reachable: boolean; detail?: string } | undefined,
): RequirementCheck {
  if (result?.reachable === true) {
    return { id: 'connectivity', status: 'pass' };
  }
  return {
    id: 'connectivity',
    status: 'fail',
    ...(result?.detail === undefined ? {} : { detail: result.detail }),
    remediation: m('runRequirementChecks.la-app-no-puede-llegar'),
  };
}
